package com.example.engine.flight

import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.MeshBuilder
import com.example.model.FlightChallengeType
import com.example.model.FlightCourse
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class FlightGate(
    val index: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val radiusM: Float,
    val label: String,
    val isApproachGate: Boolean = false
)

data class CpuFlightWorld(
    val worldMesh: CpuMeshData,
    val ringMesh: CpuMeshData,
    val gates: List<FlightGate>
)

/**
 * Generates low-poly high-visibility 3D flight environments for all 6 Solo Flight challenge modes:
 * - Runway tarmac, centerlines, piano-key threshold markings, PAPI approach lights, ATC tower
 * - Coastal ocean, distant island mountains, or narrow redrock canyon walls
 * - Sequential sky rings & pylons tuned per FlightChallengeType
 */
object FlightWorldMeshBuilder {

    fun buildWorld(course: FlightCourse): CpuFlightWorld {
        val mb = MeshBuilder(4800, 9600)

        val tr = course.terrainColor.red
        val tg = course.terrainColor.green
        val tb = course.terrainColor.blue
        val t2r = course.terrainSecondaryColor.red
        val t2g = course.terrainSecondaryColor.green
        val t2b = course.terrainSecondaryColor.blue
        val ar = course.accentColor.red
        val ag = course.accentColor.green
        val ab = course.accentColor.blue

        // 1. Wide Horizon Sea / Ground Slab
        val seaHalf = 9000f
        val baseY = -0.35f
        val groundMat = 0.05f
        if (course.challengeType == FlightChallengeType.CANYON_FLIGHT) {
            mb.addBox(0f, baseY - 2f, 2200f, seaHalf, 2f, seaHalf, tr * 0.72f, tg * 0.72f, tb * 0.72f, groundMat)
        } else {
            // Deep sea
            mb.addBox(0f, baseY - 2.2f, 2200f, seaHalf, 2f, seaHalf, 0.04f, 0.22f, 0.44f, 0.35f)
            // Airfield island plateau
            mb.addBox(0f, -0.15f, course.runwayLengthM * 0.5f, course.runwayWidthM * 4.2f, 0.15f, course.runwayLengthM * 0.75f, tr, tg, tb, groundMat)
        }

        // 2. Airport Runway + Apron + Thresholds + Centerline + Edge Lights + ATC Tower
        val rwyLen = course.runwayLengthM
        val rwyHalfW = course.runwayWidthM * 0.5f
        // Main Asphalt Runway Slab
        mb.addBox(0f, -0.05f, rwyLen * 0.5f, rwyHalfW, 0.06f, rwyLen * 0.5f, 0.15f, 0.16f, 0.19f, 0.45f)
        // White Side Stripes
        mb.addBox(-rwyHalfW + 1.5f, 0.02f, rwyLen * 0.5f, 0.7f, 0.02f, rwyLen * 0.5f, 0.94f, 0.96f, 0.98f, 0.2f)
        mb.addBox(rwyHalfW - 1.5f, 0.02f, rwyLen * 0.5f, 0.7f, 0.02f, rwyLen * 0.5f, 0.94f, 0.96f, 0.98f, 0.2f)

        // Dashed Centerline
        var zMark = 40f
        while (zMark < rwyLen - 40f) {
            mb.addBox(0f, 0.03f, zMark, 0.75f, 0.02f, 12f, 0.96f, 0.97f, 0.98f, 0.35f)
            zMark += 48f
        }
        // Threshold Piano Keys (near z = 25m & far end)
        for (i in -3..3) {
            if (i == 0) continue
            val kx = i * (rwyHalfW * 0.22f)
            mb.addBox(kx, 0.03f, 22f, 1.3f, 0.02f, 10f, 0.96f, 0.97f, 0.98f, 0.35f)
            mb.addBox(kx, 0.03f, rwyLen - 22f, 1.3f, 0.02f, 10f, 0.96f, 0.97f, 0.98f, 0.35f)
        }
        // Touchdown Zone Target Stripes
        mb.addBox(-rwyHalfW * 0.42f, 0.03f, 260f, 2.2f, 0.02f, 22f, 0.96f, 0.97f, 0.98f, 0.35f)
        mb.addBox(rwyHalfW * 0.42f, 0.03f, 260f, 2.2f, 0.02f, 22f, 0.96f, 0.97f, 0.98f, 0.35f)

        // Glowing Edge & PAPI Approach Lights
        var lz = 0f
        while (lz <= rwyLen) {
            mb.addBox(-rwyHalfW - 1.2f, 0.55f, lz, 0.65f, 0.55f, 0.65f, 0.98f, 0.85f, 0.30f, 1.85f)
            mb.addBox(rwyHalfW + 1.2f, 0.55f, lz, 0.65f, 0.55f, 0.65f, 0.98f, 0.85f, 0.30f, 1.85f)
            lz += 90f
        }
        // Approach Lead-in Lights (-30m to -600m)
        for (k in 1..6) {
            val az = -k * 95f
            mb.addBox(0f, 0.8f, az, 1.4f, 0.7f, 1.4f, 0.22f, 0.95f, 0.45f, 1.85f)
            mb.addBox(-12f, 0.8f, az, 0.9f, 0.6f, 0.9f, ar, ag, ab, 1.85f)
            mb.addBox(12f, 0.8f, az, 0.9f, 0.6f, 0.9f, ar, ag, ab, 1.85f)
        }

        // Airport Apron, Hangar & ATC Control Tower
        val towerX = rwyHalfW + 85f
        val towerZ = rwyLen * 0.42f
        mb.addBox(towerX, 0.02f, towerZ, 54f, 0.05f, 140f, 0.22f, 0.24f, 0.28f, 0.40f)
        mb.addBox(towerX + 18f, 16f, towerZ, 9f, 16f, 9f, 0.78f, 0.82f, 0.88f, 0.45f) // ATC tower shaft
        mb.addBox(towerX + 18f, 35f, towerZ, 14f, 5f, 14f, 0.16f, 0.45f, 0.72f, 1.20f) // ATC cab glass
        mb.addBox(towerX + 20f, 11f, towerZ - 65f, 26f, 11f, 34f, 0.34f, 0.38f, 0.44f, 0.45f) // Hangar building

        // 3. Challenge-Specific Scenery (Canyon Walls, Mountains, Archipelago Peaks)
        when (course.challengeType) {
            FlightChallengeType.CANYON_FLIGHT -> {
                val canyonHalfW = 72f
                val stepZ = 180f
                var cz = -300f
                while (cz <= 6800f) {
                    val center = sin(cz * 0.0022f) * 145f
                    val wallH = 185f + sin(cz * 0.005f) * 35f
                    mb.addBox(center - canyonHalfW - 140f, wallH * 0.5f, cz, 140f, wallH * 0.5f, stepZ * 0.54f, tr, tg, tb, 0.12f)
                    mb.addBox(center + canyonHalfW + 140f, wallH * 0.5f, cz, 140f, wallH * 0.5f, stepZ * 0.54f, t2r, t2g, t2b, 0.12f)
                    cz += stepZ
                }
            }
            else -> {
                // Distant scenic coastal peaks & islands
                for (i in 0 until 24) {
                    val ang = i * (2f * PI.toFloat() / 24f)
                    val dist = 2600f + (i % 3) * 1150f
                    val px = cos(ang) * dist
                    val pz = rwyLen * 0.5f + sin(ang) * dist
                    val h = 210f + (i % 5) * 95f
                    val baseR = 260f + (i % 4) * 110f
                    mb.addPyramid(px, -2f, pz, baseR, h, tr, tg, tb, 0.10f)
                }
            }
        }

        // 4. Generate Gates / Pylons / Approach Targets
        val gates = buildGatesForCourse(course)
        // Add ground-anchored Air Race pylons if AIR_RACE
        if (course.challengeType == FlightChallengeType.AIR_RACE) {
            for (g in gates) {
                mb.addBox(g.x - g.radiusM * 1.15f, g.y * 0.5f, g.z, 3.2f, g.y * 0.5f, 3.2f, 0.96f, 0.25f, 0.20f, 0.65f)
                mb.addBox(g.x + g.radiusM * 1.15f, g.y * 0.5f, g.z, 3.2f, g.y * 0.5f, 3.2f, 0.96f, 0.25f, 0.20f, 0.65f)
            }
        }

        // 5. Unit Glowing Ring Mesh (radius = 1.0 in XY plane, scaled per gate at draw time)
        val ringBuilder = MeshBuilder(120, 240)
        val segs = 16
        val rIn = 0.88f
        val rOut = 1.0f
        val thickZ = 0.08f
        for (i in 0 until segs) {
            val a0 = i * (2f * PI.toFloat() / segs)
            val a1 = (i + 1) * (2f * PI.toFloat() / segs)
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            ringBuilder.addQuad(
                c0 * rIn, s0 * rIn, thickZ, 0f, 0f,
                c0 * rOut, s0 * rOut, thickZ, 1f, 0f,
                c1 * rOut, s1 * rOut, thickZ, 1f, 1f,
                c1 * rIn, s1 * rIn, thickZ, 0f, 1f,
                0f, 0f, 1f, 1f, 1f, 1f, 1.90f
            )
            ringBuilder.addQuad(
                c1 * rIn, s1 * rIn, -thickZ, 0f, 1f,
                c1 * rOut, s1 * rOut, -thickZ, 1f, 1f,
                c0 * rOut, s0 * rOut, -thickZ, 1f, 0f,
                c0 * rIn, s0 * rIn, -thickZ, 0f, 0f,
                0f, 0f, -1f, 0.95f, 0.95f, 0.95f, 1.90f
            )
        }

        return CpuFlightWorld(
            worldMesh = mb.build(),
            ringMesh = ringBuilder.build(),
            gates = gates
        )
    }

    private fun buildGatesForCourse(course: FlightCourse): List<FlightGate> {
        val list = ArrayList<FlightGate>(course.gateCount)
        when (course.challengeType) {
            FlightChallengeType.FREE_FLIGHT -> {
                for (i in 0 until course.gateCount) {
                    val z = 1400f + i * 680f
                    val x = sin(i * 0.7f) * 420f
                    val y = 180f + (i % 3) * 65f
                    list.add(FlightGate(i, x, y, z, radiusM = 46f, label = "SKY RING ${i + 1}"))
                }
            }
            FlightChallengeType.AEROBATIC_CHALLENGE -> {
                for (i in 0 until course.gateCount) {
                    val z = 850f + i * 540f
                    val x = sin(i * 0.85f) * 260f
                    val y = 220f + (i % 2) * 85f
                    list.add(FlightGate(i, x, y, z, radiusM = 42f, label = "STUNT GATE ${i + 1}"))
                }
            }
            FlightChallengeType.AIR_RACE -> {
                for (i in 0 until course.gateCount) {
                    val z = 820f + i * 520f
                    val x = sin(i * 0.95f) * 320f
                    val y = 95f + (i % 3) * 45f
                    list.add(FlightGate(i, x, y, z, radiusM = 38f, label = "PYLON ${i + 1}"))
                }
            }
            FlightChallengeType.CANYON_FLIGHT -> {
                for (i in 0 until course.gateCount) {
                    val z = 720f + i * 520f
                    val center = sin(z * 0.0022f) * 145f
                    val y = 78f + (i % 3) * 22f
                    list.add(FlightGate(i, center, y, z, radiusM = 34f, label = "GORGE ${i + 1}"))
                }
            }
            FlightChallengeType.AIRPORT_OPERATIONS -> {
                // Departure climb -> sweeping downwind/base circuit -> straight-in approach back onto Runway 09
                val rLen = course.runwayLengthM
                list.add(FlightGate(0, 0f, 110f, rLen + 520f, 52f, "DEPARTURE CLIMB"))
                list.add(FlightGate(1, 520f, 220f, rLen + 920f, 56f, "CROSSWIND TURN"))
                list.add(FlightGate(2, 920f, 260f, rLen * 0.45f, 58f, "DOWNWIND LEG"))
                list.add(FlightGate(3, 560f, 195f, -750f, 56f, "BASE TURN"))
                list.add(FlightGate(4, 0f, 125f, -920f, 54f, "FINAL GLIDESLOPE", isApproachGate = true))
                list.add(FlightGate(5, 0f, 48f, -320f, 48f, "SHORT FINAL — LAND RWY 09", isApproachGate = true))
            }
            FlightChallengeType.PRECISION_LANDING -> {
                // 5 straight-in ILS glideslope gates leading down onto runway threshold
                val zs = floatArrayOf(-1650f, -1240f, -860f, -500f, -180f)
                val ys = floatArrayOf(185f, 140f, 96f, 56f, 24f)
                for (i in zs.indices) {
                    list.add(FlightGate(i, 0f, ys[i], zs[i], radiusM = 40f - i * 2.5f, label = "GLIDESLOPE ${i + 1}", isApproachGate = true))
                }
            }
        }
        return list
    }
}
