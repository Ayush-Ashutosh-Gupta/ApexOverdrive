package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.engine.GhostReplay
import com.example.model.BoatCourseCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.StuntCourseCatalog
import com.example.model.TrackCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class Medal {
    NONE,
    BRONZE,
    SILVER,
    GOLD
}

enum class SteeringAssistMode(val label: String) {
    OFF("OFF"),
    LOW("LOW"),
    HIGH("HIGH")
}

enum class SteeringMode(val label: String) {
    ANALOG("WHEEL"),
    BUTTONS("BUTTONS"),
    TILT("TILT")
}

enum class FlightControlMode(val label: String) {
    TOUCH("STICK"),
    TILT("TILT")
}

enum class TiltCalibrationProfile(val prefPrefix: String, val defaultInclinationDeg: Float) {
    RACING("gyro_cal_racing", 60f),
    FLIGHT("gyro_cal_flight", 90f),
    BOAT("gyro_cal_boat", 60f)
}

data class GyroCalibrationData(
    val rollDeg: Float,
    val pitchDeg: Float,
    val inclinationDeg: Float,
    val isHandheld: Boolean
)

class GamePreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE)

    init {
        migrateControlDefaultsIfNeeded()
    }

    /**
     * One-time upgrade migration. Older builds could persist auto-steer (LOW/HIGH) and
     * tilt steering on; reset those control defaults to manual wheel steering with all
     * assists off. Values changed by the player after the migration are kept.
     */
    private fun migrateControlDefaultsIfNeeded() {
        if (prefs.getInt(KEY_CONTROL_SCHEMA, 0) >= CONTROL_SCHEMA_VERSION) return
        prefs.edit()
            .putString("steering_mode", SteeringMode.ANALOG.name)
            .putString("flight_control_mode", FlightControlMode.TOUCH.name)
            .putString("boat_steering_mode", SteeringMode.ANALOG.name)
            .putBoolean("use_tilt_controls", false)
            .putString("steering_assist_mode", SteeringAssistMode.OFF.name)
            .putBoolean("stability_assist", false)
            .putBoolean("traction_control", false)
            .putInt(KEY_CONTROL_SCHEMA, CONTROL_SCHEMA_VERSION)
            .apply()
    }

    var selectedVehicleId: String
        get() = safeString("selected_vehicle_id", "car_01")
        set(value) = prefs.edit().putString("selected_vehicle_id", value).apply()

    /**
     * Garage-selected car. Migrates once from the legacy single vehicle slot when
     * the old value was a car, otherwise starts on the default car.
     */
    var selectedCarId: String
        get() {
            if (prefs.contains(KEY_SELECTED_CAR)) return safeString(KEY_SELECTED_CAR, "car_01")
            val legacy = safeString("selected_vehicle_id", "car_01")
            return if (legacy.startsWith("car_")) legacy else "car_01"
        }
        set(value) {
            prefs.edit()
                .putString(KEY_SELECTED_CAR, value)
                .putString("selected_vehicle_id", value)
                .apply()
        }

    /**
     * Garage-selected bike. Migrates once from the legacy single vehicle slot when
     * the old value was a bike, otherwise starts on the default bike.
     */
    var selectedBikeId: String
        get() {
            if (prefs.contains(KEY_SELECTED_BIKE)) return safeString(KEY_SELECTED_BIKE, "bike_01")
            val legacy = safeString("selected_vehicle_id", "bike_01")
            return if (legacy.startsWith("bike_")) legacy else "bike_01"
        }
        set(value) {
            prefs.edit()
                .putString(KEY_SELECTED_BIKE, value)
                .putString("selected_vehicle_id", value)
                .apply()
        }

    var selectedAircraftId: String
        get() = safeString("selected_aircraft_id", "aircraft_01")
        set(value) = prefs.edit().putString("selected_aircraft_id", value).apply()

    var selectedTrackId: String
        get() = safeString("selected_track_id", "track_01")
        set(value) = prefs.edit().putString("selected_track_id", value).apply()

    var steeringMode: SteeringMode
        get() {
            val raw = safeString("steering_mode", "")
            if (raw.isNotEmpty()) {
                return try {
                    SteeringMode.valueOf(raw)
                } catch (_: IllegalArgumentException) {
                    SteeringMode.ANALOG
                }
            }
            return if (prefs.contains("use_tilt_controls") && safeBoolean("use_tilt_controls", false)) {
                SteeringMode.TILT
            } else {
                SteeringMode.ANALOG
            }
        }
        set(value) {
            prefs.edit()
                .putString("steering_mode", value.name)
                .putBoolean("use_tilt_controls", value == SteeringMode.TILT)
                .apply()
        }

    var flightControlMode: FlightControlMode
        get() {
            val raw = safeString("flight_control_mode", "")
            if (raw.isNotEmpty()) {
                return try {
                    FlightControlMode.valueOf(raw)
                } catch (_: IllegalArgumentException) {
                    FlightControlMode.TOUCH
                }
            }
            return if (prefs.contains("use_tilt_controls") && safeBoolean("use_tilt_controls", false)) {
                FlightControlMode.TILT
            } else {
                FlightControlMode.TOUCH
            }
        }
        set(value) {
            prefs.edit().putString("flight_control_mode", value.name).apply()
        }

    var boatSteeringMode: SteeringMode
        get() {
            val raw = safeString("boat_steering_mode", "")
            if (raw.isNotEmpty()) {
                return try {
                    SteeringMode.valueOf(raw)
                } catch (_: IllegalArgumentException) {
                    SteeringMode.ANALOG
                }
            }
            return steeringMode
        }
        set(value) {
            prefs.edit().putString("boat_steering_mode", value.name).apply()
        }

    var useTiltControls: Boolean
        get() = steeringMode == SteeringMode.TILT
        set(value) {
            prefs.edit()
                .putBoolean("use_tilt_controls", value)
                .putString("steering_mode", if (value) SteeringMode.TILT.name else SteeringMode.ANALOG.name)
                .putString("flight_control_mode", if (value) FlightControlMode.TILT.name else FlightControlMode.TOUCH.name)
                .apply()
        }

    var steeringSensitivity: Float
        get() = safeFloat("steering_sensitivity", 1.0f).coerceIn(0.5f, 2.0f)
        set(value) = prefs.edit().putFloat("steering_sensitivity", value.coerceIn(0.5f, 2.0f)).apply()

    var steeringResponseCurve: Float
        get() = safeFloat("steering_response_curve", 0.35f).coerceIn(0.0f, 1.0f)
        set(value) = prefs.edit().putFloat("steering_response_curve", value.coerceIn(0.0f, 1.0f)).apply()

    var cameraFollowStrength: Float
        get() = safeFloat("camera_follow_strength", 1.0f).coerceIn(0.4f, 1.5f)
        set(value) = prefs.edit().putFloat("camera_follow_strength", value.coerceIn(0.4f, 1.5f)).apply()

    var tiltSensitivity: Float
        get() = safeFloat("tilt_sensitivity", 1.0f).coerceIn(0.5f, 2.5f)
        set(value) = prefs.edit().putFloat("tilt_sensitivity", value.coerceIn(0.5f, 2.5f)).apply()

    var gyroDeadzoneDeg: Float
        get() = safeFloat("gyro_deadzone_deg", 1.0f).coerceIn(0.0f, 10.0f)
        set(value) = prefs.edit().putFloat("gyro_deadzone_deg", value.coerceIn(0.0f, 10.0f)).apply()

    var invertTiltSteering: Boolean
        get() = safeBoolean("invert_tilt_steering", false)
        set(value) = prefs.edit().putBoolean("invert_tilt_steering", value).apply()

    var invertGyroPitch: Boolean
        get() = safeBoolean("invert_gyro_pitch", false)
        set(value) = prefs.edit().putBoolean("invert_gyro_pitch", value).apply()

    var invertGyroRoll: Boolean
        get() = safeBoolean("invert_gyro_roll", false)
        set(value) = prefs.edit().putBoolean("invert_gyro_roll", value).apply()

    var steeringAssistMode: SteeringAssistMode
        get() {
            val raw = safeString("steering_assist_mode", SteeringAssistMode.OFF.name)
            return try {
                SteeringAssistMode.valueOf(raw)
            } catch (_: IllegalArgumentException) {
                SteeringAssistMode.OFF
            }
        }
        set(value) = prefs.edit().putString("steering_assist_mode", value.name).apply()

    var stabilityAssist: Boolean
        get() = safeBoolean("stability_assist", false)
        set(value) = prefs.edit().putBoolean("stability_assist", value).apply()

    var tractionControl: Boolean
        get() = safeBoolean("traction_control", false)
        set(value) = prefs.edit().putBoolean("traction_control", value).apply()

    /**
     * Ephemeral (non-persisted) Gyro Test Mode toggle.
     * Forces all assists OFF at runtime without mutating saved user preferences.
     */
    var gyroTestModeEnabled: Boolean
        get() = _gyroTestModeEnabled.value
        set(value) {
            _gyroTestModeEnabled.value = value
        }

    fun effectiveSteeringAssistMode(): SteeringAssistMode =
        if (gyroTestModeEnabled) SteeringAssistMode.OFF else steeringAssistMode

    fun effectiveStabilityAssist(): Boolean =
        if (gyroTestModeEnabled) false else stabilityAssist

    fun effectiveTractionControl(): Boolean =
        if (gyroTestModeEnabled) false else tractionControl

    fun getGyroCalibration(profile: TiltCalibrationProfile): GyroCalibrationData? {
        val flagKey = "${profile.prefPrefix}_saved"
        if (!safeBoolean(flagKey, false)) return null
        val roll = safeFloat("${profile.prefPrefix}_roll", 0f).coerceIn(-180f, 180f)
        val pitch = safeFloat("${profile.prefPrefix}_pitch", profile.defaultInclinationDeg).coerceIn(-180f, 180f)
        val inc = safeFloat("${profile.prefPrefix}_inc", profile.defaultInclinationDeg).coerceIn(0f, 180f)
        val handheld = safeBoolean("${profile.prefPrefix}_handheld", true)
        return GyroCalibrationData(
            rollDeg = roll,
            pitchDeg = pitch,
            inclinationDeg = inc,
            isHandheld = handheld
        )
    }

    fun setGyroCalibration(profile: TiltCalibrationProfile, data: GyroCalibrationData) {
        prefs.edit()
            .putBoolean("${profile.prefPrefix}_saved", true)
            .putFloat("${profile.prefPrefix}_roll", data.rollDeg.coerceIn(-180f, 180f))
            .putFloat("${profile.prefPrefix}_pitch", data.pitchDeg.coerceIn(-180f, 180f))
            .putFloat("${profile.prefPrefix}_inc", data.inclinationDeg.coerceIn(0f, 180f))
            .putBoolean("${profile.prefPrefix}_handheld", data.isHandheld)
            .apply()
    }

    fun clearGyroCalibrations() {
        val editor = prefs.edit()
        for (profile in TiltCalibrationProfile.entries) {
            editor
                .remove("${profile.prefPrefix}_saved")
                .remove("${profile.prefPrefix}_roll")
                .remove("${profile.prefPrefix}_pitch")
                .remove("${profile.prefPrefix}_inc")
                .remove("${profile.prefPrefix}_handheld")
        }
        editor.apply()
    }

    fun resetControlSettingsToDefaults() {
        prefs.edit()
            .putString("steering_mode", SteeringMode.ANALOG.name)
            .putString("flight_control_mode", FlightControlMode.TOUCH.name)
            .putString("boat_steering_mode", SteeringMode.ANALOG.name)
            .putBoolean("use_tilt_controls", false)
            .putFloat("steering_sensitivity", 1.0f)
            .putFloat("steering_response_curve", 0.35f)
            .putFloat("camera_follow_strength", 1.0f)
            .putFloat("tilt_sensitivity", 1.0f)
            .putFloat("gyro_deadzone_deg", 1.0f)
            .putBoolean("invert_tilt_steering", false)
            .putBoolean("invert_gyro_pitch", false)
            .putBoolean("invert_gyro_roll", false)
            .putString("steering_assist_mode", SteeringAssistMode.OFF.name)
            .putBoolean("stability_assist", false)
            .putBoolean("traction_control", false)
            .apply()
        gyroTestModeEnabled = false
        clearGyroCalibrations()
    }

    var soundEnabled: Boolean
        get() = safeBoolean("sound_enabled", true)
        set(value) = prefs.edit().putBoolean("sound_enabled", value).apply()

    var hapticsEnabled: Boolean
        get() = safeBoolean("haptics_enabled", true)
        set(value) = prefs.edit().putBoolean("haptics_enabled", value).apply()

    var orientationMode: String
        get() {
            val raw = safeString("orientation_mode", "auto")
            return if (raw == "auto" || raw == "landscape" || raw == "portrait") raw else "auto"
        }
        set(value) {
            val valid = if (value == "auto" || value == "landscape" || value == "portrait") value else "auto"
            prefs.edit().putString("orientation_mode", valid).apply()
        }

    var showPerformanceOverlay: Boolean
        get() = safeBoolean("show_perf_overlay", false)
        set(value) = prefs.edit().putBoolean("show_perf_overlay", value).apply()

    var totalRaces: Int
        get() = safeInt("total_races", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("total_races", value.coerceAtLeast(0)).apply()

    var totalWins: Int
        get() = safeInt("total_wins", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("total_wins", value.coerceAtLeast(0)).apply()

    var totalDistanceKm: Float
        get() = safeFloat("total_distance_km", 0f).coerceAtLeast(0f)
        set(value) = prefs.edit().putFloat("total_distance_km", value.coerceAtLeast(0f)).apply()

    fun getBestLapTimeMs(trackId: String): Long {
        return safeLong("best_lap_$trackId", 0L).coerceAtLeast(0L)
    }

    fun setBestLapTimeMs(trackId: String, timeMs: Long): Boolean {
        if (timeMs <= 0L) return false
        val current = getBestLapTimeMs(trackId)
        if (current == 0L || timeMs < current) {
            prefs.edit().putLong("best_lap_$trackId", timeMs).apply()
            return true
        }
        return false
    }

    fun getTrackHighScore(trackId: String): Int {
        return safeInt("high_score_$trackId", 0).coerceAtLeast(0)
    }

    fun setTrackHighScore(trackId: String, score: Int): Boolean {
        val current = getTrackHighScore(trackId)
        if (score > current) {
            prefs.edit().putInt("high_score_$trackId", score).apply()
            return true
        }
        return false
    }

    fun getTrackMedal(trackId: String): Medal {
        val raw = safeString("medal_$trackId", Medal.NONE.name)
        return try {
            Medal.valueOf(raw)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid medal value '$raw' for $trackId, resetting to NONE", e)
            Medal.NONE
        }
    }

    fun setTrackMedal(trackId: String, medal: Medal) {
        val current = getTrackMedal(trackId)
        if (medal.ordinal > current.ordinal) {
            prefs.edit().putString("medal_$trackId", medal.name).apply()
        }
    }

    fun getGhostReplay(trackId: String): GhostReplay? {
        val raw = try {
            prefs.getString("ghost_replay_$trackId", null)
        } catch (e: ClassCastException) {
            Log.w(TAG, "Corrupted ghost replay type for $trackId", e)
            null
        } ?: return null
        return GhostReplay.deserialize(raw)
    }

    fun saveGhostReplay(replay: GhostReplay) {
        prefs.edit().putString("ghost_replay_${replay.trackId}", replay.serialize()).apply()
    }

    fun getTotalMedals(): Int {
        var count = 0
        for (track in TrackCatalog.tracks) {
            if (getTrackMedal(track.id) != Medal.NONE) {
                count++
            }
        }
        return count
    }

    // --- Solo Stunt Mode Persistence (strictly isolated with "stunt_" prefix) ---

    var selectedStuntCourseId: String
        get() = safeString("stunt_selected_course_id", "stunt_01")
        set(value) = prefs.edit().putString("stunt_selected_course_id", value).apply()

    var totalStuntRuns: Int
        get() = safeInt("stunt_total_runs", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("stunt_total_runs", value.coerceAtLeast(0)).apply()

    fun getStuntBestScore(courseId: String): Int {
        return safeInt("stunt_best_score_$courseId", 0).coerceAtLeast(0)
    }

    fun setStuntBestScore(courseId: String, score: Int): Boolean {
        val current = getStuntBestScore(courseId)
        if (score > current) {
            prefs.edit().putInt("stunt_best_score_$courseId", score).apply()
            return true
        }
        return false
    }

    fun getStuntBestTimeMs(courseId: String): Long {
        return safeLong("stunt_best_time_$courseId", 0L).coerceAtLeast(0L)
    }

    fun setStuntBestTimeMs(courseId: String, timeMs: Long): Boolean {
        if (timeMs <= 0L) return false
        val current = getStuntBestTimeMs(courseId)
        if (current == 0L || timeMs < current) {
            prefs.edit().putLong("stunt_best_time_$courseId", timeMs).apply()
            return true
        }
        return false
    }

    fun getStuntMedal(courseId: String): Medal {
        val raw = safeString("stunt_medal_$courseId", Medal.NONE.name)
        return try {
            Medal.valueOf(raw)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid stunt medal '$raw' for $courseId, resetting to NONE", e)
            Medal.NONE
        }
    }

    fun setStuntMedal(courseId: String, medal: Medal) {
        val current = getStuntMedal(courseId)
        if (medal.ordinal > current.ordinal) {
            prefs.edit().putString("stunt_medal_$courseId", medal.name).apply()
        }
    }

    fun getTotalStuntMedals(): Int {
        var count = 0
        for (course in StuntCourseCatalog.courses) {
            if (getStuntMedal(course.id) != Medal.NONE) {
                count++
            }
        }
        return count
    }

    // --- Solo Flight Mode Persistence (strictly isolated with "flight_" prefix) ---

    var selectedFlightCourseId: String
        get() = safeString("flight_selected_course_id", "flight_01")
        set(value) = prefs.edit().putString("flight_selected_course_id", value).apply()

    var totalFlightRuns: Int
        get() = safeInt("flight_total_runs", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("flight_total_runs", value.coerceAtLeast(0)).apply()

    var totalCleanLandings: Int
        get() = safeInt("flight_landings_count", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("flight_landings_count", value.coerceAtLeast(0)).apply()

    fun getFlightBestScore(courseId: String): Int {
        return safeInt("flight_best_score_$courseId", 0).coerceAtLeast(0)
    }

    fun setFlightBestScore(courseId: String, score: Int): Boolean {
        val current = getFlightBestScore(courseId)
        if (score > current) {
            prefs.edit().putInt("flight_best_score_$courseId", score).apply()
            return true
        }
        return false
    }

    fun getFlightBestTimeMs(courseId: String): Long {
        return safeLong("flight_best_time_$courseId", 0L).coerceAtLeast(0L)
    }

    fun setFlightBestTimeMs(courseId: String, timeMs: Long): Boolean {
        if (timeMs <= 0L) return false
        val current = getFlightBestTimeMs(courseId)
        if (current == 0L || timeMs < current) {
            prefs.edit().putLong("flight_best_time_$courseId", timeMs).apply()
            return true
        }
        return false
    }

    fun getFlightMedal(courseId: String): Medal {
        val raw = safeString("flight_medal_$courseId", Medal.NONE.name)
        return try {
            Medal.valueOf(raw)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid flight medal '$raw' for $courseId, resetting to NONE", e)
            Medal.NONE
        }
    }

    fun setFlightMedal(courseId: String, medal: Medal) {
        val current = getFlightMedal(courseId)
        if (medal.ordinal > current.ordinal) {
            prefs.edit().putString("flight_medal_$courseId", medal.name).apply()
        }
    }

    fun getTotalFlightMedals(): Int {
        var count = 0
        for (course in FlightCourseCatalog.courses) {
            if (getFlightMedal(course.id) != Medal.NONE) {
                count++
            }
        }
        return count
    }

    // --- Boat Racing Mode Persistence (strictly isolated with "boat_" prefix) ---

    var selectedBoatId: String
        get() = safeString("boat_selected_boat_id", "boat_01")
        set(value) = prefs.edit().putString("boat_selected_boat_id", value).apply()

    var selectedBoatCourseId: String
        get() = safeString("boat_selected_course_id", "boat_course_01")
        set(value) = prefs.edit().putString("boat_selected_course_id", value).apply()

    var totalBoatRaces: Int
        get() = safeInt("boat_total_races", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("boat_total_races", value.coerceAtLeast(0)).apply()

    var totalBoatWins: Int
        get() = safeInt("boat_total_wins", 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt("boat_total_wins", value.coerceAtLeast(0)).apply()

    fun getBoatBestTimeMs(courseId: String): Long {
        return safeLong("boat_best_time_$courseId", 0L).coerceAtLeast(0L)
    }

    fun setBoatBestTimeMs(courseId: String, timeMs: Long): Boolean {
        if (timeMs <= 0L) return false
        val current = getBoatBestTimeMs(courseId)
        if (current == 0L || timeMs < current) {
            prefs.edit().putLong("boat_best_time_$courseId", timeMs).apply()
            return true
        }
        return false
    }

    fun getBoatBestScore(courseId: String): Int {
        return safeInt("boat_best_score_$courseId", 0).coerceAtLeast(0)
    }

    fun setBoatBestScore(courseId: String, score: Int): Boolean {
        val current = getBoatBestScore(courseId)
        if (score > current) {
            prefs.edit().putInt("boat_best_score_$courseId", score).apply()
            return true
        }
        return false
    }

    fun getBoatMedal(courseId: String): Medal {
        val raw = safeString("boat_medal_$courseId", Medal.NONE.name)
        return try {
            Medal.valueOf(raw)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid boat medal '$raw' for $courseId, resetting to NONE", e)
            Medal.NONE
        }
    }

    fun setBoatMedal(courseId: String, medal: Medal) {
        val current = getBoatMedal(courseId)
        if (medal.ordinal > current.ordinal) {
            prefs.edit().putString("boat_medal_$courseId", medal.name).apply()
        }
    }

    fun getTotalBoatMedals(): Int {
        var count = 0
        for (course in BoatCourseCatalog.courses) {
            if (getBoatMedal(course.id) != Medal.NONE) {
                count++
            }
        }
        return count
    }

    private fun safeString(key: String, default: String): String = try {
        prefs.getString(key, default) ?: default
    } catch (e: ClassCastException) {
        Log.w(TAG, "Type mismatch reading String pref '$key'", e)
        default
    }

    private fun safeBoolean(key: String, default: Boolean): Boolean = try {
        prefs.getBoolean(key, default)
    } catch (e: ClassCastException) {
        Log.w(TAG, "Type mismatch reading Boolean pref '$key'", e)
        default
    }

    private fun safeFloat(key: String, default: Float): Float = try {
        val v = prefs.getFloat(key, default)
        if (v.isNaN() || v.isInfinite()) default else v
    } catch (e: ClassCastException) {
        Log.w(TAG, "Type mismatch reading Float pref '$key'", e)
        default
    }

    private fun safeInt(key: String, default: Int): Int = try {
        prefs.getInt(key, default)
    } catch (e: ClassCastException) {
        Log.w(TAG, "Type mismatch reading Int pref '$key'", e)
        default
    }

    private fun safeLong(key: String, default: Long): Long = try {
        prefs.getLong(key, default)
    } catch (e: ClassCastException) {
        Log.w(TAG, "Type mismatch reading Long pref '$key'", e)
        default
    }

    companion object {
        private const val TAG = "ApexOverdrivePrefs"
        private const val KEY_CONTROL_SCHEMA = "control_defaults_schema"
        private const val KEY_SELECTED_CAR = "car_selected_car_id"
        private const val KEY_SELECTED_BIKE = "bike_selected_bike_id"
        private const val CONTROL_SCHEMA_VERSION = 2

        private val _gyroTestModeEnabled = MutableStateFlow(false)
        val gyroTestModeState: StateFlow<Boolean> = _gyroTestModeEnabled.asStateFlow()

        fun formatLapTime(timeMs: Long): String {
            if (timeMs <= 0L) return "--:--.---"
            val minutes = timeMs / 60000
            val seconds = (timeMs % 60000) / 1000
            val millis = timeMs % 1000
            return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, millis)
        }
    }
}
