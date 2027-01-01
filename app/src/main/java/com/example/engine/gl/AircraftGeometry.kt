package com.example.engine.gl

import com.example.model.Aircraft
import com.example.model.AircraftAirframeStyle
import com.example.model.AircraftCategory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private class Pal(val r: Float, val g: Float, val b: Float)

private class Cols(ac: Aircraft) {
    val arr: Array<Pal> = arrayOf(
        Pal(ac.primaryColor.red, ac.primaryColor.green, ac.primaryColor.blue),      // 0 primary
        Pal(ac.secondaryColor.red, ac.secondaryColor.green, ac.secondaryColor.blue),// 1 secondary
        Pal(ac.accentColor.red, ac.accentColor.green, ac.accentColor.blue),         // 2 accent
        Pal(0.10f, 0.20f, 0.34f),                                                   // 3 glass
        Pal(0.80f, 0.83f, 0.88f),                                                   // 4 metal light
        Pal(0.22f, 0.25f, 0.30f),                                                   // 5 metal dark
        Pal(0.045f, 0.045f, 0.05f),                                                 // 6 rubber
        Pal(0.94f, 0.95f, 0.97f),                                                   // 7 white
        Pal(0.03f, 0.035f, 0.045f),                                                 // 8 intake black
        Pal(1.0f, 0.72f, 0.36f)                                                     // 9 warm glow
    )
    operator fun get(i: Int): Pal = arr[i]
}

private const val MAT_PAINT = 0.48f
private const val MAT_METAL = 0.86f
private const val MAT_GLASS = 0.92f
private const val MAT_RUBBER = 0.10f
private const val MAT_MATTE = 0.16f
private const val MAT_EMISSIVE = 1.95f

private val PROF_U = floatArrayOf(0f, 0.10f, 0.36f, 0.72f, 1f, 0.72f, 0.36f, 0.10f)
private val PROF_F = floatArrayOf(0f, 0.55f, 0.95f, 0.55f, 0.02f, -0.28f, -0.42f, -0.28f)

private fun vert(
    mb: MeshBuilder, x: Float, y: Float, z: Float,
    nx: Float, ny: Float, nz: Float, pal: Pal, mat: Float
): Int {
    val l = sqrt(nx * nx + ny * ny + nz * nz)
    val ix = if (l > 1e-6f) nx / l else 0f
    val iy = if (l > 1e-6f) ny / l else 1f
    val iz = if (l > 1e-6f) nz / l else 0f
    return mb.addVertex(x, y, z, ix, iy, iz, 0f, 0f, pal.r, pal.g, pal.b, mat)
}

private fun quad(mb: MeshBuilder, i0: Int, i1: Int, i2: Int, i3: Int) {
    mb.addTriangle(i0, i1, i2)
    mb.addTriangle(i0, i2, i3)
}

private fun addTube(
    mb: MeshBuilder, pal: Pal, mat: Float,
    x0: Float, y0: Float, z0: Float,
    x1: Float, y1: Float, z1: Float,
    r0: Float, r1: Float, sides: Int,
    cap0: Boolean = false, cap1: Boolean = false
) {
    val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
    val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
    val ax = dx / len; val ay = dy / len; val az = dz / len
    val ux: Float; val uy: Float; val uz: Float
    if (abs(ay) < 0.9f) {
        val l = sqrt(ax * ax + az * az).coerceAtLeast(1e-5f)
        ux = -az / l; uy = 0f; uz = ax / l
    } else {
        ux = 1f; uy = 0f; uz = 0f
    }
    val vx = ay * uz - az * uy
    val vy = az * ux - ax * uz
    val vz = ax * uy - ay * ux
    val ring0 = IntArray(sides)
    val ring1 = IntArray(sides)
    for (j in 0 until sides) {
        val a = (2.0 * PI * j / sides).toFloat()
        val c = cos(a); val s = sin(a)
        val rx = c * ux + s * vx
        val ry = c * uy + s * vy
        val rz = c * uz + s * vz
        ring0[j] = vert(mb, x0 + rx * r0, y0 + ry * r0, z0 + rz * r0, rx, ry, rz, pal, mat)
        ring1[j] = vert(mb, x1 + rx * r1, y1 + ry * r1, z1 + rz * r1, rx, ry, rz, pal, mat)
    }
    for (j in 0 until sides) {
        val k = (j + 1) % sides
        quad(mb, ring0[j], ring0[k], ring1[k], ring1[j])
    }
    if (cap0) {
        val c = vert(mb, x0, y0, z0, -ax, -ay, -az, pal, mat)
        for (j in 0 until sides) {
            val k = (j + 1) % sides
            mb.addTriangle(c, ring0[k], ring0[j])
        }
    }
    if (cap1) {
        val c = vert(mb, x1, y1, z1, ax, ay, az, pal, mat)
        for (j in 0 until sides) {
            val k = (j + 1) % sides
            mb.addTriangle(c, ring1[j], ring1[k])
        }
    }
}

private fun addLoftZ(
    mb: MeshBuilder, cols: Cols, mat: Float,
    zs: FloatArray, rxs: FloatArray, rys: FloatArray, yOffs: FloatArray,
    sides: Int, xOff: Float = 0f, colorAt: (Float, Float) -> Int
) {
    val n = zs.size
    val rings = Array(n) { IntArray(sides) }
    val last = (n - 1).toFloat()
    for (i in 0 until n) {
        val t = i / last
        val rx = max(rxs[i], 1e-4f)
        val ry = max(rys[i], 1e-4f)
        for (j in 0 until sides) {
            val a = (2.0 * PI * j / sides).toFloat()
            val c = cos(a); val s = sin(a)
            val idx = colorAt(t, s)
            rings[i][j] = vert(mb, xOff + rx * c, yOffs[i] + ry * s, zs[i], c / rx, s / ry, 0f, cols[idx], mat)
        }
    }
    for (i in 0 until n - 1) {
        for (j in 0 until sides) {
            val k = (j + 1) % sides
            quad(mb, rings[i][j], rings[i + 1][j], rings[i + 1][k], rings[i][k])
        }
    }
    val cf = colorAt(0f, 0f)
    val cFront = vert(mb, xOff, yOffs[0], zs[0], 0f, 0f, 1f, cols[cf], mat)
    for (j in 0 until sides) {
        val k = (j + 1) % sides
        mb.addTriangle(cFront, rings[0][j], rings[0][k])
    }
    val cb = colorAt(1f, 0f)
    val cBack = vert(mb, xOff, yOffs[n - 1], zs[n - 1], 0f, 0f, -1f, cols[cb], mat)
    for (j in 0 until sides) {
        val k = (j + 1) % sides
        mb.addTriangle(cBack, rings[n - 1][k], rings[n - 1][j])
    }
}

private fun discAxis(
    mb: MeshBuilder, cols: Cols, idx: Int, mat: Float,
    cx: Float, cy: Float, cz: Float, r: Float,
    axis: Int, dir: Float, sides: Int = 14
) {
    val pal = cols[idx]
    val nx: Float; val ny: Float; val nz: Float
    if (axis == 0) { nx = dir; ny = 0f; nz = 0f }
    else if (axis == 1) { nx = 0f; ny = dir; nz = 0f }
    else { nx = 0f; ny = 0f; nz = dir }
    val c = vert(mb, cx, cy, cz, nx, ny, nz, pal, mat)
    val ring = IntArray(sides)
    for (j in 0 until sides) {
        val a = (2.0 * PI * j / sides).toFloat()
        val u = cos(a) * r; val v = sin(a) * r
        val px: Float; val py: Float; val pz: Float
        if (axis == 0) { px = cx; py = cy + u; pz = cz + v }
        else if (axis == 1) { px = cx + u; py = cy; pz = cz + v }
        else { px = cx + u; py = cy + v; pz = cz }
        ring[j] = vert(mb, px, py, pz, nx, ny, nz, pal, mat)
    }
    for (j in 0 until sides) {
        val k = (j + 1) % sides
        if (dir > 0f) mb.addTriangle(c, ring[j], ring[k]) else mb.addTriangle(c, ring[k], ring[j])
    }
}

private fun addEllipsoid(
    mb: MeshBuilder, pal: Pal, mat: Float,
    cx: Float, cy: Float, cz: Float,
    rx: Float, ry: Float, rz: Float,
    segU: Int = 10, segV: Int = 5
) {
    val rings = ArrayList<IntArray>()
    for (v in 1 until segV) {
        val lat = (-PI / 2.0 + PI * v / segV).toFloat()
        val cl = cos(lat); val sl = sin(lat)
        val ring = IntArray(segU)
        for (u in 0 until segU) {
            val a = (2.0 * PI * u / segU).toFloat()
            val ox = rx * cl * cos(a)
            val oy = ry * sl
            val oz = rz * cl * sin(a)
            ring[u] = vert(
                mb, cx + ox, cy + oy, cz + oz,
                ox / (rx * rx), oy / (ry * ry), oz / (rz * rz), pal, mat
            )
        }
        rings.add(ring)
    }
    for (r in 0 until rings.size - 1) {
        val a = rings[r]; val b = rings[r + 1]
        for (u in 0 until segU) {
            val k = (u + 1) % segU
            quad(mb, a[u], b[u], b[k], a[k])
        }
    }
    val top = vert(mb, cx, cy + ry, cz, 0f, 1f, 0f, pal, mat)
    val bot = vert(mb, cx, cy - ry, cz, 0f, -1f, 0f, pal, mat)
    val first = rings[0]; val last = rings[rings.size - 1]
    for (u in 0 until segU) {
        val k = (u + 1) % segU
        mb.addTriangle(bot, first[k], first[u])
        mb.addTriangle(top, last[u], last[k])
    }
}

private fun addSurface(
    mb: MeshBuilder, cols: Cols, mat: Float,
    ox: Float, oy: Float, oz: Float,
    dx: Float, dy: Float, dz: Float,
    rootChord: Float, tipChord: Float,
    thick: Float, tipThick: Float,
    vertical: Boolean,
    stations: Int,
    colorAt: (Float, Int) -> Int,
    capRoot: Boolean = false,
    capTip: Boolean = false,
    capColor: Int = -1
) {
    val ids = IntArray(stations * 8)
    val pos = FloatArray(stations * 8 * 3)
    for (i in 0 until stations) {
        val s = i / (stations - 1).toFloat()
        val ch = rootChord + (tipChord - rootChord) * s
        val th = thick + (tipThick - thick) * s
        val lex = ox + dx * s
        val ley = oy + dy * s
        val lez = oz + dz * s
        for (k in 0 until 8) {
            val u = PROF_U[k]; val f = PROF_F[k]
            val px: Float; val py: Float; val pz: Float
            if (vertical) {
                px = lex + f * th; py = ley; pz = lez - u * ch
            } else {
                px = lex; py = ley + f * th; pz = lez - u * ch
            }
            val kn = (k + 1) % 8; val kp = (k + 7) % 8
            val du = PROF_U[kn] - PROF_U[kp]
            val df = PROF_F[kn] - PROF_F[kp]
            val nx: Float; val ny: Float; val nz: Float
            if (vertical) { nx = ch * du; ny = 0f; nz = th * df }
            else { nx = 0f; ny = ch * du; nz = th * df }
            val vi = vert(mb, px, py, pz, nx, ny, nz, cols[colorAt(s, k)], mat)
            ids[i * 8 + k] = vi
            val b = (i * 8 + k) * 3
            pos[b] = px; pos[b + 1] = py; pos[b + 2] = pz
        }
    }
    for (i in 0 until stations - 1) {
        for (k in 0 until 8) {
            val k2 = (k + 1) % 8
            val a = ids[i * 8 + k]
            val b = ids[(i + 1) * 8 + k]
            val c = ids[(i + 1) * 8 + k2]
            val d = ids[i * 8 + k2]
            val ai = (i * 8 + k) * 3
            val bi = ((i + 1) * 8 + k) * 3
            val ci = ((i + 1) * 8 + k2) * 3
            val di = (i * 8 + k2) * 3
            val e1x = pos[di] - pos[ai]; val e1y = pos[di + 1] - pos[ai + 1]; val e1z = pos[di + 2] - pos[ai + 2]
            val e2x = pos[bi] - pos[ai]; val e2y = pos[bi + 1] - pos[ai + 1]; val e2z = pos[bi + 2] - pos[ai + 2]
            val gx = e1y * e2z - e1z * e2y
            val gy = e1z * e2x - e1x * e2z
            val gz = e1x * e2y - e1y * e2x
            val nx: Float; val ny: Float; val nz: Float
            if (vertical) {
                nx = chDf(pos, ai, bi, ci, di, true)
                ny = 0f
                nz = chDf(pos, ai, bi, ci, di, false)
            } else {
                nx = 0f
                ny = chDf(pos, ai, bi, ci, di, true)
                nz = chDf(pos, ai, bi, ci, di, false)
            }
            if (gx * nx + gy * ny + gz * nz >= 0f) quad(mb, a, b, c, d) else quad(mb, a, d, c, b)
        }
    }
    fun cap(i: Int, dirSign: Float) {
        val s = i / (stations - 1).toFloat()
        val ch = rootChord + (tipChord - rootChord) * s
        val lex = ox + dx * s; val ley = oy + dy * s; val lez = oz + dz * s
        val ci = if (capColor >= 0) capColor else colorAt(s, 0)
        val sl = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
        val c = vert(
            mb, lex, ley, lez - ch * 0.40f,
            dirSign * dx / sl, dirSign * dy / sl, dirSign * dz / sl, cols[ci], mat
        )
        for (k in 0 until 8) {
            val k2 = (k + 1) % 8
            mb.addTriangle(c, ids[i * 8 + k], ids[i * 8 + k2])
        }
    }
    if (capRoot) cap(0, -1f)
    if (capTip) cap(stations - 1, 1f)
}

private fun chDf(pos: FloatArray, ai: Int, bi: Int, ci: Int, di: Int, isT: Boolean): Float {
    // average of upper/lower surface analytic normal components from precomputed chord/thickness is
    // approximated by the cross of chord edge and span edge (sign handled by caller comparison).
    val c0 = if (isT) 1 else 2
    val e1x = pos[di] - pos[ai]; val e1y = pos[di + c0] - pos[ai + c0]
    val e2x = pos[bi] - pos[ai]; val e2y = pos[bi + c0] - pos[ai + c0]
    return if (isT) e1y - e2y else e1x - e2x
}

private fun discX(mb: MeshBuilder, cols: Cols, idx: Int, mat: Float, x: Float, cy: Float, cz: Float, r: Float, dirX: Float, sides: Int) =
    discAxis(mb, cols, idx, mat, x, cy, cz, r, 0, dirX, sides)

private fun addWheel(
    mb: MeshBuilder, cols: Cols,
    cx: Float, cy: Float, cz: Float, r: Float, w: Float,
    hubIdx: Int, sides: Int = 12
) {
    addTube(mb, cols[6], MAT_RUBBER, cx - w * 0.5f, cy, cz, cx + w * 0.5f, cy, cz, r, r, sides)
    val rimR = r * 0.60f
    for (side in floatArrayOf(-1f, 1f)) {
        val xOut = cx + side * w * 0.5f
        val xIn = cx + side * w * 0.22f
        val ro = IntArray(sides); val ri = IntArray(sides)
        for (j in 0 until sides) {
            val a = (2.0 * PI * j / sides).toFloat()
            val ca = cos(a); val sa = sin(a)
            ro[j] = vert(mb, xOut, cy + ca * r, cz + sa * r, side, 0f, 0f, cols[6], MAT_RUBBER)
            ri[j] = vert(mb, xOut, cy + ca * rimR, cz + sa * rimR, side, 0f, 0f, cols[5], MAT_METAL)
        }
        for (j in 0 until sides) {
            val k = (j + 1) % sides
            quad(mb, ro[j], ro[k], ri[k], ri[j])
        }
        addTube(mb, cols[5], MAT_METAL, xOut, cy, cz, xIn, cy, cz, rimR * 0.97f, rimR * 0.90f, sides)
        discX(mb, cols, hubIdx, MAT_METAL, xIn, cy, cz, rimR * 0.88f, side, sides)
        discX(mb, cols, 5, MAT_METAL, xIn + side * w * 0.05f, cy, cz, rimR * 0.34f, side, 8)
    }
}

private fun addPanel(mb: MeshBuilder, cols: Cols, idx: Int, mat: Float, pts: FloatArray, nx: Float, ny: Float, nz: Float) {
    val i0 = vert(mb, pts[0], pts[1], pts[2], nx, ny, nz, cols[idx], mat)
    val i1 = vert(mb, pts[3], pts[4], pts[5], nx, ny, nz, cols[idx], mat)
    val i2 = vert(mb, pts[6], pts[7], pts[8], nx, ny, nz, cols[idx], mat)
    val i3 = vert(mb, pts[9], pts[10], pts[11], nx, ny, nz, cols[idx], mat)
    quad(mb, i0, i1, i2, i3)
}

private fun buildPropMesh(cols: Cols, r: Float, blades: Int, spinnerIdx: Int): CpuMeshData {
    val mb = MeshBuilder(500, 1000)
    val ss = floatArrayOf(0.16f, 0.42f, 0.72f, 1.0f)
    val cf = floatArrayOf(0.45f, 0.95f, 1.0f, 0.40f)
    val pf = floatArrayOf(0.95f, 0.60f, 0.32f, 0.22f)
    val tf = floatArrayOf(1.25f, 1.0f, 0.80f, 0.48f)
    val profC = floatArrayOf(1f, 0.45f, -0.45f, -1f, -0.45f, 0.45f)
    val profT = floatArrayOf(0f, 0.85f, 0.85f, 0f, -0.85f, -0.85f)
    for (b in 0 until blades) {
        val ang = (2.0 * PI * b / blades).toFloat()
        val era = cos(ang); val erb = sin(ang)
        val eta = -sin(ang); val etb = cos(ang)
        val rings = Array(4) { IntArray(6) }
        for (k in 0 until 4) {
            val rr = r * ss[k]
            val hc = r * 0.085f * cf[k]
            val ht = r * 0.020f * tf[k]
            val p = pf[k]
            val cp = cos(p); val sp = sin(p)
            val dca = eta * cp; val dcb = etb * cp; val dcz = sp
            val dta = -eta * sp; val dtb = -etb * sp; val dtz = cp
            val ctrA = era * rr; val ctrB = erb * rr
            val idxColor = if (k == 3) spinnerIdx else 5
            for (j in 0 until 6) {
                val pc = profC[j]; val pt = profT[j]
                val px = ctrA + dca * pc * hc + dta * pt * ht
                val py = ctrB + dcb * pc * hc + dtb * pt * ht
                val pz = dcz * pc * hc + dtz * pt * ht
                val nx = dca * pc + dta * pt
                val ny = dcb * pc + dtb * pt
                val nz = dcz * pc + dtz * pt
                rings[k][j] = vert(mb, px, py, pz, nx, ny, nz, cols[idxColor], MAT_METAL)
            }
        }
        for (k in 0 until 3) {
            for (j in 0 until 6) {
                val j2 = (j + 1) % 6
                quad(mb, rings[k][j], rings[k + 1][j], rings[k + 1][j2], rings[k][j2])
            }
        }
        val tipC = vert(mb, cos(ang) * r, sin(ang) * r, 0f, cos(ang), sin(ang), 0f, cols[spinnerIdx], MAT_METAL)
        for (j in 0 until 6) {
            val j2 = (j + 1) % 6
            mb.addTriangle(tipC, rings[3][j], rings[3][j2])
        }
        val rootC = vert(mb, cos(ang) * r * 0.16f, sin(ang) * r * 0.16f, 0f, -cos(ang), -sin(ang), 0f, cols[5], MAT_METAL)
        for (j in 0 until 6) {
            val j2 = (j + 1) % 6
            mb.addTriangle(rootC, rings[0][j2], rings[0][j])
        }
    }
    addTube(mb, cols[spinnerIdx], MAT_METAL, 0f, 0f, -r * 0.10f, 0f, 0f, r * 0.55f, r * 0.18f, r * 0.012f, 10, true, false)
    discAxis(mb, cols, 5, MAT_METAL, 0f, 0f, -r * 0.10f, r * 0.18f, 2, -1f, 10)
    return mb.build()
}

internal object AircraftGeometry {

    fun build(aircraft: Aircraft): CpuAircraftModel = Build(aircraft).run {
        buildStyle()
        finish()
    }

    private class Build(val ac: Aircraft) {
        val body = MeshBuilder(9000, 18000)
        val gear = MeshBuilder(3000, 6000)
        val emissive = MeshBuilder(500, 1000)
        val cols = Cols(ac)
        val halfSpan = ac.wingspanM * 0.5f
        val halfLen = ac.lengthM * 0.5f
        val fuseRad: Float = when (ac.category) {
            AircraftCategory.AEROBATIC_LIGHT -> (ac.lengthM * 0.085f).coerceIn(0.42f, 0.72f)
            AircraftCategory.TURBOPROP_BIZJET -> (ac.lengthM * 0.072f).coerceIn(0.68f, 1.25f)
            AircraftCategory.NON_COMBAT_JET -> (ac.lengthM * 0.062f).coerceIn(0.65f, 1.05f)
            AircraftCategory.PASSENGER_CARGO -> (ac.lengthM * 0.066f).coerceIn(1.65f, 3.85f)
        }
        var propRadius = fuseRad * 1.25f
        var propBlades = 3
        var propSpinner = 2
        private val propMounts = ArrayList<PropMount>()
        private val glows = ArrayList<FloatArray>()
        private var propMesh: CpuMeshData? = null
        private var st: Array<FloatArray> = FUSE_AERO
        private var rxb = fuseRad
        private var ryb = fuseRad * 0.9f

        fun addPropMount(x: Float, y: Float, z: Float) {
            propMounts.add(PropMount(x, y, z, propRadius))
        }

        fun finish(): CpuAircraftModel {
            if (propMounts.isNotEmpty()) {
                propMesh = buildPropMesh(cols, propRadius, propBlades, propSpinner)
            }
            val maxDim = maxOf(ac.wingspanM, ac.lengthM).coerceAtLeast(6f)
            val showroomScale = 1.0f
            return CpuAircraftModel(
                aircraftId = ac.id,
                bodyMesh = body.build(),
                gearMesh = gear.build(),
                emissiveMesh = emissive.build(),
                propMesh = propMesh,
                propMounts = propMounts.toList(),
                showroomScale = showroomScale,
                modelExtent = maxDim,
                engineGlowZ = -halfLen,
                engineGlowPositions = glows.toList()
            )
        }

        // ---------- shared builders ----------

        fun fuse(stations: Array<FloatArray>, rx: Float, ry: Float, sides: Int = 12, mat: Float = MAT_PAINT, colorAt: (Float, Float) -> Int) {
            st = stations; rxb = rx; ryb = ry
            val n = stations.size
            addLoftZ(
                body, cols, mat,
                FloatArray(n) { stations[it][0] * halfLen },
                FloatArray(n) { stations[it][1] * rx },
                FloatArray(n) { stations[it][2] * ry },
                FloatArray(n) { stations[it][3] * fuseRad },
                sides, colorAt = colorAt
            )
        }

        fun fuseInfo(z: Float): FloatArray {
            val n = st.size
            val z0 = st[0][0] * halfLen
            if (z >= z0) return floatArrayOf(st[0][1] * rxb, st[0][2] * ryb, st[0][3] * fuseRad)
            for (i in 0 until n - 1) {
                val za = st[i][0] * halfLen
                val zb = st[i + 1][0] * halfLen
                if (z >= zb) {
                    val f = (z - za) / (zb - za)
                    return floatArrayOf(
                        (st[i][1] + (st[i + 1][1] - st[i][1]) * f) * rxb,
                        (st[i][2] + (st[i + 1][2] - st[i][2]) * f) * ryb,
                        (st[i][3] + (st[i + 1][3] - st[i][3]) * f) * fuseRad
                    )
                }
            }
            val l = n - 1
            return floatArrayOf(st[l][1] * rxb, st[l][2] * ryb, st[l][3] * fuseRad)
        }

        fun windows(z0: Float, z1: Float, count: Int, ny: Float, hNy: Float, frame: Boolean = true) {
            val step = (z1 - z0) / count
            for (i in 0 until count) {
                val zc = z0 + step * (i + 0.5f)
                val hz = abs(step) * 0.30f
                val info = fuseInfo(zc)
                val rx = info[0]; val ry = info[1]; val yo = info[2]
                val yc = yo + ry * ny
                val hy = ry * hNy
                val root = sqrt(max(0f, 1f - ny * ny))
                val xEdge = rx * root
                for (side in floatArrayOf(-1f, 1f)) {
                    if (frame) {
                        val xf = side * (xEdge * 1.004f)
                        addPanel(
                            body, cols, 5, MAT_PAINT,
                            floatArrayOf(
                                xf, yc - hy * 1.30f, zc + hz * 1.25f,
                                xf, yc - hy * 1.30f, zc - hz * 1.25f,
                                xf, yc + hy * 1.30f, zc - hz * 1.25f,
                                xf, yc + hy * 1.30f, zc + hz * 1.25f
                            ),
                            side, 0f, 0f
                        )
                    }
                    val xg = side * (xEdge * 1.012f)
                    addPanel(
                        body, cols, 3, MAT_GLASS,
                        floatArrayOf(
                            xg, yc - hy, zc + hz,
                            xg, yc - hy, zc - hz,
                            xg, yc + hy, zc - hz,
                            xg, yc + hy, zc + hz
                        ),
                        side, 0f, 0f
                    )
                }
            }
        }

        fun doorPanel(z: Float, ny: Float, hNy: Float, hz: Float) {
            val info = fuseInfo(z)
            val rx = info[0]; val ry = info[1]; val yo = info[2]
            val yc = yo + ry * ny
            val hy = ry * hNy
            val root = sqrt(max(0f, 1f - ny * ny))
            val xEdge = rx * root
            for (side in floatArrayOf(-1f, 1f)) {
                val xf = side * (xEdge * 1.005f)
                addPanel(
                    body, cols, 5, MAT_PAINT,
                    floatArrayOf(
                        xf, yc - hy, z + hz,
                        xf, yc - hy, z - hz,
                        xf, yc + hy, z - hz,
                        xf, yc + hy, z + hz
                    ),
                    side, 0f, 0f
                )
            }
        }

        fun strut(mb: MeshBuilder, x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, r: Float, idx: Int, mat: Float = MAT_METAL) {
            addTube(mb, cols[idx], mat, x0, y0, z0, x1, y1, z1, r, r, 6)
        }

        fun wheel(cx: Float, cy: Float, cz: Float, r: Float, w: Float, hubIdx: Int = 2) {
            addWheel(gear, cols, cx, cy, cz, r, w, hubIdx)
        }

        fun wing(
            rootX: Float, rootY: Float, rootZ: Float,
            hs: Float, rootChord: Float, tipChord: Float,
            sweep: Float, dihedral: Float, thick: Float,
            stations: Int = 6, mat: Float = MAT_PAINT,
            colorAt: (Float, Int) -> Int,
            rootCap: Boolean = false,
            wingletH: Float = 0f, wingletSweep: Float = 0.35f, wingletCant: Float = 0.30f,
            wingletColorAt: ((Float, Int) -> Int)? = null,
            tipThick: Float = -1f
        ) {
            val tt = if (tipThick > 0f) tipThick else thick * 0.5f
            for (side in floatArrayOf(-1f, 1f)) {
                addSurface(
                    body, cols, mat,
                    side * rootX, rootY, rootZ,
                    side * (hs - rootX), dihedral, sweep,
                    rootChord, tipChord, thick, tt, false, stations, colorAt, rootCap, true
                )
                if (wingletH > 0f) {
                    val tipX = side * hs
                    val tipY = rootY + dihedral
                    val tipZ = rootZ + sweep
                    addSurface(
                        body, cols, mat,
                        tipX, tipY, tipZ - tipChord * 0.12f,
                        side * wingletCant * wingletH, wingletH, -wingletSweep * tipChord,
                        tipChord * 0.95f, tipChord * 0.36f, thick * 1.25f, tt * 1.1f,
                        true, 4, wingletColorAt ?: { s, _ -> if (s > 0.85f) 7 else 2 }, false, true
                    )
                }
            }
        }

        fun fin(
            rootX: Float, rootY: Float, rootZ: Float,
            height: Float, rootChord: Float, tipChord: Float,
            sweep: Float, cant: Float, thick: Float,
            stations: Int = 5, mat: Float = MAT_PAINT,
            colorAt: (Float, Int) -> Int,
            capTip: Boolean = true
        ) {
            addSurface(
                body, cols, mat,
                rootX, rootY, rootZ,
                cant, height, sweep,
                rootChord, tipChord, thick, thick * 0.55f,
                true, stations, colorAt, false, capTip
            )
        }

        fun navLight(x: Float, y: Float, z: Float, r: Float, g: Float, b: Float) {
            val s = 0.055f + fuseRad * 0.03f
            addEllipsoid(emissive, Pal(r, g, b), MAT_EMISSIVE, x, y, z, s, s, s, 6, 3)
        }

        fun gearTricycle(
            mainZ: Float, trackX: Float, wheelR: Float, dropY: Float, noseZ: Float,
            bogie: Boolean = false
        ) {
            for (side in floatArrayOf(-1f, 1f)) {
                val wx = side * trackX
                val wy = -dropY + wheelR
                strut(gear, side * trackX * 0.35f, -fuseRad * 0.55f, mainZ + halfLen * 0.03f, wx, wy, mainZ, wheelR * 0.20f, 4)
                if (bogie) {
                    for (dz in floatArrayOf(-1f, 1f)) {
                        wheel(wx, wy, mainZ + dz * wheelR * 1.5f, wheelR, wheelR * 0.9f, 5)
                    }
                } else {
                    wheel(wx, wy, mainZ, wheelR, wheelR * 1.05f, 5)
                }
            }
            val wy = -dropY + wheelR
            strut(gear, 0f, -fuseRad * 0.35f, noseZ - halfLen * 0.06f, 0f, wy, noseZ, wheelR * 0.16f, 4)
            wheel(0f, wy, noseZ, wheelR, wheelR * 0.80f, 5)
        }

        fun gearTail(
            mainX: Float, mainZ: Float, wheelR: Float, dropY: Float, tailZ: Float,
            pants: Boolean = false
        ) {
            for (side in floatArrayOf(-1f, 1f)) {
                val wx = side * mainX
                val wy = -dropY + wheelR
                strut(gear, side * mainX * 0.42f, -fuseRad * 0.5f, mainZ + halfLen * 0.04f, wx, wy, mainZ, wheelR * 0.22f, 4)
                wheel(wx, wy, mainZ, wheelR, wheelR * 1.05f, 5)
                if (pants) {
                    addEllipsoid(gear, cols[2], MAT_PAINT, wx, wy + wheelR * 0.25f, mainZ, wheelR * 0.62f, wheelR * 0.80f, wheelR * 1.75f, 8, 4)
                }
            }
            val tr = wheelR * 0.55f
            val ty = -dropY + tr
            strut(gear, 0f, -fuseRad * 0.2f, tailZ + halfLen * 0.04f, 0f, ty, tailZ, tr * 0.45f, 4)
            wheel(0f, ty, tailZ, tr, tr * 0.85f, 5)
        }

        fun jetEngine(x: Float, y: Float, zFront: Float, len: Float, r: Float, mainIdx: Int, accentIdx: Int) {
            val zs = floatArrayOf(
                zFront, zFront - len * 0.04f, zFront - len * 0.15f, zFront - len * 0.38f,
                zFront - len * 0.66f, zFront - len * 0.90f, zFront - len
            )
            val rm = floatArrayOf(0.76f, 0.97f, 1.0f, 0.96f, 0.84f, 0.72f, 0.62f)
            val n = 7
            addLoftZ(
                body, cols, MAT_PAINT,
                zs,
                FloatArray(n) { r * rm[it] },
                FloatArray(n) { r * rm[it] },
                FloatArray(n) { y },
                14, xOff = x
            ) { t, _ ->
                when {
                    t < 0.055f -> 4
                    t < 0.14f -> accentIdx
                    t > 0.80f -> 5
                    else -> mainIdx
                }
            }
            // intake face, fan, spinner
            discAxis(body, cols, 8, MAT_MATTE, x, y, zFront - len * 0.012f, r * 0.74f, 2, 1f, 14)
            discAxis(body, cols, 5, MAT_METAL, x, y, zFront - len * 0.06f, r * 0.54f, 2, 1f, 12)
            addTube(body, cols[accentIdx], MAT_METAL, x, y, zFront - len * 0.10f, x, y, zFront + len * 0.03f, r * 0.16f, r * 0.015f, 8, false, false)
            // exhaust nozzle
            val zEnd = zFront - len * 1.07f
            addTube(body, cols[5], MAT_METAL, x, y, zFront - len * 0.94f, x, y, zEnd, r * 0.52f, r * 0.42f, 12, false, false)
            discAxis(body, cols, 8, MAT_MATTE, x, y, zEnd - 0.01f, r * 0.36f, 2, -1f, 12)
            discAxis(emissive, cols, 9, MAT_EMISSIVE, x, y, zEnd - 0.02f, r * 0.30f, 2, -1f, 12)
            glows.add(floatArrayOf(x, y, zEnd - 0.05f))
        }

        fun fighterNozzle(x: Float, y: Float, zStart: Float, zEnd: Float, r: Float, petals: Int = 10) {
            addTube(body, cols[5], MAT_METAL, x, y, zStart, x, y, zEnd, r * 1.02f, r * 0.86f, petals, false, false)
            // petal highlights
            for (i in 0 until petals) {
                val a = (2.0 * PI * i / petals).toFloat()
                val px = x + cos(a) * r * 0.98f
                val py = y + sin(a) * r * 0.98f
                val qx = x + cos(a) * r * 0.84f
                val qy = y + sin(a) * r * 0.84f
                addTube(body, cols[4], MAT_METAL, px, py, zStart, qx, qy, zEnd, r * 0.05f, r * 0.035f, 4)
            }
            addTube(body, cols[8], MAT_MATTE, x, y, zStart - 0.02f, x, y, zEnd + 0.02f, r * 0.80f, r * 0.68f, petals, false, false)
            discAxis(body, cols, 8, MAT_MATTE, x, y, zStart - 0.04f, r * 0.70f, 2, -1f, petals)
            discAxis(emissive, cols, 9, MAT_EMISSIVE, x, y, zEnd - 0.06f, r * 0.58f, 2, -1f, petals)
            glows.add(floatArrayOf(x, y, zEnd - 0.12f))
        }

        /** Under-wing pylon with a slim airshow practice missile (non-combat jets). */
        fun wingMissile(x: Float, y: Float, z: Float, len: Float, r: Float, wingY: Float) {
            val top = maxOf(y + r * 1.7f, wingY)
            body.addBox(x, (y + top) * 0.5f, z - len * 0.35f, r * 0.55f, maxOf((top - y) * 0.5f, r * 0.6f), len * 0.28f, 0.72f, 0.75f, 0.80f, MAT_METAL)
            addTube(body, cols[4], MAT_METAL, x, y, z, x, y, z - len, r, r, 8, true, true)
            addTube(body, cols[2], MAT_PAINT, x, y, z, x, y, z + r * 2.4f, r * 0.96f, r * 0.05f, 8, false, false)
            body.addBox(x, y, z - len * 0.98f, r * 2.4f, r * 0.28f, len * 0.09f, 0.80f, 0.83f, 0.88f, MAT_METAL)
            body.addBox(x, y, z - len * 0.98f, r * 0.28f, r * 2.4f, len * 0.09f, 0.80f, 0.83f, 0.88f, MAT_METAL)
        }

        fun turbopropNacelle(x: Float, y: Float, zFront: Float, len: Float, r: Float, mainIdx: Int, accentIdx: Int, mountZ: Float = zFront + 0.12f) {
            val zs = floatArrayOf(
                zFront, zFront - len * 0.02f, zFront - len * 0.08f, zFront - len * 0.22f,
                zFront - len * 0.45f, zFront - len * 0.72f, zFront - len * 0.92f, zFront - len
            )
            val rm = floatArrayOf(0.30f, 0.62f, 0.86f, 1.0f, 1.0f, 0.82f, 0.55f, 0.26f)
            val n = 8
            addLoftZ(
                body, cols, MAT_PAINT,
                zs,
                FloatArray(n) { r * rm[it] },
                FloatArray(n) { r * rm[it] },
                FloatArray(n) { y },
                12, xOff = x
            ) { t, _ ->
                when {
                    t < 0.05f -> 5
                    t < 0.12f -> accentIdx
                    else -> mainIdx
                }
            }
            addPropMount(x, y, mountZ)
        }

        fun wingPoint(rootX: Float, rootY: Float, rootZ: Float, hs: Float, sweep: Float, dihedral: Float, xAbs: Float): FloatArray {
            val s = ((xAbs - rootX) / (hs - rootX)).coerceIn(0f, 1f)
            return floatArrayOf(rootZ + sweep * s, rootY + dihedral * s) // [zLE, y]
        }

        fun liveryAirliner(cheatLo: Float, cheatHi: Float, belly: Float = -0.38f): (Float, Float) -> Int = { t, ny ->
            when {
                t < 0.028f -> 5
                t in 0.045f..0.095f && ny > 0.04f && ny < 0.44f -> 3
                ny < belly -> 1
                ny in cheatLo..cheatHi -> 2
                else -> 0
            }
        }

        // ---------- styles ----------

        fun buildStyle() {
            when (ac.style) {
                AircraftAirframeStyle.AEROBATIC_MONOPLANE -> style01()
                AircraftAirframeStyle.HIGH_WING_STOL -> style02()
                AircraftAirframeStyle.OPEN_BIPLANE -> style03()
                AircraftAirframeStyle.TWIN_BOOM_UTILITY -> style04()
                AircraftAirframeStyle.TWIN_TURBOPROP -> style05()
                AircraftAirframeStyle.REGIONAL_TURBOPROP -> style06()
                AircraftAirframeStyle.SWEPT_BIZJET -> style07()
                AircraftAirframeStyle.LONG_RANGE_BIZJET -> style08()
                AircraftAirframeStyle.TWIN_TAIL_JET_TRAINER -> style09()
                AircraftAirframeStyle.DELTA_DEMO_JET -> style10()
                AircraftAirframeStyle.FORWARD_SWEPT_PROTOTYPE -> style11()
                AircraftAirframeStyle.STEALTH_TECH_JET -> style12()
                AircraftAirframeStyle.REGIONAL_AIRLINER -> style13()
                AircraftAirframeStyle.WIDEBODY_TWINJET -> style14()
                AircraftAirframeStyle.QUAD_JET_AIRLINER -> style15()
                AircraftAirframeStyle.HIGH_WING_CARGO_LIFTER -> style16()
            }
        }

        // 01 AEROLITE X1 — low-wing single-seat aerobatic monoplane
        private fun style01() {
            propBlades = 3; propSpinner = 2; propRadius = fuseRad * 1.35f
            fuse(FUSE_AERO, fuseRad, fuseRad * 0.90f) { t, ny ->
                when {
                    t < 0.030f -> 5
                    t < 0.060f -> 2
                    ny < -0.30f -> 1
                    ny < -0.12f -> 2
                    else -> 0
                }
            }
            val wy = -fuseRad * 0.30f
            val wz = halfLen * 0.14f
            wing(
                fuseRad * 0.30f, wy, wz, halfSpan, 1.55f, 0.70f,
                sweep = -0.30f, dihedral = 0.14f, thick = 0.10f, stations = 6,
                colorAt = { s, k ->
                    when {
                        k in 5..7 && s < 0.9f -> 1
                        s > 0.90f -> 1
                        s > 0.80f -> 2
                        else -> 0
                    }
                },
                wingletH = 0.42f, wingletSweep = 0.32f, wingletCant = 0.22f,
                wingletColorAt = { _, _ -> 2 }
            )
            val ty = fuseRad * 0.16f
            wing(
                0.04f, ty, -halfLen * 0.80f, 1.55f, 0.82f, 0.36f,
                sweep = -0.28f, dihedral = 0.06f, thick = 0.05f, stations = 4,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 1 }
            )
            fin(
                0f, fuseRad * 0.42f, -halfLen * 0.72f, 1.25f, 1.05f, 0.42f,
                sweep = -0.62f, cant = 0f, thick = 0.06f, stations = 5,
                colorAt = { s, _ -> if (s > 0.80f) 2 else 0 }
            )
            // canopy + turtledeck fairing
            addEllipsoid(body, cols[3], MAT_GLASS, 0f, fuseRad * 0.56f, halfLen * 0.28f, fuseRad * 0.50f, fuseRad * 0.50f, halfLen * 0.26f, 10, 5)
            addTube(body, cols[0], MAT_PAINT, 0f, fuseRad * 0.40f, halfLen * 0.10f, 0f, fuseRad * 0.22f, -halfLen * 0.45f, fuseRad * 0.46f, fuseRad * 0.22f, 10)
            addTube(body, cols[5], MAT_METAL, fuseRad * 0.52f, -fuseRad * 0.18f, halfLen * 0.30f, fuseRad * 0.60f, -fuseRad * 0.24f, halfLen * 0.10f, fuseRad * 0.09f, fuseRad * 0.07f, 6, true, true)
            addPropMount(0f, 0f, halfLen + 0.06f)
            navLight(-halfSpan + 0.06f, wy + 0.14f, wz - 0.35f, 1f, 0.15f, 0.12f)
            navLight(halfSpan - 0.06f, wy + 0.14f, wz - 0.35f, 0.15f, 1f, 0.3f)
            gearTail(fuseRad * 1.05f, halfLen * 0.24f, fuseRad * 0.27f, fuseRad * 1.75f, -halfLen * 0.84f)
        }

        // 02 WINDFOX T2 — high-wing STOL bush utility
        private fun style02() {
            propBlades = 2; propSpinner = 2; propRadius = fuseRad * 1.35f
            fuse(FUSE_STOL, fuseRad, fuseRad * 0.95f) { t, ny ->
                when {
                    t < 0.028f -> 5
                    t in 0.055f..0.110f && ny > 0.02f && ny < 0.62f -> 3
                    ny < -0.30f -> 1
                    ny < -0.16f -> 2
                    else -> 0
                }
            }
            val wy = fuseRad * 0.58f
            val wz = halfLen * 0.22f
            wing(
                fuseRad * 0.18f, wy, wz, halfSpan, 1.85f, 1.10f,
                sweep = -0.12f, dihedral = 0.18f, thick = 0.16f, stations = 7,
                colorAt = { s, k ->
                    when {
                        s > 0.90f -> 2
                        k in 5..7 -> 1
                        else -> 0
                    }
                },
                wingletH = 0.22f, wingletSweep = 0.30f, wingletCant = 0.20f,
                wingletColorAt = { _, _ -> 2 }
            )
            // wing struts
            for (side in floatArrayOf(-1f, 1f)) {
                val sx = side * halfSpan * 0.52f
                val sFrac = (halfSpan * 0.52f - fuseRad * 0.18f) / (halfSpan - fuseRad * 0.18f)
                val wyS = wy + 0.18f * sFrac - 0.12f
                val wzS = wz - 0.12f - 0.42f * 1.5f
                strut(body, side * fuseRad * 0.62f, -fuseRad * 0.62f, halfLen * 0.24f, sx, wyS, wzS, fuseRad * 0.075f, 1)
            }
            wing(
                0.04f, fuseRad * 0.14f, -halfLen * 0.82f, 1.95f, 1.05f, 0.50f,
                sweep = -0.24f, dihedral = 0.08f, thick = 0.06f, stations = 4,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 1 }
            )
            fin(
                0f, fuseRad * 0.34f, -halfLen * 0.74f, 1.55f, 1.35f, 0.62f,
                sweep = -0.72f, cant = 0f, thick = 0.07f, stations = 5,
                colorAt = { s, _ -> if (s > 0.82f) 2 else 0 }
            )
            windows(halfLen * 0.20f, -halfLen * 0.14f, 2, 0.16f, 0.14f)
            doorPanel(halfLen * 0.36f, -0.02f, 0.20f, fuseRad * 0.22f)
            addTube(body, cols[5], MAT_METAL, fuseRad * 0.55f, -fuseRad * 0.15f, halfLen * 0.34f, fuseRad * 0.68f, -fuseRad * 0.20f, halfLen * 0.18f, fuseRad * 0.10f, fuseRad * 0.075f, 6, true, true)
            addPropMount(0f, 0f, halfLen + 0.07f)
            navLight(-halfSpan + 0.06f, wy + 0.18f, wz - 0.4f, 1f, 0.15f, 0.12f)
            navLight(halfSpan - 0.06f, wy + 0.18f, wz - 0.4f, 0.15f, 1f, 0.3f)
            gearTail(fuseRad * 1.28f, halfLen * 0.18f, fuseRad * 0.56f, fuseRad * 2.25f, -halfLen * 0.82f)
        }

        // 03 SKYRUNNER P3 — open-cockpit biplane with radial engine
        private fun style03() {
            propBlades = 2; propSpinner = 1; propRadius = fuseRad * 1.35f
            fuse(FUSE_BIPLANE, fuseRad, fuseRad * 0.96f) { t, ny ->
                when {
                    t < 0.05f -> 5
                    ny < -0.26f -> 1
                    ny < -0.12f -> 2
                    else -> 0
                }
            }
            val lowY = -fuseRad * 0.66f
            val upY = fuseRad * 1.18f
            val lowZ = halfLen * 0.10f
            val upZ = halfLen * 0.28f
            wing(
                fuseRad * 0.28f, lowY, lowZ, halfSpan, 1.30f, 0.90f,
                sweep = -0.05f, dihedral = 0.14f, thick = 0.11f, stations = 6,
                colorAt = { s, _ -> if (s > 0.90f) 2 else 0 }
            )
            wing(
                0.08f, upY, upZ, halfSpan, 1.40f, 0.95f,
                sweep = -0.02f, dihedral = 0.05f, thick = 0.11f, stations = 6,
                colorAt = { s, _ -> if (s > 0.90f) 2 else 1 }
            )
            // interplane and cabane struts
            for (side in floatArrayOf(-1f, 1f)) {
                val sx = side * halfSpan * 0.58f
                strut(body, sx, lowY + 0.10f, lowZ - 0.42f, sx, upY + 0.06f, upZ - 0.48f, fuseRad * 0.055f, 5)
                strut(body, side * halfSpan * 0.80f, lowY + 0.12f, lowZ - 0.48f, side * halfSpan * 0.80f, upY + 0.05f, upZ - 0.52f, fuseRad * 0.048f, 5)
                strut(body, side * fuseRad * 0.48f, fuseRad * 0.58f, halfLen * 0.26f, side * fuseRad * 0.95f, upY + 0.02f, upZ - 0.50f, fuseRad * 0.05f, 5)
            }
            // radial engine cylinders on cowl face
            val zc = halfLen * 0.985f
            for (i in 0 until 7) {
                val a = (2.0 * PI * i / 7).toFloat() + 0.3f
                val cx = cos(a) * fuseRad * 0.42f
                val cy = sin(a) * fuseRad * 0.42f
                addTube(body, cols[5], MAT_METAL, cx, cy, zc - 0.06f, cx * 1.08f, cy * 1.08f, zc + fuseRad * 0.22f, fuseRad * 0.105f, fuseRad * 0.085f, 8, false, true)
                addTube(body, cols[4], MAT_METAL, cx * 1.04f, cy * 1.04f, zc + fuseRad * 0.02f, cx * 1.06f, cy * 1.06f, zc + fuseRad * 0.15f, fuseRad * 0.115f, fuseRad * 0.10f, 8, false, false)
            }
            discAxis(body, cols, 5, MAT_METAL, 0f, 0f, zc + 0.02f, fuseRad * 0.30f, 2, 1f, 10)
            // windscreen
            for (side in floatArrayOf(-1f, 1f)) {
                val x0 = side * fuseRad * 0.46f
                val x1 = side * fuseRad * 0.30f
                addPanel(
                    body, cols, 3, MAT_GLASS,
                    floatArrayOf(
                        x0, fuseRad * 0.52f, halfLen * 0.20f,
                        x0, fuseRad * 0.52f, halfLen * 0.13f,
                        x1, fuseRad * 1.06f, halfLen * 0.02f,
                        x1, fuseRad * 1.06f, halfLen * 0.10f
                    ),
                    side * 0.5f, 0.3f, 0.8f
                )
            }
            // turtledeck / headrest
            addTube(body, cols[0], MAT_PAINT, 0f, fuseRad * 0.55f, halfLen * 0.04f, 0f, fuseRad * 0.38f, -halfLen * 0.42f, fuseRad * 0.46f, fuseRad * 0.24f, 10)
            wing(
                0.04f, fuseRad * 0.14f, -halfLen * 0.82f, 1.42f, 0.90f, 0.50f,
                sweep = -0.22f, dihedral = 0.05f, thick = 0.055f, stations = 4,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 1 }
            )
            fin(
                0f, fuseRad * 0.28f, -halfLen * 0.76f, 1.35f, 1.10f, 0.58f,
                sweep = -0.58f, cant = 0f, thick = 0.065f, stations = 5,
                colorAt = { s, _ -> if (s > 0.82f) 2 else 0 }
            )
            addTube(body, cols[5], MAT_METAL, fuseRad * 0.5f, -fuseRad * 0.10f, halfLen * 0.56f, fuseRad * 0.56f, -fuseRad * 0.14f, halfLen * 0.30f, fuseRad * 0.07f, fuseRad * 0.055f, 6, true, true)
            addPropMount(0f, 0f, halfLen + fuseRad * 0.30f)
            navLight(-halfSpan + 0.05f, upY + 0.06f, upZ - 0.45f, 1f, 0.15f, 0.12f)
            navLight(halfSpan - 0.05f, upY + 0.06f, upZ - 0.45f, 0.15f, 1f, 0.3f)
            gearTail(fuseRad * 1.10f, halfLen * 0.12f, fuseRad * 0.30f, fuseRad * 1.95f, -halfLen * 0.86f, pants = true)
        }

        // 04 TRAILMASTER U4 — twin-boom utility with greenhouse canopy
        private fun style04() {
            propBlades = 3; propSpinner = 2; propRadius = fuseRad * 1.20f
            fuse(FUSE_BOOM, fuseRad, fuseRad * 0.92f) { t, ny ->
                when {
                    t < 0.030f -> 5
                    ny < -0.30f -> 1
                    ny < -0.14f -> 2
                    else -> 0
                }
            }
            val wy = fuseRad * 0.62f
            val wz = halfLen * 0.22f
            wing(
                fuseRad * 0.18f, wy, wz, halfSpan, 2.0f, 1.10f,
                sweep = -0.08f, dihedral = 0.10f, thick = 0.15f, stations = 7,
                colorAt = { s, k ->
                    when {
                        s > 0.90f -> 2
                        k in 5..7 -> 1
                        else -> 0
                    }
                },
                wingletH = 0.25f, wingletSweep = 0.28f, wingletCant = 0.22f,
                wingletColorAt = { _, _ -> 2 }
            )
            // greenhouse canopy
            addEllipsoid(body, cols[3], MAT_GLASS, 0f, fuseRad * 0.66f, halfLen * 0.34f, fuseRad * 0.55f, fuseRad * 0.52f, halfLen * 0.24f, 10, 5)
            // twin booms
            val bx = halfSpan * 0.30f
            for (side in floatArrayOf(-1f, 1f)) {
                val x = side * bx
                addLoftZ(
                    body, cols, MAT_PAINT,
                    floatArrayOf(halfLen * 0.06f, -halfLen * 0.14f, -halfLen * 0.44f, -halfLen * 0.74f, -halfLen * 1.04f),
                    floatArrayOf(fuseRad * 0.32f, fuseRad * 0.32f, fuseRad * 0.27f, fuseRad * 0.21f, fuseRad * 0.10f),
                    floatArrayOf(fuseRad * 0.30f, fuseRad * 0.30f, fuseRad * 0.25f, fuseRad * 0.19f, fuseRad * 0.10f),
                    floatArrayOf(0f, fuseRad * 0.01f, fuseRad * 0.04f, fuseRad * 0.08f, fuseRad * 0.12f),
                    10, xOff = x
                ) { t, ny ->
                    when {
                        t < 0.04f -> 5
                        t > 0.88f -> 2
                        ny < -0.3f -> 1
                        else -> 0
                    }
                }
            }
            val tailY = fuseRad * 0.14f
            wing(
                0.06f, tailY, -halfLen * 0.88f, halfSpan * 0.68f, 1.35f, 0.62f,
                sweep = -0.32f, dihedral = 0.0f, thick = 0.07f, stations = 5,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 1 }
            )
            for (side in floatArrayOf(-1f, 1f)) {
                fin(
                    side * bx, fuseRad * 0.14f, -halfLen * 0.84f, 1.30f, 1.30f, 0.58f,
                    sweep = -0.62f, cant = side * 0.06f, thick = 0.07f, stations = 5,
                    colorAt = { s, _ -> if (s > 0.82f) 2 else 0 }
                )
            }
            windows(halfLen * 0.42f, halfLen * 0.12f, 2, 0.30f, 0.14f)
            doorPanel(-halfLen * 0.10f, 0.0f, 0.22f, fuseRad * 0.28f)
            addTube(body, cols[5], MAT_METAL, fuseRad * 0.5f, -fuseRad * 0.18f, halfLen * 0.30f, fuseRad * 0.62f, -fuseRad * 0.22f, halfLen * 0.14f, fuseRad * 0.09f, fuseRad * 0.07f, 6, true, true)
            addPropMount(0f, 0f, halfLen + 0.08f)
            navLight(-halfSpan + 0.06f, wy + 0.10f, wz - 0.4f, 1f, 0.15f, 0.12f)
            navLight(halfSpan - 0.06f, wy + 0.10f, wz - 0.4f, 0.15f, 1f, 0.3f)
            navLight(0f, tailY + 1.2f, -halfLen * 0.90f, 1f, 0.95f, 0.85f)
            gearTricycle(halfLen * 0.02f, fuseRad * 1.30f, fuseRad * 0.30f, fuseRad * 1.95f, halfLen * 0.62f)
        }

        // 05 TWINRIDGE T5 — twin turboprop, T-tail
        private fun style05() {
            fuse(FUSE_BIZ, fuseRad, fuseRad * 0.95f) { t, ny ->
                when {
                    t < 0.03f -> 5
                    t in 0.070f..0.120f && ny > 0.04f && ny < 0.50f -> 3
                    ny < -0.32f -> 1
                    ny < -0.18f -> 2
                    else -> 0
                }
            }
            val wy = -fuseRad * 0.18f
            val wz = halfLen * 0.10f
            wing(
                fuseRad * 0.25f, wy, wz, halfSpan, 2.15f, 1.05f,
                sweep = -0.38f, dihedral = 0.14f, thick = 0.16f, stations = 7,
                colorAt = { s, k ->
                    when {
                        s > 0.92f -> 1
                        k in 5..7 -> 1
                        else -> 0
                    }
                },
                wingletH = 0.38f, wingletSweep = 0.32f, wingletCant = 0.26f,
                wingletColorAt = { _, _ -> 2 }
            )
            val finBaseY = fuseRad * 0.52f
            val finBaseZ = -halfLen * 0.70f
            val finH = 2.20f
            val finSweep = -1.05f
            fin(
                0f, finBaseY, finBaseZ, finH, 2.05f, 0.90f,
                sweep = finSweep, cant = 0f, thick = 0.10f, stations = 6,
                colorAt = { s, _ -> if (s > 0.84f) 2 else 1 }
            )
            finBaseZ.let {
                wing(
                    0.05f, finBaseY + finH * 0.95f, finBaseZ + finSweep - 0.25f, 3.0f, 0.95f, 0.44f,
                    sweep = -0.28f, dihedral = 0.05f, thick = 0.06f, stations = 5,
                    colorAt = { s, _ -> if (s > 0.86f) 2 else 0 }
                )
            }
            val nacR = fuseRad * 0.46f
            rescaleProp(fuseRad * 1.30f)
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = side * halfSpan * 0.36f
                val wp = wingPoint(fuseRad * 0.25f, wy, wz, halfSpan, -0.38f, 0.14f, abs(ex))
                val zLE = wp[0] - 0.55f
                turbopropNacelle(ex, wp[1] + nacR * 0.28f, zLE + nacR * 2.2f, nacR * 4.4f, nacR, 1, 2)
            }
            windows(halfLen * 0.34f, -halfLen * 0.32f, 4, 0.16f, 0.11f)
            doorPanel(halfLen * 0.42f, -0.04f, 0.20f, fuseRad * 0.20f)
            val tipY = wy + halfSpan * 0.14f + 0.06f
            navLight(-halfSpan + 0.06f, tipY, wz - 0.45f, 1f, 0.15f, 0.12f)
            navLight(halfSpan - 0.06f, tipY, wz - 0.45f, 0.15f, 1f, 0.3f)
            navLight(0f, finBaseY + finH * 0.98f, finBaseZ - 0.55f, 1f, 0.95f, 0.85f)
            gearTricycle(-halfLen * 0.02f, fuseRad * 1.48f, fuseRad * 0.27f, fuseRad * 1.82f, halfLen * 0.66f)
        }

        private fun rescaleProp(r: Float) {
            propRadius = r
        }

        // 06 COMET REGIONAL R6 — high-wing regional turboprop, T-tail
        private fun style06() {
            propBlades = 4; propSpinner = 2; propRadius = fuseRad * 1.15f
            fuse(FUSE_CARGO, fuseRad, fuseRad * 0.94f, 14, MAT_PAINT, paintColorAirliner())
            val wy = fuseRad * 0.68f
            val wz = halfLen * 0.10f
            wing(
                fuseRad * 0.15f, wy, wz, halfSpan, 2.70f, 1.25f,
                sweep = -0.12f, dihedral = 0.10f, thick = 0.17f, stations = 7,
                colorAt = { s, k ->
                    when {
                        s > 0.93f -> 7
                        k in 5..7 -> 1
                        else -> 0
                    }
                },
                wingletH = 0.55f, wingletSweep = 0.30f, wingletCant = 0.28f,
                wingletColorAt = { _, _ -> 2 }
            )
            val finBaseY = fuseRad * 0.50f
            val finBaseZ = -halfLen * 0.68f
            val finH = 2.70f
            val finSweep = -1.30f
            fin(
                0f, finBaseY, finBaseZ, finH, 2.40f, 1.00f,
                sweep = finSweep, cant = 0f, thick = 0.11f, stations = 6,
                colorAt = { s, _ -> if (s > 0.84f) 2 else 0 }
            )
            wing(
                0.05f, finBaseY + finH * 0.95f, finBaseZ + finSweep - 0.30f, 3.9f, 1.15f, 0.52f,
                sweep = -0.32f, dihedral = 0.07f, thick = 0.07f, stations = 5,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 0 }
            )
            val nacR = fuseRad * 0.44f
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = side * halfSpan * 0.31f
                val wp = wingPoint(fuseRad * 0.15f, wy, wz, halfSpan, -0.12f, 0.10f, abs(ex))
                val ny = wp[1] - nacR * 1.05f
                val zFront = wp[0] + nacR * 2.6f
                turbopropNacelle(ex, ny, zFront, nacR * 5.2f, nacR, 1, 2, mountZ = zFront + 0.14f)
                // pylon
                body.addBox(
                    ex, wp[1] - nacR * 0.20f, wp[0] + nacR * 0.55f,
                    nacR * 0.20f, nacR * 0.34f, nacR * 1.10f,
                    0.80f, 0.83f, 0.88f, MAT_METAL
                )
                navLight(side * (halfSpan - 0.05f), wy + 0.10f, wz - 0.5f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            windows(halfLen * 0.48f, -halfLen * 0.46f, 10, 0.10f, 0.055f)
            doorPanel(halfLen * 0.58f, -0.06f, 0.22f, fuseRad * 0.20f)
            doorPanel(-halfLen * 0.42f, -0.06f, 0.22f, fuseRad * 0.20f)
            gearTricycle(-halfLen * 0.06f, fuseRad * 1.52f, fuseRad * 0.26f, fuseRad * 1.80f, halfLen * 0.62f)
        }

        private fun paintColorAirliner(cheatLo: Float = -0.30f, cheatHi: Float = -0.18f, belly: Float = -0.36f): (Float, Float) -> Int =
            liveryAirliner(cheatLo, cheatHi, belly)

        // 07 SWIFTWING B7 — swept-wing light bizjet with rear engines, T-tail
        private fun style07() {
            fuse(FUSE_BIZ, fuseRad, fuseRad * 0.94f) { t, ny ->
                when {
                    t < 0.03f -> 5
                    t in 0.075f..0.125f && ny > 0.05f && ny < 0.46f -> 3
                    ny < -0.36f -> 1
                    ny < -0.26f -> 2
                    else -> 7
                }
            }
            val wy = -fuseRad * 0.12f
            val wz = halfLen * 0.12f
            wing(
                fuseRad * 0.20f, wy, wz, halfSpan, 2.55f, 0.85f,
                sweep = -1.10f, dihedral = 0.10f, thick = 0.14f, stations = 7,
                colorAt = { s, k ->
                    when {
                        s > 0.93f -> 2
                        k in 5..7 -> 1
                        else -> 7
                    }
                },
                wingletH = 0.42f, wingletSweep = 0.35f, wingletCant = 0.26f,
                wingletColorAt = { _, _ -> 2 }
            )
            val finBaseY = fuseRad * 0.48f
            val finBaseZ = -halfLen * 0.62f
            val finH = 2.30f
            val finSweep = -1.25f
            fin(
                0f, finBaseY, finBaseZ, finH, 2.35f, 0.90f,
                sweep = finSweep, cant = 0f, thick = 0.10f, stations = 6,
                colorAt = { s, _ -> if (s > 0.74f) 2 else 7 }
            )
            wing(
                0.05f, finBaseY + finH * 0.95f, finBaseZ + finSweep - 0.28f, 2.9f, 1.0f, 0.45f,
                sweep = -0.30f, dihedral = 0.06f, thick = 0.06f, stations = 5,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 7 }
            )
            val nr = fuseRad * 0.46f
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = side * fuseRad * 1.12f
                val ey = fuseRad * 0.22f
                val zF = -halfLen * 0.38f
                val len = halfLen * 0.95f
                jetEngine(ex, ey, zF, len, nr, 7, 2)
                body.addBox(ex * 0.82f, ey + nr * 0.95f, zF - len * 0.30f, nr * 0.34f, nr * 0.55f, len * 0.18f, 0.80f, 0.83f, 0.88f, MAT_METAL)
                navLight(side * (halfSpan - 0.05f), wy + 0.10f, wz - 0.5f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            windows(halfLen * 0.36f, -halfLen * 0.34f, 5, 0.16f, 0.10f)
            doorPanel(halfLen * 0.44f, -0.04f, 0.20f, fuseRad * 0.22f)
            gearTricycle(-halfLen * 0.02f, fuseRad * 1.48f, fuseRad * 0.27f, fuseRad * 1.72f, halfLen * 0.66f)
        }

        // 08 EXECUTIVE 800 B8 — long-range bizjet, rear engines, conventional tail
        private fun style08() {
            fuse(FUSE_BIZ, fuseRad, fuseRad * 0.94f) { t, ny ->
                when {
                    t < 0.03f -> 5
                    t in 0.065f..0.115f && ny > 0.05f && ny < 0.46f -> 3
                    ny < -0.36f -> 1
                    ny < -0.24f -> 2
                    else -> 0
                }
            }
            val wy = -fuseRad * 0.14f
            val wz = halfLen * 0.12f
            wing(
                fuseRad * 0.22f, wy, wz, halfSpan, 3.10f, 0.95f,
                sweep = -1.55f, dihedral = 0.12f, thick = 0.16f, stations = 7,
                colorAt = { s, k ->
                    when {
                        s > 0.92f -> 1
                        k in 5..7 -> 2
                        else -> 0
                    }
                },
                wingletH = 0.50f, wingletSweep = 0.35f, wingletCant = 0.28f,
                wingletColorAt = { _, _ -> 2 }
            )
            val finBaseY = fuseRad * 0.44f
            val finBaseZ = -halfLen * 0.68f
            val finH = 2.45f
            val finSweep = -1.35f
            fin(
                0f, finBaseY, finBaseZ, finH, 2.60f, 0.95f,
                sweep = finSweep, cant = 0f, thick = 0.11f, stations = 6,
                colorAt = { s, _ -> if (s > 0.78f) 2 else 0 }
            )
            wing(
                0.05f, finBaseY + fuseRad * 0.12f, -halfLen * 0.86f, 3.6f, 1.15f, 0.52f,
                sweep = -0.55f, dihedral = 0.08f, thick = 0.07f, stations = 5,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 0 }
            )
            val nr = fuseRad * 0.44f
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = side * fuseRad * 1.10f
                val ey = fuseRad * 0.20f
                val zF = -halfLen * 0.28f
                val len = halfLen * 0.90f
                jetEngine(ex, ey, zF, len, nr, 1, 2)
                body.addBox(ex * 0.82f, ey + nr * 0.92f, zF - len * 0.28f, nr * 0.34f, nr * 0.52f, len * 0.16f, 0.22f, 0.25f, 0.30f, MAT_METAL)
                navLight(side * (halfSpan - 0.05f), wy + 0.12f, wz - 0.55f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            windows(halfLen * 0.44f, -halfLen * 0.34f, 8, 0.16f, 0.09f)
            doorPanel(halfLen * 0.50f, -0.04f, 0.20f, fuseRad * 0.22f)
            doorPanel(-halfLen * 0.18f, -0.04f, 0.20f, fuseRad * 0.22f)
            gearTricycle(-halfLen * 0.02f, fuseRad * 1.45f, fuseRad * 0.28f, fuseRad * 1.75f, halfLen * 0.64f)
        }

        // 09 FALCONET F9 — twin-fin jet trainer with tip tanks
        private fun style09() {
            fuse(FUSE_JET, fuseRad * 1.12f, fuseRad * 0.86f) { t, ny ->
                when {
                    t < 0.075f -> 1
                    t < 0.095f -> 2
                    t > 0.88f -> 5
                    ny < -0.36f -> 1
                    ny < -0.20f -> 2
                    else -> 0
                }
            }
            addEllipsoid(body, cols[3], MAT_GLASS, 0f, fuseRad * 0.52f, halfLen * 0.42f, fuseRad * 0.48f, fuseRad * 0.50f, halfLen * 0.26f, 10, 5)
            val wy = -fuseRad * 0.14f
            val wz = halfLen * 0.22f
            wing(
                fuseRad * 0.45f, wy, wz, halfSpan * 0.94f, 2.55f, 0.78f,
                sweep = -1.05f, dihedral = 0.06f, thick = 0.12f, stations = 7,
                colorAt = { s, k -> if (s > 0.90f) 2 else if (k in 5..7) 1 else 7 }
            )
            for (side in floatArrayOf(-1f, 1f)) {
                val tx = side * halfSpan * 0.94f
                val ty = wy + 0.06f
                val tz = wz - 1.05f - 0.78f * 0.45f
                addEllipsoid(body, cols[2], MAT_PAINT, tx, ty, tz, fuseRad * 0.24f, fuseRad * 0.28f, 0.95f, 8, 4)
                navLight(tx, ty, tz + 0.9f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            wing(
                0.05f, fuseRad * 0.12f, -halfLen * 0.82f, 1.75f, 0.95f, 0.40f,
                sweep = -0.40f, dihedral = 0.06f, thick = 0.06f, stations = 4,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 7 }
            )
            for (side in floatArrayOf(-1f, 1f)) {
                fin(
                    side * fuseRad * 0.42f, fuseRad * 0.48f, -halfLen * 0.72f, 1.35f, 1.30f, 0.55f,
                    sweep = -0.58f, cant = side * 0.34f, thick = 0.07f, stations = 5,
                    colorAt = { s, _ -> if (s > 0.78f) 2 else 0 }
                )
                // intakes
                val ix = side * fuseRad * 0.92f
                val iy = -fuseRad * 0.04f
                val iz = halfLen * 0.08f
                body.addBox(ix, iy, iz, fuseRad * 0.32f, fuseRad * 0.28f, halfLen * 0.20f, 0.94f, 0.95f, 0.97f, MAT_PAINT)
                addPanel(
                    body, cols, 8, MAT_MATTE,
                    floatArrayOf(
                        ix - fuseRad * 0.25f, iy - fuseRad * 0.21f, iz + halfLen * 0.20f + 0.01f,
                        ix - fuseRad * 0.25f, iy + fuseRad * 0.21f, iz + halfLen * 0.20f + 0.01f,
                        ix + fuseRad * 0.25f, iy + fuseRad * 0.21f, iz + halfLen * 0.20f + 0.01f,
                        ix + fuseRad * 0.25f, iy - fuseRad * 0.21f, iz + halfLen * 0.20f + 0.01f
                    ), 0f, 0f, 1f
                )
            }
            fighterNozzle(0f, 0f, -halfLen * 0.84f, -halfLen * 1.03f, fuseRad * 0.60f, 10)
            gearTricycle(-halfLen * 0.04f, fuseRad * 1.15f, fuseRad * 0.26f, fuseRad * 1.75f, halfLen * 0.62f)
        }

        // 10 TEMPEST F10 — delta demo jet with canards
        private fun style10() {
            fuse(FUSE_JET, fuseRad * 1.35f, fuseRad * 0.80f) { t, ny ->
                when {
                    t < 0.065f -> 1
                    t > 0.86f -> 5
                    ny < -0.34f -> 1
                    ny < -0.16f -> 2
                    else -> 0
                }
            }
            addEllipsoid(body, cols[3], MAT_GLASS, 0f, fuseRad * 0.50f, halfLen * 0.40f, fuseRad * 0.52f, fuseRad * 0.50f, halfLen * 0.27f, 10, 5)
            val wy = -fuseRad * 0.10f
            val wz = halfLen * 0.32f
            wing(
                fuseRad * 0.65f, wy, wz, halfSpan, halfLen * 1.00f, 0.55f,
                sweep = -halfLen * 0.86f, dihedral = -0.04f, thick = 0.10f, stations = 8,
                colorAt = { s, k -> if (s > 0.90f) 2 else if (k in 5..7) 1 else 0 }
            )
            for (side in floatArrayOf(-1f, 1f)) {
                wing(
                    fuseRad * 0.85f, fuseRad * 0.14f, halfLen * 0.60f, 1.45f, 0.90f, 0.35f,
                    sweep = -0.28f, dihedral = 0.04f, thick = 0.06f, stations = 4,
                    colorAt = { _, _ -> 1 }
                )
                break
            }
            for (side in floatArrayOf(-1f, 1f)) {
                fin(
                    side * fuseRad * 0.50f, fuseRad * 0.52f, -halfLen * 0.46f, 1.85f, 2.00f, 0.70f,
                    sweep = -1.05f, cant = side * 0.26f, thick = 0.08f, stations = 6,
                    colorAt = { s, _ -> if (s > 0.82f) 2 else 0 }
                )
                wingMissile(side * halfSpan * 0.56f, wy - fuseRad * 0.34f, wz - halfLen * 0.44f, 2.05f, 0.105f * fuseRad, wy)
                val ix = side * fuseRad * 1.12f
                val iy = -fuseRad * 0.05f
                val iz = halfLen * 0.14f
                body.addBox(ix, iy, iz, fuseRad * 0.28f, fuseRad * 0.34f, halfLen * 0.24f, 0.07f, 0.07f, 0.08f, MAT_PAINT)
                addPanel(
                    body, cols, 8, MAT_MATTE,
                    floatArrayOf(
                        ix - fuseRad * 0.22f, iy - fuseRad * 0.26f, iz + halfLen * 0.24f + 0.01f,
                        ix - fuseRad * 0.22f, iy + fuseRad * 0.26f, iz + halfLen * 0.24f + 0.01f,
                        ix + fuseRad * 0.22f, iy + fuseRad * 0.26f, iz + halfLen * 0.24f + 0.01f,
                        ix + fuseRad * 0.22f, iy - fuseRad * 0.26f, iz + halfLen * 0.24f + 0.01f
                    ), 0f, 0f, 1f
                )
                navLight(side * (halfSpan - 0.08f), wy - 0.04f, wz - halfLen * 0.86f - 0.4f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            fighterNozzle(0f, 0f, -halfLen * 0.82f, -halfLen * 1.05f, fuseRad * 0.80f, 12)
            gearTricycle(-halfLen * 0.02f, fuseRad * 1.22f, fuseRad * 0.25f, fuseRad * 1.65f, halfLen * 0.58f)
        }

        // 11 INTERCEPTOR I11 — forward-swept wing prototype, twin canted fins
        private fun style11() {
            fuse(FUSE_JET, fuseRad * 1.25f, fuseRad * 0.82f) { t, ny ->
                when {
                    t < 0.075f -> 1
                    t < 0.095f -> 2
                    t > 0.86f -> 5
                    ny < -0.34f -> 1
                    ny < -0.16f -> 2
                    else -> 0
                }
            }
            addEllipsoid(body, cols[3], MAT_GLASS, 0f, fuseRad * 0.48f, halfLen * 0.48f, fuseRad * 0.42f, fuseRad * 0.46f, halfLen * 0.22f, 10, 5)
            val wy = -fuseRad * 0.10f
            val wz = halfLen * 0.04f
            wing(
                fuseRad * 0.55f, wy, wz, halfSpan * 0.97f, 2.35f, 0.82f,
                sweep = halfLen * 0.34f, dihedral = 0.06f, thick = 0.11f, stations = 7,
                colorAt = { s, k -> if (s > 0.90f) 2 else if (k in 5..7) 1 else 0 }
            )
            for (side in floatArrayOf(-1f, 1f)) {
                wing(
                    fuseRad * 0.88f, fuseRad * 0.16f, halfLen * 0.62f, 1.55f, 0.95f, 0.34f,
                    sweep = -0.18f, dihedral = 0.04f, thick = 0.06f, stations = 4,
                    colorAt = { _, _ -> 1 }
                )
                break
            }
            for (side in floatArrayOf(-1f, 1f)) {
                fin(
                    side * fuseRad * 0.52f, fuseRad * 0.46f, -halfLen * 0.52f, 1.60f, 1.70f, 0.62f,
                    sweep = -0.78f, cant = side * 0.36f, thick = 0.07f, stations = 5,
                    colorAt = { s, _ -> if (s > 0.80f) 2 else 0 }
                )
                val ix = side * fuseRad * 1.02f
                val iy = -fuseRad * 0.05f
                val iz = halfLen * 0.18f
                body.addBox(ix, iy, iz, fuseRad * 0.30f, fuseRad * 0.28f, halfLen * 0.22f, 0.94f, 0.95f, 0.97f, MAT_PAINT)
                addPanel(
                    body, cols, 8, MAT_MATTE,
                    floatArrayOf(
                        ix - fuseRad * 0.24f, iy - fuseRad * 0.21f, iz + halfLen * 0.22f + 0.01f,
                        ix - fuseRad * 0.24f, iy + fuseRad * 0.21f, iz + halfLen * 0.22f + 0.01f,
                        ix + fuseRad * 0.24f, iy + fuseRad * 0.21f, iz + halfLen * 0.22f + 0.01f,
                        ix + fuseRad * 0.24f, iy - fuseRad * 0.21f, iz + halfLen * 0.22f + 0.01f
                    ), 0f, 0f, 1f
                )
                fighterNozzle(side * fuseRad * 0.60f, fuseRad * 0.04f, -halfLen * 0.84f, -halfLen * 1.04f, fuseRad * 0.40f, 8)
                wingMissile(side * halfSpan * 0.55f, wy - fuseRad * 0.32f, wz + halfLen * 0.34f * 0.55f, 1.95f, 0.095f * fuseRad, wy)
                navLight(side * (halfSpan * 0.97f - 0.08f), wy + 0.3f, wz + halfLen * 0.34f - 0.5f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            gearTricycle(-halfLen * 0.02f, fuseRad * 1.12f, fuseRad * 0.25f, fuseRad * 1.68f, halfLen * 0.60f)
        }

        // 12 SPECTRE X12 — faceted stealth jet
        private fun style12() {
            fuse(FUSE_JET, fuseRad * 1.75f, fuseRad * 0.64f, 6) { t, ny ->
                when {
                    t < 0.075f -> 5
                    t > 0.86f -> 5
                    ny < -0.5f -> 1
                    abs(ny) < 0.20f -> 2
                    else -> 0
                }
            }
            addEllipsoid(body, cols[3], MAT_GLASS, 0f, fuseRad * 0.36f, halfLen * 0.42f, fuseRad * 0.62f, fuseRad * 0.34f, halfLen * 0.23f, 6, 3)
            val wy = -fuseRad * 0.05f
            val wz = halfLen * 0.22f
            wing(
                fuseRad * 1.25f, wy, wz, halfSpan * 0.99f, halfLen * 0.88f, 0.42f,
                sweep = -halfLen * 0.64f, dihedral = -0.05f, thick = 0.08f, stations = 7,
                colorAt = { s, k -> if (s > 0.90f) 2 else if (k in 5..7) 1 else 0 }
            )
            for (side in floatArrayOf(-1f, 1f)) {
                fin(
                    side * fuseRad * 0.85f, fuseRad * 0.28f, -halfLen * 0.46f, 1.55f, 1.95f, 0.56f,
                    sweep = -1.10f, cant = side * 0.95f, thick = 0.07f, stations = 5,
                    colorAt = { s, _ -> if (s > 0.86f) 2 else 0 }
                )
                val ix = side * fuseRad * 1.42f
                val iy = -fuseRad * 0.16f
                val iz = halfLen * 0.08f
                body.addBox(ix, iy, iz, fuseRad * 0.34f, fuseRad * 0.20f, halfLen * 0.30f, 0.22f, 0.25f, 0.30f, MAT_MATTE)
                addPanel(
                    body, cols, 8, MAT_MATTE,
                    floatArrayOf(
                        ix - fuseRad * 0.28f, iy - fuseRad * 0.14f, iz + halfLen * 0.30f + 0.01f,
                        ix - fuseRad * 0.28f, iy + fuseRad * 0.14f, iz + halfLen * 0.30f + 0.01f,
                        ix + fuseRad * 0.28f, iy + fuseRad * 0.14f, iz + halfLen * 0.30f + 0.01f,
                        ix + fuseRad * 0.28f, iy - fuseRad * 0.14f, iz + halfLen * 0.30f + 0.01f
                    ), 0f, 0f, 1f
                )
                fighterNozzle(side * fuseRad * 0.85f, fuseRad * 0.02f, -halfLen * 0.82f, -halfLen * 1.01f, fuseRad * 0.42f, 6)
                wingMissile(side * halfSpan * 0.50f, wy - fuseRad * 0.30f, wz - halfLen * 0.64f * 0.62f, 2.15f, 0.10f * fuseRad, wy)
                navLight(side * (halfSpan * 0.99f - 0.08f), wy - 0.02f, wz - halfLen * 0.64f - 0.4f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            gearTricycle(-halfLen * 0.02f, fuseRad * 1.30f, fuseRad * 0.24f, fuseRad * 1.60f, halfLen * 0.58f)
        }

        // 13 REGIONAL R13 — regional airliner, rear engines, T-tail
        private fun style13() {
            fuse(FUSE_CARGO, fuseRad, fuseRad * 0.95f, 14, MAT_PAINT, paintColorAirliner(-0.28f, -0.18f, -0.36f))
            val wy = -fuseRad * 0.30f
            val wz = halfLen * 0.10f
            wing(
                fuseRad * 0.25f, wy, wz, halfSpan, 4.70f, 1.50f,
                sweep = -2.30f, dihedral = 0.36f, thick = 0.28f, stations = 8,
                colorAt = { s, k ->
                    when {
                        s > 0.94f -> 2
                        k in 5..7 -> 1
                        else -> 7
                    }
                },
                wingletH = 0.95f, wingletSweep = 0.32f, wingletCant = 0.30f,
                wingletColorAt = { _, _ -> 2 }
            )
            val finBaseY = fuseRad * 0.62f
            val finBaseZ = -halfLen * 0.70f
            val finH = 4.60f
            val finSweep = -2.60f
            fin(
                0f, finBaseY, finBaseZ, finH, 4.30f, 1.50f,
                sweep = finSweep, cant = 0f, thick = 0.16f, stations = 7,
                colorAt = { s, _ -> if (s > 0.80f) 2 else 1 }
            )
            wing(
                0.08f, finBaseY + finH * 0.94f, finBaseZ + finSweep - 0.35f, 5.4f, 1.95f, 0.80f,
                sweep = -0.55f, dihedral = 0.12f, thick = 0.10f, stations = 5,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 1 }
            )
            val nr = fuseRad * 0.48f
            for (side in floatArrayOf(-1f, 1f)) {
                val ex = side * fuseRad * 1.08f
                val ey = fuseRad * 0.30f
                val zF = -halfLen * 0.40f
                val len = halfLen * 0.85f
                jetEngine(ex, ey, zF, len, nr, 0, 2)
                body.addBox(ex * 0.80f, ey + nr * 1.00f, zF - len * 0.34f, nr * 0.32f, nr * 0.58f, len * 0.18f, 0.80f, 0.83f, 0.88f, MAT_METAL)
                navLight(side * (halfSpan - 0.06f), wy + 0.36f, wz - 2.3f - 0.5f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            windows(halfLen * 0.56f, -halfLen * 0.42f, 9, 0.14f, 0.060f)
            doorPanel(halfLen * 0.64f, -0.06f, 0.22f, fuseRad * 0.16f)
            doorPanel(-halfLen * 0.52f, -0.06f, 0.22f, fuseRad * 0.16f)
            gearTricycle(-halfLen * 0.06f, fuseRad * 1.58f, fuseRad * 0.27f, fuseRad * 1.85f, halfLen * 0.68f)
        }

        // 14 MERIDIAN 200 — widebody twinjet
        private fun style14() {
            fuse(FUSE_CARGO, fuseRad, fuseRad * 0.98f, 16, MAT_PAINT, paintColorAirliner(-0.30f, -0.20f, -0.38f))
            val wy = -fuseRad * 0.34f
            val wz = halfLen * 0.12f
            wing(
                fuseRad * 0.30f, wy, wz, halfSpan, 10.5f, 2.80f,
                sweep = -6.60f, dihedral = 0.95f, thick = 0.55f, stations = 9,
                colorAt = { s, k ->
                    when {
                        s > 0.95f -> 7
                        k in 5..7 -> 1
                        else -> 7
                    }
                },
                wingletH = 1.75f, wingletSweep = 0.30f, wingletCant = 0.34f,
                wingletColorAt = { _, _ -> 2 }
            )
            val nr = fuseRad * 0.52f
            for (side in floatArrayOf(-1f, 1f)) {
                for (frac in floatArrayOf(0.30f)) {
                    val ex = side * halfSpan * frac
                    val wp = wingPoint(fuseRad * 0.30f, wy, wz, halfSpan, -6.60f, 0.95f, abs(ex))
                    val ny = wp[1] - nr * 0.92f
                    val zF = wp[0] + nr * 2.9f
                    val len = nr * 5.6f
                    jetEngine(ex, ny, zF, len, nr, 7, 2)
                    body.addBox(ex, wp[1] - nr * 0.28f, wp[0] + nr * 0.65f, nr * 0.22f, nr * 0.42f, nr * 1.35f, 0.80f, 0.83f, 0.88f, MAT_METAL)
                    navLight(side * (halfSpan - 0.08f), wy + 0.95f, wz - 6.6f - 0.6f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
                }
            }
            val finBaseY = fuseRad * 0.72f
            val finBaseZ = -halfLen * 0.62f
            fin(
                0f, finBaseY, finBaseZ, fuseRad * 2.95f, fuseRad * 3.25f, fuseRad * 1.0f,
                sweep = -fuseRad * 1.95f, cant = 0f, thick = fuseRad * 0.10f, stations = 7,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 1 }
            )
            wing(
                0.10f, finBaseY + fuseRad * 0.30f, -halfLen * 0.80f, halfSpan * 0.36f, fuseRad * 2.3f, fuseRad * 0.85f,
                sweep = -fuseRad * 1.55f, dihedral = 0.36f, thick = fuseRad * 0.085f, stations = 6,
                colorAt = { s, _ -> if (s > 0.88f) 1 else 7 }
            )
            windows(halfLen * 0.74f, -halfLen * 0.54f, 24, 0.12f, 0.052f)
            doorPanel(halfLen * 0.80f, -0.06f, 0.24f, fuseRad * 0.12f)
            doorPanel(halfLen * 0.34f, -0.06f, 0.24f, fuseRad * 0.12f)
            doorPanel(-halfLen * 0.22f, -0.06f, 0.24f, fuseRad * 0.12f)
            doorPanel(-halfLen * 0.56f, -0.06f, 0.24f, fuseRad * 0.12f)
            gearTricycle(-halfLen * 0.05f, fuseRad * 1.55f, fuseRad * 0.29f, fuseRad * 1.80f, halfLen * 0.70f, bogie = true)
        }

        // 15 ATLAS 900 — quad-jet airliner with upper-deck hump
        private fun style15() {
            fuse(FUSE_CARGO, fuseRad, fuseRad * 0.98f, 16, MAT_PAINT, paintColorAirliner(-0.30f, -0.20f, -0.38f))
            // upper deck hump
            addLoftZ(
                body, cols, MAT_PAINT,
                floatArrayOf(halfLen * 0.58f, halfLen * 0.46f, halfLen * 0.34f, halfLen * 0.22f, halfLen * 0.10f),
                floatArrayOf(fuseRad * 0.42f, fuseRad * 0.80f, fuseRad * 0.92f, fuseRad * 0.86f, fuseRad * 0.45f),
                floatArrayOf(fuseRad * 0.20f, fuseRad * 0.46f, fuseRad * 0.58f, fuseRad * 0.54f, fuseRad * 0.24f),
                floatArrayOf(fuseRad * 0.62f, fuseRad * 0.64f, fuseRad * 0.64f, fuseRad * 0.64f, fuseRad * 0.60f),
                12
            ) { t, ny ->
                when {
                    t in 0.14f..0.86f && ny in 0.16f..0.46f -> 3
                    ny < -0.38f -> 2
                    else -> 0
                }
            }
            val wy = -fuseRad * 0.28f
            val wz = halfLen * 0.14f
            wing(
                fuseRad * 0.35f, wy, wz, halfSpan, 12.8f, 2.90f,
                sweep = -8.20f, dihedral = 1.25f, thick = 0.64f, stations = 9,
                colorAt = { s, k ->
                    when {
                        s > 0.95f -> 7
                        k in 5..7 -> 1
                        else -> 7
                    }
                },
                wingletH = 1.90f, wingletSweep = 0.30f, wingletCant = 0.36f,
                wingletColorAt = { _, _ -> 2 }
            )
            val nr = fuseRad * 0.46f
            for (side in floatArrayOf(-1f, 1f)) {
                for (frac in floatArrayOf(0.26f, 0.47f)) {
                    val ex = side * halfSpan * frac
                    val wp = wingPoint(fuseRad * 0.35f, wy, wz, halfSpan, -8.20f, 1.25f, abs(ex))
                    val ny = wp[1] - nr * 0.90f
                    val zF = wp[0] + nr * 2.8f
                    val len = nr * 5.3f
                    jetEngine(ex, ny, zF, len, nr, 7, 2)
                    body.addBox(ex, wp[1] - nr * 0.26f, wp[0] + nr * 0.62f, nr * 0.20f, nr * 0.38f, nr * 1.25f, 0.80f, 0.83f, 0.88f, MAT_METAL)
                }
                navLight(side * (halfSpan - 0.08f), wy + 1.25f, wz - 8.2f - 0.6f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
            }
            val finBaseY = fuseRad * 0.74f
            val finBaseZ = -halfLen * 0.60f
            fin(
                0f, finBaseY, finBaseZ, fuseRad * 2.95f, fuseRad * 3.10f, fuseRad * 0.95f,
                sweep = -fuseRad * 1.85f, cant = 0f, thick = fuseRad * 0.09f, stations = 7,
                colorAt = { s, _ -> if (s > 0.84f) 2 else 1 }
            )
            wing(
                0.10f, finBaseY + fuseRad * 0.22f, -halfLen * 0.80f, halfSpan * 0.33f, fuseRad * 2.2f, fuseRad * 0.80f,
                sweep = -fuseRad * 1.45f, dihedral = 0.30f, thick = fuseRad * 0.08f, stations = 6,
                colorAt = { s, _ -> if (s > 0.88f) 1 else 7 }
            )
            windows(halfLen * 0.78f, -halfLen * 0.62f, 30, 0.10f, 0.048f)
            doorPanel(halfLen * 0.82f, -0.06f, 0.22f, fuseRad * 0.11f)
            doorPanel(halfLen * 0.46f, -0.06f, 0.22f, fuseRad * 0.11f)
            doorPanel(halfLen * 0.06f, -0.06f, 0.22f, fuseRad * 0.11f)
            doorPanel(-halfLen * 0.34f, -0.06f, 0.22f, fuseRad * 0.11f)
            doorPanel(-halfLen * 0.64f, -0.06f, 0.22f, fuseRad * 0.11f)
            gearTricycle(-halfLen * 0.04f, fuseRad * 1.52f, fuseRad * 0.28f, fuseRad * 1.78f, halfLen * 0.70f, bogie = true)
        }

        // 16 TITAN FREIGHTER — high-wing quad cargo lifter
        private fun style16() {
            fuse(FUSE_CARGO, fuseRad, fuseRad * 1.02f, 14, MAT_PAINT) { t, ny ->
                when {
                    t < 0.030f -> 5
                    t in 0.050f..0.100f && ny > 0.04f && ny < 0.50f -> 3
                    ny < -0.38f -> 1
                    ny in -0.30f..-0.20f -> 2
                    else -> 0
                }
            }
            val wy = fuseRad * 0.76f
            val wz = halfLen * 0.20f
            wing(
                fuseRad * 0.15f, wy, wz, halfSpan, 8.8f, 3.10f,
                sweep = -2.70f, dihedral = 0.38f, thick = 0.48f, stations = 8,
                colorAt = { s, k ->
                    when {
                        s > 0.92f -> 2
                        k in 5..7 -> 1
                        else -> 0
                    }
                },
                wingletH = 0.90f, wingletSweep = 0.32f, wingletCant = 0.26f,
                wingletColorAt = { _, _ -> 2 }
            )
            val nr = fuseRad * 0.42f
            for (side in floatArrayOf(-1f, 1f)) {
                for (frac in floatArrayOf(0.32f, 0.50f)) {
                    val ex = side * halfSpan * frac
                    val wp = wingPoint(fuseRad * 0.15f, wy, wz, halfSpan, -2.70f, 0.38f, abs(ex))
                    val ny = wp[1] - nr * 0.88f
                    val zF = wp[0] + nr * 2.7f
                    val len = nr * 5.4f
                    jetEngine(ex, ny, zF, len, nr, 0, 2)
                    body.addBox(ex, wp[1] - nr * 0.25f, wp[0] + nr * 0.60f, nr * 0.20f, nr * 0.36f, nr * 1.20f, 0.22f, 0.25f, 0.30f, MAT_METAL)
                }
                navLight(side * (halfSpan - 0.08f), wy + 0.38f, wz - 2.7f - 0.6f, if (side < 0) 1f else 0.15f, if (side < 0) 0.15f else 1f, 0.3f)
                // belly sponsons
                addEllipsoid(body, cols[0], MAT_PAINT, side * fuseRad * 0.86f, -fuseRad * 0.70f, -halfLen * 0.16f, fuseRad * 0.36f, fuseRad * 0.40f, halfLen * 0.42f, 8, 4)
            }
            val finBaseY = fuseRad * 0.82f
            val finBaseZ = -halfLen * 0.58f
            val finH = fuseRad * 3.25f
            val finSweep = -fuseRad * 2.1f
            fin(
                0f, finBaseY, finBaseZ, finH, fuseRad * 3.4f, fuseRad * 1.05f,
                sweep = finSweep, cant = 0f, thick = fuseRad * 0.095f, stations = 7,
                colorAt = { s, _ -> if (s > 0.86f) 2 else 0 }
            )
            wing(
                0.10f, finBaseY + finH * 0.94f, finBaseZ + finSweep - fuseRad * 0.3f, halfSpan * 0.38f, fuseRad * 1.75f, fuseRad * 0.65f,
                sweep = -fuseRad * 0.95f, dihedral = 0.12f, thick = fuseRad * 0.07f, stations = 5,
                colorAt = { s, _ -> if (s > 0.88f) 2 else 1 }
            )
            windows(halfLen * 0.64f, halfLen * 0.48f, 2, 0.16f, 0.075f)
            // rear cargo ramp
            body.addBox(0f, -fuseRad * 0.22f, -halfLen * 0.95f, fuseRad * 0.52f, fuseRad * 0.30f, fuseRad * 0.08f, 0.22f, 0.25f, 0.30f, MAT_MATTE)
            gearTricycle(-halfLen * 0.12f, fuseRad * 1.55f, fuseRad * 0.25f, fuseRad * 1.75f, halfLen * 0.66f, bogie = true)
        }
    }

    private val FUSE_AERO = arrayOf(
        floatArrayOf(1.00f, 0.32f, 0.34f, 0.00f),
        floatArrayOf(0.97f, 0.70f, 0.72f, 0.00f),
        floatArrayOf(0.88f, 0.86f, 0.88f, 0.00f),
        floatArrayOf(0.70f, 0.94f, 0.96f, 0.01f),
        floatArrayOf(0.45f, 1.00f, 1.00f, 0.02f),
        floatArrayOf(0.15f, 0.98f, 0.96f, 0.02f),
        floatArrayOf(-0.10f, 0.88f, 0.88f, 0.03f),
        floatArrayOf(-0.35f, 0.70f, 0.72f, 0.05f),
        floatArrayOf(-0.60f, 0.48f, 0.52f, 0.08f),
        floatArrayOf(-0.82f, 0.30f, 0.34f, 0.10f),
        floatArrayOf(-0.95f, 0.16f, 0.20f, 0.11f),
        floatArrayOf(-1.00f, 0.06f, 0.08f, 0.12f)
    )

    private val FUSE_STOL = arrayOf(
        floatArrayOf(1.00f, 0.42f, 0.44f, 0.00f),
        floatArrayOf(0.96f, 0.82f, 0.84f, 0.00f),
        floatArrayOf(0.86f, 0.96f, 0.98f, 0.01f),
        floatArrayOf(0.66f, 1.00f, 1.02f, 0.01f),
        floatArrayOf(0.42f, 1.00f, 1.04f, 0.01f),
        floatArrayOf(0.15f, 0.98f, 1.02f, 0.01f),
        floatArrayOf(-0.12f, 0.90f, 0.94f, 0.02f),
        floatArrayOf(-0.38f, 0.72f, 0.76f, 0.04f),
        floatArrayOf(-0.62f, 0.52f, 0.56f, 0.07f),
        floatArrayOf(-0.82f, 0.34f, 0.38f, 0.10f),
        floatArrayOf(-0.95f, 0.18f, 0.20f, 0.12f),
        floatArrayOf(-1.00f, 0.06f, 0.08f, 0.13f)
    )

    private val FUSE_BIPLANE = arrayOf(
        floatArrayOf(1.00f, 0.55f, 0.55f, 0.00f),
        floatArrayOf(0.96f, 0.78f, 0.78f, 0.00f),
        floatArrayOf(0.84f, 0.90f, 0.90f, 0.00f),
        floatArrayOf(0.62f, 0.96f, 0.96f, 0.01f),
        floatArrayOf(0.35f, 0.94f, 0.92f, 0.02f),
        floatArrayOf(0.08f, 0.86f, 0.86f, 0.03f),
        floatArrayOf(-0.18f, 0.74f, 0.76f, 0.04f),
        floatArrayOf(-0.42f, 0.60f, 0.64f, 0.06f),
        floatArrayOf(-0.65f, 0.44f, 0.48f, 0.08f),
        floatArrayOf(-0.85f, 0.28f, 0.32f, 0.10f),
        floatArrayOf(-1.00f, 0.08f, 0.10f, 0.12f)
    )

    private val FUSE_BOOM = arrayOf(
        floatArrayOf(1.00f, 0.40f, 0.42f, 0.00f),
        floatArrayOf(0.94f, 0.80f, 0.82f, 0.00f),
        floatArrayOf(0.80f, 0.96f, 0.98f, 0.00f),
        floatArrayOf(0.52f, 1.00f, 1.00f, 0.01f),
        floatArrayOf(0.20f, 1.00f, 1.00f, 0.01f),
        floatArrayOf(-0.15f, 0.92f, 0.92f, 0.02f),
        floatArrayOf(-0.48f, 0.74f, 0.76f, 0.03f),
        floatArrayOf(-0.78f, 0.52f, 0.56f, 0.05f),
        floatArrayOf(-1.00f, 0.24f, 0.28f, 0.07f)
    )

    private val FUSE_JET = arrayOf(
        floatArrayOf(1.00f, 0.02f, 0.02f, 0.00f),
        floatArrayOf(0.95f, 0.22f, 0.18f, -0.02f),
        floatArrayOf(0.86f, 0.44f, 0.34f, 0.00f),
        floatArrayOf(0.72f, 0.68f, 0.52f, 0.02f),
        floatArrayOf(0.52f, 0.88f, 0.68f, 0.04f),
        floatArrayOf(0.28f, 1.00f, 0.78f, 0.05f),
        floatArrayOf(0.02f, 1.02f, 0.80f, 0.05f),
        floatArrayOf(-0.24f, 0.98f, 0.78f, 0.05f),
        floatArrayOf(-0.50f, 0.90f, 0.74f, 0.06f),
        floatArrayOf(-0.72f, 0.82f, 0.68f, 0.07f),
        floatArrayOf(-0.90f, 0.74f, 0.62f, 0.08f),
        floatArrayOf(-1.00f, 0.68f, 0.58f, 0.08f)
    )

    private val FUSE_BIZ = arrayOf(
        floatArrayOf(1.00f, 0.30f, 0.28f, 0.00f),
        floatArrayOf(0.97f, 0.66f, 0.62f, 0.00f),
        floatArrayOf(0.90f, 0.84f, 0.80f, 0.01f),
        floatArrayOf(0.76f, 0.96f, 0.94f, 0.02f),
        floatArrayOf(0.55f, 1.00f, 1.00f, 0.03f),
        floatArrayOf(0.30f, 1.00f, 1.00f, 0.03f),
        floatArrayOf(0.02f, 0.96f, 0.96f, 0.04f),
        floatArrayOf(-0.28f, 0.86f, 0.86f, 0.06f),
        floatArrayOf(-0.55f, 0.72f, 0.72f, 0.10f),
        floatArrayOf(-0.78f, 0.54f, 0.54f, 0.16f),
        floatArrayOf(-0.93f, 0.34f, 0.34f, 0.24f),
        floatArrayOf(-1.00f, 0.16f, 0.18f, 0.30f)
    )

    private val FUSE_CARGO = arrayOf(
        floatArrayOf(1.00f, 0.30f, 0.30f, -0.04f),
        floatArrayOf(0.97f, 0.64f, 0.64f, -0.03f),
        floatArrayOf(0.88f, 0.84f, 0.84f, -0.01f),
        floatArrayOf(0.72f, 0.95f, 0.96f, 0.00f),
        floatArrayOf(0.50f, 1.00f, 1.00f, 0.01f),
        floatArrayOf(0.25f, 1.00f, 1.00f, 0.02f),
        floatArrayOf(0.00f, 0.98f, 0.98f, 0.02f),
        floatArrayOf(-0.28f, 0.94f, 0.94f, 0.03f),
        floatArrayOf(-0.52f, 0.86f, 0.86f, 0.05f),
        floatArrayOf(-0.74f, 0.72f, 0.72f, 0.09f),
        floatArrayOf(-0.90f, 0.52f, 0.52f, 0.16f),
        floatArrayOf(-1.00f, 0.26f, 0.28f, 0.24f)
    )
}
