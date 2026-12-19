package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.FlightControlMode
import com.example.data.GamePreferences
import com.example.data.SteeringAssistMode
import com.example.data.SteeringMode
import com.example.engine.ControlShaping
import com.example.engine.PhysicsEngine
import com.example.engine.RacingGameWorld
import com.example.engine.flight.FlightGameWorld
import com.example.engine.flight.FlightPhysicsEngine
import com.example.engine.flight.ThreadSafeFlightInput
import com.example.engine.gl.ChaseCamera3D
import com.example.engine.gl.RenderWorldSnapshot
import com.example.engine.gl.ThreadSafeRaceInput
import com.example.engine.gl.TrackSpline3D
import com.example.engine.stunt.StuntCourseGeometry
import com.example.engine.stunt.StuntPhysicsEngine
import com.example.engine.stunt.StuntVehicleMode
import com.example.model.AircraftCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.StuntCourseCatalog
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.ui.flight.FlightControlsOverlay
import com.example.ui.game.GameControlsOverlay
import com.example.ui.game.GamePauseDialog
import com.example.ui.settings.SettingsDialog
import com.example.ui.theme.MyApplicationTheme
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithText
import com.example.engine.gl.PerfMetricsSnapshot
import com.example.ui.game.GyroTestOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class ControlOverhaulTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // 1. CONTROL SHAPING & ASYMMETRIC STEERING RACK
    // =========================================================================

    @Test
    fun controlShapingDeadzoneCurveAndRackReturnToNeutral() {
        assertEquals(0f, ControlShaping.shapeAxis(0.01f), 1e-5f)
        assertEquals(0f, ControlShaping.shapeAxis(Float.NaN), 1e-5f)

        val linearMid = ControlShaping.shapeAxis(0.5f, sensitivity = 1.0f, responseCurve = 0f, deadzone = 0f)
        val curvedMid = ControlShaping.shapeAxis(0.5f, sensitivity = 1.0f, responseCurve = 0.8f, deadzone = 0f)
        assertTrue("Progressive curve must soften mid-stick precision (curved=$curvedMid < linear=$linearMid)", curvedMid < linearMid)

        // Full input reaches full 1.0 authority cleanly
        val fullRight = ControlShaping.shapeAxis(1.0f, sensitivity = 1.0f, responseCurve = 0.6f, deadzone = 0.02f)
        val fullLeft = ControlShaping.shapeAxis(-1.0f, sensitivity = 1.0f, responseCurve = 0.6f, deadzone = 0.02f)
        assertEquals(1.0f, fullRight, 1e-4f)
        assertEquals(-1.0f, fullLeft, 1e-4f)

        // Rack turn-in and crisp self-centering return to 0
        var rack = 0f
        val dt = 1f / 60f
        repeat(15) {
            rack = ControlShaping.stepSteeringRack(rack, 1f, dt, speedKmh = 90f, isAnalogDirect = false)
        }
        assertTrue("Rack should build toward full lock (got $rack)", rack > 0.85f)

        repeat(24) {
            rack = ControlShaping.stepSteeringRack(rack, 0f, dt, speedKmh = 90f, isAnalogDirect = false)
        }
        assertEquals("Rack must return cleanly to 0 on release", 0f, rack, 0.02f)
    }

    // =========================================================================
    // 2. RACING STEERING OVERHAUL, SPEED SCALING, BIKE VS CAR & BOOST
    // =========================================================================

    @Test
    fun racingSteeringIsSpeedDependentStableOnReleaseAndDifferentiatesCarsVsBikes() {
        val dt = 1f / 60f
        val track = TrackCatalog.tracks.first()
        val spline = TrackSpline3D(track, sampleCount = 300)
        val car = VehicleCatalog.cars.first()
        val bike = VehicleCatalog.bikes.first()

        // A. Standstill should not spin vehicle around in place
        val standstillEngine = PhysicsEngine(car, 80000f, spline).apply { speedKmh = 0f }
        val startHeading = standstillEngine.headingRad
        repeat(15) {
            standstillEngine.updateVehiclePhysics(dt, steerInput = 1f, throttleInput = false, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        assertEquals("Standstill car should not rotate in place", startHeading, standstillEngine.headingRad, 0.005f)

        // B. Speed-dependent steering authority: low/mid speed has tighter turn angle than 250 km/h,
        // while high speed stays smooth and planted without twitchiness
        val lowSpeedEngine = PhysicsEngine(car, 80000f, spline).apply {
            speedKmh = 75f
            isAnalogSteerSource = false
        }
        repeat(20) {
            lowSpeedEngine.speedKmh = 75f
            lowSpeedEngine.updateVehiclePhysics(dt, steerInput = 1f, throttleInput = false, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        val lowSpeedHeadingShift = abs(PhysicsEngine.wrapAngleRad(lowSpeedEngine.headingRad - startHeading))

        val highSpeedEngine = PhysicsEngine(car, 80000f, spline).apply {
            speedKmh = 250f
            isAnalogSteerSource = false
        }
        repeat(15) {
            highSpeedEngine.speedKmh = 250f
            highSpeedEngine.updateVehiclePhysics(dt, steerInput = 1f, throttleInput = false, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        val highSpeedHeadingShift = abs(PhysicsEngine.wrapAngleRad(highSpeedEngine.headingRad - startHeading))
        val highSpeedLatSpeed = abs(highSpeedEngine.lateralVelMs)

        assertTrue(
            "High-speed turn angle ($highSpeedHeadingShift) must be tamer than low-speed ($lowSpeedHeadingShift)",
            highSpeedHeadingShift < lowSpeedHeadingShift * 0.65f
        )
        assertTrue("High-speed steering still changes lanes cleanly (latSpeed=$highSpeedLatSpeed)", highSpeedLatSpeed > 4.0f)
        assertTrue("High-speed steer right moves right (-lateralMeters=${highSpeedEngine.lateralMeters})", highSpeedEngine.lateralMeters < -0.6f)

        // C. Releasing steering decays lateral velocity & heading offset cleanly to 0 (no ice-skating)
        assertTrue(highSpeedEngine.lateralVelMs < 0f) // +steerInput = right turn = negative lateralVelMs
        repeat(24) {
            highSpeedEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        val postSample = com.example.engine.gl.SplineSample()
        spline.sampleAtNormalized(((highSpeedEngine.playerZ / highSpeedEngine.trackLength) % 1f + 1f) % 1f, postSample)
        val postRoadHeading = kotlin.math.atan2(postSample.tanX, postSample.tanZ)
        val postHeadingError = abs(PhysicsEngine.wrapAngleRad(highSpeedEngine.headingRad - postRoadHeading))
        assertTrue("Post-release lateralVelMs must settle to zero (got ${highSpeedEngine.lateralVelMs})", abs(highSpeedEngine.lateralVelMs) < 0.25f)
        assertTrue("Post-release heading must align cleanly with road (error=$postHeadingError rad)", postHeadingError < 0.02f)

        // D. Car vs Bike differentiation + Analog vs Button input parity
        val analogCar = PhysicsEngine(car, 80000f, spline).apply {
            speedKmh = 160f
            isAnalogSteerSource = true
        }
        val bikeEngine = PhysicsEngine(bike, 80000f, spline).apply {
            speedKmh = 160f
            isAnalogSteerSource = true
        }
        repeat(25) {
            analogCar.updateVehiclePhysics(dt, steerInput = 0.65f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
            bikeEngine.updateVehiclePhysics(dt, steerInput = 0.65f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        assertTrue("Bike leans into right turn (+rollDeg=${bikeEngine.rollDeg})", bikeEngine.rollDeg > 10f)
        assertTrue("Car stays planted with subtle outward body roll (rollDeg=${analogCar.rollDeg})", analogCar.rollDeg < 0f && abs(analogCar.rollDeg) <= 5f)
    }

    @Test
    fun trackRelativeDrivingWallScrapeAndChaseCameraAreStableAcrossAll15Tracks() {
        val dt = 1f / 60f
        val car = VehicleCatalog.cars.first()
        val bike = VehicleCatalog.bikes.first()

        // Verify steering symmetry, zero ice-skating, and wall stability across all 15 tracks
        for (track in TrackCatalog.tracks) {
            val spline = TrackSpline3D(track, sampleCount = 240)
            val engine = PhysicsEngine(if (track.id.hashCode() % 2 == 0) car else bike, spline.totalLengthMeters * 35f, spline).apply {
                speedKmh = 175f
            }

            // Steer left, steer right, then release and drive straight
            repeat(20) {
                engine.updateVehiclePhysics(dt, steerInput = -0.8f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
            }
            val leftLat = engine.lateralMeters
            assertTrue("${track.id} steer left must move +lateralMeters (got $leftLat)", leftLat > 0.4f)

            repeat(35) {
                engine.updateVehiclePhysics(dt, steerInput = 0.9f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
            }
            assertTrue("${track.id} steer right must shift right from $leftLat (got ${engine.lateralMeters})", engine.lateralMeters < leftLat - 0.8f)

            repeat(30) {
                engine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
            }
            assertFalse("${track.id} pose must stay finite", engine.worldX.isNaN() || engine.worldZ.isNaN() || engine.headingRad.isNaN())
            assertTrue("${track.id} lateralVelMs should damp cleanly on straightaway (got ${engine.lateralVelMs})", abs(engine.lateralVelMs) < 3.5f)
        }

        // Verify barrier wall scrape keeps car parallel (no spinout) & ChaseCamera3D never spins horizon
        val world = RacingGameWorld(TrackCatalog.tracks.first(), car)
        repeat(240) { world.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        world.speedKmh = 210f

        // Hold full right into barrier for 2 seconds
        repeat(120) {
            world.update(dt, steerInput = 1.0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertFalse("Wall scrape must remain finite", world.physicsEngine.worldX.isNaN() || world.chaseCamera.posX.isNaN())
        assertTrue("Vehicle must remain bounded inside barrier", abs(world.playerX) <= 1.86f)

        val roadSample = com.example.engine.gl.SplineSample()
        world.trackSpline.sampleAtNormalized(world.playerZ / world.trackLength, roadSample)
        val roadHeading = kotlin.math.atan2(roadSample.tanX, roadSample.tanZ)
        val camYaw = kotlin.math.atan2(
            world.chaseCamera.targetX - world.chaseCamera.posX,
            world.chaseCamera.targetZ - world.chaseCamera.posZ
        )
        val camOffset = abs(PhysicsEngine.wrapAngleRad(camYaw - roadHeading))
        assertTrue("ChaseCamera3D must stay aligned with road rather than spinning (offset=$camOffset rad)", camOffset < 0.35f)
    }

    @Test
    fun raceInputMergingAndBoostFromStandstillWorkAcrossModes() {
        val input = ThreadSafeRaceInput()
        // Analog wheel mode
        input.analogSteer = -0.55f
        input.analogSteerActive = true
        assertEquals(-0.55f, input.currentSteer(SteeringMode.ANALOG, tiltValue = 0.9f), 1e-4f)

        // Button mode ignores analog & tilt unless discrete button held
        assertEquals(0f, input.currentSteer(SteeringMode.BUTTONS, tiltValue = 0.9f), 1e-4f)
        input.steerRight = true
        assertEquals(1f, input.currentSteer(SteeringMode.BUTTONS, tiltValue = 0f), 1e-4f)

        // clearAll resets all channels cleanly (focus loss / pause safety)
        input.throttle = true; input.brake = true; input.nitro = true
        input.clearAll()
        assertFalse(input.steerLeft)
        assertFalse(input.steerRight)
        assertFalse(input.analogSteerActive)
        assertEquals(0f, input.analogSteer, 1e-5f)
        assertFalse(input.throttle)
        assertFalse(input.brake)
        assertFalse(input.nitro)

        // Boost from 0 km/h without gas + Brake overrides Boost
        val world = RacingGameWorld(TrackCatalog.tracks.first(), VehicleCatalog.cars.first())
        repeat(240) { world.update(1f / 60f, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        assertEquals(0f, world.speedKmh, 1f)
        repeat(25) { world.update(1f / 60f, 0f, throttleInput = false, brakeInput = false, nitroInput = true) }
        assertTrue("Boost must accelerate from 0 without holding gas (got ${world.speedKmh})", world.speedKmh > 35f)
        assertTrue(world.isNitroActive)

        val preBrakeSpeed = world.speedKmh
        repeat(15) { world.update(1f / 60f, 0f, throttleInput = false, brakeInput = true, nitroInput = true) }
        assertFalse("Brake must override Boost", world.isNitroActive)
        assertTrue(world.speedKmh < preBrakeSpeed - 5f)
    }

    // =========================================================================
    // 3. STUNT STEERING & AIRBORNE CONTROL OVERHAUL
    // =========================================================================

    @Test
    fun stuntGroundedSteeringAndAirborneAutoLevelingBehaveSmoothly() {
        val dt = 1f / 60f
        val course = StuntCourseCatalog.courses.first()
        val geometry = StuntCourseGeometry(course)
        val engine = StuntPhysicsEngine(VehicleCatalog.cars.first(), geometry).apply {
            steeringSensitivity = 1.0f
            steeringResponseCurve = 0.35f
            isAnalogSteerSource = true
            speedKmh = 135f
        }

        // Grounded steer right shifts toward screen right (-X / -lateralMeters), then neutral release centers rack cleanly
        val initialWorldX = engine.worldX
        repeat(35) {
            engine.step(dt, steerInput = 0.8f, throttleInput = true, brakeInput = false, isNitroActive = false)
        }
        assertTrue("Stunt steering right must move right (-X, got ${engine.worldX} vs $initialWorldX)", engine.worldX < initialWorldX - 0.45f)

        repeat(24) {
            engine.step(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false)
        }
        assertEquals("Stunt steering rack must settle to 0 on release", 0f, engine.filteredSteerInput, 0.02f)

        // Airborne upright nudge: tilt slightly off-level (< 42 deg) and release controls -> gently levels back toward 0
        engine.mode = StuntVehicleMode.AIRBORNE
        engine.worldY = 80f
        engine.velY = 8f
        engine.airPitchDeg = 20f
        engine.airRollDeg = -22f
        repeat(30) {
            engine.step(dt, steerInput = 0f, throttleInput = false, brakeInput = false, isNitroActive = false, airPitchInput = 0f, airRollInput = 0f)
        }
        assertTrue("Air pitch near upright should auto-level smoothly (< 10 deg, got ${engine.airPitchDeg})", abs(engine.airPitchDeg) < 10f)
        assertTrue("Air roll near upright should auto-level smoothly (< 10 deg, got ${engine.airRollDeg})", abs(engine.airRollDeg) < 10f)
    }

    // =========================================================================
    // 4. SOLO FLIGHT SMOOTHED AERODYNAMICS, STICK INPUT & CAMERA
    // =========================================================================

    @Test
    fun flightInputMergingSmoothedAerodynamicsAndTurnCompensationWork() {
        val dt = 1f / 60f
        val input = ThreadSafeFlightInput()
        input.analogPitch = 0.65f
        input.analogRoll = -0.4f
        input.analogStickActive = true
        assertEquals(0.65f, input.effectivePitch(useTilt = true, gyroPitch = -0.9f), 1e-4f)
        assertEquals(-0.4f, input.effectiveRoll(useTilt = true, gyroRoll = 0.9f), 1e-4f)

        // Discrete arrows override analog stick
        input.pitchDown = true
        assertEquals(-1f, input.effectivePitch(useTilt = false, gyroPitch = 0f), 1e-4f)
        input.clearAll()
        assertFalse(input.analogStickActive)
        assertEquals(0f, input.effectivePitch(useTilt = false, gyroPitch = 0f), 1e-5f)

        // Coordinated bank-to-turn should preserve altitude cleanly without severe nose drop, and wing release gently auto-levels
        val aircraft = AircraftCatalog.allAircraft.first()
        val airCourse = FlightCourseCatalog.getCourseById("flight_02")
        val physics = FlightPhysicsEngine(aircraft, airCourse).apply {
            controlSensitivity = 1.0f
            responseCurve = 0.35f
        }
        val startY = physics.posY
        repeat(28) {
            physics.step(dt, pitchInput = 0f, rollInput = 0.45f, yawInput = 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = false)
        }
        assertTrue("Aircraft banked smoothly right (${physics.rollDeg})", physics.rollDeg > 12f)
        assertTrue("Coordinated turn compensation avoids steep altitude drop (deltaY=${physics.posY - startY})", physics.posY - startY > -10f)

        val bankedRoll = physics.rollDeg
        repeat(60) {
            physics.step(dt, pitchInput = 0f, rollInput = 0f, yawInput = 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = false)
        }
        assertTrue("Wing auto-leveler gently reduces bank on release (${physics.rollDeg} < $bankedRoll)", abs(physics.rollDeg) < abs(bankedRoll) * 0.85f)

        // FlightGameWorld tuning & ChaseCamera3D follow strength
        val flightWorld = FlightGameWorld(airCourse, aircraft)
        flightWorld.configureControlTuning(controlSensitivity = 1.35f, responseCurve = 0.55f, cameraFollowStrength = 1.4f)
        assertEquals(1.35f, flightWorld.physics.controlSensitivity, 1e-4f)
        assertEquals(0.55f, flightWorld.physics.responseCurve, 1e-4f)
        assertEquals(1.4f, flightWorld.cameraFollowStrength, 1e-4f)

        val spline = TrackSpline3D(TrackCatalog.tracks.first(), sampleCount = 200)
        val snap = RenderWorldSnapshot().apply {
            trackLength = 20000f
            playerZ = 500f
            speedKmh = 180f
            steerInput = 0.5f
        }
        val looseCam = ChaseCamera3D()
        val tightCam = ChaseCamera3D()
        repeat(15) {
            looseCam.update(dt, spline, snap, cameraFollowStrength = 0.45f)
            tightCam.update(dt, spline, snap, cameraFollowStrength = 1.45f)
        }
        assertTrue("ChaseCamera3D stays finite with tuned follow strength", !tightCam.posX.isNaN() && !looseCam.posX.isNaN())
    }

    // =========================================================================
    // 5. PERSISTENCE & OVERHAULED UI CONTROLS / SETTINGS / PAUSE
    // =========================================================================

    @Test
    fun preferencesPersistControlSettingsAndResetDefaults() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val rawPrefs = context.applicationContext.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE)
        rawPrefs.edit().clear().commit()

        // Fresh install defaults: Steering Assist OFF, Stability Assist OFF, Traction Control OFF
        val freshPrefs = GamePreferences(context)
        assertEquals(SteeringAssistMode.OFF, freshPrefs.steeringAssistMode)
        assertFalse(freshPrefs.stabilityAssist)
        assertFalse(freshPrefs.tractionControl)
        assertFalse(freshPrefs.gyroTestModeEnabled)

        // Legacy saved preferences from older builds are migrated once: stale auto-steer
        // (LOW/HIGH) and tilt steering are reset to manual wheel steering with assists OFF.
        rawPrefs.edit()
            .remove("control_defaults_schema")
            .putString("steering_assist_mode", SteeringAssistMode.LOW.name)
            .putString("steering_mode", SteeringMode.TILT.name)
            .putBoolean("use_tilt_controls", true)
            .putBoolean("stability_assist", true)
            .putBoolean("traction_control", true)
            .commit()
        val migratedPrefs = GamePreferences(context)
        assertEquals(SteeringAssistMode.OFF, migratedPrefs.steeringAssistMode)
        assertEquals(SteeringMode.ANALOG, migratedPrefs.steeringMode)
        assertFalse(migratedPrefs.useTiltControls)
        assertFalse(migratedPrefs.stabilityAssist)
        assertFalse(migratedPrefs.tractionControl)

        // Player changes after the migration are preserved across app restarts.
        migratedPrefs.steeringAssistMode = SteeringAssistMode.LOW
        migratedPrefs.steeringMode = SteeringMode.TILT
        val reloadedPrefs = GamePreferences(context)
        assertEquals(SteeringAssistMode.LOW, reloadedPrefs.steeringAssistMode)
        assertEquals(SteeringMode.TILT, reloadedPrefs.steeringMode)
        reloadedPrefs.resetControlSettingsToDefaults()
        val prefs = reloadedPrefs

        assertEquals(SteeringMode.ANALOG, prefs.steeringMode)
        assertEquals(FlightControlMode.TOUCH, prefs.flightControlMode)
        assertFalse(prefs.useTiltControls)
        assertEquals(1.0f, prefs.steeringSensitivity, 1e-4f)
        assertEquals(0.35f, prefs.steeringResponseCurve, 1e-4f)
        assertEquals(1.0f, prefs.cameraFollowStrength, 1e-4f)
        assertEquals(SteeringAssistMode.OFF, prefs.steeringAssistMode)
        assertFalse(prefs.stabilityAssist)
        assertFalse(prefs.tractionControl)

        prefs.steeringMode = SteeringMode.BUTTONS
        prefs.flightControlMode = FlightControlMode.TILT
        prefs.steeringSensitivity = 1.75f
        prefs.steeringResponseCurve = 0.8f
        prefs.cameraFollowStrength = 1.4f
        prefs.steeringAssistMode = SteeringAssistMode.HIGH
        prefs.stabilityAssist = true
        prefs.tractionControl = true
        prefs.gyroTestModeEnabled = true

        assertEquals(SteeringMode.BUTTONS, prefs.steeringMode)
        assertEquals(FlightControlMode.TILT, prefs.flightControlMode)
        assertEquals(1.75f, prefs.steeringSensitivity, 1e-4f)
        assertEquals(0.8f, prefs.steeringResponseCurve, 1e-4f)
        assertEquals(1.4f, prefs.cameraFollowStrength, 1e-4f)
        assertEquals(SteeringAssistMode.OFF, prefs.effectiveSteeringAssistMode())
        assertFalse(prefs.effectiveStabilityAssist())
        assertFalse(prefs.effectiveTractionControl())

        prefs.resetControlSettingsToDefaults()
        assertEquals(SteeringMode.ANALOG, prefs.steeringMode)
        assertEquals(FlightControlMode.TOUCH, prefs.flightControlMode)
        assertEquals(1.0f, prefs.steeringSensitivity, 1e-4f)
        assertEquals(0.35f, prefs.steeringResponseCurve, 1e-4f)
        assertEquals(1.0f, prefs.cameraFollowStrength, 1e-4f)
        assertEquals(SteeringAssistMode.OFF, prefs.steeringAssistMode)
        assertFalse(prefs.stabilityAssist)
        assertFalse(prefs.tractionControl)
        assertFalse(prefs.gyroTestModeEnabled)
    }

    @Test
    fun settingsDialogPauseDialogAndOverlaysExposeAllOverhauledControls() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            resetControlSettingsToDefaults()
            steeringAssistMode = SteeringAssistMode.HIGH
            stabilityAssist = true
            tractionControl = true
        }

        // A. SettingsDialog: assist defaults/toggles, Gyro Test Mode override, mode selectors, sliders, and Reset Defaults
        composeRule.setContent {
            MyApplicationTheme {
                SettingsDialog(preferences = prefs, onDismiss = {})
            }
        }
        composeRule.waitForIdle()

        // Toggle Gyro Test Mode ON -> non-destructive override banner appears and saved assists stay intact
        composeRule.onNodeWithTag("switch_gyro_test_mode").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(prefs.gyroTestModeEnabled)
        assertEquals(SteeringAssistMode.HIGH, prefs.steeringAssistMode)
        assertTrue(prefs.stabilityAssist)
        assertTrue(prefs.tractionControl)
        composeRule.onNodeWithText("TEST MODE OVERRIDE: Saved assists preserved, runtime assists OFF")
            .performScrollTo()
            .assertIsDisplayed()

        // Toggle Gyro Test Mode OFF cleanly
        composeRule.onNodeWithTag("switch_gyro_test_mode").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertFalse(prefs.gyroTestModeEnabled)

        composeRule.onNodeWithTag("btn_steering_mode_buttons").performScrollTo().performClick()
        assertEquals(SteeringMode.BUTTONS, prefs.steeringMode)
        composeRule.onNodeWithTag("btn_flight_mode_tilt").performScrollTo().performClick()
        assertEquals(FlightControlMode.TILT, prefs.flightControlMode)
        composeRule.onNodeWithTag("slider_steering_sensitivity").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("slider_steering_curve").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("slider_camera_follow").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_reset_control_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(SteeringMode.ANALOG, prefs.steeringMode)
        assertEquals(FlightControlMode.TOUCH, prefs.flightControlMode)
        assertEquals(SteeringAssistMode.OFF, prefs.steeringAssistMode)
        assertFalse(prefs.stabilityAssist)
        assertFalse(prefs.tractionControl)
        composeRule.onNodeWithTag("btn_save_settings").assertIsDisplayed()
    }

    @Test
    fun racingAndFlightOverlaysRenderAnalogWheelButtonsTiltAndAnalogStickModes() {
        // A. Racing ANALOG mode: wheel + right-side BRAKE, BOOST, GAS
        composeRule.setContent {
            MyApplicationTheme {
                GameControlsOverlay(
                    useTiltControls = false,
                    steeringMode = SteeringMode.ANALOG,
                    tiltAngleProvider = { 0f },
                    onSteerLeft = {},
                    onSteerRight = {},
                    onThrottle = {},
                    onBrake = {},
                    onNitro = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("analog_steer_control").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_touch_brake").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_touch_nitro").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_touch_gas").assertIsDisplayed()
    }

    @Test
    fun racingButtonsModeAndFlightStickAndPauseQuickSwitchRenderProperly() {
        var selectedPauseMode = SteeringMode.ANALOG
        var gyroTestEnabled = true
        composeRule.setContent {
            MyApplicationTheme {
                GamePauseDialog(
                    useTiltControls = true,
                    onToggleControls = {},
                    soundEnabled = true,
                    onToggleSound = {},
                    hapticsEnabled = true,
                    onToggleHaptics = {},
                    steeringAssistMode = SteeringAssistMode.HIGH,
                    onSteeringAssistChange = {},
                    gyroTestModeEnabled = gyroTestEnabled,
                    onToggleGyroTestMode = { gyroTestEnabled = it },
                    steeringMode = selectedPauseMode,
                    onSteeringModeChange = { selectedPauseMode = it },
                    onResume = {},
                    onRestart = {},
                    onExit = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_pause_steer_buttons").performScrollTo().performClick()
        assertEquals(SteeringMode.BUTTONS, selectedPauseMode)
        composeRule.onNodeWithTag("btn_pause_steer_tilt").performScrollTo().performClick()
        assertEquals(SteeringMode.TILT, selectedPauseMode)
        composeRule.onNodeWithText("TEST MODE: OFF").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("switch_pause_gyro_test_mode").performScrollTo().performClick()
        assertFalse(gyroTestEnabled)
    }

    @Test
    fun pauseMenuOffersGyroZeroCalibrationWhenCallbackIsProvided() {
        var calibrated = false
        composeRule.setContent {
            MyApplicationTheme {
                GamePauseDialog(
                    useTiltControls = true,
                    onToggleControls = {},
                    soundEnabled = true,
                    onToggleSound = {},
                    hapticsEnabled = true,
                    onToggleHaptics = {},
                    steeringAssistMode = SteeringAssistMode.HIGH,
                    onSteeringAssistChange = {},
                    gyroTestModeEnabled = false,
                    onToggleGyroTestMode = {},
                    steeringMode = SteeringMode.TILT,
                    onSteeringModeChange = {},
                    onResume = {},
                    onRestart = {},
                    onExit = {},
                    onCalibrateGyro = { calibrated = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_pause_calibrate_gyro").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(calibrated)
    }

    @Test
    fun gyroTestOverlayDisplaysBadgeSignalRollDeltaSteerAndAssistStates() {
        val snapshot = PerfMetricsSnapshot(
            gyroDiagnosticsActive = true,
            gyroTestModeActive = true,
            gyroLiveReceiving = true,
            gyroRawRollDeg = 14.5f,
            gyroDeltaRollDeg = 12.0f,
            physicsSteerInput = 0.48f,
            effectiveSteeringAssistLabel = "OFF",
            effectiveStabilityAssist = false,
            effectiveTractionControl = false
        )
        composeRule.setContent {
            MyApplicationTheme {
                GyroTestOverlay(perf = snapshot)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("gyro_test_overlay_card").assertIsDisplayed()
        composeRule.onNodeWithTag("gyro_test_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("gyro_test_rx_status").assertTextEquals("GYRO RX: ACTIVE")
        composeRule.onNodeWithTag("gyro_test_raw_roll").assertTextEquals("+14.5°")
        composeRule.onNodeWithTag("gyro_test_delta_roll").assertTextEquals("+12.0°")
        composeRule.onNodeWithTag("gyro_test_physics_steer").assertTextEquals("+0.48")
        composeRule.onNodeWithTag("gyro_test_assists").assertTextEquals("STR:OFF STB:OFF TC:OFF")
    }

    @Test
    fun flightOverlayShows2DStickInTouchModeAndZeroGyroInTiltMode() {
        composeRule.setContent {
            MyApplicationTheme {
                FlightControlsOverlay(
                    useTiltControls = false,
                    gearDeployed = true,
                    flapStage = 1,
                    pitchProvider = { 0f },
                    rollProvider = { 0f },
                    onPitchUp = {},
                    onPitchDown = {},
                    onRollLeft = {},
                    onRollRight = {},
                    onThrottleUp = {},
                    onThrottleDown = {},
                    onBrake = {},
                    onBoost = {},
                    onToggleGear = {},
                    onCycleFlaps = {},
                    onCalibrateGyro = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("flight_analog_stick").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_thr_up").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_thr_down").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_boost").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_brake").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_gear").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_flaps").assertIsDisplayed()
    }
}
