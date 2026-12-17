package com.example.engine.gl

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Smooth-shaded 3D geometry primitives for sculpted vehicle bodywork, tubes, canopies,
 * and multi-spoke wheels with brake rotors.
 *
 * All triangles wind Counter-Clockwise (CCW) when viewed from the exterior face so
 * OpenGL ES 2.0 `GL_BACK` face culling and vertex-normal lighting align cleanly.
 */
internal object VehicleSculptPrimitives {

    // Solid white tile in texAtlas (col=3, row=3)
    const val U0 = 0.758f
    const val V0 = 0.758f
    const val U1 = 0.992f
    const val V1 = 0.992f

    class LoftPoint(
        val x: Float,
        val y: Float,
        val z: Float,
        val r: Float,
        val g: Float,
        val b: Float,
        val matMode: Float
    )

    /**
     * Emits a smooth-shaded surface across longitudinal stations (each station having the
     * same count of points ordered CCW around +Z when closed, or left-to-right across top/side).
     * Vertex normals are averaged from adjacent incident triangle face normals so curved
     * automotive bodywork renders with smooth clearcoat highlights rather than flat box facets.
     */
    fun addSmoothLoft(
        mb: MeshBuilder,
        stations: List<List<LoftPoint>>,
        closedLoop: Boolean = true,
        capStart: Boolean = true,
        capEnd: Boolean = true
    ) {
        val sCount = stations.size
        if (sCount < 2) return
        val pCount = stations[0].size
        if (pCount < 2) return

        val ringStride = pCount
        val totalPts = sCount * ringStride
        val nxAccum = FloatArray(totalPts)
        val nyAccum = FloatArray(totalPts)
        val nzAccum = FloatArray(totalPts)

        val segCols = if (closedLoop) pCount else pCount - 1

        fun accumulateTri(a: Int, b: Int, c: Int) {
            val sa = a / ringStride; val ia = a % ringStride
            val sb = b / ringStride; val ib = b % ringStride
            val sc = c / ringStride; val ic = c % ringStride
            val pa = stations[sa][ia]
            val pb = stations[sb][ib]
            val pc = stations[sc][ic]

            val ux = pb.x - pa.x; val uy = pb.y - pa.y; val uz = pb.z - pa.z
            val vx = pc.x - pa.x; val vy = pc.y - pa.y; val vz = pc.z - pa.z
            val cx = uy * vz - uz * vy
            val cy = uz * vx - ux * vz
            val cz = ux * vy - uy * vx

            nxAccum[a] += cx; nyAccum[a] += cy; nzAccum[a] += cz
            nxAccum[b] += cx; nyAccum[b] += cy; nzAccum[b] += cz
            nxAccum[c] += cx; nyAccum[c] += cy; nzAccum[c] += cz
        }

        for (s in 0 until sCount - 1) {
            for (i in 0 until segCols) {
                val iNext = (i + 1) % pCount
                val v0 = (s + 1) * ringStride + i      // front, i
                val v1 = s * ringStride + i            // back, i
                val v2 = s * ringStride + iNext        // back, i+1
                val v3 = (s + 1) * ringStride + iNext  // front, i+1
                accumulateTri(v0, v1, v2)
                accumulateTri(v0, v2, v3)
            }
        }

        val vIndices = IntArray(totalPts)
        for (s in 0 until sCount) {
            val vCoord = V0 + (V1 - V0) * (s.toFloat() / (sCount - 1))
            for (i in 0 until pCount) {
                val idx = s * ringStride + i
                val p = stations[s][i]
                var nx = nxAccum[idx]
                var ny = nyAccum[idx]
                var nz = nzAccum[idx]
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                if (len > 1e-6f) {
                    nx /= len; ny /= len; nz /= len
                } else {
                    nx = 0f; ny = 1f; nz = 0f
                }
                val uCoord = U0 + (U1 - U0) * (i.toFloat() / (pCount - 1).coerceAtLeast(1))
                vIndices[idx] = mb.addVertex(
                    p.x, p.y, p.z,
                    nx, ny, nz,
                    uCoord, vCoord,
                    p.r.coerceIn(0f, 1f), p.g.coerceIn(0f, 1f), p.b.coerceIn(0f, 1f),
                    p.matMode
                )
            }
        }

        for (s in 0 until sCount - 1) {
            for (i in 0 until segCols) {
                val iNext = (i + 1) % pCount
                val v0 = vIndices[(s + 1) * ringStride + i]
                val v1 = vIndices[s * ringStride + i]
                val v2 = vIndices[s * ringStride + iNext]
                val v3 = vIndices[(s + 1) * ringStride + iNext]
                mb.addTriangle(v0, v1, v2)
                mb.addTriangle(v0, v2, v3)
            }
        }

        if (closedLoop && capStart && pCount >= 3) {
            emitFlatCap(mb, stations[0], flip = true)
        }
        if (closedLoop && capEnd && pCount >= 3) {
            emitFlatCap(mb, stations[sCount - 1], flip = false)
        }
    }

    private fun emitFlatCap(mb: MeshBuilder, ring: List<LoftPoint>, flip: Boolean) {
        var cx = 0f; var cy = 0f; var cz = 0f
        var cr = 0f; var cg = 0f; var cb = 0f
        var mat = ring[0].matMode
        val n = ring.size
        for (p in ring) {
            cx += p.x; cy += p.y; cz += p.z
            cr += p.r; cg += p.g; cb += p.b
            mat = p.matMode
        }
        cx /= n; cy /= n; cz /= n
        cr /= n; cg /= n; cb /= n

        // Estimate cap normal from first two edges
        val p0 = ring[0]; val p1 = ring[1]
        val ux = p0.x - cx; val uy = p0.y - cy; val uz = p0.z - cz
        val vx = p1.x - cx; val vy = p1.y - cy; val vz = p1.z - cz
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        if (flip) { nx = -nx; ny = -ny; nz = -nz }
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len > 1e-6f) {
            nx /= len; ny /= len; nz /= len
        } else {
            nx = 0f; ny = 0f; nz = if (flip) -1f else 1f
        }

        val cIdx = mb.addVertex(cx, cy, cz, nx, ny, nz, (U0 + U1) * 0.5f, (V0 + V1) * 0.5f, cr, cg, cb, mat)
        val rIdx = IntArray(n) { i ->
            val p = ring[i]
            mb.addVertex(p.x, p.y, p.z, nx, ny, nz, U0, V0, p.r, p.g, p.b, p.matMode)
        }
        for (i in 0 until n) {
            val iNext = (i + 1) % n
            if (flip) {
                mb.addTriangle(cIdx, rIdx[iNext], rIdx[i])
            } else {
                mb.addTriangle(cIdx, rIdx[i], rIdx[iNext])
            }
        }
    }

    /**
     * Emits a smooth tubular strut/limb/exhaust/fork pipe between two 3D endpoints
     * with independent start/end radii and optional oval scaling in local right/up.
     */
    fun addTube(
        mb: MeshBuilder,
        x0: Float, y0: Float, z0: Float, rx0: Float, ry0: Float,
        x1: Float, y1: Float, z1: Float, rx1: Float, ry1: Float,
        sides: Int,
        r: Float, g: Float, b: Float,
        matMode: Float,
        capStart: Boolean = true,
        capEnd: Boolean = true
    ) {
        val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (len < 1e-4f) return
        val fx = dx / len; val fy = dy / len; val fz = dz / len

        // Robust orthonormal basis around tube axis
        var upX = 0f; var upY = 1f; var upZ = 0f
        if (kotlin.math.abs(fy) > 0.92f) {
            upX = 0f; upY = 0f; upZ = 1f
        }
        // right = normalize(up x forward) -> preserves CCW ordering when circling around +forward
        var rgtX = upY * fz - upZ * fy
        var rgtY = upZ * fx - upX * fz
        var rgtZ = upX * fy - upY * fx
        val rLen = sqrt(rgtX * rgtX + rgtY * rgtY + rgtZ * rgtZ).coerceAtLeast(1e-5f)
        rgtX /= rLen; rgtY /= rLen; rgtZ /= rLen

        val orthoUpX = fy * rgtZ - fz * rgtY
        val orthoUpY = fz * rgtX - fx * rgtZ
        val orthoUpZ = fx * rgtY - fy * rgtX

        val step = (2.0 * PI / sides).toFloat()
        val ring0 = ArrayList<LoftPoint>(sides)
        val ring1 = ArrayList<LoftPoint>(sides)
        for (i in 0 until sides) {
            val a = i * step
            val ca = cos(a)
            val sa = sin(a)
            val px0 = x0 + rgtX * (ca * rx0) + orthoUpX * (sa * ry0)
            val py0 = y0 + rgtY * (ca * rx0) + orthoUpY * (sa * ry0)
            val pz0 = z0 + rgtZ * (ca * rx0) + orthoUpZ * (sa * ry0)
            ring0.add(LoftPoint(px0, py0, pz0, r, g, b, matMode))

            val px1 = x1 + rgtX * (ca * rx1) + orthoUpX * (sa * ry1)
            val py1 = y1 + rgtY * (ca * rx1) + orthoUpY * (sa * ry1)
            val pz1 = z1 + rgtZ * (ca * rx1) + orthoUpZ * (sa * ry1)
            ring1.add(LoftPoint(px1, py1, pz1, r, g, b, matMode))
        }
        addSmoothLoft(mb, listOf(ring0, ring1), closedLoop = true, capStart = capStart, capEnd = capEnd)
    }

    /**
     * Emits a smooth 3D ellipsoid (for aerodynamic helmets, fuel-tank bulbs, mirror housings).
     */
    fun addEllipsoid(
        mb: MeshBuilder,
        cx: Float, cy: Float, cz: Float,
        rx: Float, ry: Float, rz: Float,
        latRings: Int, lonSegs: Int,
        r: Float, g: Float, b: Float,
        matMode: Float
    ) {
        val stations = ArrayList<List<LoftPoint>>(latRings + 1)
        for (s in 0..latRings) {
            val t = s.toFloat() / latRings
            // z sweeps -rz -> +rz
            val phi = (t - 0.5f) * PI.toFloat()
            val zOff = sin(phi) * rz
            val ringScale = cos(phi).coerceAtLeast(0.04f)
            val ring = ArrayList<LoftPoint>(lonSegs)
            val shade = 0.94f + 0.08f * (1f - kotlin.math.abs(t - 0.5f) * 2f)
            for (i in 0 until lonSegs) {
                val theta = (i.toFloat() / lonSegs) * (2.0 * PI).toFloat()
                val px = cx + cos(theta) * rx * ringScale
                val py = cy + sin(theta) * ry * ringScale
                ring.add(LoftPoint(px, py, cz + zOff, r * shade, g * shade, b * shade, matMode))
            }
            stations.add(ring)
        }
        addSmoothLoft(mb, stations, closedLoop = true, capStart = true, capEnd = true)
    }

    /**
     * Builds a sculpted wheel revolved smoothly around X-axis with:
     * - Crowned toroidal tire tread + curved sidewalls
     * - Machined outer alloy rim lip + deep anodized recessed barrel
     * - Volumetric 3D spokes (twin-spoke Y layout or classic radial) + center lug cap
     * - Inner slotted metallic brake rotor disc (stationary calipers sit in bodyMesh!)
     */
    fun buildSculptedWheel(
        radius: Float,
        halfWidth: Float,
        ar: Float, ag: Float, ab: Float,
        radialSides: Int,
        spokeCount: Int,
        hubless: Boolean = false,
        whitewall: Boolean = false,
        alloyR: Float = 0.78f,
        alloyG: Float = 0.81f,
        alloyB: Float = 0.86f
    ): CpuMeshData {
        val mb = MeshBuilder(initialVertices = 1400, initialIndices = 2800)
        val step = (2.0 * PI / radialSides).toFloat()
        val rimR = radius * 0.67f
        val rotorR = radius * 0.52f

        // 1. Revolved toroidal tire + alloy lip + inner barrel profile
        // Profile points from inside (-X) around tread crown to outside (+X) and deep into both barrels
        class ProfPt(val x: Float, val rad: Float, val r: Float, val g: Float, val b: Float, val mat: Float)

        val tireDarkR = if (hubless) 0.09f else 0.10f
        val tireDarkG = if (hubless) 0.10f else 0.105f
        val tireDarkB = if (hubless) 0.12f else 0.12f
        val swR = when {
            hubless -> ar * 0.25f + 0.08f
            whitewall -> 0.84f
            else -> 0.13f
        }
        val swG = when {
            hubless -> ag * 0.25f + 0.08f
            whitewall -> 0.82f
            else -> 0.135f
        }
        val swB = when {
            hubless -> ab * 0.25f + 0.10f
            whitewall -> 0.78f
            else -> 0.15f
        }
        val swMat = if (hubless) 0.65f else 0.28f

        val profile = if (hubless) {
            listOf(
                ProfPt(-halfWidth * 0.85f, rimR * 0.90f, ar, ag, ab, 1.85f),
                ProfPt(-halfWidth * 1.00f, radius * 0.84f, swR, swG, swB, swMat),
                ProfPt(-halfWidth * 0.92f, radius * 0.96f, tireDarkR, tireDarkG, tireDarkB, 0.35f),
                ProfPt(-halfWidth * 0.48f, radius, tireDarkR * 1.1f, tireDarkG * 1.1f, tireDarkB * 1.1f, 0.30f),
                ProfPt(halfWidth * 0.48f, radius, tireDarkR * 1.1f, tireDarkG * 1.1f, tireDarkB * 1.1f, 0.30f),
                ProfPt(halfWidth * 0.92f, radius * 0.96f, tireDarkR, tireDarkG, tireDarkB, 0.35f),
                ProfPt(halfWidth * 1.00f, radius * 0.84f, swR, swG, swB, swMat),
                ProfPt(halfWidth * 0.85f, rimR * 0.90f, ar, ag, ab, 1.85f)
            )
        } else {
            listOf(
                ProfPt(-halfWidth * 0.36f, rimR * 0.82f, 0.14f, 0.15f, 0.18f, 0.55f), // inner barrel -X
                ProfPt(-halfWidth * 0.80f, rimR * 0.95f, alloyR * 0.88f, alloyG * 0.88f, alloyB * 0.88f, 0.88f), // inner alloy lip
                ProfPt(-halfWidth * 0.82f, rimR * 1.02f, swR * 0.85f, swG * 0.85f, swB * 0.85f, swMat),
                ProfPt(-halfWidth * 1.03f, radius * 0.84f, swR, swG, swB, swMat),       // sidewall bulge -X
                ProfPt(-halfWidth * 0.93f, radius * 0.968f, tireDarkR, tireDarkG, tireDarkB, 0.22f),
                ProfPt(-halfWidth * 0.52f, radius, tireDarkR, tireDarkG, tireDarkB, 0.18f),
                ProfPt(halfWidth * 0.52f, radius, tireDarkR, tireDarkG, tireDarkB, 0.18f),
                ProfPt(halfWidth * 0.93f, radius * 0.968f, tireDarkR, tireDarkG, tireDarkB, 0.22f),
                ProfPt(halfWidth * 1.03f, radius * 0.84f, swR, swG, swB, swMat),        // sidewall bulge +X
                ProfPt(halfWidth * 0.82f, rimR * 1.02f, swR, swG, swB, swMat),
                ProfPt(halfWidth * 0.80f, rimR * 0.95f, alloyR, alloyG, alloyB, 0.90f), // outer alloy lip
                ProfPt(halfWidth * 0.34f, rimR * 0.82f, 0.14f, 0.15f, 0.18f, 0.55f)    // inner barrel +X
            )
        }

        // Convert profile into revolved ring stations around circumference angle theta
        // Note: stations follow X-revolved wheel ring -> build quads explicitly with verified normals
        val profLen = profile.size
        val ringVerts = Array(radialSides + 1) { IntArray(profLen) }
        for (i in 0..radialSides) {
            val a = i * step
            val sinA = sin(a)
            val cosA = cos(a)
            val uCoord = U0 + (U1 - U0) * (i.toFloat() / radialSides)
            for (p in 0 until profLen) {
                val pt = profile[p]
                val prevP = profile[(p - 1).coerceAtLeast(0)]
                val nextP = profile[(p + 1).coerceAtMost(profLen - 1)]
                // Tangent in (X, R) plane -> outward normal in (X, R) plane
                val tx = nextP.x - prevP.x
                val tr = nextP.rad - prevP.rad
                // In (x, r) plane going -X -> crown(+r) -> +X -> inner barrel: outward normal is (-tr, +tx)
                var nX = -tr
                var nRad = tx
                val nLen = sqrt(nX * nX + nRad * nRad).coerceAtLeast(1e-5f)
                nX /= nLen
                nRad /= nLen

                val py = sinA * pt.rad
                val pz = cosA * pt.rad
                val ny = sinA * nRad
                val nz = cosA * nRad
                val vCoord = V0 + (V1 - V0) * (p.toFloat() / (profLen - 1))
                ringVerts[i][p] = mb.addVertex(
                    pt.x, py, pz,
                    nX, ny, nz,
                    uCoord, vCoord,
                    pt.r, pt.g, pt.b, pt.mat
                )
            }
        }
        for (i in 0 until radialSides) {
            for (p in 0 until profLen - 1) {
                val v0 = ringVerts[i][p]
                val v1 = ringVerts[i + 1][p]
                val v2 = ringVerts[i + 1][p + 1]
                val v3 = ringVerts[i][p + 1]
                // Verify outward winding: (v1-v0) along +theta (-cosA*r*d, +sinA*r*d? wait: d/da(sin,cos) = (+cos, -sin))
                // Wait: at a=0 -> y=0, z=+r. d/da -> (+r, 0) in (y,z), i.e., +Y direction!
                // (v1-v0) = +Y direction along tread; (v3-v0) = +X direction from -X toward +X.
                // +X x +Y = +Z (strictly outward at a=0!). So (v0, v3, v2) and (v0, v2, v1) wind CCW outward!
                mb.addTriangle(v0, v3, v2)
                mb.addTriangle(v0, v2, v1)
            }
        }

        if (hubless) {
            // Hubless Tron wheel: dual glowing side ring hoops + dark carbon inner stator gap
            val rIn = rimR * 0.72f
            val rOut = rimR * 0.91f
            for (sideSign in intArrayOf(-1, 1)) {
                val sx = sideSign * halfWidth * 0.84f
                for (i in 0 until radialSides) {
                    val a0 = i * step
                    val a1 = (i + 1) * step
                    val v0 = mb.addVertex(sx, sin(a0) * rIn, cos(a0) * rIn, sideSign.toFloat(), 0f, 0f, U0, V0, ar, ag, ab, 1.9f)
                    val v1 = mb.addVertex(sx, sin(a0) * rOut, cos(a0) * rOut, sideSign.toFloat(), 0f, 0f, U1, V0, ar, ag, ab, 1.9f)
                    val v2 = mb.addVertex(sx, sin(a1) * rOut, cos(a1) * rOut, sideSign.toFloat(), 0f, 0f, U1, V1, ar, ag, ab, 1.9f)
                    val v3 = mb.addVertex(sx, sin(a1) * rIn, cos(a1) * rIn, sideSign.toFloat(), 0f, 0f, U0, V1, ar, ag, ab, 1.9f)
                    if (sideSign > 0) {
                        mb.addTriangle(v0, v2, v1); mb.addTriangle(v0, v3, v2)
                    } else {
                        mb.addTriangle(v0, v1, v2); mb.addTriangle(v0, v2, v3)
                    }
                }
            }
            return mb.build()
        }

        // 2. Ventilated Slotted Brake Rotor Disc (metallic steel rotor + dark hub hat)
        val rotorInner = radius * 0.25f
        val rotorX = halfWidth * 0.14f
        for (sideSign in intArrayOf(-1, 1)) {
            val rxPos = sideSign * rotorX
            for (i in 0 until radialSides) {
                val a0 = i * step
                val a1 = (i + 1) * step
                val slotShade = if (i % 3 == 0) 0.78f else 1.0f
                val rr = 0.64f * slotShade
                val rg = 0.67f * slotShade
                val rb = 0.72f * slotShade
                val v0 = mb.addVertex(rxPos, sin(a0) * rotorInner, cos(a0) * rotorInner, sideSign.toFloat(), 0f, 0f, U0, V0, rr * 0.55f, rg * 0.55f, rb * 0.55f, 0.85f)
                val v1 = mb.addVertex(rxPos, sin(a0) * rotorR, cos(a0) * rotorR, sideSign.toFloat(), 0f, 0f, U1, V0, rr, rg, rb, 0.92f)
                val v2 = mb.addVertex(rxPos, sin(a1) * rotorR, cos(a1) * rotorR, sideSign.toFloat(), 0f, 0f, U1, V1, rr, rg, rb, 0.92f)
                val v3 = mb.addVertex(rxPos, sin(a1) * rotorInner, cos(a1) * rotorInner, sideSign.toFloat(), 0f, 0f, U0, V1, rr * 0.55f, rg * 0.55f, rb * 0.55f, 0.85f)
                if (sideSign > 0) {
                    mb.addTriangle(v0, v2, v1); mb.addTriangle(v0, v3, v2)
                } else {
                    mb.addTriangle(v0, v1, v2); mb.addTriangle(v0, v2, v3)
                }
            }
        }

        // 3. Sculpted 3D Multi-Spoke Alloy Arms (on both +X outer face and -X inner face on LOD0; outer-only on LOD1)
        val spokeFaceX = halfWidth * 0.68f
        val hubOuterR = radius * 0.24f
        val spokeOuterR = rimR * 0.88f
        val spokeHalfThick = if (radialSides >= 20) 0.020f else 0.026f
        val spokeSides = if (radialSides >= 20) intArrayOf(-1, 1) else intArrayOf(1)

        for (sideSign in spokeSides) {
            val sx = sideSign * spokeFaceX
            val hubDepth = sideSign * halfWidth * 0.54f
            // Center alloy hub + lug cap
            val hubSides = if (radialSides >= 20) 10 else 6
            addTube(
                mb,
                sideSign * halfWidth * 0.10f, 0f, 0f, hubOuterR * 0.92f, hubOuterR * 0.92f,
                sx * 1.06f, 0f, 0f, hubOuterR * 0.78f, hubOuterR * 0.78f,
                sides = hubSides,
                r = alloyR * 0.82f, g = alloyG * 0.82f, b = alloyB * 0.82f,
                matMode = 0.88f
            )
            // Accent anodized center-lock nut
            addTube(
                mb,
                sx * 0.96f, 0f, 0f, radius * 0.11f, radius * 0.11f,
                sx * 1.12f, 0f, 0f, radius * 0.08f, radius * 0.08f,
                sides = 6,
                r = ar, g = ag, b = ab,
                matMode = 0.90f
            )

            // Twin-spoke Y arms around wheel
            val spokeStep = (2.0 * PI / spokeCount).toFloat()
            val spokeTubeSides = 4
            for (sp in 0 until spokeCount) {
                val baseA = sp * spokeStep
                val midY = sin(baseA) * (hubOuterR * 1.15f)
                val midZ = cos(baseA) * (hubOuterR * 1.15f)
                val yA = sin(baseA - 0.13f) * spokeOuterR
                val zA = cos(baseA - 0.13f) * spokeOuterR
                val yB = sin(baseA + 0.13f) * spokeOuterR
                val zB = cos(baseA + 0.13f) * spokeOuterR

                // Stem from center hub out to split point
                addTube(
                    mb,
                    hubDepth, sin(baseA) * hubOuterR * 0.5f, cos(baseA) * hubOuterR * 0.5f, spokeHalfThick, spokeHalfThick * 1.3f,
                    sx, midY, midZ, spokeHalfThick * 0.85f, spokeHalfThick,
                    sides = spokeTubeSides,
                    r = alloyR, g = alloyG, b = alloyB, matMode = 0.92f,
                    capStart = false, capEnd = false
                )
                // Twin V-branches to rim barrel
                addTube(
                    mb,
                    sx, midY, midZ, spokeHalfThick * 0.8f, spokeHalfThick * 0.9f,
                    sx * 1.08f, yA, zA, spokeHalfThick * 0.65f, spokeHalfThick * 0.75f,
                    sides = spokeTubeSides,
                    r = alloyR, g = alloyG, b = alloyB, matMode = 0.92f,
                    capStart = false, capEnd = true
                )
                addTube(
                    mb,
                    sx, midY, midZ, spokeHalfThick * 0.8f, spokeHalfThick * 0.9f,
                    sx * 1.08f, yB, zB, spokeHalfThick * 0.65f, spokeHalfThick * 0.75f,
                    sides = spokeTubeSides,
                    r = alloyR, g = alloyG, b = alloyB, matMode = 0.92f,
                    capStart = false, capEnd = true
                )
            }
        }

        return mb.build()
    }
}
