package com.example.engine.gl

import com.example.model.Track
import com.example.model.TrackControlPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class SplineProjectionResult {
    var u: Float = 0f
    var lateralMeters: Float = 0f
    var halfWidthMeters: Float = 7.2f
    var barrierLimitMeters: Float = 10.6f
    var centerlineX: Float = 0f
    var centerlineY: Float = 0f
    var centerlineZ: Float = 0f
    var tanX: Float = 0f
    var tanY: Float = 0f
    var tanZ: Float = 1f
    var rightX: Float = 1f
    var rightY: Float = 0f
    var rightZ: Float = 0f
    var upX: Float = 0f
    var upY: Float = 1f
    var upZ: Float = 0f
    var bankRad: Float = 0f
    var slope: Float = 0f
    var curvature: Float = 0f
}

class SplineSample {
    var posX: Float = 0f
    var posY: Float = 0f
    var posZ: Float = 0f

    var tanX: Float = 0f
    var tanY: Float = 0f
    var tanZ: Float = 1f

    var rightX: Float = 1f
    var rightY: Float = 0f
    var rightZ: Float = 0f

    var upX: Float = 0f
    var upY: Float = 1f
    var upZ: Float = 0f

    var curvature: Float = 0f
    var slope: Float = 0f
    var bankRad: Float = 0f
    var halfWidth: Float = 7.2f
    var isTunnel: Boolean = false
    var isBridge: Boolean = false
    var hasGrandstand: Boolean = false
}

/**
 * Uniformly arc-length-parameterized closed 3D Catmull-Rom circuit spline.
 * Serves as the single source of truth for both 3D OpenGL geometry and physics/AI queries.
 * Zero allocations during runtime sampling.
 */
class TrackSpline3D(
    val track: Track,
    val sampleCount: Int = 600
) {
    val posX = FloatArray(sampleCount)
    val posY = FloatArray(sampleCount)
    val posZ = FloatArray(sampleCount)

    val tanX = FloatArray(sampleCount)
    val tanY = FloatArray(sampleCount)
    val tanZ = FloatArray(sampleCount)

    val rightX = FloatArray(sampleCount)
    val rightY = FloatArray(sampleCount)
    val rightZ = FloatArray(sampleCount)

    val upX = FloatArray(sampleCount)
    val upY = FloatArray(sampleCount)
    val upZ = FloatArray(sampleCount)

    val curvature = FloatArray(sampleCount)
    val slope = FloatArray(sampleCount)
    val bankRad = FloatArray(sampleCount)
    val halfWidth = FloatArray(sampleCount)

    val isTunnel = BooleanArray(sampleCount)
    val isBridge = BooleanArray(sampleCount)
    val hasGrandstand = BooleanArray(sampleCount)

    var totalLengthMeters: Float = 0f
        private set
    var segmentStepMeters: Float = 1f
        private set
    var elevationGainMeters: Float = 0f
        private set
    var minX: Float = 0f
        private set
    var maxX: Float = 0f
        private set
    var minY: Float = 0f
        private set
    var maxY: Float = 0f
        private set
    var minZ: Float = 0f
        private set
    var maxZ: Float = 0f
        private set

    init {
        val cps = if (track.controlPoints.size >= 4) {
            track.controlPoints
        } else {
            buildFallbackControlPoints()
        }
        buildUniformArcLengthSpline(cps)
    }

    private fun buildFallbackControlPoints(): List<TrackControlPoint> {
        val count = 10
        val pts = ArrayList<TrackControlPoint>(count)
        for (i in 0 until count) {
            val angle = (i.toFloat() / count) * (2f * PI.toFloat())
            val r = 240f + 45f * sin(angle * 2f)
            pts.add(
                TrackControlPoint(
                    x = sin(angle) * r,
                    y = sin(angle * 3f) * 8f,
                    z = cos(angle) * r,
                    bankingDeg = 6f * sin(angle * 2f),
                    widthScale = 1.0f
                )
            )
        }
        return pts
    }

    private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val t2 = t * t
        val t3 = t2 * t
        return 0.5f * (
            (2f * p1) +
                (-p0 + p2) * t +
                (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                (-p0 + 3f * p1 - 3f * p2 + p3) * t3
            )
    }

    private fun buildUniformArcLengthSpline(cps: List<TrackControlPoint>) {
        val n = cps.size
        val denseSteps = n * 48
        val denseX = FloatArray(denseSteps)
        val denseY = FloatArray(denseSteps)
        val denseZ = FloatArray(denseSteps)
        val denseBank = FloatArray(denseSteps)
        val denseWidth = FloatArray(denseSteps)
        val denseTunnel = BooleanArray(denseSteps)
        val denseBridge = BooleanArray(denseSteps)
        val denseStand = BooleanArray(denseSteps)
        val cumLen = FloatArray(denseSteps + 1)

        val degToRad = (PI / 180.0).toFloat()

        for (i in 0 until denseSteps) {
            val f = (i.toFloat() / denseSteps) * n
            val seg = f.toInt().coerceIn(0, n - 1)
            val t = f - seg

            val cp0 = cps[(seg - 1 + n) % n]
            val cp1 = cps[seg]
            val cp2 = cps[(seg + 1) % n]
            val cp3 = cps[(seg + 2) % n]

            denseX[i] = catmullRom(cp0.x, cp1.x, cp2.x, cp3.x, t)
            denseY[i] = catmullRom(cp0.y, cp1.y, cp2.y, cp3.y, t)
            denseZ[i] = catmullRom(cp0.z, cp1.z, cp2.z, cp3.z, t)
            denseBank[i] = catmullRom(cp0.bankingDeg, cp1.bankingDeg, cp2.bankingDeg, cp3.bankingDeg, t) * degToRad
            denseWidth[i] = (catmullRom(cp0.widthScale, cp1.widthScale, cp2.widthScale, cp3.widthScale, t))
                .coerceIn(0.84f, 1.25f) * track.baseRoadHalfWidthMeters

            denseTunnel[i] = (cp1.isTunnel && cp2.isTunnel) || (cp1.isTunnel && t < 0.45f) || (cp2.isTunnel && t > 0.55f)
            denseBridge[i] = (cp1.isBridge && cp2.isBridge) || (cp1.isBridge && t < 0.45f) || (cp2.isBridge && t > 0.55f)
            denseStand[i] = (cp1.hasGrandstand && cp2.hasGrandstand) || (cp1.hasGrandstand && t < 0.5f) || (cp2.hasGrandstand && t > 0.5f)
        }

        var running = 0f
        cumLen[0] = 0f
        for (i in 0 until denseSteps) {
            val next = (i + 1) % denseSteps
            val dx = denseX[next] - denseX[i]
            val dy = denseY[next] - denseY[i]
            val dz = denseZ[next] - denseZ[i]
            running += sqrt(dx * dx + dy * dy + dz * dz)
            cumLen[i + 1] = running
        }

        totalLengthMeters = running.coerceAtLeast(100f)
        segmentStepMeters = totalLengthMeters / sampleCount

        // Resample at uniform arc length
        var denseIdx = 0
        minX = Float.MAX_VALUE
        maxX = -Float.MAX_VALUE
        minY = Float.MAX_VALUE
        maxY = -Float.MAX_VALUE
        minZ = Float.MAX_VALUE
        maxZ = -Float.MAX_VALUE

        for (s in 0 until sampleCount) {
            val targetDist = (s.toFloat() / sampleCount) * totalLengthMeters
            while (denseIdx < denseSteps - 1 && cumLen[denseIdx + 1] < targetDist) {
                denseIdx++
            }
            val next = (denseIdx + 1) % denseSteps
            val span = (cumLen[denseIdx + 1] - cumLen[denseIdx]).coerceAtLeast(1e-5f)
            val alpha = ((targetDist - cumLen[denseIdx]) / span).coerceIn(0f, 1f)

            val px = denseX[denseIdx] + (denseX[next] - denseX[denseIdx]) * alpha
            val py = denseY[denseIdx] + (denseY[next] - denseY[denseIdx]) * alpha
            val pz = denseZ[denseIdx] + (denseZ[next] - denseZ[denseIdx]) * alpha

            posX[s] = px
            posY[s] = py
            posZ[s] = pz

            if (px < minX) minX = px
            if (px > maxX) maxX = px
            if (py < minY) minY = py
            if (py > maxY) maxY = py
            if (pz < minZ) minZ = pz
            if (pz > maxZ) maxZ = pz

            bankRad[s] = (denseBank[denseIdx] + (denseBank[next] - denseBank[denseIdx]) * alpha)
                .coerceIn(-0.42f, 0.42f)
            halfWidth[s] = denseWidth[denseIdx] + (denseWidth[next] - denseWidth[denseIdx]) * alpha

            val pickIdx = if (alpha < 0.5f) denseIdx else next
            isTunnel[s] = denseTunnel[pickIdx]
            isBridge[s] = denseBridge[pickIdx]
            hasGrandstand[s] = denseStand[pickIdx]
        }

        // Compute orthonormal banked frames & elevation gain
        var gain = 0f
        for (s in 0 until sampleCount) {
            val prev = (s - 1 + sampleCount) % sampleCount
            val next = (s + 1) % sampleCount

            val dyStep = posY[next] - posY[s]
            if (dyStep > 0f) gain += dyStep

            var tx = posX[next] - posX[prev]
            var ty = posY[next] - posY[prev]
            var tz = posZ[next] - posZ[prev]
            val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
            tx /= tLen
            ty /= tLen
            tz /= tLen
            tanX[s] = tx
            tanY[s] = ty
            tanZ[s] = tz
            slope[s] = ty

            // worldUp(0,1,0) x tan = (tz, 0, -tx) -> points right!
            var rx = tz
            var ry = 0f
            var rz = -tx
            val rLen = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-5f)
            rx /= rLen
            rz /= rLen

            // baseUp = tan x baseRight
            val bux = ty * rz - tz * ry
            val buy = tz * rx - tx * rz
            val buz = tx * ry - ty * rx

            // Apply banking around tangent
            val b = bankRad[s]
            val cb = cos(b)
            val sb = sin(b)
            rightX[s] = rx * cb - bux * sb
            rightY[s] = ry * cb - buy * sb
            rightZ[s] = rz * cb - buz * sb

            upX[s] = bux * cb + rx * sb
            upY[s] = buy * cb + ry * sb
            upZ[s] = buz * cb + rz * sb
        }
        elevationGainMeters = gain

        // Compute signed horizontal curvature matched to PhysicsEngine scale [-3.2, +3.2]
        val twoDs = (2f * segmentStepMeters).coerceAtLeast(1f)
        for (s in 0 until sampleCount) {
            val prev = (s - 2 + sampleCount) % sampleCount
            val next = (s + 2) % sampleCount
            val dtx = tanX[next] - tanX[prev]
            val dtz = tanZ[next] - tanZ[prev]
            // Dot with horizontal right vector (tz, -tx)
            val rightDot = dtx * tanZ[s] - dtz * tanX[s]
            // Map rad/m curvature into arcade-calibrated [-3.2, +3.2] factor
            val rawCurv = (rightDot / (twoDs * 2f)) * 135f
            curvature[s] = rawCurv.coerceIn(-3.2f, 3.2f)
        }

        // Light 2-pass cyclic 3-tap filter on derived slope & curvature to eliminate derivative spikes across segment joints
        val tmpSlope = FloatArray(sampleCount)
        val tmpCurv = FloatArray(sampleCount)
        repeat(2) {
            for (s in 0 until sampleCount) {
                val p = (s - 1 + sampleCount) % sampleCount
                val n = (s + 1) % sampleCount
                tmpSlope[s] = slope[p] * 0.25f + slope[s] * 0.50f + slope[n] * 0.25f
                tmpCurv[s] = curvature[p] * 0.25f + curvature[s] * 0.50f + curvature[n] * 0.25f
            }
            System.arraycopy(tmpSlope, 0, slope, 0, sampleCount)
            System.arraycopy(tmpCurv, 0, curvature, 0, sampleCount)
        }
    }

    /**
     * Zero-allocation O(1) arc-length lookup with smooth linear frame interpolation.
     */
    fun sampleAtNormalized(uRaw: Float, out: SplineSample) {
        val u = ((uRaw % 1f) + 1f) % 1f
        val f = u * sampleCount
        val i0 = f.toInt().coerceIn(0, sampleCount - 1)
        val i1 = (i0 + 1) % sampleCount
        val a = f - i0

        out.posX = posX[i0] + (posX[i1] - posX[i0]) * a
        out.posY = posY[i0] + (posY[i1] - posY[i0]) * a
        out.posZ = posZ[i0] + (posZ[i1] - posZ[i0]) * a

        var tx = tanX[i0] + (tanX[i1] - tanX[i0]) * a
        var ty = tanY[i0] + (tanY[i1] - tanY[i0]) * a
        var tz = tanZ[i0] + (tanZ[i1] - tanZ[i0]) * a
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
        tx /= tLen
        ty /= tLen
        tz /= tLen
        out.tanX = tx
        out.tanY = ty
        out.tanZ = tz

        var rx = rightX[i0] + (rightX[i1] - rightX[i0]) * a
        var ry = rightY[i0] + (rightY[i1] - rightY[i0]) * a
        var rz = rightZ[i0] + (rightZ[i1] - rightZ[i0]) * a
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
        rx /= rLen
        ry /= rLen
        rz /= rLen
        out.rightX = rx
        out.rightY = ry
        out.rightZ = rz

        var ux = upX[i0] + (upX[i1] - upX[i0]) * a
        var uy = upY[i0] + (upY[i1] - upY[i0]) * a
        var uz = upZ[i0] + (upZ[i1] - upZ[i0]) * a
        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
        out.upX = ux / uLen
        out.upY = uy / uLen
        out.upZ = uz / uLen

        out.curvature = curvature[i0] + (curvature[i1] - curvature[i0]) * a
        out.slope = slope[i0] + (slope[i1] - slope[i0]) * a
        out.bankRad = bankRad[i0] + (bankRad[i1] - bankRad[i0]) * a
        out.halfWidth = halfWidth[i0] + (halfWidth[i1] - halfWidth[i0]) * a

        val nearest = if (a < 0.5f) i0 else i1
        out.isTunnel = isTunnel[nearest]
        out.isBridge = isBridge[nearest]
        out.hasGrandstand = hasGrandstand[nearest]
    }

    fun getSegmentIndex(uRaw: Float): Int {
        val u = ((uRaw % 1f) + 1f) % 1f
        return (u * sampleCount).toInt().coerceIn(0, sampleCount - 1)
    }

    fun startHeadingRad(): Float {
        return atan2(tanX[0], tanZ[0])
    }

    /**
     * Zero-allocation local-window projection of a 2D world XZ vehicle position onto this 3D spline.
     * Local search around [hintU] prevents snapping onto another vertical level at Figure-8 crossovers.
     */
    fun projectWorldXZ(
        worldX: Float,
        worldZ: Float,
        hintU: Float,
        out: SplineProjectionResult
    ) {
        val centerIdx = getSegmentIndex(hintU)
        val searchRadius = minOf(sampleCount / 4, 90)

        var bestIdx = centerIdx
        var bestT = 0f
        var bestDistSq = Float.MAX_VALUE

        for (offset in -searchRadius..searchRadius) {
            val i0 = (centerIdx + offset + sampleCount) % sampleCount
            val i1 = (i0 + 1) % sampleCount
            val ax = posX[i0]
            val az = posZ[i0]
            val segDx = posX[i1] - ax
            val segDz = posZ[i1] - az
            val segLenSq = (segDx * segDx + segDz * segDz).coerceAtLeast(1e-5f)
            val t = (((worldX - ax) * segDx + (worldZ - az) * segDz) / segLenSq).coerceIn(0f, 1f)
            val px = ax + segDx * t
            val pz = az + segDz * t
            val dx = worldX - px
            val dz = worldZ - pz
            val distSq = dx * dx + dz * dz
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestIdx = i0
                bestT = t
            }
        }

        // Full-track fallback only if far outside normal search corridor
        if (bestDistSq > 95f * 95f) {
            for (i0 in 0 until sampleCount) {
                val i1 = (i0 + 1) % sampleCount
                val ax = posX[i0]
                val az = posZ[i0]
                val segDx = posX[i1] - ax
                val segDz = posZ[i1] - az
                val segLenSq = (segDx * segDx + segDz * segDz).coerceAtLeast(1e-5f)
                val t = (((worldX - ax) * segDx + (worldZ - az) * segDz) / segLenSq).coerceIn(0f, 1f)
                val px = ax + segDx * t
                val pz = az + segDz * t
                val dx = worldX - px
                val dz = worldZ - pz
                val distSq = dx * dx + dz * dz
                if (distSq < bestDistSq) {
                    bestDistSq = distSq
                    bestIdx = i0
                    bestT = t
                }
            }
        }

        val i0 = bestIdx
        val i1 = (i0 + 1) % sampleCount
        val uOut = ((i0 + bestT) / sampleCount.toFloat())
        out.u = ((uOut % 1f) + 1f) % 1f

        val cx = posX[i0] + (posX[i1] - posX[i0]) * bestT
        val cy = posY[i0] + (posY[i1] - posY[i0]) * bestT
        val cz = posZ[i0] + (posZ[i1] - posZ[i0]) * bestT
        out.centerlineX = cx
        out.centerlineY = cy
        out.centerlineZ = cz

        var tx = tanX[i0] + (tanX[i1] - tanX[i0]) * bestT
        var ty = tanY[i0] + (tanY[i1] - tanY[i0]) * bestT
        var tz = tanZ[i0] + (tanZ[i1] - tanZ[i0]) * bestT
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
        tx /= tLen; ty /= tLen; tz /= tLen
        out.tanX = tx; out.tanY = ty; out.tanZ = tz

        var rx = rightX[i0] + (rightX[i1] - rightX[i0]) * bestT
        var ry = rightY[i0] + (rightY[i1] - rightY[i0]) * bestT
        var rz = rightZ[i0] + (rightZ[i1] - rightZ[i0]) * bestT
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
        rx /= rLen; ry /= rLen; rz /= rLen
        out.rightX = rx; out.rightY = ry; out.rightZ = rz

        var ux = upX[i0] + (upX[i1] - upX[i0]) * bestT
        var uy = upY[i0] + (upY[i1] - upY[i0]) * bestT
        var uz = upZ[i0] + (upZ[i1] - upZ[i0]) * bestT
        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
        out.upX = ux / uLen; out.upY = uy / uLen; out.upZ = uz / uLen

        val curv = curvature[i0] + (curvature[i1] - curvature[i0]) * bestT
        val hw = halfWidth[i0] + (halfWidth[i1] - halfWidth[i0]) * bestT
        out.curvature = curv
        out.slope = slope[i0] + (slope[i1] - slope[i0]) * bestT
        out.bankRad = bankRad[i0] + (bankRad[i1] - bankRad[i0]) * bestT
        out.halfWidthMeters = hw

        // Match exact TrackMeshBuilder outer barrier placement (kerbW + 3.2m shoulder - vehicle half-width)
        val kerbW = if (abs(curv) > 0.34f) 1.05f else 0.72f
        out.barrierLimitMeters = hw + kerbW + 3.2f - 0.78f

        // Compute horizontal signed offset along horizontal right vector (tz, -tx)
        val hLen = sqrt(tx * tx + tz * tz).coerceAtLeast(1e-5f)
        val hrx = tz / hLen
        val hrz = -tx / hLen
        out.lateralMeters = (worldX - cx) * hrx + (worldZ - cz) * hrz
    }

    fun estimateCornerCount(): Int {
        var corners = 0
        var inCorner = false
        for (s in 0 until sampleCount) {
            val c = abs(curvature[s])
            if (!inCorner && c > 0.72f) {
                inCorner = true
                corners++
            } else if (inCorner && c < 0.38f) {
                inCorner = false
            }
        }
        return max(4, corners)
    }

    /**
     * Computes geometric, elevation, winding, crossover, and archetype telemetry for this circuit.
     */
    fun computeMetrics(): TrackGeometryMetrics {
        val spanX = (maxX - minX).coerceAtLeast(1f)
        val spanZ = (maxZ - minZ).coerceAtLeast(1f)
        val aspectRatio = max(spanX, spanZ) / min(spanX, spanZ)
        val elevRange = (maxY - minY).coerceAtLeast(0f)

        var maxBankDeg = 0f
        var maxSlopeAbs = 0f
        var cornerCount = 0
        var hairpinCount = 0
        var reversals = 0
        var inCorner = false
        var peakCurv = 0f
        var lastSign = 0

        for (s in 0 until sampleCount) {
            val absB = abs(bankRad[s]) * (180f / PI.toFloat())
            if (absB > maxBankDeg) maxBankDeg = absB
            val absSl = abs(slope[s])
            if (absSl > maxSlopeAbs) maxSlopeAbs = absSl

            val c = curvature[s]
            val ac = abs(c)
            if (ac > 0.65f) {
                val sign = if (c > 0f) 1 else -1
                if (lastSign != 0 && sign != lastSign) {
                    reversals++
                }
                lastSign = sign
            }

            if (!inCorner && ac > 0.72f) {
                inCorner = true
                cornerCount++
                peakCurv = ac
            } else if (inCorner) {
                if (ac > peakCurv) peakCurv = ac
                if (ac < 0.38f) {
                    if (peakCurv >= 1.85f) hairpinCount++
                    inCorner = false
                    peakCurv = 0f
                }
            }
        }
        if (inCorner && peakCurv >= 1.85f) hairpinCount++
        cornerCount = max(4, cornerCount)

        // Signed area in XZ plane to detect winding (CW vs CCW)
        var signedArea2 = 0f
        for (s in 0 until sampleCount) {
            val next = (s + 1) % sampleCount
            signedArea2 += posX[s] * posZ[next] - posX[next] * posZ[s]
        }
        val isCcw = signedArea2 > 0f

        // Detect XZ crossovers using coarse 120-step polyline segments
        val step = max(1, sampleCount / 120)
        val ptsX = FloatArray(120)
        val ptsY = FloatArray(120)
        val ptsZ = FloatArray(120)
        val m = 120
        for (k in 0 until m) {
            val idx = (k * step) % sampleCount
            ptsX[k] = posX[idx]
            ptsY[k] = posY[idx]
            ptsZ[k] = posZ[idx]
        }

        var crossovers = 0
        var minClearance = Float.MAX_VALUE
        var sameLevelIntersections = 0
        for (i in 0 until m) {
            val iNext = (i + 1) % m
            for (j in i + 6 until m - 5) {
                if (i == 0 && j >= m - 6) continue
                val jNext = (j + 1) % m
                val hit = segmentsIntersectXZ(
                    ptsX[i], ptsZ[i], ptsX[iNext], ptsZ[iNext],
                    ptsX[j], ptsZ[j], ptsX[jNext], ptsZ[jNext]
                )
                if (hit != null) {
                    val (tA, tB) = hit
                    val yA = ptsY[i] + (ptsY[iNext] - ptsY[i]) * tA
                    val yB = ptsY[j] + (ptsY[jNext] - ptsY[j]) * tB
                    val clearance = abs(yA - yB)
                    crossovers++
                    if (clearance < minClearance) minClearance = clearance
                    if (clearance < 12f) sameLevelIntersections++
                }
            }
        }
        if (crossovers == 0) minClearance = 0f

        val archetype = when {
            crossovers > 0 -> TrackArchetype.FIGURE_8_OVERPASS
            elevRange >= 45f && hairpinCount >= 2 -> TrackArchetype.SERPENTINE_CLIMB
            aspectRatio >= 2.15f -> TrackArchetype.COASTAL_PENINSULA
            track.id == "track_12" || (cornerCount in 6..9 && maxBankDeg >= 14f && reversals <= 2) -> TrackArchetype.ANGULAR_GRID
            hairpinCount >= 3 || (reversals >= 4 && totalLengthMeters < 2450f) -> TrackArchetype.TECHNICAL_CHICANE
            maxBankDeg >= 13.5f && cornerCount <= 8 -> TrackArchetype.HIGH_SPEED_OVAL
            reversals <= 3 && cornerCount <= 8 -> TrackArchetype.URBAN_GP
            else -> TrackArchetype.FLOWING_RALLY
        }

        return TrackGeometryMetrics(
            lengthMeters = totalLengthMeters,
            elevationRangeMeters = elevRange,
            elevationGainMeters = elevationGainMeters,
            aspectRatio = aspectRatio,
            maxBankingDeg = maxBankDeg,
            maxSlopeRatio = maxSlopeAbs,
            cornerCount = cornerCount,
            hairpinCount = hairpinCount,
            directionReversals = reversals,
            isCounterClockwise = isCcw,
            crossoverCount = crossovers,
            minCrossoverVerticalClearanceM = minClearance,
            sameLevelSelfIntersections = sameLevelIntersections,
            archetype = archetype
        )
    }

    /**
     * Symmetric normalized Chamfer distance in [0..1] between two circuit footprints.
     * Used to verify genuine geometric diversity across all circuits.
     */
    fun normalizedFootprintDistance(other: TrackSpline3D): Float {
        val ptsA = normalizedXzPoints(64)
        val ptsB = other.normalizedXzPoints(64)
        var sumA = 0f
        for (i in ptsA.indices step 2) {
            val ax = ptsA[i]
            val az = ptsA[i + 1]
            var best = Float.MAX_VALUE
            for (j in ptsB.indices step 2) {
                val dx = ax - ptsB[j]
                val dz = az - ptsB[j + 1]
                val d = dx * dx + dz * dz
                if (d < best) best = d
            }
            sumA += sqrt(best)
        }
        var sumB = 0f
        for (j in ptsB.indices step 2) {
            val bx = ptsB[j]
            val bz = ptsB[j + 1]
            var best = Float.MAX_VALUE
            for (i in ptsA.indices step 2) {
                val dx = bx - ptsA[i]
                val dz = bz - ptsA[i + 1]
                val d = dx * dx + dz * dz
                if (d < best) best = d
            }
            sumB += sqrt(best)
        }
        val count = (ptsA.size / 2).toFloat()
        return ((sumA / count) + (sumB / count)) * 0.5f
    }

    private fun normalizedXzPoints(count: Int): FloatArray {
        val out = FloatArray(count * 2)
        val cx = (minX + maxX) * 0.5f
        val cz = (minZ + maxZ) * 0.5f
        val scale = max(maxX - minX, maxZ - minZ).coerceAtLeast(1f)
        for (i in 0 until count) {
            val idx = ((i * sampleCount) / count).coerceIn(0, sampleCount - 1)
            out[i * 2] = (posX[idx] - cx) / scale
            out[i * 2 + 1] = (posZ[idx] - cz) / scale
        }
        return out
    }

    private fun segmentsIntersectXZ(
        ax: Float, az: Float, bx: Float, bz: Float,
        cx: Float, cz: Float, dx: Float, dz: Float
    ): Pair<Float, Float>? {
        val rX = bx - ax
        val rZ = bz - az
        val sX = dx - cx
        val sZ = dz - cz
        val denom = rX * sZ - rZ * sX
        if (abs(denom) < 1e-4f) return null
        val qpx = cx - ax
        val qpz = cz - az
        val t = (qpx * sZ - qpz * sX) / denom
        val u = (qpx * rZ - qpz * rX) / denom
        return if (t in 0.0f..1.0f && u in 0.0f..1.0f) Pair(t, u) else null
    }
}

enum class TrackArchetype(val displayName: String, val badgeTag: String) {
    URBAN_GP("STREET GP", "GP"),
    HIGH_SPEED_OVAL("SPEEDWAY", "OVAL"),
    FLOWING_RALLY("FLOWING", "FLOW"),
    FIGURE_8_OVERPASS("CROSSOVER", "FIG-8"),
    SERPENTINE_CLIMB("MOUNTAIN PASS", "PASS"),
    COASTAL_PENINSULA("COASTAL", "COAST"),
    TECHNICAL_CHICANE("TECHNICAL", "TECH"),
    ANGULAR_GRID("OCTAGON GRID", "GRID")
}

data class TrackGeometryMetrics(
    val lengthMeters: Float,
    val elevationRangeMeters: Float,
    val elevationGainMeters: Float,
    val aspectRatio: Float,
    val maxBankingDeg: Float,
    val maxSlopeRatio: Float,
    val cornerCount: Int,
    val hairpinCount: Int,
    val directionReversals: Int,
    val isCounterClockwise: Boolean,
    val crossoverCount: Int,
    val minCrossoverVerticalClearanceM: Float,
    val sameLevelSelfIntersections: Int,
    val archetype: TrackArchetype
)

