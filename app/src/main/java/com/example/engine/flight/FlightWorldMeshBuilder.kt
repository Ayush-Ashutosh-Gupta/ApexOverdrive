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
            // Airfield island plateau with pale beach shelf
            mb.addBox(0f, -0.22f, course.runwayLengthM * 0.5f, course.runwayWidthM * 5.4f, 0.10f, course.runwayLengthM * 0.88f, 0.84f, 0.78f, 0.60f, 0.08f)
            mb.addBox(0f, -0.12f, course.runwayLengthM * 0.5f, course.runwayWidthM * 4.2f, 0.12f, course.runwayLengthM * 0.75f, tr, tg, tb, groundMat)
            // Rolling clifftops ringing the airfield, with pale rock caps
            for (i in 0 until 16) {
                val ang = i * (2f * PI.toFloat() / 16f) + 0.19f
                val dist = 520f + (i % 3) * 190f
                val hx = cos(ang) * dist
                val hz = course.runwayLengthM * 0.5f + sin(ang) * dist
                if (abs(hx) < course.runwayWidthM * 4.4f + 130f && hz > -140f && hz < course.runwayLengthM + 140f) continue
                val hr = 150f + (i % 4) * 55f
                val hh = 62f + (i % 3) * 28f
                val snowR = if (hh > 90f) 0.90f else tr * 0.80f
                val snowG = if (hh > 90f) 0.94f else tg * 0.86f
                val snowB = if (hh > 90f) 1.0f else tb * 0.84f
                // Smooth dome with altitude-graded rock-to-snow tint
                mb.addEllipsoid(hx, -hh * 0.30f, hz, hr, hh * 1.30f, hr, tr * 0.72f, tg * 0.76f, tb * 0.72f, 0.10f, 9, 5, 0f, 0f, 1f, 1f, snowR, snowG, snowB)
            }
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
            mb.addBox(0f, 0.03f, zMark, 0.22f, 0.02f, 9f, 0.76f, 0.78f, 0.82f, 0.25f)
            zMark += 30f
        }
        // Threshold Piano Keys (near z = 25m & far end)
        for (i in -3..3) {
            if (i == 0) continue
            val kx = i * (rwyHalfW * 0.22f)
            mb.addBox(kx, 0.03f, 22f, 0.45f, 0.02f, 8f, 0.80f, 0.82f, 0.86f, 0.25f)
            mb.addBox(kx, 0.03f, rwyLen - 22f, 0.45f, 0.02f, 8f, 0.80f, 0.82f, 0.86f, 0.25f)
        }
        // Touchdown Zone Target Stripes
        mb.addBox(-rwyHalfW * 0.42f, 0.03f, 260f, 1.5f, 0.02f, 18f, 0.78f, 0.80f, 0.84f, 0.25f)
        mb.addBox(rwyHalfW * 0.42f, 0.03f, 260f, 1.5f, 0.02f, 18f, 0.78f, 0.80f, 0.84f, 0.25f)

        // Edge Lights & PAPI Approach Lights
        var lz = 0f
        while (lz <= rwyLen) {
            mb.addBox(-rwyHalfW - 1.0f, 0.32f, lz, 0.28f, 0.30f, 0.28f, 0.90f, 0.74f, 0.36f, 1.10f)
            mb.addBox(rwyHalfW + 1.0f, 0.32f, lz, 0.28f, 0.30f, 0.28f, 0.90f, 0.74f, 0.36f, 1.10f)
            lz += 110f
        }
        // Approach Lead-in Lights (-95m to -475m)
        for (k in 1..5) {
            val az = -k * 95f
            mb.addBox(0f, 0.45f, az, 0.85f, 0.42f, 0.85f, 0.18f, 0.84f, 0.40f, 1.15f)
            mb.addBox(-11f, 0.42f, az, 0.50f, 0.36f, 0.50f, ar, ag, ab, 1.05f)
            mb.addBox(11f, 0.42f, az, 0.50f, 0.36f, 0.50f, ar, ag, ab, 1.05f)
        }

        // Airport Apron, Hangar & ATC Control Tower
        val towerX = rwyHalfW + 85f
        val towerZ = rwyLen * 0.42f
        mb.addBox(towerX, 0.02f, towerZ, 54f, 0.05f, 140f, 0.22f, 0.24f, 0.28f, 0.40f)
        mb.addBox(towerX + 18f, 16f, towerZ, 9f, 16f, 9f, 0.78f, 0.82f, 0.88f, 0.45f) // ATC tower shaft
        mb.addBox(towerX + 18f, 35f, towerZ, 14f, 5f, 14f, 0.16f, 0.45f, 0.72f, 1.20f) // ATC cab glass
        mb.addBox(towerX + 18f, 40.6f, towerZ, 15.5f, 0.9f, 15.5f, 0.52f, 0.56f, 0.62f, 0.35f) // ATC cab roof
        mb.addBox(towerX + 18f, 42.4f, towerZ, 1.1f, 1.0f, 1.1f, 0.92f, 0.26f, 0.22f, 1.15f) // ATC roof beacon
        mb.addBox(towerX + 20f, 11f, towerZ - 65f, 26f, 11f, 34f, 0.34f, 0.38f, 0.44f, 0.45f) // Hangar building
        mb.addBox(towerX + 20f, 22.8f, towerZ - 65f, 27.5f, 0.9f, 35.5f, 0.26f, 0.30f, 0.36f, 0.40f) // Hangar roof cap
        mb.addBox(towerX + 20f, 15.5f, towerZ - 65f + 34.4f, 22f, 4.5f, 0.5f, 0.22f, 0.52f, 0.78f, 1.15f) // Hangar glass front
        mb.addBox(towerX - 14f, 12f, towerZ - 30f, 0.6f, 10f, 3.2f, 0.30f, 0.34f, 0.40f, 0.40f) // Windsock pole

        // 3. Challenge-Specific Scenery (Canyon Walls, Mountains, Archipelago Peaks)
        when (course.challengeType) {
            FlightChallengeType.CANYON_FLIGHT -> {
                val canyonHalfW = 72f
                val stepZ = 170f
                var cz = -300f
                var ci = 0
                while (cz <= 6800f) {
                    val center = sin(cz * 0.0022f) * 145f
                    val wallH = 190f + sin(cz * 0.005f) * 35f
                    val stagger = if (ci % 2 == 0) 0f else 12f
                    for (side in intArrayOf(-1, 1)) {
                        val cr = if (side < 0) tr else t2r
                        val cg = if (side < 0) tg else t2g
                        val cb = if (side < 0) tb else t2b
                        // Three stepped sandstone terraces rising away from the gorge floor
                        val bx0 = center + side * (canyonHalfW + stagger)
                        mb.addBox(bx0 + side * 52f, wallH * 0.22f, cz, 52f, wallH * 0.22f, stepZ * 0.56f, cr * 0.72f, cg * 0.66f, cb * 0.64f, 0.12f)
                        mb.addBox(bx0 + side * 152f, wallH * 0.46f, cz, 62f, wallH * 0.46f, stepZ * 0.56f, cr * 0.90f, cg * 0.80f, cb * 0.76f, 0.12f)
                        mb.addBox(bx0 + side * 272f, wallH * 0.76f, cz, 78f, wallH * 0.76f, stepZ * 0.56f, cr * 1.06f, cg * 0.94f, cb * 0.86f, 0.12f)
                        mb.addBox(bx0 + side * 408f, wallH * 1.00f, cz, 82f, wallH * 1.00f, stepZ * 0.56f, cr * 0.94f, cg * 0.84f, cb * 0.78f, 0.12f)
                        // Redrock spire on the lower ledge
                        if (ci % 2 == 0) {
                            val sx = bx0 + side * (14f + (ci % 3) * 9f)
                            mb.addCone(sx, 0f, cz + 20f, 13f + (ci % 3) * 4f, 2.0f, 22f + (ci % 4) * 9f, 6, cr * 0.78f, cg * 0.66f, cb * 0.60f, 0.12f, 0f, 0f, 1f, 1f, cr * 1.02f, cg * 0.90f, cb * 0.82f)
                        }
                        // Loose boulders along the gorge floor edge
                        if (ci % 3 == 1) {
                            mb.addEllipsoid(bx0 - side * 6f, 2.0f, cz - 30f, 10f + (ci % 2) * 4f, 6.5f, 11f, cr * 0.68f, cg * 0.58f, cb * 0.54f, 0.10f, 7, 4)
                        }
                    }
                    cz += stepZ
                    ci++
                }
                // Distant flat-top mesas beyond the canyon rim
                for (mi in 0 until 10) {
                    val mz = 150f + mi * 680f
                    val mcx = sin(mz * 0.0022f) * 145f
                    val mSide = if (mi % 2 == 0) -1f else 1f
                    val mx = mcx + mSide * (760f + (mi % 3) * 240f)
                    val mh = 240f + (mi % 4) * 45f
                    val mw = 170f + (mi % 3) * 60f
                    mb.addBox(mx, mh * 0.42f, mz, mw, mh * 0.42f, mw * 1.2f, tr * 0.86f, tg * 0.70f, tb * 0.64f, 0.10f)
                    mb.addBox(mx, mh * 0.86f, mz, mw * 0.72f, mh * 0.10f, mw * 0.86f, tr * 0.98f, tg * 0.80f, tb * 0.72f, 0.10f)
                }
            }
            else -> {
                // Distant scenic coastal islands with layered volcanic silhouettes
                for (i in 0 until 16) {
                    val ang = i * (2f * PI.toFloat() / 16f) + 0.11f
                    val dist = 3000f + (i % 3) * 1250f
                    val px = cos(ang) * dist
                    val pz = rwyLen * 0.5f + sin(ang) * dist
                    val h = 230f + (i % 5) * 105f
                    val baseR = 300f + (i % 4) * 130f
                    val capR = if (h > 300f) 0.88f else tr * 0.68f
                    val capG = if (h > 300f) 0.92f else tg * 0.72f
                    val capB = if (h > 300f) 0.98f else tb * 0.74f
                    mb.addEllipsoid(px, h * 0.16f, pz, baseR, h * 0.84f, baseR, tr * 0.70f, tg * 0.76f, tb * 0.78f, 0.10f, 8, 4, 0f, 0f, 1f, 1f, capR, capG, capB)
                    // Lower shoulder ridge for a less regular profile
                    mb.addEllipsoid(px + baseR * 0.62f, h * 0.04f, pz + baseR * 0.34f, baseR * 0.62f, h * 0.42f, baseR * 0.62f, tr * 0.64f, tg * 0.70f, tb * 0.72f, 0.10f, 7, 3)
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
