package com.example.engine.flight

import com.example.engine.ControlShaping
import com.example.engine.gl.vehicle.VehicleBounds
import com.example.model.Aircraft
import com.example.model.AircraftPerformanceModel
import com.example.model.AircraftPerformanceProfile
import com.example.model.FlightChallengeType
import com.example.model.FlightCourse
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class FlightPhase {
    RUNWAY_WAIT,
    TAKEOFF_ROLL,
    AIRBORNE,
    APPROACH,
    LANDING_ROLL,
    CRASHED,
    COMPLETED
}

enum class FlightTouchdownGrade {
    NONE,
    BUTTER,
    FIRM,
    HARD,
    CRASH
}

/**
 * Dedicated 60Hz fixed-timestep 3D flight physics simulation.
 * Models lift, gravity, thrust, induced & parasitic drag, landing gear & flaps aerodynamics,
 * bank-to-turn momentum, stall onset & recovery, and runway takeoff / touchdown evaluation.
 */
class FlightPhysicsEngine(
    val aircraft: Aircraft,
    val course: FlightCourse
) {
    val profile: AircraftPerformanceProfile = AircraftPerformanceModel.forAircraft(aircraft)

    var phase: FlightPhase = FlightPhase.RUNWAY_WAIT
    var isGrounded: Boolean = true
    var lastTouchdownGrade: FlightTouchdownGrade = FlightTouchdownGrade.NONE

    // World coordinates (meters; Y = altitude ASL, Runway deck = 0m, +Z = runway heading 090 / North-reference)
    var posX: Float = 0f
    var posY: Float = 1.6f
    var posZ: Float = 120f

    var velX: Float = 0f
    var velY: Float = 0f
    var velZ: Float = 0f

    // Orthonormal attitude basis (basisRight=+left in OpenGL +Z fwd, Up=+Y, Fwd=+Z)
    var rightX: Float = 1f; var rightY: Float = 0f; var rightZ: Float = 0f
    var upX: Float = 0f; var upY: Float = 1f; var upZ: Float = 0f
    var fwdX: Float = 0f; var fwdY: Float = 0f; var fwdZ: Float = 1f

    // Telemetry state
    var airspeedKmh: Float = 0f
    var verticalSpeedMs: Float = 0f
    var pitchDeg: Float = 0f
    var rollDeg: Float = 0f
    var headingDeg: Float = 0f
    val compassHeadingDeg: Int
        get() = (((-atan2(fwdX, fwdZ) / DEG_TO_RAD) % 360f + 360f) % 360f).toInt()
    var throttle: Float = 0.72f
    var gearDeployed: Boolean = true
    var flapStage: Int = 1 // 0=UP, 1=TO, 2=LDG
    var isStalling: Boolean = false
    var isStallWarning: Boolean = false
    var isAirbraking: Boolean = false
    var hasTakenOff: Boolean = false
    var hasTouchedDownCleanly: Boolean = false
    var touchdownVerticalMs: Float = 0f

    // Aerobatic maneuver accumulators
    var accumLoopDeg: Float = 0f
    var accumRollDeg: Float = 0f
    var recoverTimerSec: Float = 0f
    var lastCrashReason: String = ""
    var impactIntensity: Float = 0f

    val gearClearanceM: Float = (aircraft.lengthM * 0.065f).coerceIn(1.1f, 3.8f)

    // Control shaping & smoothed aerodynamic angular rates
    var controlSensitivity: Float = 1.0f
    var responseCurve: Float = 0.35f
    var isTiltControlSource: Boolean = false
    private var currentPitchRateDeg: Float = 0f
    private var currentRollRateDeg: Float = 0f
    private var currentYawRateDeg: Float = 0f

    // Safe checkpoint respawn position
    private var safeRespawnX: Float = 0f
    private var safeRespawnY: Float = 140f
    private var safeRespawnZ: Float = 300f
    private var safeRespawnHeadingRad: Float = 0f

    init {
        resetToCourseStart()
    }

    fun resetToCourseStart() {
        isStalling = false
        isStallWarning = false
        isAirbraking = false
        accumLoopDeg = 0f
        accumRollDeg = 0f
        recoverTimerSec = 0f
        impactIntensity = 0f
        lastTouchdownGrade = FlightTouchdownGrade.NONE
        lastCrashReason = ""
        hasTouchedDownCleanly = false
        touchdownVerticalMs = 0f
        currentPitchRateDeg = 0f
        currentRollRateDeg = 0f
        currentYawRateDeg = 0f

        if (course.startAirborne) {
            phase = if (course.challengeType == FlightChallengeType.PRECISION_LANDING) FlightPhase.APPROACH else FlightPhase.AIRBORNE
            isGrounded = false
            hasTakenOff = true
            gearDeployed = course.challengeType == FlightChallengeType.PRECISION_LANDING
            flapStage = if (course.challengeType == FlightChallengeType.PRECISION_LANDING) 2 else 0
            throttle = if (course.challengeType == FlightChallengeType.PRECISION_LANDING) 0.56f else 0.82f

            val startSpeedKmh = when (course.challengeType) {
                FlightChallengeType.PRECISION_LANDING -> (profile.landingSpeedKmh * 1.18f).coerceAtLeast(125f)
                FlightChallengeType.AIR_RACE -> (aircraft.maxSpeedKmh * 0.68f).coerceAtLeast(230f)
                else -> (profile.takeoffSpeedKmh * 1.65f).coerceAtLeast(195f)
            }
            val spdMs = startSpeedKmh / 3.6f

            when (course.challengeType) {
                FlightChallengeType.PRECISION_LANDING -> {
                    posX = 0f
                    posY = 235f
                    posZ = -2100f
                    setAttitudeEuler(pitchDegVal = -3.2f, rollDegVal = 0f, headingDegVal = 0f)
                }
                FlightChallengeType.CANYON_FLIGHT -> {
                    posX = 0f
                    posY = 85f
                    posZ = 180f
                    setAttitudeEuler(pitchDegVal = 0f, rollDegVal = 0f, headingDegVal = 0f)
                }
                else -> {
                    posX = 0f
                    posY = 240f
                    posZ = 200f
                    setAttitudeEuler(pitchDegVal = 1.5f, rollDegVal = 0f, headingDegVal = 0f)
                }
            }
            velX = fwdX * spdMs
            velY = fwdY * spdMs
            velZ = fwdZ * spdMs
            airspeedKmh = startSpeedKmh
        } else {
            phase = FlightPhase.TAKEOFF_ROLL
            isGrounded = true
            hasTakenOff = false
            gearDeployed = true
            flapStage = 1
            throttle = 0.85f
            posX = 0f
            posY = gearClearanceM
            posZ = 90f
            setAttitudeEuler(pitchDegVal = 0f, rollDegVal = 0f, headingDegVal = 0f)
            velX = 0f
            velY = 0f
            velZ = 0f
            airspeedKmh = 0f
        }
        saveRespawnAnchor(posX, max(posY, 160f), posZ, headingDeg)
    }

    fun saveRespawnAnchor(x: Float, y: Float, z: Float, headingDegVal: Float) {
        safeRespawnX = x
        safeRespawnY = max(y, 145f)
        safeRespawnZ = z
        safeRespawnHeadingRad = headingDegVal * DEG_TO_RAD
    }

    fun respawnAtSafeAnchor() {
        phase = FlightPhase.AIRBORNE
        isGrounded = false
        gearDeployed = course.challengeType == FlightChallengeType.PRECISION_LANDING
        flapStage = if (course.challengeType == FlightChallengeType.PRECISION_LANDING) 2 else 0
        throttle = 0.78f
        isStalling = false
        isStallWarning = false
        recoverTimerSec = 0f
        impactIntensity = 0.1f
        currentPitchRateDeg = 0f
        currentRollRateDeg = 0f
        currentYawRateDeg = 0f

        posX = safeRespawnX
        posY = safeRespawnY
        posZ = safeRespawnZ
        setAttitudeEuler(0f, 0f, safeRespawnHeadingRad / DEG_TO_RAD)

        val safeSpdMs = (profile.takeoffSpeedKmh * 1.48f).coerceAtLeast(160f) / 3.6f
        velX = fwdX * safeSpdMs
        velY = 0f
        velZ = fwdZ * safeSpdMs
        airspeedKmh = safeSpdMs * 3.6f
    }

    fun toggleGear() {
        if (!isGrounded) {
            gearDeployed = !gearDeployed
        }
    }

    fun cycleFlaps() {
        flapStage = (flapStage + 1) % 3
    }

    fun step(
        dt: Float,
        pitchInput: Float,
        rollInput: Float,
        yawInput: Float,
        throttleUp: Boolean,
        throttleDown: Boolean,
        brakeHeld: Boolean,
        boostHeld: Boolean,
        onTakeoff: () -> Unit = {},
        onLoopCompleted: () -> Unit = {},
        onBarrelRollCompleted: () -> Unit = {},
        onTouchdown: (FlightTouchdownGrade, Float) -> Unit = { _, _ -> },
        onCrash: (String) -> Unit = {}
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        impactIntensity = max(0f, impactIntensity - safeDt * 2.2f)

        if (phase == FlightPhase.CRASHED) {
            recoverTimerSec = max(0f, recoverTimerSec - safeDt)
            velY -= GRAVITY * 0.45f * safeDt
            posX += velX * 0.25f * safeDt
            posY += velY * 0.25f * safeDt
            posZ += velZ * 0.25f * safeDt
            return
        }

        if (phase == FlightPhase.COMPLETED) {
            airspeedKmh = max(0f, airspeedKmh - 42f * safeDt)
            val spdMs = airspeedKmh / 3.6f
            posX += fwdX * spdMs * safeDt
            posZ += fwdZ * spdMs * safeDt
            return
        }

        // Throttle & Airbrake priority
        isAirbraking = brakeHeld
        if (throttleUp && !throttleDown) {
            throttle = min(1.0f, throttle + 0.55f * safeDt)
        } else if (throttleDown && !throttleUp) {
            throttle = max(0.0f, throttle - 0.65f * safeDt)
        }
        val effectiveThrottle = when {
            brakeHeld -> max(0f, throttle * 0.25f)
            boostHeld -> 1.18f
            else -> throttle
        }

        val pIn = pitchInput.coerceIn(-1f, 1f)
        val rIn = rollInput.coerceIn(-1f, 1f)
        val yIn = yawInput.coerceIn(-1f, 1f)

        if (isGrounded) {
            stepGroundRoll(safeDt, pIn, rIn, yIn, effectiveThrottle, brakeHeld, onTakeoff)
        } else {
            stepAirborne(safeDt, pIn, rIn, yIn, effectiveThrottle, brakeHeld, onLoopCompleted, onBarrelRollCompleted, onTouchdown, onCrash)
        }
    }

    private fun stepGroundRoll(
        dt: Float,
        pitchIn: Float,
        rollIn: Float,
        yawIn: Float,
        effectiveThrottle: Float,
        brakeHeld: Boolean,
        onTakeoff: () -> Unit
    ) {
        val currentSpeedMs = sqrt(velX * velX + velZ * velZ)
        val thrustAccel = profile.thrustAccelMs2 * effectiveThrottle
        val drag = profile.dragCoeff * currentSpeedMs * currentSpeedMs * 0.015f
        val rollingFriction = if (isOnRunway(posX, posZ)) 0.42f else 3.2f
        val wheelBrakeDecel = if (brakeHeld) (24f / (0.65f + profile.inertiaFactor * 0.35f)) else 0f

        val nextSpeedMs = (currentSpeedMs + (thrustAccel - drag - rollingFriction - wheelBrakeDecel) * dt).coerceAtLeast(0f)
        val maxSpeedMs = (aircraft.maxSpeedKmh / 3.6f) * (if (effectiveThrottle > 1.01f) 1.12f else 1.0f)
        val clampedSpeedMs = min(nextSpeedMs, maxSpeedMs)

        // Nosewheel steering on runway (+steer = turn screen right = decreasing headingDeg)
        val steerInput = (rollIn * 0.65f + yawIn).coerceIn(-1f, 1f)
        val speedFactor = (clampedSpeedMs / 25f).coerceIn(0.1f, 1f)
        val yawDeltaDeg = -steerInput * profile.yawAgilityDegPerSec * 1.15f * speedFactor * dt
        rotateHeadingDeg(yawDeltaDeg)

        // Subtle rotation pitch near takeoff speed (nose wheel lifts)
        val flapLiftMult = when (flapStage) {
            1 -> 1.14f
            2 -> 1.24f
            else -> 1.0f
        }
        val rotateSpeedMs = (profile.takeoffSpeedKmh / 3.6f) / flapLiftMult
        val targetGroundPitch = if (clampedSpeedMs >= rotateSpeedMs * 0.72f && pitchIn > 0.08f) {
            (pitchIn * 14f).coerceIn(0f, 13.5f)
        } else {
            0f
        }
        pitchDeg += (targetGroundPitch - pitchDeg) * (1f - exp(-7f * dt))
        rollDeg *= exp(-8f * dt)
        rebuildBasisFromEuler(pitchDeg, rollDeg, headingDeg)

        velX = fwdX * clampedSpeedMs
        velZ = fwdZ * clampedSpeedMs
        velY = 0f
        posX += velX * dt
        posZ += velZ * dt
        posY = gearClearanceM
        airspeedKmh = clampedSpeedMs * 3.6f
        verticalSpeedMs = 0f

        // Check liftoff condition
        if (clampedSpeedMs >= rotateSpeedMs && pitchDeg >= 3.8f) {
            isGrounded = false
            hasTakenOff = true
            phase = FlightPhase.AIRBORNE
            velY = max(2.8f, sin(pitchDeg * DEG_TO_RAD) * clampedSpeedMs * 0.85f)
            onTakeoff()
        } else if (hasTakenOff && clampedSpeedMs < 6f) {
            phase = FlightPhase.LANDING_ROLL
        }
    }

    private fun stepAirborne(
        dt: Float,
        pitchIn: Float,
        rollIn: Float,
        yawIn: Float,
        effectiveThrottle: Float,
        brakeHeld: Boolean,
        onLoopCompleted: () -> Unit,
        onBarrelRollCompleted: () -> Unit,
        onTouchdown: (FlightTouchdownGrade, Float) -> Unit,
        onCrash: (String) -> Unit
    ) {
        val spdMs = sqrt(velX * velX + velY * velY + velZ * velZ).coerceAtLeast(1f)
        airspeedKmh = spdMs * 3.6f

        val flapStallScale = when (flapStage) {
            1 -> 0.88f
            2 -> 0.78f
            else -> 1.0f
        }
        val effectiveStallKmh = profile.stallSpeedKmh * flapStallScale
        isStallWarning = airspeedKmh < effectiveStallKmh * 1.14f
        isStalling = airspeedKmh < effectiveStallKmh * 0.94f

        // Control authority scales with dynamic pressure, progressive curve shaping & smoothed angular inertia
        val shapedPitch = if (isTiltControlSource) {
            pitchIn
        } else {
            ControlShaping.shapeAxis(pitchIn, deadzone = 0.02f, sensitivity = controlSensitivity, responseCurve = responseCurve)
        }
        val shapedRoll = if (isTiltControlSource) {
            rollIn
        } else {
            ControlShaping.shapeAxis(rollIn, deadzone = 0.02f, sensitivity = controlSensitivity, responseCurve = responseCurve)
        }
        val shapedYaw = ControlShaping.shapeAxis(yawIn, deadzone = 0.02f, sensitivity = controlSensitivity, responseCurve = responseCurve)

        val authority = (airspeedKmh / effectiveStallKmh).coerceIn(0.28f, 1.35f)
        val targetPitchRate = if (isStalling) -24f else shapedPitch * profile.pitchAgilityDegPerSec * authority
        val targetRollRate = shapedRoll * profile.rollAgilityDegPerSec * authority
        val targetYawRate = shapedYaw * profile.yawAgilityDegPerSec * authority

        val pitchLag = if (abs(shapedPitch) < 0.04f && !isStalling) 14.5f else 11.0f
        val rollLag = if (abs(shapedRoll) < 0.04f) 15.5f else 12.2f
        val yawLag = if (abs(shapedYaw) < 0.04f) 13.5f else 9.5f
        currentPitchRateDeg += (targetPitchRate - currentPitchRateDeg) * (1f - exp(-pitchLag * dt))
        currentRollRateDeg += (targetRollRate - currentRollRateDeg) * (1f - exp(-rollLag * dt))
        currentYawRateDeg += (targetYawRate - currentYawRateDeg) * (1f - exp(-yawLag * dt))

        val pitchRate = currentPitchRateDeg
        val rollRate = currentRollRateDeg
        val yawRate = currentYawRateDeg

        // Apply incremental local basis rotation (Right = pitch, Forward = roll, World/Up = yaw + bank-to-turn)
        rotateLocalPitch(pitchRate * dt)
        rotateLocalRoll(rollRate * dt)

        // Bank-to-turn coordinated aerodynamic yaw: right wing down => rightY > 0 => turn screen right (-yaw)
        val bankSin = rightY.coerceIn(-1f, 1f)
        val bankTurnDegPerSec = bankSin * (26f / profile.turnRadiusFactor) * (spdMs / 65f).coerceIn(0.45f, 1.45f)
        rotateWorldYaw(-(yawRate + bankTurnDegPerSec) * dt)

        // Smooth wing-leveling assist for controlled bank angles when roll stick is neutral
        if (abs(rollIn) < 0.05f && abs(rollDeg) < 62f) {
            val autoLevelRate = 1.15f + aircraft.stabilityRating * 1.65f
            val autoLevel = (1f - exp(-autoLevelRate * dt))
            rotateLocalRoll(-rollDeg * autoLevel * 0.50f)
        }

        // Extract telemetry Euler angles from orthonormal basis
        extractTelemetryEuler()

        // Track completed 360 aerobatic maneuvers
        accumLoopDeg += pitchRate * dt
        accumRollDeg += rollRate * dt
        if (abs(accumLoopDeg) >= 340f) {
            accumLoopDeg = 0f
            onLoopCompleted()
        }
        if (abs(accumRollDeg) >= 340f) {
            accumRollDeg = 0f
            onBarrelRollCompleted()
        }

        // Aerodynamic forces: Thrust + Lift - Gravity - Drag
        val thrustAccel = profile.thrustAccelMs2 * effectiveThrottle
        val gearDrag = if (gearDeployed) 0.012f else 0f
        val flapDrag = when (flapStage) {
            1 -> 0.008f
            2 -> 0.022f
            else -> 0f
        }
        val brakeDrag = if (brakeHeld) 0.036f else 0f
        val totalDragCoeff = profile.dragCoeff + gearDrag + flapDrag + brakeDrag
        val dragAccel = totalDragCoeff * spdMs * spdMs * 0.0125f

        val netAxialAccel = thrustAccel - dragAccel
        var nVx = velX + fwdX * netAxialAccel * dt
        var nVy = velY + fwdY * netAxialAccel * dt
        var nVz = velZ + fwdZ * netAxialAccel * dt

        // Velocity vector alignment toward aircraft nose (weathervane / lift curve)
        val newSpd = sqrt(nVx * nVx + nVy * nVy + nVz * nVz).coerceAtLeast(1f)
        val flapLiftBoost = when (flapStage) {
            1 -> 1.18f
            2 -> 1.38f
            else -> 1.0f
        }
        val liftRatio = ((newSpd * 3.6f) / (effectiveStallKmh * 1.05f)).coerceIn(0.15f, 1.45f) * flapLiftBoost
        val turnLiftComp = 1f + (abs(bankSin) * 0.16f * upY.coerceIn(0f, 1f))
        val liftAccel = (GRAVITY * liftRatio.coerceAtMost(1.38f)) * max(0.18f, upY * turnLiftComp)

        // Blend flight velocity gently toward aircraft nose proportional to lift authority (gives real AoA / momentum!)
        val weathervaneRate = ((if (isStalling) 0.55f else 2.65f) / (0.65f + profile.inertiaFactor * 0.45f)) * dt
        val alignFactor = weathervaneRate.coerceIn(0f, 0.4f)
        nVx += (fwdX * newSpd - nVx) * alignFactor
        nVy += (fwdY * newSpd - nVy) * alignFactor
        nVz += (fwdZ * newSpd - nVz) * alignFactor

        // Gravity & Lift net vertical force
        nVy += (liftAccel - GRAVITY) * dt

        // Speed cap
        val maxMs = (aircraft.maxSpeedKmh / 3.6f) * (if (effectiveThrottle > 1.01f) 1.10f else 1.0f)
        val finalSpd = sqrt(nVx * nVx + nVy * nVy + nVz * nVz)
        if (finalSpd > maxMs) {
            val s = maxMs / finalSpd
            nVx *= s; nVy *= s; nVz *= s
        }

        val prevY = posY
        velX = nVx; velY = nVy; velZ = nVz
        posX += velX * dt
        posY += velY * dt
        posZ += velZ * dt
        verticalSpeedMs = velY
        airspeedKmh = sqrt(velX * velX + velY * velY + velZ * velZ) * 3.6f

        // Check Canyon wall collision in CANYON_FLIGHT using the real wing half-span.
        if (course.challengeType == FlightChallengeType.CANYON_FLIGHT) {
            val gorgeCenter = sin(posZ * 0.0022f) * 145f
            val canyonHalfW = 72f
            val wingHalfSpan = VehicleBounds.forAircraft(aircraft).halfWidth
            if (posY < 165f && abs(posX - gorgeCenter) > canyonHalfW - wingHalfSpan) {
                triggerCrash("CANYON WALL WING STRIKE", onCrash)
                return
            }
        }

        // Check Runway Touchdown / Ground / Water Impact
        val groundFloorY = sampleTerrainFloorY(posX, posZ)
        if (posY <= groundFloorY + gearClearanceM && velY <= 2.5f && prevY >= groundFloorY - 2f) {
            if (isOnRunway(posX, posZ)) {
                val maxSafeSink = if (aircraft.massKg > 30000f) -7.8f else -9.6f
                when {
                    !gearDeployed -> {
                        triggerCrash("GEAR UP BELLY IMPACT", onCrash)
                        return
                    }
                    velY < maxSafeSink -> {
                        triggerCrash("HARD TOUCHDOWN (${String.format("%.1f", velY)} M/S)", onCrash)
                        return
                    }
                    abs(rollDeg) > 24f -> {
                        triggerCrash("EXCESSIVE BANK ON TOUCHDOWN", onCrash)
                        return
                    }
                    else -> {
                        val sink = abs(velY)
                        val grade = when {
                            sink <= 3.2f -> FlightTouchdownGrade.BUTTER
                            sink <= 6.0f -> FlightTouchdownGrade.FIRM
                            else -> FlightTouchdownGrade.HARD
                        }
                        lastTouchdownGrade = grade
                        touchdownVerticalMs = velY
                        hasTouchedDownCleanly = true
                        isGrounded = true
                        phase = FlightPhase.LANDING_ROLL
                        posY = gearClearanceM
                        velY = 0f
                        pitchDeg = 0f
                        rollDeg = 0f
                        impactIntensity = if (grade == FlightTouchdownGrade.BUTTER) 0.18f else 0.55f
                        rebuildBasisFromEuler(0f, 0f, headingDeg)
                        onTouchdown(grade, velY)
                        return
                    }
                }
            } else {
                triggerCrash(if (groundFloorY <= 0.1f) "WATER / TERRAIN IMPACT" else "TERRAIN IMPACT", onCrash)
                return
            }
        }
    }

    fun isOnRunway(x: Float, z: Float): Boolean {
        val halfW = course.runwayWidthM * 0.5f + 4f
        return abs(x) <= halfW && z in -30f..(course.runwayLengthM + 40f)
    }

    private fun sampleTerrainFloorY(x: Float, z: Float): Float {
        if (isOnRunway(x, z)) return 0f
        if (course.challengeType == FlightChallengeType.CANYON_FLIGHT) return 14f
        return 0f
    }

    private fun triggerCrash(reason: String, onCrash: (String) -> Unit) {
        phase = FlightPhase.CRASHED
        lastTouchdownGrade = FlightTouchdownGrade.CRASH
        lastCrashReason = reason
        recoverTimerSec = 1.4f
        impactIntensity = 1.0f
        airspeedKmh *= 0.25f
        onCrash(reason)
    }

    private fun rotateHeadingDeg(deltaDeg: Float) {
        headingDeg = ((headingDeg + deltaDeg) % 360f + 360f) % 360f
    }

    private fun setAttitudeEuler(pitchDegVal: Float, rollDegVal: Float, headingDegVal: Float) {
        pitchDeg = pitchDegVal
        rollDeg = rollDegVal
        headingDeg = ((headingDegVal % 360f) + 360f) % 360f
        rebuildBasisFromEuler(pitchDeg, rollDeg, headingDeg)
    }

    private fun rebuildBasisFromEuler(pDeg: Float, rDeg: Float, hDeg: Float) {
        val p = pDeg * DEG_TO_RAD
        val r = rDeg * DEG_TO_RAD
        val h = hDeg * DEG_TO_RAD
        val ch = cos(h); val sh = sin(h)
        val cp = cos(p); val sp = sin(p)
        val cr = cos(r); val sr = sin(r)

        // Base horizontal forward = (sh, 0, ch), right = (-ch, 0, sh) or (+ch, 0, -sh)?
        // Keep right-handed: Up=(0,1,0), Fwd=(0,0,1) -> Left=(+1,0,0), Right=(-1,0,0).
        // Let's keep standard right = Up x Fwd = (0,1,0) x (sh, 0, ch) = (ch, 0, -sh)
        val f0x = sh; val f0z = ch
        val r0x = ch; val r0z = -sh

        // Pitch up (+p) tilts Fwd toward +Y
        fwdX = f0x * cp; fwdY = sp; fwdZ = f0z * cp
        val u1x = -f0x * sp; val u1y = cp; val u1z = -f0z * sp

        // Roll right (+r) lifts left wing (+Y) and tilts Up toward screen right (-r0)
        rightX = r0x * cr + u1x * sr
        rightY = u1y * sr
        rightZ = r0z * cr + u1z * sr
        upX = u1x * cr - r0x * sr
        upY = u1y * cr
        upZ = u1z * cr - r0z * sr
        orthonormalize()
    }

    private fun rotateLocalPitch(angleDeg: Float) {
        if (abs(angleDeg) < 1e-5f) return
        val rad = angleDeg * DEG_TO_RAD
        val c = cos(rad); val s = sin(rad)
        val nfx = fwdX * c + upX * s
        val nfy = fwdY * c + upY * s
        val nfz = fwdZ * c + upZ * s
        val nux = upX * c - fwdX * s
        val nuy = upY * c - fwdY * s
        val nuz = upZ * c - fwdZ * s
        fwdX = nfx; fwdY = nfy; fwdZ = nfz
        upX = nux; upY = nuy; upZ = nuz
        orthonormalize()
    }

    private fun rotateLocalRoll(angleDeg: Float) {
        if (abs(angleDeg) < 1e-5f) return
        val rad = angleDeg * DEG_TO_RAD
        val c = cos(rad); val s = sin(rad)
        val nrx = rightX * c + upX * s
        val nry = rightY * c + upY * s
        val nrz = rightZ * c + upZ * s
        val nux = upX * c - rightX * s
        val nuy = upY * c - rightY * s
        val nuz = upZ * c - rightZ * s
        rightX = nrx; rightY = nry; rightZ = nrz
        upX = nux; upY = nuy; upZ = nuz
        orthonormalize()
    }

    private fun rotateWorldYaw(angleDeg: Float) {
        if (abs(angleDeg) < 1e-5f) return
        val rad = angleDeg * DEG_TO_RAD
        val c = cos(rad); val s = sin(rad)
        fun rotX(x: Float, z: Float) = x * c + z * s
        fun rotZ(x: Float, z: Float) = -x * s + z * c
        val nfx = rotX(fwdX, fwdZ); val nfz = rotZ(fwdX, fwdZ)
        val nrx = rotX(rightX, rightZ); val nrz = rotZ(rightX, rightZ)
        val nux = rotX(upX, upZ); val nuz = rotZ(upX, upZ)
        fwdX = nfx; fwdZ = nfz
        rightX = nrx; rightZ = nrz
        upX = nux; upZ = nuz
        orthonormalize()
    }

    private fun orthonormalize() {
        val fLen = sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ).coerceAtLeast(1e-5f)
        fwdX /= fLen; fwdY /= fLen; fwdZ /= fLen
        // right = up x fwd (or cross of fwd & right)
        rightX = upY * fwdZ - upZ * fwdY
        rightY = upZ * fwdX - upX * fwdZ
        rightZ = upX * fwdY - upY * fwdX
        val rLen = sqrt(rightX * rightX + rightY * rightY + rightZ * rightZ).coerceAtLeast(1e-5f)
        rightX /= rLen; rightY /= rLen; rightZ /= rLen
        upX = fwdY * rightZ - fwdZ * rightY
        upY = fwdZ * rightX - fwdX * rightZ
        upZ = fwdX * rightY - fwdY * rightX
    }

    private fun extractTelemetryEuler() {
        pitchDeg = asin(fwdY.coerceIn(-1f, 1f)) / DEG_TO_RAD
        rollDeg = atan2(rightY, upY) / DEG_TO_RAD
        val rawH = atan2(fwdX, fwdZ) / DEG_TO_RAD
        headingDeg = ((rawH % 360f) + 360f) % 360f
    }

    companion object {
        const val GRAVITY = 9.81f
        private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    }
}
