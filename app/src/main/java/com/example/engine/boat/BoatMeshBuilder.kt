package com.example.engine.boat

import android.opengl.GLES20
import android.opengl.Matrix
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.WorldProgram
import com.example.engine.gl.vehicle.VehicleLod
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

    fun buildCpuModel(boat: Boat, lod: VehicleLod = VehicleLod.LOD0): CpuBoatModel {
        val detailed = lod == VehicleLod.LOD0
        val hull = MeshBuilder(if (detailed) 5200 else 900, if (detailed) 11000 else 1800)
        val nozzle = MeshBuilder(160, 320)
        val flame = MeshBuilder(120, 240)

        val ar = boat.accentColor.red
        val ag = boat.accentColor.green
        val ab = boat.accentColor.blue

        val halfL = boat.hullLengthM * 0.5f
        val halfW = boat.beamWidthM * 0.5f
        val nozzleAnchorZ = -halfL + 0.15f

        when (boat.hullType) {
            BoatHullType.SPEEDBOAT -> buildSpeedboat(hull, boat, halfL, halfW, detailed)
            BoatHullType.HYDROPLANE -> buildHydroplane(hull, boat, halfL, halfW, detailed)
            BoatHullType.OFFSHORE -> buildOffshore(hull, boat, halfL, halfW, detailed)
            BoatHullType.JET_BOAT -> buildJetBoat(hull, boat, halfL, halfW, detailed)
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

    // ---------------------------------------------------------------------------------------------
    // Geometry helpers
    // ---------------------------------------------------------------------------------------------

    private class C(val r: Float, val g: Float, val b: Float) {
        fun shade(f: Float) = C((r * f).coerceIn(0f, 1f), (g * f).coerceIn(0f, 1f), (b * f).coerceIn(0f, 1f))
    }

    private data class Sec(
        val z: Float,
        val halfW: Float,
        val chineY: Float,
        val keelY: Float,
        val deckY: Float,
        val deckW: Float = 0.9f,
        val cx: Float = 0f
    )

    private val DARK = C(0.07f, 0.08f, 0.11f)
    private val DASH = C(0.11f, 0.12f, 0.15f)
    private val GLASS = C(0.055f, 0.09f, 0.15f)
    private val CHROME = C(0.80f, 0.84f, 0.88f)
    private val STEEL = C(0.30f, 0.33f, 0.37f)
    private val CUSHION = C(0.90f, 0.91f, 0.93f)
    private val ENGINE = C(0.16f, 0.17f, 0.19f)
    private val CARBON = C(0.10f, 0.11f, 0.13f)
    private val RED_LIGHT = C(0.95f, 0.12f, 0.10f)
    private val GREEN_LIGHT = C(0.10f, 0.95f, 0.30f)
    private val WHITE_LIGHT = C(0.98f, 0.96f, 0.88f)

    private fun v(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    /** Adds a flat quad whose winding and normal face away from [ref]. */
    private fun emitQuad(
        mb: MeshBuilder,
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        ref: FloatArray, c: C, mat: Float
    ) {
        val ax = p1[0] - p0[0]; val ay = p1[1] - p0[1]; val az = p1[2] - p0[2]
        val bx = p2[0] - p0[0]; val by = p2[1] - p0[1]; val bz = p2[2] - p0[2]
        var nx = ay * bz - az * by
        var ny = az * bx - ax * bz
        var nz = ax * by - ay * bx
        val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-7f) return
        nx /= len; ny /= len; nz /= len
        val cx = (p0[0] + p1[0] + p2[0] + p3[0]) * 0.25f - ref[0]
        val cy = (p0[1] + p1[1] + p2[1] + p3[1]) * 0.25f - ref[1]
        val cz = (p0[2] + p1[2] + p2[2] + p3[2]) * 0.25f - ref[2]
        var q1 = p1
        var q3 = p3
        if (nx * cx + ny * cy + nz * cz < 0f) {
            q1 = p3; q3 = p1
            nx = -nx; ny = -ny; nz = -nz
        }
        mb.addQuad(
            p0[0], p0[1], p0[2], 0f, 0f,
            q1[0], q1[1], q1[2], 0f, 1f,
            p2[0], p2[1], p2[2], 1f, 1f,
            q3[0], q3[1], q3[2], 1f, 0f,
            nx, ny, nz, c.r, c.g, c.b, mat
        )
    }

    private fun emitTri(
        mb: MeshBuilder,
        p0: FloatArray, p1: FloatArray, p2: FloatArray,
        ref: FloatArray, c: C, mat: Float
    ) {
        val ax = p1[0] - p0[0]; val ay = p1[1] - p0[1]; val az = p1[2] - p0[2]
        val bx = p2[0] - p0[0]; val by = p2[1] - p0[1]; val bz = p2[2] - p0[2]
        var nx = ay * bz - az * by
        var ny = az * bx - ax * bz
        var nz = ax * by - ay * bx
        val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-7f) return
        nx /= len; ny /= len; nz /= len
        val cx = (p0[0] + p1[0] + p2[0]) / 3f - ref[0]
        val cy = (p0[1] + p1[1] + p2[1]) / 3f - ref[1]
        val cz = (p0[2] + p1[2] + p2[2]) / 3f - ref[2]
        var q1 = p1
        if (nx * cx + ny * cy + nz * cz < 0f) {
            q1 = p2
            nx = -nx; ny = -ny; nz = -nz
        }
        val i0 = mb.addVertex(p0[0], p0[1], p0[2], nx, ny, nz, 0f, 0f, c.r, c.g, c.b, mat)
        val i1 = mb.addVertex(q1[0], q1[1], q1[2], nx, ny, nz, 0f, 1f, c.r, c.g, c.b, mat)
        val i2 = mb.addVertex(p2[0], p2[1], p2[2], nx, ny, nz, 1f, 1f, c.r, c.g, c.b, mat)
        mb.addTriangle(i0, i1, i2)
    }

    /** Adds a box beam from A to B with half-width [halfW] (side) and half-height [halfH] (up). */
    private fun beam(
        mb: MeshBuilder,
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        halfW: Float, halfH: Float,
        c: C, mat: Float
    ) {
        val dx = bx - ax; val dy = by - ay; val dz = bz - az
        val dl = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
        if (dl < 1e-4f) return
        val ux = dx / dl; val uy = dy / dl; val uz = dz / dl
        var hx = 0f; var hy = 1f; var hz = 0f
        if (kotlin.math.abs(uy) > 0.92f) { hx = 0f; hy = 0f; hz = 1f }
        var sx = hy * uz - hz * uy; var sy = hz * ux - hx * uz; var sz = hx * uy - hy * ux
        val sl = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-5f)
        sx /= sl; sy /= sl; sz /= sl
        val tx = uy * sz - uz * sy
        val ty = uz * sx - ux * sz
        val tz = ux * sy - uy * sx
        val pts = Array(8) { i ->
            val end = i shr 2
            val sw = if ((i and 1) == 0) -1f else 1f
            val th = if ((i and 2) == 0) -1f else 1f
            val px = if (end == 0) ax else bx
            val py = if (end == 0) ay else by
            val pz = if (end == 0) az else bz
            v(
                px + sx * sw * halfW + tx * th * halfH,
                py + sy * sw * halfW + ty * th * halfH,
                pz + sz * sw * halfW + tz * th * halfH
            )
        }
        val ref = v((ax + bx) * 0.5f, (ay + by) * 0.5f, (az + bz) * 0.5f)
        emitQuad(mb, pts[0], pts[1], pts[3], pts[2], ref, c, mat)
        emitQuad(mb, pts[4], pts[5], pts[7], pts[6], ref, c, mat)
        emitQuad(mb, pts[0], pts[2], pts[6], pts[4], ref, c.shade(0.92f), mat)
        emitQuad(mb, pts[1], pts[5], pts[7], pts[3], ref, c.shade(0.92f), mat)
        emitQuad(mb, pts[0], pts[4], pts[5], pts[1], ref, c.shade(0.96f), mat)
        emitQuad(mb, pts[2], pts[3], pts[7], pts[6], ref, c.shade(1.0f), mat)
    }

    /** Adds a capped cylinder centered at (cx, cy, cz) along axis (ax, ay, az). */
    private fun cyl(
        mb: MeshBuilder,
        cx: Float, cy: Float, cz: Float,
        ax: Float, ay: Float, az: Float,
        radius: Float, halfLen: Float, sides: Int,
        c: C, mat: Float
    ) {
        val al = kotlin.math.sqrt(ax * ax + ay * ay + az * az).coerceAtLeast(1e-5f)
        val ux = ax / al; val uy = ay / al; val uz = az / al
        var hx = 0f; var hy = 1f; var hz = 0f
        if (kotlin.math.abs(uy) > 0.92f) { hx = 0f; hy = 0f; hz = 1f }
        var sx = hy * uz - hz * uy; var sy = hz * ux - hx * uz; var sz = hx * uy - hy * ux
        val sl = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-5f)
        sx /= sl; sy /= sl; sz /= sl
        val tx = uy * sz - uz * sy
        val ty = uz * sx - ux * sz
        val tz = ux * sy - uy * sx
        val ref = v(cx, cy, cz)
        val n = sides.coerceAtLeast(3)
        val r0 = Array(n) { i ->
            val a = (i.toFloat() / n) * 6.2831853f
            val ca = kotlin.math.cos(a) * radius
            val sa = kotlin.math.sin(a) * radius
            v(cx - ux * halfLen + sx * ca + tx * sa, cy - uy * halfLen + sy * ca + ty * sa, cz - uz * halfLen + sz * ca + tz * sa)
        }
        val r1 = Array(n) { i ->
            val a = (i.toFloat() / n) * 6.2831853f
            val ca = kotlin.math.cos(a) * radius
            val sa = kotlin.math.sin(a) * radius
            v(cx + ux * halfLen + sx * ca + tx * sa, cy + uy * halfLen + sy * ca + ty * sa, cz + uz * halfLen + sz * ca + tz * sa)
        }
        val c0 = v(cx - ux * halfLen, cy - uy * halfLen, cz - uz * halfLen)
        val c1 = v(cx + ux * halfLen, cy + uy * halfLen, cz + uz * halfLen)
        for (i in 0 until n) {
            val j = (i + 1) % n
            emitQuad(mb, r0[i], r1[i], r1[j], r0[j], ref, c, mat)
            emitTri(mb, r0[i], r0[j], c0, ref, c.shade(0.82f), mat)
            emitTri(mb, r1[i], r1[j], c1, ref, c.shade(0.94f), mat)
        }
    }

    /** Lofts a hard-chine hull from stern (first station) to bow (last station). */
    private fun hullLoft(
        mb: MeshBuilder,
        st: List<Sec>,
        hullC: C, bottomC: C, deckC: C,
        mat: Float, crown: Float = 0.05f
    ) {
        for (i in 0 until st.size - 1) {
            val a = st[i]; val b = st[i + 1]
            val mz = (a.z + b.z) * 0.5f
            val ref = v((a.cx + b.cx) * 0.5f, (a.chineY + a.deckY) * 0.5f, mz)
            for (side in -1..1 step 2) {
                val s = side.toFloat()
                val ka = v(a.cx, a.keelY, a.z); val kb = v(b.cx, b.keelY, b.z)
                val ca = v(a.cx + s * a.halfW, a.chineY, a.z); val cb = v(b.cx + s * b.halfW, b.chineY, b.z)
                val ha = v(a.cx + s * a.halfW * a.deckW, a.deckY, a.z); val hb = v(b.cx + s * b.halfW * b.deckW, b.deckY, b.z)
                val cra = v(a.cx, a.deckY + crown, a.z); val crb = v(b.cx, b.deckY + crown, b.z)
                emitQuad(mb, ka, ca, cb, kb, ref, bottomC, 0.72f)
                emitQuad(mb, ca, cb, hb, ha, ref, hullC, mat)
                emitQuad(mb, ha, hb, crb, cra, ref, deckC, 0.82f)
            }
        }
        val a = st[0]
        val ref = v(a.cx, a.keelY + 0.15f, a.z + 0.5f)
        val keel = v(a.cx, a.keelY, a.z)
        val cp = v(a.cx + a.halfW, a.chineY, a.z); val cm = v(a.cx - a.halfW, a.chineY, a.z)
        val hp = v(a.cx + a.halfW * a.deckW, a.deckY, a.z); val hm = v(a.cx - a.halfW * a.deckW, a.deckY, a.z)
        val cr = v(a.cx, a.deckY + crown, a.z)
        val tc = hullC.shade(0.9f)
        emitQuad(mb, keel, cp, hp, cr, ref, tc, mat)
        emitQuad(mb, keel, cr, hm, cm, ref, tc, mat)
    }

    /** Adds a colored band on the hull sides between sheer fractions [f0]..[f1] (0 = chine, 1 = sheer). */
    private fun hullBand(mb: MeshBuilder, st: List<Sec>, f0: Float, f1: Float, c: C, mat: Float) {
        for (i in 0 until st.size - 1) {
            val a = st[i]; val b = st[i + 1]
            val ref = v((a.cx + b.cx) * 0.5f, (a.chineY + a.deckY) * 0.5f, (a.z + b.z) * 0.5f)
            for (side in -1..1 step 2) {
                val s = side.toFloat()
                fun pt(sec: Sec, f: Float): FloatArray {
                    val x = sec.cx + s * ((sec.halfW * (1f - f) + sec.halfW * sec.deckW * f) + 0.02f)
                    val y = sec.chineY * (1f - f) + sec.deckY * f
                    return v(x, y, sec.z)
                }
                emitQuad(mb, pt(a, f0), pt(b, f0), pt(b, f1), pt(a, f1), ref, c, mat)
            }
        }
    }

    private fun sub(st: List<Sec>): List<Sec> =
        st.filterIndexed { i, _ -> i % 2 == 0 || i == st.lastIndex }

    private fun hullAt(st: List<Sec>, z: Float): Sec {
        if (z <= st.first().z) return st.first()
        if (z >= st.last().z) return st.last()
        for (i in 0 until st.size - 1) {
            val a = st[i]; val b = st[i + 1]
            if (z >= a.z && z <= b.z) {
                val t = (z - a.z) / (b.z - a.z)
                return Sec(
                    z,
                    a.halfW + (b.halfW - a.halfW) * t,
                    a.chineY + (b.chineY - a.chineY) * t,
                    a.keelY + (b.keelY - a.keelY) * t,
                    a.deckY + (b.deckY - a.deckY) * t,
                    a.deckW + (b.deckW - a.deckW) * t,
                    a.cx + (b.cx - a.cx) * t
                )
            }
        }
        return st.last()
    }

    /** Adds a stainless rail that follows the sheer line from [zStart] to [zEnd], raised by [lift]. */
    private fun sheerRail(
        mb: MeshBuilder, st: List<Sec>, zStart: Float, zEnd: Float,
        lift: Float, inset: Float, detailed: Boolean,
        c: C, mat: Float, postColor: C
    ) {
        val n = if (detailed) 4 else 1
        for (side in -1..1 step 2) {
            val s = side.toFloat()
            var prevX = 0f; var prevY = 0f; var prevZ = 0f
            for (i in 0..n) {
                val z = zStart + (zEnd - zStart) * i / n
                val sec = hullAt(st, z)
                val px = sec.cx + s * (sec.halfW * sec.deckW * inset)
                val py = sec.deckY + lift
                if (i > 0) {
                    beam(mb, prevX, prevY, prevZ, px, py, z, 0.022f, 0.022f, c, mat)
                    if (detailed && (i == 1 || i == n)) {
                        val dz = prevZ * 0.55f + z * 0.45f
                        val ss = hullAt(st, dz)
                        beam(
                            mb, ss.cx + s * (ss.halfW * ss.deckW * inset), ss.deckY - 0.01f, dz,
                            ss.cx + s * (ss.halfW * ss.deckW * inset), ss.deckY + lift, dz,
                            0.018f, 0.018f, postColor, mat
                        )
                    }
                }
                prevX = px; prevY = py; prevZ = z
            }
        }
        if (detailed) {
            val e = hullAt(st, zEnd)
            val y = e.deckY + lift
            val x = e.halfW * e.deckW * inset
            beam(mb, e.cx - x, y, zEnd, e.cx + x, y, zEnd, 0.022f, 0.022f, c, mat)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 01 SPEEDBOAT: low-slung deep-V cigarette racer
    // ---------------------------------------------------------------------------------------------
    private fun buildSpeedboat(mb: MeshBuilder, boat: Boat, halfL: Float, halfW: Float, detailed: Boolean) {
        val hullC = C(boat.hullColor.red, boat.hullColor.green, boat.hullColor.blue)
        val deckC = C(boat.deckColor.red, boat.deckColor.green, boat.deckColor.blue)
        val acc = C(boat.accentColor.red, boat.accentColor.green, boat.accentColor.blue)
        val bottomC = hullC.shade(0.62f)
        val kz = halfL / 3.7f
        val kw = halfW / 1.225f
        fun s(z: Float, w: Float, cy: Float, ky: Float, dy: Float, dw: Float) =
            Sec(z * kz, w * kw, cy, ky, dy, dw)
        val full = listOf(
            s(-3.70f, 1.06f, 0.26f, -0.34f, 0.70f, 0.88f),
            s(-3.05f, 1.16f, 0.24f, -0.38f, 0.72f, 0.90f),
            s(-2.30f, 1.225f, 0.22f, -0.40f, 0.76f, 0.91f),
            s(-1.50f, 1.22f, 0.22f, -0.38f, 0.82f, 0.92f),
            s(-0.70f, 1.18f, 0.24f, -0.32f, 0.88f, 0.92f),
            s(0.10f, 1.10f, 0.27f, -0.22f, 0.93f, 0.91f),
            s(0.90f, 0.99f, 0.30f, -0.10f, 0.96f, 0.89f),
            s(1.70f, 0.85f, 0.34f, 0.04f, 0.97f, 0.86f),
            s(2.45f, 0.68f, 0.38f, 0.20f, 0.96f, 0.82f),
            s(3.05f, 0.46f, 0.43f, 0.36f, 0.93f, 0.78f),
            s(3.45f, 0.24f, 0.48f, 0.52f, 0.89f, 0.72f),
            s(3.70f, 0.04f, 0.56f, 0.66f, 0.84f, 0.70f)
        )
        val st = if (detailed) full else sub(full)
        hullLoft(mb, st, hullC, bottomC, deckC, 0.86f, 0.05f)
        hullBand(mb, st, 0.60f, 0.72f, acc, 0.90f)

        // Deck racing stripe (two segments follow the deck camber)
        beam(mb, 0f, 0.80f, -2.45f * kz, 0f, 0.985f, 0.10f * kz, 0.13f, 0.035f, acc, 0.90f)
        beam(mb, 0f, 0.985f, 0.10f * kz, 0f, 0.985f, 2.85f * kz, 0.13f, 0.035f, acc, 0.90f)

        // Cockpit tub, sills and dash
        mb.addBox(0f, 0.995f, 0.15f, 0.72f, 0.02f, 0.88f, DARK.r, DARK.g, DARK.b, 0.50f)
        beam(mb, -0.74f, 0.99f, -0.72f, -0.74f, 1.00f, 1.00f, 0.05f, 0.06f, deckC, 0.84f)
        beam(mb, 0.74f, 0.99f, -0.72f, 0.74f, 1.00f, 1.00f, 0.05f, 0.06f, deckC, 0.84f)
        beam(mb, -0.72f, 1.03f, 0.96f, 0.72f, 1.03f, 0.96f, 0.10f, 0.07f, DASH, 0.55f)

        // Wraparound tinted windshield + chrome frame
        val wsRef = v(0f, 1.10f, 0.50f)
        emitQuad(mb, v(-0.66f, 1.03f, 1.03f), v(0.66f, 1.03f, 1.03f), v(0.60f, 1.38f, 0.80f), v(-0.60f, 1.38f, 0.80f), wsRef, GLASS, 0.98f)
        for (side in -1..1 step 2) {
            val sx = side.toFloat()
            emitTri(mb, v(sx * 0.70f, 1.02f, 1.00f), v(sx * 0.70f, 1.02f, 0.36f), v(sx * 0.66f, 1.35f, 0.74f), wsRef, GLASS, 0.98f)
            beam(mb, sx * 0.69f, 1.03f, 1.01f, sx * 0.63f, 1.385f, 0.79f, 0.028f, 0.028f, CHROME, 0.92f)
            beam(mb, sx * 0.63f, 1.385f, 0.79f, sx * 0.70f, 1.03f, 0.34f, 0.026f, 0.026f, CHROME, 0.92f)
        }
        beam(mb, -0.63f, 1.39f, 0.79f, 0.63f, 1.39f, 0.79f, 0.03f, 0.03f, CHROME, 0.92f)

        // Engine hatch behind the cockpit bench
        mb.addBox(0f, 0.98f, -1.95f, 0.72f, 0.09f, 0.52f, deckC.r, deckC.g, deckC.b, 0.84f)
        mb.addBox(-0.34f, 1.075f, -1.95f, 0.20f, 0.012f, 0.34f, acc.r, acc.g, acc.b, 0.90f)
        mb.addBox(0.34f, 1.075f, -1.95f, 0.20f, 0.012f, 0.34f, acc.r, acc.g, acc.b, 0.90f)
        beam(mb, -0.70f, 1.02f, -1.42f, 0.70f, 1.02f, -1.42f, 0.03f, 0.02f, CHROME, 0.92f)

        if (detailed) {
            // Twin bucket seats + rear bench
            for (side in -1..1 step 2) {
                val x = side * 0.40f
                mb.addBox(x, 1.05f, -0.22f, 0.24f, 0.08f, 0.28f, DARK.r, DARK.g, DARK.b, 0.50f)
                mb.addBox(x, 1.22f, -0.52f, 0.25f, 0.20f, 0.08f, DARK.r, DARK.g, DARK.b, 0.50f)
                mb.addBox(x, 1.24f, -0.435f, 0.11f, 0.13f, 0.02f, acc.r, acc.g, acc.b, 0.90f)
                mb.addBox(x, 1.44f, -0.54f, 0.12f, 0.06f, 0.06f, DARK.r, DARK.g, DARK.b, 0.50f)
                // Headrest posts
                beam(mb, x - 0.06f, 1.41f, -0.54f, x - 0.06f, 1.44f, -0.54f, 0.012f, 0.012f, CHROME, 0.92f)
                beam(mb, x + 0.06f, 1.41f, -0.54f, x + 0.06f, 1.44f, -0.54f, 0.012f, 0.012f, CHROME, 0.92f)
            }
            mb.addBox(0f, 1.02f, -1.00f, 0.64f, 0.10f, 0.22f, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
            mb.addBox(0f, 1.24f, -1.26f, 0.64f, 0.20f, 0.07f, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
            mb.addBox(0f, 1.25f, -1.185f, 0.10f, 0.17f, 0.02f, acc.r, acc.g, acc.b, 0.90f)
            // Steering wheel and column (starboard helm)
            cyl(mb, 0.40f, 1.22f, 0.63f, 0f, 0.55f, -1f, 0.13f, 0.022f, 8, DARK, 0.70f)
            beam(mb, 0.40f, 1.09f, 0.92f, 0.40f, 1.19f, 0.66f, 0.03f, 0.03f, DARK, 0.55f)
            // Sport arch with nav light and whip antenna
            for (side in -1..1 step 2) {
                val x = side.toFloat()
                beam(mb, x * 0.82f, 0.86f, -1.72f, x * 0.70f, 1.86f, -1.72f, 0.045f, 0.045f, CUSHION, 0.86f)
                beam(mb, x * 0.70f, 1.86f, -1.72f, x * 0.88f, 0.84f, -2.35f, 0.035f, 0.035f, CUSHION, 0.86f)
            }
            beam(mb, -0.70f, 1.86f, -1.72f, 0.70f, 1.86f, -1.72f, 0.05f, 0.05f, CUSHION, 0.86f)
            mb.addBox(0f, 1.935f, -1.72f, 0.16f, 0.045f, 0.07f, acc.r, acc.g, acc.b, 1.60f)
            beam(mb, 0.55f, 1.88f, -1.75f, 0.62f, 2.75f, -1.85f, 0.012f, 0.012f, DARK, 0.60f)
            // Stainless wake tower with tow point and board racks (detailed LOD only)
            if (detailed) {
                val td = hullAt(full, -1.05f * kz)
                val ty = td.deckY
                for (side in -1..1 step 2) {
                    val x = side.toFloat()
                    beam(mb, x * (td.halfW * td.deckW - 0.10f * kw), ty, -1.05f * kz, x * 0.80f * kw, ty + 1.75f, -1.42f * kz, 0.032f, 0.030f, CHROME, 0.92f)
                    beam(mb, x * 0.80f * kw, ty + 1.75f, -1.42f * kz, x * 0.70f * kw, ty + 1.72f, -0.82f * kz, 0.026f, 0.024f, CHROME, 0.92f)
                    beam(mb, x * (td.halfW * td.deckW - 0.28f * kw), ty, -1.55f * kz, x * 0.80f * kw, ty + 1.75f, -1.42f * kz, 0.022f, 0.020f, CHROME, 0.88f)
                    // Wakeboard rack sleeve
                    beam(mb, x * 0.82f * kw, ty + 1.18f, -1.34f * kz, x * 1.02f * kw, ty + 1.18f, -1.02f * kz, 0.030f, 0.022f, CUSHION, 0.70f)
                }
                beam(mb, -0.70f * kw, ty + 1.72f, -0.82f * kz, 0.70f * kw, ty + 1.72f, -0.82f * kz, 0.030f, 0.030f, CHROME, 0.92f)
                beam(mb, -0.58f * kw, ty + 1.52f, -0.94f * kz, 0.58f * kw, ty + 1.52f, -0.94f * kz, 0.020f, 0.020f, STEEL, 0.80f)
                mb.addBox(0f, ty + 1.68f, -0.86f * kz, 0.055f, 0.075f, 0.045f, acc.r, acc.g, acc.b, 0.90f)
            }
            // Chrome rub rail around the sheer
            for (i in 0 until full.size - 1) {
                val a = full[i]; val b = full[i + 1]
                for (side in -1..1 step 2) {
                    val x = side.toFloat()
                    beam(
                        mb, x * (a.halfW * a.deckW + 0.015f), a.deckY + 0.01f, a.z,
                        x * (b.halfW * b.deckW + 0.015f), b.deckY + 0.01f, b.z,
                        0.025f, 0.028f, STEEL, 0.85f
                    )
                }
            }
            // Bow rail, cleats and bow lights
            sheerRail(mb, full, 1.60f * kz, 3.40f * kz, 0.26f, 0.86f, true, CHROME, 0.92f, CHROME)
            val b1 = hullAt(full, 3.02f * kz)
            mb.addBox(-0.30f * kw, b1.deckY + 0.03f, 3.02f * kz, 0.09f, 0.025f, 0.03f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            mb.addBox(0.30f * kw, b1.deckY + 0.03f, 3.02f * kz, 0.09f, 0.025f, 0.03f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            val s1 = hullAt(full, -3.25f * kz)
            mb.addBox(s1.halfW * s1.deckW, s1.deckY + 0.03f, -3.25f * kz, 0.03f, 0.025f, 0.09f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            mb.addBox(-s1.halfW * s1.deckW, s1.deckY + 0.03f, -3.25f * kz, 0.03f, 0.025f, 0.09f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
        }

        // Bow nav lights (always present so the silhouette reads at speed)
        val nb = hullAt(full, 2.72f * kz)
        val nx = nb.halfW * nb.deckW + 0.03f
        mb.addBox(-nx, nb.deckY + 0.05f, 2.72f * kz, 0.045f, 0.05f, 0.11f, RED_LIGHT.r, RED_LIGHT.g, RED_LIGHT.b, 1.70f)
        mb.addBox(nx, nb.deckY + 0.05f, 2.72f * kz, 0.045f, 0.05f, 0.11f, GREEN_LIGHT.r, GREEN_LIGHT.g, GREEN_LIGHT.b, 1.70f)

        // Stern: swim platform, twin exhaust ports, tail lights
        mb.addBox(0f, 0.44f, -3.86f * kz, 0.90f * kw, 0.035f, 0.20f, 0.62f, 0.48f, 0.34f, 0.60f)
        beam(mb, -0.92f * kw, 0.44f, -4.05f * kz, 0.92f * kw, 0.44f, -4.05f * kz, 0.03f, 0.03f, CHROME, 0.92f)
        for (side in -1..1 step 2) {
            val x = side * 0.42f * kw
            cyl(mb, x, 0.32f, -3.74f * kz, 0f, 0f, 1f, 0.11f, 0.09f, 8, CHROME, 0.92f)
            cyl(mb, x, 0.32f, -3.845f * kz, 0f, 0f, 1f, 0.075f, 0.02f, 8, DARK, 0.50f)
            mb.addBox(side * 0.90f * kw, 0.62f, -3.73f * kz, 0.09f, 0.045f, 0.03f, RED_LIGHT.r, RED_LIGHT.g, RED_LIGHT.b, 1.65f)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 02 HYDROPLANE: picklefork tunnel hydroplane with rear wing and twin sponsons
    // ---------------------------------------------------------------------------------------------
    private fun buildHydroplane(mb: MeshBuilder, boat: Boat, halfL: Float, halfW: Float, detailed: Boolean) {
        val hullC = C(boat.hullColor.red, boat.hullColor.green, boat.hullColor.blue)
        val acc = C(boat.accentColor.red, boat.accentColor.green, boat.accentColor.blue)
        val bottomC = hullC.shade(0.58f)
        val whiteC = C(0.94f, 0.95f, 0.97f)
        val kz = halfL / 4.05f
        val kw = halfW / 1.55f
        fun s(z: Float, w: Float, cy: Float, ky: Float, dy: Float, dw: Float = 0.90f) =
            Sec(z * kz, w * kw, cy, ky, dy, dw)
        // Center pod: tall white-deck hull with stepped cockpit and engine cowl
        val podFull = listOf(
            s(-4.05f, 0.44f, 0.46f, 0.10f, 0.92f, 0.80f),
            s(-3.00f, 0.56f, 0.42f, 0.06f, 0.96f, 0.84f),
            s(-1.50f, 0.62f, 0.40f, 0.04f, 1.02f, 0.88f),
            s(0.00f, 0.60f, 0.40f, 0.06f, 1.06f, 0.90f),
            s(0.80f, 0.50f, 0.42f, 0.14f, 1.08f, 0.88f),
            s(1.35f, 0.32f, 0.46f, 0.28f, 1.06f, 0.84f),
            s(1.55f, 0.08f, 0.52f, 0.42f, 1.02f, 0.76f)
        )
        val pod = if (detailed) podFull else sub(podFull)
        hullLoft(mb, pod, whiteC, bottomC, whiteC, 0.86f, 0.04f)
        hullBand(mb, pod, 0.22f, 0.40f, hullC, 0.90f)
        hullBand(mb, pod, 0.42f, 0.50f, acc, 0.90f)
        // Center racing stripe over the pod deck
        mb.addBox(0f, 1.10f, -1.10f * kz, 0.16f * kw, 0.03f, 2.60f * kz, acc.r, acc.g, acc.b, 0.92f)
        mb.addBox(0f, 1.10f, 1.10f * kz, 0.10f * kw, 0.03f, 0.70f * kz, hullC.r, hullC.g, hullC.b, 0.90f)

        // Twin picklefork sponsons: tall yellow hulls with bright deck and white speed stripe
        val spoFull = listOf(
            s(0.15f, 0.40f, 0.36f, 0.12f, 0.94f, 0.80f),
            s(1.00f, 0.46f, 0.34f, 0.10f, 0.96f, 0.82f),
            s(2.00f, 0.46f, 0.34f, 0.10f, 0.96f, 0.82f),
            s(2.80f, 0.40f, 0.38f, 0.14f, 0.94f, 0.78f),
            s(3.45f, 0.28f, 0.44f, 0.24f, 0.90f, 0.72f),
            s(3.85f, 0.13f, 0.52f, 0.38f, 0.86f, 0.66f),
            s(4.05f, 0.04f, 0.60f, 0.48f, 0.80f, 0.58f)
        )
        val spo = if (detailed) spoFull else sub(spoFull)
        val sx = 0.98f * kw
        for (side in -1..1 step 2) {
            val cx = side * sx
            hullLoft(mb, spo.map { it.copy(cx = cx) }, hullC, bottomC, hullC, 0.86f, 0.03f)
            // White deck stripe and orange pinstripe along each sponson
            mb.addBox(cx, 0.965f, 1.55f * kz, 0.15f * kw, 0.025f, 1.95f * kz, whiteC.r, whiteC.g, whiteC.b, 0.90f)
            mb.addBox(cx + side * 0.03f, 0.972f, 1.55f * kz, 0.035f * kw, 0.024f, 1.95f * kz, acc.r, acc.g, acc.b, 0.90f)
            mb.addBox(cx, 0.90f, 3.35f * kz, 0.10f * kw, 0.05f, 0.42f * kz, acc.r, acc.g, acc.b, 0.92f)
            // Bridge wing joining pod to sponson
            mb.addBox(side * 0.76f * kw, 0.90f, 0.55f * kz, 0.24f * kw, 0.045f, 0.30f * kz, CARBON.r, CARBON.g, CARBON.b, 0.75f)
            mb.addBox(side * 0.76f * kw, 0.945f, 0.55f * kz, 0.20f * kw, 0.016f, 0.24f * kz, acc.r, acc.g, acc.b, 0.92f)
            // Side plate on sponson flank
            mb.addBox(cx + side * 0.47f * kw, 0.70f, 1.35f * kz, 0.025f, 0.16f, 0.95f * kz, CARBON.r, CARBON.g, CARBON.b, 0.75f)
        }

        // Cockpit canopy: tall tinted bubble with orange frame, headrest and driver helmet
        mb.addBox(0f, 1.16f, -1.45f * kz, 0.36f * kw, 0.14f, 0.62f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
        mb.addBox(0f, 1.33f, -1.50f * kz, 0.26f * kw, 0.10f, 0.46f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
        mb.addBox(0f, 1.44f, -1.55f * kz, 0.12f * kw, 0.035f, 0.34f * kz, acc.r, acc.g, acc.b, 0.92f)
        mb.addBox(0f, 1.075f, -1.45f * kz, 0.39f * kw, 0.03f, 0.66f * kz, acc.r, acc.g, acc.b, 0.92f)
        mb.addBox(0f, 1.30f, -1.90f * kz, 0.28f * kw, 0.12f, 0.06f, acc.r, acc.g, acc.b, 0.92f)
        if (detailed) {
            mb.addBox(0f, 1.27f, -1.42f * kz, 0.13f, 0.11f, 0.14f, whiteC.r, whiteC.g, whiteC.b, 0.90f)
            mb.addBox(0f, 1.36f, -1.40f * kz, 0.10f, 0.04f, 0.08f, GLASS.r, GLASS.g, GLASS.b, 0.98f)
        }
        beam(mb, 0f, 1.02f, -0.80f * kz, 0f, 1.45f, -1.25f * kz, 0.05f * kw, 0.04f, CARBON, 0.60f)

        // Exposed supercharged engine behind the cockpit on the white deck
        val ez = -2.78f * kz
        mb.addBox(0f, 1.14f, ez, 0.34f * kw, 0.26f, 0.34f * kz, ENGINE.r, ENGINE.g, ENGINE.b, 0.82f)
        for (side in -1..1 step 2) {
            mb.addBox(side * 0.21f * kw, 1.38f, ez, 0.10f * kw, 0.06f, 0.28f * kz, acc.r, acc.g, acc.b, 0.90f)
        }
        mb.addBox(0f, 1.46f, ez, 0.18f * kw, 0.07f, 0.20f * kz, CHROME.r, CHROME.g, CHROME.b, 0.92f)
        mb.addBox(0f, 1.53f, ez + 0.05f * kz, 0.21f * kw, 0.03f, 0.12f * kz, CARBON.r, CARBON.g, CARBON.b, 0.60f)
        if (detailed) {
            for (side in -1..1 step 2) {
                val x = side.toFloat()
                for (j in 0 until 4) {
                    val z0 = ez - 0.24f * kz + j * 0.16f * kz
                    beam(mb, x * 0.34f * kw, 1.24f, z0, x * 0.58f * kw, 1.44f, z0 - 0.18f * kz, 0.032f, 0.032f, CHROME, 0.92f)
                }
                beam(mb, x * 0.58f * kw, 1.44f, ez - 0.32f * kz, x * 0.62f * kw, 1.50f, ez - 1.05f * kz, 0.042f, 0.042f, CHROME, 0.92f)
                // Rear side fuel pods
                mb.addBox(x * 0.55f * kw, 0.88f, ez, 0.10f * kw, 0.18f, 0.44f * kz, hullC.r, hullC.g, hullC.b, 0.88f)
                mb.addBox(x * 0.55f * kw, 1.065f, ez, 0.11f * kw, 0.016f, 0.45f * kz, acc.r, acc.g, acc.b, 0.92f)
            }
        }

        // Rear wing: tall carbon wing with orange endplates, lights and twin swan pylons
        val wingY = 1.98f
        val wingZ = -3.45f * kz
        val span = 1.46f * kw
        mb.addBox(0f, wingY, wingZ, span, 0.045f, 0.34f * kz, CARBON.r, CARBON.g, CARBON.b, 0.60f)
        mb.addBox(0f, wingY + 0.02f, wingZ + 0.30f * kz, span, 0.05f, 0.045f, acc.r, acc.g, acc.b, 0.92f)
        mb.addBox(0f, wingY - 0.10f, wingZ - 0.20f * kz, span * 0.96f, 0.035f, 0.16f * kz, acc.r, acc.g, acc.b, 0.92f)
        for (side in -1..1 step 2) {
            val x = side.toFloat()
            mb.addBox(x * (span + 0.03f), wingY, wingZ, 0.035f, 0.32f, 0.40f * kz, acc.r, acc.g, acc.b, 0.92f)
            mb.addBox(x * (span + 0.06f), wingY, wingZ, 0.008f, 0.16f, 0.24f * kz, CARBON.r, CARBON.g, CARBON.b, 0.60f)
            beam(mb, x * 0.24f * kw, 0.94f, -3.05f * kz, x * 0.36f * kw, wingY - 0.03f, -3.42f * kz, 0.05f, 0.05f, CARBON, 0.60f)
            mb.addBox(x * (span + 0.045f), wingY + 0.34f, wingZ, 0.04f, 0.06f, 0.08f,
                (if (side < 0) RED_LIGHT.r else GREEN_LIGHT.r),
                (if (side < 0) RED_LIGHT.g else GREEN_LIGHT.g),
                (if (side < 0) RED_LIGHT.b else GREEN_LIGHT.b), 1.70f)
        }
        // Central swept shark fin
        beam(mb, 0f, 0.94f, -3.30f * kz, 0f, 2.22f, -3.98f * kz, 0.34f * kw, 0.05f, whiteC, 0.86f)
        beam(mb, 0f, 2.14f, -3.92f * kz, 0f, 2.28f, -4.05f * kz, 0.35f * kw, 0.055f, acc, 0.92f)
        beam(mb, 0f, 1.48f, -3.72f * kz, 0f, 1.55f, -3.80f * kz, 0.20f * kw, 0.025f, acc, 0.92f)

        // Stern: chrome turbine exhaust, rudder, nav mast
        cyl(mb, 0f, 0.62f, -4.10f * kz, 0f, 0f, 1f, 0.18f, 0.16f, 10, CHROME, 0.92f)
        cyl(mb, 0f, 0.62f, -4.25f * kz, 0f, 0f, 1f, 0.125f, 0.03f, 10, DARK, 0.50f)
        mb.addBox(0f, 0.36f, -4.14f * kz, 0.035f, 0.30f, 0.22f, acc.r, acc.g, acc.b, 0.90f)
        mb.addBox(0f, 0.92f, -4.02f * kz, 0.60f * kw, 0.05f, 0.14f, whiteC.r, whiteC.g, whiteC.b, 0.88f)
        if (detailed) {
            // Nav mast, fuel cap, cowl intakes, cockpit mirrors
            mb.addBox(0f, 1.22f, -2.05f * kz, 0.05f, 0.20f, 0.05f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            mb.addBox(0f, 1.44f, -2.05f * kz, 0.10f, 0.055f, 0.07f, acc.r, acc.g, acc.b, 1.60f)
            mb.addBox(0.30f * kw, 0.98f, -0.35f * kz, 0.06f, 0.025f, 0.06f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            mb.addBox(0f, 1.09f, 0.95f * kz, 0.15f * kw, 0.09f, 0.26f * kz, CARBON.r, CARBON.g, CARBON.b, 0.60f)
            mb.addBox(0f, 1.10f, 1.21f * kz, 0.11f * kw, 0.06f, 0.025f, DARK.r, DARK.g, DARK.b, 0.50f)
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 03 OFFSHORE: long deep-V ocean cruiser with cuddy cabin, hardtop and radar arch
    // ---------------------------------------------------------------------------------------------
    private fun buildOffshore(mb: MeshBuilder, boat: Boat, halfL: Float, halfW: Float, detailed: Boolean) {
        val hullC = C(boat.hullColor.red, boat.hullColor.green, boat.hullColor.blue)
        val deckC = C(boat.deckColor.red, boat.deckColor.green, boat.deckColor.blue)
        val acc = C(boat.accentColor.red, boat.accentColor.green, boat.accentColor.blue)
        val bottomC = hullC.shade(0.60f)
        val whiteC = C(0.95f, 0.96f, 0.97f)
        val navy = C(0.07f, 0.11f, 0.20f)
        val teak = C(0.55f, 0.40f, 0.26f)
        val kz = halfL / 4.6f
        val kw = halfW / 1.425f
        fun s(z: Float, w: Float, cy: Float, ky: Float, dy: Float, dw: Float) =
            Sec(z * kz, w * kw, cy, ky, dy, dw)
        val full = listOf(
            s(-4.60f, 1.24f, 0.34f, -0.42f, 1.16f, 0.92f),
            s(-3.90f, 1.34f, 0.30f, -0.48f, 1.18f, 0.93f),
            s(-3.00f, 1.425f, 0.28f, -0.52f, 1.21f, 0.94f),
            s(-2.00f, 1.42f, 0.28f, -0.50f, 1.25f, 0.94f),
            s(-1.00f, 1.37f, 0.30f, -0.44f, 1.29f, 0.93f),
            s(0.00f, 1.27f, 0.34f, -0.34f, 1.32f, 0.92f),
            s(1.00f, 1.12f, 0.38f, -0.20f, 1.34f, 0.90f),
            s(2.00f, 0.93f, 0.43f, -0.02f, 1.35f, 0.87f),
            s(2.90f, 0.70f, 0.48f, 0.20f, 1.34f, 0.83f),
            s(3.60f, 0.46f, 0.54f, 0.42f, 1.31f, 0.78f),
            s(4.20f, 0.22f, 0.62f, 0.66f, 1.27f, 0.72f),
            s(4.60f, 0.03f, 0.74f, 0.86f, 1.22f, 0.70f)
        )
        val st = if (detailed) full else sub(full)
        hullLoft(mb, st, hullC, bottomC, deckC, 0.86f, 0.05f)
        hullBand(mb, st, 0.10f, 0.22f, acc, 0.90f)
        hullBand(mb, st, 0.80f, 0.86f, acc, 0.90f)

        // Cuddy cabin trunk with side glass and raked windshield
        val cabinC = whiteC
        mb.addBox(0f, 1.52f, 0.95f * kz, 0.88f * kw, 0.28f, 1.25f * kz, cabinC.r, cabinC.g, cabinC.b, 0.86f)
        // Side windows split by a pillar
        for (side in -1..1 step 2) {
            val x = side * 0.888f * kw
            mb.addBox(x, 1.57f, 0.35f * kz, 0.012f, 0.115f, 0.44f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
            mb.addBox(x, 1.57f, 1.38f * kz, 0.012f, 0.115f, 0.40f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
            mb.addBox(x, 1.60f, 0.35f * kz, 0.010f, 0.14f, 0.48f * kz, navy.r, navy.g, navy.b, 0.86f)
            mb.addBox(x, 1.60f, 1.38f * kz, 0.010f, 0.14f, 0.44f * kz, navy.r, navy.g, navy.b, 0.86f)
        }
        // Raked front windshield
        val wsRef = v(0f, 1.55f, 2.05f)
        emitQuad(
            mb,
            v(-0.74f * kw, 1.42f, 2.72f * kz), v(0.74f * kw, 1.42f, 2.72f * kz),
            v(0.72f * kw, 1.80f, 2.20f * kz), v(-0.72f * kw, 1.80f, 2.20f * kz),
            wsRef, GLASS, 0.98f
        )
        for (side in -1..1 step 2) {
            val x = side.toFloat()
            beam(mb, x * 0.75f * kw, 1.41f, 2.73f * kz, x * 0.73f * kw, 1.81f, 2.19f * kz, 0.03f, 0.03f, navy, 0.86f)
        }
        beam(mb, -0.74f * kw, 1.81f, 2.20f * kz, 0.74f * kw, 1.81f, 2.20f * kz, 0.035f, 0.035f, navy, 0.86f)

        // Roof from windshield to radar arch, plus a short hardtop over the helm
        mb.addBox(0f, 1.80f, 0.55f * kz, 0.82f * kw, 0.045f, 1.42f * kz, cabinC.r, cabinC.g, cabinC.b, 0.86f)
        mb.addBox(0f, 1.845f, -0.55f * kz, 0.80f * kw, 0.035f, 0.55f * kz, cabinC.r, cabinC.g, cabinC.b, 0.86f)
        for (side in -1..1 step 2) {
            val x = side.toFloat()
            // Aft hardtop support pillars and tinted side glass
            beam(mb, x * 0.76f * kw, 1.24f, -1.95f * kz, x * 0.78f * kw, 1.80f, -1.90f * kz, 0.035f, 0.035f, navy, 0.86f)
            beam(mb, x * 0.76f * kw, 1.24f, -1.02f * kz, x * 0.78f * kw, 1.80f, -1.02f * kz, 0.03f, 0.03f, navy, 0.86f)
            mb.addBox(x * 0.775f * kw, 1.53f, -1.48f * kz, 0.012f, 0.20f, 0.40f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
        }

        // Radar arch, radar dome, antennas, searchlight
        for (side in -1..1 step 2) {
            val x = side.toFloat()
            beam(mb, x * 0.62f * kw, 1.83f, -0.50f * kz, x * 0.46f * kw, 2.32f, -0.62f * kz, 0.04f, 0.04f, cabinC, 0.86f)
        }
        beam(mb, -0.48f * kw, 2.33f, -0.62f * kz, 0.48f * kw, 2.33f, -0.62f * kz, 0.05f, 0.045f, cabinC, 0.86f)
        cyl(mb, 0f, 2.44f, -0.62f * kz, 0f, 1f, 0f, 0.19f, 0.09f, 10, whiteC, 0.86f)
        mb.addBox(0f, 2.37f, -0.62f * kz, 0.10f, 0.04f, 0.10f, DASH.r, DASH.g, DASH.b, 0.60f)
        if (detailed) {
            beam(mb, 0.40f * kw, 2.34f, -0.62f * kz, 0.46f * kw, 3.05f, -0.72f * kz, 0.012f, 0.012f, whiteC, 0.80f)
            beam(mb, -0.40f * kw, 2.34f, -0.62f * kz, -0.44f * kw, 2.95f, -0.70f * kz, 0.012f, 0.012f, whiteC, 0.80f)
            mb.addBox(-0.20f * kw, 2.40f, -0.62f * kz, 0.055f, 0.045f, 0.08f, WHITE_LIGHT.r, WHITE_LIGHT.g, WHITE_LIGHT.b, 1.70f)
            mb.addBox(0.22f * kw, 2.39f, -0.62f * kz, 0.05f, 0.04f, 0.07f, WHITE_LIGHT.r, WHITE_LIGHT.g, WHITE_LIGHT.b, 1.70f)
            // Roof hatch and skylight
            mb.addBox(0f, 1.87f, 1.25f * kz, 0.32f * kw, 0.035f, 0.30f * kz, navy.r, navy.g, navy.b, 0.80f)
            mb.addBox(0f, 1.885f, 1.25f * kz, 0.24f * kw, 0.012f, 0.22f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
            mb.addBox(0f, 1.86f, 0.25f * kz, 0.22f * kw, 0.02f, 0.32f * kz, GLASS.r, GLASS.g, GLASS.b, 0.98f)
        }

        // Cockpit sole and helm console
        mb.addBox(0f, 1.285f, -1.65f * kz, 0.86f * kw, 0.02f, 1.15f * kz, 0.16f, 0.18f, 0.22f, 0.60f)
        mb.addBox(0f, 1.52f, -0.95f * kz, 0.58f * kw, 0.26f, 0.18f * kz, whiteC.r, whiteC.g, whiteC.b, 0.84f)
        mb.addBox(0f, 1.72f, -1.11f * kz, 0.50f * kw, 0.08f, 0.03f, GLASS.r, GLASS.g, GLASS.b, 0.98f)
        mb.addBox(0f, 1.60f, -0.78f * kz, 0.46f * kw, 0.10f, 0.03f, DASH.r, DASH.g, DASH.b, 0.55f)

        if (detailed) {
            // Helm seats with bolsters
            for (side in -1..1 step 2) {
                val x = side * 0.40f * kw
                mb.addBox(x, 1.36f, -1.42f * kz, 0.22f * kw, 0.13f, 0.24f * kz, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
                mb.addBox(x, 1.62f, -1.66f * kz, 0.23f * kw, 0.22f, 0.07f * kz, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
                mb.addBox(x, 1.63f, -1.585f * kz, 0.10f * kw, 0.17f, 0.02f, acc.r, acc.g, acc.b, 0.90f)
                mb.addBox(x, 1.86f, -1.67f * kz, 0.11f * kw, 0.06f, 0.06f * kz, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
            }
            // Aft L-sofa and transom bench
            for (side in -1..1 step 2) {
                val x = side * 0.70f * kw
                mb.addBox(x, 1.40f, -2.55f * kz, 0.16f * kw, 0.11f, 0.52f * kz, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
                mb.addBox(side * 0.86f * kw, 1.58f, -2.55f * kz, 0.06f * kw, 0.14f, 0.52f * kz, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
                mb.addBox(side * 0.86f * kw, 1.60f, -3.02f * kz, 0.06f * kw, 0.14f, 0.06f * kz, navy.r, navy.g, navy.b, 0.80f)
            }
            mb.addBox(0f, 1.40f, -3.72f * kz, 0.64f * kw, 0.11f, 0.20f * kz, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
            mb.addBox(0f, 1.60f, -3.93f * kz, 0.64f * kw, 0.14f, 0.055f, CUSHION.r, CUSHION.g, CUSHION.b, 0.50f)
            mb.addBox(0f, 1.62f, -3.87f * kz, 0.10f * kw, 0.11f, 0.02f, acc.r, acc.g, acc.b, 0.90f)
            // Coaming rails
            sheerRail(mb, full, 1.10f * kz, 4.45f * kz, 0.30f, 0.88f, true, CHROME, 0.92f, steelPost())
            sheerRail(mb, full, -4.40f * kz, -2.60f * kz, 0.22f, 0.90f, true, CHROME, 0.92f, steelPost())
            // Bow cleats, windlass, anchor roller
            val b1 = hullAt(full, 3.70f * kz)
            mb.addBox(-0.28f * kw, b1.deckY + 0.04f, 3.70f * kz, 0.09f, 0.025f, 0.03f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            mb.addBox(0.28f * kw, b1.deckY + 0.04f, 3.70f * kz, 0.09f, 0.025f, 0.03f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            mb.addBox(0f, 1.32f, 4.30f * kz, 0.14f * kw, 0.10f, 0.16f, STEEL.r, STEEL.g, STEEL.b, 0.80f)
            beam(mb, 0f, 1.22f, 4.10f * kz, 0f, 1.14f, 4.72f * kz, 0.09f * kw, 0.05f, STEEL, 0.80f)
            // Radar mast cross bar + fishing rod holders
            for (side in -1..1 step 2) {
                beam(mb, side * 0.78f * kw, 1.83f, -1.90f * kz, side * 0.90f * kw, 1.40f, -2.10f * kz, 0.022f, 0.022f, CHROME, 0.92f)
            }
        }

        // Stern: twin outboard engines on bracket, swim platform, boarding ladder
        mb.addBox(0f, 0.66f, -4.70f * kz, 0.94f * kw, 0.035f, 0.20f, teak.r, teak.g, teak.b, 0.60f)
        beam(mb, -0.96f * kw, 0.66f, -4.90f * kz, 0.96f * kw, 0.66f, -4.90f * kz, 0.035f, 0.035f, CHROME, 0.92f)
        for (side in -1..1 step 2) {
            val x = side * 0.58f * kw
            // Cowling, midsection and lower unit
            mb.addBox(x, 1.02f, -4.80f * kz, 0.25f * kw, 0.30f, 0.28f * kz, navy.r, navy.g, navy.b, 0.88f)
            mb.addBox(x, 1.10f, -4.80f * kz, 0.26f * kw, 0.085f, 0.29f * kz, acc.r, acc.g, acc.b, 0.90f)
            mb.addBox(x, 1.33f, -4.80f * kz, 0.18f * kw, 0.035f, 0.20f * kz, whiteC.r, whiteC.g, whiteC.b, 0.84f)
            mb.addBox(x, 0.56f, -4.82f * kz, 0.13f * kw, 0.22f, 0.12f * kz, STEEL.r, STEEL.g, STEEL.b, 0.80f)
            mb.addBox(x, 0.36f, -4.84f * kz, 0.05f, 0.14f, 0.16f * kz, STEEL.r, STEEL.g, STEEL.b, 0.80f)
            mb.addBox(x, 0.92f, -4.52f * kz, 0.10f, 0.16f, 0.04f, STEEL.r, STEEL.g, STEEL.b, 0.80f)
            mb.addBox(side * 0.96f * kw, 1.12f, -4.62f * kz, 0.07f, 0.05f, 0.03f, RED_LIGHT.r, RED_LIGHT.g, RED_LIGHT.b, 1.65f)
        }
        // Nav lights at the bow
        val nb = hullAt(full, 3.35f * kz)
        val nxx = nb.halfW * nb.deckW + 0.03f
        mb.addBox(-nxx, nb.deckY + 0.05f, 3.35f * kz, 0.05f, 0.055f, 0.12f, RED_LIGHT.r, RED_LIGHT.g, RED_LIGHT.b, 1.70f)
        mb.addBox(nxx, nb.deckY + 0.05f, 3.35f * kz, 0.05f, 0.055f, 0.12f, GREEN_LIGHT.r, GREEN_LIGHT.g, GREEN_LIGHT.b, 1.70f)
        if (detailed) {
            // Boarding ladder at the stern
            for (j in 0..2) {
                val y = 0.30f + j * 0.14f
                beam(mb, 1.02f * kw, y, -4.62f * kz, 1.02f * kw, y, -4.86f * kz, 0.02f, 0.02f, CHROME, 0.92f)
            }
            beam(mb, 1.02f * kw, 0.22f, -4.62f * kz, 1.02f * kw, 0.74f, -4.62f * kz, 0.022f, 0.022f, CHROME, 0.92f)
            beam(mb, 1.02f * kw, 0.22f, -4.86f * kz, 1.02f * kw, 0.74f, -4.86f * kz, 0.022f, 0.022f, CHROME, 0.92f)
            // Side windows on the sheer coaming
            for (side in -1..1 step 2) {
                for (j in 0..1) {
                    val z = (-2.20f + j * 0.95f) * kz
                    mb.addBox(side * 0.90f * kw, 1.43f, z, 0.012f, 0.07f, 0.33f * kz, acc.r, acc.g, acc.b, 0.90f)
                }
            }
        }
    }

    private fun steelPost() = C(0.55f, 0.58f, 0.62f)

    // ---------------------------------------------------------------------------------------------
    // 04 JET_BOAT: compact wide sprint jet boat with roll cage and exposed engine
    // ---------------------------------------------------------------------------------------------
    private fun buildJetBoat(mb: MeshBuilder, boat: Boat, halfL: Float, halfW: Float, detailed: Boolean) {
        val hullC = C(boat.hullColor.red, boat.hullColor.green, boat.hullColor.blue)
        val deckC = C(boat.deckColor.red, boat.deckColor.green, boat.deckColor.blue)
        val acc = C(boat.accentColor.red, boat.accentColor.green, boat.accentColor.blue)
        val bottomC = hullC.shade(0.62f)
        val kz = halfL / 3.1f
        val kw = halfW / 1.175f
        fun s(z: Float, w: Float, cy: Float, ky: Float, dy: Float, dw: Float) =
            Sec(z * kz, w * kw, cy, ky, dy, dw)
        val full = listOf(
            s(-3.10f, 0.94f, 0.22f, -0.18f, 0.70f, 0.93f),
            s(-2.30f, 1.09f, 0.20f, -0.22f, 0.72f, 0.94f),
            s(-1.30f, 1.175f, 0.18f, -0.25f, 0.75f, 0.95f),
            s(-0.30f, 1.17f, 0.18f, -0.24f, 0.78f, 0.95f),
            s(0.70f, 1.08f, 0.20f, -0.20f, 0.80f, 0.94f),
            s(1.55f, 0.92f, 0.23f, -0.14f, 0.80f, 0.92f),
            s(2.25f, 0.72f, 0.27f, -0.04f, 0.78f, 0.89f),
            s(2.78f, 0.46f, 0.33f, 0.10f, 0.75f, 0.85f),
            s(3.04f, 0.20f, 0.40f, 0.24f, 0.71f, 0.80f),
            s(3.10f, 0.05f, 0.45f, 0.36f, 0.68f, 0.78f)
        )
        val st = if (detailed) full else sub(full)
        hullLoft(mb, st, hullC, bottomC, deckC, 0.86f, 0.05f)
        hullBand(mb, st, 0.62f, 0.72f, acc, 0.90f)

        // Side number plates along the hull
        for (side in -1..1 step 2) {
            val sx = side.toFloat()
            val h = hullAt(full, 0.40f * kz)
            val x = sx * (h.halfW + 0.015f)
            mb.addBox(x, 0.56f, 0.40f * kz, 0.012f, 0.13f, 0.46f, CARBON.r, CARBON.g, CARBON.b, 0.60f)
            mb.addBox(x + sx * 0.008f, 0.56f, 0.24f * kz, 0.01f, 0.08f, 0.09f, acc.r, acc.g, acc.b, 0.90f)
            mb.addBox(x + sx * 0.008f, 0.56f, 0.40f * kz, 0.01f, 0.08f, 0.05f, acc.r, acc.g, acc.b, 0.90f)
            mb.addBox(x + sx * 0.008f, 0.56f, 0.54f * kz, 0.01f, 0.08f, 0.06f, acc.r, acc.g, acc.b, 0.90f)
        }

        // Cockpit sole, dash, seats
        mb.addBox(0f, 0.845f, -0.55f * kz, 0.72f * kw, 0.02f, 0.95f * kz, 0.09f, 0.14f, 0.12f, 0.55f)
        mb.addBox(0f, 0.93f, 0.36f * kz, 0.66f * kw, 0.07f, 0.09f, DASH.r, DASH.g, DASH.b, 0.55f)
        mb.addBox(0.34f * kw, 0.94f, 0.30f * kz, 0.10f * kw, 0.05f, 0.02f, acc.r, acc.g, acc.b, 1.55f)
        cyl(mb, 0.34f * kw, 1.02f, 0.22f * kz, 0f, 0.50f, -1f, 0.11f, 0.02f, 8, DARK, 0.60f)
        beam(mb, 0.34f * kw, 0.90f, 0.36f * kz, 0.34f * kw, 1.00f, 0.24f * kz, 0.025f, 0.025f, DARK, 0.55f)
        for (side in -1..1 step 2) {
            val x = side * 0.34f * kw
            mb.addBox(x, 0.93f, -0.30f * kz, 0.22f * kw, 0.09f, 0.26f * kz, DARK.r, DARK.g, DARK.b, 0.50f)
            mb.addBox(x, 1.13f, -0.58f * kz, 0.23f * kw, 0.23f, 0.07f, DARK.r, DARK.g, DARK.b, 0.50f)
            mb.addBox(x, 1.37f, -0.62f * kz, 0.13f * kw, 0.07f, 0.07f, DARK.r, DARK.g, DARK.b, 0.50f)
            mb.addBox(x - 0.08f * kw, 1.14f, -0.505f * kz, 0.03f, 0.17f, 0.015f, acc.r, acc.g, acc.b, 0.90f)
            mb.addBox(x + 0.08f * kw, 1.14f, -0.505f * kz, 0.03f, 0.17f, 0.015f, acc.r, acc.g, acc.b, 0.90f)
        }

        // Exposed V8 behind the cockpit with chrome headers and intake scoop
        val ez = -2.02f * kz
        mb.addBox(0f, 1.02f, ez, 0.42f * kw, 0.24f, 0.38f * kz, ENGINE.r, ENGINE.g, ENGINE.b, 0.80f)
        for (side in -1..1 step 2) {
            val x = side.toFloat()
            mb.addBox(x * 0.26f * kw, 1.25f, ez, 0.10f * kw, 0.045f, 0.32f * kz, acc.r, acc.g, acc.b, 0.88f)
            // Exhaust headers sweeping back along the hull side
            for (j in 0 until 4) {
                val z0 = ez - 0.28f * kz + j * 0.17f * kz
                if (detailed) {
                    beam(mb, x * 0.42f * kw, 1.06f, z0, x * 0.64f * kw, 1.24f, z0 - 0.16f * kz, 0.03f, 0.03f, CHROME, 0.92f)
                }
            }
            beam(mb, x * 0.64f * kw, 1.24f, ez - 0.34f * kz, x * 0.70f * kw, 1.26f, ez - 1.0f * kz, 0.045f, 0.045f, CHROME, 0.92f)
        }
        mb.addBox(0f, 1.36f, ez + 0.04f, 0.22f * kw, 0.10f, 0.24f * kz, acc.r, acc.g, acc.b, 0.88f)
        mb.addBox(0f, 1.38f, ez + 0.29f * kz, 0.17f * kw, 0.07f, 0.02f, DARK.r, DARK.g, DARK.b, 0.50f)

        // Jet drive unit at the transom
        mb.addBox(0f, 0.42f, -2.94f * kz, 0.30f * kw, 0.20f, 0.22f * kz, STEEL.r, STEEL.g, STEEL.b, 0.80f)
        mb.addBox(0f, 0.62f, -2.86f * kz, 0.16f * kw, 0.03f, 0.16f * kz, DARK.r, DARK.g, DARK.b, 0.50f)

        // Roll cage: rear hoop, front hoop, top rails, X braces and rear stays
        val cageR = 2.6f
        val zF = 0.62f * kz
        val zR = -1.42f * kz
        val xF = 0.76f * kw
        val xR = 0.80f * kw
        val topY = 1.82f
        for (side in -1..1 step 2) {
            val x = side.toFloat()
            beam(mb, x * xF, 0.84f, zF, x * (xF - 0.04f * kw), topY, zF, 0.04f, 0.04f, DARK, 0.70f)
            beam(mb, x * xR, 0.86f, zR, x * (xR - 0.03f * kw), topY, zR, 0.04f, 0.04f, DARK, 0.70f)
            beam(mb, x * (xF - 0.04f * kw), topY, zF, x * (xR - 0.03f * kw), topY, zR, 0.045f, 0.045f, acc, 0.88f)
            beam(mb, x * (xR - 0.03f * kw), topY, zR, x * (xR + 0.01f * kw), 0.86f, -2.05f * kz, 0.032f, 0.032f, DARK, 0.70f)
            if (detailed) {
                beam(mb, x * xF, 0.84f, zF, x * (xR - 0.03f * kw), topY, zR, 0.022f, 0.022f, cageRColor(), 0.80f)
            }
        }
        beam(mb, -(xF - 0.04f * kw), topY, zF, (xF - 0.04f * kw), topY, zF, 0.04f, 0.04f, DARK, 0.70f)
        beam(mb, -(xR - 0.03f * kw), topY, zR, (xR - 0.03f * kw), topY, zR, 0.04f, 0.04f, DARK, 0.70f)
        beam(mb, -(xR - 0.08f * kw), topY - 0.01f, -0.40f * kz, (xR - 0.08f * kw), topY - 0.01f, -0.40f * kz, 0.035f, 0.035f, acc, 0.88f)
        if (detailed) {
            // Diagonal X brace across rear hoop
            beam(mb, -(xR - 0.03f * kw), topY, zR, (xR - 0.03f * kw), 0.90f, zR, 0.022f, 0.022f, cageRColor(), 0.80f)
            beam(mb, (xR - 0.03f * kw), topY, zR, -(xR - 0.03f * kw), 0.90f, zR, 0.022f, 0.022f, cageRColor(), 0.80f)
            // Cage mesh roof panel
            mb.addBox(0f, topY + 0.02f, -0.40f * kz, 0.62f * kw, 0.015f, 0.86f * kz, CARBON.r, CARBON.g, CARBON.b, 0.60f)
            mb.addBox(0f, topY + 0.04f, -0.40f * kz, 0.10f, 0.012f, 0.70f * kz, acc.r, acc.g, acc.b, 0.90f)
            // Nav light on the cage
            mb.addBox(0f, topY + 0.12f, zR, 0.07f, 0.06f, 0.07f, WHITE_LIGHT.r, WHITE_LIGHT.g, WHITE_LIGHT.b, 1.70f)
            beam(mb, 0f, topY + 0.04f, zR, 0f, topY + 0.10f, zR, 0.02f, 0.02f, DARK, 0.60f)
            // Stern flag pole with lime flag
            beam(mb, 0.84f * kw, 0.78f, -2.80f * kz, 0.84f * kw, 2.35f, -2.86f * kz, 0.016f, 0.016f, DARK, 0.60f)
            mb.addBox(0.84f * kw - 0.11f, 2.24f, -2.86f * kz, 0.11f, 0.08f, 0.012f, acc.r, acc.g, acc.b, 0.90f)
            // Spray rails, bow tow eye, grab handles, bow lights
            for (i in 0 until full.size - 1) {
                val a = full[i]; val b = full[i + 1]
                if (a.z < 0.5f * kz) continue
                for (side in -1..1 step 2) {
                    val x = side.toFloat()
                    beam(
                        mb, x * (a.halfW * a.deckW + 0.012f), a.deckY - 0.02f, a.z,
                        x * (b.halfW * b.deckW + 0.012f), b.deckY - 0.02f, b.z,
                        0.04f, 0.025f, CARBON, 0.70f
                    )
                }
            }
            mb.addBox(0f, 0.66f, 3.12f * kz, 0.07f, 0.07f, 0.03f, CHROME.r, CHROME.g, CHROME.b, 0.92f)
            for (side in -1..1 step 2) {
                val x = side.toFloat()
                beam(mb, x * 0.62f * kw, 0.88f, 0.86f * kz, x * 0.62f * kw, 0.88f, 1.22f * kz, 0.025f, 0.025f, acc, 0.88f)
            }
        }
        // Bow nav lights
        val nb = hullAt(full, 2.55f * kz)
        val nxx = nb.halfW * nb.deckW + 0.03f
        mb.addBox(-nxx, nb.deckY + 0.05f, 2.55f * kz, 0.045f, 0.05f, 0.11f, RED_LIGHT.r, RED_LIGHT.g, RED_LIGHT.b, 1.70f)
        mb.addBox(nxx, nb.deckY + 0.05f, 2.55f * kz, 0.045f, 0.05f, 0.11f, GREEN_LIGHT.r, GREEN_LIGHT.g, GREEN_LIGHT.b, 1.70f)
    }

    private fun cageRColor() = C(0.26f, 0.30f, 0.28f)

    fun uploadToGpu(boat: Boat, lod: VehicleLod = VehicleLod.LOD0): GpuBoatModel {
        val cpu = buildCpuModel(boat, lod)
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
