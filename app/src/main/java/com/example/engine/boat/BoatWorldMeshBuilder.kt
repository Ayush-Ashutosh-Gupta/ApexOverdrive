package com.example.engine.boat

import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.MeshBuilder
import com.example.model.BoatBridge
import com.example.model.BoatCourse
import com.example.model.BoatIsland
import com.example.model.OceanTheme
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class BoatBuoyAnchor(
    val x: Float,
    val z: Float,
    val isPort: Boolean
)

data class CpuBoatWorld(
    val staticWorldMesh: CpuMeshData,
    val portBuoyMesh: CpuMeshData,
    val starboardBuoyMesh: CpuMeshData,
    val activeGateMesh: CpuMeshData,
    val channelBuoys: List<BoatBuoyAnchor>
)

/**
 * Builds all static 3D Boat Racing environment geometry once at course load:
 *  - Tropical sandy atolls with palm/foliage crowns & coastal lighthouses
 *  - Offshore jagged basalt sea stacks
 *  - Harbour concrete quays, shipping containers, pier pilings & cranes
 *  - Overhead arch bridges over racing channels
 *  - Start/Finish arch banner gate
 *  - Reusable port/starboard buoy & active checkpoint beacon meshes
 */
object BoatWorldMeshBuilder {

    fun build(course: BoatCourse): CpuBoatWorld {
        val worldMb = MeshBuilder(6000, 12000)

        // 1. Islands, sea stacks & harbour docks
        for ((idx, isl) in course.islands.withIndex()) {
            when {
                isl.isHarbourDock -> buildHarbourDock(worldMb, isl, idx)
                isl.isRockyStack -> buildRockySeaStack(worldMb, isl, idx)
                else -> buildTropicalIsland(worldMb, isl, idx, course.theme)
            }
        }

        // 2. Bridges
        for (bridge in course.bridges) {
            buildBridge(worldMb, bridge)
        }

        // 3. Start / Finish Banner Gate across waypoint 0 -> waypoint 1 heading
        if (course.waypoints.size >= 2) {
            val wp0 = course.waypoints[0]
            val wp1 = course.waypoints[1]
            val heading = atan2(wp1.x - wp0.x, wp1.z - wp0.z)
            buildStartFinishArch(worldMb, wp0.x, wp0.z, heading, wp0.gateRadiusM * 0.9f)
        }

        // 4. Channel marker buoy coordinates along each course leg
        val buoys = mutableListOf<BoatBuoyAnchor>()
        val wps = course.waypoints
        for (i in wps.indices) {
            val a = wps[i]
            val b = wps[(i + 1) % wps.size]
            val dx = b.x - a.x
            val dz = b.z - a.z
            val h = atan2(dx, dz)
            val rightX = -cos(h)
            val rightZ = sin(h)
            val gateHalf = a.gateRadiusM * 0.85f
            // Port (red) and Starboard (green) gate marker buoys
            buoys.add(BoatBuoyAnchor(a.x - rightX * gateHalf, a.z - rightZ * gateHalf, isPort = true))
            buoys.add(BoatBuoyAnchor(a.x + rightX * gateHalf, a.z + rightZ * gateHalf, isPort = false))
            // Mid-leg guide buoys
            val mx = (a.x + b.x) * 0.5f
            val mz = (a.z + b.z) * 0.5f
            buoys.add(BoatBuoyAnchor(mx - rightX * (gateHalf * 1.15f), mz - rightZ * (gateHalf * 1.15f), isPort = true))
            buoys.add(BoatBuoyAnchor(mx + rightX * (gateHalf * 1.15f), mz + rightZ * (gateHalf * 1.15f), isPort = false))
        }

        // 5. Reusable individual buoy & active checkpoint beacon meshes
        val portMb = MeshBuilder(120, 240)
        buildBuoyMesh(portMb, isPort = true)
        val starMb = MeshBuilder(120, 240)
        buildBuoyMesh(starMb, isPort = false)
        val gateMb = MeshBuilder(240, 480)
        buildActiveCheckpointMesh(
            gateMb,
            r = course.accentColor.red,
            g = course.accentColor.green,
            b = course.accentColor.blue
        )

        return CpuBoatWorld(
            staticWorldMesh = worldMb.build(),
            portBuoyMesh = portMb.build(),
            starboardBuoyMesh = starMb.build(),
            activeGateMesh = gateMb.build(),
            channelBuoys = buoys
        )
    }

    private fun buildTropicalIsland(mb: MeshBuilder, isl: BoatIsland, seed: Int, theme: OceanTheme) {
        val r = isl.radiusM
        val h = isl.heightM
        // Submerged sandy reef skirt + golden beach ring
        addCylinder(mb, isl.x, -3.5f, isl.z, r * 1.06f, r * 0.84f, 6.2f, 14, 0.86f, 0.76f, 0.52f, 0.1f)
        // Lush grassy island plateau
        addCylinder(mb, isl.x, 2.7f, isl.z, r * 0.80f, r * 0.45f, h * 0.55f, 12, 0.16f, 0.52f, 0.24f, 0.1f)
        // Central volcanic hill peak
        mb.addPyramid(isl.x, 2.7f + h * 0.55f, isl.z, r * 0.42f, h * 0.65f, 0.22f, 0.48f, 0.22f, 0.05f)

        // Stylized palm clusters
        val rng = Random(seed * 37 + 11)
        val treeCount = if (theme == OceanTheme.TROPICAL) 6 else 3
        for (t in 0 until treeCount) {
            val angle = (t.toFloat() / treeCount) * (2f * PI.toFloat()) + rng.nextFloat() * 0.5f
            val dist = r * (0.42f + rng.nextFloat() * 0.24f)
            val tx = isl.x + cos(angle) * dist
            val tz = isl.z + sin(angle) * dist
            val baseY = 3.2f
            val trunkH = 7f + rng.nextFloat() * 4f
            mb.addBox(tx, baseY + trunkH * 0.5f, tz, 0.48f, trunkH * 0.5f, 0.48f, 0.44f, 0.28f, 0.16f, 0.05f)
            mb.addPyramid(tx, baseY + trunkH - 0.5f, tz, 3.8f, 2.2f, 0.10f, 0.58f, 0.20f, 0.15f)
            mb.addPyramid(tx, baseY + trunkH + 0.6f, tz, 2.6f, 2.0f, 0.14f, 0.68f, 0.24f, 0.15f)
        }

        if (isl.hasLighthouse) {
            addLighthouse(mb, isl.x, 2.7f + h * 0.55f, isl.z)
        }
    }

    private fun buildRockySeaStack(mb: MeshBuilder, isl: BoatIsland, seed: Int) {
        val r = isl.radiusM
        val h = isl.heightM
        addCylinder(mb, isl.x, -4.5f, isl.z, r * 1.05f, r * 0.78f, h * 0.45f, 10, 0.26f, 0.29f, 0.34f, 0.12f)
        mb.addPyramid(isl.x, -4.5f + h * 0.45f, isl.z, r * 0.72f, h * 0.72f, 0.34f, 0.37f, 0.42f, 0.10f)
        val rng = Random(seed * 53 + 7)
        val sideX = isl.x + (rng.nextFloat() - 0.5f) * r * 0.5f
        val sideZ = isl.z + (rng.nextFloat() - 0.5f) * r * 0.5f
        mb.addPyramid(sideX, -2.5f, sideZ, r * 0.45f, h * 0.65f, 0.28f, 0.31f, 0.36f, 0.10f)
        if (isl.hasLighthouse) {
            addLighthouse(mb, isl.x, -4.5f + h * 0.45f + h * 0.25f, isl.z)
        }
    }

    private fun buildHarbourDock(mb: MeshBuilder, isl: BoatIsland, seed: Int) {
        val hw = isl.halfWidthM
        val hl = isl.halfLengthM
        val topY = isl.heightM
        // Concrete quay deck down to -5m below ocean surface
        val centerY = (topY - 5.0f) * 0.5f
        val halfH = (topY + 5.0f) * 0.5f
        mb.addBox(isl.x, centerY, isl.z, hw, halfH, hl, 0.38f, 0.41f, 0.46f, 0.25f, topR = 0.52f, topG = 0.55f, topB = 0.60f)
        // Protective dark rubber dock bumper along waterline
        mb.addBox(isl.x, 0.45f, isl.z, hw + 0.55f, 0.85f, hl + 0.55f, 0.10f, 0.11f, 0.13f, 0.1f)

        // Shipping containers & harbour bollards for rich industrial skyline
        val rng = Random(seed * 91 + 3)
        val palette = arrayOf(
            floatArrayOf(0.86f, 0.18f, 0.18f),
            floatArrayOf(0.08f, 0.52f, 0.84f),
            floatArrayOf(0.92f, 0.62f, 0.08f),
            floatArrayOf(0.12f, 0.64f, 0.38f)
        )
        val count = ((hl / 28f).toInt()).coerceIn(1, 4)
        for (c in 0 until count) {
            val zOff = -hl * 0.55f + c * 28f
            val col = palette[(seed + c) % palette.size]
            val sideX = isl.x + (rng.nextFloat() - 0.5f) * hw * 0.65f
            mb.addBox(sideX, topY + 2.6f, isl.z + zOff, 4.5f, 2.6f, 9.5f, col[0], col[1], col[2], 0.4f)
            if (c % 2 == 0) {
                val col2 = palette[(seed + c + 1) % palette.size]
                mb.addBox(sideX, topY + 7.8f, isl.z + zOff, 4.4f, 2.6f, 9.4f, col2[0], col2[1], col2[2], 0.4f)
            }
        }

        // Amber harbour warning lights on dock corners
        mb.addBox(isl.x - hw + 1.5f, topY + 1.4f, isl.z - hl + 1.5f, 0.6f, 1.4f, 0.6f, 0.98f, 0.72f, 0.15f, 1.55f)
        mb.addBox(isl.x + hw - 1.5f, topY + 1.4f, isl.z + hl - 1.5f, 0.6f, 1.4f, 0.6f, 0.98f, 0.72f, 0.15f, 1.55f)

        if (isl.hasLighthouse) {
            addLighthouse(mb, isl.x, topY, isl.z)
        }
    }

    private fun buildBridge(mb: MeshBuilder, bridge: BoatBridge) {
        val rad = bridge.yawDeg * (PI.toFloat() / 180f)
        val rx = cos(rad); val rz = -sin(rad)
        val fx = sin(rad); val fz = cos(rad)
        val halfSpan = bridge.spanWidthM * 0.5f
        val deckY = bridge.clearanceY

        // Twin support piers flanking the channel
        mb.addOrientedBox(
            bridge.x - rx * halfSpan, deckY * 0.5f - 2f, bridge.z - rz * halfSpan,
            rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz,
            4.5f, deckY * 0.5f + 2f, 5.5f, 0.46f, 0.49f, 0.54f, 0.25f
        )
        mb.addOrientedBox(
            bridge.x + rx * halfSpan, deckY * 0.5f - 2f, bridge.z + rz * halfSpan,
            rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz,
            4.5f, deckY * 0.5f + 2f, 5.5f, 0.46f, 0.49f, 0.54f, 0.25f
        )
        // Main bridge roadway deck
        mb.addOrientedBox(
            bridge.x, deckY + 1.2f, bridge.z,
            rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz,
            halfSpan + 8f, 1.2f, 6.2f, 0.24f, 0.27f, 0.32f, 0.35f
        )
        // Overhead steel truss top beam + glowing amber bridge channel clearance markers
        mb.addOrientedBox(
            bridge.x, deckY + 8.5f, bridge.z,
            rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz,
            halfSpan, 0.85f, 1.8f, 0.86f, 0.30f, 0.14f, 0.65f
        )
        mb.addOrientedBox(
            bridge.x, deckY - 0.1f, bridge.z,
            rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz,
            10f, 0.35f, 6.4f, 0.15f, 0.96f, 0.45f, 1.75f
        )
    }

    private fun buildStartFinishArch(mb: MeshBuilder, cx: Float, cz: Float, headingRad: Float, halfWidth: Float) {
        val rx = -cos(headingRad); val rz = sin(headingRad)
        val fx = sin(headingRad); val fz = cos(headingRad)
        // Floating pontoon base + vertical towers
        mb.addOrientedBox(cx - rx * halfWidth, 4.5f, cz - rz * halfWidth, rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz, 1.4f, 6.5f, 2.2f, 0.92f, 0.12f, 0.16f, 0.75f)
        mb.addOrientedBox(cx + rx * halfWidth, 4.5f, cz + rz * halfWidth, rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz, 1.4f, 6.5f, 2.2f, 0.92f, 0.12f, 0.16f, 0.75f)
        // Overhead checkered banner beam
        mb.addOrientedBox(cx, 11.4f, cz, rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz, halfWidth + 1.6f, 1.2f, 1.6f, 0.12f, 0.14f, 0.18f, 0.65f)
        mb.addOrientedBox(cx, 11.4f, cz, rx, 0f, rz, 0f, 1f, 0f, fx, 0f, fz, halfWidth * 0.72f, 0.55f, 1.72f, 0.12f, 0.88f, 0.98f, 1.75f)
    }

    private fun addLighthouse(mb: MeshBuilder, x: Float, baseY: Float, z: Float) {
        addCylinder(mb, x, baseY, z, 3.4f, 2.6f, 9f, 10, 0.96f, 0.96f, 0.96f, 0.35f)
        addCylinder(mb, x, baseY + 9f, z, 2.6f, 2.0f, 6f, 10, 0.90f, 0.14f, 0.16f, 0.45f)
        addCylinder(mb, x, baseY + 15f, z, 2.0f, 1.7f, 4f, 10, 0.96f, 0.96f, 0.96f, 0.35f)
        mb.addBox(x, baseY + 20.5f, z, 1.6f, 1.6f, 1.6f, 1.0f, 0.88f, 0.28f, 1.85f)
        mb.addPyramid(x, baseY + 22.1f, z, 2.1f, 2.4f, 0.15f, 0.18f, 0.22f, 0.6f)
    }

    private fun buildBuoyMesh(mb: MeshBuilder, isPort: Boolean) {
        val r = if (isPort) 0.96f else 0.14f
        val g = if (isPort) 0.18f else 0.88f
        val b = if (isPort) 0.20f else 0.38f
        addCylinder(mb, 0f, -0.4f, 0f, 1.25f, 1.05f, 1.1f, 8, r, g, b, 0.65f)
        addCylinder(mb, 0f, 0.7f, 0f, 0.55f, 0.32f, 2.1f, 8, r, g, b, 0.70f)
        mb.addBox(0f, 3.05f, 0f, 0.36f, 0.36f, 0.36f, r, g, b, 1.85f)
    }

    private fun buildActiveCheckpointMesh(mb: MeshBuilder, r: Float, g: Float, b: Float) {
        // Vertical glowing ring / beacon pillars framing target gate
        mb.addBox(-0.98f, 0.45f, 0f, 0.06f, 0.55f, 0.06f, r, g, b, 1.95f)
        mb.addBox(0.98f, 0.45f, 0f, 0.06f, 0.55f, 0.06f, r, g, b, 1.95f)
        mb.addBox(0f, 0.98f, 0f, 1.02f, 0.06f, 0.06f, r, g, b, 1.95f)
    }

    private fun addCylinder(
        mb: MeshBuilder,
        cx: Float, baseY: Float, cz: Float,
        rBottom: Float, rTop: Float, height: Float,
        sides: Int,
        r: Float, g: Float, b: Float,
        matMode: Float
    ) {
        val topY = baseY + height
        val step = (2.0 * PI / sides).toFloat()
        for (i in 0 until sides) {
            val a0 = i * step
            val a1 = (i + 1) * step
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)
            val nx = cos((a0 + a1) * 0.5f)
            val nz = sin((a0 + a1) * 0.5f)
            mb.addQuad(
                cx + c0 * rBottom, baseY, cz + s0 * rBottom, 0f, 0f,
                cx + c1 * rBottom, baseY, cz + s1 * rBottom, 1f, 0f,
                cx + c1 * rTop, topY, cz + s1 * rTop, 1f, 1f,
                cx + c0 * rTop, topY, cz + s0 * rTop, 0f, 1f,
                nx, 0.15f, nz, r, g, b, matMode
            )
        }
        // Top cap
        val cIdx = mb.addVertex(cx, topY, cz, 0f, 1f, 0f, 0.5f, 0.5f, r, g, b, matMode)
        val base = mb.vertexCount
        for (i in 0..sides) {
            val a = i * step
            mb.addVertex(cx + cos(a) * rTop, topY, cz + sin(a) * rTop, 0f, 1f, 0f, 0.5f, 0.5f, r, g, b, matMode)
        }
        for (i in 0 until sides) {
            mb.addTriangle(cIdx, base + i + 1, base + i)
        }
    }
}
