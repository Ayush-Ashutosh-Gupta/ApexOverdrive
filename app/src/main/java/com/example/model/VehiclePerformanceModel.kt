package com.example.model

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Single source of truth for vehicle physical properties, drivetrain curves,
 * aerodynamics, braking capacity, cornering agility, and nitro tank behavior.
 *
 * Consumed identically by [com.example.engine.PhysicsEngine],
 * [com.example.engine.RacingGameWorld], and Garage UI telemetry so displayed
 * stats match actual on-track behavior.
 */
data class VehiclePerformanceProfile(
    val vehicleId: String,
    val styleLabel: String,
    val roleSummary: String,
    // Physical constants
    val massKg: Float,
    val collisionScaledMass: Float,
    val dragCoeff: Float,
    val downforceCoeff: Float,
    val mechanicalGrip: Float,
    val corneringAgility: Float,
    val rollOrLeanLimitDeg: Float,
    val driftGripRetention: Float,
    // Powertrain & braking parameters fed directly into PhysicsEngine
    val effectiveTopSpeedKmh: Float,
    val peakAccelPower: Float,
    val brakingDecelKmhPerSec: Float,
    // Nitro parameters
    val nitroExtraSpeedKmh: Float,
    val nitroAccelMultiplier: Float,
    val nitroDurationSec: Float,
    val nitroDrainPerSec: Float,
    val nitroRechargePerSec: Float,
    // Normalized [0, 1] Garage spec bars derived from effective physics
    val topSpeedScore: Float,
    val accelerationScore: Float,
    val handlingScore: Float,
    val brakingScore: Float,
    val nitroScore: Float,
    // Deterministic track-matched benchmark readouts (flat dry asphalt)
    val estZeroTo100Sec: Float,
    val estZeroTo200Sec: Float,
    val estMeasuredTopSpeedKmh: Float,
    val estBrake100To0Meters: Float,
    val estBrake200To0Meters: Float
)

object VehiclePerformanceModel {

    private const val CAR_REF_MASS_KG = 1340f
    private const val BIKE_REF_MASS_KG = 200f
    const val AERO_DRAG_SCALE = 0.0155f

    private val profileCache = ConcurrentHashMap<String, VehiclePerformanceProfile>()

    fun forVehicle(vehicle: Vehicle): VehiclePerformanceProfile {
        val cacheKey = "${vehicle.id}:${vehicle.topSpeedKmh}:${vehicle.acceleration}:${vehicle.handling}:${vehicle.braking}:${vehicle.nitroBoost}"
        profileCache[cacheKey]?.let { return it }
        val built = computeProfile(vehicle)
        profileCache[cacheKey] = built
        return built
    }

    private fun computeProfile(v: Vehicle): VehiclePerformanceProfile {
        // 1. Style base physical envelopes
        val baseMassKg = when (v.style) {
            VehicleStyle.HYPERCAR -> 1240f
            VehicleStyle.SUPERCAR -> 1320f
            VehicleStyle.SPEEDSTER -> 1180f
            VehicleStyle.COUPE -> 1420f
            VehicleStyle.MUSCLE -> 1610f
            VehicleStyle.MOTOGP -> 158f
            VehicleStyle.SUPERBIKE -> 192f
            VehicleStyle.STREETFIGHTER -> 204f
            VehicleStyle.LIGHTCYCLE -> 212f
            VehicleStyle.CHOPPER -> 308f
        }
        // Per-vehicle weight trim tuning (e.g. lightweight variants shave mass)
        val massTrim = 1.0f - (v.handling - 0.85f) * 0.14f + (v.topSpeedKmh - 285f) * 0.0005f
        val massKg = (baseMassKg * massTrim).coerceIn(
            if (v.type == VehicleType.CAR) 1110f else 152f,
            if (v.type == VehicleType.CAR) 1680f else 325f
        )

        val collisionScaledMass = if (v.type == VehicleType.CAR) {
            (massKg / 1000f).coerceIn(1.1f, 1.72f)
        } else {
            (massKg / 300f).coerceIn(0.52f, 1.08f)
        }

        val dragCoeff = when (v.style) {
            VehicleStyle.HYPERCAR -> 0.27f
            VehicleStyle.MOTOGP -> 0.28f
            VehicleStyle.LIGHTCYCLE -> 0.29f
            VehicleStyle.SUPERCAR -> 0.30f
            VehicleStyle.COUPE -> 0.32f
            VehicleStyle.SUPERBIKE -> 0.32f
            VehicleStyle.SPEEDSTER -> 0.35f
            VehicleStyle.STREETFIGHTER -> 0.37f
            VehicleStyle.MUSCLE -> 0.40f
            VehicleStyle.CHOPPER -> 0.42f
        }

        val downforceCoeff = when (v.style) {
            VehicleStyle.HYPERCAR -> 0.94f
            VehicleStyle.SUPERCAR -> 0.78f
            VehicleStyle.COUPE -> 0.62f
            VehicleStyle.SPEEDSTER -> 0.56f
            VehicleStyle.LIGHTCYCLE -> 0.52f
            VehicleStyle.MOTOGP -> 0.46f
            VehicleStyle.MUSCLE -> 0.44f
            VehicleStyle.SUPERBIKE -> 0.36f
            VehicleStyle.STREETFIGHTER -> 0.28f
            VehicleStyle.CHOPPER -> 0.18f
        }

        val driftGripRetention = when (v.style) {
            VehicleStyle.MUSCLE, VehicleStyle.CHOPPER -> 0.43f
            VehicleStyle.SPEEDSTER, VehicleStyle.STREETFIGHTER -> 0.52f
            VehicleStyle.HYPERCAR, VehicleStyle.MOTOGP, VehicleStyle.LIGHTCYCLE -> 0.63f
            else -> 0.55f
        }

        val corneringAgility = when (v.style) {
            VehicleStyle.MOTOGP -> 1.24f
            VehicleStyle.SUPERBIKE -> 1.16f
            VehicleStyle.HYPERCAR -> 1.18f
            VehicleStyle.STREETFIGHTER -> 1.12f
            VehicleStyle.LIGHTCYCLE -> 1.10f
            VehicleStyle.SUPERCAR -> 1.06f
            VehicleStyle.SPEEDSTER -> 1.04f
            VehicleStyle.COUPE -> 0.96f
            VehicleStyle.MUSCLE -> 0.88f
            VehicleStyle.CHOPPER -> 0.82f
        }

        val rollOrLeanLimitDeg = when (v.style) {
            VehicleStyle.MOTOGP -> 46f
            VehicleStyle.SUPERBIKE -> 44f
            VehicleStyle.STREETFIGHTER -> 40f
            VehicleStyle.LIGHTCYCLE -> 38f
            VehicleStyle.CHOPPER -> 27f
            VehicleStyle.HYPERCAR -> 4.6f
            VehicleStyle.SUPERCAR -> 5.8f
            VehicleStyle.SPEEDSTER -> 6.6f
            VehicleStyle.COUPE -> 7.2f
            VehicleStyle.MUSCLE -> 8.2f
        }

        // Mass influences real launch acceleration and braking deceleration
        val refMass = if (v.type == VehicleType.CAR) CAR_REF_MASS_KG else BIKE_REF_MASS_KG
        val massAccelBonus = sqrt(refMass / massKg).coerceIn(0.84f, 1.14f)
        val massBrakeFactor = (refMass / massKg).powClamped(0.32f, 0.85f, 1.12f)

        val styleLaunchTorque = when (v.style) {
            VehicleStyle.HYPERCAR, VehicleStyle.LIGHTCYCLE -> 1.10f
            VehicleStyle.STREETFIGHTER, VehicleStyle.MUSCLE -> 1.08f
            VehicleStyle.SUPERBIKE, VehicleStyle.MOTOGP -> 1.05f
            VehicleStyle.SUPERCAR, VehicleStyle.SPEEDSTER -> 1.02f
            VehicleStyle.COUPE -> 0.98f
            VehicleStyle.CHOPPER -> 0.94f
        }

        val styleTopSpeedAeroBonus = when (v.style) {
            VehicleStyle.COUPE -> 1.015f
            VehicleStyle.HYPERCAR -> 1.010f
            VehicleStyle.SUPERCAR -> 1.005f
            VehicleStyle.MOTOGP, VehicleStyle.LIGHTCYCLE -> 1.010f
            VehicleStyle.CHOPPER -> 0.985f
            else -> 1.0f
        }
        val effectiveTopSpeedKmh = (v.topSpeedKmh * styleTopSpeedAeroBonus).coerceIn(220f, 345f)

        // Ensure peakAccelPower comfortably overcomes aero drag at effectiveTopSpeedKmh
        // while preserving genuine low-end launch variance driven by mass & acceleration stat.
        val vmaxMs = effectiveTopSpeedKmh / 3.6f
        val dragAtVmax = 0.5f * 1.225f * (vmaxMs * vmaxMs) * dragCoeff * AERO_DRAG_SCALE
        val baseAccelPower = 46f * v.acceleration * styleLaunchTorque * massAccelBonus
        val minTopOutPower = (dragAtVmax + 8f) / 0.72f
        val peakAccelPower = max(baseAccelPower, minTopOutPower)

        val brakingDecelKmhPerSec = (192f * v.braking * massBrakeFactor).coerceIn(115f, 240f)
        val mechanicalGrip = (v.handling * 2.26f * (0.92f + (corneringAgility - 1f) * 0.35f)).coerceIn(1.25f, 2.65f)

        // Nitro tuning: distinct extra Vmax, thrust multiplier, and tank burn duration!
        val styleNitroDurBonus = when (v.style) {
            VehicleStyle.SPEEDSTER -> 1.18f
            VehicleStyle.STREETFIGHTER -> 1.14f
            VehicleStyle.LIGHTCYCLE -> 1.12f
            VehicleStyle.COUPE -> 1.06f
            VehicleStyle.CHOPPER -> 1.08f
            VehicleStyle.SUPERCAR, VehicleStyle.SUPERBIKE -> 1.00f
            VehicleStyle.HYPERCAR, VehicleStyle.MOTOGP -> 0.96f
            VehicleStyle.MUSCLE -> 0.94f
        }
        val nitroDurationSec = ((2.9f + 1.9f * v.nitroBoost) * styleNitroDurBonus).coerceIn(3.2f, 5.8f)
        val nitroDrainPerSec = 100f / nitroDurationSec
        val nitroRechargePerSec = (5.4f + 4.8f * v.nitroBoost).coerceIn(6.5f, 12.0f)
        val nitroExtraSpeedKmh = (28f + 22f * v.nitroBoost).coerceIn(32f, 54f)
        val nitroAccelMultiplier = (1.62f + 0.50f * v.nitroBoost).coerceIn(1.75f, 2.22f)

        // Run deterministic flat-road benchmark checks matching PhysicsEngine longitudinal equations
        val (t100, t200, vmaxReached) = measureFlatAccelBenchmarks(
            effectiveTopSpeedKmh = effectiveTopSpeedKmh,
            peakAccelPower = peakAccelPower,
            dragCoeff = dragCoeff
        )
        val brake100 = measureBrakeDistanceMeters(100f, brakingDecelKmhPerSec, dragCoeff)
        val brake200 = measureBrakeDistanceMeters(200f, brakingDecelKmhPerSec, dragCoeff)

        val roleSummary = when (v.style) {
            VehicleStyle.HYPERCAR -> "High-downforce aero prototype"
            VehicleStyle.SUPERCAR -> "Balanced mid-engine track car"
            VehicleStyle.COUPE -> "Low-drag top-end grand tourer"
            VehicleStyle.SPEEDSTER -> "Lightweight open-top drift roadster"
            VehicleStyle.MUSCLE -> "High-torque heavy V8 cruiser"
            VehicleStyle.SUPERBIKE -> "Agile full-fairing apex carver"
            VehicleStyle.MOTOGP -> "Featherweight GP cornering prototype"
            VehicleStyle.STREETFIGHTER -> "Punchy midrange naked machine"
            VehicleStyle.CHOPPER -> "Raked long-wheelbase chrome cruiser"
            VehicleStyle.LIGHTCYCLE -> "High-acceleration aero lightcycle"
        }

        // Calibrate normalized UI bars cleanly against the effective physical performance envelope
        val topSpeedScore = ((effectiveTopSpeedKmh - 210f) / 130f).coerceIn(0.38f, 1f)
        val accelerationScore = (1f - ((t100 - 1.85f) / 1.85f)).coerceIn(0.42f, 1f)
        val handlingScore = ((mechanicalGrip * corneringAgility - 1.35f) / 1.55f).coerceIn(0.40f, 1f)
        val brakingScore = ((brakingDecelKmhPerSec - 120f) / 100f).coerceIn(0.42f, 1f)
        val nitroScore = (((nitroExtraSpeedKmh / 54f) * 0.55f) + ((nitroDurationSec / 5.8f) * 0.45f)).coerceIn(0.45f, 1f)

        return VehiclePerformanceProfile(
            vehicleId = v.id,
            styleLabel = v.style.name.replace('_', ' '),
            roleSummary = roleSummary,
            massKg = massKg,
            collisionScaledMass = collisionScaledMass,
            dragCoeff = dragCoeff,
            downforceCoeff = downforceCoeff,
            mechanicalGrip = mechanicalGrip,
            corneringAgility = corneringAgility,
            rollOrLeanLimitDeg = rollOrLeanLimitDeg,
            driftGripRetention = driftGripRetention,
            effectiveTopSpeedKmh = effectiveTopSpeedKmh,
            peakAccelPower = peakAccelPower,
            brakingDecelKmhPerSec = brakingDecelKmhPerSec,
            nitroExtraSpeedKmh = nitroExtraSpeedKmh,
            nitroAccelMultiplier = nitroAccelMultiplier,
            nitroDurationSec = nitroDurationSec,
            nitroDrainPerSec = nitroDrainPerSec,
            nitroRechargePerSec = nitroRechargePerSec,
            topSpeedScore = topSpeedScore,
            accelerationScore = accelerationScore,
            handlingScore = handlingScore,
            brakingScore = brakingScore,
            nitroScore = nitroScore,
            estZeroTo100Sec = t100,
            estZeroTo200Sec = t200,
            estMeasuredTopSpeedKmh = vmaxReached,
            estBrake100To0Meters = brake100,
            estBrake200To0Meters = brake200
        )
    }

    private fun Float.powClamped(exp: Float, lo: Float, hi: Float): Float {
        return Math.pow(this.toDouble(), exp.toDouble()).toFloat().coerceIn(lo, hi)
    }

    /**
     * Exact 60Hz integration of longitudinal PhysicsEngine equation on flat dry asphalt
     * without Nitro, validating 0-100 km/h, 0-200 km/h, and real achievable Vmax.
     */
    fun measureFlatAccelBenchmarks(
        effectiveTopSpeedKmh: Float,
        peakAccelPower: Float,
        dragCoeff: Float
    ): Triple<Float, Float, Float> {
        val dt = 1f / 60f
        var v = 0f
        var t = 0f
        var t100 = -1f
        var t200 = -1f
        var peakV = 0f

        for (step in 1..2400) { // up to 40s
            t = step * dt
            val vMs = v / 3.6f
            val aeroDrag = 0.5f * 1.225f * (vMs * vMs) * dragCoeff * AERO_DRAG_SCALE
            if (v < effectiveTopSpeedKmh) {
                val speedRatio = (v / effectiveTopSpeedKmh).coerceIn(0f, 1f)
                val torqueCurve = 1.20f - (speedRatio * 0.46f)
                val netAccel = (peakAccelPower * torqueCurve) - aeroDrag
                v = min(effectiveTopSpeedKmh, max(0f, v + netAccel * dt))
            }
            if (v > peakV) peakV = v
            if (t100 < 0f && v >= 100f) t100 = t
            if (t200 < 0f && v >= 200f) t200 = t
        }
        return Triple(
            if (t100 > 0f) t100 else 10f,
            if (t200 > 0f) t200 else 20f,
            peakV
        )
    }

    fun measureBrakeDistanceMeters(
        startKmh: Float,
        brakingDecelKmhPerSec: Float,
        dragCoeff: Float
    ): Float {
        val dt = 1f / 60f
        var v = startKmh
        var distM = 0f
        for (step in 1..1200) {
            if (v <= 0.1f) break
            val vMs = v / 3.6f
            distM += vMs * dt
            val aeroDrag = 0.5f * 1.225f * (vMs * vMs) * dragCoeff * AERO_DRAG_SCALE
            v = max(0f, v - (brakingDecelKmhPerSec + aeroDrag) * dt)
        }
        return distM
    }
}
