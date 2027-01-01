package com.example.engine

import com.example.data.SteeringAssistMode
import com.example.engine.gl.SplineSample
import com.example.engine.gl.TrackSpline3D
import com.example.engine.gl.vehicle.VehicleBounds
import com.example.engine.gl.vehicle.VehicleCollisionBox
import com.example.model.SurfaceType
import com.example.model.Vehicle
import com.example.model.VehiclePerformanceModel
import com.example.model.VehiclePerformanceProfile
import com.example.model.VehicleType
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

enum class CollisionSeverity(val label: String) {
    NONE("NONE"),
    LIGHT("LIGHT IMPACT"),
    HEAVY("HEAVY IMPACT"),
    SEVERE("SEVERE CRASH")
}

/**
 * High-fidelity manual 3D racing PhysicsEngine.
 * Uses true world-plane heading, velocity vector slip, counter-steering recovery,
 * off-track runoff grip/drag, optional assists (OFF by default), 3-tier collision severity,
 * and race-scoped vehicle integrity/damage.
 */
class PhysicsEngine(
    val playerVehicle: Vehicle,
    trackLengthRaw: Float,
    val trackSpline: TrackSpline3D? = null
) {
    val trackLength: Float = trackLengthRaw.coerceAtLeast(1000f)
    val performanceProfile: VehiclePerformanceProfile = VehiclePerformanceModel.forVehicle(playerVehicle)

    // Physical vehicle constants from shared VehiclePerformanceModel
    val mass: Float = performanceProfile.massKg
    val scaledMass: Float = performanceProfile.collisionScaledMass
    val baseDragCoeff: Float = performanceProfile.dragCoeff
    val downforceCoeff: Float = performanceProfile.downforceCoeff
    private val driftGripRetention: Float = performanceProfile.driftGripRetention

    // World 3D Pose & Kinematics
    var worldX: Float = 0f
    var worldY: Float = 0f
    var worldZ: Float = 0f
    var headingRad: Float = 0f
    var yawRateRad: Float = 0f
    // Track-relative lateral offset (m) and velocity (m/s) along sample.right (+ = screen left, - = screen right)
    var lateralMeters: Float = 0f
    var lateralVelMs: Float = 0f
    var lateralSlipMs: Float = 0f

    // Track progress telemetry (used for lap counting, radar, rivals, ghost)
    var speedKmh: Float = 0f
    var playerX: Float = 0f
    var playerZ: Float = 0f
    var lateralVelocity: Float = 0f

    // Surface / Off-track telemetry
    var isOnKerb: Boolean = false
        private set
    var isOnShoulder: Boolean = false
        private set
    var isOffTrack: Boolean = false
        private set
    var offTrackSeverity: Float = 0f
        private set

    // Angular orientation & suspension dynamics
    var rollDeg: Float = 0f
    var pitchDeg: Float = 0f
    var suspensionOffset: Float = 0f
    private var suspensionVelocity: Float = 0f
    private var filteredSlope: Float = 0f
    private var previousFilteredSlope: Float = 0f
    private var slopeInitialized: Boolean = false

    // Drift Mechanics & Slip Dynamics
    var driftAngle: Float = 0f
    var isDrifting: Boolean = false
    var driftDirection: Float = 0f
    var driftCharge: Float = 0f
    var driftBoostActiveTimer: Float = 0f
    var driftScore: Int = 0
    var driftComboMultiplier: Float = 1.0f
    var tractionLossRatio: Float = 0f
    var isDrafting: Boolean = false

    // Optional Driver Assists & Control Tuning
    var steeringAssistMode: SteeringAssistMode = SteeringAssistMode.OFF
    var stabilityAssistEnabled: Boolean = false
    var tractionControlEnabled: Boolean = false
    var gyroTestModeEnabled: Boolean = false
    var steeringSensitivity: Float = 1.0f
    var steeringResponseCurve: Float = 0.35f
    var isAnalogSteerSource: Boolean = false
    var isTiltSteerSource: Boolean = false
    var filteredSteerInput: Float = 0f
        private set
    var lastCommandedSteerInput: Float = 0f
        private set
    var lastAssistNudgeMs: Float = 0f
        private set
    var lastCentrifugalScale: Float = 1.0f
        private set
    var lastStabilityBonus: Float = 1.0f
        private set
    var lastTractionCap: Float = 1.0f
        private set

    val effectiveSteeringAssistMode: SteeringAssistMode
        get() = if (gyroTestModeEnabled) SteeringAssistMode.OFF else steeringAssistMode

    val effectiveStabilityAssistEnabled: Boolean
        get() = if (gyroTestModeEnabled) false else stabilityAssistEnabled

    val effectiveTractionControlEnabled: Boolean
        get() = if (gyroTestModeEnabled) false else tractionControlEnabled

    // Race-scoped Vehicle Damage / Integrity & Collisions
    var integrityPercent: Float = 100f
        private set
    var isWrecked: Boolean = false
        private set
    var wreckRespawnTimerSec: Float = 0f
        private set
    var wreckCount: Int = 0
        private set
    var justRespawnedFromWreck: Boolean = false
        private set
    var lastCollisionSeverity: CollisionSeverity = CollisionSeverity.NONE
        private set
    var lastCollisionBannerTimer: Float = 0f
        private set
    var lastImpactX: Float = 0f
        private set
    var lastImpactY: Float = 0f
        private set
    var lastImpactZ: Float = 0f
        private set
    var collisionEventCounter: Int = 0
        private set
    private var wallCollisionCooldown: Float = 0f
    private var rivalCollisionCooldown: Float = 0f

    val trackBoundaryLimit: Float = 0.82f

    /** Collision box derived from the visible GLB mesh extents (overridable by loader). */
    var collisionBounds: VehicleCollisionBox = VehicleBounds.forVehicle(playerVehicle)

    var lastBarrierImpact: Float = 0f
    var lastVehicleImpact: Float = 0f

    private val sampleScratch = SplineSample()

    init {
        if (trackSpline != null) {
            trackSpline.sampleAtNormalized(0f, sampleScratch)
            worldX = sampleScratch.posX
            worldY = sampleScratch.posY
            worldZ = sampleScratch.posZ
            headingRad = trackSpline.startHeadingRad()
        }
    }

    fun resetDamageAndPose() {
        integrityPercent = 100f
        isWrecked = false
        wreckRespawnTimerSec = 0f
        wreckCount = 0
        justRespawnedFromWreck = false
        lastCollisionSeverity = CollisionSeverity.NONE
        lastCollisionBannerTimer = 0f
        wallCollisionCooldown = 0f
        rivalCollisionCooldown = 0f
        yawRateRad = 0f
        lateralSlipMs = 0f
        lateralVelMs = 0f
        lateralVelocity = 0f
        filteredSteerInput = 0f
        lastCommandedSteerInput = 0f
        lastAssistNudgeMs = 0f
        setTrackProgressAndSyncPose(0f, 0f)
    }

    fun setTrackProgressAndSyncPose(newPlayerZ: Float, newPlayerX: Float) {
        val wrappedZ = ((newPlayerZ % trackLength) + trackLength) % trackLength
        playerZ = wrappedZ
        playerX = newPlayerX

        val spline = trackSpline ?: return
        val u = wrappedZ / trackLength
        spline.sampleAtNormalized(u, sampleScratch)
        lateralMeters = newPlayerX * sampleScratch.halfWidth
        worldX = sampleScratch.posX + sampleScratch.rightX * lateralMeters
        worldY = sampleScratch.posY + sampleScratch.rightY * lateralMeters
        worldZ = sampleScratch.posZ + sampleScratch.rightZ * lateralMeters
        headingRad = atan2(sampleScratch.tanX, sampleScratch.tanZ)
        yawRateRad = 0f
        lateralSlipMs = 0f
        lateralVelMs = 0f
        lateralVelocity = 0f
        filteredSteerInput = 0f
        lastCommandedSteerInput = 0f
        lastAssistNudgeMs = 0f
    }

    fun clearPendingRespawnFlag() {
        justRespawnedFromWreck = false
    }

    fun updateVehiclePhysics(
        dt: Float,
        steerInput: Float,
        throttleInput: Boolean,
        brakeInput: Boolean,
        isNitroActive: Boolean,
        currentCurve: Float,
        maxBaseSpeedKmh: Float = performanceProfile.effectiveTopSpeedKmh,
        currentSlope: Float = 0f,
        currentBankRad: Float = 0f,
        surfaceType: SurfaceType = SurfaceType.DRY_ASPHALT
    ) {
        val safeDt = dt.coerceIn(0.004f, 0.05f)
        val rawSteer = steerInput.coerceIn(-1f, 1f)
        lastCommandedSteerInput = rawSteer
        val shapedSteer = if (isTiltSteerSource) {
            rawSteer
        } else {
            ControlShaping.shapeAxis(
                raw = rawSteer,
                sensitivity = steeringSensitivity * ControlShaping.speedSensitivityScale(speedKmh),
                responseCurve = steeringResponseCurve,
                deadzone = 0.01f
            )
        }
        filteredSteerInput = ControlShaping.stepSteeringRack(
            current = filteredSteerInput,
            targetInput = shapedSteer,
            dt = safeDt,
            speedKmh = speedKmh,
            turnInSpeedFactor = performanceProfile.corneringAgility,
            isAnalogDirect = isAnalogSteerSource
        )
        val safeSteer = filteredSteerInput
        val safeMaxBase = maxBaseSpeedKmh.coerceAtLeast(60f)

        justRespawnedFromWreck = false
        lastBarrierImpact = 0f
        lastVehicleImpact = 0f
        if (wallCollisionCooldown > 0f) wallCollisionCooldown = max(0f, wallCollisionCooldown - safeDt)
        if (rivalCollisionCooldown > 0f) rivalCollisionCooldown = max(0f, rivalCollisionCooldown - safeDt)
        if (lastCollisionBannerTimer > 0f) lastCollisionBannerTimer = max(0f, lastCollisionBannerTimer - safeDt)

        // Wrecked / Respawn recovery sequence
        if (isWrecked) {
            speedKmh = max(0f, speedKmh - 190f * safeDt)
            lateralVelMs *= exp(-6f * safeDt)
            rollDeg += ((if (playerVehicle.type == VehicleType.BIKE) 55f else 8f) - rollDeg) * (1f - exp(-7f * safeDt))
            pitchDeg += (6f - pitchDeg) * (1f - exp(-7f * safeDt))

            wreckRespawnTimerSec -= safeDt
            if (wreckRespawnTimerSec <= 0f) {
                isWrecked = false
                justRespawnedFromWreck = true
                integrityPercent = 62f
                speedKmh = max(68f, safeMaxBase * 0.30f)
                driftAngle = 0f
                isDrifting = false
                driftCharge = 0f
                tractionLossRatio = 0f
                rollDeg = 0f
                pitchDeg = 0f
                setTrackProgressAndSyncPose(playerZ, 0f)
            }
            return
        }

        // Compute Damage Degradation Multipliers (100% -> 1.0, down to ~0.72 at low integrity)
        val healthRatio = (integrityPercent / 100f).coerceIn(0.10f, 1.0f)
        val damageAccelMult = 0.68f + 0.32f * healthRatio
        val damageTopSpeedMult = 0.74f + 0.26f * healthRatio
        val damageHandlingMult = 0.72f + 0.28f * healthRatio
        val damageStabilityMult = 0.70f + 0.30f * healthRatio

        val damagedMaxBase = safeMaxBase * damageTopSpeedMult
        val effectiveMaxSpeed = when {
            isNitroActive -> damagedMaxBase + performanceProfile.nitroExtraSpeedKmh * (0.75f + 0.25f * healthRatio)
            isDrafting -> damagedMaxBase + 22f
            else -> damagedMaxBase
        }

        // Off-track grip & drag computation
        val spline = trackSpline
        val activeOffTrackDrag = if (spline != null) {
            offTrackSeverity * 74f
        } else {
            if (abs(playerX) > 0.72f) 18f else 0f
        }

        val effectiveSurfaceGrip = if (spline != null) {
            when {
                isOnShoulder -> 0.68f
                isOnKerb -> surfaceType.gripMultiplier * 0.90f
                else -> surfaceType.gripMultiplier
            }
        } else {
            surfaceType.gripMultiplier * (if (isOnKerb) 0.92f else 1.0f)
        }

        // 1. Longitudinal Forces, Slope Gravity & Momentum
        val speedMs = speedKmh / 3.6f
        val aeroDrag = 0.5f * 1.225f * (speedMs * speedMs) * baseDragCoeff *
            (if (isDrafting) 0.58f else 1.0f) * VehiclePerformanceModel.AERO_DRAG_SCALE
        val rollingResistance = 15f * surfaceType.rollingDragMultiplier + activeOffTrackDrag
        val gradeForce = -currentSlope * 28f

        val nitroPowerMult = if (isNitroActive) performanceProfile.nitroAccelMultiplier else 1.0f
        val accelPower = performanceProfile.peakAccelPower * nitroPowerMult * damageAccelMult
        val brakePower = performanceProfile.brakingDecelKmhPerSec * effectiveSurfaceGrip.coerceIn(0.68f, 1.05f)

        val tractionCap = if (effectiveTractionControlEnabled && isOffTrack) 0.82f else 1.0f
        lastTractionCap = tractionCap

        if ((throttleInput || isNitroActive) && !brakeInput) {
            if (speedKmh < effectiveMaxSpeed) {
                val speedRatio = (speedKmh / effectiveMaxSpeed).coerceIn(0f, 1f)
                val torqueCurve = 1.20f - (speedRatio * 0.46f)
                val netAccel = (accelPower * torqueCurve * tractionCap) + gradeForce - aeroDrag - (activeOffTrackDrag * 0.75f)
                speedKmh = min(effectiveMaxSpeed, max(0f, speedKmh + netAccel * safeDt))
                val targetPitch = if (isNitroActive) -3.1f else -1.9f
                pitchDeg += (targetPitch - pitchDeg) * (1f - exp(-5.5f * safeDt))
            } else {
                speedKmh = max(0f, speedKmh - (aeroDrag + rollingResistance - gradeForce) * safeDt)
                pitchDeg += (0f - pitchDeg) * (1f - exp(-5f * safeDt))
            }
        } else if (brakeInput) {
            speedKmh = max(0f, speedKmh - (brakePower + aeroDrag - gradeForce * 0.4f) * safeDt)
            val targetDive = if (speedKmh > 10f) 4.0f else 0f
            pitchDeg += (targetDive - pitchDeg) * (1f - exp(-8.0f * safeDt))
        } else {
            speedKmh = max(0f, speedKmh - (rollingResistance + aeroDrag * 0.78f - gradeForce) * safeDt)
            pitchDeg += (0f - pitchDeg) * (1f - exp(-6f * safeDt))
        }

        // 2. Critically-Damped Suspension Spring-Damper (filtered slope + off-road chatter)
        if (spline == null) {
            isOnKerb = abs(playerX) > 0.71f
        }
        if (!slopeInitialized) {
            filteredSlope = currentSlope
            previousFilteredSlope = currentSlope
            slopeInitialized = true
        } else {
            val slopeAlpha = 1f - exp(-10f * safeDt)
            filteredSlope += (currentSlope - filteredSlope) * slopeAlpha
        }
        val slopeChange = ((filteredSlope - previousFilteredSlope) / safeDt).coerceIn(-1.5f, 1.5f)
        previousFilteredSlope = filteredSlope

        val kerbImpulse = if ((isOnKerb || isOnShoulder) && speedKmh > 30f) {
            val amp = if (isOnShoulder) 0.75f else 0.42f
            sin(playerZ * 0.16f) * (speedKmh / 260f) * amp
        } else {
            0f
        }
        val targetSusp = (slopeChange * 0.06f).coerceIn(-0.14f, 0.14f) + kerbImpulse * 0.12f
        val springForce = (targetSusp - suspensionOffset) * 48f - suspensionVelocity * 13.85f
        suspensionVelocity = (suspensionVelocity + springForce * safeDt).coerceIn(-1.6f, 1.6f)
        suspensionOffset = (suspensionOffset + suspensionVelocity * safeDt).coerceIn(-0.18f, 0.18f)

        // 3. Steering Authority, Grip, Drifting & Counter-Steer Recovery
        val speedRatio = (speedKmh / safeMaxBase.coerceAtLeast(80f)).coerceIn(0f, 1.25f)
        val mechanicalGrip = performanceProfile.mechanicalGrip * effectiveSurfaceGrip
        val aerodynamicDownforce = (speedRatio * speedRatio) * downforceCoeff * 0.56f
        val nominalGrip = (mechanicalGrip + aerodynamicDownforce) * damageStabilityMult

        val bankingRelief = sin(currentBankRad) * speedRatio * 0.85f

        if (spline != null) {
            updateTrackRelativeSplineKinematics(
                dt = safeDt,
                safeSteer = safeSteer,
                brakeInput = brakeInput,
                effectiveMaxSpeed = effectiveMaxSpeed,
                speedRatio = speedRatio,
                nominalGrip = nominalGrip,
                aerodynamicDownforce = aerodynamicDownforce,
                effectiveSurfaceGrip = effectiveSurfaceGrip,
                damageHandlingMult = damageHandlingMult,
                damageStabilityMult = damageStabilityMult,
                spline = spline
            )
        } else {
            // Standalone unit-test fallback (keeps testPhysicsEngineDirectCalculations compatible)
            val steeringResponsiveness = when {
                speedKmh < 35f -> (speedKmh / 35f) * 0.68f
                speedKmh < 165f -> 0.96f + (playerVehicle.handling * 0.30f)
                else -> (1.0f - (speedRatio - 1.0f) * 0.28f).coerceIn(0.72f, 1.24f)
            }
            val centrifugalForce = ((currentCurve * speedRatio * 0.94f) - bankingRelief).coerceIn(-2.1f, 2.1f)
            updateDriftState(safeDt, safeSteer, brakeInput, centrifugalForce, speedRatio, effectiveSurfaceGrip, effectiveMaxSpeed)

            val effectiveGrip = nominalGrip * (1.0f - tractionLossRatio * 0.84f)
            val targetLateralVelocity = (safeSteer * effectiveGrip * steeringResponsiveness) - centrifugalForce
            val gripInertiaDamping = if (isDrifting) {
                if (playerVehicle.type == VehicleType.BIKE) 6.2f else 4.8f
            } else {
                (if (playerVehicle.type == VehicleType.BIKE) 10.6f else 9.2f) *
                    performanceProfile.corneringAgility *
                    effectiveSurfaceGrip.coerceAtLeast(0.75f)
            }
            lateralVelocity += (targetLateralVelocity - lateralVelocity) * (1f - exp(-gripInertiaDamping * safeDt))
            headingRad = wrapAngleRad(headingRad - safeSteer * 0.9f * safeDt)
            updateRollDeg(safeDt, safeSteer, speedKmh)

            playerX += lateralVelocity * safeDt
            handleStandaloneTrackBoundaryCollision(safeDt)
            val worldSpeed = (speedKmh / 3.6f) * 60f
            playerZ += worldSpeed * safeDt
        }
    }

    /**
     * Clean, predictable track-relative arcade movement model:
     * - Forward progress integrates along spline (`playerZ`).
     * - Lateral position (`lateralMeters`) integrates track-relative `lateralVelMs` (+ = screen left, - = screen right).
     * - Steering directly commands lateral velocity scaled smoothly by speed & vehicle handling.
     * - Road curvature exerts predictable centrifugal push with banking relief (never snaps or auto-drives).
     * - Strong lateral tire grip eliminates ice-skating while preserving deliberate drift + boost.
     * - 3D world pose (`worldX/Y/Z`, `headingRad`) is derived cleanly from `(playerZ, lateralMeters)`.
     */
    private fun updateTrackRelativeSplineKinematics(
        dt: Float,
        safeSteer: Float,
        brakeInput: Boolean,
        effectiveMaxSpeed: Float,
        speedRatio: Float,
        nominalGrip: Float,
        aerodynamicDownforce: Float,
        effectiveSurfaceGrip: Float,
        damageHandlingMult: Float,
        damageStabilityMult: Float,
        spline: TrackSpline3D
    ) {
        val currentU = ((playerZ / trackLength) % 1f + 1f) % 1f
        spline.sampleAtNormalized(currentU, sampleScratch)

        // A. Direct, speed-dependent lateral steering authority:
        // - Zero lateral movement while stationary
        // - Agile, nimble carving at low/mid speeds
        // - Smooth, stable lane control at top speeds (never twitchy)
        val lowSpeedAuthority = when {
            speedKmh <= 1.5f -> 0f
            speedKmh < 26f -> (0.25f + 0.75f * ((speedKmh - 1.5f) / 24.5f)).coerceIn(0f, 1f)
            else -> 1f
        }
        val highSpeedPrecision = 1.0f / (1.0f + ((speedKmh - 110f).coerceAtLeast(0f) / 310f))
        val bikeAgility = if (playerVehicle.type == VehicleType.BIKE) 1.08f else 1.0f
        val aeroGripBonus = 1.0f + (aerodynamicDownforce * 0.14f).coerceIn(0f, 0.18f)
        val maxSteerLatSpeedMs = (9.6f + playerVehicle.handling * 2.8f) *
            (0.85f + performanceProfile.corneringAgility * 0.18f) *
            bikeAgility *
            aeroGripBonus *
            damageHandlingMult *
            effectiveSurfaceGrip.coerceIn(0.76f, 1.06f)

        // +safeSteer (right turn) moves toward screen right (-sample.right => negative lateralVelMs)
        val steerLatCmdMs = -safeSteer * maxSteerLatSpeedMs * lowSpeedAuthority * highSpeedPrecision

        // B. Natural cornering centrifugal push & track banking relief:
        // +curvature bends screen LEFT (+right), pushing vehicle outward toward screen RIGHT (-right).
        val speedSqFactor = (speedRatio * speedRatio).coerceIn(0f, 1.35f)
        val rawCentrifugalMs = -sampleScratch.curvature * speedSqFactor * 4.35f
        val bankHelpMs = sin(sampleScratch.bankRad) * speedRatio * 2.15f
        val activeSteeringAssist = effectiveSteeringAssistMode
        val assistCentrifugalScale = when (activeSteeringAssist) {
            SteeringAssistMode.OFF -> 1.0f
            SteeringAssistMode.LOW -> 0.74f
            SteeringAssistMode.HIGH -> 0.50f
        }
        lastCentrifugalScale = assistCentrifugalScale
        val cornerPushMs = ((rawCentrifugalMs + bankHelpMs) * assistCentrifugalScale).coerceIn(-8.6f, 8.6f)

        // Subtle off-track cushion ONLY when steering assist is enabled and player isn't actively steering
        val hwPre = sampleScratch.halfWidth.coerceAtLeast(3f)
        val preNormX = lateralMeters / hwPre
        val assistNudgeMs = if (activeSteeringAssist != SteeringAssistMode.OFF &&
            abs(safeSteer) < 0.15f &&
            abs(preNormX) > 0.86f &&
            speedKmh > 25f
        ) {
            val strength = if (activeSteeringAssist == SteeringAssistMode.HIGH) 2.4f else 1.15f
            -preNormX.coerceIn(-1.4f, 1.4f) * strength
        } else {
            0f
        }
        lastAssistNudgeMs = assistNudgeMs

        // C. Optional controlled drift (deliberate brake+turn or hard full-lock high-speed cornering)
        val cornerLoad = abs(safeSteer) * speedRatio * 1.15f + abs(sampleScratch.curvature) * speedRatio * 0.25f
        updateDriftState(
            safeDt = dt,
            safeSteer = safeSteer,
            brakeInput = brakeInput,
            centrifugalForce = -cornerPushMs * 0.22f,
            speedRatio = speedRatio,
            effectiveSurfaceGrip = effectiveSurfaceGrip,
            effectiveMaxSpeed = effectiveMaxSpeed,
            lateralLoadOverride = cornerLoad
        )

        // D. Strong planted lateral tire grip (zero ice-skating; snaps smoothly back to straight on release)
        val desiredLatVelMs = steerLatCmdMs + cornerPushMs + assistNudgeMs
        val isReleasingSteer = abs(safeSteer) < 0.05f
        val isCounterSteering = isDrifting && (safeSteer * driftDirection < -0.15f)
        val stabilityBonus = if (effectiveStabilityAssistEnabled) 1.12f else 1.0f
        lastStabilityBonus = stabilityBonus
        val gripResponseRate = when {
            isCounterSteering -> 19.0f
            isReleasingSteer -> (15.5f + nominalGrip * 1.8f) * stabilityBonus * damageStabilityMult
            isDrifting -> if (playerVehicle.type == VehicleType.BIKE) 10.5f else 8.8f
            else -> (13.2f + nominalGrip * 1.5f) * effectiveSurfaceGrip.coerceIn(0.78f, 1.08f) * damageStabilityMult
        }.coerceAtLeast(6.0f)

        lateralVelMs += (desiredLatVelMs - lateralVelMs) * (1f - exp(-gripResponseRate * dt))
        if (isReleasingSteer && abs(desiredLatVelMs) < 0.15f && abs(lateralVelMs) < 0.16f) {
            lateralVelMs = 0f
        }
        lateralSlipMs = if (isDrifting) lateralVelMs * 0.35f else 0f

        // E. Integrate track-relative progress & lateral position
        val worldArcadeSpeed = (speedKmh / 3.6f) * 60f
        playerZ += worldArcadeSpeed * dt
        lateralMeters += lateralVelMs * dt

        // Sample spline cleanly at new track progress
        val nextU = ((playerZ / trackLength) % 1f + 1f) % 1f
        spline.sampleAtNormalized(nextU, sampleScratch)
        val hw = sampleScratch.halfWidth.coerceAtLeast(3f)
        val kerbW = if (abs(sampleScratch.curvature) > 0.34f) 1.05f else 0.72f
        // Stop the visible vehicle body at the wall face instead of letting it clip inside.
        val barrierLimit = (hw + kerbW + 3.2f - collisionBounds.halfWidth - 0.05f)
            .coerceAtLeast(hw * 0.45f)

        // F. Clean barrier wall collision & continuous wall-scrape friction (keeps vehicle parallel, prevents wall-surfing)
        if (abs(lateralMeters) >= barrierLimit) {
            val sideSign = if (lateralMeters >= 0f) 1f else -1f
            lateralMeters = sideSign * barrierLimit

            val outwardVelMs = lateralVelMs * sideSign
            val outwardPushMs = desiredLatVelMs * sideSign
            if (outwardVelMs > 0.4f) {
                val impactNormalKmh = outwardVelMs * 3.6f
                lateralVelMs = -sideSign * min(3.2f, outwardVelMs * 0.32f)
                val speedLoss = (impactNormalKmh * 0.50f).coerceIn(6f, 85f)
                speedKmh = max(24f, speedKmh - speedLoss)
                lastBarrierImpact = (impactNormalKmh / 90f).coerceIn(0.2f, 1.0f)

                if (wallCollisionCooldown <= 0f) {
                    val hitOffset = collisionBounds.halfWidth * 0.60f
                    val hitWorldX = sampleScratch.posX + sampleScratch.rightX * (lateralMeters + sideSign * hitOffset)
                    val hitWorldY = sampleScratch.posY + sampleScratch.rightY * (lateralMeters + sideSign * hitOffset) + collisionBounds.centerY
                    val hitWorldZ = sampleScratch.posZ + sampleScratch.rightZ * (lateralMeters + sideSign * hitOffset)
                    applyImpactDamage(
                        impactSpeedKmh = impactNormalKmh,
                        hitX = hitWorldX,
                        hitY = hitWorldY,
                        hitZ = hitWorldZ,
                        isWallImpact = true
                    )
                    wallCollisionCooldown = 0.30f
                }
            } else if (outwardVelMs > 0f) {
                lateralVelMs = 0f
            }

            if (outwardPushMs > 0.25f) {
                val scrapeLoad = ((outwardPushMs - 0.25f) / 6.0f).coerceIn(0.15f, 1.4f)
                val wallDragKmhPerSec = (speedKmh * 0.42f + 26f) * scrapeLoad
                speedKmh = max(28f, speedKmh - wallDragKmhPerSec * dt)
            }
        }

        // G. Surface status & telemetry
        val absLat = abs(lateralMeters)
        isOffTrack = absLat > hw
        isOnKerb = absLat > hw - 0.15f && absLat <= hw + 1.05f
        isOnShoulder = absLat > hw + 1.05f
        offTrackSeverity = ((absLat - hw) / 3.2f).coerceIn(0f, 1.5f)

        playerX = (lateralMeters / hw).coerceIn(-1.85f, 1.85f)
        lateralVelocity = (lateralVelMs / hw) * 2.2f

        // H. Derive world 3D pose & heading cleanly from track-relative coordinates
        worldX = sampleScratch.posX + sampleScratch.rightX * lateralMeters
        worldY = sampleScratch.posY + sampleScratch.rightY * lateralMeters
        worldZ = sampleScratch.posZ + sampleScratch.rightZ * lateralMeters

        val prevHeading = headingRad
        val roadHeadingRad = atan2(sampleScratch.tanX, sampleScratch.tanZ)
        val forwardSpeedMs = (speedKmh / 3.6f).coerceAtLeast(0.5f)
        val travelSlipRad = if (speedKmh < 1.5f) {
            0f
        } else {
            atan2(lateralVelMs, forwardSpeedMs).coerceIn(-0.48f, 0.48f)
        }
        val targetHeadingRad = wrapAngleRad(roadHeadingRad + travelSlipRad)
        val headingDiff = wrapAngleRad(targetHeadingRad - headingRad)
        headingRad = wrapAngleRad(headingRad + headingDiff * (1f - exp(-20f * dt)))
        yawRateRad = wrapAngleRad(headingRad - prevHeading) / dt

        updateRollDeg(dt, safeSteer, speedKmh)
    }

    private fun updateDriftState(
        safeDt: Float,
        safeSteer: Float,
        brakeInput: Boolean,
        centrifugalForce: Float,
        speedRatio: Float,
        effectiveSurfaceGrip: Float,
        effectiveMaxSpeed: Float,
        lateralLoadOverride: Float? = null
    ) {
        val safeSteerMag = abs(safeSteer)
        val slipSpeedThreshold = 105f * effectiveSurfaceGrip.coerceIn(0.65f, 1.05f)
        val sharpSteerThreshold = (0.54f + playerVehicle.handling * 0.08f).coerceIn(0.54f, 0.64f)
        val sharpSteerTurn = safeSteerMag >= sharpSteerThreshold && speedKmh > slipSpeedThreshold
        val brakeSlideInitiation = brakeInput && safeSteerMag >= 0.32f && speedKmh > 78f
        val lateralG = lateralLoadOverride ?: abs(centrifugalForce + (safeSteer * speedRatio * 1.28f))
        val lateralGThreshold = (0.62f + playerVehicle.handling * 0.14f) * effectiveSurfaceGrip.coerceIn(0.72f, 1.05f)

        if (!isDrifting) {
            if ((sharpSteerTurn && lateralG > lateralGThreshold) || brakeSlideInitiation) {
                isDrifting = true
                driftDirection = if (safeSteer != 0f) {
                    if (safeSteer > 0f) 1f else -1f
                } else {
                    if (centrifugalForce >= 0f) 1f else -1f
                }
                tractionLossRatio = if (playerVehicle.type == VehicleType.CAR) 0.42f else 0.30f
                driftCharge = 0f
            } else {
                tractionLossRatio = max(0f, tractionLossRatio - 6.8f * safeDt)
            }
        } else {
            val relativeSteer = safeSteer * driftDirection
            val maxSlipAngle = if (playerVehicle.type == VehicleType.BIKE) {
                26f
            } else {
                (34f + (1f - driftGripRetention) * 14f).coerceIn(32f, 44f)
            }

            if (relativeSteer > 0.22f) {
                val targetSlip = (0.54f - (driftGripRetention - 0.50f) * 0.28f).coerceIn(0.30f, 0.64f)
                tractionLossRatio = (tractionLossRatio + (targetSlip - tractionLossRatio) * (6.5f * safeDt).coerceAtMost(1f))
                    .coerceIn(0.24f, 0.64f)
                driftCharge += safeDt * 1.18f
                driftComboMultiplier = (1.0f + (driftCharge * 0.78f)).coerceAtMost(4.0f)
                driftScore += ((speedKmh * abs(driftAngle) * 0.16f * driftComboMultiplier) * safeDt).toInt()

                val steerFactor = ((relativeSteer - 0.22f) / 0.78f).coerceIn(0f, 1f)
                val targetAngle = driftDirection * (17f + steerFactor * (maxSlipAngle - 17f))
                driftAngle += (targetAngle - driftAngle) * (1f - exp(-7.5f * safeDt))
            } else if (relativeSteer < -0.18f) {
                // Counter-steering: fast active recovery clamped cleanly at zero
                val counterFactor = abs(relativeSteer).coerceIn(0.18f, 1f)
                val expDecay = exp(-(8.5f + 6.5f * counterFactor) * safeDt)
                val decayed = driftAngle * expDecay
                val linearPull = (48f + 56f * counterFactor) * safeDt
                driftAngle = moveTowardZeroClamp(decayed, linearPull, driftDirection)
                tractionLossRatio = max(0f, tractionLossRatio - (3.8f + 2.8f * counterFactor) * safeDt)
                driftCharge += safeDt * 0.35f
            } else {
                // Neutral / steering released: smooth natural self-aligning recovery
                val decayed = driftAngle * exp(-6.6f * safeDt)
                val linearPull = 28f * safeDt
                driftAngle = moveTowardZeroClamp(decayed, linearPull, driftDirection)
                tractionLossRatio = max(0f, tractionLossRatio - 2.6f * safeDt)
                driftCharge += safeDt * 0.25f
            }

            val straightenedOut = (abs(driftAngle) < 2.2f || driftAngle * driftDirection <= 0.05f) && relativeSteer <= 0.22f
            val tooSlow = speedKmh < 55f
            if (straightenedOut || tooSlow) {
                isDrifting = false
                if (abs(driftAngle) < 2.5f) {
                    driftAngle = 0f
                }
                if (driftCharge >= 0.75f && !tooSlow) {
                    val boostSurge = (24f + driftCharge * 13f).coerceAtMost(45f)
                    speedKmh = min(effectiveMaxSpeed + 36f, speedKmh + boostSurge)
                    driftBoostActiveTimer = 0.90f
                }
                driftDirection = 0f
                driftCharge = 0f
            }
        }

        if (!isDrifting) {
            if (abs(driftAngle) > 0.001f) {
                val decayed = driftAngle * exp(-11.5f * safeDt)
                driftAngle = if (abs(decayed) < 0.25f) 0f else decayed
            } else {
                driftAngle = 0f
            }
            tractionLossRatio = max(0f, tractionLossRatio - 7.5f * safeDt)
            driftComboMultiplier = max(1.0f, driftComboMultiplier - 2.4f * safeDt)
        }

        if (driftBoostActiveTimer > 0f) {
            driftBoostActiveTimer = max(0f, driftBoostActiveTimer - safeDt)
        }
    }

    private fun updateRollDeg(safeDt: Float, safeSteer: Float, currentSpeedKmh: Float) {
        val rollSpeedScale = (currentSpeedKmh / 140f).coerceIn(0f, 1.0f)
        val targetRoll = if (playerVehicle.type == VehicleType.BIKE) {
            // +rollDeg = lean roof toward screen RIGHT (-X) into right turn (+safeSteer)
            val baseLean = safeSteer * performanceProfile.rollOrLeanLimitDeg * rollSpeedScale.coerceAtLeast(
                if (currentSpeedKmh > 12f) 0.18f else 0f
            )
            val driftLeanContrib = (driftAngle * 0.16f).coerceIn(-6f, 6f)
            (baseLean + driftLeanContrib).coerceIn(
                -performanceProfile.rollOrLeanLimitDeg,
                performanceProfile.rollOrLeanLimitDeg
            )
        } else {
            val maxCarRoll = (performanceProfile.rollOrLeanLimitDeg * 0.55f).coerceIn(2.0f, 4.4f)
            // Cars lean outward away from turn center (-safeSteer = lean left on right turn)
            val steerRoll = -safeSteer * maxCarRoll * rollSpeedScale
            val lateralLoadRoll = (lateralVelocity * 0.38f * rollSpeedScale).coerceIn(-1.6f, 1.6f)
            (steerRoll + lateralLoadRoll).coerceIn(-maxCarRoll, maxCarRoll)
        }
        val rollRecoveryRate = if (playerVehicle.type == VehicleType.BIKE) 11.5f else 13.0f
        rollDeg += (targetRoll - rollDeg) * (1f - exp(-rollRecoveryRate * safeDt))
        if (abs(targetRoll) < 0.05f && abs(rollDeg) < 0.08f) {
            rollDeg = 0f
        }
    }

    private fun moveTowardZeroClamp(value: Float, step: Float, originalSign: Float): Float {
        val moved = if (value > 0f) {
            max(0f, value - step)
        } else if (value < 0f) {
            min(0f, value + step)
        } else {
            0f
        }
        return if (moved * originalSign <= 0f) 0f else moved
    }

    private fun handleStandaloneTrackBoundaryCollision(dt: Float) {
        lastBarrierImpact = 0f
        if (abs(playerX) >= trackBoundaryLimit) {
            val wasHeadingOut = (playerX >= trackBoundaryLimit && lateralVelocity > 0f) ||
                (playerX <= -trackBoundaryLimit && lateralVelocity < 0f)
            playerX = playerX.coerceIn(-trackBoundaryLimit, trackBoundaryLimit)

            if (wasHeadingOut) {
                val restitution = 0.42f
                lateralVelocity = -lateralVelocity * restitution
                speedKmh = max(32f, speedKmh - 58f * dt)
                lastBarrierImpact = (abs(lateralVelocity) + 0.3f).coerceIn(0.2f, 1.0f)
            }
        }
    }

    fun classifyCollisionSeverity(impactSpeedKmh: Float, massFactor: Float = 1.0f): CollisionSeverity {
        val weighted = impactSpeedKmh * massFactor.coerceIn(0.6f, 1.6f)
        return when {
            weighted >= 92f -> CollisionSeverity.SEVERE
            weighted >= 42f -> CollisionSeverity.HEAVY
            weighted >= 14f -> CollisionSeverity.LIGHT
            else -> CollisionSeverity.NONE
        }
    }

    fun applyImpactDamage(
        impactSpeedKmh: Float,
        hitX: Float = worldX,
        hitY: Float = worldY,
        hitZ: Float = worldZ,
        isWallImpact: Boolean = true,
        otherMass: Float = 1.0f
    ): CollisionSeverity {
        val massRatio = if (isWallImpact) 1.0f else (otherMass / scaledMass.coerceAtLeast(0.4f)).coerceIn(0.65f, 1.45f)
        val severity = classifyCollisionSeverity(impactSpeedKmh, massRatio)
        if (severity == CollisionSeverity.NONE) return CollisionSeverity.NONE

        val damageLoss = when (severity) {
            CollisionSeverity.LIGHT -> (4f + (impactSpeedKmh * 0.14f)).coerceIn(4f, 11f)
            CollisionSeverity.HEAVY -> (13f + (impactSpeedKmh * 0.16f)).coerceIn(13f, 26f)
            CollisionSeverity.SEVERE -> (32f + (impactSpeedKmh * 0.18f)).coerceIn(32f, 55f)
            CollisionSeverity.NONE -> 0f
        }

        integrityPercent = max(0f, integrityPercent - damageLoss)
        lastCollisionSeverity = severity
        lastCollisionBannerTimer = if (severity == CollisionSeverity.SEVERE) 2.2f else 1.4f
        lastImpactX = hitX
        lastImpactY = hitY
        lastImpactZ = hitZ
        collisionEventCounter++

        if (integrityPercent <= 0f || (severity == CollisionSeverity.SEVERE && impactSpeedKmh >= 155f)) {
            if (!isWrecked) {
                isWrecked = true
                wreckRespawnTimerSec = 1.65f
                wreckCount++
                lastCollisionSeverity = CollisionSeverity.SEVERE
                lastCollisionBannerTimer = 2.2f
            }
        }
        return severity
    }

    /**
     * Zero-allocation collision solver used by the 60 FPS loop.
     */
    fun resolveVehicleCollisionInto(
        rivalX: Float,
        rivalZ: Float,
        rivalSpeedKmh: Float,
        rivalMass: Float,
        outResult: MutableVehicleCollisionResult,
        rivalBounds: VehicleCollisionBox? = null,
        onCollision: (impulseMagnitude: Float) -> Unit
    ) {
        var deltaZ = (rivalZ - playerZ) % trackLength
        if (deltaZ > trackLength * 0.5f) deltaZ -= trackLength
        if (deltaZ < -trackLength * 0.5f) deltaZ += trackLength

        val deltaX = rivalX - playerX
        val absDeltaX = abs(deltaX)
        val absDeltaZ = abs(deltaZ)

        val playerBox = collisionBounds
        val rivalBox = rivalBounds ?: playerBox
        var hitBoxZ = 62f
        var hitBoxX = 0.32f
        if (trackSpline != null) {
            val zUnitsPerMeter = trackLength / trackSpline.totalLengthMeters.coerceAtLeast(1f)
            val sampleU = ((playerZ / trackLength) % 1f + 1f) % 1f
            val hwSample = try {
                trackSpline.sampleAtNormalized(sampleU, sampleScratch)
                sampleScratch.halfWidth.coerceAtLeast(3f)
            } catch (_: Throwable) {
                8f
            }
            hitBoxZ = ((playerBox.halfLength + rivalBox.halfLength) * zUnitsPerMeter).coerceAtLeast(24f)
            hitBoxX = ((playerBox.halfWidth + rivalBox.halfWidth) / hwSample).coerceIn(0.05f, 0.75f)
        }

        if (absDeltaZ < hitBoxZ && absDeltaX < hitBoxX) {
            val safeRivalMass = rivalMass.coerceAtLeast(0.2f)
            val vRel = speedKmh - rivalSpeedKmh
            val restitution = 0.55f
            val impulseZ = -(1f + restitution) * vRel / (1f / scaledMass + 1f / safeRivalMass)

            val newPlayerSpeed = max(45f, speedKmh + (impulseZ / scaledMass) * 0.35f)
            val newRivalSpeed = max(45f, rivalSpeedKmh - (impulseZ / safeRivalMass) * 0.35f)

            val bounceDir = if (playerX >= rivalX) 1f else -1f
            val lateralImpulse = 1.85f
            lateralVelocity += bounceDir * lateralImpulse
            lateralSlipMs += bounceDir * 2.4f

            val overlap = hitBoxX - absDeltaX
            val spline = trackSpline
            if (spline != null) {
                val u = ((playerZ / trackLength) % 1f + 1f) % 1f
                spline.sampleAtNormalized(u, sampleScratch)
                val hw = sampleScratch.halfWidth.coerceAtLeast(3f)
                val kerbW = if (abs(sampleScratch.curvature) > 0.34f) 1.05f else 0.72f
                val barrierLimit = (hw + kerbW + 3.2f - playerBox.halfWidth - 0.05f)
                    .coerceAtLeast(hw * 0.45f)

                lateralVelMs += bounceDir * lateralImpulse * 2.4f
                lateralMeters = (lateralMeters + bounceDir * (overlap * 0.52f) * hw)
                    .coerceIn(-barrierLimit, barrierLimit)
                playerX = (lateralMeters / hw).coerceIn(-1.85f, 1.85f)
                lateralVelocity = (lateralVelMs / hw) * 2.2f
                worldX = sampleScratch.posX + sampleScratch.rightX * lateralMeters
                worldY = sampleScratch.posY + sampleScratch.rightY * lateralMeters
                worldZ = sampleScratch.posZ + sampleScratch.rightZ * lateralMeters
            } else {
                playerX = (playerX + bounceDir * (overlap * 0.52f)).coerceIn(-trackBoundaryLimit, trackBoundaryLimit)
            }
            val resolvedRivalX = (rivalX - bounceDir * (overlap * 0.52f)).coerceIn(-0.85f, 0.85f)

            val impactMagnitude = (abs(vRel) * 0.02f + 0.4f).coerceIn(0.3f, 1.0f)
            lastVehicleImpact = impactMagnitude

            if (spline != null && rivalCollisionCooldown <= 0f) {
                val combinedRelKmh = hypot(abs(vRel), abs(lateralVelMs) * 3.6f) + 18f
                applyImpactDamage(
                    impactSpeedKmh = combinedRelKmh,
                    hitX = worldX,
                    hitY = worldY + 0.55f,
                    hitZ = worldZ,
                    isWallImpact = false,
                    otherMass = safeRivalMass
                )
                rivalCollisionCooldown = 0.35f
            }

            onCollision(impactMagnitude)

            outResult.hasCollided = true
            outResult.newPlayerSpeedKmh = newPlayerSpeed
            outResult.newRivalSpeedKmh = newRivalSpeed
            outResult.newRivalX = resolvedRivalX
            outResult.rivalLateralBounce = -bounceDir * lateralImpulse
        } else {
            outResult.hasCollided = false
            outResult.newPlayerSpeedKmh = speedKmh
            outResult.newRivalSpeedKmh = rivalSpeedKmh
            outResult.newRivalX = rivalX
            outResult.rivalLateralBounce = 0f
        }
    }

    fun resolveVehicleCollision(
        rivalX: Float,
        rivalZ: Float,
        rivalSpeedKmh: Float,
        rivalMass: Float,
        onCollision: (impulseMagnitude: Float) -> Unit
    ): VehicleCollisionResult {
        val mutable = MutableVehicleCollisionResult()
        resolveVehicleCollisionInto(rivalX, rivalZ, rivalSpeedKmh, rivalMass, mutable, onCollision = onCollision)
        return VehicleCollisionResult(
            hasCollided = mutable.hasCollided,
            newPlayerSpeedKmh = mutable.newPlayerSpeedKmh,
            newRivalSpeedKmh = mutable.newRivalSpeedKmh,
            newRivalX = mutable.newRivalX,
            rivalLateralBounce = mutable.rivalLateralBounce
        )
    }

    fun checkDrafting(rivalX: Float, rivalZ: Float): Boolean {
        var deltaZ = (rivalZ - playerZ) % trackLength
        if (deltaZ > trackLength * 0.5f) deltaZ -= trackLength
        if (deltaZ < -trackLength * 0.5f) deltaZ += trackLength

        val deltaX = abs(rivalX - playerX)
        return deltaZ in 75f..450f && deltaX < 0.33f && speedKmh > 120f
    }

    companion object {
        private const val TWO_PI = (2.0 * PI).toFloat()

        fun wrapAngleRad(angle: Float): Float {
            var a = angle % TWO_PI
            if (a > PI) a -= TWO_PI
            if (a < -PI) a += TWO_PI
            return a
        }
    }
}

class MutableVehicleCollisionResult {
    var hasCollided: Boolean = false
    var newPlayerSpeedKmh: Float = 0f
    var newRivalSpeedKmh: Float = 0f
    var newRivalX: Float = 0f
    var rivalLateralBounce: Float = 0f
}

data class VehicleCollisionResult(
    val hasCollided: Boolean,
    val newPlayerSpeedKmh: Float,
    val newRivalSpeedKmh: Float,
    val newRivalX: Float,
    val rivalLateralBounce: Float
)
