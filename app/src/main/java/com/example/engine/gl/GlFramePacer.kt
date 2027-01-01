package com.example.engine.gl

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import com.example.data.SteeringMode
import com.example.engine.RacingGameWorld
import com.example.ui.game.HudSnapshot
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CountdownPhase {
    READY, THREE, TWO, ONE, GO, DONE
}

/**
 * Lock-free thread-safe input state shared between Compose UI/key callbacks
 * on the main thread and the dedicated 60Hz simulation thread.
 */
class ThreadSafeRaceInput {
    @Volatile var steerLeft: Boolean = false
    @Volatile var steerRight: Boolean = false
    @Volatile var analogSteer: Float = 0f
    @Volatile var analogSteerActive: Boolean = false
    @Volatile var throttle: Boolean = false
    @Volatile var brake: Boolean = false
    @Volatile var nitro: Boolean = false

    // Independent pointer-driven setters: gas and boost can be held together and
    // releasing one channel never clears the other while its finger stays down.
    fun setGasHeld(held: Boolean) {
        throttle = held
    }

    fun setBoostHeld(held: Boolean) {
        nitro = held
    }

    fun setBrakeHeld(held: Boolean) {
        brake = held
    }

    fun clearAll() {
        steerLeft = false
        steerRight = false
        analogSteer = 0f
        analogSteerActive = false
        throttle = false
        brake = false
        nitro = false
    }

    fun currentSteer(tiltMode: Boolean, tiltValue: Float): Float {
        return currentSteer(
            steeringMode = if (tiltMode) SteeringMode.TILT else SteeringMode.ANALOG,
            tiltValue = tiltValue
        )
    }

    fun currentSteer(steeringMode: SteeringMode, tiltValue: Float): Float {
        val discrete = when {
            steerLeft && !steerRight -> -1f
            steerRight && !steerLeft -> 1f
            else -> 0f
        }
        val analog = if (analogSteerActive && !analogSteer.isNaN() && !analogSteer.isInfinite()) {
            analogSteer.coerceIn(-1f, 1f)
        } else {
            0f
        }
        return when (steeringMode) {
            SteeringMode.TILT -> {
                when {
                    discrete != 0f -> discrete
                    analogSteerActive && abs(analog) > 0.02f -> analog
                    tiltValue.isNaN() || tiltValue.isInfinite() -> 0f
                    else -> tiltValue.coerceIn(-1f, 1f)
                }
            }
            SteeringMode.ANALOG -> {
                if (discrete != 0f) discrete else analog
            }
            SteeringMode.BUTTONS -> discrete
        }
    }
}

/**
 * Pure deterministic fixed-timestep 60Hz accumulator with spiral-of-death guard
 * and fractional interpolation output [alpha] in [0f, 1f).
 */
class FixedTimestepAccumulator(
    val fixedStepNanos: Long = FIXED_STEP_NANOS,
    val maxCatchupSteps: Int = MAX_CATCHUP_STEPS,
    val maxDeltaNanos: Long = MAX_FRAME_DELTA_NANOS
) {
    val fixedStepSec: Float = fixedStepNanos / 1_000_000_000f

    @PublishedApi
    internal var accumulatorNanos: Long = 0L
    @PublishedApi
    internal var totalSimTicks: Long = 0L

    fun reset() {
        accumulatorNanos = 0L
    }

    inline fun advance(
        rawDeltaNanos: Long,
        onStep: (fixedDtSec: Float, simTick: Long) -> Unit
    ): Int {
        val clampedDelta = rawDeltaNanos.coerceIn(0L, maxDeltaNanos)
        accumulatorNanos += clampedDelta

        var steps = 0
        while (accumulatorNanos >= fixedStepNanos && steps < maxCatchupSteps) {
            totalSimTicks++
            onStep(fixedStepSec, totalSimTicks)
            accumulatorNanos -= fixedStepNanos
            steps++
        }

        // Prevent spiral-of-death if an OS hitch left extra backlog beyond maxCatchupSteps
        if (steps >= maxCatchupSteps && accumulatorNanos >= fixedStepNanos) {
            accumulatorNanos %= fixedStepNanos
        }
        return steps
    }

    fun interpolationAlpha(): Float {
        return (accumulatorNanos.toFloat() / fixedStepNanos.toFloat()).coerceIn(0f, 1f)
    }

    companion object {
        const val FIXED_STEP_NANOS = 16_666_667L // 60 Hz (1 / 60 sec)
        const val FIXED_STEP_SEC = 1f / 60f
        const val MAX_CATCHUP_STEPS = 4
        const val MAX_FRAME_DELTA_NANOS = 100_000_000L // 100 ms max single-frame delta
    }
}

/**
 * Synchronized VSYNC + Fixed 60Hz Simulation + Triple-Buffer Frame Pacer.
 *
 * Note on AGDK Swappy: This container environment has no Android NDK/CMake toolchain,
 * so native SwappyGL cannot be compiled. Instead, this class implements a pure-Kotlin
 * synchronized pipeline:
 *  - Choreographer VSYNC gating + GLSurfaceView.RENDERMODE_WHEN_DIRTY
 *  - Dedicated HandlerThread ("ApexSimThread") running fixed 1/60s physics steps
 *  - Lock-free SPSC TripleBufferExchange with prev->curr state interpolation
 *  - In-flight render guard preventing BufferQueue stuffing
 *  - Display refresh query + Surface.setFrameRate (API 30+) + adaptive 60/30 FPS hysteresis
 */
class GlFramePacer(
    context: Context,
    private val world: RacingGameWorld,
    private val inputState: ThreadSafeRaceInput,
    private val useTiltControlsProvider: () -> Boolean,
    private val tiltAngleProvider: () -> Float,
    val tripleBuffer: TripleBufferExchange,
    val diagnostics: PerformanceDiagnostics,
    private val isRobolectric: Boolean,
    val qualityManager: AdaptiveQualityManager = AdaptiveQualityManager(context = context.applicationContext).apply {
        configureInitialFromHardware()
    },
    private val onHudUpdate: (HudSnapshot) -> Unit,
    private val onRadarTick: () -> Unit,
    private val onCountdownPhase: (CountdownPhase) -> Unit,
    private val onRaceFinished: () -> Unit,
    private val onPerfSnapshot: (PerfMetricsSnapshot) -> Unit,
    private val steeringModeProvider: () -> SteeringMode = {
        if (useTiltControlsProvider()) SteeringMode.TILT else SteeringMode.BUTTONS
    }
) {
    private val appContext = context.applicationContext
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val simThread: HandlerThread? = if (isRobolectric) null else {
        HandlerThread("ApexSimThread", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    }

    private val accumulator = FixedTimestepAccumulator()
    private val prevScratch = RenderWorldSnapshot()
    private val currScratch = RenderWorldSnapshot()

    @Volatile private var released = false
    @Volatile private var paused = false
    @Volatile private var finishedDispatched = world.isRaceFinished
    @Volatile private var glSurfaceView: GLSurfaceView? = null
    @Volatile private var currentSurfaceHolder: SurfaceHolder? = null

    private val renderInFlight = AtomicBoolean(false)

    // Timing state (owned exclusively by simThread, or main thread in Robolectric mode)
    private var lastVsyncNanos = 0L
    private var lastHudDispatchNanos = 0L
    private var lastRadarDispatchNanos = 0L
    private var lastPerfDispatchNanos = 0L
    private var lastQualityEvalNanos = 0L
    private var lastCountdownPhase = computeCountdownPhase(world.countdownSec)

    private var lastHudPosition = -1
    private var lastHudLap = -1
    private var lastHudDrifting = false
    private var lastHudDriftBoost = false
    private var lastHudBestBanner = false
    private var lastHudOffTrack = false
    private var lastHudWrecked = false
    private var lastHudCollisionActive = false

    // Adaptive 60 -> 30 FPS fallback hysteresis tracking
    @Volatile var targetFps: Int = 60
        private set
    @Volatile var displayRefreshHz: Int = 60
        private set
    private var vsyncPeriodNanos: Long = 16_666_667L
    @Volatile private var lastRenderRequestNanos: Long = 0L
    @Volatile private var lastRenderCompletedNanos: Long = 0L
    private var highP95AccumNanos: Long = 0L
    private var lowP95AccumNanos: Long = 0L

    // Owned exclusively by ApexSimThread so Main-thread UI work never perturbs VSYNC cadence
    private var simChoreographer: Choreographer? = null
    private var choreographerActive = false

    private val vsyncCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (released || paused) {
                choreographerActive = false
                return
            }
            processSimulationFrame(frameTimeNanos)
            simChoreographer?.postFrameCallback(this)
        }
    }

    private val simHandler: Handler? = simThread?.let { thread ->
        Handler(thread.looper) { msg ->
            when (msg.what) {
                MSG_START_VSYNC -> {
                    ensureSimChoreographer()
                    if (!released && !paused && !choreographerActive) {
                        choreographerActive = true
                        simChoreographer?.postFrameCallback(vsyncCallback)
                    }
                    true
                }
                MSG_SET_PAUSED -> {
                    val nowPaused = msg.arg1 != 0
                    handlePauseStateOnSimThread(nowPaused)
                    true
                }
                MSG_RELEASE -> {
                    choreographerActive = false
                    simChoreographer?.removeFrameCallback(vsyncCallback)
                    simChoreographer = null
                    true
                }
                else -> false
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshDisplayRate()
        override fun onDisplayRemoved(displayId: Int) = refreshDisplayRate()
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshDisplayRate()
        }
    }

    init {
        diagnostics.qualityProfileLabel = qualityManager.currentProfile.name
        world.writeRenderSnapshot(prevScratch, 0f)
        currScratch.copyFrom(prevScratch)
        tripleBuffer.reset { slot ->
            slot.prev.copyFrom(prevScratch)
            slot.curr.copyFrom(currScratch)
            slot.alpha = 1f
            slot.simTick = 0L
            slot.targetPresentNanos = 0L
        }
        refreshDisplayRate()
        if (!isRobolectric) {
            try {
                displayManager?.registerDisplayListener(displayListener, mainHandler)
            } catch (t: Throwable) {
                Log.w(TAG, "DisplayListener registration skipped", t)
            }
        }
    }

    private fun ensureSimChoreographer() {
        if (simChoreographer == null && !isRobolectric) {
            simChoreographer = Choreographer.getInstance()
        }
    }

    fun attachGlView(view: GLSurfaceView?) {
        glSurfaceView = view
    }

    fun onSurfaceAvailable(holder: SurfaceHolder?) {
        currentSurfaceHolder = holder
        applySurfaceFrameRate(holder?.surface, targetFps)
    }

    fun onGlRenderFinished() {
        val now = System.nanoTime()
        val prevCompleted = lastRenderCompletedNanos
        lastRenderCompletedNanos = now
        if (prevCompleted > 0L) {
            val interval = now - prevCompleted
            val budget = if (targetFps <= 35) 33_333_333L else vsyncPeriodNanos.coerceAtLeast(8_000_000L)
            diagnostics.recordSwapInterval(interval, budget)
        }
        renderInFlight.set(false)
    }

    fun start() {
        if (released || paused || isRobolectric) return
        simHandler?.obtainMessage(MSG_START_VSYNC)?.sendToTarget()
    }

    fun setPaused(isPaused: Boolean) {
        if (released) return
        paused = isPaused
        if (isRobolectric) {
            handlePauseStateOnSimThread(isPaused)
            return
        }
        simHandler?.obtainMessage(MSG_SET_PAUSED, if (isPaused) 1 else 0, 0)?.sendToTarget()
    }

    /** Robolectric test helper synchronized with Compose TestClock frames. */
    fun stepTestFrame(frameTimeNanos: Long) {
        if (released || paused) return
        processSimulationFrame(frameTimeNanos)
    }

    fun release() {
        if (released) return
        released = true
        paused = true
        simHandler?.obtainMessage(MSG_RELEASE)?.sendToTarget()
        mainHandler.post {
            try {
                displayManager?.unregisterDisplayListener(displayListener)
            } catch (_: Throwable) {
            }
        }
        simThread?.quitSafely()
        mainHandler.removeCallbacksAndMessages(null)
        glSurfaceView = null
        currentSurfaceHolder = null
    }

    private fun handlePauseStateOnSimThread(nowPaused: Boolean) {
        ensureSimChoreographer()
        accumulator.reset()
        lastVsyncNanos = 0L
        lastRenderRequestNanos = 0L
        lastRenderCompletedNanos = 0L
        lastQualityEvalNanos = 0L
        renderInFlight.set(false)
        if (nowPaused) {
            choreographerActive = false
            simChoreographer?.removeFrameCallback(vsyncCallback)
        } else {
            val steer = inputState.currentSteer(steeringModeProvider(), tiltAngleProvider())
            world.writeRenderSnapshot(currScratch, steer)
            prevScratch.copyFrom(currScratch)
            val slot = tripleBuffer.acquireWriteSlot()
            slot.prev.copyFrom(prevScratch)
            slot.curr.copyFrom(currScratch)
            slot.alpha = 1f
            slot.simTick = accumulator.totalSimTicks
            slot.targetPresentNanos = 0L
            tripleBuffer.publishWriteSlot()
            glSurfaceView?.requestRender()
            if (!released && !choreographerActive) {
                choreographerActive = true
                simChoreographer?.postFrameCallback(vsyncCallback)
            }
        }
    }

    private fun processSimulationFrame(vsyncNanos: Long) {
        if (released || paused) return

        if (lastVsyncNanos == 0L) {
            lastVsyncNanos = vsyncNanos
            lastHudDispatchNanos = vsyncNanos
            lastRadarDispatchNanos = vsyncNanos
            lastPerfDispatchNanos = vsyncNanos
            lastQualityEvalNanos = vsyncNanos
            return
        }

        val rawDeltaNanos = vsyncNanos - lastVsyncNanos
        lastVsyncNanos = vsyncNanos
        if (rawDeltaNanos <= 0L) return

        val simStartNanos = System.nanoTime()
        val steerMode = steeringModeProvider()
        val tiltVal = tiltAngleProvider()
        val steer = inputState.currentSteer(steerMode, tiltVal)
        world.physicsEngine.isAnalogSteerSource = (steerMode != SteeringMode.BUTTONS)
        world.physicsEngine.isTiltSteerSource = (
            steerMode == SteeringMode.TILT &&
                !inputState.steerLeft &&
                !inputState.steerRight &&
                !inputState.analogSteerActive
            )

        val steps = accumulator.advance(rawDeltaNanos) { fixedDt, _ ->
            prevScratch.copyFrom(currScratch)
            world.update(
                dt = fixedDt,
                steerInput = steer,
                throttleInput = inputState.throttle || world.isCountdown,
                brakeInput = inputState.brake,
                nitroInput = inputState.nitro
            )
            val visualSteer = if (world.isCountdown) steer else world.physicsEngine.filteredSteerInput
            world.writeRenderSnapshot(currScratch, visualSteer)
        }

        val simDurationNanos = System.nanoTime() - simStartNanos
        if (steps > 0) {
            diagnostics.recordSimulationStep(simDurationNanos, steps)
        }
        diagnostics.physicsSteerInput = if (world.isCountdown) steer else world.physicsEngine.lastCommandedSteerInput
        diagnostics.effectiveSteeringAssist = world.physicsEngine.effectiveSteeringAssistMode
        diagnostics.effectiveStabilityAssist = world.physicsEngine.effectiveStabilityAssistEnabled
        diagnostics.effectiveTractionControl = world.physicsEngine.effectiveTractionControlEnabled

        val alpha = accumulator.interpolationAlpha()
        val writeSlot = tripleBuffer.acquireWriteSlot()
        writeSlot.prev.copyFrom(prevScratch)
        writeSlot.curr.copyFrom(currScratch)
        writeSlot.alpha = alpha
        writeSlot.simTick = accumulator.totalSimTicks
        // On 90/120Hz panels (like Galaxy A52 5G), setting a tight 8.33ms presentation deadline
        // for 60Hz work causes SurfaceFlinger frame drops; let Surface.setFrameRate pace 60Hz cleanly.
        writeSlot.targetPresentNanos = if (targetFps <= 35) vsyncNanos + 31_500_000L else 0L
        tripleBuffer.publishWriteSlot()

        // Gate GL rendering with WHEN_DIRTY + in-flight guard so we never stuff BufferQueue
        requestPacedGlRender(vsyncNanos, rawDeltaNanos)

        // Dispatch UI updates only on discrete events or throttled intervals (never 60Hz full recomposition)
        dispatchUiUpdatesIfNeeded(vsyncNanos)
    }

    private fun requestPacedGlRender(vsyncNanos: Long, rawDeltaNanos: Long) {
        val view = glSurfaceView ?: return

        evaluateAdaptiveSystems(vsyncNanos, rawDeltaNanos)

        // Watchdog: recover if a paused/recreated GLSurfaceView dropped an onDrawFrame callback
        if (renderInFlight.get() && lastRenderRequestNanos > 0L &&
            (vsyncNanos - lastRenderRequestNanos) > INFLIGHT_WATCHDOG_NANOS
        ) {
            renderInFlight.set(false)
        }

        val minRenderIntervalNanos = if (targetFps <= 35) {
            33_333_333L
        } else {
            0L
        }

        val elapsedSinceRequest = vsyncNanos - lastRenderRequestNanos
        val cadenceReady = minRenderIntervalNanos == 0L ||
            elapsedSinceRequest + (vsyncPeriodNanos / 3L) >= minRenderIntervalNanos

        if (cadenceReady && renderInFlight.compareAndSet(false, true)) {
            lastRenderRequestNanos = vsyncNanos
            view.requestRender()
        }
    }

    private fun evaluateAdaptiveSystems(vsyncNanos: Long, deltaNanos: Long) {
        if (isRobolectric) return
        val snap = diagnostics.buildUiSnapshot()

        // Evaluate GPU/Thermal/Memory adaptive quality every ~500 ms cleanly with hysteresis
        val qElapsedNs = vsyncNanos - lastQualityEvalNanos
        if (qElapsedNs >= QUALITY_EVAL_INTERVAL_NANOS) {
            lastQualityEvalNanos = vsyncNanos
            val thermal = qualityManager.readPlatformThermalSeverity()
            val nextQuality = qualityManager.evaluateTelemetry(
                avgFps = snap.avgFps,
                p95FrameMs = snap.p95FrameMs,
                frameJitterStdDevMs = snap.frameJitterMs,
                appMemoryMb = snap.appMemoryMb,
                thermalStatus = thermal,
                dtSec = (qElapsedNs / 1_000_000_000f).coerceIn(0.1f, 1.0f)
            )
            diagnostics.qualityProfileLabel = nextQuality.name
        }

        // Only step down to 30 FPS if PERFORMANCE quality still struggles with sustained P95 > 23 ms
        if (targetFps == 60) {
            val isAlreadyPerf = qualityManager.currentProfile == QualityProfile.PERFORMANCE
            if (isAlreadyPerf && snap.p95FrameMs > 24.0f && snap.avgFps < 44f) {
                highP95AccumNanos += deltaNanos
                if (highP95AccumNanos >= 2_500_000_000L) {
                    setTargetFps(30)
                    highP95AccumNanos = 0L
                    lowP95AccumNanos = 0L
                }
            } else {
                highP95AccumNanos = (highP95AccumNanos - deltaNanos).coerceAtLeast(0L)
            }
        } else {
            if (snap.p95FrameMs < 14.5f) {
                lowP95AccumNanos += deltaNanos
                if (lowP95AccumNanos >= 4_500_000_000L) {
                    setTargetFps(60)
                    lowP95AccumNanos = 0L
                    highP95AccumNanos = 0L
                }
            } else {
                lowP95AccumNanos = (lowP95AccumNanos - deltaNanos).coerceAtLeast(0L)
            }
        }
    }

    private fun setTargetFps(newTarget: Int) {
        if (targetFps == newTarget) return
        targetFps = newTarget
        diagnostics.targetFps = newTarget
        val holder = currentSurfaceHolder
        if (holder != null) {
            mainHandler.post {
                if (!released) {
                    applySurfaceFrameRate(holder.surface, newTarget)
                }
            }
        }
    }

    private fun dispatchUiUpdatesIfNeeded(vsyncNanos: Long) {
        val nextPhase = computeCountdownPhase(world.countdownSec)
        if (nextPhase != lastCountdownPhase) {
            lastCountdownPhase = nextPhase
            postToMain { onCountdownPhase(nextPhase) }
        }

        if (world.isRaceFinished && !finishedDispatched) {
            finishedDispatched = true
            inputState.clearAll()
            postToMain { onRaceFinished() }
        }

        val curPos = world.finishPosition
        val curLap = world.currentLap
        val curDrifting = world.isDrifting
        val curDriftBoost = world.isDriftBoostActive
        val curBestBanner = world.newBestLapBannerTimer > 0f
        val curOffTrack = world.isOffTrack
        val curWrecked = world.isWrecked
        val curCollisionActive = world.lastCollisionBannerTimer > 0f

        val discreteChanged = curPos != lastHudPosition ||
            curLap != lastHudLap ||
            curDrifting != lastHudDrifting ||
            curDriftBoost != lastHudDriftBoost ||
            curBestBanner != lastHudBestBanner ||
            curOffTrack != lastHudOffTrack ||
            curWrecked != lastHudWrecked ||
            curCollisionActive != lastHudCollisionActive

        val hudElapsedMs = (vsyncNanos - lastHudDispatchNanos) / 1_000_000L
        if (discreteChanged || hudElapsedMs >= HUD_UPDATE_INTERVAL_MS || world.isRaceFinished) {
            lastHudDispatchNanos = vsyncNanos
            lastHudPosition = curPos
            lastHudLap = curLap
            lastHudDrifting = curDrifting
            lastHudDriftBoost = curDriftBoost
            lastHudBestBanner = curBestBanner
            lastHudOffTrack = curOffTrack
            lastHudWrecked = curWrecked
            lastHudCollisionActive = curCollisionActive

            val collisionLabel = if (curCollisionActive) {
                world.lastCollisionSeverity.label
            } else {
                ""
            }

            val hud = HudSnapshot(
                position = curPos,
                currentLap = curLap,
                totalLaps = world.track.laps,
                speedKmh = world.speedKmh.toInt().coerceAtLeast(0),
                nitroAmount = world.nitroAmount,
                isNitroActive = world.isNitroActive,
                isDrifting = curDrifting,
                driftAngleDeg = world.driftAngle.toInt(),
                driftComboMultiplier = world.driftComboMultiplier,
                isDriftBoostActive = curDriftBoost,
                lapTimeMs = world.lapTimeMs,
                bestLapTimeMs = world.bestLapTimeMs,
                showNewBestLapBanner = curBestBanner,
                integrityPercent = world.integrityPercent.roundToInt().coerceIn(0, 100),
                isOffTrack = curOffTrack,
                isWrecked = curWrecked,
                collisionBannerText = collisionLabel
            )
            postToMain { onHudUpdate(hud) }
        }

        val radarElapsedMs = (vsyncNanos - lastRadarDispatchNanos) / 1_000_000L
        if (radarElapsedMs >= RADAR_UPDATE_INTERVAL_MS) {
            lastRadarDispatchNanos = vsyncNanos
            postToMain { onRadarTick() }
        }

        val perfElapsedMs = (vsyncNanos - lastPerfDispatchNanos) / 1_000_000L
        val perfIntervalMs = if (diagnostics.gyroTestModeActive) TEST_MODE_PERF_INTERVAL_MS else PERF_UPDATE_INTERVAL_MS
        if (perfElapsedMs >= perfIntervalMs) {
            lastPerfDispatchNanos = vsyncNanos
            val perf = diagnostics.buildUiSnapshot()
            postToMain { onPerfSnapshot(perf) }
        }
    }

    private inline fun postToMain(crossinline block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post {
                if (!released) block()
            }
        }
    }

    private fun refreshDisplayRate() {
        val hz = try {
            @Suppress("DEPRECATION")
            val rate = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f
            rate.roundToInt().coerceIn(30, 240)
        } catch (_: Throwable) {
            60
        }
        displayRefreshHz = hz
        vsyncPeriodNanos = (1_000_000_000L / hz.coerceAtLeast(30))
        diagnostics.displayRefreshHz = hz
    }

    private fun applySurfaceFrameRate(surface: Surface?, fps: Int) {
        if (surface == null || isRobolectric || !surface.isValid) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                surface.setFrameRate(
                    fps.toFloat(),
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT
                )
            } catch (t: Throwable) {
                Log.w(TAG, "Surface.setFrameRate($fps) skipped", t)
            }
        }
    }

    companion object {
        private const val TAG = "ApexFramePacer"
        private const val MSG_START_VSYNC = 1
        private const val MSG_SET_PAUSED = 2
        private const val MSG_RELEASE = 3

        private const val HUD_UPDATE_INTERVAL_MS = 80L    // ~12.5 Hz UI text cadence
        private const val RADAR_UPDATE_INTERVAL_MS = 66L  // ~15 Hz mini-map draw cadence
        private const val PERF_UPDATE_INTERVAL_MS = 250L  // 4 Hz developer overlay cadence
        private const val TEST_MODE_PERF_INTERVAL_MS = 100L // 10 Hz Gyro Test Mode cadence
        private const val QUALITY_EVAL_INTERVAL_NANOS = 500_000_000L
        private const val INFLIGHT_WATCHDOG_NANOS = 150_000_000L

        fun computeCountdownPhase(countdownSec: Float): CountdownPhase {
            return when {
                countdownSec > 2.6f -> CountdownPhase.READY
                countdownSec > 1.8f -> CountdownPhase.THREE
                countdownSec > 1.0f -> CountdownPhase.TWO
                countdownSec > 0.3f -> CountdownPhase.ONE
                countdownSec > 0f -> CountdownPhase.GO
                else -> CountdownPhase.DONE
            }
        }
    }
}
