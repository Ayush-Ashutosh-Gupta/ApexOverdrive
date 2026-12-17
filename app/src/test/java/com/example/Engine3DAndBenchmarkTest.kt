package com.example

import android.opengl.Matrix
import com.example.engine.PhysicsEngine
import com.example.engine.RacingGameWorld
import com.example.engine.gl.BuiltTrackGeometry
import com.example.engine.gl.ChaseCamera3D
import com.example.engine.gl.FrustumCuller
import com.example.engine.gl.ParticlePool3D
import com.example.engine.gl.RenderWorldSnapshot
import com.example.engine.gl.SplineSample
import com.example.engine.gl.TrackMeshBuilder
import com.example.engine.gl.TrackSpline3D
import com.example.engine.gl.VehicleMeshBuilder
import com.example.model.SurfaceType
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
class Engine3DAndBenchmarkTest {

    @Test
    fun testAll15TracksHaveDistinctValid3DSplinesAndChunkMeshes() {
        val lengths = HashSet<Int>()
        val elevationRanges = HashSet<Int>()
        val archetypes = HashSet<com.example.engine.gl.TrackArchetype>()
        val splines = ArrayList<TrackSpline3D>(15)
        var cwCount = 0
        var ccwCount = 0
        val sample = SplineSample()

        assertEquals(15, TrackCatalog.tracks.size)

        TrackCatalog.tracks.forEach { track ->
            val spline = TrackSpline3D(track, sampleCount = 600)
            splines.add(spline)
            assertTrue("Track ${track.id} length must be > 400m", spline.totalLengthMeters > 400f)

            // Verify closed-loop continuity between last sample and sample 0
            val last = spline.sampleCount - 1
            val dx = spline.posX[0] - spline.posX[last]
            val dy = spline.posY[0] - spline.posY[last]
            val dz = spline.posZ[0] - spline.posZ[last]
            val gap = sqrt(dx * dx + dy * dy + dz * dz)
            assertTrue(
                "Track ${track.id} loop closure gap should match segment step (was $gap, step=${spline.segmentStepMeters})",
                gap < spline.segmentStepMeters * 2.2f
            )

            // Check finite math across full spline and measure elevation range
            var minY = Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (i in 0 until spline.sampleCount) {
                val u = i.toFloat() / spline.sampleCount
                spline.sampleAtNormalized(u, sample)
                assertFalse("NaN position on ${track.id}", sample.posX.isNaN() || sample.posY.isNaN() || sample.posZ.isNaN())
                assertFalse("NaN tangent on ${track.id}", sample.tanX.isNaN() || sample.tanY.isNaN() || sample.tanZ.isNaN())
                assertTrue("Right vector must be unit length", abs(sqrt(sample.rightX * sample.rightX + sample.rightY * sample.rightY + sample.rightZ * sample.rightZ) - 1f) < 0.02f)
                assertTrue("Up vector must be unit length", abs(sqrt(sample.upX * sample.upX + sample.upY * sample.upY + sample.upZ * sample.upZ) - 1f) < 0.02f)
                if (sample.posY < minY) minY = sample.posY
                if (sample.posY > maxY) maxY = sample.posY
            }

            // Compute & validate Stage 1 TrackGeometryMetrics invariants
            val metrics = spline.computeMetrics()
            archetypes.add(metrics.archetype)
            if (metrics.isCounterClockwise) ccwCount++ else cwCount++
            assertEquals(
                "Track ${track.id} must have zero same-level self-intersections (clearance < 12m)",
                0,
                metrics.sameLevelSelfIntersections
            )
            assertTrue(
                "Track ${track.id} maxSlopeRatio too steep (${metrics.maxSlopeRatio})",
                metrics.maxSlopeRatio <= 0.42f
            )
            assertTrue(
                "Track ${track.id} maxBankingDeg exceeds 32 deg (${metrics.maxBankingDeg})",
                metrics.maxBankingDeg <= 32f
            )
            if (track.id == "track_04" || track.id == "track_15") {
                assertTrue(
                    "Figure-8 overpass ${track.id} must cross cleanly (crossovers=${metrics.crossoverCount}, clearance=${metrics.minCrossoverVerticalClearanceM}m)",
                    metrics.crossoverCount >= 1 && metrics.minCrossoverVerticalClearanceM >= 18f
                )
            }

            lengths.add((spline.totalLengthMeters / 25f).toInt())
            elevationRanges.add(((maxY - minY) / 3f).toInt())

            // Build full spatial-chunked 3D meshes and validate buffers & bounds
            val built = TrackMeshBuilder.buildTrackGeometry(spline, chunkCount = 12)
            assertEquals("Expected 12 chunks for ${track.id}", 12, built.chunks.size)

            built.chunks.forEach { chunk ->
                assertTrue("Chunk ${chunk.chunkIndex} on ${track.id} must have road vertices", chunk.roadDeckMesh.vertexCount > 0)
                assertTrue("Chunk ${chunk.chunkIndex} on ${track.id} road vertices < 65000", chunk.roadDeckMesh.vertexCount < 65000)
                assertTrue("Chunk ${chunk.chunkIndex} on ${track.id} env vertices < 65000", chunk.environmentMesh.vertexCount < 65000)
                assertTrue("Chunk ${chunk.chunkIndex} must have positive radius", chunk.boundingRadius > 10f)

                val roadVerts = chunk.roadDeckMesh.vertexCount
                chunk.roadDeckMesh.indices.forEach { idx ->
                    val uIdx = idx.toInt() and 0xFFFF
                    assertTrue("Road index $uIdx out of range ($roadVerts) on ${track.id}", uIdx < roadVerts)
                }

                val envVerts = chunk.environmentMesh.vertexCount
                chunk.environmentMesh.indices.forEach { idx ->
                    val uIdx = idx.toInt() and 0xFFFF
                    assertTrue("Env index $uIdx out of range ($envVerts) on ${track.id}", uIdx < envVerts)
                }
            }
        }

        // Verify pairwise normalized footprint separation (confirming zero duplicate track shapes)
        var minPairDist = Float.MAX_VALUE
        var minPairA = ""
        var minPairB = ""
        for (i in splines.indices) {
            for (j in i + 1 until splines.size) {
                val d = splines[i].normalizedFootprintDistance(splines[j])
                if (d < minPairDist) {
                    minPairDist = d
                    minPairA = splines[i].track.id
                    minPairB = splines[j].track.id
                }
            }
        }
        assertTrue(
            "Every pair of circuits should have distinct footprint shapes (min=$minPairDist between $minPairA and $minPairB)",
            minPairDist >= 0.025f
        )

        // Verify genuine diversity across the 15 tracks (not 15 clones)
        assertTrue("Expected >= 5 distinct track archetypes (got ${archetypes.size})", archetypes.size >= 5)
        assertTrue("Expected both CW ($cwCount) and CCW ($ccwCount) track layouts", cwCount >= 3 && ccwCount >= 3)
        assertTrue("Expected varied circuit lengths across 15 tracks (distinct buckets=${lengths.size})", lengths.size >= 8)
        assertTrue("Expected varied elevation profiles across 15 tracks (distinct buckets=${elevationRanges.size})", elevationRanges.size >= 6)
    }

    @Test
    fun testAll20VehiclesHaveValid3DMeshes() {
        assertEquals(20, VehicleCatalog.allVehicles.size)

        VehicleCatalog.allVehicles.forEach { vehicle ->
            val meshSet = VehicleMeshBuilder.buildForVehicle(vehicle)
            assertTrue("${vehicle.id} body must have vertices", meshSet.bodyMesh.vertexCount > 40)
            assertTrue("${vehicle.id} brake light bar must have vertices", meshSet.brakeLightMesh.vertexCount >= 4)
            assertTrue("${vehicle.id} wheel mesh must have vertices", meshSet.wheelMesh.vertexCount > 20)
            assertTrue("${vehicle.id} must have >= 2 wheel mounts", meshSet.wheelMounts.size >= 2)
            assertTrue("${vehicle.id} must have exhaust offsets", meshSet.exhaustOffsets.isNotEmpty())
            assertTrue("${vehicle.id} shadow bounds must be positive", meshSet.shadowHalfWidth > 0.3f && meshSet.shadowHalfLength > 0.8f)

            val bVerts = meshSet.bodyMesh.vertexCount
            meshSet.bodyMesh.indices.forEach { idx ->
                assertTrue("${vehicle.id} body index out of bounds", (idx.toInt() and 0xFFFF) < bVerts)
            }
        }
    }

    @Test
    fun testFrustumCullerAndChaseCamera3D() {
        val proj = FloatArray(16)
        val view = FloatArray(16)
        val vp = FloatArray(16)
        Matrix.perspectiveM(proj, 0, 60f, 1.77f, 0.5f, 400f)
        Matrix.setLookAtM(view, 0, 0f, 3f, 0f, 0f, 2f, 20f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        val culler = FrustumCuller()
        culler.extractPlanes(vp)

        assertTrue("Sphere ahead of camera should be visible", culler.isSphereVisible(0f, 2f, 35f, 5f))
        assertFalse("Sphere well behind camera should be culled", culler.isSphereVisible(0f, 2f, -45f, 5f))
        assertFalse("Sphere way off to the right should be culled", culler.isSphereVisible(200f, 2f, 20f, 5f))

        val track = TrackCatalog.tracks[1] // Alpine Peaks (elevated)
        val car = VehicleCatalog.cars[0]
        val world = RacingGameWorld(track, car)
        val snapshot = RenderWorldSnapshot()
        world.writeRenderSnapshot(snapshot, 0f)

        val camera = ChaseCamera3D()
        camera.reset(world.trackSpline, snapshot.trackLength, snapshot.playerZ, snapshot.playerX)
        repeat(90) {
            world.update(0.0166f, steerInput = 0.3f, throttleInput = true, brakeInput = false, nitroInput = true)
            world.writeRenderSnapshot(snapshot, 0.3f)
            camera.update(0.0166f, world.trackSpline, snapshot)
        }
        assertFalse("Camera coords must stay finite", camera.posX.isNaN() || camera.posY.isNaN() || camera.posZ.isNaN())
        assertTrue("Camera FOV should stay in realistic range", camera.fovDeg in 50f..85f)
    }

    @Test
    fun testSurfaceGripSlopeAndSuspensionPhysics() {
        val car = VehicleCatalog.cars.first()
        val dryPhysics = PhysicsEngine(car, 80000f)
        val icePhysics = PhysicsEngine(car, 80000f)

        // Accelerate both to 200 km/h and steer hard
        dryPhysics.speedKmh = 200f
        icePhysics.speedKmh = 200f

        repeat(30) {
            dryPhysics.updateVehiclePhysics(
                dt = 0.033f, steerInput = 0.9f, throttleInput = true, brakeInput = false,
                isNitroActive = false, currentCurve = 0.8f, maxBaseSpeedKmh = car.topSpeedKmh,
                currentSlope = -0.15f, currentBankRad = 0f, surfaceType = SurfaceType.DRY_ASPHALT
            )
            icePhysics.updateVehiclePhysics(
                dt = 0.033f, steerInput = 0.9f, throttleInput = true, brakeInput = false,
                isNitroActive = false, currentCurve = 0.8f, maxBaseSpeedKmh = car.topSpeedKmh,
                currentSlope = 0.25f, currentBankRad = 0f, surfaceType = SurfaceType.SNOW_ICE
            )
        }

        assertTrue(
            "Downhill dry asphalt should maintain higher speed than uphill snow/ice (${dryPhysics.speedKmh} vs ${icePhysics.speedKmh})",
            dryPhysics.speedKmh > icePhysics.speedKmh + 5f
        )

        // Driving onto kerb excites suspension bounce
        dryPhysics.playerX = 0.72f
        dryPhysics.playerZ = 10f
        dryPhysics.updateVehiclePhysics(
            dt = 0.033f, steerInput = 0f, throttleInput = true, brakeInput = false,
            isNitroActive = false, currentCurve = 0f, maxBaseSpeedKmh = car.topSpeedKmh,
            surfaceType = SurfaceType.DRY_ASPHALT
        )
        assertTrue("Kerb flag should engage near track edge", dryPhysics.isOnKerb)
        assertTrue("Suspension offset should react on kerb rumble", abs(dryPhysics.suspensionOffset) > 0f)
    }

    @Test
    fun testTrackRoadsideDetailLevelsReduceGeometryForLowEndDevices() {
        for (track in listOf(TrackCatalog.tracks[0], TrackCatalog.tracks[4])) {
            val world = RacingGameWorld(track, VehicleCatalog.cars[0])
            val low = TrackMeshBuilder.buildTrackGeometry(world.trackSpline, chunkCount = 12, detailLevel = 0)
            val mid = TrackMeshBuilder.buildTrackGeometry(world.trackSpline, chunkCount = 12, detailLevel = 1)
            val high = TrackMeshBuilder.buildTrackGeometry(world.trackSpline, chunkCount = 12, detailLevel = 2)
            fun envVerts(b: BuiltTrackGeometry) = b.chunks.sumOf { it.environmentMesh.vertexCount }
            val lowV = envVerts(low)
            val midV = envVerts(mid)
            val highV = envVerts(high)
            assertTrue("${track.id}: mid detail ($midV) must exceed low detail ($lowV)", midV > lowV)
            assertTrue("${track.id}: high detail ($highV) must exceed mid detail ($midV)", highV > midV)
            assertTrue("${track.id}: low detail ($lowV) must be < 85% of high detail ($highV)", lowV < highV * 0.85f)
            assertTrue("${track.id}: high-detail chunks must stay under 65k env vertices", high.chunks.all { it.environmentMesh.vertexCount < 65000 })
        }
    }

    @Test
    fun test60FpsLoopAndRenderPrepPerformanceBenchmark() {
        val track = TrackCatalog.tracks[4] // Pacific Coastline (Bridges + Tunnels + Elevations)
        val car = VehicleCatalog.cars[2]
        val world = RacingGameWorld(track, car)
        val snapshot = RenderWorldSnapshot()
        val camera = ChaseCamera3D()
        val culler = FrustumCuller()
        val particles = ParticlePool3D(180)
        val built = TrackMeshBuilder.buildTrackGeometry(world.trackSpline, chunkCount = 12)

        val proj = FloatArray(16)
        val view = FloatArray(16)
        val vp = FloatArray(16)

        world.writeRenderSnapshot(snapshot, 0f)
        camera.reset(world.trackSpline, snapshot.trackLength, snapshot.playerZ, snapshot.playerX)

        // Warmup 200 frames
        repeat(200) {
            world.update(0.0166f, 0.2f, throttleInput = true, brakeInput = false, nitroInput = false)
            world.writeRenderSnapshot(snapshot, 0.2f)
            camera.update(0.0166f, world.trackSpline, snapshot)
        }

        // Timed benchmark of 5,000 frames of full simulation + camera + culling + particle batching
        val frames = 5000
        val startNanos = System.nanoTime()
        var visibleChunkCounter = 0

        for (f in 0 until frames) {
            val steer = if ((f / 90) % 2 == 0) 0.45f else -0.35f
            val nitro = (f % 120) < 40
            world.update(0.0166f, steer, throttleInput = true, brakeInput = false, nitroInput = nitro)
            world.writeRenderSnapshot(snapshot, steer)
            camera.update(0.0166f, world.trackSpline, snapshot)

            Matrix.perspectiveM(proj, 0, camera.fovDeg, 1.77f, 0.45f, 520f)
            Matrix.setLookAtM(view, 0, camera.posX, camera.posY, camera.posZ, camera.targetX, camera.targetY, camera.targetZ, camera.upX, camera.upY, camera.upZ)
            Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
            culler.extractPlanes(vp)

            for (c in built.chunks.indices) {
                val ch = built.chunks[c]
                if (culler.isSphereVisible(ch.centerX, ch.centerY, ch.centerZ, ch.boundingRadius)) {
                    visibleChunkCounter++
                }
            }

            if (f % 2 == 0) {
                particles.spawn(snapshot.playerZ, 0.4f, snapshot.playerX, 0f, 1f, 0f, 0.4f, 0.4f, 0.9f, 0.9f, 0.95f, 0.6f)
            }
            particles.update(0.0166f)
            particles.beginFrame()
            particles.appendActiveParticles(camera.posX, camera.posY, camera.posZ)
        }

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000.0
        val avgFrameMs = elapsedMs / frames
        println("BENCHMARK: 5000 frames completed in %.2f ms (avg %.4f ms/frame, avg visible chunks=%.2f/12)".format(elapsedMs, avgFrameMs, visibleChunkCounter.toDouble() / frames))

        assertTrue("Expected fast simulation + CPU render prep (< 4.0 ms/frame, was $avgFrameMs ms)", avgFrameMs < 4.0)
        assertTrue("Frustum culling should leave only visible subset of chunks active", visibleChunkCounter > 0 && visibleChunkCounter < frames * 12)
    }
}
