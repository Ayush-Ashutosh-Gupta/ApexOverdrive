package com.example.engine.stunt

import com.example.engine.ControlShaping
import com.example.model.StuntSegmentType
import com.example.model.SurfaceType
import com.example.model.Vehicle
import com.example.model.VehiclePerformanceModel
import com.example.model.VehiclePerformanceProfile
import com.example.model.VehicleType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class StuntVehicleMode {
    GROUNDED,
    AIRBORNE,
    RECOVERING,
    FINISHED
}

enum class StuntLandingQuality {
    NONE,
    CLEAN,
    ROUGH,
    CRASH
}

/**
 * Genuine 60Hz 3D stunt physics simulation driven by Garage VehiclePerformanceModel.
 * Handles ramp launch impulse, real ballistic trajectories over chasm gaps, loop-the-loop
 * centripetal adhesion checks, mid-air flip/roll orientation control, swept deck landings,
 * and orthonormal orientation output (preventing gimbal lock in loops & flips).
 */
class StuntPhysicsEngine(
    val playerVehicle: Vehicle,
    val geometry: StuntCourseGeometry
) {
    val profile: VehiclePerformanceProfile = VehiclePerformanceModel.forVehicle(playerVehicle)
    val isBike: Boolean = playerVehicle.type == VehicleType.BIKE

    var mode: StuntVehicleMode = StuntVehicleMode.GROUNDED
    var lastLandingQuality: StuntLandingQuality = StuntLandingQuality.NONE

    // Course coordinates (used while GROUNDED & projected while AIRBORNE)
    var courseDist: Float = 8f
    var lateralMeters: Float = 0f
    var speedKmh: Float = 0f
    var lateralVelMs: Float = 0f

    // 3D World position & velocity (used seamlessly in both GROUNDED and AIRBORNE)
    var worldX: Float = 0f
    var worldY: Float = 24f
    var worldZ: Float = 8f
    var velX: Float = 0f
    var velY: Float = 0f
    var velZ: Float = 0f
    private var prevWorldY: Float = 24f

    // Orthonormal 3D chassis basis vectors (Right, Up, Forward) for gimbal-lock-free rendering
    var basisRightX: Float = 1f; var basisRightY: Float = 0f; var basisRightZ: Float = 0f
    var basisUpX: Float = 0f; var basisUpY: Float = 1f; var basisUpZ: Float = 0f
    var basisFwdX: Float = 0f; var basisFwdY: Float = 0f; var basisFwdZ: Float = 1f

    // Grounded aesthetics & drift
    var rollDeg: Float = 0f
    var pitchDeg: Float = 0f
    var driftAngle: Float = 0f
    var isDrifting: Boolean = false
    var suspensionOffset: Float = 0f
    private var suspensionVelocity: Float = 0f

    // Airborne trick tracking
    var airTimeSec: Float = 0f
    var peakHeightAboveDeck: Float = 0f
    var airPitchDeg: Float = 0f
    var airRollDeg: Float = 0f
    var airYawDeg: Float = 0f
    var accumAirPitchDeg: Float = 0f
    var accumAirRollDeg: Float = 0f
    var jumpedOverGap: Boolean = false
    private var airPitchRateDeg: Float = 0f
    private var airRollRateDeg: Float = 0f
    private var launchYawFwdX: Float = 0f
    private var launchYawFwdZ: Float = 1f

    // Camera impact shake & feedback events
    var impactIntensity: Float = 0f
    var boostPadTimer: Float = 0f

    // Recovery timer after crash or chasm fall
    var recoverTimerSec: Float = 0f
    var lastCrashReason: String = ""

    // Control shaping & asymmetric steering rack
    var steeringSensitivity: Float = 1.0f
    var steeringResponseCurve: Float = 0.35f
    var isAnalogSteerSource: Boolean = true
    var isTiltSteerSource: Boolean = false
    var filteredSteerInput: Float = 0f
        private set

    private val surfaceScratch = StuntSurfaceSample()
    private val behindScratch = StuntSurfaceSample()

    init {
        respawnAtDistance(8f)
    }

    fun respawnAtDistance(distMeters: Float) {
        val safeDist = distMeters.coerceIn(4f, (geometry.totalLengthMeters - 20f).coerceAtLeast(10f))
        geometry.sampleAtDistance(safeDist, surfaceScratch)
        mode = StuntVehicleMode.GROUNDED
        courseDist = safeDist
        lateralMeters = 0f
        speedKmh = if (safeDist > 20f) 58f else 0f
        lateralVelMs = 0f

        worldX = surfaceScratch.posX
        worldY = surfaceScratch.posY
        worldZ = surfaceScratch.posZ
        prevWorldY = worldY

        val spdMs = speedKmh / 3.6f
        velX = surfaceScratch.tanX * spdMs
        velY = surfaceScratch.tanY * spdMs
        velZ = surfaceScratch.tanZ * spdMs

        rollDeg = 0f
        pitchDeg = 0f
        driftAngle = 0f
        isDrifting = false
        suspensionOffset = 0f
        suspensionVelocity = 0f
        airTimeSec = 0f
        peakHeightAboveDeck = 0f
        airPitchDeg = 0f
        airRollDeg = 0f
        airYawDeg = 0f
        accumAirPitchDeg = 0f
        accumAirRollDeg = 0f
        jumpedOverGap = false
        airPitchRateDeg = 0f
        airRollRateDeg = 0f
        boostPadTimer = 0f
        recoverTimerSec = 0f
        impactIntensity = 0f
        filteredSteerInput = 0f
        lastLandingQuality = StuntLandingQuality.NONE

        setBasisFromVectors(
            surfaceScratch.rightX, surfaceScratch.rightY, surfaceScratch.rightZ,
            surfaceScratch.upX, surfaceScratch.upY, surfaceScratch.upZ,
            surfaceScratch.tanX, surfaceScratch.tanY, surfaceScratch.tanZ
        )
    }

    /**
     * Advances 1 fixed simulation step. Returns discrete events for stunt scoring/audio/UI.
     */
    fun step(
        dt: Float,
        steerInput: Float,
        throttleInput: Boolean,
        brakeInput: Boolean,
        isNitroActive: Boolean,
        airPitchInput: Float = 0f,
        airRollInput: Float? = null,
        onGapCleared: (peakHeightM: Float) -> Unit = {},
        onLandingEvaluated: (quality: StuntLandingQuality, flips: Int, rolls: Int, airSec: Float, peakH: Float, gapCleared: Boolean) -> Unit = { _, _, _, _, _, _ -> },
        onCrash: (reason: String) -> Unit = {},
        onBoostPad: () -> Unit = {}
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        val rawSteer = steerInput.coerceIn(-1f, 1f)
        val shapedSteer = if (isTiltSteerSource) {
            rawSteer
        } else {
            ControlShaping.shapeAxis(
                raw = rawSteer,
                sensitivity = steeringSensitivity * ControlShaping.speedSensitivityScale(speedKmh),
                responseCurve = steeringResponseCurve,
                deadzone = 0.02f
            )
        }
        val safeSteer = ControlShaping.stepSteeringRack(
            current = filteredSteerInput,
            targetInput = shapedSteer,
            dt = safeDt,
            speedKmh = speedKmh,
            turnInSpeedFactor = if (isBike) 1.12f else 1.0f,
            isAnalogDirect = isAnalogSteerSource
        )
        filteredSteerInput = safeSteer
        impactIntensity = max(0f, impactIntensity - safeDt * 2.8f)
        boostPadTimer = max(0f, boostPadTimer - safeDt)

        when (mode) {
            StuntVehicleMode.RECOVERING -> {
                recoverTimerSec = max(0f, recoverTimerSec - safeDt)
                // Gentle tumble / sink during recovery
                velY -= GRAVITY * 0.55f * safeDt
                worldX += velX * 0.25f * safeDt
                worldY += velY * 0.35f * safeDt
                worldZ += velZ * 0.25f * safeDt
                return
            }
            StuntVehicleMode.FINISHED -> {
                // Smooth Victory coasting deceleration
                speedKmh = max(0f, speedKmh - 55f * safeDt)
                val spdMs = speedKmh / 3.6f
                courseDist = (courseDist + spdMs * safeDt).coerceAtMost(geometry.totalLengthMeters - 4f)
                geometry.sampleAtDistance(courseDist, surfaceScratch)
                worldX = surfaceScratch.posX + surfaceScratch.rightX * lateralMeters
                worldY = surfaceScratch.posY + surfaceScratch.rightY * lateralMeters
                worldZ = surfaceScratch.posZ + surfaceScratch.rightZ * lateralMeters
                setBasisFromVectors(
                    surfaceScratch.rightX, surfaceScratch.rightY, surfaceScratch.rightZ,
                    surfaceScratch.upX, surfaceScratch.upY, surfaceScratch.upZ,
                    surfaceScratch.tanX, surfaceScratch.tanY, surfaceScratch.tanZ
                )
                rollDeg = moveTowardZero(rollDeg, 18f * safeDt)
                driftAngle = moveTowardZero(driftAngle, 24f * safeDt)
                return
            }
            StuntVehicleMode.GROUNDED -> {
                stepGrounded(safeDt, safeSteer, throttleInput, brakeInput, isNitroActive, onBoostPad)
            }
            StuntVehicleMode.AIRBORNE -> {
                stepAirborne(
                    dt = safeDt,
                    steer = safeSteer,
                    throttle = throttleInput,
                    brake = brakeInput,
                    nitro = isNitroActive,
                    airPitchInput = airPitchInput,
                    airRollInput = airRollInput,
                    onGapCleared = onGapCleared,
                    onLandingEvaluated = onLandingEvaluated,
                    onCrash = onCrash
                )
            }
        }
    }

    private fun stepGrounded(
        dt: Float,
        steer: Float,
        throttle: Boolean,
        brake: Boolean,
        nitro: Boolean,
        onBoostPad: () -> Unit
    ) {
        geometry.sampleAtDistance(courseDist, surfaceScratch)

        // Check boost pad trigger
        if (surfaceScratch.hasBoostPad && boostPadTimer <= 0f) {
            boostPadTimer = 0.85f
            speedKmh = max(speedKmh + 34f, profile.effectiveTopSpeedKmh * 0.86f)
            onBoostPad()
        }
        val activeBoost = nitro || boostPadTimer > 0f

        val maxBaseSpeed = profile.effectiveTopSpeedKmh
        val targetMax = if (activeBoost) maxBaseSpeed + profile.nitroExtraSpeedKmh + 18f else maxBaseSpeed
        val speedMs = speedKmh / 3.6f

        val aeroDrag = 0.5f * 1.225f * (speedMs * speedMs) * profile.dragCoeff * VehiclePerformanceModel.AERO_DRAG_SCALE
        val rollingDrag = 13f * geometry.course.surfaceType.rollingDragMultiplier
        val gradeForce = -surfaceScratch.slope * 24f

        val accelPower = profile.peakAccelPower * (if (activeBoost) profile.nitroAccelMultiplier * 1.15f else 1.0f)
        val netAccel = when {
            brake -> -profile.brakingDecelKmhPerSec - aeroDrag * 0.5f - rollingDrag
            throttle || activeBoost -> {
                val ratio = (speedKmh / targetMax).coerceIn(0f, 1.3f)
                val curve = (1.16f - ratio * 0.72f).coerceAtLeast(0.16f)
                accelPower * curve - aeroDrag - rollingDrag + gradeForce
            }
            else -> -aeroDrag * 0.8f - rollingDrag * 1.35f + gradeForce
        }

        speedKmh = (speedKmh + netAccel * dt).coerceIn(0f, targetMax + 35f)
        val newSpeedMs = speedKmh / 3.6f

        // Loop centripetal adhesion check: if upside down & too slow, detach and fall!
        if (surfaceScratch.segmentType == StuntSegmentType.VERTICAL_LOOP && surfaceScratch.upY < 0.05f) {
            val r = surfaceScratch.loopRadius.coerceAtLeast(18f)
            // Arcade calibrated adhesion threshold (~108 km/h at full inversion, smoothly lower on walls)
            val minSpeedMs = sqrt(GRAVITY * r * (-surfaceScratch.upY).coerceIn(0.1f, 1f)) * 0.72f
            if (newSpeedMs < minSpeedMs) {
                launchAirborne(
                    upwardKickMs = -2.2f,
                    forwardVelX = surfaceScratch.tanX * newSpeedMs,
                    forwardVelY = surfaceScratch.tanY * newSpeedMs,
                    forwardVelZ = surfaceScratch.tanZ * newSpeedMs
                )
                return
            }
        }

        // Speed-dependent steering authority & planted lateral grip (+steer = screen right = -right)
        val speedNorm = (speedKmh / maxBaseSpeed).coerceIn(0f, 1f)
        val lowSpeedScale = ((speedKmh - 1f) / 20f).coerceIn(0.30f, 1.0f)
        val highSpeedAuthority = 1f / (1f + max(0f, speedKmh - 115f) / 210f)
        val steerForce = -steer * profile.corneringAgility * 18.5f * lowSpeedScale * highSpeedAuthority
        val bankingPull = sin(surfaceScratch.bankRad) * 9.5f
        val centeringGrip = if (abs(steer) < 0.06f) 13.8f else 9.6f
        lateralVelMs += (steerForce + bankingPull) * dt
        lateralVelMs *= exp(-centeringGrip * dt)
        if (abs(steer) < 0.04f && abs(lateralVelMs) < 0.35f) {
            lateralVelMs = moveTowardZero(lateralVelMs, 5.5f * dt)
        }

        // Drift onset at high lateral speed + brake/max steer
        val wantDrift = speedKmh > 105f && (abs(steer) > 0.62f || (brake && abs(steer) > 0.28f))
        if (wantDrift) {
            isDrifting = true
            val targetSlip = steer * 21f
            driftAngle += (targetSlip - driftAngle) * (1f - exp(-7.5f * dt))
        } else {
            isDrifting = false
            driftAngle = moveTowardZero(driftAngle, 72f * dt)
        }

        // Body roll (+rollDeg = lean roof toward screen right; bikes lean into turns, cars roll subtly outward)
        val targetRoll = if (isBike) {
            steer * (10f + speedNorm * 18f)
        } else {
            -steer * (1.2f + speedNorm * 3.0f)
        }
        if (abs(steer) < 0.05f) {
            rollDeg = moveTowardZero(rollDeg, (if (isBike) 85f else 52f) * dt)
        } else {
            rollDeg += (targetRoll - rollDeg) * (1f - exp(-10f * dt))
        }

        // Longitudinal pitch squat / dive
        val targetPitch = when {
            brake && speedKmh > 12f -> -3.0f
            throttle && speedKmh > 10f -> 1.8f
            else -> 0f
        }
        pitchDeg += (targetPitch - pitchDeg) * (1f - exp(-9f * dt))

        // Suspension spring damper
        val springForce = -110f * suspensionOffset - 16f * suspensionVelocity
        suspensionVelocity += springForce * dt
        suspensionOffset = (suspensionOffset + suspensionVelocity * dt).coerceIn(-0.40f, 0.35f)

        // Advance along course
        val prevDist = courseDist
        courseDist = (courseDist + newSpeedMs * dt).coerceAtMost(geometry.totalLengthMeters)
        lateralMeters += lateralVelMs * dt

        geometry.sampleAtDistance(courseDist, surfaceScratch)

        // Check takeoff trigger: entering GAP OR driving off the side edge of a deck / narrow beam!
        val walkedOffEdge = abs(lateralMeters) > surfaceScratch.halfWidth + 0.58f
        if (!surfaceScratch.hasDeck || walkedOffEdge) {
            // Sample just behind ramp lip for clean upward tangent launch vector
            geometry.sampleAtDistance((prevDist - 0.5f).coerceAtLeast(0f), behindScratch)
            val launchTanX = behindScratch.tanX
            val launchTanY = behindScratch.tanY
            val launchTanZ = behindScratch.tanZ
            val isRamp = behindScratch.segmentType == StuntSegmentType.RAMP
            val forwardV = newSpeedMs * (if (isRamp && activeBoost) 1.04f else 1.0f)
            val horizScale = if (isRamp) 0.78f else 0.96f
            val vertScale = if (isRamp) 0.48f else 0.95f

            val rampBoostUp = when {
                isRamp -> 2.5f
                walkedOffEdge -> 0.8f
                else -> 1.2f
            }
            launchAirborne(
                upwardKickMs = rampBoostUp,
                forwardVelX = launchTanX * forwardV * horizScale + behindScratch.rightX * lateralVelMs,
                forwardVelY = launchTanY * forwardV * vertScale + rampBoostUp,
                forwardVelZ = launchTanZ * forwardV * horizScale + behindScratch.rightZ * lateralVelMs
            )
            return
        }

        // Sync world coordinates & basis while firmly grounded
        prevWorldY = worldY
        worldX = surfaceScratch.posX + surfaceScratch.rightX * lateralMeters
        worldY = surfaceScratch.posY + surfaceScratch.rightY * lateralMeters
        worldZ = surfaceScratch.posZ + surfaceScratch.rightZ * lateralMeters

        velX = surfaceScratch.tanX * newSpeedMs + surfaceScratch.rightX * lateralVelMs
        velY = surfaceScratch.tanY * newSpeedMs + surfaceScratch.rightY * lateralVelMs
        velZ = surfaceScratch.tanZ * newSpeedMs + surfaceScratch.rightZ * lateralVelMs

        // Build orthonormal basis aligned to deck + visual roll/pitch
        setBasisFromVectors(
            surfaceScratch.rightX, surfaceScratch.rightY, surfaceScratch.rightZ,
            surfaceScratch.upX, surfaceScratch.upY, surfaceScratch.upZ,
            surfaceScratch.tanX, surfaceScratch.tanY, surfaceScratch.tanZ
        )
        // Store base orientation & let renderer apply subtle grounded rollDeg / pitchDeg / driftAngle
    }

    private fun launchAirborne(
        upwardKickMs: Float,
        forwardVelX: Float,
        forwardVelY: Float,
        forwardVelZ: Float
    ) {
        mode = StuntVehicleMode.AIRBORNE
        lastLandingQuality = StuntLandingQuality.NONE
        velX = forwardVelX
        velY = forwardVelY
        velZ = forwardVelZ
        prevWorldY = worldY

        val hLen = sqrt(forwardVelX * forwardVelX + forwardVelZ * forwardVelZ).coerceAtLeast(1e-3f)
        launchYawFwdX = forwardVelX / hLen
        launchYawFwdZ = forwardVelZ / hLen

        airTimeSec = 0f
        peakHeightAboveDeck = 0f
        airPitchDeg = (-upwardKickMs * 1.4f).coerceIn(-16f, 0f)
        airRollDeg = 0f
        airYawDeg = 0f
        accumAirPitchDeg = 0f
        accumAirRollDeg = 0f
        airPitchRateDeg = 0f
        airRollRateDeg = 0f
        jumpedOverGap = false
        isDrifting = false
        driftAngle = 0f
    }

    private fun stepAirborne(
        dt: Float,
        steer: Float,
        throttle: Boolean,
        brake: Boolean,
        nitro: Boolean,
        airPitchInput: Float,
        airRollInput: Float?,
        onGapCleared: (Float) -> Unit,
        onLandingEvaluated: (StuntLandingQuality, Int, Int, Float, Float, Boolean) -> Unit,
        onCrash: (String) -> Unit
    ) {
        airTimeSec += dt
        prevWorldY = worldY

        // 1. Air rotational controls:
        //    GAS or gyro pitch up = Backflip (-pitch rate), BRAKE or gyro pitch down = Frontflip (+pitch rate),
        //    STEER / gyro roll tilt = Barrel Roll + Air yaw trim
        val maxPitchRate = if (isBike) 340f else 285f
        val maxRollRate = if (isBike) 360f else 305f

        val clampedAirPitch = if (isTiltSteerSource) {
            airPitchInput.coerceIn(-1f, 1f)
        } else {
            ControlShaping.shapeAxis(
                raw = airPitchInput.coerceIn(-1f, 1f),
                sensitivity = steeringSensitivity,
                responseCurve = steeringResponseCurve,
                deadzone = 0.03f
            )
        }
        val effectiveRollInput = if (isTiltSteerSource) {
            (airRollInput ?: steer).coerceIn(-1f, 1f)
        } else {
            ControlShaping.shapeAxis(
                raw = (airRollInput ?: steer).coerceIn(-1f, 1f),
                sensitivity = steeringSensitivity,
                responseCurve = steeringResponseCurve,
                deadzone = 0.02f
            )
        }

        val targetPitchRate = when {
            throttle && !brake -> -maxPitchRate
            brake && !throttle -> maxPitchRate
            abs(clampedAirPitch) > 0.05f -> -clampedAirPitch * maxPitchRate
            else -> 0f
        }
        val targetRollRate = effectiveRollInput * maxRollRate

        val rotAccel = if (isBike) 15f else 12f
        airPitchRateDeg += (targetPitchRate - airPitchRateDeg) * (1f - exp(-rotAccel * dt))
        airRollRateDeg += (targetRollRate - airRollRateDeg) * (1f - exp(-rotAccel * dt))

        // Gentle auto-level nudge when user releases flip/roll controls near upright so landings feel rewarding
        if (targetPitchRate == 0f) {
            val wrappedP = wrapAngle180(airPitchDeg)
            if (abs(wrappedP) < 42f) {
                airPitchDeg -= wrappedP * (1f - exp(-4.2f * dt))
            }
        }
        if (abs(effectiveRollInput) < 0.08f) {
            val wrappedR = wrapAngle180(airRollDeg)
            if (abs(wrappedR) < 42f) {
                airRollDeg -= wrappedR * (1f - exp(-4.2f * dt))
            }
        }

        val dPitch = airPitchRateDeg * dt
        val dRoll = airRollRateDeg * dt
        airPitchDeg += dPitch
        airRollDeg += dRoll
        accumAirPitchDeg += dPitch
        accumAirRollDeg += dRoll

        // Gentle air-steering horizontal trim so players can line up narrow beams
        val airTrimSpeed = 4.2f
        val yawRad = steer * 0.45f * dt
        if (abs(steer) > 0.05f) {
            val hRightX = launchYawFwdZ
            val hRightZ = -launchYawFwdX
            velX -= hRightX * (steer * airTrimSpeed * dt)
            velZ -= hRightZ * (steer * airTrimSpeed * dt)
            airYawDeg = (airYawDeg - steer * 18f * dt).coerceIn(-22f, 22f)
        } else {
            airYawDeg = moveTowardZero(airYawDeg, 18f * dt)
        }
        @Suppress("UNUSED_VARIABLE")
        val unusedYaw = yawRad

        // Mid-air Nitro boosts along forward heading + slight upward glide without overshooting landing pads
        if (nitro) {
            velX += launchYawFwdX * (4.5f * dt)
            velZ += launchYawFwdZ * (4.5f * dt)
            velY += 2.2f * dt
        }

        // Gravity & mild air drag
        velY -= GRAVITY * dt
        velX *= exp(-0.08f * dt)
        velZ *= exp(-0.08f * dt)

        // Integrate 3D position
        worldX += velX * dt
        worldY += velY * dt
        worldZ += velZ * dt

        val totalSpeedMs = sqrt(velX * velX + velY * velY + velZ * velZ)
        speedKmh = totalSpeedMs * 3.6f

        // Update basis matrix from yaw heading + airPitch + airRoll
        updateAirborneBasis()

        // Query course projection below/ahead for landing deck & gap tracking
        val proj = geometry.projectWorldPointXZ(worldX, worldZ, courseDist)
        courseDist = max(courseDist, proj.distanceMeters)
        lateralMeters = proj.lateralMeters

        val heightAbove = worldY - proj.deckY
        if (heightAbove > peakHeightAboveDeck) {
            peakHeightAboveDeck = heightAbove
        }

        if (!proj.hasDeck && !jumpedOverGap && airTimeSec > 0.12f) {
            jumpedOverGap = true
            onGapCleared(peakHeightAboveDeck)
        }

        // Check swept touchdown onto landing deck
        if (airTimeSec > 0.14f && velY <= 4.0f && proj.isWithinDeckWidth) {
            if (prevWorldY >= proj.deckY - 1.3f && worldY <= proj.deckY + 0.55f) {
                evaluateTouchdown(proj, onLandingEvaluated, onCrash)
                return
            }
        }

        // Check void / chasm fall out-of-bounds
        val abyssThresholdY = min(proj.deckY - 18f, 4f)
        if (worldY < abyssThresholdY) {
            triggerCrash(
                reason = if (jumpedOverGap) "MISSED LANDING ZONE" else "FELL OFF DECK",
                onCrash = onCrash
            )
        }
    }

    private fun evaluateTouchdown(
        proj: StuntProjectionResult,
        onLandingEvaluated: (StuntLandingQuality, Int, Int, Float, Float, Boolean) -> Unit,
        onCrash: (String) -> Unit
    ) {
        val pitchErr = abs(wrapAngle180(airPitchDeg))
        val rollErr = abs(wrapAngle180(airRollDeg))
        val maxErr = max(pitchErr, rollErr)

        val completedFlips = (abs(accumAirPitchDeg) / 285f).toInt()
        val completedRolls = (abs(accumAirRollDeg) / 285f).toInt()

        if (maxErr > 58f) {
            triggerCrash("CRASH LANDING (${maxErr.toInt()}° OFF AXIS)", onCrash)
            return
        }

        val quality = if (maxErr <= 33f) StuntLandingQuality.CLEAN else StuntLandingQuality.ROUGH
        lastLandingQuality = quality

        mode = StuntVehicleMode.GROUNDED
        courseDist = proj.distanceMeters
        lateralMeters = proj.lateralMeters.coerceIn(-proj.halfWidth + 0.4f, proj.halfWidth - 0.4f)
        geometry.sampleAtDistance(courseDist, surfaceScratch)

        worldX = surfaceScratch.posX + surfaceScratch.rightX * lateralMeters
        worldY = surfaceScratch.posY + surfaceScratch.rightY * lateralMeters
        worldZ = surfaceScratch.posZ + surfaceScratch.rightZ * lateralMeters
        prevWorldY = worldY

        val horizSpeedMs = sqrt(velX * velX + velZ * velZ)
        val retain = if (quality == StuntLandingQuality.CLEAN) 0.96f else 0.74f
        speedKmh = (horizSpeedMs * 3.6f * retain).coerceAtLeast(35f)
        lateralVelMs = (velX * surfaceScratch.rightX + velZ * surfaceScratch.rightZ) * 0.45f

        suspensionVelocity = if (quality == StuntLandingQuality.CLEAN) -4.2f else -6.8f
        impactIntensity = if (quality == StuntLandingQuality.CLEAN) 0.25f else 0.65f
        rollDeg = wrapAngle180(airRollDeg) * 0.35f
        pitchDeg = -4.5f
        airPitchDeg = 0f
        airRollDeg = 0f
        airYawDeg = 0f

        setBasisFromVectors(
            surfaceScratch.rightX, surfaceScratch.rightY, surfaceScratch.rightZ,
            surfaceScratch.upX, surfaceScratch.upY, surfaceScratch.upZ,
            surfaceScratch.tanX, surfaceScratch.tanY, surfaceScratch.tanZ
        )

        onLandingEvaluated(quality, completedFlips, completedRolls, airTimeSec, peakHeightAboveDeck, jumpedOverGap)
    }

    fun triggerObstacleCrash(reason: String, onCrash: (String) -> Unit) {
        if (mode == StuntVehicleMode.RECOVERING || mode == StuntVehicleMode.FINISHED) return
        triggerCrash(reason, onCrash)
    }

    private fun triggerCrash(reason: String, onCrash: (String) -> Unit) {
        mode = StuntVehicleMode.RECOVERING
        lastLandingQuality = StuntLandingQuality.CRASH
        lastCrashReason = reason
        recoverTimerSec = 0.95f
        impactIntensity = 1.0f
        speedKmh *= 0.2f
        airPitchDeg = 0f
        airRollDeg = 0f
        accumAirPitchDeg = 0f
        accumAirRollDeg = 0f
        onCrash(reason)
    }

    private fun updateAirborneBasis() {
        val degToRad = (PI / 180.0).toFloat()
        val yawRad = airYawDeg * degToRad
        // Rotate launch forward around worldUp(0,1,0)
        val cy = cos(yawRad)
        val sy = sin(yawRad)
        val fx0 = launchYawFwdX * cy + launchYawFwdZ * sy
        val fz0 = -launchYawFwdX * sy + launchYawFwdZ * cy
        val rx0 = fz0
        val rz0 = -fx0

        // Apply pitch around local Right(rx0, 0, rz0)
        val pRad = airPitchDeg * degToRad
        val cp = cos(pRad)
        val sp = sin(pRad)
        // f1 = f0*cp - worldUp*sp; u1 = worldUp*cp + f0*sp
        val f1x = fx0 * cp
        val f1y = -sp
        val f1z = fz0 * cp
        val u1x = fx0 * sp
        val u1y = cp
        val u1z = fz0 * sp

        // Apply barrel roll around local Forward(f1): +airRollDeg rolls roof clockwise toward screen right
        val rRad = airRollDeg * degToRad
        val cr = cos(rRad)
        val sr = sin(rRad)
        val rx = rx0 * cr + u1x * sr
        val ry = u1y * sr
        val rz = rz0 * cr + u1z * sr
        val ux = u1x * cr - rx0 * sr
        val uy = u1y * cr
        val uz = u1z * cr - rz0 * sr

        setBasisFromVectors(rx, ry, rz, ux, uy, uz, f1x, f1y, f1z)
    }

    private fun setBasisFromVectors(
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float
    ) {
        basisRightX = rx; basisRightY = ry; basisRightZ = rz
        basisUpX = ux; basisUpY = uy; basisUpZ = uz
        basisFwdX = fx; basisFwdY = fy; basisFwdZ = fz
    }

    companion object {
        const val GRAVITY = 28.0f

        fun wrapAngle180(deg: Float): Float {
            var a = ((deg + 180f) % 360f)
            if (a < 0f) a += 360f
            return a - 180f
        }

        private fun moveTowardZero(v: Float, maxDelta: Float): Float {
            return when {
                abs(v) <= maxDelta -> 0f
                v > 0f -> v - maxDelta
                else -> v + maxDelta
            }
        }
    }
}
