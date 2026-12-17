# Apex Overdrive — 3D Car Assets (glTF 2.0 `.glb`)

Place professionally authored, Blender-exported `.glb` car models in this directory (`app/src/main/assets/vehicles/cars/`).

## Coordinate System & Scale
- **Units:** 1 unit = 1 meter.
- **Orientation:** `+Y` Up, `+Z` Forward (nose pointing `+Z`), `+X` Right (driver/passenger width).
- **Ground Contact:** Lowest tire tread point at `y = 0.0`. Center car left-right at `x = 0.0` and wheelbase centered near `z = 0.0`.
- **Target Envelope:** Length `~4.3m–4.8m`, width `~1.85m–2.05m`, wheel radius `~0.33m–0.36m`.

## Required Node Hierarchy (Exact Node Names)
- `Chassis` — Root chassis mesh (underbody floor, diffuser, intakes, aero splitters).
- `BodyPaint` — Primary painted body panels (tinted dynamically by `Vehicle.primaryColor` unless livery texture disables tint).
- `SecondaryTrim` — Carbon trim, skirts, mirrors, pillars (tinted by `Vehicle.secondaryColor`).
- `AccentTrim` — Aero stripes, calipers, wing endplates (tinted by `Vehicle.accentColor`).
- `Glass` — Windshield, side windows, headlamp covers.
- `Headlights` — Front emissive DRL / projector lenses.
- `BrakeLights` — Rear LED taillights / center brake bar (flares automatically on braking & nitro).
- `Spoiler` — Rear aero wing / ducktail (optional).
- `Wheel_FL`, `Wheel_FR`, `Wheel_RL`, `Wheel_RR` — Centered at each wheel's hub axle (`(0,0,0)` in local node space) for independent steering and spin.
- `Exhaust_L`, `Exhaust_R` — Empty transform nodes positioned at tailpipe tips for nitro/backfire particles.

## LOD & Polygon Budget
- **LOD0 (`*_lod0.glb`):** Player vehicle & Showroom turntable (`18,000 – 42,000` triangles, `< 65,000` vertices per primitive).
- **LOD1 (`*_lod1.glb`):** Rival cars beyond 85m (`5,000 – 12,000` triangles).

## Required Car Models Mapped in `vehicle_manifest.json`
- `supercar_apex_lod0.glb` / `_lod1.glb` (`car_01`, `car_05`, `car_09`)
- `hypercar_volt_lod0.glb` / `_lod1.glb` (`car_02`, `car_08`)
- `coupe_phantom_lod0.glb` / `_lod1.glb` (`car_03`, `car_06`)
- `speedster_rs_lod0.glb` / `_lod1.glb` (`car_04`, `car_10`)
- `muscle_inferno_lod0.glb` / `_lod1.glb` (`car_07`)
