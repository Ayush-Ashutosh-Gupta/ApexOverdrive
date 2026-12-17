package com.example.ui.tracks

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.engine.gl.TrackGeometryMetrics
import com.example.engine.gl.TrackSpline3D
import com.example.model.SceneryType
import com.example.model.Track
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class TrackBannerPreviewData(
    val spline: TrackSpline3D,
    val metrics: TrackGeometryMetrics,
    val isoX: FloatArray,
    val isoY: FloatArray,
    val elevNorm: FloatArray,
    val isBridge: BooleanArray,
    val isTunnel: BooleanArray,
    val lengthKm: Float,
    val elevationGainM: Int,
    val elevationRangeM: Int,
    val corners: Int
)

object TrackSplinePreviewCache {
    private val cache = HashMap<String, TrackBannerPreviewData>()

    fun getOrBuild(track: Track): TrackBannerPreviewData {
        cache[track.id]?.let { return it }

        val spline = TrackSpline3D(track, sampleCount = 180)
        val metrics = spline.computeMetrics()
        val n = spline.sampleCount
        val rawX = FloatArray(n)
        val rawY = FloatArray(n)
        val elevNorm = FloatArray(n)

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        val minElev = spline.minY
        val elevSpan = (spline.maxY - spline.minY).coerceAtLeast(1f)

        // Slight isometric tilt (rotate yaw 28 deg, tilt vertical Y by 0.62)
        val cosA = cos(0.48f)
        val sinA = sin(0.48f)

        for (i in 0 until n) {
            val rx = spline.posX[i]
            val ry = spline.posY[i]
            val rz = spline.posZ[i]
            val px = rx * cosA - rz * sinA
            val pz = rx * sinA + rz * cosA
            val py = pz * 0.60f - ry * 1.15f
            rawX[i] = px
            rawY[i] = py
            elevNorm[i] = ((ry - minElev) / elevSpan).coerceIn(0f, 1f)
            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (py < minY) minY = py
            if (py > maxY) maxY = py
        }

        val spanX = (maxX - minX).coerceAtLeast(1f)
        val spanY = (maxY - minY).coerceAtLeast(1f)
        for (i in 0 until n) {
            rawX[i] = (rawX[i] - minX) / spanX
            rawY[i] = (rawY[i] - minY) / spanY
        }

        val built = TrackBannerPreviewData(
            spline = spline,
            metrics = metrics,
            isoX = rawX,
            isoY = rawY,
            elevNorm = elevNorm,
            isBridge = spline.isBridge.copyOf(),
            isTunnel = spline.isTunnel.copyOf(),
            lengthKm = spline.totalLengthMeters / 1000f,
            elevationGainM = spline.elevationGainMeters.toInt(),
            elevationRangeM = metrics.elevationRangeMeters.toInt(),
            corners = metrics.cornerCount
        )
        cache[track.id] = built
        return built
    }
}

/**
 * Renders bespoke procedural environment art + the track's true isometric 3D circuit layout
 * so every single one of the 15 tracks has an unmistakable visual identity.
 */
@Composable
fun TrackCircuitBanner(
    track: Track,
    previewData: TrackBannerPreviewData,
    modifier: Modifier = Modifier
) {
    val roadPath = remember { Path() }
    val shadowPath = remember { Path() }
    val silhouettePath = remember { Path() }

    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                listOf(track.skyColorTop, track.skyColorBottom, track.groundColor1)
            )
        )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w < 8f || h < 8f) return@Canvas

            val horizonY = h * 0.44f

            // 1. Atmospheric Sky & Celestial Accent (Sun / Moon / Aurora / Retro Sun / Stars)
            when (track.scenery) {
                SceneryType.RETRO_SYNTHWAVE, SceneryType.NEON_GRID -> {
                    val sunR = h * 0.28f
                    drawCircle(
                        brush = Brush.verticalGradient(
                            listOf(Color(0xFFFFE600), Color(0xFFFF007F))
                        ),
                        radius = sunR,
                        center = Offset(w * 0.72f, horizonY - sunR * 0.25f)
                    )
                    // Horizon synth grid lines
                    for (g in 1..4) {
                        val gy = horizonY + (h - horizonY) * (g / 4f)
                        drawLine(
                            color = track.horizonFeaturesColor.copy(alpha = 0.25f),
                            start = Offset(0f, gy),
                            end = Offset(w, gy),
                            strokeWidth = 1.dp.toPx()
                        )
                    }
                }
                SceneryType.ARCTIC_GLACIERS -> {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color(0xFF10B981).copy(alpha = 0.32f),
                                Color(0xFF38BDF8).copy(alpha = 0.25f),
                                Color.Transparent
                            )
                        ),
                        topLeft = Offset(0f, h * 0.08f),
                        size = Size(w, h * 0.28f)
                    )
                }
                SceneryType.GALAXY_STARS -> {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFFC084FC).copy(alpha = 0.55f), Color.Transparent)
                        ),
                        radius = h * 0.48f,
                        center = Offset(w * 0.75f, h * 0.28f)
                    )
                    for (st in 0 until 24) {
                        val sx = ((st * 97 + 31) % 100) / 100f * w
                        val sy = ((st * 53 + 17) % 100) / 100f * horizonY
                        drawCircle(Color.White.copy(alpha = 0.65f), radius = 1.2.dp.toPx(), center = Offset(sx, sy))
                    }
                }
                else -> {
                    // Glowing sun / moon orb
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(track.sunColor.copy(alpha = 0.75f), track.sunColor.copy(alpha = 0f))
                        ),
                        radius = h * 0.34f,
                        center = Offset(w * 0.78f, h * 0.26f)
                    )
                }
            }

            // 2. Scenery-Specific Horizon Silhouettes
            drawScenerySilhouette(track, silhouettePath, w, h, horizonY)

            // 3. Isometric 3D Circuit Layout Ribbon (right-biased so text badges on left read cleanly)
            val padX = w * 0.14f
            val padTop = h * 0.20f
            val padBot = h * 0.16f
            val boxW = (w - padX * 2f).coerceAtLeast(1f)
            val boxH = (h - padTop - padBot).coerceAtLeast(1f)

            val nx = previewData.isoX
            val ny = previewData.isoY

            shadowPath.reset()
            roadPath.reset()
            val elevDropPx = 6.dp.toPx()

            for (i in nx.indices) {
                val px = padX + nx[i] * boxW
                val py = padTop + ny[i] * boxH
                if (i == 0) {
                    roadPath.moveTo(px, py)
                    shadowPath.moveTo(px, py + elevDropPx)
                } else {
                    roadPath.lineTo(px, py)
                    shadowPath.lineTo(px, py + elevDropPx)
                }
            }
            roadPath.close()
            shadowPath.close()

            // Ground projection drop shadow under elevated circuit
            drawPath(
                path = shadowPath,
                color = Color.Black.copy(alpha = 0.55f),
                style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Outer kerb / glow casing
            drawPath(
                path = roadPath,
                color = track.curbColor1.copy(alpha = 0.88f),
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Inner dark racing tarmac
            drawPath(
                path = roadPath,
                color = Color(0xFF1A1E28),
                style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Center racing line accent
            drawPath(
                path = roadPath,
                color = track.laneLineColor.copy(alpha = 0.85f),
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // Highlight Tunnel & Bridge sectors in electric cyan / amber dots along circuit
            for (i in nx.indices step 3) {
                if (previewData.isTunnel[i]) {
                    drawCircle(
                        color = Color(0xFFA855F7),
                        radius = 2.6.dp.toPx(),
                        center = Offset(padX + nx[i] * boxW, padTop + ny[i] * boxH)
                    )
                } else if (previewData.isBridge[i]) {
                    drawCircle(
                        color = Color(0xFF38BDF8),
                        radius = 2.4.dp.toPx(),
                        center = Offset(padX + nx[i] * boxW, padTop + ny[i] * boxH)
                    )
                }
            }

            // Start/Finish Checkered Marker Node + Directional Forward Arrowhead
            val sx = padX + nx[0] * boxW
            val sy = padTop + ny[0] * boxH
            val nNext = 5.coerceAtMost(nx.lastIndex)
            val tx = padX + nx[nNext] * boxW - sx
            val ty = padTop + ny[nNext] * boxH - sy
            val tLen = sqrt(tx * tx + ty * ty).coerceAtLeast(1f)
            val ux = tx / tLen
            val uy = ty / tLen
            val pxn = -uy
            val pyn = ux
            val arrowTip = Offset(sx + ux * 11.dp.toPx(), sy + uy * 11.dp.toPx())
            val arrowL = Offset(sx + ux * 4.dp.toPx() + pxn * 4.dp.toPx(), sy + uy * 4.dp.toPx() + pyn * 4.dp.toPx())
            val arrowR = Offset(sx + ux * 4.dp.toPx() - pxn * 4.dp.toPx(), sy + uy * 4.dp.toPx() - pyn * 4.dp.toPx())
            drawLine(Color.White, arrowL, arrowTip, strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color.White, arrowR, arrowTip, strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)

            drawCircle(color = Color.White, radius = 5.2.dp.toPx(), center = Offset(sx, sy))
            drawCircle(color = Color(0xFF22C55E), radius = 3.2.dp.toPx(), center = Offset(sx, sy))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawScenerySilhouette(
    track: Track,
    path: Path,
    w: Float,
    h: Float,
    horizonY: Float
) {
    val featColor = track.horizonFeaturesColor.copy(alpha = 0.42f)
    when (track.scenery) {
        SceneryType.CITY_SKYSCRAPERS, SceneryType.TOKYO_SIGNS -> {
            val cols = 12
            val bw = w / cols
            for (c in 0 until cols) {
                val bh = h * (0.14f + ((c * 37 + track.id.hashCode()) and 7) * 0.032f)
                drawRect(
                    color = if (track.scenery == SceneryType.TOKYO_SIGNS && c % 3 == 0) {
                        track.curbColor1.copy(alpha = 0.35f)
                    } else {
                        featColor
                    },
                    topLeft = Offset(c * bw + 2f, horizonY - bh),
                    size = Size(bw - 4f, bh + 6f)
                )
            }
        }
        SceneryType.DESERT_PYRAMIDS -> {
            path.reset()
            path.moveTo(w * 0.05f, horizonY + 4f)
            path.lineTo(w * 0.22f, horizonY - h * 0.28f)
            path.lineTo(w * 0.39f, horizonY + 4f)
            path.moveTo(w * 0.48f, horizonY + 4f)
            path.lineTo(w * 0.62f, horizonY - h * 0.22f)
            path.lineTo(w * 0.76f, horizonY + 4f)
            path.close()
            drawPath(path, featColor)
        }
        SceneryType.ALPINE_PINES, SceneryType.STORMY_RIDGE, SceneryType.VOLCANO_LAVA, SceneryType.ARCTIC_GLACIERS -> {
            path.reset()
            path.moveTo(0f, horizonY + 4f)
            path.lineTo(w * 0.16f, horizonY - h * 0.24f)
            path.lineTo(w * 0.32f, horizonY - h * 0.08f)
            path.lineTo(w * 0.50f, horizonY - h * 0.30f)
            path.lineTo(w * 0.68f, horizonY - h * 0.10f)
            path.lineTo(w * 0.86f, horizonY - h * 0.26f)
            path.lineTo(w, horizonY + 4f)
            path.close()
            drawPath(path, featColor)
        }
        SceneryType.COASTAL_CLIFFS -> {
            // Turquoise sea strip + headland cliff
            drawRect(
                color = Color(0xFF0284C7).copy(alpha = 0.45f),
                topLeft = Offset(0f, horizonY - 4f),
                size = Size(w * 0.65f, h - horizonY + 4f)
            )
            path.reset()
            path.moveTo(w * 0.62f, horizonY + 6f)
            path.lineTo(w * 0.78f, horizonY - h * 0.24f)
            path.lineTo(w, horizonY - h * 0.18f)
            path.lineTo(w, horizonY + 6f)
            path.close()
            drawPath(path, featColor)
        }
        else -> {
            // Rolling hills horizon
            path.reset()
            path.moveTo(0f, horizonY + 4f)
            path.lineTo(w * 0.25f, horizonY - h * 0.12f)
            path.lineTo(w * 0.55f, horizonY - h * 0.04f)
            path.lineTo(w * 0.80f, horizonY - h * 0.15f)
            path.lineTo(w, horizonY + 4f)
            path.close()
            drawPath(path, featColor)
        }
    }
}
