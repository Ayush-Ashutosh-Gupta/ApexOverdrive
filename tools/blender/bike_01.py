import bpy
import os

# remove the default cube that blender adds on startup
if "Cube" in bpy.data.objects:
    bpy.data.objects.remove(bpy.data.objects["Cube"])

# ---- chassis ----
bpy.ops.mesh.primitive_cube_add(size=2, location=(0,0,0.2))
chassis = bpy.context.active_object
chassis.name = "Chassis"
chassis.data.name = "Chassis"

# white base colour material
mat_white = bpy.data.materials.new(name="White_Mat")
mat_white.diffuse_color = (1, 1, 1, 1)
chassis.data.materials.append(mat_white)

# ---- rider simple box ----
bpy.ops.mesh.primitive_cube_add(size=1, location=(0,2.5,1.0))
rider = bpy.context.active_object
rider.name = "Rider"
rider.data.name = "Rider"

# export glb overwriting bike LOD0
export_path = "/workspace/chats/450406294c89e6b5820a23ff/app/src/main/assets/vehicles/bikes/motogp_redline_lod0.glb"
if os.path.exists(export_path):
    os.remove(export_path)
bpy.ops.export_scene.gltf(filepath=export_path, export_format='GLB', use_selection=False)

# read back triangle count and file size
bpy.ops.import_scene.gltf(filepath=export_path)
imported = bpy.context.selected_objects[0] if bpy.context.selected_objects else None
total_tris = 0
if imported and imported.type == 'MESH':
    total_tris = len(imported.data.polygons)
file_size = os.path.getsize(export_path)

print(f"bike_01 LOD0 triangles: {total_tris}")
print(f"bike_01 LOD0 byte size: {file_size}")

# cleanup imported
if imported:
    bpy.ops.object.select_all(action='DESELECT')
    for obj in imported.objects:
        obj.select_set(True)
    bpy.ops.object.delete()
