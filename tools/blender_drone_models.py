# Big Chicken Drone (大鸡无人机) — original build/resource tooling.
# Copyright (C) 2026 YJXHL
# SPDX-License-Identifier: GPL-3.0-only

"""Reference-led, original procedural airframes for Big Chicken Drone 2.2.0.

Run with Blender 5.x (does not interact with an open Blender session):
  blender.exe -b --factory-startup --python tools/blender_drone_models.py

Mini 5 Pro / Air 3S / Mavic 4 Pro reference images are modelling references,
not bundled assets. Geometry and material colours are authored here. Dimensions
are represented in a consistent display scale rather than claimed CAD accuracy.
The editable .blend files contain named parts, collections and parented rotors.
OBJ export excludes rotor blades; <name>.rotors.json drives animated game blades.
"""
from pathlib import Path
import json
import math
import bpy
import bmesh
from mathutils import Vector

ROOT = Path(__file__).resolve().parents[1]
BLEND = ROOT / "assets" / "blender"
OBJ = ROOT / "src" / "main" / "resources" / "assets" / "bigchickendrone" / "models" / "mesh"
BLEND.mkdir(parents=True, exist_ok=True)
OBJ.mkdir(parents=True, exist_ok=True)


def reset_scene():
    bpy.ops.object.select_all(action='SELECT')
    bpy.ops.object.delete(use_global=False)
    for collection in list(bpy.data.collections):
        if collection.name != 'Collection' and collection.users == 0:
            bpy.data.collections.remove(collection)
    # Materials are created once below and intentionally survive scene resets.
    for blocks in (bpy.data.meshes, bpy.data.curves, bpy.data.cameras, bpy.data.lights):
        for block in list(blocks):
            if block.users == 0:
                blocks.remove(block)


def material(name, colour, metallic=0.0, roughness=.45, emission=0):
    value = bpy.data.materials.new(name)
    value.diffuse_color = (*colour, 1)
    value.use_nodes = True
    shader = value.node_tree.nodes.get('Principled BSDF')
    shader.inputs['Base Color'].default_value = (*colour, 1)
    shader.inputs['Metallic'].default_value = metallic
    shader.inputs['Roughness'].default_value = roughness
    if emission:
        shader.inputs['Emission Color'].default_value = (*colour, 1)
        shader.inputs['Emission Strength'].default_value = emission
    return value


M = {
    'mini shell': material('mini shell', (.61, .64, .64), .20, .34),
    'air shell': material('air shell', (.34, .37, .39), .28, .36),
    'mavic shell': material('mavic shell', (.24, .27, .29), .35, .32),
    'shell edge': material('shell edge', (.19, .22, .24), .38, .34),
    'dark': material('dark', (.035, .044, .050), .25, .38),
    'rubber': material('rubber', (.018, .023, .027), .0, .78),
    'metal': material('metal', (.19, .22, .24), .78, .25),
    'silver': material('silver', (.43, .47, .49), .82, .22),
    'glass': material('glass', (.012, .063, .080), .72, .10),
    'lens': material('lens', (.009, .028, .036), .55, .065),
    'sensor ring': material('sensor ring', (.09, .11, .12), .68, .22),
    'carbon': material('carbon', (.012, .016, .020), .04, .58),
    'prop tip': material('prop tip', (.86, .24, .025), .05, .45),
    'marking': material('marking', (.67, .72, .72), .15, .45),
    'vent': material('vent', (.009, .014, .018), .0, .68),
    'red': material('red', (.52, .012, .006), .1, .30, .35),
    'green': material('green', (.015, .30, .055), .1, .32, .3),
}
CURRENT_COLLECTION = None


def collection(name):
    global CURRENT_COLLECTION
    result = bpy.data.collections.new(name)
    bpy.context.scene.collection.children.link(result)
    CURRENT_COLLECTION = result
    return result


def move_to_collection(obj):
    if CURRENT_COLLECTION:
        for old in list(obj.users_collection):
            old.objects.unlink(obj)
        CURRENT_COLLECTION.objects.link(obj)
    return obj


def mesh_object(name, vertices, faces, mat, smooth=True):
    mesh = bpy.data.meshes.new(name + '_mesh')
    mesh.from_pydata(vertices, [], faces)
    mesh.update()
    bm = bmesh.new()
    bm.from_mesh(mesh)
    bmesh.ops.recalc_face_normals(bm, faces=list(bm.faces))
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new(name, mesh)
    (CURRENT_COLLECTION or bpy.context.scene.collection).objects.link(obj)
    if mat:
        mesh.materials.append(mat)
    for polygon in mesh.polygons:
        polygon.use_smooth = smooth
    return obj


def bevel(obj, width=.012, segments=3):
    mod = obj.modifiers.new('Manufactured edge radii', 'BEVEL')
    mod.width = width
    mod.segments = segments
    mod = obj.modifiers.new('Weighted surface normals', 'WEIGHTED_NORMAL')
    mod.keep_sharp = True
    return obj


def cube(name, loc, dims, mat, radius=.015, rotation=None):
    bpy.ops.mesh.primitive_cube_add(size=1, location=loc)
    obj = move_to_collection(bpy.context.object)
    obj.name = name
    obj.scale = dims
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    if rotation:
        obj.rotation_euler = rotation
    obj.data.materials.append(mat)
    if radius:
        bevel(obj, radius)
    return obj


def cylinder(name, loc, radius, depth, mat, direction=(0, 0, 1), vertices=40, edge=.005):
    bpy.ops.mesh.primitive_cylinder_add(vertices=vertices, radius=radius, depth=depth, location=loc)
    obj = move_to_collection(bpy.context.object)
    obj.name = name
    obj.rotation_euler = Vector(direction).to_track_quat('Z', 'Y').to_euler()
    obj.data.materials.append(mat)
    for polygon in obj.data.polygons:
        polygon.use_smooth = len(polygon.vertices) == 4
    if edge:
        bevel(obj, edge, 2)
    return obj


def sphere(name, loc, scale, mat):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=28, ring_count=16, radius=1, location=loc)
    obj = move_to_collection(bpy.context.object)
    obj.name = name
    obj.scale = scale
    bpy.ops.object.transform_apply(location=False, rotation=False, scale=True)
    obj.data.materials.append(mat)
    for polygon in obj.data.polygons:
        polygon.use_smooth = True
    return obj


def torus(name, loc, major, minor, mat, direction=(0, 0, 1)):
    bpy.ops.mesh.primitive_torus_add(major_segments=40, minor_segments=8,
        location=loc, major_radius=major, minor_radius=minor)
    obj = move_to_collection(bpy.context.object)
    obj.name = name
    obj.rotation_euler = Vector(direction).to_track_quat('Z', 'Y').to_euler()
    obj.data.materials.append(mat)
    for polygon in obj.data.polygons:
        polygon.use_smooth = True
    return obj


def beam(name, start, end, width, depth, mat, edge=.01):
    start, end = Vector(start), Vector(end)
    obj = cube(name, (start + end) / 2, (width, depth, (end - start).length), mat, edge)
    obj.rotation_euler = (end - start).to_track_quat('Z', 'Y').to_euler()
    return obj


def hull(name, sections, mat, sides=32, exponent=3.4):
    """Rounded superellipse sections, with independently shaped nose and tail."""
    vertices = []
    for y, width, low, high in sections:
        for index in range(sides):
            angle = 2 * math.pi * index / sides
            c, s = math.cos(angle), math.sin(angle)
            x = width * math.copysign(abs(c) ** (2 / exponent), c)
            z = (low + high) / 2 + (high - low) / 2 * math.copysign(abs(s) ** (2 / exponent), s)
            vertices.append((x, y, z))
    faces = [tuple(range(sides - 1, -1, -1))]
    for ring in range(len(sections) - 1):
        for index in range(sides):
            nxt = (index + 1) % sides
            a, b = ring * sides + index, ring * sides + nxt
            faces.append((a, b, b + sides, a + sides))
    faces.append(tuple((len(sections) - 1) * sides + i for i in range(sides)))
    return mesh_object(name, vertices, faces, mat)


def arm(name, start, elbow, end, widths, mat):
    """Tapered octagonal arm; the centreline and thickness are not a plain cube."""
    vertices = []
    points = [Vector(start), Vector(elbow), Vector(end)]
    for index, point in enumerate(points):
        direction = points[min(index + 1, 2)] - points[max(0, index - 1)]
        side = Vector((-direction.y, direction.x, 0)).normalized()
        up = direction.normalized().cross(side).normalized()
        if up.z < 0:
            up = -up
        width, height = widths[index]
        for corner in range(8):
            angle = 2 * math.pi * corner / 8 + math.pi / 8
            p = point + side * (math.cos(angle) * width / 2) + up * (math.sin(angle) * height / 2)
            vertices.append(tuple(p))
    faces = [tuple(range(7, -1, -1))]
    for ring in range(2):
        for corner in range(8):
            nxt = (corner + 1) % 8
            faces.append((ring * 8 + corner, ring * 8 + nxt, ring * 8 + nxt + 8, ring * 8 + corner + 8))
    faces.append(tuple(16 + i for i in range(8)))
    obj = mesh_object(name, vertices, faces, mat)
    bevel(obj, .008, 2)
    return obj


def screw(name, loc, direction=(0, 0, 1), radius=.015):
    cylinder(name, loc, radius, .009, M['metal'], direction, vertices=16, edge=.002)
    shifted = Vector(loc) + Vector(direction).normalized() * .005
    return cylinder(name + '_socket', shifted, radius * .43, .003, M['vent'], direction, vertices=6, edge=0)


def optical_sensor(name, loc, radius=.052, direction=(0, -1, 0), mat=None):
    direction = Vector(direction).normalized()
    loc = Vector(loc)
    cylinder(name + '_bezel', loc, radius * 1.26, .029, M['dark'], direction, edge=.005)
    torus(name + '_ring', loc + direction * .017, radius, radius * .12, M['sensor ring'], direction)
    cylinder(name + '_glass', loc + direction * .018, radius * .88, .012,
             mat or M['glass'], direction, edge=.004)
    sphere(name + '_coating', loc + direction * .025, (radius * .32,) * 3, M['glass'])


def camera_lens(name, x, y, z, width, height, square=False):
    if square:
        cube(name + '_surround', (x, y, z), (width * 1.29, .052, height * 1.29), M['metal'], .025)
        cube(name + '_black_mask', (x, y - .032, z), (width * 1.12, .018, height * 1.12), M['rubber'], .022)
        cube(name + '_front_glass', (x, y - .044, z), (width, .012, height), M['glass'], .018)
        cube(name + '_inner_optics', (x, y - .051, z), (width * .58, .004, height * .58), M['lens'], .012)
    else:
        optical_sensor(name, (x, y, z), min(width, height) / 2, (0, -1, 0), M['lens'])


def motor_and_rotor(series, label, x, y, z, radius, size, direction):
    collection('03_Motors')
    r = size
    cylinder(label + '_arm_end', (x, y, z - .055), r * 1.28, .105, M['shell edge'], edge=.017)
    cylinder(label + '_stator', (x, y, z + .006), r, .105, M['dark'], edge=.008)
    cylinder(label + '_lower_ring', (x, y, z - .032), r * 1.04, .022, M['metal'], edge=.003)
    cylinder(label + '_bell', (x, y, z + .068), r * .94, .068, M['dark'], edge=.009)
    torus(label + '_bell_trim', (x, y, z + .080), r * .94, .008, M['silver'])
    for index in range(10):
        angle = index * math.tau / 10
        cube(label + '_cooling_slot', (x + math.cos(angle) * r * .935,
             y + math.sin(angle) * r * .935, z + .022), (.016, .012, .043), M['vent'], .003,
             (0, 0, angle))
    prop_z = z + .125
    cylinder(label + '_shaft', (x, y, prop_z - .019), r * .25, .043, M['silver'], edge=.003)
    collection('04_Animated_rotors')
    pivot = bpy.data.objects.new(label + '_ROTOR_PIVOT', None)
    CURRENT_COLLECTION.objects.link(pivot)
    pivot.location = (x, y, prop_z)
    pivot.empty_display_type = 'CIRCLE'
    pivot.empty_display_size = .15
    pivot['rotor_direction'] = direction
    vertices, faces, tip_faces = [], [], []
    # Two continuous, swept and tapered low-noise blades, not rectangular strips.
    outline = [(.022, -.016), (.060, -.050), (radius * .42, -.057),
               (radius * .79, -.036), (radius, -.006),
               (radius * .985, .015), (radius * .74, .049),
               (radius * .38, .064), (.065, .033), (.022, .016)]
    for blade_angle in (0, math.pi):
        base = len(vertices)
        for px, py in outline:
            xx = px * math.cos(blade_angle) - py * math.sin(blade_angle)
            yy = px * math.sin(blade_angle) + py * math.cos(blade_angle)
            vertices.append((xx, yy, py * .12))
        count = len(outline)
        vertices.extend((vx, vy, vz - .009) for vx, vy, vz in vertices[base:base + count])
        faces.append(tuple(base + i for i in range(count)))
        faces.append(tuple(base + count + i for i in range(count - 1, -1, -1)))
        for i in range(count):
            j = (i + 1) % count
            faces.append((base + i, base + j, base + count + j, base + count + i))
        tip_faces.extend([base, base + 1])
    blades = mesh_object(label + '_swept_blades', vertices, faces, M['carbon'])
    blades.data.materials.append(M['prop tip'])
    for polygon in blades.data.polygons:
        centre = sum((blades.data.vertices[i].co.length for i in polygon.vertices), 0) / len(polygon.vertices)
        if centre > radius * .94:
            polygon.material_index = 1
    blades.parent = pivot
    blades['is_rotor'] = True
    # Separate the aerodynamic disc from the bell while retaining a local origin.
    for vertex in blades.data.vertices:
        vertex.co.z -= .115
    cap = cylinder(label + '_locking_cap', (0, 0, .009), r * .31, .024,
                   M['metal'], edge=.004)
    cap.parent = pivot
    cap['is_rotor'] = True
    screw(label + '_cap_screw', (0, 0, .024), radius=r * .10).parent = pivot
    # Tiny navigation insert under each motor; colours remain subtle in game.
    collection('03_Motors')
    cube(label + '_navigation_insert', (x, y - r * .83, z - .066),
         (r * .65, .018, .022), M['red'] if x < 0 else M['green'], .005)
    return {'name': label, 'center': [x, prop_z, -y], 'radius': radius, 'direction': direction}


def build_mini():
    body = M['mini shell']
    collection('01_Airframe')
    hull('Mini_monocoque', [(-.55,.10,.24,.35),(-.49,.245,.18,.48),(-.32,.285,.16,.56),
         (.16,.275,.17,.56),(.43,.235,.21,.51),(.53,.12,.28,.39)], body)
    hull('Mini_belly', [(-.38,.22,.15,.22),(.30,.225,.14,.22),(.46,.13,.22,.27)], M['shell edge'])
    hull('Mini_flush_battery', [(-.30,.16,.548,.567),(.29,.17,.548,.572),(.39,.13,.51,.535)], body)
    for side in (-1, 1):
        cube('Mini_battery_release', (side*.268,.19,.36), (.012,.16,.075), M['dark'], .015)
        for i in range(3):
            cube('Mini_side_cooling', (side*.267,-.09+i*.045,.28), (.014,.022,.055), M['vent'], .005)
    cube('Mini_rear_battery_door', (0,.502,.35), (.28,.025,.15), body, .035)
    for x in (-.065,0,.065):
        cube('Mini_rear_vent', (x,.519,.365), (.035,.009,.023), M['vent'], .005)
    collection('02_Folding_arms')
    motors = []
    for front in (True, False):
        y = -.69 if front else .70
        for side in (-1, 1):
            label = ('front' if front else 'rear') + ('_left' if side < 0 else '_right')
            start = (side*.21, -.27 if front else .29, .32)
            elbow = (side*.49, -.47 if front else .48, .37)
            end = (side*.88, y, .45)
            arm('Mini_' + label + '_arm', start, elbow, end,
                [(.12,.105),(.09,.075),(.11,.08)], body)
            cylinder('Mini_' + label + '_hinge', start, .071, .105, M['shell edge'], edge=.008)
            screw('Mini_' + label + '_hinge_screw', (start[0],start[1],.379), radius=.025)
            if front:
                beam('Mini_' + label + '_tall_leg', (side*.88,y,.405), (side*.90,y+.015,-.11), .066,.075, body,.016)
                cube('Mini_' + label + '_foot', (side*.90,y-.006,-.115), (.079,.13,.033), M['rubber'], .012)
            else:
                beam('Mini_' + label + '_rear_leg', (side*.88,y,.40), (side*.89,y+.015,.03), .05,.06, body,.012)
            motors.append(motor_and_rotor('mini',label,*end,.455,.082,1 if side < 0 else -1))
    collection('05_Gimbal_and_cameras')
    cube('Mini_gimbal_mount', (0,-.402,.18), (.22,.18,.07), M['rubber'], .025)
    for side in (-1,1):
        cube('Mini_gimbal_yoke', (side*.137,-.507,.17), (.046,.20,.24), M['dark'], .02)
        cylinder('Mini_pitch_axis', (side*.158,-.558,.12), .057,.034,M['metal'],(1,0,0))
    cube('Mini_single_camera', (0,-.555,.125), (.265,.23,.235), M['dark'], .047)
    camera_lens('Mini_24mm_camera',0,-.682,.13,.154,.164,True)
    collection('06_Obstacle_sensors')
    for side in (-1,1):
        optical_sensor('Mini_forward_vision', (side*.171,-.479,.428), .048)
        # Rear shell shows three horizontal vents; its camera count is not inferred.
        optical_sensor('Mini_downward_vision', (side*.102,.13,.137), .047,(0,0,-1))
        optical_sensor('Mini_side_vision', (side*.263,-.15,.365), .032,(side,0,0))
    optical_sensor('Mini_downward_tof', (0,-.12,.133), .037,(0,0,-1))
    return motors


def build_air():
    body = M['air shell']
    collection('01_Airframe')
    hull('Air_monocoque', [(-.62,.11,.25,.37),(-.54,.275,.21,.49),(-.36,.325,.19,.59),
         (.20,.31,.20,.61),(.49,.255,.24,.54),(.61,.12,.31,.41)], body)
    hull('Air_lower_keel', [(-.38,.24,.17,.25),(.34,.22,.15,.26),(.52,.12,.25,.33)], M['shell edge'])
    hull('Air_battery_cover', [(-.25,.205,.581,.608),(.31,.19,.596,.614),(.46,.14,.54,.56)], body)
    cube('Air_rear_battery_latch', (0,.529,.38), (.27,.046,.14), body, .025)
    for side in (-1,1):
        cube('Air_side_intake', (side*.29,.12,.32), (.018,.25,.10), M['vent'], .017)
        for i in range(5):
            cube('Air_intake_divider', (side*.303,.025+i*.046,.32), (.012,.009,.082), M['metal'], .002)
        screw('Air_battery_screw', (side*.282,.34,.39),(side,0,0),.017)
    collection('02_Folding_arms')
    motors=[]
    for front in (True,False):
        y=-.82 if front else .86
        for side in (-1,1):
            label=('front' if front else 'rear')+('_left' if side<0 else '_right')
            start=(side*.255,-.30 if front else .34,.38 if front else .39)
            elbow=(side*.62,-.53 if front else .58,.405 if front else .46)
            end=(side*1.055,y,.48 if front else .49)
            arm('Air_'+label+'_arm',start,elbow,end,[(.16,.12),(.135,.10),(.15,.105)],body)
            cylinder('Air_'+label+'_fold_hinge',start,.09,.13,M['shell edge'],edge=.012)
            torus('Air_'+label+'_hinge_trim',(start[0],start[1],start[2]+.064),.063,.009,M['metal'])
            screw('Air_'+label+'_hinge_screw',(start[0],start[1],start[2]+.071),radius=.028)
            if front:
                beam('Air_'+label+'_swept_leg',(side*1.055,y,.41),(side*1.10,y-.055,-.20),.091,.10,body,.021)
                cube('Air_'+label+'_foot',(side*1.10,y-.064,-.207),(.095,.15,.037),M['rubber'],.013)
            else:
                beam('Air_'+label+'_short_leg',(side*1.055,y,.48),(side*1.065,y+.015,.15),.056,.068,body,.014)
            motors.append(motor_and_rotor('air',label,*end,.535,.105,1 if side<0 else -1))
    collection('05_Gimbal_and_cameras')
    cube('Air_gimbal_damper',(0,-.435,.19),(.28,.18,.08),M['rubber'],.028)
    for side in (-1,1):
        cube('Air_gimbal_side_yoke',(side*.207,-.56,.16),(.065,.24,.34),M['dark'],.029)
        cylinder('Air_pitch_motor',(side*.237,-.635,.10),.091,.051,M['metal'],(1,0,0),edge=.008)
    cube('Air_dual_camera_body',(0,-.637,.075),(.375,.29,.405),M['dark'],.061)
    cube('Air_camera_face',(0,-.794,.075),(.298,.026,.341),M['rubber'],.042)
    camera_lens('Air_wide_camera',0,-.813,.152,.171,.126,True)
    camera_lens('Air_tele_camera',0,-.813,-.018,.118,.098,True)
    for x in (-.07,-.035,0,.035,.07):
        cube('Air_camera_status_contact',(x,-.675,.293),(.012,.035,.005),M['metal'],.002)
    collection('06_Obstacle_sensors')
    for side in (-1,1):
        optical_sensor('Air_forward_fisheye',(side*.225,-.546,.425),.062)
        optical_sensor('Air_rear_fisheye',(side*.18,.498,.464),.052,(0,1,.28))
        optical_sensor('Air_downward_vision',(side*.106,.23,.146),.052,(0,0,-1))
        optical_sensor('Air_side_vision',(side*.316,-.20,.365),.036,(side,0,0))
    cube('Air_forward_lidar_window',(0,-.573,.373),(.195,.031,.06),M['rubber'],.021)
    cube('Air_forward_lidar_glass',(0,-.592,.377),(.134,.009,.027),M['glass'],.008)
    optical_sensor('Air_downward_tof',(0,-.04,.143),.044,(0,0,-1))
    return motors


def build_mavic():
    body=M['mavic shell']
    collection('01_Airframe')
    hull('Mavic_monocoque',[(-.65,.18,.20,.47),(-.52,.36,.16,.61),(-.25,.397,.14,.69),
         (.26,.37,.16,.70),(.53,.29,.24,.59),(.64,.14,.34,.44)],body,exponent=3.0)
    hull('Mavic_lower_keel',[(-.38,.28,.115,.24),(.39,.275,.12,.27),(.56,.15,.28,.37)],M['dark'])
    hull('Mavic_top_battery',[(-.19,.24,.677,.706),(.35,.24,.686,.712),(.50,.17,.59,.625)],body)
    for side in (-1,1):
        cube('Mavic_side_intake',(side*.366,.04,.35),(.022,.35,.18),M['vent'],.025)
        for i in range(7):
            cube('Mavic_side_intake_fin',(side*.381,-.105+i*.048,.35),(.015,.012,.151),M['shell edge'],.004)
        cube('Mavic_battery_latch',(side*.342,.38,.45),(.035,.14,.074),M['metal'],.014)
        screw('Mavic_side_fastener',(side*.367,-.31,.29),(side,0,0),.022)
    collection('02_Folding_arms')
    motors=[]
    for front in (True,False):
        y=-.90 if front else .99
        for side in (-1,1):
            label=('front' if front else 'rear')+('_left' if side<0 else '_right')
            start=(side*.31,-.30 if front else .36,.32 if front else .57)
            elbow=(side*.72,-.59 if front else .69,.43 if front else .58)
            end=(side*1.17,y,.59 if front else .60)
            arm('Mavic_'+label+'_arm',start,elbow,end,[(.20,.15),(.16,.12),(.18,.13)],body)
            cylinder('Mavic_'+label+'_fold_hinge',start,.108,.17,M['shell edge'],edge=.013)
            torus('Mavic_'+label+'_hinge_trim',(start[0],start[1],start[2]+.083),.077,.01,M['metal'])
            screw('Mavic_'+label+'_hinge_screw',(start[0],start[1],start[2]+.09),radius=.033)
            if front:
                beam('Mavic_'+label+'_long_leg',(side*1.17,y,.545),(side*1.20,y-.055,-.245),.108,.125,body,.025)
                cube('Mavic_'+label+'_foot',(side*1.20,y-.068,-.25),(.11,.17,.044),M['rubber'],.014)
            else:
                beam('Mavic_'+label+'_rear_leg',(side*1.17,y,.55),(side*1.18,y+.02,.20),.068,.08,body,.018)
            motors.append(motor_and_rotor('mavic',label,*end,.59,.119,1 if side<0 else -1))
    collection('05_Gimbal_and_cameras')
    cylinder('Mavic_round_gimbal_seat',(0,-.571,.37),.325,.19,M['dark'],(0,-1,0),edge=.025)
    torus('Mavic_infinity_gimbal_ring',(0,-.685,.37),.286,.026,M['metal'],(0,-1,0))
    for side in (-1,1):
        cylinder('Mavic_gimbal_side_drive',(side*.301,-.628,.35),.125,.085,M['dark'],(1,0,0),edge=.013)
    cube('Mavic_triple_camera_body',(0,-.715,.345),(.476,.27,.472),M['dark'],.105)
    cube('Mavic_triple_camera_face',(0,-.859,.345),(.386,.024,.382),M['rubber'],.068)
    camera_lens('Mavic_main_28mm',0,-.88,.435,.179,.162,True)
    camera_lens('Mavic_tele_70mm',-.105,-.883,.235,.089,.088,False)
    camera_lens('Mavic_tele_168mm',.105,-.883,.235,.089,.088,False)
    for x in (-.13,-.065,0,.065,.13):
        cube('Mavic_gimbal_contact',(x,-.704,.595),(.019,.044,.006),M['metal'],.002)
    collection('06_Obstacle_sensors')
    for side in (-1,1):
        optical_sensor('Mavic_forward_vision',(side*.276,-.524,.442),.052,(side*.18,-1,.1))
        optical_sensor('Mavic_rear_vision',(side*.192,.511,.471),.052,(0,1,.35))
        optical_sensor('Mavic_downward_vision',(side*.125,.20,.112),.054,(0,0,-1))
        optical_sensor('Mavic_side_vision',(side*.372,-.15,.426),.041,(side,0,.15))
    cube('Mavic_forward_lidar',(0,-.573,.552),(.128,.033,.048),M['rubber'],.015)
    cube('Mavic_forward_lidar_glass',(0,-.593,.554),(.078,.008,.024),M['glass'],.006)
    optical_sensor('Mavic_downward_tof',(0,-.02,.108),.043,(0,0,-1))
    for side in (-1,1):
        cube('Mavic_front_leg_vision',(side*1.17,-.99,.355),(.072,.023,.055),M['dark'],.012)
    return motors


def export_airframe(name, rotors):
    bpy.ops.object.select_all(action='DESELECT')
    count=0
    for obj in bpy.context.scene.objects:
        if obj.type=='MESH' and not obj.get('is_rotor',False):
            obj.select_set(True)
            count+=1
    bpy.ops.wm.obj_export(filepath=str(OBJ/(name+'.obj')),export_selected_objects=True,
        export_materials=True,apply_modifiers=True,export_triangulated_mesh=True,
        forward_axis='NEGATIVE_Z',up_axis='Y',path_mode='COPY')
    path=OBJ/(name+'.obj')
    text=path.read_text(encoding='utf-8-sig')
    path.write_text('\n'.join(line for line in text.splitlines()
        if not line.startswith('mtllib '))+'\n',encoding='utf-8',newline='\n')
    colours={key:[round(max(0,min(1,c))*255) for c in mat.diffuse_color[:3]]+[1.0]
             for key,mat in M.items()}
    (OBJ/(name+'.materials.json')).write_text(json.dumps(colours,indent=2),encoding='utf-8')
    for index, rotor in enumerate(rotors):
        bpy.ops.object.select_all(action='DESELECT')
        for obj in bpy.context.scene.objects:
            if obj.type == 'MESH' and obj.get('is_rotor',False) and obj.name.startswith(rotor['name'] + '_'):
                obj.select_set(True)
        bpy.ops.wm.obj_export(filepath=str(OBJ/(name+'_rotor_'+str(index)+'.obj')),
            export_selected_objects=True,export_materials=True,apply_modifiers=True,
            export_triangulated_mesh=True,forward_axis='NEGATIVE_Z',up_axis='Y',path_mode='COPY')
        rotor_path=OBJ/(name+'_rotor_'+str(index)+'.obj')
        rotor_text=rotor_path.read_text(encoding='utf-8-sig')
        # Blender's OBJ exporter writes world-space vertices even for parented objects.
        # The game translates each rotor to its motor before rotating it, so export true
        # pivot-local vertices instead of adding the motor translation a second time.
        local_lines=[]
        for line in rotor_text.splitlines():
            if line.startswith('v '):
                parts=line.split()
                local=[float(parts[i+1])-rotor['center'][i] for i in range(3)]
                line='v '+' '.join(f'{value:.8f}' for value in local)
            if not line.startswith('mtllib '):
                local_lines.append(line)
        rotor_path.write_text('\n'.join(local_lines)+'\n',encoding='utf-8',newline='\n')
    metadata={'format':1,'model':name,'units':'Blender display units',
              'forward':'-Z','up':'Y','rotors':rotors}
    (OBJ/(name+'.rotors.json')).write_text(json.dumps(metadata,indent=2),encoding='utf-8')
    print(f'EXPORTED {name}: {count} editable static parts, {len(rotors)} articulated rotors')


def aim(obj, target):
    obj.rotation_euler=(Vector(target)-obj.location).to_track_quat('-Z','Y').to_euler()


def studio(name):
    collection('90_Studio_not_exported')
    scene=bpy.context.scene
    scene.render.engine='CYCLES'
    scene.cycles.samples=32
    scene.cycles.use_denoising=True
    scene.render.resolution_x=1100
    scene.render.resolution_y=850
    scene.render.resolution_percentage=100
    scene.render.image_settings.file_format='PNG'
    scene.render.film_transparent=False
    scene.world.use_nodes = True
    background = scene.world.node_tree.nodes.get('Background')
    background.inputs['Color'].default_value = (.16, .19, .23, 1)
    background.inputs['Strength'].default_value = .35
    scene.view_settings.view_transform='AgX'
    scene.view_settings.look='AgX - Medium High Contrast'
    for loc,energy,size in [((-3,-4,5),950,4),((3,-1,3),800,3),((0,4,4),1050,3)]:
        bpy.ops.object.light_add(type='AREA',location=loc)
        light=move_to_collection(bpy.context.object)
        light.data.energy=energy
        light.data.shape='DISK'
        light.data.size=size
        aim(light,(0,0,.25))
    bpy.ops.object.camera_add(location=(3.15,-4.15,2.75))
    camera=move_to_collection(bpy.context.object)
    camera.name='Preview_perspective'
    camera.data.type='ORTHO'
    camera.data.ortho_scale=4.25
    camera.data.lens=52
    aim(camera,(0,0,.20))
    scene.camera=camera
    scene.render.filepath=str(BLEND/(name+'_drone_preview.png'))
    bpy.ops.wm.save_as_mainfile(filepath=str(BLEND/(name+'_drone.blend')))
    bpy.ops.render.render(write_still=True)
    for suffix,location,target,scale in [
        ('front',(0,-5,1.0),(0,0,.22),3.35),
        ('top',(0,0,6),(0,0,0),3.45),
        ('side',(5,0,1.0),(0,0,.22),3.35)]:
        camera.location=location
        aim(camera,target)
        camera.data.ortho_scale=scale
        scene.render.filepath=str(BLEND/(name+'_drone_'+suffix+'.png'))
        bpy.ops.render.render(write_still=True)
    camera.location=(3.15,-4.15,2.75)
    camera.data.ortho_scale=4.25
    aim(camera,(0,0,.20))
    scene.render.filepath=str(BLEND/(name+'_drone_preview.png'))
    bpy.ops.wm.save_as_mainfile(filepath=str(BLEND/(name+'_drone.blend')))


for series,builder in [('mini',build_mini),('air',build_air),('mavic',build_mavic)]:
    reset_scene()
    rotor_data=builder()
    export_airframe(series,rotor_data)
    studio(series)
print('BLENDER_ASSETS_COMPLETE: three reference-led airframes; separate animated rotor metadata')
