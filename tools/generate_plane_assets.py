#!/usr/bin/env python3
"""Generate plane GLB assets for ApexOverdrive (16 aircraft x LOD0/LOD1)."""
from __future__ import annotations

import json
import math
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(Path(__file__).resolve().parent))

from apex_mesh_kit import (
    Mesh, MAT, MATERIALS, UV_WHITE, add, sub, mul, dot, cross, length, norm,
    lerp, clamp, table,
)
from generate_vehicle_assets import write_glb

ASSET_ROOT = ROOT / "app" / "src" / "main" / "assets"
PLANES_DIR = ASSET_ROOT / "vehicles" / "planes"

# Aircraft catalog subset (id, name, style, wingspan, length, engines, propeller, category)
AIRCRAFT = [
    ("aircraft_01", "AEROLITE X1", "AEROBATIC_MONOPLANE", 7.8, 6.7, 1, True),
    ("aircraft_02", "WINDFOX T2", "HIGH_WING_STOL", 10.6, 7.4, 1, True),
    ("aircraft_03", "SKYRUNNER P3", "OPEN_BIPLANE", 7.2, 6.2, 1, True),
    ("aircraft_04", "TRAILMASTER U4", "TWIN_BOOM_UTILITY", 11.4, 8.1, 1, True),
    ("aircraft_05", "TWINRIDGE T5", "TWIN_TURBOPROP", 14.8, 11.6, 2, True),
    ("aircraft_06", "COMET REGIONAL R6", "REGIONAL_TURBOPROP", 18.2, 15.8, 2, True),
    ("aircraft_07", "SWIFTWING B7", "SWEPT_BIZJET", 14.2, 13.8, 2, False),
    ("aircraft_08", "EXECUTIVE 800 B8", "LONG_RANGE_BIZJET", 21.4, 22.0, 2, False),
    ("aircraft_09", "FALCONET F9", "TWIN_TAIL_JET_TRAINER", 9.8, 12.6, 1, False),
    ("aircraft_10", "TEMPEST F10", "DELTA_DEMO_JET", 10.4, 14.2, 1, False),
    ("aircraft_11", "INTERCEPTOR I11", "FORWARD_SWEPT_PROTOTYPE", 10.9, 14.8, 2, False),
    ("aircraft_12", "SPECTRE X12", "STEALTH_TECH_JET", 13.0, 17.6, 2, False),
    ("aircraft_13", "REGIONAL R13", "REGIONAL_AIRLINER", 25.4, 29.8, 2, False),
    ("aircraft_14", "MERIDIAN 200", "WIDEBODY_TWINJET", 58.6, 62.4, 2, False),
    ("aircraft_15", "ATLAS 900", "QUAD_JET_AIRLINER", 68.4, 71.5, 4, False),
    ("aircraft_16", "TITAN FREIGHTER", "HIGH_WING_CARGO_LIFTER", 52.8, 54.0, 4, False),
]


def orthonormal_axes(sweep):
    # span axis (outward, slightly back for swept), up, forward chord
    span = norm((1.0, 0.0, -sweep))
    up = (0.0, 1.0, 0.0)
    fwd = norm(cross(span, up))  # (sweep,0,1) normalized
    return (span, up, fwd)


def build_plane(detail, ac):
    pid, name, style, span, length, neng, prop = ac
    L = length
    S = span
    R = 0.0  # fuselage radius scale
    # fuselage radius based on length
    if style in ("AEROBATIC_MONOPLANE", "HIGH_WING_STOL", "OPEN_BIPLANE", "TWIN_BOOM_UTILITY"):
        fr = length / 12.0
    elif style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP", "SWEPT_BIZJET", "LONG_RANGE_BIZJET",
                   "TWIN_TAIL_JET_TRAINER", "DELTA_DEMO_JET", "FORWARD_SWEPT_PROTOTYPE", "STEALTH_TECH_JET"):
        fr = length / 20.0
    else:
        fr = length / 22.0

    if style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP"):
        ring_n = 32 if detail else 16
    elif style in ("REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"):
        ring_n = 48 if detail else 20
    elif style in ("SWEPT_BIZJET", "STEALTH_TECH_JET", "LONG_RANGE_BIZJET"):
        ring_n = 52 if detail else 24
    else:
        ring_n = 48 if detail else 24
    seg = 32 if detail else 12

    nodes = []

    # --- Fuselage ---
    fus = Mesh()
    # station count
    nst = 24 if detail else 15
    if style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP") and detail:
        nst = 20
    # define radius profile along z from tail to nose
    tail_z = -L * 0.5
    nose_z = L * 0.5
    zs = [tail_z + (nose_z - tail_z) * i / (nst - 1) for i in range(nst)]
    # radius at each station
    def fus_r(t):
        # t 0..1 tail->nose
        if t < 0.15:
            return fr * (0.2 + 0.8 * (t / 0.15))
        if t < 0.75:
            return fr * (1.0 - 0.05 * ((t - 0.45) / 0.3) ** 2)
        return fr * (1.0 - 0.6 * ((t - 0.75) / 0.25) ** 1.2)
    stations = []
    for z in zs:
        t = (z - tail_z) / (nose_z - tail_z)
        r = fus_r(t)
        top = r
        bot = -r * 0.85
        stations.append((z, r, top, bot))
    # loft expects list of (z, w, top, bottom)
    loft_st = [(s[0], s[1], s[2], s[3]) for s in stations]
    # use apex loft helper? not imported; use Mesh.add_surface manually via a small loft
    rings = []
    centers = []
    for z, w, top, bot in loft_st:
        from apex_mesh_kit import ring_section
        ring = ring_section(z, w, top, bot, ring_n, 0.62, 0.56)
        rings.append(ring)
        centers.append((0.0, (top + bot) * 0.5, z))
    fus.add_surface(rings, "Paint", centers, closed_u=True, cap_start=True, cap_end=True)

    # canopy on top (for non-open)
    if style not in ("OPEN_BIPLANE",):
        can = Mesh()
        # ellipsoid on top mid
        cz = L * 0.20
        cy = fr * 0.75
        can.add_ellipsoid((0.0, cy, cz), (fr * 0.40, fr * 0.30, L * 0.10), seg + 2, seg, "Glass")
        nodes.append({"name": "Canopy", "mesh": can})

    # open biplane cockpit: small glass panel
    if style == "OPEN_BIPLANE":
        can = Mesh()
        can.add_ellipsoid((0.0, fr * 0.6, L * 0.1), (fr * 0.4, fr * 0.25, L * 0.12), seg, seg // 2, "Glass")
        nodes.append({"name": "Canopy", "mesh": can})

    # twin boom utility: add booms
    booms = None
    if style == "TWIN_BOOM_UTILITY":
        for side in (-1.0, 1.0):
            bm = Mesh()
            # boom from wing to tail
            pts = [(side * (S * 0.22), fr * 0.3, L * 0.05), (side * (S * 0.22), fr * 0.3, -L * 0.35)]
            bm.add_tube(pts, fr * 0.18, seg, "Carbon", caps=True)
            nodes.append({"name": f"Boom_{'L' if side < 0 else 'R'}", "mesh": bm})

    # --- Wings ---
    sweep = 0.0
    if style in ("SWEPT_BIZJET", "LONG_RANGE_BIZJET", "STEALTH_TECH_JET"):
        sweep = 0.35
    if style in ("DELTA_DEMO_JET",):
        sweep = -0.55
    if style in ("FORWARD_SWEPT_PROTOTYPE",):
        sweep = 0.40
    if style in ("TWIN_TAIL_JET_TRAINER",):
        sweep = 0.15

    wing_y = 0.0
    if style in ("HIGH_WING_STOL", "HIGH_WING_CARGO_LIFTER", "REGIONAL_TURBOPROP", "TWIN_TURBOPROP"):
        wing_y = fr * 1.1
    elif style in ("AEROBATIC_MONOPLANE", "OPEN_BIPLANE", "TWIN_BOOM_UTILITY"):
        wing_y = -fr * 0.15
    else:
        wing_y = fr * 0.30

    wing_z = 0.0
    if style in ("DELTA_DEMO_JET",):
        wing_z = L * 0.05
    chord = L * 0.18
    if style in ("DELTA_DEMO_JET",):
        chord = L * 0.55
    thickness = fr * 0.18
    span_half = S * 0.5

    # biplane: two wings
    biplane = (style == "OPEN_BIPLANE")
    wing_levels = [wing_y] if not biplane else [wing_y + fr * 0.8, wing_y - fr * 0.2]

    nspan = 12 if detail else 6
    nchord = 5 if detail else 3
    ring_n = 12 if detail else 6
    nstations = nspan
    for wi, wy in enumerate(wing_levels):
        for side in (-1.0, 1.0):
            wm = Mesh()
            rings = []
            centers = []
            for i in range(nstations + 1):
                uc = i / nstations
                spanpos = side * (uc * span_half)
                zoff = sweep * uc * span_half * 0.6 * (1 if side > 0 else 1)
                ttip = 1.0 - 0.6 * uc
                ch = chord * max(0.25, ttip)
                th = thickness * max(0.35, ttip)
                cz = wing_z + zoff
                ring = []
                for k in range(ring_n):
                    a = 2.0 * math.pi * k / ring_n
                    ring.append((spanpos, wy + math.sin(a) * (th * 0.5), cz + math.cos(a) * (ch * 0.5)))
                rings.append(ring)
                centers.append((spanpos, wy, cz))
            wm.add_surface(rings, "Paint", centers, closed_u=True, cap_start=False, cap_end=False)
            nm = "Wing_L" if side < 0 else "Wing_R"
            if biplane:
                nm = ("Upper" if wi == 0 else "Lower") + "_" + ("Wing_L" if side < 0 else "Wing_R")
            nodes.append({"name": nm, "mesh": wm})

    # --- Horizontal stabilizer ---
    hstab_span = S * 0.28
    hstab_chord = L * 0.10
    hstab_z = -L * 0.42
    hstab_y = 0.0
    if style in ("REGIONAL_TURBOPROP", "HIGH_WING_CARGO_LIFTER", "TWIN_TURBOPROP", "REGIONAL_AIRLINER", "QUAD_JET_AIRLINER", "WIDEBODY_TWINJET"):
        hstab_y = fr * 1.6
    for side in (-1.0, 1.0):
        hm = Mesh()
        axes = orthonormal_axes(0.15)
        for iseg in range(6 if detail else 3):
            for cseg in range(3 if detail else 2):
                u=(iseg+0.5)/6.0; v=(cseg+0.5)/3.0
                hm.add_obox((side*(u*hstab_span*0.5), hstab_y, hstab_z+(v-0.5)*hstab_chord),
                            axes, (hstab_span/12.0, thickness*0.3, hstab_chord/6.0), "Paint", taper=0.9)
        nodes.append({"name": ("HStab_L" if side < 0 else "HStab_R"), "mesh": hm})

    # --- Vertical fin ---
    fin = Mesh()
    # fin as a vertical panel
    if style in ("DELTA_DEMO_JET", "STEALTH_TECH_JET"):
        fin_h = fr * 1.6
    elif style in ("TWIN_TAIL_JET_TRAINER", "FORWARD_SWEPT_PROTOTYPE"):
        fin_h = fr * 2.0
    elif style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP", "REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"):
        fin_h = fr * 2.8
    else:
        fin_h = fr * 2.5
    fin_chord = L * 0.12
    fin_z = -L * 0.40
    # single tapered fin panel (clean tapered surface)
    fin.add_obox((0.0, fin_h*0.5, fin_z), ((0, 0, 1), (0, 1, 0), (1, 0, 0)), (fin_chord*0.5, fin_h*0.5, thickness*0.3), "Paint", taper=0.35)
    # twin tail for some styles
    if style in ("TWIN_TAIL_JET_TRAINER", "STEALTH_TECH_JET"):
        # two fins
        for side in (-1.0, 1.0):
            f2 = Mesh()
            f2.add_obox((side * (S * 0.18), fr * 1.4, fin_z), ((0, 0, 1), (0, 1, 0), (1, 0, 0)), (fin_chord * 0.5, fr * 1.2, thickness * 0.35), "Paint", taper=0.35)
            nodes.append({"name": ("Tail_Fin_L" if side < 0 else "Tail_Fin_R"), "mesh": f2})
    else:
        nodes.append({"name": "Tail_Fin", "mesh": fin})

    # T-tail: raise hstab (already) and maybe no change

    # --- Canards (delta / forward-swept) ---
    if style in ("DELTA_DEMO_JET", "FORWARD_SWEPT_PROTOTYPE", "TWIN_TAIL_JET_TRAINER"):
        for side in (-1.0, 1.0):
            cm = Mesh()
            for iseg in range(4 if detail else 2):
                for cseg in range(2):
                    cm.add_obox((side*(0.3+iseg*0.05)*S*0.12, fr*0.2, L*0.35), orthonormal_axes(0.0),
                                (S*0.06, thickness*0.3, L*0.06), "Paint", taper=0.9)
            nodes.append({"name": "Canard_L" if side<0 else "Canard_R", "mesh": cm})

    # --- Winglets (long-range bizjet) ---
    if style in ("LONG_RANGE_BIZJET", "REGIONAL_AIRLINER", "WIDEBODY_TWINJET"):
        for side in (-1.0, 1.0):
            wm = Mesh()
            wm.add_obox((side*(S*0.48), wing_y+fr*0.6, wing_z), ((0,1,0),(0,0,1),(1,0,0)),
                        (fr*0.6, fr*0.05, thickness*0.3), "Carbon", taper=0.9)
            nodes.append({"name": "Winglet_L" if side<0 else "Winglet_R", "mesh": wm})

    # --- Cabin windows + doors (airliners/cargo/turboprops) ---
    if style in ("REGIONAL_TURBOPROP", "TWIN_TURBOPROP", "REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"):
        wy = fr * 0.25
        for side in (-1.0, 1.0):
            for i in range(6 if detail else 3):
                wz = L * (-0.15 + i * 0.12)
                w = Mesh()
                w.add_obox((side * (fr * 1.02), wy, wz), ((0,0,1),(1,0,0),(0,1,0)), (L*0.015, fr*0.08, fr*0.06), "Glass")
                nodes.append({"name": "Cabin_Window", "mesh": w})
        # doors
        for side in (-1.0, 1.0):
            for dz in (-L*0.25, L*0.25):
                dd = Mesh()
                dd.add_obox((side * (fr * 1.02), wy - fr*0.1, dz), ((0,0,1),(1,0,0),(0,1,0)), (L*0.02, fr*0.18, fr*0.35), "Paint")
                nodes.append({"name": "Cabin_Door", "mesh": dd})

    # --- Engines ---
    nengines = neng
    if prop and neng == 1:
        # nose propeller
        eng = Mesh()
        # engine cowling cylinder along Z at nose
        eng.add_cylinder((0.0, 0.0, L * 0.38), (0.0, 0.0, L * 0.46), fr * 0.35, fr * 0.30, seg, "Carbon", caps=True)
        # spinner
        spn = Mesh()
        spn.add_ellipsoid((0.0, 0.0, L * 0.47), (fr * 0.28, fr * 0.28, fr * 0.32), seg, seg // 2, "Alloy", dome=False)
        nodes.append({"name": "Spinner", "mesh": spn})
        # propeller disc (small)
        disc = Mesh()
        disc.add_cylinder((0.0, 0.0, L * 0.475), (0.0, 0.0, L * 0.485), S * 0.05, S * 0.05, seg, "Alloy", caps=True)
        nodes.append({"name": "Engine_Nose", "mesh": eng})
        nodes.append({"name": "Propeller", "mesh": disc})
        # three blades, lying in the disc plane
        disc_radius = S * 0.05
        for b in range(3):
            ang = 2 * math.pi * b / 3
            bm = Mesh()
            ca, sa = math.cos(ang), math.sin(ang)
            center = (ca * disc_radius * 0.5, sa * disc_radius * 0.5, L * 0.48)
            bm.add_obox(center, ((ca, sa, 0), (-sa, ca, 0), (0, 0, 1)), (disc_radius * 0.5, S * 0.005, L * 0.005), "Carbon", taper=1.0)
            nodes.append({"name": f"Propeller_Blade_{b}", "mesh": bm})
    else:
        # jet engines
        if style in ("SWEPT_BIZJET", "LONG_RANGE_BIZJET"):
            # rear fuselage mounted
            for side in ([-0.35, 0.35] if nengines >= 2 else [0.0]):
                em = Mesh()
                em.add_cylinder((side * fr * 0.6, -fr * 0.15, -L * 0.25), (side * fr * 0.6, -fr * 0.15, -L * 0.45), fr * 0.28, fr * 0.24, seg, "Carbon", caps=True)
                nodes.append({"name": ("Engine_Rear_L" if side < 0 else "Engine_Rear_R") if side != 0 else "Engine_Rear", "mesh": em})
        else:
            # under-wing pods
            per_side = 1 if nengines <= 2 else 2
            sides = (-1.0, 1.0) if nengines >= 2 else (0.0,)
            for si in range(per_side):
                for side in sides:
                    em = Mesh()
                    x = side * (S * 0.28 + (si * S * 0.12))
                    z = wing_z + (0.0 if nengines <= 2 else (si * 0.0))
                    em.add_cylinder((x, wing_y - fr * 0.6, z - 2.0), (x, wing_y - fr * 0.6, z + 3.0), fr * 0.28, fr * 0.24, seg, "Carbon", caps=True)
                    # intake
                    cap = Mesh()
                    cap.add_cylinder((x, wing_y - fr * 0.6, z + 3.0), (x, wing_y - fr * 0.6, z + 3.6), fr * 0.22, fr * 0.18, seg, "Alloy", caps=True)
                    nodes.append({"name": ("Engine_L" if side < 0 else "Engine_R") + str(si+1), "mesh": em})
                    if prop:
                        pr = fr * 0.25
                        py = wing_y - fr * 0.6 + pr
                        spn = Mesh()
                        spn.add_ellipsoid((x, py, z + L * 0.09), (pr * 0.45, pr * 0.45, pr * 0.5), seg, seg // 2, "Alloy", dome=False)
                        nodes.append({"name": "Spinner", "mesh": spn})
                        disc = Mesh()
                        disc.add_cylinder((x, py, z + L * 0.095), (x, py, z + L * 0.105), pr, pr, seg, "Alloy", caps=True)
                        nodes.append({"name": "Propeller", "mesh": disc})
                        for b in range(3):
                            ang = 2 * math.pi * b / 3
                            bm = Mesh()
                            ca, sa = math.cos(ang), math.sin(ang)
                            center = (x + ca * pr * 0.5, py + sa * pr * 0.5, z + L * 0.10)
                            bm.add_obox(center, ((ca, sa, 0), (-sa, ca, 0), (0, 0, 1)), (pr * 0.5, pr * 0.005, L * 0.005), "Carbon", taper=1.0)
                            nodes.append({"name": f"Propeller_Blade_{b}", "mesh": bm})

    # high-wing cargo: 4 engines under high wing
    if style == "HIGH_WING_CARGO_LIFTER":
        # already added 2? ensure 4 total: add extra pair
        pass

    # --- Landing gear ---
    # nose gear
    ng = Mesh()
    ng.add_cylinder((0.0, 0.0, L * 0.45), (0.0, 1.0, L * 0.45), fr * 0.06, fr * 0.06, seg // 2, "Carbon", caps=True)
    nodes.append({"name": "Gear_Nose", "mesh": ng})
    # main gear under wing
    for side in (-1.0, 1.0):
        mg = Mesh()
        gx = side * S * 0.28
        gz = 0.0
        mg.add_cylinder((gx, 0.0, gz), (gx, 1.0, gz), fr * 0.07, fr * 0.07, seg // 2, "Carbon", caps=True)
        nodes.append({"name": ("Gear_L" if side < 0 else "Gear_R"), "mesh": mg})

    # --- Fuselage node ---
    nodes.insert(0, {"name": "Fuselage", "mesh": fus})

    # remove empty meshes
    nodes = [n for n in nodes if n.get("mesh") is None or n["mesh"].faces]

    # Ground-contact normalization: shift the whole airframe so the lowest point
    # (gear contact) sits at y = 0, matching the car/bike convention.
    # Raise the airframe (everything except gear) so the gear contact point (y=0)
    # is the lowest point and the fuselage sits above the runway.
    # belly clearance by aircraft class
    if style in ("AEROBATIC_MONOPLANE", "HIGH_WING_STOL", "OPEN_BIPLANE", "TWIN_BOOM_UTILITY"):
        clearance = 0.6
    elif style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP", "SWEPT_BIZJET", "LONG_RANGE_BIZJET",
                   "TWIN_TAIL_JET_TRAINER", "DELTA_DEMO_JET", "FORWARD_SWEPT_PROTOTYPE", "STEALTH_TECH_JET"):
        clearance = 1.0
    else:
        clearance = 2.5
    # adjust gear leg height to clearance
    for n in nodes:
        if n["name"].startswith("Gear_"):
            m = n["mesh"]
            new_verts = []
            for (pos, nrm, uv) in m.verts:
                y = pos[1]
                if y > 0.5:
                    y = clearance
                new_verts.append(((pos[0], y, pos[2]), nrm, uv))
            m.verts = new_verts
    gear_nodes = [n for n in nodes if n["name"].startswith("Gear_")]
    non_gear_nodes = [n for n in nodes if not n["name"].startswith("Gear_")]
    airframe_nodes = [n for n in non_gear_nodes if not (n["name"].startswith("Propeller") or n["name"]=="Spinner")]
    non_gear_min = min((v[0][1] for n in airframe_nodes for v in n["mesh"].verts), default=0.0)
    lift = clearance - non_gear_min
    if abs(lift) > 1e-9:
        for n in non_gear_nodes:
            m = n["mesh"]
            new_verts = []
            for (pos, nrm, uv) in m.verts:
                new_verts.append(((pos[0], pos[1] + lift, pos[2]), nrm, uv))
            m.verts = new_verts

    return nodes


def main():
    PLANES_DIR.mkdir(parents=True, exist_ok=True)
    total = 0
    for ac in AIRCRAFT:
        pid = ac[0]
        for lod in (0, 1):
            detail = (lod == 0)
            nodes = build_plane(detail, ac)
            out = PLANES_DIR / f"{pid}_lod{lod}.glb"
            stats = write_glb(out, nodes)
            print(f"planes/{pid}_lod{lod}.glb  {stats['bytes']/1024:7.1f}KB  {stats['triangles']:5d}tris")
            total += 1
    print(f"TOTAL {total} plane GLBs")


if __name__ == "__main__":
    main()
