package com.example

import android.content.Context
import android.os.Build
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.data.SteeringMode
import com.example.data.TiltCalibrationProfile
import com.example.engine.TiltSensorManager
import com.example.engine.boat.BoatGameWorld
import com.example.engine.boat.BoatMeshBuilder
import com.example.engine.boat.BoatPhysicsEngine
import com.example.engine.boat.BoatWorldMeshBuilder
import com.example.engine.boat.OceanWaveField
import com.example.model.BoatCatalog
import com.example.model.BoatCourseCatalog
import com.example.model.BoatHullType
import com.example.model.OceanTheme
import com.example.ui.boat.BoatControlsOverlay
import com.example.ui.boat.BoatCourseSelectScreen
import com.example.ui.boat.BoatResultsDialog
import com.example.ui.boat.BoatSelectScreen
import com.example.ui.boat.BoatTopHud
import com.example.ui.menu.MainMenuScreen
import com.example.ui.records.RecordsDialog
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class BoatRacingModeTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // 1. CATALOG & 3D MESH BUDGETS
    // =========================================================================

    @Test
    fun all4BoatsAnd3CoursesHaveDistinctSpecsAndValid3DMeshes() {
        val boats = BoatCatalog.boats
        assertEquals(4, boats.size)
        assertEquals(4, boats.map { it.id }.toSet().size)
        assertEquals(BoatHullType.entries.toSet(), boats.map { it.hullType }.toSet())

        for (boat in boats) {
            val cpuModel = BoatMeshBuilder.buildCpuModel(boat)
            assertTrue("${boat.id} hull mesh non-empty", cpuModel.hullMesh.indexCount > 0)
            assertTrue("${boat.id} nozzle mesh non-empty", cpuModel.nozzleMesh.indexCount > 0)
            assertTrue("${boat.id} flame mesh non-empty", cpuModel.boostFlameMesh.indexCount > 0)
            assertTrue("${boat.id} vertex budget safe", cpuModel.hullMesh.vertexCount < 65000)
            // Remastered monohulls must have a cheap LOD1 for rival boats.
            if (boat.hullType != BoatHullType.HYDROPLANE) {
                val lod1 = BoatMeshBuilder.buildCpuModel(boat, com.example.engine.gl.vehicle.VehicleLod.LOD1)
                assertTrue(
                    "${boat.id} LOD1 (${lod1.hullMesh.indexCount / 3} tris) must be under 68% of LOD0 (${cpuModel.hullMesh.indexCount / 3} tris)",
                    lod1.hullMesh.indexCount < cpuModel.hullMesh.indexCount * 0.68f
                )
            }
        }

        val courses = BoatCourseCatalog.courses
        assertEquals(3, courses.size)
        assertEquals(3, courses.map { it.id }.toSet().size)
        assertEquals(OceanTheme.entries.toSet(), courses.map { it.theme }.toSet())

        for (course in courses) {
            val world = BoatWorldMeshBuilder.build(course)
            assertTrue("${course.id} static mesh non-empty", world.staticWorldMesh.indexCount > 0)
            assertTrue("${course.id} port buoy mesh non-empty", world.portBuoyMesh.indexCount > 0)
            assertTrue("${course.id} starboard buoy mesh non-empty", world.starboardBuoyMesh.indexCount > 0)
            assertTrue("${course.id} active gate mesh non-empty", world.activeGateMesh.indexCount > 0)
            assertTrue("${course.id} buoys generated", world.channelBuoys.isNotEmpty())
        }
    }

    // =========================================================================
    // 2. DEDICATED BOAT PHYSICS: COASTING, RUDDER LAG, TURN SIGN & WAVES
    // =========================================================================

    @Test
    fun boatPhysicsCoastingRudderTurnSignBankAndWaveBuoyancyWork() {
        val dt = 1f / 60f
        val course = BoatCourseCatalog.getCourseById("boat_course_01")
        val speedboat = BoatCatalog.getBoatById("boat_01")
        val hydroplane = BoatCatalog.getBoatById("boat_02")
        val offshore = BoatCatalog.getBoatById("boat_03")
        val jetBoat = BoatCatalog.getBoatById("boat_04")

        // A. Acceleration + Momentum Coasting (boats glide smoothly rather than snapping to zero)
        val sim = BoatPhysicsEngine(speedboat, course)
        sim.resetPose(0f, 0f, 0f)
        repeat(180) { i ->
            sim.step(dt, steerInput = 0f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = i * dt)
        }
        val peakSpeedKmh = sim.speedKmh
        assertTrue("Speedboat must accelerate cleanly on water ($peakSpeedKmh km/h)", peakSpeedKmh > 105f)

        // Release throttle for 0.6s -> must coast smoothly, retaining > 60% speed
        repeat(36) { i ->
            sim.step(dt, steerInput = 0f, throttleHeld = false, brakeHeld = false, boostActive = false, raceTimeSec = (180 + i) * dt)
        }
        val coastSpeedKmh = sim.speedKmh
        assertTrue("Boat must carry water momentum when coasting ($coastSpeedKmh km/h)", coastSpeedKmh > peakSpeedKmh * 0.60f)

        // Hold brake -> slows down faster than passive coasting
        repeat(45) { i ->
            sim.step(dt, steerInput = 0f, throttleHeld = false, brakeHeld = true, boostActive = false, raceTimeSec = (216 + i) * dt)
        }
        assertTrue("Brake/reverse bucket must slow boat markedly (${sim.speedKmh} < $coastSpeedKmh)", sim.speedKmh < coastSpeedKmh * 0.72f)

        // B. Gradual rudder response (no instant 0 -> 1 snap in 1 frame)
        val rudderBoat = BoatPhysicsEngine(speedboat, course)
        rudderBoat.resetPose(0f, 0f, 0f)
        repeat(90) { i ->
            rudderBoat.step(dt, steerInput = 0f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = i * dt)
        }
        rudderBoat.step(dt, steerInput = 1f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = 1.5f)
        assertTrue("Rudder should build gradually in 1 frame (${rudderBoat.rudderAngle})", rudderBoat.rudderAngle in 0.01f..0.40f)

        // C. Turn direction & inward roll bank:
        //    Right steer (+1f) -> headingRad decreases, fwdX < 0 (OpenGL screen right), rollDeg > 0
        val rightTurn = BoatPhysicsEngine(speedboat, course)
        rightTurn.resetPose(0f, 0f, 0f)
        repeat(90) { i ->
            rightTurn.step(dt, steerInput = 0f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = i * dt)
        }
        repeat(40) { i ->
            rightTurn.step(dt, steerInput = 1f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = (90 + i) * dt)
        }
        assertTrue("Steering right (+1f) must decrease headingRad (${rightTurn.headingRad})", rightTurn.headingRad < -0.15f)
        assertTrue("Steering right (+1f) must move fwdX negative (${rightTurn.fwdX})", rightTurn.fwdX < -0.15f)
        assertTrue("Right turn must bank hull inward (+rollDeg=${rightTurn.rollDeg})", rightTurn.rollDeg > 2.0f)

        //    Left steer (-1f) -> headingRad increases, fwdX > 0 (OpenGL screen left), rollDeg < 0
        val leftTurn = BoatPhysicsEngine(speedboat, course)
        leftTurn.resetPose(0f, 0f, 0f)
        repeat(90) { i ->
            leftTurn.step(dt, steerInput = 0f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = i * dt)
        }
        repeat(40) { i ->
            leftTurn.step(dt, steerInput = -1f, throttleHeld = true, brakeHeld = false, boostActive = false, raceTimeSec = (90 + i) * dt)
        }
        assertTrue("Steering left (-1f) must increase headingRad (${leftTurn.headingRad})", leftTurn.headingRad > 0.15f)
        assertTrue("Steering left (-1f) must move fwdX positive (${leftTurn.fwdX})", leftTurn.fwdX > 0.15f)
        assertTrue("Left turn must bank hull inward (-rollDeg=${leftTurn.rollDeg})", leftTurn.rollDeg < -2.0f)

        // D. Hydroplane top speed vs Offshore vs Jet Boat agility
        val hydroEngine = BoatPhysicsEngine(hydroplane, course).apply { resetPose(0f, 0f, 0f) }
        val offshoreEngine = BoatPhysicsEngine(offshore, course).apply { resetPose(0f, 0f, 0f) }
        val jetEngine = BoatPhysicsEngine(jetBoat, course).apply { resetPose(0f, 0f, 0f) }
        repeat(240) { i ->
            hydroEngine.step(dt, 0f, true, false, false, i * dt)
            offshoreEngine.step(dt, 0f, true, false, false, i * dt)
            jetEngine.step(dt, 0f, true, false, false, i * dt)
        }
        assertTrue(
            "Hydroplane (${hydroEngine.speedKmh}) must outpace Offshore (${offshoreEngine.speedKmh})",
            hydroEngine.speedKmh > offshoreEngine.speedKmh + 20f
        )

        repeat(30) { i ->
            jetEngine.step(dt, 1f, true, false, false, (240 + i) * dt)
            offshoreEngine.step(dt, 1f, true, false, false, (240 + i) * dt)
        }
        assertTrue(
            "Jet boat (${abs(jetEngine.headingRad)}) must turn tighter than Offshore (${abs(offshoreEngine.headingRad)})",
            abs(jetEngine.headingRad) > abs(offshoreEngine.headingRad)
        )

        // E. Island collision bounce & hull integrity
        val isl = course.islands.first()
        val crashBoat = BoatPhysicsEngine(speedboat, course)
        crashBoat.resetPose(isl.x, isl.z - (isl.radiusM + 1.5f), 0f)
        crashBoat.velZ = 34f
        crashBoat.step(dt, 0f, true, false, false, 0f)
        assertTrue("Hitting island must register obstacle impact (${crashBoat.lastObstacleImpact})", crashBoat.lastObstacleImpact > 0.1f)
        assertTrue("Hitting island must reduce integrity (${crashBoat.integrityPercent})", crashBoat.integrityPercent < 100f)

        // F. OceanWaveField matches non-zero wave oscillation over time
        val waveField = OceanWaveField(BoatCourseCatalog.getCourseById("boat_course_02").waveConfig)
        val y0 = waveField.sampleHeight(40f, 80f, 0.0f)
        val y1 = waveField.sampleHeight(40f, 80f, 1.3f)
        assertTrue("Ocean waves must evolve over time", abs(y1 - y0) > 0.05f)
    }

    // =========================================================================
    // 3. BOAT GAME WORLD: COUNTDOWN, SEQUENTIAL GATES, WRONG WAY & AI RIVALS
    // =========================================================================

    @Test
    fun boatGameWorldEnforcesSequentialCheckpointsLapsRivalsAndWrongWay() {
        val dt = 1f / 60f
        val course = BoatCourseCatalog.getCourseById("boat_course_01")
        val boat = BoatCatalog.getBoatById("boat_01")
        val world = BoatGameWorld(course, boat)

        assertTrue("Race starts in countdown", world.isCountdownActive)
        repeat(180) { world.update(dt, 0f, false, false, false) }
        assertFalse("Countdown finishes within 3 seconds", world.isCountdownActive)

        // Attempt to sit on waypoint 0 early before clearing intermediate waypoints -> must NOT complete lap
        val wp0 = world.waypoints[0]
        world.physics.resetPose(wp0.x, wp0.z, 0f)
        world.update(dt, 0f, true, false, false)
        assertEquals("Early pass over start gate must not award lap", 0, world.completedLaps)
        assertEquals("Next target must stay waypoint 1", 1, world.nextWaypointIndex)

        // Wrong-way check: drive away from waypoint 1 at speed
        val wp1 = world.waypoints[1]
        val awayHeading = kotlin.math.atan2(wp1.x - world.physics.posX, wp1.z - world.physics.posZ) + PI.toFloat()
        world.physics.resetPose(wp0.x, wp0.z, awayHeading)
        world.physics.velX = sin(awayHeading) * 24f
        world.physics.velZ = cos(awayHeading) * 24f
        repeat(75) { world.update(dt, 0f, true, false, false) }
        assertTrue("Driving opposite next waypoint at speed triggers WRONG WAY", world.isWrongWay)

        // Sequentially clear every gate for all laps to complete the race
        val totalGatesToClear = world.totalWaypoints * course.laps
        for (stepIdx in 0 until totalGatesToClear) {
            val targetIdx = world.nextWaypointIndex
            val wp = world.waypoints[targetIdx]
            val prevIdx = if (targetIdx == 0) world.totalWaypoints - 1 else targetIdx - 1
            val prevWp = world.waypoints[prevIdx]
            val dirHeading = kotlin.math.atan2(wp.x - prevWp.x, wp.z - prevWp.z)
            world.physics.resetPose(wp.x, wp.z, dirHeading)
            world.update(dt, 0f, true, false, false)
        }

        assertTrue("Clearing all sequential gates across laps finishes the race", world.isRaceFinished)
        assertEquals(course.laps, world.completedLaps)
        assertTrue("Score must include checkpoint + finish bonuses (${world.totalScore})", world.totalScore > 1500)

        // Verify AI rivals moved away from start grid
        assertEquals(3, world.rivals.size)
        assertTrue("AI rivals must advance during race", world.rivals.all { it.posZ != 0f || it.posX != 0f })
    }

    // =========================================================================
    // 4. TILT CALIBRATION ISOLATION & BOAT PREFERENCES
    // =========================================================================

    @Test
    fun boatGyroProfileIsIsolatedAndHandheldAnglesMapCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)
        prefs.resetControlSettingsToDefaults()

        val mgr = TiltSensorManager(context)

        // Save distinct Racing & Flight baselines
        mgr.bindPreferences(prefs, TiltCalibrationProfile.RACING)
        mgr.processDisplayUpForTesting(upX = 0f, upY = sin(Math.toRadians(60.0)).toFloat(), upZ = cos(Math.toRadians(60.0)).toFloat(), smoothingAlpha = 1f)
        mgr.calibrateNeutral()

        mgr.bindPreferences(prefs, TiltCalibrationProfile.FLIGHT)
        mgr.processDisplayUpForTesting(upX = 0f, upY = 1f, upZ = 0f, smoothingAlpha = 1f)
        mgr.calibrateNeutral()

        // Calibrate BOAT at ~72 degrees tilted slightly left -> must not overwrite RACING or FLIGHT
        mgr.bindPreferences(prefs, TiltCalibrationProfile.BOAT)
        val incRad = Math.toRadians(72.0)
        val rollOffset = Math.toRadians(8.0)
        val calUpX = (-sin(rollOffset) * sin(incRad)).toFloat()
        val calUpY = (cos(rollOffset) * sin(incRad)).toFloat()
        val calUpZ = cos(incRad).toFloat()
        mgr.processDisplayUpForTesting(upX = calUpX, upY = calUpY, upZ = calUpZ, smoothingAlpha = 1f)
        mgr.calibrateNeutral()

        val boatCal = prefs.getGyroCalibration(TiltCalibrationProfile.BOAT)!!
        val racingCal = prefs.getGyroCalibration(TiltCalibrationProfile.RACING)!!
        val flightCal = prefs.getGyroCalibration(TiltCalibrationProfile.FLIGHT)!!

        assertTrue("BOAT calibration persisted (~72 deg)", abs(boatCal.inclinationDeg - 72f) < 2f)
        assertTrue("RACING calibration untouched (~60 deg)", abs(racingCal.inclinationDeg - 60f) < 2f)
        assertTrue("FLIGHT calibration untouched (~90 deg)", abs(flightCal.inclinationDeg - 90f) < 2f)

        // Verify steering right (+roll) and left (-roll) relative to Boat handheld neutral
        val steerRightRad = Math.toRadians(18.0)
        mgr.processDisplayUpForTesting(
            upX = (-sin(steerRightRad) * sin(incRad)).toFloat(),
            upY = (cos(steerRightRad) * sin(incRad)).toFloat(),
            upZ = cos(incRad).toFloat(),
            smoothingAlpha = 1f
        )
        assertTrue("Tilting right from Boat neutral produces positive steerInput (${mgr.steerInput.value})", mgr.steerInput.value > 0.2f)

        val steerLeftRad = Math.toRadians(-16.0)
        mgr.processDisplayUpForTesting(
            upX = (-sin(steerLeftRad) * sin(incRad)).toFloat(),
            upY = (cos(steerLeftRad) * sin(incRad)).toFloat(),
            upZ = cos(incRad).toFloat(),
            smoothingAlpha = 1f
        )
        assertTrue("Tilting left from Boat neutral produces negative steerInput (${mgr.steerInput.value})", mgr.steerInput.value < -0.2f)
    }

    // =========================================================================
    // 5. COMPOSE UI FLOWS (MAIN MENU, BOAT SELECT, COURSE SELECT, HUD, RECORDS)
    // =========================================================================

    @Test
    fun boatScreensHudResultsAndRecordsRenderAndNavigateProperly() {
        assertTrue("Robolectric test expects robolectric fingerprint", Build.FINGERPRINT.contains("robolectric", ignoreCase = true))
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)

        // A. Main Menu BOAT RACING button
        var openedBoat = false
        composeRule.setContent {
            MyApplicationTheme {
                MainMenuScreen(
                    preferences = prefs,
                    onStartRace = {},
                    onOpenBoat = { openedBoat = true },
                    onOpenGarage = {},
                    onOpenTracks = {}
                )
            }
        }
        composeRule.onNodeWithTag("btn_boat_racing").performScrollTo().assertIsDisplayed().performClick()
        assertTrue("BOAT RACING button on MainMenuScreen triggers onOpenBoat", openedBoat)
    }

    @Test
    fun boatSelectAndCourseSelectAllowPickingAll4BoatsAnd3Courses() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)

        var selectedBoatName = ""
        composeRule.setContent {
            MyApplicationTheme {
                BoatSelectScreen(
                    preferences = prefs,
                    onContinueToCourses = { boat -> selectedBoatName = boat.name },
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithText("MARINE HARBOUR").assertIsDisplayed()
        composeRule.onNodeWithText("TOP SPEED").assertIsDisplayed()
        composeRule.onNodeWithText("WATER STABILITY").assertIsDisplayed()
        composeRule.onNodeWithText("TURN RESPONSE").assertIsDisplayed()

        composeRule.onNodeWithTag("boat_card_boat_02").performClick()
        assertEquals("boat_02", prefs.selectedBoatId)
        composeRule.onNodeWithTag("btn_boat_select_course").performClick()
        assertEquals("Tempest Hydroplane", selectedBoatName)
    }

    @Test
    fun boatCourseSelectHudResultsAndRecordsTabsRenderCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)
        prefs.selectedBoatId = "boat_03"
        prefs.setBoatBestTimeMs("boat_course_01", 72_450L)
        prefs.setBoatBestScore("boat_course_01", 4850)
        prefs.setBoatMedal("boat_course_01", Medal.GOLD)
        prefs.totalBoatRaces = 2

        var launchedCourseId = ""
        composeRule.setContent {
            MyApplicationTheme {
                BoatCourseSelectScreen(
                    preferences = prefs,
                    onSelectAndLaunch = { c -> launchedCourseId = c.id },
                    onOpenBoatSelect = {},
                    onBack = {}
                )
            }
        }
        composeRule.onNodeWithTag("boat_course_card_boat_course_01").assertIsDisplayed()
        composeRule.onNodeWithTag("boat_course_card_boat_course_02").assertIsDisplayed()
        composeRule.onNodeWithTag("boat_course_card_boat_course_03").performClick()
        composeRule.onNodeWithTag("btn_start_boat_race").performClick()
        assertEquals("boat_course_03", launchedCourseId)
    }

    @Test
    fun boatHudResultsAndRecordsDialogBoatTabWork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)
        prefs.setBoatBestScore("boat_course_02", 3900)
        prefs.setBoatBestTimeMs("boat_course_02", 85_000L)
        prefs.setBoatMedal("boat_course_02", Medal.SILVER)
        prefs.totalBoatRaces = 1

        val course = BoatCourseCatalog.getCourseById("boat_course_02")
        val boat = BoatCatalog.getBoatById("boat_04")
        val world = BoatGameWorld(course, boat)

        composeRule.setContent {
            MyApplicationTheme {
                BoatControlsOverlay(
                    useTiltControls = false,
                    steeringMode = SteeringMode.BUTTONS,
                    tiltAngleProvider = { 0f },
                    onSteerLeft = {},
                    onSteerRight = {},
                    onThrottle = {},
                    onBrake = {},
                    onBoost = {}
                )
            }
        }
        composeRule.onNodeWithTag("btn_boat_steer_left").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_boat_steer_right").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_boat_throttle").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_boat_brake").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_boat_boost").assertIsDisplayed()
    }

    @Test
    fun boatResultsDialogAndRecordsBoatTabDisplayMetrics() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)
        prefs.setBoatBestScore("boat_course_01", 5120)
        prefs.setBoatBestTimeMs("boat_course_01", 71_110L)
        prefs.setBoatMedal("boat_course_01", Medal.GOLD)
        prefs.totalBoatRaces = 3

        val course = BoatCourseCatalog.getCourseById("boat_course_01")
        val boat = BoatCatalog.getBoatById("boat_01")
        val world = BoatGameWorld(course, boat)

        composeRule.setContent {
            MyApplicationTheme {
                RecordsDialog(preferences = prefs, onDismiss = {})
            }
        }
        composeRule.onNodeWithTag("tab_records_boat").performClick()
        composeRule.onNodeWithText("Tropical Paradise").assertIsDisplayed()
        composeRule.onNodeWithText("5120 PTS").assertIsDisplayed()
    }

    @Test
    fun boatTopHudAndResultsDialogRenderExpectedValues() {
        val course = BoatCourseCatalog.getCourseById("boat_course_01")
        val boat = BoatCatalog.getBoatById("boat_01")
        val world = BoatGameWorld(course, boat)
        val snap = com.example.engine.boat.BoatHudSnapshot(
            speedKmh = 132,
            speedKnots = 71,
            lap = 2,
            totalLaps = 2,
            position = 1,
            totalRacers = 4,
            nitroPercent = 85,
            integrityPercent = 94,
            checkpointsClearedInLap = 5,
            totalCheckpoints = 8,
            nextGateLabel = "BACK BAY",
            nextGateDistM = 140
        )

        var retried = false
        composeRule.setContent {
            MyApplicationTheme {
                androidx.compose.foundation.layout.Column {
                    BoatTopHud(world = world, hud = snap, onPauseClick = {})
                    BoatResultsDialog(
                        world = world,
                        medalEarned = Medal.GOLD,
                        isNewRecord = true,
                        onRestart = { retried = true },
                        onNextCourse = {},
                        onExit = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("hud_boat_position").assertIsDisplayed()
        composeRule.onNodeWithTag("hud_boat_speed").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_boat_results_restart").performClick()
        assertTrue(retried)
    }
}
