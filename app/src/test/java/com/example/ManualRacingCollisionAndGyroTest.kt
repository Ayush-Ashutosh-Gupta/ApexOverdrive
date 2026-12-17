package com.example

import android.content.Context
import android.hardware.SensorManager
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import com.example.engine.CollisionSeverity
import com.example.engine.PhysicsEngine
import com.example.engine.RacingGameWorld
import com.example.engine.TiltSensorManager
import com.example.engine.flight.FlightGameWorld
import com.example.engine.gl.TrackSpline3D
import com.example.engine.stunt.StuntGameWorld
import com.example.model.AircraftCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.StuntCourseCatalog
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ManualRacingCollisionAndGyroTest {

    // =========================================================================
    // 1. GLOBAL STEERING DIRECTION & LEAN SIGN CONSISTENCY (RACING + STUNT)
    // =========================================================================

    @Test
    fun racingSplineSteeringMovesCarsAndBikesLeftAndRightCorrectly() {
        val track = TrackCatalog.tracks.first()
        val spline = TrackSpline3D(track, sampleCount = 300)
        val dt = 1f / 60f

        for (vehicle in listOf(VehicleCatalog.cars.first(), VehicleCatalog.bikes.first())) {
            val engineRight = PhysicsEngine(vehicle, 80000f, spline).apply {
                setTrackProgressAndSyncPose(0f, 0f)
                speedKmh = 140f
            }
            val startHeadingR = engineRight.headingRad
            val startWorldXR = engineRight.worldX
            repeat(24) {
                engineRight.updateVehiclePhysics(
                    dt = dt,
                    steerInput = 1f, // Steer RIGHT
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = false,
                    currentCurve = 0f
                )
            }
            // In OpenGL chase frame (+Z forward, +Y up -> screen RIGHT = -X, decreasing headingRad)
            assertTrue(
                "${vehicle.type} Steer RIGHT (+1f) must decrease headingRad (start=$startHeadingR, end=${engineRight.headingRad})",
                PhysicsEngine.wrapAngleRad(engineRight.headingRad - startHeadingR) < -0.15f
            )
            assertTrue(
                "${vehicle.type} Steer RIGHT (+1f) must move toward screen right (-X) (startX=$startWorldXR, endX=${engineRight.worldX})",
                engineRight.worldX < startWorldXR - 0.5f
            )

            val engineLeft = PhysicsEngine(vehicle, 80000f, spline).apply {
                setTrackProgressAndSyncPose(0f, 0f)
                speedKmh = 140f
            }
            val startHeadingL = engineLeft.headingRad
            val startWorldXL = engineLeft.worldX
            repeat(24) {
                engineLeft.updateVehiclePhysics(
                    dt = dt,
                    steerInput = -1f, // Steer LEFT
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = false,
                    currentCurve = 0f
                )
            }
            assertTrue(
                "${vehicle.type} Steer LEFT (-1f) must increase headingRad (start=$startHeadingL, end=${engineLeft.headingRad})",
                PhysicsEngine.wrapAngleRad(engineLeft.headingRad - startHeadingL) > 0.15f
            )
            assertTrue(
                "${vehicle.type} Steer LEFT (-1f) must move toward screen left (+X) (startX=$startWorldXL, endX=${engineLeft.worldX})",
                engineLeft.worldX > startWorldXL + 0.5f
            )

            // Bikes lean inward into the turn (+rollDeg on right turn); Cars roll gently outward (-rollDeg on right turn)
            if (vehicle.type == com.example.model.VehicleType.BIKE) {
                assertTrue("Bike right turn should produce positive lean (got ${engineRight.rollDeg})", engineRight.rollDeg > 8f)
                assertTrue("Bike left turn should produce negative lean (got ${engineLeft.rollDeg})", engineLeft.rollDeg < -8f)
            } else {
                assertTrue("Car right turn should roll outward negative (got ${engineRight.rollDeg})", engineRight.rollDeg < -0.5f)
                assertTrue("Car left turn should roll outward positive (got ${engineLeft.rollDeg})", engineLeft.rollDeg > 0.5f)
            }
        }
    }

    @Test
    fun stuntSteeringMovesCarsAndBikesLeftAndRightCorrectly() {
        val course = StuntCourseCatalog.getCourseById("stunt_01")
        val dt = 1f / 60f

        for (vehicle in listOf(VehicleCatalog.cars.first(), VehicleCatalog.bikes.first())) {
            val worldRight = StuntGameWorld(course, vehicle)
            repeat(180) { worldRight.update(dt, 0f, true, false, false) }
            worldRight.physics.speedKmh = 110f
            val startX = worldRight.physics.worldX
            repeat(35) { worldRight.update(dt, steerInput = 1f, throttleInput = true, brakeInput = false, nitroInput = false) }
            assertTrue(
                "Stunt ${vehicle.type} Steer RIGHT (+1f) must move toward screen right (-X) (startX=$startX, endX=${worldRight.physics.worldX})",
                worldRight.physics.worldX < startX - 0.5f
            )

            val worldLeft = StuntGameWorld(course, vehicle)
            repeat(180) { worldLeft.update(dt, 0f, true, false, false) }
            worldLeft.physics.speedKmh = 110f
            val startXL = worldLeft.physics.worldX
            repeat(35) { worldLeft.update(dt, steerInput = -1f, throttleInput = true, brakeInput = false, nitroInput = false) }
            assertTrue(
                "Stunt ${vehicle.type} Steer LEFT (-1f) must move toward screen left (+X) (startX=$startXL, endX=${worldLeft.physics.worldX})",
                worldLeft.physics.worldX > startXL + 0.5f
            )
        }
    }

    // =========================================================================
    // 2. BOOST / NITRO STANDALONE ACCELERATION & BRAKE OVERRIDE ACROSS ALL MODES
    // =========================================================================

    @Test
    fun boostWorksWithoutGasFromZeroAndBrakeOverridesAcrossAllModes() {
        val dt = 1f / 60f

        // A. Racing Mode
        val raceWorld = RacingGameWorld(TrackCatalog.tracks.first(), VehicleCatalog.cars.first())
        repeat(240) { raceWorld.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        assertFalse(raceWorld.isCountdown)
        assertEquals(0f, raceWorld.speedKmh, 0.1f)

        // Hold Boost WITHOUT Gas from 0 km/h
        repeat(60) { raceWorld.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = true) }
        assertTrue("Racing Boost without Gas must accelerate from 0 (got ${raceWorld.speedKmh})", raceWorld.speedKmh > 60f)
        assertTrue("Racing Boost must stay active and drain nitro (got ${raceWorld.nitroAmount})", raceWorld.nitroAmount < 95f)
        assertTrue(raceWorld.isNitroActive)

        // Release Boost -> nitro recharges cleanly
        val drainedRacing = raceWorld.nitroAmount
        repeat(60) { raceWorld.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        assertFalse(raceWorld.isNitroActive)
        assertTrue("Racing nitro must recharge after release", raceWorld.nitroAmount > drainedRacing)

        // Hold Brake + Boost -> Brake strictly overrides Boost
        val speedBeforeBrake = raceWorld.speedKmh
        val nitroBeforeBrake = raceWorld.nitroAmount
        repeat(20) { raceWorld.update(dt, 0f, throttleInput = false, brakeInput = true, nitroInput = true) }
        assertFalse("Brake must disable Racing nitro", raceWorld.isNitroActive)
        assertTrue("Brake+Boost must decelerate vehicle", raceWorld.speedKmh < speedBeforeBrake - 5f)
        assertTrue("Brake+Boost must not drain nitro", raceWorld.nitroAmount >= nitroBeforeBrake)

        // B. Solo Stunt Mode
        val stuntWorld = StuntGameWorld(StuntCourseCatalog.getCourseById("stunt_01"), VehicleCatalog.cars.first())
        repeat(180) { stuntWorld.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        assertEquals(0f, stuntWorld.physics.speedKmh, 0.1f)

        repeat(45) { stuntWorld.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = true) }
        assertTrue("Stunt Boost without Gas must accelerate from 0 (got ${stuntWorld.physics.speedKmh})", stuntWorld.physics.speedKmh > 50f)
        assertTrue(stuntWorld.isNitroActive)
        assertTrue(stuntWorld.nitroAmount < 95f)

        val stuntSpeedBeforeBrake = stuntWorld.physics.speedKmh
        repeat(20) { stuntWorld.update(dt, 0f, throttleInput = false, brakeInput = true, nitroInput = true) }
        assertFalse("Brake must disable Stunt nitro", stuntWorld.isNitroActive)
        assertTrue("Brake+Boost must slow Stunt vehicle", stuntWorld.physics.speedKmh < stuntSpeedBeforeBrake - 5f)

        // C. Solo Flight Mode
        val flightWorld = FlightGameWorld(FlightCourseCatalog.getCourseById("flight_01"), AircraftCatalog.allAircraft.first())
        // Hold throttleDown until 0% throttle on runway
        repeat(120) { flightWorld.update(dt, 0f, 0f, 0f, throttleUp = false, throttleDown = true, brakeHeld = false, boostHeld = false) }
        assertEquals(0f, flightWorld.physics.throttle, 0.01f)

        repeat(45) { flightWorld.update(dt, 0f, 0f, 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = true) }
        assertTrue("Flight Boost at 0% throttle must accelerate down runway (got ${flightWorld.physics.airspeedKmh})", flightWorld.physics.airspeedKmh > 15f)
        assertTrue(flightWorld.isBoostActive)
        assertTrue(flightWorld.boostReserve < 95f)

        val flightSpeedBeforeBrake = flightWorld.physics.airspeedKmh
        repeat(25) { flightWorld.update(dt, 0f, 0f, 0f, throttleUp = false, throttleDown = false, brakeHeld = true, boostHeld = true) }
        assertFalse("Brake must strictly override Flight Boost", flightWorld.isBoostActive)
        assertTrue("Flight Brake+Boost must decelerate aircraft", flightWorld.physics.airspeedKmh < flightSpeedBeforeBrake)
    }

    // =========================================================================
    // 3. HANDHELD LANDSCAPE GYRO ORIENTATION, ZERO CALIBRATION & NO CROSS-TALK
    // =========================================================================

    @Test
    fun handheldGyroSupportsAllRotationsZeroCalibrationAndNoCrossTalk() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = TiltSensorManager(context).apply {
            deadzoneDeg = 1.0f
            sensitivity = 1.0f
        }

        // Helper: computes display World-Up from handheld inclination (0=flat, 90=vertical facing player, >90=top pulled toward player)
        // and steering roll (+ = right edge lowered toward ground).
        fun feedHandheldPose(inclinationDeg: Float, rollDeg: Float, dtSec: Float = -1f) {
            val inc = (inclinationDeg * PI / 180.0).toFloat()
            val roll = (rollDeg * PI / 180.0).toFloat()
            val sinInc = sin(inc)
            val cosInc = cos(inc)
            val upX = -sin(roll) * sinInc
            val upY = cos(roll) * sinInc
            val upZ = cosInc
            manager.processDisplayUpForTesting(upX, upY, upZ, smoothingAlpha = 1.0f, dtSec = dtSec)
        }

        // 1. Flight default (~90 deg perpendicular screen facing user) works cleanly even BEFORE calling calibrateNeutral()
        manager.setCalibrationProfile(com.example.data.TiltCalibrationProfile.FLIGHT)
        feedHandheldPose(90f, 0f)
        assertEquals(0f, manager.steerInput.value, 0.001f)
        assertEquals(0f, manager.rollInput.value, 0.001f)
        assertEquals(0f, manager.pitchInput.value, 0.001f)

        // Pulling top edge toward player from 90 deg (inclination rises to 110 deg) -> NOSE UP (+pitchInput)
        feedHandheldPose(110f, 0f)
        assertTrue("Pulling top edge toward player must pitch Nose Up (> 0.5), got ${manager.pitchInput.value}", manager.pitchInput.value > 0.5f)
        assertEquals(0f, manager.rollInput.value, 0.01f)

        // Pushing top edge away from player from 90 deg (inclination drops to 70 deg) -> NOSE DOWN (-pitchInput)
        feedHandheldPose(70f, 0f)
        assertTrue("Pushing top edge away must pitch Nose Down (< -0.5), got ${manager.pitchInput.value}", manager.pitchInput.value < -0.5f)
        assertEquals(0f, manager.rollInput.value, 0.01f)

        // Pure steering-wheel roll RIGHT (+20 deg) while tilted at 90 deg -> steer/roll > 0 with ZERO pitch cross-talk!
        feedHandheldPose(90f, 20f)
        assertTrue("Lowering right edge must bank/steer Right (> 0.5), got ${manager.steerInput.value}", manager.steerInput.value > 0.5f)
        assertTrue("Lowering right edge must set rollInput > 0.5, got ${manager.rollInput.value}", manager.rollInput.value > 0.5f)
        assertTrue("Pure roll must have near-zero pitch cross-talk (got ${manager.pitchInput.value})", abs(manager.pitchInput.value) < 0.02f)

        // Pure steering-wheel roll LEFT (-20 deg) at tilted 105 deg pitch -> uncompressed roll without cross-talk!
        feedHandheldPose(105f, -20f)
        assertTrue("Lowering left edge must bank/steer Left (< -0.5), got ${manager.steerInput.value}", manager.steerInput.value < -0.5f)
        assertTrue("Pitch delta should match +15 deg without roll distortion (got ${manager.pitchInput.value})", manager.pitchInput.value > 0.4f)

        // Re-calibrate mid-flight at a custom ergonomic pose (82 deg, +10 deg tilt) -> immediately zeroes outputs
        feedHandheldPose(82f, 10f)
        manager.calibrateNeutral()
        assertEquals(0f, manager.steerInput.value, 0.001f)
        assertEquals(0f, manager.rollInput.value, 0.001f)
        assertEquals(0f, manager.pitchInput.value, 0.001f)

        // Verify remapMatrixForDisplayRotation works deterministically across all 4 Surface rotations
        val identity = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f
        )
        val rad60 = (60.0 * PI / 180.0).toFloat()
        val uprightNativeMatrix = floatArrayOf(
            1f, 0f, 0f,
            0f, cos(rad60), sin(rad60),
            0f, -sin(rad60), cos(rad60)
        )
        for (rot in intArrayOf(Surface.ROTATION_0, Surface.ROTATION_90, Surface.ROTATION_180, Surface.ROTATION_270)) {
            val outMat = FloatArray(9)
            TiltSensorManager.remapMatrixForDisplayRotation(rot, uprightNativeMatrix, outMat)
            val normSq = outMat[6] * outMat[6] + outMat[7] * outMat[7] + outMat[8] * outMat[8]
            assertEquals("Rotation $rot must preserve unit World-Up norm", 1f, normSq, 0.01f)
            manager.processRotationMatrixForDisplay(rot, identity, smoothingAlpha = 1.0f)
            assertFalse(manager.steerInput.value.isNaN())
            assertFalse(manager.pitchInput.value.isNaN())
            assertFalse(manager.rollInput.value.isNaN())
        }
        assertTrue(SensorManager.AXIS_X != SensorManager.AXIS_Y)
    }

    @Test
    fun gyroDeadzoneProgressiveCurveFrequencyIndependentSmoothingAndProfilesWork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = com.example.data.GamePreferences(context).apply {
            resetControlSettingsToDefaults()
        }
        assertEquals(1.0f, prefs.gyroDeadzoneDeg, 1e-4f)

        // A. Progressive curve & 1 deg deadzone with zero jump at boundary
        assertEquals(0f, TiltSensorManager.mapTiltAxis(0.95f, deadzoneDeg = 1.0f, sensitivity = 1.0f, invert = false), 1e-5f)
        val justOutside = TiltSensorManager.mapTiltAxis(1.15f, deadzoneDeg = 1.0f, sensitivity = 1.0f, invert = false)
        assertTrue("Just past 1 deg deadzone must start smoothly near zero without jumping (got $justOutside)", justOutside in 0.001f..0.05f)
        val midAngle = TiltSensorManager.mapTiltAxis(13.0f, deadzoneDeg = 1.0f, sensitivity = 1.0f, invert = false)
        val fullRight = TiltSensorManager.mapTiltAxis(25.0f, deadzoneDeg = 1.0f, sensitivity = 1.0f, invert = false)
        val overTilt = TiltSensorManager.mapTiltAxis(45.0f, deadzoneDeg = 1.0f, sensitivity = 1.0f, invert = false)
        assertTrue("Mid angle must progress smoothly ($justOutside < $midAngle < $fullRight)", midAngle in 0.35f..0.55f)
        assertEquals(1.0f, fullRight, 1e-4f)
        assertEquals(1.0f, overTilt, 1e-4f)

        // B. Frequency-independent time-based exponential smoothing (50 Hz vs 200 Hz over 100 ms)
        fun simulateStepAtRate(steps: Int, dtSec: Float): Float {
            val m = TiltSensorManager(context).apply {
                deadzoneDeg = 1.0f
                sensitivity = 1.0f
            }
            m.processDisplayUpForTesting(0f, sin((90.0 * PI / 180.0).toFloat()), 0f, dtSec = dtSec)
            m.calibrateNeutral()
            val rollRad = (20.0 * PI / 180.0).toFloat()
            val ux = -sin(rollRad)
            val uy = cos(rollRad)
            repeat(steps) {
                m.processDisplayUpForTesting(ux, uy, 0f, dtSec = dtSec)
            }
            return m.steerInput.value
        }

        val out50Hz = simulateStepAtRate(steps = 5, dtSec = 0.02f)   // 5 * 20 ms = 100 ms
        val out200Hz = simulateStepAtRate(steps = 20, dtSec = 0.005f) // 20 * 5 ms = 100 ms
        assertTrue("Both 50Hz ($out50Hz) and 200Hz ($out200Hz) must respond strongly in 100ms", out50Hz > 0.55f && out200Hz > 0.55f)
        assertEquals("Time-based smoothing must match across 50Hz and 200Hz", out50Hz, out200Hz, 0.015f)

        // C. Separate persisted Racing vs Flight calibration profiles + Diagnostics telemetry
        val manager = TiltSensorManager(context).apply {
            deadzoneDeg = 1.0f
            bindPreferences(prefs, com.example.data.TiltCalibrationProfile.RACING)
        }
        val rad52 = (52.0 * PI / 180.0).toFloat()
        val roll5 = (5.0 * PI / 180.0).toFloat()
        manager.processDisplayUpForTesting(-sin(roll5) * sin(rad52), cos(roll5) * sin(rad52), cos(rad52))
        manager.calibrateNeutral()

        manager.setCalibrationProfile(com.example.data.TiltCalibrationProfile.FLIGHT)
        val rad95 = (95.0 * PI / 180.0).toFloat()
        manager.processDisplayUpForTesting(0f, sin(rad95), cos(rad95))
        manager.calibrateNeutral()

        // Reload in a fresh manager: Racing should recall +5 deg roll baseline, Flight should recall 95 deg pitch baseline
        val reloaded = TiltSensorManager(context).apply {
            deadzoneDeg = 1.0f
            bindPreferences(prefs, com.example.data.TiltCalibrationProfile.RACING)
        }
        reloaded.processDisplayUpForTesting(-sin(roll5) * sin(rad52), cos(roll5) * sin(rad52), cos(rad52))
        assertEquals("Racing saved neutral should zero at 5 deg roll", 0f, reloaded.steerInput.value, 0.01f)

        reloaded.setCalibrationProfile(com.example.data.TiltCalibrationProfile.FLIGHT)
        reloaded.processDisplayUpForTesting(0f, sin(rad95), cos(rad95))
        assertEquals("Flight saved neutral should zero at 95 deg pitch", 0f, reloaded.pitchInput.value, 0.01f)

        // Diagnostics exposes live telemetry only when enabled
        val diagnostics = com.example.engine.gl.PerformanceDiagnostics().apply {
            gyroSensor = reloaded
            showGyroDiagnostics = true
        }
        reloaded.processDisplayUpForTesting(-sin((15.0 * PI / 180.0).toFloat()), cos((15.0 * PI / 180.0).toFloat()), 0f)
        val snap = diagnostics.buildUiSnapshot()
        assertTrue(snap.gyroDiagnosticsActive)
        assertTrue("Diagnostics should report non-zero steer when tilted 15 deg", snap.gyroOutSteer > 0.35f)
        assertTrue("Diagnostics should report filtered roll near 15 deg", snap.gyroFilteredRollDeg in 13f..17f)

        // Stopping & calibrating (pause-menu calibration) arms capture cleanly and clears outputs
        reloaded.stop()
        reloaded.calibrateNeutral()
        assertEquals("ARMED", reloaded.calStatusLabel)
        assertEquals(0f, reloaded.steerInput.value, 1e-5f)
    }

    // =========================================================================
    // 4. COLLISION DAMAGE & WRECK RECOVERY
    // =========================================================================

    @Test
    fun severeImpactWrecksAndRespawnsVehicleCleanly() {
        val spline = TrackSpline3D(TrackCatalog.tracks.first(), sampleCount = 300)
        val engine = PhysicsEngine(VehicleCatalog.cars.first(), spline.totalLengthMeters, spline)
        engine.speedKmh = 210f

        val sev = engine.applyImpactDamage(impactSpeedKmh = 165f, isWallImpact = true)
        assertEquals(CollisionSeverity.SEVERE, sev)
        assertTrue("High-speed severe impact must trigger isWrecked", engine.isWrecked)
        assertEquals(1, engine.wreckCount)

        // Advance simulation past wreckRespawnTimerSec (1.65s)
        var respawned = false
        repeat(130) {
            engine.updateVehiclePhysics(1f / 60f, 0f, throttleInput = false, brakeInput = false, isNitroActive = false, currentCurve = 0f)
            if (engine.justRespawnedFromWreck) {
                respawned = true
            }
        }
        assertTrue("Vehicle must respawn cleanly after wreck timer", respawned)
        assertFalse(engine.isWrecked)
        assertTrue("Respawn must restore partial integrity", engine.integrityPercent >= 50f)
    }

    // =========================================================================
    // 5. STEERING ASSIST OVERHAUL & GYRO TEST MODE VERIFICATION
    // =========================================================================

    @Test
    fun assistsOffTrulyDisablesAllHiddenInterventionsAndPreservesRawPhysics() {
        val dt = 1f / 60f
        val track = TrackCatalog.tracks.first()
        val spline = TrackSpline3D(track, sampleCount = 300)
        val car = VehicleCatalog.cars.first()

        // Find a curved segment on the track
        var curveProgress = 0f
        val sample = com.example.engine.gl.SplineSample()
        for (i in 0 until 200) {
            val u = i / 200f
            spline.sampleAtNormalized(u, sample)
            if (abs(sample.curvature) > 0.25f) {
                curveProgress = u * spline.totalLengthMeters
                break
            }
        }
        assertTrue("Track should contain a curved segment", curveProgress > 0f)

        // 1. SteeringAssistMode.OFF removes centrifugal scaling (1.0f) and causes greater outward drift than LOW/HIGH
        val offEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            steeringAssistMode = com.example.data.SteeringAssistMode.OFF
            stabilityAssistEnabled = false
            tractionControlEnabled = false
            setTrackProgressAndSyncPose(curveProgress, 0f)
            speedKmh = 210f
        }
        val highEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            steeringAssistMode = com.example.data.SteeringAssistMode.HIGH
            stabilityAssistEnabled = false
            tractionControlEnabled = false
            setTrackProgressAndSyncPose(curveProgress, 0f)
            speedKmh = 210f
        }
        repeat(20) {
            offEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
            highEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        assertEquals(1.0f, offEngine.lastCentrifugalScale, 1e-4f)
        assertEquals(0.50f, highEngine.lastCentrifugalScale, 1e-4f)
        assertTrue(
            "OFF must allow stronger natural outward centrifugal drift (${abs(offEngine.lateralMeters)} > ${abs(highEngine.lateralMeters)})",
            abs(offEngine.lateralMeters) > abs(highEngine.lateralMeters)
        )

        // 2. SteeringAssistMode.OFF removes automatic off-track correction nudge (assistNudgeMs == 0f)
        val offEdgeEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            steeringAssistMode = com.example.data.SteeringAssistMode.OFF
            setTrackProgressAndSyncPose(0f, 1.05f)
            speedKmh = 140f
        }
        val lowEdgeEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            steeringAssistMode = com.example.data.SteeringAssistMode.LOW
            setTrackProgressAndSyncPose(0f, 1.05f)
            speedKmh = 140f
        }
        offEdgeEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        lowEdgeEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        assertEquals(0f, offEdgeEngine.lastAssistNudgeMs, 1e-5f)
        assertTrue("LOW assist produces non-zero off-track nudge", abs(lowEdgeEngine.lastAssistNudgeMs) > 0.5f)

        // 3. stabilityAssistEnabled = false removes stability bonus (1.0f vs 1.12f)
        val unstableEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            stabilityAssistEnabled = false
            setTrackProgressAndSyncPose(0f, 0f)
            speedKmh = 160f
        }
        val stableEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            stabilityAssistEnabled = true
            setTrackProgressAndSyncPose(0f, 0f)
            speedKmh = 160f
        }
        unstableEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        stableEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        assertEquals(1.0f, unstableEngine.lastStabilityBonus, 1e-4f)
        assertEquals(1.12f, stableEngine.lastStabilityBonus, 1e-4f)

        // 4. tractionControlEnabled = false disables off-track wheelspin cap (1.0f vs 0.82f)
        val noTcEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            tractionControlEnabled = false
            setTrackProgressAndSyncPose(0f, 1.15f)
            speedKmh = 120f
        }
        val tcEngine = PhysicsEngine(car, spline.totalLengthMeters, spline).apply {
            tractionControlEnabled = true
            setTrackProgressAndSyncPose(0f, 1.15f)
            speedKmh = 120f
        }
        noTcEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        noTcEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        tcEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        tcEngine.updateVehiclePhysics(dt, steerInput = 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        assertTrue(noTcEngine.isOffTrack)
        assertEquals(1.0f, noTcEngine.lastTractionCap, 1e-4f)
        assertEquals(0.82f, tcEngine.lastTractionCap, 1e-4f)
    }

    @Test
    fun zeroSteeringCannotCleanlyNavigateCurvedCircuitAndScrubsSpeedOnWall() {
        val dt = 1f / 60f
        val world = RacingGameWorld(TrackCatalog.tracks.first(), VehicleCatalog.cars.first())
        world.physicsEngine.steeringAssistMode = com.example.data.SteeringAssistMode.OFF
        world.physicsEngine.stabilityAssistEnabled = false
        world.physicsEngine.tractionControlEnabled = false

        // Skip countdown
        repeat(240) { world.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        assertFalse(world.isCountdown)

        var maxAbsPlayerX = 0f
        var hitOffTrackOrBarrier = false
        var peakSpeed = 0f
        var wallScrubObserved = false

        // Drive full throttle with zero steering from race start past the pit straight through Turn 1 & Bridge
        repeat(900) {
            world.update(dt, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = false)
            assertEquals(0f, world.physicsEngine.lastCommandedSteerInput, 1e-5f)
            assertEquals(0f, world.physicsEngine.filteredSteerInput, 1e-5f)
            assertEquals(0f, world.physicsEngine.lastAssistNudgeMs, 1e-5f)

            maxAbsPlayerX = maxOf(maxAbsPlayerX, abs(world.playerX))
            if (world.physicsEngine.isOffTrack || world.physicsEngine.lastBarrierImpact > 0f) {
                hitOffTrackOrBarrier = true
            }
            if (world.speedKmh > peakSpeed) {
                peakSpeed = world.speedKmh
            } else if (hitOffTrackOrBarrier && world.speedKmh < peakSpeed - 12f) {
                wallScrubObserved = true
            }
        }

        assertTrue("Zero steering around curved track must go off-track/hit barrier (maxAbsPlayerX=$maxAbsPlayerX)", hitOffTrackOrBarrier && maxAbsPlayerX > 1.0f)
        assertTrue("Off-track drag & barrier scraping must scrub speed when driving unsteered (peak=$peakSpeed, final=${world.speedKmh})", wallScrubObserved || world.speedKmh < peakSpeed - 10f)
    }

    @Test
    fun liveGyroOutputReachesPhysicsEngineAndTestModePreservesSavedPreferencesAcrossLifecycle() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = com.example.data.GamePreferences(context).apply {
            resetControlSettingsToDefaults()
            steeringMode = com.example.data.SteeringMode.ANALOG
            steeringAssistMode = com.example.data.SteeringAssistMode.HIGH
            stabilityAssist = true
            tractionControl = true
        }

        // Enable Gyro Test Mode: forces all effective assists OFF without mutating saved prefs
        prefs.gyroTestModeEnabled = true
        assertEquals(com.example.data.SteeringAssistMode.OFF, prefs.effectiveSteeringAssistMode())
        assertFalse(prefs.effectiveStabilityAssist())
        assertFalse(prefs.effectiveTractionControl())
        // Saved values remain intact
        assertEquals(com.example.data.SteeringAssistMode.HIGH, prefs.steeringAssistMode)
        assertTrue(prefs.stabilityAssist)
        assertTrue(prefs.tractionControl)

        val world = RacingGameWorld(TrackCatalog.tracks.first(), VehicleCatalog.cars.first()).apply {
            physicsEngine.steeringAssistMode = prefs.steeringAssistMode
            physicsEngine.stabilityAssistEnabled = prefs.stabilityAssist
            physicsEngine.tractionControlEnabled = prefs.tractionControl
            gyroTestModeEnabled = prefs.gyroTestModeEnabled
        }
        assertEquals(com.example.data.SteeringAssistMode.OFF, world.physicsEngine.effectiveSteeringAssistMode)
        assertFalse(world.physicsEngine.effectiveStabilityAssistEnabled)
        assertFalse(world.physicsEngine.effectiveTractionControlEnabled)

        // Feed real TiltSensorManager gyro sample -> ThreadSafeRaceInput -> RacingGameWorld -> PhysicsEngine
        val gyro = TiltSensorManager(context).apply {
            deadzoneDeg = 1.0f
            sensitivity = 1.0f
            setCalibrationProfile(com.example.data.TiltCalibrationProfile.RACING)
        }
        val input = com.example.engine.gl.ThreadSafeRaceInput()
        val diagnostics = com.example.engine.gl.PerformanceDiagnostics().apply {
            gyroSensor = gyro
            gyroTestModeActive = true
        }

        // Skip countdown
        val dt = 1f / 60f
        repeat(240) { world.update(dt, 0f, throttleInput = false, brakeInput = false, nitroInput = false) }
        world.speedKmh = 150f

        // Simulate neutral calibration then +18 deg right tilt
        val incRad = (60.0 * PI / 180.0).toFloat()
        gyro.processDisplayUpForTesting(0f, sin(incRad), cos(incRad), smoothingAlpha = 1.0f)
        gyro.calibrateNeutral()
        val rollRad = (18.0 * PI / 180.0).toFloat()
        repeat(12) {
            gyro.processDisplayUpForTesting(-sin(rollRad) * sin(incRad), cos(rollRad) * sin(incRad), cos(incRad), dtSec = dt)
            val steerToPhysics = input.currentSteer(com.example.data.SteeringMode.TILT, gyro.steerInput.value)
            world.physicsEngine.isTiltSteerSource = true
            world.physicsEngine.isAnalogSteerSource = true
            world.update(dt, steerInput = steerToPhysics, throttleInput = true, brakeInput = false, nitroInput = false)
            diagnostics.physicsSteerInput = world.physicsEngine.filteredSteerInput
            diagnostics.effectiveSteeringAssist = world.physicsEngine.effectiveSteeringAssistMode
            diagnostics.effectiveStabilityAssist = world.physicsEngine.effectiveStabilityAssistEnabled
            diagnostics.effectiveTractionControl = world.physicsEngine.effectiveTractionControlEnabled
        }

        assertTrue("PhysicsEngine must receive positive gyro steering input", world.physicsEngine.lastCommandedSteerInput > 0.4f)
        assertTrue("Vehicle must steer right (-lateralMeters) from gyro input", world.physicsEngine.lateralMeters < -0.3f)
        assertEquals(1.0f, world.physicsEngine.lastCentrifugalScale, 1e-4f)
        assertEquals(0f, world.physicsEngine.lastAssistNudgeMs, 1e-5f)
        assertEquals(1.0f, world.physicsEngine.lastStabilityBonus, 1e-4f)
        assertEquals(1.0f, world.physicsEngine.lastTractionCap, 1e-4f)

        val snapshot = diagnostics.buildUiSnapshot()
        assertTrue(snapshot.gyroTestModeActive)
        assertTrue(snapshot.physicsSteerInput > 0.4f)
        assertEquals("OFF", snapshot.effectiveSteeringAssistLabel)
        assertFalse(snapshot.effectiveStabilityAssist)
        assertFalse(snapshot.effectiveTractionControl)

        // Simulate restart & disable Gyro Test Mode -> saved assists restore cleanly
        val restartedWorld = RacingGameWorld(TrackCatalog.tracks.first(), VehicleCatalog.cars.first()).apply {
            configureAssists(
                steeringAssist = prefs.steeringAssistMode,
                stabilityAssist = prefs.stabilityAssist,
                tractionControl = prefs.tractionControl
            )
            gyroTestModeEnabled = prefs.gyroTestModeEnabled
        }
        assertTrue("Restart preserves gyroTestModeEnabled until turned off", restartedWorld.gyroTestModeEnabled)
        assertEquals(com.example.data.SteeringAssistMode.OFF, restartedWorld.physicsEngine.effectiveSteeringAssistMode)
        prefs.gyroTestModeEnabled = false
        restartedWorld.gyroTestModeEnabled = prefs.gyroTestModeEnabled
        assertEquals(com.example.data.SteeringAssistMode.HIGH, restartedWorld.physicsEngine.effectiveSteeringAssistMode)
        assertTrue(restartedWorld.physicsEngine.effectiveStabilityAssistEnabled)
        assertTrue(restartedWorld.physicsEngine.effectiveTractionControlEnabled)
    }
}
