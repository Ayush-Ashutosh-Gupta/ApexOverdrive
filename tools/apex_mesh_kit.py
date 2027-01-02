#!/usr/bin/env python3
"""Reusable low-level mesh primitives for Apex Overdrive offline asset tools.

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


# White livery patch sampled by non-paint nodes (chassis, glass, trims, lights).
UV_WHITE = (0.012, 0.012)
LIVERY_HERO_UV = (0.34, 0.10)

MATERIALS = [
    # name, baseColor, metallic, roughness, emissive
    ("Paint", (1.0, 1.0, 1.0), 0.55, 0.20, None),
    ("Carbon", (0.050, 0.055, 0.066), 0.36, 0.34, None),
    ("Trim", (0.20, 0.23, 0.29), 0.55, 0.26, None),
    ("Accent", (1.0, 1.0, 1.0), 0.50, 0.24, None),
    ("Glass", (0.018, 0.030, 0.046), 0.72, 0.06, None),
    ("Headlight", (0.92, 0.96, 1.0), 0.10, 0.14, (0.86, 0.92, 1.0)),
    ("Brake", (1.0, 0.07, 0.10), 0.10, 0.20, (1.0, 0.10, 0.12)),
    ("Rubber", (0.034, 0.034, 0.040), 0.0, 0.92, None),
    ("Alloy", (0.50, 0.53, 0.58), 0.80, 0.26, None),
    ("BrakeDisc", (0.27, 0.29, 0.33), 0.72, 0.34, None),
    ("Leather", (0.125, 0.14, 0.17), 0.05, 0.58, None),
    ("SuitPanel", (0.33, 0.37, 0.46), 0.20, 0.44, None),
    ("Visor", (0.04, 0.16, 0.24), 0.82, 0.08, None),
    ("Chrome", (0.50, 0.54, 0.60), 0.92, 0.16, None),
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
        cols = seg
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
                b = base + r * cols + (c + 1) % cols
                d = base + (r + 1) * cols + c
                e = base + (r + 1) * cols + (c + 1) % cols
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
        cols = nc
        for s in range(ns):
            for c in range(cols):
                ci = c % nc
                if closed_u:
                    if uvs is not None and c < len(uvs[s]):
                        uv = uvs[s][ci]
                    else:
                        uv = (c / nc, s / max(1, ns - 1))
                else:
                    uv = uvs[s][c] if uvs is not None and c < len(uvs[s]) else (c / max(1, nc - 1), s / max(1, ns - 1))
                self.verts.append((self._p(rings[s][ci]), (0.0, 1.0, 0.0), uv))
        acc = [0.0] * (ns * cols * 3)
        for s in range(ns - 1):
            for c in range(nc if closed_u else nc - 1):
                a = base + s * cols + c
                b = base + s * cols + ((c + 1) % nc)
                d = base + (s + 1) * cols + c
                e = base + (s + 1) * cols + ((c + 1) % nc)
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
            ring_idx = [base + 0 * cols + c for c in range(nc)]
            self._add_cap(ring_idx, centers[0], centers[1] if ns > 1 else centers[0], mat)
        if cap_end:
            ring_idx = [base + (ns - 1) * cols + c for c in range(nc)]
            self._add_cap(ring_idx, centers[-1], centers[-2] if ns > 1 else centers[-1], mat)

    def _add_cap(self, ring_indices: list[int], center: V, inner: V, mat: str) -> None:
        # Fan cap; outward direction points away from the neighbouring section.
        outward = norm(sub(center, inner))
        cidx = len(self.verts)
        self.verts.append((self._p(center), outward, UV_WHITE))
        nc = len(ring_indices)
        for i in range(nc):
            a = ring_indices[i]
            b = ring_indices[(i + 1) % nc]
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
        closed_profile: bool = False,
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
        base = len(self.verts)
        if closed_profile:
            cols = np
        else:
            cols = np + 1
        for s in range(seg):
            for c in range(cols):
                ci = c % np
                p = rings[s][ci]
                self.verts.append((self._p(p), (0.0, 1.0, 0.0), (c / np, s / seg)))
        acc = [0.0] * (seg * cols * 3)
        for s in range(seg):
            s2 = (s + 1) % seg
            for c in range(np):
                if closed_profile:
                    c2 = (c + 1) % np
                    a = base + s * cols + c
                    b = base + s * cols + c2
                    d = base + s2 * cols + c
                    e = base + s2 * cols + c2
                else:
                    a = base + s * cols + c
                    b = a + 1
                    d = base + s2 * cols + c
                    e = base + s2 * cols + c + 1
                # reference is the tube's centroid at this profile step
                cn = (c + 1) % np
                c_here = mul(add(centers[s], centers[s2]), 0.5)
                p_center_profile = ((rings[s][c][0] + rings[s][cn][0]) * 0.5,
                                    (rings[s][c][1] + rings[s][cn][1]) * 0.5,
                                    (rings[s][c][2] + rings[s][cn][2]) * 0.5)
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
    tire_sec = max(3, seg // 5)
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
            pts = []
            for i in range(seg):
                a = 2.0 * math.pi * i / seg
                pts.append((side * hw * 1.005, math.cos(a) * ring_r, math.sin(a) * ring_r))
            mesh.add_tube(pts, 0.017, 3, "Whitewall", closed=True, caps=False)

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
    if detail:
        for side in (-1.0, 1.0):
            pts = [(side * hw * 0.68, math.cos(2 * math.pi * i / seg) * lip_r, math.sin(2 * math.pi * i / seg) * lip_r) for i in range(seg)]
            mesh.add_tube(pts, 0.018, 4, "Alloy", closed=True, caps=False)

    # Brake disc + centre hub
    disc_r = rim_r * 0.80
    disc_n = max(6, seg // 2) if detail else 4
    mesh.add_cylinder((-0.022, 0, 0), (0.022, 0, 0), disc_r, disc_r, disc_n, "BrakeDisc", caps=True)
    hub_r = rim_r * 0.20
    mesh.add_cylinder((-hw * 0.82, 0, 0), (hw * 0.82, 0, 0), hub_r, hub_r, disc_n, "Alloy", caps=True)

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


def wing_tube(mesh: Mesh, path: list[V], radius: float, mat: str, sides: int, closed: bool = False) -> None:
    mesh.add_tube(path, radius, sides, mat, closed=closed, caps=not closed)


def arch_flare(mesh: Mesh, side: float, x: float, y: float, z: float, r: float, mat: str, sides: int, tube_r: float = 0.036) -> None:
    if sides >= 9:
        # LOD0: thick sculpted wheel arch with a smooth profile.
        sides += 4
        tube_r = max(tube_r * 1.45, 0.050)
    pts = []
    for a in range(sides + 1):
        ang = math.pi * (-0.16 + 1.32 * a / sides)
        pts.append((side * x, y + math.sin(ang) * r, z + math.cos(ang) * r))
    mesh.add_tube(pts, tube_r, 7 if sides >= 13 else 5, mat, caps=True)


# ---------------------------------------------------------------------------
# Cars
# ---------------------------------------------------------------------------
