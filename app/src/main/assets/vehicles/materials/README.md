# Apex Overdrive — Vehicle Livery Materials & Texture Guidelines

Generated 256×256 lossy `.webp` liveries for all 20 car/bike variants live here
(20 files, about 18 KB total). Each livery has a pure-white guard patch at the top-left,
used by UV `(0.012, 0.012)` on chassis, trim, glass and light batches so the external
livery is applied only to `BodyPaint` batches.

## Memory & Texture Budget (low-end Android / < 2 GB target)
- **Bundled liveries:** `256 × 256` `.webp`, under 1 KB each. They decode to `256 KB` RGBA
  while uploading and the CPU bitmap is recycled right after upload.
- **Optional hero textures:** if a later hand-authored livery needs more detail, keep it
  `<= 1024 × 1024` `.webp`; `GlbParser` caps decoded textures at 1024 px and recycles
  CPU bitmaps after OpenGL upload.
- **Never preload unused variants:** only the active showroom vehicle or active race
  vehicles (player + current rivals) are decoded and uploaded.
- **No embedded textures:** `.glb` files contain geometry and material factors only,
  which keeps each file small and avoids duplicate texture memory.

## Material Notes (OpenGL ES 2.0 Blinn-Phong + metallic clearcoat shader)
- `pbrMetallicRoughness.metallicFactor` / `roughnessFactor` map to vertex `matMode`
  (`0.0` matte rubber, `0.45` satin trim, `0.85–0.96` clearcoat/glass, `>= 1.5` emissive LEDs).
- `BodyPaint`, `SecondaryTrim` and `AccentTrim` receive catalog primary/secondary/accent
  colours, so shared archetype GLBs support all 20 variants with minimal storage and RAM.
- `BrakeLights` / `Headlights` (or emissive material luminance > 0.25) receive
  `matMode >= 1.5` and respond to `uEmissionScale` during gameplay and showroom.
