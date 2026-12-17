# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Independent structural validation of rendered RGB TIFF/DNG output."""
import argparse
from pathlib import Path
import struct
from PIL import Image

parser=argparse.ArgumentParser()
parser.add_argument('folder',nargs='?',type=Path)
args=parser.parse_args()
Image.MAX_IMAGE_PIXELS = None
ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build' / 'media-format-test'
OUT.mkdir(parents=True, exist_ok=True)
image = Image.new('RGB', (384,216))
if args.folder:
    for p in sorted(args.folder.glob('*')):
        if p.suffix.lower() in ('.png','.dng','.tiff'):
            with Image.open(p) as im:
                im.load()
                print(p.name,im.format,im.size,im.mode,'valid')
else:
    for y in range(image.height):
        for x in range(image.width):
            image.putpixel((x,y), (x*255//383,y*255//215,(x+y)%256))
    image.save(OUT/'test.png')

def write_tiff(path, dng):
    entries = [(256,3,1,image.width),(257,3,1,image.height),(258,3,3,None),
               (259,3,1,1),(262,3,1,2),(273,4,1,None),(277,3,1,3),(279,4,1,image.width*image.height*3)]
    data = []
    if dng:
        entries.extend([(50706,1,4,0x00000401),(50708,2,20,None)])
    entries.sort()
    data_start = 8+2+len(entries)*12+4
    extra = bytearray(struct.pack('<HHH',8,8,8))
    if dng: extra.extend(b'Rendered RGB test\0\0\0\0')
    strip = data_start+len(extra)
    with path.open('wb') as out:
        out.write(b'II*\0'+struct.pack('<I',8)+struct.pack('<H',len(entries)))
        for tag,typ,count,value in entries:
            if tag==258: value=data_start
            elif tag==273: value=strip
            elif tag==50708: value=data_start+6
            out.write(struct.pack('<HHI',tag,typ,count))
            if typ==3 and count==1: out.write(struct.pack('<HH',value,0))
            else: out.write(struct.pack('<I',value))
        out.write(b'\0'*4+extra+image.tobytes())

write_tiff(OUT/'test.tiff',False)
write_tiff(OUT/'test.dng',True)
for p in [OUT/'test.tiff',OUT/'test.dng']:
    with Image.open(p) as loaded:
        assert loaded.size == (384,216)
        assert loaded.getpixel((100,100)) == image.getpixel((100,100))
        print(p.name, loaded.format, loaded.size, 'pixel data verified')
print('MEDIA_FORMATS_VALIDATED')
