package com.example.engine.boat

import android.opengl.GLES20
import android.opengl.Matrix
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.WorldProgram
import com.example.model.Boat
import com.example.model.BoatHullType

data class CpuBoatModel(
    val boatId: String,
    val hullMesh: CpuMeshData,
    val nozzleMesh: CpuMeshData,
    val boostFlameMesh: CpuMeshData,
    val showroomScale: Float,
    val nozzleAnchorZ: Float,
    val lengthM: Float,
    val beamWidthM: Float
)

class GpuBoatModel(
    val boatId: String,
    val showroomScale: Float,
    val nozzleAnchorZ: Float,
    val hullVbo: Int,
    val hullIbo: Int,
    val hullIndexCount: Int,
    val nozzleVbo: Int,
    val nozzleIbo: Int,
    val nozzleIndexCount: Int,
    val flameVbo: Int,
    val flameIbo: Int,
    val flameIndexCount: Int
) {
    fun release() {
        val ids = IntArray(6)
        var n = 0
        if (hullVbo != 0) ids[n++] = hullVbo
        if (hullIbo != 0) ids[n++] = hullIbo
        if (nozzleVbo != 0) ids[n++] = nozzleVbo
        if (nozzleIbo != 0) ids[n++] = nozzleIbo
        if (flameVbo != 0) ids[n++] = flameVbo
        if (flameIbo != 0) ids[n++] = flameIbo
        if (n > 0) GLES20.glDeleteBuffers(n, ids, 0)
    }
}

/**
 * Procedural 3D boat mesh sculptor for all 4 distinct hull classes:
 *  - SPEEDBOAT: V-hull speedboat with pointed bow, wraparound tinted windshield & twin stern drives
 *  - HYDROPLANE: Picklefork twin-sponson F1 tunnel hull with rear wing & turbine cowling
 *  - OFFSHORE: Long stepped ocean powerboat with full canopy cockpit & offshore radar arch
 *  - JET_BOAT: Compact wide-bow agility craft with open roll-bar & steerable rear jet thrust nozzle
 */
object BoatMeshBuilder {

    fun buildCpuModel(boat: Boat): CpuBoatModel {
        val hull = MeshBuilder(900, 1800)
        val nozzle = MeshBuilder(160, 320)
        val flame = MeshBuilder(120, 240)

        val hr = boat.hullColor.red
        val hg = boat.hullColor.green
        val hb = boat.hullColor.blue
        val dr = boat.deckColor.red
        val dg = boat.deckColor.green
        val db = boat.deckColor.blue
        val ar = boat.accentColor.red
        val ag = boat.accentColor.green
        val ab = boat.accentColor.blue

        val halfL = boat.hullLengthM * 0.5f
        val halfW = boat.beamWidthM * 0.5f
        val nozzleAnchorZ = -halfL + 0.15f

        when (boat.hullType) {
            BoatHullType.SPEEDBOAT -> buildSpeedboatHull(hull, halfL, halfW, hr, hg, hb, dr, dg, db, ar, ag, ab)
            BoatHullType.HYDROPLANE -> buildHydroplaneHull(hull, halfL, halfW, hr, hg, hb, dr, dg, db, ar, ag, ab)
            BoatHullType.OFFSHORE -> buildOffshoreHull(hull, halfL, halfW, hr, hg, hb, dr, dg, db, ar, ag, ab)
            BoatHullType.JET_BOAT -> buildJetBoatHull(hull, halfL, halfW, hr, hg, hb, dr, dg, db, ar, ag, ab)
        }

        // Rudder / Jet-drive steering unit built around local origin (0, 0, 0) and translated to nozzleAnchorZ
        nozzle.addBox(0f, 0.22f, -0.18f, 0.22f, 0.16f, 0.28f, 0.18f, 0.20f, 0.24f, 0.85f)
        nozzle.addBox(0f, -0.12f, -0.16f, 0.05f, 0.28f, 0.18f, 0.12f, 0.14f, 0.18f, 0.85f)
        if (boat.hullType == BoatHullType.HYDROPLANE || boat.hullType == BoatHullType.OFFSHORE) {
            nozzle.addBox(-0.34f, 0.22f, -0.20f, 0.16f, 0.14f, 0.26f, 0.18f, 0.20f, 0.24f, 0.85f)
            nozzle.addBox(0.34f, 0.22f, -0.20f, 0.16f, 0.14f, 0.26f, 0.18f, 0.20f, 0.24f, 0.85f)
        }

        // Emissive nitro water-jet exhaust plumes
        flame.addBox(0f, 0.24f, -0.58f, 0.13f, 0.11f, 0.36f, ar, ag, ab, 1.85f)
        if (boat.hullType != BoatHullType.JET_BOAT) {
            flame.addBox(-0.34f, 0.24f, -0.54f, 0.09f, 0.09f, 0.30f, ar, ag, ab, 1.85f)
            flame.addBox(0.34f, 0.24f, -0.54f, 0.09f, 0.09f, 0.30f, ar, ag, ab, 1.85f)
        }

        return CpuBoatModel(
            boatId = boat.id,
            hullMesh = hull.build(),
            nozzleMesh = nozzle.build(),
            boostFlameMesh = flame.build(),
            showroomScale = boat.showroomScale,
            nozzleAnchorZ = nozzleAnchorZ,
            lengthM = boat.hullLengthM,
            beamWidthM = boat.beamWidthM
        )
    }

    private fun buildVHullSection(
        mb: MeshBuilder,
        zBack: Float, zFront: Float,
        wBack: Float, wFront: Float,
        keelY: Float, chineY: Float, deckY: Float,
        hr: Float, hg: Float, hb: Float,
        dr: Float, dg: Float, db: Float
    ) {
        // Bottom port V (+X)
        mb.addQuad(
            0f, keelY, zBack, 0f, 0f,
            wBack, chineY, zBack, 1f, 0f,
            wFront, chineY, zFront, 1f, 1f,
            0f, keelY, zFront, 0f, 1f,
            0.55f, -0.82f, 0f, hr * 0.72f, hg * 0.72f, hb * 0.72f, 0.75f
        )
        // Bottom starboard V (-X)
        mb.addQuad(
            -wBack, chineY, zBack, 0f, 0f,
            0f, keelY, zBack, 1f, 0f,
            0f, keelY, zFront, 1f, 1f,
            -wFront, chineY, zFront, 0f, 1f,
            -0.55f, -0.82f, 0f, hr * 0.72f, hg * 0.72f, hb * 0.72f, 0.75f
        )
        // Port freeboard (+X)
        mb.addQuad(
            wBack, chineY, zBack, 0f, 0f,
            wBack * 0.96f, deckY, zBack, 0f, 1f,
            wFront * 0.96f, deckY, zFront, 1f, 1f,
            wFront, chineY, zFront, 1f, 0f,
            0.96f, 0.25f, 0.08f, hr, hg, hb, 0.88f
        )
        // Starboard freeboard (-X)
        mb.addQuad(
            -wBack * 0.96f, deckY, zBack, 0f, 1f,
            -wBack, chineY, zBack, 0f, 0f,
            -wFront, chineY, zFront, 1f, 0f,
            -wFront * 0.96f, deckY, zFront, 1f, 1f,
            -0.96f, 0.25f, 0.08f, hr, hg, hb, 0.88f
        )
        // Top deck
        mb.addQuad(
            -wBack * 0.96f, deckY, zBack, 0f, 0f,
            -wFront * 0.96f, deckY, zFront, 0f, 1f,
            wFront * 0.96f, deckY, zFront, 1f, 1f,
            wBack * 0.96f, deckY, zBack, 1f, 0f,
            0f, 1f, 0f, dr, dg, db, 0.86f
        )
    }

    private fun buildSpeedboatHull(
        mb: MeshBuilder, halfL: Float, halfW: Float,
        hr: Float, hg: Float, hb: Float,
        dr: Float, dg: Float, db: Float,
        ar: Float, ag: Float, ab: Float
    ) {
        // Stern body
        buildVHullSection(mb, -halfL, 0.2f * halfL, halfW, halfW * 0.96f, -0.35f, 0.22f, 0.76f, hr, hg, hb, dr, dg, db)
        // Mid tapering hull
        buildVHullSection(mb, 0.2f * halfL, 0.68f * halfL, halfW * 0.96f, halfW * 0.56f, -0.25f, 0.28f, 0.82f, hr, hg, hb, dr, dg, db)
        // Sharp pointed bow
        buildVHullSection(mb, 0.68f * halfL, halfL, halfW * 0.56f, 0.06f, 0.05f, 0.48f, 0.90f, hr, hg, hb, dr, dg, db)
        // Transom cap
        mb.addBox(0f, 0.36f, -halfL + 0.08f, halfW * 0.94f, 0.36f, 0.12f, hr * 0.85f, hg * 0.85f, hb * 0.85f, 0.8f)

        // Racing center stripe along deck
        mb.addBox(0f, 0.87f, 0.24f * halfL, 0.24f, 0.04f, halfL * 0.68f, ar, ag, ab, 0.92f)
        // Sleek tinted wraparound windshield & cockpit seats
        mb.addBox(0f, 1.02f, 0.15f * halfL, halfW * 0.64f, 0.22f, 0.42f, 0.06f, 0.11f, 0.18f, 0.95f)
        mb.addBox(-0.42f, 0.96f, -0.35f, 0.28f, 0.22f, 0.32f, 0.14f, 0.16f, 0.20f, 0.4f)
        mb.addBox(0.42f, 0.96f, -0.35f, 0.28f, 0.22f, 0.32f, 0.14f, 0.16f, 0.20f, 0.4f)
        // Rear sunpad spoiler & nav lights
        mb.addBox(0f, 1.08f, -halfL * 0.62f, halfW * 0.82f, 0.06f, 0.32f, hr, hg, hb, 0.9f)
        mb.addBox(halfW * 0.72f, 0.94f, 0.3f * halfL, 0.07f, 0.05f, 0.18f, 0.95f, 0.2f, 0.2f, 1.6f)
        mb.addBox(-halfW * 0.72f, 0.94f, 0.3f * halfL, 0.07f, 0.05f, 0.18f, 0.2f, 0.95f, 0.3f, 1.6f)
    }

    private fun buildHydroplaneHull(
        mb: MeshBuilder, halfL: Float, halfW: Float,
        hr: Float, hg: Float, hb: Float,
        dr: Float, dg: Float, db: Float,
        ar: Float, ag: Float, ab: Float
    ) {
        // Wide central tunnel wing deck
        mb.addBox(0f, 0.56f, -0.15f * halfL, halfW * 0.96f, 0.14f, halfL * 0.72f, dr, dg, db, 0.86f, topR = hr, topG = hg, topB = hb)
        // Twin front picklefork sponsons (+X port, -X starboard) extending to full bow
        val sponsonX = halfW * 0.72f
        val sponsonW = halfW * 0.28f
        mb.addBox(sponsonX, 0.26f, 0.18f * halfL, sponsonW, 0.34f, halfL * 0.78f, hr, hg, hb, 0.90f)
        mb.addBox(-sponsonX, 0.26f, 0.18f * halfL, sponsonW, 0.34f, halfL * 0.78f, hr, hg, hb, 0.90f)
        // Tapered sponson tips
        mb.addBox(sponsonX, 0.34f, halfL * 0.94f, sponsonW * 0.65f, 0.22f, 0.42f, ar, ag, ab, 0.92f)
        mb.addBox(-sponsonX, 0.34f, halfL * 0.94f, sponsonW * 0.65f, 0.22f, 0.42f, ar, ag, ab, 0.92f)
        // Front canard bridge between pickleforks
        mb.addBox(0f, 0.44f, halfL * 0.62f, halfW * 0.46f, 0.07f, 0.28f, ar, ag, ab, 0.9f)

        // Central fuselage spine + F1 bubble canopy
        mb.addBox(0f, 0.82f, -0.12f * halfL, 0.52f, 0.26f, halfL * 0.56f, hr, hg, hb, 0.92f)
        mb.addBox(0f, 1.12f, 0.10f * halfL, 0.38f, 0.22f, 0.92f, 0.06f, 0.12f, 0.20f, 0.96f)
        // Exposed turbine cowling behind cockpit
        mb.addBox(0f, 1.04f, -0.45f * halfL, 0.42f, 0.24f, 0.95f, dr, dg, db, 0.85f)
        // Tall F1 rear wing & vertical stabilizer
        mb.addBox(-halfW * 0.62f, 1.18f, -halfL + 0.52f, 0.06f, 0.52f, 0.36f, dr, dg, db, 0.85f)
        mb.addBox(halfW * 0.62f, 1.18f, -halfL + 0.52f, 0.06f, 0.52f, 0.36f, dr, dg, db, 0.85f)
        mb.addBox(0f, 1.68f, -halfL + 0.46f, halfW * 0.86f, 0.06f, 0.42f, ar, ag, ab, 0.94f)
        // Emissive trim accents
        mb.addBox(0f, 1.44f, -0.45f * halfL, 0.06f, 0.30f, 0.45f, ar, ag, ab, 1.45f)
    }

    private fun buildOffshoreHull(
        mb: MeshBuilder, halfL: Float, halfW: Float,
        hr: Float, hg: Float, hb: Float,
        dr: Float, dg: Float, db: Float,
        ar: Float, ag: Float, ab: Float
    ) {
        // Long wave-piercing deep-V hull
        buildVHullSection(mb, -halfL, 0.15f * halfL, halfW, halfW * 0.94f, -0.46f, 0.26f, 0.92f, hr, hg, hb, dr, dg, db)
        buildVHullSection(mb, 0.15f * halfL, 0.66f * halfL, halfW * 0.94f, halfW * 0.58f, -0.32f, 0.34f, 1.00f, hr, hg, hb, dr, dg, db)
        buildVHullSection(mb, 0.66f * halfL, halfL, halfW * 0.58f, 0.07f, 0.06f, 0.56f, 1.08f, hr, hg, hb, dr, dg, db)
        mb.addBox(0f, 0.42f, -halfL + 0.10f, halfW * 0.94f, 0.42f, 0.14f, hr * 0.88f, hg * 0.88f, hb * 0.88f, 0.85f)

        // Full aerodynamic offshore cockpit canopy + side sponsons
        mb.addBox(0f, 1.24f, -0.05f * halfL, halfW * 0.62f, 0.34f, halfL * 0.40f, dr, dg, db, 0.90f)
        mb.addBox(0f, 1.32f, 0.12f * halfL, halfW * 0.55f, 0.24f, halfL * 0.22f, 0.05f, 0.10f, 0.18f, 0.98f)
        // Twin deck intake scoops & racing livery stripes
        mb.addBox(-0.46f, 1.10f, -0.52f * halfL, 0.24f, 0.16f, 0.85f, ar, ag, ab, 0.9f)
        mb.addBox(0.46f, 1.10f, -0.52f * halfL, 0.24f, 0.16f, 0.85f, ar, ag, ab, 0.9f)
        mb.addBox(0f, 1.08f, 0.55f * halfL, 0.28f, 0.05f, halfL * 0.35f, ar, ag, ab, 0.92f)
        // Radar arch & glowing beacons
        mb.addBox(0f, 1.66f, -0.25f * halfL, halfW * 0.72f, 0.07f, 0.16f, ar, ag, ab, 0.88f)
        mb.addBox(0f, 1.76f, -0.25f * halfL, 0.22f, 0.06f, 0.08f, ar, ag, ab, 1.65f)
    }

    private fun buildJetBoatHull(
        mb: MeshBuilder, halfL: Float, halfW: Float,
        hr: Float, hg: Float, hb: Float,
        dr: Float, dg: Float, db: Float,
        ar: Float, ag: Float, ab: Float
    ) {
        // Compact wide agile sprint hull
        buildVHullSection(mb, -halfL, 0.25f * halfL, halfW, halfW * 0.98f, -0.28f, 0.22f, 0.74f, hr, hg, hb, dr, dg, db)
        buildVHullSection(mb, 0.25f * halfL, 0.74f * halfL, halfW * 0.98f, halfW * 0.68f, -0.18f, 0.28f, 0.80f, hr, hg, hb, dr, dg, db)
        buildVHullSection(mb, 0.74f * halfL, halfL, halfW * 0.68f, 0.14f, 0.08f, 0.44f, 0.84f, hr, hg, hb, dr, dg, db)
        mb.addBox(0f, 0.34f, -halfL + 0.08f, halfW * 0.96f, 0.34f, 0.12f, hr * 0.85f, hg * 0.85f, hb * 0.85f, 0.8f)

        // Open sprint helm + wakeboard/jet roll-cage arch
        mb.addBox(0f, 0.94f, 0.22f * halfL, halfW * 0.66f, 0.18f, 0.32f, 0.06f, 0.13f, 0.19f, 0.95f)
        mb.addBox(0f, 0.92f, -0.28f, 0.44f, 0.22f, 0.45f, ar, ag, ab, 0.85f)
        mb.addBox(-halfW * 0.74f, 1.15f, -0.18f * halfL, 0.06f, 0.42f, 0.08f, dr, dg, db, 0.9f)
        mb.addBox(halfW * 0.74f, 1.15f, -0.18f * halfL, 0.06f, 0.42f, 0.08f, dr, dg, db, 0.9f)
        mb.addBox(0f, 1.54f, -0.18f * halfL, halfW * 0.78f, 0.06f, 0.10f, ar, ag, ab, 1.35f)
        // Side accent graphics
        mb.addBox(halfW * 0.96f, 0.54f, 0.1f * halfL, 0.05f, 0.10f, halfL * 0.65f, ar, ag, ab, 1.25f)
        mb.addBox(-halfW * 0.96f, 0.54f, 0.1f * halfL, 0.05f, 0.10f, halfL * 0.65f, ar, ag, ab, 1.25f)
    }

    fun uploadToGpu(boat: Boat): GpuBoatModel {
        val cpu = buildCpuModel(boat)
        fun upload(mesh: CpuMeshData): IntArray {
            val ids = IntArray(2)
            GLES20.glGenBuffers(2, ids, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, mesh.vertices.size * 4, mesh.toVertexBuffer(), GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
            GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 2, mesh.toIndexBuffer(), GLES20.GL_STATIC_DRAW)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
            return ids
        }
        val h = upload(cpu.hullMesh)
        val n = upload(cpu.nozzleMesh)
        val f = upload(cpu.boostFlameMesh)
        return GpuBoatModel(
            boatId = boat.id,
            showroomScale = cpu.showroomScale,
            nozzleAnchorZ = cpu.nozzleAnchorZ,
            hullVbo = h[0], hullIbo = h[1], hullIndexCount = cpu.hullMesh.indexCount,
            nozzleVbo = n[0], nozzleIbo = n[1], nozzleIndexCount = cpu.nozzleMesh.indexCount,
            flameVbo = f[0], flameIbo = f[1], flameIndexCount = cpu.boostFlameMesh.indexCount
        )
    }
}

class BoatSceneDrawer {
    private val subModelMatrix = FloatArray(16)
    private val combinedNozzleMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    fun draw(
        wp: WorldProgram,
        gpuModel: GpuBoatModel,
        baseModelMatrix: FloatArray,
        viewProjMatrix: FloatArray,
        rudderAngle: Float,
        isBoosting: Boolean,
        alpha: Float = 1.0f
    ) {
        GLES20.glUniform1f(wp.uAlpha, alpha)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)

        // 1. Hull
        Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
        drawVbo(wp, gpuModel.hullVbo, gpuModel.hullIbo, gpuModel.hullIndexCount)

        // 2. Steerable Rudder / Jet-drive Nozzle
        Matrix.setIdentityM(subModelMatrix, 0)
        Matrix.translateM(subModelMatrix, 0, 0f, 0f, gpuModel.nozzleAnchorZ)
        Matrix.rotateM(subModelMatrix, 0, -rudderAngle * 26f, 0f, 1f, 0f)
        Matrix.multiplyMM(combinedNozzleMatrix, 0, baseModelMatrix, 0, subModelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, combinedNozzleMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, combinedNozzleMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
        drawVbo(wp, gpuModel.nozzleVbo, gpuModel.nozzleIbo, gpuModel.nozzleIndexCount)

        // 3. Boost / Hydro-jet Flame (drawn only during active boost)
        if (isBoosting) {
            GLES20.glUniform1f(wp.uEmissionScale, 2.2f)
            Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, combinedNozzleMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, combinedNozzleMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
            drawVbo(wp, gpuModel.flameVbo, gpuModel.flameIbo, gpuModel.flameIndexCount)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        }
    }

    private fun drawVbo(wp: WorldProgram, vbo: Int, ibo: Int, count: Int) {
        if (vbo == 0 || ibo == 0 || count <= 0) return
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        val stride = MeshBuilder.BYTES_PER_VERTEX
        GLES20.glEnableVertexAttribArray(wp.aPosition)
        GLES20.glVertexAttribPointer(wp.aPosition, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(wp.aNormal)
        GLES20.glVertexAttribPointer(wp.aNormal, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)
        GLES20.glEnableVertexAttribArray(wp.aTexCoord)
        GLES20.glVertexAttribPointer(wp.aTexCoord, 2, GLES20.GL_FLOAT, false, stride, 6 * 4)
        GLES20.glEnableVertexAttribArray(wp.aColor)
        GLES20.glVertexAttribPointer(wp.aColor, 4, GLES20.GL_FLOAT, false, stride, 8 * 4)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0)
        GLES20.glDisableVertexAttribArray(wp.aPosition)
        GLES20.glDisableVertexAttribArray(wp.aNormal)
        GLES20.glDisableVertexAttribArray(wp.aTexCoord)
        GLES20.glDisableVertexAttribArray(wp.aColor)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}
