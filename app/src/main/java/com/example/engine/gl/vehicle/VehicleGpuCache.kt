package com.example.engine.gl.vehicle

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLUtils
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.WheelMount
import com.example.engine.gl.gltf.GlbNodeBucket
import com.example.engine.gl.gltf.GlbParser
import com.example.model.Vehicle
import com.example.model.VehicleType
import java.nio.ByteBuffer

class GpuVehicleBatch(
    val bucket: GlbNodeBucket,
    val vboId: Int,
    val iboId: Int,
    val indexCount: Int,
    val ownedBuffers: Boolean,
    val textureId: Int,
    val pivotX: Float,
    val pivotY: Float,
    val pivotZ: Float
)

class GpuVehicleModel(
    val vehicleId: String,
    val vehicleType: VehicleType,
    val lod: VehicleLod,
    val source: ModelSource,
    val bodyBatches: List<GpuVehicleBatch>,
    val brakeBatches: List<GpuVehicleBatch>,
    val frontForkBatches: List<GpuVehicleBatch>,
    val riderBatches: List<GpuVehicleBatch>,
    val wheelBatches: List<GpuVehicleBatch>,
    val wheelMounts: List<WheelMount>,
    val exhaustOffsets: List<Triple<Float, Float, Float>>,
    val shadowHalfWidth: Float,
    val shadowHalfLength: Float,
    val collisionBounds: VehicleCollisionBox,
    val frontForkPivotY: Float,
    val frontForkPivotZ: Float,
    val riderPivotY: Float,
    val riderPivotZ: Float,
    val estimatedGpuBytes: Long
) {
    fun releaseOwnedBuffers() {
        val all = bodyBatches + brakeBatches + frontForkBatches + riderBatches + wheelBatches
        val toDelete = ArrayList<Int>(all.size * 2)
        for (b in all) {
            if (b.ownedBuffers) {
                if (b.vboId != 0) toDelete.add(b.vboId)
                if (b.iboId != 0) toDelete.add(b.iboId)
            }
        }
        if (toDelete.isNotEmpty()) {
            val arr = toDelete.toIntArray()
            GLES20.glDeleteBuffers(arr.size, arr, 0)
        }
    }
}

/**
 * Session-scoped OpenGL ES 2.0 GPU cache for vehicle models & bounded textures.
 *
 * Memory protections:
 * - Never preloads unused catalog vehicles (only active Showroom selection or active race roster).
 * - Deduplicates repeated textures by cache key across vehicles.
 * - Clamps decoded texture bitmaps to 1024px (2048px selective LOD0) and recycles Bitmaps immediately.
 * - Showroom mode strictly keeps 1 vehicle in VRAM at a time.
 */
class VehicleGpuCache(
    private val context: Context?,
    private val maxTextureDimLod0: Int = 2048,
    private val maxTextureDimLod1: Int = 1024
) {
    private val cachedModels = HashMap<String, GpuVehicleModel>()
    private val cachedTextures = HashMap<String, Int>()
    private var defaultWhiteTexId: Int = 0
    private var totalGpuBytes: Long = 0L

    fun getDefaultWhiteTextureId(): Int {
        if (defaultWhiteTexId == 0) {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            defaultWhiteTexId = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, defaultWhiteTexId)
            val px = ByteBuffer.allocateDirect(4).apply {
                put(255.toByte()); put(255.toByte()); put(255.toByte()); put(255.toByte()); position(0)
            }
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
        return defaultWhiteTexId
    }

    /**
     * Showroom usage: guarantees strictly 1 vehicle resides in GPU memory by releasing any
     * previously displayed vehicle before uploading [vehicle].
     */
    fun getOrLoadExclusiveShowroom(vehicle: Vehicle): GpuVehicleModel {
        val key = cacheKey(vehicle.id, VehicleLod.LOD0)
        cachedModels[key]?.let { existing ->
            if (cachedModels.size == 1) return existing
        }
        releaseAllVehiclesOnly()
        return getOrLoad(vehicle, VehicleLod.LOD0)
    }

    /**
     * Gameplay usage: caches only the active race vehicles (player + visible/active rivals).
     * When a GLB exists without a separate LOD1 file, LOD1 safely aliases LOD0 GLB;
     * for procedural fallback models, LOD1 uses the lightweight procedural mesh.
     */
    fun getOrLoad(vehicle: Vehicle, lod: VehicleLod = VehicleLod.LOD0): GpuVehicleModel {
        val effectiveLod = if (lod == VehicleLod.LOD1) {
            val status = VehicleAssetLoader.inspectStatus(context, vehicle)
            if (status.hasLod0File && !status.hasLod1File) VehicleLod.LOD0 else VehicleLod.LOD1
        } else {
            VehicleLod.LOD0
        }

        val key = cacheKey(vehicle.id, effectiveLod)
        cachedModels[key]?.let { return it }

        val cpu = VehicleAssetLoader.loadVehicle(context, vehicle, effectiveLod)
        val uploaded = uploadCpuModel(cpu)
        cachedModels[key] = uploaded
        totalGpuBytes += uploaded.estimatedGpuBytes
        return uploaded
    }

    fun loadedVehicleCount(): Int = cachedModels.size
    fun estimatedVramBytes(): Long = totalGpuBytes

    private fun uploadCpuModel(cpu: VehicleCpuModel): GpuVehicleModel {
        val fallbackTex = getDefaultWhiteTextureId()
        val maxDim = if (cpu.lod == VehicleLod.LOD0) maxTextureDimLod0 else maxTextureDimLod1

        val bodyList = ArrayList<GpuVehicleBatch>()
        val brakeList = ArrayList<GpuVehicleBatch>()
        val forkList = ArrayList<GpuVehicleBatch>()
        val riderList = ArrayList<GpuVehicleBatch>()
        val wheelList = ArrayList<GpuVehicleBatch>()

        // Avoid re-uploading identical CpuMeshData (e.g. fallback wheel shared across 4 mounts)
        val meshBufferCache = IdentityMeshMap()
        var gpuByteSum = 0L

        for (b in cpu.batches) {
            val existingBuf = meshBufferCache.get(b.cpuMesh)
            val ownedBuffers = existingBuf == null
            val vboIbo = if (existingBuf != null) {
                existingBuf
            } else {
                val created = uploadCpuMesh(b.cpuMesh)
                meshBufferCache.put(b.cpuMesh, created)
                gpuByteSum += b.cpuMesh.vertices.size.toLong() * 4L + b.cpuMesh.indices.size.toLong() * 2L
                created
            }

            val texId = if (b.textureBytes != null && b.textureCacheKey != null) {
                getOrUploadTexture(b.textureCacheKey, b.textureBytes, maxDim) { bytesCount ->
                    gpuByteSum += bytesCount
                }
            } else {
                fallbackTex
            }

            val gpuBatch = GpuVehicleBatch(
                bucket = b.bucket,
                vboId = vboIbo.first,
                iboId = vboIbo.second,
                indexCount = b.cpuMesh.indexCount,
                ownedBuffers = ownedBuffers,
                textureId = texId,
                pivotX = b.pivotX,
                pivotY = b.pivotY,
                pivotZ = b.pivotZ
            )

            when (b.bucket) {
                GlbNodeBucket.BODY,
                GlbNodeBucket.PROPELLER,
                GlbNodeBucket.GEAR -> bodyList.add(gpuBatch)
                GlbNodeBucket.BRAKE_LIGHTS -> brakeList.add(gpuBatch)
                GlbNodeBucket.FRONT_FORK -> forkList.add(gpuBatch)
                GlbNodeBucket.RIDER -> riderList.add(gpuBatch)
                GlbNodeBucket.WHEEL_FL,
                GlbNodeBucket.WHEEL_FR,
                GlbNodeBucket.WHEEL_RL,
                GlbNodeBucket.WHEEL_RR,
                GlbNodeBucket.WHEEL_F,
                GlbNodeBucket.WHEEL_R -> wheelList.add(gpuBatch)
            }
        }

        return GpuVehicleModel(
            vehicleId = cpu.vehicleId,
            vehicleType = cpu.vehicleType,
            lod = cpu.lod,
            source = cpu.source,
            bodyBatches = bodyList,
            brakeBatches = brakeList,
            frontForkBatches = forkList,
            riderBatches = riderList,
            wheelBatches = wheelList,
            wheelMounts = cpu.wheelMounts,
            exhaustOffsets = cpu.exhaustOffsets,
            shadowHalfWidth = cpu.shadowHalfWidth,
            shadowHalfLength = cpu.shadowHalfLength,
            collisionBounds = cpu.collisionBounds,
            frontForkPivotY = cpu.frontForkPivotY,
            frontForkPivotZ = cpu.frontForkPivotZ,
            riderPivotY = cpu.riderPivotY,
            riderPivotZ = cpu.riderPivotZ,
            estimatedGpuBytes = gpuByteSum
        )
    }

    private fun getOrUploadTexture(
        cacheKey: String,
        imageBytes: ByteArray,
        maxDimensionPx: Int,
        onNewUploadBytes: (Long) -> Unit
    ): Int {
        cachedTextures[cacheKey]?.let { return it }
        val bmp = GlbParser.decodeBoundedBitmap(imageBytes, maxDimensionPx) ?: return getDefaultWhiteTextureId()
        val byteEst = bmp.byteCount.toLong()
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        bmp.recycle()

        cachedTextures[cacheKey] = texId
        onNewUploadBytes(byteEst)
        return texId
    }

    private fun uploadCpuMesh(cpu: CpuMeshData): Pair<Int, Int> {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cpu.vertices.size * 4, cpu.toVertexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cpu.indices.size * 2, cpu.toIndexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        return ids[0] to ids[1]
    }

    private fun releaseAllVehiclesOnly() {
        for (model in cachedModels.values) {
            model.releaseOwnedBuffers()
        }
        cachedModels.clear()
        totalGpuBytes = 0L
    }

    fun release() {
        releaseAllVehiclesOnly()
        if (cachedTextures.isNotEmpty()) {
            val arr = cachedTextures.values.filter { it != 0 }.toIntArray()
            if (arr.isNotEmpty()) {
                GLES20.glDeleteTextures(arr.size, arr, 0)
            }
            cachedTextures.clear()
        }
        if (defaultWhiteTexId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(defaultWhiteTexId), 0)
            defaultWhiteTexId = 0
        }
    }

    private class IdentityMeshMap {
        private val keys = ArrayList<CpuMeshData>()
        private val vals = ArrayList<Pair<Int, Int>>()

        fun get(key: CpuMeshData): Pair<Int, Int>? {
            for (i in keys.indices) {
                if (keys[i] === key) return vals[i]
            }
            return null
        }

        fun put(key: CpuMeshData, value: Pair<Int, Int>) {
            keys.add(key)
            vals.add(value)
        }
    }

    companion object {
        private fun cacheKey(vehicleId: String, lod: VehicleLod): String = "$vehicleId:${lod.name}"
    }
}
