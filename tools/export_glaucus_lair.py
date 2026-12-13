"""Convert a Blockbench arena (1 unit/block, X/Z centred on block 0) to the mod template.

Run from the project root:
python src/tools/export_glaucus_lair.py E:/blockbench/Glaucus/Glaucus_Lair.bbmodel
"""
import argparse
import gzip
import json
import struct
from pathlib import Path

TARGET = Path(__file__).resolve().parents[1] / "main/resources/data/gytrinket/structure/glaucus_lair.bin"
EXTENT, BOTTOM, TOP = 108, -5, 64
WIDTH, HEIGHT = EXTENT * 2 + 1, TOP - BOTTOM + 1
SKIP = 255
BEACON = "gytrinket:glaucus_summon_beacon"
AIR = "minecraft:air"


def index(x, y, z):
    return ((x + EXTENT) * WIDTH + z + EXTENT) * HEIGHT + y - BOTTOM


def coordinate(v):
    if round(v) != v:
        raise ValueError(f"Coordinate off block grid: {v}")
    return int(v)


def convert(model):
    palette = [AIR]
    data = bytearray([SKIP]) * (WIDTH * WIDTH * HEIGHT)
    for part in model.get("groups", []) + model["elements"]:
        if any(part.get("rotation", [])) or part.get("inflate", 0) or not part.get("export", True):
            raise ValueError(f"Unsupported transform or excluded part: {part['name']}")
    for cube in model["elements"]:
        if cube.get("type", "cube") != "cube":
            raise ValueError("Only axis-aligned cubes can be placed")
        textures = {face.get("texture") for face in cube["faces"].values()} - {None}
        if len(textures) != 1:
            raise ValueError(f"Expected one block texture on {cube['name']}")
        name = Path(model["textures"][int(textures.pop())]["name"]).stem
        state = BEACON if name == "glaucus_summon_beacon" else "minecraft:" + name
        x0, y0, z0 = cube["from"]
        x1, y1, z1 = cube["to"]
        if name.endswith("_slab"):
            if y1 - y0 != .5:
                raise ValueError("Expected bottom slab of height 0.5")
            state += "[type=bottom]"
            y1 += .5
        x0, x1, z0, z1 = [coordinate(v + .5) for v in (x0, x1, z0, z1)]
        y0, y1 = coordinate(y0), coordinate(y1)
        if not (-EXTENT <= x0 < x1 <= EXTENT + 1 and -EXTENT <= z0 < z1 <= EXTENT + 1
                and BOTTOM <= y0 < y1 <= TOP + 1):
            raise ValueError(f"Cube outside arena: {cube['name']}")
        if state not in palette:
            palette.append(state)
        material = palette.index(state)
        if material >= SKIP:
            raise ValueError("Too many materials")
        for x in range(x0, x1):
            for z in range(z0, z1):
                for y in range(y0, y1):
                    i = index(x, y, z)
                    if data[i] != SKIP:
                        raise ValueError(f"Overlapping blocks at {(x, y, z)}")
                    data[i] = material

    # Preserve terrain below each column and clear obstructions above its surface.
    for x in range(-EXTENT, EXTENT + 1):
        for z in range(-EXTENT, EXTENT + 1):
            base = index(x, BOTTOM, z)
            if x*x + z*z <= 100**2 and data[index(x, 0, z)] == SKIP:
                raise ValueError(f"Missing deck at {(x, z)}")
            occupied = False
            for i in range(base, base + HEIGHT):
                if data[i] != SKIP:
                    occupied = True
                elif occupied:
                    data[i] = 0

    beacon = palette.index(BEACON)
    if data.count(beacon) != 1 or data[index(0, 2, 0)] != beacon:
        raise ValueError("Exactly one summon beacon required at (0,2,0)")
    header = struct.pack(">4sBbbB", b"GLA1", EXTENT, BOTTOM, TOP, len(palette))
    for state in palette:
        encoded = state.encode("ascii")
        header += struct.pack(">H", len(encoded)) + encoded
    print(f"{len(palette)} states, {len(data)-data.count(SKIP)-data.count(0)} blocks")
    return gzip.compress(header + data, mtime=0)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("--output", type=Path, default=TARGET)
    args = parser.parse_args()
    args.output.write_bytes(convert(json.loads(args.model.read_text(encoding="utf-8-sig"))))
