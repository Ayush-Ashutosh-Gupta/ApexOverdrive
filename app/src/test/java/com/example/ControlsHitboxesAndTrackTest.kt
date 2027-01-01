package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.ControlShaping
import com.example.engine.PhysicsEngine
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.QualityProfile
import com.example.engine.gl.QualitySettings
import com.example.engine.gl.TrackMeshBuilder
import com.example.engine.gl.TrackSpline3D
import com.example.engine.gl.ThreadSafeRaceInput
import com.example.engine.gl.gltf.GlbParser
import com.example.engine.gl.gltf.VehicleManifest
import com.example.engine.gl.vehicle.VehicleAssetLoader
import com.example.engine.gl.vehicle.VehicleBounds
import com.example.engine.gl.vehicle.VehicleCollisionClass
import com.example.engine.gl.vehicle.VehicleLod
import com.example.model.AircraftCatalog
import com.example.model.BoatCatalog
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ControlsHitboxesAndTrackTest {

    // ---------------------------------------------------------------------
    // 1. Steering curve and input state
    // ---------------------------------------------------------------------

    @Test
    fun steeringCurveIsMonotonicSymmetricAndSpeedSensitive() {
        // Boundary, symmetry and NaN safety
        assertEquals(0f, ControlShaping.shapeAxis(0f), 1e-6f)
        assertEquals(0f, ControlShaping.shapeSteering(Float.NaN, 1f, 0.35f, 0.02f, 100f), 1e-6f)
        assertEquals(1f, ControlShaping.shapeSteering(1f, 1f, 0.35f, 0.02f, 0f), 1e-4f)
        assertEquals(-1f, ControlShaping.shapeSteering(-1f, 1f, 0.35f, 0.02f, 0f), 1e-4f)

        var prev = -1f
        for (i in -20..20) {
            val v = ControlShaping.shapeAxis(i / 20f, sensitivity = 1f, responseCurve = 0.35f, deadzone = 0.015f)
            assertTrue("Curve must be monotonic at $i (prev=$prev v=$v)", v >= prev - 1e-6f)
            prev = v
        }
        val pos = ControlShaping.shapeAxis(0.6f)
        val neg = ControlShaping.shapeAxis(-0.6f)
        assertEquals(pos, -neg, 1e-6f)

        // Speed sensitivity must fall strictly with speed and stay smooth
        val low = ControlShaping.speedSensitivityScale(40f)
        val mid = ControlShaping.speedSensitivityScale(160f)
        val high = ControlShaping.speedSensitivityScale(300f)
        assertTrue("Low speed scale should be near 1 (got $low)", low > 0.95f)
        assertTrue("Sensitivity must drop with speed ($low > $mid > $high)", low > mid && mid > high)
        assertTrue("High speed scale should stay positive and usable (got $high)", high in 0.5f..0.82f)

        // Same full input produces less shaped authority at high speed
        val shapedLow = ControlShaping.shapeSteering(0.5f, 1f, 0.35f, 0.01f, 60f)
        val shapedHigh = ControlShaping.shapeSteering(0.5f, 1f, 0.35f, 0.01f, 280f)
        assertTrue("High-speed steering must be calmer ($shapedHigh < $shapedLow)", shapedHigh < shapedLow)

        // Rack ramps smoothly (no single-frame jump) and calms down at speed
        var lowRack = 0f
        var highRack = 0f
        var prevLow = 0f
        var maxStep = 0f
        val dt = 1f / 60f
        repeat(20) {
            lowRack = ControlShaping.stepSteeringRack(lowRack, 1f, dt, speedKmh = 60f)
            maxStep = maxOf(maxStep, abs(lowRack - prevLow))
            prevLow = lowRack
            highRack = ControlShaping.stepSteeringRack(highRack, 1f, dt, speedKmh = 280f)
        }
        assertTrue("Rack turn-in must not snap in one frame (max step=$maxStep)", maxStep < 0.35f)
        assertTrue("Low-speed rack approaches lock ($lowRack)", lowRack > 0.85f)
        assertTrue("High-speed rack turn-in must be calmer than low speed ($highRack < $lowRack)", highRack < lowRack)

        // Counter-steer reverses faster than turn-in
        var reversing = 0.8f
        reversing = ControlShaping.stepSteeringRack(reversing, -1f, dt, speedKmh = 120f)
        assertTrue("Counter-steer must cross toward target immediately (got $reversing)", reversing < 0.55f)

        // Releasing returns to exact centre
        var centred = 0.7f
        repeat(30) { centred = ControlShaping.stepSteeringRack(centred, 0f, dt, speedKmh = 200f) }
        assertEquals(0f, centred, 1e-5f)
    }

    @Test
    fun gasAndBoostHeldTogetherStayIndependentWhenReleased() {
        val input = ThreadSafeRaceInput()

        input.setGasHeld(true)
        assertTrue(input.throttle)
        assertFalse(input.nitro)

        // Gas and boost pressed together
        input.setBoostHeld(true)
        assertTrue(input.throttle)
        assertTrue(input.nitro)

        // Releasing boost keeps gas held while the gas finger is still down
        input.setBoostHeld(false)
        assertFalse(input.nitro)
        assertTrue("Gas must stay held when boost is released", input.throttle)

        // Pressing boost again, then releasing gas keeps boost held
        input.setBoostHeld(true)
        input.setGasHeld(false)
        assertFalse(input.throttle)
        assertTrue("Boost must stay held when gas is released", input.nitro)

        // Brake does not clear gas or boost channels, and clearAll resets everything
        input.setGasHeld(true)
        input.setBrakeHeld(true)
        assertTrue(input.throttle && input.nitro && input.brake)
        input.clearAll()
        assertFalse(input.throttle || input.brake || input.nitro)
        assertFalse(input.steerLeft || input.steerRight || input.analogSteerActive)
        assertEquals(0f, input.analogSteer, 1e-6f)
    }

    // ---------------------------------------------------------------------
    // 2. Hitboxes and fair collision boxes
    // ---------------------------------------------------------------------

    @Test
    fun collisionBoundsMatchGlbMeshExtentsForAllVehicles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manifest = VehicleManifest.load(context)
        val assets = context.assets

        for (vehicle in VehicleCatalog.allVehicles) {
            val entry = manifest.getEntry(vehicle)
            val bytes = assets.open(entry.baseModelAsset).use { it.readBytes() }
            val parsed = GlbParser.parse(bytes, vehicle, entry)
            val model = VehicleAssetLoader.loadVehicle(context, vehicle, VehicleLod.LOD0)
            val box = model.collisionBounds

            val rawHalfW = (parsed.boundsMaxX - parsed.boundsMinX) * 0.5f
            val rawHalfL = (parsed.boundsMaxZ - parsed.boundsMinZ) * 0.5f
            val rawCx = (parsed.boundsMinX + parsed.boundsMaxX) * 0.5f
            val rawCz = (parsed.boundsMinZ + parsed.boundsMaxZ) * 0.5f

            // Box must contain every visible mesh vertex (no missed hits) and stay within 6 cm (no phantom hits)
            assertTrue("${vehicle.id} box minX misses mesh", box.minX <= parsed.boundsMinX + 0.001f)
            assertTrue("${vehicle.id} box maxX misses mesh", box.maxX >= parsed.boundsMaxX - 0.001f)
            assertTrue("${vehicle.id} box minZ misses mesh", box.minZ <= parsed.boundsMinZ + 0.001f)
            assertTrue("${vehicle.id} box maxZ misses mesh", box.maxZ >= parsed.boundsMaxZ - 0.001f)
            assertTrue("${vehicle.id} box minY misses mesh", box.minY <= parsed.boundsMinY + 0.001f)
            assertTrue("${vehicle.id} box maxY misses mesh", box.maxY >= parsed.boundsMaxY - 0.001f)
            assertTrue("${vehicle.id} box width too loose (${box.halfWidth} vs $rawHalfW)", box.halfWidth <= rawHalfW + 0.06f)
            assertTrue("${vehicle.id} box length too loose (${box.halfLength} vs $rawHalfL)", box.halfLength <= rawHalfL + 0.06f)

            // Centred on the real body
            assertEquals("${vehicle.id} box centre X", rawCx, box.centerX, 0.02f)
            assertEquals("${vehicle.id} box centre Z", rawCz, box.centerZ, 0.02f)

            // Class-appropriate dimensions
            val cls = VehicleBounds.collisionClassFor(vehicle.type)
            if (cls == VehicleCollisionClass.CAR) {
                assertTrue("${vehicle.id} car half width realistic (${box.halfWidth})", box.halfWidth in 0.90f..1.20f)
                assertTrue("${vehicle.id} car half length realistic (${box.halfLength})", box.halfLength in 2.20f..2.65f)
            } else {
                assertTrue("${vehicle.id} bike half width realistic (${box.halfWidth})", box.halfWidth in 0.30f..0.55f)
                assertTrue("${vehicle.id} bike half length realistic (${box.halfLength})", box.halfLength in 1.05f..1.35f)
            }
        }
    }

    @Test
    fun planeAndBoatCollisionBoxesMatchTheirRealDimensions() {
        val aircraft = AircraftCatalog.allAircraft.first()
        val planeBox = VehicleBounds.forAircraft(aircraft)
        assertEquals(aircraft.wingspanM * 0.5f, planeBox.halfWidth, 0.05f)
        assertEquals(aircraft.lengthM * 0.5f, planeBox.halfLength, 0.05f)

        val boat = BoatCatalog.boats.first()
        val boatBox = VehicleBounds.forBoat(boat)
        assertEquals(boat.beamWidthM * 0.5f, boatBox.halfWidth, 0.05f)
        assertEquals(boat.hullLengthM * 0.5f, boatBox.halfLength, 0.05f)

        // Degenerate / crazy extents stay bounded per class
        val car = VehicleBounds.fromGlbExtents(VehicleCollisionClass.CAR, -50f, 50f, 0f, 100f, -50f, 50f)
        assertTrue(car.halfWidth <= 1.32f && car.halfLength <= 3.0f)
        val bike = VehicleBounds.fromGlbExtents(VehicleCollisionClass.BIKE, -0.01f, 0.01f, 0f, 0.01f, -0.01f, 0.01f)
        assertTrue(bike.halfWidth >= 0.18f && bike.halfLength >= 0.70f)
    }

    @Test
    fun carBodyStopsAtBarrierFaceWithoutClippingOrLaunching() {
        val dt = 1f / 60f
        val spline = TrackSpline3D(TrackCatalog.tracks.first(), sampleCount = 300)
        for (vehicle in listOf(VehicleCatalog.cars.first(), VehicleCatalog.bikes.first())) {
            val engine = PhysicsEngine(vehicle, 80000f, spline).apply {
                setTrackProgressAndSyncPose(0f, 0f)
                speedKmh = 170f
            }
            val box = VehicleBounds.forVehicle(vehicle)
            assertEquals(box.halfWidth, engine.collisionBounds.halfWidth, 1e-4f)

            var maxOverlapWithWall = -Float.MAX_VALUE
            repeat(180) {
                engine.updateVehiclePhysics(dt, 1f, true, false, false, 0f)
                val sample = com.example.engine.gl.SplineSample()
                val u = ((engine.playerZ / engine.trackLength) % 1f + 1f) % 1f
                spline.sampleAtNormalized(u, sample)
                val kerbW = if (abs(sample.curvature) > 0.34f) 1.05f else 0.72f
                val wallFaceLat = sample.halfWidth + kerbW + 3.2f
                maxOverlapWithWall = maxOf(maxOverlapWithWall, abs(engine.lateralMeters) + box.halfWidth - wallFaceLat)
                assertTrue("Physics must stay finite", engine.worldX.isFinite() && engine.speedKmh.isFinite())
                assertTrue("Speed must stay in range (got ${engine.speedKmh})", engine.speedKmh in 0f..340f)
            }
            assertTrue(
                "Visible body must not clip past the barrier (${vehicle.id}, overlap=$maxOverlapWithWall)",
                maxOverlapWithWall <= 0.02f
            )
            assertTrue("Vehicle must not be launched backwards (${
                vehicle.id
            }, speed=${engine.speedKmh})", engine.speedKmh > 10f)
        }
    }

    // ---------------------------------------------------------------------
    // 3. Track placement, culling bounds and quality tiers
    // ---------------------------------------------------------------------

    @Test
    fun chunkBoundingSpheresContainAllEmittedEnvironmentGeometry() {
        val track = TrackCatalog.tracks[0]
        val spline = TrackSpline3D(track, sampleCount = 300)
        for (detail in 0..2) {
            val built = TrackMeshBuilder.buildTrackGeometry(spline, chunkCount = 12, detailLevel = detail)
            for (chunk in built.chunks) {
                assertChunkContains(chunk.environmentMesh, chunk.centerX, chunk.centerY, chunk.centerZ, chunk.boundingRadius, "env d=$detail chunk=${chunk.chunkIndex}")
                assertChunkContains(chunk.roadDeckMesh, chunk.centerX, chunk.centerY, chunk.centerZ, chunk.boundingRadius, "road d=$detail chunk=${chunk.chunkIndex}")
            }
        }
        val low = TrackMeshBuilder.buildTrackGeometry(spline, chunkCount = 12, detailLevel = 0).chunks.sumOf { it.environmentMesh.vertexCount }
        val high = TrackMeshBuilder.buildTrackGeometry(spline, chunkCount = 12, detailLevel = 2).chunks.sumOf { it.environmentMesh.vertexCount }
        assertTrue("Low detail must be lighter than high detail ($low vs $high)", low < high * 0.85f)
    }

    private fun assertChunkContains(mesh: CpuMeshData, cx: Float, cy: Float, cz: Float, radius: Float, label: String) {
        val v = mesh.vertices
        val limit = radius + 0.05f
        for (i in 0 until mesh.vertexCount) {
            val x = v[i * 12]
            val y = v[i * 12 + 1]
            val z = v[i * 12 + 2]
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz))
            assertTrue("$label vertex outside culling sphere (dist=$d > radius=$radius)", d <= limit)
        }
    }

    @Test
    fun detailTiersAreTiedToHardwareQualityProfile() {
        assertEquals(0, QualitySettings.forProfile(QualityProfile.PERFORMANCE).trackDetailLevel)
        assertEquals(1, QualitySettings.forProfile(QualityProfile.BALANCED).trackDetailLevel)
        assertEquals(2, QualitySettings.forProfile(QualityProfile.QUALITY).trackDetailLevel)
        assertTrue(QualitySettings.FOR_PERFORMANCE.maxChunkDrawDistMeters < QualitySettings.FOR_QUALITY.maxChunkDrawDistMeters)
        assertTrue(QualitySettings.FOR_PERFORMANCE.vehicleLod1DistMeters < QualitySettings.FOR_QUALITY.vehicleLod1DistMeters)
    }
}
