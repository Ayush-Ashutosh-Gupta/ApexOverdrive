#!/usr/bin/env python3
"""Integrity check for all vehicle GLBs."""
import json
import os
import struct
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
VEH = ROOT / "app" / "src" / "main" / "assets" / "vehicles"

failures = 0
rows = []

def check(path):
    global failures
    rel = path.relative_to(VEH)
    folder = rel.parts[0] if len(rel.parts) > 1 else ""
    size = path.stat().st_size
    ok = True
    msgs = []
    magic = ""
    version = 0
    declared = 0
    chunk1 = ""
    chunk2 = ""
    tris = 0
    # magic/version/length
    if size < 12:
        ok = False; msgs.append("file too small")
        magic = path.read_bytes()[:4]
    else:
        data = path.read_bytes()
        magic = data[:4].decode("latin1")
        version = struct.unpack("<I", data[4:8])[0]
        declared = struct.unpack("<I", data[8:12])[0]
        if magic != "glTF":
            ok = False; msgs.append(f"bad magic {magic!r}")
        if version != 2:
            ok = False; msgs.append(f"bad version {version}")
        if declared != size:
            ok = False; msgs.append(f"length mismatch declared={declared} actual={size}")
        # chunks
        off = 12
        ctypes = []
        cinfo = []
        overrun = False
        while off < size:
            if off + 8 > size:
                overrun = True; break
            cl = struct.unpack("<I", data[off:off+4])[0]
            ct = data[off+4:off+8]
            ctypes.append(ct)
            if off + 8 + cl > size:
                overrun = True; break
            cinfo.append((ct, cl, off))
            off += 8 + cl
        if overrun:
            ok = False; msgs.append("chunk overrun/truncated")
        if len(ctypes) < 2:
            ok = False; msgs.append("missing chunks")
        else:
            chunk1 = ctypes[0].decode("latin1").rstrip("\x00")
            chunk2 = ctypes[1].decode("latin1").rstrip("\x00")
            if ctypes[0] != b"JSON":
                ok = False; msgs.append(f"first chunk {ctypes[0]!r} not JSON")
            if ctypes[1] != b"BIN\x00":
                ok = False; msgs.append(f"second chunk {ctypes[1]!r} not BIN\\0")
        # triangle count from indices
        try:
            jl = struct.unpack("<I", data[12:16])[0]
            j = json.loads(data[20:20+jl])
            for m in j.get("meshes", []):
                for prim in m.get("primitives", []):
                    acc_idx = prim["indices"]
                    acc = j["accessors"][acc_idx]
                    tris += acc["count"] // 3
        except Exception as e:
            ok = False; msgs.append(f"json/parse error {e}")
        if tris == 0:
            ok = False; msgs.append("ZERO TRIANGLES")
        # folder check
        name = path.name
        if folder not in ("cars", "bikes", "planes"):
            ok = False; msgs.append(f"wrong folder {folder!r}")
        if folder == "planes" and not name.startswith("aircraft_"):
            ok = False; msgs.append("non-aircraft in planes/")
        if folder in ("cars", "bikes") and name.startswith("aircraft_"):
            ok = False; msgs.append("aircraft in wrong folder")
        if not ok:
            failures += 1
        rows.append((str(rel), magic, version, declared, size, chunk1, chunk2, tris, folder, ok, msgs))
        print(f"{rel}: magic={magic} ver={version} decl={declared} size={size} c1={chunk1} c2={chunk2} tris={tris} folder={folder} {'OK' if ok else 'FAIL '+str(msgs)}")

def main():
    glbs = sorted(VEH.rglob("*.glb"))
    print(f"Found {len(glbs)} GLBs")
    for g in glbs:
        check(g)
    # summary per group/LOD
    from collections import defaultdict
    groups = defaultdict(lambda: defaultdict(list))
    for rel, magic, version, declared, size, c1, c2, tris, folder, ok, msgs in rows:
        # determine lod
        lod = "lod0" if "_lod0.glb" in rel else "lod1" if "_lod1.glb" in rel else "other"
        groups[folder][lod].append(tris)
    print("\n=== SUMMARY (tris) ===")
    for folder in sorted(groups):
        for lod in sorted(groups[folder]):
            vals = groups[folder][lod]
            print(f"{folder} {lod}: min={min(vals)} max={max(vals)} count={len(vals)}")
    print(f"\nFAILURES: {failures}")
    if failures:
        sys.exit(1)

if __name__ == "__main__":
    main()
