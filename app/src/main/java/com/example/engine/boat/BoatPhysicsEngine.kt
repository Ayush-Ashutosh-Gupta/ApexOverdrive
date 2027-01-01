package com.example.engine.boat

import com.example.engine.ControlShaping
import com.example.engine.gl.vehicle.VehicleBounds
import com.example.model.Boat
import com.example.model.BoatCourse
import com.example.model.BoatHullType
import com.example.model.BoatIsland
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

/**
 * Dedicated 60 Hz fixed-timestep marine boat physics simulation.
 * Completely independent from wheeled/car physics:
 *  - Hydrodynamic planing & quadratic water drag (smooth coasting momentum when throttle released)
 *  - Gradual rate-limited rudder/jet-nozzle steering response shaped by forward velocity
 *  - Velocity vector drift/alignment lag requiring turn anticipation through wakes & hairpins
 *  - Wave buoyancy spring-damper, crest launch airborne physics, splashdown bounce & hull banking
 *  - Boat-specific hydrodynamics for Speedboat, Hydroplane, Offshore Powerboat, and Jet Boat
 */
class BoatPhysicsEngine(
    val boat: Boat,
    val course: BoatCourse,
    val waveField: OceanWaveField = OceanWaveField(course.waveConfig)
) {
    // World pose (meters; calm ocean surface at Y = 0, +Z forward)
    var posX: Float = 0f
    var posY: Float = 0f
    var posZ: Float = 0f

    // Horizontal + vertical world velocity (m/s)
    var velX: Float = 0f
    var velY: Float = 0f
    var velZ: Float = 0f

    // Heading in radians: 0 => +Z forward, negative => steer right (-X), positive => steer left (+X)
    var headingRad: Float = 0f

    val fwdX: Float get() = sin(headingRad)
    val fwdZ: Float get() = cos(headingRad)

    // Telemetry & attitude
    var speedMs: Float = 0f
        private set
    val speedKmh: Float
        get() = speedMs * 3.6f
    val speedKnots: Float
        get() = speedMs * 1.94384f

    var forwardSpeedMs: Float = 0f
        private set
    var lateralSlideMs: Float = 0f
        private set

    var rudderAngle: Float = 0f // -1 (full left) to +1 (full right)
        private set
    var rollDeg: Float = 0f     // +rollDeg = right chine down (inward right turn bank)
        private set
    var pitchDeg: Float = 0f    // +pitchDeg = bow UP
        private set
    var isAirborne: Boolean = false
        private set
    var isPlaning: Boolean = false
        private set
    var justSplashedDown: Boolean = false
        private set
    var splashIntensity: Float = 0f
        private set
    var lastObstacleImpact: Float = 0f
        private set

    var integrityPercent: Float = 100f
    var waveSurfaceY: Float = 0f
        private set
    var hullSubmersionRatio: Float = 0.5f
        private set

    // Control tuning & input smoothing
    var controlSensitivity: Float = 1.0f
    var responseCurve: Float = 0.35f
    var isTiltControlSource: Boolean = false

    private var smoothedInputSteer: Float = 0f
    private var simTimeSec: Float = 0f
    private var collisionCooldownSec: Float = 0f
    private var wasAirborne: Boolean = false
    private val waveSample = WaveSample()

    private val topSpeedMs: Float = boat.topSpeedKmh / 3.6f

    // Hull-specific hydrodynamic parameters
    private val hullMassFactor: Float = when (boat.hullType) {
        BoatHullType.SPEEDBOAT -> 1.00f
        BoatHullType.HYDROPLANE -> 0.84f
        BoatHullType.OFFSHORE -> 1.32f
        BoatHullType.JET_BOAT -> 0.90f
    }
    private val rudderResponseRate: Float = when (boat.hullType) {
        BoatHullType.JET_BOAT -> 6.8f
        BoatHullType.SPEEDBOAT -> 4.9f
        BoatHullType.OFFSHORE -> 4.2f
        BoatHullType.HYDROPLANE -> 3.6f
    }
    private val baseMaxYawRateRad: Float = when (boat.hullType) {
        BoatHullType.JET_BOAT -> 1.48f
        BoatHullType.SPEEDBOAT -> 1.18f
        BoatHullType.OFFSHORE -> 1.06f
        BoatHullType.HYDROPLANE -> 0.94f
    }
    private val hullAlignmentGain: Float = 1.35f + boat.handling * 3.15f // higher = tighter carve, lower = more water drift
    private val wakeSplashThresholdY: Float = 0.28f + (1f - boat.waterStability) * 0.16f

    fun resetPose(x: Float, z: Float, headingRad: Float) {
        this.posX = x
        this.posZ = z
        this.headingRad = wrapAngleRad(headingRad)
        this.velX = 0f
        this.velY = 0f
        this.velZ = 0f
        this.speedMs = 0f
        this.forwardSpeedMs = 0f
        this.lateralSlideMs = 0f
        this.rudderAngle = 0f
        this.smoothedInputSteer = 0f
        this.rollDeg = 0f
        this.pitchDeg = 0f
        this.isAirborne = false
        this.isPlaning = false
        this.wasAirborne = false
        this.justSplashedDown = false
        this.splashIntensity = 0f
        this.lastObstacleImpact = 0f
        this.collisionCooldownSec = 0f
        this.integrityPercent = 100f
        waveField.sampleWave(x, z, simTimeSec, waveSample)
        this.waveSurfaceY = waveSample.heightY
        this.posY = waveSample.heightY
        this.hullSubmersionRatio = 0.6f
    }

    fun step(
        dt: Float,
        steerInput: Float,
        throttleHeld: Boolean,
        brakeHeld: Boolean,
        boostActive: Boolean,
        raceTimeSec: Float
    ) {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        simTimeSec = raceTimeSec
        justSplashedDown = false
        splashIntensity = 0f
        lastObstacleImpact = 0f
        if (collisionCooldownSec > 0f) {
            collisionCooldownSec = max(0f, collisionCooldownSec - safeDt)
        }

        // 1. Query ocean height & directional wave slopes beneath hull
        waveField.sampleWave(posX, posZ, raceTimeSec, waveSample)
        val waterY = waveSample.heightY
        waveSurfaceY = waterY

        // 2. Vertical buoyancy, crest launches & splashdown physics
        val clearance = posY - waterY
        val hullDraft = 0.55f
        val buoyancySpring = (22f + boat.waterStability * 14f) / hullMassFactor
        val waterHeaveDamp = (5.4f + boat.waterStability * 3.8f)

        val fwdXNow = sin(headingRad)
        val fwdZNow = cos(headingRad)
        // Screen-right in our (+Y up, +Z fwd) coordinate frame = (-cos h, 0, sin h)
        val rightXNow = -cos(headingRad)
        val rightZNow = sin(headingRad)

        val slopeAlongHull = waveSample.slopeX * fwdXNow + waveSample.slopeZ * fwdZNow
        val slopeAcrossHull = waveSample.slopeX * rightXNow + waveSample.slopeZ * rightZNow

        val planingSpeedRatio = (forwardSpeedMs / topSpeedMs.coerceAtLeast(1f)).coerceIn(0f, 1.35f)
        isPlaning = !isAirborne && planingSpeedRatio > 0.36f

        if (clearance <= 0.14f) {
            // Hull in contact with water surface -> hydrodynamic buoyancy + wave crest upward impulse
            val submersion = ((-clearance + 0.14f) / hullDraft).coerceIn(0f, 1.8f)
            hullSubmersionRatio = submersion.coerceIn(0f, 1f)

            val crestRampVel = if (forwardSpeedMs > 14f && slopeAlongHull > 0.025f) {
                val liftSensitivity = 0.52f + (1f - boat.waterStability) * 0.85f
                slopeAlongHull * forwardSpeedMs * liftSensitivity
            } else 0f

            val upwardBuoyancy = -clearance * buoyancySpring - velY * waterHeaveDamp
            velY += (upwardBuoyancy - 9.81f * 0.25f) * safeDt
            if (crestRampVel > velY && planingSpeedRatio > 0.45f) {
                velY += (crestRampVel - velY) * (1f - exp(-(3.2f + (1f - boat.waterStability) * 4.5f) * safeDt))
            }

            if (wasAirborne && velY < -1.1f) {
                justSplashedDown = true
                splashIntensity = ((-velY) / 7.5f).coerceIn(0.2f, 1.0f)
                // Slight hydro-bounce + planing bleed on hard wave slam
                velY = -velY * (0.18f + (1f - boat.waterStability) * 0.18f)
                val slamBleed = 1f - splashIntensity * (0.04f + (1f - boat.waterStability) * 0.08f)
                velX *= slamBleed
                velZ *= slamBleed
            }
            isAirborne = false
        } else {
            // Airborne over a tall wave crest: gravity pulls boat back down cleanly
            hullSubmersionRatio = 0f
            velY -= 11.4f * safeDt
            isAirborne = clearance > wakeSplashThresholdY
        }
        wasAirborne = isAirborne
        posY += velY * safeDt
        if (posY < waterY - 0.85f) {
            posY = waterY - 0.85f
            if (velY < 0f) velY *= 0.25f
        }

        // 3. Smooth control shaping & gradual rudder angle (no twitchy snapping)
        val shapedSteer = ControlShaping.shapeAxis(
            raw = steerInput,
            sensitivity = controlSensitivity,
            responseCurve = responseCurve,
            deadzone = if (isTiltControlSource) 0.01f else 0.015f
        )
        val inputFilterRate = if (isTiltControlSource) 11.5f else 9.5f
        smoothedInputSteer += (shapedSteer - smoothedInputSteer) * (1f - exp(-inputFilterRate * safeDt))

        val rudderGain = rudderResponseRate * (0.80f + boat.turnResponsiveness * 0.48f)
        rudderAngle += (smoothedInputSteer - rudderAngle) * (1f - exp(-rudderGain * safeDt))
        rudderAngle = rudderAngle.coerceIn(-1f, 1f)

        // 4. Longitudinal thrust, reverse/brake, and momentum-preserving water drag
        val healthRatio = (integrityPercent / 100f).coerceIn(0.25f, 1.0f)
        val healthSpeedFactor = 0.78f + 0.22f * healthRatio
        val effectiveMaxSpeedMs = topSpeedMs * healthSpeedFactor * (if (boostActive) 1.24f else 1.0f)

        val peakThrustAccel = (11.5f + boat.acceleration * 13.5f) *
            (if (boostActive) 1.48f else 1.0f) *
            (0.84f + 0.16f * healthRatio)

        // Propellers/jet drives deliver strong thrust in water, minimal wind thrust while airborne
        val propBite = if (isAirborne) 0.18f else 1.0f
        var thrustAccel = 0f
        if (boostActive || (throttleHeld && !brakeHeld)) {
            thrustAccel = peakThrustAccel * propBite
        } else if (brakeHeld) {
            if (forwardSpeedMs > 2.0f) {
                // Reverse bucket / braking hydro-drag decelerates cleanly without abrupt stop
                thrustAccel = -(16.5f + boat.handling * 9.0f) * (if (isAirborne) 0.25f else 1.0f)
            } else {
                // Gentle reverse maneuvering thrust
                thrustAccel = -7.2f * propBite
            }
        }

        // Apply thrust along hull heading
        velX += fwdXNow * thrustAccel * safeDt
        velZ += fwdZNow * thrustAccel * safeDt

        // Hydrodynamic drag: higher quadratic drag at planing speeds, lighter coasting drag at cruise
        // so releasing throttle lets the boat glide forward naturally on momentum.
        val curSpeed = hypot(velX, velZ)
        if (!isAirborne) {
            // Lateral hull keel/chine resistance aligns velocity vector smoothly with boat heading.
            // Lower handling or hydroplanes slide wider into turns (requiring anticipation).
            val curFwdDot = velX * fwdXNow + velZ * fwdZNow
            val curRightDot = velX * rightXNow + velZ * rightZNow

            val planingSlipFactor = if (isPlaning) 0.88f else 1.08f
            val alignFactor = exp(-hullAlignmentGain * planingSlipFactor * safeDt)
            val dampedRightDot = curRightDot * alignFactor

            velX = fwdXNow * curFwdDot + rightXNow * dampedRightDot
            velZ = fwdZNow * curFwdDot + rightZNow * dampedRightDot

            // Longitudinal hydrodynamic + aero drag calibrated so sustained full throttle hits effectiveMaxSpeedMs
            val quadDragCoeff = peakThrustAccel / (effectiveMaxSpeedMs * effectiveMaxSpeedMs).coerceAtLeast(1f)
            val coastFactor = if (!throttleHeld && !boostActive && !brakeHeld) 0.56f else 1.0f
            val linearDrag = if (curSpeed < 10f) 0.22f * coastFactor else 0.08f * coastFactor
            val speedAfterDrag = (curSpeed - (linearDrag * curSpeed + quadDragCoeff * curSpeed * curSpeed * coastFactor) * safeDt)
                .coerceAtLeast(0f)
            val scale = if (curSpeed > 1e-4f) speedAfterDrag / curSpeed else 0f
            velX *= scale
            velZ *= scale
        } else {
            // Very slight aerodynamic drag while jumping a crest
            val aero = exp(-0.18f * safeDt)
            velX *= aero
            velZ *= aero
        }

        // 5. Speed-dependent turning & gradual hull yaw
        forwardSpeedMs = velX * fwdXNow + velZ * fwdZNow
        lateralSlideMs = velX * rightXNow + velZ * rightZNow
        speedMs = hypot(velX, velZ)

        val speedTurnCurve = when {
            speedMs < 1.5f -> if (boat.hullType == BoatHullType.JET_BOAT) 0.36f else 0.22f
            speedMs < 14f -> 0.25f + (speedMs / 14f) * 0.75f
            else -> {
                // High speed widens turn radius naturally (hydroplane widens more; jet boat retains snap)
                val highNorm = ((speedMs - 14f) / (topSpeedMs - 14f).coerceAtLeast(1f)).coerceIn(0f, 1.3f)
                1.0f - highNorm * (0.28f - boat.turnResponsiveness * 0.14f)
            }
        }
        val reverseDir = if (forwardSpeedMs < -1.0f) -1f else 1f
        val turnAuthority = if (isAirborne) 0.22f else 1.0f

        // Positive rudderAngle = STEER RIGHT -> decreases headingRad (rotates +Z toward -X right)
        val yawRate = -rudderAngle *
            baseMaxYawRateRad *
            (0.75f + boat.turnResponsiveness * 0.45f) *
            speedTurnCurve *
            turnAuthority *
            reverseDir

        headingRad = wrapAngleRad(headingRad + yawRate * safeDt)

        // Small forward thrust redirect from jet/rudder carve when turning fast on water
        if (!isAirborne && abs(rudderAngle) > 0.05f && forwardSpeedMs > 8f) {
            val carveBite = (0.35f + boat.handling * 0.45f) * safeDt
            val newFwdX = sin(headingRad)
            val newFwdZ = cos(headingRad)
            val targetVx = newFwdX * forwardSpeedMs
            val targetVz = newFwdZ * forwardSpeedMs
            val blend = (carveBite * 2.4f).coerceIn(0f, 0.35f)
            velX += (targetVx - velX) * blend
            velZ += (targetVz - velZ) * blend
        }

        // Integrate horizontal position
        posX += velX * safeDt
        posZ += velZ * safeDt

        // 6. Island / Harbour Dock collision resolution (smooth slide + integrity loss)
        resolveIslandCollisions(course.islands)

        // Recompute telemetry after integration
        val postFwdX = sin(headingRad)
        val postFwdZ = cos(headingRad)
        val postRightX = -cos(headingRad)
        val postRightZ = sin(headingRad)
        forwardSpeedMs = velX * postFwdX + velZ * postFwdZ
        lateralSlideMs = velX * postRightX + velZ * postRightZ
        speedMs = hypot(velX, velZ)

        // 7. Inward hull roll & bow trim pitch combined with wave slope attitude
        val waveDisturbanceScale = 1.25f - boat.waterStability * 0.78f
        val wavePitchDeg = (atan2(slopeAlongHull, 1f) * RAD_TO_DEG * 1.15f * waveDisturbanceScale).coerceIn(-22f, 22f)
        val waveRollDeg = (-atan2(slopeAcrossHull, 1f) * RAD_TO_DEG * 1.05f * waveDisturbanceScale).coerceIn(-22f, 22f)

        val turnSpeedFactor = (speedMs / (topSpeedMs * 0.65f)).coerceIn(0f, 1.15f)
        // Turning RIGHT (rudderAngle > 0) banks hull RIGHT (+rollDeg); turning LEFT banks LEFT (-rollDeg)
        val maxTurnBank = if (boat.hullType == BoatHullType.HYDROPLANE) 14f else 22f
        val turnBankDeg = rudderAngle * turnSpeedFactor * maxTurnBank

        val planingTrimDeg = when {
            boostActive -> 6.8f
            throttleHeld -> 2.8f + planingSpeedRatio.coerceIn(0f, 1f) * 2.4f
            brakeHeld && forwardSpeedMs > 3f -> -4.2f
            else -> planingSpeedRatio.coerceIn(0f, 1f) * 1.2f
        } + (if (isAirborne) (velY * 1.6f).coerceIn(-12f, 14f) else 0f)

        val targetRoll = (turnBankDeg + waveRollDeg).coerceIn(-32f, 32f)
        val targetPitch = (planingTrimDeg + wavePitchDeg).coerceIn(-24f, 26f)

        val rollSmooth = 1f - exp(-(6.5f + boat.waterStability * 3.5f) * safeDt)
        val pitchSmooth = 1f - exp(-(6.0f + boat.waterStability * 3.0f) * safeDt)
        rollDeg += (targetRoll - rollDeg) * rollSmooth
        pitchDeg += (targetPitch - pitchDeg) * pitchSmooth
    }

    private fun resolveIslandCollisions(islands: List<BoatIsland>) {
        val boatBox = VehicleBounds.forBoat(boat)
        val boatRadius = max(1.2f, boatBox.halfWidth + 0.35f)
        for (i in islands.indices) {
            val isl = islands[i]
            if (isl.isHarbourDock) {
                val ex = isl.halfWidthM + boatRadius
                val ez = isl.halfLengthM + boatRadius
                val dx = posX - isl.x
                val dz = posZ - isl.z
                if (abs(dx) < ex && abs(dz) < ez) {
                    val penX = ex - abs(dx)
                    val penZ = ez - abs(dz)
                    val nx: Float
                    val nz: Float
                    val pen: Float
                    if (penX < penZ) {
                        nx = if (dx >= 0f) 1f else -1f
                        nz = 0f
                        pen = penX
                    } else {
                        nx = 0f
                        nz = if (dz >= 0f) 1f else -1f
                        pen = penZ
                    }
                    applyBounceOut(nx, nz, pen)
                }
            } else {
                val safeR = isl.radiusM + boatRadius
                val dx = posX - isl.x
                val dz = posZ - isl.z
                val distSq = dx * dx + dz * dz
                if (distSq < safeR * safeR) {
                    val dist = sqrt(distSq).coerceAtLeast(0.01f)
                    val nx = dx / dist
                    val nz = dz / dist
                    applyBounceOut(nx, nz, safeR - dist)
                }
            }
        }
    }

    private fun applyBounceOut(nx: Float, nz: Float, penetration: Float) {
        posX += nx * (penetration + 0.15f)
        posZ += nz * (penetration + 0.15f)
        val vDotN = velX * nx + velZ * nz
        if (vDotN < 0f) {
            val impactSpeed = -vDotN
            // Reflect inward normal component and preserve tangential slide
            velX -= nx * vDotN * 1.38f
            velZ -= nz * vDotN * 1.38f
            velX *= 0.84f
            velZ *= 0.84f
            if (collisionCooldownSec <= 0f && impactSpeed > 3.5f) {
                val severity = (impactSpeed / 32f).coerceIn(0.12f, 1.0f)
                lastObstacleImpact = severity
                collisionCooldownSec = 0.45f
                integrityPercent = (integrityPercent - severity * 14f).coerceAtLeast(18f)
            }
        }
    }

    companion object {
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()

        fun wrapAngleRad(angle: Float): Float {
            var a = angle % (2f * PI.toFloat())
            if (a > PI.toFloat()) a -= 2f * PI.toFloat()
            if (a < -PI.toFloat()) a += 2f * PI.toFloat()
            return a
        }
    }
}
