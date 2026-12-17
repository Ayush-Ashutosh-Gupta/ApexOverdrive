#!/usr/bin/env python3
"""Rebuild Apex Overdrive's compact GLB vehicle fleet and liveries.

Usage:
    python3 tools/generate_vehicle_assets.py [--preview DIR]

Requires Pillow for the WebP liveries (pip install pillow).  The generated
assets are checked in, so normal Android builds do not need Python.

Design goals:
  * Real glTF 2.0 binary (.glb) LOD0 + LOD1 meshes for every car and bike style
    referenced by assets/vehicles/vehicle_manifest.json.
  * Smooth lofted bodywork, separate wheels / fork / rider / lights, multi-spoke
    wheels, aero parts and race livery UVs.
  * Lean byte budgets: uint16 indices, no embedded textures, shared archetypes
    (one pair of GLBs serves every colour variant in the catalog), tiny WebP
    livery masks.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import random
import struct
from dataclasses import dataclass, field
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSET_ROOT = ROOT / "app" / "src" / "main" / "assets"
MANIFEST = ASSET_ROOT / "vehicles" / "vehicle_manifest.json"

# White livery patch sampled by non-paint nodes (chassis, glass, trims, lights).
UV_WHITE = (0.012, 0.012)
LIVERY_HERO_UV = (0.34, 0.10)

MATERIALS = [
    # name, baseColor, metallic, roughness, emissive
    ("Paint", (1.0, 1.0, 1.0), 0.55, 0.20, None),
    ("Carbon", (0.050, 0.055, 0.066), 0.36, 0.34, None),
    ("Trim", (1.0, 1.0, 1.0), 0.42, 0.30, None),
    ("Accent", (1.0, 1.0, 1.0), 0.50, 0.24, None),
    ("Glass", (0.06, 0.10, 0.15), 0.62, 0.08, None),
    ("Headlight", (0.92, 0.96, 1.0), 0.10, 0.14, (0.86, 0.92, 1.0)),
    ("Brake", (1.0, 0.07, 0.10), 0.10, 0.20, (1.0, 0.10, 0.12)),
    ("Rubber", (0.034, 0.034, 0.040), 0.0, 0.92, None),
    ("Alloy", (0.62, 0.65, 0.70), 0.88, 0.22, None),
    ("BrakeDisc", (0.32, 0.34, 0.38), 0.80, 0.34, None),
    ("Leather", (0.075, 0.085, 0.10), 0.05, 0.60, None),
    ("SuitPanel", (0.72, 0.75, 0.80), 0.10, 0.42, None),
    ("Visor", (0.04, 0.16, 0.24), 0.82, 0.08, None),
    ("Chrome", (0.82, 0.85, 0.90), 0.95, 0.12, None),
    ("Whitewall", (0.86, 0.86, 0.82), 0.0, 0.70, None),
    ("GlowWhite", (0.82, 0.92, 1.0), 0.10, 0.15, (0.82, 0.92, 1.0)),
    ("Interior", (0.025, 0.027, 0.032), 0.05, 0.78, None),
]
MAT = {name: idx for idx, (name, *_rest) in enumerate(MATERIALS)}

V = tuple[float, float, float]


# ---------------------------------------------------------------------------
# Small math helpers
# ---------------------------------------------------------------------------
def add(a: V, b: V) -> V:
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


def sub(a: V, b: V) -> V:
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def mul(a: V, s: float) -> V:
    return (a[0] * s, a[1] * s, a[2] * s)


def dot(a: V, b: V) -> float:
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def cross(a: V, b: V) -> V:
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def length(a: V) -> float:
    return math.sqrt(dot(a, a))


def norm(a: V) -> V:
    l = length(a)
    if l < 1e-9:
        return (0.0, 1.0, 0.0)
    return (a[0] / l, a[1] / l, a[2] / l)


def lerp(a: float, b: float, t: float) -> float:
    return a + (b - a) * t


def clamp(x: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, x))


def smoothstep(t: float) -> float:
    t = clamp(t, 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def table(tbl: list[tuple[float, float]], x: float) -> float:
    """Smoothly interpolate a monotonic table [(x, y), ...]."""
    if x <= tbl[0][0]:
        return tbl[0][1]
    if x >= tbl[-1][0]:
        return tbl[-1][1]
    for i in range(len(tbl) - 1):
        x0, y0 = tbl[i]
        x1, y1 = tbl[i + 1]
        if x0 <= x <= x1:
            t = smoothstep((x - x0) / (x1 - x0))
            return lerp(y0, y1, t)
    return tbl[-1][1]


# ---------------------------------------------------------------------------
# Mesh accumulator
# ---------------------------------------------------------------------------
@dataclass
class Mesh:
    verts: list[tuple[V, V, tuple[float, float]]] = field(default_factory=list)
    faces: list[tuple[int, int, int, int]] = field(default_factory=list)
    offset: V = (0.0, 0.0, 0.0)

    def _p(self, p: V) -> V:
        return (p[0] - self.offset[0], p[1] - self.offset[1], p[2] - self.offset[2])

    def _uv(self, uv: tuple[float, float] | None) -> tuple[float, float]:
        return UV_WHITE if uv is None else uv

    def add_flat_tri(self, a: V, b: V, c: V, mat: str, uv=None, ref: V | None = None) -> None:
        n = cross(sub(b, a), sub(c, a))
        if length(n) < 1e-10:
            return
        if ref is not None and dot(n, sub(mul(add(add(a, b), c), 1.0 / 3.0), ref)) < 0.0:
            b, c = c, b
            n = mul(n, -1.0)
        n = norm(n)
        base = len(self.verts)
        u = self._uv(uv)
        for p in (a, b, c):
            self.verts.append((self._p(p), n, u))
        self.faces.append((base, base + 1, base + 2, MAT[mat]))

    def add_flat_quad(self, a: V, b: V, c: V, d: V, mat: str, ref: V | None = None, uv=None) -> None:
        n = cross(sub(b, a), sub(c, a))
        if length(n) < 1e-10:
            n = cross(sub(c, a), sub(d, a))
        if length(n) < 1e-10:
            return
        r = ref if ref is not None else mul(add(add(a, b), add(c, d)), 0.25)
        if dot(n, sub(mul(add(add(a, b), add(c, d)), 0.25), r)) < 0.0:
            b, d = d, b
            n = mul(n, -1.0)
        n = norm(n)
        base = len(self.verts)
        u = self._uv(uv)
        for p in (a, b, c, d):
            self.verts.append((self._p(p), n, u))
        self.faces.append((base, base + 1, base + 2, MAT[mat]))
        self.faces.append((base, base + 2, base + 3, MAT[mat]))

    def add_obox(
        self,
        center: V,
        axes: tuple[V, V, V],
        half: tuple[float, float, float],
        mat: str,
        taper: float = 1.0,
    ) -> None:
        """Oriented box. axes = (right, up, forward); taper scales the +U face."""
        ax, ay, az = (norm(v) for v in axes)
        hx, hy, hz = half

        def p(sx: float, sy: float, sz: float) -> V:
            tx = taper if sy > 0 else 1.0
            return add(center, add(mul(ax, sx * hx * tx), add(mul(ay, sy * hy), mul(az, sz * hz))))

        q = [
            (p(-1, -1, 1), p(1, -1, 1), p(1, 1, 1), p(-1, 1, 1)),      # +Z
            (p(1, -1, -1), p(-1, -1, -1), p(-1, 1, -1), p(1, 1, -1)),  # -Z
            (p(1, -1, 1), p(1, -1, -1), p(1, 1, -1), p(1, 1, 1)),      # +X
            (p(-1, -1, -1), p(-1, -1, 1), p(-1, 1, 1), p(-1, 1, -1)),  # -X
            (p(-1, 1, 1), p(1, 1, 1), p(1, 1, -1), p(-1, 1, -1)),      # +Y
            (p(-1, -1, -1), p(1, -1, -1), p(1, -1, 1), p(-1, -1, 1)),  # -Y
        ]
        for face in q:
            self.add_flat_quad(*face, mat, ref=center)

    def add_box(self, center: V, half: tuple[float, float, float], mat: str) -> None:
        self.add_obox(center, ((1, 0, 0), (0, 1, 0), (0, 0, 1)), half, mat)

    def add_tube(
        self,
        points: list[V],
        radii: float | list[float],
        sides: int,
        mat: str,
        closed: bool = False,
        caps: bool = True,
        ref_center: V | None = None,
    ) -> None:
        """Smooth tube swept along a 3D polyline."""
        if len(points) < 2:
            return
        n = len(points)
        radii_list = [radii] * n if isinstance(radii, (int, float)) else list(radii)
        rings: list[list[V]] = []
        centers: list[V] = []
        prev_u: V | None = None
        for i, p in enumerate(points):
            if closed:
                t = norm(sub(points[(i + 1) % n], points[(i - 1) % n]))
            elif i == 0:
                t = norm(sub(points[1], points[0]))
            elif i == n - 1:
                t = norm(sub(points[-1], points[-2]))
            else:
                t = norm(sub(points[i + 1], points[i - 1]))
            if prev_u is None:
                ref = (0.0, 1.0, 0.0) if abs(t[1]) < 0.9 else (1.0, 0.0, 0.0)
                u = norm(cross(t, ref))
            else:
                u = sub(prev_u, mul(t, dot(prev_u, t)))
                if length(u) < 1e-5:
                    ref = (0.0, 1.0, 0.0) if abs(t[1]) < 0.9 else (1.0, 0.0, 0.0)
                    u = norm(cross(t, ref))
                else:
                    u = norm(u)
            prev_u = u
            v = norm(cross(u, t))
            r = radii_list[min(i, len(radii_list) - 1)]
            ring = []
            for k in range(sides + 1):
                a = 2.0 * math.pi * k / sides
                ring.append(add(p, add(mul(u, math.cos(a) * r), mul(v, math.sin(a) * r))))
            rings.append(ring)
            centers.append(p)

        base = len(self.verts)
        ncols = sides + 1
        for i in range(n):
            for k in range(ncols):
                self.verts.append((self._p(rings[i][k]), (0.0, 1.0, 0.0), (k / sides, i / max(1, n - 1))))
        segs = n if closed else n - 1
        acc = [0.0] * (n * ncols * 3)
        for i in range(segs):
            i2 = (i + 1) % n
            c_here = mul(add(centers[i], centers[i2]), 0.5)
            for k in range(sides):
                a = base + i * ncols + k
                b = base + i * ncols + k + 1
                c = base + i2 * ncols + k + 1
                d = base + i2 * ncols + k
                pa, pb, pc, pd = (self.verts[j][0] for j in (a, b, c, d))
                face_c = mul(add(add(pa, pb), add(pc, pd)), 0.25)
                outward = sub(face_c, c_here)
                n1 = cross(sub(pb, pa), sub(pc, pa))
                if dot(n1, outward) < 0.0:
                    b, d = d, b
                    n1 = mul(n1, -1.0)
                self.faces.append((a, b, c, MAT[mat]))
                self.faces.append((a, c, d, MAT[mat]))
            # accumulate the outward normals on the shared ring vertices
            ring_a = [base + i * ncols + k for k in range(ncols)]
            ring_b = [base + i2 * ncols + k for k in range(ncols)]
            ra = [rings[i][k] for k in range(ncols)]
            rb = [rings[i2][k] for k in range(ncols)]
            for k in range(sides):
                fn = norm(cross(sub(ra[k + 1], ra[k]), sub(rb[k + 1], ra[k])))
                if dot(fn, sub(mul(add(add(ra[k], ra[k + 1]), add(rb[k], rb[k + 1])), 0.25), c_here)) < 0.0:
                    fn = mul(fn, -1.0)
                for idxk, p in ((ring_a[k], ra[k]), (ring_a[k + 1], ra[k + 1]), (ring_b[k + 1], rb[k + 1]), (ring_b[k], rb[k])):
                    j = idxk - base
                    acc[j * 3] += fn[0]
                    acc[j * 3 + 1] += fn[1]
                    acc[j * 3 + 2] += fn[2]
        for j in range(n * ncols):
            p, _, uv = self.verts[base + j]
            self.verts[base + j] = (p, norm((acc[j * 3], acc[j * 3 + 1], acc[j * 3 + 2])), uv)

        if caps and not closed:
            rc = ref_center if ref_center is not None else mul(add(points[0], points[-1]), 0.5)
            n0 = norm(cross(sub(points[1], points[0]), sub(rings[0][1], rings[0][0])))
            if dot(n0, sub(points[0], points[1])) < 0.0:
                n0 = mul(n0, -1.0)
            for k in range(sides):
                tri = [rings[0][0], rings[0][k + 1], rings[0][k]]
                if dot(cross(sub(tri[1], tri[0]), sub(tri[2], tri[0])), n0) < 0.0:
                    tri[1], tri[2] = tri[2], tri[1]
                idx = [len(self.verts), len(self.verts) + 1, len(self.verts) + 2]
                for pp in tri:
                    self.verts.append((self._p(pp), n0, UV_WHITE))
                self.faces.append((idx[0], idx[1], idx[2], MAT[mat]))
                n1 = norm(cross(sub(points[-2], points[-1]), sub(rings[-1][1], rings[-1][0])))
                if dot(n1, sub(points[-1], points[-2])) < 0.0:
                    n1 = mul(n1, -1.0)
                tri = [rings[-1][0], rings[-1][k], rings[-1][k + 1]]
                if dot(cross(sub(tri[1], tri[0]), sub(tri[2], tri[0])), n1) < 0.0:
                    tri[1], tri[2] = tri[2], tri[1]
                idx = [len(self.verts), len(self.verts) + 1, len(self.verts) + 2]
                for pp in tri:
                    self.verts.append((self._p(pp), n1, UV_WHITE))
                self.faces.append((idx[0], idx[1], idx[2], MAT[mat]))

    def add_ellipsoid(
        self,
        center: V,
        radii: tuple[float, float, float],
        seg: int,
        rings_n: int,
        mat: str,
        dome: bool = False,
    ) -> None:
        """Smooth ellipsoid; dome=True emits only the upper hemisphere."""
        theta_start = 0.0 if dome else -math.pi * 0.5
        theta_end = math.pi * 0.5
        if dome:
            theta_start = 0.0
        rows = rings_n + 1
        cols = seg + 1
        base = len(self.verts)
        for r in range(rows):
            theta = lerp(theta_start, theta_end, r / rings_n)
            ct, st = math.cos(theta), math.sin(theta)
            for c in range(cols):
                phi = 2.0 * math.pi * c / seg
                x = math.cos(phi) * ct
                z = math.sin(phi) * ct
                p = (center[0] + x * radii[0], center[1] + st * radii[1], center[2] + z * radii[2])
                self.verts.append((self._p(p), (0.0, 1.0, 0.0), (c / seg, r / rings_n)))
        acc = [0.0] * (rows * cols * 3)
        for r in range(rings_n):
            for c in range(seg):
                a = base + r * cols + c
                b = a + 1
                d = base + (r + 1) * cols + c
                e = d + 1
                pa, pb, pd, pe = (self.verts[i][0] for i in (a, b, d, e))
                if r == 0 and not dome and math.cos(lerp(theta_start, theta_end, r / rings_n)) < 0:
                    # bottom pole: first row collapses to a single point
                    tris = [(a, e, d)]
                elif r == rings_n - 1 and not dome:
                    tris = [(a, b, d)]
                else:
                    tris = [(a, b, e), (a, e, d)]
                for t in tris:
                    pa, pb, pc = (self.verts[j][0] for j in t)
                    fn = cross(sub(pb, pa), sub(pc, pa))
                    if length(fn) < 1e-10:
                        continue
                    fcm = mul(add(add(pa, pb), pc), 1.0 / 3.0)
                    if dot(fn, sub(fcm, center)) < 0.0:
                        t = (t[0], t[2], t[1])
                        fn = mul(fn, -1.0)
                    self.faces.append((t[0], t[1], t[2], MAT[mat]))
                    for j in t:
                        k = j - base
                        acc[k * 3] += fn[0]
                        acc[k * 3 + 1] += fn[1]
                        acc[k * 3 + 2] += fn[2]
        for j in range(rows * cols):
            p, _, uv = self.verts[base + j]
            if r == 0:
                pass
            self.verts[base + j] = (p, norm((acc[j * 3], acc[j * 3 + 1], acc[j * 3 + 2])), uv)

    def add_cylinder(
        self,
        p0: V,
        p1: V,
        r0: float,
        r1: float,
        seg: int,
        mat: str,
        caps: bool = True,
    ) -> None:
        self.add_tube([p0, p1], [r0, r1], seg, mat, caps=caps)

    def add_surface(
        self,
        rings: list[list[V]],
        mat: str,
        centers: list[V],
        uvs: list[list[tuple[float, float]]] | None = None,
        closed_u: bool = False,
        cap_start: bool = False,
        cap_end: bool = False,
    ) -> None:
        """Add a smooth indexed grid surface. Ring orientation is fixed automatically."""
        ns = len(rings)
        nc = len(rings[0])
        base = len(self.verts)
        cols = nc + (1 if closed_u else 0)
        for s in range(ns):
            for c in range(cols):
                ci = c % nc
                uv = uvs[s][c] if uvs is not None and c < len(uvs[s]) else (c / max(1, nc - 1), s / max(1, ns - 1))
                # when closed, duplicate the first column to carry a clean seam UV
                if closed_u and c == nc and uvs is not None:
                    uv = (1.0, uvs[s][0][1])
                self.verts.append((self._p(rings[s][ci]), (0.0, 1.0, 0.0), uv))
        acc = [0.0] * (ns * cols * 3)
        for s in range(ns - 1):
            c0 = mul(add(centers[s], centers[s + 1]), 0.5)
            for c in range(cols - 1 if closed_u else cols - 1):
                a = base + s * cols + c
                b = a + 1
                d = base + (s + 1) * cols + c
                e = d + 1
                pa, pb, pd, pe = (self.verts[i][0] for i in (a, b, d, e))
                fc = mul(add(add(pa, pb), add(pd, pe)), 0.25)
                for tri in ((a, b, e), (a, e, d)):
                    pa, pb, pc = (self.verts[j][0] for j in tri)
                    fn = cross(sub(pb, pa), sub(pc, pa))
                    if length(fn) < 1e-10:
                        continue
                    outward = sub(fc, centers[s] if dot(fc, centers[s]) > 0 else centers[s])
                    # For lofts the reference is the local axis point (centers per station).
                    axis_c = mul(add(centers[s], centers[s + 1]), 0.5)
                    if dot(fn, sub(fc, axis_c)) < 0.0:
                        tri = (tri[0], tri[2], tri[1])
                        fn = mul(fn, -1.0)
                    self.faces.append((tri[0], tri[1], tri[2], MAT[mat]))
                    for j in tri:
                        k = j - base
                        acc[k * 3] += fn[0]
                        acc[k * 3 + 1] += fn[1]
                        acc[k * 3 + 2] += fn[2]
        for j in range(ns * cols):
            p, _, uv = self.verts[base + j]
            self.verts[base + j] = (p, norm((acc[j * 3], acc[j * 3 + 1], acc[j * 3 + 2])), uv)

        if cap_start:
            self._add_cap(rings[0], centers[0], centers[1] if ns > 1 else centers[0], mat)
        if cap_end:
            self._add_cap(rings[-1], centers[-1], centers[-2] if ns > 1 else centers[-1], mat)

    def _add_cap(self, ring: list[V], center: V, inner: V, mat: str) -> None:
        # Fan cap; outward direction points away from the neighbouring section.
        outward = norm(sub(center, inner))
        cidx = len(self.verts)
        self.verts.append((self._p(center), outward, UV_WHITE))
        for p in ring:
            self.verts.append((self._p(p), outward, UV_WHITE))
        nc = len(ring)
        for i in range(nc):
            a = cidx + 1 + i
            b = cidx + 1 + (i + 1) % nc
            pa, pb, pc = self.verts[a][0], self.verts[b][0], self.verts[cidx][0]
            n = cross(sub(pb, pa), sub(pc, pa))
            if dot(n, outward) < 0.0:
                self.faces.append((cidx, b, a, MAT[mat]))
            else:
                self.faces.append((cidx, a, b, MAT[mat]))

    def add_revolved_closed_profile(
        self,
        profile: list[tuple[float, float]],
        seg: int,
        mat: str,
        center_x: float | None = None,
        center_r: float | None = None,
        axis: str = "x",
    ) -> None:
        """Revolve a closed (axial, radial) 2D profile to make a torus/tyre."""
        np = len(profile)
        cx = sum(p[0] for p in profile) / np if center_x is None else center_x
        cr = sum(p[1] for p in profile) / np if center_r is None else center_r
        rings: list[list[V]] = []
        centers: list[V] = []
        for s in range(seg):
            a = 2.0 * math.pi * s / seg
            ca, sa = math.cos(a), math.sin(a)
            ring: list[V] = []
            for (x, r) in profile:
                if axis == "x":
                    ring.append((x, r * ca, r * sa))
                else:
                    ring.append((r * ca, x, r * sa))
            rings.append(ring)
            if axis == "x":
                centers.append((0.0, cr * ca, cr * sa))
            else:
                centers.append((cr * ca, 0.0, cr * sa))
        # round-trip the profile columns? The profile loop wraps if we close the grid.
        base = len(self.verts)
        cols = np + 1
        for s in range(seg):
            for c in range(cols):
                p = rings[s][c % np]
                self.verts.append((self._p(p), (0.0, 1.0, 0.0), (c / np, s / seg)))
        acc = [0.0] * (seg * cols * 3)
        for s in range(seg):
            s2 = (s + 1) % seg
            for c in range(np):
                a = base + s * cols + c
                b = a + 1
                d = base + s2 * cols + c
                e = base + s2 * cols + c + 1
                # reference is the tube's centroid at this profile step
                c_here = mul(add(centers[s], centers[s2]), 0.5)
                p_center_profile = ((rings[s][c][0] + rings[s][(c + 1) % np][0]) * 0.5,
                                    (rings[s][c][1] + rings[s][(c + 1) % np][1]) * 0.5,
                                    (rings[s][c][2] + rings[s][(c + 1) % np][2]) * 0.5)
                ref = add(mul(c_here, 1.0), sub(p_center_profile, c_here))
                for tri in ((a, b, e), (a, e, d)):
                    pa, pb, pc = (self.verts[j][0] for j in tri)
                    fn = cross(sub(pb, pa), sub(pc, pa))
                    if length(fn) < 1e-10:
                        continue
                    fc = mul(add(add(pa, pb), pc), 1.0 / 3.0)
                    if dot(fn, sub(fc, ref)) < 0.0:
                        tri = (tri[0], tri[2], tri[1])
                        fn = mul(fn, -1.0)
                    self.faces.append((tri[0], tri[1], tri[2], MAT[mat]))
                    for j in tri:
                        k = j - base
                        acc[k * 3] += fn[0]
                        acc[k * 3 + 1] += fn[1]
                        acc[k * 3 + 2] += fn[2]
        for j in range(seg * cols):
            p, _, uv = self.verts[base + j]
            self.verts[base + j] = (p, norm((acc[j * 3], acc[j * 3 + 1], acc[j * 3 + 2])), uv)


def ring_section(z: float, w: float, top: float, bottom: float, n: int, top_exp: float, bot_exp: float) -> list[V]:
    cy = (top + bottom) * 0.5
    hy = (top - bottom) * 0.5
    ring: list[V] = []
    for i in range(n):
        a = 2.0 * math.pi * i / n
        c, s = math.cos(a), math.sin(a)
        if s >= 0.0:
            x = w * math.copysign(abs(c) ** top_exp, c)
            y = cy + hy * (abs(s) ** top_exp)
        else:
            x = w * 0.93 * math.copysign(abs(c) ** bot_exp, c)
            y = cy - hy * (abs(s) ** bot_exp)
        ring.append((x, y, z))
    return ring


def add_loft(
    mesh: Mesh,
    z_values: list[float],
    w_fn,
    top_fn,
    bottom_fn,
    ring_n: int,
    top_exp: float,
    bot_exp: float,
    mat: str,
    u_offset: float = 0.0,
    cap_start: bool = True,
    cap_end: bool = True,
) -> list[tuple[float, float, float, float]]:
    """Loft a superellipse ring along Z. Returns per-station (z, w, top, bottom)."""
    rings: list[list[V]] = []
    centers: list[V] = []
    uvs: list[list[tuple[float, float]]] = []
    stats: list[tuple[float, float, float, float]] = []
    zmin, zmax = z_values[0], z_values[-1]
    for z in z_values:
        w, top, bottom = w_fn(z), top_fn(z), bottom_fn(z)
        ring = ring_section(z, w, top, bottom, ring_n, top_exp, bot_exp)
        rings.append(ring)
        centers.append((0.0, (top + bottom) * 0.5, z))
        v = (z - zmin) / (zmax - zmin)
        uvs.append([(((i / ring_n) + u_offset) % 1.0, v) for i in range(ring_n + 1)])
        stats.append((z, w, top, bottom))
    mesh.add_surface(rings, mat, centers, uvs, closed_u=True, cap_start=cap_start, cap_end=cap_end)
    return stats


# ---------------------------------------------------------------------------
# Shared vehicle parts
# ---------------------------------------------------------------------------
def add_wheel(
    mesh: Mesh,
    radius: float,
    half_width: float,
    seg: int,
    spokes: int,
    hubless: bool = False,
    whitewall: bool = False,
    glow: bool = False,
    detail: bool = True,
) -> None:
    """Wheel centred at origin, axle along X, +Z rolls forward."""
    rim_r = radius * (0.80 if hubless else 0.64)
    hw = half_width
    tire_sec = max(6, seg // 4)
    profile: list[tuple[float, float]] = []
    for i in range(tire_sec * 2):
        a = 2.0 * math.pi * i / (tire_sec * 2)
        # rounded rectangle cross-section; wider tread, narrower beads
        x = hw * math.copysign(abs(math.cos(a)) ** 0.62, math.cos(a))
        rr = (rim_r + radius) * 0.5 + (radius - rim_r) * 0.5 * math.copysign(abs(math.sin(a)) ** 0.58, math.sin(a))
        profile.append((x, rr))
    mesh.add_revolved_closed_profile(profile, seg, "Rubber")
    if whitewall:
        for side in (-1.0, 1.0):
            p0 = (0.0, 0.0, 0.0)
        ring_r = lerp(rim_r, radius, 0.32)
        prof_w = [(-hw * 1.012, ring_r - 0.022), (-hw * 1.012, ring_r + 0.022), (hw * 1.012, ring_r + 0.022), (hw * 1.012, ring_r - 0.022)]
        # thin annular band on both sidewalls via two very slim revolved loops
        for side in (-1.0, 1.0):
            m = mesh
            pts = []
            for i in range(seg):
                a = 2.0 * math.pi * i / seg
                pts.append((side * hw * 1.005, math.cos(a) * ring_r, math.sin(a) * ring_r))
            m.add_tube(pts, 0.017, max(4, seg // 4), "Whitewall", closed=True, caps=False)

    # Rim barrel / hubless ring
    if hubless:
        ring_prof = [(-hw * 0.50, rim_r * 0.86), (-hw * 0.50, rim_r * 1.0), (hw * 0.50, rim_r * 1.0), (hw * 0.50, rim_r * 0.86)]
        mesh.add_revolved_closed_profile(ring_prof, seg, "Alloy", center_r=rim_r * 0.93)
        if glow:
            for side in (-1.0, 1.0):
                pts = [(side * hw * 0.55, math.cos(2 * math.pi * i / seg) * rim_r * 0.94, math.sin(2 * math.pi * i / seg) * rim_r * 0.94) for i in range(seg)]
                mesh.add_tube(pts, 0.012 if detail else 0.018, 4, "GlowWhite", closed=True, caps=False)
        return

    # Alloy rim barrel (lathed cylinder with a lip)
    lip_r = rim_r * 1.035
    mesh.add_cylinder((-hw * 0.68, 0, 0), (hw * 0.68, 0, 0), lip_r, lip_r, seg, "Alloy", caps=False)
    for side in (-1.0, 1.0):
        pts = [(side * hw * 0.68, math.cos(2 * math.pi * i / seg) * lip_r, math.sin(2 * math.pi * i / seg) * lip_r) for i in range(seg)]
        mesh.add_tube(pts, 0.018, 5, "Alloy", closed=True, caps=False)

    # Brake disc + centre hub
    disc_r = rim_r * 0.80
    mesh.add_cylinder((-0.022, 0, 0), (0.022, 0, 0), disc_r, disc_r, max(10, seg // 2), "BrakeDisc", caps=True)
    hub_r = rim_r * 0.20
    mesh.add_cylinder((-hw * 0.82, 0, 0), (hw * 0.82, 0, 0), hub_r, hub_r, max(8, seg // 2), "Alloy", caps=True)
    if detail:
        # perforation rings / hat bolts make the brake assembly read at showroom distance
        for k in range(5):
            a = 2.0 * math.pi * k / 5
            mesh.add_cylinder((hw * 0.12, math.cos(a) * hub_r * 0.62, math.sin(a) * hub_r * 0.62),
                              (hw * 0.16, math.cos(a) * hub_r * 0.62, math.sin(a) * hub_r * 0.62), 0.012, 0.012, 5, "Chrome")

    # Twin-set spokes on both wheel faces
    for side in (-1.0, 1.0):
        sx = side * hw * 0.70
        for k in range(spokes):
            ang = 2.0 * math.pi * k / spokes + (0.14 if side > 0 else 0.0)
            radial = (0.0, math.cos(ang), math.sin(ang))
            tangent = (0.0, -math.sin(ang), math.cos(ang))
            r0 = hub_r * 1.04
            r1 = rim_r * 0.985
            rc = (r0 + r1) * 0.5
            half_len = (r1 - r0) * 0.5
            center = (sx, radial[1] * rc, radial[2] * rc)
            mesh.add_obox(center, ((1, 0, 0), radial, tangent), (hw * 0.16, half_len, 0.030 if detail else 0.048), "Alloy", taper=0.62)
            if detail:
                # split-spoke crown near the rim
                ang2 = ang + 0.075
                rad2 = (0.0, math.cos(ang2), math.sin(ang2))
                tan2 = (0.0, -math.sin(ang2), math.cos(ang2))
                c2 = (sx, rad2[1] * (r0 + r1 * 1.03) * 0.5, rad2[2] * (r0 + r1 * 1.03) * 0.5)
                mesh.add_obox(c2, ((1, 0, 0), rad2, tan2), (hw * 0.13, (r1 - r0) * 0.48, 0.022), "Alloy", taper=0.64)
        if detail:
            # rim lip accent bolts between spoke roots
            for k in range(spokes):
                ang = 2.0 * math.pi * (k + 0.5) / spokes
                c = (sx + side * hw * 0.08, math.cos(ang) * hub_r * 1.05, math.sin(ang) * hub_r * 1.05)
                mesh.add_cylinder(c, (c[0] + side * 0.02, c[1], c[2]), 0.016, 0.016, 5, "Chrome")


def wing_tube(mesh: Mesh, path: list[V], radius: float, mat: str, sides: int, closed: bool = False) -> None:
    mesh.add_tube(path, radius, sides, mat, closed=closed, caps=not closed)


def arch_flare(mesh: Mesh, side: float, x: float, y: float, z: float, r: float, mat: str, sides: int, tube_r: float = 0.036) -> None:
    pts = []
    for a in range(sides + 1):
        ang = math.pi * (-0.12 + 1.24 * a / sides)
        pts.append((side * x, y + math.sin(ang) * r, z + math.cos(ang) * r))
    mesh.add_tube(pts, tube_r, 5, mat, caps=True)


# ---------------------------------------------------------------------------
# Cars
# ---------------------------------------------------------------------------
@dataclass
class CarSpec:
    style: str
    file_stem: str
    half_l: float
    half_w: float
    wheel_r: float
    front_axle: float
    rear_axle: float
    width: list[tuple[float, float]]
    top: list[tuple[float, float]]
    bottom: float
    top_exp: float
    bot_exp: float
    cabin: tuple[float, float, float, float] | None  # z_rear, z_roof_rear, z_roof_front, z_front
    spoiler: str


CAR_SPECS: list[CarSpec] = [
    CarSpec(
        "SUPERCAR", "supercar_apex", 2.26, 0.99, 0.34, 1.36, -1.32,
        [(-1, .72), (-.94, .88), (-.82, .995), (-.62, 1.0), (-.35, .92), (-.05, .91), (.25, .94),
         (.50, 1.0), (.66, .985), (.80, .90), (.91, .73), (.975, .46), (1, .13)],
        [(-1, .79), (-.90, .85), (-.72, .84), (-.50, .79), (-.25, .74), (0, .72), (.25, .70),
         (.48, .65), (.68, .61), (.84, .56), (.94, .50), (1, .39)],
        .165, .62, .56, (-.92, -.30, .20, .86), "wing",
    ),
    CarSpec(
        "HYPERCAR", "hypercar_volt", 2.40, 1.03, 0.335, 1.46, -1.42,
        [(-1, .76), (-.93, .93), (-.80, 1.0), (-.58, 1.0), (-.30, .94), (0, .92), (.25, .94),
         (.48, 1.0), (.66, .975), (.80, .88), (.90, .70), (.965, .43), (1, .12)],
        [(-1, .755), (-.90, .80), (-.70, .79), (-.48, .745), (-.22, .70), (0, .67), (.22, .64),
         (.46, .59), (.66, .55), (.82, .50), (.93, .445), (1, .35)],
        .155, .58, .52, (-1.00, -.36, .12, .82), "low_wing",
    ),
    CarSpec(
        "COUPE", "coupe_phantom", 2.26, 0.95, 0.34, 1.33, -1.34,
        [(-1, .75), (-.93, .90), (-.80, 1.0), (-.58, 1.0), (-.30, .95), (0, .94), (.25, .955),
         (.50, 1.0), (.68, .975), (.82, .89), (.92, .74), (.975, .48), (1, .15)],
        [(-1, .84), (-.90, .88), (-.72, .87), (-.50, .83), (-.25, .80), (0, .79), (.25, .77),
         (.48, .73), (.68, .69), (.84, .64), (.94, .58), (1, .48)],
        .17, .68, .60, (-.92, -.28, .24, .82), "ducktail",
    ),
    CarSpec(
        "SPEEDSTER", "speedster_rs", 2.20, 0.93, 0.335, 1.30, -1.30,
        [(-1, .70), (-.93, .88), (-.80, .995), (-.58, .99), (-.30, .91), (0, .90), (.25, .93),
         (.50, .995), (.68, .965), (.82, .87), (.92, .70), (.975, .45), (1, .13)],
        [(-1, .80), (-.88, .84), (-.68, .82), (-.45, .76), (-.15, .73), (.10, .745), (.30, .76),
         (.52, .69), (.70, .64), (.84, .59), (.94, .53), (1, .43)],
        .16, .64, .56, None, "speedster",
    ),
    CarSpec(
        "MUSCLE", "muscle_inferno", 2.34, 0.97, 0.355, 1.40, -1.38,
        [(-1, .80), (-.95, .94), (-.84, 1.0), (-.58, 1.0), (-.30, .955), (0, .955), (.25, .965),
         (.48, 1.0), (.68, .985), (.84, .91), (.93, .78), (.98, .55), (1, .20)],
        [(-1, .86), (-.92, .90), (-.72, .89), (-.48, .87), (-.20, .86), (0, .855), (.22, .85),
         (.44, .84), (.64, .82), (.80, .78), (.92, .70), (1, .58)],
        .20, .47, .50, (-.86, -.20, .16, .52), "muscle_spoiler",
    ),
]


def build_car(spec: CarSpec, lod: int) -> list[dict]:
    detail = lod == 0
    ring_n = 24 if detail else 12
    stations = 40 if detail else 20
    seg = 28 if detail else 14
    spokes = 5 if spec.style in ("SUPERCAR", "HYPERCAR", "MUSCLE") else 6

    half_l, half_w, wr = spec.half_l, spec.half_w, spec.wheel_r
    fa, ra = spec.front_axle, spec.rear_axle
    z_min, z_max = -half_l, half_l

    def s_of(z: float) -> float:
        return (z - z_min) / (z_max - z_min) * 2.0 - 1.0

    def w_at(z: float) -> float:
        return half_w * table(spec.width, s_of(z))

    def top_at(z: float) -> float:
        return table(spec.top, s_of(z))

    def bottom_at(z: float) -> float:
        arch = 0.44 * math.exp(-abs((z - fa) / 0.32) ** 6) + 0.45 * math.exp(-abs((z - ra) / 0.34) ** 6)
        nose_lift = 0.06 * smoothstep((s_of(z) - 0.78) / 0.22)
        return spec.bottom + arch + nose_lift

    zs = [lerp(z_min, z_max, i / (stations - 1)) for i in range(stations)]
    # ensure clean caps: first/last rings contract
    paint = Mesh()
    add_loft(paint, zs, w_at, top_at, bottom_at, ring_n, spec.top_exp, spec.bot_exp, "Paint", cap_start=True, cap_end=True)

    chassis = Mesh()
    trim = Mesh()
    accent = Mesh()
    glass = Mesh()
    lights = Mesh()
    brakes = Mesh()

    # Underglow floor pan and side skirts
    chassis.add_box((0, spec.bottom - 0.035, 0), (half_w * 0.80, 0.035, half_l * 0.68), "Carbon")
    paint.add_box((0, spec.bottom - 0.02, -half_l * 0.62), (half_w * 0.74, 0.055, 0.10), "Carbon")
    for side in (-1.0, 1.0):
        trim.add_obox(
            (side * (half_w * 0.955), spec.bottom + 0.075, 0.02),
            ((1, 0, 0), (0, 1, 0), (0, 0, 1)),
            (0.040, 0.055, half_l * 0.53),
            "Carbon" if spec.style in ("HYPERCAR", "SUPERCAR") else "Trim",
        )
        if detail:
            # accent blade on the skirt leading edge
            accent.add_obox((side * (half_w * 0.99), spec.bottom + 0.09, -ra - 0.05),
                            ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.022, 0.036, 0.30), "Accent")
            # brake cooling ducts just ahead of the rear wheels
            chassis.add_obox((side * (w_at(-0.46) * 0.975), 0.58, -0.46),
                             ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.035, 0.105, 0.26), "Carbon")
            accent.add_obox((side * (w_at(-0.46) * 1.0), 0.655, -0.46),
                            ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.023, 0.022, 0.29), "Accent")

    # Front splitter + canards + grille
    splitter_z = half_l * 0.79
    chassis.add_obox((0, 0.095, splitter_z + 0.10), ((1, 0, 0), (0, 1, 0), (0, 0, 1)),
                     (half_w * 0.86, 0.028, 0.28), "Carbon")
    accent.add_obox((0, 0.122, splitter_z + 0.36), ((1, 0, 0), (0, 1, 0), (0, 0, 1)),
                    (half_w * 0.74, 0.012, 0.022), "Accent")
    grille_z = z_max - 0.10
    chassis.add_obox((0, bottom_at(grille_z) + 0.14, grille_z),
                     ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (half_w * 0.38, 0.10, 0.055), "Carbon")
    if detail:
        for side in (-1.0, 1.0):
            accent.add_obox((side * half_w * 0.62, bottom_at(grille_z) + 0.16, z_max - 0.18),
                            ((1, 0, 0), (0.30, 0.95, 0), (0, 0, 1)), (0.105, 0.020, 0.085), "Accent")

    # Rear diffuser with vertical fins
    diff_z = -half_l + 0.12
    chassis.add_obox((0, bottom_at(diff_z) + 0.015, diff_z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)),
                     (half_w * 0.74, 0.035, 0.17), "Carbon")
    fins = 5 if detail else 3
    for i in range(fins):
        x = lerp(-half_w * 0.56, half_w * 0.56, i / max(1, fins - 1))
        chassis.add_obox((x, bottom_at(diff_z) + 0.07, diff_z - 0.05),
                         ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.018, 0.085, 0.22), "Carbon")

    # Wheel arch flares
    if detail:
        for side in (-1.0, 1.0):
            arch_flare(trim, side, w_at(fa) * 0.985 + 0.018, wr, fa, wr + 0.055, "Trim", 14, 0.040)
            arch_flare(trim, side, w_at(ra) * 0.985 + 0.018, wr, ra, wr + 0.070, "Trim", 14, 0.046)

    # Cabin / greenhouse
    if spec.cabin is not None:
        zr, zrr, zrf, zf = spec.cabin
        cn = 22 if detail else 11
        c_stations = 13 if detail else 7
        rings, centers, uvs = [], [], []
        roof_h = {"SUPERCAR": 0.37, "HYPERCAR": 0.34, "COUPE": 0.42, "MUSCLE": 0.46, "SPEEDSTER": 0.3}[spec.style]
        max_w = half_w * (0.76 if spec.style != "MUSCLE" else 0.79)
        czs = [lerp(zr, zf, i / (c_stations - 1)) for i in range(c_stations)]
        for z in czs:
            # bell-shaped canopy in side view and plan view
            t = (z - zr) / (zf - zr)
            env_z = math.sin(math.pi * clamp(t, 0.0, 1.0)) ** 0.62
            w = max_w * (0.70 + 0.30 * env_z) * (1.0 - 0.14 * max(0.0, (t - 0.78) / 0.22))
            base = top_at(z) - 0.015
            top = top_at(z) + roof_h * env_z
            half = 10 if detail else 6
            ring, uvrow = [], []
            for j in range(half + 1):
                th = math.pi * j / half
                x = w * math.cos(th)
                y = base + (top - base) * (math.sin(th) ** 0.72)
                ring.append((x, y, z))
                uvrow.append((j / half, t))
            rings.append(ring)
            centers.append((0.0, base, z))
            uvs.append(uvrow)
        glass.add_surface(rings, "Glass", centers, uvs, closed_u=False)
        # roof panel / spine and pillars (secondary trim)
        roof_pts = []
        for z in czs:
            t = (z - zr) / (zf - zr)
            env_z = math.sin(math.pi * clamp(t, 0.0, 1.0)) ** 0.62
            roof_pts.append((0.0, top_at(z) + roof_h * env_z + 0.012, z))
        trim.add_tube(roof_pts, 0.040 if detail else 0.055, 6, "Trim", caps=True)
        if detail:
            for side in (-1.0, 1.0):
                # A-pillars and B-pillars trace the canopy edges
                a_pil, b_pil = [], []
                for k in range(4):
                    za = lerp(zrf, zf - 0.02, k / 3)
                    ta = (za - zr) / (zf - zr)
                    env_a = math.sin(math.pi * clamp(ta, 0.0, 1.0)) ** 0.62
                    wa = max_w * (0.70 + 0.30 * env_a) * (1.0 - 0.14 * max(0.0, (ta - 0.78) / 0.22))
                    ta_y = top_at(za) + 0.02 + roof_h * env_a * 0.96
                    a_pil.append((side * wa * (1.0 - (k / 3) ** 1.6) * 0.92, lerp(top_at(za) + 0.035, ta_y, k / 3), za))
                    zb = lerp(zrr, zrf, k / 3)
                    tb = (zb - zr) / (zf - zr)
                    env_b = math.sin(math.pi * clamp(tb, 0.0, 1.0)) ** 0.62
                    wb = max_w * (0.70 + 0.30 * env_b)
                    b_pil.append((side * wb * 0.97, top_at(zb) + 0.02 + roof_h * env_b * 0.82, zb))
                trim.add_tube(a_pil, 0.028, 5, "Trim", caps=True)
                trim.add_tube(b_pil, 0.034, 5, "Trim", caps=True)
                # C-pillar sweeping into the rear deck
                c_pil = []
                for k in range(4):
                    zc = lerp(zr, zrr, k / 3)
                    tc = (zc - zr) / (zf - zr)
                    env_c = math.sin(math.pi * clamp(tc, 0.0, 1.0)) ** 0.62
                    wc = max_w * (0.70 + 0.30 * env_c)
                    c_pil.append((side * wc * (0.78, 0.88, 0.94, 0.98)[k], top_at(zc) + 0.03 + roof_h * env_c * (0.34, 0.58, 0.80, 0.90)[k], zc))
                trim.add_tube(c_pil, 0.032, 5, "Trim", caps=True)
        # roof scoop / air intake
        if spec.style in ("SUPERCAR", "HYPERCAR") and detail:
            scoop_z = zrr - 0.06
            trim.add_obox((0.0, top_at(scoop_z) + roof_h * 0.90, scoop_z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)),
                          (0.095, 0.055, 0.17), "Carbon", taper=0.80)
    else:
        # Speedster open cockpit: dark tub, two roll hoops, windscreen, headrest fairings
        tub_z = -0.08
        chassis.add_ellipsoid((0.0, top_at(tub_z) + 0.015, tub_z), (half_w * 0.58, 0.07, 0.50), 14, 4, "Interior", dome=True)
        for side in (-1.0, 1.0):
            hoop = [(side * 0.42, top_at(-0.50) + 0.03, -0.52 + 0.15 * math.cos(math.pi * k / 10)) for k in range(11)]
            hoop = [(x, y + 0.06, z) for (x, y, z) in hoop]
            # semicircular roll hoop above the deck
            pts = []
            for k in range(11):
                ang = math.pi * k / 10
                pts.append((side * (0.42 + 0.22 * math.cos(ang)), top_at(-0.52) + 0.03 + 0.22 * math.sin(ang), -0.52))
            trim.add_tube(pts, 0.030, 6, "Chrome", caps=True)
            # headrest fairing behind each seat
            paint.add_ellipsoid((side * 0.34, top_at(-0.70) + 0.055, -0.70), (0.22, 0.09, 0.36), 12, 4, "Paint", dome=True)
        # low wraparound windscreen
        ws_rings, ws_centers, ws_uvs = [], [], []
        for zi in range(5):
            z = lerp(0.30, 0.54, zi / 4)
            t = zi / 4
            env = math.sin(math.pi * t) ** 0.7
            base = top_at(z)
            w = half_w * (0.68 + 0.10 * t)
            top = base + 0.22 * env + 0.03
            ring, uvrow = [], []
            for j in range(9):
                th = math.pi * j / 8
                ring.append((w * math.cos(th), base + (top - base) * math.sin(th), z))
                uvrow.append((j / 8, t))
            ws_rings.append(ring)
            ws_centers.append((0, base, z))
            ws_uvs.append(uvrow)
        glass.add_surface(ws_rings, "Glass", ws_centers, ws_uvs)
        # cockpit windscreen frame
        trim.add_tube([(half_w * 0.68, top_at(0.55) + 0.03, 0.55), (0, top_at(0.55) + 0.05, 0.56), (-half_w * 0.68, top_at(0.55) + 0.03, 0.55)], 0.026, 5, "Trim")

    # Mirrors on stalks
    mirror_z = (spec.cabin[3] - 0.28) if spec.cabin is not None else 0.25
    for side in (-1.0, 1.0):
        base_p = (side * w_at(mirror_z) * 0.94, top_at(mirror_z) + 0.035, mirror_z)
        head_p = (side * (half_w + 0.12), top_at(mirror_z) + 0.15, mirror_z - 0.04)
        trim.add_tube([base_p, mul(add(base_p, head_p), 0.5), head_p], 0.026, 5, "Carbon", caps=True)
        trim.add_ellipsoid(head_p, (0.115, 0.058, 0.075), 10 if detail else 6, 4 if detail else 3, "Trim")

    # Headlights: slim LED blades on the front shoulders
    hl_z = half_l * 0.80
    for side in (-1.0, 1.0):
        x = side * w_at(hl_z) * 0.72
        y = top_at(hl_z) - 0.005
        # yaw the lamp toward the nose shoulder
        axes = (norm((1, 0, 0)), (0, 1, 0), norm((side * 0.20, 0, 1)))
        lights.add_obox((x, y, hl_z), axes, (0.215 if detail else 0.25, 0.026, 0.085), "Headlight", taper=0.72)
        if detail:
            lights.add_obox((x + side * 0.035, y - 0.038, hl_z + 0.015), axes, (0.155, 0.016, 0.050), "Headlight", taper=0.72)
    # a thin centre DRL blade
    lights.add_obox((0, bottom_at(hl_z) + 0.21, z_max - 0.06), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (half_w * 0.22, 0.016, 0.020), "Headlight")

    # Taillight cluster: full-width bar + vertical slashes
    tl_z = -half_l - 0.012
    tl_y = top_at(-half_l) - 0.075
    brakes.add_obox((0, tl_y, tl_z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (half_w * 0.64, 0.036, 0.028), "Brake")
    for side in (-1.0, 1.0):
        for k in range(2 if detail else 1):
            x = side * w_at(-half_l) * (0.56 - k * 0.11)
            brakes.add_obox((x, tl_y - 0.04, tl_z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.035, 0.060, 0.022), "Brake")
    if detail:
        # high-mounted centre rain light
        brakes.add_obox((0, bottom_at(diff_z) + 0.018, diff_z - 0.04), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.075, 0.024, 0.018), "Brake")

    # Rear aero by style
    z_wing = -half_l + 0.20
    deck_y = top_at(z_wing)
    if spec.spoiler in ("wing", "low_wing"):
        rise = 0.34 if spec.spoiler == "wing" else 0.24
        wing_w = half_w * (0.94 if spec.spoiler == "wing" else 1.02)
        wing_y = deck_y + rise
        for side in (-1.0, 1.0):
            accent.add_obox((side * half_w * 0.56, deck_y + rise * 0.5 + 0.02, z_wing + 0.02),
                            ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.032, rise * 0.5, 0.095), "Accent", taper=0.72)
            accent.add_obox((side * wing_w, wing_y + 0.015, z_wing - 0.035),
                            ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.028, 0.135, 0.235), "Accent", taper=0.70)
        trim.add_obox((0, wing_y, z_wing - 0.03), ((1, 0, 0), (0, 1, 0), (0, 0.96, -0.28)), (wing_w, 0.030, 0.22), "Trim", taper=0.86)
        if detail:
            trim.add_obox((0, wing_y + 0.038, z_wing - 0.075), ((1, 0, 0), (0, 1, 0), (0, 0.96, -0.28)), (wing_w * 0.86, 0.018, 0.055), "Accent")
    elif spec.spoiler == "ducktail":
        trim.add_obox((0, deck_y + 0.065, z_wing - 0.10), ((1, 0, 0), (0, 1, 0), (0, 0.82, 0.57)), (half_w * 0.74, 0.042, 0.20), "Trim", taper=0.86)
        accent.add_obox((0, deck_y + 0.105, z_wing - 0.16), ((1, 0, 0), (0, 1, 0), (0, 0.82, 0.57)), (half_w * 0.60, 0.012, 0.028), "Accent")
    elif spec.spoiler == "muscle_spoiler":
        trim.add_obox((0, deck_y + 0.09, z_wing - 0.08), ((1, 0, 0), (0, 1, 0), (0, 0.94, 0.34)), (half_w * 0.91, 0.042, 0.17), "Trim", taper=0.90)
        for side in (-1.0, 1.0):
            trim.add_obox((side * half_w * 0.62, deck_y + 0.04, z_wing - 0.03), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.035, 0.055, 0.08), "Trim")
        # hood scoop + supercharger intake
        hood_z = half_l * 0.48
        trim.add_obox((0, top_at(hood_z) + 0.005, hood_z), ((1, 0, 0), (0, 1, 0), (0, -0.10, 1)), (0.30, 0.075, 0.42), "Trim", taper=0.82)
        chassis.add_obox((0, top_at(hood_z) + 0.085, hood_z + 0.23), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.24, 0.022, 0.035), "Carbon")
    elif spec.spoiler == "speedster":
        trim.add_obox((0, deck_y + 0.045, z_wing - 0.11), ((1, 0, 0), (0, 1, 0), (0, 0.86, 0.50)), (half_w * 0.70, 0.035, 0.15), "Trim", taper=0.86)
        for side in (-1.0, 1.0):
            paint.add_ellipsoid((side * half_w * 0.66, deck_y + 0.035, z_wing - 0.05), (0.19, 0.065, 0.30), 10, 3, "Paint", dome=True)

    # Exhaust tips (metal, rear)
    exhausts: list[tuple[float, float, float]] = []
    n_ex = 4 if spec.style == "MUSCLE" else 2
    ex_ys = [0.285, 0.285] if n_ex == 2 else [0.255, 0.255, 0.335, 0.335]
    for i in range(n_ex):
        side = -1.0 if i % 2 == 0 else 1.0
        x = side * (half_w * (0.36 if n_ex == 2 else 0.46))
        y = ex_ys[i]
        z_tip = -half_l - 0.085
        chassis.add_cylinder((x, y, -half_l + 0.08), (x, y, z_tip + 0.01), 0.060, 0.052, 10 if detail else 6, "Chrome")
        chassis.add_cylinder((x, y, z_tip - 0.002), (x, y, z_tip + 0.012), 0.040, 0.040, 10 if detail else 6, "Carbon")
        exhausts.append((x, y, z_tip))

    if detail:
        # Hood vents / louvres on top for sport styles
        if spec.style in ("SUPERCAR", "HYPERCAR", "COUPE"):
            for side in (-1.0, 1.0):
                for k in range(2):
                    z = half_l * (0.44 + k * 0.10)
                    chassis.add_obox((side * half_w * 0.34, top_at(z) + 0.012, z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.125, 0.016, 0.030), "Carbon")
        # Wheel-arch side accent ticks
        for side in (-1.0, 1.0):
            accent.add_obox((side * (w_at(0.0) * 0.99), 0.52, 0.15), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.018, 0.035, 0.24), "Accent")

    # Wheels + calipers
    wx = half_w * 0.93
    wheel_nodes = []
    for name, x, z, w_half, front, cal in (
        ("Wheel_FL", -wx, fa, 0.145 if spec.style != "MUSCLE" else 0.155, True, 1.0),
        ("Wheel_FR", wx, fa, 0.145 if spec.style != "MUSCLE" else 0.155, True, -1.0),
        ("Wheel_RL", -wx, ra, 0.175 if spec.style != "MUSCLE" else 0.190, False, 1.0),
        ("Wheel_RR", wx, ra, 0.175 if spec.style != "MUSCLE" else 0.190, False, -1.0),
    ):
        wm = Mesh()
        add_wheel(wm, wr, w_half, seg, spokes, whitewall=(spec.style == "MUSCLE"), detail=detail)
        wheel_nodes.append({"name": name, "translation": (x, wr, z), "mesh": wm})
        # stationary caliper, visible through the spokes
        accent.add_obox((x - cal * (w_half * 0.30), wr + 0.075, z + (0.10 if front else -0.10)),
                        ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.055, 0.095, 0.070), "Accent")

    nodes = [
        {"name": "BodyPaint", "mesh": paint},
        {"name": "Chassis", "mesh": chassis},
        {"name": "SecondaryTrim", "mesh": trim},
        {"name": "AccentTrim", "mesh": accent},
        {"name": "Glass", "mesh": glass},
        {"name": "Headlights", "mesh": lights},
        {"name": "BrakeLights", "mesh": brakes},
    ]
    nodes.extend(wheel_nodes)
    nodes.append({"name": "Exhaust_L", "translation": exhausts[0]})
    nodes.append({"name": "Exhaust_R", "translation": exhausts[1] if len(exhausts) > 1 else (-exhausts[0][0], exhausts[0][1], exhausts[0][2])})
    return nodes


# ---------------------------------------------------------------------------
# Bikes
# ---------------------------------------------------------------------------
@dataclass
class BikeSpec:
    style: str
    file_stem: str
    front_z: float
    rear_z: float
    fork_y: float
    fork_z: float
    rider_y: float
    rider_z: float
    wheel_r: float = 0.33
    hubless: bool = False
    chopper: bool = False


BIKE_SPECS: list[BikeSpec] = [
    BikeSpec("SUPERBIKE", "superbike_ninja", 0.80, -0.78, 0.82, 0.56, 0.92, -0.12),
    BikeSpec("LIGHTCYCLE", "lightcycle_pulse", 0.90, -0.86, 0.64, 0.72, 0.92, -0.12, hubless=True),
    BikeSpec("MOTOGP", "motogp_redline", 0.80, -0.78, 0.82, 0.56, 0.91, -0.10),
    BikeSpec("CHOPPER", "chopper_cruiser", 1.06, -0.84, 0.88, 0.60, 0.86, -0.18, chopper=True),
    BikeSpec("STREETFIGHTER", "streetfighter_raven", 0.80, -0.78, 0.84, 0.56, 0.93, -0.12),
]


def build_bike(spec: BikeSpec, lod: int) -> list[dict]:
    detail = lod == 0
    seg = 26 if detail else 12
    sides = 8 if detail else 5

    wr, fz, rz = spec.wheel_r, spec.front_z, spec.rear_z
    is_light = spec.style == "LIGHTCYCLE"
    is_chopper = spec.chopper
    is_moto = spec.style == "MOTOGP"
    is_street = spec.style == "STREETFIGHTER"

    paint = Mesh()
    chassis = Mesh()
    trim = Mesh()
    accent = Mesh()
    glass = Mesh()
    lights = Mesh()
    brakes = Mesh()
    fork = Mesh()
    rider = Mesh()

    # --- Chassis, swingarm, engine, exhaust headers ---
    for side in (-1.0, 1.0):
        # swingarm beam
        chassis.add_tube([(side * 0.13, 0.43, -0.20), (side * 0.15, wr + 0.015, rz + 0.02)], [0.040, 0.032], sides, "Trim", caps=True)
        # rear subframe strut
        chassis.add_tube([(side * 0.10, 0.68, -0.20), (side * 0.075, 0.86, rz + 0.05)], [0.022, 0.018], sides, "Trim", caps=True)
        # footpeg
        chassis.add_tube([(side * 0.16, 0.42, -0.20), (side * 0.25, 0.42, -0.22)], 0.020, 6, "Chrome", caps=True)
        # rear-set pegs on sport bikes
        if detail:
            chassis.add_tube([(side * 0.17, 0.50, -0.38), (side * 0.26, 0.46, -0.42)], 0.016, 5, "Chrome", caps=True)

    if is_light:
        # Hubless lightcycle: smooth spine and glowing battery core, no engine fins
        chassis.add_obox((0, 0.58, 0.0), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.15, 0.14, 0.62), "Carbon", taper=0.82)
        for side in (-1.0, 1.0):
            accent.add_obox((side * 0.165, 0.64, -0.02), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.015, 0.036, 0.52), "Accent")
            accent.add_obox((side * 0.171, 0.54, -0.02), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.015, 0.018, 0.44), "GlowWhite")
            # hubless suspension arm clamps
            for zc in (fz, rz):
                chassis.add_tube([(side * 0.15, 0.50, zc * 0.28), (side * 0.17, wr + 0.02, zc * 0.72)], 0.032, sides, "Trim", caps=True)
    elif is_chopper:
        # V-twin crankcase and chrome cylinders
        chassis.add_obox((0, 0.42, -0.02), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.15, 0.115, 0.23), "Chrome", taper=0.92)
        chassis.add_tube([(0, 0.48, 0.04), (0, 0.71, 0.20)], [0.093, 0.088], sides, "Chrome", caps=True)
        chassis.add_tube([(0, 0.48, -0.04), (0, 0.70, -0.17)], [0.090, 0.084], sides, "Chrome", caps=True)
        if detail:
            for k in range(4):
                yy = 0.54 + k * 0.035
                chassis.add_tube([(-0.102, yy, 0.075 + k * 0.032), (0.102, yy, 0.075 + k * 0.032)], 0.010, 4, "BrakeDisc", caps=True)
                chassis.add_tube([(-0.100, yy, -0.065 - k * 0.030), (0.100, yy, -0.065 - k * 0.030)], 0.010, 4, "BrakeDisc", caps=True)
        # long cruiser frame rails
        for side in (-1.0, 1.0):
            chassis.add_tube([(side * 0.10, 0.30, -0.22), (side * 0.12, 0.46, 0.12), (side * 0.10, 0.85, 0.56), (side * 0.085, 1.02, 0.68)],
                             [0.028, 0.028, 0.026, 0.024], sides, "Chrome", caps=True)
            chassis.add_tube([(side * 0.11, 0.46, 0.12), (side * 0.10, 0.68, -0.22)], 0.026, sides, "Chrome", caps=True)
    else:
        # Inline-4 / V4 engine block, clutch cover, radiator and frame spar
        chassis.add_obox((0, 0.48, 0.02), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.18, 0.15, 0.26), "BrakeDisc", taper=0.94)
        for side in (-1.0, 1.0):
            chassis.add_cylinder((side * 0.175, 0.47, -0.02), (side * 0.205, 0.47, -0.02), 0.085, 0.075, 10 if detail else 6, "Chrome")
            # twin-spar aluminium frame rails
            chassis.add_tube([(side * 0.11, 0.82, 0.50), (side * 0.15, 0.76, 0.26), (side * 0.17, 0.62, -0.08), (side * 0.13, 0.64, -0.30)],
                             [0.036, 0.042, 0.040, 0.030], sides, "Trim", caps=True)
        chassis.add_obox((0, 0.61, 0.47), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.19, 0.13, 0.035), "Carbon")
        if detail:
            for k in range(4):
                chassis.add_tube([(-0.17, 0.42 + k * 0.045, 0.30), (0.17, 0.42 + k * 0.045, 0.30)], 0.010, 4, "BrakeDisc", caps=True)
    if detail:
        # monoshock spring
        chassis.add_tube([(0, 0.46, -0.32), (0, 0.66, -0.22)], [0.036, 0.036], 7, "Accent", caps=True)

    # --- Bodywork: smooth lofted fairing / tank / tail ---
    if is_chopper:
        # Teardrop fuel tank
        paint.add_ellipsoid((0, 0.83, 0.13), (0.21, 0.16, 0.36), 14 if detail else 8, 6 if detail else 3, "Paint")
        # Low scooped saddle
        trim.add_ellipsoid((0, 0.76, -0.27), (0.20, 0.07, 0.34), 12 if detail else 7, 4 if detail else 3, "Leather")
        # Rear bobbed fender hugging the tyre
        sweep = 18 if detail else 9
        for side in (-1.0, 1.0):
            pts = []
            for k in range(sweep + 1):
                ang = math.radians(-20 + 125 * k / sweep)
                pts.append((side * 0.135, wr + math.sin(ang) * (wr + 0.035), rz + math.cos(ang) * (wr + 0.035)))
            trim.add_tube(pts, 0.040, 5, "Paint", caps=True)
        # Rear fender crown
        crown = [(0, wr + (wr + 0.035) * math.sin(math.radians(-20 + 110 * k / 12)), rz + (wr + 0.035) * math.cos(math.radians(-20 + 110 * k / 12))) for k in range(13)]
        trim.add_tube(crown, 0.078, 6, "Paint", caps=True)
    elif is_street:
        # Compact sculpted tank + exposed airbox + short tail
        tank = [(-0.28, 0.016, 0.80, 0.62), (-0.08, 0.20, 0.92, 0.57), (0.16, 0.25, 0.98, 0.58), (0.36, 0.21, 0.94, 0.62), (0.46, 0.08, 0.86, 0.68)]
        rings, centers, uvs = [], [], []
        for (z, w, top, bot) in tank:
            rings.append(ring_section(z, w, top, bot, 14 if detail else 8, 0.62, 0.58))
            centers.append((0, (top + bot) / 2, z))
            uvs.append([(i / (14 if detail else 8), (z + 0.28) / 0.74) for i in range((14 if detail else 8) + 1)])
        paint.add_surface(rings, "Paint", centers, uvs, closed_u=True, cap_start=True, cap_end=True)
        tail = [(-0.32, 0.12, 0.85, 0.72), (-0.55, 0.13, 0.90, 0.75), (-0.82, 0.09, 0.90, 0.80), (-0.98, 0.025, 0.86, 0.83)]
        rings, centers, uvs = [], [], []
        for (z, w, top, bot) in tail:
            rings.append(ring_section(z, w, top, bot, 12 if detail else 7, 0.62, 0.60))
            centers.append((0, (top + bot) / 2, z))
            uvs.append([(i / (12 if detail else 7), (z + 0.98) / 0.66) for i in range((12 if detail else 7) + 1)])
        trim.add_surface(rings, "Trim", centers, uvs, closed_u=True, cap_start=True, cap_end=True)
        trim.add_ellipsoid((0, 0.84, -0.24), (0.165, 0.055, 0.30), 12 if detail else 7, 4 if detail else 3, "Leather")
        trim.add_ellipsoid((0, 0.80, 0.34), (0.175, 0.085, 0.15), 12 if detail else 7, 4 if detail else 3, "Carbon")
        # small flyscreen
        glass.add_ellipsoid((0, 0.94, 0.64), (0.16, 0.15, 0.10), 10 if detail else 6, 4 if detail else 3, "Glass", dome=True)
    else:
        # Full sport fairing: nose -> tank -> seat cowl -> tail
        if is_light:
            stations = [
                (-0.98, 0.035, 0.90, 0.82), (-0.86, 0.12, 0.92, 0.68), (-0.62, 0.18, 0.95, 0.58),
                (-0.35, 0.23, 0.98, 0.52), (-0.08, 0.26, 0.99, 0.48), (0.22, 0.28, 0.97, 0.46),
                (0.48, 0.25, 0.92, 0.48), (0.68, 0.20, 0.88, 0.52), (0.84, 0.13, 0.86, 0.58), (0.96, 0.035, 0.88, 0.72),
            ]
        else:
            stations = [
                (-1.02, 0.030, 0.88, 0.82), (-0.92, 0.085, 0.91, 0.78), (-0.70, 0.145, 0.93, 0.70),
                (-0.46, 0.18, 0.92, 0.64), (-0.22, 0.21, 0.86, 0.56), (0.02, 0.255, 0.88, 0.48),
                (0.26, 0.30, 0.94, 0.44), (0.46, 0.29, 0.93, 0.46), (0.64, 0.24, 0.90, 0.53),
                (0.80, 0.17, 0.89, 0.62), (0.91, 0.085, 0.88, 0.74),
            ]
        # densify station list with smooth interpolation
        zs = [lerp(stations[0][0], stations[-1][0], i / ((22 if detail else 10) - 1)) for i in range(22 if detail else 10)]
        tw = [(s[0], s[1]) for s in stations]
        tt = [(s[0], s[2]) for s in stations]
        tb = [(s[0], s[3]) for s in stations]
        rings, centers, uvs = [], [], []
        rn = 18 if detail else 9
        for z in zs:
            w, top, bot = table(tw, z), table(tt, z), table(tb, z)
            rings.append(ring_section(z, max(0.02, w), top, bot, rn, 0.60, 0.56))
            centers.append((0, (top + bot) / 2, z))
            t = (z - zs[0]) / (zs[-1] - zs[0])
            uvs.append([(i / rn, t) for i in range(rn + 1)])
        paint.add_surface(rings, "Paint", centers, uvs, closed_u=True, cap_start=True, cap_end=True)
        # saddle
        trim.add_ellipsoid((0, 0.845, -0.25), (0.165, 0.060, 0.31), 14 if detail else 7, 4 if detail else 3, "Leather")
        # fuel cap
        if detail:
            accent.add_cylinder((0, 0.925, 0.28), (0, 0.950, 0.28), 0.075, 0.065, 10, "Chrome")
        # side fairing winglets
        if detail and (is_moto or spec.style == "SUPERBIKE"):
            for side in (-1.0, 1.0):
                accent.add_obox((side * 0.285, 0.74, 0.60), ((1, 0, 0), (0, 0.92, 0.38), (0, -0.38, 0.92)), (0.10, 0.022, 0.11), "Accent", taper=0.68)
                accent.add_obox((side * 0.295, 0.64, 0.49), ((1, 0, 0), (0, 0.80, 0.60), (0, -0.60, 0.80)), (0.08, 0.018, 0.085), "Accent", taper=0.68)
        # lightcycle rear cowl arch / neon spine
        if is_light:
            for side in (-1.0, 1.0):
                accent.add_obox((side * 0.265, 0.72, 0.02), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.014, 0.035, 0.46), "Accent", taper=0.86)
                accent.add_obox((side * 0.271, 0.62, 0.0), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.014, 0.014, 0.40), "GlowWhite", taper=0.86)
            accent.add_tube([(0, 0.95, 0.72), (0, 0.99, 0.34), (0, 0.93, -0.20), (0, 0.905, -0.66)], 0.022, 5, "GlowWhite", caps=True)
        # exhaust can (right side) from engine to tail
        ex_pts = [(0.12, 0.38, 0.24), (0.19, 0.34, 0.02), (0.21, 0.38, -0.32), (0.20, 0.55, -0.56)]
        chassis.add_tube(ex_pts, [0.030, 0.032, 0.036, 0.046], sides, "Chrome", caps=True)
        trim.add_tube([(0.20, 0.56, -0.56), (0.21, 0.68, -0.82)], [0.056, 0.066], sides, "Carbon", caps=True)
        trim.add_tube([(0.21, 0.68, -0.82), (0.215, 0.72, -0.92)], [0.066, 0.062], sides, "Chrome", caps=True)

    # --- Lights ---
    if is_chopper:
        lights.add_ellipsoid((0, 0.93, 0.72), (0.105, 0.105, 0.105), 12 if detail else 7, 5 if detail else 3, "Headlight")
        trim.add_tube([(0, 0.91, 0.66), (0, 0.90, 0.58)], 0.032, 5, "Chrome", caps=True)
    elif is_street:
        lights.add_obox((0, 0.90, 0.72), ((1, 0, 0), (0, 1, 0), (0, 0.94, 0.34)), (0.105, 0.060, 0.060), "Headlight", taper=0.78)
    else:
        lights.add_obox((0, 0.82 if not is_light else 0.82, 0.88 if not is_light else 0.95),
                        ((1, 0, 0), (0, 1, 0), (0, 0.88, 0.47)), (0.10, 0.045, 0.052), "Headlight", taper=0.72)
        if detail and not is_light:
            for side in (-1.0, 1.0):
                lights.add_obox((side * 0.16, 0.77, 0.79), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.048, 0.028, 0.035), "Headlight")

    tl_z = rz - (wr * 0.62 if not is_chopper else wr * 0.48)
    tl_y = 0.86 if not is_chopper else 0.74
    brakes.add_obox((0, tl_y, tl_z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.095, 0.035, 0.025), "Brake")
    for side in (-1.0, 1.0):
        brakes.add_obox((side * 0.085, tl_y - 0.025, tl_z + 0.020), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.028, 0.045, 0.024), "Brake")

    # --- Windscreen ---
    if is_light:
        glass.add_ellipsoid((0, 0.955, 0.56), (0.17, 0.105, 0.26), 14 if detail else 7, 5 if detail else 3, "Glass", dome=True)
    elif is_moto or spec.style == "SUPERBIKE":
        glass.add_ellipsoid((0, 0.965, 0.66), (0.145, 0.135, 0.20), 14 if detail else 7, 5 if detail else 3, "Glass", dome=True)
    # street flyscreen already added above

    # --- Front fork assembly, authored in world space then offset by pivot ---
    pivot = (0.0, spec.fork_y, spec.fork_z)
    fork.offset = pivot
    for side in (-1.0, 1.0):
        if is_chopper:
            top = (side * 0.085, 1.02, spec.fork_z - 0.02)
            bottom = (side * 0.105, wr, fz)
            fork.add_tube([top, bottom], [0.040, 0.032], sides, "Chrome", caps=True)
            # secondary lower slider
            mid = (lerp(top[0], bottom[0], 0.45), lerp(top[1], bottom[1], 0.45), lerp(top[2], bottom[2], 0.45))
            fork.add_tube([mid, bottom], [0.046, 0.040], sides, "Trim", caps=True)
        elif is_light:
            for arm_z in (0.08,):
                fork.add_tube([(side * 0.150, spec.fork_y, spec.fork_z), (side * 0.160, wr + 0.03, fz - 0.10)], [0.038, 0.030], sides, "Trim", caps=True)
                fork.add_tube([(side * 0.160, wr + 0.03, fz - 0.10), (side * 0.165, wr, fz - 0.02)], [0.030, 0.024], 5, "Chrome", caps=True)
        else:
            top = (side * 0.095, 1.00, spec.fork_z)
            bottom = (side * 0.115, wr, fz)
            fork.add_tube([top, bottom], [0.032, 0.030], sides, "Chrome", caps=True)
            # dark fork seal / lower leg
            mid = (lerp(top[0], bottom[0], 0.36), lerp(top[1], bottom[1], 0.36), lerp(top[2], bottom[2], 0.36))
            fork.add_tube([mid, bottom], [0.038, 0.035], sides, "Trim", caps=True)
    if is_chopper:
        # wide swept cruiser bars
        bar_pts = [(-0.36, 1.14, 0.42), (-0.30, 1.24, 0.48), (0.0, 1.24, 0.56), (0.30, 1.24, 0.48), (0.36, 1.14, 0.42)]
        fork.add_tube(bar_pts, 0.024, sides, "Chrome", caps=True)
        for side in (-1.0, 1.0):
            fork.add_tube([(side * 0.36, 1.14, 0.42), (side * 0.39, 1.08, 0.38)], 0.030, 6, "Leather", caps=True)
    else:
        bar_y = 0.98 if not is_light else 0.90
        bar_z = spec.fork_z - 0.03
        bar_hw = 0.34 if not is_street else 0.40
        bar = [(-bar_hw, bar_y - 0.02, bar_z + 0.06), (-bar_hw * 0.55, bar_y, bar_z), (bar_hw * 0.55, bar_y, bar_z), (bar_hw, bar_y - 0.02, bar_z + 0.06)]
        fork.add_tube(bar, 0.023, sides, "Chrome", caps=True)
        for side in (-1.0, 1.0):
            fork.add_tube([(side * bar_hw, bar_y - 0.02, bar_z + 0.06), (side * (bar_hw + 0.04), bar_y - 0.035, bar_z + 0.025)], 0.031, 6, "Leather", caps=True)
        # triple clamps
        fork.add_obox((0, spec.fork_y, spec.fork_z), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.155, 0.028, 0.065), "Trim")
        fork.add_obox((0, 0.98, spec.fork_z - 0.015), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.150, 0.024, 0.060), "Trim")
        # fork gaiters / caps
        for side in (-1.0, 1.0):
            fork.add_cylinder((side * 0.095, 0.985, spec.fork_z), (side * 0.097, 1.01, spec.fork_z), 0.040, 0.036, 8, "Accent")
    # front fender arc
    if is_chopper or is_street or is_moto or spec.style == "SUPERBIKE":
        arc_r = wr + 0.045
        f_pts_per_side = 12 if detail else 6
        for side in (-1.0, 1.0):
            pts = []
            for k in range(f_pts_per_side + 1):
                ang = math.radians(20 + 130 * k / f_pts_per_side)
                pts.append((side * (0.125 if not is_chopper else 0.095), wr + math.sin(ang) * arc_r, fz + math.cos(ang) * arc_r))
            fork.add_tube(pts, 0.045 if detail else 0.055, 5, "Paint" if not is_moto else "Accent", caps=True)
        crown = []
        for k in range(f_pts_per_side + 1):
            ang = math.radians(32 + 100 * k / f_pts_per_side)
            crown.append((0, wr + math.sin(ang) * arc_r, fz + math.cos(ang) * arc_r))
        if not is_light:
            fork.add_tube(crown, 0.085 if is_chopper else 0.072, 6, "Paint" if not is_moto else "Accent", caps=True)
    # LED headlight / instrument pod
    if detail:
        fork.add_obox((0, spec.fork_y + 0.11, spec.fork_z + 0.08), ((1, 0, 0), (0, 0.84, 0.54), (0, -0.54, 0.84)), (0.095, 0.018, 0.060), "Carbon")

    # --- Rider: articulated leathers, helmet with visor, boots and gloves ---
    rider.offset = (0.0, spec.rider_y, spec.rider_z)
    lean = 0.04 if is_chopper else 0.0
    hip = (0.0, 0.94, -0.14)
    chest = (0.0, 1.27 + lean, 0.18)
    neck = (0.0, 1.39 + lean, 0.27)
    head = (0.0, 1.52 + lean, 0.34)
    # torso as smooth lofted tube sections (elliptical cross-section approximated by tubes)
    rider.add_tube([hip, (0.0, 1.10, 0.02), chest], [0.170, 0.160, 0.195], 10 if detail else 6, "Leather", caps=True)
    rider.add_ellipsoid((0.0, 1.08, 0.0), (0.185, 0.20, 0.15), 10 if detail else 6, 4 if detail else 3, "Leather")
    # chest protector / race hump
    if detail:
        rider.add_ellipsoid((0.0, 1.29, 0.16), (0.135, 0.13, 0.12), 10, 4, "SuitPanel")
        rider.add_ellipsoid((0.0, 1.25, -0.06), (0.105, 0.15, 0.13), 10, 4, "SuitPanel")
    rider.add_tube([neck, head], 0.075, 8 if detail else 5, "Leather", caps=True)
    rider.add_ellipsoid(head, (0.132, 0.142, 0.152), 16 if detail else 9, 8 if detail else 5, "Leather")
    # visor
    rider.add_ellipsoid((0.0, head[1] + 0.015, head[2] + 0.108), (0.112, 0.062, 0.060), 12 if detail else 7, 4 if detail else 3, "Visor")
    if detail:
        # helmet stripe and chin vent
        rider.add_tube([(0, head[1] + 0.13, head[2] - 0.09), (0, head[1] + 0.147, head[2]), (0, head[1] + 0.12, head[2] + 0.11)], 0.026, 5, "SuitPanel", caps=True)
        rider.add_obox((0, head[1] - 0.085, head[2] + 0.142), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.050, 0.020, 0.016), "Carbon")

    grip_pts = (-0.36, 1.12, 0.40) if is_chopper else (-0.33, 0.965, spec.fork_z + 0.05)
    elbow_off = 0.07 if is_chopper else 0.0
    for side in (-1.0, 1.0):
        shoulder = (side * 0.195, chest[1] - 0.02, chest[2] - 0.01)
        elbow = (side * 0.255, 1.14 + elbow_off, 0.30 if not is_chopper else 0.28)
        grip = (side * abs(grip_pts[0]), grip_pts[1] + 0.02, grip_pts[2])
        rider.add_tube([shoulder, elbow, grip], [0.085, 0.074, 0.060], 8 if detail else 5, "Leather", caps=True)
        rider.add_ellipsoid(elbow, (0.079, 0.079, 0.079), 9 if detail else 6, 5 if detail else 3, "Leather")
        rider.add_ellipsoid(grip, (0.066, 0.060, 0.070), 9 if detail else 6, 5 if detail else 3, "Leather")
        if detail:
            # forearm armour panel + glove cuff
            rider.add_ellipsoid(mul(add(elbow, grip), 0.5), (0.065, 0.070, 0.10), 8, 4, "SuitPanel")
            rider.add_cylinder(add(grip, (side * 0.03, 0, -0.03)), add(grip, (side * 0.055, 0, -0.055)), 0.060, 0.056, 8, "Accent")
        # legs: hip -> knee -> boot
        hip_j = (side * 0.135, hip[1] - 0.01, hip[2] + 0.02)
        knee = (side * 0.225, 0.73 + (0.03 if is_chopper else 0.0), 0.20 if not is_chopper else 0.30)
        ankle = (side * 0.205, 0.43, -0.04 if not is_chopper else 0.06)
        rider.add_tube([hip_j, knee, ankle], [0.110, 0.090, 0.074], 9 if detail else 5, "Leather", caps=True)
        rider.add_ellipsoid(knee, (0.090, 0.092, 0.085), 10 if detail else 6, 5 if detail else 3, "Leather")
        if detail:
            rider.add_ellipsoid((knee[0], knee[1], knee[2] + 0.062), (0.070, 0.068, 0.036), 8, 4, "SuitPanel")
            # boot
            rider.add_obox((ankle[0], 0.385, ankle[2] + 0.06), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.058, 0.060, 0.12), "Leather", taper=0.80)
            rider.add_obox((ankle[0], 0.345, ankle[2] + 0.075), ((1, 0, 0), (0, 1, 0), (0, 0, 1)), (0.060, 0.020, 0.128), "Carbon")

    # --- Wheels + exhaust anchors ---
    wheel_nodes = []
    for name, z, ww, glow in (("Wheel_F", fz, 0.105, False), ("Wheel_R", rz, 0.175 if not is_chopper else 0.190, is_light)):
        wm = Mesh()
        add_wheel(wm, wr, ww, seg, 7 if is_chopper else 5, hubless=spec.hubless,
                  whitewall=is_chopper, glow=glow, detail=detail)
        wheel_nodes.append({"name": name, "translation": (0.0, wr, z), "mesh": wm})

    exhaust_l = (-0.20, 0.52, rz - 0.10) if is_chopper else (-0.21, 0.68, rz - 0.20)
    exhaust_r = (0.21, 0.68, rz - 0.20)
    if is_chopper:
        exhaust_r = (0.20, 0.52, rz - 0.10)
        # twin long shotgun pipes on the cruiser
        for side in (-1.0, 1.0):
            chassis.add_tube([(side * 0.10, 0.40, 0.10), (side * 0.16, 0.34, -0.30), (side * 0.19, 0.42, -0.62), (side * 0.20, 0.52, rz - 0.10)],
                             [0.026, 0.030, 0.038, 0.048], sides, "Chrome", caps=True)
    elif is_street:
        exhaust_l = (-0.21, 0.50, rz - 0.06)
        for side in (-1.0, 1.0):
            chassis.add_tube([(side * 0.12, 0.36, 0.20), (side * 0.20, 0.34, -0.02), (side * 0.22, 0.46, -0.30)],
                             [0.032, 0.036, 0.050], sides, "Chrome", caps=True)
            trim.add_tube([(side * 0.22, 0.46, -0.30), (side * 0.215, 0.50, rz - 0.06)], [0.056, 0.060], sides, "Carbon", caps=True)

    nodes = [
        {"name": "BodyPaint", "mesh": paint},
        {"name": "Chassis", "mesh": chassis},
        {"name": "SecondaryTrim", "mesh": trim},
        {"name": "AccentTrim", "mesh": accent},
        {"name": "Glass", "mesh": glass},
        {"name": "Headlights", "mesh": lights},
        {"name": "BrakeLights", "mesh": brakes},
        {"name": "FrontFork", "translation": pivot, "mesh": fork},
        {"name": "Rider", "translation": rider.offset, "mesh": rider},
    ]
    nodes.extend(wheel_nodes)
    nodes.append({"name": "Exhaust_L", "translation": exhaust_l})
    nodes.append({"name": "Exhaust_R", "translation": exhaust_r})
    return nodes


# ---------------------------------------------------------------------------
# GLB writer
# ---------------------------------------------------------------------------
def _material_json(name: str, base: tuple[float, float, float], metallic: float, roughness: float, emissive) -> dict:
    m = {
        "name": name,
        "pbrMetallicRoughness": {
            "baseColorFactor": [base[0], base[1], base[2], 1.0],
            "metallicFactor": metallic,
            "roughnessFactor": roughness,
        },
    }
    if emissive is not None:
        m["emissiveFactor"] = [emissive[0], emissive[1], emissive[2]]
    return m


def write_glb(path: Path, nodes: list[dict]) -> dict:
    bin_parts: list[bytes] = []
    bin_len = 0
    buffer_views: list[dict] = []
    accessors: list[dict] = []
    meshes: list[dict] = []
    gltf_nodes: list[dict] = []
    used_materials: set[int] = set()
    tri_total = 0
    vert_total = 0

    def add_view(data: bytes, target: int) -> int:
        nonlocal bin_len
        while bin_len % 4 != 0:
            bin_parts.append(b"\x00")
            bin_len += 1
        offset = bin_len
        bin_parts.append(data)
        bin_len += len(data)
        buffer_views.append({"buffer": 0, "byteOffset": offset, "byteLength": len(data), "target": target})
        return len(buffer_views) - 1

    for node in nodes:
        mesh_obj = node.get("mesh")
        gl_node: dict = {"name": node["name"]}
        if "translation" in node:
            gl_node["translation"] = [float(v) for v in node["translation"]]
        if mesh_obj is not None and mesh_obj.faces:
            mesh = mesh_obj
            # per material buckets
            by_mat: dict[int, list[tuple[int, int, int]]] = {}
            for a, b, c, m in mesh.faces:
                by_mat.setdefault(m, []).append((a, b, c))
            prims = []
            for m_idx, tris in by_mat.items():
                remap: dict[int, int] = {}
                order: list[int] = []
                indices: list[int] = []
                for tri in tris:
                    for vi in tri:
                        if vi not in remap:
                            remap[vi] = len(order)
                            order.append(vi)
                        indices.append(remap[vi])
                if len(order) > 65535:
                    raise ValueError(f"{node['name']} exceeds uint16 vertex budget")
                pos = bytearray()
                nrm = bytearray()
                uv = bytearray()
                minp = [float("inf")] * 3
                maxp = [float("-inf")] * 3
                for vi in order:
                    p, n, t = mesh.verts[vi]
                    pos += struct.pack("<3f", *p)
                    n = norm(n)
                    nrm += struct.pack("<3f", *n)
                    uv += struct.pack("<2f", *t)
                    for k in range(3):
                        minp[k] = min(minp[k], p[k])
                        maxp[k] = max(maxp[k], p[k])
                idx_bytes = struct.pack(f"<{len(indices)}H", *indices)
                vp = add_view(bytes(pos), 34962)
                vn = add_view(bytes(nrm), 34962)
                vu = add_view(bytes(uv), 34962)
                viw = add_view(idx_bytes, 34963)
                accessors.append({"bufferView": vp, "componentType": 5126, "count": len(order), "type": "VEC3", "min": minp, "max": maxp})
                acc_p = len(accessors) - 1
                accessors.append({"bufferView": vn, "componentType": 5126, "count": len(order), "type": "VEC3"})
                acc_n = len(accessors) - 1
                accessors.append({"bufferView": vu, "componentType": 5126, "count": len(order), "type": "VEC2"})
                acc_u = len(accessors) - 1
                accessors.append({"bufferView": viw, "componentType": 5123, "count": len(indices), "type": "SCALAR"})
                acc_i = len(accessors) - 1
                prims.append({
                    "attributes": {"POSITION": acc_p, "NORMAL": acc_n, "TEXCOORD_0": acc_u},
                    "indices": acc_i,
                    "material": m_idx,
                    "mode": 4,
                })
                used_materials.add(m_idx)
                tri_total += len(tris)
                vert_total += len(order)
            meshes.append({"name": node["name"], "primitives": prims})
            gl_node["mesh"] = len(meshes) - 1
        gltf_nodes.append(gl_node)

    while bin_len % 4 != 0:
        bin_parts.append(b"\x00")
        bin_len += 1
    bin_bytes = b"".join(bin_parts)
    # Keep material indices stable: include only used materials, remap primitives.
    mat_remap = {old: new for new, old in enumerate(sorted(used_materials))}
    for mesh in meshes:
        for prim in mesh["primitives"]:
            prim["material"] = mat_remap[prim["material"]]
    mats = [_material_json(*MATERIALS[i]) for i in sorted(used_materials)]

    gltf = {
        "asset": {"version": "2.0", "generator": "Apex Overdrive Asset Foundry 2.0"},
        "scene": 0,
        "scenes": [{"name": "Scene", "nodes": list(range(len(gltf_nodes)))}],
        "nodes": gltf_nodes,
        "meshes": meshes,
        "materials": mats,
        "accessors": accessors,
        "bufferViews": buffer_views,
        "buffers": [{"byteLength": len(bin_bytes)}],
    }
    json_raw = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    json_pad = (4 - len(json_raw) % 4) % 4
    json_chunk = json_raw + b" " * json_pad
    total = 12 + 8 + len(json_chunk) + 8 + len(bin_bytes)
    out = bytearray()
    out += struct.pack("<4sII", b"glTF", 2, total)
    out += struct.pack("<I4s", len(json_chunk), b"JSON")
    out += json_chunk
    out += struct.pack("<I4s", len(bin_bytes), b"BIN\x00")
    out += bin_bytes
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(out)
    return {"file": path.name, "bytes": total, "triangles": tri_total, "vertices": vert_total, "nodes": len(gltf_nodes)}


# ---------------------------------------------------------------------------
# Lightweight livery masks
# ---------------------------------------------------------------------------
def make_livery(path: Path, variant: str, style: str, hero_rgb: tuple[int, int, int]) -> int:
    from PIL import Image, ImageDraw

    size = 256
    seed = int(hashlib.sha1(variant.encode()).hexdigest()[:8], 16)
    rng = random.Random(seed)
    img = Image.new("RGB", (size, size), (250, 250, 250))
    px = img.load()
    # subtle panel shading (kept near white so catalog paint colour stays true)
    bands = [(-0.92, -0.36, 247), (-0.36, 0.18, 252), (0.18, 0.62, 240), (0.62, 1.0, 250)]
    for z0, z1, g in bands:
        y0 = int((z0 * 0.5 + 0.5) * size)
        y1 = int((z1 * 0.5 + 0.5) * size)
        for y in range(max(0, y0), min(size, y1)):
            for x in range(size):
                if x < 16 and y < 16:
                    continue
                n = ((x * 37 + y * 17 + seed) % 7) - 3
                v = clamp(g + n, 232, 255)
                px[x, y] = (v, v, v)
    # Racing stripes along the top centreline (u around 0.25 on the body loft).
    stripes = {
        "MUSCLE": [(0.205, 0.222, 210), (0.278, 0.295, 210)],
        "HYPERCAR": [(0.236, 0.252, 176), (0.252, 0.264, 232)],
        "SUPERCAR": [(0.225, 0.245, 190), (0.255, 0.268, 228)],
        "COUPE": [(0.238, 0.248, 212), (0.252, 0.262, 212)],
        "SPEEDSTER": [(0.246, 0.254, 192)],
        "SUPERBIKE": [(0.222, 0.240, 190), (0.260, 0.272, 224)],
        "MOTOGP": [(0.228, 0.246, 184), (0.254, 0.269, 212)],
        "LIGHTCYCLE": [(0.242, 0.258, 186)],
        "CHOPPER": [(0.208, 0.223, 202), (0.277, 0.292, 202)],
        "STREETFIGHTER": [(0.232, 0.246, 200), (0.254, 0.266, 224)],
    }[style]
    for u0, u1, g in stripes:
        x0, x1 = int(u0 * size), int(u1 * size)
        for y in range(size):
            for x in range(x0, min(size, x1)):
                if x < 16 and y < 16:
                    continue
                v = clamp(g + ((y + seed) % 5) - 2, 150, 240)
                px[x, y] = (v, v, v)
    # subtle side chequer / carbon shading around shoulders (u ~0.12 and 0.38)
    draw = ImageDraw.Draw(img)
    for u_base, direction in ((0.105, 1), (0.395, -1)):
        x0 = int(u_base * size)
        for k in range(8):
            y0 = k * 32 + int((seed % 7) * 2)
            w = 5 + (k % 3) * 2
            g = 236 if k % 2 == 0 else 244
            draw.rectangle([min(x0, x0 + w * direction), y0, max(x0, x0 + w * direction), min(size - 1, y0 + 15)], fill=(g, g, g))
    # thin hero-colour pinstripe mask in the livery (multiplies paint, keeps colour family)
    pr, pg, pb = hero_rgb
    stripe_rgb = (int(255 - (255 - pr) * 0.82), int(255 - (255 - pg) * 0.82), int(255 - (255 - pb) * 0.82))
    for u0, u1 in ((0.198, 0.204), (0.296, 0.302)):
        draw.rectangle([int(u0 * size), 0, int(u1 * size), size - 1], fill=stripe_rgb)
    # tiny race number / sponsor block near the hood (high contrast but compact)
    box_u0, box_u1 = 0.318, 0.366
    draw.rectangle([int(box_u0 * size), 56, int(box_u1 * size), 92], fill=(28, 30, 36))
    draw.rectangle([int(box_u0 * size) + 3, 59, int(box_u1 * size) - 3, 89], outline=(238, 238, 238), width=2)
    num = str((seed % 89) + 10)
    draw.text((int((box_u0 + 0.006) * size), 64), num, fill=(244, 244, 244))
    # restore pure-white UV guard patch (used by chassis/glass/trims/lights)
    draw.rectangle([0, 0, 12, 12], fill=(255, 255, 255))
    img = img.quantize(colors=64, method=Image.Quantize.MEDIANCUT).convert("RGB")
    path.parent.mkdir(parents=True, exist_ok=True)
    img.save(path, "WEBP", quality=80, method=6)
    return path.stat().st_size


# ---------------------------------------------------------------------------
# Optional software preview (validation aid, not shipped)
# ---------------------------------------------------------------------------
def render_preview_nodes(nodes: list[dict], out_png: Path) -> None:
    from PIL import Image, ImageDraw

    polys: list[tuple[float, tuple[int, int, int], list[tuple[float, float]]]] = []
    light = norm((0.4, 0.8, 0.45))
    for node in nodes:
        mesh: Mesh | None = node.get("mesh")
        if mesh is None:
            continue
        node_t = node.get("translation", (0.0, 0.0, 0.0))
        for a, b, c, m in mesh.faces:
            pa, pb, pc = (add(mesh.verts[i][0], node_t) for i in (a, b, c))
            # 3/4 front-left view: rotate around Y then pitch down
            def cam(p):
                x, y, z = p
                ry = math.radians(35)
                x1 = x * math.cos(ry) + z * math.sin(ry)
                z1 = -x * math.sin(ry) + z * math.cos(ry)
                rx = math.radians(-18)
                y2 = y * math.cos(rx) - z1 * math.sin(rx)
                z2 = y * math.sin(rx) + z1 * math.cos(rx)
                return (x1, y2, z2)
            A, B, C = cam(pa), cam(pb), cam(pc)
            n = norm(cross(sub(pb, pa), sub(pc, pa)))
            # shade with a camera-space light so all exterior faces read clearly
            nc = norm((cross(sub(B, A), sub(C, A))))
            shade = 0.42 + 0.58 * abs(nc[1] * 0.72 + nc[0] * 0.32 + nc[2] * 0.60)
            # material colour approximations (catalog colour neutral in preview)
            mname = MATERIALS[m][0]
            base = {
                "Paint": (228, 232, 240), "Carbon": (30, 32, 38), "Trim": (37, 39, 46), "Accent": (245, 195, 45),
                "Glass": (24, 44, 66), "Headlight": (235, 245, 255), "Brake": (255, 30, 48), "Rubber": (18, 18, 20),
                "Alloy": (170, 177, 188), "BrakeDisc": (96, 102, 112), "Leather": (32, 36, 44), "SuitPanel": (190, 197, 210),
                "Visor": (22, 74, 110), "Chrome": (216, 222, 232), "Whitewall": (228, 226, 215), "GlowWhite": (215, 240, 255),
                "Interior": (12, 13, 16),
            }[mname]
            # make paint primary when vehicle is white/yellow (visual contrast)
            col = tuple(int(clamp(ch * shade, 0, 255)) for ch in base)
            polys.append(((A[2] + B[2] + C[2]) / 3.0, col, [(A[0], A[1]), (B[0], B[1]), (C[0], C[1])]))
    polys.sort(key=lambda t: t[0])
    W, H = 720, 440
    img = Image.new("RGB", (W, H), (24, 28, 38))
    draw = ImageDraw.Draw(img)
    xs = [p[0] for _, _, pts in polys for p in pts]
    ys = [p[1] for _, _, pts in polys for p in pts]
    cx, cy = (min(xs) + max(xs)) * 0.5, (min(ys) + max(ys)) * 0.5
    sc = min((W - 60) / max(1e-3, max(xs) - min(xs)), (H - 60) / max(1e-3, max(ys) - min(ys)))
    for _, col, pts in polys:
        pp = [((x - cx) * sc + W * 0.5, H * 0.5 - (y - cy) * sc) for x, y in pts]
        draw.polygon(pp, fill=col)
    img.save(out_png)


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------
def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--preview", type=Path, default=None, help="write software-rendered LOD0 previews to this folder")
    ap.add_argument("--only", choices=["cars", "bikes"], default=None)
    args = ap.parse_args()

    manifest = json.loads(MANIFEST.read_text())
    entries = manifest["vehicles"]
    # Unique file pairs needed by the manifest, keyed by file stem.
    car_specs = {s.file_stem: s for s in CAR_SPECS}
    bike_specs = {s.file_stem: s for s in BIKE_SPECS}
    required = set()
    for e in entries:
        required.add(e["baseModelAsset"])
        required.add(e["lod1ModelAsset"])

    report = {"assets": [], "liveries": []}
    total_glb = 0
    for spec in CAR_SPECS + BIKE_SPECS:
        is_car = spec.style in ("SUPERCAR", "HYPERCAR", "COUPE", "SPEEDSTER", "MUSCLE")
        if args.only == "cars" and not is_car:
            continue
        if args.only == "bikes" and is_car:
            continue
        folder = "cars" if is_car else "bikes"
        for lod in (0, 1):
            rel = f"vehicles/{folder}/{spec.file_stem}_lod{lod}.glb"
            if rel not in required:
                # still generate, but flag so manifest drift is obvious
                print(f"WARN: generated {rel} is not referenced by the manifest")
            nodes = build_car(spec, lod) if is_car else build_bike(spec, lod)
            out = ASSET_ROOT / rel
            stats = write_glb(out, nodes)
            stats.update({"path": rel, "lod": lod, "style": spec.style})
            report["assets"].append(stats)
            total_glb += stats["bytes"]
            print(f"{rel:52s} {stats['bytes']/1024:7.1f} KB  {stats['triangles']:5d} tris  {stats['vertices']:5d} verts")
            if args.preview is not None and lod == 0:
                args.preview.mkdir(parents=True, exist_ok=True)
                # preview with a white-ish yellow paint so shapes are visible
                render_preview_nodes(nodes, args.preview / f"{spec.file_stem}.png")

    # Validate LOD reduction per archetype.
    by_stem: dict[str, dict[int, dict]] = {}
    for a in report["assets"]:
        by_stem.setdefault(a["file"].rsplit("_lod", 1)[0], {})[a["lod"]] = a
    lod0_tris = 0
    lod1_tris = 0
    for stem, pair in sorted(by_stem.items()):
        if 0 in pair and 1 in pair:
            ratio = pair[1]["triangles"] / max(1, pair[0]["triangles"])
            lod0_tris += pair[0]["triangles"]
            lod1_tris += pair[1]["triangles"]
            print(f"LOD check {stem:24s} LOD1/LOD0 = {ratio:.2f}  ({pair[1]['triangles']} / {pair[0]['triangles']} tris)")
            if ratio >= 0.68:
                raise SystemExit(f"LOD1 too heavy for {stem}: ratio {ratio:.2f}")

    if args.only is None:
        hero_colors = {}
        for e in entries:
            hero_colors.setdefault(e["style"], (200, 60, 60))
        for e in entries:
            livery_path = ASSET_ROOT / e["liveryTextureAsset"]
            style = e["style"]
            # catalog hues (kept neutral-lighting friendly in the livery mask)
            style_rgb = {
                "SUPERCAR": (225, 45, 55), "HYPERCAR": (40, 190, 230), "COUPE": (70, 100, 150),
                "SPEEDSTER": (240, 150, 40), "MUSCLE": (240, 95, 45), "SUPERBIKE": (120, 210, 60),
                "LIGHTCYCLE": (50, 210, 235), "MOTOGP": (220, 40, 60), "CHOPPER": (180, 190, 200),
                "STREETFIGHTER": (200, 140, 50),
            }.get(style, (200, 60, 60))
            size = make_livery(livery_path, e["variantId"], style, style_rgb)
            report["liveries"].append({"path": e["liveryTextureAsset"], "bytes": size, "variant": e["variantId"]})
        print(f"Liveries: {len(report['liveries'])} WebP files, {sum(x['bytes'] for x in report['liveries'])/1024:.1f} KB")

    summary = {
        "generator": "tools/generate_vehicle_assets.py",
        "assets": report["assets"],
        "liveries": report["liveries"],
        "totals": {
            "glb_bytes": total_glb,
            "glb_files": len(report["assets"]),
            "lod0_triangles": lod0_tris,
            "lod1_triangles": lod1_tris,
            "livery_bytes": sum(x["bytes"] for x in report["liveries"]),
        },
    }
    (ROOT / "tools" / "vehicle_asset_report.json").write_text(json.dumps(summary, indent=2) + "\n")
    print(f"TOTAL: {len(report['assets'])} GLBs, {total_glb/1024/1024:.2f} MB")


if __name__ == "__main__":
    main()
