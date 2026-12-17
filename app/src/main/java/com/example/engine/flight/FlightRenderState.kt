package com.example.engine.flight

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
import com.example.engine.gl.GlFramePacer
import com.example.engine.gl.PerfMetricsSnapshot
import com.example.engine.gl.PerformanceDiagnostics
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

class ThreadSafeFlightInput {
    @Volatile var pitchUp: Boolean = false
    @Volatile var pitchDown: Boolean = false
    @Volatile var rollLeft: Boolean = false
    @Volatile var rollRight: Boolean = false
    @Volatile var yawLeft: Boolean = false
    @Volatile var yawRight: Boolean = false
    @Volatile var analogPitch: Float = 0f
    @Volatile var analogRoll: Float = 0f
    @Volatile var analogStickActive: Boolean = false
    @Volatile var throttleUp: Boolean = false
    @Volatile var throttleDown: Boolean = false
    @Volatile var brake: Boolean = false
    @Volatile var boost: Boolean = false

    fun effectivePitch(useTilt: Boolean, gyroPitch: Float): Float {
        val touch = when {
            pitchUp && !pitchDown -> 1f
            pitchDown && !pitchUp -> -1f
            else -> 0f
        }
        if (touch != 0f) return touch
        if (analogStickActive && !analogPitch.isNaN() && !analogPitch.isInfinite()) {
            return analogPitch.coerceIn(-1f, 1f)
        }
        return if (useTilt && !gyroPitch.isNaN() && !gyroPitch.isInfinite()) {
            gyroPitch.coerceIn(-1f, 1f)
        } else 0f
    }

    fun effectiveRoll(useTilt: Boolean, gyroRoll: Float): Float {
        val touch = when {
            rollLeft && !rollRight -> -1f
            rollRight && !rollLeft -> 1f
            else -> 0f
        }
        if (touch != 0f) return touch
        if (analogStickActive && !analogRoll.isNaN() && !analogRoll.isInfinite()) {
            return analogRoll.coerceIn(-1f, 1f)
        }
        return if (useTilt && !gyroRoll.isNaN() && !gyroRoll.isInfinite()) {
            gyroRoll.coerceIn(-1f, 1f)
        } else 0f
    }

    fun effectiveYaw(): Float = when {
        yawLeft && !yawRight -> -1f
        yawRight && !yawLeft -> 1f
        else -> 0f
    }

    fun clearAll() {
        pitchUp = false; pitchDown = false
        rollLeft = false; rollRight = false
        yawLeft = false; yawRight = false
        analogPitch = 0f; analogRoll = 0f; analogStickActive = false
        throttleUp = false; throttleDown = false
        brake = false; boost = false
    }
}

@Immutable
data class FlightHudSnapshot(
    val airspeedKmh: Int = 0,
    val altitudeM: Int = 0,
    val verticalSpeedMs: Float = 0f,
    val headingDeg: Int = 0,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val throttlePercent: Int = 75,
    val gearDeployed: Boolean = true,
    val flapStage: Int = 1,
    val isGrounded: Boolean = true,
    val isStallWarning: Boolean = false,
    val isStalling: Boolean = false,
    val isAirbraking: Boolean = false,
    val boostPercent: Int = 100,
    val isBoostActive: Boolean = false,
    val score: Int = 0,
    val gatesCleared: Int = 0,
    val totalGates: Int = 0,
    val elapsedTimeMs: Long = 0L,
    val activeCallout: String = "",
    val warningBanner: String = "",
    val nextGateLabel: String = "",
    val nextGateDistM: Int = 0,
    val phase: FlightPhase = FlightPhase.TAKEOFF_ROLL
)

class FlightRenderSnapshot {
    var runTime: Float = 0f
    var isFinished: Boolean = false
    var isCrashed: Boolean = false
    var isStalling: Boolean = false
    var isBoostActive: Boolean = false
    var posX: Float = 0f; var posY: Float = 2f; var posZ: Float = 0f
    var rightX: Float = 1f; var rightY: Float = 0f; var rightZ: Float = 0f
    var upX: Float = 0f; var upY: Float = 1f; var upZ: Float = 0f
    var fwdX: Float = 0f; var fwdY: Float = 0f; var fwdZ: Float = 1f
    var propSpinDeg: Float = 0f
    var gearDeployFraction: Float = 1f
    var throttle: Float = 0.7f
    var airspeedKmh: Float = 0f
    var activeGateIndex: Int = 0
    var camPosX: Float = 0f; var camPosY: Float = 12f; var camPosZ: Float = -20f
    var camTargetX: Float = 0f; var camTargetY: Float = 8f; var camTargetZ: Float = 30f
    var camUpX: Float = 0f; var camUpY: Float = 1f; var camUpZ: Float = 0f
    var camFovDeg: Float = 60f

    fun copyFrom(o: FlightRenderSnapshot) {
        runTime = o.runTime
        isFinished = o.isFinished
        isCrashed = o.isCrashed
        isStalling = o.isStalling
        isBoostActive = o.isBoostActive
        posX = o.posX; posY = o.posY; posZ = o.posZ
        rightX = o.rightX; rightY = o.rightY; rightZ = o.rightZ
        upX = o.upX; upY = o.upY; upZ = o.upZ
        fwdX = o.fwdX; fwdY = o.fwdY; fwdZ = o.fwdZ
        propSpinDeg = o.propSpinDeg
        gearDeployFraction = o.gearDeployFraction
        throttle = o.throttle
        airspeedKmh = o.airspeedKmh
        activeGateIndex = o.activeGateIndex
        camPosX = o.camPosX; camPosY = o.camPosY; camPosZ = o.camPosZ
        camTargetX = o.camTargetX; camTargetY = o.camTargetY; camTargetZ = o.camTargetZ
        camUpX = o.camUpX; camUpY = o.camUpY; camUpZ = o.camUpZ
        camFovDeg = o.camFovDeg
    }

    fun interpolateFrom(a: FlightRenderSnapshot, b: FlightRenderSnapshot, alpha: Float) {
        val t = alpha.coerceIn(0f, 1f)
        fun lerp(x: Float, y: Float) = x + (y - x) * t
        runTime = lerp(a.runTime, b.runTime)
        isFinished = b.isFinished
        isCrashed = b.isCrashed
        isStalling = b.isStalling
        isBoostActive = b.isBoostActive
        posX = lerp(a.posX, b.posX); posY = lerp(a.posY, b.posY); posZ = lerp(a.posZ, b.posZ)

        rightX = lerp(a.rightX, b.rightX); rightY = lerp(a.rightY, b.rightY); rightZ = lerp(a.rightZ, b.rightZ)
        val rLen = sqrt(rightX * rightX + rightY * rightY + rightZ * rightZ).coerceAtLeast(1e-4f)
        rightX /= rLen; rightY /= rLen; rightZ /= rLen

        upX = lerp(a.upX, b.upX); upY = lerp(a.upY, b.upY); upZ = lerp(a.upZ, b.upZ)
        val uLen = sqrt(upX * upX + upY * upY + upZ * upZ).coerceAtLeast(1e-4f)
        upX /= uLen; upY /= uLen; upZ /= uLen

        fwdX = lerp(a.fwdX, b.fwdX); fwdY = lerp(a.fwdY, b.fwdY); fwdZ = lerp(a.fwdZ, b.fwdZ)
        val fLen = sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ).coerceAtLeast(1e-4f)
        fwdX /= fLen; fwdY /= fLen; fwdZ /= fLen

        val dp = ((b.propSpinDeg - a.propSpinDeg + 540f) % 360f) - 180f
        propSpinDeg = (a.propSpinDeg + dp * t + 360f) % 360f
        gearDeployFraction = lerp(a.gearDeployFraction, b.gearDeployFraction)
        throttle = lerp(a.throttle, b.throttle)
        airspeedKmh = lerp(a.airspeedKmh, b.airspeedKmh)
        activeGateIndex = b.activeGateIndex
        camPosX = lerp(a.camPosX, b.camPosX); camPosY = lerp(a.camPosY, b.camPosY); camPosZ = lerp(a.camPosZ, b.camPosZ)
        camTargetX = lerp(a.camTargetX, b.camTargetX); camTargetY = lerp(a.camTargetY, b.camTargetY); camTargetZ = lerp(a.camTargetZ, b.camTargetZ)
        camUpX = lerp(a.camUpX, b.camUpX); camUpY = lerp(a.camUpY, b.camUpY); camUpZ = lerp(a.camUpZ, b.camUpZ)
        camFovDeg = lerp(a.camFovDeg, b.camFovDeg)
    }
}

class FlightSimulationFrame {
    val prev = FlightRenderSnapshot()
    val curr = FlightRenderSnapshot()
    @Volatile var alpha: Float = 1f
    @Volatile var simTick: Long = 0L
}

class FlightTripleBuffer {
    private val slots = Array(3) { FlightSimulationFrame() }
    private var producerIdx = 0
    private var consumerIdx = 1
    private val sharedMiddle = AtomicInteger(encode(2, false))

    fun reset(initBlock: (FlightSimulationFrame) -> Unit) {
        for (slot in slots) initBlock(slot)
        producerIdx = 0
        consumerIdx = 1
        sharedMiddle.set(encode(2, false))
    }

    fun acquireWriteSlot(): FlightSimulationFrame = slots[producerIdx]

    fun publishWriteSlot(): FlightSimulationFrame {
        val next = encode(producerIdx, true)
        val old = sharedMiddle.getAndSet(next)
        producerIdx = old and 0x03
        return slots[producerIdx]
    }

    fun acquireReadSlot(): FlightSimulationFrame {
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

class FlightFramePacer(
    context: Context,
    private val world: FlightGameWorld,
    private val inputState: ThreadSafeFlightInput,
    private val useTiltControlsProvider: () -> Boolean,
    private val pitchProvider: () -> Float,
    private val rollProvider: () -> Float,
    val tripleBuffer: FlightTripleBuffer,
    val diagnostics: PerformanceDiagnostics,
    private val isRobolectric: Boolean,
    val qualityManager: AdaptiveQualityManager = AdaptiveQualityManager(context = context.applicationContext).apply {
        configureInitialFromHardware()
    },
    private val onHudUpdate: (FlightHudSnapshot) -> Unit,
    private val onMissionFinished: () -> Unit,
    private val onPerfSnapshot: (PerfMetricsSnapshot) -> Unit
) {
    private val appContext = context.applicationContext
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val simThread: HandlerThread? = if (isRobolectric) null else {
        HandlerThread("ApexFlightSimThread", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    }

    private val accumulator = FixedTimestepAccumulator()
    private val prevScratch = FlightRenderSnapshot()
    private val currScratch = FlightRenderSnapshot()

    @Volatile private var released = false
    @Volatile private var paused = false
    @Volatile private var finishedDispatched = world.isMissionComplete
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
        val pitchIn = inputState.effectivePitch(useTilt, pitchProvider())
        val rollIn = inputState.effectiveRoll(useTilt, rollProvider())
        val yawIn = inputState.effectiveYaw()
        world.physics.isTiltControlSource = (
            useTilt &&
                !inputState.pitchUp &&
                !inputState.pitchDown &&
                !inputState.rollLeft &&
                !inputState.rollRight &&
                !inputState.analogStickActive
            )

        val steps = accumulator.advance(rawDelta) { fixedDt, _ ->
            prevScratch.copyFrom(currScratch)
            world.update(
                dt = fixedDt,
                pitchInput = pitchIn,
                rollInput = rollIn,
                yawInput = yawIn,
                throttleUp = inputState.throttleUp,
                throttleDown = inputState.throttleDown,
                brakeHeld = inputState.brake,
                boostHeld = inputState.boost
            )
            world.writeRenderSnapshot(currScratch)
        }
        if (steps > 0) {
            diagnostics.recordSimulationStep(System.nanoTime() - simStart, steps)
        }
        diagnostics.physicsSteerInput = rollIn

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
        if (world.isMissionComplete && !finishedDispatched) {
            finishedDispatched = true
            inputState.clearAll()
            postMain { onMissionFinished() }
        }

        val elapsedMs = (vsyncNanos - lastHudDispatchNanos) / 1_000_000L
        if (elapsedMs >= 66L || world.isMissionComplete) {
            lastHudDispatchNanos = vsyncNanos
            val curGate = world.gates.getOrNull(world.currentGateIndex)
            val nextDist = if (curGate != null) {
                val dx = curGate.x - world.physics.posX
                val dy = curGate.y - world.physics.posY
                val dz = curGate.z - world.physics.posZ
                sqrt(dx * dx + dy * dy + dz * dz).toInt()
            } else 0
            val nextLabel = curGate?.label ?: if (world.physics.hasTakenOff) "LAND RUNWAY 09" else "TAKEOFF RWY 09"

            val hud = FlightHudSnapshot(
                airspeedKmh = world.physics.airspeedKmh.toInt().coerceAtLeast(0),
                altitudeM = world.physics.posY.toInt().coerceAtLeast(0),
                verticalSpeedMs = world.physics.verticalSpeedMs,
                headingDeg = world.physics.compassHeadingDeg,
                pitchDeg = world.physics.pitchDeg,
                rollDeg = world.physics.rollDeg,
                throttlePercent = (world.physics.throttle * 100f).toInt().coerceIn(0, 100),
                gearDeployed = world.physics.gearDeployed,
                flapStage = world.physics.flapStage,
                isGrounded = world.physics.isGrounded,
                isStallWarning = world.physics.isStallWarning,
                isStalling = world.physics.isStalling,
                isAirbraking = world.physics.isAirbraking,
                boostPercent = world.boostReserve.toInt().coerceIn(0, 100),
                isBoostActive = world.isBoostActive,
                score = world.totalScore,
                gatesCleared = world.gatesCleared,
                totalGates = world.gates.size,
                elapsedTimeMs = world.elapsedTimeMs,
                activeCallout = world.activeCalloutText,
                warningBanner = world.warningBannerText,
                nextGateLabel = nextLabel,
                nextGateDistM = nextDist,
                phase = world.physics.phase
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
