# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

from pathlib import Path

root = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/bigchickendrone/models/mesh'
for path in sorted(root.glob('*_rotor_*.obj')):
    vertices = [tuple(map(float, line.split()[1:4]))
                for line in path.read_text(encoding='utf-8-sig').splitlines()
                if line.startswith('v ')]
    bounds = [(round(min(v[i] for v in vertices), 4), round(max(v[i] for v in vertices), 4))
              for i in range(3)]
    print(path.name, 'bounds=', bounds)
