package com.example

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.GamePreferences
import com.example.data.Medal
import com.example.engine.GhostFrame
import com.example.engine.GhostPlayback
import com.example.engine.GhostReplay
import com.example.engine.PhysicsEngine
import com.example.engine.RacingGameWorld
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.model.VehicleType
import com.example.ui.game.GameControlsOverlay
import com.example.ui.game.GameResultsDialog
import com.example.ui.garage.GarageScreen
import com.example.ui.menu.MainMenuScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.tracks.TrackSelectionScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApexOverdriveRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun testAppName() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Apex Overdrive", appName)
    }

    @Test
    fun testAllRequiredDrawablesAndFontsExist() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val res = context.resources

        val drawables = listOf(
            R.drawable.img_supercar_hero,
            R.drawable.img_superbike_hero,
            R.drawable.img_track_tokyo,
            R.drawable.img_track_alpine,
            R.drawable.img_track_canyon,
            R.drawable.ic_launcher_fg
        )
        drawables.forEach { resId ->
            val bmp = BitmapFactory.decodeResource(res, resId)
            assertNotNull("Drawable resource $resId must decode cleanly", bmp)
            assertTrue("Decoded bitmap width must be > 0", bmp.width > 0)
            assertTrue("Decoded bitmap height must be > 0", bmp.height > 0)
        }

        val fonts = listOf(
            R.font.chakra_petch,
            R.font.plus_jakarta_sans,
            R.font.jetbrains_mono
        )
        fonts.forEach { fontId ->
            val typeface = ResourcesCompat.getFont(context, fontId)
            assertNotNull("Bundled font $fontId must load cleanly", typeface)
        }
    }

    @Test
    fun testVehicleCatalogVehicles() {
        val cars = VehicleCatalog.cars
        val bikes = VehicleCatalog.bikes

        assertEquals("Expected 10 cars", 10, cars.size)
        assertEquals("Expected 10 bikes", 10, bikes.size)
        assertEquals("Expected 20 total vehicles", 20, VehicleCatalog.allVehicles.size)

        cars.forEach {
            assertEquals(VehicleType.CAR, it.type)
            assertTrue("Top speed should be positive", it.topSpeedKmh > 200f)
            assertTrue("Acceleration should be in 0..1", it.acceleration in 0f..1f)
        }

        bikes.forEach {
            assertEquals(VehicleType.BIKE, it.type)
            assertTrue("Top speed should be positive", it.topSpeedKmh > 200f)
            assertTrue("Handling should be in 0..1", it.handling in 0f..1f)
        }
    }

    @Test
    fun testTrackCatalogFifteenTracks() {
        val tracks = TrackCatalog.tracks
        assertEquals("Expected 15 tracks", 15, tracks.size)

        tracks.forEach { track ->
            assertTrue("Track should have patterns", track.patterns.isNotEmpty())
            assertTrue("Track should have laps >= 1", track.laps >= 1)
            assertNotNull(track.scenery)
        }
    }

    @Test
    fun testLapTimerSystemAndPersistence() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context)

        prefs.useTiltControls = true
        assertTrue(prefs.useTiltControls)
        prefs.useTiltControls = false
        assertTrue(!prefs.useTiltControls)

        var recordedBest = 0L
        val track = TrackCatalog.tracks.first()
        val vehicle = VehicleCatalog.cars.first()

        val world = RacingGameWorld(
            track = track,
            playerVehicle = vehicle,
            initialBestLapMs = 50000L,
            onNewBestLapCallback = { newBest, _ ->
                recordedBest = newBest
                prefs.setBestLapTimeMs(track.id, newBest)
            }
        )

        assertEquals(50000L, world.bestLapTimeMs)

        repeat(110) {
            world.update(dt = 0.04f, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertTrue(!world.isCountdown)

        world.playerZ = world.trackLength - 10f
        world.speedKmh = 250f
        world.lapTimeMs = 38500L

        world.update(dt = 0.04f, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = false)

        assertEquals(38540L, world.bestLapTimeMs)
        assertEquals(38540L, recordedBest)
        assertEquals(38540L, prefs.getBestLapTimeMs(track.id))
        assertTrue(world.newBestLapBannerTimer > 0f)
    }

    @Test
    fun testGhostRacerSerializationAndReplay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context)
        val frames = listOf(
            GhostFrame(0L, 0f, 0f, 0f, 150f, false, false),
            GhostFrame(100L, 50f, 0.2f, 0.1f, 180f, false, true),
            GhostFrame(200L, 110f, 0.4f, 0.3f, 210f, false, true)
        )
        val replay = GhostReplay(
            trackId = "track_01",
            vehicleId = "car_01",
            totalLapTimeMs = 35000L,
            frames = frames
        )

        val serialized = replay.serialize()
        assertTrue(serialized.isNotEmpty())

        val deserialized = GhostReplay.deserialize(serialized)
        assertNotNull(deserialized)
        assertEquals(replay.trackId, deserialized?.trackId)
        assertEquals(replay.vehicleId, deserialized?.vehicleId)
        assertEquals(replay.totalLapTimeMs, deserialized?.totalLapTimeMs)
        assertEquals(replay.frames.size, deserialized?.frames?.size)

        prefs.saveGhostReplay(replay)
        val loadedReplay = prefs.getGhostReplay("track_01")
        assertNotNull(loadedReplay)
        assertEquals(35000L, loadedReplay?.totalLapTimeMs)

        val playback = GhostPlayback(loadedReplay!!)
        playback.update(100L)
        assertEquals(50f, playback.currentZ, 0.01f)
        assertEquals(0.2f, playback.currentX, 0.01f)
        assertTrue(playback.isNitro)
    }

    @Test
    fun testMomentumPhysicsDriftAndRivalLapProgression() {
        val track = TrackCatalog.tracks.first()
        val car = VehicleCatalog.cars.first()
        val world = RacingGameWorld(track, car)

        repeat(110) {
            world.update(dt = 0.04f, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }

        // High-speed sharp steering triggers lateral momentum & drifting
        world.speedKmh = 270f
        repeat(8) {
            world.update(dt = 0.033f, steerInput = -1.0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertTrue("Lateral velocity should be non-zero from steering force", world.lateralVelocity != 0f)
        assertTrue("High-speed hard steer should engage drift state", world.isDrifting)

        // Rival lap increment on trackZ wrap
        val rival = world.rivals.first()
        val initialRivalLap = rival.lap
        rival.trackZ = world.trackLength - 2f
        rival.currentSpeedKmh = 250f
        world.update(dt = 0.04f, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        assertEquals("Rival lap should advance when crossing finish line", initialRivalLap + 1, rival.lap)

        // Collision impulse test
        rival.lap = world.currentLap
        rival.trackZ = world.playerZ + 25f
        rival.lateralX = world.playerX
        world.update(dt = 0.033f, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        assertTrue("Camera shake should activate on collision impact", world.cameraShake > 0f)
    }

    @Test
    fun testPhysicsEngineDirectCalculations() {
        val car = VehicleCatalog.cars.first()
        val bike = VehicleCatalog.bikes.first()

        val carEngine = PhysicsEngine(car, 80000f)
        val bikeEngine = PhysicsEngine(bike, 80000f)

        carEngine.updateVehiclePhysics(
            dt = 0.033f,
            steerInput = 0f,
            throttleInput = true,
            brakeInput = false,
            isNitroActive = false,
            currentCurve = 0f,
            maxBaseSpeedKmh = 300f
        )
        assertTrue("Car speed should increase from throttle", carEngine.speedKmh > 0f)

        carEngine.speedKmh = 180f
        carEngine.updateVehiclePhysics(
            dt = 0.033f,
            steerInput = 1.0f,
            throttleInput = true,
            brakeInput = false,
            isNitroActive = false,
            currentCurve = 0f,
            maxBaseSpeedKmh = 300f
        )
        assertTrue("Car should have lateral velocity when steering", carEngine.lateralVelocity > 0f)
        assertTrue("Car should exhibit body roll on steering", carEngine.rollDeg != 0f)

        bikeEngine.speedKmh = 180f
        repeat(5) {
            bikeEngine.updateVehiclePhysics(
                dt = 0.033f,
                steerInput = 1.0f,
                throttleInput = true,
                brakeInput = false,
                isNitroActive = false,
                currentCurve = 0f,
                maxBaseSpeedKmh = 300f
            )
        }
        assertTrue("Bike should exhibit dramatic lean angle", kotlin.math.abs(bikeEngine.rollDeg) > 10f)

        carEngine.playerX = 0.95f
        carEngine.lateralVelocity = 2.0f
        carEngine.updateVehiclePhysics(
            dt = 0.033f,
            steerInput = 1.0f,
            throttleInput = true,
            brakeInput = false,
            isNitroActive = false,
            currentCurve = 0f,
            maxBaseSpeedKmh = 300f
        )
        assertTrue("Player should be clamped to track boundary <= 0.82f", carEngine.playerX <= 0.82f)
        assertTrue("Lateral velocity should bounce back (negative)", carEngine.lateralVelocity < 0f)
        assertTrue("Barrier impact metric should be recorded", carEngine.lastBarrierImpact > 0f)

        var collisionReported = false
        val collisionResult = carEngine.resolveVehicleCollision(
            rivalX = carEngine.playerX,
            rivalZ = carEngine.playerZ + 20f,
            rivalSpeedKmh = 120f,
            rivalMass = 1.2f
        ) {
            collisionReported = true
        }
        assertTrue("Collision should be detected within bounding box", collisionResult.hasCollided)
        assertTrue("Collision callback should have fired", collisionReported)
        assertTrue("Momentum should cause lateral bounce", collisionResult.rivalLateralBounce != 0f)

        val isDrafting = carEngine.checkDrafting(
            rivalX = carEngine.playerX + 0.05f,
            rivalZ = carEngine.playerZ + 150f
        )
        assertTrue("Drafting cone should detect leading rival", isDrafting)
    }

    @Test
    fun testNegativeAndInvalidTiltAnglesDoNotCrashControlsOverlay() {
        var angle = -1.0f
        composeRule.setContent {
            MyApplicationTheme {
                GameControlsOverlay(
                    useTiltControls = true,
                    tiltAngleProvider = { angle },
                    onSteerLeft = {},
                    onSteerRight = {},
                    onThrottle = {},
                    onBrake = {},
                    onNitro = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_brake").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_gas").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_nitro").assertIsDisplayed()

        // Sweep negative, zero, positive, and NaN tilt values
        listOf(-0.85f, -0.05f, 0f, 0.75f, 1.5f, Float.NaN).forEach { next ->
            angle = next
            composeRule.waitForIdle()
        }
    }

    @Test
    fun testRaceResultsDialogNavigationCallbacks() {
        val track = TrackCatalog.tracks.first()
        val vehicle = VehicleCatalog.cars.first()
        val world = RacingGameWorld(track, vehicle).apply {
            isRaceFinished = true
            finishPosition = 1
            raceScore = 9800
            previousLapTimes.add(38420L)
        }
        var nextClicked = false
        var restartClicked = false
        var homeClicked = false

        composeRule.setContent {
            MyApplicationTheme {
                GameResultsDialog(
                    world = world,
                    isNewRecord = true,
                    onRestart = { restartClicked = true },
                    onNextTrack = { nextClicked = true },
                    onHome = { homeClicked = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("NEW TRACK RECORD").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_next_track").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_restart_race").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_results_home").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(
            "Expected all result action callbacks to fire (next=$nextClicked, restart=$restartClicked, home=$homeClicked)",
            nextClicked && restartClicked && homeClicked
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w820dp-h410dp-land")
class LandscapeLayoutRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun testLandscapeMainMenuGarageAndTrackSelection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context)
        var screen by mutableStateOf("menu")
        var selectedTrackId: String? = null

        composeRule.setContent {
            MyApplicationTheme {
                when (screen) {
                    "menu" -> MainMenuScreen(
                        preferences = prefs,
                        onStartRace = {},
                        onOpenGarage = { screen = "garage" },
                        onOpenTracks = { screen = "tracks" }
                    )
                    "garage" -> GarageScreen(
                        preferences = prefs,
                        onBack = { screen = "tracks" }
                    )
                    "tracks" -> TrackSelectionScreen(
                        preferences = prefs,
                        onSelectAndRace = { selectedTrackId = it.id },
                        onBack = { screen = "menu" }
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_start_race").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_quick_orientation").assertIsDisplayed()

        // Navigate to Garage in Landscape
        composeRule.onNodeWithTag("btn_main_garage").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tab_bikes").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vehicle_card_bike_01").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_equip_vehicle").performClick()
        composeRule.waitForIdle()
        assertEquals("bike_01", prefs.selectedVehicleId)

        // Navigate to Track Selection in Landscape
        composeRule.onNodeWithTag("btn_garage_back").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_master").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("filter_all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_race_track_01").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("track_01", selectedTrackId)
    }

    @Test
    fun trackSelectionRacePickerUsesGarageSelectedCarAndBike() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        val prefs = GamePreferences(context)
        prefs.selectedCarId = "car_06"
        prefs.selectedBikeId = "bike_03"
        prefs.selectedVehicleId = "car_06"
        var launchedTrackId = ""

        composeRule.setContent {
            MyApplicationTheme {
                TrackSelectionScreen(
                    preferences = prefs,
                    onSelectAndRace = { launchedTrackId = it.id },
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_pick_car").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_pick_bike").assertIsDisplayed()

        composeRule.onNodeWithTag("btn_pick_bike").performClick()
        composeRule.waitForIdle()
        assertEquals("bike_03", prefs.selectedVehicleId)
        assertEquals("bike_03", prefs.selectedBikeId)
        assertEquals("car_06", prefs.selectedCarId)

        composeRule.onNodeWithTag("btn_pick_car").performClick()
        composeRule.waitForIdle()
        assertEquals("car_06", prefs.selectedVehicleId)

        composeRule.onNodeWithTag("btn_pick_bike").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_race_track_02").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("track_02", launchedTrackId)
        assertEquals("bike_03", prefs.selectedVehicleId)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class MainActivityCujRobolectricTest {

    @get:Rule
    val activityRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun testFullMainActivityLaunchNavigationAndRaceLifecycle() {
        activityRule.waitForIdle()

        // 1. Main Menu renders cleanly
        activityRule.onNodeWithText("APEX OVERDRIVE").assertIsDisplayed()
        activityRule.onNodeWithTag("btn_start_race").assertIsDisplayed()

        // 2. Open Records Dialog & close
        activityRule.onNodeWithTag("btn_top_records").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithText("CAREER RECORDS").assertIsDisplayed()
        activityRule.onNodeWithTag("btn_close_records").performClick()
        activityRule.waitForIdle()

        // 3. Open Settings Dialog, toggle orientation & tilt, save
        activityRule.onNodeWithTag("btn_top_settings").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_orientation_portrait").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("switch_tilt_toggle").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_save_settings").performClick()
        activityRule.waitForIdle()

        // 4. Open Garage, select Bike 02, equip, return home
        activityRule.onNodeWithTag("btn_main_garage").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("tab_bikes").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("vehicle_card_bike_02").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_equip_vehicle").performClick()
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_garage_back").performClick()
        activityRule.waitForIdle()

        // 5. Open Track Selection, pick Track 02 -> disable autoAdvance for 60 FPS loop -> launch Race
        activityRule.onNodeWithTag("btn_main_tracks").performClick()
        activityRule.waitForIdle()
        activityRule.mainClock.autoAdvance = false
        activityRule.onNodeWithTag("btn_race_track_02").performClick()
        repeat(20) {
            activityRule.mainClock.advanceTimeByFrame()
        }

        // 6. Verify Gameplay HUD & Controls launch without crashing
        activityRule.onNodeWithTag("btn_pause").assertIsDisplayed()

        // 7. Pause -> Resume -> Pause -> Restart -> Pause -> Exit to Main Menu
        activityRule.onNodeWithTag("btn_pause").performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }
        activityRule.onNodeWithTag("switch_pause_controls").performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }
        activityRule.onNodeWithTag("btn_resume_race").performClick()
        repeat(10) { activityRule.mainClock.advanceTimeByFrame() }

        activityRule.onNodeWithTag("btn_pause").performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }
        activityRule.onNodeWithTag("btn_pause_restart").performClick()
        repeat(15) { activityRule.mainClock.advanceTimeByFrame() }

        activityRule.onNodeWithTag("btn_pause").performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }
        activityRule.onNodeWithTag("btn_pause_exit").performClick()

        // Back on Main Menu (60 FPS loop disposed cleanly)
        activityRule.mainClock.autoAdvance = true
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_start_race").assertIsDisplayed()
    }
}
