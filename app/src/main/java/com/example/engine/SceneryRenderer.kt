package com.example.engine

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.model.SceneryType
import kotlin.math.cos
import kotlin.math.sin

object SceneryRenderer {

    fun drawSceneryObject(
        scope: DrawScope,
        type: SceneryType,
        screenX: Float,
        screenY: Float,
        scale: Float,
        side: Int, // -1 for left side of road, +1 for right side
        time: Float = 0f
    ) {
        val s = scale * 800f
        if (s <= 1.5f) return

        when (type) {
            SceneryType.CITY_SKYSCRAPERS -> drawSkyscraper(scope, screenX, screenY, s)
            SceneryType.NEON_GRID -> drawNeonPylon(scope, screenX, screenY, s)
            SceneryType.DESERT_PYRAMIDS -> drawCactusOrPyramid(scope, screenX, screenY, s, side)
            SceneryType.CYBER_TUNNEL -> drawCyberRing(scope, screenX, screenY, s)
            SceneryType.ALPINE_PINES -> drawPineTree(scope, screenX, screenY, s)
            SceneryType.SUNSET_PALMS -> drawPalmTree(scope, screenX, screenY, s, side)
            SceneryType.VOLCANO_LAVA -> drawMagmaPillar(scope, screenX, screenY, s)
            SceneryType.COASTAL_CLIFFS -> drawLighthouseOrTree(scope, screenX, screenY, s, side)
            SceneryType.ARCTIC_GLACIERS -> drawIceSpire(scope, screenX, screenY, s)
            SceneryType.TOKYO_SIGNS -> drawTokyoSign(scope, screenX, screenY, s, side)
            SceneryType.EMERALD_WINDMILLS -> drawWindmill(scope, screenX, screenY, s, time)
            SceneryType.RETRO_SYNTHWAVE -> drawRetroTriangle(scope, screenX, screenY, s)
            SceneryType.STORMY_RIDGE -> drawPineTree(scope, screenX, screenY, s)
            SceneryType.GOLDEN_DUNES -> drawPalmTree(scope, screenX, screenY, s, side)
            SceneryType.GALAXY_STARS -> drawCosmicBeacon(scope, screenX, screenY, s, time)
        }
    }

    private fun drawSkyscraper(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val w = 70f * (s / 100f)
        val h = 180f * (s / 100f)
        // Building facade
        scope.drawRect(
            color = Color(0xFF1E293B),
            topLeft = Offset(cx - w / 2, cy - h),
            size = Size(w, h)
        )
        // Building roof antenna
        scope.drawLine(
            color = Color(0xFFFF2A55),
            start = Offset(cx, cy - h),
            end = Offset(cx, cy - h - 16f * (s / 100f)),
            strokeWidth = 2f * (s / 100f)
        )
        // Window dots
        if (s > 40f) {
            val winW = 6f * (s / 100f)
            val winH = 8f * (s / 100f)
            val cols = 3
            val rows = 6
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val wx = cx - w * 0.35f + c * (w * 0.35f)
                    val wy = cy - h * 0.85f + r * (h * 0.12f)
                    val lit = (r + c) % 2 == 0
                    scope.drawRect(
                        color = if (lit) Color(0xFFFFD026) else Color(0xFF0F172A),
                        topLeft = Offset(wx, wy),
                        size = Size(winW, winH)
                    )
                }
            }
        }
    }

    private fun drawNeonPylon(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val w = 24f * (s / 100f)
        val h = 140f * (s / 100f)
        scope.drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF00E5FF), Color(0xFFFF007F)),
                startY = cy - h,
                endY = cy
            ),
            topLeft = Offset(cx - w / 2, cy - h),
            size = Size(w, h),
            cornerRadius = CornerRadius(4f * (s / 100f), 4f * (s / 100f))
        )
        scope.drawCircle(
            color = Color(0xFF00E5FF),
            radius = 12f * (s / 100f),
            center = Offset(cx, cy - h)
        )
    }

    private fun drawPalmTree(scope: DrawScope, cx: Float, cy: Float, s: Float, side: Int) {
        val h = 140f * (s / 100f)
        val trunkCurve = side * 22f * (s / 100f)
        val p = Path().apply {
            moveTo(cx, cy)
            quadraticTo(cx + trunkCurve * 0.5f, cy - h * 0.5f, cx + trunkCurve, cy - h)
        }
        scope.drawPath(
            p,
            color = Color(0xFF5D4037),
            style = Stroke(width = 8f * (s / 100f))
        )
        // Fronds
        val frondColor = Color(0xFF2E7D32)
        val crownX = cx + trunkCurve
        val crownY = cy - h
        val frondLen = 42f * (s / 100f)
        scope.drawCircle(
            color = frondColor,
            radius = frondLen * 0.65f,
            center = Offset(crownX, crownY)
        )
    }

    private fun drawPineTree(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val w = 55f * (s / 100f)
        val h = 130f * (s / 100f)
        // Trunk
        scope.drawRect(
            color = Color(0xFF4E342E),
            topLeft = Offset(cx - 5f * (s / 100f), cy - h * 0.2f),
            size = Size(10f * (s / 100f), h * 0.2f)
        )
        // Foliage layers (triangles)
        val layers = 3
        val foliageColor = Color(0xFF1B5E20)
        for (i in 0 until layers) {
            val layerBaseY = cy - h * (0.15f + i * 0.25f)
            val layerPeakY = cy - h * (0.50f + i * 0.25f)
            val layerW = w * (1.0f - i * 0.22f)
            val p = Path().apply {
                moveTo(cx - layerW / 2, layerBaseY)
                lineTo(cx + layerW / 2, layerBaseY)
                lineTo(cx, layerPeakY)
                close()
            }
            scope.drawPath(p, color = foliageColor)
            // Snow dusting on top edge
            scope.drawLine(
                color = Color(0xDDFFFFFF),
                start = Offset(cx - layerW / 2, layerBaseY),
                end = Offset(cx, layerPeakY),
                strokeWidth = 2.5f * (s / 100f)
            )
        }
    }

    private fun drawCactusOrPyramid(scope: DrawScope, cx: Float, cy: Float, s: Float, side: Int) {
        val h = 100f * (s / 100f)
        val w = 35f * (s / 100f)
        // Cactus main trunk
        scope.drawRoundRect(
            color = Color(0xFF2E7D32),
            topLeft = Offset(cx - w * 0.2f, cy - h),
            size = Size(w * 0.4f, h),
            cornerRadius = CornerRadius(4f * (s / 100f), 4f * (s / 100f))
        )
        // Branch
        val armSide = if (side < 0) 1f else -1f
        val branchY = cy - h * 0.55f
        scope.drawRoundRect(
            color = Color(0xFF2E7D32),
            topLeft = Offset(cx + (if (armSide > 0) 0f else -w * 0.8f), branchY),
            size = Size(w * 0.8f, 10f * (s / 100f)),
            cornerRadius = CornerRadius(2f * (s / 100f), 2f * (s / 100f))
        )
        scope.drawRoundRect(
            color = Color(0xFF2E7D32),
            topLeft = Offset(cx + armSide * w * 0.7f - w * 0.15f, branchY - 26f * (s / 100f)),
            size = Size(w * 0.3f, 30f * (s / 100f)),
            cornerRadius = CornerRadius(3f * (s / 100f), 3f * (s / 100f))
        )
    }

    private fun drawCyberRing(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val r = 50f * (s / 100f)
        scope.drawCircle(
            color = Color(0xFF00E5FF),
            radius = r,
            center = Offset(cx, cy - r),
            style = Stroke(width = 4f * (s / 100f))
        )
    }

    private fun drawIceSpire(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val w = 45f * (s / 100f)
        val h = 120f * (s / 100f)
        val p = Path().apply {
            moveTo(cx - w / 2, cy)
            lineTo(cx + w / 2, cy)
            lineTo(cx, cy - h)
            close()
        }
        scope.drawPath(
            p,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFE0F2FE), Color(0xFF0284C7)),
                startY = cy - h,
                endY = cy
            )
        )
    }

    private fun drawMagmaPillar(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val w = 40f * (s / 100f)
        val h = 110f * (s / 100f)
        scope.drawRect(
            color = Color(0xFF1C1917),
            topLeft = Offset(cx - w / 2, cy - h),
            size = Size(w, h)
        )
        scope.drawLine(
            color = Color(0xFFFF5722),
            start = Offset(cx, cy - h),
            end = Offset(cx, cy),
            strokeWidth = 3f * (s / 100f)
        )
    }

    private fun drawTokyoSign(scope: DrawScope, cx: Float, cy: Float, s: Float, side: Int) {
        val w = 30f * (s / 100f)
        val h = 110f * (s / 100f)
        // Sign board
        scope.drawRoundRect(
            color = Color(0xFF1E1B4B),
            topLeft = Offset(cx - w / 2, cy - h),
            size = Size(w, h * 0.7f),
            cornerRadius = CornerRadius(4f * (s / 100f), 4f * (s / 100f))
        )
        // Neon border
        scope.drawRoundRect(
            color = if (side < 0) Color(0xFFFF007F) else Color(0xFF00E5FF),
            topLeft = Offset(cx - w / 2, cy - h),
            size = Size(w, h * 0.7f),
            cornerRadius = CornerRadius(4f * (s / 100f), 4f * (s / 100f)),
            style = Stroke(width = 2.5f * (s / 100f))
        )
        // Pole
        scope.drawLine(
            color = Color(0xFF475569),
            start = Offset(cx, cy - h * 0.3f),
            end = Offset(cx, cy),
            strokeWidth = 4f * (s / 100f)
        )
    }

    private fun drawWindmill(scope: DrawScope, cx: Float, cy: Float, s: Float, time: Float) {
        val h = 120f * (s / 100f)
        val w = 35f * (s / 100f)
        // Tower
        val tower = Path().apply {
            moveTo(cx - w / 2, cy)
            lineTo(cx + w / 2, cy)
            lineTo(cx + w * 0.25f, cy - h)
            lineTo(cx - w * 0.25f, cy - h)
            close()
        }
        scope.drawPath(tower, color = Color(0xFFE2E8F0))
        // Rotor center
        val rotorCenter = Offset(cx, cy - h)
        val rotorR = 40f * (s / 100f)
        val angle = time * 2.5f
        for (i in 0 until 4) {
            val bladeAngle = angle + (i * Math.PI / 2).toFloat()
            val bx = rotorCenter.x + cos(bladeAngle) * rotorR
            val by = rotorCenter.y + sin(bladeAngle) * rotorR
            scope.drawLine(
                color = Color(0xFF94A3B8),
                start = rotorCenter,
                end = Offset(bx, by),
                strokeWidth = 3f * (s / 100f)
            )
        }
        scope.drawCircle(color = Color(0xFF475569), radius = 4f * (s / 100f), center = rotorCenter)
    }

    private fun drawRetroTriangle(scope: DrawScope, cx: Float, cy: Float, s: Float) {
        val r = 40f * (s / 100f)
        val p = Path().apply {
            moveTo(cx - r, cy)
            lineTo(cx + r, cy)
            lineTo(cx, cy - r * 1.6f)
            close()
        }
        scope.drawPath(
            p,
            color = Color(0xFFFF007F),
            style = Stroke(width = 3f * (s / 100f))
        )
    }

    private fun drawLighthouseOrTree(scope: DrawScope, cx: Float, cy: Float, s: Float, side: Int) {
        val w = 26f * (s / 100f)
        val h = 130f * (s / 100f)
        // Lighthouse Tower
        val tower = Path().apply {
            moveTo(cx - w / 2, cy)
            lineTo(cx + w / 2, cy)
            lineTo(cx + w * 0.3f, cy - h)
            lineTo(cx - w * 0.3f, cy - h)
            close()
        }
        scope.drawPath(tower, color = Color(0xFFF8FAFC))
        // Red stripe bands
        scope.drawRect(
            color = Color(0xFFEF4444),
            topLeft = Offset(cx - w * 0.38f, cy - h * 0.65f),
            size = Size(w * 0.76f, h * 0.22f)
        )
        // Lantern room
        scope.drawCircle(
            color = Color(0xFFFDE047),
            radius = 9f * (s / 100f),
            center = Offset(cx, cy - h - 5f * (s / 100f))
        )
    }

    private fun drawCosmicBeacon(scope: DrawScope, cx: Float, cy: Float, s: Float, time: Float) {
        val h = 120f * (s / 100f)
        scope.drawLine(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFC084FC), Color.Transparent),
                startY = cy - h * 1.5f,
                endY = cy
            ),
            start = Offset(cx, cy),
            end = Offset(cx, cy - h * 1.5f),
            strokeWidth = 4f * (s / 100f)
        )
        val orbY = cy - h + sin(time * 3f) * 8f * (s / 100f)
        scope.drawCircle(
            color = Color(0xFF38BDF8),
            radius = 12f * (s / 100f),
            center = Offset(cx, orbY)
        )
    }
}
