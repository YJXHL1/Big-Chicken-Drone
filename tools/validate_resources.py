# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Validate shipped JSON, item models and texture references without Minecraft."""
from pathlib import Path
import json
import sys

ROOT = Path(__file__).resolve().parents[1]
RESOURCES = ROOT / "src" / "main" / "resources"
ASSETS = RESOURCES / "assets" / "bigchickendrone"
errors = []
count = 0
for path in RESOURCES.rglob("*.json"):
    count += 1
    try:
        json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        errors.append(f"{path.relative_to(ROOT)}: {error}")
for path in (ASSETS / "models" / "item").glob("*.json"):
    model = json.loads(path.read_text(encoding="utf-8"))
    for texture in model.get("textures", {}).values():
        if not texture.startswith("bigchickendrone:"):
            continue
        texture_path = ASSETS / "textures" / (texture.split(":", 1)[1] + ".png")
        if not texture_path.is_file():
            errors.append(f"Missing texture {texture_path.relative_to(ROOT)}")
for path in (RESOURCES / "data" / "bigchickendrone" / "recipes").glob("*.json"):
    recipe = json.loads(path.read_text(encoding="utf-8"))
    if not recipe.get("result", {}).get("item"):
        errors.append(f"Recipe has no result: {path.relative_to(ROOT)}")
    count += 1
for series in ("mini", "air", "mavic"):
    mesh_dir = ASSETS / "models" / "mesh"
    palette = json.loads((mesh_dir / f"{series}.materials.json").read_text(encoding="utf-8"))
    metadata = json.loads((mesh_dir / f"{series}.rotors.json").read_text(encoding="utf-8"))
    if len(metadata.get("rotors", [])) != 4:
        errors.append(f"{series}: expected exactly four model-authored rotors")
    for index, rotor in enumerate(metadata.get("rotors", [])):
        if rotor.get("direction") not in (-1, 1) or len(rotor.get("center", [])) != 3:
            errors.append(f"{series}: invalid rotor metadata at index {index}")
        rotor_path = mesh_dir / f"{series}_rotor_{index}.obj"
        if not rotor_path.is_file():
            errors.append(f"Missing rotor mesh {rotor_path.relative_to(ROOT)}")
            continue
        vertices = [tuple(map(float, line.split()[1:4]))
                    for line in rotor_path.read_text(encoding="utf-8-sig").splitlines()
                    if line.startswith("v ")]
        radius = float(rotor.get("radius", 0))
        if not vertices:
            errors.append(f"Rotor has no vertices: {rotor_path.relative_to(ROOT)}")
        else:
            horizontal = [(v[0] ** 2 + v[2] ** 2) ** .5 for v in vertices]
            # A rotor OBJ must be pivot-local. World-space exports put the entire mesh
            # one motor offset away and make it orbit/fly away when animated in game.
            if min(horizontal) > .12 or max(horizontal) > radius * 1.08:
                errors.append(f"Rotor is not centred on its motor pivot: {rotor_path.relative_to(ROOT)}")
            if max(abs(v[1]) for v in vertices) > .16:
                errors.append(f"Rotor has an invalid vertical pivot: {rotor_path.relative_to(ROOT)}")
    for path in [mesh_dir / f"{series}.obj"] + [mesh_dir / f"{series}_rotor_{i}.obj" for i in range(4)]:
        if not path.is_file():
            continue
        text = path.read_text(encoding="utf-8")
        if "f " not in text:
            errors.append(f"Empty mesh {path.relative_to(ROOT)}")
        for line in text.splitlines():
            if line.startswith("usemtl "):
                material = line.split(maxsplit=1)[1].replace("_", " ")
                if material not in palette:
                    errors.append(f"Missing colour {material} for {path.relative_to(ROOT)}")
if errors:
    print("\n".join(errors), file=sys.stderr)
    raise SystemExit(1)
print(f"Validated {count} JSON/data files and every item texture reference.")
