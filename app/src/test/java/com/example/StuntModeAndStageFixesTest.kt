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
import com.example.engine.PhysicsEngine
import com.example.engine.RacingGameWorld
import com.example.engine.gl.TrackMeshBuilder
import com.example.engine.gl.TrackSpline3D
import com.example.engine.stunt.StuntCourseGeometry
import com.example.engine.stunt.StuntGameWorld
import com.example.engine.stunt.StuntLandingQuality
import com.example.engine.stunt.StuntSurfaceSample
import com.example.engine.stunt.StuntTrackMeshBuilder
import com.example.engine.stunt.StuntVehicleMode
import com.example.model.StuntCourseCatalog
import com.example.model.StuntSegmentType
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.ui.menu.MainMenuScreen
import com.example.ui.stunt.StuntCourseSelectionScreen
import com.example.ui.stunt.StuntGameScreen
import com.example.ui.stunt.StuntResultsDialog
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class StuntModeAndStageFixesTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // STAGE 1: DRIFT RECOVERY, SYMMETRY, ROLL/LEAN STABILITY & RACE PLACEMENT
    // =========================================================================

    @Test
    fun stage1_driftRecoveryIsSymmetricalLeftAndRightWithoutOppositeOvershoot() {
        val car = VehicleCatalog.cars.first()
        val dt = 1f / 60f

        fun runDriftAndRecover(steerDir: Float): Pair<Float, Float> {
            val engine = PhysicsEngine(car, 24000f)
            engine.speedKmh = 210f
            // Enter drift cleanly with sharp steer + corner curvature
            repeat(30) {
                engine.updateVehiclePhysics(
                    dt = dt,
                    steerInput = steerDir,
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = false,
                    currentCurve = steerDir * 1.4f
                )
            }
            val peakDrift = abs(engine.driftAngle)
            assertTrue("Should enter drift cleanly (got $peakDrift)", peakDrift > 5f)

            // Counter-steer firmly to straighten out, then hold neutral
            val oppSign = -steerDir
            var crossedZeroOpposite = false
            repeat(25) {
                engine.updateVehiclePhysics(
                    dt = dt,
                    steerInput = oppSign * 0.7f,
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = false,
                    currentCurve = 0f
                )
                if (engine.driftAngle * steerDir < -2.0f) {
                    crossedZeroOpposite = true
                }
            }
            assertFalse("Counter-steer snap must not flip into opposite drift ($steerDir)", crossedZeroOpposite)

            repeat(35) {
                engine.updateVehiclePhysics(
                    dt = dt,
                    steerInput = 0f,
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = false,
                    currentCurve = 0f
                )
            }
            return Pair(peakDrift, abs(engine.driftAngle))
        }

        val (leftPeak, leftFinal) = runDriftAndRecover(-1f)
        val (rightPeak, rightFinal) = runDriftAndRecover(1f)

        assertTrue("Left drift should settle near zero (got $leftFinal)", leftFinal < 0.8f)
        assertTrue("Right drift should settle near zero (got $rightFinal)", rightFinal < 0.8f)
        assertTrue(
            "Left/right drift peaks should be symmetric (L=$leftPeak, R=$rightPeak)",
            abs(leftPeak - rightPeak) < 1.5f
        )
    }

    @Test
    fun stage1_carRollNeverLeavesPermanentTiltAndBikeLeansCleanly() {
        val car = VehicleCatalog.cars[2]
        val bike = VehicleCatalog.bikes[1]
        val dt = 1f / 60f

        val carEngine = PhysicsEngine(car, 20000f).apply { speedKmh = 200f }
        // Mild steering should NOT trigger drift or extreme roll on cars
        repeat(45) {
            carEngine.updateVehiclePhysics(
                dt = dt,
                steerInput = 0.25f,
                throttleInput = true,
                brakeInput = false,
                isNitroActive = false,
                currentCurve = 0f
            )
            assertTrue("Car rollDeg must stay subtle, was ${carEngine.rollDeg}", abs(carEngine.rollDeg) <= 7.0f)
        }
        assertFalse("Mild steering must not trigger false drift", carEngine.isDrifting)

        // Release steering -> car roll cleanly returns to 0
        repeat(60) {
            carEngine.updateVehiclePhysics(dt, 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        assertTrue("Car roll must settle completely back to 0 (was ${carEngine.rollDeg})", abs(carEngine.rollDeg) < 0.1f)

        // Bike should lean noticeably into sharp turn and return to 0 on straight
        val bikeEngine = PhysicsEngine(bike, 20000f).apply { speedKmh = 190f }
        repeat(45) {
            bikeEngine.updateVehiclePhysics(dt, 0.9f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0.8f)
        }
        assertTrue("Bike should lean significantly (was ${bikeEngine.rollDeg})", abs(bikeEngine.rollDeg) > 12f)
        repeat(60) {
            bikeEngine.updateVehiclePhysics(dt, 0f, throttleInput = true, brakeInput = false, isNitroActive = false, currentCurve = 0f)
        }
        assertTrue("Bike lean must recover to 0 (was ${bikeEngine.rollDeg})", abs(bikeEngine.rollDeg) < 0.5f)
    }

    @Test
    fun stage1_raceFinishPlacementLocksAccuratelyAgainstRivals() {
        val track = TrackCatalog.tracks.first()
        val vehicle = VehicleCatalog.cars.first()
        val world = RacingGameWorld(track, vehicle)

        // Advance past 3.6s countdown (240 frames @ 60Hz = 4.0s)
        repeat(240) {
            world.update(1f / 60f, 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertFalse(world.isCountdown)

        // Case A: 2 rivals already finished the final lap BEFORE player crosses
        val lapCount = track.laps
        world.currentLap = lapCount
        world.playerZ = world.trackLength - 5f
        world.speedKmh = 260f

        world.rivals[0].hasFinished = true
        world.rivals[0].finishTimeSec = 0.10f
        world.rivals[0].lap = lapCount + 1
        world.rivals[1].hasFinished = true
        world.rivals[1].finishTimeSec = 0.15f
        world.rivals[1].lap = lapCount + 1
        for (i in 2 until world.rivals.size) {
            world.rivals[i].hasFinished = false
            world.rivals[i].lap = 1
            world.rivals[i].trackZ = 100f
        }

        // Cross the finish line
        repeat(10) {
            if (!world.isRaceFinished) {
                world.update(1f / 60f, 0f, throttleInput = true, brakeInput = false, nitroInput = false)
            }
        }
        assertTrue("Race should be finished", world.isRaceFinished)
        assertTrue("Position must lock at finish", world.isPositionLocked)
        assertEquals("Player behind 2 finished rivals must lock P3", 3, world.finishPosition)

        // Subsequent coasting frames must NEVER drift/alter locked P3
        repeat(20) {
            world.update(1f / 60f, 0f, throttleInput = false, brakeInput = false, nitroInput = false)
        }
        assertEquals(3, world.finishPosition)
    }

    // =========================================================================
    // STAGE 2: ALL 15 OVERHAULED RACING TRACKS
    // =========================================================================

    @Test
    fun stage2_all15TracksAreDistinctAndWithinChunkVertexBudgets() {
        val tracks = TrackCatalog.tracks
        assertEquals(15, tracks.size)
        val ids = tracks.map { it.id }.toSet()
        assertEquals(15, ids.size)

        val lengths = mutableSetOf<Int>()
        for (track in tracks) {
            val spline = TrackSpline3D(track, sampleCount = 300)
            lengths.add(spline.totalLengthMeters.toInt())
            val built = TrackMeshBuilder.buildTrackGeometry(spline, chunkCount = 12)
            assertTrue("Track ${track.id} must build chunks", built.chunks.isNotEmpty())
            for (chunk in built.chunks) {
                assertTrue(
                    "Road chunk vertex overflow on ${track.id}: ${chunk.roadDeckMesh.vertexCount}",
                    chunk.roadDeckMesh.vertexCount < 65000
                )
                assertTrue(
                    "Env chunk vertex overflow on ${track.id}: ${chunk.environmentMesh.vertexCount}",
                    chunk.environmentMesh.vertexCount < 65000
                )
            }
        }
        assertTrue("15 tracks should have distinct circuit lengths (got ${lengths.size})", lengths.size >= 8)
    }

    // =========================================================================
    // STAGE 3: SOLO STUNT MODE GEOMETRY, PHYSICS, SCORING & PERSISTENCE
    // =========================================================================

    @Test
    fun stage3_stuntCourseCatalogGeometryAndMeshLimits() {
        val courses = StuntCourseCatalog.courses
        assertEquals(7, courses.size)
        assertEquals(
            listOf("stunt_01", "stunt_02", "stunt_03", "stunt_04", "stunt_05", "stunt_06", "stunt_07"),
            courses.map { it.id }
        )

        var sawLoop = false
        var sawCorkscrew = false
        var totalDynamicObstacles = 0
        val obsPose = com.example.engine.stunt.StuntObstaclePose()
        for (course in courses) {
            val geom = StuntCourseGeometry(course)
            assertTrue("Course ${course.id} must have gaps", geom.getTotalGapsCount() > 0)
            assertTrue("Checkpoints must include start pad", geom.checkpointDistances.size >= 2)
            if (geom.hasVerticalLoop()) sawLoop = true
            if (geom.hasCorkscrew()) sawCorkscrew = true

            // Verify at least one sample has hasDeck == false (chasm gap)
            assertTrue((0 until geom.sampleCount).any { !geom.hasDeck[it] })

            assertEquals(
                "All dynamic obstacles on ${course.id} must resolve to segment spans",
                course.dynamicObstacles.size,
                geom.resolvedObstacles.size
            )
            totalDynamicObstacles += geom.resolvedObstacles.size
            for (obsIdx in geom.resolvedObstacles.indices) {
                geom.sampleDynamicObstaclePose(obsIdx, 0.25f, obsPose)
                val x0 = obsPose.worldX
                val y0 = obsPose.worldY
                val r0 = obsPose.rollDeg
                geom.sampleDynamicObstaclePose(obsIdx, 0.85f, obsPose)
                val moved = abs(obsPose.worldX - x0) + abs(obsPose.worldY - y0) + abs(obsPose.rollDeg - r0)
                assertTrue("Dynamic obstacle $obsIdx on ${course.id} must animate over time", moved > 0.01f)
            }

            val built = StuntTrackMeshBuilder.buildCourseGeometry(geom, chunkCount = 10)
            assertTrue(built.chunks.isNotEmpty())
            for (chunk in built.chunks) {
                assertTrue(chunk.deckMesh.vertexCount < 65000)
                assertTrue(chunk.propsMesh.vertexCount < 65000)
            }
        }
        assertTrue("At least one stunt course must feature a 360 vertical loop", sawLoop)
        assertTrue("At least one stunt course must feature a 360 corkscrew", sawCorkscrew)
        assertTrue("Expanded stunt courses must resolve dynamic obstacles", totalDynamicObstacles >= 8)
    }

    @Test
    fun stage5_doubleLoopRewardsBothAndDynamicObstacleCrashRespawns() {
        val gravityRush = StuntCourseCatalog.getCourseById("stunt_04")
        val bike = VehicleCatalog.bikes[0]
        val world = StuntGameWorld(gravityRush, bike)
        repeat(180) { world.update(1f / 60f, 0f, true, false, false) }

        val loopSpans = world.geometry.segmentSpans.filter { it.segment.type == StuntSegmentType.VERTICAL_LOOP }
        assertEquals("stunt_04 should contain 2 vertical loops", 2, loopSpans.size)

        // Drive through Loop 1
        world.physics.respawnAtDistance(loopSpans[0].startDist - 6f)
        world.physics.speedKmh = 275f
        repeat(180) {
            if (world.physics.courseDist < loopSpans[0].endDist + 10f) {
                world.update(1f / 60f, 0f, throttleInput = true, brakeInput = false, nitroInput = true)
            }
        }
        val scoreAfterLoop1 = world.totalScore
        assertTrue("Loop 1 should award >= 1400 pts (got $scoreAfterLoop1)", scoreAfterLoop1 >= 1400)

        // Drive through Loop 2
        world.physics.respawnAtDistance(loopSpans[1].startDist - 6f)
        world.physics.speedKmh = 275f
        repeat(180) {
            if (world.physics.courseDist < loopSpans[1].endDist + 10f) {
                world.update(1f / 60f, 0f, throttleInput = true, brakeInput = false, nitroInput = true)
            }
        }
        assertTrue(
            "Loop 2 must award additional scaled loop bonus (before=$scoreAfterLoop1, after=${world.totalScore})",
            world.totalScore >= scoreAfterLoop1 + 950
        )
        assertTrue("Both loops must register in totalTricksCount", world.totalTricksCount >= 2)

        // Now verify dynamic obstacle collision triggers RECOVERING & checkpoint respawn
        val obsCourse = StuntCourseCatalog.getCourseById("stunt_04")
        val obsWorld = StuntGameWorld(obsCourse, VehicleCatalog.cars[0])
        repeat(180) { obsWorld.update(1f / 60f, 0f, true, false, false) }
        val obsIdx = obsWorld.geometry.resolvedObstacles.indexOfFirst {
            it.spec.motion == com.example.model.StuntObstacleMotion.SWEEPER_X
        }
        assertTrue("stunt_04 should contain a SWEEPER_X dynamic obstacle", obsIdx >= 0)
        val obs = obsWorld.geometry.resolvedObstacles[obsIdx]
        val pose = com.example.engine.stunt.StuntObstaclePose()
        obsWorld.geometry.sampleDynamicObstaclePose(obsIdx, obsWorld.runTimeSec + 1f / 60f, pose)
        val obsLatMeters = (pose.worldX - obs.anchorX) * obs.rightX +
            (pose.worldY - obs.anchorY) * obs.rightY +
            (pose.worldZ - obs.anchorZ) * obs.rightZ

        obsWorld.physics.respawnAtDistance(obs.anchorDistMeters - 1.2f)
        obsWorld.physics.lateralMeters = obsLatMeters
        obsWorld.physics.speedKmh = 140f

        repeat(4) {
            if (obsWorld.physics.mode != StuntVehicleMode.RECOVERING) {
                obsWorld.update(1f / 60f, 0f, throttleInput = false, brakeInput = false, nitroInput = false)
            }
        }
        assertEquals(
            "Colliding with dynamic obstacle must trigger RECOVERING mode",
            StuntVehicleMode.RECOVERING,
            obsWorld.physics.mode
        )
        assertTrue("Dynamic obstacle impact must increment crashesCount", obsWorld.crashesCount >= 1)

        repeat(120) {
            obsWorld.update(1f / 60f, 0f, throttleInput = false, brakeInput = false, nitroInput = false)
        }
        assertEquals(
            "Vehicle must recover to GROUNDED after recovery timer",
            StuntVehicleMode.GROUNDED,
            obsWorld.physics.mode
        )
    }

    @Test
    fun stage3_rampLaunchAirFlipsCleanLandingAndAntiSpamScoring() {
        val course = StuntCourseCatalog.getCourseById("stunt_01")
        val car = VehicleCatalog.cars[1]
        val world = StuntGameWorld(course, car)

        // Advance past countdown
        repeat(180) {
            world.update(1f / 60f, 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertFalse(world.isCountdown)

        // Position just before ramp1 so vehicle launches across gap1 cleanly
        val rampSpan = world.geometry.segmentSpans.first { it.segment.type == StuntSegmentType.RAMP }
        world.physics.respawnAtDistance(rampSpan.startDist + 10f)
        world.physics.speedKmh = 225f

        var wentAirborne = false
        var landedCleanly = false
        val dt = 1f / 60f
        repeat(240) {
            // While airborne hold throttle briefly to perform a frontflip, then level out before touchdown!
            val inAir = world.physics.mode == StuntVehicleMode.AIRBORNE
            if (inAir) wentAirborne = true
            val doFlip = inAir && abs(world.physics.accumAirPitchDeg) < 340f
            world.update(
                dt = dt,
                steerInput = 0f,
                throttleInput = !inAir || doFlip,
                brakeInput = false,
                nitroInput = true
            )
            if (wentAirborne && world.physics.mode == StuntVehicleMode.GROUNDED && world.cleanLandingsCount > 0) {
                landedCleanly = true
            }
        }

        assertTrue("Ramp should launch vehicle into AIRBORNE mode", wentAirborne)
        assertTrue("Vehicle should land cleanly across gap onto landing pad", landedCleanly)
        assertTrue("Clean landing over chasm must award stunt points (got ${world.totalScore})", world.totalScore >= 500)
        assertTrue("Clean landing must increase combo multiplier (> 1.0f)", world.bestComboMultiplier > 1.0f)
    }

    @Test
    fun stage3_verticalLoopAdhesionAtHighSpeedVsLowSpeedDetachment() {
        val loopCourse = StuntCourseCatalog.getCourseById("stunt_02")
        val bike = VehicleCatalog.bikes[0]

        // 1. High speed run through loop -> stays grounded & earns LOOP_360 bonus!
        val fastWorld = StuntGameWorld(loopCourse, bike)
        repeat(180) { fastWorld.update(1f / 60f, 0f, true, false, false) }
        val loopSpan = fastWorld.geometry.segmentSpans.first { it.segment.type == StuntSegmentType.VERTICAL_LOOP }
        fastWorld.physics.respawnAtDistance(loopSpan.startDist - 6f)
        fastWorld.physics.speedKmh = 270f

        var invertedWhileGrounded = false
        val sample = StuntSurfaceSample()
        repeat(180) {
            fastWorld.update(1f / 60f, 0f, throttleInput = true, brakeInput = false, nitroInput = true)
            fastWorld.geometry.sampleAtDistance(fastWorld.physics.courseDist, sample)
            if (sample.segmentType == StuntSegmentType.VERTICAL_LOOP && sample.upY < -0.5f &&
                fastWorld.physics.mode == StuntVehicleMode.GROUNDED
            ) {
                invertedWhileGrounded = true
            }
        }
        assertTrue("High-speed vehicle must stick inverted to the vertical loop ceiling", invertedWhileGrounded)
        assertTrue("Completing the loop must award >= 1400 pts (got ${fastWorld.totalScore})", fastWorld.totalScore >= 1400)

        // 2. Low speed stalling at the top of the loop -> detaches into AIRBORNE
        val slowWorld = StuntGameWorld(loopCourse, bike)
        repeat(180) { slowWorld.update(1f / 60f, 0f, true, false, false) }
        val topLoopDist = (loopSpan.startDist + loopSpan.endDist) * 0.5f
        slowWorld.physics.respawnAtDistance(topLoopDist - 4f)
        slowWorld.physics.speedKmh = 35f // far below centripetal minimum
        slowWorld.update(1f / 60f, 0f, throttleInput = false, brakeInput = true, nitroInput = false)
        assertEquals(
            "Slow vehicle inverted in vertical loop must detach into AIRBORNE fall",
            StuntVehicleMode.AIRBORNE,
            slowWorld.physics.mode
        )
    }

    @Test
    fun stage3_chasmFallTriggersCrashRecoveryAndCheckpointRespawn() {
        val course = StuntCourseCatalog.getCourseById("stunt_03")
        val car = VehicleCatalog.cars[4]
        val world = StuntGameWorld(course, car)
        repeat(180) { world.update(1f / 60f, 0f, true, false, false) }

        val gapSpan = world.geometry.segmentSpans.first { it.segment.type == StuntSegmentType.GAP }
        world.physics.respawnAtDistance(gapSpan.startDist - 1.5f)
        world.physics.speedKmh = 55f // too slow to clear gap when coasting off the lip

        var crashed = false
        var respawned = false
        repeat(320) {
            world.update(1f / 60f, 0f, throttleInput = false, brakeInput = false, nitroInput = false)
            if (world.crashesCount > 0) crashed = true
            if (crashed && world.physics.mode == StuntVehicleMode.GROUNDED) respawned = true
        }
        assertTrue("Falling into canyon chasm must register a crash", crashed)
        assertTrue("After recovery timer, vehicle must cleanly respawn grounded at checkpoint", respawned)
        assertFalse("Crash recovery must allow continuing course", world.isCourseFinished)
    }

    @Test
    fun stage3_garageVehicleContinuityAndIsolatedStuntPreferences() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context)

        // Seed racing preferences
        prefs.selectedTrackId = "track_04"
        prefs.setTrackHighScore("track_04", 9999)
        prefs.setTrackMedal("track_04", Medal.GOLD)
        prefs.totalRaces = 12
        prefs.totalWins = 5

        // Set Garage vehicle to a Bike and run Solo Stunt world
        prefs.selectedVehicleId = "bike_04"
        val chosenBike = VehicleCatalog.getVehicleById(prefs.selectedVehicleId)
        val stuntWorld = StuntGameWorld(StuntCourseCatalog.getCourseById("stunt_01"), chosenBike)
        assertEquals("bike_04", stuntWorld.playerVehicle.id)
        assertTrue(stuntWorld.physics.isBike)

        // Switch Garage vehicle to a Car and verify continuity
        prefs.selectedVehicleId = "car_07"
        val chosenCar = VehicleCatalog.getVehicleById(prefs.selectedVehicleId)
        val carStuntWorld = StuntGameWorld(StuntCourseCatalog.getCourseById("stunt_02"), chosenCar)
        assertEquals("car_07", carStuntWorld.playerVehicle.id)
        assertFalse(carStuntWorld.physics.isBike)

        // Save stunt preferences -> racing preferences must remain untouched
        prefs.selectedStuntCourseId = "stunt_02"
        prefs.setStuntBestScore("stunt_02", 16200)
        prefs.setStuntBestTimeMs("stunt_02", 44250L)
        prefs.setStuntMedal("stunt_02", Medal.GOLD)
        prefs.totalStuntRuns = 3

        assertEquals(16200, prefs.getStuntBestScore("stunt_02"))
        assertEquals(44250L, prefs.getStuntBestTimeMs("stunt_02"))
        assertEquals(Medal.GOLD, prefs.getStuntMedal("stunt_02"))
        assertEquals(3, prefs.totalStuntRuns)

        assertEquals("track_04", prefs.selectedTrackId)
        assertEquals(9999, prefs.getTrackHighScore("track_04"))
        assertEquals(Medal.GOLD, prefs.getTrackMedal("track_04"))
        assertEquals(12, prefs.totalRaces)
        assertEquals(5, prefs.totalWins)
    }

    // =========================================================================
    // STAGE 4: COMPOSE ROBOLECTRIC UI / CUJ INTEGRATION TESTS
    // =========================================================================

    @Test
    fun stage4_mainMenuShowsSoloStuntAndFlightEntriesAndNavigates() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context)
        var stuntOpened = false
        var flightOpened = false

        composeRule.setContent {
            MyApplicationTheme {
                MainMenuScreen(
                    preferences = prefs,
                    onStartRace = {},
                    onOpenStunt = { stuntOpened = true },
                    onOpenFlight = { flightOpened = true },
                    onOpenGarage = {},
                    onOpenTracks = {}
                )
            }
        }

        composeRule.onNodeWithTag("btn_start_race").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_solo_stunt").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("btn_solo_flight").performScrollTo().assertIsDisplayed().performClick()
        assertTrue("Tapping SOLO STUNT must trigger navigation callback", stuntOpened)
        assertTrue("Tapping SOLO FLIGHT must trigger navigation callback", flightOpened)
    }

    @Test
    fun stage4_stuntCourseSelectionShowsGarageVehicleAndLaunchesCourse() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            selectedVehicleId = "car_03"
        }
        val expectedVehicle = VehicleCatalog.getVehicleById("car_03")
        var launchedCourseId = ""

        composeRule.setContent {
            MyApplicationTheme {
                StuntCourseSelectionScreen(
                    preferences = prefs,
                    onSelectAndLaunch = { launchedCourseId = it.id },
                    onOpenGarage = {},
                    onBack = {}
                )
            }
        }

        composeRule.onNodeWithText("GARAGE MACHINE: ${expectedVehicle.name}").assertIsDisplayed()
        composeRule.onNodeWithTag("stunt_card_stunt_01").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_play_stunt_01").performScrollTo().performClick()
        assertEquals("stunt_01", launchedCourseId)
        assertEquals("stunt_01", prefs.selectedStuntCourseId)
    }

    @Test
    fun stage4_stuntGameScreenRendersHudAndPauseDialog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            selectedVehicleId = "bike_02"
        }
        val course = StuntCourseCatalog.getCourseById("stunt_01")
        val vehicle = VehicleCatalog.getVehicleById(prefs.selectedVehicleId)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MyApplicationTheme {
                StuntGameScreen(
                    course = course,
                    vehicle = vehicle,
                    preferences = prefs,
                    onRestartCourse = {},
                    onNavigateNextCourse = {},
                    onNavigateBackToCourses = {}
                )
            }
        }

        repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag("txt_stunt_score").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stunt_pause").performClick()
        repeat(5) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onNodeWithTag("btn_resume_race").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_resume_race").performClick()
        repeat(5) { composeRule.mainClock.advanceTimeByFrame() }
    }

    @Test
    fun stage4_stuntResultsDialogDisplaysScoreAndActions() {
        val course = StuntCourseCatalog.getCourseById("stunt_02")
        val car = VehicleCatalog.cars.first()
        val world = StuntGameWorld(course, car)
        var retryClicked = false
        var nextClicked = false
        var menuClicked = false

        composeRule.setContent {
            MyApplicationTheme {
                StuntResultsDialog(
                    world = world,
                    medalEarned = Medal.GOLD,
                    isNewHighScore = true,
                    onRestart = { retryClicked = true },
                    onNextCourse = { nextClicked = true },
                    onExit = { menuClicked = true }
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("STUNT RUN COMPLETE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("NEW COURSE HIGH SCORE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_stunt_next").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_stunt_retry").performScrollTo().performClick()
        composeRule.onNodeWithTag("btn_stunt_menu").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue(nextClicked)
        assertTrue(retryClicked)
        assertTrue(menuClicked)
    }

    @Test
    fun stage4_recordsDialogShowsCircuitsAndSoloStuntCareerRecords() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context).apply {
            totalRaces = 9
            totalWins = 4
            totalStuntRuns = 5
            setStuntBestScore("stunt_01", 14800)
            setStuntMedal("stunt_01", Medal.GOLD)
        }

        composeRule.setContent {
            MyApplicationTheme {
                com.example.ui.records.RecordsDialog(
                    preferences = prefs,
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("CAREER RECORDS").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_records_circuits").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_records_stunt").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("14800 PTS").assertIsDisplayed()
    }
}
