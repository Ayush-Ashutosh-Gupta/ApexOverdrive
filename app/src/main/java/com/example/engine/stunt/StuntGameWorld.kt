package com.example.engine.stunt

import com.example.engine.ArcadeAudioFeedback
import com.example.model.StuntCourse
import com.example.model.StuntSegmentType
import com.example.model.Vehicle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Thread-safe Solo Stunt game world coordinating countdown, 60Hz StuntPhysicsEngine,
 * anti-spam stunt combo scoring, checkpoints, crash respawn, finish placement & medals,
 * and zero-allocation GL render snapshots.
 */
class StuntGameWorld(
    val course: StuntCourse,
    val playerVehicle: Vehicle,
    val initialBestScore: Int = 0,
    val initialBestTimeMs: Long = 0L,
    private val audioFeedback: ArcadeAudioFeedback? = null
) {
    val geometry: StuntCourseGeometry = StuntCourseGeometry(course)
    val physics: StuntPhysicsEngine = StuntPhysicsEngine(playerVehicle, geometry)

    @Volatile var countdownSec: Float = 2.8f
        private set
    val isCountdown: Boolean
        get() = countdownSec > 0f

    @Volatile var isCourseFinished: Boolean = false
        private set
    @Volatile var elapsedTimeMs: Long = 0L
        private set
    @Volatile var runTimeSec: Float = 0f
        private set

    // Nitro reserve
    @Volatile var nitroAmount: Float = 100f
        private set
    @Volatile var isNitroActive: Boolean = false
        private set

    // Stunt Scoring & Combo State
    @Volatile var totalScore: Int = 0
        private set
    @Volatile var comboMultiplier: Float = 1.0f
        private set
    @Volatile var bestComboMultiplier: Float = 1.0f
        private set
    @Volatile var comboDecayTimer: Float = 0f
        private set
    @Volatile var totalTricksCount: Int = 0
        private set
    @Volatile var cleanLandingsCount: Int = 0
        private set
    @Volatile var crashesCount: Int = 0
        private set

    @Volatile var activeCalloutText: String = ""
        private set
    @Volatile var calloutTimerSec: Float = 0f
        private set
    @Volatile var crashBannerText: String = ""
        private set
    @Volatile var crashBannerTimerSec: Float = 0f
        private set

    // Checkpoint & Course Progression
    @Volatile var currentCheckpointIdx: Int = 0
        private set
    @Volatile var lastCheckpointDist: Float = 8f
        private set
    val totalCheckpoints: Int = (geometry.checkpointDistances.size - 1).coerceAtLeast(1)

    @Volatile var progressFraction: Float = 0f
        private set
    @Volatile var currentSegmentType: StuntSegmentType = StuntSegmentType.START_PAD
        private set

    // Anti-spam tracker & per-segment milestones (supports multi-loop & multi-corkscrew courses)
    private val recentTricks = ArrayDeque<String>(4)
    private val completedLoopIds = HashSet<String>(4)
    private val completedCorkscrewIds = HashSet<String>(4)
    private var driftAccumTimer = 0f
    private var lastSegmentType: StuntSegmentType = StuntSegmentType.START_PAD
    private var lastSegmentId: String = ""
    private var wheelSpinRad: Float = 0f
    private var lastBrakeInput: Boolean = false

    // Smoothed camera pose (world space, handles flips & vertical loops without flipping upside-down unexpectedly)
    private var camPosX = 0f; private var camPosY = 27f; private var camPosZ = -6f
    private var camTargetX = 0f; private var camTargetY = 25f; private var camTargetZ = 18f
    private var camUpX = 0f; private var camUpY = 1f; private var camUpZ = 0f
    private var camFovDeg = 58f
    private var camFwdX = 0f; private var camFwdY = 0f; private var camFwdZ = 1f
    private var camInit = false

    var cameraFollowStrength: Float = 1.0f

    fun configureControlTuning(
        steeringSensitivity: Float,
        steeringResponseCurve: Float,
        cameraFollowStrength: Float,
        isAnalogSource: Boolean
    ) {
        physics.steeringSensitivity = steeringSensitivity.coerceIn(0.5f, 2.0f)
        physics.steeringResponseCurve = steeringResponseCurve.coerceIn(0f, 1f)
        physics.isAnalogSteerSource = isAnalogSource
        this.cameraFollowStrength = cameraFollowStrength.coerceIn(0.4f, 1.5f)
    }

    private val surfaceScratch = StuntSurfaceSample()
    private val obstaclePoseScratch = StuntObstaclePose()
    private val stateLock = Any()

    init {
        geometry.sampleAtDistance(physics.courseDist, surfaceScratch)
        resetCamera()
    }

    private fun resetCamera() {
        camFwdX = physics.basisFwdX
        camFwdY = 0f
        camFwdZ = physics.basisFwdZ
        val len = sqrt(camFwdX * camFwdX + camFwdZ * camFwdZ).coerceAtLeast(1e-4f)
        camFwdX /= len; camFwdZ /= len

        camPosX = physics.worldX - camFwdX * 7.2f
        camPosY = physics.worldY + 3.0f
        camPosZ = physics.worldZ - camFwdZ * 7.2f
        camTargetX = physics.worldX + camFwdX * 14f
        camTargetY = physics.worldY + 1.4f
        camTargetZ = physics.worldZ + camFwdZ * 14f
        camUpX = 0f; camUpY = 1f; camUpZ = 0f
        camFovDeg = 58f
        camInit = true
    }

    fun update(
        dt: Float,
        steerInput: Float,
        throttleInput: Boolean,
        brakeInput: Boolean,
        nitroInput: Boolean,
        airPitchInput: Float = 0f,
        airRollInput: Float? = null
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        runTimeSec += safeDt

        if (calloutTimerSec > 0f) {
            calloutTimerSec = max(0f, calloutTimerSec - safeDt)
            if (calloutTimerSec == 0f) activeCalloutText = ""
        }
        if (crashBannerTimerSec > 0f) {
            crashBannerTimerSec = max(0f, crashBannerTimerSec - safeDt)
            if (crashBannerTimerSec == 0f) crashBannerText = ""
        }

        if (countdownSec > 0f) {
            countdownSec = max(0f, countdownSec - safeDt)
            updateCamera(safeDt)
            return
        }

        if (isCourseFinished) {
            physics.step(safeDt, 0f, throttleInput = false, brakeInput = false, isNitroActive = false)
            updateCamera(safeDt)
            return
        }

        // Advance active run timer
        elapsedTimeMs += (safeDt * 1000f).toLong().coerceAtLeast(1L)
        lastBrakeInput = brakeInput && physics.mode == StuntVehicleMode.GROUNDED
        wheelSpinRad = (wheelSpinRad + (physics.speedKmh / 3.6f) * safeDt * 3.1f) % (200f * kotlin.math.PI.toFloat())

        // Handle crash recovery respawn transition
        if (physics.mode == StuntVehicleMode.RECOVERING) {
            physics.step(safeDt, 0f, false, false, false)
            if (physics.recoverTimerSec <= 0f) {
                synchronized(stateLock) {
                    physics.respawnAtDistance(lastCheckpointDist)
                    nitroAmount = max(nitroAmount, 65f)
                    resetCamera()
                }
            } else {
                updateCamera(safeDt)
            }
            return
        }

        // Nitro reserve management (brake takes strict priority over boost; works from 0 km/h)
        val wantNitro = nitroInput && !brakeInput && nitroAmount > 1.5f
        isNitroActive = wantNitro
        if (wantNitro) {
            nitroAmount = max(0f, nitroAmount - 26f * safeDt)
        } else {
            val passiveGain = if (physics.isDrifting) 16f else 6.5f
            nitroAmount = min(100f, nitroAmount + passiveGain * safeDt)
        }

        // Combo decay when neither airborne nor drifting
        if (physics.mode == StuntVehicleMode.GROUNDED && !physics.isDrifting) {
            if (comboDecayTimer > 0f) {
                comboDecayTimer = max(0f, comboDecayTimer - safeDt)
                if (comboDecayTimer == 0f) {
                    comboMultiplier = 1.0f
                }
            }
        } else {
            comboDecayTimer = 4.2f
        }

        physics.step(
            dt = safeDt,
            steerInput = steerInput,
            throttleInput = throttleInput,
            brakeInput = brakeInput,
            isNitroActive = wantNitro,
            airPitchInput = airPitchInput,
            airRollInput = airRollInput,
            onGapCleared = { _ ->
                // Mark mid-air gap clear cue
                triggerCallout("CHASM LAUNCH!", 1.2f)
            },
            onLandingEvaluated = { quality, flips, rolls, airSec, peakH, gapCleared ->
                handleLandingRewards(quality, flips, rolls, airSec, peakH, gapCleared)
            },
            onCrash = { reason ->
                crashesCount++
                comboMultiplier = 1.0f
                comboDecayTimer = 0f
                crashBannerText = "$reason • RESPAWNING"
                crashBannerTimerSec = 1.4f
                triggerCallout("WIPEOUT!", 1.1f)
                audioFeedback?.playCrashSound()
            },
            onBoostPad = {
                nitroAmount = min(100f, nitroAmount + 28f)
                triggerCallout("BOOST PAD! +150", 1.1f)
                awardStuntPoints("BOOST_PAD", 150, countAsTrick = false)
                audioFeedback?.playNitroBoostSound()
            }
        )

        // Checkpoints, special segment completions (loop / corkscrew), and drift stunts
        geometry.sampleAtDistance(physics.courseDist, surfaceScratch)
        currentSegmentType = surfaceScratch.segmentType

        // Detect passing checkpoint gate
        if (physics.mode != StuntVehicleMode.RECOVERING && surfaceScratch.checkpointIndex > currentCheckpointIdx) {
            val cpIdx = surfaceScratch.checkpointIndex.coerceIn(0, geometry.checkpointDistances.lastIndex)
            currentCheckpointIdx = cpIdx
            lastCheckpointDist = geometry.checkpointDistances[cpIdx]
            awardStuntPoints("CHECKPOINT", 250, countAsTrick = false)
            triggerCallout("CHECKPOINT $cpIdx/$totalCheckpoints", 1.4f)
            audioFeedback?.playLapCompleteSound()
        }

        // Loop & Corkscrew segment completion (supports multi-loop courses via unique segment IDs)
        val curSegmentId = geometry.getSegmentIdAtDistance(physics.courseDist)
        if (physics.mode == StuntVehicleMode.GROUNDED) {
            if (lastSegmentType == StuntSegmentType.VERTICAL_LOOP &&
                (surfaceScratch.segmentType != StuntSegmentType.VERTICAL_LOOP || curSegmentId != lastSegmentId) &&
                lastSegmentId.isNotEmpty() &&
                completedLoopIds.add(lastSegmentId)
            ) {
                awardStuntPoints("LOOP_360", 1400, countAsTrick = true)
                nitroAmount = min(100f, nitroAmount + 35f)
                val label = if (completedLoopIds.size > 1) "DOUBLE LOOP #${completedLoopIds.size}! +1400" else "360° VERTICAL LOOP! +1400"
                triggerCallout(label, 2.0f)
                audioFeedback?.playLapCompleteSound()
            }
            if (lastSegmentType == StuntSegmentType.CORKSCREW &&
                (surfaceScratch.segmentType != StuntSegmentType.CORKSCREW || curSegmentId != lastSegmentId) &&
                lastSegmentId.isNotEmpty() &&
                completedCorkscrewIds.add(lastSegmentId)
            ) {
                awardStuntPoints("CORKSCREW_360", 1350, countAsTrick = true)
                nitroAmount = min(100f, nitroAmount + 35f)
                triggerCallout("CORKSCREW HELIX! +1350", 2.0f)
                audioFeedback?.playLapCompleteSound()
            }
            lastSegmentType = surfaceScratch.segmentType
            lastSegmentId = curSegmentId
        }

        // Dynamic Obstacle collision evaluation (zero allocations)
        if (physics.mode != StuntVehicleMode.RECOVERING && !isCourseFinished) {
            for (i in geometry.resolvedObstacles.indices) {
                if (abs(physics.courseDist - geometry.resolvedObstacles[i].anchorDistMeters) > 12f) continue
                geometry.sampleDynamicObstaclePose(i, runTimeSec, obstaclePoseScratch)
                val dx = physics.worldX - obstaclePoseScratch.worldX
                val dy = (physics.worldY + 0.65f) - obstaclePoseScratch.worldY
                val dz = physics.worldZ - obstaclePoseScratch.worldZ

                val projR = dx * obstaclePoseScratch.rightX + dy * obstaclePoseScratch.rightY + dz * obstaclePoseScratch.rightZ
                val projU = dx * obstaclePoseScratch.upX + dy * obstaclePoseScratch.upY + dz * obstaclePoseScratch.upZ
                val projF = dx * obstaclePoseScratch.fwdX + dy * obstaclePoseScratch.fwdY + dz * obstaclePoseScratch.fwdZ

                val localR: Float
                val localU: Float
                if (abs(obstaclePoseScratch.rollDeg) > 0.5f) {
                    val rad = obstaclePoseScratch.rollDeg * (kotlin.math.PI.toFloat() / 180f)
                    val c = kotlin.math.cos(rad)
                    val s = kotlin.math.sin(rad)
                    localR = projR * c - projU * s
                    localU = projR * s + projU * c
                } else {
                    localR = projR
                    localU = projU
                }

                if (abs(localR) <= obstaclePoseScratch.halfWidthM + 0.85f &&
                    abs(localU) <= obstaclePoseScratch.halfHeightM + 0.55f &&
                    abs(projF) <= obstaclePoseScratch.halfDepthM + 1.45f
                ) {
                    physics.triggerObstacleCrash("OBSTACLE IMPACT") { reason ->
                        crashesCount++
                        comboMultiplier = 1.0f
                        comboDecayTimer = 0f
                        crashBannerText = "$reason • RESPAWNING"
                        crashBannerTimerSec = 1.4f
                        triggerCallout("OBSTACLE WIPEOUT!", 1.2f)
                        audioFeedback?.playCrashSound()
                    }
                    break
                }
            }
        }

        // Grounded Drift Stunt accumulation
        if (physics.mode == StuntVehicleMode.GROUNDED && physics.isDrifting && physics.speedKmh > 110f) {
            driftAccumTimer += safeDt
            if (driftAccumTimer >= 1.15f) {
                driftAccumTimer = 0f
                val pts = awardStuntPoints("STUNT_DRIFT", 320, countAsTrick = true)
                if (pts > 0) {
                    triggerCallout("POWER DRIFT +$pts", 1.1f)
                }
            }
        } else {
            driftAccumTimer = 0f
        }

        // Course Progress & Finish Detection
        synchronized(stateLock) {
            progressFraction = (physics.courseDist / geometry.finishLineDistanceMeters.coerceAtLeast(1f)).coerceIn(0f, 1f)
        }

        if (physics.courseDist >= geometry.finishLineDistanceMeters &&
            (physics.mode == StuntVehicleMode.GROUNDED || (physics.mode == StuntVehicleMode.AIRBORNE && surfaceScratch.segmentType == StuntSegmentType.FINISH_PLATFORM))
        ) {
            completeCourse()
        }

        updateCamera(safeDt)
    }

    private fun handleLandingRewards(
        quality: StuntLandingQuality,
        flips: Int,
        rolls: Int,
        airSec: Float,
        peakH: Float,
        gapCleared: Boolean
    ) {
        if (quality == StuntLandingQuality.CRASH) return
        val qualityMult = if (quality == StuntLandingQuality.CLEAN) 1.0f else 0.55f
        if (quality == StuntLandingQuality.CLEAN) {
            cleanLandingsCount++
            comboMultiplier = min(4.0f, comboMultiplier + 0.35f + (flips + rolls) * 0.2f)
            if (comboMultiplier > bestComboMultiplier) bestComboMultiplier = comboMultiplier
            comboDecayTimer = 4.6f
            nitroAmount = min(100f, nitroAmount + 18f + (flips + rolls) * 14f)
            audioFeedback?.playNitroBoostSound()
        } else {
            comboMultiplier = 1.0f
            audioFeedback?.playCrashSound()
        }

        var landedPoints = 0
        val labelParts = ArrayList<String>(4)

        if (flips > 0) {
            val tag = if (physics.accumAirPitchDeg < 0f) "BACKFLIP" else "FRONTFLIP"
            val base = flips * 850 + (if (flips > 1) 450 else 0)
            landedPoints += awardStuntPoints(tag, (base * qualityMult).toInt(), countAsTrick = true)
            labelParts.add(if (flips > 1) "${flips}x $tag" else tag)
        }

        if (rolls > 0) {
            val base = rolls * 800 + (if (rolls > 1) 400 else 0)
            landedPoints += awardStuntPoints("BARREL_ROLL", (base * qualityMult).toInt(), countAsTrick = true)
            labelParts.add(if (rolls > 1) "${rolls}x BARREL ROLL" else "BARREL ROLL")
        }

        if (gapCleared) {
            landedPoints += awardStuntPoints("GAP_CLEAR", (680 * qualityMult).toInt(), countAsTrick = true)
            labelParts.add("GAP CLEAR")
        }

        if (airSec >= 1.25f || peakH >= 8.5f) {
            landedPoints += awardStuntPoints("BIG_AIR", (420 * qualityMult).toInt(), countAsTrick = (flips == 0 && rolls == 0))
            if (labelParts.isEmpty()) labelParts.add("BIG AIR")
        }

        if (quality == StuntLandingQuality.CLEAN) {
            landedPoints += awardStuntPoints("CLEAN_LAND", 280, countAsTrick = (labelParts.isEmpty() && airSec >= 0.6f))
            if (labelParts.isEmpty()) labelParts.add("CLEAN LANDING")
        } else if (labelParts.isEmpty()) {
            labelParts.add("ROUGH LANDING")
        }

        triggerCallout(
            "${labelParts.joinToString(" + ")}  +$landedPoints (x${String.format(Locale.US, "%.1f", comboMultiplier)})",
            2.1f
        )
    }

    private fun awardStuntPoints(trickKind: String, basePoints: Int, countAsTrick: Boolean): Int {
        // Anti-spam check: repeating exact same trick kind 3+ times without variety reduces points sharply
        var repeats = 0
        for (i in recentTricks.indices) {
            if (recentTricks[i] == trickKind) repeats++
        }
        val spamScale = when (repeats) {
            0 -> 1.0f
            1 -> 0.72f
            2 -> 0.40f
            else -> 0.22f
        }
        if (countAsTrick) {
            totalTricksCount++
            if (recentTricks.size >= 4) recentTricks.removeFirst()
            recentTricks.addLast(trickKind)
        }
        val finalPts = max(25, (basePoints * comboMultiplier * spamScale).toInt())
        totalScore += finalPts
        return finalPts
    }

    private fun completeCourse() {
        if (isCourseFinished) return
        isCourseFinished = true
        physics.mode = StuntVehicleMode.FINISHED

        // Time bonus if under parTimeSec
        val elapsedSec = elapsedTimeMs / 1000f
        if (elapsedSec < course.parTimeSec) {
            val savedSec = (course.parTimeSec - elapsedSec).toInt()
            totalScore += savedSec * 120
        }
        totalScore += cleanLandingsCount * 150
        progressFraction = 1f
        triggerCallout("COURSE COMPLETE!", 2.5f)
        audioFeedback?.playFinishCheer()
    }

    private fun triggerCallout(msg: String, durationSec: Float) {
        activeCalloutText = msg
        calloutTimerSec = durationSec
    }

    private fun updateCamera(dt: Float) {
        if (!camInit) resetCamera()

        // Smooth camera chase vector: follows course tangent while grounded (and vertical loop tangent!),
        // and follows horizontal velocity heading smoothly while airborne so flips never spin the camera upside down!
        val desiredFwdX: Float
        val desiredFwdY: Float
        val desiredFwdZ: Float
        val desiredUpX: Float
        val desiredUpY: Float
        val desiredUpZ: Float

        if (physics.mode == StuntVehicleMode.AIRBORNE) {
            val hLen = sqrt(physics.velX * physics.velX + physics.velZ * physics.velZ).coerceAtLeast(1e-3f)
            desiredFwdX = physics.velX / hLen
            desiredFwdY = (physics.velY / max(15f, hLen)).coerceIn(-0.42f, 0.48f)
            desiredFwdZ = physics.velZ / hLen
            desiredUpX = 0f; desiredUpY = 1f; desiredUpZ = 0f
        } else {
            desiredFwdX = surfaceScratch.tanX
            desiredFwdY = surfaceScratch.tanY
            desiredFwdZ = surfaceScratch.tanZ
            // Blend deck up softly with world up unless upside-down in loop (so loop tracks dramatically)
            val loopFactor = if (surfaceScratch.segmentType == StuntSegmentType.VERTICAL_LOOP) 0.80f else 0.25f
            val ux = surfaceScratch.upX * loopFactor
            val uy = surfaceScratch.upY * loopFactor + (1f - loopFactor)
            val uz = surfaceScratch.upZ * loopFactor
            val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-4f)
            desiredUpX = ux / uLen
            desiredUpY = uy / uLen
            desiredUpZ = uz / uLen
        }

        val followGain = cameraFollowStrength.coerceIn(0.4f, 1.5f)
        val kFwd = 1f - exp(-(6.8f * followGain) * dt)
        val kUp = 1f - exp(-5.2f * dt)
        camFwdX += (desiredFwdX - camFwdX) * kFwd
        camFwdY += (desiredFwdY - camFwdY) * kFwd
        camFwdZ += (desiredFwdZ - camFwdZ) * kFwd
        val fLen = sqrt(camFwdX * camFwdX + camFwdY * camFwdY + camFwdZ * camFwdZ).coerceAtLeast(1e-4f)
        camFwdX /= fLen; camFwdY /= fLen; camFwdZ /= fLen

        camUpX += (desiredUpX - camUpX) * kUp
        camUpY += (desiredUpY - camUpY) * kUp
        camUpZ += (desiredUpZ - camUpZ) * kUp
        val uLen = sqrt(camUpX * camUpX + camUpY * camUpY + camUpZ * camUpZ).coerceAtLeast(1e-4f)
        camUpX /= uLen; camUpY /= uLen; camUpZ /= uLen

        val spdNorm = (physics.speedKmh / 290f).coerceIn(0f, 1.2f)
        val airPull = if (physics.mode == StuntVehicleMode.AIRBORNE) 1.55f else 0f
        val backDist = 6.4f + spdNorm * 1.4f + airPull
        val liftDist = 2.45f + (if (physics.mode == StuntVehicleMode.AIRBORNE) 0.75f else 0f)

        val desiredCamX = physics.worldX - camFwdX * backDist + camUpX * liftDist
        val desiredCamY = physics.worldY - camFwdY * backDist + camUpY * liftDist
        val desiredCamZ = physics.worldZ - camFwdZ * backDist + camUpZ * liftDist

        val kPos = 1f - exp(-(11.5f * followGain) * dt)
        camPosX += (desiredCamX - camPosX) * kPos
        camPosY += (desiredCamY - camPosY) * kPos
        camPosZ += (desiredCamZ - camPosZ) * kPos

        if (physics.impactIntensity > 0.02f) {
            val s = physics.impactIntensity * 0.30f
            camPosX += kotlin.math.sin(runTimeSec * 61f) * s
            camPosY += kotlin.math.sin(runTimeSec * 79f) * s * 0.7f
        }

        val lookDist = if (physics.mode == StuntVehicleMode.AIRBORNE) 16f else 14f
        val desiredTargetX = physics.worldX + camFwdX * lookDist
        val desiredTargetY = physics.worldY + camFwdY * lookDist + (if (physics.mode == StuntVehicleMode.AIRBORNE) -1.2f else 0.75f)
        val desiredTargetZ = physics.worldZ + camFwdZ * lookDist

        camTargetX += (desiredTargetX - camTargetX) * kPos
        camTargetY += (desiredTargetY - camTargetY) * kPos
        camTargetZ += (desiredTargetZ - camTargetZ) * kPos

        val desiredFov = 58f + spdNorm * 11f + (if (isNitroActive || physics.boostPadTimer > 0f) 5.5f else 0f) + (if (physics.mode == StuntVehicleMode.AIRBORNE) 4f else 0f)
        camFovDeg += (desiredFov - camFovDeg) * (1f - exp(-5.0f * dt))
    }

    fun writeRenderSnapshot(out: StuntRenderSnapshot, steerInput: Float) {
        out.runTime = runTimeSec
        out.countdownSec = countdownSec
        out.isCountdown = isCountdown
        out.isFinished = isCourseFinished
        out.isAirborne = physics.mode == StuntVehicleMode.AIRBORNE
        out.isRecovering = physics.mode == StuntVehicleMode.RECOVERING
        out.cameraShake = physics.impactIntensity

        out.worldX = physics.worldX
        out.worldY = physics.worldY
        out.worldZ = physics.worldZ
        out.courseDist = physics.courseDist
        out.speedKmh = physics.speedKmh
        out.steerInput = steerInput

        out.basisRightX = physics.basisRightX; out.basisRightY = physics.basisRightY; out.basisRightZ = physics.basisRightZ
        out.basisUpX = physics.basisUpX; out.basisUpY = physics.basisUpY; out.basisUpZ = physics.basisUpZ
        out.basisFwdX = physics.basisFwdX; out.basisFwdY = physics.basisFwdY; out.basisFwdZ = physics.basisFwdZ

        out.rollDeg = physics.rollDeg
        out.pitchDeg = physics.pitchDeg
        out.driftAngle = physics.driftAngle
        out.suspensionOffset = physics.suspensionOffset
        out.wheelSpinRad = wheelSpinRad
        out.isBraking = lastBrakeInput
        out.isNitroActive = isNitroActive || physics.boostPadTimer > 0f
        out.isDrifting = physics.isDrifting

        out.camPosX = camPosX; out.camPosY = camPosY; out.camPosZ = camPosZ
        out.camTargetX = camTargetX; out.camTargetY = camTargetY; out.camTargetZ = camTargetZ
        out.camUpX = camUpX; out.camUpY = camUpY; out.camUpZ = camUpZ
        out.camFovDeg = camFovDeg
    }

    fun copySafeProgress(): Float = synchronized(stateLock) { progressFraction }
}
