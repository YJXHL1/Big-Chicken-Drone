# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Create a disposable flat test world for client media verification."""
import gzip, struct, io
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
WORLD = ROOT/'run'/'saves'/'BCD_Camera_Test'

def tag(kind,name,payload):
    n=name.encode(); return bytes([kind])+struct.pack('>H',len(n))+n+payload

def string(s):
    b=s.encode(); return struct.pack('>H',len(b))+b

def compound(entries): return b''.join(entries)+b'\0'
def i32(v): return struct.pack('>i',v)
def i64(v): return struct.pack('>q',v)
def i8(v): return struct.pack('>b',v)
def f32(v): return struct.pack('>f',v)
def d64(v): return struct.pack('>d',v)
def list_of(kind,values): return bytes([kind])+i32(len(values))+b''.join(values)

def dimensions():
    overworld=compound([
        tag(1,'piglin_safe',i8(0)),tag(1,'natural',i8(1)),tag(5,'ambient_light',f32(0)),
        tag(1,'has_skylight',i8(1)),tag(1,'has_ceiling',i8(0)),tag(1,'ultrawarm',i8(0)),
        tag(1,'has_raids',i8(1)),tag(3,'logical_height',i32(384)),tag(3,'min_y',i32(-64)),tag(3,'height',i32(384)),
        tag(1,'bed_works',i8(1)),tag(1,'respawn_anchor_works',i8(0)),tag(1,'coordinate_scale',d64(1)),
        tag(8,'infiniburn',string('#minecraft:infiniburn_overworld')),tag(8,'effects',string('minecraft:overworld')),
        tag(8,'fixed_time',i64(6000)),tag(10,'monster_spawn_block_light_limit',compound([tag(3,'type',i32(0)),tag(3,'value',i32(0))])),
        tag(3,'monster_spawn_light_level',i32(0))])
    return tag(10,'minecraft:overworld',overworld)

generator=compound([tag(8,'type',string('minecraft:flat')),tag(10,'settings',compound([
    tag(9,'layers',list_of(10,[compound([tag(8,'block',string('minecraft:bedrock')),tag(3,'height',i32(1))]),compound([tag(8,'block',string('minecraft:dirt')),tag(3,'height',i32(2))]),compound([tag(8,'block',string('minecraft:grass_block')),tag(3,'height',i32(1))])])),
    tag(8,'biome',string('minecraft:plains')),tag(10,'features',compound([])),tag(10,'lakes',compound([])),tag(10,'structure_overrides',compound([]))]))])
world_gen=compound([tag(8,'type',string('minecraft:overworld')),tag(10,'generator',generator)])
data=compound([
    tag(10,'Data',compound([
        tag(3,'DataVersion',i32(3465)),tag(3,'version',i32(19133)),tag(8,'Version',compound([tag(8,'Name',string('1.20.1')),tag(3,'Id',i32(3465)),tag(1,'Snapshot',i8(0))])),
        tag(8,'LevelName',string('BCD Camera Test')),tag(3,'GameType',i32(1)),tag(1,'allowCommands',i8(1)),
        tag(1,'hardcore',i8(0)),tag(1,'Difficulty',i8(0)),tag(1,'DifficultyLocked',i8(1)),
        tag(3,'SpawnX',i32(0)),tag(3,'SpawnY',i32(5)),tag(3,'SpawnZ',i32(0)),
        tag(4,'Time',i64(6000)),tag(4,'DayTime',i64(6000)),tag(1,'raining',i8(0)),tag(1,'thundering',i8(0)),
        tag(10,'WorldGenSettings',compound([tag(4,'seed',i64(1)),tag(1,'generate_features',i8(0)),tag(10,'dimensions',dimensions())])),
        tag(10,'GameRules',compound([tag(8,'doDaylightCycle',string('false')),tag(8,'doWeatherCycle',string('false')),tag(8,'doMobSpawning',string('false'))]))
    ]))])
WORLD.mkdir(parents=True,exist_ok=True)
known_good = ROOT/'run'/'world'/'level.dat'
if known_good.is_file():
    import shutil
    shutil.copyfile(known_good, WORLD/'level.dat')
else:
    with gzip.open(WORLD/'level.dat','wb') as f: f.write(data)
print(WORLD)
