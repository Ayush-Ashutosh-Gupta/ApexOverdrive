package com.example.engine.gl

import android.app.Activity
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Immutable
import com.example.data.SteeringAssistMode
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

@Immutable
data class PerfMetricsSnapshot(
    val avgFps: Float = 60f,
    val onePercentLowFps: Float = 60f,
    val p50FrameMs: Float = 16.6f,
    val p95FrameMs: Float = 16.6f,
    val missedFrames: Int = 0,
    val cpuSimMs: Float = 0f,
    val glSubmitMs: Float = 0f,
    val catchUpStepsTotal: Int = 0,
    val lastCatchUpSteps: Int = 1,
    val appMemoryMb: Float = 0f,
    val memoryCeilingMb: Int = 3072,
    val targetFps: Int = 60,
    val displayRefreshHz: Int = 60,
    val activeChunks: Int = 0,
    val timingSourceLabel: String = "VSYNC",
    val frameJitterMs: Float = 0f,
    val qualityProfileLabel: String = "BALANCED",
    val gyroDiagnosticsActive: Boolean = false,
    val gyroTestModeActive: Boolean = false,
    val gyroLiveReceiving: Boolean = false,
    val gyroSourceLabel: String = "NONE",
    val gyroCalStatusLabel: String = "DEFAULT",
    val gyroRawPitchDeg: Float = 0f,
    val gyroRawRollDeg: Float = 0f,
    val gyroDeltaPitchDeg: Float = 0f,
    val gyroDeltaRollDeg: Float = 0f,
    val gyroFilteredPitchDeg: Float = 0f,
    val gyroFilteredRollDeg: Float = 0f,
    val gyroOutSteer: Float = 0f,
    val gyroOutPitch: Float = 0f,
    val gyroOutRoll: Float = 0f,
    val physicsSteerInput: Float = 0f,
    val effectiveSteeringAssistLabel: String = "OFF",
    val effectiveStabilityAssist: Boolean = false,
    val effectiveTractionControl: Boolean = false
)

/**
 * Zero-allocation rolling performance diagnostics collector.
 * Combines real Android Window FrameMetrics presentation durations (API 24+),
 * VSYNC-to-VSYNC intervals, CPU simulation step duration, GL submission duration,
 * catch-up counters, and JVM + Native heap memory consumption.
 */
class PerformanceDiagnostics {
    private val windowSize = 240
    private val frameTimesLock = Any()
    private val presentedFrameMs = FloatArray(windowSize)
    private val scratchSort = FloatArray(windowSize)
    private var sampleWriteCursor = 0
    private var sampleCount = 0

    @Volatile var displayRefreshHz: Int = 60
    @Volatile var targetFps: Int = 60
    @Volatile var activeChunks: Int = 0
    @Volatile var qualityProfileLabel: String = QualityProfile.BALANCED.name
    @Volatile var hasRealFrameMetrics: Boolean = false
        private set

    @Volatile var gyroSensor: com.example.engine.TiltSensorManager? = null
    @Volatile var showGyroDiagnostics: Boolean = false
    @Volatile var gyroTestModeActive: Boolean = false
    @Volatile var physicsSteerInput: Float = 0f
    @Volatile var effectiveSteeringAssist: SteeringAssistMode = SteeringAssistMode.OFF
    @Volatile var effectiveStabilityAssist: Boolean = false
    @Volatile var effectiveTractionControl: Boolean = false

    private val missedFrameCounter = AtomicInteger(0)
    private val catchUpTotalCounter = AtomicInteger(0)
    @Volatile var lastCatchUpSteps: Int = 1
        private set

    // Moving averages in microseconds stored atomically to avoid float boxing
    private val cpuSimUsAvg = AtomicLong(0L)
    private val glSubmitUsAvg = AtomicLong(0L)
    private val frameTotalUsLatest = AtomicLong(16_667L)

    private var frameMetricsListener: Window.OnFrameMetricsAvailableListener? = null
    private var metricsThread: HandlerThread? = null

    fun reset() {
        synchronized(frameTimesLock) {
            sampleWriteCursor = 0
            sampleCount = 0
            presentedFrameMs.fill(0f)
        }
        missedFrameCounter.set(0)
        catchUpTotalCounter.set(0)
        lastCatchUpSteps = 1
        cpuSimUsAvg.set(0L)
        glSubmitUsAvg.set(0L)
        hasRealFrameMetrics = false
    }

    fun recordSimulationStep(durationNanos: Long, stepsExecuted: Int) {
        val us = (durationNanos / 1000L).coerceAtLeast(1L)
        val prev = cpuSimUsAvg.get()
        cpuSimUsAvg.set(if (prev == 0L) us else (prev * 7L + us) / 8L)
        lastCatchUpSteps = stepsExecuted
        if (stepsExecuted > 1) {
            catchUpTotalCounter.addAndGet(stepsExecuted - 1)
        }
    }

    fun recordGlSubmit(durationNanos: Long) {
        val us = (durationNanos / 1000L).coerceAtLeast(1L)
        val prev = glSubmitUsAvg.get()
        glSubmitUsAvg.set(if (prev == 0L) us else (prev * 7L + us) / 8L)
    }

    fun recordSwapInterval(intervalNanos: Long, targetBudgetNanos: Long) {
        if (hasRealFrameMetrics) return
        val ms = (intervalNanos / 1_000_000.0).toFloat().coerceIn(1f, 250f)
        pushFrameSample(ms)
        frameTotalUsLatest.set((intervalNanos / 1000L).coerceAtLeast(1000L))
        if (intervalNanos > (targetBudgetNanos * 1.18).toLong()) {
            missedFrameCounter.incrementAndGet()
        }
    }

    private fun recordPlatformFrameMetric(totalDurationNanos: Long, deadlineNanos: Long) {
        if (totalDurationNanos <= 0L) return
        hasRealFrameMetrics = true
        val ms = (totalDurationNanos / 1_000_000.0).toFloat().coerceIn(0.5f, 250f)
        pushFrameSample(ms)
        frameTotalUsLatest.set((totalDurationNanos / 1000L).coerceAtLeast(500L))
        if (totalDurationNanos > deadlineNanos) {
            missedFrameCounter.incrementAndGet()
        }
    }

    private fun pushFrameSample(ms: Float) {
        synchronized(frameTimesLock) {
            presentedFrameMs[sampleWriteCursor] = ms
            sampleWriteCursor = (sampleWriteCursor + 1) % windowSize
            if (sampleCount < windowSize) sampleCount++
        }
    }

    fun attachWindowMetrics(activity: Activity?) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        if (Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) return
        detachWindowMetrics(activity)

        val window = activity.window ?: return
        val thread = HandlerThread("ApexFrameMetrics").apply { start() }
        metricsThread = thread
        val handler = Handler(thread.looper)

        val listener = Window.OnFrameMetricsAvailableListener { _, frameMetrics, _ ->
            // Ignore first layout inflation or zero-duration reports
            if (frameMetrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
            val totalNs = frameMetrics.getMetric(FrameMetrics.TOTAL_DURATION)
            val budgetNs = if (targetFps <= 35) 33_333_333L else 16_666_667L
            recordPlatformFrameMetric(totalNs, budgetNs)
        }
        frameMetricsListener = listener
        try {
            window.addOnFrameMetricsAvailableListener(listener, handler)
        } catch (_: Throwable) {
            detachWindowMetrics(activity)
        }
    }

    fun detachWindowMetrics(activity: Activity?) {
        val listener = frameMetricsListener
        frameMetricsListener = null
        if (listener != null && activity != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                activity.window?.removeOnFrameMetricsAvailableListener(listener)
            } catch (_: Throwable) {
            }
        }
        metricsThread?.quitSafely()
        metricsThread = null
    }

    fun buildUiSnapshot(): PerfMetricsSnapshot {
        val count: Int
        synchronized(frameTimesLock) {
            count = sampleCount
            if (count > 0) {
                System.arraycopy(presentedFrameMs, 0, scratchSort, 0, count)
            }
        }

        val p50: Float
        val p95: Float
        val avgFps: Float
        val onePercentLow: Float
        val jitterStdDevMs: Float

        if (count > 0) {
            scratchSort.sort(0, count)
            var sum = 0f
            for (i in 0 until count) sum += scratchSort[i]
            val meanMs = (sum / count).coerceAtLeast(1f)
            avgFps = (1000f / meanMs).coerceIn(1f, 240f)

            var varianceSum = 0f
            for (i in 0 until count) {
                val d = scratchSort[i] - meanMs
                varianceSum += d * d
            }
            jitterStdDevMs = kotlin.math.sqrt(varianceSum / count)

            p50 = scratchSort[(count * 0.50f).toInt().coerceIn(0, count - 1)]
            p95 = scratchSort[(count * 0.95f).toInt().coerceIn(0, count - 1)]

            // 1% low = average of the slowest 1% of frames (at least 1 sample)
            val tailCount = maxOf(1, count / 100)
            var tailSum = 0f
            for (i in (count - tailCount) until count) {
                tailSum += scratchSort[i]
            }
            val tailMeanMs = (tailSum / tailCount).coerceAtLeast(1f)
            onePercentLow = (1000f / tailMeanMs).coerceIn(1f, avgFps)
        } else {
            p50 = 16.6f
            p95 = 16.6f
            avgFps = targetFps.toFloat()
            onePercentLow = targetFps.toFloat()
            jitterStdDevMs = 0f
        }

        val rt = Runtime.getRuntime()
        val dalvikUsedBytes = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val nativeUsedBytes = try {
            Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        }
        val totalMemMb = (dalvikUsedBytes + nativeUsedBytes) / (1024f * 1024f)

        val gyro = gyroSensor
        val testMode = gyroTestModeActive
        val gyroActive = (showGyroDiagnostics || testMode) && gyro != null
        val liveRx = gyro?.hasLiveGyroSignal() ?: false

        return PerfMetricsSnapshot(
            avgFps = avgFps,
            onePercentLowFps = onePercentLow,
            p50FrameMs = p50,
            p95FrameMs = p95,
            missedFrames = missedFrameCounter.get(),
            cpuSimMs = cpuSimUsAvg.get() / 1000f,
            glSubmitMs = glSubmitUsAvg.get() / 1000f,
            catchUpStepsTotal = catchUpTotalCounter.get(),
            lastCatchUpSteps = lastCatchUpSteps,
            appMemoryMb = totalMemMb,
            memoryCeilingMb = 3072,
            targetFps = targetFps,
            displayRefreshHz = displayRefreshHz,
            activeChunks = activeChunks,
            timingSourceLabel = if (hasRealFrameMetrics) "FRAME_METRICS" else "VSYNC_INTERVAL",
            frameJitterMs = jitterStdDevMs,
            qualityProfileLabel = qualityProfileLabel,
            gyroDiagnosticsActive = gyroActive,
            gyroTestModeActive = testMode,
            gyroLiveReceiving = liveRx,
            gyroSourceLabel = if (gyroActive) gyro!!.sensorSourceLabel else "NONE",
            gyroCalStatusLabel = if (gyroActive) gyro!!.calStatusLabel else "DEFAULT",
            gyroRawPitchDeg = if (gyroActive) gyro!!.diagRawPitchDeg else 0f,
            gyroRawRollDeg = if (gyroActive) gyro!!.diagRawRollDeg else 0f,
            gyroDeltaPitchDeg = if (gyroActive) gyro!!.diagDeltaPitchDeg else 0f,
            gyroDeltaRollDeg = if (gyroActive) gyro!!.diagDeltaRollDeg else 0f,
            gyroFilteredPitchDeg = if (gyroActive) gyro!!.diagFilteredPitchDeg else 0f,
            gyroFilteredRollDeg = if (gyroActive) gyro!!.diagFilteredRollDeg else 0f,
            gyroOutSteer = if (gyroActive) gyro!!.steerInput.value else 0f,
            gyroOutPitch = if (gyroActive) gyro!!.pitchInput.value else 0f,
            gyroOutRoll = if (gyroActive) gyro!!.rollInput.value else 0f,
            physicsSteerInput = physicsSteerInput,
            effectiveSteeringAssistLabel = effectiveSteeringAssist.label,
            effectiveStabilityAssist = effectiveStabilityAssist,
            effectiveTractionControl = effectiveTractionControl
        )
    }
}
