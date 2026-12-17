# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Create a minimal, air-only Minecraft structure NBT for the GameTest suite."""
from pathlib import Path
import gzip
import struct

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "src" / "main" / "resources" / "data" / "bigchickendrone" / "structures" / "empty.nbt"


def payload(name, tag_type, data):
    return bytes([tag_type]) + struct.pack(">H", len(name)) + name.encode() + data


def tag_int(name, value):
    return payload(name, 3, struct.pack(">i", value))


def tag_string(name, value):
    return payload(name, 8, struct.pack(">H", len(value)) + value.encode())


def tag_list(name, item_type, items):
    return payload(name, 9, bytes([item_type]) + struct.pack(">i", len(items)) + b"".join(items))


def compound(items):
    return b"".join(items) + b"\0"


blocks = []
for y in range(7):
    for z in range(10):
        for x in range(10):
            position = tag_list("pos", 3, [struct.pack(">i", value) for value in (x, y, z)])
            blocks.append(compound([position, tag_int("state", 0)]))
palette = compound([tag_string("Name", "minecraft:air")])
root = compound([
    tag_int("DataVersion", 3465),
    tag_list("size", 3, [struct.pack(">i", value) for value in (10, 7, 10)]),
    tag_list("entities", 10, []),
    tag_list("blocks", 10, blocks),
    tag_list("palette", 10, [palette]),
])
OUTPUT.parent.mkdir(parents=True, exist_ok=True)
OUTPUT.write_bytes(gzip.compress(payload("", 10, root)))
print(f"Wrote {OUTPUT}")
