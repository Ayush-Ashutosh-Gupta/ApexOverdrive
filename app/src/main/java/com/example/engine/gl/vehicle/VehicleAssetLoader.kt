package com.example.engine.gl.vehicle

import android.content.Context
import android.util.Log
import com.example.engine.gl.VehicleMeshBuilder
import com.example.engine.gl.WheelMount
import com.example.engine.gl.gltf.GlbNodeBucket
import com.example.engine.gl.gltf.GlbParser
import com.example.engine.gl.gltf.MissingVehicleAsset
import com.example.engine.gl.gltf.VehicleManifest
import com.example.engine.gl.gltf.VehicleManifestEntry
import com.example.model.Vehicle
import com.example.model.VehicleType
import java.util.Collections

fun interface AssetByteReader {
    fun readBytes(assetPath: String): ByteArray?
}

/**
 * Unified loader bridging `vehicle_manifest.json` + binary `.glb` assets with a clearly
 * labeled temporary procedural fallback when GLB files are not yet present in APK assets.
 * Shared identically by both Showroom and Gameplay renderers.
 */
object VehicleAssetLoader {

    private const val TAG = "ApexVehicleAssets"
    private val loggedMissingPaths: MutableSet<String> =
        Collections.synchronizedSet(HashSet())

    fun defaultReader(context: Context?): AssetByteReader {
        if (context == null) return AssetByteReader { null }
        val assets = context.assets
        return AssetByteReader { path ->
            if (path.isBlank()) null
            else try {
                assets.open(path).use { it.readBytes() }
            } catch (_: Throwable) {
                null
            }
        }
    }

    fun getManifest(context: Context?): VehicleManifest {
        return if (context != null) {
            VehicleManifest.load(context)
        } else {
            VehicleManifest.buildDefaultCatalogManifest()
        }
    }

    fun auditMissingAssets(context: Context): List<MissingVehicleAsset> {
        return getManifest(context).auditMissingAssets(context.assets)
    }

    fun inspectStatus(context: Context?, vehicle: Vehicle): VehicleAssetStatus {
        val manifest = getManifest(context)
        val entry = manifest.getEntry(vehicle)
        val assets = context?.assets
        val hasLod0 = assets != null && VehicleManifest.assetExists(assets, entry.baseModelAsset)
        val hasLod1 = assets != null && VehicleManifest.assetExists(assets, entry.lod1ModelAsset)
        return VehicleAssetStatus(
            vehicleId = vehicle.id,
            source = if (hasLod0) ModelSource.GLB_ASSET else ModelSource.TEMP_PROCEDURAL_FALLBACK,
            lod0Path = entry.baseModelAsset,
            lod1Path = entry.lod1ModelAsset,
            hasLod0File = hasLod0,
            hasLod1File = hasLod1
        )
    }

    fun loadVehicle(
        context: Context?,
        vehicle: Vehicle,
        lod: VehicleLod = VehicleLod.LOD0,
        manifestOverride: VehicleManifest? = null,
        readerOverride: AssetByteReader? = null
    ): VehicleCpuModel {
        val manifest = manifestOverride ?: getManifest(context)
        val entry = manifest.getEntry(vehicle)
        val reader = readerOverride ?: defaultReader(context)

        val preferredPath = if (lod == VehicleLod.LOD1 && entry.lod1ModelAsset.isNotBlank()) {
            entry.lod1ModelAsset
        } else {
            entry.baseModelAsset
        }

        // Try preferred LOD, then fall back to LOD0 GLB if only LOD0 exists
        val candidatePaths = if (preferredPath != entry.baseModelAsset) {
            listOf(preferredPath, entry.baseModelAsset)
        } else {
            listOf(preferredPath)
        }

        for (path in candidatePaths) {
            val glbBytes = reader.readBytes(path)
            if (glbBytes != null) {
                try {
                    return buildFromGlb(
                        glbBytes = glbBytes,
                        resolvedPath = path,
                        lod = lod,
                        vehicle = vehicle,
                        entry = entry,
                        reader = reader
                    )
                } catch (t: Throwable) {
                    Log.e(TAG, "Failed parsing GLB asset '$path' for ${vehicle.id}; engaging temporary fallback", t)
                }
            }
        }

        if (loggedMissingPaths.add(preferredPath)) {
            Log.w(
                TAG,
                "Missing GLB vehicle asset '$preferredPath' for ${vehicle.id} (${vehicle.name}). " +
                    "Using temporary procedural fallback until .glb binaries are placed in app/src/main/assets/vehicles/."
            )
        }

        return buildTemporaryFallback(vehicle, lod, preferredPath)
    }

    private fun buildFromGlb(
        glbBytes: ByteArray,
        resolvedPath: String,
        lod: VehicleLod,
        vehicle: Vehicle,
        entry: VehicleManifestEntry,
        reader: AssetByteReader
    ): VehicleCpuModel {
        val parsed = GlbParser.parse(glbBytes, vehicle, entry)
        val externalLiveryBytes = entry.liveryTextureAsset?.let { reader.readBytes(it) }

        val batches = parsed.batches.mapIndexed { idx, batch ->
            val texBytes = batch.textureBytes
                ?: if (batch.bucket == GlbNodeBucket.BODY) externalLiveryBytes else null
            val texKey = when {
                batch.textureBytes != null -> "$resolvedPath#tex#$idx"
                texBytes != null -> entry.liveryTextureAsset
                else -> null
            }
            VehicleRenderBatchCpu(
                bucket = batch.bucket,
                cpuMesh = batch.cpuMesh,
                textureBytes = texBytes,
                textureCacheKey = texKey,
                pivotX = batch.pivotX,
                pivotY = batch.pivotY,
                pivotZ = batch.pivotZ,
                propIndex = batch.propIndex
            )
        }

        val collisionBounds = VehicleBounds.fromGlbExtents(
            collisionClass = VehicleBounds.collisionClassFor(vehicle.type),
            meshMinX = parsed.boundsMinX,
            meshMaxX = parsed.boundsMaxX,
            meshMinY = parsed.boundsMinY,
            meshMaxY = parsed.boundsMaxY,
            meshMinZ = parsed.boundsMinZ,
            meshMaxZ = parsed.boundsMaxZ
        )

        return VehicleCpuModel(
            vehicleId = vehicle.id,
            style = vehicle.style,
            vehicleType = vehicle.type,
            lod = lod,
            source = ModelSource.GLB_ASSET,
            resolvedAssetPath = resolvedPath,
            batches = batches,
            wheelMounts = parsed.wheelMounts,
            exhaustOffsets = parsed.exhaustOffsets,
            shadowHalfWidth = collisionBounds.halfWidth * 1.02f,
            shadowHalfLength = collisionBounds.halfLength * 1.02f,
            collisionBounds = collisionBounds,
            frontForkPivotY = parsed.frontForkPivotY,
            frontForkPivotZ = parsed.frontForkPivotZ,
            riderPivotY = parsed.riderPivotY,
            riderPivotZ = parsed.riderPivotZ,
            triangleCount = parsed.totalTriangleCount,
            vertexCount = parsed.totalVertexCount
        )
    }

    private fun buildTemporaryFallback(
        vehicle: Vehicle,
        lod: VehicleLod,
        missingPath: String
    ): VehicleCpuModel {
        val sculpted = VehicleMeshBuilder.buildForVehicle(vehicle, lod)
        val batches = ArrayList<VehicleRenderBatchCpu>(4 + sculpted.wheelMounts.size)
        batches.add(VehicleRenderBatchCpu(GlbNodeBucket.BODY, sculpted.bodyMesh))
        batches.add(VehicleRenderBatchCpu(GlbNodeBucket.BRAKE_LIGHTS, sculpted.brakeLightMesh))

        var extraVerts = 0
        var extraIndices = 0
        sculpted.frontForkMesh?.let { fork ->
            batches.add(VehicleRenderBatchCpu(GlbNodeBucket.FRONT_FORK, fork))
            extraVerts += fork.vertexCount
            extraIndices += fork.indexCount
        }
        sculpted.riderMesh?.let { rider ->
            batches.add(VehicleRenderBatchCpu(GlbNodeBucket.RIDER, rider))
            extraVerts += rider.vertexCount
            extraIndices += rider.indexCount
        }

        if (vehicle.type == VehicleType.CAR) {
            val wheelBuckets = arrayOf(
                GlbNodeBucket.WHEEL_FL,
                GlbNodeBucket.WHEEL_FR,
                GlbNodeBucket.WHEEL_RL,
                GlbNodeBucket.WHEEL_RR
            )
            sculpted.wheelMounts.forEachIndexed { idx, mount ->
                val bucket = wheelBuckets.getOrElse(idx) {
                    if (mount.isFront) GlbNodeBucket.WHEEL_FL else GlbNodeBucket.WHEEL_RL
                }
                batches.add(
                    VehicleRenderBatchCpu(
                        bucket = bucket,
                        cpuMesh = sculpted.wheelMesh,
                        pivotX = mount.x,
                        pivotY = mount.y,
                        pivotZ = mount.z
                    )
                )
            }
        } else {
            sculpted.wheelMounts.forEach { mount ->
                val bucket = if (mount.isFront) GlbNodeBucket.WHEEL_F else GlbNodeBucket.WHEEL_R
                batches.add(
                    VehicleRenderBatchCpu(
                        bucket = bucket,
                        cpuMesh = sculpted.wheelMesh,
                        pivotX = mount.x,
                        pivotY = mount.y,
                        pivotZ = mount.z
                    )
                )
            }
        }

        val verts = sculpted.bodyMesh.vertexCount + sculpted.brakeLightMesh.vertexCount + sculpted.wheelMesh.vertexCount + extraVerts
        val tris = (sculpted.bodyMesh.indexCount + sculpted.brakeLightMesh.indexCount + sculpted.wheelMesh.indexCount + extraIndices) / 3

        return VehicleCpuModel(
            vehicleId = vehicle.id,
            style = vehicle.style,
            vehicleType = vehicle.type,
            lod = lod,
            source = ModelSource.TEMP_PROCEDURAL_FALLBACK,
            resolvedAssetPath = missingPath,
            batches = batches,
            wheelMounts = sculpted.wheelMounts,
            exhaustOffsets = sculpted.exhaustOffsets,
            shadowHalfWidth = sculpted.shadowHalfWidth,
            shadowHalfLength = sculpted.shadowHalfLength,
            collisionBounds = VehicleBounds.forVehicle(vehicle),
            frontForkPivotY = sculpted.frontForkPivotY,
            frontForkPivotZ = sculpted.frontForkPivotZ,
            riderPivotY = sculpted.riderPivotY,
            riderPivotZ = sculpted.riderPivotZ,
            triangleCount = tris,
            vertexCount = verts
        )
    }
}
