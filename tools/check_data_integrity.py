#!/usr/bin/env python3
"""Static data integrity checks for GyTrinket resource packs.

Validates gameplay definitions, recipes, advancements, language files and
assets without starting Minecraft. Works with both the 1.21.1 layout
(recipe/advancement/loot_table) and the Forge layout (recipes/advancements/
loot_tables).

Exit codes: 0 = all checks passed, 1 = integrity errors, 2 = usage/IO error.
"""
from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

ALLOWED_COMBINE = {"BASE", "PERCENT", "INDEPENDENT_MULTIPLY", "POST_ADD"}
NAMESPACE = "gytrinket"

# Keep in sync with ShieldValueDefs.java (compiled shield parameter registry).
SHIELD_BASE_PARAMS = {
    "shield_base", "shield_cooldown_time", "shield_hit_cooldown_extend",
    "shield_hit_cooldown_extend_multiplier",
}
SHIELD_TYPE_PARAMS = {
    "none": set(),
    "aura": {"trigger_frequency", "radius", "damage", "shield_cost"},
    "siphon": {"tick_interval", "radius", "damage", "heal_ratio", "duration_ticks",
               "effect_per_stack", "max_effect", "decay_ratio"},
    "reflect": {"speed_base_modifier", "speed_extra_modifier", "damage_effect_multiplier"},
    "amplification": {"base_amplification", "threat_amplification",
                      "health_amplification_per_point", "max_amplification",
                      "check_radius", "movement_speed_bonus"},
    "warp": {"warp_distance", "explosion_radius", "explosion_damage", "invincible_duration"},
}
ALL_SHIELD_PARAMS = SHIELD_BASE_PARAMS | set().union(*SHIELD_TYPE_PARAMS.values())


class Report:
    def __init__(self):
        self.errors: list[str] = []
        self.warnings: list[str] = []
        self.checks = 0

    def check(self, condition: bool, message: str) -> bool:
        self.checks += 1
        if not condition:
            self.errors.append(message)
        return bool(condition)

    def warn(self, condition: bool, message: str) -> bool:
        self.checks += 1
        if not condition:
            self.warnings.append(message)
        return bool(condition)

    def error(self, message: str) -> None:
        self.checks += 1
        self.errors.append(message)


def load_json(path: Path, report: Report):
    try:
        text = path.read_text(encoding="utf-8-sig")
        return json.loads(text)
    except Exception as error:  # noqa: BLE001 - report parse failure with path
        report.error(f"JSON parse failed: {path}: {error}")
        return None


def is_number(value) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool) and math.isfinite(value)


def param_value(value) -> bool:
    """Accept the two ParamValue encodings: a plain number or {value, stackable}."""
    if is_number(value):
        return True
    if isinstance(value, dict) and is_number(value.get("value")):
        return "stackable" not in value or isinstance(value.get("stackable"), bool)
    return False


def json_files(directory: Path):
    if not directory.is_dir():
        return []
    return sorted(path for path in directory.rglob("*.json") if path.is_file())


def check_project(root: Path, report: Report, strict_lang: bool = False) -> dict[str, int]:
    resources = root / "src" / "main" / "resources"
    mod_data = resources / "data" / NAMESPACE / "gytrinket"
    expedition_root = root / "src" / "expedition" / "resources"
    expedition_data = expedition_root / "data" / NAMESPACE / "gytrinket"
    counts = {"definitions": 0, "recipes": 0, "advancements": 0, "lang_keys": 0}

    if not mod_data.is_dir():
        report.error(f"Missing gameplay definition directory: {mod_data}")
        return counts

    # ---------- Item / asset lookup helpers ----------
    lang_dir = resources / "assets" / NAMESPACE / "lang"
    lang = {}
    en_us = lang_dir / "en_us.json"
    if en_us.is_file():
        loaded = load_json(en_us, Report())
        if isinstance(loaded, dict):
            lang = loaded
            counts["lang_keys"] = len(loaded)
    else:
        report.error(f"Missing en_us language file: {en_us}")

    assets = resources / "assets" / NAMESPACE
    item_models = {path.stem for path in json_files(assets / "models" / "item")}
    block_models = {path.stem for path in json_files(assets / "models" / "block")}
    item_lang = {key[len("item.gytrinket."):] for key in lang if key.startswith("item.gytrinket.")}
    block_lang = {key[len("block.gytrinket."):] for key in lang if key.startswith("block.gytrinket.")}
    known_items = item_lang | block_lang

    def has_lang(item_id: str) -> bool:
        if not item_id.startswith(f"{NAMESPACE}:"):
            return True
        path = item_id.split(":", 1)[1]
        return path in known_items

    def has_model(item_id: str) -> bool:
        if not item_id.startswith(f"{NAMESPACE}:"):
            return True
        path = item_id.split(":", 1)[1]
        return path in item_models or path in block_models

    def check_item_ref(item_id, context: str, model: bool = False) -> None:
        if not isinstance(item_id, str) or not item_id:
            report.error(f"{context}: item id must be a non-empty string, got {item_id!r}")
            return
        if not has_lang(item_id):
            report.error(f"{context}: item {item_id} has no item/block translation key")
        if model and not has_model(item_id):
            report.error(f"{context}: item {item_id} has no item/block model")

    def walk_item_ids(node, found: set[str]) -> None:
        if isinstance(node, dict):
            for key in ("item", "id"):
                value = node.get(key)
                if isinstance(value, str) and value.startswith(f"{NAMESPACE}:"):
                    found.add(value)
            for value in node.values():
                walk_item_ids(value, found)
        elif isinstance(node, list):
            for value in node:
                walk_item_ids(value, found)

    # ---------- Attribute and shield definitions ----------
    attribute_names: set[str] = set()
    for data_root, label in ((mod_data, "main"), (expedition_data, "expedition")):
        for path in json_files(data_root / "attribute_definitions"):
            data = load_json(path, report)
            if not isinstance(data, dict) or not isinstance(data.get("attributes"), list):
                report.error(f"{label} attribute definition needs an attributes list: {path}")
                continue
            for entry in data["attributes"]:
                if not isinstance(entry, dict):
                    report.error(f"{label} attribute entry is not an object: {path}")
                    continue
                name = entry.get("name")
                if not isinstance(name, str) or not name:
                    report.error(f"{label} attribute has no name: {path}")
                    continue
                if name in attribute_names:
                    report.error(f"Duplicate attribute definition: {name}")
                attribute_names.add(name)
                report.check(entry.get("combine") in ALLOWED_COMBINE,
                             f"Attribute {name} has invalid combine mode {entry.get('combine')!r}")
                group = entry.get("group")
                report.check(group is None or (isinstance(group, str) and group.strip() != ""),
                             f"Attribute {name} has an empty group")
    report.check(len(attribute_names) > 0, "No attribute definitions found")

    shield_types: dict[str, dict] = {}
    for path in json_files(mod_data / "shield_types"):
        data = load_json(path, report)
        if not isinstance(data, dict):
            report.error(f"Shield type definition is not an object: {path}")
            continue
        values = data.get("shieldValues", {})
        if not isinstance(values, dict):
            report.error(f"Shield type shieldValues is not an object: {path}")
            values = {}
        report.check(isinstance(data.get("compatible", True), bool),
                     f"Shield type compatible must be boolean: {path}")
        for key, value in values.items():
            report.check(key in SHIELD_BASE_PARAMS,
                         f"Shield type {path.stem} uses unknown base shield value {key}")
            report.check(param_value(value),
                         f"Shield type {path.stem} has invalid value for {key}")
        shield_types[path.stem] = data
        report.check(path.stem in SHIELD_TYPE_PARAMS,
                     f"Shield type {path.stem} is not registered in ShieldValueDefs")
    report.check(len(shield_types) > 0, "No shield type definitions found")

    # ---------- Item definitions (main + expedition overrides) ----------
    item_definitions: dict[str, dict] = {}
    all_sets: set[str] = set()
    for data_root, label in ((mod_data, "main"), (expedition_data, "expedition")):
        for path in json_files(data_root / "item_definitions"):
            data = load_json(path, report)
            if not isinstance(data, dict):
                report.error(f"{label} item definition file is not an object: {path}")
                continue
            items = data.get("items")
            if not isinstance(items, dict):
                report.error(f"{label} item definition file needs an items object: {path}")
                continue
            for item_id, definition in items.items():
                counts["definitions"] += 1
                context = f"{label} item definition {item_id}"
                if not isinstance(definition, dict):
                    report.error(f"{context}: definition is not an object")
                    continue
                item_definitions[item_id] = definition
                check_item_ref(item_id, context, model=True)
                if "mechanic" in definition:
                    report.check(isinstance(definition["mechanic"], bool),
                                 f"{context}: mechanic must be boolean")
                if "removed" in definition:
                    report.check(isinstance(definition["removed"], bool),
                                 f"{context}: removed must be boolean")
                attributes = definition.get("attributes")
                if attributes is not None:
                    if not isinstance(attributes, dict):
                        report.error(f"{context}: attributes must be an object")
                    else:
                        for attr, value in attributes.items():
                            report.check(attr in attribute_names,
                                         f"{context}: unknown attribute {attr}")
                            report.check(param_value(value),
                                         f"{context}: invalid attribute value for {attr}")
                sets = definition.get("sets")
                if sets is not None:
                    if not isinstance(sets, list) or not all(isinstance(x, str) and x for x in sets):
                        report.error(f"{context}: sets must be a list of non-empty strings")
                    else:
                        all_sets.update(sets)
                types = definition.get("shieldTypes")
                declared_types: list[str] = []
                if types is not None:
                    if not isinstance(types, list) or not all(isinstance(x, str) and x for x in types):
                        report.error(f"{context}: shieldTypes must be a list of non-empty strings")
                    else:
                        declared_types = types
                        for shield_type in types:
                            report.check(shield_type in shield_types,
                                         f"{context}: unknown shield type {shield_type}")
                shield_values = definition.get("shieldValues")
                if shield_values is not None:
                    if not isinstance(shield_values, dict):
                        report.error(f"{context}: shieldValues must be an object")
                    else:
                        allowed = set(SHIELD_BASE_PARAMS)
                        if declared_types:
                            for shield_type in declared_types:
                                allowed.update(SHIELD_TYPE_PARAMS.get(shield_type, set()))
                        else:
                            allowed = ALL_SHIELD_PARAMS
                        for key, value in shield_values.items():
                            report.check(key in allowed,
                                         f"{context}: unknown shield value {key}")
                            report.check(param_value(value),
                                         f"{context}: invalid shield value for {key}")
                values = definition.get("values")
                if values is not None:
                    if not isinstance(values, dict):
                        report.error(f"{context}: values must be an object")
                    else:
                        declared_sets = sets if isinstance(sets, list) else []
                        for group, params in values.items():
                            # Expedition override files may replace values without repeating sets.
                            if label == "main":
                                report.check(group in declared_sets,
                                             f"{context}: value group {group} is not declared in sets")
                            if not isinstance(params, dict):
                                report.error(f"{context}: values.{group} must be an object")
                                continue
                            for param, value in params.items():
                                report.check(isinstance(param, str) and param,
                                             f"{context}: invalid value key in values.{group}")
                                report.check(param_value(value),
                                             f"{context}: invalid value for values.{group}.{param}")

    # ---------- Module trees, upgrade paths, dependencies, tooltip rules ----------
    for path in json_files(mod_data / "module_trees"):
        data = load_json(path, report)
        if not isinstance(data, dict) or not isinstance(data.get("tiers"), list):
            report.error(f"Module tree needs a tiers list: {path}")
            continue
        category = data.get("category")
        report.check(isinstance(category, str) and category,
                     f"Module tree needs a category: {path}")
        for tier in data["tiers"]:
            if not isinstance(tier, list) or not tier:
                report.error(f"Module tree tier must be a non-empty list: {path}")
                continue
            for item_id in tier:
                check_item_ref(item_id, f"Module tree {path.name}", model=True)

    for path in json_files(mod_data / "upgrade_paths"):
        data = load_json(path, report)
        if not isinstance(data, dict):
            report.error(f"Upgrade path is not an object: {path}")
            continue
        check_item_ref(data.get("base"), f"Upgrade path {path.name} base", model=True)
        upgrades = data.get("upgrades")
        if not isinstance(upgrades, list):
            report.error(f"Upgrade path upgrades must be a list: {path}")
            continue
        for item_id in upgrades:
            check_item_ref(item_id, f"Upgrade path {path.name}", model=True)

    for data_root, label in ((mod_data, "main"), (expedition_data, "expedition")):
        for path in json_files(data_root / "item_dependencies"):
            data = load_json(path, report)
            if not isinstance(data, dict):
                report.error(f"{label} item dependency is not an object: {path}")
                continue
            check_item_ref(data.get("item"), f"{label} dependency {path.name} item")
            for key in ("dependsOn", "disables"):
                values = data.get(key, [])
                if not isinstance(values, list):
                    report.error(f"{label} dependency {path.name}: {key} must be a list")
                    continue
                for value in values:
                    check_item_ref(value, f"{label} dependency {path.name} {key}")
            categories = data.get("disablesCategories", [])
            if not isinstance(categories, list):
                report.error(f"{label} dependency {path.name}: disablesCategories must be a list")
            groups = data.get("dependsOnAll", [])
            if not isinstance(groups, list):
                report.error(f"{label} dependency {path.name}: dependsOnAll must be a list")
            else:
                for group in groups:
                    if not isinstance(group, list) or not group:
                        report.error(f"{label} dependency {path.name}: dependsOnAll groups must be non-empty lists")
                        continue
                    for value in group:
                        if isinstance(value, str) and value.startswith("category:"):
                            report.check(len(value) > len("category:"),
                                         f"{label} dependency {path.name}: empty category dependency")
                        else:
                            check_item_ref(value, f"{label} dependency {path.name} dependsOnAll")

    item_set_files = {path.stem for path in json_files(mod_data / "item_sets")}
    for path in json_files(mod_data / "tooltip_rules"):
        data = load_json(path, report)
        if not isinstance(data, dict):
            report.error(f"Tooltip rule is not an object: {path}")
            continue
        item_set = data.get("itemSet")
        report.check(item_set in all_sets or item_set in item_set_files,
                     f"Tooltip rule {path.name} references unknown item set {item_set!r}")
        for key in ("titleKey", "descKey"):
            value = data.get(key)
            if isinstance(value, str) and value:
                report.check(f"tooltip.gytrinket.{value}" in lang,
                             f"Tooltip rule {path.name} {key} has no translation: {value}")
        for branch in data.get("branches", []) or []:
            if isinstance(branch, dict) and isinstance(branch.get("descKey"), str):
                report.check(f"tooltip.gytrinket.{branch['descKey']}" in lang,
                             f"Tooltip rule {path.name} branch has no translation: {branch['descKey']}")

    for path in json_files(mod_data / "item_sets"):
        data = load_json(path, report)
        if not isinstance(data, dict):
            report.error(f"Item set is not an object: {path}")
            continue
        for item_id in data.get("items", []) or []:
            check_item_ref(item_id, f"Item set {path.name}", model=True)

    # ---------- Recipes ----------
    recipe_dir = None
    for name in ("recipe", "recipes"):
        candidate = resources / "data" / NAMESPACE / name
        if candidate.is_dir():
            recipe_dir = candidate
            break
    recipe_ids: set[str] = set()
    if recipe_dir is None:
        report.error(f"Missing recipe directory under {resources / 'data' / NAMESPACE}")
    else:
        for path in json_files(recipe_dir):
            data = load_json(path, report)
            if not isinstance(data, dict):
                report.error(f"Recipe is not an object: {path}")
                continue
            counts["recipes"] += 1
            recipe_id = f"{NAMESPACE}:{path.relative_to(recipe_dir).with_suffix('').as_posix()}"
            if recipe_id in recipe_ids:
                report.error(f"Duplicate recipe id: {recipe_id}")
            recipe_ids.add(recipe_id)
            report.check(isinstance(data.get("type"), str) and data.get("type"),
                         f"Recipe {recipe_id} has no type")
            result = data.get("result")
            result_item = None
            if isinstance(result, dict):
                result_item = result.get("id", result.get("item"))
                count = result.get("count", 1)
                report.check(isinstance(count, int) and not isinstance(count, bool) and count > 0,
                             f"Recipe {recipe_id} has invalid result count {count!r}")
            elif isinstance(result, str):
                result_item = result
            elif not str(data.get("type", "")).startswith(f"{NAMESPACE}:"):
                # Custom mod recipes (e.g. pool refund / repair) compute their output at runtime.
                report.error(f"Recipe {recipe_id} has no result")
            if isinstance(result_item, str):
                check_item_ref(result_item, f"Recipe {recipe_id} result", model=True)
            elif result is not None:
                report.error(f"Recipe {recipe_id} result has no item id")

            if data.get("type") == "minecraft:crafting_shaped":
                pattern = data.get("pattern")
                key = data.get("key")
                if not isinstance(pattern, list) or not pattern or not all(isinstance(row, str) for row in pattern):
                    report.error(f"Recipe {recipe_id} has an invalid shaped pattern")
                else:
                    width = len(pattern[0])
                    report.check(all(len(row) == width for row in pattern),
                                 f"Recipe {recipe_id} pattern rows have different widths")
                    used = set("".join(pattern)) - {" "}
                    if not isinstance(key, dict):
                        report.error(f"Recipe {recipe_id} has no key object")
                    else:
                        missing = used - set(key)
                        unused = set(key) - used
                        report.check(not missing, f"Recipe {recipe_id} pattern uses missing keys {sorted(missing)}")
                        report.check(not unused, f"Recipe {recipe_id} declares unused keys {sorted(unused)}")
                        for symbol, ingredient in key.items():
                            report.check(isinstance(ingredient, dict) or isinstance(ingredient, list)
                                         or isinstance(ingredient, str),
                                         f"Recipe {recipe_id} key {symbol} has invalid ingredient")
            refs: set[str] = set()
            walk_item_ids(data, refs)
            if isinstance(result_item, str) and result_item.startswith(f"{NAMESPACE}:"):
                refs.add(result_item)
            for item_id in refs:
                check_item_ref(item_id, f"Recipe {recipe_id}", model=True)

    # ---------- Advancements ----------
    advancement_dir = None
    for name in ("advancement", "advancements"):
        candidate = resources / "data" / NAMESPACE / name
        if candidate.is_dir():
            advancement_dir = candidate
            break
    if advancement_dir is None:
        report.error(f"Missing advancement directory under {resources / 'data' / NAMESPACE}")
    else:
        for path in json_files(advancement_dir):
            data = load_json(path, report)
            if not isinstance(data, dict):
                report.error(f"Advancement is not an object: {path}")
                continue
            counts["advancements"] += 1
            criteria = data.get("criteria")
            report.check(isinstance(criteria, dict) and bool(criteria),
                         f"Advancement {path.name} needs non-empty criteria")
            rewards = data.get("rewards", {})
            if not isinstance(rewards, dict):
                report.error(f"Advancement {path.name} rewards must be an object")
                continue
            recipes = rewards.get("recipes", []) or []
            if not isinstance(recipes, list):
                report.error(f"Advancement {path.name} rewards.recipes must be a list")
                continue
            for recipe_id in recipes:
                if isinstance(recipe_id, str) and recipe_id.startswith(f"{NAMESPACE}:"):
                    report.check(recipe_id in recipe_ids,
                                 f"Advancement {path.name} unlocks missing recipe {recipe_id}")

    # ---------- Language files and sounds ----------
    if lang_dir.is_dir():
        lang_files = {path.name: path for path in json_files(lang_dir)}
        base_keys = set()
        for name, path in lang_files.items():
            data = load_json(path, report)
            if not isinstance(data, dict):
                report.error(f"Language file is not an object: {path}")
                continue
            if name == "en_us.json":
                base_keys = set(data.keys())
            for key, value in data.items():
                report.check(isinstance(value, str) and value != "",
                             f"Language {name} key {key} has an empty value")
        for name, path in lang_files.items():
            if name == "en_us.json":
                continue
            data = load_json(path, Report())
            if isinstance(data, dict):
                missing = base_keys - set(data)
                extra = set(data) - base_keys
                check = report.check if strict_lang else report.warn
                check(not missing, f"Language {name} is missing {len(missing)} keys from en_us: {sorted(missing)[:5]}")
                check(not extra, f"Language {name} has {len(extra)} extra keys not in en_us: {sorted(extra)[:5]}")
    else:
        report.error(f"Missing language directory: {lang_dir}")

    sounds_json = assets / "sounds.json"
    if sounds_json.is_file():
        sounds = load_json(sounds_json, report)
        if isinstance(sounds, dict):
            for event, info in sounds.items():
                entries = info.get("sounds", []) if isinstance(info, dict) else []
                for entry in entries:
                    name = entry if isinstance(entry, str) else entry.get("name") if isinstance(entry, dict) else None
                    if isinstance(name, str) and name.startswith(f"{NAMESPACE}:"):
                        sound_path = assets / "sounds" / (name.split(":", 1)[1] + ".ogg")
                        report.check(sound_path.is_file(),
                                     f"Sound event {event} references missing file {sound_path}")

    # ---------- Expedition auxiliary assets ----------
    exp_lang_dir = expedition_root / "assets" / NAMESPACE / "lang"
    for path in json_files(exp_lang_dir):
        data = load_json(path, report)
        if not isinstance(data, dict):
            report.error(f"Expedition language file is not an object: {path}")
    return counts


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("root", nargs="?", type=Path, default=Path.cwd(),
                        help="project root containing src/main/resources (default: current directory)")
    parser.add_argument("--quiet", action="store_true", help="only print errors and the final summary")
    parser.add_argument("--strict-lang", action="store_true",
                        help="treat missing/extra translation keys in non-English languages as errors")
    args = parser.parse_args()
    root = args.root.resolve()
    if not (root / "src" / "main" / "resources").is_dir():
        parser.exit(2, f"Not a GyTrinket project root (missing src/main/resources): {root}\n")
    report = Report()
    try:
        counts = check_project(root, report, strict_lang=args.strict_lang)
    except OSError as error:
        parser.exit(2, f"Data integrity check failed to read files: {error}\n")
    if report.warnings:
        limit = 20
        for message in report.warnings[:limit]:
            print(f"WARNING: {message}", file=sys.stderr)
        if len(report.warnings) > limit:
            print(f"... and {len(report.warnings) - limit} more warnings", file=sys.stderr)
    if report.errors:
        limit = 80
        for message in report.errors[:limit]:
            print(f"ERROR: {message}", file=sys.stderr)
        if len(report.errors) > limit:
            print(f"... and {len(report.errors) - limit} more errors", file=sys.stderr)
        print(f"data-integrity FAILED for {root.name}: {len(report.errors)} errors, "
              f"{len(report.warnings)} warnings / {report.checks} checks", file=sys.stderr)
        return 1
    if not args.quiet:
        print(f"data-integrity OK for {root.name}: {report.checks} checks, "
              f"{counts['definitions']} item definitions, {counts['recipes']} recipes, "
              f"{counts['advancements']} advancements, {counts['lang_keys']} language keys"
              + (f" ({len(report.warnings)} warnings)" if report.warnings else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
