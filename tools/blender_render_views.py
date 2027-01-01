"""Render four review views of a vehicle GLB in headless Blender.

Usage:
  blender -b --python tools/blender_render_views.py -- <input.glb> <out_prefix>
Blender paths come from the environment setup (JDK/Blender) described in docs.
"""
import math
import sys

import bpy
from mathutils import Vector

argv = sys.argv[sys.argv.index("--") + 1 :]
glb_path, out_prefix = argv[0], argv[1]

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb_path)

meshes = [o for o in bpy.context.scene.objects if o.type == "MESH"]
if not meshes:
    raise SystemExit("no mesh objects in GLB")

tris = sum(len(o.data.polygons) for o in meshes)
bb_min = Vector((1e9, 1e9, 1e9))
bb_max = Vector((-1e9, -1e9, -1e9))
for o in meshes:
    for c in o.bound_box:
        w = o.matrix_world @ Vector(c)
        bb_min = Vector((min(bb_min.x, w.x), min(bb_min.y, w.y), min(bb_min.z, w.z)))
        bb_max = Vector((max(bb_max.x, w.x), max(bb_max.y, w.y), max(bb_max.z, w.z)))
center = (bb_min + bb_max) * 0.5
size = (bb_max - bb_min)
radius = max(size.length * 0.5, 0.4)

scene = bpy.context.scene
scene.render.engine = "CYCLES"
scene.cycles.device = "CPU"
scene.cycles.samples = 12
scene.render.resolution_x = 480
scene.render.resolution_y = 360
scene.render.film_transparent = False

world = bpy.data.worlds.new("ReviewWorld")
scene.world = world
world.use_nodes = True
bg = world.node_tree.nodes.get("Background")
if bg:
    bg.inputs[0].default_value = (0.05, 0.06, 0.09, 1.0)
    bg.inputs[1].default_value = 0.8

# Soft key + rim lights
for name, loc, energy, color in (
    ("Key", (radius * 2.2, -radius * 2.4, radius * 2.6), 900.0, (1.0, 0.95, 0.88)),
    ("Rim", (-radius * 2.4, radius * 2.2, radius * 1.8), 600.0, (0.72, 0.82, 1.0)),
    ("Fill", (-radius * 2.0, -radius * 2.0, radius * 1.0), 300.0, (0.9, 0.92, 1.0)),
):
    ld = bpy.data.lights.new(name, "AREA")
    ld.energy = energy * (radius / 2.5) ** 2
    ld.size = radius * 1.4
    ld.color = color
    lo = bpy.data.objects.new(name, ld)
    scene.collection.objects.link(lo)
    lo.location = center + Vector(loc)
    d = (center - lo.location).normalized()
    lo.rotation_euler = d.to_track_quat("-Z", "Y").to_euler()

# Ground plane for contact shadow
bpy.ops.mesh.primitive_plane_add(size=radius * 12, location=(center.x, center.y, bb_min.z - 0.005))
ground = bpy.context.active_object
gm = bpy.data.materials.new("Ground")
gm.use_nodes = True
bsdf = gm.node_tree.nodes.get("Principled BSDF")
if bsdf:
    bsdf.inputs["Base Color"].default_value = (0.08, 0.09, 0.11, 1.0)
    bsdf.inputs["Roughness"].default_value = 0.85
ground.data.materials.append(gm)

cam_data = bpy.data.cameras.new("ReviewCam")
cam_data.lens = 50
cam = bpy.data.objects.new("ReviewCam", cam_data)
scene.collection.objects.link(cam)
scene.camera = cam

views = [
    ("front34", Vector((0.9, -0.85, 0.55))),
    ("rear34", Vector((-0.9, 0.85, 0.5))),
    ("side", Vector((1.6, 0.0, 0.28))),
    ("top34", Vector((0.55, -0.65, 1.5))),
]
for label, direction in views:
    d = direction.normalized()
    cam.location = center + d * (radius * 3.3)
    look = center - cam.location
    cam.rotation_euler = look.to_track_quat("-Z", "Y").to_euler()
    scene.render.filepath = f"{out_prefix}_{label}.png"
    bpy.ops.render.render(write_still=True)

print(f"RENDERED {glb_path} tris={tris} size={size.x:.2f}x{size.y:.2f}x{size.z:.2f}")
