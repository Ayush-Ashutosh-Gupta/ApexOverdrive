package com.example.ui.boat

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
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.data.SteeringMode
import com.example.data.TiltCalibrationProfile
import com.example.engine.ArcadeAudioFeedback
import com.example.engine.TiltSensorManager
import com.example.engine.boat.Boat3DViewport
import com.example.engine.boat.BoatFramePacer
import com.example.engine.boat.BoatGameWorld
import com.example.engine.boat.BoatHudSnapshot
import com.example.engine.boat.BoatTripleBuffer
import com.example.engine.boat.BoatWorldMeshBuilder
import com.example.engine.boat.ThreadSafeBoatInput
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.PerformanceDiagnostics
import com.example.model.Boat
import com.example.model.BoatCourse
import com.example.ui.game.GamePauseDialog
import com.example.ui.game.GamePerfOverlay
import com.example.ui.game.GyroTestOverlay
import com.example.ui.theme.PitBlack

private class BoatControlModeHolder(@Volatile var useTilt: Boolean)

private tailrec fun Context.findBoatActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findBoatActivity()
    else -> null
}

@Composable
fun BoatGameScreen(
    course: BoatCourse,
    boat: Boat,
    preferences: GamePreferences,
    onRestartRace: () -> Unit,
    onNavigateNextCourse: () -> Unit,
    onNavigateBackToCourses: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findBoatActivity() }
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
            bindPreferences(preferences, TiltCalibrationProfile.BOAT)
        }
    }

    var steeringMode by remember { mutableStateOf(preferences.boatSteeringMode) }
    val gyroTestModeEnabled by GamePreferences.gyroTestModeState.collectAsState()
    val effectiveUseTilt = (steeringMode == SteeringMode.TILT) || gyroTestModeEnabled
    val controlModeHolder = remember { BoatControlModeHolder(effectiveUseTilt) }
    var showPerfOverlay by remember { mutableStateOf(preferences.showPerformanceOverlay) }

    val inputState = remember { ThreadSafeBoatInput() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (!windowFocused) inputState.clearAll()
    }

    var isPaused by remember { mutableStateOf(false) }
    var isRaceFinished by remember { mutableStateOf(false) }
    var isNewRecord by remember { mutableStateOf(false) }
    var recordSaved by remember { mutableStateOf(false) }
    var earnedMedal by remember { mutableStateOf(Medal.NONE) }

    val world = remember(course.id, boat.id) {
        BoatGameWorld(
            course = course,
            playerBoat = boat,
            initialBestTimeMs = preferences.getBoatBestTimeMs(course.id),
            initialBestScore = preferences.getBoatBestScore(course.id),
            audioFeedback = audioFeedback
        ).apply {
            configureControlTuning(
                controlSensitivity = preferences.steeringSensitivity,
                responseCurve = preferences.steeringResponseCurve,
                cameraFollowStrength = preferences.cameraFollowStrength
            )
        }
    }

    val worldData = remember(course.id) { BoatWorldMeshBuilder.build(course) }
    val tripleBuffer = remember(world) { BoatTripleBuffer() }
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

    var hudSnapshot by remember(course.id, boat.id) {
        mutableStateOf(
            BoatHudSnapshot(
                totalLaps = course.laps,
                totalCheckpoints = world.totalWaypoints,
                nextGateLabel = world.waypoints[world.nextWaypointIndex].label,
                nextGateDistM = world.nextGateDistM,
                countdownLabel = world.countdownLabel
            )
        )
    }
    var perfSnapshot by remember(world) {
        mutableStateOf(diagnostics.buildUiSnapshot())
    }

    val pacer = remember(world) {
        BoatFramePacer(
            context = context.applicationContext,
            world = world,
            inputState = inputState,
            useTiltControlsProvider = { controlModeHolder.useTilt },
            gyroSteerProvider = { tiltSensorManager.steerInput.value },
            tripleBuffer = tripleBuffer,
            diagnostics = diagnostics,
            isRobolectric = isRobolectric,
            qualityManager = qualityManager,
            onHudUpdate = { hudSnapshot = it },
            onRaceFinished = { isRaceFinished = true },
            onPerfSnapshot = { perfSnapshot = it }
        )
    }

    DisposableEffect(Unit) {
        onDispose { audioFeedback.release() }
    }

    DisposableEffect(pacer) {
        diagnostics.attachWindowMetrics(activity)
        onDispose {
            diagnostics.detachWindowMetrics(activity)
            pacer.release()
        }
    }

    DisposableEffect(pacer, isPaused, isRaceFinished) {
        val blocked = isPaused || isRaceFinished
        pacer.setPaused(blocked)
        if (!blocked) pacer.start()
        onDispose {}
    }

    if (isRobolectric) {
        LaunchedEffect(pacer, isPaused, isRaceFinished, course.id, boat.id) {
            if (isPaused || isRaceFinished) return@LaunchedEffect
            while (true) {
                withFrameNanos { frameTimeNanos ->
                    pacer.stepTestFrame(frameTimeNanos)
                }
            }
        }
    }

    DisposableEffect(steeringMode, gyroTestModeEnabled, isPaused, isRaceFinished) {
        val tiltActive = effectiveUseTilt
        controlModeHolder.useTilt = tiltActive
        diagnostics.showGyroDiagnostics = tiltActive
        diagnostics.gyroTestModeActive = gyroTestModeEnabled
        diagnostics.effectiveSteeringAssist = preferences.effectiveSteeringAssistMode()
        diagnostics.effectiveStabilityAssist = preferences.effectiveStabilityAssist()
        diagnostics.effectiveTractionControl = preferences.effectiveTractionControl()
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
        onDispose { tiltSensorManager.stop() }
    }

    DisposableEffect(lifecycleOwner, pacer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    inputState.clearAll()
                    tiltSensorManager.stop()
                    audioFeedback.pause()
                    pacer.setPaused(true)
                    if (event == Lifecycle.Event.ON_PAUSE && !world.isRaceFinished) {
                        isPaused = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    steeringMode = preferences.boatSteeringMode
                    val testActive = preferences.gyroTestModeEnabled
                    val tiltActive = (steeringMode == SteeringMode.TILT) || testActive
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
                    if (tiltActive && !isPaused && !world.isRaceFinished) {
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
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler {
        if (world.isRaceFinished) {
            onNavigateBackToCourses()
        } else {
            inputState.clearAll()
            isPaused = true
        }
    }

    LaunchedEffect(isRaceFinished) {
        if (isRaceFinished && !recordSaved) {
            recordSaved = true
            val finishMs = world.finishTimeMs
            val medal = when {
                finishMs <= course.goldTimeMs || world.finishPosition == 1 -> Medal.GOLD
                finishMs <= course.silverTimeMs || world.finishPosition == 2 -> Medal.SILVER
                finishMs <= course.bronzeTimeMs || world.finishPosition == 3 -> Medal.BRONZE
                else -> Medal.NONE
            }
            earnedMedal = medal
            val newTime = preferences.setBoatBestTimeMs(course.id, finishMs)
            val newScore = preferences.setBoatBestScore(course.id, world.totalScore)
            isNewRecord = newTime || newScore
            preferences.setBoatMedal(course.id, medal)
            preferences.totalBoatRaces += 1
            if (world.finishPosition == 1) {
                preferences.totalBoatWins += 1
            }
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (t: Throwable) {
            Log.d("ApexOverdrive", "Boat focus request skipped: ${t.message}")
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PitBlack)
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
                        inputState.boost = isDown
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
        Boat3DViewport(
            world = world,
            worldData = worldData,
            tripleBuffer = tripleBuffer,
            diagnostics = diagnostics,
            isPaused = isPaused,
            qualityManager = qualityManager,
            onGlViewReady = { pacer.attachGlView(it) },
            onSurfaceAvailable = { pacer.onSurfaceAvailable(it) },
            onRenderFinished = { pacer.onGlRenderFinished() },
            modifier = Modifier.fillMaxSize()
        )

        BoatTopHud(
            world = world,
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
                    .padding(top = 98.dp, end = 10.dp)
            )
        } else if (gyroTestModeEnabled) {
            GyroTestOverlay(
                perf = perfSnapshot,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 98.dp, end = 10.dp)
            )
        }

        BoatControlsOverlay(
            useTiltControls = effectiveUseTilt,
            steeringMode = steeringMode,
            tiltAngleProvider = { tiltSensorManager.steerInput.value },
            onSteerLeft = { inputState.steerLeft = it },
            onSteerRight = { inputState.steerRight = it },
            onThrottle = { inputState.throttle = it },
            onBrake = { inputState.brake = it },
            onBoost = { inputState.boost = it },
            onCalibrateTilt = { tiltSensorManager.calibrateNeutral() },
            onAnalogSteer = { value, active ->
                inputState.analogSteer = value
                inputState.analogSteerActive = active
            },
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        if (isPaused) {
            GamePauseDialog(
                useTiltControls = effectiveUseTilt,
                onToggleControls = { useTilt ->
                    val next = if (useTilt) SteeringMode.TILT else SteeringMode.ANALOG
                    steeringMode = next
                    preferences.boatSteeringMode = next
                    controlModeHolder.useTilt = useTilt || gyroTestModeEnabled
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
                titleText = "BOAT RACE PAUSED",
                gyroTestModeEnabled = gyroTestModeEnabled,
                onToggleGyroTestMode = { enabled ->
                    preferences.gyroTestModeEnabled = enabled
                    val tiltActive = (steeringMode == SteeringMode.TILT) || enabled
                    controlModeHolder.useTilt = tiltActive
                    diagnostics.gyroTestModeActive = enabled
                    diagnostics.showGyroDiagnostics = tiltActive
                    perfSnapshot = diagnostics.buildUiSnapshot()
                    inputState.clearAll()
                },
                steeringMode = steeringMode,
                onSteeringModeChange = { next ->
                    steeringMode = next
                    preferences.boatSteeringMode = next
                    controlModeHolder.useTilt = (next == SteeringMode.TILT) || gyroTestModeEnabled
                    inputState.clearAll()
                },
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
                    onRestartRace()
                },
                onExit = onNavigateBackToCourses
            )
        }

        if (isRaceFinished) {
            BoatResultsDialog(
                world = world,
                medalEarned = earnedMedal,
                isNewRecord = isNewRecord,
                onRestart = onRestartRace,
                onNextCourse = onNavigateNextCourse,
                onExit = onNavigateBackToCourses
            )
        }
    }
}
