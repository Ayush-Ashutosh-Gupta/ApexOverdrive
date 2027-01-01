package com.example.engine.gl

import androidx.compose.ui.graphics.Color
import com.example.model.BarrierStyle
import com.example.model.SceneryType
import com.example.model.SurfaceType
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Spatial chunk representing a contiguous slice of the 3D circuit for fast frustum & distance culling.
 */
class TrackChunkData(
    val chunkIndex: Int,
    val roadDeckMesh: CpuMeshData,
    val environmentMesh: CpuMeshData,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val boundingRadius: Float
)

class BuiltTrackGeometry(
    val spline: TrackSpline3D,
    val chunks: List<TrackChunkData>
)

/**
 * Precomputes static 3D circuit meshes (road, kerbs, shoulders, barriers, bridges, tunnels,
 * terrain skirt, and scenery props) partitioned into spatial chunks once per race load.
 */
object TrackMeshBuilder {

    /** Keep the start grid and gantry area clear of roadside props. */
    private const val START_STRAIGHT_CLEAR_SAMPLES = 12

    // 4x4 Texture Atlas tile helper (with 0.008 inset to prevent mipmap bleed)
    private fun tileUV(col: Int, row: Int): FloatArray {
        val pad = 0.008f
        val u0 = col * 0.25f + pad
        val v0 = row * 0.25f + pad
        val u1 = (col + 1) * 0.25f - pad
        val v1 = (row + 1) * 0.25f - pad
        return floatArrayOf(u0, v0, u1, v1)
    }

    private val TILE_KERB = tileUV(0, 0)
    private val TILE_BARRIER = tileUV(1, 0)
    private val TILE_TERRAIN = tileUV(2, 0)
    private val TILE_FINISH = tileUV(3, 0)
    private val TILE_BUILDING = tileUV(0, 1)
    private val TILE_NEON_SIGN = tileUV(1, 1)
    private val TILE_GRANDSTAND = tileUV(2, 1)
    private val TILE_TUNNEL = tileUV(3, 1)
    private val TILE_FOLIAGE = tileUV(0, 2)
    private val TILE_ROCK = tileUV(1, 2)
    private val TILE_ICE = tileUV(2, 2)
    private val TILE_LAVA = tileUV(3, 2)
    private val TILE_SYNTH = tileUV(0, 3)
    private val TILE_WOOD = tileUV(1, 3)
    private val TILE_STEEL = tileUV(2, 3)
    private val TILE_SOLID = tileUV(3, 3)

    private fun Color.rgb(): Triple<Float, Float, Float> = Triple(red, green, blue)

    fun buildTrackGeometry(
        spline: TrackSpline3D,
        chunkCount: Int = 12,
        detailLevel: Int = 2
    ): BuiltTrackGeometry {
        val detail = detailLevel.coerceIn(0, 2)
        val n = spline.sampleCount
        val track = spline.track
        val stepPerChunk = (n + chunkCount - 1) / chunkCount
        val chunks = ArrayList<TrackChunkData>(chunkCount)

        val (rc1R, rc1G, rc1B) = track.roadColor1.rgb()
        val (gc1R, gc1G, gc1B) = track.groundColor1.rgb()
        val (gc2R, gc2G, gc2B) = track.groundColor2.rgb()
        val (kc1R, kc1G, kc1B) = track.curbColor1.rgb()
        val (kc2R, kc2G, kc2B) = track.curbColor2.rgb()
        val (hcR, hcG, hcB) = track.horizonFeaturesColor.rgb()

        val roadMat = when (track.surfaceType) {
            SurfaceType.WET_ASPHALT -> 0.72f
            SurfaceType.ORBITAL_MAGLEV -> 0.80f
            SurfaceType.SNOW_ICE -> 0.58f
            SurfaceType.RALLY_GRAVEL -> 0.22f
            SurfaceType.DRY_ASPHALT -> 0.42f
        }

        // Brightness boost so textured asphalt shows rich surface texture rather than pure black
        val roadTintR = (rc1R * 1.50f + 0.08f).coerceIn(0.18f, 0.93f)
        val roadTintG = (rc1G * 1.50f + 0.08f).coerceIn(0.18f, 0.93f)
        val roadTintB = (rc1B * 1.50f + 0.08f).coerceIn(0.18f, 0.96f)

        val distStep = spline.segmentStepMeters
        var minTrackY = Float.MAX_VALUE
        for (i in 0 until n) if (spline.posY[i] < minTrackY) minTrackY = spline.posY[i]
        val valleyFloorY = minTrackY - 6f

        val hasCrossingBelow = BooleanArray(n)
        val minIndexSep = max(24, n / 12)
        for (i in 0 until n) {
            if (!spline.isBridge[i]) continue
            val ix = spline.posX[i]
            val iy = spline.posY[i]
            val iz = spline.posZ[i]
            for (j in 0 until n step 2) {
                val rawDiff = abs(i - j)
                val cycDiff = minOf(rawDiff, n - rawDiff)
                if (cycDiff < minIndexSep) continue
                if (spline.posY[j] < iy - 4f) {
                    val dx = ix - spline.posX[j]
                    val dz = iz - spline.posZ[j]
                    if (dx * dx + dz * dz < 26f * 26f) {
                        hasCrossingBelow[i] = true
                        break
                    }
                }
            }
        }

        for (c in 0 until chunkCount) {
            val startIdx = c * stepPerChunk
            val endIdx = minOf(n, startIdx + stepPerChunk)
            if (startIdx >= n) break

            val roadMb = MeshBuilder(initialVertices = 512, initialIndices = 1024)
            val envMb = MeshBuilder(initialVertices = 3072, initialIndices = 6144)

            var minBx = Float.MAX_VALUE
            var maxBx = -Float.MAX_VALUE
            var minBy = Float.MAX_VALUE
            var maxBy = -Float.MAX_VALUE
            var minBz = Float.MAX_VALUE
            var maxBz = -Float.MAX_VALUE

            fun expandBounds(x: Float, y: Float, z: Float) {
                if (x < minBx) minBx = x
                if (x > maxBx) maxBx = x
                if (y < minBy) minBy = y
                if (y > maxBy) maxBy = y
                if (z < minBz) minBz = z
                if (z > maxBz) maxBz = z
            }

            for (s in startIdx until endIdx) {
                val sPrev = (s - 1 + n) % n
                val sNext = (s + 1) % n
                val px0 = spline.posX[s]; val py0 = spline.posY[s]; val pz0 = spline.posZ[s]
                val px1 = spline.posX[sNext]; val py1 = spline.posY[sNext]; val pz1 = spline.posZ[sNext]

                expandBounds(px0, py0, pz0)
                expandBounds(px1, py1, pz1)

                val rx0 = spline.rightX[s]; val ry0 = spline.rightY[s]; val rz0 = spline.rightZ[s]
                val rx1 = spline.rightX[sNext]; val ry1 = spline.rightY[sNext]; val rz1 = spline.rightZ[sNext]

                val ux0 = spline.upX[s]; val uy0 = spline.upY[s]; val uz0 = spline.upZ[s]
                val ux1 = spline.upX[sNext]; val uy1 = spline.upY[sNext]; val uz1 = spline.upZ[sNext]

                val hw0 = spline.halfWidth[s]
                val hw1 = spline.halfWidth[sNext]

                val v0 = (s * distStep) / 14f
                val v1 = ((s + 1) * distStep) / 14f

                // 1. ROAD DECK (CCW from above: left0, left1, right1, right0)
                val rl0x = px0 - rx0 * hw0; val rl0y = py0 - ry0 * hw0; val rl0z = pz0 - rz0 * hw0
                val rr0x = px0 + rx0 * hw0; val rr0y = py0 + ry0 * hw0; val rr0z = pz0 + rz0 * hw0
                val rl1x = px1 - rx1 * hw1; val rl1y = py1 - ry1 * hw1; val rl1z = pz1 - rz1 * hw1
                val rr1x = px1 + rx1 * hw1; val rr1y = py1 + ry1 * hw1; val rr1z = pz1 + rz1 * hw1

                val ri0 = roadMb.addVertex(rl0x, rl0y, rl0z, ux0, uy0, uz0, 0f, v0, roadTintR, roadTintG, roadTintB, roadMat)
                val ri1 = roadMb.addVertex(rl1x, rl1y, rl1z, ux1, uy1, uz1, 0f, v1, roadTintR, roadTintG, roadTintB, roadMat)
                val ri2 = roadMb.addVertex(rr1x, rr1y, rr1z, ux1, uy1, uz1, 1f, v1, roadTintR, roadTintG, roadTintB, roadMat)
                val ri3 = roadMb.addVertex(rr0x, rr0y, rr0z, ux0, uy0, uz0, 1f, v0, roadTintR, roadTintG, roadTintB, roadMat)
                roadMb.addTriangle(ri0, ri1, ri2)
                roadMb.addTriangle(ri0, ri2, ri3)

                // Checkered Start/Finish Line strip at segment 0..1
                if (s == 0 || s == 1) {
                    val fu = TILE_FINISH
                    emitStripQuad(
                        envMb,
                        rl0x + ux0 * 0.07f, rl0y + uy0 * 0.07f, rl0z + uz0 * 0.07f,
                        rl1x + ux1 * 0.07f, rl1y + uy1 * 0.07f, rl1z + uz1 * 0.07f,
                        rr1x + ux1 * 0.07f, rr1y + uy1 * 0.07f, rr1z + uz1 * 0.07f,
                        rr0x + ux0 * 0.07f, rr0y + uy0 * 0.07f, rr0z + uz0 * 0.07f,
                        ux0, uy0, uz0,
                        fu[0], fu[1], fu[2], fu[3],
                        1f, 1f, 1f, 0.35f
                    )
                } else if (s in 2..5) {
                    // Subtle FIA staggered starting grid boxes behind & ahead of line
                    val laneSide = if (s % 2 == 0) -0.34f else 0.34f
                    val gx = px0 + rx0 * (hw0 * laneSide) + ux0 * 0.05f
                    val gy = py0 + ry0 * (hw0 * laneSide) + uy0 * 0.05f
                    val gz = pz0 + rz0 * (hw0 * laneSide) + uz0 * 0.05f
                    val gx1 = px1 + rx1 * (hw1 * laneSide) + ux1 * 0.05f
                    val gy1 = py1 + ry1 * (hw1 * laneSide) + uy1 * 0.05f
                    val gz1 = pz1 + rz1 * (hw1 * laneSide) + uz1 * 0.05f
                    val boxW = 1.15f
                    val su = TILE_SOLID
                    emitStripQuad(
                        envMb,
                        gx - rx0 * boxW, gy - ry0 * boxW, gz - rz0 * boxW,
                        gx1 - rx1 * boxW, gy1 - ry1 * boxW, gz1 - rz1 * boxW,
                        gx1 + rx1 * boxW, gy1 + ry1 * boxW, gz1 + rz1 * boxW,
                        gx + rx0 * boxW, gy + ry0 * boxW, gz + rz0 * boxW,
                        ux0, uy0, uz0,
                        su[0], su[1], su[2], su[3],
                        0.92f, 0.94f, 0.96f, 0.25f
                    )
                }

                // 2. APEX-AWARE RAISED BEVELED KERBS vs FLUSH STRAIGHT EDGING
                val absCurv = abs(spline.curvature[s])
                val isCornerApex = absCurv > 0.34f
                val kerbW = if (isCornerApex) 1.05f else 0.72f
                val kerbH = if (isCornerApex) 0.11f else 0.03f
                val isAlt = (s % 2) == 0
                val kr = if (isCornerApex) (if (isAlt) kc1R else kc2R) else roadTintR * 1.18f
                val kg = if (isCornerApex) (if (isAlt) kc1G else kc2G) else roadTintG * 1.18f
                val kb = if (isCornerApex) (if (isAlt) kc1B else kc2B) else roadTintB * 1.20f
                val kerbMat = if (track.isNight && (track.barrierStyle == BarrierStyle.NEON_RAIL || track.barrierStyle == BarrierStyle.LASER_BARRIER)) {
                    1.55f
                } else if (isCornerApex) {
                    0.38f
                } else {
                    0.22f
                }
                val ku = if (isCornerApex) TILE_KERB else TILE_SOLID

                // Left Kerb (raised lip avoids coplanar z-fighting with the road deck)
                emitStripQuad(
                    envMb,
                    rl0x - rx0 * kerbW + ux0 * (kerbH + 0.02f), rl0y - ry0 * kerbW + uy0 * (kerbH + 0.02f), rl0z - rz0 * kerbW + uz0 * (kerbH + 0.02f),
                    rl1x - rx1 * kerbW + ux1 * (kerbH + 0.02f), rl1y - ry1 * kerbW + uy1 * (kerbH + 0.02f), rl1z - rz1 * kerbW + uz1 * (kerbH + 0.02f),
                    rl1x + ux1 * 0.05f, rl1y + uy1 * 0.05f, rl1z + uz1 * 0.05f,
                    rl0x + ux0 * 0.05f, rl0y + uy0 * 0.05f, rl0z + uz0 * 0.05f,
                    ux0, uy0, uz0,
                    ku[0], ku[1], ku[2], ku[3],
                    kr.coerceAtMost(1f), kg.coerceAtMost(1f), kb.coerceAtMost(1f), kerbMat
                )
                // Right Kerb
                emitStripQuad(
                    envMb,
                    rr0x + ux0 * 0.05f, rr0y + uy0 * 0.05f, rr0z + uz0 * 0.05f,
                    rr1x + ux1 * 0.05f, rr1y + uy1 * 0.05f, rr1z + uz1 * 0.05f,
                    rr1x + rx1 * kerbW + ux1 * (kerbH + 0.02f), rr1y + ry1 * kerbW + uy1 * (kerbH + 0.02f), rr1z + rz1 * kerbW + uz1 * (kerbH + 0.02f),
                    rr0x + rx0 * kerbW + ux0 * (kerbH + 0.02f), rr0y + ry0 * kerbW + uy0 * (kerbH + 0.02f), rr0z + rz0 * kerbW + uz0 * (kerbH + 0.02f),
                    ux0, uy0, uz0,
                    ku[0], ku[1], ku[2], ku[3],
                    kr.coerceAtMost(1f), kg.coerceAtMost(1f), kb.coerceAtMost(1f), kerbMat
                )

                // 3. RUN-OFF SHOULDERS & BARRIER WALLS
                val shoulderW = 3.2f
                val outerL0x = rl0x - rx0 * (kerbW + shoulderW)
                val outerL0y = rl0y - ry0 * (kerbW + shoulderW)
                val outerL0z = rl0z - rz0 * (kerbW + shoulderW)
                val outerL1x = rl1x - rx1 * (kerbW + shoulderW)
                val outerL1y = rl1y - ry1 * (kerbW + shoulderW)
                val outerL1z = rl1z - rz1 * (kerbW + shoulderW)

                val outerR0x = rr0x + rx0 * (kerbW + shoulderW)
                val outerR0y = rr0y + ry0 * (kerbW + shoulderW)
                val outerR0z = rr0z + rz0 * (kerbW + shoulderW)
                val outerR1x = rr1x + rx1 * (kerbW + shoulderW)
                val outerR1y = rr1y + ry1 * (kerbW + shoulderW)
                val outerR1z = rr1z + rz1 * (kerbW + shoulderW)

                val shColR = (gc2R * 0.7f + 0.18f).coerceIn(0.15f, 0.85f)
                val shColG = (gc2G * 0.7f + 0.18f).coerceIn(0.15f, 0.85f)
                val shColB = (gc2B * 0.7f + 0.18f).coerceIn(0.15f, 0.85f)
                val tu = if (track.scenery == SceneryType.RETRO_SYNTHWAVE || track.scenery == SceneryType.NEON_GRID) TILE_SYNTH else TILE_TERRAIN

                emitStripQuad(
                    envMb,
                    outerL0x + ux0 * 0.02f, outerL0y + uy0 * 0.02f, outerL0z + uz0 * 0.02f,
                    outerL1x + ux1 * 0.02f, outerL1y + uy1 * 0.02f, outerL1z + uz1 * 0.02f,
                    rl1x - rx1 * kerbW + ux1 * (kerbH + 0.02f), rl1y - ry1 * kerbW + uy1 * (kerbH + 0.02f), rl1z - rz1 * kerbW + uz1 * (kerbH + 0.02f),
                    rl0x - rx0 * kerbW + ux0 * (kerbH + 0.02f), rl0y - ry0 * kerbW + uy0 * (kerbH + 0.02f), rl0z - rz0 * kerbW + uz0 * (kerbH + 0.02f),
                    ux0, uy0, uz0,
                    tu[0], tu[1], tu[2], tu[3],
                    shColR, shColG, shColB, 0.10f
                )
                emitStripQuad(
                    envMb,
                    rr0x + rx0 * kerbW + ux0 * (kerbH + 0.02f), rr0y + ry0 * kerbW + uy0 * (kerbH + 0.02f), rr0z + rz0 * kerbW + uz0 * (kerbH + 0.02f),
                    rr1x + rx1 * kerbW + ux1 * (kerbH + 0.02f), rr1y + ry1 * kerbW + uy1 * (kerbH + 0.02f), rr1z + rz1 * kerbW + uz1 * (kerbH + 0.02f),
                    outerR1x + ux1 * 0.02f, outerR1y + uy1 * 0.02f, outerR1z + uz1 * 0.02f,
                    outerR0x + ux0 * 0.02f, outerR0y + uy0 * 0.02f, outerR0z + uz0 * 0.02f,
                    ux0, uy0, uz0,
                    tu[0], tu[1], tu[2], tu[3],
                    shColR, shColG, shColB, 0.10f
                )

                // Continuous Barrier Walls (left & right facing inward)
                emitBarrierWalls(
                    envMb, track.barrierStyle, track.isNight, hcR, hcG, hcB, kc1R, kc1G, kc1B,
                    outerL0x, outerL0y, outerL0z, outerL1x, outerL1y, outerL1z,
                    outerR0x, outerR0y, outerR0z, outerR1x, outerR1y, outerR1z,
                    rx0, ry0, rz0, rx1, ry1, rz1,
                    ux0, uy0, uz0, ux1, uy1, uz1
                )

                // Outer-Corner Warning Chevron Boards for sharp bends (braking cue)
                val upcomingCurv = spline.curvature[(s + 4) % n]
                if (!spline.isTunnel[s] && s % 5 == 0 && abs(upcomingCurv) > 1.20f) {
                    val outsideSide = if (upcomingCurv > 0f) -1f else 1f
                    val distOut = hw0 + kerbW + shoulderW + 0.9f
                    val cx = px0 + rx0 * (outsideSide * distOut) + ux0 * 1.9f
                    val cy = py0 + ry0 * (outsideSide * distOut) + uy0 * 1.9f
                    val cz = pz0 + rz0 * (outsideSide * distOut) + uz0 * 1.9f
                    envMb.addOrientedBox(
                        cx, cy, cz,
                        rx0, ry0, rz0, ux0, uy0, uz0,
                        spline.tanX[s], spline.tanY[s], spline.tanZ[s],
                        0.18f, 0.72f, 0.95f,
                        kc1R, kc1G, kc1B,
                        if (track.isNight) 1.55f else 0.55f,
                        TILE_BARRIER[0], TILE_BARRIER[1], TILE_BARRIER[2], TILE_BARRIER[3]
                    )
                }

                // 4. BRIDGES OR TERRAIN SKIRT
                if (spline.isBridge[s]) {
                    emitBridgeDeck(
                        envMb, s,
                        outerL0x, outerL0y, outerL0z, outerL1x, outerL1y, outerL1z,
                        outerR0x, outerR0y, outerR0z, outerR1x, outerR1y, outerR1z,
                        rx0, ry0, rz0,
                        ux0, uy0, uz0, ux1, uy1, uz1,
                        hcR, hcG, hcB, track.isNight,
                        allowPier = !hasCrossingBelow[s],
                        valleyFloorY = valleyFloorY
                    )
                } else {
                    emitTerrainWings(
                        envMb, s, track.scenery,
                        gc1R, gc1G, gc1B, gc2R, gc2G, gc2B,
                        outerL0x, outerL0y, outerL0z, outerL1x, outerL1y, outerL1z,
                        outerR0x, outerR0y, outerR0z, outerR1x, outerR1y, outerR1z,
                        rx0, ry0, rz0, rx1, ry1, rz1,
                        ux0, uy0, uz0, ux1, uy1, uz1
                    )
                }

                // 5. TUNNELS (3D arch tunnel shell with portals, interior ribs & lit ceiling strip)
                if (spline.isTunnel[s]) {
                    emitTunnelShell(
                        envMb, s,
                        isEntry = !spline.isTunnel[sPrev],
                        isExit = !spline.isTunnel[sNext],
                        scenery = track.scenery, hcR, hcG, hcB,
                        outerL0x, outerL0y, outerL0z, outerL1x, outerL1y, outerL1z,
                        outerR0x, outerR0y, outerR0z, outerR1x, outerR1y, outerR1z,
                        rx0, ry0, rz0, rx1, ry1, rz1,
                        ux0, uy0, uz0, ux1, uy1, uz1,
                        spline.tanX[s], spline.tanY[s], spline.tanZ[s],
                        hw0 + kerbW + shoulderW
                    )
                }

                // 6. START / FINISH GANTRY & TRACKSIDE PROPS
                if (s == 1) {
                    emitStartGantry(
                        envMb,
                        px0, py0, pz0,
                        rx0, ry0, rz0,
                        ux0, uy0, uz0,
                        spline.tanX[s], spline.tanY[s], spline.tanZ[s],
                        hw0 + kerbW + shoulderW,
                        hcR, hcG, hcB
                    )
                }

                emitSceneryPropsForSample(
                    envMb, spline, s, track.scenery, track.isNight, detail,
                    px0, py0, pz0,
                    rx0, ry0, rz0,
                    ux0, uy0, uz0,
                    spline.tanX[s], spline.tanY[s], spline.tanZ[s],
                    hw0 + kerbW + shoulderW,
                    spline.hasGrandstand[s],
                    spline.isTunnel[s],
                    spline.isBridge[s],
                    hcR, hcG, hcB, gc1R, gc1G, gc1B
                )

                // 7. SIGNATURE LANDMARKS (large per-theme set pieces visible from the cockpit)
                if (s % 42 == 21) {
                    emitSignatureLandmark(
                        envMb, spline, track.scenery, track.isNight, s,
                        px0, py0, pz0,
                        rx0, ry0, rz0, ux0, uy0, uz0,
                        spline.tanX[s], spline.tanY[s], spline.tanZ[s],
                        hw0 + kerbW + shoulderW,
                        hcR, hcG, hcB, gc1R, gc1G, gc1B
                    )
                }

                // Conservative chunk bounds cover every prop, landmark and terrain skirt so
                // frustum and distance culling never pop a visible roadside object.
                expandBounds(px0 - rx0 * 120f, py0 + 95f, pz0 - rz0 * 120f)
                expandBounds(px0 + rx0 * 120f, py0 - 35f, pz0 + rz0 * 120f)
            }

            val cx = (minBx + maxBx) * 0.5f
            val cy = (minBy + maxBy) * 0.5f
            val cz = (minBz + maxBz) * 0.5f
            val dx = maxBx - cx
            val dy = maxBy - cy
            val dz = maxBz - cz
            val radius = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(35f)

            chunks.add(
                TrackChunkData(
                    chunkIndex = c,
                    roadDeckMesh = roadMb.build(),
                    environmentMesh = envMb.build(),
                    centerX = cx,
                    centerY = cy,
                    centerZ = cz,
                    boundingRadius = radius
                )
            )
        }

        return BuiltTrackGeometry(spline, chunks)
    }

    private fun emitStripQuad(
        mb: MeshBuilder,
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nx: Float, ny: Float, nz: Float,
        uMin: Float, vMin: Float, uMax: Float, vMax: Float,
        r: Float, g: Float, b: Float,
        matMode: Float
    ) {
        mb.addQuad(
            x0, y0, z0, uMin, vMin,
            x1, y1, z1, uMin, vMax,
            x2, y2, z2, uMax, vMax,
            x3, y3, z3, uMax, vMin,
            nx, ny, nz, r, g, b, matMode
        )
    }

    private fun emitBarrierWalls(
        mb: MeshBuilder,
        style: BarrierStyle,
        isNight: Boolean,
        hcR: Float, hcG: Float, hcB: Float,
        kc1R: Float, kc1G: Float, kc1B: Float,
        l0x: Float, l0y: Float, l0z: Float, l1x: Float, l1y: Float, l1z: Float,
        r0x: Float, r0y: Float, r0z: Float, r1x: Float, r1y: Float, r1z: Float,
        rx0: Float, ry0: Float, rz0: Float, rx1: Float, ry1: Float, rz1: Float,
        ux0: Float, uy0: Float, uz0: Float, ux1: Float, uy1: Float, uz1: Float
    ) {
        val wallH = when (style) {
            BarrierStyle.CONCRETE_WALL -> 1.15f
            BarrierStyle.ROCK_WALL -> 1.75f
            BarrierStyle.SNOW_BANK -> 1.25f
            BarrierStyle.WOODEN_FENCE -> 1.05f
            else -> 1.05f
        }
        val (wr, wg, wb, uvTile, mat) = when (style) {
            BarrierStyle.CONCRETE_WALL -> arrayOf(0.76f, 0.78f, 0.82f, TILE_BARRIER, 0.15f)
            BarrierStyle.ARMCO_GUARDRAIL -> arrayOf(0.80f, 0.84f, 0.90f, TILE_BARRIER, 0.60f)
            BarrierStyle.NEON_RAIL -> arrayOf(hcR * 0.85f + 0.15f, hcG * 0.85f + 0.15f, hcB * 0.85f + 0.15f, TILE_SYNTH, if (isNight) 1.5f else 0.7f)
            BarrierStyle.LASER_BARRIER -> arrayOf(kc1R, kc1G, kc1B, TILE_SYNTH, 1.65f)
            BarrierStyle.WOODEN_FENCE -> arrayOf(0.62f, 0.43f, 0.25f, TILE_WOOD, 0.10f)
            BarrierStyle.SNOW_BANK -> arrayOf(0.90f, 0.95f, 1.00f, TILE_ICE, 0.25f)
            BarrierStyle.ROCK_WALL -> arrayOf(0.55f, 0.45f, 0.36f, TILE_ROCK, 0.08f)
        }
        val cr = wr as Float
        val cg = wg as Float
        val cb = wb as Float
        val uv = uvTile as FloatArray
        val matMode = mat as Float

        // Left wall inner face (+right normal)
        mb.addQuad(
            l0x, l0y, l0z, uv[0], uv[3],
            l0x + ux0 * wallH, l0y + uy0 * wallH, l0z + uz0 * wallH, uv[0], uv[1],
            l1x + ux1 * wallH, l1y + uy1 * wallH, l1z + uz1 * wallH, uv[2], uv[1],
            l1x, l1y, l1z, uv[2], uv[3],
            rx0, ry0, rz0, cr, cg, cb, matMode
        )

        // Right wall inner face (-right normal)
        mb.addQuad(
            r1x, r1y, r1z, uv[0], uv[3],
            r1x + ux1 * wallH, r1y + uy1 * wallH, r1z + uz1 * wallH, uv[0], uv[1],
            r0x + ux0 * wallH, r0y + uy0 * wallH, r0z + uz0 * wallH, uv[2], uv[1],
            r0x, r0y, r0z, uv[2], uv[3],
            -rx0, -ry0, -rz0, cr, cg, cb, matMode
        )

        // Top cap trim strip on barrier walls
        val capR = (cr * 1.15f).coerceAtMost(1f)
        val capG = (cg * 1.15f).coerceAtMost(1f)
        val capB = (cb * 1.15f).coerceAtMost(1f)
        val topUv = TILE_SOLID
        val capW = 0.28f
        emitStripQuad(
            mb,
            l0x - rx0 * capW + ux0 * wallH, l0y - ry0 * capW + uy0 * wallH, l0z - rz0 * capW + uz0 * wallH,
            l1x - rx1 * capW + ux1 * wallH, l1y - ry1 * capW + uy1 * wallH, l1z - rz1 * capW + uz1 * wallH,
            l1x + ux1 * wallH, l1y + uy1 * wallH, l1z + uz1 * wallH,
            l0x + ux0 * wallH, l0y + uy0 * wallH, l0z + uz0 * wallH,
            ux0, uy0, uz0, topUv[0], topUv[1], topUv[2], topUv[3], capR, capG, capB, matMode
        )
        emitStripQuad(
            mb,
            r0x + ux0 * wallH, r0y + uy0 * wallH, r0z + uz0 * wallH,
            r1x + ux1 * wallH, r1y + uy1 * wallH, r1z + uz1 * wallH,
            r1x + rx1 * capW + ux1 * wallH, r1y + ry1 * capW + uy1 * wallH, r1z + rz1 * capW + uz1 * wallH,
            r0x + rx0 * capW + ux0 * wallH, r0y + ry0 * capW + uy0 * wallH, r0z + rz0 * capW + uz0 * wallH,
            ux0, uy0, uz0, topUv[0], topUv[1], topUv[2], topUv[3], capR, capG, capB, matMode
        )
    }

    private fun emitBridgeDeck(
        mb: MeshBuilder,
        s: Int,
        l0x: Float, l0y: Float, l0z: Float, l1x: Float, l1y: Float, l1z: Float,
        r0x: Float, r0y: Float, r0z: Float, r1x: Float, r1y: Float, r1z: Float,
        rx0: Float, ry0: Float, rz0: Float,
        ux0: Float, uy0: Float, uz0: Float, ux1: Float, uy1: Float, uz1: Float,
        hcR: Float, hcG: Float, hcB: Float, isNight: Boolean,
        allowPier: Boolean,
        valleyFloorY: Float
    ) {
        val thickness = 2.1f
        val uv = TILE_STEEL
        // Left fascia girder
        mb.addQuad(
            l0x, l0y - thickness, l0z, uv[0], uv[3],
            l0x, l0y, l0z, uv[0], uv[1],
            l1x, l1y, l1z, uv[2], uv[1],
            l1x, l1y - thickness, l1z, uv[2], uv[3],
            -rx0, -ry0, -rz0, 0.56f, 0.60f, 0.68f, 0.45f
        )
        // Right fascia girder
        mb.addQuad(
            r1x, r1y - thickness, r1z, uv[0], uv[3],
            r1x, r1y, r1z, uv[0], uv[1],
            r0x, r0y, r0z, uv[2], uv[1],
            r0x, r0y - thickness, r0z, uv[2], uv[3],
            rx0, ry0, rz0, 0.56f, 0.60f, 0.68f, 0.45f
        )
        // Solid bridge underside soffit plate
        mb.addQuad(
            r0x, r0y - thickness, r0z, uv[0], uv[1],
            r1x, r1y - thickness, r1z, uv[2], uv[1],
            l1x, l1y - thickness, l1z, uv[2], uv[3],
            l0x, l0y - thickness, l0z, uv[0], uv[3],
            -ux0, -uy0, -uz0, 0.28f, 0.30f, 0.36f, 0.25f
        )
        // Bridge truss guard-rails & support pier every 8 segments
        if (s % 6 == 0) {
            mb.addBox(l0x, l0y + 2.4f, l0z, 0.28f, 2.4f, 0.28f, 0.72f, 0.76f, 0.84f, 0.6f, uv[0], uv[1], uv[2], uv[3])
            mb.addBox(r0x, r0y + 2.4f, r0z, 0.28f, 2.4f, 0.28f, 0.72f, 0.76f, 0.84f, 0.6f, uv[0], uv[1], uv[2], uv[3])
            val lampMat = if (isNight) 1.85f else 0.75f
            mb.addBox(
                l0x, l0y + 4.9f, l0z, 0.45f, 0.22f, 0.45f,
                if (isNight) hcR else 1f, if (isNight) hcG else 0.96f, if (isNight) hcB else 0.86f,
                lampMat, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
            )
            mb.addBox(
                r0x, r0y + 4.9f, r0z, 0.45f, 0.22f, 0.45f,
                if (isNight) hcR else 1f, if (isNight) hcG else 0.96f, if (isNight) hcB else 0.86f,
                lampMat, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
            )
        }
        if (allowPier && s % 8 == 0) {
            val pierH = (l0y - thickness - valleyFloorY).coerceIn(16f, 120f)
            val cx = (l0x + r0x) * 0.5f
            val cz = (l0z + r0z) * 0.5f
            mb.addBox(
                cx, l0y - pierH * 0.5f - thickness, cz,
                1.7f, pierH * 0.5f, 1.7f,
                0.48f, 0.52f, 0.58f, 0.22f,
                uv[0], uv[1], uv[2], uv[3]
            )
        }
        @Suppress("UNUSED_EXPRESSION")
        (ux0 + uy0 + uz0 + ux1 + uy1 + uz1)
    }

    private fun emitTerrainWings(
        mb: MeshBuilder,
        s: Int,
        scenery: SceneryType,
        gc1R: Float, gc1G: Float, gc1B: Float,
        gc2R: Float, gc2G: Float, gc2B: Float,
        l0x: Float, l0y: Float, l0z: Float, l1x: Float, l1y: Float, l1z: Float,
        r0x: Float, r0y: Float, r0z: Float, r1x: Float, r1y: Float, r1z: Float,
        rx0: Float, ry0: Float, rz0: Float, rx1: Float, ry1: Float, rz1: Float,
        ux0: Float, uy0: Float, uz0: Float, ux1: Float, uy1: Float, uz1: Float
    ) {
        val (uTile, mat) = when (scenery) {
            SceneryType.NEON_GRID, SceneryType.RETRO_SYNTHWAVE -> TILE_SYNTH to 1.25f
            SceneryType.ARCTIC_GLACIERS, SceneryType.ALPINE_PINES -> TILE_ICE to 0.25f
            SceneryType.VOLCANO_LAVA -> TILE_LAVA to 1.45f
            SceneryType.DESERT_PYRAMIDS, SceneryType.GOLDEN_DUNES -> TILE_TERRAIN to 0.08f
            else -> TILE_TERRAIN to 0.10f
        }
        val blend = 0.5f + 0.25f * sin(s * 0.23f)
        val tr = gc1R + (gc2R - gc1R) * blend
        val tg = gc1G + (gc2G - gc1G) * blend
        val tb = gc1B + (gc2B - gc1B) * blend

        // Smooth per-station drops shared with adjacent strips so strips never crack or jump.
        val leftDrop0 = terrainDropAt(scenery, -1f, s.toFloat())
        val leftDrop1 = terrainDropAt(scenery, -1f, (s + 1).toFloat())
        val rightDrop0 = terrainDropAt(scenery, 1f, s.toFloat())
        val rightDrop1 = terrainDropAt(scenery, 1f, (s + 1).toFloat())

        emitTerrainSide(
            mb, true,
            l0x, l0y - 0.05f, l0z, l1x, l1y - 0.05f, l1z,
            -rx0, rz0, -rx1, rz1,
            ux0, uy0, uz0,
            uTile, tr, tg, tb, mat, leftDrop0, leftDrop1
        )
        val rR = if (scenery == SceneryType.COASTAL_CLIFFS) 0.08f else tr
        val rG = if (scenery == SceneryType.COASTAL_CLIFFS) 0.45f else tg
        val rB = if (scenery == SceneryType.COASTAL_CLIFFS) 0.72f else tb
        emitTerrainSide(
            mb, false,
            r0x, r0y - 0.05f, r0z, r1x, r1y - 0.05f, r1z,
            rx0, rz0, rx1, rz1,
            ux0, uy0, uz0,
            uTile, rR, rG, rB, mat, rightDrop0, rightDrop1
        )
        @Suppress("UNUSED_EXPRESSION")
        (ry0 + ry1 + ux1 + uy1 + uz1)
    }

    private const val WING_INNER_DIST = 18f
    private const val WING_OUTER_DIST = 60f

    /** Smooth height change of the terrain wing at a road station (no per-sample wrap jumps). */
    private fun terrainDropAt(scenery: SceneryType, side: Float, station: Float): Float =
        when (scenery) {
            SceneryType.COASTAL_CLIFFS, SceneryType.SUNSET_PALMS ->
                if (side < 0f) -8f else 11f + sin(station * 0.045f) * 3f
            SceneryType.ALPINE_PINES, SceneryType.STORMY_RIDGE, SceneryType.VOLCANO_LAVA ->
                (if (side < 0f) 8.5f else 6.5f) + sin(station * 0.040f + (if (side < 0f) 0f else 1.7f)) * 3.5f
            SceneryType.DESERT_PYRAMIDS, SceneryType.GOLDEN_DUNES ->
                4.5f + sin(station * 0.035f + (if (side < 0f) 0f else 1.3f)) * 3f
            else -> -0.4f
        }

    /** Terrain drop from the road edge at a lateral distance (matches the two wing rings). */
    private fun terrainGroundOffset(scenery: SceneryType, side: Float, station: Int, lateral: Float): Float {
        val drop = terrainDropAt(scenery, side, station.toFloat())
        val t = if (lateral <= WING_INNER_DIST) {
            lateral.coerceAtLeast(0f) / WING_INNER_DIST * 0.22f
        } else {
            0.22f + 0.78f * ((lateral - WING_INNER_DIST) / (WING_OUTER_DIST - WING_INNER_DIST)).coerceIn(0f, 1f)
        }
        return drop * t
    }

    /**
     * Emits one side of the terrain wing as two lateral rings so the mesh follows the road
     * curvature without long triangles cutting across bends. Both rings end at the same height.
     */
    private fun emitTerrainSide(
        mb: MeshBuilder,
        leftSide: Boolean,
        e0x: Float, e0y: Float, e0z: Float,
        e1x: Float, e1y: Float, e1z: Float,
        nx0: Float, nz0: Float, nx1: Float, nz1: Float,
        ux0: Float, uy0: Float, uz0: Float,
        uTile: FloatArray,
        cr: Float, cg: Float, cb: Float, mat: Float,
        drop0: Float, drop1: Float
    ) {
        val i0x = e0x + nx0 * WING_INNER_DIST
        val i0y = e0y + drop0 * 0.22f
        val i0z = e0z + nz0 * WING_INNER_DIST
        val i1x = e1x + nx1 * WING_INNER_DIST
        val i1y = e1y + drop1 * 0.22f
        val i1z = e1z + nz1 * WING_INNER_DIST
        val o0x = e0x + nx0 * WING_OUTER_DIST
        val o0y = e0y + drop0
        val o0z = e0z + nz0 * WING_OUTER_DIST
        val o1x = e1x + nx1 * WING_OUTER_DIST
        val o1y = e1y + drop1
        val o1z = e1z + nz1 * WING_OUTER_DIST
        if (leftSide) {
            emitStripQuad(mb, i0x, i0y, i0z, i1x, i1y, i1z, e1x, e1y, e1z, e0x, e0y, e0z,
                ux0, uy0, uz0, uTile[0], uTile[1], uTile[2], uTile[3], cr, cg, cb, mat)
            emitStripQuad(mb, o0x, o0y, o0z, o1x, o1y, o1z, i1x, i1y, i1z, i0x, i0y, i0z,
                ux0, uy0, uz0, uTile[0], uTile[1], uTile[2], uTile[3], cr, cg, cb, mat)
        } else {
            emitStripQuad(mb, e0x, e0y, e0z, e1x, e1y, e1z, i1x, i1y, i1z, i0x, i0y, i0z,
                ux0, uy0, uz0, uTile[0], uTile[1], uTile[2], uTile[3], cr, cg, cb, mat)
            emitStripQuad(mb, i0x, i0y, i0z, i1x, i1y, i1z, o1x, o1y, o1z, o0x, o0y, o0z,
                ux0, uy0, uz0, uTile[0], uTile[1], uTile[2], uTile[3], cr, cg, cb, mat)
        }
    }

    /**
     * Pushes a roadside placement outward until it keeps a clear gap from the road centerline
     * over the following samples, so props and landmarks never sit on or clip through the road.
     */
    private fun safeLateralDistance(
        spline: TrackSpline3D,
        s: Int,
        side: Float,
        desired: Float,
        clearance: Float
    ): Float {
        val n = spline.sampleCount
        val px = spline.posX[s]
        val pz = spline.posZ[s]
        val rx = spline.rightX[s]
        val rz = spline.rightZ[s]
        var d = desired.coerceIn(0f, 160f)
        // Check against every track sample, not only samples just ahead, so props on
        // inside corners, hairpins and overlapping loops never land on another road section.
        for (pass in 0 until 6) {
            var deficit = 0f
            val qx = px + rx * (side * d)
            val qz = pz + rz * (side * d)
            for (j in 0 until n) {
                val dx = qx - spline.posX[j]
                val dz = qz - spline.posZ[j]
                val dist = sqrt(dx * dx + dz * dz)
                val need = spline.halfWidth[j] + clearance
                if (dist < need) {
                    val def = need - dist
                    if (def > deficit) deficit = def
                }
            }
            if (deficit <= 0.05f) break
            d = (d + deficit + 0.5f).coerceAtMost(160f)
        }
        return d
    }

    private fun emitTunnelShell(
        mb: MeshBuilder,
        s: Int,
        isEntry: Boolean,
        isExit: Boolean,
        scenery: SceneryType,
        hcR: Float, hcG: Float, hcB: Float,
        l0x: Float, l0y: Float, l0z: Float, l1x: Float, l1y: Float, l1z: Float,
        r0x: Float, r0y: Float, r0z: Float, r1x: Float, r1y: Float, r1z: Float,
        rx0: Float, ry0: Float, rz0: Float, rx1: Float, ry1: Float, rz1: Float,
        ux0: Float, uy0: Float, uz0: Float, ux1: Float, uy1: Float, uz1: Float,
        fx: Float, fy: Float, fz: Float,
        outerSpan: Float
    ) {
        val h = 7.6f
        val roofInset = 2.6f
        val uv = TILE_TUNNEL
        val isCyber = scenery == SceneryType.CYBER_TUNNEL || scenery == SceneryType.GALAXY_STARS || scenery == SceneryType.NEON_GRID
        val wr = if (isCyber) 0.22f else 0.38f
        val wg = if (isCyber) 0.24f else 0.39f
        val wb = if (isCyber) 0.46f else 0.42f

        // Left wall
        mb.addQuad(
            l0x, l0y, l0z, uv[0], uv[3],
            l0x + rx0 * roofInset + ux0 * h, l0y + ry0 * roofInset + uy0 * h, l0z + rz0 * roofInset + uz0 * h, uv[0], uv[1],
            l1x + rx1 * roofInset + ux1 * h, l1y + ry1 * roofInset + uy1 * h, l1z + rz1 * roofInset + uz1 * h, uv[2], uv[1],
            l1x, l1y, l1z, uv[2], uv[3],
            rx0, ry0, rz0, wr, wg, wb, 0.35f
        )
        // Right wall
        mb.addQuad(
            r1x, r1y, r1z, uv[0], uv[3],
            r1x - rx1 * roofInset + ux1 * h, r1y - ry1 * roofInset + uy1 * h, r1z - rz1 * roofInset + uz1 * h, uv[0], uv[1],
            r0x - rx0 * roofInset + ux0 * h, r0y - ry0 * roofInset + uy0 * h, r0z - rz0 * roofInset + uz0 * h, uv[2], uv[1],
            r0x, r0y, r0z, uv[2], uv[3],
            -rx0, -ry0, -rz0, wr, wg, wb, 0.35f
        )
        // Ceiling
        mb.addQuad(
            l0x + rx0 * roofInset + ux0 * h, l0y + ry0 * roofInset + uy0 * h, l0z + rz0 * roofInset + uz0 * h, uv[0], uv[1],
            r0x - rx0 * roofInset + ux0 * h, r0y - ry0 * roofInset + uy0 * h, r0z - rz0 * roofInset + uz0 * h, uv[2], uv[1],
            r1x - rx1 * roofInset + ux1 * h, r1y - ry1 * roofInset + uy1 * h, r1z - rz1 * roofInset + uz1 * h, uv[2], uv[3],
            l1x + rx1 * roofInset + ux1 * h, l1y + ry1 * roofInset + uy1 * h, l1z + rz1 * roofInset + uz1 * h, uv[0], uv[3],
            -ux0, -uy0, -uz0, wr * 0.85f, wg * 0.85f, wb * 0.85f, 0.35f
        )

        // Sculpted Entry/Exit Portals + Interior Steel/Neon Support Ribs every 5 segments
        if (isEntry || isExit || s % 5 == 0) {
            val midX = (l0x + r0x) * 0.5f
            val midY = (l0y + r0y) * 0.5f
            val midZ = (l0z + r0z) * 0.5f
            val beamColR = if (isCyber || isEntry || isExit) hcR else 0.72f
            val beamColG = if (isCyber || isEntry || isExit) hcG else 0.76f
            val beamColB = if (isCyber || isEntry || isExit) hcB else 0.82f
            val beamMat = if (isCyber || isEntry || isExit) 1.12f else 0.55f

            mb.addOrientedBox(
                midX + ux0 * (h + 0.35f), midY + uy0 * (h + 0.35f), midZ + uz0 * (h + 0.35f),
                rx0, ry0, rz0, ux0, uy0, uz0, fx, fy, fz,
                (outerSpan - roofInset + 0.6f).coerceAtLeast(3f),
                if (isEntry || isExit) 0.95f else 0.28f,
                if (isEntry || isExit) 1.25f else 0.35f,
                beamColR, beamColG, beamColB, beamMat,
                TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3]
            )
        }

        // Glowing overhead light fixture every 3 segments inside tunnel
        if (s % 3 == 0) {
            val lu = TILE_SOLID
            val hcX = (l0x + r0x) * 0.5f + ux0 * (h - 0.10f)
            val hcY = (l0y + r0y) * 0.5f + uy0 * (h - 0.10f)
            val hcZ = (l0z + r0z) * 0.5f + uz0 * (h - 0.10f)
            val sxIdx = TILE_STEEL
            mb.addOrientedBox(
                hcX, hcY, hcZ,
                rx0, ry0, rz0, ux0, uy0, uz0, fx, fy, fz,
                2.35f, 0.22f, 1.55f,
                0.11f, 0.13f, 0.17f, 0.55f,
                sxIdx[0], sxIdx[1], sxIdx[2], sxIdx[3]
            )
            val lx0 = (l0x + r0x) * 0.5f - rx0 * 1.05f + ux0 * (h - 0.36f)
            val ly0 = (l0y + r0y) * 0.5f - ry0 * 1.05f + uy0 * (h - 0.36f)
            val lz0 = (l0z + r0z) * 0.5f - rz0 * 1.05f + uz0 * (h - 0.36f)
            val rxp0 = (l0x + r0x) * 0.5f + rx0 * 1.05f + ux0 * (h - 0.36f)
            val ryp0 = (l0y + r0y) * 0.5f + ry0 * 1.05f + uy0 * (h - 0.36f)
            val rzp0 = (l0z + r0z) * 0.5f + rz0 * 1.05f + uz0 * (h - 0.36f)

            val lx1 = (l1x + r1x) * 0.5f - rx1 * 1.05f + ux1 * (h - 0.36f)
            val ly1 = (l1y + r1y) * 0.5f - ry1 * 1.05f + uy1 * (h - 0.36f)
            val lz1 = (l1z + r1z) * 0.5f - rz1 * 1.05f + uz1 * (h - 0.36f)
            val rxp1 = (l1x + r1x) * 0.5f + rx1 * 1.05f + ux1 * (h - 0.36f)
            val ryp1 = (l1y + r1y) * 0.5f + ry1 * 1.05f + uy1 * (h - 0.36f)
            val rzp1 = (l1z + r1z) * 0.5f + rz1 * 1.05f + uz1 * (h - 0.36f)

            mb.addQuad(
                lx0, ly0, lz0, lu[0], lu[1],
                rxp0, ryp0, rzp0, lu[2], lu[1],
                rxp1, ryp1, rzp1, lu[2], lu[3],
                lx1, ly1, lz1, lu[0], lu[3],
                -ux0, -uy0, -uz0,
                if (isCyber) hcR * 0.85f else 1f,
                if (isCyber) hcG * 0.85f else 0.82f,
                if (isCyber) hcB * 0.85f else 0.56f,
                1.18f
            )
        }
    }

    private fun emitStartGantry(
        mb: MeshBuilder,
        px: Float, py: Float, pz: Float,
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float,
        outerHalfSpan: Float,
        hcR: Float, hcG: Float, hcB: Float
    ) {
        val uvSteel = TILE_STEEL
        val uvBanner = TILE_FINISH
        val pillarH = 7.4f
        val span = outerHalfSpan + 0.8f

        mb.addOrientedBox(
            px - rx * span + ux * (pillarH * 0.5f),
            py - ry * span + uy * (pillarH * 0.5f),
            pz - rz * span + uz * (pillarH * 0.5f),
            rx, ry, rz, ux, uy, uz, fx, fy, fz,
            0.75f, pillarH * 0.5f, 0.9f,
            0.85f, 0.88f, 0.92f, 0.6f,
            uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
        )
        mb.addOrientedBox(
            px + rx * span + ux * (pillarH * 0.5f),
            py + ry * span + uy * (pillarH * 0.5f),
            pz + rz * span + uz * (pillarH * 0.5f),
            rx, ry, rz, ux, uy, uz, fx, fy, fz,
            0.75f, pillarH * 0.5f, 0.9f,
            0.85f, 0.88f, 0.92f, 0.6f,
            uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
        )
        mb.addOrientedBox(
            px + ux * (pillarH - 0.8f),
            py + uy * (pillarH - 0.8f),
            pz + uz * (pillarH - 0.8f),
            rx, ry, rz, ux, uy, uz, fx, fy, fz,
            span + 0.8f, 1.15f, 0.7f,
            1f, 1f, 1f, 0.5f,
            uvBanner[0], uvBanner[1], uvBanner[2], uvBanner[3]
        )
        val uvSolid = TILE_SOLID
        mb.addOrientedBox(
            px + ux * (pillarH - 2.1f),
            py + uy * (pillarH - 2.1f),
            pz + uz * (pillarH - 2.1f),
            rx, ry, rz, ux, uy, uz, fx, fy, fz,
            4.6f, 0.28f, 0.78f,
            hcR, hcG, hcB, 1.85f,
            uvSolid[0], uvSolid[1], uvSolid[2], uvSolid[3]
        )
    }

    /**
     * Trackside dressing layer tuned by quality profile:
     *  - every profile: sparse low-cost marker posts;
     *  - BALANCED: adds ad hoardings and reflective corner boards;
     *  - QUALITY: adds tyre stacks, marshal posts with flags and pit-wall banners.
     */
    private fun emitRoadsideDressing(
        mb: MeshBuilder,
        spline: TrackSpline3D,
        s: Int,
        detailLevel: Int,
        px: Float, py: Float, pz: Float,
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float,
        outerOffset: Float,
        hcR: Float, hcG: Float, hcB: Float
    ) {
        if (s < START_STRAIGHT_CLEAR_SAMPLES) return
        val uvSteel = TILE_STEEL
        val uvSolid = TILE_SOLID
        val uvBanner = TILE_FINISH
        // Marker bollards: cheap silhouette cues even on the lowest profile
        val markerStep = if (detailLevel == 0) 18 else 12
        if (s % markerStep == 0) {
            val side = if ((s / markerStep) % 2 == 0) 1f else -1f
            val dist = safeLateralDistance(spline, s, side, outerOffset + 0.42f, 0.9f)
            val bx = px + rx * (side * dist) + ux * 0.55f
            val by = py + ry * (side * dist) + uy * 0.55f
            val bz = pz + rz * (side * dist) + uz * 0.55f
            mb.addOrientedBox(
                bx, by, bz,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                0.10f, 0.55f, 0.13f,
                0.92f, 0.94f, 0.98f, if (detailLevel == 0) 0.35f else 0.55f,
                uvSolid[0], uvSolid[1], uvSolid[2], uvSolid[3]
            )
            mb.addOrientedBox(
                bx, by + 0.50f, bz,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                0.115f, 0.10f, 0.14f,
                1f, 0.32f, 0.14f, 1.35f,
                uvSolid[0], uvSolid[1], uvSolid[2], uvSolid[3]
            )
        }
        // Advertising hoardings along the barrier on balanced and quality profiles
        val adStep = if (detailLevel == 2) 8 else 12
        if (detailLevel >= 1 && s % adStep == 0) {
            val side = if ((s / adStep) % 2 == 0) -1f else 1f
            val dist = safeLateralDistance(spline, s, side, outerOffset + 0.34f, 2.6f)
            val bx = px + rx * (side * dist) + ux * 1.05f
            val by = py + ry * (side * dist) + uy * 1.05f
            val bz = pz + rz * (side * dist) + uz * 1.05f
            val pulse = ((s / adStep) % 3) * 0.25f
            mb.addOrientedBox(
                bx, by, bz,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                0.09f, 0.60f, 2.40f,
                hcR * 0.65f + 0.25f, hcG * 0.65f + 0.20f + pulse * 0.2f, hcB * 0.65f + 0.30f, 0.55f,
                uvBanner[0], uvBanner[1], uvBanner[2], uvBanner[3]
            )
            for (fSign in floatArrayOf(-1f, 1f)) {
                mb.addOrientedBox(
                    bx + fx * (fSign * 2.0f),
                    by, bz,
                    rx, ry, rz, ux, uy, uz, fx, fy, fz,
                    0.11f, 0.72f, 0.08f,
                    0.25f, 0.27f, 0.31f, 0.3f,
                    uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
                )
            }
        }
        if (detailLevel < 2) return
        // Tyre stacks and cable reels tucked behind the barrier on high quality
        if (s % 10 == 2) {
            val side = if ((s / 10) % 2 == 0) 1f else -1f
            val dist = safeLateralDistance(spline, s, side, outerOffset + 1.55f, 1.0f)
            val bx = px + rx * (side * dist) + ux * 0.25f
            val by = py + ry * (side * dist) + uy * 0.25f
            val bz = pz + rz * (side * dist) + uz * 0.25f
            for (k in 0..2) {
                mb.addOrientedBox(
                    bx, by + 0.18f + k * 0.34f, bz,
                    rx, ry, rz, ux, uy, uz, fx, fy, fz,
                    0.46f, 0.16f, 0.46f,
                    0.055f, 0.058f, 0.066f, 0.25f,
                    uvSolid[0], uvSolid[1], uvSolid[2], uvSolid[3]
                )
                if (k == 2) {
                    mb.addOrientedBox(
                        bx, by + 0.18f + k * 0.34f, bz,
                        rx, ry, rz, ux, uy, uz, fx, fy, fz,
                        0.30f, 0.17f, 0.30f,
                        hcR, hcG, hcB, 1.15f,
                        uvSolid[0], uvSolid[1], uvSolid[2], uvSolid[3]
                    )
                }
            }
        }
        // Marshal post with flag every 24 samples
        if (s % 24 == 6) {
            val side = if ((s / 24) % 2 == 0) -1f else 1f
            val dist = safeLateralDistance(spline, s, side, outerOffset + 2.4f, 1.0f)
            val bx = px + rx * (side * dist) + ux * 1.4f
            val by = py + ry * (side * dist) + uy * 1.4f
            val bz = pz + rz * (side * dist) + uz * 1.4f
            mb.addOrientedBox(
                bx, by + 1.4f, bz,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                0.08f, 1.4f, 0.08f,
                0.85f, 0.87f, 0.92f, 0.55f,
                uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
            )
            mb.addOrientedBox(
                bx + fx * 0.55f, by + 2.35f, bz,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                0.05f, 0.38f, 0.55f,
                1.0f, 0.78f, 0.10f, 1.10f,
                uvSolid[0], uvSolid[1], uvSolid[2], uvSolid[3]
            )
        }
    }

    /**
     * Large per-theme set pieces (18-60 m tall) placed every ~42 spline samples.
     * They give each circuit a distinct silhouette from the chase camera while
     * costing only a handful of boxes/cones per chunk.
     */
    private fun emitSignatureLandmark(
        mb: MeshBuilder,
        spline: TrackSpline3D,
        scenery: SceneryType,
        isNight: Boolean,
        s: Int,
        px: Float, py: Float, pz: Float,
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float,
        outerOffset: Float,
        hcR: Float, hcG: Float, hcB: Float,
        gcR: Float, gcG: Float, gcB: Float
    ) {
        val phase = (s / 42) % 3
        val side = if ((s / 42) % 2 == 0) 1f else -1f
        val rawDist = outerOffset + 27f + phase * 7f
        val dist = safeLateralDistance(spline, s, side, rawDist, 14f)
        val bx = px + rx * (side * dist)
        val by = py + ry * (side * dist) + terrainGroundOffset(scenery, side, s, dist - outerOffset)
        val bz = pz + rz * (side * dist)
        val glow = if (isNight) 1.55f else 0.75f
        val sb = TILE_SOLID
        val st = TILE_STEEL
        val rk = TILE_ROCK

        when (scenery) {
            SceneryType.CITY_SKYSCRAPERS, SceneryType.TOKYO_SIGNS, SceneryType.CYBER_TUNNEL -> {
                if (phase == 0) {
                    // Observation / broadcast needle tower
                    mb.addBox(bx, by + 22f, bz, 2.6f, 22f, 2.6f, 0.34f, 0.38f, 0.46f, 0.35f, TILE_BUILDING[0], TILE_BUILDING[1], TILE_BUILDING[2], TILE_BUILDING[3])
                    mb.addBox(bx, by + 47f, bz, 4.4f, 3.2f, 4.4f, hcR * 0.6f + 0.25f, hcG * 0.6f + 0.25f, hcB * 0.6f + 0.28f, glow, TILE_BUILDING[0], TILE_BUILDING[1], TILE_BUILDING[2], TILE_BUILDING[3])
                    mb.addBox(bx, by + 52f, bz, 2.2f, 1.8f, 2.2f, 0.22f, 0.25f, 0.32f, 0.3f, TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3])
                    mb.addCone(bx, by + 53.5f, bz, 0.85f, 0.05f, 14f, 6, hcR + 0.2f, hcG + 0.2f, hcB + 0.2f, 1.55f)
                } else {
                    val h = 40f + phase * 14f
                    val w = 5.0f + phase * 1.2f
                    mb.addBox(bx, by + h * 0.5f, bz, w, h * 0.5f, w, 0.22f, 0.26f, 0.34f, 0.3f, TILE_BUILDING[0], TILE_BUILDING[1], TILE_BUILDING[2], TILE_BUILDING[3])
                    mb.addBox(bx, by + h * 0.5f, bz, w * 0.62f, h * 0.5f + 4f, w * 0.62f, 0.30f, 0.35f, 0.44f, 0.35f, TILE_BUILDING[0], TILE_BUILDING[1], TILE_BUILDING[2], TILE_BUILDING[3])
                    mb.addBox(bx, by + h + 5f, bz, 0.35f, 6f, 0.35f, hcR, hcG, hcB, glow, sb[0], sb[1], sb[2], sb[3])
                    mb.addBox(bx, by + h * 0.75f, bz, w + 0.15f, 0.35f, w + 0.15f, hcR, hcG, hcB, glow, sb[0], sb[1], sb[2], sb[3])
                }
            }
            SceneryType.NEON_GRID, SceneryType.RETRO_SYNTHWAVE -> {
                // Giant neon arch spanning over the road
                val halfSpan = outerOffset + 2.4f
                val archH = 11.5f + phase * 1.5f
                for (sgn in floatArrayOf(-1f, 1f)) {
                    val ax = px + rx * (sgn * halfSpan) + ux * (archH * 0.5f)
                    val ay = py + ry * (sgn * halfSpan) + uy * (archH * 0.5f)
                    val az = pz + rz * (sgn * halfSpan) + uz * (archH * 0.5f)
                    mb.addOrientedBox(ax, ay, az, rx, ry, rz, ux, uy, uz, fx, fy, fz, 0.42f, archH * 0.5f, 0.42f, 0.14f, 0.16f, 0.24f, 0.3f, st[0], st[1], st[2], st[3])
                    mb.addOrientedBox(ax, ay, az, rx, ry, rz, ux, uy, uz, fx, fy, fz, 0.16f, archH * 0.5f - 0.4f, 0.16f, hcR, hcG, hcB, 1.6f, sb[0], sb[1], sb[2], sb[3])
                }
                mb.addOrientedBox(px + ux * archH, py + uy * archH, pz + uz * archH, rx, ry, rz, ux, uy, uz, fx, fy, fz, halfSpan + 0.5f, 0.55f, 0.5f, 0.16f, 0.18f, 0.26f, 0.3f, st[0], st[1], st[2], st[3])
                mb.addOrientedBox(px + ux * (archH - 0.55f), py + uy * (archH - 0.55f), pz + uz * (archH - 0.55f), rx, ry, rz, ux, uy, uz, fx, fy, fz, halfSpan, 0.16f, 0.16f, hcR + 0.1f, hcG + 0.1f, hcB + 0.1f, 1.85f, sb[0], sb[1], sb[2], sb[3])
            }
            SceneryType.STORMY_RIDGE -> {
                val h = 20f + phase * 6f
                mb.addCone(bx, by - 1f, bz, 9f, 1.0f, h, 5, 0.24f, 0.27f, 0.34f, 0.06f, rk[0], rk[1], rk[2], rk[3], 0.44f, 0.48f, 0.58f)
                mb.addCone(bx + rx * 8f, by - 1f, bz + rz * 8f, 5.5f, 0.6f, h * 0.6f, 5, 0.20f, 0.23f, 0.30f, 0.06f, rk[0], rk[1], rk[2], rk[3], 0.40f, 0.44f, 0.54f)
                mb.addBox(bx, by + h + 5f, bz, 0.3f, 5.5f, 0.3f, hcR + 0.3f, hcG + 0.3f, hcB + 0.3f, glow, sb[0], sb[1], sb[2], sb[3])
                mb.addEllipsoid(bx, by + h + 10.6f, bz, 0.9f, 0.9f, 0.9f, 1f, 0.94f, 0.62f, 1.9f, 6, 4)
            }
            SceneryType.DESERT_PYRAMIDS, SceneryType.GOLDEN_DUNES -> {
                val baseH = if (phase == 0) 26f else 18f
                val baseW = baseH * 1.25f
                mb.addPyramid(bx, by - 0.5f, bz, baseW, baseH, 0.80f + gcR * 0.08f, 0.68f + gcG * 0.08f, 0.46f + gcB * 0.06f, 0.10f)
                mb.addBox(bx, by + baseH * 0.5f, bz, 0.35f, 0.35f, 0.35f, 1f, 0.95f, 0.75f, glow, sb[0], sb[1], sb[2], sb[3])
                if (phase != 0) {
                    mb.addBox(bx + rx * 9f, by + 8f, bz + rz * 9f, 1.1f, 8f, 1.1f, 0.76f, 0.62f, 0.40f, 0.1f, rk[0], rk[1], rk[2], rk[3])
                    mb.addPyramid(bx + rx * 9f, by + 15.5f, bz + rz * 9f, 1.2f, 2.0f, hcR, hcG, hcB, glow)
                }
            }
            SceneryType.ARCTIC_GLACIERS -> {
                val h = 16f + phase * 5f
                mb.addCone(bx, by - 0.5f, bz, 7.5f, 1.4f, h, 6, 0.72f, 0.84f, 0.94f, 0.22f, TILE_ICE[0], TILE_ICE[1], TILE_ICE[2], TILE_ICE[3], 0.94f, 0.97f, 1.0f)
                mb.addCone(bx + rx * 6f, by - 0.5f, bz + rz * 6f, 4.2f, 0.8f, h * 0.62f, 5, 0.62f, 0.78f, 0.92f, 0.25f, TILE_ICE[0], TILE_ICE[1], TILE_ICE[2], TILE_ICE[3], 0.9f, 0.96f, 1.0f)
                if (phase == 0) {
                    for (sgn in floatArrayOf(-1f, 1f)) {
                        val ax = px + rx * (sgn * (outerOffset + 1.4f)) + ux * 5.5f
                        val ay = py + ry * (sgn * (outerOffset + 1.4f)) + uy * 5.5f
                        val az = pz + rz * (sgn * (outerOffset + 1.4f)) + uz * 5.5f
                        mb.addOrientedBox(ax, ay, az, rx, ry, rz, ux, uy, uz, fx, fy, fz, 0.9f, 5.5f, 0.7f, 0.66f, 0.84f, 0.96f, glow, TILE_ICE[0], TILE_ICE[1], TILE_ICE[2], TILE_ICE[3])
                    }
                }
            }
            SceneryType.ALPINE_PINES -> {
                val h = 24f + phase * 6f
                mb.addCone(bx, by - 0.5f, bz, 14f, 1.6f, h, 7, 0.32f, 0.38f, 0.42f, 0.08f, TILE_ROCK[0], TILE_ROCK[1], TILE_ROCK[2], TILE_ROCK[3], 0.92f, 0.95f, 0.98f)
                mb.addCone(bx + rx * 11f, by - 0.5f, bz + rz * 11f, 8.5f, 1.0f, h * 0.7f, 6, 0.28f, 0.34f, 0.38f, 0.08f, rk[0], rk[1], rk[2], rk[3], 0.88f, 0.92f, 0.96f)
            }
            SceneryType.SUNSET_PALMS, SceneryType.COASTAL_CLIFFS -> {
                if (phase == 0) {
                    // Tall striped lighthouse
                    val lx = bx; val lz = bz
                    mb.addCone(lx, by - 0.5f, lz, 3.0f, 2.1f, 16f, 8, 0.94f, 0.92f, 0.86f, 0.2f)
                    mb.addCone(lx, by + 5f, lz, 2.75f, 2.45f, 3.0f, 8, 0.82f, 0.18f, 0.20f, 0.2f)
                    mb.addCone(lx, by + 10.5f, lz, 2.4f, 2.2f, 3.0f, 8, 0.82f, 0.18f, 0.20f, 0.2f)
                    mb.addCone(lx, by + 15.5f, lz, 2.6f, 1.8f, 2.2f, 8, 1.0f, 0.86f, 0.45f, 1.85f)
                    mb.addCone(lx, by + 17.6f, lz, 2.0f, 0.1f, 3.0f, 8, 0.30f, 0.16f, 0.16f, 0.2f)
                } else {
                    // Tall palm cluster
                    val th = 13f + phase * 3f
                    mb.addCone(bx, by, bz, 0.45f, 0.28f, th, 6, 0.42f, 0.30f, 0.18f, 0.05f)
                    for (k in 0 until 6) {
                        val ang = k * (Math.PI.toFloat() * 2f / 6f)
                        mb.addEllipsoid(bx + cos(ang) * 2.4f, by + th, bz + sin(ang) * 2.4f, 3.0f, 0.32f, 0.7f, 0.16f, 0.48f, 0.20f, 0.08f, 5, 3)
                    }
                }
            }
            SceneryType.VOLCANO_LAVA -> {
                val h = 26f + phase * 8f
                mb.addCone(bx, by - 1f, bz, 17f, 3.2f, h, 9, 0.20f, 0.16f, 0.16f, 0.06f, rk[0], rk[1], rk[2], rk[3], 0.42f, 0.22f, 0.16f)
                mb.addCone(bx, by + h - 0.6f, bz, 3.2f, 2.4f, 1.2f, 8, 1.0f, 0.42f, 0.10f, 2.0f)
                mb.addBox(bx, by + h + 5f, bz, 1.2f, 5f, 1.2f, 0.55f, 0.20f, 0.12f, 1.3f, sb[0], sb[1], sb[2], sb[3])
            }
            SceneryType.GALAXY_STARS -> {
                // Ringed planet + star gate
                mb.addEllipsoid(bx, by + 27f, bz, 9f, 9f, 9f, 0.66f, 0.50f, 0.90f, 0.35f, 12, 7, 0f, 0f, 1f, 1f, 0.36f, 0.28f, 0.68f)
                mb.addEllipsoid(bx, by + 27f, bz, 15f, 0.45f, 15f, 0.94f, 0.82f, 0.58f, glow, 12, 3)
                for (sgn in floatArrayOf(-1f, 1f)) {
                    val ax = px + rx * (sgn * (outerOffset + 1.6f)) + ux * 7f
                    val ay = py + ry * (sgn * (outerOffset + 1.6f)) + uy * 7f
                    val az = pz + rz * (sgn * (outerOffset + 1.6f)) + uz * 7f
                    mb.addOrientedBox(ax, ay, az, rx, ry, rz, ux, uy, uz, fx, fy, fz, 0.5f, 7f, 0.5f, 0.45f, 0.34f, 0.82f, 1.2f, sb[0], sb[1], sb[2], sb[3])
                }
                mb.addOrientedBox(px + ux * 14f, py + uy * 14f, pz + uz * 14f, rx, ry, rz, ux, uy, uz, fx, fy, fz, outerOffset + 2f, 0.55f, 0.55f, hcR, hcG, hcB, 1.7f, sb[0], sb[1], sb[2], sb[3])
            }
            SceneryType.EMERALD_WINDMILLS -> {
                val h = 22f + phase * 4f
                mb.addCone(bx, by - 0.5f, bz, 1.6f, 0.85f, h, 8, 0.92f, 0.93f, 0.90f, 0.2f)
                val hubY = by + h
                mb.addBox(bx, hubY, bz, 1.1f, 1.1f, 1.4f, 0.30f, 0.28f, 0.26f, 0.2f, st[0], st[1], st[2], st[3])
                val hubAng = (s % 360) * 0.04f
                for (k in 0 until 3) {
                    val ang = hubAng + k * 2.094f
                    mb.addBox(bx + cos(ang) * 5.5f, hubY + sin(ang) * 5.5f, bz + 1.2f, 5.2f, 0.38f, 0.16f, 0.96f, 0.97f, 0.94f, 0.85f, sb[0], sb[1], sb[2], sb[3])
                }
            }
            else -> {
                // Tropical / lakeside watchtower or rock stack
                val h = 14f + phase * 4f
                mb.addCone(bx, by - 0.5f, bz, 5.0f, 2.2f, h, 7, 0.48f, 0.44f, 0.38f, 0.08f, rk[0], rk[1], rk[2], rk[3], 0.62f, 0.60f, 0.52f)
                mb.addBox(bx, by + h + 1.3f, bz, 2.8f, 0.5f, 2.8f, hcR * 0.7f + 0.2f, hcG * 0.7f + 0.2f, hcB * 0.7f + 0.2f, glow, sb[0], sb[1], sb[2], sb[3])
                mb.addCone(bx, by + h + 1.7f, bz, 3.4f, 0.2f, 2.6f, 6, 0.72f, 0.28f, 0.20f, 0.2f)
            }
        }
    }

    private fun emitSceneryPropsForSample(
        mb: MeshBuilder,
        spline: TrackSpline3D,
        s: Int,
        scenery: SceneryType,
        isNight: Boolean,
        detailLevel: Int,
        px: Float, py: Float, pz: Float,
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float,
        outerOffset: Float,
        hasGrandstand: Boolean,
        inTunnel: Boolean,
        inBridge: Boolean,
        hcR: Float, hcG: Float, hcB: Float,
        gc1R: Float, gc1G: Float, gc1B: Float
    ) {
        if (inTunnel) return
        if (s < START_STRAIGHT_CLEAR_SAMPLES) return

        // Grandstands on designated start/pit straight sectors
        val grandstandStep = when (detailLevel) { 0 -> 18; 1 -> 10; else -> 6 }
        if (hasGrandstand && s % grandstandStep == 0) {
            val uvGs = TILE_GRANDSTAND
            val side = if ((s / 6) % 2 == 0) -1f else 1f
            val dist = safeLateralDistance(spline, s, side, outerOffset + 6.5f, 3.5f)
            val gsR = (0.58f + hcR * 0.30f) * 0.72f
            val gsG = (0.58f + hcG * 0.30f) * 0.72f
            val gsB = (0.60f + hcB * 0.30f) * 0.74f
            mb.addOrientedBox(
                px + rx * (side * dist) + ux * 3.8f,
                py + ry * (side * dist) + uy * 3.8f,
                pz + rz * (side * dist) + uz * 3.8f,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                3.4f, 3.8f, 9.5f,
                gsR, gsG, gsB, 0.25f,
                uvGs[0], uvGs[1], uvGs[2], uvGs[3]
            )
            mb.addOrientedBox(
                px + rx * (side * (dist - 0.8f)) + ux * 8.1f,
                py + ry * (side * (dist - 0.8f)) + uy * 8.1f,
                pz + rz * (side * (dist - 0.8f)) + uz * 8.1f,
                rx, ry, rz, ux, uy, uz, fx, fy, fz,
                4.2f, 0.35f, 9.8f,
                hcR * 0.85f + 0.10f, hcG * 0.85f + 0.10f, hcB * 0.85f + 0.10f, 0.4f,
                TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
            )
            if (detailLevel >= 1) {
                // Tiered seating steps give the stand a readable raked silhouette
                val tiers = if (detailLevel == 2) 3 else 2
                for (tier in 0 until tiers) {
                    val tx = px + rx * (side * (dist - 1.7f - tier * 1.1f)) + ux * (4.6f + tier * 1.25f)
                    val ty = py + ry * (side * (dist - 1.7f - tier * 1.1f)) + uy * (4.6f + tier * 1.25f)
                    val tz = pz + rz * (side * (dist - 1.7f - tier * 1.1f)) + uz * (4.6f + tier * 1.25f)
                    mb.addOrientedBox(
                        tx, ty, tz,
                        rx, ry, rz, ux, uy, uz, fx, fy, fz,
                        0.55f, 0.16f, 9.2f,
                        0.70f + tier * 0.05f, 0.72f + tier * 0.05f, 0.76f + tier * 0.05f, 0.15f,
                        TILE_GRANDSTAND[0], TILE_GRANDSTAND[1], TILE_GRANDSTAND[2], TILE_GRANDSTAND[3]
                    )
                }
            }
            if (detailLevel == 2) {
                // Cantilever canopy roof, fascia beam and two accent flag poles
                val roofDist = dist - 3.4f
                val rxw = px + rx * (side * roofDist) + ux * 9.35f
                val ryw = py + ry * (side * roofDist) + uy * 9.35f
                val rzw = pz + rz * (side * roofDist) + uz * 9.35f
                mb.addOrientedBox(
                    rxw, ryw, rzw,
                    rx, ry, rz, ux, uy, uz, fx, fy, fz,
                    4.4f, 0.16f, 9.9f,
                    hcR * 0.70f + 0.20f, hcG * 0.70f + 0.20f, hcB * 0.70f + 0.20f, 0.55f,
                    TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3]
                )
                for (fSign in floatArrayOf(-1f, 1f)) {
                    mb.addOrientedBox(
                        rxw + fx * (fSign * 9.7f), ryw + fy * (fSign * 9.7f), rzw + fz * (fSign * 9.7f),
                        rx, ry, rz, ux, uy, uz, fx, fy, fz,
                        0.14f, 1.1f, 0.14f,
                        hcR, hcG, hcB, 1.55f,
                        TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
                    )
                }
            }
        }

        // Light poles on night or urban circuits (bridge lamps handled in emitBridgeDeck)
        val poleStep = when (detailLevel) { 0 -> 10; 1 -> 7; else -> 5 }
        if (!inBridge && (isNight || scenery == SceneryType.CITY_SKYSCRAPERS || scenery == SceneryType.SUNSET_PALMS) && s % poleStep == 0) {
            val side = if ((s / poleStep) % 2 == 0) -1f else 1f
            val dist = safeLateralDistance(spline, s, side, outerOffset + 0.65f, 1.0f)
            val poleX = px + rx * (side * dist)
            val poleY = py + ry * (side * dist)
            val poleZ = pz + rz * (side * dist)
            mb.addBox(
                poleX, poleY + 3.4f, poleZ,
                0.15f, 3.4f, 0.15f,
                0.55f, 0.58f, 0.64f, 0.6f,
                TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3]
            )
            mb.addBox(
                poleX - rx * (side * 0.85f), poleY + 6.7f, poleZ - rz * (side * 0.85f),
                0.55f, 0.13f, 0.26f,
                0.94f, 0.80f, 0.52f, 1.10f,
                TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
            )
        }

        if (!inBridge) emitRoadsideDressing(
            mb, spline, s, detailLevel,
            px, py, pz, rx, ry, rz, ux, uy, uz, fx, fy, fz,
            outerOffset, hcR, hcG, hcB
        )

        val propStep = when (detailLevel) { 0 -> 8; 1 -> 5; else -> 3 }
        if (inBridge || s % propStep != 0) return

        val side = if ((s / propStep) % 2 == 0) 1f else -1f
        val hash = ((s * 73 + 19) % 100) / 100f
        val rawDist = outerOffset + 8.0f + hash * 17f
        val dist = safeLateralDistance(spline, s, side, rawDist, 4.5f)
        val bx = px + rx * (side * dist)
        val by = py + ry * (side * dist) + terrainGroundOffset(scenery, side, s, dist - outerOffset)
        val bz = pz + rz * (side * dist)

        when (scenery) {
            SceneryType.CITY_SKYSCRAPERS -> {
                val h = 18f + hash * 34f
                val w = 5.4f + (s % 3) * 1.8f
                val uv = TILE_BUILDING
                mb.addBox(
                    bx, by + h * 0.5f, bz,
                    w, h * 0.5f, w,
                    0.72f + hash * 0.2f, 0.78f + hash * 0.18f, 0.90f, 0.65f,
                    uv[0], uv[1], uv[2], uv[3]
                )
                // Stepped upper crown + beacon spire on tall towers
                if (s % 8 == 0) {
                    mb.addBox(
                        bx, by + h + 4.0f, bz,
                        w * 0.62f, 4.0f, w * 0.62f,
                        0.82f, 0.88f, 0.96f, 0.75f,
                        uv[0], uv[1], uv[2], uv[3]
                    )
                    mb.addBox(
                        bx, by + h + 8.6f, bz,
                        0.45f, 0.6f, 0.45f,
                        hcR, hcG, hcB, 1.85f,
                        TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
                    )
                }
            }
            SceneryType.TOKYO_SIGNS -> {
                val h = 16f + hash * 30f
                val w = 4.8f + (s % 3) * 1.5f
                val uvB = TILE_BUILDING
                mb.addBox(
                    bx, by + h * 0.5f, bz,
                    w, h * 0.5f, w,
                    0.55f, 0.60f, 0.80f, 0.65f,
                    uvB[0], uvB[1], uvB[2], uvB[3]
                )
                if (s % 8 == 0) {
                    val signDist = safeLateralDistance(spline, s, side, outerOffset + 3.8f, 2.6f)
                    val sx = px + rx * (side * signDist)
                    val sy = py + ry * (side * signDist)
                    val sz = pz + rz * (side * signDist)
                    val uvN = TILE_NEON_SIGN
                    mb.addBox(
                        sx, sy + 6.5f, sz,
                        1.1f, 4.8f, 1.9f,
                        1f, 0.35f + hash * 0.5f, 0.85f, 1.80f,
                        uvN[0], uvN[1], uvN[2], uvN[3]
                    )
                }
            }
            SceneryType.NEON_GRID, SceneryType.RETRO_SYNTHWAVE -> {
                val uvS = TILE_SYNTH
                if (s % 12 == 0) {
                    val span = outerOffset + 1.2f
                    val uvSol = TILE_SOLID
                    mb.addOrientedBox(
                        px - rx * span + ux * 4.5f, py - ry * span + uy * 4.5f, pz - rz * span + uz * 4.5f,
                        rx, ry, rz, ux, uy, uz, fx, fy, fz,
                        0.45f, 4.5f, 0.45f,
                        hcR, hcG, hcB, 1.8f, uvSol[0], uvSol[1], uvSol[2], uvSol[3]
                    )
                    mb.addOrientedBox(
                        px + rx * span + ux * 4.5f, py + ry * span + uy * 4.5f, pz + rz * span + uz * 4.5f,
                        rx, ry, rz, ux, uy, uz, fx, fy, fz,
                        0.45f, 4.5f, 0.45f,
                        hcR, hcG, hcB, 1.8f, uvSol[0], uvSol[1], uvSol[2], uvSol[3]
                    )
                    mb.addOrientedBox(
                        px + ux * 8.8f, py + uy * 8.8f, pz + uz * 8.8f,
                        rx, ry, rz, ux, uy, uz, fx, fy, fz,
                        span + 0.5f, 0.45f, 0.45f,
                        0.1f, 0.92f, 1.0f, 1.8f, uvSol[0], uvSol[1], uvSol[2], uvSol[3]
                    )
                } else {
                    val h = 11f + hash * 19f
                    mb.addPyramid(
                        bx, by, bz, 5.5f + hash * 5f, h,
                        hcR, hcG, hcB, 1.35f,
                        uvS[0], uvS[1], uvS[2], uvS[3]
                    )
                }
            }
            SceneryType.DESERT_PYRAMIDS, SceneryType.GOLDEN_DUNES -> {
                val uvR = TILE_ROCK
                val isPyramid = scenery == SceneryType.DESERT_PYRAMIDS && (s % 12 == 0)
                val propKind = (s / propStep) % 4
                if (isPyramid) {
                    val px0 = bx + rx * (side * 16f)
                    val pz0 = bz + rz * (side * 16f)
                    val base = 15f + hash * 8f
                    val ph = 20f + hash * 13f
                    // Stepped pyramid: base, mid, cap
                    mb.addPyramid(px0, by - 0.5f, pz0, base, ph * 0.55f, 0.86f, 0.69f, 0.42f, 0.12f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addPyramid(px0, by - 0.5f + ph * 0.55f, pz0, base * 0.66f, ph * 0.30f, 0.90f, 0.73f, 0.45f, 0.15f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addPyramid(px0, by - 0.5f + ph * 0.85f, pz0, base * 0.34f, ph * 0.15f, 0.98f, 0.84f, 0.52f, 0.22f, uvR[0], uvR[1], uvR[2], uvR[3])
                } else if (propKind == 0) {
                    // Layered sandstone mesa / butte
                    val h = 9f + hash * 8f
                    val w = 5.2f + hash * 3f
                    mb.addBox(bx, by + h * 0.5f, bz, w * 1.25f, h * 0.5f, w * 1.15f, 0.62f, 0.38f, 0.22f, 0.10f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addBox(bx, by + h * 0.72f, bz, w, h * 0.22f, w * 0.95f, 0.82f, 0.54f, 0.30f, 0.10f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addBox(bx, by + h * 1.02f, bz, w * 0.72f, h * 0.12f, w * 0.70f, 0.92f, 0.66f, 0.40f, 0.12f, uvR[0], uvR[1], uvR[2], uvR[3])
                } else if (propKind == 1) {
                    // Saguaro cactus cluster
                    val cH = 3.2f + hash * 2.2f
                    mb.addCone(bx, by, bz, 0.55f, 0.42f, cH, 6, 0.22f, 0.46f, 0.24f, 0.08f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addEllipsoid(bx, by + cH, bz, 0.42f, 0.40f, 0.42f, 0.24f, 0.50f, 0.26f, 0.08f, 6, 3)
                    mb.addBox(bx + 0.85f, by + cH * 0.58f, bz, 0.75f, 0.20f, 0.20f, 0.22f, 0.46f, 0.24f, 0.08f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addCone(bx + 1.45f, by + cH * 0.52f, bz, 0.20f, 0.17f, cH * 0.42f, 6, 0.22f, 0.46f, 0.24f, 0.08f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addBox(bx - 0.75f, by + cH * 0.40f, bz, 0.65f, 0.18f, 0.18f, 0.22f, 0.46f, 0.24f, 0.08f, uvR[0], uvR[1], uvR[2], uvR[3])
                    mb.addCone(bx - 1.25f, by + cH * 0.34f, bz, 0.18f, 0.15f, cH * 0.34f, 6, 0.22f, 0.46f, 0.24f, 0.08f, uvR[0], uvR[1], uvR[2], uvR[3])
                } else {
                    // Wind-carved boulder pair
                    val r0 = 2.2f + hash * 2.4f
                    mb.addEllipsoid(bx, by + r0 * 0.55f, bz, r0, r0 * 0.70f, r0 * 0.86f, 0.72f, 0.48f, 0.29f, 0.10f, 8, 4, 0f, 0f, 1f, 1f, 0.86f, 0.62f, 0.40f)
                    mb.addEllipsoid(bx + 2.6f, by + r0 * 0.30f, bz + 1.4f, r0 * 0.55f, r0 * 0.42f, r0 * 0.50f, 0.64f, 0.42f, 0.26f, 0.10f, 7, 3, 0f, 0f, 1f, 1f, 0.78f, 0.55f, 0.34f)
                }
            }
            SceneryType.ALPINE_PINES, SceneryType.STORMY_RIDGE -> {
                val treeH = 8.0f + hash * 7.0f
                val uvWood = TILE_WOOD
                val uvFol = TILE_FOLIAGE
                val snowy = scenery == SceneryType.ALPINE_PINES
                mb.addBox(bx, by + 1.3f, bz, 0.40f, 1.3f, 0.40f, 0.36f, 0.24f, 0.15f, 0.05f, uvWood[0], uvWood[1], uvWood[2], uvWood[3])
                val fR = if (snowy) 0.12f else 0.15f
                val fG = if (snowy) 0.38f else 0.22f
                val fB = if (snowy) 0.22f else 0.20f
                for (t in 0 until 4) {
                    val f = t / 3f
                    val rad = 3.0f - f * 1.85f
                    val baseY = by + 1.5f + f * treeH * 0.62f
                    val tierH = treeH * 0.40f
                    val shade = 1.0f - f * 0.10f
                    if (snowy && t >= 2) {
                        mb.addCone(bx, baseY, bz, rad, 0.03f, tierH, 7, fR * shade, fG * shade, fB * shade, 0.10f, uvFol[0], uvFol[1], uvFol[2], uvFol[3], 0.90f, 0.96f, 1.0f)
                    } else {
                        mb.addCone(bx, baseY, bz, rad, 0.03f, tierH, 7, fR * shade, fG * shade, fB * shade, 0.10f, uvFol[0], uvFol[1], uvFol[2], uvFol[3], fR * 1.15f, fG * 1.12f, fB * 1.10f)
                    }
                }
            }
            SceneryType.SUNSET_PALMS, SceneryType.COASTAL_CLIFFS -> {
                if (side < 0f && scenery == SceneryType.COASTAL_CLIFFS && s % 16 == 0) {
                    val boatDist = safeLateralDistance(spline, s, side, outerOffset + 68f, 6f)
                    val boatX = px - rx * boatDist
                    val boatY = py - 8.4f
                    val boatZ = pz - rz * boatDist
                    mb.addBox(boatX, boatY, boatZ, 1.4f, 0.6f, 3.5f, 0.96f, 0.96f, 0.98f, 0.4f, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3])
                    mb.addPyramid(boatX, boatY + 0.6f, boatZ, 1.1f, 6.5f, 1.0f, 0.98f, 0.94f, 0.2f, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3])
                } else if (scenery == SceneryType.COASTAL_CLIFFS && s % 28 == 0) {
                    // Coastal Lighthouse tower with warm glowing beacon
                    mb.addBox(bx, by + 9.0f, bz, 1.8f, 9.0f, 1.8f, 0.96f, 0.96f, 0.98f, 0.3f, TILE_BARRIER[0], TILE_BARRIER[1], TILE_BARRIER[2], TILE_BARRIER[3])
                    mb.addBox(bx, by + 18.8f, bz, 1.4f, 1.0f, 1.4f, 1.0f, 0.90f, 0.42f, 1.85f, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3])
                } else {
                    val uvWood = TILE_WOOD
                    val uvFol = TILE_FOLIAGE
                    val palmH = 8.5f + hash * 4.0f
                    val leanAng = hash * 6.283f
                    val lx = cos(leanAng) * 0.15f
                    val lz = sin(leanAng) * 0.15f
                    for (seg in 0 until 4) {
                        val t = seg / 3f
                        val segH = palmH / 4f
                        mb.addBox(
                            bx + lx * seg * 1.35f, by + segH * (seg + 0.5f), bz + lz * seg * 1.35f,
                            0.34f - t * 0.07f, segH * 0.52f, 0.34f - t * 0.07f,
                            0.50f, 0.34f, 0.20f, 0.08f,
                            uvWood[0], uvWood[1], uvWood[2], uvWood[3]
                        )
                    }
                    val topX = bx + lx * 4.05f
                    val topZ = bz + lz * 4.05f
                    mb.addEllipsoid(topX, by + palmH - 0.10f, topZ, 0.66f, 0.52f, 0.66f, 0.20f, 0.54f, 0.20f, 0.10f, 6, 3)
                    val fronds = 7
                    for (k in 0 until fronds) {
                        val ang = (k / fronds.toFloat()) * 6.283f + hash * 2.0f
                        val dx = cos(ang)
                        val dz = sin(ang)
                        val fl = 3.0f + (k % 2) * 0.55f
                        val cx = topX + dx * fl * 0.52f
                        val cy = by + palmH - 0.18f - fl * 0.13f
                        val cz = topZ + dz * fl * 0.52f
                        mb.addOrientedBox(
                            cx, cy, cz,
                            -dz, 0f, dx,
                            0f, 1f, 0f,
                            dx, -0.30f, dz,
                            0.36f, 0.07f, fl * 0.55f,
                            0.20f, 0.58f, 0.22f, 0.12f,
                            uvFol[0], uvFol[1], uvFol[2], uvFol[3]
                        )
                    }
                }
            }
            SceneryType.VOLCANO_LAVA -> {
                val uvRock = TILE_ROCK
                val uvLava = TILE_LAVA
                mb.addPyramid(bx, by - 0.5f, bz, 4.2f + hash * 5f, 9f + hash * 14f, 0.30f, 0.15f, 0.13f, 0.18f, uvRock[0], uvRock[1], uvRock[2], uvRock[3])
                mb.addPyramid(bx + 0.8f, by + 3.0f, bz - 0.5f, 2.2f + hash * 2f, 5f + hash * 5f, 0.38f, 0.20f, 0.16f, 0.20f, uvRock[0], uvRock[1], uvRock[2], uvRock[3])
                if (s % 4 == 0) {
                    mb.addBox(bx - rx * (side * 3.5f), by + 0.2f, bz - rz * (side * 3.5f), 2.4f, 0.32f, 6.0f, 0.96f, 0.36f, 0.06f, 1.30f, uvLava[0], uvLava[1], uvLava[2], uvLava[3])
                }
            }
            SceneryType.ARCTIC_GLACIERS -> {
                val uvIce = TILE_ICE
                // Tabular iceberg: broad flat-topped floe + chunky stepped mass + snow cap
                val s0 = 4.6f + hash * 3.4f
                val topH = 5.5f + hash * 5.0f
                mb.addCone(bx, by - 0.8f, bz, s0 * 1.50f, s0 * 0.98f, s0 * 0.50f, 8, 0.56f, 0.82f, 0.98f, 0.55f, uvIce[0], uvIce[1], uvIce[2], uvIce[3], 0.86f, 0.95f, 1.0f)
                mb.addCone(bx + 0.5f, by, bz - 0.3f, s0 * 0.92f, s0 * 0.40f, topH, 7, 0.46f, 0.76f, 0.98f, 0.75f, uvIce[0], uvIce[1], uvIce[2], uvIce[3], 0.88f, 0.96f, 1.0f)
                mb.addCone(bx - s0 * 0.55f, by, bz + s0 * 0.35f, s0 * 0.52f, s0 * 0.24f, topH * 0.62f, 6, 0.44f, 0.74f, 0.98f, 0.70f, uvIce[0], uvIce[1], uvIce[2], uvIce[3], 0.86f, 0.95f, 1.0f)
                mb.addCone(bx + 0.5f, by + topH - 0.15f, bz - 0.3f, s0 * 0.42f, s0 * 0.28f, 0.9f, 7, 0.90f, 0.97f, 1.0f, 0.55f, uvIce[0], uvIce[1], uvIce[2], uvIce[3], 0.99f, 1.0f, 1.0f)
                if (s % 16 == 0) {
                    // Arctic research outpost: hut + antenna mast + warm beacon
                    val ox = bx - rx * (side * 6f)
                    val oz = bz - rz * (side * 6f)
                    mb.addBox(ox, by + 1.9f, oz, 3.0f, 1.9f, 2.4f, 0.90f, 0.93f, 0.97f, 0.40f, TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3])
                    mb.addBox(ox, by + 4.2f, oz, 3.3f, 0.35f, 2.7f, 0.84f, 0.88f, 0.93f, 0.55f, TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3], 0.92f, 0.95f, 0.98f)
                    mb.addBox(ox + 1.8f, by + 3.2f, oz, 0.16f, 3.2f, 0.16f, 0.55f, 0.58f, 0.64f, 0.6f, TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3])
                    mb.addBox(ox + 1.8f, by + 6.7f, oz, 0.42f, 0.30f, 0.42f, 0.95f, 0.42f, 0.26f, 1.15f, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3])
                }
            }
            SceneryType.EMERALD_WINDMILLS -> {
                if (s % 16 == 0) {
                    val uvW = TILE_WOOD
                    val uvSol = TILE_SOLID
                    mb.addCone(bx, by, bz, 2.7f, 1.9f, 8.5f, 8, 0.90f, 0.85f, 0.76f, 0.15f, uvW[0], uvW[1], uvW[2], uvW[3], 0.95f, 0.91f, 0.83f)
                    mb.addCone(bx, by + 10.6f, bz, 2.75f, 0.06f, 3.0f, 8, 0.66f, 0.20f, 0.15f, 0.22f, uvW[0], uvW[1], uvW[2], uvW[3])
                    mb.addBox(bx, by + 9.6f, bz, 1.9f, 0.28f, 1.9f, 0.42f, 0.30f, 0.20f, 0.15f, uvW[0], uvW[1], uvW[2], uvW[3])
                    val hubX = bx - rx * (side * 2.15f)
                    val hubZ = bz - rz * (side * 2.15f)
                    mb.addBox(hubX, by + 10.4f, hubZ, 0.42f, 0.42f, 0.42f, 0.32f, 0.24f, 0.16f, 0.25f, uvW[0], uvW[1], uvW[2], uvW[3])
                    mb.addOrientedBox(hubX, by + 10.4f, hubZ, fx, fy, fz, ux, uy, uz, rx, ry, rz, 0.16f, 5.0f, 0.52f, 0.90f, 0.88f, 0.84f, 0.20f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                    mb.addOrientedBox(hubX, by + 10.4f, hubZ, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0.16f, 0.52f, 5.0f, 0.90f, 0.88f, 0.84f, 0.20f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                } else {
                    val uvFol = TILE_FOLIAGE
                    val th = 2.0f + hash * 1.2f
                    mb.addBox(bx, by + th * 0.5f, bz, 0.42f, th * 0.5f, 0.42f, 0.42f, 0.28f, 0.15f, 0.05f, TILE_WOOD[0], TILE_WOOD[1], TILE_WOOD[2], TILE_WOOD[3])
                    val cr = gc1R * 1.15f + 0.04f
                    val cg = gc1G * 1.18f + 0.06f
                    val cb = gc1B * 1.05f + 0.02f
                    mb.addEllipsoid(bx, by + th + 2.6f, bz, 2.7f, 2.5f, 2.7f, cr * 0.82f, cg * 0.86f, cb * 0.86f, 0.12f, 8, 5, 0f, 0f, 1f, 1f, cr, cg, cb)
                    mb.addEllipsoid(bx + 1.9f, by + th + 1.7f, bz + 0.6f, 1.7f, 1.5f, 1.7f, cr * 0.78f, cg * 0.82f, cb * 0.82f, 0.12f, 7, 4)
                    mb.addEllipsoid(bx - 1.6f, by + th + 1.9f, bz - 0.9f, 1.5f, 1.4f, 1.5f, cr * 0.85f, cg * 0.90f, cb * 0.90f, 0.12f, 7, 4)
                }
            }
            SceneryType.CYBER_TUNNEL, SceneryType.GALAXY_STARS -> {
                val uvSol = TILE_SOLID
                val uvSt = TILE_STEEL
                mb.addBox(bx, by + 0.9f, bz, 2.1f, 0.9f, 2.1f, 0.16f, 0.16f, 0.28f, 0.55f, uvSt[0], uvSt[1], uvSt[2], uvSt[3])
                mb.addBox(bx, by + 6.2f, bz, 0.72f, 6.2f, 0.72f, 0.22f, 0.20f, 0.45f, 0.65f, uvSt[0], uvSt[1], uvSt[2], uvSt[3])
                // Framed orbital plasma ring on the mast
                val ringY = by + 10.4f
                val rr = 1.85f
                val cr = hcR * 0.95f
                val cg = hcG * 0.95f
                val cb = hcB * 0.95f
                mb.addBox(bx, ringY, bz + rr, rr, 0.15f, 0.15f, cr, cg, cb, 1.40f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                mb.addBox(bx, ringY, bz - rr, rr, 0.15f, 0.15f, cr, cg, cb, 1.40f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                mb.addBox(bx + rr, ringY, bz, 0.15f, 0.15f, rr, cr, cg, cb, 1.40f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                mb.addBox(bx - rr, ringY, bz, 0.15f, 0.15f, rr, cr, cg, cb, 1.40f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                // Core beacon and tapered spire
                mb.addBox(bx, by + 13.4f, bz, 0.95f, 0.78f, 0.95f, cr, cg, cb, 1.45f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
                mb.addCone(bx, by + 14.2f, bz, 0.52f, 0.02f, 3.4f, 6, cr * 0.85f, cg * 0.85f, cb * 0.85f, 1.30f, uvSol[0], uvSol[1], uvSol[2], uvSol[3])
            }
        }
    }
}
