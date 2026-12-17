package com.example.engine.boat

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.view.Choreographer
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import androidx.compose.runtime.Immutable
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.FixedTimestepAccumulator
import com.example.engine.gl.PerfMetricsSnapshot
import com.example.engine.gl.PerformanceDiagnostics
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs

class ThreadSafeBoatInput {
    @Volatile var steerLeft: Boolean = false
    @Volatile var steerRight: Boolean = false
    @Volatile var analogSteer: Float = 0f
    @Volatile var analogSteerActive: Boolean = false
    @Volatile var throttle: Boolean = false
    @Volatile var brake: Boolean = false
    @Volatile var boost: Boolean = false

    fun effectiveSteer(useTilt: Boolean, gyroSteer: Float): Float {
        val touchButtons = when {
            steerLeft && !steerRight -> -1f
            steerRight && !steerLeft -> 1f
            else -> 0f
        }
        if (touchButtons != 0f) return touchButtons
        if (analogSteerActive && !analogSteer.isNaN() && !analogSteer.isInfinite()) {
            return analogSteer.coerceIn(-1f, 1f)
        }
        return if (useTilt && !gyroSteer.isNaN() && !gyroSteer.isInfinite()) {
            gyroSteer.coerceIn(-1f, 1f)
        } else 0f
    }

    fun isTiltSourceActive(useTilt: Boolean): Boolean =
        useTilt && !steerLeft && !steerRight && !analogSteerActive

    fun clearAll() {
        steerLeft = false
        steerRight = false
        analogSteer = 0f
        analogSteerActive = false
        throttle = false
        brake = false
        boost = false
    }
}

@Immutable
data class BoatHudSnapshot(
    val speedKmh: Int = 0,
    val speedKnots: Int = 0,
    val position: Int = 1,
    val totalRacers: Int = 4,
    val lap: Int = 1,
    val totalLaps: Int = 2,
    val checkpointsClearedInLap: Int = 0,
    val totalCheckpoints: Int = 8,
    val nextWaypointIndex: Int = 1,
    val nextGateDistM: Int = 0,
    val nextGateLabel: String = "",
    val nextGateRelBearingDeg: Float = 0f,
    val elapsedTimeMs: Long = 0L,
    val bestLapTimeMs: Long = 0L,
    val nitroPercent: Int = 100,
    val isBoostActive: Boolean = false,
    val isAirborne: Boolean = false,
    val isPlaning: Boolean = false,
    val integrityPercent: Int = 100,
    val score: Int = 0,
    val wrongWay: Boolean = false,
    val countdownLabel: String = "READY",
    val activeCallout: String = "",
    val warningBanner: String = "",
    val playerPosX: Float = 0f,
    val playerPosZ: Float = 0f,
    val playerHeadingDeg: Float = 0f
)

class BoatPoseSnapshot {
    var boatId: String = ""
    var x: Float = 0f
    var y: Float = 0f
    var z: Float = 0f
    var headingDeg: Float = 0f
    var pitchDeg: Float = 0f
    var rollDeg: Float = 0f
    var rudderAngle: Float = 0f
    var speedMs: Float = 0f
    var wakeStrength: Float = 0f

    fun copyFrom(o: BoatPoseSnapshot) {
        boatId = o.boatId
        x = o.x; y = o.y; z = o.z
        headingDeg = o.headingDeg
        pitchDeg = o.pitchDeg
        rollDeg = o.rollDeg
        rudderAngle = o.rudderAngle
        speedMs = o.speedMs
        wakeStrength = o.wakeStrength
    }

    fun interpolateFrom(a: BoatPoseSnapshot, b: BoatPoseSnapshot, t: Float) {
        fun lerp(p: Float, q: Float) = p + (q - p) * t
        boatId = b.boatId
        x = lerp(a.x, b.x)
        y = lerp(a.y, b.y)
        z = lerp(a.z, b.z)
        val dh = (((b.headingDeg - a.headingDeg) % 360f) + 540f) % 360f - 180f
        headingDeg = a.headingDeg + dh * t
        pitchDeg = lerp(a.pitchDeg, b.pitchDeg)
        rollDeg = lerp(a.rollDeg, b.rollDeg)
        rudderAngle = lerp(a.rudderAngle, b.rudderAngle)
        speedMs = lerp(a.speedMs, b.speedMs)
        wakeStrength = lerp(a.wakeStrength, b.wakeStrength)
    }
}

class BoatRenderSnapshot {
    var simTimeSec: Float = 0f
    var isFinished: Boolean = false
    var isBoostActive: Boolean = false
    var isAirborne: Boolean = false
    var justSplashedDown: Boolean = false
    var splashIntensity: Float = 0f
    var activeWaypointIndex: Int = 1

    val player = BoatPoseSnapshot()
    var rivalCount: Int = 0
    val rivals = Array(3) { BoatPoseSnapshot() }

    var camPosX: Float = 0f; var camPosY: Float = 5.5f; var camPosZ: Float = -16f
    var camTargetX: Float = 0f; var camTargetY: Float = 1.6f; var camTargetZ: Float = 20f
    var camFovDeg: Float = 60f

    fun copyFrom(o: BoatRenderSnapshot) {
        simTimeSec = o.simTimeSec
        isFinished = o.isFinished
        isBoostActive = o.isBoostActive
        isAirborne = o.isAirborne
        justSplashedDown = o.justSplashedDown
        splashIntensity = o.splashIntensity
        activeWaypointIndex = o.activeWaypointIndex
        player.copyFrom(o.player)
        rivalCount = o.rivalCount
        for (i in 0 until rivalCount) {
            rivals[i].copyFrom(o.rivals[i])
        }
        camPosX = o.camPosX; camPosY = o.camPosY; camPosZ = o.camPosZ
        camTargetX = o.camTargetX; camTargetY = o.camTargetY; camTargetZ = o.camTargetZ
        camFovDeg = o.camFovDeg
    }

    fun interpolateFrom(a: BoatRenderSnapshot, b: BoatRenderSnapshot, alpha: Float) {
        val t = alpha.coerceIn(0f, 1f)
        fun lerp(p: Float, q: Float) = p + (q - p) * t
        simTimeSec = lerp(a.simTimeSec, b.simTimeSec)
        isFinished = b.isFinished
        isBoostActive = b.isBoostActive
        isAirborne = b.isAirborne
        justSplashedDown = b.justSplashedDown
        splashIntensity = b.splashIntensity
        activeWaypointIndex = b.activeWaypointIndex
        player.interpolateFrom(a.player, b.player, t)
        rivalCount = b.rivalCount
        for (i in 0 until rivalCount) {
            rivals[i].interpolateFrom(a.rivals[i], b.rivals[i], t)
        }
        camPosX = lerp(a.camPosX, b.camPosX)
        camPosY = lerp(a.camPosY, b.camPosY)
        camPosZ = lerp(a.camPosZ, b.camPosZ)
        camTargetX = lerp(a.camTargetX, b.camTargetX)
        camTargetY = lerp(a.camTargetY, b.camTargetY)
        camTargetZ = lerp(a.camTargetZ, b.camTargetZ)
        camFovDeg = lerp(a.camFovDeg, b.camFovDeg)
    }
}

class BoatSimulationFrame {
    val prev = BoatRenderSnapshot()
    val curr = BoatRenderSnapshot()
    @Volatile var alpha: Float = 1f
    @Volatile var simTick: Long = 0L
}

class BoatTripleBuffer {
    private val slots = Array(3) { BoatSimulationFrame() }
    private var producerIdx = 0
    private var consumerIdx = 1
    private val sharedMiddle = AtomicInteger(encode(2, false))

    fun reset(initBlock: (BoatSimulationFrame) -> Unit) {
        for (slot in slots) initBlock(slot)
        producerIdx = 0
        consumerIdx = 1
        sharedMiddle.set(encode(2, false))
    }

    fun acquireWriteSlot(): BoatSimulationFrame = slots[producerIdx]

    fun publishWriteSlot(): BoatSimulationFrame {
        val next = encode(producerIdx, true)
        val old = sharedMiddle.getAndSet(next)
        producerIdx = old and 0x03
        return slots[producerIdx]
    }

    fun acquireReadSlot(): BoatSimulationFrame {
        val cur = sharedMiddle.get()
        if ((cur and 0x10) != 0) {
            val giveBack = encode(consumerIdx, false)
            val prevMid = sharedMiddle.getAndSet(giveBack)
            consumerIdx = prevMid and 0x03
        }
        return slots[consumerIdx]
    }

    private fun encode(idx: Int, dirty: Boolean): Int = (idx and 0x03) or (if (dirty) 0x10 else 0)
}

class BoatFramePacer(
    context: Context,
    private val world: BoatGameWorld,
    private val inputState: ThreadSafeBoatInput,
    private val useTiltControlsProvider: () -> Boolean,
    private val gyroSteerProvider: () -> Float,
    val tripleBuffer: BoatTripleBuffer,
    val diagnostics: PerformanceDiagnostics,
    private val isRobolectric: Boolean,
    val qualityManager: AdaptiveQualityManager = AdaptiveQualityManager(context = context.applicationContext).apply {
        configureInitialFromHardware()
    },
    private val onHudUpdate: (BoatHudSnapshot) -> Unit,
    private val onRaceFinished: () -> Unit,
    private val onPerfSnapshot: (PerfMetricsSnapshot) -> Unit
) {
    private val appContext = context.applicationContext
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val simThread: HandlerThread? = if (isRobolectric) null else {
        HandlerThread("ApexBoatSimThread", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    }

    private val accumulator = FixedTimestepAccumulator()
    private val prevScratch = BoatRenderSnapshot()
    private val currScratch = BoatRenderSnapshot()

    @Volatile private var released = false
    @Volatile private var paused = false
    @Volatile private var finishedDispatched = world.isRaceFinished
    @Volatile private var glSurfaceView: GLSurfaceView? = null
    private val renderInFlight = AtomicBoolean(false)

    private var lastVsyncNanos = 0L
    private var lastHudDispatchNanos = 0L
    private var lastPerfDispatchNanos = 0L
    private var lastQualityEvalNanos = 0L
    private var lastRenderRequestNanos = 0L
    private var lastRenderCompletedNanos = 0L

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
                    if (simChoreographer == null && !isRobolectric) {
                        simChoreographer = Choreographer.getInstance()
                    }
                    if (!released && !paused && !choreographerActive) {
                        choreographerActive = true
                        simChoreographer?.postFrameCallback(vsyncCallback)
                    }
                    true
                }
                MSG_SET_PAUSED -> {
                    handlePauseOnSimThread(msg.arg1 != 0)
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

    init {
        diagnostics.qualityProfileLabel = qualityManager.currentProfile.name
        world.writeRenderSnapshot(prevScratch)
        currScratch.copyFrom(prevScratch)
        tripleBuffer.reset { slot ->
            slot.prev.copyFrom(prevScratch)
            slot.curr.copyFrom(currScratch)
            slot.alpha = 1f
            slot.simTick = 0L
        }
        val hz = try {
            @Suppress("DEPRECATION")
            (displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f).toInt().coerceIn(30, 240)
        } catch (_: Throwable) { 60 }
        diagnostics.displayRefreshHz = hz
    }

    fun attachGlView(view: GLSurfaceView?) { glSurfaceView = view }

    fun onSurfaceAvailable(holder: SurfaceHolder?) {
        if (holder != null && !isRobolectric && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                if (holder.surface.isValid) {
                    holder.surface.setFrameRate(60f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                }
            } catch (_: Throwable) {}
        }
    }

    fun onGlRenderFinished() {
        val now = System.nanoTime()
        val prev = lastRenderCompletedNanos
        lastRenderCompletedNanos = now
        if (prev > 0L) {
            diagnostics.recordSwapInterval(now - prev, 16_666_667L)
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
            handlePauseOnSimThread(isPaused)
            return
        }
        simHandler?.obtainMessage(MSG_SET_PAUSED, if (isPaused) 1 else 0, 0)?.sendToTarget()
    }

    fun stepTestFrame(frameTimeNanos: Long) {
        if (released || paused) return
        processSimulationFrame(frameTimeNanos)
    }

    fun release() {
        if (released) return
        released = true
        paused = true
        simHandler?.obtainMessage(MSG_RELEASE)?.sendToTarget()
        simThread?.quitSafely()
        mainHandler.removeCallbacksAndMessages(null)
        glSurfaceView = null
    }

    private fun handlePauseOnSimThread(nowPaused: Boolean) {
        if (simChoreographer == null && !isRobolectric) {
            simChoreographer = Choreographer.getInstance()
        }
        accumulator.reset()
        lastVsyncNanos = 0L
        lastRenderRequestNanos = 0L
        lastRenderCompletedNanos = 0L
        renderInFlight.set(false)
        if (nowPaused) {
            choreographerActive = false
            simChoreographer?.removeFrameCallback(vsyncCallback)
        } else {
            world.writeRenderSnapshot(currScratch)
            prevScratch.copyFrom(currScratch)
            val slot = tripleBuffer.acquireWriteSlot()
            slot.prev.copyFrom(prevScratch)
            slot.curr.copyFrom(currScratch)
            slot.alpha = 1f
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
            lastPerfDispatchNanos = vsyncNanos
            lastQualityEvalNanos = vsyncNanos
            return
        }
        val rawDelta = vsyncNanos - lastVsyncNanos
        lastVsyncNanos = vsyncNanos
        if (rawDelta <= 0L) return

        val simStart = System.nanoTime()
        val useTilt = useTiltControlsProvider()
        val steerIn = inputState.effectiveSteer(useTilt, gyroSteerProvider())
        world.physics.isTiltControlSource = inputState.isTiltSourceActive(useTilt)

        val steps = accumulator.advance(rawDelta) { fixedDt, _ ->
            prevScratch.copyFrom(currScratch)
            world.update(
                dt = fixedDt,
                steerInput = steerIn,
                throttleHeld = inputState.throttle,
                brakeHeld = inputState.brake,
                boostHeld = inputState.boost
            )
            world.writeRenderSnapshot(currScratch)
        }
        if (steps > 0) {
            diagnostics.recordSimulationStep(System.nanoTime() - simStart, steps)
        }
        diagnostics.physicsSteerInput = steerIn

        val slot = tripleBuffer.acquireWriteSlot()
        slot.prev.copyFrom(prevScratch)
        slot.curr.copyFrom(currScratch)
        slot.alpha = accumulator.interpolationAlpha()
        slot.simTick = accumulator.totalSimTicks
        tripleBuffer.publishWriteSlot()

        val view = glSurfaceView
        if (view != null) {
            if (!isRobolectric && vsyncNanos - lastQualityEvalNanos >= 500_000_000L) {
                lastQualityEvalNanos = vsyncNanos
                val snap = diagnostics.buildUiSnapshot()
                val nextQ = qualityManager.evaluateTelemetry(
                    avgFps = snap.avgFps,
                    p95FrameMs = snap.p95FrameMs,
                    frameJitterStdDevMs = snap.frameJitterMs,
                    appMemoryMb = snap.appMemoryMb,
                    thermalStatus = qualityManager.readPlatformThermalSeverity(),
                    dtSec = 0.5f
                )
                diagnostics.qualityProfileLabel = nextQ.name
            }
            if (renderInFlight.get() && lastRenderRequestNanos > 0L && (vsyncNanos - lastRenderRequestNanos) > 150_000_000L) {
                renderInFlight.set(false)
            }
            if (renderInFlight.compareAndSet(false, true)) {
                lastRenderRequestNanos = vsyncNanos
                view.requestRender()
            }
        }

        dispatchHud(vsyncNanos)
    }

    private fun dispatchHud(vsyncNanos: Long) {
        if (world.isRaceFinished && !finishedDispatched) {
            finishedDispatched = true
            inputState.clearAll()
            postMain { onRaceFinished() }
        }

        val elapsedMs = (vsyncNanos - lastHudDispatchNanos) / 1_000_000L
        if (elapsedMs >= 66L || world.isRaceFinished) {
            lastHudDispatchNanos = vsyncNanos
            val wp = world.waypoints[world.nextWaypointIndex]
            val hud = BoatHudSnapshot(
                speedKmh = world.physics.speedKmh.toInt().coerceAtLeast(0),
                speedKnots = world.physics.speedKnots.toInt().coerceAtLeast(0),
                position = world.playerPosition,
                totalRacers = 4,
                lap = world.currentLapNumber,
                totalLaps = world.course.laps,
                checkpointsClearedInLap = world.checkpointsClearedInLap,
                totalCheckpoints = world.totalWaypoints,
                nextWaypointIndex = world.nextWaypointIndex,
                nextGateDistM = world.nextGateDistM,
                nextGateLabel = wp.label.ifEmpty { "GATE ${world.nextWaypointIndex}" },
                nextGateRelBearingDeg = world.nextGateRelBearingDeg,
                elapsedTimeMs = world.raceElapsedMs,
                bestLapTimeMs = world.bestLapTimeMs,
                nitroPercent = world.nitroReserve.toInt().coerceIn(0, 100),
                isBoostActive = world.isBoostActive,
                isAirborne = world.physics.isAirborne,
                isPlaning = world.physics.isPlaning,
                integrityPercent = world.physics.integrityPercent.toInt().coerceIn(0, 100),
                score = world.totalScore,
                wrongWay = world.isWrongWay,
                countdownLabel = world.countdownLabel,
                activeCallout = world.activeCalloutText,
                warningBanner = world.warningBannerText,
                playerPosX = world.physics.posX,
                playerPosZ = world.physics.posZ,
                playerHeadingDeg = world.physics.headingRad * (180.0 / PI).toFloat()
            )
            postMain { onHudUpdate(hud) }
        }

        val perfIntervalNs = if (diagnostics.gyroTestModeActive) 100_000_000L else 250_000_000L
        if ((vsyncNanos - lastPerfDispatchNanos) >= perfIntervalNs) {
            lastPerfDispatchNanos = vsyncNanos
            val perf = diagnostics.buildUiSnapshot()
            postMain { onPerfSnapshot(perf) }
        }
    }

    private inline fun postMain(crossinline block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { if (!released) block() }
        }
    }

    companion object {
        private const val MSG_START_VSYNC = 1
        private const val MSG_SET_PAUSED = 2
        private const val MSG_RELEASE = 3
    }
}
