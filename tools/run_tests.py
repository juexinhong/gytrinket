#!/usr/bin/env python3
"""One-command automated test runner for the GyTrinket projects.

Runs static data integrity checks, cross-version parity, pure-Java mechanics
regression (all available versions), the 1.19.2 engine test, and the 1.21.1
headless GameTest suites (main mod + portable turret).

Examples (run from the 1.21.1 project root):
    python -B src/tools/run_tests.py            # full offline suite
    python -B src/tools/run_tests.py --fast     # static checks + mechanicsRegression only
    python -B src/tools/run_tests.py --static-only
"""
from __future__ import annotations

import argparse
import locale
import os
import subprocess
import sys
import time
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


@dataclass
class StepResult:
    name: str
    passed: bool
    elapsed: float
    log: Path | None = None


class Runner:
    def __init__(self, args):
        self.args = args
        self.results: list[StepResult] = []
        stamp = time.strftime("%Y%m%d-%H%M%S")
        self.log_dir = ROOT / "build" / "auto-test-logs" / stamp
        self.log_dir.mkdir(parents=True, exist_ok=True)
        self.java17 = find_java17(args)

    def record(self, name: str, passed: bool, elapsed: float, log: Path | None) -> None:
        self.results.append(StepResult(name, passed, elapsed, log))
        status = "PASS" if passed else "FAIL"
        print(f"[ {status} ] {name} ({elapsed:.1f}s)", flush=True)

    def exec(self, name: str, command: list[str], cwd: Path | None = None,
             env: dict[str, str] | None = None, timeout: int = 1800) -> None:
        safe_name = "".join(ch if ch.isalnum() or ch in "-_." else "_" for ch in name)
        log_file = self.log_dir / f"{len(self.results) + 1:02d}-{safe_name}.log"
        print(f"[ RUN  ] {name}", flush=True)
        start = time.monotonic()
        try:
            completed = subprocess.run(
                command, cwd=cwd, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                timeout=timeout, check=False,
            )
            try:
                output = completed.stdout.decode("utf-8")
            except UnicodeDecodeError:
                # Windows Gradle/Javac may mix localized diagnostics with UTF-8 output.
                output = completed.stdout.decode(locale.getpreferredencoding(False), errors="replace")
            passed = completed.returncode == 0
        except subprocess.TimeoutExpired as error:
            output = (error.stdout or b"").decode("utf-8", errors="replace")
            output += f"\nTIMEOUT after {timeout}s\n"
            passed = False
        except OSError as error:
            output = f"Failed to start command: {error}\n"
            passed = False
        elapsed = time.monotonic() - start
        log_file.write_text(output, encoding="utf-8")
        if not passed:
            lines = output.rstrip().splitlines()
            tail = lines[-60:] if len(lines) > 60 else lines
            print("---- output tail ----")
            for line in tail:
                print(line)
            print(f"---- full log: {log_file} ----")
        self.record(name, passed, elapsed, log_file)

    def python_step(self, name: str, script: Path, extra: list[str], cwd: Path | None = None) -> None:
        self.exec(name, [sys.executable, "-B", str(script), *extra], cwd=cwd)

    def gradle_step(self, name: str, project: Path, tasks: list[str], java17: bool = False) -> None:
        wrapper = project / ("gradlew.bat" if os.name == "nt" else "gradlew")
        if not wrapper.is_file():
            self.exec(name, [sys.executable, "-c", f"print('missing wrapper: {wrapper}')"])
            return
        command = [str(wrapper)]
        if not self.args.online:
            command.append("--offline")
        command.append("--console=plain")
        command.extend(tasks)
        environment = os.environ.copy()
        if java17:
            if self.java17 is None:
                environment["GYTRINKET_NO_JAVA17"] = "1"
            else:
                environment["JAVA_HOME"] = str(self.java17)
                path = str(self.java17 / "bin")
                environment["PATH"] = path + os.pathsep + environment.get("PATH", "")
        self.exec(name, command, cwd=project, env=environment)

    def run(self) -> int:
        args = self.args
        neo = args.neo.resolve()
        forge_120 = args.forge_120.resolve()
        forge_119 = args.forge_119.resolve()
        versions = [("1.21.1", neo, True), ("1.20.1", forge_120, True), ("1.19.2", forge_119, True)]
        present = [(name, path) for name, path, _ in versions if (path / "src" / "main" / "resources").is_dir()]
        if args.only:
            wanted = {item.strip() for item in args.only.split(",") if item.strip()}
            present = [(name, path) for name, path in present if name in wanted]
        if not present:
            print("No GyTrinket project directories found.", file=sys.stderr)
            return 2

        integrity = neo / "src" / "tools" / "check_data_integrity.py"
        parity = neo / "src" / "tools" / "check_version_parity.py"

        if not args.no_data:
            for name, path in present:
                extra = ["--quiet"]
                if name == "1.21.1":
                    extra.append("--strict-lang")
                self.python_step(f"data-integrity {name}", integrity, [*extra, str(path)])

        if not args.no_parity and len(present) == 3:
            self.python_step("version parity", parity, [
                "--neo", str(neo), "--forge-120", str(forge_120), "--forge-119", str(forge_119),
            ])

        if args.static_only:
            return self.finish()

        with_build = not args.no_build and not args.fast
        for name, path in present:
            if name == "1.19.2":
                tasks = ["mechanicsRegression", "engineTest"]
            else:
                tasks = ["mechanicsRegression"]
            if with_build:
                tasks = ["build", "observerJar", "expeditionJar", *tasks]
            self.gradle_step(f"gradle {' '.join(tasks)} ({name})", path, tasks, java17=name != "1.21.1")

        if not args.fast and not args.no_game_tests:
            if any(name == "1.21.1" for name, _ in present):
                self.gradle_step("GameTests main 1.21.1", neo, ["runMainGameTest"])
                self.gradle_step("GameTests portable turret 1.21.1", neo, ["runPortableTurretGameTest"])

        return self.finish()

    def finish(self) -> int:
        total = sum(item.elapsed for item in self.results)
        failed = [item for item in self.results if not item.passed]
        passed = len(self.results) - len(failed)
        print(f"\n==== Automated test summary ({total:.1f}s) ====")
        for item in self.results:
            status = "PASS" if item.passed else "FAIL"
            print(f"{status}  {item.name}  ({item.elapsed:.1f}s)")
        if failed:
            print(f"RESULT: {passed} passed, {len(failed)} failed", file=sys.stderr)
            print(f"Logs: {self.log_dir}", file=sys.stderr)
            return 1
        print(f"RESULT: {passed} passed, 0 failed")
        print(f"Logs: {self.log_dir}")
        return 0


def read_java_major(java_home: Path) -> int | None:
    release = java_home / "release"
    if release.is_file():
        try:
            for line in release.read_text(encoding="utf-8", errors="replace").splitlines():
                if line.startswith("JAVA_VERSION="):
                    version = line.split("=", 1)[1].strip().strip('"')
                    parts = version.split(".")
                    return int(parts[0])
        except (OSError, ValueError):
            return None
    java = java_home / "bin" / ("java.exe" if os.name == "nt" else "java")
    if not java.is_file():
        return None
    try:
        output = subprocess.run([str(java), "-version"], stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, timeout=20, check=False).stdout.decode(
            "utf-8", errors="replace")
        import re
        match = re.search(r'version "(\d+)', output)
        return int(match.group(1)) if match else None
    except (OSError, subprocess.SubprocessError, ValueError):
        return None


def find_java17(args) -> Path | None:
    candidates: list[Path] = []
    for key in ("GYTRINKET_JAVA17", "JAVA17_HOME"):
        if os.environ.get(key):
            candidates.append(Path(os.environ[key]))
    if os.environ.get("JAVA_HOME"):
        candidates.append(Path(os.environ["JAVA_HOME"]))
    # Paths configured in the Forge projects' gradle.properties.
    for project in (args.forge_120, args.forge_119):
        properties = project / "gradle.properties"
        if properties.is_file():
            for line in properties.read_text(encoding="utf-8", errors="replace").splitlines():
                if line.strip().startswith("org.gradle.java.installations.paths="):
                    for entry in line.split("=", 1)[1].split(","):
                        if entry.strip():
                            candidates.append(Path(entry.strip().strip('"')))
    # Gradle's auto-provisioned JDK directory.
    gradle_jdks = Path.home() / ".gradle" / "jdks"
    if gradle_jdks.is_dir():
        for child in gradle_jdks.iterdir():
            if child.is_dir() and "17" in child.name.lower():
                for nested in [child, *child.iterdir()]:
                    if nested.is_dir():
                        candidates.append(nested)
    for candidate in candidates:
        try:
            if candidate.is_dir() and read_java_major(candidate) == 17:
                return candidate.resolve()
        except OSError:
            continue
    return None


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--neo", type=Path, default=ROOT, help="1.21.1 project root")
    parser.add_argument("--forge-120", type=Path, default=ROOT.parent / "1.20.1_forge_mc_mod",
                        help="1.20.1 project root")
    parser.add_argument("--forge-119", type=Path, default=ROOT.parent / "1.19.2_forge_mod",
                        help="1.19.2 project root")
    parser.add_argument("--fast", action="store_true",
                        help="skip JAR builds and GameTests (static checks + mechanicsRegression/engineTest only)")
    parser.add_argument("--static-only", action="store_true",
                        help="only run Python data integrity and version parity checks")
    parser.add_argument("--no-data", action="store_true", help="skip data integrity checks")
    parser.add_argument("--no-parity", action="store_true", help="skip cross-version parity check")
    parser.add_argument("--no-build", action="store_true", help="skip build/observerJar/expeditionJar tasks")
    parser.add_argument("--no-game-tests", action="store_true", help="skip headless GameTest server runs")
    parser.add_argument("--online", action="store_true", help="do not pass --offline to Gradle")
    parser.add_argument("--only", default="", help="comma-separated Minecraft versions, e.g. 1.21.1,1.19.2")
    args = parser.parse_args()
    return Runner(args).run()


if __name__ == "__main__":
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(errors="backslashreplace")
    sys.exit(main())
