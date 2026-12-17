package com.example.engine.stunt

import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.MeshBuilder
import com.example.model.SceneryType
import com.example.model.StuntSegmentType
import kotlin.math.max
import kotlin.math.sqrt

class StuntChunkData(
    val chunkIndex: Int,
    val deckMesh: CpuMeshData,
    val propsMesh: CpuMeshData,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val boundingRadius: Float
)

class BuiltStuntGeometry(
    val chunks: List<StuntChunkData>
)

/**
 * Builds chunked 3D stunt arena geometry directly from [StuntCourseGeometry]:
 * - Solid road decks (with underside truss plates so loops & corkscrews stay solid from any view)
 * - Open chasm gaps (empty air between ramp lips and landing pads!)
 * - Glowing boost pad chevrons, ramp edge hazard rails, narrow precision beams
 * - Checkpoint glowing light gates & grand finish arch
 * - Arena valley floor + distant skyline/neon/canyon spires below y = 0
 */
object StuntTrackMeshBuilder {

    private fun tileUV(col: Int, row: Int): FloatArray {
        val pad = 0.008f
        return floatArrayOf(col * 0.25f + pad, row * 0.25f + pad, (col + 1) * 0.25f - pad, (row + 1) * 0.25f - pad)
    }

    private val TILE_KERB = tileUV(0, 0)
    private val TILE_BARRIER = tileUV(1, 0)
    private val TILE_TERRAIN = tileUV(2, 0)
    private val TILE_FINISH = tileUV(3, 0)
    private val TILE_BUILDING = tileUV(0, 1)
    private val TILE_NEON_SIGN = tileUV(1, 1)
    private val TILE_ROCK = tileUV(1, 2)
    private val TILE_SYNTH = tileUV(0, 3)
    private val TILE_STEEL = tileUV(2, 3)
    private val TILE_SOLID = tileUV(3, 3)

    fun buildCourseGeometry(geometry: StuntCourseGeometry, chunkCount: Int = 10): BuiltStuntGeometry {
        val n = geometry.sampleCount
        val course = geometry.course
        val stepPerChunk = (n - 1 + chunkCount - 1) / chunkCount
        val chunks = ArrayList<StuntChunkData>(chunkCount + 1)

        val accR = course.accentColor.red
        val accG = course.accentColor.green
        val accB = course.accentColor.blue
        val deckR = (course.deckColor.red * 1.35f + 0.14f).coerceIn(0.24f, 0.88f)
        val deckG = (course.deckColor.green * 1.35f + 0.14f).coerceIn(0.24f, 0.88f)
        val deckB = (course.deckColor.blue * 1.35f + 0.14f).coerceIn(0.24f, 0.92f)
        val railR = course.railColor.red
        val railG = course.railColor.green
        val railB = course.railColor.blue

        for (c in 0 until chunkCount) {
            val startIdx = c * stepPerChunk
            val endIdx = minOf(n - 1, startIdx + stepPerChunk)
            if (startIdx >= n - 1) break

            val deckMb = MeshBuilder(initialVertices = 1024, initialIndices = 2048)
            val propMb = MeshBuilder(initialVertices = 2048, initialIndices = 4096)

            var minBx = Float.MAX_VALUE; var maxBx = -Float.MAX_VALUE
            var minBy = Float.MAX_VALUE; var maxBy = -Float.MAX_VALUE
            var minBz = Float.MAX_VALUE; var maxBz = -Float.MAX_VALUE

            fun expand(x: Float, y: Float, z: Float) {
                if (x < minBx) minBx = x; if (x > maxBx) maxBx = x
                if (y < minBy) minBy = y; if (y > maxBy) maxBy = y
                if (z < minBz) minBz = z; if (z > maxBz) maxBz = z
            }

            for (s in startIdx until endIdx) {
                val sNext = s + 1
                val px0 = geometry.posX[s]; val py0 = geometry.posY[s]; val pz0 = geometry.posZ[s]
                val px1 = geometry.posX[sNext]; val py1 = geometry.posY[sNext]; val pz1 = geometry.posZ[sNext]
                expand(px0, py0, pz0)
                expand(px1, py1, pz1)

                // If either endpoint has no deck (open chasm GAP!), emit nothing so the sky/abyss shows cleanly
                if (!geometry.hasDeck[s] || !geometry.hasDeck[sNext]) {
                    expand(px0, py0 - 24f, pz0)
                    continue
                }

                val rx0 = geometry.rightX[s]; val ry0 = geometry.rightY[s]; val rz0 = geometry.rightZ[s]
                val rx1 = geometry.rightX[sNext]; val ry1 = geometry.rightY[sNext]; val rz1 = geometry.rightZ[sNext]
                val ux0 = geometry.upX[s]; val uy0 = geometry.upY[s]; val uz0 = geometry.upZ[s]
                val ux1 = geometry.upX[sNext]; val uy1 = geometry.upY[sNext]; val uz1 = geometry.upZ[sNext]
                val hw0 = geometry.halfWidth[s]
                val hw1 = geometry.halfWidth[sNext]
                val segType = geometry.segmentTypeAtSample[s]

                val l0x = px0 - rx0 * hw0; val l0y = py0 - ry0 * hw0; val l0z = pz0 - rz0 * hw0
                val r0x = px0 + rx0 * hw0; val r0y = py0 + ry0 * hw0; val r0z = pz0 + rz0 * hw0
                val l1x = px1 - rx1 * hw1; val l1y = py1 - ry1 * hw1; val l1z = pz1 - rz1 * hw1
                val r1x = px1 + rx1 * hw1; val r1y = py1 + ry1 * hw1; val r1z = pz1 + rz1 * hw1

                val v0 = geometry.sampleDist[s] / 12f
                val v1 = geometry.sampleDist[sNext] / 12f
                val matMode = if (segType == StuntSegmentType.VERTICAL_LOOP || segType == StuntSegmentType.CORKSCREW) 0.70f else 0.45f

                // 1. Top driveable surface (using main road asphalt/deck texture)
                val ti0 = deckMb.addVertex(l0x, l0y, l0z, ux0, uy0, uz0, 0f, v0, deckR, deckG, deckB, matMode)
                val ti1 = deckMb.addVertex(l1x, l1y, l1z, ux1, uy1, uz1, 0f, v1, deckR, deckG, deckB, matMode)
                val ti2 = deckMb.addVertex(r1x, r1y, r1z, ux1, uy1, uz1, 1f, v1, deckR, deckG, deckB, matMode)
                val ti3 = deckMb.addVertex(r0x, r0y, r0z, ux0, uy0, uz0, 1f, v0, deckR, deckG, deckB, matMode)
                deckMb.addTriangle(ti0, ti1, ti2)
                deckMb.addTriangle(ti0, ti2, ti3)

                // 2. Underside structural slab & side fascia girders (keeps loops, ramps & decks thick and 3D!)
                val thickness = if (segType == StuntSegmentType.NARROW_BEAM) 1.6f else 1.35f
                val uvSteel = TILE_STEEL
                val ul0x = l0x - ux0 * thickness; val ul0y = l0y - uy0 * thickness; val ul0z = l0z - uz0 * thickness
                val ur0x = r0x - ux0 * thickness; val ur0y = r0y - uy0 * thickness; val ur0z = r0z - uz0 * thickness
                val ul1x = l1x - ux1 * thickness; val ul1y = l1y - uy1 * thickness; val ul1z = l1z - uz1 * thickness
                val ur1x = r1x - ux1 * thickness; val ur1y = r1y - uy1 * thickness; val ur1z = r1z - uz1 * thickness

                // Left girder side
                propMb.addQuad(
                    ul0x, ul0y, ul0z, uvSteel[0], uvSteel[3],
                    l0x, l0y, l0z, uvSteel[0], uvSteel[1],
                    l1x, l1y, l1z, uvSteel[2], uvSteel[1],
                    ul1x, ul1y, ul1z, uvSteel[2], uvSteel[3],
                    -rx0, -ry0, -rz0, 0.48f, 0.52f, 0.62f, 0.45f
                )
                // Right girder side
                propMb.addQuad(
                    ur1x, ur1y, ur1z, uvSteel[0], uvSteel[3],
                    r1x, r1y, r1z, uvSteel[0], uvSteel[1],
                    r0x, r0y, r0z, uvSteel[2], uvSteel[1],
                    ur0x, ur0y, ur0z, uvSteel[2], uvSteel[3],
                    rx0, ry0, rz0, 0.48f, 0.52f, 0.62f, 0.45f
                )
                // Underside soffit (visible underneath ramps, loops & corkscrews)
                propMb.addQuad(
                    ur0x, ur0y, ur0z, uvSteel[0], uvSteel[1],
                    ur1x, ur1y, ur1z, uvSteel[2], uvSteel[1],
                    ul1x, ul1y, ul1z, uvSteel[2], uvSteel[3],
                    ul0x, ul0y, ul0z, uvSteel[0], uvSteel[3],
                    -ux0, -uy0, -uz0, 0.25f, 0.28f, 0.36f, 0.30f
                )

                // 3. Glowing edge strips (ramps, loops, corkscrews, narrow beams highlight boundaries clearly!)
                val railW = 0.55f
                val railH = when (segType) {
                    StuntSegmentType.START_PAD, StuntSegmentType.LANDING_PAD, StuntSegmentType.FINISH_PLATFORM -> 0.55f
                    StuntSegmentType.NARROW_BEAM -> 0.14f
                    else -> 0.24f
                }
                val isEmissiveEdge = course.isNight || segType == StuntSegmentType.RAMP || segType == StuntSegmentType.VERTICAL_LOOP || segType == StuntSegmentType.CORKSCREW
                val edgeMat = if (isEmissiveEdge) 1.55f else 0.45f
                val edgeTile = if (segType == StuntSegmentType.RAMP) TILE_KERB else TILE_SOLID
                val er = if (segType == StuntSegmentType.RAMP && (s % 2 == 0)) 1.0f else railR
                val eg = if (segType == StuntSegmentType.RAMP && (s % 2 == 0)) 0.78f else railG
                val eb = if (segType == StuntSegmentType.RAMP && (s % 2 == 0)) 0.12f else railB

                propMb.addQuad(
                    l0x - rx0 * railW + ux0 * railH, l0y - ry0 * railW + uy0 * railH, l0z - rz0 * railW + uz0 * railH, edgeTile[0], edgeTile[1],
                    l1x - rx1 * railW + ux1 * railH, l1y - ry1 * railW + uy1 * railH, l1z - rz1 * railW + uz1 * railH, edgeTile[0], edgeTile[3],
                    l1x, l1y, l1z, edgeTile[2], edgeTile[3],
                    l0x, l0y, l0z, edgeTile[2], edgeTile[1],
                    ux0, uy0, uz0, er, eg, eb, edgeMat
                )
                propMb.addQuad(
                    r0x, r0y, r0z, edgeTile[0], edgeTile[1],
                    r1x, r1y, r1z, edgeTile[0], edgeTile[3],
                    r1x + rx1 * railW + ux1 * railH, r1y + ry1 * railW + uy1 * railH, r1z + rz1 * railW + uz1 * railH, edgeTile[2], edgeTile[3],
                    r0x + rx0 * railW + ux0 * railH, r0y + ry0 * railW + uy0 * railH, r0z + rz0 * railW + uz0 * railH, edgeTile[2], edgeTile[1],
                    ux0, uy0, uz0, er, eg, eb, edgeMat
                )

                // 4. Boost Pad glowing center strips
                if (geometry.hasBoostPad[s]) {
                    val bw = (hw0 * 0.42f).coerceAtLeast(1.8f)
                    val bt = TILE_SYNTH
                    propMb.addQuad(
                        px0 - rx0 * bw + ux0 * 0.04f, py0 - ry0 * bw + uy0 * 0.04f, pz0 - rz0 * bw + uz0 * 0.04f, bt[0], bt[1],
                        px1 - rx1 * bw + ux1 * 0.04f, py1 - ry1 * bw + uy1 * 0.04f, pz1 - rz1 * bw + uz1 * 0.04f, bt[0], bt[3],
                        px1 + rx1 * bw + ux1 * 0.04f, py1 + ry1 * bw + uy1 * 0.04f, pz1 + rz1 * bw + uz1 * 0.04f, bt[2], bt[3],
                        px0 + rx0 * bw + ux0 * 0.04f, py0 + ry0 * bw + uy0 * 0.04f, pz0 + rz0 * bw + uz0 * 0.04f, bt[2], bt[1],
                        ux0, uy0, uz0, 0.1f, 0.95f, 1.0f, 1.85f
                    )
                }

                // 4b. Ramp Takeoff Lip Warning Bar & Landing Pad Alignment Guides
                if (segType == StuntSegmentType.RAMP && !geometry.hasDeck[sNext]) {
                    val lt = TILE_KERB
                    propMb.addQuad(
                        l0x + ux0 * 0.06f, l0y + uy0 * 0.06f, l0z + uz0 * 0.06f, lt[0], lt[1],
                        l1x + ux1 * 0.06f, l1y + uy1 * 0.06f, l1z + uz1 * 0.06f, lt[0], lt[3],
                        r1x + ux1 * 0.06f, r1y + uy1 * 0.06f, r1z + uz1 * 0.06f, lt[2], lt[3],
                        r0x + ux0 * 0.06f, r0y + uy0 * 0.06f, r0z + uz0 * 0.06f, lt[2], lt[1],
                        ux0, uy0, uz0, 1.0f, 0.80f, 0.12f, 1.85f
                    )
                } else if (segType == StuntSegmentType.LANDING_PAD && s % 2 == 0) {
                    val sw = (hw0 * 0.68f).coerceAtLeast(2.4f)
                    val stripHalf = 0.24f
                    for (sideSign in intArrayOf(-1, 1)) {
                        val off = sw * sideSign
                        propMb.addQuad(
                            px0 + rx0 * (off - stripHalf) + ux0 * 0.04f, py0 + ry0 * (off - stripHalf) + uy0 * 0.04f, pz0 + rz0 * (off - stripHalf) + uz0 * 0.04f, TILE_SOLID[0], TILE_SOLID[1],
                            px1 + rx1 * (off - stripHalf) + ux1 * 0.04f, py1 + ry1 * (off - stripHalf) + uy1 * 0.04f, pz1 + rz1 * (off - stripHalf) + uz1 * 0.04f, TILE_SOLID[0], TILE_SOLID[3],
                            px1 + rx1 * (off + stripHalf) + ux1 * 0.04f, py1 + ry1 * (off + stripHalf) + uy1 * 0.04f, pz1 + rz1 * (off + stripHalf) + uz1 * 0.04f, TILE_SOLID[2], TILE_SOLID[3],
                            px0 + rx0 * (off + stripHalf) + ux0 * 0.04f, py0 + ry0 * (off + stripHalf) + uy0 * 0.04f, pz0 + rz0 * (off + stripHalf) + uz0 * 0.04f, TILE_SOLID[2], TILE_SOLID[1],
                            ux0, uy0, uz0, accR, accG, accB, 1.55f
                        )
                    }
                }

                // 5. Start Gantry, Checkpoint & Finish Gate Arches
                val isStartGantry = s == 4 && segType == StuntSegmentType.START_PAD
                val isFinishStrip = segType == StuntSegmentType.FINISH_PLATFORM &&
                    geometry.sampleDist[s] >= geometry.finishLineDistanceMeters &&
                    geometry.sampleDist[s] <= geometry.finishLineDistanceMeters + 4.5f
                if (isStartGantry || (geometry.hasCheckpoint[s] && s % 3 == 0) || isFinishStrip) {
                    val span = hw0 + 0.6f
                    val archH = if (isFinishStrip) 7.6f else 6.8f
                    val colR = when {
                        isFinishStrip -> 1.0f
                        isStartGantry -> 0.15f
                        else -> accR
                    }
                    val colG = when {
                        isFinishStrip -> 0.85f
                        isStartGantry -> 0.90f
                        else -> accG
                    }
                    val colB = when {
                        isFinishStrip -> 0.15f
                        isStartGantry -> 0.50f
                        else -> accB
                    }
                    val uvArch = if (isFinishStrip) TILE_FINISH else TILE_SOLID
                    propMb.addOrientedBox(
                        px0 - rx0 * span + ux0 * (archH * 0.5f), py0 - ry0 * span + uy0 * (archH * 0.5f), pz0 - rz0 * span + uz0 * (archH * 0.5f),
                        rx0, ry0, rz0, ux0, uy0, uz0, geometry.tanX[s], geometry.tanY[s], geometry.tanZ[s],
                        0.45f, archH * 0.5f, 0.45f, colR, colG, colB, 1.75f,
                        TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
                    )
                    propMb.addOrientedBox(
                        px0 + rx0 * span + ux0 * (archH * 0.5f), py0 + ry0 * span + uy0 * (archH * 0.5f), pz0 + rz0 * span + uz0 * (archH * 0.5f),
                        rx0, ry0, rz0, ux0, uy0, uz0, geometry.tanX[s], geometry.tanY[s], geometry.tanZ[s],
                        0.45f, archH * 0.5f, 0.45f, colR, colG, colB, 1.75f,
                        TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3]
                    )
                    propMb.addOrientedBox(
                        px0 + ux0 * archH, py0 + uy0 * archH, pz0 + uz0 * archH,
                        rx0, ry0, rz0, ux0, uy0, uz0, geometry.tanX[s], geometry.tanY[s], geometry.tanZ[s],
                        span + 0.5f, 0.75f, 0.55f, colR, colG, colB, 1.55f,
                        uvArch[0], uvArch[1], uvArch[2], uvArch[3]
                    )
                }

                // 6. Checkered Finish Pad Strip
                if (isFinishStrip) {
                    val fu = TILE_FINISH
                    propMb.addQuad(
                        l0x + ux0 * 0.04f, l0y + uy0 * 0.04f, l0z + uz0 * 0.04f, fu[0], fu[1],
                        l1x + ux1 * 0.04f, l1y + uy1 * 0.04f, l1z + uz1 * 0.04f, fu[0], fu[3],
                        r1x + ux1 * 0.04f, r1y + uy1 * 0.04f, r1z + uz1 * 0.04f, fu[2], fu[3],
                        r0x + ux0 * 0.04f, r0y + uy0 * 0.04f, r0z + uz0 * 0.04f, fu[2], fu[1],
                        ux0, uy0, uz0, 1f, 1f, 1f, 0.4f
                    )
                }

                // 7. Twin Braced Support Piers & Crosshead Cap descending to Arena Floor (y = 0)
                if (s % 12 == 0 && segType != StuntSegmentType.VERTICAL_LOOP && py0 > 4f) {
                    val colH = (py0 - thickness).coerceAtLeast(2f)
                    if (segType == StuntSegmentType.NARROW_BEAM || hw0 < 4.5f) {
                        propMb.addBox(
                            px0, colH * 0.5f, pz0,
                            1.35f, colH * 0.5f, 1.35f,
                            0.32f, 0.36f, 0.44f, 0.25f,
                            uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
                        )
                    } else {
                        val pierOff = (hw0 * 0.58f).coerceAtLeast(2.8f)
                        val pLx = px0 - rx0 * pierOff
                        val pLz = pz0 - rz0 * pierOff
                        val pRx = px0 + rx0 * pierOff
                        val pRz = pz0 + rz0 * pierOff
                        propMb.addBox(
                            pLx, colH * 0.5f, pLz,
                            1.05f, colH * 0.5f, 1.05f,
                            0.30f, 0.34f, 0.42f, 0.25f,
                            uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
                        )
                        propMb.addBox(
                            pRx, colH * 0.5f, pRz,
                            1.05f, colH * 0.5f, 1.05f,
                            0.30f, 0.34f, 0.42f, 0.25f,
                            uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
                        )
                        propMb.addOrientedBox(
                            px0, colH - 0.65f, pz0,
                            rx0, 0f, rz0, 0f, 1f, 0f, -rz0, 0f, rx0,
                            pierOff + 1.25f, 0.65f, 1.2f,
                            0.38f, 0.42f, 0.50f, 0.30f,
                            uvSteel[0], uvSteel[1], uvSteel[2], uvSteel[3]
                        )
                    }
                }

                // 8. Scenery Towers / Spires flanking the stunt structure at Arena Floor level
                if (s % 14 == 0) {
                    val side = if ((s / 14) % 2 == 0) 1f else -1f
                    val distOut = 32f + ((s * 17) % 28)
                    val sx = px0 + rx0 * (side * distOut)
                    val sz = pz0 + rz0 * (side * distOut)
                    when (course.scenery) {
                        SceneryType.CITY_SKYSCRAPERS -> {
                            val h = 38f + ((s * 29) % 44)
                            propMb.addBox(sx, h * 0.5f, sz, 7.5f, h * 0.5f, 7.5f, 0.62f, 0.72f, 0.88f, 0.65f, TILE_BUILDING[0], TILE_BUILDING[1], TILE_BUILDING[2], TILE_BUILDING[3])
                            propMb.addBox(sx, h + 1f, sz, 0.7f, 1.0f, 0.7f, accR, accG, accB, 1.85f, TILE_SOLID[0], TILE_SOLID[1], TILE_SOLID[2], TILE_SOLID[3])
                        }
                        SceneryType.NEON_GRID -> {
                            val h = 24f + ((s * 23) % 28)
                            propMb.addBox(sx, h * 0.5f, sz, 1.6f, h * 0.5f, 1.6f, 0.22f, 0.16f, 0.36f, 0.55f, TILE_STEEL[0], TILE_STEEL[1], TILE_STEEL[2], TILE_STEEL[3])
                            propMb.addBox(sx, h + 1.2f, sz, 2.4f, 1.2f, 2.4f, accR, accG, accB, 1.85f, TILE_SYNTH[0], TILE_SYNTH[1], TILE_SYNTH[2], TILE_SYNTH[3])
                        }
                        else -> {
                            // Desert Canyon Mesas & Buttes
                            val h = 26f + ((s * 31) % 32)
                            propMb.addPyramid(sx, 0f, sz, 11f, h, 0.76f, 0.44f, 0.22f, 0.12f, TILE_ROCK[0], TILE_ROCK[1], TILE_ROCK[2], TILE_ROCK[3])
                        }
                    }
                    expand(sx, 0f, sz)
                    expand(sx, 60f, sz)
                }
            }

            // Emit subtle arena floor slab under chunk (y = 0) so chasms visibly drop down to an abyss floor!
            val padMargin = 95f
            val fMinX = minBx - padMargin
            val fMaxX = maxBx + padMargin
            val fMinZ = minBz - padMargin
            val fMaxZ = maxBz + padMargin
            val floorTile = if (course.scenery == SceneryType.NEON_GRID) TILE_SYNTH else TILE_TERRAIN
            val floorMat = if (course.scenery == SceneryType.NEON_GRID) 1.25f else 0.10f
            val floorR = if (course.scenery == SceneryType.GOLDEN_DUNES) 0.48f else 0.10f
            val floorG = if (course.scenery == SceneryType.GOLDEN_DUNES) 0.26f else 0.13f
            val floorB = if (course.scenery == SceneryType.GOLDEN_DUNES) 0.14f else 0.22f
            propMb.addQuad(
                fMinX, 0f, fMinZ, floorTile[0], floorTile[1],
                fMinX, 0f, fMaxZ, floorTile[0], floorTile[3],
                fMaxX, 0f, fMaxZ, floorTile[2], floorTile[3],
                fMaxX, 0f, fMinZ, floorTile[2], floorTile[1],
                0f, 1f, 0f, floorR, floorG, floorB, floorMat
            )
            expand(fMinX, 0f, fMinZ)
            expand(fMaxX, 0f, fMaxZ)

            val cx = (minBx + maxBx) * 0.5f
            val cy = (minBy + maxBy) * 0.5f
            val cz = (minBz + maxBz) * 0.5f
            val dx = maxBx - cx; val dy = maxBy - cy; val dz = maxBz - cz
            val radius = max(55f, sqrt(dx * dx + dy * dy + dz * dz))

            chunks.add(
                StuntChunkData(
                    chunkIndex = c,
                    deckMesh = deckMb.build(),
                    propsMesh = propMb.build(),
                    centerX = cx,
                    centerY = cy,
                    centerZ = cz,
                    boundingRadius = radius
                )
            )
        }

        return BuiltStuntGeometry(chunks)
    }
}
