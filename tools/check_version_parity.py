"""Compare gameplay definitions, recipe unlocks and common Java sources for the GyTrinket ports."""
import argparse
from decimal import Decimal
import json
from pathlib import Path
import re
import sys

DEFINITIONS = ("src/main/resources/data/gytrinket/gytrinket", "src/expedition/resources/data/gytrinket/gytrinket")
SHARED = ("src/main/java/com/gytrinket/shared", "src/mechanicsTest/java/com/gytrinket/shared")

CONFIG_DEFAULTS = {
    "RANDOM_BUILD_ENABLED": ("enabled", "true"),
    "RANDOM_BUILD_TOKEN_ENABLED": ("tokenEnabled", "false"),
    "RANDOM_BUILD_UPGRADE_POINTS_MULTIPLIER": ("upgradePointsMultiplier", "8"),
    "DISABLE_CRAFTING_MODE": ("disableCraftingMode", "1"),
    "CURIOS_SHIELD_SLOT_ONLY": ("curiosShieldSlotOnly", "false"),
    "NEAR_DEATH_EXPLOSION_TURN_SPEED_BASE": ("nearDeathExplosionTurnSpeedBase", "20.0"),
    "NEAR_DEATH_EXPLOSION_TURN_SPEED_GROWTH_PER_SECOND": ("nearDeathExplosionTurnSpeedGrowthPerSecond", "0.1"),
}


def read_files(root, extension, read):
    if not root.is_dir():
        raise ValueError(f"Directory missing: {root}")
    return {file.relative_to(root).as_posix(): read(file) for file in root.rglob(f"*.{extension}")}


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


def compare(root, canonical, sections, read):
    errors = []
    for relative, extension in sections:
        expected = canonical[relative]
        actual = read_files(root / relative, extension, read)
        for key in sorted(expected.keys() ^ actual.keys()):
            side = root.name if key not in actual else "NeoForge"
            errors.append(f"{root.name}: {relative}/{key}: missing from {side}")
        for key in sorted(expected.keys() & actual.keys()):
            for difference in different_at(expected[key], actual[key]):
                # Source text is reported as a file mismatch, never dumped in full.
                message = difference if extension == "json" else "shared source differs"
                errors.append(f"{root.name}: {relative}/{key}: {message}")
    return errors


def main():
    siblings = Path(__file__).resolve().parents[3]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--neo", type=Path, default=siblings / "1.21.1neoforge_mods")
    parser.add_argument("--forge-120", type=Path, default=siblings / "1.20.1_forge_mc_mod")
    parser.add_argument("--forge-119", type=Path, default=siblings / "1.19.2_forge_mod")
    args = parser.parse_args()

    try:
        definitions = {rel: read_files(args.neo / rel, "json", read_json) for rel in DEFINITIONS}
        read_java = lambda file: file.read_text(encoding="utf-8-sig")
        sources = {rel: read_files(args.neo / rel, "java", read_java) for rel in SHARED}
        unlocks = basic_shield_unlocks(args.neo, "advancement")
        errors = check_defaults(args.neo, "com/gytrinket/gytrinket")
        for root, package in ((args.forge_120, "com/gy_mod/gy_trinket"), (args.forge_119, "com/gytrinket/gytrinket")):
            errors.extend(check_defaults(root, package))
            actual_unlocks = basic_shield_unlocks(root, "advancements")
            for recipe in sorted(unlocks - actual_unlocks):
                errors.append(f"{root.name}: basic shield advancement missing recipe {recipe}")
            for recipe in sorted(actual_unlocks - unlocks):
                errors.append(f"{root.name}: unexpected basic shield advancement recipe {recipe}")
            errors.extend(compare(root, definitions, ((rel, "json") for rel in DEFINITIONS), read_json))
            errors.extend(compare(root, sources, ((rel, "java") for rel in SHARED), read_java))
    except (OSError, ValueError, KeyError) as problem:
        parser.exit(2, f"{problem}\n")

    if errors:
        print("\n".join(errors), file=sys.stderr)
        return 1
    count = sum(len(files) for files in definitions.values())
    print(f"Matches across all three versions: {count} gameplay definitions, "
          f"{sum(len(files) for files in sources.values())} shared Java files, "
          f"{len(CONFIG_DEFAULTS)} config defaults, {len(unlocks)} basic shield recipe unlocks.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
