package com.example.engine

import kotlin.math.abs
import kotlin.math.exp

/**
 * Pure, zero-allocation input shaping and steering rack dynamics shared across
 * Racing, Solo Stunt, and Solo Flight.
 *
 * Ensures:
 * - Precision around neutral center (adjustable non-linear response curve)
 * - Immediate bite with smooth ramp-up (never snaps instantaneously from 0 -> 100% lock)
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
     * Smoothly updates a physical steering rack angle toward [targetInput] in [-1f, 1f]
     * with fast turn-in, faster counter-steer reversal, and crisp self-centering return.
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
        val highSpeedFilter = (1f - (speedKmh / 360f).coerceIn(0f, 0.36f))

        val baseRate = when {
            // Releasing steering: snappy, natural self-centering back to 0
            abs(target) < 0.03f -> 18.5f
            // Active counter-steer across center: crisp directional reversal
            current * target < -0.02f -> 24.0f
            // Continuous analog wheel/tilt already moves smoothly; near-1:1 direct connection
            isAnalogDirect -> 28.0f
            // Discrete buttons: immediate initial bite + smooth progression to full lock
            else -> 14.5f * turnInSpeedFactor.coerceIn(0.78f, 1.3f) * (0.82f + 0.18f * highSpeedFilter)
        }

        val alpha = 1f - exp(-baseRate * safeDt)
        val next = current + (target - current) * alpha
        return if (abs(target) < 0.02f && abs(next) < 0.015f) 0f else next.coerceIn(-1f, 1f)
    }
}
