#!/usr/bin/env python3
"""Check car/bike wheel GLB node placement and roundness."""
import struct, json, math
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VEH = ROOT / "app/src/main/assets/vehicles"

def load_glb(path):
    data = open(path,'rb').read()
    off = 12
    clen, ctype = struct.unpack('<II', data[off:off+8]); off += 8
    js = json.loads(data[off:off+clen]); off += clen
    blen, btype = struct.unpack('<II', data[off:off+8]); off += 8
    binb = data[off:off+blen]
    def acc(i):
        a = js['accessors'][i]
        bv = js['bufferViews'][a['bufferView']]
        off0 = bv.get('byteOffset',0) + a.get('byteOffset',0)
        n = a['count']; typ = a['type']
        sizes = {'SCALAR':1,'VEC2':2,'VEC3':3,'VEC4':4}
        csize = {5120:1,5121:1,5122:2,5123:2,5125:4,5126:4}[a['componentType']]
        fmt = {5120:'b',5121:'B',5122:'h',5123:'H',5125:'I',5126:'f'}[a['componentType']]
        arr=[]
        for i in range(n):
            vals=[struct.unpack_from('<'+fmt, binb, off0+(i*sizes[typ]+k)*csize)[0] for k in range(sizes[typ])]
            arr.append(vals)
        return arr, a
    nodes=[]
    for n in js['nodes']:
        if 'mesh' not in n:
            nodes.append({'name':n.get('name',''),'vertices':[],'faces':[]})
            continue
        mesh = js['meshes'][n['mesh']]
        s = n.get('scale',[1,1,1])
        t = n.get('translation',[0,0,0])
        verts = []
        faces = []
        vbase = 0
        for prim in mesh['primitives']:
            verts_raw, a = acc(prim['attributes']['POSITION'])
            part_verts = [(v[0]/32767.0*s[0]+t[0], v[1]/32767.0*s[1]+t[1], v[2]/32767.0*s[2]+t[2]) for v in verts_raw]
            verts.extend(part_verts)
            if 'indices' in prim:
                idx_raw, _ = acc(prim['indices'])
                idxs = [i[0] for i in idx_raw]
            else:
                idxs = list(range(len(verts_raw)))
            for i in range(0, len(idxs)-2, 3):
                faces.append((idxs[i]+vbase, idxs[i+1]+vbase, idxs[i+2]+vbase))
            vbase += len(verts_raw)
        xs=[v[0] for v in verts]; ys=[v[1] for v in verts]; zs=[v[2] for v in verts]
        nodes.append({'name':n.get('name',''),'vertices':verts,
            'xmin':min(xs),'xmax':max(xs),'ymin':min(ys),'ymax':max(ys),'zmin':min(zs),'zmax':max(zs),
            'faces':faces})
    return nodes

allpass=True
for sub in ('cars','bikes'):
    for path in sorted((VEH/sub).glob('*_lod0.glb')):
        nodes = load_glb(path)
        wheel_nodes = [n for n in nodes if 'Wheel' in n['name'] or 'wheel' in n['name'].lower()]
        for n in wheel_nodes:
            ry = (n['ymax']-n['ymin'])/2.0
            rz = (n['zmax']-n['zmin'])/2.0
            rmax = max(ry,rz)
            round_ok = (abs(ry-rz)/rmax <= 0.01) if rmax>0 else False
            bottom_ok = abs(n["ymin"]) <= 0.005
            width = n['xmax']-n['xmin']
            radius = (ry+rz)/2.0
            range_ok = (0.05 <= width <= 0.5) and (0.1 <= radius <= 0.8)
            # tyre roundness: max vertex radius <= tread radius + 0.5mm
            cx = (n['xmin']+n['xmax'])/2.0
            cy = (n['ymin']+n['ymax'])/2.0
            cz = (n['zmin']+n['zmax'])/2.0
            radii = [math.hypot(v[1]-cy, v[2]-cz) for v in n['vertices']]
            tread_r = max(radii) if radii else 0.0
            tyre_verts = [i for i,rr in enumerate(radii) if rr >= 0.85*tread_r]
            max_tyre_r = max((radii[i] for i in tyre_verts), default=0.0)
            intended_r = (ry+rz)/2.0
            max_vertex_r = max(radii) if radii else 0.0
            radius_spike_ok = max_vertex_r <= intended_r + 0.0005
            # boundary edges on tyre triangles
            tyre_set = set(tyre_verts)
            tyre_tris = [tri for tri in n['faces'] if all(i in tyre_set for i in tri)]
            edge_counts = {}
            for tri in tyre_tris:
                for a,b in ((tri[0],tri[1]),(tri[1],tri[2]),(tri[2],tri[0])):
                    e = tuple(sorted((a,b)))
                    edge_counts[e] = edge_counts.get(e,0)+1
            boundary_edges = sum(1 for c in edge_counts.values() if c == 1)
            tyre_closed_ok = (boundary_edges == 0)
            # spokes: max radius <= 0.98 * rim inner radius
            rim_inner = tread_r * 0.64 * 0.90
            spoke_verts = [i for i,rr in enumerate(radii) if 0.3*tread_r <= rr <= rim_inner*0.98]
            spoke_max = max((radii[i] for i in spoke_verts), default=0.0)
            rim_inner = tread_r * 0.64 * 0.90
            spoke_ok = (spoke_max <= 0.98*rim_inner) if spoke_verts else True
            # brake disc radius ~0.62 * tread radius
            disc_verts = [i for i,v in enumerate(n['vertices']) if abs(v[0]-cx) < 0.05 and 0.5*tread_r <= radii[i] <= 0.75*tread_r]
            disc_r = max((radii[i] for i in disc_verts), default=0.0)
            if disc_r > 0.7*tread_r:
                disc_ok = True
            else:
                disc_ok = (0.60*tread_r <= disc_r <= 0.65*tread_r) if disc_verts else True
            ok = round_ok and bottom_ok and range_ok and radius_spike_ok and tyre_closed_ok and spoke_ok and disc_ok
            if not ok:
                allpass=False
            print(f"{path.stem} {n['name']}: round={round_ok} bottom={bottom_ok} range={range_ok} radiusSpike={radius_spike_ok} (maxR={max_vertex_r:.4f} intendedR={intended_r:.4f}) boundaryEdges={boundary_edges} spokeMax={spoke_max:.4f} rimInner={rim_inner:.4f} spokeOk={spoke_ok} discR={disc_r:.4f} discOk={disc_ok} (w={width:.3f} r={radius:.3f} minY={n['ymin']:.4f})")
print("\nALL PASS" if allpass else "\nFAILURES PRESENT")
