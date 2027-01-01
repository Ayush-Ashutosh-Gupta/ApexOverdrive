package com.example.engine.gl

import com.example.engine.PhysicsEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Responsive, road-readable 3D chase camera anchored cleanly behind the player.
 * - Tracks road forward look-ahead tangent with only a subtle share (~22%) of vehicle travel-slip
 *   so steering carves the vehicle across the lane without spinning the horizon.
 * - Smoothly follows lateral lane position without rubber-banding or per-frame allocations.
 */
class ChaseCamera3D {
    var posX: Float = 0f; private set
    var posY: Float = 3f; private set
    var posZ: Float = -6f; private set

    var targetX: Float = 0f; private set
    var targetY: Float = 1f; private set
    var targetZ: Float = 10f; private set

    var upX: Float = 0f; private set
    var upY: Float = 1f; private set
    var upZ: Float = 0f; private set

    var fovDeg: Float = 56f; private set

    private var smoothedHeadingRad: Float = 0f
    private var smoothedCamLatMeters: Float = 0f
    private var smoothedSteerBias: Float = 0f
    private var smoothedBank: Float = 0f
    private var smoothedFollowDist: Float = 6.2f
    private var smoothedCamHeight: Float = 2.35f
    private var smoothedLookSlopeY: Float = 0f
    private var smoothedCarY: Float = 0f
    private var smoothedPosX: Float = 0f
    private var smoothedPosY: Float = 0f
    private var smoothedPosZ: Float = 0f
    private var smoothedTargetX: Float = 0f
    private var smoothedTargetY: Float = 0f
    private var smoothedTargetZ: Float = 0f
    private var initialized: Boolean = false

    private val playerSample = SplineSample()
    private val camSample = SplineSample()
    private val lookSample = SplineSample()

    fun reset(spline: TrackSpline3D, trackLength: Float, playerZ: Float, playerX: Float) {
        val uPlayer = playerZ / trackLength.coerceAtLeast(1f)
        spline.sampleAtNormalized(uPlayer, playerSample)
        val halfW = playerSample.halfWidth
        val latM = playerX * halfW
        val carX = playerSample.posX + playerSample.rightX * latM
        val carY = playerSample.posY + playerSample.rightY * latM
        val carZ = playerSample.posZ + playerSample.rightZ * latM

        smoothedHeadingRad = atan2(playerSample.tanX, playerSample.tanZ)
        smoothedCamLatMeters = latM
        smoothedSteerBias = 0f
        smoothedBank = playerSample.bankRad
        smoothedFollowDist = 6.1f
        smoothedCamHeight = 2.35f
        smoothedLookSlopeY = playerSample.tanY

        posX = carX - playerSample.tanX * smoothedFollowDist + playerSample.upX * smoothedCamHeight
        posY = carY - playerSample.tanY * smoothedFollowDist + playerSample.upY * smoothedCamHeight
        posZ = carZ - playerSample.tanZ * smoothedFollowDist + playerSample.upZ * smoothedCamHeight

        targetX = carX + playerSample.tanX * 15f
        targetY = carY + playerSample.tanY * 15f + 0.92f
        targetZ = carZ + playerSample.tanZ * 15f

        smoothedCarY = carY
        smoothedPosX = posX; smoothedPosY = posY; smoothedPosZ = posZ
        smoothedTargetX = targetX; smoothedTargetY = targetY; smoothedTargetZ = targetZ
        upX = 0f; upY = 1f; upZ = 0f
        fovDeg = 56f
        initialized = true
    }

    fun update(
        dt: Float,
        spline: TrackSpline3D,
        snapshot: RenderWorldSnapshot,
        cameraFollowStrength: Float = 1.0f
    ) {
        val delta = dt.coerceIn(0.001f, 0.05f)
        val followGain = cameraFollowStrength.coerceIn(0.4f, 1.5f)
        val trackLen = snapshot.trackLength.coerceAtLeast(1f)
        val splineLen = spline.totalLengthMeters.coerceAtLeast(100f)
        val uPlayer = snapshot.playerZ / trackLen
        spline.sampleAtNormalized(uPlayer, playerSample)

        if (!initialized) {
            reset(spline, trackLen, snapshot.playerZ, snapshot.playerX)
        }

        val speedNorm = (snapshot.speedKmh / 315f).coerceIn(0f, 1.15f)
        val lookAheadDist = (14f + speedNorm * 10f) / splineLen
        spline.sampleAtNormalized(uPlayer + lookAheadDist, lookSample)

        val halfW = playerSample.halfWidth
        val carX: Float
        val carY: Float
        val carZ: Float
        val carLatMeters: Float
        val targetHeadingRad: Float

        val roadHeadingRad = atan2(playerSample.tanX, playerSample.tanZ)
        val lookRoadHeadingRad = atan2(lookSample.tanX, lookSample.tanZ)
        val roadHorizonRad = PhysicsEngine.wrapAngleRad(
            roadHeadingRad + PhysicsEngine.wrapAngleRad(lookRoadHeadingRad - roadHeadingRad) * 0.28f
        )

        if (snapshot.hasWorldPose) {
            carX = snapshot.worldX
            carY = snapshot.worldY + snapshot.suspensionOffset * 0.16f
            carZ = snapshot.worldZ
            carLatMeters = (carX - playerSample.posX) * playerSample.rightX +
                (carZ - playerSample.posZ) * playerSample.rightZ
            // Follow road look-ahead tangent with only a subtle (~22%) share of car travel-slip yaw
            // so steering visibly turns the car across the road rather than spinning the horizon.
            val headingOffset = PhysicsEngine.wrapAngleRad(snapshot.headingRad - roadHeadingRad)
            val slipYawShare = (headingOffset * 0.22f).coerceIn(-0.18f, 0.18f)
            targetHeadingRad = PhysicsEngine.wrapAngleRad(roadHorizonRad + slipYawShare)
        } else {
            carLatMeters = snapshot.playerX * halfW
            carX = playerSample.posX + playerSample.rightX * carLatMeters
            carY = playerSample.posY + playerSample.rightY * carLatMeters + snapshot.suspensionOffset * 0.16f
            carZ = playerSample.posZ + playerSample.rightZ * carLatMeters
            targetHeadingRad = roadHorizonRad
        }

        val dampHead = 1f - exp(-(6.5f + 4.2f * followGain) * (1f - 0.28f * speedNorm.coerceAtMost(1f)) * delta)
        val dampLat = 1f - exp(-(8.0f + 4.0f * followGain) * delta)
        val dampSteer = 1f - exp(-7.0f * delta)
        val dampBank = 1f - exp(-5.5f * delta)
        val dampDist = 1f - exp(-4.8f * delta)
        val dampHeight = 1f - exp(-7.0f * delta)
        val dampPos = 1f - exp(-(46f + 8f * followGain) * delta)
        val dampTarget = 1f - exp(-(14f + 4f * followGain) * delta)

        val headingDiff = PhysicsEngine.wrapAngleRad(targetHeadingRad - smoothedHeadingRad)
        smoothedHeadingRad = PhysicsEngine.wrapAngleRad(smoothedHeadingRad + headingDiff * dampHead)

        val desiredCamLat = carLatMeters * (0.76f + 0.13f * followGain).coerceIn(0.76f, 1.0f)
        smoothedCamLatMeters += (desiredCamLat - smoothedCamLatMeters) * dampLat
        // Soft lag limit (no hard snap): pull smoothly if the camera falls too far behind
        val maxLatLag = 1.35f
        val latLag = carLatMeters - smoothedCamLatMeters
        if (abs(latLag) > maxLatLag) {
            val excess = abs(latLag) - maxLatLag
            smoothedCamLatMeters += (if (latLag > 0f) 1f else -1f) * excess * dampLat
        }
        smoothedCarY += (carY - smoothedCarY) * dampHeight

        smoothedSteerBias += (snapshot.steerInput - smoothedSteerBias) * dampSteer
        smoothedBank += (playerSample.bankRad - smoothedBank) * dampBank
        smoothedLookSlopeY += (lookSample.tanY - smoothedLookSlopeY) * dampHeight

        // Countdown cinematic gantry sweep -> smoothly blends into chase boom pose before GO
        if (snapshot.isCountdown) {
            val t = (snapshot.countdownSec / 3.6f).coerceIn(0f, 1f)
            val sweepAngle = t * (PI.toFloat() * 0.40f)
            val backDist = 6.0f + t * 4.2f
            val liftH = 2.32f + t * 1.9f
            val camOffsetRight = sin(sweepAngle) * 4.8f

            val uBehindCd = uPlayer - (backDist / splineLen)
            spline.sampleAtNormalized(uBehindCd, camSample)
            val blendTail = (snapshot.countdownSec / 0.65f).coerceIn(0f, 1f)

            val gantryX = carX - playerSample.tanX * backDist + playerSample.rightX * camOffsetRight + playerSample.upX * liftH
            val gantryY = carY - playerSample.tanY * backDist + playerSample.rightY * camOffsetRight + playerSample.upY * liftH
            val gantryZ = carZ - playerSample.tanZ * backDist + playerSample.rightZ * camOffsetRight + playerSample.upZ * liftH

            val fwdX = sin(smoothedHeadingRad)
            val fwdZ = cos(smoothedHeadingRad)
            val chaseX = carX - fwdX * 6.0f
            val chaseY = camSample.posY + 2.32f
            val chaseZ = carZ - fwdZ * 6.0f

            posX = chaseX + (gantryX - chaseX) * blendTail
            posY = chaseY + (gantryY - chaseY) * blendTail
            posZ = chaseZ + (gantryZ - chaseZ) * blendTail
            smoothedPosX = posX; smoothedPosY = posY; smoothedPosZ = posZ

            val lookAheadCd = 8f + (1f - blendTail) * 7f
            targetX = carX + playerSample.tanX * lookAheadCd
            targetY = carY + smoothedLookSlopeY * lookAheadCd + 0.92f
            targetZ = carZ + playerSample.tanZ * lookAheadCd
            smoothedTargetX = targetX; smoothedTargetY = targetY; smoothedTargetZ = targetZ
            upX = 0f; upY = 1f; upZ = 0f
            fovDeg = 55f + (1f - blendTail) * 1f
            return
        }

        // Smooth chase boom behind vehicle's lane with crisp apex framing
        val targetFollowDist = 5.95f + speedNorm * 1.10f + (if (snapshot.isNitroActive) 0.42f else 0f)
        val targetCamHeight = 2.32f + (if (playerSample.isTunnel) -0.22f else 0f)
        smoothedFollowDist += (targetFollowDist - smoothedFollowDist) * dampDist
        smoothedCamHeight += (targetCamHeight - smoothedCamHeight) * dampHeight

        val backMeters = smoothedFollowDist
        val uBehind = uPlayer - (backMeters / splineLen)
        spline.sampleAtNormalized(uBehind, camSample)

        val fwdX = sin(smoothedHeadingRad)
        val fwdZ = cos(smoothedHeadingRad)

        val camAnchorX = playerSample.posX + playerSample.rightX * smoothedCamLatMeters
        val camAnchorZ = playerSample.posZ + playerSample.rightZ * smoothedCamLatMeters

        val desiredPosX = camAnchorX - fwdX * backMeters
        val desiredPosY = camSample.posY + (smoothedCarY - playerSample.posY) * 0.45f + smoothedCamHeight
        val desiredPosZ = camAnchorZ - fwdZ * backMeters
        smoothedPosX += (desiredPosX - smoothedPosX) * dampPos
        smoothedPosY += (desiredPosY - smoothedPosY) * dampPos
        smoothedPosZ += (desiredPosZ - smoothedPosZ) * dampPos
        posX = smoothedPosX
        posY = smoothedPosY
        posZ = smoothedPosZ

        // Controlled impact camera shake
        if (snapshot.cameraShake > 0.01f) {
            val s = snapshot.cameraShake.coerceAtMost(0.75f) * 0.30f
            posX += sin(snapshot.runTime * 57f) * s
            posY += sin(snapshot.runTime * 73f) * s * 0.7f
        }

        // Look ahead of the vehicle along chase tangent for clear road & corner visibility
        val lookCenterX = carX * 0.65f + camAnchorX * 0.35f
        val lookCenterZ = carZ * 0.65f + camAnchorZ * 0.35f
        val desiredTargetX = lookCenterX + fwdX * 15.5f
        val desiredTargetY = smoothedCarY + smoothedLookSlopeY * 15.5f + 0.94f
        val desiredTargetZ = lookCenterZ + fwdZ * 15.5f
        smoothedTargetX += (desiredTargetX - smoothedTargetX) * dampTarget
        smoothedTargetY += (desiredTargetY - smoothedTargetY) * dampTarget
        smoothedTargetZ += (desiredTargetZ - smoothedTargetZ) * dampTarget
        targetX = smoothedTargetX
        targetY = smoothedTargetY
        targetZ = smoothedTargetZ

        val camRoll = -smoothedBank * 0.20f + (smoothedSteerBias * 0.014f * speedNorm)
        val rawUpX = playerSample.upX * 0.24f + playerSample.rightX * (-camRoll)
        val rawUpY = 1.0f
        val rawUpZ = playerSample.upZ * 0.24f + playerSample.rightZ * (-camRoll)
        val upLen = sqrt(rawUpX * rawUpX + rawUpY * rawUpY + rawUpZ * rawUpZ).coerceAtLeast(1e-4f)
        upX = rawUpX / upLen
        upY = rawUpY / upLen
        upZ = rawUpZ / upLen

        val targetFov = 56f + speedNorm * 12.5f + (if (snapshot.isNitroActive) 5.0f else 0f) +
            (if (snapshot.isDriftBoostActive) 3.2f else 0f)
        fovDeg += (targetFov - fovDeg) * (1f - exp(-5.0f * delta))
    }
}
