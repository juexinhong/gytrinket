"""Check all three GyTrinket ports. Use --sync to update managed Forge copies from 1.21.1."""
import argparse
from decimal import Decimal
import json
from pathlib import Path
import re
import subprocess
import sys
from tempfile import NamedTemporaryFile

DEFINITIONS = ("src/main/resources/data/gytrinket/gytrinket", "src/expedition/resources/data/gytrinket/gytrinket")
SHARED = ("src/main/java/com/gytrinket/shared", "src/mechanicsTest/java/com/gytrinket/shared")
NEO_PACKAGE = "com/gytrinket/gytrinket"
FORGE_120_PACKAGE = "com/gy_mod/gy_trinket"

# Existing public classes keep their package names (including imports used by the preview tools).
# Only opt in files whose implementation and dependencies have been checked in all three ports.
MAPPED_JAVA = (
    "client/effect/particle/ShieldBreakAnim.java",
    "client/effect/particle/ShieldParticleData.java",
    "client/screen/ThemeColors.java",
    "core/entity/boss/glaucus/GlaucusClientFlight.java",
    "core/entity/construct/ConstructAnimationMath.java",
    "core/entity/construct/ConstructAttributeNameParser.java",
    "core/entity/construct/drone/behavior/PursuitFlight.java",
    "core/entity/construct/swarm/SwarmFlight.java",
    "core/entity/construct/turret/PortableTurretRepairMath.java",
    "core/entity/construct/turret/TurretAimMath.java",
    "core/entity/construct/turret/TurretAnimationPose.java",
    "core/entity/meteor/MeteorPalette.java",
    "core/entity/meteor/MeteorShape.java",
    "core/entity/meteor/MeteorSize.java",
    "core/shield/ShieldData.java",
    "core/shield/ShieldRingLayout.java",
    "core/shield/cooldown/IShieldCooldownModifier.java",
    "core/shield/type/ShieldRangeUtil.java",
    "core/tooltip/TooltipFormatter.java",
    "core/world/terrain/BattlefieldTerrain.java",
    "core/world/terrain/GlaucusLairLayout.java",
    "core/world/terrain/HashNoise.java",
    "core/world/terrain/RuinedTowerBlueprint.java",
)

CONFIG_DEFAULTS = {
    "RANDOM_BUILD_ENABLED": ("enabled", "true"),
    "RANDOM_BUILD_TOKEN_ENABLED": ("tokenEnabled", "false"),
    "RANDOM_BUILD_UPGRADE_POINTS_MULTIPLIER": ("upgradePointsMultiplier", "8"),
    "DISABLE_CRAFTING_MODE": ("disableCraftingMode", "1"),
    "CURIOS_SHIELD_SLOT_ONLY": ("curiosShieldSlotOnly", "false"),
    "NEAR_DEATH_EXPLOSION_SEARCH_RADIUS": ("nearDeathExplosionSearchRadius", "50.0"),
    "NEAR_DEATH_EXPLOSION_BASE_ROT_SPEED": ("nearDeathExplosionBaseRotSpeed", "5.0"),
}


def managed_paths(root):
    paths = set()
    for directory in (*DEFINITIONS, *SHARED):
        folder = root / directory
        if not folder.is_dir():
            raise ValueError(f"Directory missing: {folder}")
        pattern = "*.json" if directory in DEFINITIONS else "*.java"
        paths.update(file.relative_to(root) for file in folder.rglob(pattern))
    return paths


def port_java(source, package):
    """Adapt package/import declarations only. Never rewrite literals, IDs or class names in data."""
    if package == NEO_PACKAGE:  # Forge 1.19.2 keeps its original public enum in the engine.
        return re.sub(r"^import com\.gytrinket\.gytrinket\.core\.attribute\.AttributeType;$",
                      "import com.gytrinket.gytrinket.engine.math.AttributeType;", source, flags=re.MULTILINE)
    return re.sub(r"^((?:package|import(?: static)?)\s+)com\.gytrinket\.gytrinket(?=[.;])",
                  r"\1" + package.replace("/", "."), source, flags=re.MULTILINE)


def read_json(file):
    return json.loads(file.read_text(encoding="utf-8-sig"), parse_float=Decimal)


def different_at(expected, actual, location="$"):
    if isinstance(expected, dict) and isinstance(actual, dict):
        for key in sorted(expected.keys() | actual.keys()):
            if key not in expected or key not in actual:
                yield f"{location}.{key} missing from {'NeoForge' if key not in expected else 'Forge'}"
            else:
                yield from different_at(expected[key], actual[key], f"{location}.{key}")
    elif isinstance(expected, list) and isinstance(actual, list) and len(expected) == len(actual):
        for index, values in enumerate(zip(expected, actual)):
            yield from different_at(*values, f"{location}[{index}]")
    elif expected != actual or isinstance(expected, bool) != isinstance(actual, bool):
        yield f"{location}: {expected!r} != {actual!r}"


def check_defaults(root, package):
    config = (root / "src/main/java" / package / "config/Config.java").read_text(encoding="utf-8-sig")
    errors = []
    for field, (key, value) in CONFIG_DEFAULTS.items():
        pattern = rf'\b{field}\s*=\s*BUILDER\b[^;]*?\.define(?:InRange)?\("{key}",\s*{re.escape(value)}\s*[,)]'
        if not re.search(pattern, config):
            errors.append(f"{root.name}: {field} expected {key}={value}")
    return errors


def basic_shield_unlocks(root, directory):
    file = root / "src/main/resources/data/gytrinket" / directory / "recipes/misc/unlock_basic_shield.json"
    return set(read_json(file)["rewards"]["recipes"])


def plan_updates(neo, paths, root, package, errors):
    """Keep check and write modes on exactly the same set of inputs."""
    for extra in sorted(managed_paths(root) - paths):
        errors.append(f"{root.name}: {extra}: missing from NeoForge (review removal manually)")

    updates = {}
    pairs = [(neo / path, root / path) for path in sorted(paths)]
    for name in MAPPED_JAVA:
        pairs.append((neo / "src/main/java" / NEO_PACKAGE / name, root / "src/main/java" / package / name))
    for source, target in pairs:
        text = source.read_text(encoding="utf-8-sig")
        exists = target.exists()
        changes = ["missing file"]
        if source.suffix == ".json":
            expected = json.loads(text, parse_float=Decimal)
            if exists:
                changes = list(different_at(expected, read_json(target)))
                if not changes:
                    continue
        else:
            if source.is_relative_to(neo / "src/main/java" / NEO_PACKAGE):
                text = port_java(text, package)
            if exists:
                if target.read_text(encoding="utf-8-sig") == text:
                    continue
                changes = ["shared source differs"]
        updates[target] = (text, changes)
    return updates


def check_writable(root, updates):
    """Reject staged, unstaged, deleted, ignored and untracked destination edits before any write."""
    repo = (root / "src").resolve()
    if not (repo / ".git").exists():
        raise ValueError(f"Expected Git repository at {repo}")
    for target in updates:
        if target.is_symlink() or target.resolve() != repo / target.relative_to(root / "src"):
            raise ValueError(f"Refusing to write through a symlink: {target}")
    status = subprocess.run(
        ["git", "-C", str(repo), "status", "--porcelain=v1", "-z", "--no-renames",
         "--untracked-files=all", "--ignored", "--", "main", "expedition", "mechanicsTest"],
        stdout=subprocess.PIPE, check=True,
    )
    changed = {repo / entry[3:].decode("utf-8") for entry in status.stdout.split(b"\0") if entry}
    return [f"Local changes, refusing to overwrite: {file}" for file in updates if file.resolve() in changed]


def write_file(target, text):
    target.parent.mkdir(parents=True, exist_ok=True)
    tmp = NamedTemporaryFile(dir=target.parent, delete=False, mode="w", encoding="utf-8", newline="\n")
    path = Path(tmp.name)
    try:
        with tmp:
            tmp.write(text)
        path.replace(target)
    finally:
        path.unlink(missing_ok=True)


def main():
    project = Path(__file__).resolve().parents[2]
    siblings = project.parent
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--neo", type=Path, default=project)
    parser.add_argument("--forge-120", type=Path, default=siblings / "1.20.1_forge_mc_mod")
    parser.add_argument("--forge-119", type=Path, default=siblings / "1.19.2_forge_mod")
    parser.add_argument("--sync", action="store_true",
                        help="Write managed Java and definition changes to both Forge repositories. Never delete.")
    args = parser.parse_args()

    try:
        if len({path.resolve() for path in (args.neo, args.forge_120, args.forge_119)}) != 3:
            raise ValueError("Expected three distinct project directories")
        paths = managed_paths(args.neo)
        unlocks = basic_shield_unlocks(args.neo, "advancement")
        errors = check_defaults(args.neo, NEO_PACKAGE)
        pending = {}
        for root, package in ((args.forge_120, FORGE_120_PACKAGE), (args.forge_119, NEO_PACKAGE)):
            errors.extend(check_defaults(root, package))
            actual_unlocks = basic_shield_unlocks(root, "advancements")
            for recipe in sorted(unlocks - actual_unlocks):
                errors.append(f"{root.name}: basic shield advancement missing recipe {recipe}")
            for recipe in sorted(actual_unlocks - unlocks):
                errors.append(f"{root.name}: unexpected basic shield advancement recipe {recipe}")
            updates = plan_updates(args.neo, paths, root, package, errors)
            if args.sync:
                errors.extend(check_writable(root, updates))
            else:
                for file, (_, differences) in updates.items():
                    errors.extend(f"{root.name}: {file.relative_to(root)}: {diff}" for diff in differences)
            pending.update(updates)
        if errors:
            print("\n".join(errors), file=sys.stderr)
            return 1
        if args.sync:
            for file, (text, _) in pending.items():
                write_file(file, text)
                print(f"Updated {file}")
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError) as problem:
        parser.exit(2, f"{problem}\n")

    count = sum(path.suffix == ".json" for path in paths)
    print(f"Matches across all three versions: {count} gameplay definitions, "
          f"{len(paths) - count} shared and {len(MAPPED_JAVA)} package-mapped Java files, "
          f"{len(CONFIG_DEFAULTS)} config defaults, {len(unlocks)} basic shield recipe unlocks.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
