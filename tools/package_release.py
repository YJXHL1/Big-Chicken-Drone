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
OUTPUT = ROOT / "release" / f"BigChickenDrone-{VERSION}-source.zip"
include_files = ["build.gradle", "settings.gradle", "gradle.properties", "gradlew", "gradlew.bat",
                 "README.md", "项目说明书.md", "LICENSE.txt", "LICENSE-GPLv3.txt", "LICENSE-FORGE-MDK.txt",
                 "CREDITS.txt", ".gitignore", ".gitattributes"]
with ZipFile(OUTPUT, "w", ZIP_DEFLATED) as archive:
    for name in include_files:
        path = ROOT / name
        if path.is_file():
            archive.write(path, f"BigChickenDrone/{name}")
    for folder in ("src", "gradle", "tools", "assets/blender"):
        for path in (ROOT / folder).rglob("*"):
            if folder == "assets/blender" and path.name in {"mini.blend", "air.blend", "mavic.blend"}:
                continue
            if path.is_file() and not path.name.endswith((".blend1", ".blend2", ".tmp")):
                archive.write(path, Path("BigChickenDrone") / path.relative_to(ROOT))
print(f"Wrote {OUTPUT} ({OUTPUT.stat().st_size} bytes)")
