package com.example.engine.gl.vehicle

import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.WheelMount
import com.example.engine.gl.gltf.GlbNodeBucket
import com.example.model.VehicleStyle
import com.example.model.VehicleType

enum class ModelSource {
    GLB_ASSET,
    TEMP_PROCEDURAL_FALLBACK
}

enum class VehicleLod {
    LOD0,
    LOD1
}

class VehicleRenderBatchCpu(
    val bucket: GlbNodeBucket,
    val cpuMesh: CpuMeshData,
    val textureBytes: ByteArray? = null,
    val textureCacheKey: String? = null,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f,
    val pivotZ: Float = 0f,
    val propIndex: Int = -1
) {
    val estimatedCpuBytes: Long
        get() = cpuMesh.vertices.size.toLong() * 4L +
            cpuMesh.indices.size.toLong() * 2L +
            (textureBytes?.size?.toLong() ?: 0L)
}

class VehicleCpuModel(
    val vehicleId: String,
    val style: VehicleStyle,
    val vehicleType: VehicleType,
    val lod: VehicleLod,
    val source: ModelSource,
    val resolvedAssetPath: String,
    val batches: List<VehicleRenderBatchCpu>,
    val wheelMounts: List<WheelMount>,
    val exhaustOffsets: List<Triple<Float, Float, Float>>,
    val shadowHalfWidth: Float,
    val shadowHalfLength: Float,
    val collisionBounds: VehicleCollisionBox = VehicleBounds.forVehicle(com.example.model.VehicleCatalog.getVehicleById(vehicleId) ?: com.example.model.VehicleCatalog.allVehicles.first()),
    val frontForkPivotY: Float,
    val frontForkPivotZ: Float,
    val riderPivotY: Float,
    val riderPivotZ: Float,
    val triangleCount: Int,
    val vertexCount: Int
) {
    val estimatedCpuBytes: Long
        get() = batches.sumOf { it.estimatedCpuBytes }
}

data class VehicleAssetStatus(
    val vehicleId: String,
    val source: ModelSource,
    val lod0Path: String,
    val lod1Path: String,
    val hasLod0File: Boolean,
    val hasLod1File: Boolean
)
