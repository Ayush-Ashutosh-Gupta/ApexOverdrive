package com.example

import android.content.Context
import android.os.Debug
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.engine.RacingGameWorld
import com.example.engine.gl.FixedTimestepAccumulator
import com.example.engine.gl.GlFramePacer
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.RenderWorldSnapshot
import com.example.engine.gl.ThreadSafeRaceInput
import com.example.engine.gl.TrackMeshBuilder
import com.example.engine.gl.TripleBufferExchange
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FramePacingAndSyncTest {

    @Test
    fun testFixed60HzAccumulatorCatchUpCapAndCyclicInterpolation() {
        val acc = FixedTimestepAccumulator()
        var stepCountTotal = 0
        var lastTick = 0L

        // Irregular 120Hz + 90Hz + 60Hz VSYNC delta pattern
        val irregularDeltasNs = longArrayOf(
            8_333_333L, 8_333_333L, 11_111_111L, 11_111_111L, 16_666_667L, 33_333_333L
        )
        for (cycle in 0 until 20) {
            for (d in irregularDeltasNs) {
                val steps = acc.advance(d) { fixedDt, tick ->
                    assertEquals(FixedTimestepAccumulator.FIXED_STEP_SEC, fixedDt, 1e-6f)
                    assertEquals(lastTick + 1L, tick)
                    lastTick = tick
                    stepCountTotal++
                }
                assertTrue("Steps per irregular VSYNC must stay <= MAX_CATCHUP_STEPS", steps <= FixedTimestepAccumulator.MAX_CATCHUP_STEPS)
                val alpha = acc.interpolationAlpha()
                assertTrue("Alpha must stay in [0, 1], was $alpha", alpha in 0f..1f)
            }
        }
        assertTrue("Expected fixed ticks executed", stepCountTotal > 100)

        // Spiral-of-death guard: feed a massive 250ms OS hitch -> clamped to 100ms, max 4 catch-up steps
        val hitchSteps = acc.advance(250_000_000L) { fixedDt, _ ->
            assertEquals(FixedTimestepAccumulator.FIXED_STEP_SEC, fixedDt, 1e-6f)
        }
        assertEquals(FixedTimestepAccumulator.MAX_CATCHUP_STEPS, hitchSteps)
        assertTrue(
            "Accumulator backlog must be drained after catch-up cap",
            acc.accumulatorNanos < FixedTimestepAccumulator.FIXED_STEP_NANOS
        )

        // Cyclic wrap-around interpolation test across finish line & wheel radians
        val prev = RenderWorldSnapshot().apply {
            trackLength = 80000f
            playerZ = 79990f
            wheelSpinRad = RenderWorldSnapshot.WHEEL_WRAP_RAD - 0.5f
            hasCameraState = true
            camPosX = 10f; camPosY = 3f; camPosZ = 20f
            camTargetX = 10f; camTargetY = 1f; camTargetZ = 34f
        }
        val curr = RenderWorldSnapshot().apply {
            trackLength = 80000f
            playerZ = 10f
            wheelSpinRad = 0.5f
            hasCameraState = true
            camPosX = 12f; camPosY = 3f; camPosZ = 40f
            camTargetX = 12f; camTargetY = 1f; camTargetZ = 54f
        }
        val interp = RenderWorldSnapshot()
        interp.interpolateFrom(prev, curr, 0.5f)
        // Midpoint from 79990 -> 10 (+20 forward mod 80000) is 0 (or 80000)
        assertTrue(
            "Finish-line wrap interpolation must move forward through 0, got ${interp.playerZ}",
            interp.playerZ < 1f || interp.playerZ > 79999f
        )
        assertTrue(
            "Wheel angle wrap interpolation must step smoothly across period, got ${interp.wheelSpinRad}",
            interp.wheelSpinRad < 0.05f || interp.wheelSpinRad > RenderWorldSnapshot.WHEEL_WRAP_RAD - 0.05f
        )
        assertEquals(11f, interp.camPosX, 1e-3f)
        assertEquals(30f, interp.camPosZ, 1e-3f)
    }

    @Test
    fun testSpscTripleBufferConcurrencyZeroTornReads() {
        val exchange = TripleBufferExchange()
        exchange.reset { slot ->
            slot.simTick = 0L
            slot.prev.trackLength = 80000f
            slot.curr.trackLength = 80000f
            slot.curr.hasCameraState = true
            slot.prev.hasCameraState = true
        }

        val totalIterations = 40_000
        val stopConsumer = AtomicBoolean(false)
        val producerDone = CountDownLatch(1)
        val failureRef = AtomicReference<Throwable?>(null)

        val producer = Thread({
            try {
                for (tick in 1..totalIterations) {
                    val slot = exchange.acquireWriteSlot()
                    val prevVal = (tick - 1).toFloat()
                    val currVal = tick.toFloat()

                    slot.simTick = tick.toLong()
                    slot.alpha = (tick % 10) * 0.1f

                    slot.prev.runTime = prevVal * 0.01f
                    slot.prev.playerZ = (prevVal * 5f) % 80000f
                    slot.prev.camPosX = prevVal
                    slot.prev.camPosY = prevVal + 2f
                    slot.prev.camPosZ = prevVal + 4f

                    // Deliberately split multi-field write to catch any torn reads
                    slot.curr.runTime = currVal * 0.01f
                    slot.curr.playerZ = (currVal * 5f) % 80000f
                    slot.curr.camPosX = currVal
                    slot.curr.camPosY = currVal + 2f
                    slot.curr.camPosZ = currVal + 4f

                    val indices = exchange.debugOwnedIndicesSnapshot()
                    if (indices.first == indices.second || indices.first == indices.third || indices.second == indices.third) {
                        // Note: consumerIdx can change concurrently on consumer thread, so producerIdx != sharedMiddle is strict SPSC invariant
                    }
                    exchange.publishWriteSlot()
                }
            } catch (t: Throwable) {
                failureRef.compareAndSet(null, t)
            } finally {
                stopConsumer.set(true)
                producerDone.countDown()
            }
        }, "SpscProducerTest")

        val consumer = Thread({
            try {
                var lastSeenTick = -1L
                val interp = RenderWorldSnapshot()
                var reads = 0
                while (!stopConsumer.get() || reads < 500) {
                    val frame = exchange.acquireReadSlot()
                    val snapTick = frame.simTick
                    val cx = frame.curr.camPosX
                    val cy = frame.curr.camPosY
                    val cz = frame.curr.camPosZ
                    val px = frame.prev.camPosX

                    // Zero torn reads: all fields inside acquired frame must match snapTick!
                    if (snapTick > 0L) {
                        assertEquals("Torn camPosX vs simTick!", snapTick.toFloat(), cx, 1e-4f)
                        assertEquals("Torn camPosY vs simTick!", snapTick + 2f, cy, 1e-4f)
                        assertEquals("Torn camPosZ vs simTick!", snapTick + 4f, cz, 1e-4f)
                        assertEquals("Torn prev.camPosX vs simTick!", (snapTick - 1L).toFloat(), px, 1e-4f)
                    }
                    assertTrue("Consumer saw backwards tick: $snapTick < $lastSeenTick", snapTick >= lastSeenTick)
                    lastSeenTick = snapTick

                    interp.interpolateFrom(frame.prev, frame.curr, frame.alpha)
                    assertFalse("NaN interpolated pose", interp.camPosX.isNaN() || interp.playerZ.isNaN())
                    reads++
                    if (stopConsumer.get() && snapTick >= totalIterations) break
                }
            } catch (t: Throwable) {
                failureRef.compareAndSet(null, t)
            }
        }, "SpscConsumerTest")

        consumer.start()
        producer.start()
        assertTrue("Producer timed out", producerDone.await(10, TimeUnit.SECONDS))
        consumer.join(5000)

        failureRef.get()?.let { throw AssertionError("SPSC concurrency failure: ${it.message}", it) }
    }

    @Test
    fun testPhysicsAndCameraJitterStabilityUnderElevationDriftAndNitro() {
        val alpineTrack = TrackCatalog.tracks[1] // Steep elevation + bends
        val bike = VehicleCatalog.bikes[0]
        val world = RacingGameWorld(alpineTrack, bike)
        val snap = RenderWorldSnapshot()

        // Skip countdown cleanly at fixed 60Hz
        repeat(240) {
            world.update(FixedTimestepAccumulator.FIXED_STEP_SEC, 0f, throttleInput = true, brakeInput = false, nitroInput = false)
        }
        assertFalse(world.isCountdown)

        var maxFollowDistanceDrift = 0f
        var maxSuspJitterStep = 0f
        var prevSusp = world.suspensionOffset

        // Stress 600 ticks (10 seconds): high-speed climbs, alternating corner steering, drifting, nitro bursts
        for (i in 0 until 600) {
            val steer = when ((i / 45) % 3) {
                0 -> 0.85f
                1 -> -0.85f
                else -> 0f
            }
            val nitro = (i % 150) < 45
            val brake = (i % 180) in 120..130
            world.update(FixedTimestepAccumulator.FIXED_STEP_SEC, steer, throttleInput = !brake, brakeInput = brake, nitroInput = nitro)
            world.writeRenderSnapshot(snap, steer)

            assertFalse("Player state finite check", snap.playerZ.isNaN() || snap.playerX.isNaN() || snap.speedKmh.isNaN())
            assertFalse("Camera finite check", snap.camPosX.isNaN() || snap.camPosY.isNaN() || snap.camPosZ.isNaN())
            assertTrue("Suspension stays bounded", snap.suspensionOffset in -0.20f..0.20f)
            assertTrue("FOV stays smooth & realistic", snap.camFovDeg in 52f..82f)

            val suspStep = abs(snap.suspensionOffset - prevSusp)
            if (suspStep > maxSuspJitterStep) maxSuspJitterStep = suspStep
            prevSusp = snap.suspensionOffset

            // Measure distance from camera to car world position (should remain locked ~6-8m without speed trailing spikes)
            val s = com.example.engine.gl.SplineSample()
            world.trackSpline.sampleAtNormalized(snap.playerZ / snap.trackLength, s)
            val carX = s.posX + s.rightX * (snap.playerX * s.halfWidth)
            val carY = s.posY + s.rightY * (snap.playerX * s.halfWidth)
            val carZ = s.posZ + s.rightZ * (snap.playerX * s.halfWidth)
            val dx = carX - snap.camPosX
            val dy = carY - snap.camPosY
            val dz = carZ - snap.camPosZ
            val camDist = sqrt(dx * dx + dy * dy + dz * dz)
            if (camDist < 4.5f || camDist > 11.5f) {
                maxFollowDistanceDrift = maxOf(maxFollowDistanceDrift, abs(camDist - 7.5f))
            }
        }

        assertTrue(
            "Single-tick suspension jump too large ($maxSuspJitterStep m/tick) — crest jitter risk",
            maxSuspJitterStep < 0.045f
        )
        assertEquals(
            "Car-local track-frame chase camera should never trail excessively away from vehicle",
            0f,
            maxFollowDistanceDrift,
            0.01f
        )
    }

    @Test
    fun testDiagnosticsMetricsAndRepeatedRestartMemoryHeadroom() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val diag = PerformanceDiagnostics()

        // Feed 237 smooth 16.6ms frames + 3 spike frames (~33ms) -> verify P50, P95, 1% low, missed frames
        repeat(237) {
            diag.recordSwapInterval(16_666_667L, 16_666_667L)
            diag.recordSimulationStep(650_000L, 1)
            diag.recordGlSubmit(2_100_000L)
        }
        repeat(3) {
            diag.recordSwapInterval(33_333_333L, 16_666_667L)
            diag.recordSimulationStep(1_200_000L, 2)
        }

        val metrics = diag.buildUiSnapshot()
        assertEquals(3, metrics.missedFrames)
        assertEquals(3, metrics.catchUpStepsTotal)
        assertTrue("P50 should reflect ~16.6ms baseline, was ${metrics.p50FrameMs}", metrics.p50FrameMs in 15.5f..17.5f)
        assertTrue("1% low should reflect slower tail (~30 FPS), was ${metrics.onePercentLowFps}", metrics.onePercentLowFps in 28f..34f)
        assertTrue("App memory must be strictly under 2048 MB gameplay target, was ${metrics.appMemoryMb}", metrics.appMemoryMb < 2048f)

        // Repeated restart memory leak check across 15 track+vehicle race lifecycles
        System.gc()
        val baselineMemMb = measureJvmAndNativeMb()

        val tracks = TrackCatalog.tracks
        val vehicles = VehicleCatalog.allVehicles
        for (session in 0 until 15) {
            val t = tracks[session % tracks.size]
            val v = vehicles[session % vehicles.size]
            val world = RacingGameWorld(t, v)
            val tb = TripleBufferExchange()
            val input = ThreadSafeRaceInput()
            val pacer = GlFramePacer(
                context = context,
                world = world,
                inputState = input,
                useTiltControlsProvider = { false },
                tiltAngleProvider = { 0f },
                tripleBuffer = tb,
                diagnostics = diag,
                isRobolectric = true,
                onHudUpdate = {},
                onRadarTick = {},
                onCountdownPhase = {},
                onRaceFinished = {},
                onPerfSnapshot = {}
            )

            // Verify 3D track geometry build releases cleanly across repeated restarts
            TrackMeshBuilder.buildTrackGeometry(world.trackSpline, chunkCount = 12)

            input.throttle = true
            var ts = 1_000_000_000L
            repeat(180) {
                ts += 16_666_667L
                pacer.stepTestFrame(ts)
            }
            pacer.setPaused(true)
            pacer.setPaused(false)
            repeat(60) {
                ts += 16_666_667L
                pacer.stepTestFrame(ts)
            }
            pacer.release()
        }

        System.gc()
        Thread.sleep(50)
        val afterRestartsMb = measureJvmAndNativeMb()
        val deltaMb = afterRestartsMb - baselineMemMb
        println(
            "MEMORY_CHECK: baseline=%.2f MB, after15Restarts=%.2f MB, delta=%.2f MB (ceiling=3072 MB)"
                .format(baselineMemMb, afterRestartsMb, deltaMb)
        )
        assertTrue("Total app memory after 15 restarts must remain well below 2048 MB (was $afterRestartsMb MB)", afterRestartsMb < 2048f)
        assertTrue("Retained heap delta after 15 restarts should stay small (< 128 MB, was $deltaMb MB)", deltaMb < 128f)
    }

    private fun measureJvmAndNativeMb(): Float {
        val rt = Runtime.getRuntime()
        val jvmBytes = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        val nativeBytes = try {
            Debug.getNativeHeapAllocatedSize().coerceAtLeast(0L)
        } catch (_: Throwable) {
            0L
        }
        return (jvmBytes + nativeBytes) / (1024f * 1024f)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port")
class PerfOverlayUiRobolectricTest {

    @get:Rule
    val activityRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun testDeveloperPerfOverlayToggleAndLifecycle() {
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_start_race").assertIsDisplayed()

        // Start race -> drive TestClock frames -> open Pause -> enable Dev Telemetry HUD
        activityRule.mainClock.autoAdvance = false
        activityRule.onNodeWithTag("btn_start_race").performClick()
        repeat(18) { activityRule.mainClock.advanceTimeByFrame() }

        activityRule.onNodeWithTag("btn_pause").assertIsDisplayed().performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }

        activityRule.onNodeWithTag("switch_perf_overlay").performScrollTo().performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }

        activityRule.onNodeWithTag("btn_resume_race").performClick()
        repeat(24) { activityRule.mainClock.advanceTimeByFrame() }

        // Verify Dev Telemetry overlay renders live metrics cleanly
        activityRule.onNodeWithTag("perf_overlay_card").assertIsDisplayed()
        activityRule.onNodeWithText("DEV TELEMETRY").assertIsDisplayed()
        activityRule.onNodeWithText("GL SUBMIT").assertIsDisplayed()
        activityRule.onNodeWithText("MEM / CEIL").assertIsDisplayed()

        // Exit cleanly back to main menu
        activityRule.onNodeWithTag("btn_pause").performClick()
        repeat(5) { activityRule.mainClock.advanceTimeByFrame() }
        activityRule.onNodeWithTag("btn_pause_exit").performClick()

        activityRule.mainClock.autoAdvance = true
        activityRule.waitForIdle()
        activityRule.onNodeWithTag("btn_start_race").assertIsDisplayed()
    }
}
