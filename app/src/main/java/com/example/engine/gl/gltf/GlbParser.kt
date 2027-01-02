package com.example.engine.gl.gltf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.Matrix
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.WheelMount
import com.example.model.Vehicle
import com.example.model.VehicleType
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class GlbTintSlot {
    NONE,
    PRIMARY,
    SECONDARY,
    ACCENT,
    GLASS,
    HEADLIGHT,
    BRAKELIGHT
}

enum class GlbNodeBucket {
    BODY,
    BRAKE_LIGHTS,
    FRONT_FORK,
    RIDER,
    PROPELLER,
    GEAR,
    WHEEL_FL,
    WHEEL_FR,
    WHEEL_RL,
    WHEEL_RR,
    WHEEL_F,
    WHEEL_R
}

class GlbMeshBatch(
    val bucket: GlbNodeBucket,
    val cpuMesh: CpuMeshData,
    val textureBytes: ByteArray?,
    val textureMimeType: String?,
    val baseColorFactor: FloatArray,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f,
    val pivotZ: Float = 0f,
    val propIndex: Int = -1
)

class ParsedGlbVehicle(
    val batches: List<GlbMeshBatch>,
    val wheelMounts: List<WheelMount>,
    val exhaustOffsets: List<Triple<Float, Float, Float>>,
    val boundsMinX: Float,
    val boundsMaxX: Float,
    val boundsMinY: Float,
    val boundsMaxY: Float,
    val boundsMinZ: Float,
    val boundsMaxZ: Float,
    val frontForkPivotY: Float,
    val frontForkPivotZ: Float,
    val riderPivotY: Float,
    val riderPivotZ: Float,
    val totalTriangleCount: Int,
    val totalVertexCount: Int
)

/**
 * Pure-Kotlin binary glTF 2.0 (.glb) parser built for Android OpenGL ES 2.0.
 *
 * Supports:
 * - Strict GLB header + JSON + BIN chunk decoding
 * - Scene hierarchy traversal with matrix & TRS quaternion transforms
 * - Interleaved / strided BufferViews and SCALAR/VEC2/VEC3/VEC4 Accessors (BYTE/UBYTE/SHORT/USHORT/UINT/FLOAT)
 * - Automatic 65k-vertex submesh splitting for GL_UNSIGNED_SHORT index limits
 * - Automatic flat/smooth normal generation when NORMAL attribute is absent
 * - PBR Metallic-Roughness & Emissive parameter mapping to Apex Overdrive's matMode channel
 * - Catalog color tint slot resolution + wheel pivot / exhaust node extraction
 */
object GlbParser {

    private const val GLB_MAGIC = 0x46546C67 // "glTF"
    private const val GLB_VERSION = 2
    private const val CHUNK_JSON = 0x4E4F534A // "JSON"
    private const val CHUNK_BIN = 0x004E4942  // "BIN\0"

    private const val TYPE_BYTE = 5120
    private const val TYPE_UBYTE = 5121
    private const val TYPE_SHORT = 5122
    private const val TYPE_USHORT = 5123
    private const val TYPE_UINT = 5125
    private const val TYPE_FLOAT = 5126

    private const val MAX_SUBMESH_VERTS = 64000

    fun parse(
        glbBytes: ByteArray,
        vehicle: Vehicle,
        entry: VehicleManifestEntry
    ): ParsedGlbVehicle {
        require(glbBytes.size >= 12) { "GLB too short (${glbBytes.size} bytes)" }
        val buf = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)

        val magic = buf.int
        val version = buf.int
        val totalLength = buf.int
        require(magic == GLB_MAGIC) { "Invalid GLB magic: 0x${magic.toString(16)}" }
        require(version == GLB_VERSION) { "Unsupported glTF version: $version" }
        require(totalLength <= glbBytes.size) { "Truncated GLB buffer: header=$totalLength actual=${glbBytes.size}" }

        var jsonText: String? = null
        var binChunkOffset = 0
        var binChunkLength = 0

        while (buf.position() + 8 <= totalLength) {
            val chunkLen = buf.int
            val chunkType = buf.int
            val dataStart = buf.position()
            require(chunkLen >= 0 && dataStart + chunkLen <= totalLength) {
                "Corrupt GLB chunk (len=$chunkLen at $dataStart)"
            }
            when (chunkType) {
                CHUNK_JSON -> {
                    jsonText = String(glbBytes, dataStart, chunkLen, Charsets.UTF_8).trimEnd('\u0000', ' ')
                }
                CHUNK_BIN -> {
                    binChunkOffset = dataStart
                    binChunkLength = chunkLen
                }
            }
            buf.position(dataStart + chunkLen)
        }

        val root = JSONObject(requireNotNull(jsonText) { "GLB missing JSON chunk" })
        val ctx = GlbDocumentContext(root, glbBytes, binChunkOffset, binChunkLength)
        return assembleVehicle(ctx, vehicle, entry)
    }

    /**
     * Memory-safe Android Bitmap decoder enforcing max texture dimension (1024px default, 2048px hero).
     */
    fun decodeBoundedBitmap(imageBytes: ByteArray, maxDimensionPx: Int = 1024): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, boundsOpts)
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while ((rawW / sampleSize) > maxDimensionPx || (rawH / sampleSize) > maxDimensionPx) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, decodeOpts)
    }

    private fun assembleVehicle(
        doc: GlbDocumentContext,
        vehicle: Vehicle,
        entry: VehicleManifestEntry
    ): ParsedGlbVehicle {
        // Root correction matrix (+Y up, +Z forward, scale & height offset)
        val rootMatrix = FloatArray(16)
        Matrix.setIdentityM(rootMatrix, 0)
        if (abs(entry.transformCorrection.heightOffset) > 1e-5f) {
            Matrix.translateM(rootMatrix, 0, 0f, entry.transformCorrection.heightOffset, 0f)
        }
        if (abs(entry.transformCorrection.yawOffsetDeg) > 1e-4f) {
            Matrix.rotateM(rootMatrix, 0, entry.transformCorrection.yawOffsetDeg, 0f, 1f, 0f)
        }
        val corrScale = entry.transformCorrection.scale.coerceAtLeast(0.01f)
        if (abs(corrScale - 1f) > 1e-5f) {
            Matrix.scaleM(rootMatrix, 0, corrScale, corrScale, corrScale)
        }

        val rootIndices = doc.resolveRootNodeIndices()
        val exhausts = ArrayList<Triple<Float, Float, Float>>()
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        var minZ = Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE

        data class Key(val bucket: GlbNodeBucket, val imageIdx: Int, val propIndex: Int = -1)

        class PartAccumulator(val bucket: GlbNodeBucket, val imageIdx: Int, val propIndex: Int = -1) {
            var builder = MeshBuilder(initialVertices = 512, initialIndices = 1024)
            val completed = ArrayList<CpuMeshData>()
            var pivotX = 0f
            var pivotY = 0f
            var pivotZ = 0f
            var hasPivot = false
            var minLocalY = Float.MAX_VALUE
            var maxLocalY = -Float.MAX_VALUE

            fun ensureCapacity(addVerts: Int) {
                if (builder.vertexCount > 0 && builder.vertexCount + addVerts >= MAX_SUBMESH_VERTS) {
                    completed.add(builder.build())
                    builder = MeshBuilder(initialVertices = 512, initialIndices = 1024)
                }
            }

            fun flush() {
                if (builder.indexCount > 0) {
                    completed.add(builder.build())
                }
            }
        }

        val accumulators = LinkedHashMap<Key, PartAccumulator>()
        fun getAcc(bucket: GlbNodeBucket, imageIdx: Int, propIndex: Int = -1): PartAccumulator {
            return accumulators.getOrPut(Key(bucket, imageIdx, propIndex)) { PartAccumulator(bucket, imageIdx, propIndex) }
        }

        var frontForkPivotY = 0.68f
        var frontForkPivotZ = 0.72f
        var hasForkPivot = false
        var riderPivotY = 1.0f
        var riderPivotZ = -0.05f
        var hasRiderPivot = false

        val wheelCenters = HashMap<GlbNodeBucket, FloatArray>()
        val wheelRadii = HashMap<GlbNodeBucket, Float>()
        var currentPropIndex = -1

        fun visitNode(nodeIdx: Int, parentWorld: FloatArray, inheritedBucket: GlbNodeBucket?, inheritedTint: GlbTintSlot?) {
            val node = doc.nodes.optJSONObject(nodeIdx) ?: return
            val nodeName = node.optString("name", "")
            val localMat = computeNodeLocalMatrix(node)
            val worldMat = FloatArray(16)
            Matrix.multiplyMM(worldMat, 0, parentWorld, 0, localMat, 0)

            val matchedBucket = classifyBucket(nodeName, entry.nodeBindings) ?: inheritedBucket
            val bucket = matchedBucket ?: GlbNodeBucket.BODY
            val tintSlot = classifyTintSlot(nodeName, entry.nodeBindings) ?: inheritedTint ?: GlbTintSlot.NONE

            var nodePropIndex = -1
            if (bucket == GlbNodeBucket.PROPELLER) {
                if (matchesAny(nodeName, entry.nodeBindings.spinners)) {
                    currentPropIndex += 1
                }
                if (currentPropIndex < 0) currentPropIndex = 0
                nodePropIndex = currentPropIndex
            }

            // Record exhaust emitter tip positions
            if (matchesAny(nodeName, entry.nodeBindings.exhausts)) {
                exhausts.add(Triple(worldMat[12], worldMat[13], worldMat[14]))
            }
            if (bucket == GlbNodeBucket.FRONT_FORK && !hasForkPivot) {
                frontForkPivotY = worldMat[13]
                frontForkPivotZ = worldMat[14]
                hasForkPivot = true
            }
            if (bucket == GlbNodeBucket.RIDER && !hasRiderPivot) {
                riderPivotY = worldMat[13]
                riderPivotZ = worldMat[14]
                hasRiderPivot = true
            }

            val isWheel = bucket == GlbNodeBucket.WHEEL_FL || bucket == GlbNodeBucket.WHEEL_FR ||
                bucket == GlbNodeBucket.WHEEL_RL || bucket == GlbNodeBucket.WHEEL_RR ||
                bucket == GlbNodeBucket.WHEEL_F || bucket == GlbNodeBucket.WHEEL_R

            if (isWheel && !wheelCenters.containsKey(bucket)) {
                wheelCenters[bucket] = floatArrayOf(worldMat[12], worldMat[13], worldMat[14])
            }

            val meshIdx = node.optInt("mesh", -1)
            if (meshIdx >= 0) {
                val meshObj = doc.meshes.optJSONObject(meshIdx)
                val prims = meshObj?.optJSONArray("primitives")
                if (prims != null) {
                    for (pIdx in 0 until prims.length()) {
                        val prim = prims.optJSONObject(pIdx) ?: continue
                        val mode = prim.optInt("mode", 4)
                        if (mode != 4) continue // TRIANGLES only
                        val attrs = prim.optJSONObject("attributes") ?: continue
                        val posAccIdx = attrs.optInt("POSITION", -1)
                        if (posAccIdx < 0) continue

                        val positions = doc.readVec3FloatArray(posAccIdx)
                        val vCount = positions.size / 3
                        if (vCount <= 0) continue

                        val normAccIdx = attrs.optInt("NORMAL", -1)
                        val normals = if (normAccIdx >= 0) doc.readVec3FloatArray(normAccIdx) else null
                        val uvAccIdx = attrs.optInt("TEXCOORD_0", -1)
                        val uvs = if (uvAccIdx >= 0) doc.readVec2FloatArray(uvAccIdx) else null

                        val indicesAccIdx = prim.optInt("indices", -1)
                        val triIndices = if (indicesAccIdx >= 0) {
                            doc.readScalarIntArray(indicesAccIdx)
                        } else {
                            IntArray(vCount) { it }
                        }
                        if (triIndices.size < 3) continue

                        val matInfo = doc.resolveMaterial(prim.optInt("material", -1))
                        val acc = getAcc(bucket, matInfo.baseColorImageIndex, nodePropIndex)
                        if (!acc.hasPivot) {
                            acc.pivotX = worldMat[12]
                            acc.pivotY = worldMat[13]
                            acc.pivotZ = worldMat[14]
                            acc.hasPivot = true
                        }
                        acc.ensureCapacity(vCount)

                        val resolvedTint = resolveTintRgb(tintSlot, vehicle, matInfo, entry.useCatalogColors)
                        val finalR = resolvedTint[0]
                        val finalG = resolvedTint[1]
                        val finalB = resolvedTint[2]
                        val finalMatMode = resolvedTint[3]

                        // Transform vertices into vehicle space (or wheel-hub-centered local space for wheels!)
                        val transformedPos = FloatArray(vCount * 3)
                        val transformedNorm = FloatArray(vCount * 3)
                        val hubCenter = wheelCenters[bucket]
                        val subOriginX = when {
                            isWheel && hubCenter != null -> hubCenter[0]
                            bucket == GlbNodeBucket.FRONT_FORK -> 0f
                            else -> 0f
                        }
                        val subOriginY = when {
                            isWheel && hubCenter != null -> hubCenter[1]
                            bucket == GlbNodeBucket.FRONT_FORK -> frontForkPivotY
                            bucket == GlbNodeBucket.RIDER -> riderPivotY
                            else -> 0f
                        }
                        val subOriginZ = when {
                            isWheel && hubCenter != null -> hubCenter[2]
                            bucket == GlbNodeBucket.FRONT_FORK -> frontForkPivotZ
                            bucket == GlbNodeBucket.RIDER -> riderPivotZ
                            else -> 0f
                        }

                        var localWheelMaxRadius = 0f
                        for (vi in 0 until vCount) {
                            val lx = positions[vi * 3]
                            val ly = positions[vi * 3 + 1]
                            val lz = positions[vi * 3 + 2]

                            val wx = worldMat[0] * lx + worldMat[4] * ly + worldMat[8] * lz + worldMat[12]
                            val wy = worldMat[1] * lx + worldMat[5] * ly + worldMat[9] * lz + worldMat[13]
                            val wz = worldMat[2] * lx + worldMat[6] * ly + worldMat[10] * lz + worldMat[14]

                            minX = min(minX, wx); maxX = max(maxX, wx)
                            minY = min(minY, wy); maxY = max(maxY, wy)
                            minZ = min(minZ, wz); maxZ = max(maxZ, wz)

                            val pxOut = wx - subOriginX
                            val pyOut = wy - subOriginY
                            val pzOut = wz - subOriginZ
                            transformedPos[vi * 3] = pxOut
                            transformedPos[vi * 3 + 1] = pyOut
                            transformedPos[vi * 3 + 2] = pzOut

                            if (isWheel) {
                                localWheelMaxRadius = max(localWheelMaxRadius, sqrt(pyOut * pyOut + pzOut * pzOut))
                            }

                            if (normals != null && vi * 3 + 2 < normals.size) {
                                val nlx = normals[vi * 3]
                                val nly = normals[vi * 3 + 1]
                                val nlz = normals[vi * 3 + 2]
                                var nwx = worldMat[0] * nlx + worldMat[4] * nly + worldMat[8] * nlz
                                var nwy = worldMat[1] * nlx + worldMat[5] * nly + worldMat[9] * nlz
                                var nwz = worldMat[2] * nlx + worldMat[6] * nly + worldMat[10] * nlz
                                val nLen = sqrt(nwx * nwx + nwy * nwy + nwz * nwz).coerceAtLeast(1e-5f)
                                nwx /= nLen; nwy /= nLen; nwz /= nLen
                                transformedNorm[vi * 3] = nwx
                                transformedNorm[vi * 3 + 1] = nwy
                                transformedNorm[vi * 3 + 2] = nwz
                            }
                        }

                        if (isWheel && localWheelMaxRadius > 0.05f) {
                            wheelRadii[bucket] = max(wheelRadii[bucket] ?: 0f, localWheelMaxRadius)
                        }

                        if (normals == null) {
                            computeSmoothNormals(transformedPos, triIndices, transformedNorm)
                        }

                        val vertexBaseOffset = acc.builder.vertexCount
                        for (vi in 0 until vCount) {
                            val u = if (uvs != null && vi * 2 + 1 < uvs.size) uvs[vi * 2] else 0.5f
                            val v = if (uvs != null && vi * 2 + 1 < uvs.size) uvs[vi * 2 + 1] else 0.5f
                            acc.builder.addVertex(
                                transformedPos[vi * 3], transformedPos[vi * 3 + 1], transformedPos[vi * 3 + 2],
                                transformedNorm[vi * 3], transformedNorm[vi * 3 + 1], transformedNorm[vi * 3 + 2],
                                u, v,
                                finalR, finalG, finalB, finalMatMode
                            )
                        }

                        val triCount = triIndices.size / 3
                        for (ti in 0 until triCount) {
                            val i0 = vertexBaseOffset + triIndices[ti * 3]
                            val i1 = vertexBaseOffset + triIndices[ti * 3 + 1]
                            val i2 = vertexBaseOffset + triIndices[ti * 3 + 2]
                            acc.builder.addTriangle(i0, i1, i2)
                        }
                    }
                }
            }

            val children = node.optJSONArray("children")
            if (children != null) {
                for (c in 0 until children.length()) {
                    val childIdx = children.optInt(c, -1)
                    if (childIdx >= 0) {
                        visitNode(childIdx, worldMat, matchedBucket, tintSlot)
                    }
                }
            }
        }

        for (r in rootIndices) {
            visitNode(r, rootMatrix, inheritedBucket = null, inheritedTint = null)
        }

        if (minX == Float.MAX_VALUE) {
            minX = -0.9f; maxX = 0.9f; minY = 0f; maxY = 1.2f; minZ = -2.1f; maxZ = 2.1f
        }

        // Flush accumulated submeshes
        val outBatches = ArrayList<GlbMeshBatch>(accumulators.size)
        var totalTris = 0
        var totalVerts = 0
        for (acc in accumulators.values) {
            acc.flush()
            val imgPayload = if (acc.imageIdx >= 0) doc.extractImagePayload(acc.imageIdx) else null
            for (cpu in acc.completed) {
                totalTris += cpu.indexCount / 3
                totalVerts += cpu.vertexCount
                val px = when {
                    acc.bucket == GlbNodeBucket.FRONT_FORK -> 0f
                    acc.bucket == GlbNodeBucket.RIDER -> 0f
                    else -> wheelCenters[acc.bucket]?.get(0) ?: acc.pivotX
                }
                val py = when {
                    acc.bucket == GlbNodeBucket.FRONT_FORK -> frontForkPivotY
                    acc.bucket == GlbNodeBucket.RIDER -> riderPivotY
                    else -> wheelCenters[acc.bucket]?.get(1) ?: acc.pivotY
                }
                val pz = when {
                    acc.bucket == GlbNodeBucket.FRONT_FORK -> frontForkPivotZ
                    acc.bucket == GlbNodeBucket.RIDER -> riderPivotZ
                    else -> wheelCenters[acc.bucket]?.get(2) ?: acc.pivotZ
                }
                outBatches.add(
                    GlbMeshBatch(
                        bucket = acc.bucket,
                        cpuMesh = cpu,
                        textureBytes = imgPayload?.bytes,
                        textureMimeType = imgPayload?.mimeType,
                        baseColorFactor = floatArrayOf(1f, 1f, 1f, 1f),
                        pivotX = px,
                        pivotY = py,
                        pivotZ = pz,
                        propIndex = acc.propIndex
                    )
                )
            }
        }

        // Construct WheelMounts aligned with detected wheel hub centers
        val mounts = ArrayList<WheelMount>()
        fun maybeAddMount(b: GlbNodeBucket, isFront: Boolean) {
            val c = wheelCenters[b] ?: return
            mounts.add(WheelMount(c[0], c[1], c[2], isFront = isFront))
        }
        if (vehicle.type == VehicleType.CAR) {
            maybeAddMount(GlbNodeBucket.WHEEL_FL, true)
            maybeAddMount(GlbNodeBucket.WHEEL_FR, true)
            maybeAddMount(GlbNodeBucket.WHEEL_RL, false)
            maybeAddMount(GlbNodeBucket.WHEEL_RR, false)
        } else {
            maybeAddMount(GlbNodeBucket.WHEEL_F, true)
            maybeAddMount(GlbNodeBucket.WHEEL_R, false)
        }

        if (exhausts.isEmpty()) {
            exhausts.add(
                if (vehicle.type == VehicleType.CAR) {
                    Triple(0f, 0.34f, minZ - 0.08f)
                } else {
                    Triple(0.16f, 0.44f, minZ - 0.08f)
                }
            )
        }

        return ParsedGlbVehicle(
            batches = outBatches,
            wheelMounts = mounts,
            exhaustOffsets = exhausts,
            boundsMinX = minX,
            boundsMaxX = maxX,
            boundsMinY = minY,
            boundsMaxY = maxY,
            boundsMinZ = minZ,
            boundsMaxZ = maxZ,
            frontForkPivotY = frontForkPivotY,
            frontForkPivotZ = frontForkPivotZ,
            riderPivotY = riderPivotY,
            riderPivotZ = riderPivotZ,
            totalTriangleCount = totalTris,
            totalVertexCount = totalVerts
        )
    }

    private fun resolveTintRgb(
        slot: GlbTintSlot,
        vehicle: Vehicle,
        mat: GlbMaterialInfo,
        useCatalogColors: Boolean
    ): FloatArray {
        val emissiveLum = 0.299f * mat.emissiveFactor[0] + 0.587f * mat.emissiveFactor[1] + 0.114f * mat.emissiveFactor[2]
        if (slot == GlbTintSlot.BRAKELIGHT) {
            return floatArrayOf(1.0f, 0.08f, 0.12f, 1.85f)
        }
        if (slot == GlbTintSlot.HEADLIGHT || emissiveLum > 0.25f) {
            val er = max(mat.emissiveFactor[0], mat.baseColorFactor[0]).coerceIn(0.4f, 1f)
            val eg = max(mat.emissiveFactor[1], mat.baseColorFactor[1]).coerceIn(0.4f, 1f)
            val eb = max(mat.emissiveFactor[2], mat.baseColorFactor[2]).coerceIn(0.4f, 1f)
            return floatArrayOf(er, eg, eb, 1.75f)
        }
        if (slot == GlbTintSlot.GLASS) {
            return floatArrayOf(0.08f, 0.12f, 0.18f, 0.96f)
        }
        val glossMode = (0.3f + mat.metallicFactor * 0.45f + (1f - mat.roughnessFactor) * 0.25f).coerceIn(0.15f, 0.96f)
        if (slot == GlbTintSlot.NONE && mat.name == "Accent") {
            val c = vehicle.accentColor
            return floatArrayOf(c.red, c.green, c.blue, maxOf(glossMode, 0.62f))
        }
        if (!useCatalogColors || slot == GlbTintSlot.NONE) {
            return floatArrayOf(
                mat.baseColorFactor[0].coerceIn(0f, 1f),
                mat.baseColorFactor[1].coerceIn(0f, 1f),
                mat.baseColorFactor[2].coerceIn(0f, 1f),
                glossMode
            )
        }
        val c = when (slot) {
            GlbTintSlot.PRIMARY -> vehicle.primaryColor
            GlbTintSlot.SECONDARY -> vehicle.secondaryColor
            GlbTintSlot.ACCENT -> vehicle.accentColor
            else -> return floatArrayOf(mat.baseColorFactor[0], mat.baseColorFactor[1], mat.baseColorFactor[2], glossMode)
        }
        return floatArrayOf(c.red, c.green, c.blue, if (slot == GlbTintSlot.PRIMARY) 0.90f else glossMode)
    }

    private fun classifyBucket(nodeName: String, bindings: VehicleNodeBindings): GlbNodeBucket? {
        if (nodeName.isBlank()) return null
        return when {
            matchesAny(nodeName, bindings.brakeLights) -> GlbNodeBucket.BRAKE_LIGHTS
            matchesAny(nodeName, bindings.frontFork) -> GlbNodeBucket.FRONT_FORK
            matchesAny(nodeName, bindings.rider) -> GlbNodeBucket.RIDER
            matchesAny(nodeName, bindings.wheelFL) -> GlbNodeBucket.WHEEL_FL
            matchesAny(nodeName, bindings.wheelFR) -> GlbNodeBucket.WHEEL_FR
            matchesAny(nodeName, bindings.wheelRL) -> GlbNodeBucket.WHEEL_RL
            matchesAny(nodeName, bindings.wheelRR) -> GlbNodeBucket.WHEEL_RR
            matchesAny(nodeName, bindings.wheelF) -> GlbNodeBucket.WHEEL_F
            matchesAny(nodeName, bindings.wheelR) -> GlbNodeBucket.WHEEL_R
            matchesAny(nodeName, bindings.propellers) || matchesAny(nodeName, bindings.spinners) -> GlbNodeBucket.PROPELLER
            matchesAny(nodeName, bindings.gearL) || matchesAny(nodeName, bindings.gearR) || matchesAny(nodeName, bindings.gearNose) -> GlbNodeBucket.GEAR
            matchesAny(nodeName, bindings.chassis) ||
                matchesAny(nodeName, bindings.bodyPaint) ||
                matchesAny(nodeName, bindings.secondaryTrim) ||
                matchesAny(nodeName, bindings.accentTrim) ||
                matchesAny(nodeName, bindings.glass) ||
                matchesAny(nodeName, bindings.headlights) -> GlbNodeBucket.BODY
            else -> null
        }
    }

    private fun classifyTintSlot(nodeName: String, bindings: VehicleNodeBindings): GlbTintSlot? {
        if (nodeName.isBlank()) return null
        return when {
            matchesAny(nodeName, bindings.brakeLights) -> GlbTintSlot.BRAKELIGHT
            matchesAny(nodeName, bindings.headlights) -> GlbTintSlot.HEADLIGHT
            matchesAny(nodeName, bindings.glass) -> GlbTintSlot.GLASS
            matchesAny(nodeName, bindings.bodyPaint) -> GlbTintSlot.PRIMARY
            matchesAny(nodeName, bindings.secondaryTrim) -> GlbTintSlot.SECONDARY
            matchesAny(nodeName, bindings.accentTrim) -> GlbTintSlot.ACCENT
            else -> null
        }
    }

    private fun matchesAny(nodeName: String, targets: Set<String>): Boolean {
        if (targets.contains(nodeName)) return true
        val lower = nodeName.lowercase()
        for (t in targets) {
            if (lower == t.lowercase() || lower.startsWith("${t.lowercase()}_") || lower.startsWith("${t.lowercase()}.")) {
                return true
            }
        }
        return false
    }

    private fun computeNodeLocalMatrix(node: JSONObject): FloatArray {
        val mArr = node.optJSONArray("matrix")
        if (mArr != null && mArr.length() == 16) {
            return FloatArray(16) { idx -> mArr.optDouble(idx, if (idx % 5 == 0) 1.0 else 0.0).toFloat() }
        }
        val tArr = node.optJSONArray("translation")
        val rArr = node.optJSONArray("rotation")
        val sArr = node.optJSONArray("scale")

        val tx = tArr?.optDouble(0, 0.0)?.toFloat() ?: 0f
        val ty = tArr?.optDouble(1, 0.0)?.toFloat() ?: 0f
        val tz = tArr?.optDouble(2, 0.0)?.toFloat() ?: 0f

        val qx = rArr?.optDouble(0, 0.0)?.toFloat() ?: 0f
        val qy = rArr?.optDouble(1, 0.0)?.toFloat() ?: 0f
        val qz = rArr?.optDouble(2, 0.0)?.toFloat() ?: 0f
        val qw = rArr?.optDouble(3, 1.0)?.toFloat() ?: 1f

        val sx = sArr?.optDouble(0, 1.0)?.toFloat() ?: 1f
        val sy = sArr?.optDouble(1, 1.0)?.toFloat() ?: 1f
        val sz = sArr?.optDouble(2, 1.0)?.toFloat() ?: 1f

        val x2 = qx + qx; val y2 = qy + qy; val z2 = qz + qz
        val xx = qx * x2; val xy = qx * y2; val xz = qx * z2
        val yy = qy * y2; val yz = qy * z2; val zz = qz * z2
        val wx = qw * x2; val wy = qw * y2; val wz = qw * z2

        return floatArrayOf(
            (1f - (yy + zz)) * sx, (xy + wz) * sx, (xz - wy) * sx, 0f,
            (xy - wz) * sy, (1f - (xx + zz)) * sy, (yz + wx) * sy, 0f,
            (xz + wy) * sz, (yz - wx) * sz, (1f - (xx + yy)) * sz, 0f,
            tx, ty, tz, 1f
        )
    }

    private fun computeSmoothNormals(pos: FloatArray, indices: IntArray, outNorm: FloatArray) {
        val triCount = indices.size / 3
        for (ti in 0 until triCount) {
            val i0 = indices[ti * 3]
            val i1 = indices[ti * 3 + 1]
            val i2 = indices[ti * 3 + 2]
            if (i0 * 3 + 2 >= pos.size || i1 * 3 + 2 >= pos.size || i2 * 3 + 2 >= pos.size) continue

            val ax = pos[i1 * 3] - pos[i0 * 3]
            val ay = pos[i1 * 3 + 1] - pos[i0 * 3 + 1]
            val az = pos[i1 * 3 + 2] - pos[i0 * 3 + 2]

            val bx = pos[i2 * 3] - pos[i0 * 3]
            val by = pos[i2 * 3 + 1] - pos[i0 * 3 + 1]
            val bz = pos[i2 * 3 + 2] - pos[i0 * 3 + 2]

            val nx = ay * bz - az * by
            val ny = az * bx - ax * bz
            val nz = ax * by - ay * bx

            outNorm[i0 * 3] += nx; outNorm[i0 * 3 + 1] += ny; outNorm[i0 * 3 + 2] += nz
            outNorm[i1 * 3] += nx; outNorm[i1 * 3 + 1] += ny; outNorm[i1 * 3 + 2] += nz
            outNorm[i2 * 3] += nx; outNorm[i2 * 3 + 1] += ny; outNorm[i2 * 3 + 2] += nz
        }
        val vCount = outNorm.size / 3
        for (vi in 0 until vCount) {
            val nx = outNorm[vi * 3]
            val ny = outNorm[vi * 3 + 1]
            val nz = outNorm[vi * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-5f) {
                outNorm[vi * 3] = nx / len
                outNorm[vi * 3 + 1] = ny / len
                outNorm[vi * 3 + 2] = nz / len
            } else {
                outNorm[vi * 3 + 1] = 1f
            }
        }
    }

    private class GlbMaterialInfo(
        val baseColorFactor: FloatArray,
        val metallicFactor: Float,
        val roughnessFactor: Float,
        val emissiveFactor: FloatArray,
        val baseColorImageIndex: Int,
        val name: String
    )

    private class ImagePayload(val bytes: ByteArray, val mimeType: String?)

    private class GlbDocumentContext(
        private val root: JSONObject,
        private val glbBytes: ByteArray,
        private val binChunkOffset: Int,
        private val binChunkLength: Int
    ) {
        val nodes: JSONArray = root.optJSONArray("nodes") ?: JSONArray()
        val meshes: JSONArray = root.optJSONArray("meshes") ?: JSONArray()
        private val scenes: JSONArray = root.optJSONArray("scenes") ?: JSONArray()
        private val accessors: JSONArray = root.optJSONArray("accessors") ?: JSONArray()
        private val bufferViews: JSONArray = root.optJSONArray("bufferViews") ?: JSONArray()
        private val materials: JSONArray = root.optJSONArray("materials") ?: JSONArray()
        private val textures: JSONArray = root.optJSONArray("textures") ?: JSONArray()
        private val images: JSONArray = root.optJSONArray("images") ?: JSONArray()

        fun resolveRootNodeIndices(): List<Int> {
            val defaultScene = root.optInt("scene", 0)
            val sceneObj = scenes.optJSONObject(defaultScene)
            val roots = sceneObj?.optJSONArray("nodes")
            if (roots != null && roots.length() > 0) {
                return List(roots.length()) { roots.optInt(it) }
            }
            return if (nodes.length() > 0) listOf(0) else emptyList()
        }

        fun resolveMaterial(matIndex: Int): GlbMaterialInfo {
            val mObj = if (matIndex >= 0) materials.optJSONObject(matIndex) else null
            if (mObj == null) {
                return GlbMaterialInfo(floatArrayOf(0.85f, 0.85f, 0.88f, 1f), 0.4f, 0.35f, floatArrayOf(0f, 0f, 0f), -1, "Default")
            }
            val pbr = mObj.optJSONObject("pbrMetallicRoughness")
            val bcf = pbr?.optJSONArray("baseColorFactor")
            val baseColor = FloatArray(4) { i -> bcf?.optDouble(i, 1.0)?.toFloat() ?: 1f }
            val metallic = pbr?.optDouble("metallicFactor", 0.35)?.toFloat() ?: 0.35f
            val roughness = pbr?.optDouble("roughnessFactor", 0.35)?.toFloat() ?: 0.35f
            val ef = mObj.optJSONArray("emissiveFactor")
            val emissive = FloatArray(3) { i -> ef?.optDouble(i, 0.0)?.toFloat() ?: 0f }

            val texIdx = pbr?.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: -1
            val imgIdx = if (texIdx >= 0) textures.optJSONObject(texIdx)?.optInt("source", -1) ?: -1 else -1

            return GlbMaterialInfo(baseColor, metallic, roughness, emissive, imgIdx, mObj.optString("name", ""))
        }

        fun extractImagePayload(imageIndex: Int): ImagePayload? {
            val img = images.optJSONObject(imageIndex) ?: return null
            val bvIdx = img.optInt("bufferView", -1)
            if (bvIdx < 0) return null
            val bv = bufferViews.optJSONObject(bvIdx) ?: return null
            val off = binChunkOffset + bv.optInt("byteOffset", 0)
            val len = bv.optInt("byteLength", 0)
            if (off < binChunkOffset || off + len > glbBytes.size || len <= 0) return null
            val mime = img.optString("mimeType").takeIf { it.isNotBlank() }
            return ImagePayload(glbBytes.copyOfRange(off, off + len), mime)
        }

        fun readVec2FloatArray(accessorIndex: Int): FloatArray {
            val acc = accessors.optJSONObject(accessorIndex) ?: return FloatArray(0)
            val count = acc.optInt("count", 0)
            val bvIdx = acc.optInt("bufferView", -1)
            if (count <= 0 || bvIdx < 0) return FloatArray(0)
            val bv = bufferViews.optJSONObject(bvIdx) ?: return FloatArray(0)
            val compType = acc.optInt("componentType", TYPE_FLOAT)
            val normalized = acc.optBoolean("normalized", false)
            val elemSize = componentByteSize(compType)
            val stride = bv.optInt("byteStride", 0).let { if (it > 0) it else elemSize * 2 }
            val start = binChunkOffset + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val bb = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(count * 2)
            if (start >= 0 && (count - 1) * stride + elemSize * 2 <= glbBytes.size - start) {
                when (compType) {
                    TYPE_FLOAT -> for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = bb.getFloat(base)
                        out[i * 2 + 1] = bb.getFloat(base + 4)
                    }
                    TYPE_SHORT -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = (bb.getShort(base) / 32767f).coerceAtLeast(-1f)
                        out[i * 2 + 1] = (bb.getShort(base + 2) / 32767f).coerceAtLeast(-1f)
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = bb.getShort(base).toFloat()
                        out[i * 2 + 1] = bb.getShort(base + 2).toFloat()
                    }
                    TYPE_USHORT -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = (bb.getShort(base).toInt() and 0xFFFF) / 65535f
                        out[i * 2 + 1] = (bb.getShort(base + 2).toInt() and 0xFFFF) / 65535f
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = (bb.getShort(base).toInt() and 0xFFFF).toFloat()
                        out[i * 2 + 1] = (bb.getShort(base + 2).toInt() and 0xFFFF).toFloat()
                    }
                    TYPE_BYTE -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = glbBytes[base] / 127f
                        out[i * 2 + 1] = glbBytes[base + 1] / 127f
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = glbBytes[base].toFloat()
                        out[i * 2 + 1] = glbBytes[base + 1].toFloat()
                    }
                    TYPE_UBYTE -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = (glbBytes[base].toInt() and 0xFF) / 255f
                        out[i * 2 + 1] = (glbBytes[base + 1].toInt() and 0xFF) / 255f
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 2] = (glbBytes[base].toInt() and 0xFF).toFloat()
                        out[i * 2 + 1] = (glbBytes[base + 1].toInt() and 0xFF).toFloat()
                    }
                    else -> readVec2Fallback(bb, start, stride, elemSize, compType, normalized, count, out)
                }
            } else {
                readVec2Fallback(bb, start, stride, elemSize, compType, normalized, count, out)
            }
            return out
        }

        private fun readVec2Fallback(
            bb: ByteBuffer, start: Int, stride: Int, elemSize: Int,
            compType: Int, normalized: Boolean, count: Int, out: FloatArray
        ) {
            for (i in 0 until count) {
                val base = start + i * stride
                out[i * 2] = readAsFloat(bb, base, compType, normalized)
                out[i * 2 + 1] = readAsFloat(bb, base + elemSize, compType, normalized)
            }
        }

        fun readVec3FloatArray(accessorIndex: Int): FloatArray {
            val acc = accessors.optJSONObject(accessorIndex) ?: return FloatArray(0)
            val count = acc.optInt("count", 0)
            val bvIdx = acc.optInt("bufferView", -1)
            if (count <= 0 || bvIdx < 0) return FloatArray(0)
            val bv = bufferViews.optJSONObject(bvIdx) ?: return FloatArray(0)
            val compType = acc.optInt("componentType", TYPE_FLOAT)
            val normalized = acc.optBoolean("normalized", false)
            val elemSize = componentByteSize(compType)
            val stride = bv.optInt("byteStride", 0).let { if (it > 0) it else elemSize * 3 }
            val start = binChunkOffset + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val bb = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = FloatArray(count * 3)
            if (start >= 0 && (count - 1) * stride + elemSize * 3 <= glbBytes.size - start) {
                when (compType) {
                    TYPE_FLOAT -> for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = bb.getFloat(base)
                        out[i * 3 + 1] = bb.getFloat(base + 4)
                        out[i * 3 + 2] = bb.getFloat(base + 8)
                    }
                    TYPE_SHORT -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = (bb.getShort(base) / 32767f).coerceAtLeast(-1f)
                        out[i * 3 + 1] = (bb.getShort(base + 2) / 32767f).coerceAtLeast(-1f)
                        out[i * 3 + 2] = (bb.getShort(base + 4) / 32767f).coerceAtLeast(-1f)
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = bb.getShort(base).toFloat()
                        out[i * 3 + 1] = bb.getShort(base + 2).toFloat()
                        out[i * 3 + 2] = bb.getShort(base + 4).toFloat()
                    }
                    TYPE_USHORT -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = (bb.getShort(base).toInt() and 0xFFFF) / 65535f
                        out[i * 3 + 1] = (bb.getShort(base + 2).toInt() and 0xFFFF) / 65535f
                        out[i * 3 + 2] = (bb.getShort(base + 4).toInt() and 0xFFFF) / 65535f
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = (bb.getShort(base).toInt() and 0xFFFF).toFloat()
                        out[i * 3 + 1] = (bb.getShort(base + 2).toInt() and 0xFFFF).toFloat()
                        out[i * 3 + 2] = (bb.getShort(base + 4).toInt() and 0xFFFF).toFloat()
                    }
                    TYPE_BYTE -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = glbBytes[base] / 127f
                        out[i * 3 + 1] = glbBytes[base + 1] / 127f
                        out[i * 3 + 2] = glbBytes[base + 2] / 127f
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = glbBytes[base].toFloat()
                        out[i * 3 + 1] = glbBytes[base + 1].toFloat()
                        out[i * 3 + 2] = glbBytes[base + 2].toFloat()
                    }
                    TYPE_UBYTE -> if (normalized) for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = (glbBytes[base].toInt() and 0xFF) / 255f
                        out[i * 3 + 1] = (glbBytes[base + 1].toInt() and 0xFF) / 255f
                        out[i * 3 + 2] = (glbBytes[base + 2].toInt() and 0xFF) / 255f
                    } else for (i in 0 until count) {
                        val base = start + i * stride
                        out[i * 3] = (glbBytes[base].toInt() and 0xFF).toFloat()
                        out[i * 3 + 1] = (glbBytes[base + 1].toInt() and 0xFF).toFloat()
                        out[i * 3 + 2] = (glbBytes[base + 2].toInt() and 0xFF).toFloat()
                    }
                    else -> readVec3Fallback(bb, start, stride, elemSize, compType, normalized, count, out)
                }
            } else {
                readVec3Fallback(bb, start, stride, elemSize, compType, normalized, count, out)
            }
            return out
        }

        private fun readVec3Fallback(
            bb: ByteBuffer, start: Int, stride: Int, elemSize: Int,
            compType: Int, normalized: Boolean, count: Int, out: FloatArray
        ) {
            for (i in 0 until count) {
                val base = start + i * stride
                out[i * 3] = readAsFloat(bb, base, compType, normalized)
                out[i * 3 + 1] = readAsFloat(bb, base + elemSize, compType, normalized)
                out[i * 3 + 2] = readAsFloat(bb, base + elemSize * 2, compType, normalized)
            }
        }

        fun readScalarIntArray(accessorIndex: Int): IntArray {
            val acc = accessors.optJSONObject(accessorIndex) ?: return IntArray(0)
            val count = acc.optInt("count", 0)
            val bvIdx = acc.optInt("bufferView", -1)
            if (count <= 0 || bvIdx < 0) return IntArray(0)
            val bv = bufferViews.optJSONObject(bvIdx) ?: return IntArray(0)
            val compType = acc.optInt("componentType", TYPE_USHORT)
            val elemSize = componentByteSize(compType)
            val stride = bv.optInt("byteStride", 0).let { if (it > 0) it else elemSize }
            val start = binChunkOffset + bv.optInt("byteOffset", 0) + acc.optInt("byteOffset", 0)
            val bb = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)
            val out = IntArray(count)
            if (start >= 0 && (count - 1) * stride + elemSize <= glbBytes.size - start) {
                when (compType) {
                    TYPE_USHORT -> for (i in 0 until count) {
                        out[i] = bb.getShort(start + i * stride).toInt() and 0xFFFF
                    }
                    TYPE_UINT -> for (i in 0 until count) {
                        out[i] = bb.getInt(start + i * stride)
                    }
                    TYPE_UBYTE -> for (i in 0 until count) {
                        out[i] = glbBytes[start + i * stride].toInt() and 0xFF
                    }
                    TYPE_BYTE -> for (i in 0 until count) {
                        out[i] = glbBytes[start + i * stride].toInt()
                    }
                    TYPE_SHORT -> for (i in 0 until count) {
                        out[i] = bb.getShort(start + i * stride).toInt()
                    }
                    else -> for (i in 0 until count) {
                        out[i] = bb.getShort(start + i * stride).toInt() and 0xFFFF
                    }
                }
            } else {
                for (i in 0 until count) {
                    val pos = start + i * stride
                    out[i] = when (compType) {
                        TYPE_UBYTE -> glbBytes[pos].toInt() and 0xFF
                        TYPE_BYTE -> glbBytes[pos].toInt()
                        TYPE_USHORT -> bb.getShort(pos).toInt() and 0xFFFF
                        TYPE_SHORT -> bb.getShort(pos).toInt()
                        TYPE_UINT -> bb.getInt(pos)
                        else -> bb.getShort(pos).toInt() and 0xFFFF
                    }
                }
            }
            return out
        }

        private fun componentByteSize(type: Int): Int = when (type) {
            TYPE_BYTE, TYPE_UBYTE -> 1
            TYPE_SHORT, TYPE_USHORT -> 2
            TYPE_UINT, TYPE_FLOAT -> 4
            else -> 4
        }

        private fun readAsFloat(bb: ByteBuffer, pos: Int, compType: Int, normalized: Boolean): Float {
            if (pos < 0 || pos + componentByteSize(compType) > glbBytes.size) return 0f
            return when (compType) {
                TYPE_FLOAT -> bb.getFloat(pos)
                TYPE_UBYTE -> {
                    val v = (glbBytes[pos].toInt() and 0xFF).toFloat()
                    if (normalized) v / 255f else v
                }
                TYPE_BYTE -> {
                    val v = glbBytes[pos].toFloat()
                    if (normalized) (v / 127f).coerceAtLeast(-1f) else v
                }
                TYPE_USHORT -> {
                    val v = (bb.getShort(pos).toInt() and 0xFFFF).toFloat()
                    if (normalized) v / 65535f else v
                }
                TYPE_SHORT -> {
                    val v = bb.getShort(pos).toFloat()
                    if (normalized) (v / 32767f).coerceAtLeast(-1f) else v
                }
                TYPE_UINT -> bb.getInt(pos).toFloat()
                else -> bb.getFloat(pos)
            }
        }
    }
}
