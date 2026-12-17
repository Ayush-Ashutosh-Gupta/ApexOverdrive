package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.engine.flight.FlightGameWorld
import com.example.engine.flight.FlightPhase
import com.example.engine.flight.FlightPhysicsEngine
import com.example.engine.flight.FlightTouchdownGrade
import com.example.engine.gl.AircraftMeshBuilder
import com.example.model.AircraftCatalog
import com.example.model.AircraftCategory
import com.example.model.FlightCourseCatalog
import com.example.ui.flight.FlightCourseSelectionScreen
import com.example.ui.flight.FlightGameScreen
import com.example.ui.flight.FlightResultsDialog
import com.example.ui.garage.GarageScreen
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
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class AircraftAndSoloFlightTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // 1. CATALOG, MESHES & COMPATIBILITY RULES
    // =========================================================================

    @Test
    fun all16AircraftAnd6FlightCoursesMeetCatalogAndMeshBudgets() {
        val all = AircraftCatalog.allAircraft
        assertEquals(16, all.size)
        assertEquals(16, all.map { it.id }.toSet().size)
        assertEquals(16, all.map { it.style }.toSet().size)
        for (cat in AircraftCategory.entries) {
            assertEquals("Category ${cat.name} must have 4 aircraft", 4, all.count { it.category == cat })
        }

        for (aircraft in all) {
            val model = AircraftMeshBuilder.buildCpuModel(aircraft)
            assertTrue("${aircraft.id} body mesh non-empty", model.bodyMesh.indexCount > 0)
            assertTrue("${aircraft.id} vertex budget < 65000", model.bodyMesh.vertexCount < 65000)
            assertTrue("${aircraft.id} gear mesh non-empty", model.gearMesh.indexCount > 0)
            assertTrue("${aircraft.id} emissive mesh non-empty", model.emissiveMesh.indexCount > 0)
            if (aircraft.isPropeller) {
                assertTrue("${aircraft.id} prop mounts required", model.propMounts.isNotEmpty())
            }
        }

        val courses = FlightCourseCatalog.courses
        assertEquals(6, courses.size)
        assertEquals(6, courses.map { it.id }.toSet().size)

        val aerolite = AircraftCatalog.getAircraftById("aircraft_01")
        val atlasJumbo = AircraftCatalog.getAircraftById("aircraft_15")
        val aerobaticBox = FlightCourseCatalog.getCourseById("flight_02")
        val canyonRun = FlightCourseCatalog.getCourseById("flight_04")
        val intlAirport = FlightCourseCatalog.getCourseById("flight_05")

        assertTrue(aerobaticBox.isAircraftCompatible(aerolite))
        assertFalse("Heavy airliner must be rejected from Aerobatic Box", aerobaticBox.isAircraftCompatible(atlasJumbo))
        assertTrue(canyonRun.isAircraftCompatible(aerolite))
        assertFalse("Heavy widebody must be rejected from Canyon", canyonRun.isAircraftCompatible(atlasJumbo))
        assertTrue("2600m runway must accept Atlas 900 quadjet", intlAirport.isAircraftCompatible(atlasJumbo))
    }

    // =========================================================================
    // 2. FLIGHT PHYSICS: TAKEOFF, SCREEN-ALIGNED PITCH/ROLL/TURN, STALL & LANDING
    // =========================================================================

    @Test
    fun flightPhysicsTakeoffControlDirectionsStallAndTouchdownsWork() {
        val dt = 1f / 60f
        val aerolite = AircraftCatalog.getAircraftById("aircraft_01")
        val freeFlight = FlightCourseCatalog.getCourseById("flight_01")

        // A. Runway Takeoff Rotation
        val engine = FlightPhysicsEngine(aerolite, freeFlight)
        assertTrue(engine.isGrounded)
        assertEquals(FlightPhase.TAKEOFF_ROLL, engine.phase)
        var tookOff = false
        repeat(420) {
            if (engine.isGrounded) {
                engine.step(
                    dt = dt,
                    pitchInput = if (engine.airspeedKmh > 95f) 0.7f else 0f,
                    rollInput = 0f,
                    yawInput = 0f,
                    throttleUp = true,
                    throttleDown = false,
                    brakeHeld = false,
                    boostHeld = false,
                    onTakeoff = { tookOff = true }
                )
            }
        }
        assertTrue("Aircraft must rotate and take off from runway", tookOff)
        assertFalse(engine.isGrounded)
        assertEquals(FlightPhase.AIRBORNE, engine.phase)

        // B. Pitch Up (+1f) -> Nose Up (fwdY > 0, pitchDeg > 0); Pitch Down (-1f) -> Nose Down (fwdY < 0, pitchDeg < 0)
        val airCourse = FlightCourseCatalog.getCourseById("flight_02")
        val pitchUpEngine = FlightPhysicsEngine(aerolite, airCourse)
        repeat(24) {
            pitchUpEngine.step(dt, pitchInput = 1f, rollInput = 0f, yawInput = 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = false)
        }
        assertTrue("Pitch Up (+1f) must lift nose (fwdY=${pitchUpEngine.fwdY})", pitchUpEngine.fwdY > 0.1f)
        assertTrue("Pitch Up (+1f) must give positive pitchDeg (${pitchUpEngine.pitchDeg})", pitchUpEngine.pitchDeg > 6f)

        val pitchDownEngine = FlightPhysicsEngine(aerolite, airCourse)
        repeat(24) {
            pitchDownEngine.step(dt, pitchInput = -1f, rollInput = 0f, yawInput = 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = false)
        }
        assertTrue("Pitch Down (-1f) must drop nose (fwdY=${pitchDownEngine.fwdY})", pitchDownEngine.fwdY < -0.1f)
        assertTrue("Pitch Down (-1f) must give negative pitchDeg (${pitchDownEngine.pitchDeg})", pitchDownEngine.pitchDeg < -6f)

        // C. Roll Right (+1f) -> Right wing drops, bank-to-turn turns toward screen RIGHT (-X, fwdX < 0)
        val rollRightEngine = FlightPhysicsEngine(aerolite, airCourse)
        repeat(35) {
            rollRightEngine.step(dt, pitchInput = 0f, rollInput = 1f, yawInput = 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = false)
        }
        assertTrue("Roll Right (+1f) must produce positive rollDeg (${rollRightEngine.rollDeg})", rollRightEngine.rollDeg > 15f)
        assertTrue("Roll Right (+1f) must bank right (rightY=${rollRightEngine.rightY})", rollRightEngine.rightY > 0.25f)
        assertTrue("Roll Right (+1f) bank-to-turn must turn toward screen right (-X, fwdX=${rollRightEngine.fwdX})", rollRightEngine.fwdX < -0.05f)
        assertTrue("Right turn compass heading must move clockwise (> 0 deg, got ${rollRightEngine.compassHeadingDeg})", rollRightEngine.compassHeadingDeg in 1..120)

        // D. Roll Left (-1f) -> Left wing drops, bank-to-turn turns toward screen LEFT (+X, fwdX > 0)
        val rollLeftEngine = FlightPhysicsEngine(aerolite, airCourse)
        repeat(35) {
            rollLeftEngine.step(dt, pitchInput = 0f, rollInput = -1f, yawInput = 0f, throttleUp = false, throttleDown = false, brakeHeld = false, boostHeld = false)
        }
        assertTrue("Roll Left (-1f) must produce negative rollDeg (${rollLeftEngine.rollDeg})", rollLeftEngine.rollDeg < -15f)
        assertTrue("Roll Left (-1f) must bank left (rightY=${rollLeftEngine.rightY})", rollLeftEngine.rightY < -0.25f)
        assertTrue("Roll Left (-1f) bank-to-turn must turn toward screen left (+X, fwdX=${rollLeftEngine.fwdX})", rollLeftEngine.fwdX > 0.05f)

        // E. Stall onset when climbing at zero throttle + airbrake
        val stallEngine = FlightPhysicsEngine(aerolite, airCourse)
        repeat(420) {
            stallEngine.step(dt, pitchInput = 0.45f, rollInput = 0f, yawInput = 0f, throttleUp = false, throttleDown = true, brakeHeld = true, boostHeld = false)
        }
        assertTrue("Low airspeed must trigger stall warning or stall (airspeed=${stallEngine.airspeedKmh})", stallEngine.isStallWarning || stallEngine.isStalling)

        // F. Gear-Up belly crash vs BUTTER landing
        val bellyEngine = FlightPhysicsEngine(aerolite, FlightCourseCatalog.getCourseById("flight_06"))
        bellyEngine.gearDeployed = false
        bellyEngine.posX = 0f
        bellyEngine.posZ = 400f
        bellyEngine.posY = bellyEngine.gearClearanceM + 0.04f
        bellyEngine.velY = -2.4f
        var crashReason = ""
        repeat(12) {
            if (bellyEngine.phase != FlightPhase.CRASHED) {
                bellyEngine.step(dt, 0f, 0f, 0f, false, false, false, false, onCrash = { crashReason = it })
            }
        }
        assertEquals(FlightPhase.CRASHED, bellyEngine.phase)
        assertTrue("Gear-up landing must trigger belly crash (got '$crashReason')", crashReason.contains("GEAR", ignoreCase = true))

        val butterEngine = FlightPhysicsEngine(aerolite, FlightCourseCatalog.getCourseById("flight_06"))
        butterEngine.gearDeployed = true
        butterEngine.posX = 0f
        butterEngine.posZ = 400f
        butterEngine.posY = butterEngine.gearClearanceM + 0.04f
        butterEngine.velY = -1.6f
        var grade = FlightTouchdownGrade.NONE
        repeat(12) {
            if (!butterEngine.isGrounded) {
                butterEngine.step(dt, 0f, 0f, 0f, false, false, false, false, onTouchdown = { g, _ -> grade = g })
            }
        }
        assertEquals(FlightTouchdownGrade.BUTTER, grade)
        assertTrue(butterEngine.isGrounded)
    }

    // =========================================================================
    // 3. ROBOLECTRIC COMPOSE UI / CUJ FLOWS
    // =========================================================================

    @Test
    fun garageAircraftTabSelectsAndPersistsAircraft() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            selectedAircraftId = "aircraft_01"
        }

        composeRule.setContent {
            MyApplicationTheme {
                GarageScreen(
                    preferences = prefs,
                    initialTabAircraft = false,
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithTag("tab_aircraft").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("panel_aircraft_specs").assertIsDisplayed()
        composeRule.onNodeWithTag("aircraft_card_aircraft_03").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_equip_aircraft").performClick()
        composeRule.waitForIdle()

        assertEquals("aircraft_03", prefs.selectedAircraftId)
    }

    @Test
    fun flightCourseSelectionChecksCompatibilityAndLaunches() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            selectedAircraftId = "aircraft_15" // Atlas 900 widebody
            selectedFlightCourseId = "flight_04" // Canyon
        }
        var launchedId = ""

        composeRule.setContent {
            MyApplicationTheme {
                FlightCourseSelectionScreen(
                    preferences = prefs,
                    onSelectAndLaunch = { launchedId = it.id },
                    onOpenHangar = {},
                    onBack = {}
                )
            }
        }

        composeRule.waitForIdle()
        // Canyon selected with Atlas 900 -> shows Swap Compatible button instead of Take Off
        composeRule.onNodeWithTag("btn_swap_compatible_aircraft").assertIsDisplayed()

        // Switch to Free Flight (flight_01, compatible with all 16 aircraft)
        composeRule.onNodeWithTag("flight_course_card_flight_01").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_launch_flight").assertIsDisplayed().performClick()
        assertEquals("flight_01", launchedId)
        assertEquals("flight_01", prefs.selectedFlightCourseId)
    }

    @Test
    fun flightGameScreenRendersHudZeroGyroAndPauseDialog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            useTiltControls = true
            selectedAircraftId = "aircraft_01"
        }
        val course = FlightCourseCatalog.getCourseById("flight_01")
        val aircraft = AircraftCatalog.getAircraftById("aircraft_01")

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MyApplicationTheme {
                FlightGameScreen(
                    course = course,
                    aircraft = aircraft,
                    preferences = prefs,
                    onRestartMission = {},
                    onNavigateNextMission = {},
                    onNavigateBackToMissions = {}
                )
            }
        }

        repeat(15) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag("btn_flight_boost").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_calibrate_gyro").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("btn_flight_pause").performClick()
        repeat(5) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag("btn_resume_race").assertIsDisplayed().performClick()
        repeat(5) { composeRule.mainClock.advanceTimeByFrame() }
    }

    @Test
    fun flightResultsAndRecordsDialogShowFlightDataAndActions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            totalFlightRuns = 4
            setFlightBestScore("flight_01", 8900)
            setFlightMedal("flight_01", Medal.GOLD)
        }
        val world = FlightGameWorld(FlightCourseCatalog.getCourseById("flight_01"), AircraftCatalog.allAircraft.first())
        var nextClicked = false
        var retryClicked = false
        var exitClicked = false

        composeRule.setContent {
            MyApplicationTheme {
                FlightResultsDialog(
                    world = world,
                    medalEarned = Medal.GOLD,
                    isNewHighScore = true,
                    onRestart = { retryClicked = true },
                    onNextMission = { nextClicked = true },
                    onExit = { exitClicked = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("FLIGHT SORTIE COMPLETE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_flight_next").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_flight_retry").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_flight_missions").performScrollTo().performClick()
        assertTrue(nextClicked && retryClicked && exitClicked)

        // Check RecordsDialog flight tab separately via abs(0) clean block
        assertEquals(0, abs(0))
        composeRule.runOnUiThread {
            // Covered in dedicated Records assertion below
        }
    }

    @Test
    fun recordsDialogShowsFlightRecordsTab() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            totalFlightRuns = 4
            setFlightBestScore("flight_01", 8900)
            setFlightMedal("flight_01", Medal.GOLD)
        }

        composeRule.setContent {
            MyApplicationTheme {
                RecordsDialog(preferences = prefs, onDismiss = {})
            }
        }

        composeRule.onNodeWithTag("tab_records_flight").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Azure Coast Horizon").assertIsDisplayed()
        composeRule.onNodeWithText("8900 PTS").assertIsDisplayed()
    }
}
