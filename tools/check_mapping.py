#!/usr/bin/env python3
import json, re, struct
from pathlib import Path
ROOT=Path(__file__).resolve().parent.parent
ASSETS=ROOT/'app/src/main/assets'
VEH=ASSETS/'vehicles'

def valid_header(p):
    if not p.exists(): return False
    data=p.read_bytes()
    if len(data)<12: return False
    if data[:4]!=b'glTF': return False
    if struct.unpack('<I',data[4:8])[0]!=2: return False
    if struct.unpack('<I',data[8:12])[0]!=len(data): return False
    return True

# cars/bikes from manifest
manifest=json.loads((VEH/'vehicle_manifest.json').read_text())
entries={e['vehicleId']:e for e in manifest['vehicles']}

# planes from Aircraft.kt
kt=(ROOT/'app/src/main/java/com/example/model/Aircraft.kt').read_text()
plane_ids=sorted(set(re.findall(r'id\s*=\s*"(aircraft_\d+)"',kt)))

rows=[]
# cars
for vid,e in entries.items():
    if e['category']!='CAR': continue
    p0=ASSETS/e['baseModelAsset']; p1=ASSETS/e['lod1ModelAsset']
    rows.append(('car',vid,e['baseModelAsset'],e['lod1ModelAsset'],p0.exists() and valid_header(p0),p1.exists() and valid_header(p1)))
# bikes
for vid,e in entries.items():
    if e['category']!='BIKE': continue
    p0=ASSETS/e['baseModelAsset']; p1=ASSETS/e['lod1ModelAsset']
    rows.append(('bike',vid,e['baseModelAsset'],e['lod1ModelAsset'],p0.exists() and valid_header(p0),p1.exists() and valid_header(p1)))
# planes
for pid in plane_ids:
    p0rel=f'vehicles/planes/{pid}_lod0.glb'  # relative to assets? store full
    # actual relative to VEH
    r0=f'planes/{pid}_lod0.glb'; r1=f'planes/{pid}_lod1.glb'
    p0=VEH/r0; p1=VEH/r1
    rows.append(('plane',pid,r0,r1,p0.exists() and valid_header(p0),p1.exists() and valid_header(p1)))

# print table
print(f"{'type':6}{'id':16}{'lod0 path':40}{'lod1 path':40}{'lod0':6}{'lod1':6}")
all_ok=True
for t,vid,p0r,p1r,o0,o1 in rows:
    print(f"{t:6}{vid:16}{p0r:40}{p1r:40}{str(o0):6}{str(o1):6}")
    if not (o0 and o1): all_ok=False

# assert no wrong folder: planes only aircraft
for p in (VEH/'planes').glob('*.glb'):
    assert p.name.startswith('aircraft_'), f"wrong file in planes: {p.name}"
for p in (VEH/'cars').glob('*.glb'):
    assert not p.name.startswith('aircraft_'), f"aircraft in cars: {p.name}"
for p in (VEH/'bikes').glob('*.glb'):
    assert not p.name.startswith('aircraft_'), f"aircraft in bikes: {p.name}"

# assert no catalog entry missing
assert len(plane_ids)==16, f"expected 16 planes got {len(plane_ids)}"
assert all_ok, "some missing/invalid"
print(f"\nTotal entries: {len(rows)} (cars 10 + bikes 10 + planes {len(plane_ids)})")
print("MAPPING OK")
