# Apex Overdrive — 3D Motorcycle Assets (glTF 2.0 `.glb`)

Place professionally authored, Blender-exported `.glb` motorcycle & rider models in this directory (`app/src/main/assets/vehicles/bikes/`).

## Coordinate System & Scale
- **Units:** 1 unit = 1 meter.
- **Orientation:** `+Y` Up, `+Z` Forward, `+X` Right.
- **Ground Contact:** Lowest front/rear tire tread at `y = 0.0`, centered at `x = 0.0`.
- **Target Envelope:** Length `~2.0m–2.35m` (`~2.45m` chopper), wheel radius `~0.32m–0.34m`.

## Required Node Hierarchy (Exact Node Names)
- `Chassis` — Frame, swingarm, engine block, rear fairing.
- `BodyPaint` — Tank & primary fairing panels (tinted dynamically by `Vehicle.primaryColor`).
- `SecondaryTrim` — Frame/swingarm/seat trim (tinted by `Vehicle.secondaryColor`).
- `AccentTrim` — Rim tape, neon strips, livery accents (tinted by `Vehicle.accentColor`).
- `Windscreen` — Tinted aero windscreen.
- `FrontFork` — Steerable triple-clamp, forks, front fender (`FrontAssembly` alias also accepted; rotates around steering axis on input).
- `Handlebars` — Attached under `FrontFork`.
- `Wheel_F`, `Wheel_R` — Centered at front/rear axle hubs for wheel spin & front steering.
- `Rider_Root` / `Rider` — Articulated racing rider torso/helmet/leathers/boots (leans dynamically into corners with bike roll).
- `Headlights` — Front LED projector optics.
- `BrakeLights` — Rear tail LED emitter.
- `Exhaust_L`, `Exhaust_R` — Empty transform nodes at muffler outlets for nitro/flame anchors.

## LOD & Polygon Budget
- **LOD0 (`*_lod0.glb`):** Player bike & Showroom turntable (`15,000 – 36,000` triangles, `< 65,000` vertices per primitive).
- **LOD1 (`*_lod1.glb`):** Distant rival bikes (`4,500 – 10,000` triangles).

## Required Bike Models Mapped in `vehicle_manifest.json`
- `superbike_ninja_lod0.glb` / `_lod1.glb` (`bike_01`, `bike_02`, `bike_09`)
- `lightcycle_pulse_lod0.glb` / `_lod1.glb` (`bike_03`, `bike_08`)
- `motogp_redline_lod0.glb` / `_lod1.glb` (`bike_04`, `bike_07`)
- `chopper_cruiser_lod0.glb` / `_lod1.glb` (`bike_05`)
- `streetfighter_raven_lod0.glb` / `_lod1.glb` (`bike_06`, `bike_10`)
