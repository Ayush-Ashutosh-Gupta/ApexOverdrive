# Apex Overdrive — Vehicle Materials & Texture Guidelines

Place shared or variant-specific 1K/2K vehicle textures (`.webp` / `.png`) in `app/src/main/assets/vehicles/materials/` when not embedded directly inside `.glb` binaries.

## Memory & Texture Budget (Samsung Galaxy A52 / < 2 GB Target)
- **Standard Textures (Default):** `1024 x 1024` `.webp` (lossy 85–90 or lossless) or `.png`.
- **Hero Paint / Livery (LOD0 Selective Only):** Up to `2048 x 2048` on primary showcase livery when needed. The runtime `GlbParser` automatically clamps texture decoding via `BitmapFactory.Options.inSampleSize` (1024 px default, 2048 px hero cap) and immediately recycles CPU `Bitmap` objects after OpenGL texture upload.
- **Never preload unused vehicles:** Only the active Showroom vehicle or active race vehicles (`player` + current race `rivals`) are decoded and uploaded to GPU memory.

## Material Authoring Notes (OpenGL ES 2.0 Blinn-Phong + Metallic Clearcoat Shader)
- **Metallic / Roughness Mapping:** `GlbParser` maps `pbrMetallicRoughness.metallicFactor` and `roughnessFactor` into vertex `matMode` (`0.0` matte rubber, `0.45` satin trim, `0.85–0.96` automotive clearcoat & glass, `>= 1.5` unlit emissive LEDs).
- **Dynamic Catalog Tinting:** Nodes named `BodyPaint`, `SecondaryTrim`, or `AccentTrim` automatically receive `Vehicle.primaryColor`, `Vehicle.secondaryColor`, and `Vehicle.accentColor` multipliers so shared archetype `.glb` meshes support all 20 unique catalog variants with minimal APK/RAM overhead.
- **Emissive Lights:** Materials on `BrakeLights` or `Headlights` (or `emissiveFactor` luminance > 0.25) automatically receive `matMode >= 1.5` and respond to `uEmissionScale` in gameplay & showroom.
