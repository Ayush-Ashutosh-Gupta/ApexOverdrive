#!/usr/bin/env python3
import json, struct
from pathlib import Path
ROOT=Path(__file__).resolve().parent.parent
VEH=ROOT/'app/src/main/assets/vehicles'

def load(path):
    data=path.read_bytes()
    jl=struct.unpack('<I',data[12:16])[0]
    gltf=json.loads(data[20:20+jl])
    # find bin chunk
    off=12; blob=b''
    while off < len(data):
        cl=struct.unpack('<I',data[off:off+4])[0]; ct=data[off+4:off+8]
        if ct==b'BIN\x00': blob=data[off+8:off+8+cl]
        off+=8+cl
    return gltf,blob

def accessors(gltf,blob):
    out={}
    for i,acc in enumerate(gltf['accessors']):
        bv=gltf['bufferViews'][acc['bufferView']]
        # read positions as float via raw
        out[i]=acc
    return out

def count_issues(path):
    gltf,blob=load(path)
    # read positions
    def read_pos(acc_idx):
        acc=gltf['accessors'][acc_idx]
        bv=gltf['bufferViews'][acc['bufferView']]
        start=bv.get('byteOffset',0)+acc.get('byteOffset',0)
        count=acc['count']
        import struct as s
        pts=[]
        for i in range(count):
            x,y,z=s.unpack_from('<fff',blob,start+i*12)
            pts.append((x,y,z))
        return pts
    # gather triangles per mesh node? just all primitives
    zero_area=0; repeat_vertex=0; dup_sets=0
    for mesh in gltf['meshes']:
        for prim in mesh['primitives']:
            seen=set()
            pos_acc=prim['attributes']['POSITION']
            pts=read_pos(pos_acc)
            idx_acc=prim['indices']
            acc=gltf['accessors'][idx_acc]
            bv=gltf['bufferViews'][acc['bufferView']]
            start=bv.get('byteOffset',0)+acc.get('byteOffset',0)
            comp=acc['componentType']
            cnt=acc['count']
            import struct as s
            ids=[]
            if comp==5123:
                for i in range(cnt):
                    ids.append(s.unpack_from('<H',blob,start+i*2)[0])
            elif comp==5125:
                for i in range(cnt):
                    ids.append(s.unpack_from('<I',blob,start+i*4)[0])
            for t in range(0,len(ids),3):
                i0,i1,i2=ids[t],ids[t+1],ids[t+2]
                if i0==i1 or i1==i2 or i0==i2:
                    repeat_vertex+=1
                p0,p1,p2=pts[i0],pts[i1],pts[i2]
                # area
                ax=p1[0]-p0[0]; ay=p1[1]-p0[1]; az=p1[2]-p0[2]
                bx=p2[0]-p0[0]; by=p2[1]-p0[1]; bz=p2[2]-p0[2]
                cx=ay*bz-az*by; cy=az*bx-ax*bz; cz=ax*by-ay*bx
                area=0.5*(cx*cx+cy*cy+cz*cz)**0.5
                if area < 1e-12:
                    zero_area+=1
                key=tuple(sorted((i0,i1,i2)))
                if key in seen:
                    dup_sets+=1
                else:
                    seen.add(key)
    return zero_area,repeat_vertex,dup_sets

for group in ['planes','cars','bikes']:
    z=r=d=0
    for path in sorted((VEH/group).glob('*.glb')):
        za,rp,ds=count_issues(path)
        z+=za; r+=rp; d+=ds
        if za or rp or ds:
            print(f"{group}/{path.name}: zero_area={za} repeat_vertex={rp} dup={ds}")
    print(f"{group}: TOTAL zero_area={z} repeat_vertex={r} dup={d}")
