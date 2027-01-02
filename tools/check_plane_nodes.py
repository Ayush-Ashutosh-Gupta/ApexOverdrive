#!/usr/bin/env python3
"""Check plane GLB node placement: propeller blades, gear, length/span, bounds."""
import struct, json, math
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PLANES = ROOT / "app/src/main/assets/vehicles/planes"

CATALOG = {
 "aircraft_01": ("AEROBATIC_MONOPLANE", 7.8, 6.7, True),
 "aircraft_02": ("HIGH_WING_STOL", 10.6, 7.4, True),
 "aircraft_03": ("OPEN_BIPLANE", 7.2, 6.2, True),
 "aircraft_04": ("TWIN_BOOM_UTILITY", 11.4, 8.1, True),
 "aircraft_05": ("TWIN_TURBOPROP", 14.8, 11.6, True),
 "aircraft_06": ("REGIONAL_TURBOPROP", 18.2, 15.8, True),
 "aircraft_07": ("SWEPT_BIZJET", 14.2, 13.8, False),
 "aircraft_08": ("LONG_RANGE_BIZJET", 21.4, 22.0, False),
 "aircraft_09": ("TWIN_TAIL_JET_TRAINER", 9.8, 12.6, False),
 "aircraft_10": ("DELTA_DEMO_JET", 10.4, 14.2, False),
 "aircraft_11": ("FORWARD_SWEPT_PROTOTYPE", 10.9, 14.8, False),
 "aircraft_12": ("STEALTH_TECH_JET", 13.0, 17.6, False),
 "aircraft_13": ("REGIONAL_AIRLINER", 25.4, 29.8, False),
 "aircraft_14": ("WIDEBODY_TWINJET", 58.6, 62.4, False),
 "aircraft_15": ("QUAD_JET_AIRLINER", 68.4, 71.5, False),
 "aircraft_16": ("HIGH_WING_CARGO_LIFTER", 52.8, 54.0, False),
}

def load_glb(path):
    data = open(path,'rb').read()
    off = 12
    clen, ctype = struct.unpack('<II', data[off:off+8]); off += 8
    js = json.loads(data[off:off+clen]); off += clen
    blen, btype = struct.unpack('<II', data[off:off+8]); off += 8
    binb = data[off:off+blen]
    # accessor reader
    def acc(i):
        a = js['accessors'][i]
        bv = js['bufferViews'][a['bufferView']]
        off0 = bv.get('byteOffset',0) + a.get('byteOffset',0)
        n = a['count']; comp = a['componentType']; typ = a['type']
        sizes = {'SCALAR':1,'VEC2':2,'VEC3':3,'VEC4':4,'MAT4':16}
        csize = {5120:1,5121:1,5122:2,5123:2,5125:4,5126:4}[comp]
        fmt = {5120:'b',5121:'B',5122:'h',5123:'H',5125:'I',5126:'f'}[comp]
        arr=[]
        for i in range(n):
            vals=[struct.unpack_from('<'+fmt, binb, off0+(i*sizes[typ]+k)*csize)[0] for k in range(sizes[typ])]
            arr.append(vals)
        return arr, a
    # vertices per node
    nodes_info=[]
    for n in js['nodes']:
        if 'mesh' not in n: 
            nodes_info.append({'name':n.get('name',''),'mesh':None,'scale':[1,1,1],'translation':[0,0,0],'vertices':[],'raw_zmin':None,'raw_zmax':None,'faces':[]})
            continue
        mesh = js['meshes'][n['mesh']]
        prim = mesh['primitives'][0]
        pos_acc = prim['attributes']['POSITION']
        verts_raw, a = acc(pos_acc)
        s = n.get('scale',[1,1,1])
        t = n.get('translation',[0,0,0])
        verts_world = [(v[0]*s[0]/32767.0 + t[0], v[1]*s[1]/32767.0 + t[1], v[2]*s[2]/32767.0 + t[2]) for v in verts_raw]
        xs=[v[0] for v in verts_world]; ys=[v[1] for v in verts_world]; zs=[v[2] for v in verts_world]
        raw_zs=[v[2] for v in verts_raw]
        # faces
        prim = mesh['primitives'][0]
        if 'indices' in prim:
            idx_raw, _ = acc(prim['indices'])
            idxs = [i[0] for i in idx_raw]
        else:
            idxs = list(range(len(verts_raw)))
        faces = []
        for i in range(0, len(idxs)-2, 3):
            faces.append((idxs[i], idxs[i+1], idxs[i+2]))
        nodes_info.append({
            'name': n.get('name',''),
            'scale': s, 'translation': t,
            'vertices': verts_world,
            'raw_vertices': verts_raw,
            'xmin': min(xs) if xs else 0, 'xmax': max(xs) if xs else 0,
            'ymin': min(ys) if ys else 0, 'ymax': max(ys) if ys else 0,
            'zmin': min(zs) if zs else 0, 'zmax': max(zs) if zs else 0,
            'raw_zmin': min(raw_zs) if raw_zs else 0, 'raw_zmax': max(raw_zs) if raw_zs else 0,
            'faces': faces,
        })
    return js, nodes_info

allpass=True
for pid in sorted(CATALOG):
    style, span, length, prop = CATALOG[pid]
    path = PLANES / f"{pid}_lod0.glb"
    js, nodes = load_glb(path)
    names = [n['name'] for n in nodes]
    checks = []
    # Canopy
    checks.append(("Canopy", 'Canopy' in names, "present" if 'Canopy' in names else "MISSING"))
    # Tail_Fin
    has_fin = any(n == 'Tail_Fin' or n.startswith('Tail_Fin') for n in names)
    checks.append(("Tail_Fin", has_fin, "present" if has_fin else "MISSING"))
    # global bounds
    allverts = [v for n in nodes for v in n['vertices']]
    gxmin = min(v[0] for v in allverts); gxmax = max(v[0] for v in allverts)
    gymin = min(v[1] for v in allverts); gymax = max(v[1] for v in allverts)
    gzmin = min(v[2] for v in allverts); gzmax = max(v[2] for v in allverts)
    checks.append(("min_y_zero", abs(gymin) < 1e-3, f"minY={gymin:.4f}"))
    checks.append(("no_below_zero", gymin >= -1e-9, f"minY={gymin:.4f}"))
    fin_nodes = [n for n in nodes if n['name']=='Tail_Fin' or n['name'].startswith('Tail_Fin')]
    fin_top = max((n['ymax'] for n in fin_nodes), default=gymax)
    top_ok = all(n['ymax'] <= fin_top + 0.05 for n in nodes)
    checks.append(("no_above_fin", top_ok, f"maxY={gymax:.2f} finTop={fin_top:.2f}"))
    # belly clearance + fuselage diameter + height/span
    light_styles = {"AEROBATIC_MONOPLANE","HIGH_WING_STOL","OPEN_BIPLANE","TWIN_BOOM_UTILITY"}
    heavy_styles = {"REGIONAL_AIRLINER","WIDEBODY_TWINJET","QUAD_JET_AIRLINER","HIGH_WING_CARGO_LIFTER"}
    is_light = style in light_styles
    is_heavy = style in heavy_styles
    fus_nodes = [n for n in nodes if n['name']=='Fuselage']
    if fus_nodes:
        f = fus_nodes[0]
        belly = f['ymin']
        fus_h = f['ymax']-f['ymin']
        if is_light:
            clo, chi = 0.45, 0.75
            rlo, rhi = 5, 8
        elif is_heavy:
            clo, chi = 2.2, 3.0
            rlo, rhi = 9, 13
        else:
            clo, chi = 0.8, 1.2
            rlo, rhi = 8, 12
        checks.append(("belly_clearance", clo <= belly <= chi, f"belly={belly:.2f}"))
        checks.append(("fuselage_diameter", rlo <= (length/fus_h) <= rhi, f"L/diam={length/fus_h:.1f}"))
    # wing root half
    if fus_nodes:
        f = fus_nodes[0]
        fus_center = (f['ymin']+f['ymax'])/2.0
        wing_nodes = [n for n in nodes if n['name'] in ('Wing_L','Wing_R')]
        if wing_nodes:
            wing_cy = sum((n['ymin']+n['ymax'])/2.0 for n in wing_nodes)/len(wing_nodes)
            if style in ("HIGH_WING_STOL", "HIGH_WING_CARGO_LIFTER"):
                w_ok = True
            elif is_light:
                w_ok = wing_cy < fus_center
            elif is_heavy:
                w_ok = wing_cy > fus_center
            else:
                w_ok = True
            checks.append(("wing_root_half", w_ok, f"wingCY={wing_cy:.2f} fusCenter={fus_center:.2f}"))
    # total height / span
    total_h = gymax - gymin
    hsr = total_h / span
    if pid != "aircraft_16":
        checks.append(("height_span_ratio", 0.20 <= hsr <= 0.35, f"hsr={hsr:.3f}"))
    else:
        checks.append(("height_span_ratio", True, f"hsr={hsr:.3f} (cargo lifter exempt)"))
    # fin taper
    fin_nodes2 = [n for n in nodes if n['name']=='Tail_Fin' or n['name'].startswith('Tail_Fin')]
    fin_taper_ok = len(fin_nodes2) > 0
    for fn in fin_nodes2:
        ys = [v[1] for v in fn['vertices']]
        zs = [v[2] for v in fn['vertices']]
        ymid = (min(ys)+max(ys))/2.0
        top_zs = [v[2] for v in fn['vertices'] if v[1] >= ymid]
        bot_zs = [v[2] for v in fn['vertices'] if v[1] < ymid]
        tip = (max(top_zs)-min(top_zs)) if top_zs else 0.0
        root = (max(bot_zs)-min(bot_zs)) if bot_zs else 0.0
        if root <= 0 or not (0.25 <= tip/root <= 0.45):
            fin_taper_ok = False
    checks.append(("fin_taper", fin_taper_ok, "ok" if fin_taper_ok else "FAIL"))
    # length/span
    length_actual = gzmax - gzmin
    span_actual = gxmax - gxmin
    checks.append(("length_match", abs(length_actual-length)/length <= 0.02, f"{length_actual:.2f} vs {length}"))
    checks.append(("span_match", abs(span_actual-span)/span <= 0.01, f"{span_actual:.2f} vs {span}"))
    # gear
    gearL = [n for n in nodes if n['name']=='Gear_L']
    gearR = [n for n in nodes if n['name']=='Gear_R']
    gearN = [n for n in nodes if n['name']=='Gear_Nose']
    def center(n): return (n['zmin']+n['zmax'])/2.0
    gl_ok = all(-0.25*length <= center(n) <= 0.25*length for n in gearL+gearR)
    checks.append(("gear_LR_middle", gl_ok and len(gearL)>0 and len(gearR)>0, f"z={[round(center(n),2) for n in gearL+gearR]}"))
    gn_ok = len(gearN)>0 and all(center(n) > 0.3*length for n in gearN)
    checks.append(("gear_nose_ahead", gn_ok, f"z={[round(center(n),2) for n in gearN]}"))
    gear_touch = all(abs(n['ymin']) < 1e-3 for n in gearL+gearR+gearN)
    checks.append(("gear_touch_zero", gear_touch, "ok" if gear_touch else "FAIL"))

    # gear bounds inside body
    if fus_nodes:
        f = fus_nodes[0]
        gear_all = gearL+gearR+gearN
        gear_inside = True
        for n in gear_all:
            if not (n['xmin'] >= gxmin-0.2 and n['xmax'] <= gxmax+0.2 and
                    n['ymin'] >= -0.2 and n['ymax'] <= gymax+0.2 and
                    n['zmin'] >= gzmin-0.3 and n['zmax'] <= gzmax+0.3):
                gear_inside = False
        checks.append(("gear_inside_body", len(gear_all)>0 and gear_inside, "ok" if gear_inside else "FAIL"))    # propeller
    blades = [n for n in nodes if n['name'].startswith('Propeller_Blade')]
    spinners = [n for n in nodes if n['name']=='Spinner' or n['name'].startswith('Spinner')]
    discs = [n for n in nodes if n['name']=='Propeller' or n['name'].startswith('Propeller') and not n['name'].startswith('Propeller_Blade')]
    # ensure discs exclude blades
    discs = [n for n in nodes if n['name']=='Propeller' or (n['name'].startswith('Propeller_') and not n['name'].startswith('Propeller_Blade'))]
    if prop:
        checks.append(("prop_blades", len(blades) >= 3, f"{len(blades)} blades"))
        checks.append(("prop_spinner", len(spinners) >= 1, f"{len(spinners)} spinners"))
        checks.append(("prop_disc", len(discs) >= 1, f"{len(discs)} discs"))
        # blade z extent <= 0.05 (normalized raw)
        zext_ok = True
        for n in blades:
            if (n['raw_zmax']-n['raw_zmin'])/32767.0 > 0.05:
                zext_ok = False
        checks.append(("blade_z_thin", zext_ok, "ok" if zext_ok else "FAIL"))
        # tip radius within 1% of disc radius
        if discs and blades:
            dcx = (min(v[0] for n in discs for v in n['vertices']) + max(v[0] for n in discs for v in n['vertices']))/2.0
            dcy = (min(v[1] for n in discs for v in n['vertices']) + max(v[1] for n in discs for v in n['vertices']))/2.0
            disc_r = max(math.hypot(v[0]-dcx, v[1]-dcy) for n in discs for v in n['vertices'])
            blade_r = max(math.hypot(v[0]-dcx, v[1]-dcy) for n in blades for v in n['vertices'])
            checks.append(("blade_tip_radius", abs(blade_r-disc_r)/disc_r <= 0.01, f"bladeR={blade_r:.3f} discR={disc_r:.3f}"))
        # 120 degrees: blade centers relative to each disc center
        if discs and len(blades) >= 3:
            disc_centers = []
            for d in discs:
                dcx = (min(v[0] for v in d['vertices']) + max(v[0] for v in d['vertices']))/2.0
                dcy = (min(v[1] for v in d['vertices']) + max(v[1] for v in d['vertices']))/2.0
                disc_centers.append((dcx, dcy))
            groups = {i: [] for i in range(len(discs))}
            for b in blades:
                bcx = (min(v[0] for v in b['vertices']) + max(v[0] for v in b['vertices']))/2.0
                bcy = (min(v[1] for v in b['vertices']) + max(v[1] for v in b['vertices']))/2.0
                dists = [((bcx-dcx)**2+(bcy-dcy)**2, i) for i,(dcx,dcy) in enumerate(disc_centers)]
                groups[min(dists, key=lambda x:x[0])[1]].append((bcx,bcy))
            deg_ok = True
            all_diffs = []
            for i, grp in groups.items():
                if len(grp) < 3:
                    deg_ok = False
                    continue
                dcx, dcy = disc_centers[i]
                angs = sorted(math.degrees(math.atan2(bcy-dcy, bcx-dcx)) for (bcx,bcy) in [g for g in grp][:3])
                diffs = [(angs[(j+1)%3]-angs[j]) % 360 for j in range(2)] + [(angs[0]+360-angs[2]) % 360]
                if not all(abs(d-120) < 8 for d in diffs):
                    deg_ok = False
                all_diffs.extend(diffs)
            checks.append(("blade_120deg", deg_ok, f"diffs={[round(d,1) for d in all_diffs]}"))
        # prop assembly bounds inside body and centered
        if fus_nodes:
            f = fus_nodes[0]
            prop_all = blades+spinners+discs
            prop_inside = True
            prop_centered = True
            for n in prop_all:
                if not (n['xmin'] >= gxmin-0.2 and n['xmax'] <= gxmax+0.2 and
                        n['ymin'] >= -0.2 and n['ymax'] <= gymax+0.2 and
                        n['zmin'] >= gzmin-0.3 and n['zmax'] <= gzmax+0.3):
                    prop_inside = False
            # centered: each prop assembly centered on nearest spinner
            spin_centers = [( (sp['xmin']+sp['xmax'])/2.0, (sp['ymin']+sp['ymax'])/2.0 ) for sp in spinners]
            for n in prop_all:
                if not spinners:
                    continue
                cx = (n['xmin']+n['xmax'])/2.0
                cy = (n['ymin']+n['ymax'])/2.0
                dists = [ (cx-sc[0])**2+(cy-sc[1])**2 for sc in spin_centers ]
                if min(dists) > 0.25:
                    prop_centered = False

            checks.append(("prop_inside_body", len(prop_all)>0 and prop_inside, "ok" if prop_inside else "FAIL"))
            checks.append(("prop_centered", len(prop_all)>0 and prop_centered, "ok" if prop_centered else "FAIL"))
    else:
        checks.append(("no_prop_nodes", len(blades)==0 and len(spinners)==0 and len(discs)==0, f"blades={len(blades)} spinners={len(spinners)} discs={len(discs)}"))

    # closed solid check for wings/tailplanes/fins/canards
    solid_names = [n for n in nodes if any(k in n['name'] for k in ('Wing','HStab','Canard','Fin'))]
    for n in solid_names:
        edge_counts = {}
        for tri in n['faces']:
            for a,b in ((tri[0],tri[1]),(tri[1],tri[2]),(tri[2],tri[0])):
                e = tuple(sorted((a,b)))
                edge_counts[e] = edge_counts.get(e,0)+1
        boundary = sum(1 for c in edge_counts.values() if c == 1)
        checks.append((f"{n['name']}_closed", boundary == 0, f"boundary_edges={boundary}"))

    failed = [c for c in checks if not c[1]]
    status = "PASS" if not failed else "FAIL"
    if failed:
        allpass = False
    print(f"{pid} {style}: {status}")
    for name, ok, detail in checks:
        print(f"   [{'PASS' if ok else 'FAIL'}] {name}: {detail}")

print("\nALL PASS" if allpass else "\nFAILURES PRESENT")
