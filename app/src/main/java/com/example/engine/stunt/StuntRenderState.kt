package com.example.engine.stunt

import android.content.Context
import android.hardware.display.DisplayManager
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import androidx.compose.runtime.Immutable
import com.example.data.SteeringMode
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.CountdownPhase
import com.example.engine.gl.FixedTimestepAccumulator
import com.example.engine.gl.GlFramePacer
import com.example.engine.gl.PerfMetricsSnapshot
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.ThreadSafeRaceInput
import com.example.model.StuntSegmentType
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sqrt

@Immutable
data class StuntHudSnapshot(
    val score: Int = 0,
    val comboMultiplier: Float = 1.0f,
    val speedKmh: Int = 0,
    val nitroAmount: Float = 100f,
    val isNitroActive: Boolean = false,
    val isAirborne: Boolean = false,
    val isRecovering: Boolean = false,
    val elapsedTimeMs: Long = 0L,
    val checkpointIdx: Int = 0,
    val totalCheckpoints: Int = 1,
    val progressFraction: Float = 0f,
    val totalTricks: Int = 0,
    val cleanLandings: Int = 0,
    val activeCallout: String = "",
    val crashBanner: String = "",
    val airPitchDeg: Float = 0f,
    val airRollDeg: Float = 0f,
    val airTimeSec: Float = 0f,
    val currentSegmentType: StuntSegmentType = StuntSegmentType.START_PAD
)

class StuntRenderSnapshot {
    var runTime: Float = 0f
    var countdownSec: Float = 0f
    var isCountdown: Boolean = false
    var isFinished: Boolean = false
    var isAirborne: Boolean = false
    var isRecovering: Boolean = false
    var cameraShake: Float = 0f

    var worldX: Float = 0f
    var worldY: Float = 24f
    var worldZ: Float = 0f
    var courseDist: Float = 0f
    var speedKmh: Float = 0f
    var steerInput: Float = 0f

    var basisRightX: Float = 1f; var basisRightY: Float = 0f; var basisRightZ: Float = 0f
    var basisUpX: Float = 0f; var basisUpY: Float = 1f; var basisUpZ: Float = 0f
    var basisFwdX: Float = 0f; var basisFwdY: Float = 0f; var basisFwdZ: Float = 1f

    var rollDeg: Float = 0f
    var pitchDeg: Float = 0f
    var driftAngle: Float = 0f
    var suspensionOffset: Float = 0f
    var wheelSpinRad: Float = 0f
    var isBraking: Boolean = false
    var isNitroActive: Boolean = false
    var isDrifting: Boolean = false

    var camPosX: Float = 0f; var camPosY: Float = 27f; var camPosZ: Float = -6f
    var camTargetX: Float = 0f; var camTargetY: Float = 25f; var camTargetZ: Float = 14f
    var camUpX: Float = 0f; var camUpY: Float = 1f; var camUpZ: Float = 0f
    var camFovDeg: Float = 58f

    fun copyFrom(other: StuntRenderSnapshot) {
        runTime = other.runTime
        countdownSec = other.countdownSec
        isCountdown = other.isCountdown
        isFinished = other.isFinished
        isAirborne = other.isAirborne
        isRecovering = other.isRecovering
        cameraShake = other.cameraShake

        worldX = other.worldX; worldY = other.worldY; worldZ = other.worldZ
        courseDist = other.courseDist
        speedKmh = other.speedKmh
        steerInput = other.steerInput

        basisRightX = other.basisRightX; basisRightY = other.basisRightY; basisRightZ = other.basisRightZ
        basisUpX = other.basisUpX; basisUpY = other.basisUpY; basisUpZ = other.basisUpZ
        basisFwdX = other.basisFwdX; basisFwdY = other.basisFwdY; basisFwdZ = other.basisFwdZ

        rollDeg = other.rollDeg
        pitchDeg = other.pitchDeg
        driftAngle = other.driftAngle
        suspensionOffset = other.suspensionOffset
        wheelSpinRad = other.wheelSpinRad
        isBraking = other.isBraking
        isNitroActive = other.isNitroActive
        isDrifting = other.isDrifting

        camPosX = other.camPosX; camPosY = other.camPosY; camPosZ = other.camPosZ
        camTargetX = other.camTargetX; camTargetY = other.camTargetY; camTargetZ = other.camTargetZ
        camUpX = other.camUpX; camUpY = other.camUpY; camUpZ = other.camUpZ
        camFovDeg = other.camFovDeg
    }

    fun interpolateFrom(prev: StuntRenderSnapshot, curr: StuntRenderSnapshot, alphaRaw: Float) {
        val a = alphaRaw.coerceIn(0f, 1f)
        val jumpDistSq = (curr.worldX - prev.worldX) * (curr.worldX - prev.worldX) +
            (curr.worldY - prev.worldY) * (curr.worldY - prev.worldY) +
            (curr.worldZ - prev.worldZ) * (curr.worldZ - prev.worldZ)

        if (a >= 0.999f || jumpDistSq > 144f || kotlin.math.abs(curr.runTime - prev.runTime) > 0.25f) {
            copyFrom(curr)
            return
        }

        runTime = prev.runTime + (curr.runTime - prev.runTime) * a
        countdownSec = prev.countdownSec + (curr.countdownSec - prev.countdownSec) * a
        isCountdown = curr.isCountdown
        isFinished = curr.isFinished
        isAirborne = curr.isAirborne
        isRecovering = curr.isRecovering
        cameraShake = prev.cameraShake + (curr.cameraShake - prev.cameraShake) * a

        worldX = prev.worldX + (curr.worldX - prev.worldX) * a
        worldY = prev.worldY + (curr.worldY - prev.worldY) * a
        worldZ = prev.worldZ + (curr.worldZ - prev.worldZ) * a
        courseDist = prev.courseDist + (curr.courseDist - prev.courseDist) * a
        speedKmh = prev.speedKmh + (curr.speedKmh - prev.speedKmh) * a
        steerInput = prev.steerInput + (curr.steerInput - prev.steerInput) * a

        // Interpolate & Gram-Schmidt orthonormalize 3D chassis basis vectors
        var fx = prev.basisFwdX + (curr.basisFwdX - prev.basisFwdX) * a
        var fy = prev.basisFwdY + (curr.basisFwdY - prev.basisFwdY) * a
        var fz = prev.basisFwdZ + (curr.basisFwdZ - prev.basisFwdZ) * a
        val fLen = sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-4f)
        fx /= fLen; fy /= fLen; fz /= fLen

        var ux = prev.basisUpX + (curr.basisUpX - prev.basisUpX) * a
        var uy = prev.basisUpY + (curr.basisUpY - prev.basisUpY) * a
        var uz = prev.basisUpZ + (curr.basisUpZ - prev.basisUpZ) * a
        val dotFU = fx * ux + fy * uy + fz * uz
        ux -= fx * dotFU; uy -= fy * dotFU; uz -= fz * dotFU
        val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-4f)
        ux /= uLen; uy /= uLen; uz /= uLen

        // right = up x forward
        var rx = uy * fz - uz * fy
        var ry = uz * fx - ux * fz
        var rz = ux * fy - uy * fx
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-4f)
        rx /= rLen; ry /= rLen; rz /= rLen

        basisFwdX = fx; basisFwdY = fy; basisFwdZ = fz
        basisUpX = ux; basisUpY = uy; basisUpZ = uz
        basisRightX = rx; basisRightY = ry; basisRightZ = rz

        rollDeg = prev.rollDeg + (curr.rollDeg - prev.rollDeg) * a
        pitchDeg = prev.pitchDeg + (curr.pitchDeg - prev.pitchDeg) * a
        driftAngle = prev.driftAngle + (curr.driftAngle - prev.driftAngle) * a
        suspensionOffset = prev.suspensionOffset + (curr.suspensionOffset - prev.suspensionOffset) * a
        wheelSpinRad = prev.wheelSpinRad + (curr.wheelSpinRad - prev.wheelSpinRad) * a
        isBraking = curr.isBraking
        isNitroActive = curr.isNitroActive
        isDrifting = curr.isDrifting

        camPosX = prev.camPosX + (curr.camPosX - prev.camPosX) * a
        camPosY = prev.camPosY + (curr.camPosY - prev.camPosY) * a
        camPosZ = prev.camPosZ + (curr.camPosZ - prev.camPosZ) * a
        camTargetX = prev.camTargetX + (curr.camTargetX - prev.camTargetX) * a
        camTargetY = prev.camTargetY + (curr.camTargetY - prev.camTargetY) * a
        camTargetZ = prev.camTargetZ + (curr.camTargetZ - prev.camTargetZ) * a
        val cux = prev.camUpX + (curr.camUpX - prev.camUpX) * a
        val cuy = prev.camUpY + (curr.camUpY - prev.camUpY) * a
        val cuz = prev.camUpZ + (curr.camUpZ - prev.camUpZ) * a
        val cuLen = sqrt(cux * cux + cuy * cuy + cuz * cuz).coerceAtLeast(1e-4f)
        camUpX = cux / cuLen; camUpY = cuy / cuLen; camUpZ = cuz / cuLen
        camFovDeg = prev.camFovDeg + (curr.camFovDeg - prev.camFovDeg) * a
    }
}

class StuntSimulationFrame {
    val prev = StuntRenderSnapshot()
    val curr = StuntRenderSnapshot()
    var alpha: Float = 1f
    var simTick: Long = 0L
    var targetPresentNanos: Long = 0L
}

class StuntTripleBuffer {
    private val slots = Array(3) { StuntSimulationFrame() }
    private var producerIdx: Int = 0
    private var consumerIdx: Int = 1
    private val sharedMiddle = AtomicInteger(encode(2, false))

    fun reset(initializer: (StuntSimulationFrame) -> Unit) {
        for (i in 0 until 3) initializer(slots[i])
        producerIdx = 0
        consumerIdx = 1
        sharedMiddle.set(encode(2, false))
    }

    fun acquireWriteSlot(): StuntSimulationFrame = slots[producerIdx]

    fun publishWriteSlot(): StuntSimulationFrame {
        val next = encode(producerIdx, true)
        val old = sharedMiddle.getAndSet(next)
        producerIdx = old and 0x03
        return slots[producerIdx]
    }

    fun acquireReadSlot(): StuntSimulationFrame {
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

class StuntFramePacer(
    context: Context,
    private val world: StuntGameWorld,
    private val inputState: ThreadSafeRaceInput,
    private val useTiltControlsProvider: () -> Boolean,
    private val tiltAngleProvider: () -> Float,
    val tripleBuffer: StuntTripleBuffer,
    val diagnostics: PerformanceDiagnostics,
    private val isRobolectric: Boolean,
    val qualityManager: AdaptiveQualityManager = AdaptiveQualityManager(context = context.applicationContext).apply {
        configureInitialFromHardware()
    },
    private val onHudUpdate: (StuntHudSnapshot) -> Unit,
    private val onCountdownPhase: (CountdownPhase) -> Unit,
    private val onCourseFinished: () -> Unit,
    private val onPerfSnapshot: (PerfMetricsSnapshot) -> Unit,
    private val pitchAngleProvider: () -> Float = { 0f },
    private val rollAngleProvider: () -> Float = { 0f },
    private val steeringModeProvider: () -> SteeringMode = {
        if (useTiltControlsProvider()) SteeringMode.TILT else SteeringMode.BUTTONS
    }
) {
    private val appContext = context.applicationContext
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val simThread: HandlerThread? = if (isRobolectric) null else {
        HandlerThread("ApexStuntSimThread", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    }

    private val accumulator = FixedTimestepAccumulator()
    private val prevScratch = StuntRenderSnapshot()
    private val currScratch = StuntRenderSnapshot()

    @Volatile private var released = false
    @Volatile private var paused = false
    @Volatile private var finishedDispatched = world.isCourseFinished
    @Volatile private var glSurfaceView: GLSurfaceView? = null
    @Volatile private var currentSurfaceHolder: SurfaceHolder? = null
    private val renderInFlight = AtomicBoolean(false)

    private var lastVsyncNanos = 0L
    private var lastHudDispatchNanos = 0L
    private var lastPerfDispatchNanos = 0L
    private var lastQualityEvalNanos = 0L
    private var lastRenderRequestNanos = 0L
    private var lastRenderCompletedNanos = 0L
    private var lastCountdownPhase = GlFramePacer.computeCountdownPhase(world.countdownSec)

    private var lastScore = -1
    private var lastAirborne = false
    private var lastRecovering = false
    private var lastCallout = ""
    private var lastCrashBanner = ""
    private var lastCp = -1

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
        world.writeRenderSnapshot(prevScratch, 0f)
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

    fun attachGlView(view: GLSurfaceView?) {
        glSurfaceView = view
    }

    fun onSurfaceAvailable(holder: SurfaceHolder?) {
        currentSurfaceHolder = holder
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
        currentSurfaceHolder = null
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
            val steer = inputState.currentSteer(steeringModeProvider(), tiltAngleProvider())
            world.writeRenderSnapshot(currScratch, steer)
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
        val steerMode = steeringModeProvider()
        val useTilt = steerMode == SteeringMode.TILT
        val steer = inputState.currentSteer(steerMode, tiltAngleProvider())
        world.physics.isAnalogSteerSource = (steerMode != SteeringMode.BUTTONS)
        world.physics.isTiltSteerSource = (
            useTilt &&
                !inputState.steerLeft &&
                !inputState.steerRight &&
                !inputState.analogSteerActive
            )
        val airPitch = if (useTilt) pitchAngleProvider() else 0f
        val airRoll = if (useTilt) rollAngleProvider() else null
        val steps = accumulator.advance(rawDelta) { fixedDt, _ ->
            prevScratch.copyFrom(currScratch)
            world.update(
                dt = fixedDt,
                steerInput = steer,
                throttleInput = inputState.throttle || world.isCountdown,
                brakeInput = inputState.brake,
                nitroInput = inputState.nitro,
                airPitchInput = airPitch,
                airRollInput = airRoll
            )
            val visualSteer = if (world.isCountdown) steer else world.physics.filteredSteerInput
            world.writeRenderSnapshot(currScratch, visualSteer)
        }
        if (steps > 0) {
            diagnostics.recordSimulationStep(System.nanoTime() - simStart, steps)
        }
        diagnostics.physicsSteerInput = steer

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
        val nextPhase = GlFramePacer.computeCountdownPhase(world.countdownSec)
        if (nextPhase != lastCountdownPhase) {
            lastCountdownPhase = nextPhase
            postMain { onCountdownPhase(nextPhase) }
        }
        if (world.isCourseFinished && !finishedDispatched) {
            finishedDispatched = true
            inputState.clearAll()
            postMain { onCourseFinished() }
        }

        val curScore = world.totalScore
        val curAir = world.physics.mode == StuntVehicleMode.AIRBORNE
        val curRec = world.physics.mode == StuntVehicleMode.RECOVERING
        val curCallout = world.activeCalloutText
        val curCrash = world.crashBannerText
        val curCp = world.currentCheckpointIdx
        val changed = curScore != lastScore || curAir != lastAirborne || curRec != lastRecovering ||
            curCallout != lastCallout || curCrash != lastCrashBanner || curCp != lastCp
        val elapsedMs = (vsyncNanos - lastHudDispatchNanos) / 1_000_000L
        if (changed || elapsedMs >= 75L || world.isCourseFinished) {
            lastHudDispatchNanos = vsyncNanos
            lastScore = curScore
            lastAirborne = curAir
            lastRecovering = curRec
            lastCallout = curCallout
            lastCrashBanner = curCrash
            lastCp = curCp
            val hud = StuntHudSnapshot(
                score = curScore,
                comboMultiplier = world.comboMultiplier,
                speedKmh = world.physics.speedKmh.toInt().coerceAtLeast(0),
                nitroAmount = world.nitroAmount,
                isNitroActive = world.isNitroActive || world.physics.boostPadTimer > 0f,
                isAirborne = curAir,
                isRecovering = curRec,
                elapsedTimeMs = world.elapsedTimeMs,
                checkpointIdx = curCp,
                totalCheckpoints = world.totalCheckpoints,
                progressFraction = world.copySafeProgress(),
                totalTricks = world.totalTricksCount,
                cleanLandings = world.cleanLandingsCount,
                activeCallout = curCallout,
                crashBanner = curCrash,
                airPitchDeg = world.physics.airPitchDeg,
                airRollDeg = world.physics.airRollDeg,
                airTimeSec = world.physics.airTimeSec,
                currentSegmentType = world.currentSegmentType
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
