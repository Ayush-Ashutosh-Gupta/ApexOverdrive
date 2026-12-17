package com.example.ui.stunt

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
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
import com.example.engine.TiltSensorManager
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.CountdownPhase
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.ThreadSafeRaceInput
import com.example.engine.stunt.Stunt3DViewport
import com.example.engine.stunt.StuntFramePacer
import com.example.engine.stunt.StuntGameWorld
import com.example.engine.stunt.StuntHudSnapshot
import com.example.engine.stunt.StuntTripleBuffer
import com.example.model.StuntCourse
import com.example.model.Vehicle
import com.example.ui.game.GameControlsOverlay
import com.example.ui.game.GamePauseDialog
import com.example.ui.game.GamePerfOverlay
import com.example.ui.game.GyroTestOverlay
import com.example.ui.theme.ApexRed
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.GoldMedal
import com.example.ui.theme.HairlineStrong
import com.example.ui.theme.MotorsportDisplayFont
import com.example.ui.theme.PitBlack
import com.example.ui.theme.RaceGreen
import com.example.ui.theme.TelemetryWhite

private class StuntControlModeHolder(
    @Volatile var useTilt: Boolean,
    @Volatile var steeringMode: SteeringMode
)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun StuntGameScreen(
    course: StuntCourse,
    vehicle: Vehicle,
    preferences: GamePreferences,
    onRestartCourse: () -> Unit,
    onNavigateNextCourse: () -> Unit,
    onNavigateBackToCourses: () -> Unit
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
            bindPreferences(preferences, TiltCalibrationProfile.RACING)
        }
    }

    var steeringMode by remember { mutableStateOf(preferences.steeringMode) }
    val gyroTestModeEnabled by GamePreferences.gyroTestModeState.collectAsState()
    val effectiveSteeringMode = if (gyroTestModeEnabled) SteeringMode.TILT else steeringMode
    val effectiveUseTiltControls = effectiveSteeringMode == SteeringMode.TILT
    val controlModeHolder = remember { StuntControlModeHolder(effectiveUseTiltControls, effectiveSteeringMode) }
    var showPerfOverlay by remember { mutableStateOf(preferences.showPerformanceOverlay) }

    val inputState = remember { ThreadSafeRaceInput() }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(windowFocused) {
        if (!windowFocused) inputState.clearAll()
    }

    var isPaused by remember { mutableStateOf(false) }
    var isCourseFinished by remember { mutableStateOf(false) }
    var isNewHighScore by remember { mutableStateOf(false) }
    var recordSaved by remember { mutableStateOf(false) }
    var earnedMedal by remember { mutableStateOf(Medal.NONE) }
    var countdownPhase by remember { mutableStateOf(CountdownPhase.READY) }

    val world = remember(course.id, vehicle.id) {
        StuntGameWorld(
            course = course,
            playerVehicle = vehicle,
            initialBestScore = preferences.getStuntBestScore(course.id),
            initialBestTimeMs = preferences.getStuntBestTimeMs(course.id),
            audioFeedback = audioFeedback
        ).apply {
            configureControlTuning(
                steeringSensitivity = preferences.steeringSensitivity,
                steeringResponseCurve = preferences.steeringResponseCurve,
                cameraFollowStrength = preferences.cameraFollowStrength,
                isAnalogSource = effectiveSteeringMode != SteeringMode.BUTTONS
            )
        }
    }

    val tripleBuffer = remember(world) { StuntTripleBuffer() }
    val diagnostics = remember(world) {
        PerformanceDiagnostics().apply {
            gyroSensor = tiltSensorManager
            showGyroDiagnostics = effectiveUseTiltControls
            gyroTestModeActive = gyroTestModeEnabled
        }
    }
    val qualityManager = remember(world) {
        AdaptiveQualityManager(context = context.applicationContext).apply {
            configureInitialFromHardware()
        }
    }

    var hudSnapshot by remember(course.id, vehicle.id) {
        mutableStateOf(
            StuntHudSnapshot(
                totalCheckpoints = world.totalCheckpoints
            )
        )
    }
    var perfSnapshot by remember(world) {
        mutableStateOf(diagnostics.buildUiSnapshot())
    }

    val pacer = remember(world) {
        StuntFramePacer(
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
            onCountdownPhase = { countdownPhase = it },
            onCourseFinished = { isCourseFinished = true },
            onPerfSnapshot = { perfSnapshot = it },
            pitchAngleProvider = { tiltSensorManager.pitchInput.value },
            rollAngleProvider = { tiltSensorManager.rollInput.value },
            steeringModeProvider = { controlModeHolder.steeringMode }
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

    DisposableEffect(pacer, isPaused, isCourseFinished) {
        val blocked = isPaused || isCourseFinished
        pacer.setPaused(blocked)
        if (!blocked) {
            pacer.start()
        }
        onDispose {}
    }

    if (isRobolectric) {
        LaunchedEffect(pacer, isPaused, isCourseFinished, course.id, vehicle.id) {
            if (isPaused || isCourseFinished) return@LaunchedEffect
            while (true) {
                withFrameNanos { frameTimeNanos ->
                    pacer.stepTestFrame(frameTimeNanos)
                }
            }
        }
    }

    DisposableEffect(steeringMode, gyroTestModeEnabled, isPaused, isCourseFinished) {
        val tiltActive = effectiveUseTiltControls
        controlModeHolder.useTilt = tiltActive
        controlModeHolder.steeringMode = effectiveSteeringMode
        diagnostics.showGyroDiagnostics = tiltActive
        diagnostics.gyroTestModeActive = gyroTestModeEnabled
        diagnostics.effectiveSteeringAssist = preferences.effectiveSteeringAssistMode()
        diagnostics.effectiveStabilityAssist = preferences.effectiveStabilityAssist()
        diagnostics.effectiveTractionControl = preferences.effectiveTractionControl()
        if (tiltActive && !isPaused && !isCourseFinished) {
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
                    if (event == Lifecycle.Event.ON_PAUSE && !world.isCourseFinished) {
                        isPaused = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    steeringMode = preferences.steeringMode
                    val testActive = preferences.gyroTestModeEnabled
                    val effMode = if (testActive) SteeringMode.TILT else steeringMode
                    controlModeHolder.steeringMode = effMode
                    controlModeHolder.useTilt = (effMode == SteeringMode.TILT)
                    diagnostics.showGyroDiagnostics = (effMode == SteeringMode.TILT)
                    diagnostics.gyroTestModeActive = testActive
                    audioFeedback.soundEnabled = preferences.soundEnabled
                    audioFeedback.hapticsEnabled = preferences.hapticsEnabled
                    tiltSensorManager.sensitivity = preferences.tiltSensitivity
                    tiltSensorManager.deadzoneDeg = preferences.gyroDeadzoneDeg
                    tiltSensorManager.invertTilt = preferences.invertTiltSteering
                    tiltSensorManager.invertPitch = preferences.invertGyroPitch
                    tiltSensorManager.invertRoll = preferences.invertGyroRoll
                    world.configureControlTuning(
                        steeringSensitivity = preferences.steeringSensitivity,
                        steeringResponseCurve = preferences.steeringResponseCurve,
                        cameraFollowStrength = preferences.cameraFollowStrength,
                        isAnalogSource = (if (preferences.gyroTestModeEnabled) SteeringMode.TILT else steeringMode) != SteeringMode.BUTTONS
                    )
                    if ((steeringMode == SteeringMode.TILT || preferences.gyroTestModeEnabled) && !isPaused && !world.isCourseFinished) {
                        tiltSensorManager.start()
                    }
                    if (!isPaused && !world.isCourseFinished) {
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
        if (world.isCourseFinished) {
            onNavigateBackToCourses()
        } else {
            inputState.clearAll()
            isPaused = true
        }
    }

    LaunchedEffect(isCourseFinished) {
        if (isCourseFinished && !recordSaved) {
            recordSaved = true
            val score = world.totalScore
            val medal = when {
                score >= course.goldScore -> Medal.GOLD
                score >= course.silverScore -> Medal.SILVER
                score >= course.bronzeScore -> Medal.BRONZE
                else -> Medal.NONE
            }
            earnedMedal = medal
            isNewHighScore = preferences.setStuntBestScore(course.id, score)
            preferences.setStuntBestTimeMs(course.id, world.elapsedTimeMs)
            preferences.setStuntMedal(course.id, medal)
            preferences.totalStuntRuns += 1
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (t: Throwable) {
            Log.d("ApexOverdrive", "Stunt focus request skipped: ${t.message}")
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
                        if (isDown && !isCourseFinished) {
                            inputState.clearAll()
                            isPaused = !isPaused
                        }
                        true
                    }
                    else -> false
                }
            }
    ) {
        Stunt3DViewport(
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

        StuntTopHud(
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

        if (countdownPhase != CountdownPhase.DONE) {
            val countText = when (countdownPhase) {
                CountdownPhase.READY -> "STUNT READY"
                CountdownPhase.THREE -> "3"
                CountdownPhase.TWO -> "2"
                CountdownPhase.ONE -> "1"
                CountdownPhase.GO -> "LAUNCH!"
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
                            fontSize = if (countText.length > 2) 34.sp else 64.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            color = countColor
                        )
                    }
                }
            }
        }

        if (isPaused) {
            GamePauseDialog(
                useTiltControls = effectiveUseTiltControls,
                onToggleControls = { enabled ->
                    val nextMode = if (enabled) SteeringMode.TILT else SteeringMode.ANALOG
                    steeringMode = nextMode
                    val effMode = if (gyroTestModeEnabled) SteeringMode.TILT else nextMode
                    controlModeHolder.steeringMode = effMode
                    controlModeHolder.useTilt = (effMode == SteeringMode.TILT)
                    preferences.steeringMode = nextMode
                    world.configureControlTuning(
                        steeringSensitivity = preferences.steeringSensitivity,
                        steeringResponseCurve = preferences.steeringResponseCurve,
                        cameraFollowStrength = preferences.cameraFollowStrength,
                        isAnalogSource = effMode != SteeringMode.BUTTONS
                    )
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
                    val effMode = if (enabled) SteeringMode.TILT else steeringMode
                    controlModeHolder.steeringMode = effMode
                    controlModeHolder.useTilt = (effMode == SteeringMode.TILT)
                    diagnostics.gyroTestModeActive = enabled
                    diagnostics.showGyroDiagnostics = (effMode == SteeringMode.TILT) || enabled
                    perfSnapshot = diagnostics.buildUiSnapshot()
                    inputState.clearAll()
                },
                steeringMode = steeringMode,
                onSteeringModeChange = { nextMode ->
                    steeringMode = nextMode
                    val effMode = if (gyroTestModeEnabled) SteeringMode.TILT else nextMode
                    controlModeHolder.steeringMode = effMode
                    controlModeHolder.useTilt = (effMode == SteeringMode.TILT)
                    preferences.steeringMode = nextMode
                    world.configureControlTuning(
                        steeringSensitivity = preferences.steeringSensitivity,
                        steeringResponseCurve = preferences.steeringResponseCurve,
                        cameraFollowStrength = preferences.cameraFollowStrength,
                        isAnalogSource = effMode != SteeringMode.BUTTONS
                    )
                    inputState.clearAll()
                },
                onCalibrateGyro = { tiltSensorManager.calibrateNeutral() },
                onResume = {
                    steeringMode = preferences.steeringMode
                    val effMode = if (preferences.gyroTestModeEnabled) SteeringMode.TILT else steeringMode
                    controlModeHolder.steeringMode = effMode
                    controlModeHolder.useTilt = (effMode == SteeringMode.TILT)
                    world.configureControlTuning(
                        steeringSensitivity = preferences.steeringSensitivity,
                        steeringResponseCurve = preferences.steeringResponseCurve,
                        cameraFollowStrength = preferences.cameraFollowStrength,
                        isAnalogSource = effMode != SteeringMode.BUTTONS
                    )
                    isPaused = false
                },
                onRestart = {
                    isPaused = false
                    onRestartCourse()
                },
                onExit = onNavigateBackToCourses
            )
        }

        if (isCourseFinished) {
            StuntResultsDialog(
                world = world,
                medalEarned = earnedMedal,
                isNewHighScore = isNewHighScore,
                onRestart = onRestartCourse,
                onNextCourse = onNavigateNextCourse,
                onExit = onNavigateBackToCourses
            )
        }
    }
}
