package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.GamePreferences
import com.example.engine.PhysicsEngine
import com.example.engine.RacingGameWorld
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.FixedTimestepAccumulator
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.QualityProfile
import com.example.engine.gl.VehicleMeshBuilder
import com.example.engine.gl.gltf.GlbNodeBucket
import com.example.engine.gl.vehicle.ModelSource
import com.example.engine.gl.vehicle.VehicleAssetLoader
import com.example.engine.gl.vehicle.VehicleLod
import com.example.model.SurfaceType
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.model.VehiclePerformanceModel
import com.example.model.VehicleStyle
import com.example.model.VehicleType
import com.example.ui.garage.GarageScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VehiclePhysicsQualityAndMeshTest {

    @Test
    fun testUnifiedVehiclePerformanceModelAndPhysicsTopSpeedAcrossAll20Vehicles() {
        assertEquals(20, VehicleCatalog.allVehicles.size)

        val dt = FixedTimestepAccumulator.FIXED_STEP_SEC
        val summaryLines = StringBuilder()

        for (v in VehicleCatalog.allVehicles) {
            val prof = VehiclePerformanceModel.forVehicle(v)
            assertTrue("${v.id} massKg realistic", prof.massKg in 140f..1900f)
            assertTrue("${v.id} effectiveTopSpeed realistic", prof.effectiveTopSpeedKmh in 220f..360f)
            assertTrue("${v.id} estZeroTo100Sec finite & realistic (was ${prof.estZeroTo100Sec})", prof.estZeroTo100Sec in 1.6f..6.5f)
            assertTrue("${v.id} estZeroTo200Sec > 0-100", prof.estZeroTo200Sec > prof.estZeroTo100Sec)
            assertTrue("${v.id} estBrake100To0Meters realistic (was ${prof.estBrake100To0Meters})", prof.estBrake100To0Meters in 6f..22f)
            assertTrue("${v.id} estBrake200To0Meters realistic", prof.estBrake200To0Meters > prof.estBrake100To0Meters * 2.5f)
            assertTrue("${v.id} nitroDurationSec realistic", prof.nitroDurationSec in 3.0f..6.2f)

            // Simulate full-throttle pull on flat dry asphalt using real PhysicsEngine
            val engine = PhysicsEngine(v, trackLengthRaw = 80_000f)
            assertEquals(prof.massKg, engine.mass, 0.01f)
            assertEquals(prof.dragCoeff, engine.baseDragCoeff, 1e-5f)

            var simTime = 0f
            var timeTo100 = -1f
            repeat(2400) { // up to 40s
                engine.updateVehiclePhysics(
                    dt = dt,
                    steerInput = 0f,
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = false,
                    currentCurve = 0f,
                    maxBaseSpeedKmh = prof.effectiveTopSpeedKmh,
                    surfaceType = SurfaceType.DRY_ASPHALT
                )
                simTime += dt
                if (timeTo100 < 0f && engine.speedKmh >= 100f) {
                    timeTo100 = simTime
                }
            }

            assertTrue("${v.id} must reach 100 km/h (< 7s, was $timeTo100)", timeTo100 in 1.2f..7.0f)
            assertEquals("Benchmark 0-100 must align closely with live 60Hz engine", prof.estZeroTo100Sec, timeTo100, 0.25f)
            assertTrue(
                "${v.id} (${v.style}) must reach >= 97% of effectiveTopSpeedKmh=${prof.effectiveTopSpeedKmh} (reached ${engine.speedKmh})",
                engine.speedKmh >= prof.effectiveTopSpeedKmh * 0.97f
            )

            // Verify Nitro pushes speed above effectiveTopSpeedKmh
            val basePeak = engine.speedKmh
            repeat(180) {
                engine.updateVehiclePhysics(
                    dt = dt,
                    steerInput = 0f,
                    throttleInput = true,
                    brakeInput = false,
                    isNitroActive = true,
                    currentCurve = 0f,
                    maxBaseSpeedKmh = prof.effectiveTopSpeedKmh,
                    surfaceType = SurfaceType.DRY_ASPHALT
                )
            }
            assertTrue("${v.id} nitro must lift speed above base top speed", engine.speedKmh > basePeak + 12f)

            summaryLines.append(
                "${v.id}(${v.style}): mass=${prof.massKg.toInt()}kg vmax=${prof.effectiveTopSpeedKmh.toInt()} " +
                    "0-100=${"%.2f".format(timeTo100)}s 100-0=${"%.1f".format(prof.estBrake100To0Meters)}m nitro=${"%.2f".format(prof.nitroDurationSec)}s\n"
            )
        }

        // Verify class differentiation across actual catalog roles:
        val hypercar = VehiclePerformanceModel.forVehicle(VehicleCatalog.getVehicleById("car_02"))
        val topCoupe = VehiclePerformanceModel.forVehicle(VehicleCatalog.getVehicleById("car_03"))
        val muscle = VehiclePerformanceModel.forVehicle(VehicleCatalog.getVehicleById("car_07"))
        val brakeHypercar = VehiclePerformanceModel.forVehicle(VehicleCatalog.getVehicleById("car_08"))
        val lightcycle = VehiclePerformanceModel.forVehicle(VehicleCatalog.getVehicleById("bike_10"))
        assertTrue("Hypercar must beat Muscle downforce", hypercar.downforceCoeff > muscle.downforceCoeff)
        assertTrue("Muscle must outweigh Hypercar", muscle.massKg > hypercar.massKg + 200f)
        assertTrue("Stealth Coupe Vmax must beat Muscle", topCoupe.effectiveTopSpeedKmh > muscle.effectiveTopSpeedKmh + 25f)
        assertTrue("Endurance Hypercar must brake shorter than Muscle", brakeHypercar.estBrake100To0Meters < muscle.estBrake100To0Meters)
        assertTrue("Lightcycle nitro tank must outlast Hypercar", lightcycle.nitroDurationSec > hypercar.nitroDurationSec)

        // Verify RacingGameWorld inherits nitroDrainPerSec cleanly
        val worldLightcycle = RacingGameWorld(
            TrackCatalog.tracks.first(),
            VehicleCatalog.getVehicleById("bike_10")
        )
        repeat(240) {
            worldLightcycle.update(dt, 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertFalse(worldLightcycle.isCountdown)
        worldLightcycle.speedKmh = 200f
        repeat(60) {
            worldLightcycle.update(dt = dt, steerInput = 0f, throttleInput = true, brakeInput = false, nitroInput = true)
        }
        assertEquals(100f - lightcycle.nitroDrainPerSec, worldLightcycle.nitroAmount, 1.5f)
        println("VEHICLE_PHYSICS_METRICS:\n$summaryLines")
    }

    @Test
    fun testAdaptiveQualityManagerGalaxyA52DefaultAndHysteresis() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        // Adreno 619 (Snapdragon 750G / Samsung Galaxy A52 5G) should default to BALANCED
        assertEquals(
            QualityProfile.BALANCED,
            AdaptiveQualityManager.detectRecommendedProfile(context = null, glRendererName = "Adreno (TM) 619")
        )
        // Unknown / budget Mali-G52 -> BALANCED (or PERFORMANCE on low RAM devices)
        assertEquals(
            QualityProfile.BALANCED,
            AdaptiveQualityManager.detectRecommendedProfile(context = null, glRendererName = "Mali-G52")
        )

        val qm = AdaptiveQualityManager(initialProfile = QualityProfile.QUALITY, context = context)
        qm.configureInitialFromHardware("Adreno (TM) 619")
        assertEquals(QualityProfile.BALANCED, qm.currentProfile)

        // Single-frame spike must NOT trigger premature downgrade
        qm.evaluateTelemetry(
            avgFps = 45f,
            p95FrameMs = 26.0f,
            frameJitterStdDevMs = 5.0f,
            appMemoryMb = 520f,
            thermalStatus = 0,
            dtSec = 0.5f
        )
        assertEquals(QualityProfile.BALANCED, qm.currentProfile)

        // Sustained high frame time (> 3.0s) triggers clean downgrade BALANCED -> PERFORMANCE
        for (step in 1..10) {
            qm.evaluateTelemetry(
                avgFps = 46f,
                p95FrameMs = 21.5f,
                frameJitterStdDevMs = 3.2f,
                appMemoryMb = 620f,
                thermalStatus = 0,
                dtSec = 0.45f
            )
        }
        assertEquals(QualityProfile.PERFORMANCE, qm.currentProfile)

        // Wait past 5.0s cooldown + 6.0s upgrade hold with strong headroom -> recovers PERFORMANCE -> BALANCED
        for (step in 1..26) {
            qm.evaluateTelemetry(
                avgFps = 59.8f,
                p95FrameMs = 12.2f,
                frameJitterStdDevMs = 0.6f,
                appMemoryMb = 480f,
                thermalStatus = 0,
                dtSec = 0.5f
            )
        }
        assertEquals(QualityProfile.BALANCED, qm.currentProfile)

        // Verify PerformanceDiagnostics tracks jitter & profile label cleanly
        val diag = PerformanceDiagnostics()
        diag.qualityProfileLabel = qm.currentProfile.name
        repeat(60) {
            diag.recordSwapInterval(if (it % 2 == 0) 15_500_000L else 17_800_000L, 16_666_667L)
        }
        val snap = diag.buildUiSnapshot()
        assertTrue("Expected positive jitter stddev, was ${snap.frameJitterMs}", snap.frameJitterMs > 0.5f)
        assertEquals("BALANCED", snap.qualityProfileLabel)
    }

    @Test
    fun testRedesignedVehicleMeshesArticulationNormalsAndGenuineLodReduction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val seenBodyVertices = HashSet<Int>()

        for (vehicle in VehicleCatalog.allVehicles) {
            val lod0 = VehicleMeshBuilder.buildForVehicle(vehicle, VehicleLod.LOD0)
            val lod1 = VehicleMeshBuilder.buildForVehicle(vehicle, VehicleLod.LOD1)

            validateMeshIntegrity("${vehicle.id}_body_lod0", lod0.bodyMesh)
            validateMeshIntegrity("${vehicle.id}_brakes_lod0", lod0.brakeLightMesh)
            validateMeshIntegrity("${vehicle.id}_wheel_lod0", lod0.wheelMesh)
            validateMeshIntegrity("${vehicle.id}_body_lod1", lod1.bodyMesh)
            validateMeshIntegrity("${vehicle.id}_wheel_lod1", lod1.wheelMesh)

            val cpuLod0 = VehicleAssetLoader.loadVehicle(context, vehicle, VehicleLod.LOD0)
            val cpuLod1 = VehicleAssetLoader.loadVehicle(context, vehicle, VehicleLod.LOD1)

            assertEquals("${vehicle.id} LOD0 must use bundled GLB", ModelSource.GLB_ASSET, cpuLod0.source)
            assertEquals(ModelSource.GLB_ASSET, cpuLod1.source)
            assertEquals(VehicleLod.LOD0, cpuLod0.lod)
            assertEquals(VehicleLod.LOD1, cpuLod1.lod)
            assertTrue(
                "${vehicle.id} LOD0 should have rich sculpted detail (tris=${cpuLod0.triangleCount})",
                cpuLod0.triangleCount >= 900
            )
            assertTrue(
                "${vehicle.id} LOD1 (${cpuLod1.triangleCount} tris) must be genuinely lighter than LOD0 (${cpuLod0.triangleCount} tris)",
                cpuLod1.triangleCount < (cpuLod0.triangleCount * 0.68f)
            )

            if (vehicle.type == VehicleType.BIKE) {
                assertNotNull("${vehicle.id} must have sculpted frontForkMesh", lod0.frontForkMesh)
                assertNotNull("${vehicle.id} must have sculpted riderMesh", lod0.riderMesh)
                validateMeshIntegrity("${vehicle.id}_fork_lod0", lod0.frontForkMesh!!)
                validateMeshIntegrity("${vehicle.id}_rider_lod0", lod0.riderMesh!!)
                assertTrue(cpuLod0.batches.any { it.bucket == GlbNodeBucket.FRONT_FORK })
                assertTrue(cpuLod0.batches.any { it.bucket == GlbNodeBucket.RIDER })
            }

            seenBodyVertices.add(lod0.bodyMesh.vertexCount)
        }

        // Ensure multiple styles actually generate distinct geometry topologies
        assertTrue("Expected distinct mesh vertex counts across 10 vehicle styles", seenBodyVertices.size >= 5)
    }

    private fun validateMeshIntegrity(label: String, mesh: CpuMeshData) {
        assertTrue("$label vertexCount must be positive & < 65000 (was ${mesh.vertexCount})", mesh.vertexCount in 4..64999)
        assertTrue("$label indexCount must be multiple of 3 > 0", mesh.indexCount > 0 && mesh.indexCount % 3 == 0)

        val v = mesh.vertices
        for (i in 0 until mesh.vertexCount) {
            val base = i * MeshBuilder.FLOATS_PER_VERTEX
            for (k in 0 until MeshBuilder.FLOATS_PER_VERTEX) {
                assertFalse("$label vertex $i float[$k] is NaN", v[base + k].isNaN())
                assertFalse("$label vertex $i float[$k] is Infinite", v[base + k].isInfinite())
            }
            val nx = v[base + 3]; val ny = v[base + 4]; val nz = v[base + 5]
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("$label vertex $i normal must be unit length (was $nLen)", abs(nLen - 1f) < 0.08f)
        }

        mesh.indices.forEach { rawIdx ->
            val idx = rawIdx.toInt() and 0xFFFF
            assertTrue("$label index $idx >= vertexCount ${mesh.vertexCount}", idx < mesh.vertexCount)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class GarageUnifiedTelemetryRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun testGarageShowsUnifiedPhysicsTelemetryAndSwitchesCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = GamePreferences(context)
        prefs.selectedVehicleId = "car_01"

        composeRule.setContent {
            MyApplicationTheme {
                GarageScreen(preferences = prefs, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("panel_vehicle_specs").assertIsDisplayed()
        composeRule.onNodeWithText("UNIFIED PHYSICS TELEMETRY").assertIsDisplayed()
        composeRule.onNodeWithText("0-100").assertIsDisplayed()
        composeRule.onNodeWithText("VMAX").assertIsDisplayed()
        composeRule.onNodeWithText("100-0").assertIsDisplayed()
        composeRule.onNodeWithText("NITRO").assertIsDisplayed()
        composeRule.onNodeWithTag("badge_vehicle_model_source").assertIsDisplayed()

        // Switch to Hypercar & verify equip works
        composeRule.onNodeWithTag("garage_vehicle_carousel").performScrollToNode(hasTestTag("vehicle_card_car_09"))
        composeRule.onNodeWithTag("vehicle_card_car_09").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_equip_vehicle").performClick()
        composeRule.waitForIdle()
        assertEquals("car_09", prefs.selectedVehicleId)

        // Switch to Bikes & equip Lightcycle
        composeRule.onNodeWithTag("tab_bikes").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("garage_vehicle_carousel").performScrollToNode(hasTestTag("vehicle_card_bike_10"))
        composeRule.onNodeWithTag("vehicle_card_bike_10").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_equip_vehicle").performClick()
        composeRule.waitForIdle()
        assertEquals("bike_10", prefs.selectedVehicleId)
    }

    @Test
    fun garageEquipsCarBikeAndBoatIndependentlyAndMigratesLegacySlot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("turbo_racer_prefs", Context.MODE_PRIVATE).edit().clear()
            .putString("selected_vehicle_id", "bike_04").commit()
        val prefs = GamePreferences(context)

        // Legacy single slot that held a bike migrates into the bike slot only.
        assertEquals("bike_04", prefs.selectedBikeId)
        assertEquals("car_01", prefs.selectedCarId)
        assertEquals("boat_01", prefs.selectedBoatId)

        composeRule.setContent {
            MyApplicationTheme {
                GarageScreen(preferences = prefs, initialTabBoat = true, onBack = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("garage_boat_carousel").assertIsDisplayed()
        composeRule.onNodeWithTag("garage_boat_carousel").performScrollToNode(hasTestTag("boat_card_boat_03"))
        composeRule.onNodeWithTag("boat_card_boat_03").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_equip_boat").performClick()
        composeRule.waitForIdle()
        assertEquals("boat_03", prefs.selectedBoatId)
        assertEquals("bike_04", prefs.selectedBikeId)
        assertEquals("car_01", prefs.selectedCarId)

        composeRule.onNodeWithTag("tab_bikes").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("garage_vehicle_carousel").performScrollToNode(hasTestTag("vehicle_card_bike_07"))
        composeRule.onNodeWithTag("vehicle_card_bike_07").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_equip_vehicle").performClick()
        composeRule.waitForIdle()
        assertEquals("bike_07", prefs.selectedBikeId)
        assertEquals("car_01", prefs.selectedCarId)

        composeRule.onNodeWithTag("tab_cars").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("garage_vehicle_carousel").performScrollToNode(hasTestTag("vehicle_card_car_05"))
        composeRule.onNodeWithTag("vehicle_card_car_05").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("btn_equip_vehicle").performClick()
        composeRule.waitForIdle()
        assertEquals("car_05", prefs.selectedCarId)
        assertEquals("bike_07", prefs.selectedBikeId)
        assertEquals("boat_03", prefs.selectedBoatId)
    }
}
