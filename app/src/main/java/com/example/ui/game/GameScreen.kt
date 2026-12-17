package com.example.ui.game

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.data.SteeringMode
import com.example.data.TiltCalibrationProfile
import com.example.engine.ArcadeAudioFeedback
import com.example.engine.RacingGameWorld
import com.example.engine.TiltSensorManager
import com.example.engine.gl.CountdownPhase
import com.example.engine.gl.GlFramePacer
import com.example.engine.gl.PerfMetricsSnapshot
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.Race3DViewport
import com.example.engine.gl.ThreadSafeRaceInput
import com.example.engine.gl.TripleBufferExchange
import com.example.model.Track
import com.example.model.Vehicle
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.TelemetryWhite

private class VolatileControlMode(
    @Volatile var useTilt: Boolean,
    @Volatile var steeringMode: SteeringMode
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun GameScreen(
    track: Track,
    vehicle: Vehicle,
    preferences: GamePreferences,
    onFinishRace: () -> Unit,
    onNavigateNextTrack: () -> Unit,
    onNavigateHome: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRobolectric = remember {
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val audioFeedback = remember {
        ArcadeAudioFeedback(context.applicationContext).apply {
            soundEnabled = preferences.soundEnabled
            hapticsEnabled = preferences.hapticsEnabled
        }
    }

    val tiltSensorManager = remember {
        TiltSensorManager(context.applicationContext).apply {
            sensitivity = preferences.tiltSensitivity
            deadzoneDeg = preferences.gyroDeadzoneDeg
            invertTilt = preferences.invertTiltSteering
            invertPitch = preferences.invertGyroPitch
            invertRoll = preferences.invertGyroRoll
            bindPreferences(preferences, TiltCalibrationProfile.RACING)
        }
    }

    var steeringMode by remember { mutableStateOf(preferences.steeringMode) }
    val gyroTestModeEnabled by GamePreferences.gyroTestModeState.collectAsState()
    val effectiveSteeringMode = if (gyroTestModeEnabled) SteeringMode.TILT else steeringMode
    val effectiveUseTiltControls = effectiveSteeringMode == SteeringMode.TILT
    var steeringAssistMode by remember { mutableStateOf(preferences.steeringAssistMode) }
    val controlModeHolder = remember { VolatileControlMode(effectiveUseTiltControls, effectiveSteeringMode) }
    var showPerfOverlay by remember { mutableStateOf(preferences.showPerformanceOverlay) }

    val inputState = remember { ThreadSafeRaceInput() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (!windowFocused) inputState.clearAll()
    }

    var isPaused by remember { mutableStateOf(false) }
    var isNewRecord by remember { mutableStateOf(false) }
    var recordSaved by remember { mutableStateOf(false) }
    var isRaceFinished by remember { mutableStateOf(false) }
    var countdownPhase by remember { mutableStateOf(CountdownPhase.READY) }

    val world = remember(track.id, vehicle.id) {
        val initialBest = preferences.getBestLapTimeMs(track.id)
        val initialGhost = preferences.getGhostReplay(track.id)
        RacingGameWorld(
            track = track,
            playerVehicle = vehicle,
            initialBestLapMs = initialBest,
            initialGhostReplay = initialGhost,
            audioFeedback = audioFeedback,
            onNewBestLapCallback = { newBest, replay ->
                preferences.setBestLapTimeMs(track.id, newBest)
                if (replay != null) {
                    preferences.saveGhostReplay(replay)
                }
                mainHandler.post { isNewRecord = true }
            }
        ).apply {
            this.gyroTestModeEnabled = preferences.gyroTestModeEnabled
            configureAssists(
                steeringAssist = preferences.steeringAssistMode,
                stabilityAssist = preferences.stabilityAssist,
                tractionControl = preferences.tractionControl
            )
            configureControlTuning(
                steeringSensitivity = preferences.steeringSensitivity,
                steeringResponseCurve = preferences.steeringResponseCurve,
                cameraFollowStrength = preferences.cameraFollowStrength,
                isAnalogSource = (if (preferences.gyroTestModeEnabled) SteeringMode.TILT else preferences.steeringMode) != SteeringMode.BUTTONS
            )
        }
    }

    val tripleBuffer = remember(world) { TripleBufferExchange() }
    val diagnostics = remember(world) {
        PerformanceDiagnostics().apply {
            gyroSensor = tiltSensorManager
            showGyroDiagnostics = effectiveUseTiltControls
            gyroTestModeActive = preferences.gyroTestModeEnabled
            effectiveSteeringAssist = preferences.effectiveSteeringAssistMode()
            effectiveStabilityAssist = preferences.effectiveStabilityAssist()
            effectiveTractionControl = preferences.effectiveTractionControl()
        }
    }
    val qualityManager = remember(world) {
        com.example.engine.gl.AdaptiveQualityManager(context = context.applicationContext).apply {
            configureInitialFromHardware()
        }
    }
    val radarTickState = remember(world) { mutableLongStateOf(0L) }

    var hudSnapshot by remember(track.id, vehicle.id) {
        mutableStateOf(
            HudSnapshot(
                position = world.finishPosition,
                currentLap = world.currentLap,
                totalLaps = track.laps,
                speedKmh = 0,
                nitroAmount = world.nitroAmount,
                bestLapTimeMs = world.bestLapTimeMs
            )
        )
    }
    var perfSnapshot by remember(world) {
        mutableStateOf(diagnostics.buildUiSnapshot())
    }

    val pacer = remember(world) {
        GlFramePacer(
            context = context.applicationContext,
            world = world,
            inputState = inputState,
            useTiltControlsProvider = { controlModeHolder.useTilt },
            tiltAngleProvider = { tiltSensorManager.steerInput.value },
            tripleBuffer = tripleBuffer,
            diagnostics = diagnostics,
            isRobolectric = isRobolectric,
            qualityManager = qualityManager,
            onHudUpdate = { hudSnapshot = it },
            onRadarTick = { radarTickState.longValue += 1L },
            onCountdownPhase = { countdownPhase = it },
            onRaceFinished = { isRaceFinished = true },
            onPerfSnapshot = { perfSnapshot = it },
            steeringModeProvider = { controlModeHolder.steeringMode }
        )
    }

    // Release audio cleanly when leaving GameScreen
    DisposableEffect(Unit) {
        onDispose {
            audioFeedback.release()
        }
    }

    // Attach FrameMetrics + release dedicated simulation thread & pacer cleanly per race session
    DisposableEffect(pacer) {
        diagnostics.attachWindowMetrics(activity)
        onDispose {
            diagnostics.detachWindowMetrics(activity)
            pacer.release()
        }
    }

    // Synchronize simulation thread & Choreographer pacing with pause / race-finish state
    DisposableEffect(pacer, isPaused, isRaceFinished) {
        val blocked = isPaused || isRaceFinished
        pacer.setPaused(blocked)
        if (!blocked) {
            pacer.start()
        }
        onDispose {}
    }

    // Robolectric Compose TestClock driver (only runs in local JVM tests)
    if (isRobolectric) {
        LaunchedEffect(pacer, isPaused, isRaceFinished, track.id, vehicle.id) {
            if (isPaused || isRaceFinished) return@LaunchedEffect
            while (true) {
                withFrameNanos { frameTimeNanos ->
                    pacer.stepTestFrame(frameTimeNanos)
                }
            }
        }
    }

    // Synchronize runtime assists, Gyro Test Mode & diagnostics without mutating saved preferences
    fun syncControlAndAssistState() {
        val testActive = preferences.gyroTestModeEnabled
        val activeSteerMode = if (testActive) SteeringMode.TILT else steeringMode
        val activeTilt = activeSteerMode == SteeringMode.TILT
        controlModeHolder.steeringMode = activeSteerMode
        controlModeHolder.useTilt = activeTilt
        world.gyroTestModeEnabled = testActive
        world.configureAssists(
            steeringAssist = preferences.steeringAssistMode,
            stabilityAssist = preferences.stabilityAssist,
            tractionControl = preferences.tractionControl
        )
        world.configureControlTuning(
            steeringSensitivity = preferences.steeringSensitivity,
            steeringResponseCurve = preferences.steeringResponseCurve,
            cameraFollowStrength = preferences.cameraFollowStrength,
            isAnalogSource = activeSteerMode != SteeringMode.BUTTONS
        )
        diagnostics.showGyroDiagnostics = activeTilt || testActive
        diagnostics.gyroTestModeActive = testActive
        diagnostics.effectiveSteeringAssist = preferences.effectiveSteeringAssistMode()
        diagnostics.effectiveStabilityAssist = preferences.effectiveStabilityAssist()
        diagnostics.effectiveTractionControl = preferences.effectiveTractionControl()
        perfSnapshot = diagnostics.buildUiSnapshot()
    }

    LaunchedEffect(gyroTestModeEnabled, steeringMode, steeringAssistMode) {
        syncControlAndAssistState()
    }

    // Manage sensor lifecycle based on control mode, Gyro Test Mode, pause state, and race state
    DisposableEffect(steeringMode, gyroTestModeEnabled, isPaused, isRaceFinished) {
        val tiltActive = effectiveUseTiltControls
        controlModeHolder.useTilt = tiltActive
        controlModeHolder.steeringMode = effectiveSteeringMode
        diagnostics.showGyroDiagnostics = tiltActive
        diagnostics.gyroTestModeActive = gyroTestModeEnabled
        if (tiltActive && !isPaused && !isRaceFinished) {
            tiltSensorManager.sensitivity = preferences.tiltSensitivity
            tiltSensorManager.deadzoneDeg = preferences.gyroDeadzoneDeg
            tiltSensorManager.invertTilt = preferences.invertTiltSteering
            tiltSensorManager.invertPitch = preferences.invertGyroPitch
            tiltSensorManager.invertRoll = preferences.invertGyroRoll
            tiltSensorManager.start()
        } else {
            tiltSensorManager.stop()
        }
        onDispose {
            tiltSensorManager.stop()
        }
    }

    // Lifecycle awareness for app backgrounding / foregrounding
    DisposableEffect(lifecycleOwner, pacer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    Log.d("ApexOverdrive", "GameScreen $event")
                    inputState.clearAll()
                    tiltSensorManager.stop()
                    audioFeedback.pause()
                    pacer.setPaused(true)
                    if (event == Lifecycle.Event.ON_PAUSE && !world.isRaceFinished) {
                        isPaused = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    Log.d("ApexOverdrive", "GameScreen ON_RESUME")
                    steeringMode = preferences.steeringMode
                    steeringAssistMode = preferences.steeringAssistMode
                    audioFeedback.soundEnabled = preferences.soundEnabled
                    audioFeedback.hapticsEnabled = preferences.hapticsEnabled
                    tiltSensorManager.sensitivity = preferences.tiltSensitivity
                    tiltSensorManager.deadzoneDeg = preferences.gyroDeadzoneDeg
                    tiltSensorManager.invertTilt = preferences.invertTiltSteering
                    tiltSensorManager.invertPitch = preferences.invertGyroPitch
                    tiltSensorManager.invertRoll = preferences.invertGyroRoll
                    syncControlAndAssistState()
                    if ((steeringMode == SteeringMode.TILT || preferences.gyroTestModeEnabled) && !isPaused && !world.isRaceFinished) {
                        tiltSensorManager.start()
                    }
                    if (!isPaused && !world.isRaceFinished) {
                        pacer.setPaused(false)
                        pacer.start()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        if (world.isRaceFinished) {
            onNavigateHome()
        } else {
            inputState.clearAll()
            isPaused = true
        }
    }

    // Save records on race completion (thread-safe read via getBestCompletedLapMs)
    LaunchedEffect(isRaceFinished) {
        if (isRaceFinished && !recordSaved) {
            recordSaved = true
            val bestLap = world.getBestCompletedLapMs()
            if (bestLap > 0L) {
                val wasBest = preferences.setBestLapTimeMs(track.id, bestLap)
                if (wasBest) isNewRecord = true
            }
            preferences.setTrackHighScore(track.id, world.raceScore)
            val medal = when (world.finishPosition) {
                1 -> Medal.GOLD
                2 -> Medal.SILVER
                3 -> Medal.BRONZE
                else -> Medal.NONE
            }
            preferences.setTrackMedal(track.id, medal)
            preferences.totalRaces += 1
            if (world.finishPosition == 1) {
                preferences.totalWins += 1
            }
            preferences.totalDistanceKm += (world.trackLength * 0.1f * track.laps) / 1000f
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (t: Throwable) {
            Log.d("ApexOverdrive", "Keyboard focus request skipped: ${t.message}")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { event ->
                val isDown = event.type == KeyEventType.KeyDown
                when (event.key) {
                    Key.DirectionLeft, Key.A -> {
                        inputState.steerLeft = isDown
                        true
                    }
                    Key.DirectionRight, Key.D -> {
                        inputState.steerRight = isDown
                        true
                    }
                    Key.DirectionUp, Key.W -> {
                        inputState.throttle = isDown
                        true
                    }
                    Key.DirectionDown, Key.S -> {
                        inputState.brake = isDown
                        true
                    }
                    Key.Spacebar, Key.ShiftLeft, Key.ShiftRight -> {
                        inputState.nitro = isDown
                        true
                    }
                    Key.Escape, Key.Back -> {
                        if (isDown && !isRaceFinished) {
                            inputState.clearAll()
                            isPaused = !isPaused
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        // 1. Hardware-Accelerated OpenGL ES 3D Viewport (paced by GlFramePacer + TripleBuffer)
        Race3DViewport(
            world = world,
            tripleBuffer = tripleBuffer,
            diagnostics = diagnostics,
            isPaused = isPaused,
            qualityManager = qualityManager,
            onGlViewReady = { pacer.attachGlView(it) },
            onSurfaceAvailable = { pacer.onSurfaceAvailable(it) },
            onRenderFinished = { pacer.onGlRenderFinished() },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Telemetry HUD (~12.5 Hz text + ~15 Hz Draw-phase mini-map)
        GameTopHud(
            hud = hudSnapshot,
            world = world,
            frameTickProvider = { radarTickState.longValue },
            onPauseClick = {
                inputState.clearAll()
                isPaused = true
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // 2b. Optional Developer Telemetry Overlay or Dedicated Gyro Test Mode Overlay
        if (showPerfOverlay) {
            GamePerfOverlay(
                perf = perfSnapshot,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 104.dp, end = 10.dp)
            )
        } else if (gyroTestModeEnabled) {
            GyroTestOverlay(
                perf = perfSnapshot,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 104.dp, end = 10.dp)
            )
        }

        // 3. On-Screen Controls Overlay
        GameControlsOverlay(
            useTiltControls = effectiveUseTiltControls,
            tiltAngleProvider = { tiltSensorManager.steerInput.value },
            onSteerLeft = { inputState.steerLeft = it },
            onSteerRight = { inputState.steerRight = it },
            onThrottle = { inputState.throttle = it },
            onBrake = { inputState.brake = it },
            onNitro = { inputState.nitro = it },
            onCalibrateTilt = { tiltSensorManager.calibrateNeutral() },
            steeringMode = effectiveSteeringMode,
            onAnalogSteer = { value, active ->
                inputState.analogSteer = value
                inputState.analogSteerActive = active
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // 4. Motorsport Start Gantry Countdown Overlay
        if (countdownPhase != CountdownPhase.DONE) {
            val countText = when (countdownPhase) {
                CountdownPhase.READY -> "READY"
                CountdownPhase.THREE -> "3"
                CountdownPhase.TWO -> "2"
                CountdownPhase.ONE -> "1"
                CountdownPhase.GO -> "GO!"
                CountdownPhase.DONE -> ""
            }
            val countColor = when (countdownPhase) {
                CountdownPhase.GO -> RaceGreen
                CountdownPhase.READY -> ElectricBlue
                else -> GoldMedal
            }
            val litLights = when (countdownPhase) {
                CountdownPhase.READY -> 1
                CountdownPhase.THREE -> 2
                CountdownPhase.TWO -> 3
                CountdownPhase.ONE -> 4
                CountdownPhase.GO -> 5
                CountdownPhase.DONE -> 0
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PitBlack.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CarbonSurface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, HairlineStrong)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 20.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            for (idx in 1..5) {
                                val isLit = idx <= litLights
                                val lightColor = when {
                                    countdownPhase == CountdownPhase.GO -> RaceGreen
                                    isLit -> ApexRed
                                    else -> Color(0xFF262A34)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(lightColor)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = countText,
                            fontFamily = MotorsportDisplayFont,
                            fontSize = if (countText.length > 2) 40.sp else 64.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            color = countColor
                        )
                    }
                }
            }
        }

        // 5. Pause Dialog
        if (isPaused) {
            GamePauseDialog(
                useTiltControls = effectiveUseTiltControls,
                onToggleControls = { enabled ->
                    val nextMode = if (enabled) SteeringMode.TILT else SteeringMode.ANALOG
                    steeringMode = nextMode
                    preferences.steeringMode = nextMode
                    syncControlAndAssistState()
                    inputState.clearAll()
                },
                soundEnabled = preferences.soundEnabled,
                onToggleSound = {
                    preferences.soundEnabled = it
                    audioFeedback.soundEnabled = it
                },
                hapticsEnabled = preferences.hapticsEnabled,
                onToggleHaptics = {
                    preferences.hapticsEnabled = it
                    audioFeedback.hapticsEnabled = it
                },
                showPerfOverlay = showPerfOverlay,
                onTogglePerfOverlay = {
                    showPerfOverlay = it
                    preferences.showPerformanceOverlay = it
                },
                steeringAssistMode = steeringAssistMode,
                onSteeringAssistChange = { mode ->
                    steeringAssistMode = mode
                    preferences.steeringAssistMode = mode
                    syncControlAndAssistState()
                },
                gyroTestModeEnabled = gyroTestModeEnabled,
                onToggleGyroTestMode = { enabled ->
                    preferences.gyroTestModeEnabled = enabled
                    syncControlAndAssistState()
                    inputState.clearAll()
                },
                steeringMode = steeringMode,
                onSteeringModeChange = { nextMode ->
                    steeringMode = nextMode
                    preferences.steeringMode = nextMode
                    syncControlAndAssistState()
                    inputState.clearAll()
                },
                onCalibrateGyro = { tiltSensorManager.calibrateNeutral() },
                onResume = {
                    steeringMode = preferences.steeringMode
                    steeringAssistMode = preferences.steeringAssistMode
                    syncControlAndAssistState()
                    isPaused = false
                },
                onRestart = {
                    isPaused = false
                    onFinishRace()
                },
                onExit = onNavigateHome
            )
        }

        // 6. Results Dialog
        if (isRaceFinished) {
            GameResultsDialog(
                world = world,
                isNewRecord = isNewRecord,
                onRestart = onFinishRace,
                onNextTrack = onNavigateNextTrack,
                onHome = onNavigateHome
            )
        }
    }
}
