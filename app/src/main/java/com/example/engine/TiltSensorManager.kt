package com.example.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Surface
import com.example.data.GamePreferences
import com.example.data.GyroCalibrationData
import com.example.data.TiltCalibrationProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Multi-axis gyroscope / sensor-fusion controller for Racing, Solo Stunt, and Solo Flight.
 *
 * Designed for low-overhead, 60Hz+ responsiveness on mid-tier hardware (e.g., Galaxy A52):
 *  - Sensor priority: TYPE_GAME_ROTATION_VECTOR -> TYPE_ROTATION_VECTOR -> ACCEL+GYRO fallback.
 *  - Frequency-independent time-based exponential smoothing using hardware sensor timestamps.
 *  - Cached Display rotation updated via DisplayListener (zero per-event Binder calls).
 *  - Decoupled roll & pitch tuned for landscape handheld / perpendicular (~90 deg) poses.
 *  - Separate persisted calibration profiles for Racing and Solo Flight with noise-resistant settle.
 *  - Zero per-event allocations in onSensorChanged.
 */
class TiltSensorManager(context: Context) : SensorEventListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val gameRotationSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val rotationVectorSensor: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val _steerInput = MutableStateFlow(0f)
    val steerInput: StateFlow<Float> = _steerInput.asStateFlow()

    private val _pitchInput = MutableStateFlow(0f)
    val pitchInput: StateFlow<Float> = _pitchInput.asStateFlow()

    private val _rollInput = MutableStateFlow(0f)
    val rollInput: StateFlow<Float> = _rollInput.asStateFlow()

    @Volatile var sensitivity: Float = 1.0f
    @Volatile var deadzoneDeg: Float = DEFAULT_DEADZONE_DEG
    @Volatile var invertTilt: Boolean = false
    @Volatile var invertPitch: Boolean = false
    @Volatile var invertRoll: Boolean = false

    @Volatile var isEnabled: Boolean = false
        private set

    @Volatile var activeProfile: TiltCalibrationProfile = TiltCalibrationProfile.RACING
        private set

    val isGyroFusionAvailable: Boolean
        get() = (gameRotationSensor != null || rotationVectorSensor != null) && sensorManager != null

    val isAccelerometerAvailable: Boolean
        get() = (isGyroFusionAvailable || accelerometer != null) && sensorManager != null

    private var boundPreferences: GamePreferences? = null

    // Calibration baselines in degrees
    @Volatile private var neutralRollDeg: Float = 0f
    @Volatile private var neutralPitchDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg
    @Volatile private var neutralInclinationDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg
    @Volatile private var isHandheldNeutral: Boolean = true
    @Volatile private var hasCalibratedBaseline: Boolean = false
    @Volatile private var hasSeenSensorSample: Boolean = false
    @Volatile private var lastSensorSampleUptimeMs: Long = -1L
    @Volatile private var pendingCalibrateNextReading: Boolean = false

    // Noise-resistant live calibration settle state
    @Volatile private var calWarmupSkipsRemaining: Int = 0
    @Volatile private var calSettleTargetSamples: Int = 0
    private var calSettleCount: Int = 0
    private var calTotalAttempts: Int = 0
    private var calAnchorRollDeg: Float = 0f
    private var calAnchorPitchDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg
    private var calAnchorIncDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg
    private var calSumDeltaRoll: Float = 0f
    private var calSumDeltaPitch: Float = 0f
    private var calSumInc: Float = 0f

    // Latest raw angles in degrees
    @Volatile private var lastRawRollDeg: Float = 0f
    @Volatile private var lastRawPitchDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg
    @Volatile private var lastRawInclinationDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg

    // Diagnostic telemetry (lock-free, zero-allocation reads from PerformanceDiagnostics)
    @Volatile var diagRawPitchDeg: Float = TiltCalibrationProfile.RACING.defaultInclinationDeg
        private set
    @Volatile var diagRawRollDeg: Float = 0f
        private set
    @Volatile var diagDeltaPitchDeg: Float = 0f
        private set
    @Volatile var diagDeltaRollDeg: Float = 0f
        private set
    @Volatile var diagFilteredPitchDeg: Float = 0f
        private set
    @Volatile var diagFilteredRollDeg: Float = 0f
        private set
    @Volatile var calStatusLabel: String = "DEFAULT"
        private set
    @Volatile var sensorSourceLabel: String = "NONE"
        private set

    fun hasLiveGyroSignal(nowUptimeMs: Long = SystemClock.uptimeMillis()): Boolean {
        val lastMs = lastSensorSampleUptimeMs
        return isEnabled && hasSeenSensorSample && lastMs >= 0L && (nowUptimeMs - lastMs) <= LIVE_SIGNAL_TIMEOUT_MS
    }

    // Cached display rotation (updated via DisplayListener instead of per-event IPC)
    @Volatile private var cachedDisplayRotation: Int = Surface.ROTATION_0
    private var displayListenerRegistered: Boolean = false
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = refreshCachedDisplayRotation()
        override fun onDisplayRemoved(displayId: Int) = refreshCachedDisplayRotation()
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) refreshCachedDisplayRotation()
        }
    }

    // Frequency-independent exponential filter state
    private var smoothedRollDeg: Float = 0f
    private var smoothedPitchDeg: Float = 0f
    private var lastFilterEventNanos: Long = 0L
    private var filterInitialized: Boolean = false
    // De-jittered outputs (hold-stable filter + rate limiter for live sensor stream)
    private var outputSteer: Float = 0f
    private var outputRoll: Float = 0f
    private var outputPitch: Float = 0f

    // Pre-allocated matrices for zero-GC sensor processing
    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)

    // Complementary accel+gyro fallback state (used only if rotation-vector sensors absent)
    private var compUpX: Float = 0f
    private var compUpY: Float = 0.866f
    private var compUpZ: Float = 0.5f
    private var compInit: Boolean = false
    private var lastGyroNanos: Long = 0L
    private var latestGyroRateX: Float = 0f
    private var latestGyroRateY: Float = 0f
    private var activeFusionMode: FusionMode = FusionMode.NONE

    private enum class FusionMode(val label: String) {
        NONE("NONE"),
        GAME_ROTATION_VECTOR("GAME_ROT_VEC"),
        ROTATION_VECTOR("ROT_VECTOR"),
        ACCEL_GYRO_COMPLEMENTARY("ACCEL+GYRO")
    }

    init {
        refreshCachedDisplayRotation()
    }

    /**
     * Binds GamePreferences so calibrated neutral baselines are saved & restored separately
     * per [TiltCalibrationProfile] (RACING vs FLIGHT).
     */
    fun bindPreferences(preferences: GamePreferences, profile: TiltCalibrationProfile = activeProfile) {
        boundPreferences = preferences
        setCalibrationProfile(profile)
    }

    /**
     * Switches between RACING and FLIGHT calibration profiles and restores that mode's
     * saved neutral pose (or its ergonomic default: 60 deg for Racing, 90 deg for Flight).
     */
    fun setCalibrationProfile(profile: TiltCalibrationProfile) {
        activeProfile = profile
        val saved = boundPreferences?.getGyroCalibration(profile)
        if (saved != null) {
            neutralRollDeg = saved.rollDeg
            neutralPitchDeg = saved.pitchDeg
            neutralInclinationDeg = saved.inclinationDeg
            isHandheldNeutral = saved.isHandheld
            hasCalibratedBaseline = true
            pendingCalibrateNextReading = false
            calStatusLabel = "SAVED"
        } else {
            neutralRollDeg = 0f
            neutralPitchDeg = profile.defaultInclinationDeg
            neutralInclinationDeg = profile.defaultInclinationDeg
            isHandheldNeutral = true
            hasCalibratedBaseline = false
            pendingCalibrateNextReading = false
            calStatusLabel = "DEFAULT_${profile.defaultInclinationDeg.toInt()}"
        }
        resetFilterOutputsOnly()
    }

    fun start() {
        if (isEnabled) return
        val sm = sensorManager ?: return

        refreshCachedDisplayRotation()
        registerDisplayListener()

        try {
            val mode = when {
                gameRotationSensor != null -> FusionMode.GAME_ROTATION_VECTOR
                rotationVectorSensor != null -> FusionMode.ROTATION_VECTOR
                accelerometer != null -> FusionMode.ACCEL_GYRO_COMPLEMENTARY
                else -> FusionMode.NONE
            }
            if (mode == FusionMode.NONE) {
                Log.w(TAG, "No orientation or accelerometer sensors available")
                sensorSourceLabel = "NONE"
                return
            }

            var registered = false
            when (mode) {
                FusionMode.GAME_ROTATION_VECTOR -> {
                    registered = sm.registerListener(this, gameRotationSensor, SensorManager.SENSOR_DELAY_GAME)
                }
                FusionMode.ROTATION_VECTOR -> {
                    registered = sm.registerListener(this, rotationVectorSensor, SensorManager.SENSOR_DELAY_GAME)
                }
                FusionMode.ACCEL_GYRO_COMPLEMENTARY -> {
                    registered = sm.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
                    if (registered && gyroscope != null) {
                        sm.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME)
                    }
                }
                FusionMode.NONE -> Unit
            }

            activeFusionMode = if (registered) mode else FusionMode.NONE
            sensorSourceLabel = activeFusionMode.label
            isEnabled = registered
            filterInitialized = false
            lastFilterEventNanos = 0L
            outputSteer = 0f
            outputRoll = 0f
            outputPitch = 0f
            compInit = false
            lastGyroNanos = 0L
            // First run with no saved neutral: capture the natural hand pose so the
            // player does not need to calibrate before the first race.
            if (registered && !hasCalibratedBaseline && !pendingCalibrateNextReading && calSettleTargetSamples == 0) {
                pendingCalibrateNextReading = true
                calSettleTargetSamples = 0
                calStatusLabel = "AUTO"
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException registering sensor", e)
            isEnabled = false
            sensorSourceLabel = "NONE"
        } catch (e: RuntimeException) {
            Log.e(TAG, "RuntimeException registering sensor", e)
            isEnabled = false
            sensorSourceLabel = "NONE"
        }
    }

    fun stop() {
        if (isEnabled) {
            try {
                sensorManager?.unregisterListener(this)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Error unregistering sensor listener", e)
            }
        }
        unregisterDisplayListener()
        isEnabled = false
        activeFusionMode = FusionMode.NONE
        sensorSourceLabel = "NONE"
        hasSeenSensorSample = false
        lastSensorSampleUptimeMs = -1L
        lastGyroNanos = 0L
        compInit = false
        resetFilterOutputsOnly()
    }

    /**
     * Noise-resistant zero calibration:
     *  - Immediately zeroes filter state & outputs so gameplay sees zero sudden jump.
     *  - During live sensor streaming (`isEnabled`), skips 2 warm-up samples and averages
     *    8 low-variance samples (ignoring thumb-tap spikes > 4.5 deg), then persists per profile.
     *  - If called while paused (after `stop()`), arms capture on resume.
     *  - In unit-test synchronous mode (`!isEnabled && hasSeenSensorSample`), snaps immediately.
     */
    fun calibrateNeutral() {
        resetFilterOutputsOnly()

        if (isEnabled && hasSeenSensorSample) {
            // Immediate zero-jump anchor + multi-sample noise-resistant settle
            neutralRollDeg = lastRawRollDeg
            neutralPitchDeg = lastRawPitchDeg
            neutralInclinationDeg = lastRawInclinationDeg
            isHandheldNeutral = lastRawInclinationDeg >= HANDHELD_INCLINATION_THRESHOLD_DEG
            hasCalibratedBaseline = true
            pendingCalibrateNextReading = false
            beginCalibrationSettle(lastRawRollDeg, lastRawPitchDeg, lastRawInclinationDeg)
            return
        }

        if (!isEnabled && hasSeenSensorSample) {
            // Synchronous / deterministic test path
            neutralRollDeg = lastRawRollDeg
            neutralPitchDeg = lastRawPitchDeg
            neutralInclinationDeg = lastRawInclinationDeg
            isHandheldNeutral = lastRawInclinationDeg >= HANDHELD_INCLINATION_THRESHOLD_DEG
            hasCalibratedBaseline = true
            pendingCalibrateNextReading = false
            calWarmupSkipsRemaining = 0
            calSettleTargetSamples = 0
            calStatusLabel = "CALIBRATED"
            persistCurrentCalibration()
            return
        }

        // Paused or sensor not started yet: arm calibration on first reading after resume/start
        pendingCalibrateNextReading = true
        calWarmupSkipsRemaining = CALIBRATION_WARMUP_SAMPLES
        calSettleTargetSamples = CALIBRATION_SETTLE_SAMPLES
        calSettleCount = 0
        calTotalAttempts = 0
        calStatusLabel = "ARMED"
    }

    private fun beginCalibrationSettle(anchorRoll: Float, anchorPitch: Float, anchorInc: Float) {
        calWarmupSkipsRemaining = CALIBRATION_WARMUP_SAMPLES
        calSettleTargetSamples = CALIBRATION_SETTLE_SAMPLES
        calSettleCount = 0
        calTotalAttempts = 0
        calAnchorRollDeg = anchorRoll
        calAnchorPitchDeg = anchorPitch
        calAnchorIncDeg = anchorInc
        calSumDeltaRoll = 0f
        calSumDeltaPitch = 0f
        calSumInc = 0f
        calStatusLabel = "CALIBRATING"
    }

    private fun resetFilterOutputsOnly() {
        smoothedRollDeg = 0f
        smoothedPitchDeg = 0f
        lastFilterEventNanos = 0L
        filterInitialized = false
        outputSteer = 0f
        outputRoll = 0f
        outputPitch = 0f
        diagDeltaPitchDeg = 0f
        diagDeltaRollDeg = 0f
        diagFilteredPitchDeg = 0f
        diagFilteredRollDeg = 0f
        _steerInput.value = 0f
        _pitchInput.value = 0f
        _rollInput.value = 0f
    }

    private fun persistCurrentCalibration() {
        boundPreferences?.setGyroCalibration(
            activeProfile,
            GyroCalibrationData(
                rollDeg = neutralRollDeg,
                pitchDeg = neutralPitchDeg,
                inclinationDeg = neutralInclinationDeg,
                isHandheld = isHandheldNeutral
            )
        )
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.values == null) return
        lastSensorSampleUptimeMs = SystemClock.uptimeMillis()
        val rotation = cachedDisplayRotation

        when (event.sensor?.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_ROTATION_VECTOR -> {
                if (event.values.size < 3) return
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                processRotationMatrixForDisplay(
                    displayRotation = rotation,
                    inRotMatrix = rotationMatrix,
                    smoothingAlpha = DEFAULT_COMPAT_ALPHA,
                    eventTimestampNanos = event.timestamp
                )
            }

            Sensor.TYPE_GYROSCOPE -> {
                if (activeFusionMode != FusionMode.ACCEL_GYRO_COMPLEMENTARY || event.values.size < 3) return
                val gx = event.values[0]
                val gy = event.values[1]
                if (gx.isNaN() || gy.isNaN()) return
                when (rotation) {
                    Surface.ROTATION_90 -> {
                        latestGyroRateX = -gy
                        latestGyroRateY = gx
                    }
                    Surface.ROTATION_270 -> {
                        latestGyroRateX = gy
                        latestGyroRateY = -gx
                    }
                    Surface.ROTATION_180 -> {
                        latestGyroRateX = -gx
                        latestGyroRateY = -gy
                    }
                    else -> {
                        latestGyroRateX = gx
                        latestGyroRateY = gy
                    }
                }
                if (lastGyroNanos > 0L && compInit) {
                    val dt = ((event.timestamp - lastGyroNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    // d(up)/dt = -omega x up with omega = (latestGyroRateX, latestGyroRateY, 0)
                    val dUpX = latestGyroRateY * compUpZ
                    val dUpY = -latestGyroRateX * compUpZ
                    val dUpZ = latestGyroRateX * compUpY - latestGyroRateY * compUpX
                    compUpX += dUpX * dt
                    compUpY += dUpY * dt
                    compUpZ += dUpZ * dt
                    val len = hypot(hypot(compUpX, compUpY), compUpZ).coerceAtLeast(1e-4f)
                    compUpX /= len; compUpY /= len; compUpZ /= len
                }
                lastGyroNanos = event.timestamp
            }

            Sensor.TYPE_ACCELEROMETER -> {
                if (activeFusionMode != FusionMode.ACCEL_GYRO_COMPLEMENTARY || event.values.size < 3) return
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                if (ax.isNaN() || ay.isNaN() || az.isNaN()) return

                val sx = when (rotation) {
                    Surface.ROTATION_90 -> -ay
                    Surface.ROTATION_270 -> ay
                    Surface.ROTATION_180 -> -ax
                    else -> ax
                }
                val sy = when (rotation) {
                    Surface.ROTATION_90 -> ax
                    Surface.ROTATION_270 -> -ax
                    Surface.ROTATION_180 -> -ay
                    else -> ay
                }
                val len = hypot(hypot(sx, sy), az).coerceAtLeast(1e-3f)
                val nx = sx / len
                val ny = sy / len
                val nz = az / len

                if (!compInit) {
                    compUpX = nx; compUpY = ny; compUpZ = nz
                    compInit = true
                } else {
                    compUpX = compUpX * 0.88f + nx * 0.12f
                    compUpY = compUpY * 0.88f + ny * 0.12f
                    compUpZ = compUpZ * 0.88f + nz * 0.12f
                    val cl = hypot(hypot(compUpX, compUpY), compUpZ).coerceAtLeast(1e-4f)
                    compUpX /= cl; compUpY /= cl; compUpZ /= cl
                }
                processDisplayUpInternal(
                    upX = compUpX,
                    upY = compUpY,
                    upZ = compUpZ,
                    smoothingAlpha = DEFAULT_COMPAT_ALPHA,
                    dtSec = -1f,
                    eventTimestampNanos = event.timestamp
                )
            }
        }
    }

    /**
     * Remaps a 3x3 world rotation matrix into the active [displayRotation] frame and updates outputs.
     */
    @JvmOverloads
    fun processRotationMatrixForDisplay(
        displayRotation: Int,
        inRotMatrix: FloatArray,
        smoothingAlpha: Float = DEFAULT_COMPAT_ALPHA,
        eventTimestampNanos: Long = 0L
    ) {
        if (inRotMatrix.size < 9) return
        remapMatrixForDisplayRotation(displayRotation, inRotMatrix, remappedMatrix)
        // World-Up expressed in remapped display coordinates:
        // remappedMatrix[6] = up along screenRight (+X)
        // remappedMatrix[7] = up along screenTop   (+Y)
        // remappedMatrix[8] = up out of screen     (+Z, toward user)
        processDisplayUpInternal(
            upX = remappedMatrix[6],
            upY = remappedMatrix[7],
            upZ = remappedMatrix[8],
            smoothingAlpha = smoothingAlpha,
            dtSec = -1f,
            eventTimestampNanos = eventTimestampNanos
        )
    }

    /**
     * Processes a display-space World-Up unit vector `(upX = +screenRight, upY = +screenTop, upZ = +outOfScreen)`.
     * Exposed for deterministic JVM verification of handheld orientation angles and time-based filtering.
     */
    @JvmOverloads
    fun processDisplayUpForTesting(
        upX: Float,
        upY: Float,
        upZ: Float,
        smoothingAlpha: Float = 1.0f,
        dtSec: Float = -1f
    ) {
        processDisplayUpInternal(
            upX = upX,
            upY = upY,
            upZ = upZ,
            smoothingAlpha = smoothingAlpha,
            dtSec = dtSec,
            eventTimestampNanos = 0L
        )
    }

    private fun processDisplayUpInternal(
        upX: Float,
        upY: Float,
        upZ: Float,
        smoothingAlpha: Float,
        dtSec: Float,
        eventTimestampNanos: Long
    ) {
        if (upX.isNaN() || upY.isNaN() || upZ.isNaN() || upX.isInfinite() || upY.isInfinite() || upZ.isInfinite()) return
        val len = hypot(hypot(upX, upY), upZ).coerceAtLeast(1e-4f)
        val nx = upX / len
        val ny = upY / len
        val nz = upZ / len

        val xyMag = hypot(nx, ny)
        // 1) Roll in display plane: lowering right edge => nx < 0 => rawRollDeg > 0 (Steer/Bank RIGHT).
        //    Blend smoothly to pure in-plane atan2(-nx, ny) for handheld & 90-deg poses so pitch never compresses roll!
        val rollFlat = atan2(-nx, hypot(ny, nz)) * RAD_TO_DEG
        val rollInPlane = atan2(-nx, ny) * RAD_TO_DEG
        val rawRollDeg = when {
            xyMag <= 0.28f -> rollFlat
            xyMag >= 0.45f -> rollInPlane
            else -> {
                val t = ((xyMag - 0.28f) / 0.17f).coerceIn(0f, 1f)
                wrapDeg180(rollFlat + t * wrapDeg180(rollInPlane - rollFlat))
            }
        }

        // 2) Handheld Inclination (0 = flat facing sky, 60 = racing handheld, 90 = vertical facing player,
        //    >90 = top edge pulled toward player). Strictly invariant under steering-wheel roll around +Z!
        val rawInclinationDeg = atan2(xyMag, nz) * RAD_TO_DEG
        // 3) Flat-pose pitch fallback when explicitly calibrated near-flat (< 20 deg inclination)
        val rawFlatPitchDeg = atan2(ny, nz) * RAD_TO_DEG

        applyExtractedAngles(
            rawRollDeg = rawRollDeg,
            rawInclinationDeg = rawInclinationDeg,
            rawFlatPitchDeg = rawFlatPitchDeg,
            smoothingAlpha = smoothingAlpha,
            explicitDtSec = dtSec,
            eventTimestampNanos = eventTimestampNanos
        )
    }

    private fun applyExtractedAngles(
        rawRollDeg: Float,
        rawInclinationDeg: Float,
        rawFlatPitchDeg: Float,
        smoothingAlpha: Float,
        explicitDtSec: Float,
        eventTimestampNanos: Long
    ) {
        lastRawRollDeg = rawRollDeg
        lastRawInclinationDeg = rawInclinationDeg
        lastRawPitchDeg = rawFlatPitchDeg
        diagRawRollDeg = rawRollDeg
        diagRawPitchDeg = if (isHandheldNeutral) rawInclinationDeg else rawFlatPitchDeg
        hasSeenSensorSample = true

        // Handle pending or active noise-resistant calibration settle
        if (pendingCalibrateNextReading) {
            pendingCalibrateNextReading = false
            neutralRollDeg = rawRollDeg
            neutralInclinationDeg = rawInclinationDeg
            neutralPitchDeg = rawFlatPitchDeg
            isHandheldNeutral = rawInclinationDeg >= HANDHELD_INCLINATION_THRESHOLD_DEG
            hasCalibratedBaseline = true
            beginCalibrationSettle(rawRollDeg, rawFlatPitchDeg, rawInclinationDeg)
        }

        if (calSettleTargetSamples > 0) {
            if (calWarmupSkipsRemaining > 0) {
                calWarmupSkipsRemaining--
                resetFilterOutputsOnly()
                return
            }
            calTotalAttempts++
            val dRollAnchor = wrapDeg180(rawRollDeg - calAnchorRollDeg)
            val dIncAnchor = rawInclinationDeg - calAnchorIncDeg
            if (abs(dRollAnchor) <= CALIBRATION_OUTLIER_DEG && abs(dIncAnchor) <= CALIBRATION_OUTLIER_DEG) {
                calSumDeltaRoll += dRollAnchor
                calSumDeltaPitch += wrapDeg180(rawFlatPitchDeg - calAnchorPitchDeg)
                calSumInc += rawInclinationDeg
                calSettleCount++
            }
            if (calSettleCount >= calSettleTargetSamples || calTotalAttempts >= CALIBRATION_MAX_ATTEMPTS) {
                if (calSettleCount > 0) {
                    val invCount = 1f / calSettleCount
                    neutralRollDeg = wrapDeg180(calAnchorRollDeg + calSumDeltaRoll * invCount)
                    neutralInclinationDeg = (calSumInc * invCount).coerceIn(0f, 180f)
                    neutralPitchDeg = wrapDeg180(calAnchorPitchDeg + calSumDeltaPitch * invCount)
                    isHandheldNeutral = neutralInclinationDeg >= HANDHELD_INCLINATION_THRESHOLD_DEG
                }
                hasCalibratedBaseline = true
                calSettleTargetSamples = 0
                calWarmupSkipsRemaining = 0
                calTotalAttempts = 0
                calStatusLabel = "CALIBRATED"
                persistCurrentCalibration()
                resetFilterOutputsOnly()
                return
            }
            resetFilterOutputsOnly()
            return
        }

        val rawDeltaRoll = wrapDeg180(rawRollDeg - neutralRollDeg)
        val rawDeltaPitch = if (isHandheldNeutral) {
            // Pulling top edge toward player increases inclination (e.g. 90 -> 110) => +deltaPitch = NOSE UP
            // Pushing top edge away decreases inclination (e.g. 90 -> 70) => -deltaPitch = NOSE DOWN
            rawInclinationDeg - neutralInclinationDeg
        } else {
            wrapDeg180(rawFlatPitchDeg - neutralPitchDeg)
        }

        val deltaRoll = rawDeltaRoll.coerceIn(-68f, 68f)
        val deltaPitch = rawDeltaPitch.coerceIn(-68f, 68f)
        diagDeltaRollDeg = deltaRoll
        diagDeltaPitchDeg = deltaPitch

        val dtSec: Float = when {
            explicitDtSec > 0f -> explicitDtSec.coerceIn(0.001f, 0.05f)
            eventTimestampNanos > 0L -> {
                val prev = lastFilterEventNanos
                lastFilterEventNanos = eventTimestampNanos
                if (prev > 0L && eventTimestampNanos > prev) {
                    ((eventTimestampNanos - prev) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                } else {
                    0.01f
                }
            }
            else -> -1f
        }

        val snapMode = !filterInitialized || (dtSec < 0f && smoothingAlpha >= 0.999f)
        if (snapMode) {
            smoothedRollDeg = deltaRoll
            smoothedPitchDeg = deltaPitch
            filterInitialized = true
        } else {
            // Adaptive de-jitter: strong smoothing for small sensor noise around a held
            // angle, faster response for deliberate tilts. Single-event gyro spikes are
            // rejected before they reach the filter.
            val rollJitter = abs(deltaRoll - smoothedRollDeg)
            val pitchJitter = abs(deltaPitch - smoothedPitchDeg)
            val rejectRoll = dtSec > 0f && rollJitter > SPIKE_REJECT_DEG
            val rejectPitch = dtSec > 0f && pitchJitter > SPIKE_REJECT_DEG
            if (dtSec > 0f) {
                val tauRoll = if (rollJitter < JITTER_BAND_DEG) SMOOTH_TAU_HOLD_SEC else SMOOTH_TAU_SEC
                val tauPitch = if (pitchJitter < JITTER_BAND_DEG) SMOOTH_TAU_HOLD_SEC else SMOOTH_TAU_SEC
                val alphaRoll = (1f - exp(-dtSec / tauRoll)).coerceIn(0.03f, 0.90f)
                val alphaPitch = (1f - exp(-dtSec / tauPitch)).coerceIn(0.03f, 0.90f)
                if (!rejectRoll) smoothedRollDeg += (deltaRoll - smoothedRollDeg) * alphaRoll
                if (!rejectPitch) smoothedPitchDeg += (deltaPitch - smoothedPitchDeg) * alphaPitch
            } else {
                val alpha = smoothingAlpha.coerceIn(0.05f, 1.0f)
                smoothedRollDeg += (deltaRoll - smoothedRollDeg) * alpha
                smoothedPitchDeg += (deltaPitch - smoothedPitchDeg) * alpha
            }
        }

        diagFilteredRollDeg = smoothedRollDeg
        diagFilteredPitchDeg = smoothedPitchDeg

        val outSteer = mapTiltAxis(
            angleDeg = smoothedRollDeg,
            deadzoneDeg = deadzoneDeg,
            sensitivity = sensitivity,
            invert = invertTilt
        )
        val outRoll = mapTiltAxis(
            angleDeg = smoothedRollDeg,
            deadzoneDeg = deadzoneDeg,
            sensitivity = sensitivity,
            invert = invertRoll
        )
        val outPitch = mapTiltAxis(
            angleDeg = smoothedPitchDeg,
            deadzoneDeg = deadzoneDeg,
            sensitivity = sensitivity,
            invert = invertPitch
        )

        if (snapMode || dtSec < 0f) {
            outputSteer = outSteer
            outputRoll = outRoll
            outputPitch = outPitch
        } else {
            // Rate limit the live stream so sensor glitches cannot spike the controls.
            val maxStep = MAX_OUTPUT_RATE_PER_SEC * dtSec
            outputSteer = moveToward(outputSteer, outSteer, maxStep)
            outputRoll = moveToward(outputRoll, outRoll, maxStep)
            outputPitch = moveToward(outputPitch, outPitch, maxStep)
        }

        _steerInput.value = outputSteer
        _rollInput.value = outputRoll
        _pitchInput.value = outputPitch
    }

    private fun moveToward(current: Float, target: Float, maxStep: Float): Float {
        val diff = target - current
        return when {
            diff > maxStep -> current + maxStep
            diff < -maxStep -> current - maxStep
            else -> target
        }
    }

    private fun refreshCachedDisplayRotation() {
        cachedDisplayRotation = try {
            @Suppress("DEPRECATION")
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        } catch (_: RuntimeException) {
            Surface.ROTATION_0
        }
    }

    private fun registerDisplayListener() {
        if (displayListenerRegistered) return
        try {
            displayManager?.registerDisplayListener(displayListener, mainHandler)
            displayListenerRegistered = true
        } catch (_: RuntimeException) {
            displayListenerRegistered = false
        }
    }

    private fun unregisterDisplayListener() {
        if (!displayListenerRegistered) return
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: RuntimeException) {
        } finally {
            displayListenerRegistered = false
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    companion object {
        private const val TAG = "ApexTiltSensor"
        private const val RAD_TO_DEG = (180.0 / PI).toFloat()

        const val DEFAULT_DEADZONE_DEG = 1.0f
        const val FULL_DEFLECTION_DEG = 25.0f
        const val SMOOTH_TAU_SEC = 0.045f
        const val SMOOTH_TAU_HOLD_SEC = 0.150f
        const val JITTER_BAND_DEG = 0.50f
        const val MAX_OUTPUT_RATE_PER_SEC = 6.0f
        private const val SPIKE_REJECT_DEG = 55f

        private const val DEFAULT_COMPAT_ALPHA = 0.28f
        private const val LIVE_SIGNAL_TIMEOUT_MS = 1000L
        private const val HANDHELD_INCLINATION_THRESHOLD_DEG = 20.0f
        private const val CALIBRATION_WARMUP_SAMPLES = 2
        private const val CALIBRATION_SETTLE_SAMPLES = 8
        private const val CALIBRATION_MAX_ATTEMPTS = 16
        private const val CALIBRATION_OUTLIER_DEG = 4.5f

        fun wrapDeg180(deg: Float): Float {
            var a = deg % 360f
            if (a > 180f) a -= 360f
            if (a < -180f) a += 360f
            return a
        }

        fun mapTiltAxis(
            angleDeg: Float,
            deadzoneDeg: Float,
            sensitivity: Float,
            invert: Boolean,
            fullRangeDeg: Float = FULL_DEFLECTION_DEG
        ): Float {
            if (angleDeg.isNaN() || angleDeg.isInfinite()) return 0f
            val dz = deadzoneDeg.coerceIn(0f, 12f)
            val sens = sensitivity.coerceIn(0.5f, 2.5f)
            val signed = if (invert) -angleDeg else angleDeg
            val mag = abs(signed)
            if (mag <= dz) return 0f
            val activeSpan = (fullRangeDeg - dz).coerceAtLeast(8f)
            val u = (((mag - dz) / activeSpan) * sens).coerceIn(0f, 1f)
            // C^1 smooth progressive curve from 0 at deadzone edge (zero sudden jump, crisp precision near center)
            val shaped = u * (0.72f + 0.28f * u)
            return (if (signed >= 0f) shaped else -shaped).coerceIn(-1f, 1f)
        }

        fun remapMatrixForDisplayRotation(
            displayRotation: Int,
            inMatrix: FloatArray,
            outMatrix: FloatArray
        ) {
            when (displayRotation) {
                Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(
                    inMatrix, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, outMatrix
                )
                Surface.ROTATION_180 -> SensorManager.remapCoordinateSystem(
                    inMatrix, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, outMatrix
                )
                Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(
                    inMatrix, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, outMatrix
                )
                else -> {
                    System.arraycopy(inMatrix, 0, outMatrix, 0, minOf(inMatrix.size, outMatrix.size))
                }
            }
        }
    }
}
