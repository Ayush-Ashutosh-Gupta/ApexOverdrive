#!/usr/bin/env python3
import struct,json,glob,os
from pathlib import Path

ROOT=Path(__file__).resolve().parent.parent
PLANES=ROOT/"app/src/main/assets/vehicles/planes"

# catalog: id -> (style, engineCount, wingspan)
CATALOG={
 "aircraft_01":("AEROBATIC_MONOPLANE",1),
 "aircraft_02":("HIGH_WING_STOL",1),
 "aircraft_03":("OPEN_BIPLANE",1),
 "aircraft_04":("TWIN_BOOM_UTILITY",1),
 "aircraft_05":("TWIN_TURBOPROP",2),
 "aircraft_06":("REGIONAL_TURBOPROP",2),
 "aircraft_07":("SWEPT_BIZJET",2),
 "aircraft_08":("LONG_RANGE_BIZJET",2),
 "aircraft_09":("TWIN_TAIL_JET_TRAINER",1),
 "aircraft_10":("DELTA_DEMO_JET",1),
 "aircraft_11":("FORWARD_SWEPT_PROTOTYPE",2),
 "aircraft_12":("STEALTH_TECH_JET",2),
 "aircraft_13":("REGIONAL_AIRLINER",2),
 "aircraft_14":("WIDEBODY_TWINJET",2),
 "aircraft_15":("QUAD_JET_AIRLINER",4),
 "aircraft_16":("HIGH_WING_CARGO_LIFTER",4),
}

def load(path):
    data=open(path,'rb').read()
    off=12;jb=None
    while off<len(data):
        cl=struct.unpack('<I',data[off:off+4])[0];ct=data[off+4:off+8];chunk=data[off+8:off+8+cl]
        if ct==b'JSON':jb=chunk
        off+=8+cl
    return json.loads(jb)

def node_names(j): return [n.get('name','') for n in j['nodes'] if 'mesh' in n]

def node_y_range(j,name):
    # returns (minY,maxY) real for nodes whose name==name or startswith
    mins=[];maxs=[]
    for node in j['nodes']:
        if node.get('name')!=name and not node.get('name','').startswith(name): continue
        if 'mesh' not in node: continue
        mesh=j['meshes'][node['mesh']]
        acc=j['accessors'][mesh['primitives'][0]['attributes']['POSITION']]
        s=node.get('scale',[1,1,1])
        mins.append(acc['min'][1]*s[1]+node.get('translation',[0,0,0])[1])
        maxs.append(acc['max'][1]*s[1]+node.get('translation',[0,0,0])[1])
    if not mins: return None
    return (min(mins),max(maxs))

def node_z_tips(j, prefix):
    # for wing nodes starting with prefix, return (root_z approx, tip_z approx) using min/max Z of node
    res={}
    for node in j['nodes']:
        nm=node.get('name','')
        if not nm.startswith(prefix): continue
        if 'mesh' not in node: continue
        mesh=j['meshes'][node['mesh']]
        acc=j['accessors'][mesh['primitives'][0]['attributes']['POSITION']]
        s=node.get('scale',[1,1,1]); t=node.get('translation',[0,0,0])
        res[nm]=(acc['min'][2]*s[2]+t[2], acc['max'][2]*s[2]+t[2])
    return res

allpass=True
for pid in sorted(CATALOG):
    style,eng=CATALOG[pid]
    j=load(str(PLANES/f"{pid}_lod0.glb"))
    names=node_names(j)
    checks=[]
    # engine count
    ec=sum(1 for n in names if n.startswith('Engine_') or n.startswith('Engine'))
    # Engine_Nose etc start with Engine
    ec=sum(1 for n in names if n.startswith('Engine'))
    checks.append(("engineCount", ec==eng, f"{ec} vs {eng}"))
    # Canopy
    has_canopy = 'Canopy' in names
    checks.append(("Canopy", has_canopy, "present" if has_canopy else "MISSING"))
    # Tail_Fin
    has_tail = any(n=='Tail_Fin' or n.startswith('Tail_Fin') for n in names)
    checks.append(("Tail_Fin", has_tail, "present" if has_tail else "MISSING"))
    # Gear touching y=0
    gear_ok=True
    for n in names:
        if n.startswith('Gear_'):
            r=node_y_range(j,n)
            if r is None or abs(r[0])>0.05:
                gear_ok=False
    checks.append(("gear_touch_zero", gear_ok, "ok" if gear_ok else "FAIL"))
    # biplane gap
    if style=="OPEN_BIPLANE":
        up=node_y_range(j,"Upper_Wing_L") or node_y_range(j,"Upper_Wing_R")
        lo=node_y_range(j,"Lower_Wing_L") or node_y_range(j,"Lower_Wing_R")
        gap = (lo[0]-up[1]) if (up and lo) else 0
        # simpler: centers differ
        upc = (node_y_range(j,"Upper_Wing_L")[0]+node_y_range(j,"Upper_Wing_L")[1])/2 if node_y_range(j,"Upper_Wing_L") else 0
        loc = (node_y_range(j,"Lower_Wing_L")[0]+node_y_range(j,"Lower_Wing_L")[1])/2 if node_y_range(j,"Lower_Wing_L") else 0
        checks.append(("biplane_gap", abs(upc-loc)>0.3, f"gap={abs(upc-loc):.2f}"))
    # twin boom
    if style=="TWIN_BOOM_UTILITY":
        booms=sum(1 for n in names if n.startswith('Boom_'))
        checks.append(("twin_boom_count", booms==2, f"{booms}"))
    # delta: wing tips behind roots
    if style=="DELTA_DEMO_JET":
        w=node_z_tips(j,"Wing_")
        # tip = vertex with larger |x|; approximate: min Z < max? tips behind means minZ < rootZ(0)
        # root z ~ wing_z; check that min Z of wing < 0 (behind) relative? Use: max abs z extent on negative side
        ok = any(v[0] < -0.1 for v in w.values())
        checks.append(("delta_tips_behind", ok, str({k:[round(v[0],2),round(v[1],2)] for k,v in w.items()})))
    # forward swept: tips ahead
    if style=="FORWARD_SWEPT_PROTOTYPE":
        w=node_z_tips(j,"Wing_")
        ok = any(v[1] > 0.1 for v in w.values())
        checks.append(("forward_swept_tips_ahead", ok, str({k:[round(v[0],2),round(v[1],2)] for k,v in w.items()})))
    # wing root height relative to fuselage
    if style in ("WIDEBODY_TWINJET","QUAD_JET_AIRLINER","HIGH_WING_CARGO_LIFTER"):
        # wing node min Y should be > fuselage center Y
        fuse=node_y_range(j,"Fuselage")
        fc=(fuse[0]+fuse[1])/2 if fuse else 0
        wingmins=[node_y_range(j,n)[0] for n in names if n.startswith('Wing_') and node_y_range(j,n)]
        wmin=min(wingmins) if wingmins else 0
        checks.append(("wing_above_midline", wmin>fc, f"wingmin={wmin:.2f} fc={fc:.2f}"))
    if style in ("AEROBATIC_MONOPLANE","OPEN_BIPLANE"):
        fuse=node_y_range(j,"Fuselage")
        fc=(fuse[0]+fuse[1])/2 if fuse else 0
        wingmins=[node_y_range(j,n)[0] for n in names if n.startswith('Wing_') or n.startswith('Upper') or n.startswith('Lower')]
        # include upper/lower
        wns=[n for n in names if 'Wing' in n]
        wingmins=[node_y_range(j,n)[0] for n in wns if node_y_range(j,n)]
        wmin=min(wingmins) if wingmins else 0
        checks.append(("wing_below_midline", wmin<fc, f"wingmin={wmin:.2f} fc={fc:.2f}"))

    failed=[c for c in checks if not c[1]]
    status="PASS" if not failed else "FAIL"
    if failed: allpass=False
    print(f"{pid} {style}: {status}")
    for name,ok,detail in checks:
        print(f"   [{'PASS' if ok else 'FAIL'}] {name}: {detail}")

print("\nALL PASS" if allpass else "\nFAILURES PRESENT")
