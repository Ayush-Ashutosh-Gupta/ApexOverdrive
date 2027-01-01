package com.example.engine

import com.example.data.SteeringAssistMode
import com.example.engine.gl.ChaseCamera3D
import com.example.engine.gl.RenderWorldSnapshot
import com.example.engine.gl.SplineSample
import com.example.engine.gl.TrackSpline3D
import com.example.engine.gl.vehicle.VehicleBounds
import com.example.model.Track
import com.example.model.Vehicle
import com.example.model.VehicleCatalog
import com.example.model.VehicleType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class RivalRacer(
    val id: String,
    val name: String,
    val vehicle: Vehicle,
    var trackZ: Float,
    var lateralX: Float,
    val baseSpeedKmh: Float,
    var currentSpeedKmh: Float,
    var steerTarget: Float = 0f,
    var lateralVelocity: Float = 0f,
    val mass: Float = if (vehicle.type == VehicleType.CAR) 1.2f else 0.7f,
    var lap: Int = 1,
    val preferredLaneOffset: Float = 0f,
    var rollDeg: Float = 0f,
    var wheelSpinRad: Float = 0f,
    var isBraking: Boolean = false,
    var hasFinished: Boolean = false,
    var finishTimeSec: Float = Float.MAX_VALUE
)

/**
 * Legacy-compatible track pattern wrapper paired with TrackSpline3D for physical geometry.
 */
class ProceduralTrack(val track: Track) {
    val totalSegments: Int = track.segmentCount.coerceAtLeast(100)
    val segmentLength: Float = 200f
    val trackLength: Float = totalSegments * segmentLength

    private val patternCount = track.patterns.size
    private val patternLengths = IntArray(patternCount)
    private val patternCurves = FloatArray(patternCount)
    private val patternHills = FloatArray(patternCount)

    init {
        for (i in 0 until patternCount) {
            val p = track.patterns[i]
            patternLengths[i] = p.length.coerceAtLeast(1)
            patternCurves[i] = p.curve
            patternHills[i] = p.hill
        }
    }

    fun getCurveAtSegment(index: Int): Float {
        if (patternCount == 0) return 0f
        val norm = ((index % totalSegments) + totalSegments) % totalSegments
        var rem = norm
        for (i in 0 until patternCount) {
            val len = patternLengths[i]
            if (rem < len) return patternCurves[i]
            rem -= len
        }
        return 0f
    }

    fun getHillStepAtSegment(index: Int): Float {
        if (patternCount == 0) return 0f
        val norm = ((index % totalSegments) + totalSegments) % totalSegments
        var rem = norm
        for (i in 0 until patternCount) {
            val len = patternLengths[i]
            if (rem < len) return patternHills[i]
            rem -= len
        }
        return 0f
    }
}

class RacingGameWorld(
    val track: Track,
    val playerVehicle: Vehicle,
    initialBestLapMs: Long = 0L,
    initialGhostReplay: GhostReplay? = null,
    private val audioFeedback: ArcadeAudioFeedback? = null,
    private val onNewBestLapCallback: ((Long, GhostReplay?) -> Unit)? = null
) {
    val proceduralTrack = ProceduralTrack(track)
    val trackSpline = TrackSpline3D(track, sampleCount = 600)

    val segmentLength get() = proceduralTrack.segmentLength
    val totalSegments get() = proceduralTrack.totalSegments
    val trackLength get() = proceduralTrack.trackLength

    val physicsEngine = PhysicsEngine(playerVehicle, trackLength, trackSpline)

    var playerZ: Float
        get() = physicsEngine.playerZ
        set(value) { physicsEngine.setTrackProgressAndSyncPose(value, physicsEngine.playerX) }

    var playerX: Float
        get() = physicsEngine.playerX
        set(value) { physicsEngine.setTrackProgressAndSyncPose(physicsEngine.playerZ, value) }

    var lateralVelocity: Float
        get() = physicsEngine.lateralVelocity
        set(value) { physicsEngine.lateralVelocity = value }

    var speedKmh: Float
        get() = physicsEngine.speedKmh
        set(value) { physicsEngine.speedKmh = value }

    var maxSpeedKmh: Float = physicsEngine.performanceProfile.effectiveTopSpeedKmh
    var nitroAmount: Float = 100f
    var isNitroActive: Boolean = false
    var isBraking: Boolean = false
    val isDrifting: Boolean get() = physicsEngine.isDrifting
    val driftAngle: Float get() = physicsEngine.driftAngle
    val driftScore: Int get() = physicsEngine.driftScore
    val driftComboMultiplier: Float get() = physicsEngine.driftComboMultiplier
    val isDriftBoostActive: Boolean get() = physicsEngine.driftBoostActiveTimer > 0f
    val driftCharge: Float get() = physicsEngine.driftCharge
    val tractionLossRatio: Float get() = physicsEngine.tractionLossRatio
    val isDrafting: Boolean get() = physicsEngine.isDrafting
    val rollDeg: Float get() = physicsEngine.rollDeg
    val pitchDeg: Float get() = physicsEngine.pitchDeg
    val suspensionOffset: Float get() = physicsEngine.suspensionOffset
    val isOnKerb: Boolean get() = physicsEngine.isOnKerb
    val isOffTrack: Boolean get() = physicsEngine.isOffTrack
    val integrityPercent: Float get() = physicsEngine.integrityPercent
    val isWrecked: Boolean get() = physicsEngine.isWrecked
    val lastCollisionSeverity: CollisionSeverity get() = physicsEngine.lastCollisionSeverity
    val lastCollisionBannerTimer: Float get() = physicsEngine.lastCollisionBannerTimer

    var cameraFollowStrength: Float = 1.0f

    var gyroTestModeEnabled: Boolean
        get() = physicsEngine.gyroTestModeEnabled
        set(value) {
            physicsEngine.gyroTestModeEnabled = value
        }

    fun configureAssists(
        steeringAssist: SteeringAssistMode,
        stabilityAssist: Boolean,
        tractionControl: Boolean
    ) {
        physicsEngine.steeringAssistMode = steeringAssist
        physicsEngine.stabilityAssistEnabled = stabilityAssist
        physicsEngine.tractionControlEnabled = tractionControl
    }

    fun configureControlTuning(
        steeringSensitivity: Float,
        steeringResponseCurve: Float,
        cameraFollowStrength: Float,
        isAnalogSource: Boolean
    ) {
        physicsEngine.steeringSensitivity = steeringSensitivity.coerceIn(0.5f, 2.0f)
        physicsEngine.steeringResponseCurve = steeringResponseCurve.coerceIn(0f, 1f)
        physicsEngine.isAnalogSteerSource = isAnalogSource
        this.cameraFollowStrength = cameraFollowStrength.coerceIn(0.4f, 1.5f)
    }

    var wheelSpinRad: Float = 0f
        private set
    var lastSteerInput: Float = 0f
        private set

    var runTime: Float = 0f
    var cameraShake: Float = 0f
    val playerMass: Float get() = physicsEngine.scaledMass

    val chaseCamera = ChaseCamera3D()

    // Lap Timer System
    var countdownSec: Float = 3.6f
    val isCountdown: Boolean get() = countdownSec > 0f
    @Volatile var currentLap: Int = 1
    @Volatile var lapTimeMs: Long = 0L
    @Volatile var bestLapTimeMs: Long = initialBestLapMs
    @Volatile var newBestLapBannerTimer: Float = 0f
    val previousLapTimes: MutableList<Long> = mutableListOf()
    @Volatile var isRaceFinished: Boolean = false
    @Volatile var isPositionLocked: Boolean = false
    @Volatile var finishPosition: Int = 1
    @Volatile var raceScore: Int = 0
    private var activeRaceElapsedSec: Float = 0f
    private var playerFinishTimeSec: Float = Float.MAX_VALUE

    // Thread-safe radar positions snapshot for UI Draw phase (written by sim thread, read by UI thread)
    private val radarLock = Any()
    @Volatile private var safePlayerRadarU: Float = 0f
    private val safeRivalRadarU = FloatArray(8)
    private var safeRivalRadarCount: Int = 0

    // Ghost Racer Replay & Recording
    var ghostPlayback: GhostPlayback? = initialGhostReplay?.let { GhostPlayback(it) }
        private set
    val ghostRecorder = GhostRecorder(track.id, playerVehicle.id)

    val ghostDeltaMeters: Float
        get() = ghostPlayback?.calculateDeltaMeters(playerZ, trackLength) ?: 0f

    val hasGhost: Boolean
        get() = ghostPlayback != null

    val lapDeltaMs: Long
        get() {
            if (bestLapTimeMs <= 0L) return 0L
            val progress = (playerZ / trackLength).coerceIn(0f, 1f)
            val projectedBestSplit = (bestLapTimeMs * progress).toLong()
            return lapTimeMs - projectedBestSplit
        }

    val rivals: MutableList<RivalRacer> = mutableListOf()
    private val collisionScratch = MutableVehicleCollisionResult()
    private val splineScratch = SplineSample()
    private val lookAheadScratch = SplineSample()
    private val camStepScratch = RenderWorldSnapshot()
    private var wasNitroActiveLastFrame = false

    init {
        val rivalVehicles = (VehicleCatalog.cars + VehicleCatalog.bikes)
            .filter { it.id != playerVehicle.id }
            .shuffled()

        val rivalNames = listOf(
            "Vettel", "Hamilton", "Verstappen", "Leclerc", "Norris", "Sainz", "Alonso"
        )

        val rivalCount = min(7, rivalVehicles.size)
        for (i in 0 until rivalCount) {
            val v = rivalVehicles[i]
            val startZ = 950f + i * 1150f
            val startX = if (i % 2 == 0) -0.44f else 0.44f
            val speed = v.topSpeedKmh * (0.85f + (i * 0.014f))
            rivals.add(
                RivalRacer(
                    id = "rival_$i",
                    name = rivalNames.getOrElse(i) { "Racer ${i + 1}" },
                    vehicle = v,
                    trackZ = startZ,
                    lateralX = startX,
                    baseSpeedKmh = speed,
                    currentSpeedKmh = speed,
                    lap = 1,
                    preferredLaneOffset = ((i % 5) - 2) * 0.14f
                )
            )
        }

        ghostRecorder.onLapStart()
        chaseCamera.reset(trackSpline, trackLength, playerZ, playerX)
        publishRadarSnapshot()
    }

    private var countdownTonePlayed = -1

    fun update(
        dt: Float,
        steerInput: Float,
        throttleInput: Boolean,
        brakeInput: Boolean,
        nitroInput: Boolean
    ) {
        val delta = dt.coerceIn(0.004f, 0.045f)
        runTime += delta
        lastSteerInput = steerInput.coerceIn(-1f, 1f)

        if (newBestLapBannerTimer > 0f) {
            newBestLapBannerTimer = max(0f, newBestLapBannerTimer - delta)
        }
        if (cameraShake > 0f) {
            cameraShake = max(0f, cameraShake - delta * 4f)
        }

        // Countdown State
        if (countdownSec > 0f) {
            countdownSec -= delta
            val wholeSec = countdownSec.toInt()
            if (wholeSec != countdownTonePlayed && wholeSec in 0..3) {
                countdownTonePlayed = wholeSec
                audioFeedback?.playCountdownBeep(highPitch = (wholeSec == 0))
            }
            stepChaseCamera(delta, lastSteerInput)
            publishRadarSnapshot()
            return
        }

        if (isRaceFinished) {
            speedKmh = max(0f, speedKmh - 130f * delta)
            playerZ = (playerZ + (speedKmh / 3.6f) * delta * 50f) % trackLength
            wheelSpinRad = (wheelSpinRad + (speedKmh / 3.6f) * delta * 2.8f) % RenderWorldSnapshot.WHEEL_WRAP_RAD
            updateRivalsWithPhysics(delta)
            stepChaseCamera(delta, lastSteerInput)
            publishRadarSnapshot()
            return
        }

        // Live Lap Stopwatch & Race Clock
        activeRaceElapsedSec += delta
        lapTimeMs += (delta * 1000f).toLong()

        // Update Ghost Racer Playback
        ghostPlayback?.update(lapTimeMs)

        // Record player frame for Ghost Replay
        ghostRecorder.recordFrame(
            timeMs = lapTimeMs,
            trackZ = playerZ,
            lateralX = playerX,
            steer = steerInput,
            speedKmh = speedKmh,
            isBraking = brakeInput,
            isNitro = isNitroActive
        )

        // Nitro Logic: BRAKE overrides BOOST when both are pressed simultaneously; Boost works from 0 km/h
        val effectiveNitroCommand = nitroInput && !brakeInput
        isNitroActive = effectiveNitroCommand && nitroAmount > 1.5f && !physicsEngine.isWrecked
        if (isNitroActive && !wasNitroActiveLastFrame) {
            audioFeedback?.playNitroBoostSound()
        }
        wasNitroActiveLastFrame = isNitroActive

        if (isNitroActive) {
            nitroAmount = max(0f, nitroAmount - physicsEngine.performanceProfile.nitroDrainPerSec * delta)
            if (nitroAmount <= 1f) {
                isNitroActive = false
            }
        } else {
            val driftBonus = if (isDrifting) 12f else 0f
            val draftBonus = if (isDrafting) 15f else 0f
            val rechargeRate = physicsEngine.performanceProfile.nitroRechargePerSec + driftBonus + draftBonus
            nitroAmount = min(100f, nitroAmount + rechargeRate * delta)
        }

        isBraking = brakeInput

        // Sample true 3D spline road properties at player position
        val uPlayer = playerZ / trackLength
        trackSpline.sampleAtNormalized(uPlayer, splineScratch)

        val prevPlayerZ = playerZ
        val prevCollisionCount = physicsEngine.collisionEventCounter
        physicsEngine.updateVehiclePhysics(
            dt = delta,
            steerInput = steerInput,
            throttleInput = throttleInput,
            brakeInput = brakeInput,
            isNitroActive = isNitroActive,
            currentCurve = splineScratch.curvature,
            maxBaseSpeedKmh = maxSpeedKmh,
            currentSlope = splineScratch.slope,
            currentBankRad = splineScratch.bankRad,
            surfaceType = track.surfaceType
        )
        lastSteerInput = physicsEngine.filteredSteerInput

        if (physicsEngine.justRespawnedFromWreck) {
            lapTimeMs += 1500L
            physicsEngine.clearPendingRespawnFlag()
        }

        wheelSpinRad = (wheelSpinRad + (speedKmh / 3.6f) * delta * 2.85f) % RenderWorldSnapshot.WHEEL_WRAP_RAD

        if (physicsEngine.collisionEventCounter != prevCollisionCount) {
            when (physicsEngine.lastCollisionSeverity) {
                CollisionSeverity.SEVERE -> {
                    audioFeedback?.playCrashSound()
                    audioFeedback?.vibrate(190L, 255)
                    cameraShake = max(cameraShake, 0.72f)
                }
                CollisionSeverity.HEAVY -> {
                    audioFeedback?.playCrashSound()
                    audioFeedback?.vibrate(115L, 220)
                    cameraShake = max(cameraShake, 0.44f)
                }
                CollisionSeverity.LIGHT -> {
                    audioFeedback?.playCrashSound()
                    audioFeedback?.vibrate(45L, 140)
                    cameraShake = max(cameraShake, 0.18f)
                }
                CollisionSeverity.NONE -> Unit
            }
        } else if (physicsEngine.lastBarrierImpact > 0f) {
            audioFeedback?.playCrashSound()
            cameraShake = max(cameraShake, physicsEngine.lastBarrierImpact * 0.30f)
        }

        // Capture pre-wrap progress BEFORE modulating playerZ on finish crossing
        val preWrapPlayerZ = playerZ
        val crossedFinishLine = preWrapPlayerZ >= trackLength
        val crossedFinalFinish = crossedFinishLine && currentLap >= track.laps
        if (crossedFinalFinish) {
            val denom = (preWrapPlayerZ - prevPlayerZ).coerceAtLeast(1e-3f)
            val frac = ((trackLength - prevPlayerZ) / denom).coerceIn(0f, 1f)
            playerFinishTimeSec = (activeRaceElapsedSec - delta) + delta * frac
        }

        if (crossedFinishLine) {
            physicsEngine.playerZ = preWrapPlayerZ % trackLength
            synchronized(previousLapTimes) {
                previousLapTimes.add(lapTimeMs)
            }
            audioFeedback?.playLapCompleteSound()

            val lapReplay = ghostRecorder.finishLap(lapTimeMs)
            ghostRecorder.onLapStart()

            if (bestLapTimeMs <= 0L || lapTimeMs < bestLapTimeMs) {
                bestLapTimeMs = lapTimeMs
                newBestLapBannerTimer = 3.2f
                if (lapReplay != null) {
                    ghostPlayback = GhostPlayback(lapReplay)
                }
                onNewBestLapCallback?.invoke(bestLapTimeMs, lapReplay)
            }

            lapTimeMs = 0L
            currentLap++
        }

        // Advance rivals BEFORE final classification so same-tick photo finishes are resolved accurately
        updateRivalsWithPhysics(delta)

        if (crossedFinalFinish) {
            var aheadAtFinish = 0
            for (i in 0 until rivals.size) {
                val rival = rivals[i]
                if (rival.hasFinished && rival.finishTimeSec < playerFinishTimeSec - 1e-4f) {
                    aheadAtFinish++
                }
            }
            finishPosition = (aheadAtFinish + 1).coerceIn(1, rivals.size + 1)
            isPositionLocked = true
            currentLap = track.laps
            isRaceFinished = true
            calculateRaceScore()
            audioFeedback?.playFinishCheer()
        } else {
            calculatePlayerPosition()
        }

        stepChaseCamera(delta, lastSteerInput)
        publishRadarSnapshot()
    }

    private fun updateRivalsWithPhysics(delta: Float) {
        var anyDrafting = false
        val totalRivals = rivals.size

        for (i in 0 until totalRivals) {
            val rival = rivals[i]
            val uRival = rival.trackZ / trackLength
            val uLookAhead = ((rival.trackZ + 2600f) / trackLength)
            trackSpline.sampleAtNormalized(uRival, splineScratch)
            trackSpline.sampleAtNormalized(uLookAhead, lookAheadScratch)

            // Look-ahead corner braking & straightaway acceleration
            val cornerSeverity = max(abs(splineScratch.curvature), abs(lookAheadScratch.curvature))
            val cornerLimitKmh = if (cornerSeverity > 1.35f) {
                rival.baseSpeedKmh * (1f - ((cornerSeverity - 1.35f) * 0.14f)).coerceIn(0.68f, 1.0f)
            } else {
                rival.baseSpeedKmh
            }
            val surfaceSpeedCap = cornerLimitKmh * track.surfaceType.gripMultiplier.coerceIn(0.84f, 1.04f)

            if (rival.currentSpeedKmh > surfaceSpeedCap + 8f) {
                rival.currentSpeedKmh = max(surfaceSpeedCap, rival.currentSpeedKmh - 55f * delta)
                rival.isBraking = true
            } else {
                rival.isBraking = false
                if (rival.currentSpeedKmh < surfaceSpeedCap) {
                    rival.currentSpeedKmh = min(surfaceSpeedCap, rival.currentSpeedKmh + 28f * delta)
                }
            }

            // Racing line apex targeting (+right matches +curvature left turn apex) + pack separation
            val apexBias = (lookAheadScratch.curvature * 0.22f).coerceIn(-0.46f, 0.46f)
            var avoidOffset = 0f
            for (j in 0 until totalRivals) {
                if (i == j) continue
                val other = rivals[j]
                var dz = (other.trackZ - rival.trackZ) % trackLength
                if (dz > trackLength * 0.5f) dz -= trackLength
                if (dz < -trackLength * 0.5f) dz += trackLength
                if (dz in -90f..450f && abs(other.lateralX - rival.lateralX) < 0.36f) {
                    avoidOffset += if (rival.lateralX >= other.lateralX) 0.30f else -0.30f
                }
            }

            val desiredX = (rival.preferredLaneOffset * 0.55f + apexBias + avoidOffset).coerceIn(-0.68f, 0.68f)
            rival.steerTarget += (desiredX - rival.steerTarget) * 4.5f * delta
            val latForce = (rival.steerTarget - rival.lateralX) * 4.2f
            rival.lateralVelocity += (latForce - rival.lateralVelocity * 3.4f) * delta
            rival.lateralX = (rival.lateralX + rival.lateralVelocity * delta).coerceIn(-0.78f, 0.78f)

            val targetRoll = if (rival.vehicle.type == VehicleType.BIKE) {
                ((-splineScratch.curvature * 12f) - rival.lateralVelocity * 16f).coerceIn(-36f, 36f)
            } else {
                ((splineScratch.curvature * 2.2f) + rival.lateralVelocity * 3.5f).coerceIn(-7f, 7f)
            }
            rival.rollDeg += (targetRoll - rival.rollDeg) * (8f * delta).coerceAtMost(1f)

            val rSpeed = (rival.currentSpeedKmh / 3.6f) * 60f
            rival.wheelSpinRad = (rival.wheelSpinRad + (rival.currentSpeedKmh / 3.6f) * delta * 2.8f) % 628.3185f

            val prevRivalZ = rival.trackZ
            val newZ = prevRivalZ + rSpeed * delta
            if (newZ >= trackLength) {
                if (!rival.hasFinished && rival.lap >= track.laps) {
                    val denom = (newZ - prevRivalZ).coerceAtLeast(1e-3f)
                    val frac = ((trackLength - prevRivalZ) / denom).coerceIn(0f, 1f)
                    rival.hasFinished = true
                    rival.finishTimeSec = (activeRaceElapsedSec - delta) + delta * frac
                }
                rival.lap++
                rival.trackZ = newZ % trackLength
            } else {
                rival.trackZ = newZ
            }

            if (physicsEngine.checkDrafting(rival.lateralX, rival.trackZ)) {
                anyDrafting = true
            }

            physicsEngine.resolveVehicleCollisionInto(
                rivalX = rival.lateralX,
                rivalZ = rival.trackZ,
                rivalSpeedKmh = rival.currentSpeedKmh,
                rivalMass = rival.mass,
                outResult = collisionScratch,
                rivalBounds = VehicleBounds.forVehicle(rival.vehicle)
            ) { impactMagnitude ->
                audioFeedback?.playCrashSound()
                cameraShake = max(cameraShake, impactMagnitude * 0.45f)
            }

            if (collisionScratch.hasCollided) {
                speedKmh = collisionScratch.newPlayerSpeedKmh
                rival.currentSpeedKmh = collisionScratch.newRivalSpeedKmh
                rival.lateralX = collisionScratch.newRivalX
                rival.lateralVelocity += collisionScratch.rivalLateralBounce
            }
        }

        physicsEngine.isDrafting = anyDrafting
    }

    private fun calculatePlayerPosition() {
        if (isPositionLocked || isRaceFinished) return
        val totalDistance = (currentLap - 1) * trackLength + playerZ
        var aheadCount = 0
        for (i in 0 until rivals.size) {
            val rival = rivals[i]
            if (rival.hasFinished) {
                aheadCount++
            } else {
                val rivalDist = (rival.lap - 1) * trackLength + rival.trackZ
                if (rivalDist > totalDistance) {
                    aheadCount++
                }
            }
        }
        finishPosition = (aheadCount + 1).coerceIn(1, rivals.size + 1)
    }

    private fun calculateRaceScore() {
        val posMultiplier = when (finishPosition) {
            1 -> 5000
            2 -> 3500
            3 -> 2500
            else -> 1000
        }
        val bestLap = synchronized(previousLapTimes) { previousLapTimes.minOrNull() } ?: 60000L
        val timeScore = max(0, (120000 - bestLap.toInt()) / 10)
        val driftBonus = (driftScore * 0.1f).toInt().coerceAtMost(2500)
        raceScore = posMultiplier + timeScore + driftBonus
    }

    fun getBestCompletedLapMs(): Long {
        return synchronized(previousLapTimes) { previousLapTimes.minOrNull() ?: 0L }
    }

    private fun publishRadarSnapshot() {
        val len = trackLength.coerceAtLeast(1f)
        safePlayerRadarU = ((playerZ / len) % 1f + 1f) % 1f
        synchronized(radarLock) {
            val count = min(rivals.size, safeRivalRadarU.size)
            safeRivalRadarCount = count
            for (i in 0 until count) {
                safeRivalRadarU[i] = ((rivals[i].trackZ / len) % 1f + 1f) % 1f
            }
        }
    }

    /** Thread-safe radar coordinate copy for HUD Canvas Draw phase (zero heap allocations). */
    fun copySafeRadarProgress(outRivalUs: FloatArray): Pair<Float, Int> {
        val pU = safePlayerRadarU
        val count: Int
        synchronized(radarLock) {
            count = min(safeRivalRadarCount, outRivalUs.size)
            for (i in 0 until count) {
                outRivalUs[i] = safeRivalRadarU[i]
            }
        }
        return pU to count
    }

    private fun stepChaseCamera(delta: Float, steerInput: Float) {
        writeCoreRenderSnapshot(camStepScratch, steerInput)
        chaseCamera.update(delta, trackSpline, camStepScratch, cameraFollowStrength)
    }

    fun getCurveAtDistance(z: Float): Float {
        trackSpline.sampleAtNormalized(z / trackLength, splineScratch)
        return splineScratch.curvature
    }

    fun getSlopeAtDistance(z: Float): Float {
        trackSpline.sampleAtNormalized(z / trackLength, splineScratch)
        return splineScratch.slope
    }

    private fun writeCoreRenderSnapshot(out: RenderWorldSnapshot, steerInput: Float) {
        out.trackLength = trackLength
        out.runTime = runTime
        out.countdownSec = countdownSec
        out.isCountdown = isCountdown
        out.isRaceFinished = isRaceFinished
        out.cameraShake = cameraShake

        out.playerZ = playerZ
        out.playerX = playerX
        out.hasWorldPose = true
        out.worldX = physicsEngine.worldX
        out.worldY = physicsEngine.worldY
        out.worldZ = physicsEngine.worldZ
        out.headingRad = physicsEngine.headingRad
        out.speedKmh = speedKmh
        out.steerInput = steerInput
        out.rollDeg = rollDeg
        out.pitchDeg = pitchDeg
        out.driftAngle = driftAngle
        out.suspensionOffset = suspensionOffset
        out.wheelSpinRad = wheelSpinRad
        out.isBraking = isBraking
        out.isNitroActive = isNitroActive
        out.isDrifting = isDrifting
        out.isDriftBoostActive = isDriftBoostActive
        out.isOnKerb = isOnKerb
        out.isOffTrack = isOffTrack
        out.integrityPercent = integrityPercent
        out.isWrecked = isWrecked
        out.collisionEventId = physicsEngine.collisionEventCounter
        out.collisionSeverityOrdinal = physicsEngine.lastCollisionSeverity.ordinal
        out.impactX = physicsEngine.lastImpactX
        out.impactY = physicsEngine.lastImpactY
        out.impactZ = physicsEngine.lastImpactZ
    }

    fun writeRenderSnapshot(out: RenderWorldSnapshot, steerInput: Float) {
        writeCoreRenderSnapshot(out, steerInput)

        out.hasCameraState = true
        out.camPosX = chaseCamera.posX
        out.camPosY = chaseCamera.posY
        out.camPosZ = chaseCamera.posZ
        out.camTargetX = chaseCamera.targetX
        out.camTargetY = chaseCamera.targetY
        out.camTargetZ = chaseCamera.targetZ
        out.camUpX = chaseCamera.upX
        out.camUpY = chaseCamera.upY
        out.camUpZ = chaseCamera.upZ
        out.camFovDeg = chaseCamera.fovDeg

        val count = min(rivals.size, out.rivals.size)
        out.rivalCount = count
        for (i in 0 until count) {
            val r = rivals[i]
            val dst = out.rivals[i]
            dst.active = true
            dst.vehicle = r.vehicle
            dst.trackZ = r.trackZ
            dst.lateralX = r.lateralX
            dst.speedKmh = r.currentSpeedKmh
            dst.rollDeg = r.rollDeg
            dst.wheelSpinRad = r.wheelSpinRad
            dst.isBraking = r.isBraking
        }

        val gp = ghostPlayback
        if (gp != null && currentLap > 1) {
            out.hasGhost = true
            out.ghostZ = gp.currentZ
            out.ghostX = gp.currentX
            out.ghostSteer = gp.currentSteer
            out.ghostSpeedKmh = gp.currentSpeedKmh
            out.ghostVehicle = gp.vehicle
        } else {
            out.hasGhost = false
            out.ghostVehicle = null
        }
    }
}
