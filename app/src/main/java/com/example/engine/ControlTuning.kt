package com.example.engine

import kotlin.math.abs
import kotlin.math.exp

/**
 * Pure, zero-allocation input shaping and steering rack dynamics shared across
 * Racing, Solo Stunt, and Solo Flight.
 *
 * Ensures:
 * - Precision around neutral center (adjustable non-linear response curve)
 * - Smooth ramp-up from 0 to full lock (never snaps instantaneously)
 * - Steering authority that drops smoothly as speed rises so fast cars stay planted
 * - Natural, crisp self-centering return when input is released
 */
object ControlShaping {

    /**
     * Applies deadzone, sensitivity gain, and linear-to-cubic progressive curve shaping.
     * Preserves 0 -> 0 and +/-1 -> +/-1 boundaries cleanly.
     */
    fun shapeAxis(
        raw: Float,
        sensitivity: Float = 1.0f,
        responseCurve: Float = 0.35f,
        deadzone: Float = 0.015f
    ): Float {
        if (raw.isNaN() || raw.isInfinite()) return 0f
        val mag = abs(raw)
        if (mag <= deadzone) return 0f

        val dzNorm = ((mag - deadzone) / (1f - deadzone).coerceAtLeast(0.1f)).coerceIn(0f, 1f)
        val sens = sensitivity.coerceIn(0.4f, 2.5f)
        val scaled = (dzNorm * sens).coerceIn(0f, 1f)
        val c = responseCurve.coerceIn(0f, 1f)
        val shaped = scaled * (1f - c) + (scaled * scaled * scaled) * c
        return if (raw >= 0f) shaped else -shaped
    }

    /**
     * Speed-dependent steering sensitivity multiplier.
     * Returns ~1.0 at low speed and falls smoothly toward [highSpeedFloor] at top speed.
     * This removes high-speed twitch without weakening low-speed manoeuvring.
     */
    fun speedSensitivityScale(
        speedKmh: Float,
        fullSpeedKmh: Float = 300f,
        highSpeedFloor: Float = 0.78f
    ): Float {
        if (speedKmh.isNaN() || speedKmh <= 0f) return 1f
        val speedNorm = (speedKmh / fullSpeedKmh.coerceAtLeast(60f)).coerceIn(0f, 1.35f)
        val eased = speedNorm * speedNorm * (3f - 2f * speedNorm)
        val floor = highSpeedFloor.coerceIn(0.35f, 1f)
        return 1f - (1f - floor) * eased
    }

    /**
     * Convenience steering shaping that combines [shapeAxis] with [speedSensitivityScale].
     * Used by racing, stunt and flight control callers.
     */
    fun shapeSteering(
        raw: Float,
        sensitivity: Float,
        responseCurve: Float,
        deadzone: Float,
        speedKmh: Float
    ): Float {
        val speedScaledSensitivity = sensitivity.coerceIn(0.4f, 2.5f) * speedSensitivityScale(speedKmh)
        return shapeAxis(raw, speedScaledSensitivity, responseCurve, deadzone)
    }

    /**
     * Smoothly updates a physical steering rack angle toward [targetInput] in [-1f, 1f].
     * - Turn-in ramps smoothly and gets calmer as speed rises.
     * - Counter-steer reversal is faster than turn-in so slides are easy to catch.
     * - Releasing input returns the rack to centre cleanly without a hard snap.
     */
    fun stepSteeringRack(
        current: Float,
        targetInput: Float,
        dt: Float,
        speedKmh: Float,
        turnInSpeedFactor: Float = 1.0f,
        isAnalogDirect: Boolean = false
    ): Float {
        val safeDt = dt.coerceIn(0.001f, 0.05f)
        val target = targetInput.coerceIn(-1f, 1f)
        val speedNorm = (speedKmh / 300f).coerceIn(0f, 1.25f)
        val highSpeedCalm = 1f - speedNorm * speedNorm.coerceAtMost(1f) * 0.18f

        val rate = when {
            // Releasing steering: crisp self-centering, slightly gentler at speed
            abs(target) < 0.03f -> 20.0f - 2.0f * speedNorm
            // Active counter-steer across center: immediate reversal
            current * target < -0.02f -> 24.0f
            // Analog wheel/tilt already moves smoothly; quick direct connection
            isAnalogDirect -> 26.0f * (0.80f + 0.20f * highSpeedCalm)
            // Discrete buttons: smooth turn-in with speed-dependent authority
            else -> 17.0f * turnInSpeedFactor.coerceIn(0.78f, 1.3f) * highSpeedCalm
        }

        val alpha = 1f - exp(-rate.coerceAtLeast(4f) * safeDt)
        val next = current + (target - current) * alpha
        return if (abs(target) < 0.02f && abs(next) < 0.015f) 0f else next.coerceIn(-1f, 1f)
    }
}
