package com.example.engine.flight

import com.example.engine.ArcadeAudioFeedback
import com.example.model.Aircraft
import com.example.model.FlightChallengeType
import com.example.model.FlightCourse
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class FlightGameWorld(
    val course: FlightCourse,
    val aircraft: Aircraft,
    val initialBestScore: Int = 0,
    val initialBestTimeMs: Long = 0L,
    private val audioFeedback: ArcadeAudioFeedback? = null
) {
    val worldData: CpuFlightWorld = FlightWorldMeshBuilder.buildWorld(course)
    val physics: FlightPhysicsEngine = FlightPhysicsEngine(aircraft, course)
    val gates: List<FlightGate> = worldData.gates

    @Volatile var isMissionComplete: Boolean = false
        private set
    @Volatile var elapsedTimeMs: Long = 0L
        private set
    @Volatile var runTimeSec: Float = 0f
        private set
    @Volatile var totalScore: Int = 0
        private set
    @Volatile var currentGateIndex: Int = 0
        private set
    @Volatile var gatesCleared: Int = 0
        private set
    @Volatile var cleanLandingsCount: Int = 0
        private set
    @Volatile var aerobaticManueversCount: Int = 0
        private set
    @Volatile var crashesCount: Int = 0
        private set
    @Volatile var boostReserve: Float = 100f
        private set
    @Volatile var isBoostActive: Boolean = false
        private set

    @Volatile var activeCalloutText: String = ""
        private set
    @Volatile var calloutTimerSec: Float = 0f
        private set
    @Volatile var warningBannerText: String = ""
        private set

    // Camera state
    private var camPosX = 0f; private var camPosY = 12f; private var camPosZ = -20f
    private var camTargetX = 0f; private var camTargetY = 8f; private var camTargetZ = 40f
    private var camUpX = 0f; private var camUpY = 1f; private var camUpZ = 0f
    private var camFovDeg = 60f
    private var propSpinDeg = 0f
    private var camInit = false
    var cameraFollowStrength: Float = 1.0f

    fun configureControlTuning(
        controlSensitivity: Float,
        responseCurve: Float,
        cameraFollowStrength: Float
    ) {
        physics.controlSensitivity = controlSensitivity.coerceIn(0.5f, 2.0f)
        physics.responseCurve = responseCurve.coerceIn(0f, 1f)
        this.cameraFollowStrength = cameraFollowStrength.coerceIn(0.4f, 1.5f)
    }

    private val stateLock = Any()

    init {
        resetCamera()
        triggerCallout(course.challengeType.objectiveSummary, 3.0f)
    }

    private fun resetCamera() {
        val chaseBack = max(14f, aircraft.wingspanM * 0.95f + aircraft.lengthM * 0.65f)
        val chaseUp = max(4.2f, aircraft.lengthM * 0.16f + 2.5f)
        camPosX = physics.posX - physics.fwdX * chaseBack
        camPosY = physics.posY - physics.fwdY * chaseBack + chaseUp
        camPosZ = physics.posZ - physics.fwdZ * chaseBack
        camTargetX = physics.posX + physics.fwdX * 32f
        camTargetY = physics.posY + physics.fwdY * 32f + 1.5f
        camTargetZ = physics.posZ + physics.fwdZ * 32f
        camUpX = 0f; camUpY = 1f; camUpZ = 0f
        camFovDeg = 60f
        camInit = true
    }

    fun update(
        dt: Float,
        pitchInput: Float,
        rollInput: Float,
        yawInput: Float,
        throttleUp: Boolean,
        throttleDown: Boolean,
        brakeHeld: Boolean,
        boostHeld: Boolean
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        runTimeSec += safeDt

        if (calloutTimerSec > 0f) {
            calloutTimerSec = max(0f, calloutTimerSec - safeDt)
            if (calloutTimerSec == 0f) activeCalloutText = ""
        }

        if (isMissionComplete) {
            physics.step(safeDt, 0f, 0f, 0f, false, false, true, false)
            updateCamera(safeDt)
            return
        }

        elapsedTimeMs += (safeDt * 1000f).toLong().coerceAtLeast(1L)
        propSpinDeg = (propSpinDeg + (950f + physics.throttle * 1400f) * safeDt) % 360f

        if (physics.phase == FlightPhase.CRASHED) {
            isBoostActive = false
            physics.step(safeDt, 0f, 0f, 0f, false, false, false, false)
            if (physics.recoverTimerSec <= 0f) {
                synchronized(stateLock) {
                    physics.respawnAtSafeAnchor()
                    boostReserve = max(boostReserve, 65f)
                    resetCamera()
                    warningBannerText = ""
                }
            } else {
                updateCamera(safeDt)
            }
            return
        }

        // Afterburner Boost management: Brake strictly overrides Boost; Boost works even at 0% throttle
        val effectiveBoost = boostHeld && !brakeHeld && boostReserve > 1f
        isBoostActive = effectiveBoost
        if (effectiveBoost) {
            boostReserve = max(0f, boostReserve - 24f * safeDt)
        } else {
            boostReserve = min(100f, boostReserve + 11f * safeDt)
        }
        physics.step(
            dt = safeDt,
            pitchInput = pitchInput,
            rollInput = rollInput,
            yawInput = yawInput,
            throttleUp = throttleUp,
            throttleDown = throttleDown,
            brakeHeld = brakeHeld,
            boostHeld = effectiveBoost,
            onTakeoff = {
                totalScore += 450
                physics.saveRespawnAnchor(physics.posX, max(physics.posY, 165f), physics.posZ + 120f, physics.headingDeg)
                triggerCallout("AIRBORNE! +450 • RETRACT GEAR FOR SPEED", 2.4f)
                audioFeedback?.playNitroBoostSound()
            },
            onLoopCompleted = {
                aerobaticManueversCount++
                val pts = if (course.challengeType == FlightChallengeType.AEROBATIC_CHALLENGE) 1100 else 650
                totalScore += pts
                triggerCallout("360° INSIDE LOOP! +$pts", 2.0f)
                audioFeedback?.playLapCompleteSound()
            },
            onBarrelRollCompleted = {
                aerobaticManueversCount++
                val pts = if (course.challengeType == FlightChallengeType.AEROBATIC_CHALLENGE) 950 else 550
                totalScore += pts
                triggerCallout("360° BARREL ROLL! +$pts", 2.0f)
                audioFeedback?.playLapCompleteSound()
            },
            onTouchdown = { grade, sinkMs ->
                val pts = when (grade) {
                    FlightTouchdownGrade.BUTTER -> {
                        cleanLandingsCount++
                        1800
                    }
                    FlightTouchdownGrade.FIRM -> {
                        cleanLandingsCount++
                        1100
                    }
                    FlightTouchdownGrade.HARD -> 450
                    else -> 0
                }
                totalScore += pts
                val label = when (grade) {
                    FlightTouchdownGrade.BUTTER -> "BUTTER TOUCHDOWN (${String.format("%.1f", sinkMs)} m/s) +$pts"
                    FlightTouchdownGrade.FIRM -> "FIRM TOUCHDOWN (${String.format("%.1f", sinkMs)} m/s) +$pts"
                    else -> "HARD TOUCHDOWN +$pts"
                }
                triggerCallout(label, 2.8f)
                audioFeedback?.playLapCompleteSound()
                if (course.challengeType == FlightChallengeType.PRECISION_LANDING ||
                    (course.challengeType == FlightChallengeType.AIRPORT_OPERATIONS && gatesCleared >= gates.size - 1)
                ) {
                    triggerCallout("APPLY BRAKES TO STOP ON RUNWAY!", 2.4f)
                }
            },
            onCrash = { reason ->
                crashesCount++
                warningBannerText = "$reason • RESPAWNING"
                triggerCallout("IMPACT! $reason", 2.0f)
                audioFeedback?.playCrashSound()
            }
        )

        // Update contextual safety warnings
        warningBannerText = when {
            physics.phase == FlightPhase.CRASHED -> physics.lastCrashReason
            physics.isStalling -> "STALL! PITCH DOWN + ADD THROTTLE"
            physics.isStallWarning -> "LOW AIRSPEED • STALL WARNING"
            !physics.isGrounded && !physics.gearDeployed && physics.posY < 90f && physics.verticalSpeedMs < -3f &&
                (course.challengeType == FlightChallengeType.PRECISION_LANDING || course.challengeType == FlightChallengeType.AIRPORT_OPERATIONS) ->
                "DEPLOY LANDING GEAR!"
            else -> ""
        }

        // Check Sky Ring / Gate Clearances
        if (currentGateIndex < gates.size) {
            val g = gates[currentGateIndex]
            val dx = physics.posX - g.x
            val dy = physics.posY - g.y
            val dz = physics.posZ - g.z
            val hitRadius = max(g.radiusM + aircraft.wingspanM * 0.35f, 38f)
            if (dx * dx + dy * dy + dz * dz <= hitRadius * hitRadius) {
                gatesCleared++
                currentGateIndex++
                physics.saveRespawnAnchor(g.x, max(g.y, 130f), g.z, physics.headingDeg)
                val gatePts = when (course.challengeType) {
                    FlightChallengeType.AIR_RACE -> 750
                    FlightChallengeType.CANYON_FLIGHT -> 850
                    else -> 500
                }
                totalScore += gatePts
                triggerCallout("${g.label} CLEARED! +$gatePts", 1.8f)
                audioFeedback?.playLapCompleteSound()

                val isRingOnlyMode = course.challengeType == FlightChallengeType.FREE_FLIGHT ||
                    course.challengeType == FlightChallengeType.AEROBATIC_CHALLENGE ||
                    course.challengeType == FlightChallengeType.AIR_RACE ||
                    course.challengeType == FlightChallengeType.CANYON_FLIGHT
                if (isRingOnlyMode && currentGateIndex >= gates.size) {
                    completeMission()
                }
            }
        }

        // Landing Mission Completion check: rolled out cleanly to low taxi speed on runway after landing
        if ((course.challengeType == FlightChallengeType.PRECISION_LANDING ||
                course.challengeType == FlightChallengeType.AIRPORT_OPERATIONS) &&
            physics.isGrounded &&
            physics.hasTouchedDownCleanly &&
            physics.airspeedKmh <= 28f &&
            physics.isOnRunway(physics.posX, physics.posZ)
        ) {
            completeMission()
        }

        updateCamera(safeDt)
    }

    private fun completeMission() {
        if (isMissionComplete) return
        isMissionComplete = true
        physics.phase = FlightPhase.COMPLETED
        val elapsedSec = elapsedTimeMs / 1000f
        if (elapsedSec < course.parTimeSec) {
            totalScore += ((course.parTimeSec - elapsedSec) * 45f).toInt().coerceAtLeast(0)
        }
        if (crashesCount == 0) totalScore += 600
        triggerCallout("FLIGHT MISSION COMPLETE!", 3.0f)
        audioFeedback?.playFinishCheer()
    }

    private fun triggerCallout(msg: String, durationSec: Float) {
        activeCalloutText = msg
        calloutTimerSec = durationSec
    }

    private fun updateCamera(dt: Float) {
        if (!camInit) resetCamera()
        val chaseBack = max(14.5f, aircraft.wingspanM * 0.92f + aircraft.lengthM * 0.60f)
        val chaseUp = max(4.2f, aircraft.lengthM * 0.15f + 2.5f)
        val speedNorm = (physics.airspeedKmh / aircraft.maxSpeedKmh.coerceAtLeast(250f)).coerceIn(0f, 1.15f)
        val pull = chaseBack + speedNorm * 4.5f

        val desiredCamX = physics.posX - physics.fwdX * pull + physics.upX * chaseUp * 0.45f
        val desiredCamY = max(2.2f, physics.posY - physics.fwdY * pull + chaseUp)
        val desiredCamZ = physics.posZ - physics.fwdZ * pull + physics.upZ * chaseUp * 0.45f

        val followGain = cameraFollowStrength.coerceIn(0.4f, 1.5f)
        val kPos = 1f - exp(-(8.8f * followGain) * dt)
        camPosX += (desiredCamX - camPosX) * kPos
        camPosY += (desiredCamY - camPosY) * kPos
        camPosZ += (desiredCamZ - camPosZ) * kPos

        if (physics.impactIntensity > 0.02f) {
            val s = physics.impactIntensity * 0.65f
            camPosX += kotlin.math.sin(runTimeSec * 52f) * s
            camPosY += kotlin.math.sin(runTimeSec * 69f) * s
        }

        // Look ahead along blend of aircraft nose and velocity vector so gates & runway stay centered cleanly
        val velLen = sqrt(physics.velX * physics.velX + physics.velY * physics.velY + physics.velZ * physics.velZ)
        val lookDirX: Float
        val lookDirY: Float
        val lookDirZ: Float
        if (velLen > 5f && !physics.isGrounded) {
            lookDirX = physics.fwdX * 0.68f + (physics.velX / velLen) * 0.32f
            lookDirY = physics.fwdY * 0.68f + (physics.velY / velLen) * 0.32f
            lookDirZ = physics.fwdZ * 0.68f + (physics.velZ / velLen) * 0.32f
        } else {
            lookDirX = physics.fwdX
            lookDirY = physics.fwdY
            lookDirZ = physics.fwdZ
        }
        val desiredTargetX = physics.posX + lookDirX * 36f
        val desiredTargetY = physics.posY + lookDirY * 36f + 0.8f
        val desiredTargetZ = physics.posZ + lookDirZ * 36f
        camTargetX += (desiredTargetX - camTargetX) * kPos
        camTargetY += (desiredTargetY - camTargetY) * kPos
        camTargetZ += (desiredTargetZ - camTargetZ) * kPos

        // Blend camera up gently between world up and 16% aircraft bank for a steady, comfortable horizon
        val desiredUpX = physics.upX * 0.16f
        val desiredUpY = physics.upY * 0.16f + 0.84f
        val desiredUpZ = physics.upZ * 0.16f
        val kUp = 1f - exp(-(5.5f * followGain) * dt)
        camUpX += (desiredUpX - camUpX) * kUp
        camUpY += (desiredUpY - camUpY) * kUp
        camUpZ += (desiredUpZ - camUpZ) * kUp
        val uLen = sqrt(camUpX * camUpX + camUpY * camUpY + camUpZ * camUpZ).coerceAtLeast(1e-4f)
        camUpX /= uLen; camUpY /= uLen; camUpZ /= uLen

        val desiredFov = 58f + speedNorm * 13f + (if (isBoostActive) 4.5f else 0f)
        camFovDeg += (desiredFov - camFovDeg) * (1f - exp(-4.5f * dt))
    }

    fun writeRenderSnapshot(out: FlightRenderSnapshot) {
        out.runTime = runTimeSec
        out.isFinished = isMissionComplete
        out.isCrashed = physics.phase == FlightPhase.CRASHED
        out.isStalling = physics.isStalling
        out.isBoostActive = isBoostActive
        out.posX = physics.posX
        out.posY = physics.posY
        out.posZ = physics.posZ
        out.rightX = physics.rightX; out.rightY = physics.rightY; out.rightZ = physics.rightZ
        out.upX = physics.upX; out.upY = physics.upY; out.upZ = physics.upZ
        out.fwdX = physics.fwdX; out.fwdY = physics.fwdY; out.fwdZ = physics.fwdZ
        out.propSpinDeg = propSpinDeg
        out.gearDeployFraction = if (physics.gearDeployed) 1.0f else 0.0f
        out.throttle = physics.throttle
        out.airspeedKmh = physics.airspeedKmh
        out.activeGateIndex = currentGateIndex
        out.camPosX = camPosX; out.camPosY = camPosY; out.camPosZ = camPosZ
        out.camTargetX = camTargetX; out.camTargetY = camTargetY; out.camTargetZ = camTargetZ
        out.camUpX = camUpX; out.camUpY = camUpY; out.camUpZ = camUpZ
        out.camFovDeg = camFovDeg
    }

    fun progressFraction(): Float {
        if (isMissionComplete) return 1f
        val totalSteps = gates.size + (if (course.challengeType == FlightChallengeType.PRECISION_LANDING || course.challengeType == FlightChallengeType.AIRPORT_OPERATIONS) 1 else 0)
        if (totalSteps <= 0) return 0f
        return (gatesCleared.toFloat() / totalSteps.toFloat()).coerceIn(0f, 0.98f)
    }
}
