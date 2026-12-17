# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Package a clean, rebuildable source archive without caches or test worlds."""
import re
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
VERSION = next(line.split("=", 1)[1].strip() for line in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines()
               if line.startswith("mod_version="))
VERSION_PATTERN = re.compile(r"^\d+\.\d+\.\d+-\d{6}$")
if not VERSION_PATTERN.match(VERSION):
    raise SystemExit(f"mod_version '{VERSION}' must follow x.y.z-yymmdd (e.g. 2.5.0-261217)")
OUTPUT_DIR = ROOT / "github-release"
OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
OUTPUT = OUTPUT_DIR / f"BigChickenDrone-{VERSION}-source.zip"
include_files = ["build.gradle", "settings.gradle", "gradle.properties", "gradlew", "gradlew.bat",
                 "README.md", "项目说明书.md", "LICENSE.txt", "LICENSE-GPLv3.txt", "LICENSE-FORGE-MDK.txt",
                 "CREDITS.txt", ".gitignore", ".gitattributes"]
EXCLUDED_DIRS = {"__pycache__", ".gradle", ".idea", ".git", "run", "run-data", "build"}
EXCLUDED_PREFIXES = {"tools/reference"}
EXCLUDED_SUFFIXES = (".blend1", ".blend2", ".tmp", ".pyc", ".pyo", ".log")
with ZipFile(OUTPUT, "w", ZIP_DEFLATED) as archive:
    for name in include_files:
        path = ROOT / name
        if path.is_file():
            archive.write(path, f"BigChickenDrone/{name}")
    for folder in ("src", "gradle", "tools", "assets/blender"):
        for path in (ROOT / folder).rglob("*"):
            relative = path.relative_to(ROOT)
            if any(part in EXCLUDED_DIRS for part in relative.parts):
                continue
            relative_posix = relative.as_posix()
            if any(relative_posix == prefix or relative_posix.startswith(prefix + "/")
                   for prefix in EXCLUDED_PREFIXES):
                continue
            if folder == "assets/blender" and path.name in {"mini.blend", "air.blend", "mavic.blend"}:
                continue
            if path.is_file() and not path.name.endswith(EXCLUDED_SUFFIXES):
                archive.write(path, Path("BigChickenDrone") / relative)
print(f"Wrote {OUTPUT} ({OUTPUT.stat().st_size} bytes)")
