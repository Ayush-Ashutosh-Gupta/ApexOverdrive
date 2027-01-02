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
            nodes.append({'name':n.get('name',''),'vertices':[]})
            continue
        mesh = js['meshes'][n['mesh']]
        prim = mesh['primitives'][0]
        verts_raw, a = acc(prim['attributes']['POSITION'])
        s = n.get('scale',[1,1,1])
        t = n.get('translation',[0,0,0])
        verts = [(v[0]/32767.0*s[0]+t[0], v[1]/32767.0*s[1]+t[1], v[2]/32767.0*s[2]+t[2]) for v in verts_raw]
        xs=[v[0] for v in verts]; ys=[v[1] for v in verts]; zs=[v[2] for v in verts]
        nodes.append({'name':n.get('name',''),'vertices':verts,
            'xmin':min(xs),'xmax':max(xs),'ymin':min(ys),'ymax':max(ys),'zmin':min(zs),'zmax':max(zs)})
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
            ok = round_ok and bottom_ok and range_ok
            if not ok:
                allpass=False
            print(f"{path.stem} {n['name']}: round={round_ok} bottom={bottom_ok} range={range_ok} (w={width:.3f} r={radius:.3f} ry={ry:.3f} rz={rz:.3f} minY={n['ymin']:.4f})")
print("\nALL PASS" if allpass else "\nFAILURES PRESENT")
