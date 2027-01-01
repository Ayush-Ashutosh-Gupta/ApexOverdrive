package com.example.engine.gl

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.runtime.Immutable

enum class QualityProfile {
    PERFORMANCE,
    BALANCED,
    QUALITY
}

@Immutable
data class QualitySettings(
    val profile: QualityProfile,
    val maxChunkDrawDistMeters: Float,
    val vehicleLod1DistMeters: Float,
    val vehicleCullDistMeters: Float,
    val maxActiveParticles: Int,
    val particleEmitIntervalSec: Float,
    val shadowAllVehicles: Boolean,
    val specularScale: Float,
    val trackDetailLevel: Int
) {
    companion object {
        val FOR_PERFORMANCE = QualitySettings(
            profile = QualityProfile.PERFORMANCE,
            maxChunkDrawDistMeters = 285f,
            vehicleLod1DistMeters = 42f,
            vehicleCullDistMeters = 195f,
            maxActiveParticles = 64,
            particleEmitIntervalSec = 0.050f,
            shadowAllVehicles = false,
            specularScale = 0.55f,
            trackDetailLevel = 0
        )

        val FOR_BALANCED = QualitySettings(
            profile = QualityProfile.BALANCED,
            maxChunkDrawDistMeters = 410f,
            vehicleLod1DistMeters = 68f,
            vehicleCullDistMeters = 250f,
            maxActiveParticles = 120,
            particleEmitIntervalSec = 0.032f,
            shadowAllVehicles = true,
            specularScale = 0.88f,
            trackDetailLevel = 1
        )

        val FOR_QUALITY = QualitySettings(
            profile = QualityProfile.QUALITY,
            maxChunkDrawDistMeters = 500f,
            vehicleLod1DistMeters = 95f,
            vehicleCullDistMeters = 295f,
            maxActiveParticles = 180,
            particleEmitIntervalSec = 0.025f,
            shadowAllVehicles = true,
            specularScale = 1.0f,
            trackDetailLevel = 2
        )

        fun forProfile(profile: QualityProfile): QualitySettings = when (profile) {
            QualityProfile.PERFORMANCE -> FOR_PERFORMANCE
            QualityProfile.BALANCED -> FOR_BALANCED
            QualityProfile.QUALITY -> FOR_QUALITY
        }
    }
}

/**
 * Adaptive GPU/CPU quality controller calibrated for Galaxy A52 5G (Snapdragon 750G / Adreno 619)
 * and wider Android SDK 24+ devices.
 *
 * Uses sustained hysteresis windows across frame time P95, frame-time jitter (stddev),
 * average FPS, JVM+Native memory pressure, and OS thermal status (API 29+) so it never
 * oscillates on single-frame transient hitches.
 */
class AdaptiveQualityManager(
    initialProfile: QualityProfile = QualityProfile.BALANCED,
    private val context: Context? = null
) {
    @Volatile
    var currentProfile: QualityProfile = initialProfile
        private set

    @Volatile
    var currentSettings: QualitySettings = QualitySettings.forProfile(initialProfile)
        private set

    private var pressureAccumSec: Float = 0f
    private var headroomAccumSec: Float = 0f
    private var cooldownSec: Float = 0f

    fun configureInitialFromHardware(glRendererName: String? = null) {
        val detected = detectRecommendedProfile(context, glRendererName)
        applyProfile(detected)
    }

    fun forceProfile(profile: QualityProfile) {
        pressureAccumSec = 0f
        headroomAccumSec = 0f
        cooldownSec = 0f
        applyProfile(profile)
    }

    fun readPlatformThermalSeverity(): Int {
        val ctx = context ?: return 0
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return 0
            pm.currentThermalStatus
        } catch (_: Throwable) {
            0
        }
    }

    /**
     * Evaluates rolling telemetry at elapsed interval [dtSec] and updates [currentProfile]
     * strictly through hysteresis thresholds.
     */
    fun evaluateTelemetry(
        avgFps: Float,
        p95FrameMs: Float,
        frameJitterStdDevMs: Float,
        appMemoryMb: Float,
        thermalStatus: Int,
        dtSec: Float
    ): QualityProfile {
        val safeDt = dtSec.coerceIn(0f, 1.0f)
        if (cooldownSec > 0f) {
            cooldownSec = (cooldownSec - safeDt).coerceAtLeast(0f)
        }

        // Thermal status >= THERMAL_STATUS_SEVERE (3) or > 1.75 GB memory or sustained high P95/jitter
        val highThermal = thermalStatus >= 3
        val moderateThermal = thermalStatus >= 2
        val highMemPressure = appMemoryMb >= 1750f
        val gpuFrameStress = p95FrameMs > 20.5f || avgFps < 51f || frameJitterStdDevMs > 6.5f

        val urgentStepDown = highThermal || highMemPressure
        if (urgentStepDown || gpuFrameStress) {
            headroomAccumSec = 0f
            if (cooldownSec <= 0f) {
                pressureAccumSec += safeDt * (if (urgentStepDown) 1.5f else 1.0f)
                if (pressureAccumSec >= DOWNGRADE_HOLD_SEC) {
                    val next = when (currentProfile) {
                        QualityProfile.QUALITY -> QualityProfile.BALANCED
                        QualityProfile.BALANCED -> QualityProfile.PERFORMANCE
                        QualityProfile.PERFORMANCE -> QualityProfile.PERFORMANCE
                    }
                    if (next != currentProfile) {
                        applyProfile(next)
                        cooldownSec = TRANSITION_COOLDOWN_SEC
                    }
                    pressureAccumSec = 0f
                }
            }
        } else {
            pressureAccumSec = (pressureAccumSec - safeDt * 0.5f).coerceAtLeast(0f)

            val strongHeadroom = p95FrameMs < 14.5f &&
                avgFps >= 57.5f &&
                frameJitterStdDevMs < 3.2f &&
                !moderateThermal &&
                appMemoryMb < 1350f

            if (strongHeadroom && currentProfile != QualityProfile.QUALITY) {
                if (cooldownSec <= 0f) {
                    headroomAccumSec += safeDt
                    if (headroomAccumSec >= UPGRADE_HOLD_SEC) {
                        val next = when (currentProfile) {
                            QualityProfile.PERFORMANCE -> QualityProfile.BALANCED
                            QualityProfile.BALANCED -> QualityProfile.QUALITY
                            QualityProfile.QUALITY -> QualityProfile.QUALITY
                        }
                        if (next != currentProfile) {
                            applyProfile(next)
                            cooldownSec = TRANSITION_COOLDOWN_SEC
                        }
                        headroomAccumSec = 0f
                    }
                }
            } else {
                headroomAccumSec = (headroomAccumSec - safeDt * 0.5f).coerceAtLeast(0f)
            }
        }

        return currentProfile
    }

    private fun applyProfile(profile: QualityProfile) {
        currentProfile = profile
        currentSettings = QualitySettings.forProfile(profile)
    }

    /** Maps the active hardware quality profile to the baked track scenery detail tier. */
    fun trackDetailLevelFor(profile: QualityProfile): Int = when (profile) {
        QualityProfile.PERFORMANCE -> 0
        QualityProfile.BALANCED -> 1
        QualityProfile.QUALITY -> 2
    }

    companion object {
        private const val DOWNGRADE_HOLD_SEC = 3.0f
        private const val UPGRADE_HOLD_SEC = 6.0f
        private const val TRANSITION_COOLDOWN_SEC = 5.0f

        fun detectRecommendedProfile(context: Context?, glRendererName: String? = null): QualityProfile {
            val totalRamGb = if (context != null) {
                try {
                    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    val memInfo = ActivityManager.MemoryInfo()
                    am?.getMemoryInfo(memInfo)
                    memInfo.totalMem / (1024f * 1024f * 1024f)
                } catch (_: Throwable) {
                    6f
                }
            } else {
                6f
            }

            if (totalRamGb in 0.5f..3.6f) {
                return QualityProfile.PERFORMANCE
            }

            val gpu = glRendererName.orEmpty()
            if (gpu.isNotBlank()) {
                val isMidTierGpu = gpu.contains("Adreno (TM) 61", ignoreCase = true) ||
                    gpu.contains("Adreno (TM) 5", ignoreCase = true) ||
                    gpu.contains("Mali-G5", ignoreCase = true) ||
                    gpu.contains("Mali-G6", ignoreCase = true)
                if (isMidTierGpu) {
                    return QualityProfile.BALANCED
                }
                val isFlagshipGpu = gpu.contains("Adreno (TM) 7", ignoreCase = true) ||
                    gpu.contains("Adreno (TM) 8", ignoreCase = true) ||
                    gpu.contains("Immortalis", ignoreCase = true)
                if (isFlagshipGpu && totalRamGb >= 7.5f) {
                    return QualityProfile.QUALITY
                }
            }

            // Default to BALANCED for Galaxy A52 5G (Snapdragon 750G / Adreno 619 / 8 GB) and mid-range phones
            return QualityProfile.BALANCED
        }
    }
}
