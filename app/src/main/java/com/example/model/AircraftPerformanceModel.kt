package com.example.model

import kotlin.math.ln

data class AircraftPerformanceProfile(
    val aircraft: Aircraft,
    val thrustAccelMs2: Float,
    val wingLoadingKgM2: Float,
    val liftCoeffMax: Float,
    val dragCoeff: Float,
    val pitchAgilityDegPerSec: Float,
    val rollAgilityDegPerSec: Float,
    val yawAgilityDegPerSec: Float,
    val massKg: Float,
    val inertiaFactor: Float,
    val stallSpeedKmh: Float,
    val takeoffSpeedKmh: Float,
    val landingSpeedKmh: Float,
    val minRunwayLengthM: Float,
    val turnRadiusFactor: Float,
    // Normalized 0..1 UI telemetry metrics
    val speedScore: Float,
    val agilityScore: Float,
    val climbScore: Float,
    val stolScore: Float,
    val stabilityScore: Float,
    val handlingSummary: String
)

/**
 * Single source of truth for flight physics parameters and Garage UI telemetry.
 * Strictly separates nimble aerobatics / jets from heavy inertia passenger airliners & cargo lifters.
 */
object AircraftPerformanceModel {
    private val cache = HashMap<String, AircraftPerformanceProfile>(16)

    fun forAircraft(aircraft: Aircraft): AircraftPerformanceProfile {
        return cache.getOrPut(aircraft.id) { compute(aircraft) }
    }

    private fun compute(aircraft: Aircraft): AircraftPerformanceProfile {
        // Log-scaled inertia factor so a 310t quadjet feels genuinely heavy vs 640kg aerobat
        val massRatio = (aircraft.massKg / 640f).coerceAtLeast(1f)
        val inertiaFactor = (1.0f + ln(massRatio) * 0.48f).coerceIn(1.0f, 3.95f)

        val estWingAreaM2 = when (aircraft.category) {
            AircraftCategory.AEROBATIC_LIGHT -> (aircraft.wingspanM * 1.45f).coerceAtLeast(9.5f)
            AircraftCategory.TURBOPROP_BIZJET -> (aircraft.wingspanM * 2.25f).coerceAtLeast(22f)
            AircraftCategory.NON_COMBAT_JET -> (aircraft.wingspanM * 2.85f).coerceAtLeast(24f)
            AircraftCategory.PASSENGER_CARGO -> (aircraft.wingspanM * 6.45f).coerceAtLeast(85f)
        }
        val wingLoading = (aircraft.massKg / estWingAreaM2).coerceIn(45f, 760f)

        val dragCoeff = when (aircraft.category) {
            AircraftCategory.AEROBATIC_LIGHT -> if (aircraft.style == AircraftAirframeStyle.OPEN_BIPLANE) 0.044f else 0.032f
            AircraftCategory.TURBOPROP_BIZJET -> if (aircraft.isPropeller) 0.030f else 0.024f
            AircraftCategory.NON_COMBAT_JET -> 0.021f
            AircraftCategory.PASSENGER_CARGO -> 0.027f
        }

        val thrustAccelMs2 = when (aircraft.category) {
            AircraftCategory.AEROBATIC_LIGHT -> 9.2f + aircraft.climbRating * 3.8f
            AircraftCategory.TURBOPROP_BIZJET -> 7.6f + aircraft.climbRating * 4.4f
            AircraftCategory.NON_COMBAT_JET -> 13.5f + aircraft.climbRating * 7.5f
            AircraftCategory.PASSENGER_CARGO -> 4.8f + aircraft.climbRating * 3.0f
        }

        val pitchAgility = (22f + aircraft.agilityRating * 68f) / (0.65f + inertiaFactor * 0.35f)
        val rollAgility = (28f + aircraft.agilityRating * 145f) / (0.60f + inertiaFactor * 0.42f)
        val yawAgility = (14f + aircraft.agilityRating * 26f) / (0.70f + inertiaFactor * 0.30f)

        val liftCoeffMax = when (aircraft.category) {
            AircraftCategory.AEROBATIC_LIGHT -> 1.58f
            AircraftCategory.TURBOPROP_BIZJET -> 1.48f
            AircraftCategory.NON_COMBAT_JET -> 1.38f
            AircraftCategory.PASSENGER_CARGO -> 1.65f // high-lift multi-slotted Fowler flaps
        }

        val turnRadiusFactor = (0.7f + inertiaFactor * 0.65f).coerceIn(0.8f, 3.4f)

        val speedScore = (aircraft.maxSpeedKmh / 1550f).coerceIn(0.16f, 1f)
        val agilityScore = aircraft.agilityRating.coerceIn(0.15f, 1f)
        val climbScore = aircraft.climbRating.coerceIn(0.15f, 1f)
        val stolScore = (1f - (aircraft.minRunwayM - 120f) / 1450f).coerceIn(0.08f, 1f)
        val stabilityScore = aircraft.stabilityRating.coerceIn(0.2f, 1f)

        val handlingSummary = when (aircraft.category) {
            AircraftCategory.AEROBATIC_LIGHT ->
                if (aircraft.style == AircraftAirframeStyle.HIGH_WING_STOL) "Ultra-short takeoff • Canyon & precision landing ace"
                else "Crisp snap-rolls & loops • Rapid recovery"
            AircraftCategory.TURBOPROP_BIZJET ->
                if (aircraft.isPropeller) "High-torque turboprops • Smooth alpine approach"
                else "Fast climb & executive cruise • Balanced bank"
            AircraftCategory.NON_COMBAT_JET ->
                "High-Mach thrust • Razor roll rate • Canyon & air-race specialist"
            AircraftCategory.PASSENGER_CARGO ->
                "High-inertia airframe • Long runway & early flare required"
        }

        return AircraftPerformanceProfile(
            aircraft = aircraft,
            thrustAccelMs2 = thrustAccelMs2,
            wingLoadingKgM2 = wingLoading,
            liftCoeffMax = liftCoeffMax,
            dragCoeff = dragCoeff,
            pitchAgilityDegPerSec = pitchAgility.coerceIn(16f, 92f),
            rollAgilityDegPerSec = rollAgility.coerceIn(22f, 175f),
            yawAgilityDegPerSec = yawAgility.coerceIn(10f, 38f),
            massKg = aircraft.massKg,
            inertiaFactor = inertiaFactor,
            stallSpeedKmh = aircraft.stallSpeedKmh,
            takeoffSpeedKmh = aircraft.takeoffSpeedKmh,
            landingSpeedKmh = aircraft.takeoffSpeedKmh * 0.94f,
            minRunwayLengthM = aircraft.minRunwayM,
            turnRadiusFactor = turnRadiusFactor,
            speedScore = speedScore,
            agilityScore = agilityScore,
            climbScore = climbScore,
            stolScore = stolScore,
            stabilityScore = stabilityScore,
            handlingSummary = handlingSummary
        )
    }
}
