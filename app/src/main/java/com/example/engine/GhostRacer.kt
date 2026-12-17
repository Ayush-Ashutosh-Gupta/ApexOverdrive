package com.example.engine

import com.example.model.Vehicle
import com.example.model.VehicleCatalog
import kotlin.math.abs

data class GhostFrame(
    val timeMs: Long,
    val trackZ: Float,
    val lateralX: Float,
    val steer: Float,
    val speedKmh: Float,
    val isBraking: Boolean,
    val isNitro: Boolean
)

data class GhostReplay(
    val trackId: String,
    val vehicleId: String,
    val totalLapTimeMs: Long,
    val frames: List<GhostFrame>
) {
    val vehicle: Vehicle
        get() = VehicleCatalog.getVehicleById(vehicleId)

    fun serialize(): String {
        val sb = StringBuilder()
        sb.append(trackId).append(';')
        sb.append(vehicleId).append(';')
        sb.append(totalLapTimeMs).append(';')

        for (i in frames.indices) {
            val f = frames[i]
            val flags = (if (f.isBraking) 1 else 0) or (if (f.isNitro) 2 else 0)
            sb.append(f.timeMs).append(',')
                .append(String.format(java.util.Locale.US, "%.1f", f.trackZ)).append(',')
                .append(String.format(java.util.Locale.US, "%.2f", f.lateralX)).append(',')
                .append(String.format(java.util.Locale.US, "%.2f", f.steer)).append(',')
                .append(f.speedKmh.toInt()).append(',')
                .append(flags)
            if (i < frames.size - 1) {
                sb.append('|')
            }
        }
        return sb.toString()
    }

    companion object {
        fun deserialize(data: String?): GhostReplay? {
            if (data.isNullOrBlank()) return null
            try {
                val parts = data.split(';')
                if (parts.size < 4) return null
                val trackId = parts[0]
                val vehicleId = parts[1]
                val totalTime = parts[2].toLongOrNull() ?: return null
                val framesStr = parts[3]

                val frameTokens = framesStr.split('|')
                val frames = ArrayList<GhostFrame>(frameTokens.size)

                for (token in frameTokens) {
                    val fields = token.split(',')
                    if (fields.size >= 6) {
                        val t = fields[0].toLongOrNull() ?: continue
                        val z = fields[1].toFloatOrNull() ?: continue
                        val x = fields[2].toFloatOrNull() ?: continue
                        val st = fields[3].toFloatOrNull() ?: continue
                        val sp = fields[4].toFloatOrNull() ?: continue
                        val flags = fields[5].toIntOrNull() ?: 0
                        val isBraking = (flags and 1) != 0
                        val isNitro = (flags and 2) != 0
                        frames.add(GhostFrame(t, z, x, st, sp, isBraking, isNitro))
                    }
                }

                if (frames.isEmpty()) return null
                return GhostReplay(trackId, vehicleId, totalTime, frames)
            } catch (e: Exception) {
                return null
            }
        }
    }
}

class GhostRecorder(
    val trackId: String,
    val vehicleId: String
) {
    private val recordedFrames = ArrayList<GhostFrame>(500)
    private var lastRecordedTime = -1L
    private val sampleIntervalMs = 90L // ~11 samples per second

    fun onLapStart() {
        recordedFrames.clear()
        lastRecordedTime = -1L
    }

    fun recordFrame(
        timeMs: Long,
        trackZ: Float,
        lateralX: Float,
        steer: Float,
        speedKmh: Float,
        isBraking: Boolean,
        isNitro: Boolean
    ) {
        if (timeMs - lastRecordedTime >= sampleIntervalMs || lastRecordedTime < 0) {
            lastRecordedTime = timeMs
            recordedFrames.add(
                GhostFrame(
                    timeMs = timeMs,
                    trackZ = trackZ,
                    lateralX = lateralX,
                    steer = steer,
                    speedKmh = speedKmh,
                    isBraking = isBraking,
                    isNitro = isNitro
                )
            )
        }
    }

    fun finishLap(totalLapTimeMs: Long): GhostReplay? {
        if (recordedFrames.size < 5) return null
        return GhostReplay(
            trackId = trackId,
            vehicleId = vehicleId,
            totalLapTimeMs = totalLapTimeMs,
            frames = ArrayList(recordedFrames)
        )
    }
}

class GhostPlayback(
    val replay: GhostReplay
) {
    var currentZ: Float = 0f
        private set
    var currentX: Float = 0f
        private set
    var currentSteer: Float = 0f
        private set
    var currentSpeedKmh: Float = 0f
        private set
    var isBraking: Boolean = false
        private set
    var isNitro: Boolean = false
        private set

    val vehicle: Vehicle get() = replay.vehicle

    fun update(lapTimeMs: Long) {
        val frames = replay.frames
        if (frames.isEmpty()) return

        if (lapTimeMs <= frames.first().timeMs) {
            val f = frames.first()
            currentZ = f.trackZ
            currentX = f.lateralX
            currentSteer = f.steer
            currentSpeedKmh = f.speedKmh
            isBraking = f.isBraking
            isNitro = f.isNitro
            return
        }

        if (lapTimeMs >= frames.last().timeMs) {
            val f = frames.last()
            currentZ = f.trackZ
            currentX = f.lateralX
            currentSteer = f.steer
            currentSpeedKmh = f.speedKmh
            isBraking = f.isBraking
            isNitro = f.isNitro
            return
        }

        // Fast search for bounding interval
        var low = 0
        var high = frames.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (frames[mid].timeMs < lapTimeMs) {
                low = mid + 1
            } else {
                high = mid - 1
            }
        }

        val i0 = (low - 1).coerceIn(0, frames.size - 2)
        val i1 = i0 + 1
        val f0 = frames[i0]
        val f1 = frames[i1]

        val tRange = (f1.timeMs - f0.timeMs).toFloat().coerceAtLeast(1f)
        val alpha = ((lapTimeMs - f0.timeMs) / tRange).coerceIn(0f, 1f)

        currentZ = f0.trackZ + (f1.trackZ - f0.trackZ) * alpha
        currentX = f0.lateralX + (f1.lateralX - f0.lateralX) * alpha
        currentSteer = f0.steer + (f1.steer - f0.steer) * alpha
        currentSpeedKmh = f0.speedKmh + (f1.speedKmh - f0.speedKmh) * alpha
        isBraking = if (alpha > 0.5f) f1.isBraking else f0.isBraking
        isNitro = if (alpha > 0.5f) f1.isNitro else f0.isNitro
    }

    /**
     * Calculates distance ahead/behind the player:
     * positive means ghost is ahead of player, negative means player is ahead of ghost.
     */
    fun calculateDeltaMeters(playerZ: Float, trackLength: Float): Float {
        var diff = currentZ - playerZ
        // Handle track wrap-around
        if (diff > trackLength * 0.5f) diff -= trackLength
        if (diff < -trackLength * 0.5f) diff += trackLength
        return diff * 0.1f // convert world units to meters
    }
}
