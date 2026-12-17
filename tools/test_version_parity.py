"""Self-contained parity and overwrite protection tests. Only writes temporary repositories."""
from contextlib import redirect_stderr, redirect_stdout
import io
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

import check_version_parity as parity


def put(file, text):
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(text, encoding="utf-8")


def git(root, *args):
    subprocess.run(["git", "-C", str(root / "src"), *args], check=True, stdout=subprocess.PIPE)


class ParityTest(unittest.TestCase):
    def test_parser_preserves_attribute_type_on_each_port(self):
        source = "import com.gytrinket.gytrinket.core.attribute.AttributeType;"
        self.assertEqual(parity.port_java(source, parity.NEO_PACKAGE),
                         "import com.gytrinket.gytrinket.engine.math.AttributeType;")
        self.assertEqual(parity.port_java(source, parity.FORGE_120_PACKAGE),
                         "import com.gy_mod.gy_trinket.core.attribute.AttributeType;")

    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.neo, self.f120, self.f119 = (Path(temp.name) / name for name in ("neo", "120", "119"))
        self.source = Path(parity.SHARED[0]) / "Rule.java"
        self.data = Path(parity.DEFINITIONS[0]) / "rule.json"
        self.mapped = "core/Example.java"
        for root, package in ((self.neo, parity.NEO_PACKAGE), (self.f120, parity.FORGE_120_PACKAGE),
                              (self.f119, parity.NEO_PACKAGE)):
            main = root / "src/main/java" / package
            put(main / "config/Config.java", "\n".join(
                f'{field} = BUILDER.define("{key}", {value});'
                for field, (key, value) in parity.CONFIG_DEFAULTS.items()))
            put(main / self.mapped, f"package {package.replace('/', '.')}.core;\n")
            put(root / self.source, "class Rule {}\n")
            put(root / parity.SHARED[1] / "Test.java", "class Test {}\n")
            put(root / self.data, '{"value":1,"list":[1,2]}')
            put(root / parity.DEFINITIONS[1] / "override.json", "{}")
            directory = "advancement" if root == self.neo else "advancements"
            put(root / "src/main/resources/data/gytrinket" / directory / "recipes/misc/unlock_basic_shield.json",
                '{"rewards":{"recipes":["test"]}}')
            if root != self.neo:
                git(root, "init", "--quiet")
                git(root, "add", ".")
                git(root, "-c", "user.name=Test", "-c", "user.email=test@example.invalid", "commit", "-qm", "base")

    def check(self, *options):
        args = ["parity", "--neo", str(self.neo), "--forge-120", str(self.f120), "--forge-119", str(self.f119)]
        log = io.StringIO()
        with patch.object(sys, "argv", args + list(options)), patch.object(parity, "MAPPED_JAVA", (self.mapped,)), \
                redirect_stdout(log), redirect_stderr(log):
            status = parity.main()
        return status, log.getvalue()

    def test_read_only_then_sync_and_repeat(self):
        put(self.neo / self.source, "class NewRule {}\n")
        put(self.neo / parity.SHARED[1] / "NewTest.java", "class NewTest {}\n")
        put(self.neo / self.data, '{"value":true,"list":[2,1]}')
        put(self.f120 / "src/main/local.txt", "leave this alone")
        status, log = self.check()
        self.assertEqual(1, status)
        self.assertIn("$.value", log)
        self.assertIn("$.list[0]", log)
        self.assertEqual("class Rule {}\n", (self.f120 / self.source).read_text())
        status, log = self.check("--sync")
        self.assertEqual(0, status, log)
        self.assertEqual(6, log.count("Updated "))
        self.assertEqual(0, self.check()[0])
        self.assertNotIn("Updated ", self.check("--sync")[1])
        self.assertEqual("leave this alone", (self.f120 / "src/main/local.txt").read_text())

    def test_preflight_both_ports_before_writing(self):
        put(self.neo / self.data, '{"value":2}')
        put(self.f119 / self.source, "local")
        git(self.f119, "add", self.source.relative_to("src").as_posix())
        (self.f119 / self.data).unlink()
        put(self.f119 / parity.SHARED[1] / "Test.java", "unstaged")
        for root in (self.neo, self.f119):
            put(root / parity.SHARED[0] / "New.java", root.name)
        status, log = self.check("--sync")
        self.assertEqual(1, status)
        self.assertEqual(4, log.count("refusing to overwrite"), log)
        self.assertEqual("local", (self.f119 / self.source).read_text())
        self.assertFalse((self.f119 / self.data).exists())
        self.assertEqual(1, parity.read_json(self.f120 / self.data)["value"])

    def test_package_mapping_only_changes_declarations(self):
        original = ('package com.gytrinket.gytrinket.core;\n'
                    'import static com.gytrinket.gytrinket.Example.X;\n'
                    'String key = "com.gytrinket.gytrinket";\n')
        put(self.neo / "src/main/java" / parity.NEO_PACKAGE / self.mapped, original)
        status, log = self.check("--sync")
        self.assertEqual(0, status, log)
        mapped = (self.f120 / "src/main/java" / parity.FORGE_120_PACKAGE / self.mapped).read_text()
        self.assertEqual(original.replace("com.gytrinket.gytrinket", "com.gy_mod.gy_trinket", 2), mapped)
        self.assertEqual(original, (self.f119 / "src/main/java" / parity.NEO_PACKAGE / self.mapped).read_text())

    def test_equivalent_json_and_extra_files_are_preserved(self):
        text = '{ "list": [1, 2], "value": 1.0 }'
        put(self.f119 / self.data, text)
        self.assertEqual(0, self.check("--sync")[0])
        self.assertEqual(text, (self.f119 / self.data).read_text())
        extra = self.f120 / parity.DEFINITIONS[1] / "extra.json"
        put(extra, "{}")
        self.assertEqual(1, self.check("--sync")[0])
        self.assertTrue(extra.exists())


if __name__ == "__main__":
    unittest.main()
