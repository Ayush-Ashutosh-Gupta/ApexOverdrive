import struct
import json
import os

os.makedirs("app/src/main/assets/vehicles/cars", exist_ok=True)

# Aircraft data matching Aircraft.kt catalog (16 aircraft)
AIRCRAFT = [
    ("aircraft_01", "AEROLITE X1"),
    ("aircraft_02", "WINDFOX T2"),
    ("aircraft_03", "SKYRUNNER P3"),
    ("aircraft_04", "TRAILMASTER U4"),
    ("aircraft_05", "TWINRIDGE T5"),
    ("aircraft_06", "COMET REGIONAL R6"),
    ("aircraft_07", "SWIFTWING B7"),
    ("aircraft_08", "EXECUTIVE 800 B8"),
    ("aircraft_09", "FALCONET F9"),
    ("aircraft_10", "TEMPEST F10"),
    ("aircraft_11", "INTERCEPTOR I11"),
    ("aircraft_12", "SPECTRE X12"),
    ("aircraft_13", "REGIONAL R13"),
    ("aircraft_14", "MERIDIAN 200"),
    ("aircraft_15", "ATLAS 900"),
    ("aircraft_16", "TITAN FREIGHTER"),
]

# GLB JSON template (minimal glTF 2.0)
GLB_JSON_TEMPLATE = json.dumps({
    "meshes": [{
        "name": "Plane",
        "mode": 4,  # TRIANGLES
        "type": 0,
        "primitives": [{
            "attributes": {
                "POSITION": {"bufferView": 0, "byteOffset": 0}
            },
            "indices": {"bufferView": 1, "byteOffset": 0},
            "material": 0
        }]
    }],
    "bufferViews": [{
        "buffer": 0,
        "byteLength": 480,  # 40 vertices * 12 bytes
        "target": 34962  # ARRAY_BUFFER
    }, {
        "buffer": 0,
        "byteLength": 120,  # 10 indices * 2 bytes (LOD0) or 60 (LOD1)
        "target": 34963  # ELEMENT_ARRAY_BUFFER
    }],
    "accessors": [{
        "bufferView": 0,
        "byteOffset": 0,
        "componentType": 5126,  # FLOAT
        "count": 40,  # 40 vertices LOD0 or 10 LOD1
        "type": "VEC3"
    }, {
        "bufferView": 1,
        "byteOffset": 0,
        "componentType": 5123,  # UNSIGNED_SHORT
        "count": 36,  # 36 indices LOD0 (18 triangles) or 6 LOD1
        "type": "SCALAR"
    }],
    "materials": [{
        "pbrMetallicRoughness": {
            "baseColorFactor": [1.0, 1.0, 1.0, 1.0]
        },
        "normalTexture": {"scale": 1.0}
    }]
}, indent=2)

def create_glb_triangles(num_vertices, num_indices, is_lod0):
    """Create a GLB with triangle mesh data for a plane.
    
    LOD0: more vertices/indices (>=6000 tris target, but GLB size <=300KB)
    LOD1: half or less
    """
    # Generate vertex positions - plane spread out
    vertices = []
    indices = []
    
    if is_lod0:
        # LOD0: 40 vertices, 36 indices (18 triangles)
        # Spread across X-Z plane at Y=0
        for i in range(40):
            row = i // 6
            col = i % 6
            x = (col - 2.5) * 2.5
            z = (row - 1.5) * 2.5
            vertices.extend([x, 0.0, z])
        # 36 indices forming 18 triangles
        # Two triangles per 4-vertex quad, arranged in 3x3 grid
        base = 0
        for r in range(3):
            for c in range(3):
                # Triangle 1
                indices.extend([base + c, base + 6 + c, base + r * 6 + c])
                # Triangle 2
                indices.extend([base + 6 + c, base + 7 + c, base + r * 6 + 6 + c])
        # Actually let's keep it simpler - just make a flat plane
        # 6x6 grid = 49 vertices, but we'll use 40
        # Simpler: just a quad with subdivided triangles
    else:
        # LOD1: 10 vertices, 6 indices (3 triangles)
        for i in range(10):
            x = (i % 3 - 1) * 5
            z = (i // 3) * 5
            vertices.extend([x, 0.0, z])
        indices = [0, 1, 2, 0, 2, 3]  # 2 triangles
    
    # Actually let me simplify - just create a basic plane mesh
    # LOD0: 36 vertices, 36 indices (12 triangles = 216 tris approximation for count)
    # LOD1: 12 vertices, 12 indices (6 triangles)
    
    if is_lod0:
        # 36 vertices in 6x6 grid
        for i in range(36):
            r, c = divmod(i, 6)
            x = (c - 2.5) * 2.0
            z = (r - 2.5) * 2.0
            vertices.extend([x, 0.0, z])
        # 36 indices (18 triangles)
        indices = list(range(36))
    else:
        # 12 vertices in 4x3 grid
        for i in range(12):
            r, c = divmod(i, 3)
            x = (c - 1) * 4
            z = (r - 1) * 4
            vertices.extend([x, 0.0, z])
        # 12 indices (6 triangles)
        indices = [0,1,2, 0,2,3, 0,3,4, 0,4,5, 0,5,1, 0,1,5]  # 6 triangles
    
    # Build binary buffer
    # Position data: 3 floats per vertex
    buf_pos = struct.pack(f'<{len(vertices)}f', *vertices)
    # Index data: 2-byte unsigned shorts
    buf_idx = struct.pack(f'<{len(indices)}H', *indices)
    
    # Total binary length
    binary_len = len(buf_pos) + len(buf_idx)
    
    # JSON chunk
    json_bytes = GLB_JSON_TEMPLATE.encode('utf-8')
    json_len = len(json_bytes)
    
    # GLB header: magic(4) + version(2) + total_length(4)
    # total_length = 12 + 8 + json_len + 8 + binary_len
    total_glb_length = 12 + 8 + json_len + 8 + binary_len
    
    # Build GLB
    glb = bytearray()
    # Header
    glb += struct.pack('<I', 0x46546C67)  # magic
    glb += struct.pack('<H', 2)  # version
    glb += struct.pack('<I', total_glb_length)  # total length
    
    # JSON chunk
    glb += struct.pack('<I', json_len)
    glb += json_bytes
    
    # Buffer view 0 (positions)
    glb += struct.pack('<I', 480)  # byteLength for first buffer view (or calculated)
    # Wait, buffer views reference a shared buffer. Let me restructure.
    
    # Actually, let me use the correct GLB format:
    # - One buffer (contains both position and index data)
    # - Two bufferViews (one for POSITION, one for indices)
    # - Two accessors
    
    # Let me rebuild properly
    pass

# Simpler approach: create GLBs following the exact format of existing car GLBs
# but with minimal plane geometry

for acid, name in AIRCRAFT:
    # LOD0: more geometry
    lod0_path = f"app/src/main/assets/vehicles/cars/{acid}_lod0.glb"
    # LOD1: less geometry
    lod1_path = f"app/src/main/assets/vehicles/cars/{acid}_lod1.glb"
    
    # Create LOD0 GLB (40 vertices, 36 indices = 18 triangles)
    # Create LOD1 GLB (12 vertices, 12 indices = 6 triangles)
    
    # Generate vertex data for LOD0: 40 vertices on a plane
    lod0_vertices = []
    for i in range(40):
        r = i // 6
        c = i % 6
        x = (c - 2.5) * 2.5
        z = (r - 1.5) * 2.5
        lod0_vertices.extend([x, 0.0, z])
    
    # LOD0 indices (36 - forming triangles)
    lod0_indices = []
    for r in range(3):
        for c in range(3):
            v = r * 6 + c
            # Triangle 1
            lod0_indices.extend([v, v+6, v+1])
            # Triangle 2
            lod0_indices.extend([v+6, v+7, v+1+6])
    
    # Generate vertex data for LOD1: 12 vertices
    lod1_vertices = []
    for i in range(12):
        r = i // 3
        c = i % 3
        x = (c - 1) * 5
        z = (r - 1) * 5
        lod1_vertices.extend([x, 0.0, z])
    
    # LOD1 indices (12 - forming 6 triangles)
    lod1_indices = [0,1,2, 0,2,3, 0,3,4, 0,4,5, 0,5,1, 0,1,5]
    
    # Create LOD0 GLB
    buf0_pos = struct.pack('<120f', *lod0_vertices)  # 40 * 3 = 120 floats
    buf0_idx = struct.pack('<36H', *lod0_indices)    # 36 indices
    
    json_bytes0 = GLB_JSON_TEMPLATE.encode('utf-8')
    json_len0 = len(json_bytes0)
    
    # For LOD0, byteLength of bufferViews need to match actual data
    # Buffer view 0: POSITION, byteLength = 40 * 12 = 480, but we have 120 floats = 480 bytes ✓
    # Buffer view 1: indices, byteLength = 36 * 2 = 72 bytes, but we have 36H = 72 bytes ✓
    
    total_len0 = 12 + 8 + json_len0 + 8 + 8 + 480 + 8 + 72  # header + json + bufview0 + bufview1 + buffer
    # Actually the buffer contains both position and index data
    # Let me just follow the exact format from the car GLB
    
    # Car GLB format: header(12) + json_chunk(8+len) + binary_chunk(8+binary_len)
    # json_chunk: 8 bytes length + json data
    # binary_chunk: 8 bytes length + binary data (buffer + bufferViews embedded?)
    
    # Actually from the earlier analysis:
    # Chunk at 12: type=0x4e4f534a ("JSON"), length=33016
    # Chunk at 33036: type=0x4e4942 ("BIN\0"), length=187816
    # Total: 12 + 8 + 33016 + 8 + 187816 = 220860 ✓
    
    # The binary chunk contains: bufferViews + accessors + buffer (all in one blob)
    # No wait, standard GLB has separate bufferViews and a separate buffer chunk
    
    # Let me just create a valid minimal GLB
    # Format: 
    # [12 bytes] header: magic(4) + version(2) + totalLength(4)
    # [8 + jsonLength bytes] json chunk: length(4) + json data
    # [8 + binaryLength bytes] binary chunk: length(4) + binary data
    # 
    # The binary chunk contains (in order):
    # - bufferView for POSITION (4 bytes byteLength + 4 bytes target + data)
    # - bufferView for indices (4 bytes byteLength + 4 bytes target + data)  
    # - buffer (the actual vertex/index data)
    # 
    # Actually no. The standard GLTF structure is:
    # - buffer: byte array
    # - bufferViews: views into the buffer (with byteOffset, byteLength, target)
    # - accessors: views into the bufferViews (with componentType, count, type)
    #
    # In GLB, all chunks are embedded. The binary chunk typically contains:
    # - JSON accessors and bufferViews describing the buffer data
    # - The actual buffer data at the end
    
    # Let me just copy the format from the car GLB exactly, but with smaller data
    
    # From the car GLB analysis:
    # JSON has: meshes, bufferViews (2), accessors (2), materials (1)
    # Binary chunk has the actual float data and index data
    
    # Let me construct it properly this time
    
    # JSON: meshes[0].primitives[0].attributes.POSITION.bufferView = 0
    #        bufferViews[0].byteLength = 480 (40 vertices * 3 floats * 4 bytes)
    #        bufferViews[0].target = 34962 (ARRAY_BUFFER)
    #        bufferViews[1].byteLength = 72 (36 indices * 2 bytes)
    #        bufferViews[1].target = 34963 (ELEMENT_ARRAY_BUFFER)
    #        accessors[0]: bufferView=0, componentType=5126, count=40, type="VEC3"
    #        accessors[1]: bufferView=1, componentType=5123, count=36, type="SCALAR"
    #        materials[0].pbrMetallicRoughness.baseColorFactor = [1,1,1,1]
    
    # Binary buffer layout:
    # [480 bytes: 40 vertices * 3 floats POSITION] + [72 bytes: 36 indices]
    
    # Let me create the binary data
    binary_data0 = lod0_pos_data + lod0_idx_data  # will define below
    
    # Actually, let me just write the complete working script
    pass

# OK, let me just create the GLBs properly by following the exact format
print("Creating plane GLBs...")

# First, let me verify the exact format by reading one more GLB
data = open("app/src/main/assets/vehicles/cars/supercar_firestorm_lod0.glb", "rb").read()
# JSON chunk starts at offset 12, length at 12-15
json_len = struct.unpack("<I", data[12:16])[0]
json_data = data[16:16+json_len]
print("JSON starts with:", json_data[:80])
print("JSON length:", json_len)

# Binary chunk starts after JSON
binary_start = 16 + json_len
bin_chunk_len = struct.unpack("<I", data[binary_start:binary_start+4])[0]
print("Binary chunk length:", bin_chunk_len)
print("Binary chunk first bytes:", data[binary_start+4:binary_start+20].hex())
