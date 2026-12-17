package com.example.engine.stunt

import com.example.model.StuntCourse
import com.example.model.StuntDynamicObstacle
import com.example.model.StuntObstacleMotion
import com.example.model.StuntSegment
import com.example.model.StuntSegmentType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class StuntSurfaceSample {
    var distanceMeters: Float = 0f
    var hasDeck: Boolean = true
    var segmentType: StuntSegmentType = StuntSegmentType.STRAIGHT
    var halfWidth: Float = 7.4f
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
    var slope: Float = 0f
    var bankRad: Float = 0f
    var twistRad: Float = 0f
    var loopRadius: Float = 0f
    var hasBoostPad: Boolean = false
    var hasCheckpoint: Boolean = false
    var checkpointIndex: Int = 0
}

data class StuntSegmentSpan(
    val segment: StuntSegment,
    val startDist: Float,
    val endDist: Float,
    val startSampleIdx: Int,
    val endSampleIdx: Int
)

data class StuntProjectionResult(
    val distanceMeters: Float,
    val lateralMeters: Float,
    val deckY: Float,
    val halfWidth: Float,
    val hasDeck: Boolean,
    val isWithinDeckWidth: Boolean,
    val distanceSq: Float
)

data class ResolvedDynamicObstacle(
    val spec: StuntDynamicObstacle,
    val anchorDistMeters: Float,
    val anchorX: Float,
    val anchorY: Float,
    val anchorZ: Float,
    val tanX: Float,
    val tanY: Float,
    val tanZ: Float,
    val rightX: Float,
    val rightY: Float,
    val rightZ: Float,
    val upX: Float,
    val upY: Float,
    val upZ: Float
)

class StuntObstaclePose {
    var worldX: Float = 0f
    var worldY: Float = 0f
    var worldZ: Float = 0f
    var rightX: Float = 1f; var rightY: Float = 0f; var rightZ: Float = 0f
    var upX: Float = 0f; var upY: Float = 1f; var upZ: Float = 0f
    var fwdX: Float = 0f; var fwdY: Float = 0f; var fwdZ: Float = 1f
    var halfWidthM: Float = 1.6f
    var halfHeightM: Float = 1.3f
    var halfDepthM: Float = 1.1f
    var rollDeg: Float = 0f
    var anchorDistMeters: Float = 0f
}

/**
 * Single mathematical source of truth for open-ended 3D stunt courses:
 * parameterized along path distance s (meters), handling flat decks, launch ramps,
 * open chasm gaps (hasDeck = false), narrow precision beams, banked curves,
 * genuine 360-degree vertical loops (with slight lateral lane offset so entry/exit stay clean),
 * and full 360-degree helical corkscrew ribbons.
 */
class StuntCourseGeometry(
    val course: StuntCourse,
    val sampleStepMeters: Float = 2.0f
) {
    val sampleCount: Int
    val totalLengthMeters: Float
    val finishLineDistanceMeters: Float
    val segmentSpans: List<StuntSegmentSpan>
    val checkpointDistances: FloatArray
    val resolvedObstacles: List<ResolvedDynamicObstacle>

    val sampleDist: FloatArray
    val hasDeck: BooleanArray
    val segmentTypeAtSample: Array<StuntSegmentType>
    val halfWidth: FloatArray
    val posX: FloatArray
    val posY: FloatArray
    val posZ: FloatArray
    val tanX: FloatArray
    val tanY: FloatArray
    val tanZ: FloatArray
    val rightX: FloatArray
    val rightY: FloatArray
    val rightZ: FloatArray
    val upX: FloatArray
    val upY: FloatArray
    val upZ: FloatArray
    val slope: FloatArray
    val bankRad: FloatArray
    val twistRad: FloatArray
    val loopRadius: FloatArray
    val hasBoostPad: BooleanArray
    val hasCheckpoint: BooleanArray
    val checkpointIdxAtSample: IntArray

    var minX: Float = 0f; private set
    var maxX: Float = 0f; private set
    var minY: Float = 0f; private set
    var maxY: Float = 0f; private set
    var minZ: Float = 0f; private set
    var maxZ: Float = 0f; private set

    init {
        val rawLength = course.segments.sumOf { it.lengthMeters.toDouble() }.toFloat().coerceAtLeast(100f)
        val count = ((rawLength / sampleStepMeters).toInt() + 1).coerceAtLeast(60)
        sampleCount = count
        totalLengthMeters = rawLength

        sampleDist = FloatArray(count)
        hasDeck = BooleanArray(count)
        segmentTypeAtSample = Array(count) { StuntSegmentType.STRAIGHT }
        halfWidth = FloatArray(count)
        posX = FloatArray(count)
        posY = FloatArray(count)
        posZ = FloatArray(count)
        tanX = FloatArray(count)
        tanY = FloatArray(count)
        tanZ = FloatArray(count)
        rightX = FloatArray(count)
        rightY = FloatArray(count)
        rightZ = FloatArray(count)
        upX = FloatArray(count)
        upY = FloatArray(count)
        upZ = FloatArray(count)
        slope = FloatArray(count)
        bankRad = FloatArray(count)
        twistRad = FloatArray(count)
        loopRadius = FloatArray(count)
        hasBoostPad = BooleanArray(count)
        hasCheckpoint = BooleanArray(count)
        checkpointIdxAtSample = IntArray(count)

        val spans = ArrayList<StuntSegmentSpan>(course.segments.size)
        val cpList = ArrayList<Float>()
        cpList.add(0f) // checkpoint 0 = start pad

        val degToRad = (PI / 180.0).toFloat()
        var curX = 0f
        var curY = 24f // elevated above arena / canyon floor so chasms have real drop
        var curZ = 0f
        var headingRad = 0f // 0 = +Z forward

        var curDist = 0f
        var sCursor = 0
        var finishDist = rawLength - 30f

        minX = Float.MAX_VALUE; maxX = -Float.MAX_VALUE
        minY = Float.MAX_VALUE; maxY = -Float.MAX_VALUE
        minZ = Float.MAX_VALUE; maxZ = -Float.MAX_VALUE

        fun expandMinMax(x: Float, y: Float, z: Float) {
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }

        for (segIdx in course.segments.indices) {
            val seg = course.segments[segIdx]
            val startDist = curDist
            val endDist = startDist + seg.lengthMeters
            val startSampleIdx = sCursor

            if (seg.type == StuntSegmentType.FINISH_PLATFORM) {
                finishDist = startDist + 24f
            }
            if (seg.hasCheckpoint) {
                cpList.add(startDist + 14f)
            }
            val cpNum = (cpList.size - 1).coerceAtLeast(0)

            val segStartHeading = headingRad
            val segStartX = curX
            val segStartY = curY
            val segStartZ = curZ
            val totalCurveRad = seg.curveAngleDeg * degToRad
            val totalTwistRad = seg.corkscrewTwistDeg * degToRad
            val segBankRad = seg.bankingDeg * degToRad
            val horizFwdX = sin(segStartHeading)
            val horizFwdZ = cos(segStartHeading)
            val horizRightX = cos(segStartHeading)
            val horizRightZ = -sin(segStartHeading)

            while (sCursor < count) {
                val d = min(sCursor * sampleStepMeters, rawLength)
                if (d > endDist + 1e-4f && segIdx < course.segments.lastIndex) break
                val t = ((d - startDist) / seg.lengthMeters.coerceAtLeast(0.01f)).coerceIn(0f, 1f)

                sampleDist[sCursor] = d
                hasDeck[sCursor] = seg.type != StuntSegmentType.GAP
                segmentTypeAtSample[sCursor] = seg.type
                halfWidth[sCursor] = seg.halfWidthMeters
                loopRadius[sCursor] = seg.loopRadiusMeters
                hasBoostPad[sCursor] = seg.hasBoostPad && t in 0.25f..0.78f
                hasCheckpoint[sCursor] = seg.hasCheckpoint && t in 0.14f..0.22f
                checkpointIdxAtSample[sCursor] = cpNum

                val px: Float
                val py: Float
                val pz: Float
                var tx: Float
                var ty: Float
                var tz: Float
                var rx: Float
                var ry: Float
                var rz: Float
                var ux: Float
                var uy: Float
                var uz: Float
                var sSlope = 0f
                var sBank = 0f
                var sTwist = 0f

                when (seg.type) {
                    StuntSegmentType.VERTICAL_LOOP -> {
                        val r = seg.loopRadiusMeters.coerceAtLeast(16f)
                        val theta = t * (2f * PI.toFloat())
                        // Lateral stagger of 14.5m across loop so entry & exit rails sit cleanly side-by-side
                        val latShift = 15.2f * (0.5f - 0.5f * cos(theta * 0.5f))
                        val along = sin(theta) * r
                        val lift = (1f - cos(theta)) * r
                        px = segStartX + horizFwdX * along + horizRightX * latShift
                        py = segStartY + lift
                        pz = segStartZ + horizFwdZ * along + horizRightZ * latShift

                        // Tangent: (cos(theta)*fwd + sin(theta)*worldUp) blended slightly with lateral stagger
                        val dLatDt = (15.2f * 0.25f * sin(theta * 0.5f)) / r
                        tx = cos(theta) * horizFwdX + dLatDt * horizRightX
                        ty = sin(theta)
                        tz = cos(theta) * horizFwdZ + dLatDt * horizRightZ
                        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                        tx /= tLen; ty /= tLen; tz /= tLen

                        // Radial inward up vector: (-sin(theta)*fwd + cos(theta)*worldUp)
                        ux = -sin(theta) * horizFwdX
                        uy = cos(theta)
                        uz = -sin(theta) * horizFwdZ
                        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
                        ux /= uLen; uy /= uLen; uz /= uLen

                        // right = tan x up (Right-hand track rule: cross of forward & up yields left or right; check sign!)
                        // When theta=0, tan=(0,0,1), up=(0,1,0). horizRight=(1,0,0).
                        // Notice up x tan = (1,0,0) = right!
                        rx = uy * tz - uz * ty
                        ry = uz * tx - ux * tz
                        rz = ux * ty - uy * tx
                        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
                        rx /= rLen; ry /= rLen; rz /= rLen
                        // Re-orthogonalize up = tan x right (actually right x tan = (1,0,0) x (0,0,1) = (0,-1,0), so tan x right = (0,1,0))
                        ux = ty * rz - tz * ry
                        uy = tz * rx - tx * rz
                        uz = tx * ry - ty * rx
                        sSlope = ty
                    }

                    StuntSegmentType.CORKSCREW -> {
                        val h = segStartHeading + totalCurveRad * t
                        // Analytical chord arc along smooth yaw turn
                        val avgH = segStartHeading + totalCurveRad * t * 0.5f
                        val chordScale = if (abs(totalCurveRad * t) > 1e-4f) {
                            sin(totalCurveRad * t * 0.5f) / (totalCurveRad * t * 0.5f)
                        } else 1f
                        val distHere = seg.lengthMeters * t * chordScale
                        val bellLift = sin(t * PI.toFloat()) * 4.5f
                        px = segStartX + sin(avgH) * distHere
                        py = segStartY + seg.elevationDeltaMeters * t + bellLift
                        pz = segStartZ + cos(avgH) * distHere

                        val dSlopeY = (seg.elevationDeltaMeters + cos(t * PI.toFloat()) * 4.5f * PI.toFloat()) / seg.lengthMeters.coerceAtLeast(1f)
                        tx = sin(h)
                        ty = dSlopeY
                        tz = cos(h)
                        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                        tx /= tLen; ty /= tLen; tz /= tLen

                        // Base un-twisted right/up
                        var brx = cos(h)
                        var bry = 0f
                        var brz = -sin(h)
                        val brLen = sqrt(brx * brx + brz * brz).coerceAtLeast(1e-5f)
                        brx /= brLen; brz /= brLen
                        val bux = ty * brz - tz * bry
                        val buy = tz * brx - tx * brz
                        val buz = tx * bry - ty * brx

                        // Smooth ease-in/out roll twist across 360 degrees
                        val smoothT = t * t * (3f - 2f * t)
                        sTwist = totalTwistRad * smoothT
                        val ct = cos(sTwist)
                        val st = sin(sTwist)
                        rx = brx * ct - bux * st
                        ry = bry * ct - buy * st
                        rz = brz * ct - buz * st
                        ux = bux * ct + brx * st
                        uy = buy * ct + bry * st
                        uz = buz * ct + brz * st
                        sSlope = ty
                        sBank = sTwist
                    }

                    else -> {
                        // Straight, ramp, gap, narrow beam, curve, banked curve
                        val h = segStartHeading + totalCurveRad * t
                        val avgH = segStartHeading + totalCurveRad * t * 0.5f
                        val chordScale = if (abs(totalCurveRad * t) > 1e-4f) {
                            sin(totalCurveRad * t * 0.5f) / (totalCurveRad * t * 0.5f)
                        } else 1f
                        val horizLen = sqrt(max(1f, seg.lengthMeters * seg.lengthMeters - seg.elevationDeltaMeters * seg.elevationDeltaMeters))
                        val distHere = horizLen * t * chordScale
                        val smoothRampY = if (seg.type == StuntSegmentType.RAMP) {
                            // Progressive kicker curve so launch angle ramps cleanly to a steep takeoff lip
                            val powT = t * t * 0.55f + t * 0.45f
                            seg.elevationDeltaMeters * powT
                        } else {
                            seg.elevationDeltaMeters * t
                        }
                        px = segStartX + sin(avgH) * distHere
                        py = segStartY + smoothRampY
                        pz = segStartZ + cos(avgH) * distHere

                        val dyDt = if (seg.type == StuntSegmentType.RAMP) {
                            seg.elevationDeltaMeters * (1.10f * t + 0.45f) / seg.lengthMeters.coerceAtLeast(1f)
                        } else {
                            seg.elevationDeltaMeters / seg.lengthMeters.coerceAtLeast(1f)
                        }
                        tx = sin(h)
                        ty = dyDt
                        tz = cos(h)
                        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
                        tx /= tLen; ty /= tLen; tz /= tLen

                        var brx = cos(h)
                        var bry = 0f
                        var brz = -sin(h)
                        val brLen = sqrt(brx * brx + brz * brz).coerceAtLeast(1e-5f)
                        brx /= brLen; brz /= brLen
                        val bux = ty * brz - tz * bry
                        val buy = tz * brx - tx * brz
                        val buz = tx * bry - ty * brx

                        // Smoothly envelope banking in/out on curves so entry & exit are seamless
                        val bankWeight = if (abs(segBankRad) > 0.01f) sin(t * PI.toFloat()).coerceIn(0f, 1f) else 0f
                        sBank = segBankRad * bankWeight
                        val cb = cos(sBank)
                        val sb = sin(sBank)
                        rx = brx * cb - bux * sb
                        ry = bry * cb - buy * sb
                        rz = brz * cb - buz * sb
                        ux = bux * cb + brx * sb
                        uy = buy * cb + bry * sb
                        uz = buz * cb + brz * sb
                        sSlope = ty
                    }
                }

                posX[sCursor] = px; posY[sCursor] = py; posZ[sCursor] = pz
                tanX[sCursor] = tx; tanY[sCursor] = ty; tanZ[sCursor] = tz
                rightX[sCursor] = rx; rightY[sCursor] = ry; rightZ[sCursor] = rz
                upX[sCursor] = ux; upY[sCursor] = uy; upZ[sCursor] = uz
                slope[sCursor] = sSlope
                bankRad[sCursor] = sBank
                twistRad[sCursor] = sTwist

                expandMinMax(px, py, pz)
                sCursor++
            }

            // Advance world endpoint accurately for next segment
            when (seg.type) {
                StuntSegmentType.VERTICAL_LOOP -> {
                    curX = segStartX + horizRightX * 15.2f
                    curY = segStartY
                    curZ = segStartZ + horizRightZ * 15.2f
                }
                StuntSegmentType.CORKSCREW -> {
                    val avgH = segStartHeading + totalCurveRad * 0.5f
                    val chordScale = if (abs(totalCurveRad) > 1e-4f) {
                        sin(totalCurveRad * 0.5f) / (totalCurveRad * 0.5f)
                    } else 1f
                    val distHere = seg.lengthMeters * chordScale
                    curX = segStartX + sin(avgH) * distHere
                    curY = segStartY + seg.elevationDeltaMeters
                    curZ = segStartZ + cos(avgH) * distHere
                    headingRad += totalCurveRad
                }
                else -> {
                    val avgH = segStartHeading + totalCurveRad * 0.5f
                    val chordScale = if (abs(totalCurveRad) > 1e-4f) {
                        sin(totalCurveRad * 0.5f) / (totalCurveRad * 0.5f)
                    } else 1f
                    val horizLen = sqrt(max(1f, seg.lengthMeters * seg.lengthMeters - seg.elevationDeltaMeters * seg.elevationDeltaMeters))
                    val distHere = horizLen * chordScale
                    curX = segStartX + sin(avgH) * distHere
                    curY = segStartY + seg.elevationDeltaMeters
                    curZ = segStartZ + cos(avgH) * distHere
                    headingRad += totalCurveRad
                }
            }

            spans.add(
                StuntSegmentSpan(
                    segment = seg,
                    startDist = startDist,
                    endDist = endDist,
                    startSampleIdx = startSampleIdx,
                    endSampleIdx = (sCursor - 1).coerceAtLeast(startSampleIdx)
                )
            )
            curDist = endDist
        }

        finishLineDistanceMeters = finishDist.coerceIn(100f, totalLengthMeters)
        segmentSpans = spans
        checkpointDistances = cpList.toFloatArray()

        val obsTmp = StuntSurfaceSample()
        val resolved = ArrayList<ResolvedDynamicObstacle>(course.dynamicObstacles.size)
        for (obs in course.dynamicObstacles) {
            val span = spans.firstOrNull { it.segment.id == obs.segmentId } ?: continue
            val anchorDist = span.startDist + (span.endDist - span.startDist) * obs.segmentT.coerceIn(0.05f, 0.95f)
            sampleAtDistance(anchorDist, obsTmp)
            resolved.add(
                ResolvedDynamicObstacle(
                    spec = obs,
                    anchorDistMeters = anchorDist,
                    anchorX = obsTmp.posX,
                    anchorY = obsTmp.posY,
                    anchorZ = obsTmp.posZ,
                    tanX = obsTmp.tanX,
                    tanY = obsTmp.tanY,
                    tanZ = obsTmp.tanZ,
                    rightX = obsTmp.rightX,
                    rightY = obsTmp.rightY,
                    rightZ = obsTmp.rightZ,
                    upX = obsTmp.upX,
                    upY = obsTmp.upY,
                    upZ = obsTmp.upZ
                )
            )
        }
        resolvedObstacles = resolved
    }

    fun sampleAtDistance(distMeters: Float, out: StuntSurfaceSample) {
        val clamped = distMeters.coerceIn(0f, totalLengthMeters)
        val f = clamped / sampleStepMeters
        val i0 = f.toInt().coerceIn(0, sampleCount - 1)
        val i1 = (i0 + 1).coerceAtMost(sampleCount - 1)
        val a = (f - i0).coerceIn(0f, 1f)

        out.distanceMeters = clamped
        val nearest = if (a < 0.5f) i0 else i1
        out.hasDeck = hasDeck[i0] && hasDeck[i1]
        out.segmentType = segmentTypeAtSample[nearest]
        out.halfWidth = halfWidth[i0] + (halfWidth[i1] - halfWidth[i0]) * a
        out.posX = posX[i0] + (posX[i1] - posX[i0]) * a
        out.posY = posY[i0] + (posY[i1] - posY[i0]) * a
        out.posZ = posZ[i0] + (posZ[i1] - posZ[i0]) * a

        var tx = tanX[i0] + (tanX[i1] - tanX[i0]) * a
        var ty = tanY[i0] + (tanY[i1] - tanY[i0]) * a
        var tz = tanZ[i0] + (tanZ[i1] - tanZ[i0]) * a
        val tLen = sqrt(tx * tx + ty * ty + tz * tz).coerceAtLeast(1e-5f)
        tx /= tLen; ty /= tLen; tz /= tLen
        out.tanX = tx; out.tanY = ty; out.tanZ = tz

        var rx = rightX[i0] + (rightX[i1] - rightX[i0]) * a
        var ry = rightY[i0] + (rightY[i1] - rightY[i0]) * a
        var rz = rightZ[i0] + (rightZ[i1] - rightZ[i0]) * a
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
        rx /= rLen; ry /= rLen; rz /= rLen
        out.rightX = rx; out.rightY = ry; out.rightZ = rz

        var ux = upX[i0] + (upX[i1] - upX[i0]) * a
        var uy = upY[i0] + (upY[i1] - upY[i0]) * a
        var uz = upZ[i0] + (upZ[i1] - upZ[i0]) * a
        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
        out.upX = ux / uLen; out.upY = uy / uLen; out.upZ = uz / uLen

        out.slope = slope[i0] + (slope[i1] - slope[i0]) * a
        out.bankRad = bankRad[i0] + (bankRad[i1] - bankRad[i0]) * a
        out.twistRad = twistRad[i0] + (twistRad[i1] - twistRad[i0]) * a
        out.loopRadius = loopRadius[nearest]
        out.hasBoostPad = hasBoostPad[nearest]
        out.hasCheckpoint = hasCheckpoint[nearest]
        out.checkpointIndex = checkpointIdxAtSample[nearest]
    }

    /**
     * Finds the closest path point in [hintDist - 25m, hintDist + 65m] in XZ for airborne landing & shadow queries.
     */
    fun projectWorldPointXZ(wx: Float, wz: Float, hintDist: Float): StuntProjectionResult {
        val startS = ((hintDist - 24f) / sampleStepMeters).toInt().coerceIn(0, sampleCount - 1)
        val endS = ((hintDist + 64f) / sampleStepMeters).toInt().coerceIn(startS, sampleCount - 1)

        var bestS = startS
        var bestDistSq = Float.MAX_VALUE
        for (s in startS..endS) {
            val dx = wx - posX[s]
            val dz = wz - posZ[s]
            val d2 = dx * dx + dz * dz
            if (d2 < bestDistSq) {
                bestDistSq = d2
                bestS = s
            }
        }

        // Sub-sample refinement against neighbor segment
        val sPrev = (bestS - 1).coerceAtLeast(0)
        val sNext = (bestS + 1).coerceAtMost(sampleCount - 1)
        val candDist: Float
        val rx: Float
        val rz: Float
        val cx: Float
        val cy: Float
        val cz: Float
        val hw: Float
        val deck: Boolean

        if (bestS < sNext) {
            val sx = posX[sNext] - posX[bestS]
            val sz = posZ[sNext] - posZ[bestS]
            val segLenSq = (sx * sx + sz * sz).coerceAtLeast(1e-4f)
            val tNext = (((wx - posX[bestS]) * sx + (wz - posZ[bestS]) * sz) / segLenSq).coerceIn(0f, 1f)
            if (tNext > 0.01f) {
                candDist = sampleDist[bestS] + (sampleDist[sNext] - sampleDist[bestS]) * tNext
                cx = posX[bestS] + sx * tNext
                cy = posY[bestS] + (posY[sNext] - posY[bestS]) * tNext
                cz = posZ[bestS] + sz * tNext
                rx = rightX[bestS] + (rightX[sNext] - rightX[bestS]) * tNext
                rz = rightZ[bestS] + (rightZ[sNext] - rightZ[bestS]) * tNext
                hw = halfWidth[bestS] + (halfWidth[sNext] - halfWidth[bestS]) * tNext
                deck = hasDeck[bestS] && hasDeck[sNext]
            } else if (sPrev < bestS) {
                val pxSeg = posX[bestS] - posX[sPrev]
                val pzSeg = posZ[bestS] - posZ[sPrev]
                val pLenSq = (pxSeg * pxSeg + pzSeg * pzSeg).coerceAtLeast(1e-4f)
                val tPrev = (((wx - posX[sPrev]) * pxSeg + (wz - posZ[sPrev]) * pzSeg) / pLenSq).coerceIn(0f, 1f)
                candDist = sampleDist[sPrev] + (sampleDist[bestS] - sampleDist[sPrev]) * tPrev
                cx = posX[sPrev] + pxSeg * tPrev
                cy = posY[sPrev] + (posY[bestS] - posY[sPrev]) * tPrev
                cz = posZ[sPrev] + pzSeg * tPrev
                rx = rightX[sPrev] + (rightX[bestS] - rightX[sPrev]) * tPrev
                rz = rightZ[sPrev] + (rightZ[bestS] - rightZ[sPrev]) * tPrev
                hw = halfWidth[sPrev] + (halfWidth[bestS] - halfWidth[sPrev]) * tPrev
                deck = hasDeck[sPrev] && hasDeck[bestS]
            } else {
                candDist = sampleDist[bestS]
                cx = posX[bestS]; cy = posY[bestS]; cz = posZ[bestS]
                rx = rightX[bestS]; rz = rightZ[bestS]
                hw = halfWidth[bestS]; deck = hasDeck[bestS]
            }
        } else {
            candDist = sampleDist[bestS]
            cx = posX[bestS]; cy = posY[bestS]; cz = posZ[bestS]
            rx = rightX[bestS]; rz = rightZ[bestS]
            hw = halfWidth[bestS]; deck = hasDeck[bestS]
        }

        val dx = wx - cx
        val dz = wz - cz
        val lat = dx * rx + dz * rz
        return StuntProjectionResult(
            distanceMeters = candDist,
            lateralMeters = lat,
            deckY = cy,
            halfWidth = hw,
            hasDeck = deck,
            isWithinDeckWidth = deck && abs(lat) <= hw + 0.55f,
            distanceSq = dx * dx + dz * dz
        )
    }

    fun sampleDynamicObstaclePose(index: Int, timeSec: Float, outPose: StuntObstaclePose) {
        val r = resolvedObstacles[index]
        val spec = r.spec
        val twoPi = (2.0 * PI).toFloat()
        val phase = timeSec * spec.speedHz * twoPi + spec.phaseOffsetRad

        val lat: Float
        val lift: Float
        val roll: Float

        when (spec.motion) {
            StuntObstacleMotion.SWEEPER_X -> {
                lat = sin(phase) * spec.amplitudeM
                lift = spec.baseHeightOffsetM
                roll = 0f
            }
            StuntObstacleMotion.PISTON_Y -> {
                lat = 0f
                val liftWave = 0.5f - 0.5f * cos(phase)
                lift = spec.baseHeightOffsetM + liftWave * spec.amplitudeM
                roll = 0f
            }
            StuntObstacleMotion.PENDULUM_ARC -> {
                val swingRad = sin(phase) * 0.78f
                val pivotH = spec.baseHeightOffsetM + spec.amplitudeM
                lat = sin(swingRad) * spec.amplitudeM
                lift = pivotH - cos(swingRad) * spec.amplitudeM
                roll = swingRad * (180.0 / PI).toFloat()
            }
            StuntObstacleMotion.GATE_BLADE -> {
                lat = 0f
                lift = spec.baseHeightOffsetM
                roll = ((timeSec * spec.speedHz * 360f) + spec.phaseOffsetRad * (180.0 / PI).toFloat()) % 360f
            }
        }

        outPose.worldX = r.anchorX + r.rightX * lat + r.upX * lift
        outPose.worldY = r.anchorY + r.rightY * lat + r.upY * lift
        outPose.worldZ = r.anchorZ + r.rightZ * lat + r.upZ * lift
        outPose.rightX = r.rightX; outPose.rightY = r.rightY; outPose.rightZ = r.rightZ
        outPose.upX = r.upX; outPose.upY = r.upY; outPose.upZ = r.upZ
        outPose.fwdX = r.tanX; outPose.fwdY = r.tanY; outPose.fwdZ = r.tanZ
        outPose.halfWidthM = spec.halfWidthM
        outPose.halfHeightM = spec.halfHeightM
        outPose.halfDepthM = spec.halfDepthM
        outPose.rollDeg = roll
        outPose.anchorDistMeters = r.anchorDistMeters
    }

    fun getSegmentIdAtDistance(distMeters: Float): String {
        for (i in segmentSpans.indices) {
            val sp = segmentSpans[i]
            if (distMeters <= sp.endDist + 1e-3f) return sp.segment.id
        }
        return segmentSpans.lastOrNull()?.segment?.id ?: ""
    }

    fun getTotalGapsCount(): Int = course.segments.count { it.type == StuntSegmentType.GAP }
    fun hasVerticalLoop(): Boolean = course.segments.any { it.type == StuntSegmentType.VERTICAL_LOOP }
    fun hasCorkscrew(): Boolean = course.segments.any { it.type == StuntSegmentType.CORKSCREW }
}
