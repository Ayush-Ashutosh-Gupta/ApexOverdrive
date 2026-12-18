#!/usr/bin/env python3
"""Offline software z-buffer renderer for GLB assets (validation only)."""
import argparse, json, math, struct
from pathlib import Path
import numpy as np
from PIL import Image

COL = {
    "Paint": (225, 58, 64), "Carbon": (28, 31, 38), "Trim": (38, 42, 54), "Accent": (248, 196, 42),
    "Glass": (16, 28, 44), "Chassis": (16, 18, 24), "Headlight": (255, 250, 225), "Brake": (255, 35, 55), "Rubber": (20, 20, 23),
    "Alloy": (190, 196, 206), "BrakeDisc": (105, 112, 124), "Leather": (34, 38, 48), "SuitPanel": (212, 218, 228),
    "Visor": (30, 110, 160), "Chrome": (228, 233, 242), "Whitewall": (235, 232, 220), "GlowWhite": (200, 246, 255),
    "Interior": (10, 11, 14),
}
STYLE_COLOR = {
    "SUPERCAR": (215, 42, 52), "HYPERCAR": (32, 170, 215), "COUPE": (58, 88, 140), "SPEEDSTER": (235, 140, 30),
    "MUSCLE": (235, 85, 34), "SUPERBIKE": (108, 200, 48), "LIGHTCYCLE": (40, 200, 230), "MOTOGP": (215, 32, 52),
    "CHOPPER": (185, 195, 208), "STREETFIGHTER": (196, 128, 40),
}


def norm(a):
    l = math.sqrt(sum(x * x for x in a)) or 1.0
    return tuple(x / l for x in a)


def sub(a, b):
    return tuple(x - y for x, y in zip(a, b))


def cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def dot(a, b):
    return sum(x * y for x, y in zip(a, b))


def load_glb(path):
    b = Path(path).read_bytes()
    magic, ver, length = struct.unpack_from("<III", b, 0)
    assert magic == 0x46546C67
    off = 12
    js = None
    bi = None
    while off < len(b):
        clen, ctype = struct.unpack_from("<II", b, off)
        data = b[off + 8:off + 8 + clen]
        off += 8 + clen
        if ctype == 0x4E4F534A:
            js = json.loads(data.decode("utf8").rstrip("\x00 "))
        elif ctype == 0x004E4942:
            bi = data
    return js, bi


def acc_data(js, bi, idx, fmt, comps):
    a = js["accessors"][idx]
    bv = js["bufferViews"][a["bufferView"]]
    start = bv.get("byteOffset", 0) + a.get("byteOffset", 0)
    n = a["count"] * comps
    dt = np.dtype(fmt).newbyteorder("<")
    return np.frombuffer(bi, dtype=dt, count=n, offset=start).reshape(a["count"], comps)


def glb_tris(path, paint_override=None, accent_override=None):
    js, bi = load_glb(path)
    mats = js.get("materials", [])
    tris = []
    nodes = js.get("nodes", [])
    for node in nodes:
        if "mesh" not in node:
            continue
        t = node.get("translation", [0, 0, 0])
        mesh = js["meshes"][node["mesh"]]
        for prim in mesh["primitives"]:
            at = prim["attributes"]
            pa = js["accessors"][at["POSITION"]]
            if pa["componentType"] == 5122:
                pos = acc_data(js, bi, at["POSITION"], "i2", 3).astype(np.float64) / 32767.0
            elif pa["componentType"] == 5120:
                pos = acc_data(js, bi, at["POSITION"], "i1", 3).astype(np.float64) / 127.0
            elif pa["componentType"] == 5123:
                pos = acc_data(js, bi, at["POSITION"], "u2", 3).astype(np.float64) / 65535.0
            else:
                pos = acc_data(js, bi, at["POSITION"], "f4", 3)
            ct = js["accessors"][prim["indices"]]["componentType"]
            idx = acc_data(js, bi, prim["indices"], "u2" if ct == 5123 else "u4", 1).reshape(-1)
            mname = mats[prim["material"]]["name"]
            base = COL.get(mname, (180, 180, 180))
            if mname == "Paint" and paint_override is not None:
                base = paint_override
            if mname == "Accent" and accent_override is not None:
                base = accent_override
            shift = np.array(t, dtype=np.float64)
            ns = np.array(node.get("scale", [1.0, 1.0, 1.0]), dtype=np.float64)
            p = pos.astype(np.float64) * ns + shift
            for i in range(0, len(idx), 3):
                a, bb, c = p[idx[i]], p[idx[i + 1]], p[idx[i + 2]]
                tris.append((a, bb, c, base, mname))
    return tris


def render(tris, path, mode="car", zoom=1.0):
    W, H = 640, 440
    if mode == "car":
        views = [((5.6, 2.7, 6.5), (0, 0.5, 0)), ((-5.6, 2.4, -6.5), (0, 0.5, 0)), ((8.6, 1.2, 0.0), (0, 0.5, 0))]
    elif mode == "bike":
        views = [((2.9, 1.65, 3.3), (0, 0.8, 0)), ((-2.9, 1.55, -3.3), (0, 0.8, 0)), ((4.3, 0.95, 0.0), (0, 0.8, 0))]
    else:
        views = [((8, 5, 9), (0, 0.6, 0)), ((-8, 4.5, -9), (0, 0.6, 0)), ((13, 2.5, 0), (0, 0.6, 0))]
    light = norm((0.45, 0.85, 0.35))
    panels = []
    for eye, target in views:
        img = np.zeros((H, W, 3), dtype=np.float32)
        img[:] = (24, 29, 40)
        depth = np.full((H, W), 1e9, dtype=np.float32)
        eye = np.array(eye, dtype=np.float64) / zoom
        target = np.array(target, dtype=np.float64)
        f = target - eye
        f = f / np.linalg.norm(f)
        r = np.cross(f, np.array([0, 1.0, 0]))
        r = r / np.linalg.norm(r)
        u = np.cross(r, f)
        fov = math.radians(34)
        fl = 1.0 / math.tan(fov * 0.5)

        def proj(p):
            v = p - eye
            x = np.dot(v, r)
            y = np.dot(v, u)
            z = max(np.dot(v, f), 0.05)
            return ((x * fl / z * 0.5 + 0.5) * W, (0.5 - y * fl / z * 0.5) * H, z)

        for a, bb, c, base, mname in tris:
            n = cross(sub(bb, a), sub(c, a))
            ln = math.sqrt(sum(x * x for x in n))
            if ln < 1e-10:
                continue
            n = tuple(x / ln for x in n)
            if mname == "Glass":
                sh = 0.75 + 0.35 * abs(dot(n, light))
            else:
                sh = 0.32 + 0.62 * abs(dot(n, light)) + 0.16 * abs(n[1])
            if mname in ("Headlight", "Brake", "GlowWhite"):
                col = base
            else:
                col = (min(255, base[0] * sh), min(255, base[1] * sh), min(255, base[2] * sh))
            A = proj(a)
            B = proj(bb)
            C = proj(c)
            minx = max(0, int(min(A[0], B[0], C[0])))
            maxx = min(W - 1, int(max(A[0], B[0], C[0])) + 1)
            miny = max(0, int(min(A[1], B[1], C[1])))
            maxy = min(H - 1, int(max(A[1], B[1], C[1])) + 1)
            if maxx < minx or maxy < miny:
                continue
            den = (B[1] - C[1]) * (A[0] - C[0]) + (C[0] - B[0]) * (A[1] - C[1])
            if abs(den) < 1e-9:
                continue
            xs = np.arange(minx, maxx + 1, dtype=np.float32) + 0.5
            ys = np.arange(miny, maxy + 1, dtype=np.float32) + 0.5
            X, Y = np.meshgrid(xs, ys)
            w0 = ((B[1] - C[1]) * (X - C[0]) + (C[0] - B[0]) * (Y - C[1])) / den
            w1 = ((C[1] - A[1]) * (X - C[0]) + (A[0] - C[0]) * (Y - C[1])) / den
            w2 = 1.0 - w0 - w1
            mask = (w0 >= -1e-4) & (w1 >= -1e-4) & (w2 >= -1e-4)
            if not mask.any():
                continue
            Z = w0 * A[2] + w1 * B[2] + w2 * C[2]
            sd = depth[miny:maxy + 1, minx:maxx + 1]
            upd = mask & (Z < sd)
            if not upd.any():
                continue
            sd[upd] = Z[upd]
            si = img[miny:maxy + 1, minx:maxx + 1]
            si[upd] = col
        panels.append(np.clip(img, 0, 255).astype(np.uint8))
    out = np.concatenate(panels, axis=1)
    Image.fromarray(out).save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", type=Path, required=True)
    ap.add_argument("--mode", default=None)
    ap.add_argument("--only", default=None)
    ap.add_argument("--glb", type=Path, default=None)
    ap.add_argument("--zoom", type=float, default=1.0)
    ap.add_argument("--color", default=None)
    args = ap.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    root = Path("app/src/main/assets")
    if args.glb is not None:
        rgb = tuple(int(args.color[i:i + 2], 16) for i in (0, 2, 4)) if args.color else None
        tris = glb_tris(args.glb, rgb)
        render(tris, args.out / (args.glb.stem + ".png"), args.mode or "other", args.zoom)
        print("rendered", args.glb)
        return
    m = json.load(open(root / "vehicles/vehicle_manifest.json"))
    for e in m["vehicles"]:
        if args.only and e["vehicleId"] != args.only:
            continue
        is_car = e["category"] == "CAR"
        rgb = STYLE_COLOR.get(e["style"], (210, 60, 60))
        tris = glb_tris(root / e["baseModelAsset"], rgb)
        stem = Path(e["baseModelAsset"]).stem.replace("_lod0", "")
        render(tris, args.out / (stem + ".png"), args.mode or ("car" if is_car else "bike"), args.zoom)
        print("rendered", stem, len(tris), "tris")


if __name__ == "__main__":
    main()
