package com.example.engine.boat

import com.example.model.BoatWaveConfig
import kotlin.math.cos
import kotlin.math.sin

/**
 * Reusable zero-allocation output container for wave surface queries.
 */
class WaveSample {
    var heightY: Float = 0f
    var slopeX: Float = 0f // dh/dx
    var slopeZ: Float = 0f // dh/dz
    var crestRatio: Float = 0f
}

/**
 * Alloc-free analytical 3-component ocean wave field shared identically between
 * [BoatPhysicsEngine] CPU buoyancy and the GPU `OceanProgram` vertex shader.
 */
class OceanWaveField(val config: BoatWaveConfig) {

    fun sampleHeight(x: Float, z: Float, timeSec: Float): Float {
        val p1 = x * config.freq1X + z * config.freq1Z + timeSec * config.speed1
        val p2 = x * config.freq2X + z * config.freq2Z - timeSec * config.speed2
        val p3 = x * config.freq3X + z * config.freq3Z + timeSec * config.speed3
        return config.amp1 * sin(p1) + config.amp2 * cos(p2) + config.amp3 * sin(p3)
    }

    fun sampleWave(x: Float, z: Float, timeSec: Float, out: WaveSample) {
        val p1 = x * config.freq1X + z * config.freq1Z + timeSec * config.speed1
        val p2 = x * config.freq2X + z * config.freq2Z - timeSec * config.speed2
        val p3 = x * config.freq3X + z * config.freq3Z + timeSec * config.speed3

        val s1 = sin(p1); val c1 = cos(p1)
        val c2 = cos(p2); val s2 = sin(p2)
        val s3 = sin(p3); val c3 = cos(p3)

        val h = config.amp1 * s1 + config.amp2 * c2 + config.amp3 * s3
        out.heightY = h
        out.slopeX = config.amp1 * config.freq1X * c1 -
            config.amp2 * config.freq2X * s2 +
            config.amp3 * config.freq3X * c3
        out.slopeZ = config.amp1 * config.freq1Z * c1 -
            config.amp2 * config.freq2Z * s2 +
            config.amp3 * config.freq3Z * c3

        val maxAmp = (config.amp1 + config.amp2 + config.amp3).coerceAtLeast(0.1f)
        out.crestRatio = ((h / maxAmp) * 0.5f + 0.5f).coerceIn(0f, 1f)
    }
}
