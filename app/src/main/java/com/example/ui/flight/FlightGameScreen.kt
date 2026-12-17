package com.example.ui.flight

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.FlightControlMode
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.data.TiltCalibrationProfile
import com.example.engine.ArcadeAudioFeedback
import com.example.engine.TiltSensorManager
import com.example.engine.flight.Flight3DViewport
import com.example.engine.flight.FlightFramePacer
import com.example.engine.flight.FlightGameWorld
import com.example.engine.flight.FlightHudSnapshot
import com.example.engine.flight.FlightTripleBuffer
import com.example.engine.flight.ThreadSafeFlightInput
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.PerformanceDiagnostics
import com.example.model.Aircraft
import com.example.model.FlightCourse
import com.example.ui.game.GamePauseDialog
import com.example.ui.game.GamePerfOverlay
import com.example.ui.game.GyroTestOverlay

private class FlightControlModeHolder(@Volatile var useTilt: Boolean)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun FlightGameScreen(
    course: FlightCourse,
    aircraft: Aircraft,
    preferences: GamePreferences,
    onRestartMission: () -> Unit,
    onNavigateNextMission: () -> Unit,
    onNavigateBackToMissions: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val isRobolectric = remember {
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    }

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
            bindPreferences(preferences, TiltCalibrationProfile.FLIGHT)
        }
    }

    var useTiltControls by remember { mutableStateOf(preferences.flightControlMode == FlightControlMode.TILT) }
    val gyroTestModeEnabled by GamePreferences.gyroTestModeState.collectAsState()
    val effectiveUseTilt = useTiltControls || gyroTestModeEnabled
    val controlModeHolder = remember { FlightControlModeHolder(effectiveUseTilt) }
    var showPerfOverlay by remember { mutableStateOf(preferences.showPerformanceOverlay) }

    val inputState = remember { ThreadSafeFlightInput() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (!windowFocused) inputState.clearAll()
    }

    var isPaused by remember { mutableStateOf(false) }
    var isMissionFinished by remember { mutableStateOf(false) }
    var isNewHighScore by remember { mutableStateOf(false) }
    var recordSaved by remember { mutableStateOf(false) }
    var earnedMedal by remember { mutableStateOf(Medal.NONE) }

    val world = remember(course.id, aircraft.id) {
        FlightGameWorld(
            course = course,
            aircraft = aircraft,
            initialBestScore = preferences.getFlightBestScore(course.id),
            initialBestTimeMs = preferences.getFlightBestTimeMs(course.id),
            audioFeedback = audioFeedback
        ).apply {
            configureControlTuning(
                controlSensitivity = preferences.steeringSensitivity,
                responseCurve = preferences.steeringResponseCurve,
                cameraFollowStrength = preferences.cameraFollowStrength
            )
        }
    }

    val tripleBuffer = remember(world) { FlightTripleBuffer() }
    val diagnostics = remember(world) {
        PerformanceDiagnostics().apply {
            gyroSensor = tiltSensorManager
            showGyroDiagnostics = effectiveUseTilt
            gyroTestModeActive = gyroTestModeEnabled
        }
    }
    val qualityManager = remember(world) {
        AdaptiveQualityManager(context = context.applicationContext).apply {
            configureInitialFromHardware()
        }
    }

    var hudSnapshot by remember(course.id, aircraft.id) {
        mutableStateOf(
            FlightHudSnapshot(
                gearDeployed = world.physics.gearDeployed,
                flapStage = world.physics.flapStage,
                isGrounded = world.physics.isGrounded,
                totalGates = world.gates.size,
                phase = world.physics.phase
            )
        )
    }
    var perfSnapshot by remember(world) {
        mutableStateOf(diagnostics.buildUiSnapshot())
    }

    val pacer = remember(world) {
        FlightFramePacer(
            context = context.applicationContext,
            world = world,
            inputState = inputState,
            useTiltControlsProvider = { controlModeHolder.useTilt },
            pitchProvider = { tiltSensorManager.pitchInput.value },
            rollProvider = { tiltSensorManager.rollInput.value },
            tripleBuffer = tripleBuffer,
            diagnostics = diagnostics,
            isRobolectric = isRobolectric,
            qualityManager = qualityManager,
            onHudUpdate = { hudSnapshot = it },
            onMissionFinished = { isMissionFinished = true },
            onPerfSnapshot = { perfSnapshot = it }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            audioFeedback.release()
        }
    }

    DisposableEffect(pacer) {
        diagnostics.attachWindowMetrics(activity)
        onDispose {
            diagnostics.detachWindowMetrics(activity)
            pacer.release()
        }
    }

    DisposableEffect(pacer, isPaused, isMissionFinished) {
        val blocked = isPaused || isMissionFinished
        pacer.setPaused(blocked)
        if (!blocked) {
            pacer.start()
        }
        onDispose {}
    }

    if (isRobolectric) {
        LaunchedEffect(pacer, isPaused, isMissionFinished, course.id, aircraft.id) {
            if (isPaused || isMissionFinished) return@LaunchedEffect
            while (true) {
                withFrameNanos { frameTimeNanos ->
                    pacer.stepTestFrame(frameTimeNanos)
                }
            }
        }
    }

    DisposableEffect(useTiltControls, gyroTestModeEnabled, isPaused, isMissionFinished) {
        val tiltActive = effectiveUseTilt
        controlModeHolder.useTilt = tiltActive
        diagnostics.showGyroDiagnostics = tiltActive
        diagnostics.gyroTestModeActive = gyroTestModeEnabled
        diagnostics.effectiveSteeringAssist = preferences.effectiveSteeringAssistMode()
        diagnostics.effectiveStabilityAssist = preferences.effectiveStabilityAssist()
        diagnostics.effectiveTractionControl = preferences.effectiveTractionControl()
        if (tiltActive && !isPaused && !isMissionFinished) {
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

    DisposableEffect(lifecycleOwner, pacer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    inputState.clearAll()
                    tiltSensorManager.stop()
                    audioFeedback.pause()
                    pacer.setPaused(true)
                    if (event == Lifecycle.Event.ON_PAUSE && !world.isMissionComplete) {
                        isPaused = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    useTiltControls = preferences.flightControlMode == FlightControlMode.TILT
                    val testActive = preferences.gyroTestModeEnabled
                    val tiltActive = useTiltControls || testActive
                    controlModeHolder.useTilt = tiltActive
                    diagnostics.showGyroDiagnostics = tiltActive
                    diagnostics.gyroTestModeActive = testActive
                    audioFeedback.soundEnabled = preferences.soundEnabled
                    audioFeedback.hapticsEnabled = preferences.hapticsEnabled
                    tiltSensorManager.sensitivity = preferences.tiltSensitivity
                    tiltSensorManager.deadzoneDeg = preferences.gyroDeadzoneDeg
                    tiltSensorManager.invertTilt = preferences.invertTiltSteering
                    tiltSensorManager.invertPitch = preferences.invertGyroPitch
                    tiltSensorManager.invertRoll = preferences.invertGyroRoll
                    world.configureControlTuning(
                        controlSensitivity = preferences.steeringSensitivity,
                        responseCurve = preferences.steeringResponseCurve,
                        cameraFollowStrength = preferences.cameraFollowStrength
                    )
                    if (tiltActive && !isPaused && !world.isMissionComplete) {
                        tiltSensorManager.start()
                    }
                    if (!isPaused && !world.isMissionComplete) {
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
        if (world.isMissionComplete) {
            onNavigateBackToMissions()
        } else {
            inputState.clearAll()
            isPaused = true
        }
    }

    LaunchedEffect(isMissionFinished) {
        if (isMissionFinished && !recordSaved) {
            recordSaved = true
            val score = world.totalScore
            val medal = when {
                score >= course.goldScore -> Medal.GOLD
                score >= course.silverScore -> Medal.SILVER
                score >= course.bronzeScore -> Medal.BRONZE
                else -> Medal.NONE
            }
            earnedMedal = medal
            isNewHighScore = preferences.setFlightBestScore(course.id, score)
            preferences.setFlightBestTimeMs(course.id, world.elapsedTimeMs)
            preferences.setFlightMedal(course.id, medal)
            preferences.totalFlightRuns += 1
            if (world.cleanLandingsCount > 0) {
                preferences.totalCleanLandings += world.cleanLandingsCount
            }
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (t: Throwable) {
            Log.d("ApexOverdrive", "Flight focus request skipped: ${t.message}")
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
                        inputState.rollLeft = isDown
                        true
                    }
                    Key.DirectionRight, Key.D -> {
                        inputState.rollRight = isDown
                        true
                    }
                    Key.DirectionUp, Key.W -> {
                        inputState.pitchUp = isDown
                        true
                    }
                    Key.DirectionDown, Key.S -> {
                        inputState.pitchDown = isDown
                        true
                    }
                    Key.E, Key.Equals -> {
                        inputState.throttleUp = isDown
                        true
                    }
                    Key.Q, Key.Minus -> {
                        inputState.throttleDown = isDown
                        true
                    }
                    Key.B -> {
                        inputState.brake = isDown
                        true
                    }
                    Key.Spacebar, Key.ShiftLeft, Key.ShiftRight -> {
                        inputState.boost = isDown
                        true
                    }
                    Key.G -> {
                        if (isDown) {
                            world.physics.toggleGear()
                            hudSnapshot = hudSnapshot.copy(gearDeployed = world.physics.gearDeployed)
                        }
                        true
                    }
                    Key.F -> {
                        if (isDown) {
                            world.physics.cycleFlaps()
                            hudSnapshot = hudSnapshot.copy(flapStage = world.physics.flapStage)
                        }
                        true
                    }
                    Key.Escape, Key.Back -> {
                        if (isDown && !isMissionFinished) {
                            inputState.clearAll()
                            isPaused = !isPaused
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        Flight3DViewport(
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

        FlightTopHud(
            hud = hudSnapshot,
            onPauseClick = {
                inputState.clearAll()
                isPaused = true
            },
            modifier = Modifier.align(Alignment.TopCenter)
        )

        if (showPerfOverlay) {
            GamePerfOverlay(
                perf = perfSnapshot,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 96.dp, end = 10.dp)
            )
        } else if (gyroTestModeEnabled) {
            GyroTestOverlay(
                perf = perfSnapshot,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 96.dp, end = 10.dp)
            )
        }

        FlightControlsOverlay(
            useTiltControls = effectiveUseTilt,
            gearDeployed = hudSnapshot.gearDeployed,
            flapStage = hudSnapshot.flapStage,
            pitchProvider = { tiltSensorManager.pitchInput.value },
            rollProvider = { tiltSensorManager.rollInput.value },
            onPitchUp = { inputState.pitchUp = it },
            onPitchDown = { inputState.pitchDown = it },
            onRollLeft = { inputState.rollLeft = it },
            onRollRight = { inputState.rollRight = it },
            onThrottleUp = { inputState.throttleUp = it },
            onThrottleDown = { inputState.throttleDown = it },
            onBrake = { inputState.brake = it },
            onBoost = { inputState.boost = it },
            onToggleGear = {
                world.physics.toggleGear()
                hudSnapshot = hudSnapshot.copy(gearDeployed = world.physics.gearDeployed)
            },
            onCycleFlaps = {
                world.physics.cycleFlaps()
                hudSnapshot = hudSnapshot.copy(flapStage = world.physics.flapStage)
            },
            onCalibrateGyro = { tiltSensorManager.calibrateNeutral() },
            onAnalogStick = { pitch, roll, active ->
                inputState.analogPitch = pitch
                inputState.analogRoll = roll
                inputState.analogStickActive = active
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        if (isPaused) {
            GamePauseDialog(
                useTiltControls = effectiveUseTilt,
                onToggleControls = {
                    useTiltControls = it
                    controlModeHolder.useTilt = it || gyroTestModeEnabled
                    preferences.flightControlMode = if (it) FlightControlMode.TILT else FlightControlMode.TOUCH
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
                gyroTestModeEnabled = gyroTestModeEnabled,
                onToggleGyroTestMode = { enabled ->
                    preferences.gyroTestModeEnabled = enabled
                    controlModeHolder.useTilt = useTiltControls || enabled
                    diagnostics.gyroTestModeActive = enabled
                    diagnostics.showGyroDiagnostics = useTiltControls || enabled
                    perfSnapshot = diagnostics.buildUiSnapshot()
                    inputState.clearAll()
                },
                titleText = "FLIGHT PAUSED",
                onCalibrateGyro = { tiltSensorManager.calibrateNeutral() },
                onResume = {
                    world.configureControlTuning(
                        controlSensitivity = preferences.steeringSensitivity,
                        responseCurve = preferences.steeringResponseCurve,
                        cameraFollowStrength = preferences.cameraFollowStrength
                    )
                    isPaused = false
                },
                onRestart = {
                    isPaused = false
                    onRestartMission()
                },
                onExit = onNavigateBackToMissions
            )
        }

        if (isMissionFinished) {
            FlightResultsDialog(
                world = world,
                medalEarned = earnedMedal,
                isNewHighScore = isNewHighScore,
                onRestart = onRestartMission,
                onNextMission = onNavigateNextMission,
                onExit = onNavigateBackToMissions
            )
        }
    }
}
