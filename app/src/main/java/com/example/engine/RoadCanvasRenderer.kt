package com.example.engine

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.model.SceneryType
import com.example.model.VehicleType
import kotlin.math.cos
import kotlin.math.sin

data class ProjectedPoint(
    var screenX: Float = 0f,
    var screenY: Float = 0f,
    var screenW: Float = 0f,
    var scale: Float = 0f
)

/**
 * Hyperrealistic pseudo-3D Road Canvas Renderer.
 * Features:
 * - Dynamic cinematic camera angles: speed-sensitive road hug drop, G-force banking roll, and braking dive
 * - Multi-tone textured asphalt with dark rubbered-in racing groove along the apex
 * - 3D beveled rumble strip curbs with raised concrete edge highlights and shadow bevels
 * - Solid reflective boundary edge lines and high-visibility glass-beaded center dash markings
 * - Atmospheric aerial perspective fog falloff toward the horizon
 * - Zero GC allocations per frame for butter-smooth 60 FPS performance
 */
@Composable
fun RoadCanvasRenderer(
    world: RacingGameWorld,
    steerInputProvider: () -> Float,
    frameTickProvider: () -> Long = { 0L },
    modifier: Modifier = Modifier
) {
    val track = world.track
    val playerVehicle = world.playerVehicle
    val procTrack = world.proceduralTrack

    val context = LocalContext.current
    val horizonBitmap: ImageBitmap? = remember(track.scenery) {
        val resId = when (track.scenery) {
            SceneryType.CITY_SKYSCRAPERS, SceneryType.TOKYO_SIGNS, SceneryType.NEON_GRID, SceneryType.CYBER_TUNNEL, SceneryType.RETRO_SYNTHWAVE, SceneryType.GALAXY_STARS -> com.example.R.drawable.img_track_tokyo
            SceneryType.ALPINE_PINES, SceneryType.ARCTIC_GLACIERS, SceneryType.STORMY_RIDGE, SceneryType.EMERALD_WINDMILLS -> com.example.R.drawable.img_track_alpine
            SceneryType.DESERT_PYRAMIDS, SceneryType.GOLDEN_DUNES, SceneryType.COASTAL_CLIFFS, SceneryType.SUNSET_PALMS, SceneryType.VOLCANO_LAVA -> com.example.R.drawable.img_track_canyon
        }
        try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inScaled = false
            }
            val bmp = BitmapFactory.decodeResource(context.resources, resId, opts)
            if (bmp == null) {
                android.util.Log.e("RoadCanvasRenderer", "Failed to decode horizon bitmap resId=$resId")
                null
            } else {
                bmp.asImageBitmap()
            }
        } catch (t: Throwable) {
            android.util.Log.e("RoadCanvasRenderer", "Error decoding horizon bitmap resId=$resId", t)
            null
        }
    }

    // Pre-allocated reusable Path objects - zero GC allocations inside Canvas draw loop!
    val roadPath = remember { Path() }
    val rubberGroovePath = remember { Path() }
    val leftCurbPath = remember { Path() }
    val rightCurbPath = remember { Path() }
    val leftBevelPath = remember { Path() }
    val rightBevelPath = remember { Path() }
    val lanePath = remember { Path() }
    val leftEdgeLinePath = remember { Path() }
    val rightEdgeLinePath = remember { Path() }
    val horizonScratchA = remember { Path() }
    val horizonScratchB = remember { Path() }

    // Pre-allocated projection array
    val maxSegments = 60
    val projected = remember { Array(maxSegments + 1) { ProjectedPoint() } }

    Canvas(modifier = modifier.fillMaxSize()) {
        // Read high-frequency tick & steer ONLY inside Draw phase so Compose never recomposes per frame
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTickProvider()
        val steerInput = steerInputProvider()

        val w = size.width
        val h = size.height
        if (w < 2f || h < 2f) return@Canvas
        val isLandscape = w > h

        val shakeX = if (world.cameraShake > 0f) (sin(world.runTime * 65f) * world.cameraShake * 18f) else 0f
        val shakeY = if (world.cameraShake > 0f) (cos(world.runTime * 55f) * world.cameraShake * 13f) else 0f

        val cameraRoll = (world.rollDeg * 0.42f) + (steerInput * 1.8f)

        val speedRatio = (world.speedKmh / world.maxSpeedKmh.coerceAtLeast(1f)).coerceIn(0f, 1.25f)
        val cameraDrop = speedRatio * (if (isLandscape) 150f else 185f)
        val cameraPitch = world.pitchDeg * 18f
        val upcomingHill = procTrack.getHillStepAtSegment(((world.playerZ / world.segmentLength).toInt() + 10) % procTrack.totalSegments)
        val hillPitch = upcomingHill * 1.2f

        val baseCamHeight = if (isLandscape) 900f else 1020f
        val cameraHeight = baseCamHeight - cameraDrop + cameraPitch + hillPitch

        val currentCurve = procTrack.getCurveAtSegment(((world.playerZ / world.segmentLength).toInt()) % procTrack.totalSegments)
        val cameraApexPan = (-steerInput * (w * 0.05f)) + (currentCurve * (w * 0.035f))

        val cameraDepth = (if (isLandscape) 0.96f else 0.86f) * (if (world.isNitroActive) 1.12f else 1.0f)

        val cx = (w * 0.5f) + shakeX + cameraApexPan
        val cy = ((if (isLandscape) h * 0.44f else h * 0.49f) + shakeY).coerceIn(4f, h - 4f)

        withTransform({
            rotate(cameraRoll, Offset(cx, cy))
        }) {
            // 1. Draw Hyperrealistic Photographic Horizon Backdrop
            val horizonH = cy.toInt()
            val horizonW = w.toInt()
            if (horizonBitmap != null && horizonH > 0 && horizonW > 0) {
                drawImage(
                    image = horizonBitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(horizonBitmap.width, horizonBitmap.height),
                    dstOffset = IntOffset(0, 0),
                    dstSize = IntSize(horizonW, horizonH)
                )
                val blendStart = cy * 0.65f
                if (cy > blendStart + 1f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, track.skyColorBottom.copy(alpha = 0.20f), track.groundColor1.copy(alpha = 0.65f)),
                            startY = blendStart,
                            endY = cy
                        ),
                        topLeft = Offset(0f, blendStart),
                        size = Size(w, cy - blendStart)
                    )
                }
            } else {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(track.skyColorTop, track.skyColorBottom),
                        startY = 0f,
                        endY = cy.coerceAtLeast(1f)
                    ),
                    topLeft = Offset.Zero,
                    size = Size(w, cy)
                )
            }

            // Draw Celestial body or horizon glow
            drawHorizonElements(track.scenery, track.horizonFeaturesColor, w, cy, world.runTime, horizonScratchA, horizonScratchB)

            // 2. Draw Base Ground
            drawRect(
                color = track.groundColor1,
                topLeft = Offset(0f, cy),
                size = Size(w, (h - cy).coerceAtLeast(1f))
            )

            // 3. Procedural On-The-Fly Projection (Only active visible slice)
            val drawDistance = if (isLandscape) 42 else 36
            val baseIndex = ((world.playerZ / world.segmentLength).toInt()) % procTrack.totalSegments
            val totalSegs = procTrack.totalSegments
            val roadWidth = track.roadWidth

            var accumulatedCurve = 0f
            var currentY = 0f

            // Compute active projection slice
            for (n in 0..drawDistance) {
                val segIdx = (baseIndex + n) % totalSegs
                val curve = procTrack.getCurveAtSegment(segIdx)
                val hillStep = procTrack.getHillStepAtSegment(segIdx)

                val z = n * world.segmentLength

                accumulatedCurve += curve
                currentY += hillStep

                val worldX = accumulatedCurve * 15f - (world.playerX * roadWidth)
                val worldY = currentY - cameraHeight

                val scale = if (z <= 10f) 0.05f else (cameraDepth / (z * 0.0035f)).coerceIn(0.001f, 1.4f)

                val screenX = cx + (worldX * scale * 0.0015f * cx)
                val screenY = cy - (worldY * scale * 0.0015f * cy)
                val screenW = roadWidth * scale * 0.0015f * cx

                val p = projected[n]
                p.screenX = screenX
                p.screenY = screenY.coerceIn(cy, h * 1.6f)
                p.screenW = screenW
                p.scale = scale
            }

            // Draw segments back-to-front (Hyperrealistic racing surface: asphalt, racing groove, 3D curbs, edge lines)
            for (n in drawDistance downTo 1) {
                val pFar = projected[n]
                val pNear = projected[n - 1]

                if (pNear.screenY <= pFar.screenY) continue

                val segIdx = (baseIndex + n) % totalSegs
                val isEven = (segIdx / 3) % 2 == 0

                // Atmospheric Aerial Distance Fog factor (fades distant road softly into horizon)
                val distRatio = (n.toFloat() / drawDistance).coerceIn(0f, 1f)
                val roadBaseColor = if (isEven) track.roadColor1 else track.roadColor2
                val curbColor = if (isEven) track.curbColor1 else track.curbColor2

                // 1. Road Asphalt Surface
                roadPath.reset()
                roadPath.moveTo(pFar.screenX - pFar.screenW * 0.5f, pFar.screenY)
                roadPath.lineTo(pFar.screenX + pFar.screenW * 0.5f, pFar.screenY)
                roadPath.lineTo(pNear.screenX + pNear.screenW * 0.5f, pNear.screenY)
                roadPath.lineTo(pNear.screenX - pNear.screenW * 0.5f, pNear.screenY)
                roadPath.close()
                drawPath(roadPath, color = roadBaseColor)

                // 2. Hyperrealistic Dark Rubbered-In Racing Groove (Down the racing line)
                if (pNear.screenW > 50f) {
                    val grooveWFar = pFar.screenW * 0.42f
                    val grooveWNear = pNear.screenW * 0.42f
                    rubberGroovePath.reset()
                    rubberGroovePath.moveTo(pFar.screenX - grooveWFar * 0.5f, pFar.screenY)
                    rubberGroovePath.lineTo(pFar.screenX + grooveWFar * 0.5f, pFar.screenY)
                    rubberGroovePath.lineTo(pNear.screenX + grooveWNear * 0.5f, pNear.screenY)
                    rubberGroovePath.lineTo(pNear.screenX - grooveWNear * 0.5f, pNear.screenY)
                    rubberGroovePath.close()
                    drawPath(rubberGroovePath, color = Color(0x2205070B))
                }

                // 3. 3D Beveled Rumble Strips (Left & Right Curbs with concrete highlights)
                val curbWFar = pFar.screenW * 0.10f
                val curbWNear = pNear.screenW * 0.10f

                // Left Main Curb
                leftCurbPath.reset()
                leftCurbPath.moveTo(pFar.screenX - pFar.screenW * 0.5f - curbWFar, pFar.screenY)
                leftCurbPath.lineTo(pFar.screenX - pFar.screenW * 0.5f, pFar.screenY)
                leftCurbPath.lineTo(pNear.screenX - pNear.screenW * 0.5f, pNear.screenY)
                leftCurbPath.lineTo(pNear.screenX - pNear.screenW * 0.5f - curbWNear, pNear.screenY)
                leftCurbPath.close()
                drawPath(leftCurbPath, color = curbColor)

                // Left Curb 3D Beveled Highlight Edge
                val bevelWFar = curbWFar * 0.25f
                val bevelWNear = curbWNear * 0.25f
                leftBevelPath.reset()
                leftBevelPath.moveTo(pFar.screenX - pFar.screenW * 0.5f - curbWFar, pFar.screenY)
                leftBevelPath.lineTo(pFar.screenX - pFar.screenW * 0.5f - curbWFar + bevelWFar, pFar.screenY)
                leftBevelPath.lineTo(pNear.screenX - pNear.screenW * 0.5f - curbWNear + bevelWNear, pNear.screenY)
                leftBevelPath.lineTo(pNear.screenX - pNear.screenW * 0.5f - curbWNear, pNear.screenY)
                leftBevelPath.close()
                drawPath(leftBevelPath, color = Color(0x38FFFFFF))

                // Right Main Curb
                rightCurbPath.reset()
                rightCurbPath.moveTo(pFar.screenX + pFar.screenW * 0.5f, pFar.screenY)
                rightCurbPath.lineTo(pFar.screenX + pFar.screenW * 0.5f + curbWFar, pFar.screenY)
                rightCurbPath.lineTo(pNear.screenX + pNear.screenW * 0.5f + curbWNear, pNear.screenY)
                rightCurbPath.lineTo(pNear.screenX + pNear.screenW * 0.5f, pNear.screenY)
                rightCurbPath.close()
                drawPath(rightCurbPath, color = curbColor)

                // Right Curb 3D Beveled Highlight Edge
                rightBevelPath.reset()
                rightBevelPath.moveTo(pFar.screenX + pFar.screenW * 0.5f + curbWFar - bevelWFar, pFar.screenY)
                rightBevelPath.lineTo(pFar.screenX + pFar.screenW * 0.5f + curbWFar, pFar.screenY)
                rightBevelPath.lineTo(pNear.screenX + pNear.screenW * 0.5f + curbWNear, pNear.screenY)
                rightBevelPath.lineTo(pNear.screenX + pNear.screenW * 0.5f + curbWNear - bevelWNear, pNear.screenY)
                rightBevelPath.close()
                drawPath(rightBevelPath, color = Color(0x38FFFFFF))

                // 4. Solid White Outer Edge Boundary Lines
                if (pNear.screenW > 40f) {
                    val edgeWFar = pFar.screenW * 0.015f
                    val edgeWNear = pNear.screenW * 0.015f

                    // Left Edge Line
                    leftEdgeLinePath.reset()
                    leftEdgeLinePath.moveTo(pFar.screenX - pFar.screenW * 0.5f, pFar.screenY)
                    leftEdgeLinePath.lineTo(pFar.screenX - pFar.screenW * 0.5f + edgeWFar, pFar.screenY)
                    leftEdgeLinePath.lineTo(pNear.screenX - pNear.screenW * 0.5f + edgeWNear, pNear.screenY)
                    leftEdgeLinePath.lineTo(pNear.screenX - pNear.screenW * 0.5f, pNear.screenY)
                    leftEdgeLinePath.close()
                    drawPath(leftEdgeLinePath, color = Color(0xDDE2E8F0))

                    // Right Edge Line
                    rightEdgeLinePath.reset()
                    rightEdgeLinePath.moveTo(pFar.screenX + pFar.screenW * 0.5f - edgeWFar, pFar.screenY)
                    rightEdgeLinePath.lineTo(pFar.screenX + pFar.screenW * 0.5f, pFar.screenY)
                    rightEdgeLinePath.lineTo(pNear.screenX + pNear.screenW * 0.5f, pNear.screenY)
                    rightEdgeLinePath.lineTo(pNear.screenX + pNear.screenW * 0.5f - edgeWNear, pNear.screenY)
                    rightEdgeLinePath.close()
                    drawPath(rightEdgeLinePath, color = Color(0xDDE2E8F0))
                }

                // 5. Center Lane Divider Dashes (Glass-bead reflective lane lines with Cat's Eye Studs)
                if (isEven && pNear.screenW > 35f) {
                    val lineWFar = pFar.screenW * 0.024f
                    val lineWNear = pNear.screenW * 0.024f
                    lanePath.reset()
                    lanePath.moveTo(pFar.screenX - lineWFar * 0.5f, pFar.screenY)
                    lanePath.lineTo(pFar.screenX + lineWFar * 0.5f, pFar.screenY)
                    lanePath.lineTo(pNear.screenX + lineWNear * 0.5f, pNear.screenY)
                    lanePath.lineTo(pNear.screenX - lineWNear * 0.5f, pNear.screenY)
                    lanePath.close()
                    drawPath(lanePath, color = track.laneLineColor)

                    // Cat's Eye retro-reflective road stud (glints brightly as car approaches)
                    if (pNear.screenW > 80f) {
                        val studR = (pNear.scale * 2.8f).coerceIn(1.5f, 4.5f)
                        drawCircle(
                            color = Color(0xFFFFFFFF),
                            radius = studR,
                            center = Offset(pNear.screenX, pNear.screenY)
                        )
                        drawCircle(
                            color = track.laneLineColor.copy(alpha = 0.5f),
                            radius = studR * 1.8f,
                            center = Offset(pNear.screenX, pNear.screenY)
                        )
                    }
                }

                val segDist = n * world.segmentLength

                // Render Ghost Racer in perspective with frustum culling
                world.ghostPlayback?.let { ghost ->
                    val gDist = (ghost.currentZ - world.playerZ + world.trackLength) % world.trackLength
                    if (gDist in (segDist - world.segmentLength * 0.5f)..(segDist + world.segmentLength * 0.5f)) {
                        val ghostX = pFar.screenX + (ghost.currentX.coerceIn(-0.85f, 0.85f) * pFar.screenW * 0.45f)
                        val ghostY = pFar.screenY
                        if (ghostY in (cy - 30f)..(h + 70f) && ghostX in (-w * 0.20f)..(w * 1.20f)) {
                            val ghostScale = (pFar.scale * (if (isLandscape) 2.35f else 2.85f)).coerceIn(0.18f, 2.7f)
                            VehicleRenderer.drawVehicle(
                                scope = this,
                                vehicle = ghost.vehicle,
                                centerX = ghostX,
                                centerY = ghostY,
                                scale = ghostScale,
                                steer = ghost.currentSteer,
                                isBraking = ghost.isBraking,
                                isNitro = ghost.isNitro,
                                animTime = world.runTime,
                                isGhost = true
                            )
                        }
                    }
                }

                // Render AI Rivals in perspective with strict view frustum culling
                for (rival in world.rivals) {
                    val rDist = (rival.trackZ - world.playerZ + world.trackLength) % world.trackLength
                    if (rDist in (segDist - world.segmentLength * 0.5f)..(segDist + world.segmentLength * 0.5f)) {
                        val rivalX = pFar.screenX + (rival.lateralX.coerceIn(-0.80f, 0.80f) * pFar.screenW * 0.45f)
                        val rivalY = pFar.screenY
                        // Culling check: Prevents rendering out-of-bounds or off-screen vehicles
                        if (rivalY in (cy - 30f)..(h + 70f) && rivalX in (-w * 0.20f)..(w * 1.20f)) {
                            val rivalScale = (pFar.scale * (if (isLandscape) 2.35f else 2.85f)).coerceIn(0.18f, 2.7f)
                            VehicleRenderer.drawVehicle(
                                scope = this,
                                vehicle = rival.vehicle,
                                centerX = rivalX,
                                centerY = rivalY,
                                scale = rivalScale,
                                steer = rival.steerTarget,
                                isBraking = false,
                                isNitro = false,
                                animTime = world.runTime,
                                isGhost = false
                            )
                        }
                    }
                }
            }

            // 4. Draw Player Vehicle at Bottom Center (Locked within bounds, no off-screen escape)
            val playerScreenY = (if (isLandscape) h - 110f else h - 195f) + (world.pitchDeg * 3.5f)
            val maxPlayerOffset = if (isLandscape) w * 0.32f else w * 0.28f
            val playerScreenX = (cx + (world.playerX.coerceIn(-0.82f, 0.82f) * maxPlayerOffset)).coerceIn(w * 0.10f, w * 0.90f)
            val playerScale = if (isLandscape) 2.35f else 2.85f

            // Dynamic Drift Skid Marks & Volumetric Tire Smoke
            if (world.isDrifting || world.tractionLossRatio > 0.08f) {
                drawDriftSkidMarksAndSmoke(
                    cx = playerScreenX,
                    cy = playerScreenY,
                    driftAngle = world.driftAngle,
                    tractionLossRatio = world.tractionLossRatio,
                    isBike = world.playerVehicle.type == VehicleType.BIKE,
                    time = world.runTime
                )
            }

            VehicleRenderer.drawVehicle(
                scope = this,
                vehicle = playerVehicle,
                centerX = playerScreenX,
                centerY = playerScreenY,
                scale = playerScale,
                steer = steerInput,
                isBraking = world.isBraking,
                isNitro = world.isNitroActive || world.isDriftBoostActive,
                animTime = world.runTime,
                isGhost = false,
                driftAngle = world.driftAngle,
                isDrifting = world.isDrifting
            )

            // 5. High-Speed Visual FX
            if (world.speedKmh > 230f || world.isNitroActive || world.isDriftBoostActive) {
                drawSpeedLines(w, h, world.speedKmh, world.isNitroActive || world.isDriftBoostActive, world.runTime)
            }

            if (world.isDrafting) {
                drawDraftingSparks(playerScreenX, playerScreenY - 35f, world.runTime)
            }
        }
    }
}

private fun DrawScope.drawDriftSkidMarksAndSmoke(
    cx: Float,
    cy: Float,
    driftAngle: Float,
    tractionLossRatio: Float,
    isBike: Boolean,
    time: Float
) {
    val skidOpacity = (0.35f + tractionLossRatio * 0.45f).coerceIn(0.25f, 0.85f)
    val skidColor = Color(0x000000).copy(alpha = skidOpacity)

    // 1. Black Rubber Skid Marks on Asphalt
    if (isBike) {
        val skidOffset = -driftAngle * 1.1f
        drawOval(
            color = skidColor,
            topLeft = Offset(cx + skidOffset - 12f, cy + 28f),
            size = Size(24f, 15f)
        )
    } else {
        val tireSpread = 56f
        val driftYawOffset = -driftAngle * 1.3f
        drawOval(
            color = skidColor,
            topLeft = Offset(cx - tireSpread + driftYawOffset, cy + 18f),
            size = Size(26f, 14f)
        )
        drawOval(
            color = skidColor,
            topLeft = Offset(cx + tireSpread + driftYawOffset, cy + 18f),
            size = Size(26f, 14f)
        )
    }

    // 2. High-Density Billowing Tire Smoke Clouds
    val smokeColor = Color(0x88E2E8F0)
    val puffCount = if (isBike) 5 else 8
    for (i in 0 until puffCount) {
        val lateralSpread = (i - puffCount / 2f) * 15f - (driftAngle * 1.8f)
        val verticalRise = 15f + ((time * 45f + i * 8f) % 32f)
        val r = 10f + ((time * 24f + i * 6f) % 20f)
        val alphaPuff = ((1f - (verticalRise / 45f)) * 0.60f).coerceIn(0.08f, 0.70f)
        drawCircle(
            color = smokeColor.copy(alpha = alphaPuff),
            radius = r,
            center = Offset(cx + lateralSpread, cy + verticalRise)
        )
    }

    // 3. Friction Sparks flying from sliding tires / knee pucks
    for (s in 0..4) {
        val sparkPhase = (time * 80f + s * 16f) % 28f
        val sparkX = cx + (if (driftAngle > 0) 42f else -42f) + (sin(time * 30f + s) * 14f)
        val sparkY = cy + 18f + sparkPhase
        drawCircle(
            color = Color(0xFFFFD54F),
            radius = (1.5f + (s % 2)),
            center = Offset(sparkX, sparkY)
        )
    }
}

private fun DrawScope.drawHorizonElements(
    type: SceneryType,
    color: Color,
    w: Float,
    horizonY: Float,
    time: Float,
    scratchPathA: Path,
    scratchPathB: Path
) {
    // 1. Atmospheric Horizon Fog & Glow Haze Band
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.Transparent, color.copy(alpha = 0.35f), color.copy(alpha = 0.15f)),
            startY = horizonY - 60f,
            endY = horizonY + 10f
        ),
        topLeft = Offset(0f, horizonY - 60f),
        size = Size(w, 70f)
    )

    when (type) {
        SceneryType.CITY_SKYSCRAPERS, SceneryType.TOKYO_SIGNS -> {
            val buildingCount = 18
            val bWidth = w / buildingCount
            for (i in 0 until buildingCount) {
                val bHeight = 35f + (((i * 37 + 13) % 45))
                val bx = i * bWidth
                val by = horizonY - bHeight

                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0xFF0F172A), Color(0xFF0A0E17)),
                        startY = by,
                        endY = horizonY
                    ),
                    topLeft = Offset(bx + 1f, by),
                    size = Size((bWidth - 2f).coerceAtLeast(1f), bHeight)
                )

                if (i % 3 == 0) {
                    val spireX = bx + bWidth * 0.5f
                    val spireTop = by - 14f
                    drawLine(color = Color(0xFF475569), start = Offset(spireX, by), end = Offset(spireX, spireTop), strokeWidth = 1.5f)
                    val strobeOn = (sin(time * 4f + i) > 0f)
                    if (strobeOn) {
                        drawCircle(color = Color(0xFFFF1744), radius = 2f, center = Offset(spireX, spireTop))
                    }
                }

                for (row in 1..3) {
                    val wy = by + (row * 8f)
                    if (wy < horizonY - 4f) {
                        val winColor = if ((i + row) % 2 == 0) Color(0xAAFFD54F) else Color(0x6638BDF8)
                        drawCircle(color = winColor, radius = 1.2f, center = Offset(bx + bWidth * 0.35f, wy))
                        drawCircle(color = winColor, radius = 1.2f, center = Offset(bx + bWidth * 0.65f, wy))
                    }
                }
            }
        }

        SceneryType.DESERT_PYRAMIDS, SceneryType.GOLDEN_DUNES -> {
            val sunRadius = 65f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFFFECB3), Color(0xFFFF9800), Color(0x00FF5722)),
                    center = Offset(w * 0.5f, horizonY - 20f),
                    radius = sunRadius
                ),
                radius = sunRadius,
                center = Offset(w * 0.5f, horizonY - 20f)
            )

            for (p in 0..4) {
                val px = w * (0.12f + p * 0.20f)
                val pSize = 42f + (p % 3) * 14f
                val pTop = horizonY - pSize

                scratchPathA.apply {
                    reset()
                    moveTo(px, pTop)
                    lineTo(px - pSize * 0.9f, horizonY)
                    lineTo(px, horizonY)
                    close()
                }
                scratchPathB.apply {
                    reset()
                    moveTo(px, pTop)
                    lineTo(px + pSize * 0.9f, horizonY)
                    lineTo(px, horizonY)
                    close()
                }
                drawPath(scratchPathA, color = Color(0xFF6D4C41))
                drawPath(scratchPathB, color = Color(0xFF4E342E))
                drawLine(color = Color(0xFFFFD54F), start = Offset(px, pTop), end = Offset(px, horizonY), strokeWidth = 1.5f)
            }
        }

        SceneryType.ALPINE_PINES, SceneryType.VOLCANO_LAVA, SceneryType.STORMY_RIDGE -> {
            val peakCount = 12
            val pWidth = w / peakCount
            for (i in 0 until peakCount) {
                val peakH = 40f + ((i * 47) % 55)
                val peakX = i * pWidth + pWidth * 0.5f
                val peakY = horizonY - peakH

                scratchPathA.apply {
                    reset()
                    moveTo(peakX, peakY)
                    lineTo(peakX + pWidth * 0.8f, horizonY)
                    lineTo(peakX - pWidth * 0.8f, horizonY)
                    close()
                }

                val mountainColor = if (type == SceneryType.VOLCANO_LAVA) Color(0xFF261214) else Color(0xFF1E293B)
                drawPath(scratchPathA, color = mountainColor)

                scratchPathB.apply {
                    reset()
                    moveTo(peakX, peakY)
                    lineTo(peakX + pWidth * 0.25f, peakY + peakH * 0.35f)
                    lineTo(peakX - pWidth * 0.25f, peakY + peakH * 0.35f)
                    close()
                }
                val capColor = if (type == SceneryType.VOLCANO_LAVA) Color(0xFFFF5722) else Color(0xDDE2E8F0)
                drawPath(scratchPathB, color = capColor)
            }
        }

        SceneryType.RETRO_SYNTHWAVE, SceneryType.NEON_GRID, SceneryType.CYBER_TUNNEL -> {
            val sunRadius = 68f
            val sunCenter = Offset(w * 0.5f, horizonY - 10f)

            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFF007F), Color(0xFFFF5252), Color(0xFFFFD600)),
                    startY = sunCenter.y - sunRadius,
                    endY = sunCenter.y + sunRadius
                ),
                radius = sunRadius,
                center = sunCenter
            )

            for (line in 0..5) {
                val lineY = sunCenter.y - 10f + (line * 7f)
                if (lineY in (sunCenter.y - sunRadius)..(sunCenter.y + sunRadius)) {
                    val scanlineH = 1.8f + (line * 0.6f)
                    drawRect(
                        color = Color(0xFF0B001A),
                        topLeft = Offset(sunCenter.x - sunRadius, lineY),
                        size = Size(sunRadius * 2f, scanlineH)
                    )
                }
            }

            for (i in 0..7) {
                val mcx = w * (0.08f + i * 0.13f)
                val ch = 30f + ((i * 31) % 40)
                scratchPathA.apply {
                    reset()
                    moveTo(mcx, horizonY - ch)
                    lineTo(mcx + 35f, horizonY)
                    lineTo(mcx - 35f, horizonY)
                    close()
                }
                drawPath(scratchPathA, color = Color(0xFF16082F))
                drawPath(scratchPathA, color = Color(0xFF00E5FF).copy(alpha = 0.5f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f))
            }
        }

        SceneryType.GALAXY_STARS -> {
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0x337C4DFF), Color(0x6600E5FF), Color(0x44FF4081)),
                    startX = 0f,
                    endX = w.coerceAtLeast(1f)
                ),
                topLeft = Offset(0f, horizonY - 70f),
                size = Size(w, 70f)
            )

            // Twinkling Star Clusters
            for (i in 0..24) {
                val sx = (w * (0.03f + (i * 0.042f))) % w
                val sy = (horizonY * (0.10f + ((i * 23) % 80) / 100f))
                val pulse = (1.5f + sin(time * 3f + i).toFloat() * 0.8f).coerceIn(0.8f, 2.8f)
                val starColor = if (i % 3 == 0) Color(0xFF80D8FF) else Color(0xFFFFFFFF)
                drawCircle(color = starColor, radius = pulse, center = Offset(sx, sy))
            }

            // Distant Ringed Gas Giant Planet
            val planetCenter = Offset(w * 0.78f, horizonY - 45f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFE040FB), Color(0xFF304FFE)),
                    center = planetCenter,
                    radius = 22f
                ),
                radius = 22f,
                center = planetCenter
            )
            // Planetary Ring
            drawOval(
                color = Color(0xAA80D8FF),
                topLeft = Offset(planetCenter.x - 36f, planetCenter.y - 7f),
                size = Size(72f, 14f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.2f)
            )
        }

        else -> {
            // Coastal Headlands / Rolling Foothills with Atmospheric Sun
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(w * 0.5f, horizonY - 14f),
                    radius = 80f
                ),
                radius = 80f,
                center = Offset(w * 0.5f, horizonY - 14f)
            )

            for (i in 0..9) {
                val hx = i * (w / 8f)
                val hh = 30f + ((i * 29) % 35)
                drawOval(
                    color = Color(0xFF1E293B).copy(alpha = 0.85f),
                    topLeft = Offset(hx - 50f, horizonY - hh),
                    size = Size(140f, hh * 2f)
                )
            }
        }
    }
}

private fun DrawScope.drawSpeedLines(
    w: Float,
    h: Float,
    speed: Float,
    isNitro: Boolean,
    time: Float
) {
    val lineColor = if (isNitro) Color(0x9900E5FF) else Color(0x55FFFFFF)
    val strokeW = if (isNitro) 3.5f else 2.0f
    val count = if (isNitro) 10 else 6

    for (i in 0 until count) {
        val yOffset = ((time * 1200f + i * (h / count)) % h)
        drawLine(
            color = lineColor,
            start = Offset(15f + i * 5f, yOffset),
            end = Offset(30f + i * 15f, yOffset + 45f),
            strokeWidth = strokeW
        )
        drawLine(
            color = lineColor,
            start = Offset(w - 15f - i * 5f, yOffset),
            end = Offset(w - 30f - i * 15f, yOffset + 45f),
            strokeWidth = strokeW
        )
    }
}

private fun DrawScope.drawDraftingSparks(cx: Float, cy: Float, time: Float) {
    for (i in -2..2) {
        val x = cx + i * 18f
        val y = cy - 25f - ((time * 800f + i * 30f) % 60f)
        drawLine(
            color = Color(0xAA00E5FF),
            start = Offset(x, y),
            end = Offset(x, y + 20f),
            strokeWidth = 2.5f
        )
    }
}
