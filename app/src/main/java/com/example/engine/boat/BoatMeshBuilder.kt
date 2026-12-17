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
        val hull = MeshBuilder(if (detailed) 2600 else 500, if (detailed) 5200 else 1000)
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
            BoatHullType.SPEEDBOAT -> buildSleekMonohull(hull, boat, halfL, halfW, detailed, hr, hg, hb, dr, dg, db, ar, ag, ab)
            BoatHullType.HYDROPLANE -> buildHydroplaneHull(hull, halfL, halfW, hr, hg, hb, dr, dg, db, ar, ag, ab)
            BoatHullType.OFFSHORE -> buildSleekMonohull(hull, boat, halfL, halfW, detailed, hr, hg, hb, dr, dg, db, ar, ag, ab)
            BoatHullType.JET_BOAT -> buildSleekMonohull(hull, boat, halfL, halfW, detailed, hr, hg, hb, dr, dg, db, ar, ag, ab)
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

    /**
     * High-detail remastered monohull for SPEEDBOAT / OFFSHORE / JET_BOAT.
     * A smooth multi-station hard-chine V hull, cambered deck, transom, rub rails,
     * cockpit tub, dash, seats, engine hatch, bow rails, cleats and class lighting.
     * LOD1 uses fewer stations and only the silhouette-critical parts.
     */
    private fun buildSleekMonohull(
        mb: MeshBuilder,
        boat: Boat,
        halfL: Float,
        halfW: Float,
        detailed: Boolean,
        hr: Float, hg: Float, hb: Float,
        dr: Float, dg: Float, db: Float,
        ar: Float, ag: Float, ab: Float
    ) {
        val wf = when (boat.hullType) {
            BoatHullType.SPEEDBOAT -> floatArrayOf(0.86f, 0.95f, 1.0f, 1.0f, 0.98f, 0.91f, 0.80f, 0.62f, 0.39f, 0.19f, 0.04f)
            BoatHullType.OFFSHORE -> floatArrayOf(0.88f, 0.96f, 1.0f, 1.0f, 0.985f, 0.93f, 0.83f, 0.68f, 0.47f, 0.25f, 0.06f)
            else -> floatArrayOf(0.90f, 0.98f, 1.0f, 0.99f, 0.98f, 0.96f, 0.90f, 0.76f, 0.55f, 0.30f, 0.08f)
        }
        val df = when (boat.hullType) {
            BoatHullType.SPEEDBOAT -> floatArrayOf(0.76f, 0.78f, 0.80f, 0.82f, 0.85f, 0.89f, 0.93f, 0.96f, 0.97f, 0.94f, 0.88f)
            BoatHullType.OFFSHORE -> floatArrayOf(0.86f, 0.90f, 0.94f, 0.98f, 1.01f, 1.04f, 1.07f, 1.09f, 1.08f, 1.04f, 0.95f)
            else -> floatArrayOf(0.72f, 0.75f, 0.78f, 0.81f, 0.84f, 0.87f, 0.88f, 0.88f, 0.85f, 0.80f, 0.74f)
        }
        val kf = when (boat.hullType) {
            BoatHullType.SPEEDBOAT -> floatArrayOf(-0.24f, -0.34f, -0.39f, -0.39f, -0.36f, -0.29f, -0.17f, 0.00f, 0.20f, 0.40f, 0.62f)
            BoatHullType.OFFSHORE -> floatArrayOf(-0.30f, -0.42f, -0.47f, -0.48f, -0.46f, -0.38f, -0.24f, -0.04f, 0.20f, 0.44f, 0.68f)
            else -> floatArrayOf(-0.20f, -0.27f, -0.30f, -0.30f, -0.28f, -0.22f, -0.11f, 0.04f, 0.22f, 0.40f, 0.56f)
        }
        val stationCount = if (detailed) 25 else 9
        fun sample(arr: FloatArray, t: Float): Float {
            val p = t.coerceIn(0f, 1f) * (arr.size - 1)
            val i = p.toInt().coerceAtMost(arr.size - 2)
            val f = p - i
            return arr[i] + (arr[i + 1] - arr[i]) * f
        }
        fun widthAt(t: Float) = halfW * sample(wf, t)
        fun deckAt(t: Float) = sample(df, t)
        fun keelAt(t: Float) = sample(kf, t)
        fun zAt(t: Float) = -halfL + 2f * halfL * t

        // Hull rings run from +X gunwale down around the keel to -X gunwale (13 points).
        val xs = floatArrayOf(0f, 0.22f, 0.58f, 0.94f, 0.985f, 1.025f, 1.0f)
        val ys = floatArrayOf(0f, 0.05f, 0.20f, 0.30f, 0.56f, 0.80f, 1.0f)
        fun ringAt(t: Float): Array<FloatArray> {
            val w = widthAt(t)
            val d = deckAt(t)
            val k = keelAt(t)
            val h = d - k
            val z = zAt(t)
            val out = Array(13) { FloatArray(3) }
            for (j in 0..6) {
                val x = w * xs[j]
                val y = k + h * ys[j]
                out[j][0] = x; out[j][1] = y; out[j][2] = z
                val m = 12 - j
                out[m][0] = -x; out[m][1] = y; out[m][2] = z
            }
            return out
        }
        fun axisRef(ta: Float, tb: Float): FloatArray {
            val tm = (ta + tb) * 0.5f
            return floatArrayOf(0f, (deckAt(tm) + keelAt(tm)) * 0.5f, zAt(tm))
        }
        for (s in 0 until stationCount - 1) {
            val ta = s.toFloat() / (stationCount - 1)
            val tb = (s + 1).toFloat() / (stationCount - 1)
            val ra = ringAt(ta)
            val rb = ringAt(tb)
            val ref = axisRef(ta, tb)
            for (i in 0 until 12) {
                val p0 = ra[i]; val p1 = ra[i + 1]; val p2 = rb[i + 1]; val p3 = rb[i]
                val bottomShade = if (i >= 3) 0.70f else 1.0f
                val gloss = if (i >= 3) 0.72f else 0.90f
                emitHullQuad(mb, p0, p1, p2, p3, ref, hr * bottomShade, hg * bottomShade, hb * bottomShade, gloss)
            }
            // Cambered deck surface with 4 transverse strips (crown at centreline)
            val deckRef = floatArrayOf(0f, (deckAt((ta + tb) * 0.5f) - 0.8f), zAt((ta + tb) * 0.5f))
            val cols = 4
            for (c in 0 until cols) {
                val fa = -0.955f + 1.91f * c / cols
                val fb = -0.955f + 1.91f * (c + 1) / cols
                val wa = widthAt(ta); val wb = widthAt(tb)
                val p0 = floatArrayOf(wa * fa, deckAt(ta) + 0.02f + 0.05f * (1f - fa * fa), zAt(ta))
                val p1 = floatArrayOf(wa * fb, deckAt(ta) + 0.02f + 0.05f * (1f - fb * fb), zAt(ta))
                val p2 = floatArrayOf(wb * fb, deckAt(tb) + 0.02f + 0.05f * (1f - fb * fb), zAt(tb))
                val p3 = floatArrayOf(wb * fa, deckAt(tb) + 0.02f + 0.05f * (1f - fa * fa), zAt(tb))
                emitHullQuad(mb, p0, p1, p2, p3, deckRef, dr, dg, db, 0.88f)
            }
            // Raised rub rail along both gunwales
            if (detailed || s % 2 == 0) {
                val segLen = (zAt(tb) - zAt(ta)) * 0.52f
                val zm = (zAt(ta) + zAt(tb)) * 0.5f
                for (side in floatArrayOf(-1f, 1f)) {
                    val wm = (widthAt(ta) + widthAt(tb)) * 0.5f
                    val ym = (deckAt(ta) + deckAt(tb)) * 0.5f
                    mb.addBox(side * wm * 1.008f, ym - 0.015f, zm, 0.045f, 0.055f, segLen, dr * 0.86f, dg * 0.86f, db * 0.86f, 0.72f)
                }
            }
        }
        // Transom cap closing the stern
        val r0 = ringAt(0f)
        val tW = widthAt(0f); val tD = deckAt(0f); val tK = keelAt(0f); val tZ = zAt(0f) - 0.01f
        emitHullQuad(
            mb,
            floatArrayOf(-tW, tD, tZ), floatArrayOf(tW, tD, tZ),
            floatArrayOf(tW * 0.96f, (tD + tK) * 0.52f, tZ), floatArrayOf(tW * 0.20f, (tD + tK) * 0.52f, tZ),
            floatArrayOf(0f, tD, tZ - 1f), hr * 0.84f, hg * 0.84f, hb * 0.84f, 0.82f
        )
        emitHullQuad(
            mb,
            floatArrayOf(-tW, tD, tZ), floatArrayOf(-tW * 0.20f, (tD + tK) * 0.52f, tZ),
            floatArrayOf(-tW * 0.96f, (tD + tK) * 0.52f, tZ), floatArrayOf(tW * 0.96f, (tD + tK) * 0.52f, tZ),
            floatArrayOf(0f, tD, tZ - 1f), hr * 0.84f, hg * 0.84f, hb * 0.84f, 0.82f
        )
        // Lower V transom panels
        emitHullQuad(
            mb, floatArrayOf(-tW * 0.96f, (tD + tK) * 0.52f, tZ), floatArrayOf(tW * 0.96f, (tD + tK) * 0.52f, tZ),
            floatArrayOf(0f, tK, tZ), floatArrayOf(0f, tK, tZ),
            floatArrayOf(0f, tK, tZ - 1f), hr * 0.62f, hg * 0.62f, hb * 0.62f, 0.68f
        )
        @Suppress("UNUSED_VARIABLE")
        val unusedRing = r0

        // Racing centre stripe running down the cambered deck
        val stripeEnd = if (boat.hullType == BoatHullType.JET_BOAT) 0.70f else 0.76f
        val stripeSteps = if (detailed) 12 else 5
        for (k in 0 until stripeSteps) {
            val ta = 0.06f + (stripeEnd - 0.06f) * k / stripeSteps
            val tb = 0.06f + (stripeEnd - 0.06f) * (k + 1) / stripeSteps
            val za = zAt(ta); val zb = zAt(tb)
            val ya = deckAt(ta) + 0.082f; val yb = deckAt(tb) + 0.082f
            val sw = (if (detailed) 0.13f else 0.16f).coerceAtMost(widthAt(ta) * 0.4f)
            val ref = floatArrayOf(0f, (ya + yb) * 0.5f - 0.6f, (za + zb) * 0.5f)
            emitHullQuad(mb, floatArrayOf(-sw, ya, za), floatArrayOf(sw, ya, za), floatArrayOf(sw * 0.86f, yb, zb), floatArrayOf(-sw * 0.86f, yb, zb), ref, ar, ag, ab, 0.92f)
        }

        // Cockpit, dash, seats and engine hatch (full detail LOD0 only)
        val midT = 0.45f
        val deckMid = deckAt(midT)
        val zMid = zAt(midT)
        if (detailed) {
            val interiorR = dr * 0.10f + 0.05f
            val interiorG = dg * 0.10f + 0.055f
            val interiorB = db * 0.10f + 0.065f
            // recessed-look cockpit tub with coaming lip
            mb.addBox(0f, deckMid + 0.06f, zMid - 0.55f, halfW * 0.60f, 0.045f, halfL * 0.28f, interiorR, interiorG, interiorB, 0.35f)
            for (side in floatArrayOf(-1f, 1f)) {
                mb.addBox(side * halfW * 0.61f, deckMid + 0.11f, zMid - 0.55f, 0.055f, 0.075f, halfL * 0.29f, dr, dg, db, 0.86f)
                // bucket seats with backrests and headrests
                val sx = side * halfW * 0.31f
                mb.addBox(sx, deckMid + 0.17f, zMid - 0.42f, halfW * 0.21f, 0.12f, halfL * 0.105f, 0.88f, 0.89f, 0.92f, 0.40f, topR = 0.07f, topG = 0.075f, topB = 0.09f)
                mb.addBox(sx, deckMid + 0.36f, zMid - 0.66f, halfW * 0.21f, 0.25f, 0.11f, 0.08f, 0.085f, 0.10f, 0.42f, topR = ar * 0.85f, topG = ag * 0.85f, topB = ab * 0.85f)
                mb.addBox(sx, deckMid + 0.66f, zMid - 0.70f, halfW * 0.12f, 0.09f, 0.075f, 0.10f, 0.11f, 0.13f, 0.42f)
            }
            // dashboard cowl + steering wheel (speedboat/offshore) or jet helm
            mb.addBox(0f, deckMid + 0.18f, zMid + 0.08f, halfW * 0.52f, 0.12f, 0.16f, 0.09f, 0.10f, 0.12f, 0.45f, topR = dr * 0.85f, topG = dg * 0.85f, topB = db * 0.85f)
            mb.addBox(-halfW * 0.28f, deckMid + 0.29f, zMid - 0.06f, 0.15f, 0.15f, 0.035f, 0.06f, 0.065f, 0.08f, 0.55f)
            mb.addBox(-halfW * 0.28f, deckMid + 0.29f, zMid - 0.06f, 0.035f, 0.035f, 0.045f, ar, ag, ab, 0.85f)
            // wraparound windshield tinted glass in a metallic frame
            val wsZ = zMid + 0.58f
            val wsY = deckMid + 0.25f
            mb.addBox(0f, wsY, wsZ, halfW * 0.58f, 0.20f, 0.05f, 0.055f, 0.10f, 0.17f, 0.96f)
            for (side in floatArrayOf(-1f, 1f)) {
                mb.addBox(side * halfW * 0.60f, wsY - 0.01f, wsZ - 0.02f, 0.036f, 0.225f, 0.06f, 0.18f, 0.20f, 0.24f, 0.82f)
            }
            mb.addBox(0f, wsY + 0.215f, wsZ, halfW * 0.61f, 0.032f, 0.06f, 0.18f, 0.20f, 0.24f, 0.82f)

            // Engine hatch / sunpad with vents and twin scoops
            val hatchT = 0.18f
            val hatchZ = zAt(hatchT)
            val hatchY = deckAt(hatchT)
            val hatchHalf = halfL * (if (boat.hullType == BoatHullType.OFFSHORE) 0.23f else 0.20f)
            mb.addBox(0f, hatchY + 0.085f, hatchZ - halfL * 0.10f, halfW * 0.68f, 0.075f, hatchHalf, dr * 0.94f, dg * 0.94f, db * 0.94f, 0.88f, topR = dr, topG = dg, topB = db)
            for (side in floatArrayOf(-1f, 1f)) {
                mb.addBox(side * halfW * 0.38f, hatchY + 0.175f, hatchZ - halfL * 0.04f, halfW * 0.12f, 0.035f, halfL * 0.065f, 0.06f, 0.07f, 0.09f, 0.60f)
                mb.addBox(side * halfW * 0.38f, hatchY + 0.190f, hatchZ + halfL * 0.018f, halfW * 0.10f, 0.012f, 0.022f, ar, ag, ab, 1.15f)
                // side air intakes just ahead of hatch
                mb.addBox(side * (widthAt(0.30f) * 0.985f + 0.015f), deckAt(0.30f) - 0.14f, zAt(0.30f), 0.035f, 0.085f, halfL * 0.10f, 0.055f, 0.065f, 0.085f, 0.55f)
                mb.addBox(side * (widthAt(0.30f) * 1.005f + 0.015f), deckAt(0.30f) - 0.065f, zAt(0.30f), 0.024f, 0.018f, halfL * 0.105f, ar, ag, ab, 0.92f)
            }
            // swim platform + stainless grab rail
            val zStern = zAt(0.0f)
            mb.addBox(0f, tD - 0.10f, zStern - 0.25f, halfW * 0.80f, 0.055f, 0.28f, 0.62f, 0.42f, 0.24f, 0.20f)
            mb.addBox(0f, tD + 0.08f, zStern - 0.16f, halfW * 0.52f, 0.030f, 0.03f, 0.80f, 0.83f, 0.88f, 0.92f)
            // bow rail stanchions + top rail
            for (side in floatArrayOf(-1f, 1f)) {
                for (k in 0..3) {
                    val tt = 0.64f + k * 0.09f
                    val bx = side * widthAt(tt) * 0.86f
                    val by = deckAt(tt) + 0.06f
                    val bz = zAt(tt)
                    mb.addBox(bx, by + 0.12f, bz, 0.025f, 0.13f, 0.025f, 0.86f, 0.89f, 0.94f, 0.94f)
                    if (k > 0) {
                        val pt = 0.64f + (k - 1) * 0.09f
                        val pz = zAt(pt); val py = deckAt(pt) + 0.31f
                        mb.addBox((bx + side * widthAt(pt) * 0.86f) * 0.5f, (by + py) * 0.5f + 0.04f, (bz + pz) * 0.5f, 0.024f, 0.024f, (bz - pz) * 0.52f, 0.86f, 0.89f, 0.94f, 0.94f)
                    }
                }
                // cleats and rub strakes
                for (k in 0..1) {
                    val tt = if (k == 0) 0.60f else 0.14f
                    mb.addBox(side * widthAt(tt) * 0.86f, deckAt(tt) + 0.085f, zAt(tt), 0.035f, 0.035f, 0.13f, 0.86f, 0.89f, 0.94f, 0.94f)
                }
                // long racing accent flash on the topsides
                for (k in 0..2) {
                    val tt = 0.16f + k * 0.13f
                    val w = widthAt(tt)
                    val y = keelAt(tt) + (deckAt(tt) - keelAt(tt)) * 0.66f
                    mb.addBox(side * (w * 1.018f + 0.012f), y, zAt(tt), 0.024f, 0.060f, halfL * 0.115f, ar, ag, ab, 0.92f)
                }
                // navigation light at the bow shoulder
                val nt = 0.84f
                val navR = if (side < 0f) 1.0f else 0.12f
                val navG = if (side > 0f) 1.0f else 0.18f
                mb.addBox(side * widthAt(nt) * 0.72f, deckAt(nt) + 0.07f, zAt(nt), 0.065f, 0.05f, 0.10f, navR, navG, 0.22f, 1.65f)
            }
            // transom stainless boarding ladder rungs
            for (k in 0..2) {
                mb.addBox(halfW * 0.34f, tD - 0.22f - k * 0.16f, tZ - 0.08f, 0.18f, 0.02f, 0.035f, 0.82f, 0.85f, 0.90f, 0.92f)
            }
        }

        // Jet-boat open roll cage is kept lightweight and present on both LODs
        if (boat.hullType == BoatHullType.JET_BOAT) {
            val cageY = deckAt(0.45f) + 0.70f
            val zA = zAt(0.34f); val zB = zAt(0.56f)
            for (side in floatArrayOf(-1f, 1f)) {
                val x = side * halfW * 0.73f
                mb.addBox(x, cageY - 0.20f, zA, 0.045f, 0.44f, 0.055f, dr * 0.9f, dg * 0.9f, db * 0.9f, 0.86f)
                mb.addBox(x, cageY - 0.20f, zB, 0.045f, 0.44f, 0.055f, dr * 0.9f, dg * 0.9f, db * 0.9f, 0.86f)
            }
            mb.addBox(0f, cageY + 0.24f, zA, halfW * 0.76f, 0.045f, 0.06f, ar, ag, ab, 1.45f)
            mb.addBox(0f, cageY + 0.24f, zB, halfW * 0.76f, 0.045f, 0.06f, ar, ag, ab, 1.45f)
        }
    }

    /** Adds a flat hull quad whose winding and normal are fixed to face away from [ref]. */
    private fun emitHullQuad(
        mb: MeshBuilder,
        p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
        ref: FloatArray,
        r: Float, g: Float, b: Float, mat: Float
    ) {
        var ax = p1[0] - p0[0]; var ay = p1[1] - p0[1]; var az = p1[2] - p0[2]
        var bx = p2[0] - p0[0]; var by = p2[1] - p0[1]; var bz = p2[2] - p0[2]
        var nx = ay * bz - az * by; var ny = az * bx - ax * bz; var nz = ax * by - ay * bx
        val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-6f) return
        nx /= len; ny /= len; nz /= len
        val cx = (p0[0] + p1[0] + p2[0] + p3[0]) * 0.25f - ref[0]
        val cy = (p0[1] + p1[1] + p2[1] + p3[1]) * 0.25f - ref[1]
        val cz = (p0[2] + p1[2] + p2[2] + p3[2]) * 0.25f - ref[2]
        if (nx * cx + ny * cy + nz * cz < 0f) {
            val tx = p1[0]; val ty = p1[1]; val tz = p1[2]
            p1[0] = p3[0]; p1[1] = p3[1]; p1[2] = p3[2]
            p3[0] = tx; p3[1] = ty; p3[2] = tz
            nx = -nx; ny = -ny; nz = -nz
        }
        mb.addQuad(
            p0[0], p0[1], p0[2], 0f, 0f,
            p1[0], p1[1], p1[2], 0f, 1f,
            p2[0], p2[1], p2[2], 1f, 1f,
            p3[0], p3[1], p3[2], 1f, 0f,
            nx, ny, nz, r, g, b, mat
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
