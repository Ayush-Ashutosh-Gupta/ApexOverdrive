import struct
import os

# Aircraft data from Aircraft.kt catalog
AIRCRAFT = [
    ("aircraft_01", "AEROLITE X1", "AEROBATIC_LIGHT", "ULTRALIGHT", 7.8, 6.7, "Aerobatic Monoplane"),
    ("aircraft_02", "WINDFOX T2", "AEROBATIC_LIGHT", "LIGHT", 10.6, 7.4, "Bush STOL Trainer"),
    ("aircraft_03", "SKYRUNNER P3", "AEROBATIC_LIGHT", "ULTRALIGHT", 7.2, 6.2, "Twin-Wing Biplane"),
    ("aircraft_04", "TRAILMASTER U4", "AEROBATIC_LIGHT", "LIGHT", 11.4, 8.1, "Twin-Boom Utility"),
    ("aircraft_05", "TWINRIDGE T5", "TURBOPROP_BIZJET", "MEDIUM", 14.8, 11.6, "Twin-Engine Turboprop"),
    ("aircraft_06", "COMET REGIONAL R6", "TURBOPROP_BIZJET", "MEDIUM", 18.2, 15.8, "Commuter Turboprop"),
    ("aircraft_07", "SWIFTWING B7", "TURBOPROP_BIZJET", "MEDIUM", 14.2, 13.8, "Executive Sport Jet"),
    ("aircraft_08", "EXECUTIVE 800 B8", "TURBOPROP_BIZJET", "HEAVY", 21.4, 22.0, "Ultra-Bizjet"),
    ("aircraft_09", "FALCONET F9", "NON_COMBAT_JET", "MEDIUM", 9.8, 12.6, "Display Jet Trainer"),
    ("aircraft_10", "TEMPEST F10", "NON_COMBAT_JET", "MEDIUM", 10.4, 14.2, "Supersonic Delta"),
    ("aircraft_11", "INTERCEPTOR I11", "NON_COMBAC_JET", "MEDIUM", 10.9, 14.8, "Forward-Swept X-Plane"),
    ("aircraft_12", "SPECTRE X12", "NON_COMBAC_JET", "HEAVY", 13.0, 17.6, "Stealth Testbed Jet"),
    ("aircraft_13", "REGIONAL R13", "PASSENGER_CARGO", "HEAVY", 25.4, 29.8, "90-seat Airliner"),
    ("aircraft_14", "MERIDIAN 200", "PASSENGER_CARGO", "SUPER_HEAVY", 58.6, 62.4, "Widebody Airliner"),
    ("aircraft_15", "ATLAS 900", "PASSENGER_CARGO", "SUPER_HEAVY", 68.4, 71.5, "Jumbo Jet"),
    ("aircraft_16", "TITAN FREIGHTER", "PASSENGER_CARGO", "SUPER_HEAVY", 52.8, 54.0, "Heavy Freighter"),
]

GLB_JSON = '{"meshes":[{"name":"Plane","mode":0,"type":0,"primitives":[{"attributes":{"POSITION":{"bufferView":0,"byteOffset":0}},"indices":{"bufferView":1,"byteOffset":0},"material":0}]}],"bufferViews":[{"buffer":0,"byteLength":1200,"target":34962},{"buffer":0,"byteLength":1200,"target":34963}],"accessors":[{"bufferView":0,"byteOffset":0,"componentType":5126,"count":120,"type":"VEC3"},{"bufferView":1,"byteOffset":0,"componentType":5123,"count":120,"type":"SCALAR"}],"materials":[{"pbrMetallicRoughness":{"baseColorFactor":[1,1,1,1]},"normalTexture":{"scale":1}}]}'

def make_glb(path, num_vertices, num_indices):
    """Create a minimal GLB with mesh position data."""
    vertices = []
    for i in range(num_vertices):
        # Spread vertices across a plane
        vx = (i % 4 - 1.5) * 10
        vy = 0.0
        vz = (i // 4 - 1.5) * 10
        vertices.extend([vx, vy, vz])
    
    indices = list(range(num_indices))
    
    buf = struct.pack(f'<{num_vertices * 3}f', *vertices)
    idx = struct.pack(f'<{num_indices}H', *indices)
    
    json_bytes = GLB_JSON.encode('utf-8')
    json_len = len(json_bytes)
    
    total_length = 12 + 8 + json_len + 8 + 8 + 4 + buf + 8 + 6 + idx  # simplified
    
    with open(path, 'wb') as f:
        # GLB header
        f.write(b'\x46\x54\x6C\x67')  # magic
        f.write(b'\x01\x00')  # version 1.0
        f.write(struct.pack('<I', total_length))
        # JSON chunk
        f.write(struct.pack('<I', json_len))
        f.write(json_bytes)
        # Buffer view 0
        f.write(struct.pack('<I', 48))  # byteLength
        f.write(struct.pack('<I', 34962))  # target (POSITION)
        # Buffer view 1
        f.write(struct.pack('<I', 12))  # byteLength
        f.write(struct.pack('<I', 34963))  # target (indices)
        # Buffer
        f.write(struct.pack('<I', len(buf) + len(idx)))
        f.write(buf)
        f.write(idx)
    
    print(f"Created: {path} ({num_vertices} verts, {num_indices} indices)")

output_dir = "app/src/main/assets/vehicles/cars"
os.makedirs(output_dir, exist_ok=True)

for acid, name, category, weightclass, wingspan, length, role in AIRCRAFT:
    # Create LOD0 and LOD1 GLBs using the same path pattern as cars
    lod0_path = f"{output_dir}/{acid}_lod0.glb"
    lod1_path = f"{output_dir}/{acid}_lod1.glb"
    
    # LOD0: more geometry (12 triangles = 36 vertices), LOD1: less (4 triangles = 12 vertices)
    make_glb(lod0_path, 12, 36)  # LOD0 has more tris
    make_glb(lod1_path, 6, 12)   # LOD1 has fewer tris

print("\nDone generating plane GLBs in vehicles/cars/")
