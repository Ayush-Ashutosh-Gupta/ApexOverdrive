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
    lerp, clamp, table, add_loft, ring_section,
)
from generate_vehicle_assets import write_glb

ASSET_ROOT = ROOT / "app" / "src" / "main" / "assets"
PLANES_DIR = ASSET_ROOT / "vehicles" / "planes"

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
    span = norm((1.0, 0.0, -sweep))
    up = (0.0, 1.0, 0.0)
    fwd = norm(cross(span, up))
    return (span, up, fwd)


def wing_loft(mesh, side, span_half, level_y, sweep, chord, thickness, nspan, ring_n, dihedral, tip_cap=True):
    rings = []
    centers = []
    for i in range(nspan + 1):
        uc = i / nspan
        spanpos = side * (uc * span_half)
        y = level_y + math.tan(dihedral) * (uc * span_half)
        z = sweep * uc * span_half * 0.6
        ttip = 1.0 - 0.55 * uc
        ch = chord * max(0.30, ttip)
        th = thickness * max(0.40, ttip)
        ring = []
        for k in range(ring_n):
            a = 2.0 * math.pi * k / ring_n
            ca, sa = math.cos(a), math.sin(a)
            yy = y + (th * 0.5) * (sa * 0.85 + 0.15 * (1.0 if sa >= 0 else -0.6))
            zz = z + (ch * 0.5) * ca
            ring.append((spanpos, yy, zz))
        rings.append(ring)
        centers.append((spanpos, y, z))
    mesh.add_surface(rings, "Paint", centers, None, closed_u=True, cap_start=False, cap_end=tip_cap)


def fin_loft(mesh, fin_h, fin_chord, fin_z, n, ring_n, sweep=0.0):
    rings = []
    centers = []
    for i in range(n + 1):
        uc = i / n
        y = uc * fin_h
        ch = fin_chord * (1.0 - 0.70 * uc)
        th = ch * 0.09
        z = fin_z - sweep * uc * fin_h * 0.3
        ring = []
        for k in range(ring_n):
            a = 2.0 * math.pi * k / ring_n
            ca, sa = math.cos(a), math.sin(a)
            x = (th * 0.5) * ca
            zz = z + (ch * 0.5) * sa
            ring.append((x, y, zz))
        rings.append(ring)
        centers.append((0.0, y, z))
    mesh.add_surface(rings, "Paint", centers, None, closed_u=True, cap_start=False, cap_end=True)


def build_plane(detail, ac):
    pid, name, style, span, length, neng, prop = ac
    L = length
    S = span

    if style in ("AEROBATIC_MONOPLANE", "HIGH_WING_STOL", "OPEN_BIPLANE", "TWIN_BOOM_UTILITY"):
        fr = length / 12.0
    elif style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP", "SWEPT_BIZJET", "LONG_RANGE_BIZJET",
                   "TWIN_TAIL_JET_TRAINER", "DELTA_DEMO_JET", "FORWARD_SWEPT_PROTOTYPE", "STEALTH_TECH_JET"):
        fr = length / 20.0
    else:
        fr = length / 22.0

    heavy_styles = {"REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"}
    if style in ("REGIONAL_AIRLINER", "WIDEBODY_TWINJET"):
        ring_n = 32 if detail else 14
        nst = 28 if detail else 14
        nspan = 16 if detail else 8
        ring_n_w = 18 if detail else 10
    elif style in heavy_styles:
        ring_n = 28 if detail else 14
        nst = 24 if detail else 14
        nspan = 14 if detail else 8
        ring_n_w = 16 if detail else 10
    elif style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP"):
        ring_n = 28 if detail else 14
        nst = 24 if detail else 14
        nspan = 14 if detail else 8
        ring_n_w = 16 if detail else 10
    elif style in ("SWEPT_BIZJET", "LONG_RANGE_BIZJET"):
        ring_n = 40 if detail else 14
        nst = 36 if detail else 14
        nspan = 20 if detail else 8
        ring_n_w = 22 if detail else 10
    else:
        ring_n = 36 if detail else 14
        nst = 32 if detail else 14
        nspan = 18 if detail else 8
        ring_n_w = 20 if detail else 10
    seg = 24 if detail else 10

    nodes = []

    # --- Fuselage ---
    fus = Mesh()
    tail_z = -L * 0.5
    nose_z = L * 0.5
    zs = [tail_z + (nose_z - tail_z) * i / (nst - 1) for i in range(nst)]

    def fus_radius(t):
        if t < 0.12:
            return fr * (0.22 + 0.78 * (t / 0.12) ** 0.75)
        if t < 0.72:
            return fr * (1.0 - 0.04 * ((t - 0.42) / 0.30) ** 2)
        return fr * (1.0 - 0.58 * ((t - 0.72) / 0.28) ** 1.15)

    def fus_hump(t):
        return fr * 0.22 * math.exp(-((t - 0.70) / 0.11) ** 2)

    def w_fn(z):
        t = (z - tail_z) / (nose_z - tail_z)
        return fus_radius(t) * 0.92

    def top_fn(z):
        t = (z - tail_z) / (nose_z - tail_z)
        return fus_radius(t) + fus_hump(t)

    def bot_fn(z):
        t = (z - tail_z) / (nose_z - tail_z)
        return -fus_radius(t) * 0.86

    add_loft(fus, zs, w_fn, top_fn, bot_fn, ring_n, 0.72, 0.80, "Paint", cap_start=True, cap_end=True)
    nodes.append({"name": "Fuselage", "mesh": fus})

    # --- Canopy ---
    if style != "OPEN_BIPLANE":
        can = Mesh()
        cz = L * 0.18
        cy = fr * 0.78
        can.add_ellipsoid((0.0, cy, cz), (fr * 0.38, fr * 0.24, L * 0.11), seg, seg // 2, "Glass")
        pts = []
        for k in range(13):
            a = 2.0 * math.pi * k / 12
            pts.append((math.cos(a) * fr * 0.38, cy - fr * 0.16, cz + math.sin(a) * L * 0.11))
        can.add_tube(pts, fr * 0.045, 12, "Carbon", closed=True, caps=False)
        nodes.append({"name": "Canopy", "mesh": can})
    else:
        can = Mesh()
        can.add_ellipsoid((0.0, fr * 0.62, L * 0.10), (fr * 0.36, fr * 0.22, L * 0.11), seg, seg // 2, "Glass")
        nodes.append({"name": "Canopy", "mesh": can})

    # --- Twin booms ---
    if style == "TWIN_BOOM_UTILITY":
        for side in (-1.0, 1.0):
            bm = Mesh()
            pts = [(side * (S * 0.22), fr * 0.30, L * 0.05), (side * (S * 0.22), fr * 0.30, -L * 0.38)]
            bm.add_tube(pts, fr * 0.18, seg, "Carbon", caps=True)
            nodes.append({"name": ("Boom_L" if side < 0 else "Boom_R"), "mesh": bm})

    # --- Sweep ---
    sweep = 0.0
    if style in ("SWEPT_BIZJET", "LONG_RANGE_BIZJET", "STEALTH_TECH_JET"):
        sweep = 0.35
    if style in ("DELTA_DEMO_JET",):
        sweep = -0.55
    if style in ("FORWARD_SWEPT_PROTOTYPE",):
        sweep = -0.40
    if style in ("TWIN_TAIL_JET_TRAINER",):
        sweep = 0.15

    wing_y = 0.0
    if style in ("HIGH_WING_STOL", "HIGH_WING_CARGO_LIFTER", "REGIONAL_TURBOPROP", "TWIN_TURBOPROP"):
        wing_y = fr * 1.15
    elif style in ("AEROBATIC_MONOPLANE", "OPEN_BIPLANE", "TWIN_BOOM_UTILITY"):
        wing_y = -fr * 0.15
    else:
        wing_y = fr * 0.30

    wing_z = 0.0
    if style in ("DELTA_DEMO_JET",):
        wing_z = L * 0.05

    chord = L * 0.16
    if style in ("DELTA_DEMO_JET",):
        chord = L * 0.48
    if style in ("AEROBATIC_MONOPLANE",):
        chord = L * 0.22
    thickness = chord * 0.13
    span_half = S * 0.5
    dihedral = 0.05

    biplane = (style == "OPEN_BIPLANE")
    wing_levels = [wing_y] if not biplane else [wing_y + fr * 0.75, wing_y - fr * 0.15]

    nstations = nspan
    for wi, wy in enumerate(wing_levels):
        for side in (-1.0, 1.0):
            wm = Mesh()
            wing_loft(wm, side, span_half, wy, sweep, chord, thickness, nstations, ring_n_w, dihedral, tip_cap=True)
            nm = "Wing_L" if side < 0 else "Wing_R"
            if biplane:
                nm = ("Upper" if wi == 0 else "Lower") + "_" + ("Wing_L" if side < 0 else "Wing_R")
            nodes.append({"name": nm, "mesh": wm})

    # --- Horizontal stabilizer ---
    hstab_span = S * 0.26
    hstab_chord = L * 0.09
    hstab_z = -L * 0.40
    hstab_y = 0.0
    if style in ("REGIONAL_TURBOPROP", "HIGH_WING_CARGO_LIFTER", "TWIN_TURBOPROP", "REGIONAL_AIRLINER", "QUAD_JET_AIRLINER", "WIDEBODY_TWINJET"):
        hstab_y = fr * 1.5
    hstab_th = hstab_chord * 0.10
    for side in (-1.0, 1.0):
        hm = Mesh()
        wing_loft(hm, side, hstab_span * 0.5, hstab_y, 0.12, hstab_chord, hstab_th, 7 if detail else 4, 10 if detail else 6, 0.0, tip_cap=True)
        new_verts = []
        for (pos, nrm, uv) in hm.verts:
            new_verts.append(((pos[0], pos[1], pos[2] + hstab_z), nrm, uv))
        hm.verts = new_verts
        nodes.append({"name": ("HStab_L" if side < 0 else "HStab_R"), "mesh": hm})

    # --- Vertical fin ---
    fin_h = fr * 2.0
    if style == "LONG_RANGE_BIZJET":
        fin_h = fr * 2.6
    if style in ("DELTA_DEMO_JET", "STEALTH_TECH_JET"):
        fin_h = fr * 1.6
    if style in ("TWIN_TAIL_JET_TRAINER", "FORWARD_SWEPT_PROTOTYPE"):
        fin_h = fr * 2.0
    if style == "LONG_RANGE_BIZJET":
        fin_h = fr * 2.6
    if style in ("TWIN_TURBOPROP", "REGIONAL_TURBOPROP", "REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"):
        fin_h = fr * 2.8
    fin_chord = L * 0.11
    fin_z = -L * 0.38

    if style in ("TWIN_TAIL_JET_TRAINER", "STEALTH_TECH_JET"):
        for side in (-1.0, 1.0):
            f2 = Mesh()
            f2.add_obox((side * (S * 0.18), fr * 1.4, fin_z), ((0, 0, 1), (0, 1, 0), (1, 0, 0)), (fin_chord * 0.5, fr * 1.2, thickness * 0.35), "Paint", taper=0.35)
            nodes.append({"name": ("Tail_Fin_L" if side < 0 else "Tail_Fin_R"), "mesh": f2})
    else:
        fin = Mesh()
        fin.add_obox((0.0, fin_h * 0.5, fin_z), ((0, 0, 1), (0, 1, 0), (1, 0, 0)), (fin_chord * 0.5, fin_h * 0.5, thickness * 0.3), "Paint", taper=0.35)
        nodes.append({"name": "Tail_Fin", "mesh": fin})

    # --- Canards ---
    if style in ("DELTA_DEMO_JET", "FORWARD_SWEPT_PROTOTYPE", "TWIN_TAIL_JET_TRAINER"):
        for side in (-1.0, 1.0):
            cm = Mesh()
            wing_loft(cm, side, S * 0.12, fr * 0.20, 0.0, L * 0.08, L * 0.08 * 0.13, 5 if detail else 3, 8 if detail else 4, 0.0, tip_cap=True)
            nv2 = []
            for (pos, nrm, uv) in cm.verts:
                nv2.append(((pos[0], pos[1], pos[2] + L * 0.30), nrm, uv))
            cm.verts = nv2
            nodes.append({"name": ("Canard_L" if side < 0 else "Canard_R"), "mesh": cm})

    # --- Winglets ---
    if style in ("LONG_RANGE_BIZJET", "REGIONAL_AIRLINER", "WIDEBODY_TWINJET"):
        for side in (-1.0, 1.0):
            wm2 = Mesh()
            wm2.add_obox((side * (S * 0.48), wing_y + fr * 0.6, wing_z), ((0, 1, 0), (0, 0, 1), (1, 0, 0)),
                         (fr * 0.06, fr * 0.6, thickness * 0.3), "Carbon", taper=0.9)
            nodes.append({"name": ("Winglet_L" if side < 0 else "Winglet_R"), "mesh": wm2})

    # --- Cabin windows ---
    if style in ("REGIONAL_TURBOPROP", "TWIN_TURBOPROP", "REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"):
        wy = fr * 0.25
        for side in (-1.0, 1.0):
            for i in range(6 if detail else 3):
                wz = L * (-0.15 + i * 0.12)
                w = Mesh()
                w.add_obox((side * (fr * 1.02), wy, wz), ((0, 0, 1), (1, 0, 0), (0, 1, 0)), (L * 0.015, fr * 0.08, fr * 0.06), "Glass")
                nodes.append({"name": "Cabin_Window", "mesh": w})
        for side in (-1.0, 1.0):
            for dz in (-L * 0.25, L * 0.25):
                dd = Mesh()
                dd.add_obox((side * (fr * 1.02), wy - fr * 0.1, dz), ((0, 0, 1), (1, 0, 0), (0, 1, 0)), (L * 0.02, fr * 0.18, fr * 0.35), "Paint")
                nodes.append({"name": "Cabin_Door", "mesh": dd})

    # --- Engines ---
    if prop and neng == 1:
        eng = Mesh()
        eng.add_cylinder((0.0, 0.0, L * 0.36), (0.0, 0.0, L * 0.46), fr * 0.34, fr * 0.30, seg, "Carbon", caps=True)
        nodes.append({"name": "Engine_Nose", "mesh": eng})
        spn = Mesh()
        spn.add_ellipsoid((0.0, 0.0, L * 0.48), (fr * 0.26, fr * 0.26, fr * 0.30), seg, seg // 2, "Alloy", dome=False)
        nodes.append({"name": "Spinner", "mesh": spn})
        disc = Mesh()
        disc.add_cylinder((0.0, 0.0, L * 0.47), (0.0, 0.0, L * 0.485), S * 0.06, S * 0.06, seg, "Alloy", caps=True)
        nodes.append({"name": "Propeller", "mesh": disc})
        disc_radius = S * 0.06
        for b in range(3):
            ang = 2 * math.pi * b / 3
            ca, sa = math.cos(ang), math.sin(ang)
            bm = Mesh()
            radial = (ca, sa, 0.0)
            tang = (-sa, ca, 0.0)
            fwd = (0.0, 0.0, 1.0)
            center = (ca * disc_radius * 0.49, sa * disc_radius * 0.49, L * 0.48)
            bm.add_obox(center, (radial, tang, fwd), (disc_radius * 0.49, S * 0.012, disc_radius * 0.05), "Carbon", taper=1.0)
            nodes.append({"name": f"Propeller_Blade_{b}", "mesh": bm})
    else:
        if style in ("SWEPT_BIZJET", "LONG_RANGE_BIZJET"):
            for side in ([-0.35, 0.35] if neng >= 2 else [0.0]):
                em = Mesh()
                em.add_cylinder((side * fr * 0.6, -fr * 0.15, -L * 0.25), (side * fr * 0.6, -fr * 0.15, -L * 0.45), fr * 0.28, fr * 0.24, seg, "Carbon", caps=True)
                nodes.append({"name": ("Engine_Rear_L" if side < 0 else "Engine_Rear_R") if side != 0 else "Engine_Rear", "mesh": em})
        else:
            per_side = 1 if neng <= 2 else 2
            sides = (-1.0, 1.0) if neng >= 2 else (0.0,)
            for si in range(per_side):
                for side in sides:
                    em = Mesh()
                    x = side * (S * 0.28 + (si * S * 0.12))
                    z = wing_z
                    em.add_cylinder((x, wing_y - fr * 0.5, z - L * 0.08), (x, wing_y - fr * 0.5, z + L * 0.12), fr * 0.22, fr * 0.18, seg, "Carbon", caps=True)
                    lip_pts = []
                    for k in range(seg + 1):
                        a = 2.0 * math.pi * k / seg
                        lip_pts.append((x + math.cos(a) * fr * 0.24, wing_y - fr * 0.5 + math.sin(a) * fr * 0.24, z - L * 0.08))
                    lip = Mesh()
                    lip.add_tube(lip_pts, 0.03, 6, "Alloy", closed=True, caps=False)
                    ex = Mesh()
                    ex.add_ellipsoid((x, wing_y - fr * 0.5, z + L * 0.14), (fr * 0.14, fr * 0.14, fr * 0.18), seg // 2, seg // 3, "Carbon", dome=False)
                    py = Mesh()
                    py.add_obox((x * 0.5, (wing_y + (wing_y - fr * 0.5)) * 0.5, z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (abs(x) * 0.5, fr * 0.08, L * 0.04), "Carbon", taper=0.8)
                    nodes.append({"name": "Engine_Pod", "mesh": em})
                    nodes.append({"name": "Engine_Intake", "mesh": lip})
                    nodes.append({"name": "Engine_Exhaust", "mesh": ex})
                    nodes.append({"name": "Engine_Pylon", "mesh": py})
                    if prop:
                        pr = fr * 0.12
                        pyy = wing_y - fr * 0.5
                        spn = Mesh()
                        spn.add_ellipsoid((x, pyy, z + L * 0.05), (pr * 0.45, pr * 0.45, pr * 0.5), seg, seg // 2, "Alloy", dome=False)
                        nodes.append({"name": "Spinner", "mesh": spn})
                        disc = Mesh()
                        disc.add_cylinder((x, pyy, z + L * 0.045), (x, pyy, z + L * 0.055), pr, pr, seg, "Alloy", caps=True)
                        nodes.append({"name": "Propeller", "mesh": disc})
                        for b in range(3):
                            ang = 2 * math.pi * b / 3
                            ca, sa = math.cos(ang), math.sin(ang)
                            bm = Mesh()
                            center = (x + ca * pr * 0.45, pyy + sa * pr * 0.45, z + L * 0.05)
                            bm.add_obox(center, ((ca, sa, 0), (-sa, ca, 0), (0, 0, 1)), (pr * 0.50, pr * 0.012, pr * 0.05), "Carbon", taper=1.0)
                            nodes.append({"name": f"Propeller_Blade_{b}", "mesh": bm})
            if neng >= 4 and per_side == 1:
                for side in (-1.0, 1.0):
                    em = Mesh()
                    x = side * (S * 0.42)
                    z = wing_z
                    em.add_cylinder((x, wing_y - fr * 0.5, z - L * 0.08), (x, wing_y - fr * 0.5, z + L * 0.12), fr * 0.20, fr * 0.16, seg, "Carbon", caps=True)
                    nodes.append({"name": "Engine_Pod", "mesh": em})

    # --- Landing gear ---
    light_styles = {"AEROBATIC_MONOPLANE", "HIGH_WING_STOL", "OPEN_BIPLANE", "TWIN_BOOM_UTILITY"}
    heavy_styles = {"REGIONAL_AIRLINER", "WIDEBODY_TWINJET", "QUAD_JET_AIRLINER", "HIGH_WING_CARGO_LIFTER"}
    if style in light_styles:
        clearance = 0.6
    elif style in heavy_styles:
        clearance = 2.5
    else:
        clearance = 1.0

    ng = Mesh()
    ng.add_cylinder((0.0, 0.0, L * 0.42), (0.0, clearance, L * 0.42), fr * 0.06, fr * 0.06, seg // 2, "Carbon", caps=True)
    nw = Mesh()
    nw.add_cylinder((-fr * 0.08, clearance, L * 0.42), (fr * 0.08, clearance, L * 0.42), fr * 0.16, fr * 0.16, seg, "Rubber", caps=True)
    nw2 = Mesh()
    nw2.add_cylinder((-fr * 0.05, clearance, L * 0.42), (fr * 0.05, clearance, L * 0.42), fr * 0.08, fr * 0.08, seg // 2, "Alloy", caps=True)
    nodes.append({"name": "Gear_Nose", "mesh": ng})
    nodes.append({"name": "Gear_Nose_Wheel", "mesh": nw})
    nodes.append({"name": "Gear_Nose_Hub", "mesh": nw2})

    for side in (-1.0, 1.0):
        mg = Mesh()
        gx = side * S * 0.28
        gz = 0.0
        mg.add_cylinder((gx, 0.0, gz), (gx, clearance, gz), fr * 0.07, fr * 0.07, seg // 2, "Carbon", caps=True)
        mw = Mesh()
        mw.add_cylinder((gx - fr * 0.09, clearance, gz), (gx + fr * 0.09, clearance, gz), fr * 0.18, fr * 0.18, seg, "Rubber", caps=True)
        mh = Mesh()
        mh.add_cylinder((gx - fr * 0.06, clearance, gz), (gx + fr * 0.06, clearance, gz), fr * 0.09, fr * 0.09, seg // 2, "Alloy", caps=True)
        nodes.append({"name": ("Gear_L" if side < 0 else "Gear_R"), "mesh": mg})
        nodes.append({"name": ("Gear_L_Wheel" if side < 0 else "Gear_R_Wheel"), "mesh": mw})
        nodes.append({"name": ("Gear_L_Hub" if side < 0 else "Gear_R_Hub"), "mesh": mh})

    # --- Ground normalization ---
    gear_nodes = [n for n in nodes if n["name"].startswith("Gear_")]
    non_gear_nodes = [n for n in nodes if not n["name"].startswith("Gear_")]
    airframe_nodes = [n for n in non_gear_nodes if not (n["name"].startswith("Propeller") or n["name"] == "Spinner")]
    non_gear_min = min((v[0][1] for n in airframe_nodes for v in n["mesh"].verts), default=0.0)
    lift = clearance - non_gear_min
    if abs(lift) > 1e-9:
        for n in non_gear_nodes:
            m = n["mesh"]
            new_verts = []
            for (pos, nrm, uv) in m.verts:
                new_verts.append(((pos[0], pos[1] + lift, pos[2]), nrm, uv))
            m.verts = new_verts

    nodes = [n for n in nodes if n.get("mesh") is None or n["mesh"].faces]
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

