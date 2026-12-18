package com.example.engine.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLUtils
import com.example.model.SurfaceType
import com.example.model.Track
import kotlin.random.Random

class GlTexturePack(
    val roadTexId: Int,
    val atlasTexId: Int,
    val particleTexId: Int
) {
    fun release() {
        val ids = intArrayOf(roadTexId, atlasTexId, particleTexId)
        GLES20.glDeleteTextures(ids.size, ids, 0)
    }
}

/**
 * Generates crisp procedural mipmapped GPU textures once on GL surface creation,
 * then immediately recycles temporary CPU bitmaps to minimize heap memory.
 */
class TrackBitmapSet(
    val road: Bitmap,
    val atlas: Bitmap,
    val particle: Bitmap
) {
    fun recycle() {
        road.recycle()
        atlas.recycle()
        particle.recycle()
    }
}

object GlTextures {

    fun createTrackBitmaps(track: Track): TrackBitmapSet {
        return TrackBitmapSet(
            road = generateRoadBitmap(track),
            atlas = generateAtlasBitmap(track),
            particle = generateSoftRadialBitmap()
        )
    }

    fun createTrackTextures(track: Track): GlTexturePack {
        val bitmaps = createTrackBitmaps(track)
        val roadBmp = bitmaps.road
        val atlasBmp = bitmaps.atlas
        val particleBmp = bitmaps.particle

        val roadTex = uploadMipmappedTexture(roadBmp, repeatU = false, repeatV = true)
        val atlasTex = uploadMipmappedTexture(atlasBmp, repeatU = true, repeatV = true)
        val particleTex = uploadMipmappedTexture(particleBmp, repeatU = false, repeatV = false)

        roadBmp.recycle()
        atlasBmp.recycle()
        particleBmp.recycle()

        return GlTexturePack(roadTex, atlasTex, particleTex)
    }

    private fun uploadMipmappedTexture(bmp: Bitmap, repeatU: Boolean, repeatV: Boolean): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_WRAP_S,
            if (repeatU) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_WRAP_T,
            if (repeatV) GLES20.GL_REPEAT else GLES20.GL_CLAMP_TO_EDGE
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return texId
    }

    private fun composeToAndroidColor(c: androidx.compose.ui.graphics.Color): Int {
        return Color.argb(
            (c.alpha * 255).toInt().coerceIn(0, 255),
            (c.red * 255).toInt().coerceIn(0, 255),
            (c.green * 255).toInt().coerceIn(0, 255),
            (c.blue * 255).toInt().coerceIn(0, 255)
        )
    }

    private fun generateRoadBitmap(track: Track): Bitmap {
        // Drawn in a 512 unit design space, rasterised at 256 px to halve texture memory and upload cost.
        val w = 512
        val h = 512
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(0.5f, 0.5f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Base neutral grey asphalt so vertex tinting controls exact hue
        canvas.drawColor(Color.rgb(186, 190, 196))

        val rng = Random(42)
        // Aggregate tarmac speckle + fine micro-grit streaks
        for (i in 0 until 5400) {
            val x = rng.nextFloat() * w
            val y = rng.nextFloat() * h
            val v = 142 + rng.nextInt(76)
            paint.color = Color.rgb(v, v, v + 3)
            canvas.drawRect(x, y, x + 2.0f, y + 6.5f, paint)
        }

        // Rubbered-in racing line & braking grooves
        paint.color = Color.argb(46, 18, 20, 26)
        canvas.drawRect(w * 0.17f, 0f, w * 0.33f, h.toFloat(), paint)
        canvas.drawRect(w * 0.67f, 0f, w * 0.83f, h.toFloat(), paint)
        paint.color = Color.argb(24, 14, 16, 20)
        canvas.drawRect(w * 0.43f, 0f, w * 0.57f, h.toFloat(), paint)

        // Surface-specific markings: wet puddle sheen / ice frost / maglev energy conduit
        when (track.surfaceType) {
            SurfaceType.WET_ASPHALT -> {
                paint.color = Color.argb(56, 175, 212, 248)
                canvas.drawOval(w * 0.12f, h * 0.12f, w * 0.41f, h * 0.56f, paint)
                canvas.drawOval(w * 0.57f, h * 0.44f, w * 0.88f, h * 0.90f, paint)
            }
            SurfaceType.SNOW_ICE -> {
                paint.color = Color.argb(78, 226, 246, 255)
                canvas.drawRect(0f, 0f, w * 0.10f, h.toFloat(), paint)
                canvas.drawRect(w * 0.90f, 0f, w.toFloat(), h.toFloat(), paint)
            }
            SurfaceType.ORBITAL_MAGLEV -> {
                paint.color = Color.argb(145, 110, 232, 255)
                canvas.drawRect(w * 0.480f, 0f, w * 0.520f, h.toFloat(), paint)
                paint.color = Color.argb(75, 192, 132, 252)
                canvas.drawRect(w * 0.12f, 0f, w * 0.135f, h.toFloat(), paint)
                canvas.drawRect(w * 0.865f, 0f, w * 0.88f, h.toFloat(), paint)
            }
            else -> Unit
        }

        // Crisp FIA-style outer white edge lines + subtle shoulder seam
        paint.color = Color.argb(238, 246, 249, 254)
        canvas.drawRect(8f, 0f, 22f, h.toFloat(), paint)
        canvas.drawRect(w - 22f, 0f, w - 8f, h.toFloat(), paint)

        // Dashed center & quarter lane dividers using track.laneLineColor
        paint.color = composeToAndroidColor(track.laneLineColor)
        val dashH = 92f
        val gapH = 78f
        var y = 16f
        while (y < h) {
            canvas.drawRect(w * 0.491f, y, w * 0.509f, (y + dashH).coerceAtMost(h.toFloat()), paint)
            paint.alpha = 145
            canvas.drawRect(w * 0.245f, y + 20f, w * 0.255f, (y + 20f + dashH * 0.7f).coerceAtMost(h.toFloat()), paint)
            canvas.drawRect(w * 0.745f, y + 20f, w * 0.755f, (y + 20f + dashH * 0.7f).coerceAtMost(h.toFloat()), paint)
            paint.alpha = 255
            y += dashH + gapH
        }

        return bmp
    }

    private fun generateAtlasBitmap(track: Track): Bitmap {
        // Design space stays 512 units (4x4 tiles of 128); output atlas is 256 px to cut texture memory.
        val size = 512
        val tile = 128
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(0.5f, 0.5f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rng = Random(1337)

        fun tileRect(col: Int, row: Int, draw: (Float, Float) -> Unit) {
            draw((col * tile).toFloat(), (row * tile).toFloat())
        }

        // (0,0) Racing Kerb Rumble Blocks
        tileRect(0, 0) { ox, oy ->
            paint.color = Color.WHITE
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(212, 216, 224)
            for (k in 0..3) {
                if (k % 2 == 0) canvas.drawRect(ox, oy + k * 32f, ox + tile, oy + (k + 1) * 32f, paint)
            }
            paint.color = Color.argb(65, 25, 28, 36)
            for (k in 1..3) {
                canvas.drawRect(ox, oy + k * 32f - 2f, ox + tile, oy + k * 32f + 2f, paint)
            }
        }

        // (1,0) Corrugated Guardrail / Concrete Jersey Wall with Hazard Cap
        tileRect(1, 0) { ox, oy ->
            paint.color = Color.rgb(206, 212, 222)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(122, 128, 142)
            canvas.drawRect(ox, oy + 38f, ox + tile, oy + 52f, paint)
            canvas.drawRect(ox, oy + 80f, ox + tile, oy + 94f, paint)
            paint.color = Color.rgb(86, 92, 104)
            canvas.drawRect(ox + 18f, oy + 16f, ox + 30f, oy + tile, paint)
            canvas.drawRect(ox + 78f, oy + 16f, ox + 90f, oy + tile, paint)
            paint.color = Color.rgb(235, 68, 68)
            canvas.drawRect(ox, oy, ox + tile * 0.5f, oy + 14f, paint)
            paint.color = Color.rgb(245, 248, 252)
            canvas.drawRect(ox + tile * 0.5f, oy, ox + tile, oy + 14f, paint)
        }

        // (2,0) Terrain Ground Grain
        tileRect(2, 0) { ox, oy ->
            paint.color = Color.rgb(215, 215, 215)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            for (i in 0 until 260) {
                val gx = ox + rng.nextFloat() * tile
                val gy = oy + rng.nextFloat() * tile
                val shade = 175 + rng.nextInt(70)
                paint.color = Color.rgb(shade, shade, shade)
                canvas.drawRect(gx, gy, gx + 4f, gy + 4f, paint)
            }
        }

        // (3,0) Checkered Start/Finish Strip
        tileRect(3, 0) { ox, oy ->
            val cell = tile / 8f
            for (r in 0 until 8) {
                for (c in 0 until 8) {
                    paint.color = if ((r + c) % 2 == 0) Color.WHITE else Color.rgb(18, 20, 24)
                    canvas.drawRect(ox + c * cell, oy + r * cell, ox + (c + 1) * cell, oy + (r + 1) * cell, paint)
                }
            }
        }

        // (0,1) Skyscraper Illuminated Windows
        tileRect(0, 1) { ox, oy ->
            paint.color = Color.rgb(20, 26, 40)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            for (wy in 0 until 8) {
                for (wx in 0 until 6) {
                    val lit = rng.nextFloat() > 0.34f
                    paint.color = if (lit) {
                        if (rng.nextFloat() > 0.25f) Color.rgb(208, 234, 255) else Color.rgb(255, 224, 150)
                    } else {
                        Color.rgb(34, 42, 62)
                    }
                    canvas.drawRect(ox + 6f + wx * 20f, oy + 6f + wy * 15f, ox + 19f + wx * 20f, oy + 15f + wy * 15f, paint)
                }
            }
        }

        // (1,1) Tokyo / Cyber Neon Signage & Corner Chevron Panel
        tileRect(1, 1) { ox, oy ->
            paint.color = Color.rgb(14, 10, 30)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(255, 45, 130)
            canvas.drawRect(ox + 10f, oy + 10f, ox + tile - 10f, oy + 36f, paint)
            paint.color = Color.rgb(0, 235, 255)
            canvas.drawRect(ox + 14f, oy + 48f, ox + tile - 14f, oy + 72f, paint)
            paint.color = Color.rgb(255, 220, 40)
            canvas.drawRect(ox + 10f, oy + 84f, ox + tile - 10f, oy + 114f, paint)
        }

        // (2,1) Grandstand Tiered Stadium Seating
        tileRect(2, 1) { ox, oy ->
            paint.color = Color.rgb(55, 60, 72)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            for (row in 0 until 8) {
                paint.color = if (row % 2 == 0) Color.rgb(210, 40, 50) else Color.rgb(225, 230, 240)
                canvas.drawRect(ox + 4f, oy + 6f + row * 15f, ox + tile - 4f, oy + 14f + row * 15f, paint)
            }
        }

        // (3,1) Tunnel Rib Concrete Wall + Emergency Stripe
        tileRect(3, 1) { ox, oy ->
            paint.color = Color.rgb(142, 148, 164)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(88, 94, 110)
            canvas.drawRect(ox, oy, ox + 16f, oy + tile, paint)
            canvas.drawRect(ox + tile - 16f, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(245, 166, 35)
            canvas.drawRect(ox, oy + 96f, ox + tile, oy + 110f, paint)
        }

        // (0,2) Foliage Canopy
        tileRect(0, 2) { ox, oy ->
            paint.color = Color.rgb(185, 210, 185)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            for (i in 0 until 140) {
                val fx = ox + rng.nextFloat() * tile
                val fy = oy + rng.nextFloat() * tile
                val g = 140 + rng.nextInt(100)
                paint.color = Color.rgb((g * 0.75f).toInt(), g, (g * 0.72f).toInt())
                canvas.drawCircle(fx, fy, 4f + rng.nextFloat() * 5f, paint)
            }
        }

        // (1,2) Rock / Sandstone Face
        tileRect(1, 2) { ox, oy ->
            paint.color = Color.rgb(205, 195, 182)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            for (row in 0 until 6) {
                paint.color = if (row % 2 == 0) Color.rgb(175, 165, 150) else Color.rgb(220, 210, 196)
                canvas.drawRect(ox, oy + row * 21f, ox + tile, oy + row * 21f + 16f, paint)
            }
        }

        // (2,2) Glacier Ice Crystal
        tileRect(2, 2) { ox, oy ->
            paint.color = Color.rgb(220, 245, 255)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(170, 225, 252)
            canvas.drawLine(ox, oy, ox + tile, oy + tile, paint.apply { strokeWidth = 5f })
            canvas.drawLine(ox + tile, oy, ox, oy + tile, paint)
            paint.strokeWidth = 0f
        }

        // (3,2) Molten Lava Veins
        tileRect(3, 2) { ox, oy ->
            paint.color = Color.rgb(42, 16, 12)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(255, 120, 20)
            paint.strokeWidth = 7f
            canvas.drawLine(ox + 8f, oy, ox + 64f, oy + 64f, paint)
            canvas.drawLine(ox + 64f, oy + 64f, ox + 112f, oy + tile, paint)
            canvas.drawLine(ox + 100f, oy, ox + 42f, oy + 92f, paint)
            paint.strokeWidth = 0f
        }

        // (0,3) Synthwave / Cyber Grid
        tileRect(0, 3) { ox, oy ->
            paint.color = Color.rgb(24, 10, 42)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = composeToAndroidColor(track.horizonFeaturesColor)
            paint.strokeWidth = 4f
            for (g in 0..3) {
                val p = g * 32f + 2f
                canvas.drawLine(ox + p, oy, ox + p, oy + tile, paint)
                canvas.drawLine(ox, oy + p, ox + tile, oy + p, paint)
            }
            paint.strokeWidth = 0f
        }

        // (1,3) Wood Timber
        tileRect(1, 3) { ox, oy ->
            paint.color = Color.rgb(210, 185, 150)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(150, 120, 85)
            for (p in 0..3) {
                canvas.drawRect(ox, oy + p * 32f + 28f, ox + tile, oy + (p + 1) * 32f, paint)
            }
        }

        // (2,3) Brushed Steel / Bridge Gantry
        tileRect(2, 3) { ox, oy ->
            paint.color = Color.rgb(218, 224, 232)
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
            paint.color = Color.rgb(165, 175, 190)
            paint.strokeWidth = 4f
            canvas.drawLine(ox, oy, ox + tile, oy + tile, paint)
            canvas.drawLine(ox + tile, oy, ox, oy + tile, paint)
            paint.strokeWidth = 0f
        }

        // (3,3) Pure White Matte/Paint Tile (tinted by vertex RGB!)
        tileRect(3, 3) { ox, oy ->
            paint.color = Color.WHITE
            canvas.drawRect(ox, oy, ox + tile, oy + tile, paint)
        }

        return bmp
    }

    private fun generateSoftRadialBitmap(): Bitmap {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size * 0.5f
        paint.shader = RadialGradient(
            r, r, r,
            intArrayOf(Color.argb(255, 255, 255, 255), Color.argb(165, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(r, r, r, paint)
        return bmp
    }
}
