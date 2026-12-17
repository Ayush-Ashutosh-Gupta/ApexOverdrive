package com.example.engine.boat

import com.example.engine.ArcadeAudioFeedback
import com.example.model.Boat
import com.example.model.BoatCatalog
import com.example.model.BoatCourse
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

class BoatRivalState(
    val id: String,
    val boat: Boat,
    var posX: Float = 0f,
    var posY: Float = 0f,
    var posZ: Float = 0f,
    var velX: Float = 0f,
    var velZ: Float = 0f,
    var headingRad: Float = 0f,
    var speedMs: Float = 0f,
    var rollDeg: Float = 0f,
    var pitchDeg: Float = 0f,
    var targetWaypointIdx: Int = 1,
    var checkpointsClearedTotal: Int = 0,
    var completedLaps: Int = 0,
    var hasFinished: Boolean = false,
    var finishTimeMs: Long = Long.MAX_VALUE,
    var lateralLaneBias: Float = 0f,
    val basePaceMultiplier: Float = 1.0f
)

/**
 * Coordinates the complete Boat Racing simulation:
 *  - Race countdown (READY -> 3 -> 2 -> 1 -> GO!)
 *  - Player BoatPhysicsEngine + Nitro + Wave splashdowns
 *  - Sequential checkpoint gates & lap validation (prevents gate skipping)
 *  - Wrong-way / Missed-checkpoint detection & compass bearing to active gate
 *  - 3 AI rival boats competing across laps with boat-to-boat separation
 *  - Lock-free snapshot output for OpenGL ES 2.0 interpolation
 */
class BoatGameWorld(
    val course: BoatCourse,
    val playerBoat: Boat,
    initialBestTimeMs: Long = 0L,
    initialBestScore: Int = 0,
    private val audioFeedback: ArcadeAudioFeedback? = null
) {
    val waveField = OceanWaveField(course.waveConfig)
    val physics = BoatPhysicsEngine(playerBoat, course, waveField)

    val waypoints = course.waypoints
    val totalWaypoints: Int = waypoints.size.coerceAtLeast(3)

    // Race & progress state
    var totalSimTimeSec: Float = 0f
        private set
    var raceElapsedMs: Long = 0L
        private set
    var currentLapStartMs: Long = 0L
        private set
    var bestLapTimeMs: Long = 0L
        private set
    var initialCourseBestTimeMs: Long = initialBestTimeMs
        private set
    var initialCourseBestScore: Int = initialBestScore
        private set

    var completedLaps: Int = 0
        private set
    val currentLapNumber: Int
        get() = (completedLaps + 1).coerceAtMost(course.laps)

    // Index into course.waypoints for the next gate player MUST clear
    var nextWaypointIndex: Int = 1
        private set
    var checkpointsClearedInLap: Int = 0
        private set
    var totalCheckpointsCleared: Int = 0
        private set

    var countdownRemainingSec: Float = 2.6f
        private set
    val isCountdownActive: Boolean
        get() = countdownRemainingSec > 0f
    var countdownLabel: String = "READY"
        private set

    var nitroReserve: Float = 100f
        private set
    var isBoostActive: Boolean = false
        private set
    var totalScore: Int = 0
        private set

    var isRaceFinished: Boolean = false
        private set
    var finishTimeMs: Long = 0L
        private set
    var finishPosition: Int = 1
        private set

    var playerPosition: Int = 1
        private set
    var isWrongWay: Boolean = false
        private set
    var nextGateDistM: Int = 0
        private set
    var nextGateRelBearingDeg: Float = 0f
        private set

    var activeCalloutText: String = ""
        private set
    var warningBannerText: String = ""
        private set

    private var calloutTimerSec: Float = 0f
    private var warningTimerSec: Float = 0f
    private var goBannerTimerSec: Float = 0f
    private var lastCountdownDigit: Int = -1
    private var wrongWayAccumSec: Float = 0f
    private var playerProgressScore: Float = 0f

    // Chase camera state (smooth marine follow camera)
    private var camPosX: Float = 0f
    private var camPosY: Float = 5.5f
    private var camPosZ: Float = -16f
    private var camTargetX: Float = 0f
    private var camTargetY: Float = 1.6f
    private var camTargetZ: Float = 20f
    private var camFovDeg: Float = 60f
    private var camHeadingRad: Float = 0f
    private var camInitialized: Boolean = false
    var cameraFollowStrength: Float = 1.0f

    // 3 AI rival boats using remaining BoatCatalog hulls
    val rivals: List<BoatRivalState>
    private val rivalWaveSample = WaveSample()

    // Pre-computed course bounds for HUD minimap projection
    val courseMinX: Float
    val courseMaxX: Float
    val courseMinZ: Float
    val courseMaxZ: Float

    init {
        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE
        var maxZ = -Float.MAX_VALUE
        for (wp in waypoints) {
            minX = min(minX, wp.x)
            maxX = max(maxX, wp.x)
            minZ = min(minZ, wp.z)
            maxZ = max(maxZ, wp.z)
        }
        val pad = 65f
        courseMinX = minX - pad
        courseMaxX = maxX + pad
        courseMinZ = minZ - pad
        courseMaxZ = maxZ + pad

        val rivalBoats = BoatCatalog.boats.filter { it.id != playerBoat.id }
            .ifEmpty { BoatCatalog.boats }
        val startWp = waypoints[0]
        val wp1 = waypoints[1]
        val startHeading = atan2(wp1.x - startWp.x, wp1.z - startWp.z)
        val fwdX = sin(startHeading)
        val fwdZ = cos(startHeading)
        val rightX = -cos(startHeading)
        val rightZ = sin(startHeading)

        rivals = List(3) { idx ->
            val rb = rivalBoats[idx % rivalBoats.size]
            val lateralOffset = when (idx) {
                0 -> -7.5f
                1 -> 7.5f
                else -> 13.5f
            }
            val backOffset = when (idx) {
                0 -> -6f
                1 -> -6f
                else -> -12f
            }
            val rx = startWp.x + fwdX * backOffset + rightX * lateralOffset
            val rz = startWp.z + fwdZ * backOffset + rightZ * lateralOffset
            BoatRivalState(
                id = "rival_${idx + 1}",
                boat = rb,
                posX = rx,
                posY = waveField.sampleHeight(rx, rz, 0f),
                posZ = rz,
                headingRad = startHeading,
                targetWaypointIdx = 1,
                lateralLaneBias = (idx - 1) * 6.5f,
                basePaceMultiplier = when (idx) {
                    0 -> 0.96f
                    1 -> 0.90f
                    else -> 0.85f
                }
            )
        }

        // Position player slightly left of center on front/mid grid
        val playerStartX = startWp.x + rightX * -2.5f
        val playerStartZ = startWp.z + rightZ * -2.5f
        physics.resetPose(playerStartX, playerStartZ, startHeading)
        camHeadingRad = startHeading
        resetCameraToBoat()
        updateGateBearingAndDistance()
    }

    fun configureControlTuning(
        controlSensitivity: Float,
        responseCurve: Float,
        cameraFollowStrength: Float
    ) {
        physics.controlSensitivity = controlSensitivity
        physics.responseCurve = responseCurve
        this.cameraFollowStrength = cameraFollowStrength.coerceIn(0.4f, 1.5f)
    }

    fun skipCountdownForTesting() {
        countdownRemainingSec = 0f
        countdownLabel = ""
        goBannerTimerSec = 0f
    }

    fun update(
        dt: Float,
        steerInput: Float,
        throttleHeld: Boolean,
        brakeHeld: Boolean,
        boostHeld: Boolean
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        totalSimTimeSec += safeDt

        if (calloutTimerSec > 0f) {
            calloutTimerSec = max(0f, calloutTimerSec - safeDt)
            if (calloutTimerSec <= 0f) activeCalloutText = ""
        }
        if (warningTimerSec > 0f) {
            warningTimerSec = max(0f, warningTimerSec - safeDt)
            if (warningTimerSec <= 0f) warningBannerText = ""
        }
        if (goBannerTimerSec > 0f) {
            goBannerTimerSec = max(0f, goBannerTimerSec - safeDt)
            if (goBannerTimerSec <= 0f && !isCountdownActive) countdownLabel = ""
        }

        // Handle start countdown
        if (countdownRemainingSec > 0f) {
            countdownRemainingSec = max(0f, countdownRemainingSec - safeDt)
            val digit = when {
                countdownRemainingSec > 2.0f -> 4
                countdownRemainingSec > 1.33f -> 3
                countdownRemainingSec > 0.66f -> 2
                countdownRemainingSec > 0f -> 1
                else -> 0
            }
            countdownLabel = when (digit) {
                4 -> "READY"
                3 -> "3"
                2 -> "2"
                1 -> "1"
                else -> "GO!"
            }
            if (digit != lastCountdownDigit) {
                lastCountdownDigit = digit
                if (digit in 1..3) {
                    audioFeedback?.playCountdownBeep(highPitch = false)
                } else if (digit == 0) {
                    goBannerTimerSec = 0.85f
                    audioFeedback?.playCountdownBeep(highPitch = true)
                }
            }
            // Gentle idle wave bobbing while waiting at start buoys
            physics.step(
                dt = safeDt,
                steerInput = 0f,
                throttleHeld = false,
                brakeHeld = false,
                boostActive = false,
                raceTimeSec = totalSimTimeSec
            )
            updateRivalsIdle(safeDt)
            updateCamera(safeDt)
            updateGateBearingAndDistance()
            return
        }

        if (isRaceFinished) {
            // Auto-coast gently to victory parade after finish
            physics.step(
                dt = safeDt,
                steerInput = 0f,
                throttleHeld = false,
                brakeHeld = false,
                boostActive = false,
                raceTimeSec = totalSimTimeSec
            )
            updateRivals(safeDt)
            updateCamera(safeDt)
            return
        }

        val dtMs = (safeDt * 1000f).toLong().coerceAtLeast(1L)
        raceElapsedMs += dtMs

        // Nitro reserve & active state
        val wantsBoost = boostHeld && !brakeHeld && nitroReserve > 1.5f
        if (wantsBoost) {
            if (!isBoostActive) audioFeedback?.playNitroBoostSound()
            isBoostActive = true
            nitroReserve = max(0f, nitroReserve - 24f * safeDt)
        } else {
            isBoostActive = false
            val recharge = if (physics.isPlaning) 7.5f else 4.2f
            nitroReserve = min(100f, nitroReserve + recharge * safeDt)
        }

        // Step BoatPhysicsEngine
        physics.step(
            dt = safeDt,
            steerInput = steerInput,
            throttleHeld = throttleHeld,
            brakeHeld = brakeHeld,
            boostActive = isBoostActive,
            raceTimeSec = totalSimTimeSec
        )

        // Feedback for splashdowns & collisions
        if (physics.justSplashedDown) {
            if (physics.splashIntensity > 0.45f) {
                totalScore += (physics.splashIntensity * 80f).toInt()
                triggerCallout("WAVE JUMP!", 0.9f)
                audioFeedback?.vibrate(
                    durationMs = (physics.splashIntensity * 90f).toLong().coerceIn(25L, 100L),
                    amplitude = 140
                )
            }
        }
        if (physics.lastObstacleImpact > 0.1f) {
            triggerWarning("HULL IMPACT!", 1.0f)
            audioFeedback?.playCrashSound()
            audioFeedback?.vibrate(
                durationMs = (physics.lastObstacleImpact * 120f).toLong().coerceIn(35L, 140L),
                amplitude = 220
            )
        }

        // Update AI rivals & resolve boat-to-boat contact
        updateRivals(safeDt)
        resolvePlayerRivalCollisions()

        // Evaluate sequential checkpoint gate & wrong-way status
        evaluateCheckpointsAndLaps(safeDt)
        updateGateBearingAndDistance()
        updateRaceStandings()
        updateCamera(safeDt)
    }

    private fun evaluateCheckpointsAndLaps(dt: Float) {
        val targetWp = waypoints[nextWaypointIndex]
        val dx = targetWp.x - physics.posX
        val dz = targetWp.z - physics.posZ
        val dist = hypot(dx, dz)

        // Gate detection radius (+ modest buffer so wide planing turns through gate register cleanly)
        val clearRadius = targetWp.gateRadiusM + 6f
        if (dist <= clearRadius) {
            onCheckpointCleared()
            return
        }

        // Check wrong-way heading if moving at speed away from next waypoint
        if (physics.speedMs > 9.5f && dist > 1e-3f) {
            val toGateX = dx / dist
            val toGateZ = dz / dist
            val align = physics.fwdX * toGateX + physics.fwdZ * toGateZ
            if (align < -0.32f) {
                wrongWayAccumSec += dt
                if (wrongWayAccumSec > 0.75f) {
                    isWrongWay = true
                    warningBannerText = "WRONG WAY — TURN AROUND"
                    warningTimerSec = 0.45f
                }
            } else {
                wrongWayAccumSec = max(0f, wrongWayAccumSec - dt * 2f)
                if (wrongWayAccumSec <= 0.1f) isWrongWay = false
            }
        } else {
            wrongWayAccumSec = max(0f, wrongWayAccumSec - dt)
            if (wrongWayAccumSec <= 0.1f) isWrongWay = false
        }
    }

    private fun onCheckpointCleared() {
        isWrongWay = false
        wrongWayAccumSec = 0f
        totalCheckpointsCleared += 1
        checkpointsClearedInLap += 1
        nitroReserve = min(100f, nitroReserve + 16f)
        totalScore += 250 + (physics.speedKmh * 1.4f).toInt()
        audioFeedback?.playCountdownBeep(highPitch = true)
        audioFeedback?.vibrate(durationMs = 45L, amplitude = 130)

        if (nextWaypointIndex == 0 && checkpointsClearedInLap >= totalWaypoints) {
            // Completed full lap across Start/Finish gate
            val lapTimeMs = (raceElapsedMs - currentLapStartMs).coerceAtLeast(1L)
            currentLapStartMs = raceElapsedMs
            if (bestLapTimeMs == 0L || lapTimeMs < bestLapTimeMs) {
                bestLapTimeMs = lapTimeMs
            }
            completedLaps += 1
            checkpointsClearedInLap = 0
            nextWaypointIndex = 1

            if (completedLaps >= course.laps) {
                isRaceFinished = true
                finishTimeMs = raceElapsedMs
                updateRaceStandings()
                finishPosition = playerPosition
                val posBonus = when (finishPosition) {
                    1 -> 2500
                    2 -> 1500
                    3 -> 900
                    else -> 400
                }
                val hullBonus = (physics.integrityPercent * 8f).toInt()
                totalScore += posBonus + hullBonus
                triggerCallout("FINISH P$finishPosition!", 2.5f)
                audioFeedback?.playFinishCheer()
            } else {
                triggerCallout("LAP ${completedLaps + 1}/${course.laps}", 1.5f)
                audioFeedback?.playLapCompleteSound()
            }
        } else {
            nextWaypointIndex = (nextWaypointIndex + 1) % totalWaypoints
            if (nextWaypointIndex == 0) {
                triggerCallout("FINAL GATE AHEAD", 1.1f)
            }
        }
    }

    private fun updateGateBearingAndDistance() {
        val wp = waypoints[nextWaypointIndex]
        val dx = wp.x - physics.posX
        val dz = wp.z - physics.posZ
        nextGateDistM = hypot(dx, dz).toInt()

        val targetHeading = atan2(dx, dz)
        // Bearing relative to player heading: negative = gate is to LEFT, positive = gate is to RIGHT
        val relRad = BoatPhysicsEngine.wrapAngleRad(physics.headingRad - targetHeading)
        nextGateRelBearingDeg = (relRad * RAD_TO_DEG)
    }

    private fun updateRaceStandings() {
        val wp = waypoints[nextWaypointIndex]
        val prevIdx = (nextWaypointIndex - 1 + totalWaypoints) % totalWaypoints
        val prevWp = waypoints[prevIdx]
        val segLen = hypot(wp.x - prevWp.x, wp.z - prevWp.z).coerceAtLeast(10f)
        val distToNext = hypot(wp.x - physics.posX, wp.z - physics.posZ)
        val frac = (1f - distToNext / segLen).coerceIn(0f, 0.99f)
        playerProgressScore = (completedLaps * totalWaypoints + checkpointsClearedInLap + frac)

        var aheadCount = 0
        for (rival in rivals) {
            val rTarget = waypoints[rival.targetWaypointIdx]
            val rPrev = waypoints[(rival.targetWaypointIdx - 1 + totalWaypoints) % totalWaypoints]
            val rSeg = hypot(rTarget.x - rPrev.x, rTarget.z - rPrev.z).coerceAtLeast(10f)
            val rDist = hypot(rTarget.x - rival.posX, rTarget.z - rival.posZ)
            val rFrac = (1f - rDist / rSeg).coerceIn(0f, 0.99f)
            val rivalProg = if (rival.hasFinished) {
                (course.laps * totalWaypoints + 100f) - (rival.finishTimeMs / 100_000f)
            } else {
                rival.checkpointsClearedTotal + rFrac
            }
            if (rivalProg > playerProgressScore) {
                aheadCount++
            }
        }
        playerPosition = (aheadCount + 1).coerceIn(1, 4)
    }

    private fun updateRivalsIdle(dt: Float) {
        for (rival in rivals) {
            waveField.sampleWave(rival.posX, rival.posZ, totalSimTimeSec, rivalWaveSample)
            rival.posY += (waveSampleY(rivalWaveSample) - rival.posY) * (1f - exp(-8f * dt))
            rival.pitchDeg = (atan2(rivalWaveSample.slopeZ, 1f) * RAD_TO_DEG * 0.45f).coerceIn(-12f, 12f)
            rival.rollDeg = (-atan2(rivalWaveSample.slopeX, 1f) * RAD_TO_DEG * 0.45f).coerceIn(-12f, 12f)
        }
    }

    private fun waveSampleY(ws: WaveSample): Float = ws.heightY

    private fun updateRivals(dt: Float) {
        val playerProg = playerProgressScore
        for (rival in rivals) {
            val targetWp = waypoints[rival.targetWaypointIdx]
            val nextIdx = (rival.targetWaypointIdx + 1) % totalWaypoints
            val nextWp = waypoints[nextIdx]

            // Offset target slightly by rival lane bias perpendicular to next leg
            val legDx = nextWp.x - targetWp.x
            val legDz = nextWp.z - targetWp.z
            val legLen = hypot(legDx, legDz).coerceAtLeast(1f)
            val perpX = -legDz / legLen
            val perpZ = legDx / legLen

            val aimX = targetWp.x + perpX * rival.lateralLaneBias
            val aimZ = targetWp.z + perpZ * rival.lateralLaneBias
            val dx = aimX - rival.posX
            val dz = aimZ - rival.posZ
            val dist = hypot(dx, dz)

            if (dist < (targetWp.gateRadiusM + 10f)) {
                rival.checkpointsClearedTotal += 1
                if (rival.targetWaypointIdx == 0 && rival.checkpointsClearedTotal >= totalWaypoints) {
                    rival.completedLaps += 1
                    if (rival.completedLaps >= course.laps && !rival.hasFinished) {
                        rival.hasFinished = true
                        rival.finishTimeMs = raceElapsedMs
                    }
                }
                rival.targetWaypointIdx = nextIdx
            }

            val desiredHeading = atan2(dx, dz)
            val errRad = BoatPhysicsEngine.wrapAngleRad(desiredHeading - rival.headingRad)
            val turnRate = (1.1f + rival.boat.turnResponsiveness * 1.15f)
            val appliedYaw = errRad.coerceIn(-turnRate * dt, turnRate * dt)
            rival.headingRad = BoatPhysicsEngine.wrapAngleRad(rival.headingRad + appliedYaw)

            // Rubber-banding so competition stays engaging without unfair teleporting
            val rivalProg = rival.checkpointsClearedTotal.toFloat()
            val gap = playerProg - rivalProg
            val rubberBand = (1.0f + gap * 0.045f).coerceIn(0.84f, 1.16f)
            val cornerSlow = 1.0f - (abs(errRad) / PI.toFloat()).coerceIn(0f, 0.35f)
            val targetSpeedMs = (rival.boat.topSpeedKmh / 3.6f) *
                0.86f *
                rival.basePaceMultiplier *
                rubberBand *
                cornerSlow

            rival.speedMs += (targetSpeedMs - rival.speedMs) * (1f - exp(-2.2f * dt))
            val fx = sin(rival.headingRad)
            val fz = cos(rival.headingRad)
            rival.velX += (fx * rival.speedMs - rival.velX) * (1f - exp(-4.0f * dt))
            rival.velZ += (fz * rival.speedMs - rival.velZ) * (1f - exp(-4.0f * dt))

            rival.posX += rival.velX * dt
            rival.posZ += rival.velZ * dt

            waveField.sampleWave(rival.posX, rival.posZ, totalSimTimeSec, rivalWaveSample)
            rival.posY += (rivalWaveSample.heightY - rival.posY) * (1f - exp(-10f * dt))
            val bankTarget = (-errRad * 14f).coerceIn(-18f, 18f)
            rival.rollDeg += (bankTarget - rival.rollDeg) * (1f - exp(-6f * dt))
            val pitchTarget = (2.5f + atan2(rivalWaveSample.slopeZ * fz + rivalWaveSample.slopeX * fx, 1f) * RAD_TO_DEG * 0.65f)
                .coerceIn(-14f, 16f)
            rival.pitchDeg += (pitchTarget - rival.pitchDeg) * (1f - exp(-6f * dt))
        }
    }

    private fun resolvePlayerRivalCollisions() {
        val minDist = 4.2f
        for (rival in rivals) {
            val dx = physics.posX - rival.posX
            val dz = physics.posZ - rival.posZ
            val distSq = dx * dx + dz * dz
            if (distSq < minDist * minDist && distSq > 1e-4f) {
                val dist = sqrt(distSq)
                val nx = dx / dist
                val nz = dz / dist
                val overlap = (minDist - dist) * 0.5f
                physics.posX += nx * overlap
                physics.posZ += nz * overlap
                rival.posX -= nx * overlap
                rival.posZ -= nz * overlap

                val relVx = physics.velX - rival.velX
                val relVz = physics.velZ - rival.velZ
                val vn = relVx * nx + relVz * nz
                if (vn < 0f) {
                    val j = -vn * 0.65f
                    physics.velX += nx * j
                    physics.velZ += nz * j
                    rival.velX -= nx * j
                    rival.velZ -= nz * j
                }
            }
        }
    }

    private fun resetCameraToBoat() {
        val fx = physics.fwdX
        val fz = physics.fwdZ
        camPosX = physics.posX - fx * 15.5f
        camPosY = physics.posY + 4.8f
        camPosZ = physics.posZ - fz * 15.5f
        camTargetX = physics.posX + fx * 18f
        camTargetY = physics.posY + 1.6f
        camTargetZ = physics.posZ + fz * 18f
        camFovDeg = 60f
        camInitialized = true
    }

    private fun updateCamera(dt: Float) {
        if (!camInitialized) resetCameraToBoat()

        // Smooth camera heading follow (turns gracefully behind hull without whipping)
        val followGain = (4.2f + cameraFollowStrength * 2.4f)
        val headingErr = BoatPhysicsEngine.wrapAngleRad(physics.headingRad - camHeadingRad)
        camHeadingRad = BoatPhysicsEngine.wrapAngleRad(camHeadingRad + headingErr * (1f - exp(-followGain * dt)))

        val camFx = sin(camHeadingRad)
        val camFz = cos(camHeadingRad)
        val speedNorm = (physics.speedKmh / playerBoat.topSpeedKmh.coerceAtLeast(80f)).coerceIn(0f, 1.3f)

        val followDist = 13.8f + speedNorm * 2.6f + (if (isBoostActive) 1.6f else 0f)
        val camHeight = 4.2f + speedNorm * 0.85f
        val baseWaterY = max(physics.waveSurfaceY, 0f)

        val desiredX = physics.posX - camFx * followDist
        val desiredY = max(physics.posY * 0.55f + baseWaterY * 0.45f, physics.waveSurfaceY + 1.5f) + camHeight
        val desiredZ = physics.posZ - camFz * followDist

        val posAlpha = 1f - exp(-7.5f * dt)
        camPosX += (desiredX - camPosX) * posAlpha
        camPosY += (desiredY - camPosY) * posAlpha
        camPosZ += (desiredZ - camPosZ) * posAlpha

        val lookFwd = 22f + speedNorm * 8f
        val desiredTargetX = physics.posX + physics.fwdX * lookFwd
        val desiredTargetY = physics.posY + 1.45f
        val desiredTargetZ = physics.posZ + physics.fwdZ * lookFwd

        val targetAlpha = 1f - exp(-10.5f * dt)
        camTargetX += (desiredTargetX - camTargetX) * targetAlpha
        camTargetY += (desiredTargetY - camTargetY) * targetAlpha
        camTargetZ += (desiredTargetZ - camTargetZ) * targetAlpha

        val targetFov = 59f + speedNorm * 8f + (if (isBoostActive) 6.5f else 0f)
        camFovDeg += (targetFov - camFovDeg) * (1f - exp(-5f * dt))
    }

    private fun triggerCallout(text: String, durationSec: Float) {
        activeCalloutText = text
        calloutTimerSec = durationSec
    }

    private fun triggerWarning(text: String, durationSec: Float) {
        warningBannerText = text
        warningTimerSec = durationSec
    }

    fun writeRenderSnapshot(out: BoatRenderSnapshot) {
        out.simTimeSec = totalSimTimeSec
        out.isFinished = isRaceFinished
        out.isBoostActive = isBoostActive
        out.isAirborne = physics.isAirborne
        out.justSplashedDown = physics.justSplashedDown
        out.splashIntensity = physics.splashIntensity
        out.activeWaypointIndex = nextWaypointIndex

        out.player.x = physics.posX
        out.player.y = physics.posY
        out.player.z = physics.posZ
        out.player.headingDeg = physics.headingRad * RAD_TO_DEG
        out.player.pitchDeg = physics.pitchDeg
        out.player.rollDeg = physics.rollDeg
        out.player.rudderAngle = physics.rudderAngle
        out.player.speedMs = physics.speedMs
        out.player.wakeStrength = if (physics.isAirborne) 0.1f else (physics.speedMs / 35f).coerceIn(0f, 1.3f)

        out.camPosX = camPosX
        out.camPosY = camPosY
        out.camPosZ = camPosZ
        out.camTargetX = camTargetX
        out.camTargetY = camTargetY
        out.camTargetZ = camTargetZ
        out.camFovDeg = camFovDeg

        val n = min(out.rivals.size, rivals.size)
        out.rivalCount = n
        for (i in 0 until n) {
            val src = rivals[i]
            val dst = out.rivals[i]
            dst.boatId = src.boat.id
            dst.x = src.posX
            dst.y = src.posY
            dst.z = src.posZ
            dst.headingDeg = src.headingRad * RAD_TO_DEG
            dst.pitchDeg = src.pitchDeg
            dst.rollDeg = src.rollDeg
            dst.speedMs = src.speedMs
        }
    }

    companion object {
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()
    }
}
