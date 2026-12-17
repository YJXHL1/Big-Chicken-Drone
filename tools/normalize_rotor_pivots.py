# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Convert existing world-space rotor OBJ exports into pivot-local coordinates."""
from pathlib import Path
import json

ROOT = Path(__file__).resolve().parents[1]
MESH = ROOT / 'src/main/resources/assets/bigchickendrone/models/mesh'
for series in ('mini', 'air', 'mavic'):
    metadata = json.loads((MESH / f'{series}.rotors.json').read_text(encoding='utf-8'))
    for index, rotor in enumerate(metadata['rotors']):
        path = MESH / f'{series}_rotor_{index}.obj'
        center = rotor['center']
        result = []
        for line in path.read_text(encoding='utf-8-sig').splitlines():
            if line.startswith('v '):
                parts = line.split()
                values = [float(parts[i + 1]) - center[i] for i in range(3)]
                line = 'v ' + ' '.join(f'{value:.8f}' for value in values)
            result.append(line)
        path.write_text('\n'.join(result) + '\n', encoding='utf-8', newline='\n')
        print(f'Pivot-local rotor: {path.name}')
