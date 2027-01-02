"""Offline preview renderer for Apex Overdrive vehicle GLBs.

Reads the quantised GLB (positions, smooth normals, materials) and renders
three fixed camera views per model with a small PBR-ish shading model:
diffuse + Blinn-Phong specular + Fresnel rim + procedural sky reflection scaled
by roughness/metallic, plus emissive surfaces.  Cameras auto-fit each model so
every vehicle is shown at the same relative size and from the same angles.
"""

import argparse
import re
import json
import math
import struct
from pathlib import Path

import numpy as np
from PIL import Image

STYLE_COLOR = {
    "supersonic": (230, 60, 52),
    "electric": (38, 170, 240),
    "midnight": (52, 58, 84),
    "sunset": (245, 140, 40),
    "viper": (60, 190, 80),
    "cobalt": (34, 92, 220),
    "inferno": (250, 90, 32),
    "polar": (220, 228, 238),
    "ronin": (170, 36, 48),
    "retro": (236, 190, 70),
    "cyber": (240, 50, 150),
    "stealth": (62, 68, 78),
    "neon": (60, 230, 170),
    "vintage": (130, 92, 56),
    "solar": (255, 200, 60),
    "noir": (38, 42, 52),
    "emperor": (150, 110, 230),
    "abyss": (30, 120, 140),
    "tsunami": (40, 180, 200),
}

EMISSIVE_BOOST = 0.95


def _read_glb(path):
    data = Path(path).read_bytes()
    magic, _ver, _length = struct.unpack_from("<4sII", data, 0)
    if magic != b"glTF":
        raise ValueError(f"{path} is not a GLB")
    off = 12
    gltf = None
    blob = b""
    while off < len(data):
        clen, ctype = struct.unpack_from("<I4s", data, off)
        chunk = data[off + 8: off + 8 + clen]
        if ctype == b"JSON":
            gltf = json.loads(chunk.decode("utf-8"))
        elif ctype == b"BIN\x00":
            blob = chunk
        off += 8 + clen
    return gltf, blob


_COMP = {5120: ("b", 1), 5122: ("h", 2), 5123: ("H", 2), 5125: ("I", 4), 5126: ("f", 4)}
_NUM = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}


def _accessor(gltf, blob, idx):
    acc = gltf["accessors"][idx]
    view = gltf["bufferViews"][acc["bufferView"]]
    fmt, size = _COMP[acc["componentType"]]
    n = _NUM[acc["type"]]
    count = acc["count"]
    start = view.get("byteOffset", 0) + acc.get("byteOffset", 0)
    stride = view.get("byteStride", size * n)
    if stride == size * n:
        arr = np.frombuffer(blob, dtype=np.dtype("<" + fmt), count=count * n, offset=start).reshape(count, n)
    else:
        rows = [struct.unpack_from("<" + fmt * n, blob, start + i * stride) for i in range(count)]
        arr = np.array(rows, dtype=np.float64)
    arr = arr.astype(np.float64)
    if acc.get("normalized"):
        if acc["componentType"] == 5120:
            arr = np.maximum(arr / 127.0, -1.0)
        elif acc["componentType"] == 5122:
            arr = np.maximum(arr / 32767.0, -1.0)
        elif acc["componentType"] == 5123:
            arr = arr / 65535.0
    return arr


def glb_tris(path, paint_override=None, accent_override=None, focus=None):
    """Return list of (tri_pos[3,3], tri_nrm[3,3], base_rgb, gloss, spec, metallic, emissive_rgb, matname)."""
    gltf, blob = _read_glb(path)
    mats = []
    for m in gltf.get("materials", []):
        pbr = m.get("pbrMetallicRoughness", {})
        base = pbr.get("baseColorFactor", [1, 1, 1, 1])[:3]
        rgb = tuple(min(255, int(255 * (c / 12.92 if c <= 0.0031308 else 1.055 * (c ** (1 / 2.4)) - 0.055))) for c in base)
        name = m.get("name", "")
        if name == "Paint" and paint_override is not None:
            rgb = tuple(paint_override)
        if name == "Accent" and accent_override is not None:
            rgb = tuple(accent_override)
        rough = float(pbr.get("roughnessFactor", 0.6))
        metal = float(pbr.get("metallicFactor", 0.0))
        emis = m.get("emissiveFactor", [0, 0, 0])
        emis_col = tuple(min(255, int(255 * min(1.0, c))) for c in emis)
        mats.append({
            "name": name,
            "rgb": rgb,
            "gloss": 1.0 - rough,
            "metal": metal,
            "emissive": emis_col,
        })
    out = []
    for node in gltf.get("nodes", []):
        if "mesh" not in node:
            continue
        if focus is not None and focus.lower() not in str(node.get("name", "")).lower():
            continue
        scale = node.get("scale", [1, 1, 1])
        trans = np.array(node.get("translation", [0, 0, 0]), dtype=np.float64)
        scale = np.array(scale, dtype=np.float64)
        mesh = gltf["meshes"][node["mesh"]]
        for prim in mesh["primitives"]:
            attrs = prim["attributes"]
            pos = _accessor(gltf, blob, attrs["POSITION"]) * scale + trans
            if "NORMAL" in attrs:
                nrm = _accessor(gltf, blob, attrs["NORMAL"])
                nrm = nrm / np.maximum(np.linalg.norm(nrm, axis=1, keepdims=True), 1e-6)
            else:
                nrm = np.zeros_like(pos)
            idx = _accessor(gltf, blob, prim["indices"]).astype(np.int64).reshape(-1)
            mat = mats[prim["material"]]
            tri_idx = idx.reshape(-1, 3)
            p = pos[tri_idx]
            n = nrm[tri_idx]
            fn = np.cross(p[:, 1] - p[:, 0], p[:, 2] - p[:, 0])
            fl = np.linalg.norm(fn, axis=1, keepdims=True)
            fn = fn / np.maximum(fl, 1e-12)
            # per-vertex normal validity: use face normal as fallback
            vl = np.linalg.norm(n, axis=2, keepdims=True)
            n = np.where(vl > 1e-3, n, fn[:, None, :])
            # keep normals consistent-ish with face winding for two sided shading
            flip_any = (np.sum(n * fn[:, None, :], axis=2) < -0.05).all(axis=1)
            n = np.where(flip_any[:, None, None], -n, n)
            valid = fl[:, 0] > 1e-12
            p = p[valid]
            n = n[valid]
            for k in range(len(p)):
                out.append((p[k], n[k], mat))
    return out


def _norm(v):
    v = np.asarray(v, dtype=np.float64)
    return v / max(float(np.linalg.norm(v)), 1e-9)


# Key light from front-upper-right of the scene, plus a cool fill from the left.
LIGHTS = [
    (_norm((0.45, 0.80, 0.42)), np.array([1.00, 0.96, 0.90]) * 1.08),
    (_norm((-0.55, 0.35, -0.60)), np.array([0.55, 0.66, 0.86]) * 0.42),
    (_norm((0.15, 0.25, -0.85)), np.array([0.70, 0.74, 0.82]) * 0.25),
]


def _env(r):
    """Procedural studio environment: bright sky band + soft horizon + dark floor."""
    ry = np.clip(r[1], -1.0, 1.0)
    sky = np.array([0.72, 0.82, 0.96])
    hor = np.array([0.92, 0.94, 0.98])
    gnd = np.array([0.10, 0.11, 0.14])
    if ry >= 0:
        t = ry ** 0.55
        c = hor * (1 - t) + sky * t
        # soft overhead studio strip highlight
        strip = math.exp(-((ry - 0.62) / 0.16) ** 2)
        c = c + np.array([1.0, 1.0, 1.0]) * 0.55 * strip
    else:
        t = min(1.0, -ry * 2.2)
        c = hor * (1 - t) + gnd * t
    # warm side bounce
    c = c + np.array([0.20, 0.12, 0.06]) * max(0.0, r[0] * 0.5 + 0.2)
    return c


def _panel_size():
    return 900, 900


def render(tris, path, mode="car", zoom=1.0, label=None):
    if not tris:
        raise ValueError("no triangles")
    allp = np.concatenate([t[0] for t in tris], axis=0)
    lo = allp.min(axis=0)
    hi = allp.max(axis=0)
    center = (lo + hi) * 0.5
    radius = float(np.linalg.norm(hi - lo) * 0.5)
    radius = max(radius, 0.1)
    corners = np.array([[x,y,z] for x in (lo[0],hi[0]) for y in (lo[1],hi[1]) for z in (lo[2],hi[2])])
    # Three orthographic-style views: front, side, top.
    dirs = [_norm((0.0, 0.0, 1.0)), _norm((1.0, 0.0, 0.0)), _norm((0.0, 1.0, 0.0)), _norm((0.7, -0.6, 0.7))]

    ground_y = float(lo[1])
    W, H = _panel_size()
    SS = 2
    RW, RH = W * SS, H * SS
    fov = math.radians(8.0)
    fl = 1.0 / math.tan(fov * 0.5)
    # horizontal fov for fitting
    htan = math.tan(fov * 0.5) * W / H
    fit_angle = min(math.atan(htan), fov * 0.5)

    bg_top = np.array([38.0, 44.0, 58.0])
    bg_bot = np.array([16.0, 18.0, 24.0])
    ramp = np.linspace(0.0, 1.0, H)[:, None, None]
    bg_col = (bg_top[None, :] * (1 - ramp.reshape(H, 1)) + bg_bot[None, :] * ramp.reshape(H, 1)).reshape(H, 1, 3)
    bg_small = np.broadcast_to(bg_col, (H, W, 3)).copy()
    bg = np.repeat(np.repeat(bg_small, SS, axis=0), SS, axis=1).astype(np.float32)

    panels = []

    for d in dirs:
        f = _norm(-d)
        _upref = np.array([0.0,0.0,1.0]) if abs(f[1]) > 0.9 else np.array([0.0,1.0,0.0])
        r = _norm(np.cross(f, _upref))
        u = np.cross(r, f)
        vecs = corners - center
        horiz = float(np.max(np.abs(vecs @ r)))
        vert = float(np.max(np.abs(vecs @ u)))
        view_extent = max(horiz, vert, 0.1)
        dist = view_extent / math.tan(fov * 0.5) / 0.85 * 1.03 * zoom
        eye = center + d * dist
        target = center.copy()
        # background + analytic ground plane with contact shadow
        xs_b = np.arange(RW, dtype=np.float32) + 0.5
        ys_b = np.arange(RH, dtype=np.float32) + 0.5
        nx_b = (xs_b / RW - 0.5) * 2.0 / fl
        ny_b = (0.5 - ys_b / RH) * 2.0 / fl
        RX, RY = np.meshgrid(nx_b, ny_b)
        rd = f[None, None, :] + r[None, None, :] * RX[..., None] + u[None, None, :] * RY[..., None]
        rdy = rd[..., 1]
        img = bg.copy()
        hit = rdy < -1e-4
        tt = np.where(hit, (ground_y - eye[1]) / np.where(hit, rdy, -1.0), -1.0)
        hit = hit & (tt > 0.0)
        gx = eye[0] + tt * rd[..., 0]
        gz = eye[2] + tt * rd[..., 2]
        ex = max((hi[0] - lo[0]) * 0.5, 0.2)
        ez = max((hi[2] - lo[2]) * 0.5, 0.2)
        sxg = (gx - center[0]) / ex
        szg = (gz - center[2]) / ez
        rr = np.sqrt(sxg * sxg + szg * szg)
        shadow = 0.30 + 0.42 * np.clip(rr / 1.05, 0.0, 1.0)
        shadow = np.where(rr > 1.05, 0.72 + 0.28 * np.clip(1.0 - (rr - 1.05) * 0.45, 0.0, 1.0), shadow)
        fade = np.clip(1.18 - rr * 0.42, 0.0, 1.0)
        grid = 0.94 + 0.06 * (((np.floor(gx * 1.0) + np.floor(gz * 1.0)) % 2) == 0)
        gcol = np.array([0.16, 0.18, 0.22])[None, None, :] * (shadow[..., None] * grid[..., None]) * fade[..., None] + bg * (1.0 - fade[..., None])
        img = np.where(hit[..., None], gcol.astype(np.float32), img)
        zbuf = np.full((RH, RW), 1e9, dtype=np.float32)

        # projected vertices cache
        def proj_pts(p):
            v = p - eye
            x = v @ r
            y = v @ u
            z = np.maximum(v @ f, 0.05)
            return np.stack([(x * fl / z * 0.5 + 0.5) * RW, (0.5 - y * fl / z * 0.5) * RH, z], axis=1)

        # Back-face cull: drop triangles whose geometric normal faces away from the camera.
        # Sort remaining triangles far-to-near for deterministic z-buffer updates.
        culled = []
        for pp, nn, mat in tris:
            nrm = np.cross(pp[1] - pp[0], pp[2] - pp[0])
            cen = pp.mean(axis=0)
            if np.dot(nrm, eye - cen) <= 0:
                continue
            depth = float(np.dot(cen - eye, f))
            culled.append((depth, pp, nn, mat))
        culled.sort(key=lambda x: -x[0])
        for _depth, pp, nn, mat in culled:
            sp = proj_pts(pp)
            mname = mat["name"]
            base = np.array(mat["rgb"], dtype=np.float64) / 255.0
            gloss = mat["gloss"]
            metal = mat["metal"]
            emis = np.array(mat["emissive"], dtype=np.float64)
            if mname in ("Ground",):
                # Ground: contact shadow under vehicle footprint, soft fade
                col = base[None, :] * np.ones((3, 1))
            is_emissive = np.max(emis) > 0.01
            # shade per vertex
            vcol = None
            if is_emissive:
                ecol = np.clip(base * 0.55 + emis, 0.0, 1.0)
                vcol = np.tile(ecol, (3, 1))
            else:
                vcol = np.zeros((3, 3))
                for ppk in range(3):
                    p = pp[ppk]
                    n = _norm(nn[ppk])
                    vdir = _norm(eye - p)
                    ndv = max(0.0, float(np.dot(n, vdir)))
                    diff = np.zeros(3)
                    spec = np.zeros(3)
                    for ldir, lcol in LIGHTS:
                        ndl = float(np.dot(n, ldir))
                        if ndl > 0.0:
                            diff += lcol * ndl
                            hv = _norm(ldir + vdir)
                            ndh = max(0.0, float(np.dot(n, hv)))
                            if ndh > 0:
                                spec += lcol * (ndh ** (8.0 + 180.0 * gloss)) * (0.25 + 2.6 * gloss)
                    # hemisphere ambient
                    hemi = 0.30 + 0.26 * max(0.0, n[1])
                    amb = np.array([0.62, 0.68, 0.78]) * hemi
                    diffuse_light = amb * 0.55 + diff * (1.0 - 0.55 * metal)
                    # environment reflection
                    refl = n * (2.0 * ndv) - vdir
                    refl = refl / max(float(np.linalg.norm(refl)), 1e-9)
                    env = _env(refl)
                    fres = 0.04 + 0.96 * (1.0 - ndv) ** 5
                    if mname == "Glass":
                        c = base * 0.22 * (0.5 + 0.5 * diffuse_light.mean()) + env * (0.35 + 0.55 * fres + 0.25 * gloss) + spec * 0.55
                    else:
                        kd = 1.0 - 0.55 * metal
                        k_env = (0.18 + 0.82 * fres) * (0.25 + 0.75 * gloss)
                        c = base * diffuse_light * kd + env * base * (metal * 0.85 + 0.10 + 0.55 * gloss) * (0.55 + 0.45 * fres)
                        c = c + env * k_env * 0.22 * (1.0 - metal * 0.4)
                        c = c + spec * (0.35 + 0.65 * (1.0 - metal * 0.3))
                    vcol[ppk] = c
            A, B, C = sp
            minx = min(RW, max(0, int(math.floor(min(A[0], B[0], C[0])))))
            maxx = min(RW, max(0, int(math.ceil(max(A[0], B[0], C[0]))) + 1))
            miny = min(RH, max(0, int(math.floor(min(A[1], B[1], C[1])))))
            maxy = min(RH, max(0, int(math.ceil(max(A[1], B[1], C[1]))) + 1))
            if maxx <= minx or maxy <= miny:
                continue
            den = (B[1] - C[1]) * (A[0] - C[0]) + (C[0] - B[0]) * (A[1] - C[1])
            if abs(den) < 1e-9:
                continue
            xs = np.arange(minx, maxx, dtype=np.float32) + 0.5
            ys = np.arange(miny, maxy, dtype=np.float32) + 0.5
            X, Y = np.meshgrid(xs, ys)
            w0 = ((B[1] - C[1]) * (X - C[0]) + (C[0] - B[0]) * (Y - C[1])) / den
            w1 = ((C[1] - A[1]) * (X - C[0]) + (A[0] - C[0]) * (Y - C[1])) / den
            w2 = 1.0 - w0 - w1
            mask = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
            if not mask.any():
                continue
            Z = w0 * A[2] + w1 * B[2] + w2 * C[2]
            sd = zbuf[miny:maxy, minx:maxx]
            upd = mask & (Z < sd)
            if not upd.any():
                continue
            sd[upd] = Z[upd]
            col = w0[..., None] * vcol[0] + w1[..., None] * vcol[1] + w2[..., None] * vcol[2]
            si = img[miny:maxy, minx:maxx]
            si[upd] = np.clip(col[upd] * 255.0, 0, 255)
        # downsample with box filter
        small = img.reshape(H, SS, W, SS, 3).mean(axis=(1, 3))
        # gentle tone map
        small = np.clip(small, 0, 255)
        panels.append(small.astype(np.uint8))
    out = np.concatenate(panels, axis=1)
    Image.fromarray(out).save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--mode", default=None)
    ap.add_argument("--only", default=None)
    ap.add_argument("--glb", type=Path, default=None)
    ap.add_argument("--zoom", type=float, default=1.0)
    ap.add_argument("--focus", default=None)
    ap.add_argument("--color", default=None)
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    root = Path("app/src/main/assets")
    if args.glb is not None:
        rgb = tuple(int(args.color[i:i + 2], 16) for i in (0, 2, 4)) if args.color else None
        tris = glb_tris(args.glb, rgb, focus=args.focus)
        render(tris, args.out / (args.glb.stem + ".png"), args.mode or "other", args.zoom)
        print("rendered", args.glb)
        return
    catalog = {}
    try:
        vt = Path("app/src/main/java/com/example/model/Vehicle.kt").read_text()
        for mm in re.finditer(r'id\s*=\s*"(\w+)".*?primaryColor\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\).*?accentColor\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)', vt, re.S):
            catalog[mm.group(1)] = (tuple(int(mm.group(2)[i:i+2], 16) for i in (0, 2, 4)),
                                    tuple(int(mm.group(3)[i:i+2], 16) for i in (0, 2, 4)))
    except Exception:
        catalog = {}
    m = json.load(open(root / "vehicles/vehicle_manifest.json"))
    for e in m["vehicles"]:
        if args.only and e["vehicleId"] != args.only:
            continue
        is_car = e["category"] == "CAR"
        cat = catalog.get(e["vehicleId"])
        rgb = cat[0] if cat else STYLE_COLOR.get(e["style"], (210, 60, 60))
        acc = cat[1] if cat else None
        tris = glb_tris(root / e["baseModelAsset"], rgb, acc, focus=args.focus)
        stem = Path(e["baseModelAsset"]).stem.replace("_lod0", "")
        render(tris, args.out / (stem + ".png"), args.mode or ("car" if is_car else "bike"), args.zoom)
        print("rendered", stem, len(tris), "tris")


if __name__ == "__main__":
    main()
