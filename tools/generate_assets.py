# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Regenerate the mod's original pixel-art assets and small JSON data files."""
from pathlib import Path
import json
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
RESOURCES = ROOT / "src" / "main" / "resources"
ASSETS = RESOURCES / "assets" / "bigchickendrone"
DATA = RESOURCES / "data" / "bigchickendrone" / "recipes"


def save_json(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def drone_icon(name, body, accent):
    image = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    for x, y in ((5, 5), (24, 5), (5, 24), (24, 24)):
        draw.line((x - 2, y, x + 2, y), fill=(*accent, 255), width=1)
        draw.line((x, y - 2, x, y + 2), fill=(*accent, 255), width=1)
        draw.rectangle((x - 1, y - 1, x + 1, y + 1), fill=(38, 43, 48, 255))
    draw.line((6, 6, 13, 13), fill=(*body, 255), width=2)
    draw.line((25, 6, 18, 13), fill=(*body, 255), width=2)
    draw.line((6, 25, 13, 18), fill=(*body, 255), width=2)
    draw.line((25, 25, 18, 18), fill=(*body, 255), width=2)
    draw.rounded_rectangle((11, 11, 20, 20), 2, fill=(*body, 255))
    draw.rectangle((13, 10, 18, 12), fill=(*accent, 255))
    draw.rectangle((14, 18, 17, 21), fill=(31, 45, 52, 255))
    draw.point((15, 19), fill=(85, 225, 255, 255))
    image.save(ASSETS / "textures" / "item" / f"{name}.png")


def simple_icon(name, kind):
    image = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    if kind == "remote":
        draw.rounded_rectangle((7, 5, 24, 27), 3, fill=(47, 54, 60, 255), outline=(127, 140, 149, 255))
        draw.rectangle((10, 10, 21, 15), fill=(34, 125, 141, 255))
        draw.rectangle((11, 11, 16, 12), fill=(108, 223, 217, 255))
        for x in (11, 20):
            draw.ellipse((x - 2, 18, x + 2, 22), fill=(24, 27, 31, 255), outline=(156, 164, 166, 255))
        draw.line((9, 6, 7, 1), fill=(169, 178, 180, 255))
        draw.line((22, 6, 25, 1), fill=(169, 178, 180, 255))
    elif kind in ("battery", "advanced_battery"):
        color = (43, 174, 154, 255) if kind == "battery" else (184, 125, 227, 255)
        draw.rounded_rectangle((8, 6, 23, 27), 2, fill=(43, 48, 53, 255), outline=color)
        draw.rectangle((12, 3, 19, 6), fill=(161, 168, 172, 255))
        for y in (10, 15, 20):
            draw.rectangle((12, y, 19, y + 2), fill=color)
    else:
        draw.line((7, 24, 23, 8), fill=(187, 192, 195, 255), width=4)
        draw.line((8, 25, 24, 9), fill=(67, 77, 84, 255), width=1)
        draw.rectangle((5, 21, 10, 26), fill=(184, 119, 54, 255))
        color = (67, 197, 175, 255) if kind == "repair" else (190, 125, 227, 255)
        draw.polygon([(19, 6), (22, 3), (28, 8), (25, 12)], fill=color)
    image.save(ASSETS / "textures" / "item" / f"{name}.png")


for folder in (ASSETS / "textures" / "item", DATA):
    folder.mkdir(parents=True, exist_ok=True)

drone_icon("mini_drone", (169, 184, 188), (84, 210, 200))
drone_icon("air_drone", (87, 117, 139), (91, 202, 229))
drone_icon("mavic_drone", (53, 58, 67), (192, 149, 225))
for item in ("drone_remote_control",):
    simple_icon(item, "remote")
for item in ("drone_battery", "advanced_battery"):
    simple_icon(item, item)
simple_icon("drone_repair_kit", "repair")
simple_icon("advanced_repair_kit", "advanced_repair")
for item in ("mini_drone_item", "air_drone_item", "mavic_drone_item", "drone_remote_control",
             "drone_repair_kit", "advanced_repair_kit", "drone_battery", "advanced_battery"):
    texture = item.removesuffix("_item")
    save_json(ASSETS / "models" / "item" / f"{item}.json", {
        "parent": "minecraft:item/generated", "textures": {"layer0": f"bigchickendrone:item/{texture}"}
    })

texture = Image.new("RGBA", (64, 32), (0, 0, 0, 0))
draw = ImageDraw.Draw(texture)
draw.rectangle((0, 0, 23, 9), fill=(72, 84, 92, 255))
draw.rectangle((0, 0, 7, 4), fill=(101, 116, 122, 255))
draw.rectangle((8, 7, 15, 11), fill=(47, 56, 62, 255))
draw.rectangle((0, 16, 23, 18), fill=(86, 99, 105, 255))
draw.rectangle((0, 20, 1, 22), fill=(45, 51, 55, 255))
draw.rectangle((0, 23, 11, 23), fill=(37, 43, 48, 255))
draw.rectangle((0, 26, 11, 26), fill=(66, 175, 182, 255))
draw.rectangle((8, 12, 8, 12), fill=(104, 232, 241, 255))
texture.save(ASSETS / "textures" / "entity" / "drone.png")


def shaped(name, result, pattern, key):
    save_json(DATA / f"{name}.json", {
        "type": "minecraft:crafting_shaped", "category": "equipment", "pattern": pattern,
        "key": {k: {"item": v} for k, v in key.items()},
        "result": {"item": f"bigchickendrone:{result}"}, "show_notification": True
    })


shaped("drone_remote_control", "drone_remote_control", ["IRI", "RCR", "IRI"],
       {"I": "minecraft:iron_ingot", "R": "minecraft:redstone", "C": "minecraft:copper_ingot"})
shaped("drone_battery", "drone_battery", [" C ", "RGR", " C "],
       {"C": "minecraft:copper_ingot", "R": "minecraft:redstone", "G": "minecraft:gold_ingot"})
shaped("advanced_battery", "advanced_battery", ["GDG", "DBD", "GDG"],
       {"G": "minecraft:gold_ingot", "D": "minecraft:diamond", "B": "bigchickendrone:drone_battery"})
shaped("drone_repair_kit", "drone_repair_kit", [" I ", "IRI", " C "],
       {"I": "minecraft:iron_ingot", "R": "minecraft:redstone", "C": "minecraft:copper_ingot"})
shaped("advanced_repair_kit", "advanced_repair_kit", ["DED", "EKE", "DED"],
       {"D": "minecraft:diamond", "E": "minecraft:ender_pearl", "K": "bigchickendrone:drone_repair_kit"})
shaped("mini_drone_item", "mini_drone_item", ["CIC", "RBR", "CIC"],
       {"C": "minecraft:copper_ingot", "I": "minecraft:iron_ingot", "R": "minecraft:redstone",
        "B": "bigchickendrone:drone_battery"})
shaped("air_drone_item", "air_drone_item", ["CDC", "RMR", "CBC"],
       {"C": "minecraft:copper_ingot", "D": "minecraft:diamond", "R": "minecraft:redstone",
        "M": "bigchickendrone:mini_drone_item", "B": "bigchickendrone:drone_battery"})
shaped("mavic_drone_item", "mavic_drone_item", ["OEO", "DAD", "OBO"],
       {"O": "minecraft:obsidian", "E": "minecraft:ender_eye", "D": "minecraft:diamond",
        "A": "bigchickendrone:air_drone_item", "B": "bigchickendrone:advanced_battery"})
print("Generated 8 item icons, 8 item models, 8 recipes and the entity texture.")
