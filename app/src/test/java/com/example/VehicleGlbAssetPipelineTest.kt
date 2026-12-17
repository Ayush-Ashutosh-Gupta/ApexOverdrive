package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.engine.gl.gltf.GlbNodeBucket
import com.example.engine.gl.gltf.GlbParser
import com.example.engine.gl.gltf.VehicleManifest
import com.example.engine.gl.vehicle.AssetByteReader
import com.example.engine.gl.vehicle.ModelSource
import com.example.engine.gl.vehicle.VehicleAssetLoader
import com.example.engine.gl.vehicle.VehicleLod
import com.example.model.VehicleCatalog
import com.example.model.VehicleType
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VehicleGlbAssetPipelineTest {

    @Test
    fun testManifestCoversAll20VehiclesAndAllBundledGlbLodsExist() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manifest = VehicleManifest.load(context)

        assertEquals(20, manifest.entries.size)
        assertEquals("+Y_UP_+Z_FORWARD", manifest.targetAxis)

        for (vehicle in VehicleCatalog.allVehicles) {
            val entry = manifest.getEntry(vehicle.id)
            requireNotNull(entry) { "Missing manifest entry for ${vehicle.id}" }
            assertEquals(vehicle.type.name, entry.category)
            assertEquals(vehicle.style.name, entry.style)
            assertTrue("LOD0 path missing for ${vehicle.id}", entry.baseModelAsset.endsWith("_lod0.glb"))
            assertTrue("LOD1 path missing for ${vehicle.id}", entry.lod1ModelAsset.endsWith("_lod1.glb"))
            assertTrue("${vehicle.id} should preserve catalog colors", entry.useCatalogColors)
        }

        // Every manifest LOD0/LOD1 GLB and livery texture is bundled; nothing falls back to procedural meshes.
        val missing = VehicleAssetLoader.auditMissingAssets(context)
        assertTrue("Missing bundled vehicle assets: ${missing.map { it.vehicleId }}", missing.isEmpty())
        for (vehicle in VehicleCatalog.allVehicles) {
            val status = VehicleAssetLoader.inspectStatus(context, vehicle)
            assertTrue("LOD0 GLB must exist for ${vehicle.id}", status.hasLod0File)
            assertTrue("LOD1 GLB must exist for ${vehicle.id}", status.hasLod1File)
            assertEquals("${vehicle.id} must load from bundled GLB", ModelSource.GLB_ASSET, status.source)
        }
    }

    @Test
    fun testBinaryGlbCarParsingHierarchyAndTinting() {
        val car = VehicleCatalog.getVehicleById("car_01") // Apex Firestorm (crimson)
        val manifest = VehicleManifest.buildDefaultCatalogManifest()
        val entry = manifest.getEntry(car)
        val glbBytes = buildSyntheticCarGlb()

        val model = VehicleAssetLoader.loadVehicle(
            context = null,
            vehicle = car,
            lod = VehicleLod.LOD0,
            manifestOverride = manifest,
            readerOverride = AssetByteReader { path ->
                if (path == entry.baseModelAsset) glbBytes else null
            }
        )

        assertEquals(ModelSource.GLB_ASSET, model.source)
        assertEquals(car.id, model.vehicleId)
        assertEquals(4, model.wheelMounts.size)
        assertEquals(2, model.exhaustOffsets.size)

        // Verify front/rear wheel pivots extracted from GLB node translations
        val frontMounts = model.wheelMounts.filter { it.isFront }
        val rearMounts = model.wheelMounts.filter { !it.isFront }
        assertEquals(2, frontMounts.size)
        assertEquals(2, rearMounts.size)
        assertTrue(frontMounts.all { abs(it.z - 1.35f) < 0.01f && abs(it.y - 0.34f) < 0.01f })
        assertTrue(rearMounts.all { abs(it.z - (-1.38f)) < 0.01f && abs(it.y - 0.34f) < 0.01f })

        // Verify wheel vertices were centered around hub local space (radius <= 0.36m, not shifted by 1.35m)
        val wheelBatches = model.batches.filter {
            it.bucket == GlbNodeBucket.WHEEL_FL || it.bucket == GlbNodeBucket.WHEEL_FR ||
                it.bucket == GlbNodeBucket.WHEEL_RL || it.bucket == GlbNodeBucket.WHEEL_RR
        }
        assertEquals(4, wheelBatches.size)
        for (wb in wheelBatches) {
            val verts = wb.cpuMesh.vertices
            for (v in 0 until wb.cpuMesh.vertexCount) {
                val py = verts[v * 12 + 1]
                val pz = verts[v * 12 + 2]
                assertTrue("Wheel vertex Y must stay hub-local", abs(py) <= 0.40f)
                assertTrue("Wheel vertex Z must stay hub-local", abs(pz) <= 0.40f)
            }
        }

        // Verify BodyPaint batch received primaryColor tint and BrakeLights received emissive matMode
        val bodyBatches = model.batches.filter { it.bucket == GlbNodeBucket.BODY }
        assertTrue(bodyBatches.isNotEmpty())
        val firstBodyVerts = bodyBatches.first().cpuMesh.vertices
        val tintedVertFound = (0 until bodyBatches.first().cpuMesh.vertexCount).any { vi ->
            abs(firstBodyVerts[vi * 12 + 8] - car.primaryColor.red) < 0.02f &&
                abs(firstBodyVerts[vi * 12 + 9] - car.primaryColor.green) < 0.02f
        }
        assertTrue("BodyPaint GLB node should inherit catalog primaryColor", tintedVertFound)

        val brakeBatches = model.batches.filter { it.bucket == GlbNodeBucket.BRAKE_LIGHTS }
        assertEquals(1, brakeBatches.size)
        assertTrue("Brake light matMode must be emissive >= 1.5", brakeBatches.first().cpuMesh.vertices[11] >= 1.5f)

        // Verify exhaust anchor nodes preserved
        assertTrue(model.exhaustOffsets.any { abs(it.first - (-0.38f)) < 0.01f && abs(it.third - (-2.25f)) < 0.01f })
        assertTrue(model.exhaustOffsets.any { abs(it.first - 0.38f) < 0.01f && abs(it.third - (-2.25f)) < 0.01f })
    }

    @Test
    fun testBinaryGlbBikeParsingForkRiderAndWheels() {
        val bike = VehicleCatalog.getVehicleById("bike_04") // Ducati Redline
        val manifest = VehicleManifest.buildDefaultCatalogManifest()
        val entry = manifest.getEntry(bike)
        val glbBytes = buildSyntheticBikeGlb()

        val model = VehicleAssetLoader.loadVehicle(
            context = null,
            vehicle = bike,
            lod = VehicleLod.LOD0,
            manifestOverride = manifest,
            readerOverride = AssetByteReader { path ->
                if (path == entry.baseModelAsset) glbBytes else null
            }
        )

        assertEquals(ModelSource.GLB_ASSET, model.source)
        assertEquals(VehicleType.BIKE, model.vehicleType)
        assertEquals(2, model.wheelMounts.size)
        assertTrue(model.batches.any { it.bucket == GlbNodeBucket.FRONT_FORK })
        assertTrue(model.batches.any { it.bucket == GlbNodeBucket.RIDER })
        assertTrue(model.batches.any { it.bucket == GlbNodeBucket.BRAKE_LIGHTS })
        assertEquals(0.70f, model.frontForkPivotY, 0.01f)
        assertEquals(0.76f, model.frontForkPivotZ, 0.01f)
        assertEquals(1.06f, model.riderPivotY, 0.01f)
        assertEquals(-0.08f, model.riderPivotZ, 0.01f)
    }

    @Test
    fun testBundledGlbPipelineAcrossAll20VehiclesAndMemoryBounds() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        var cumulativeCpuBytes = 0L
        var totalLod0Tris = 0

        for (vehicle in VehicleCatalog.allVehicles) {
            val model = VehicleAssetLoader.loadVehicle(context, vehicle, VehicleLod.LOD0)
            assertEquals("${vehicle.id} LOD0 must use bundled GLB", ModelSource.GLB_ASSET, model.source)
            assertEquals(vehicle.id, model.vehicleId)
            assertEquals(vehicle.type, model.vehicleType)
            assertTrue("GLB batches must not be empty for ${vehicle.id}", model.batches.isNotEmpty())
            assertTrue("${vehicle.id} needs a painted body batch", model.batches.any { it.bucket == GlbNodeBucket.BODY })
            assertTrue("${vehicle.id} needs brake lights", model.batches.any { it.bucket == GlbNodeBucket.BRAKE_LIGHTS })

            if (vehicle.type == VehicleType.CAR) {
                assertEquals("${vehicle.id} car needs 4 wheel mounts", 4, model.wheelMounts.size)
            } else {
                assertEquals("${vehicle.id} bike needs 2 wheel mounts", 2, model.wheelMounts.size)
            }
            assertTrue("${vehicle.id} needs exhaust anchors", model.exhaustOffsets.isNotEmpty())

            val lod0Tris = model.batches.sumOf { it.cpuMesh.indexCount / 3 }
            totalLod0Tris += lod0Tris
            cumulativeCpuBytes += model.estimatedCpuBytes

            val lod1 = VehicleAssetLoader.loadVehicle(context, vehicle, VehicleLod.LOD1)
            assertEquals("${vehicle.id} LOD1 must use bundled GLB", ModelSource.GLB_ASSET, lod1.source)
            val lod1Tris = lod1.batches.sumOf { it.cpuMesh.indexCount / 3 }
            assertTrue(
                "${vehicle.id} LOD1 ($lod1Tris tris) must be < 68% of LOD0 ($lod0Tris tris)",
                lod1Tris < lod0Tris * 0.68f
            )
            cumulativeCpuBytes += lod1.estimatedCpuBytes
        }

        // Memory headroom: all 20 hero + all 20 LOD1 CPU models must fit well under 16 MB.
        assertTrue(
            "Total CPU vehicle asset footprint ($cumulativeCpuBytes B) must remain well under 16 MB",
            cumulativeCpuBytes < 16L * 1024L * 1024L
        )
        assertTrue("Unexpectedly low total LOD0 triangles: $totalLod0Tris", totalLod0Tris > 50_000)
    }

    /**
     * Constructs a genuine, spec-compliant binary glTF 2.0 (.glb) car model in memory
     * using unit-triangle geometry per named node + UNSIGNED_INT indices to exercise full parsing.
     */
    private fun buildSyntheticCarGlb(): ByteArray {
        val nodes = listOf(
            SpecNode("BodyPaint", floatArrayOf(0f, 0.55f, 0f)),
            SpecNode("BrakeLights", floatArrayOf(0f, 0.58f, -2.2f)),
            SpecNode("Wheel_FL", floatArrayOf(-0.85f, 0.34f, 1.35f)),
            SpecNode("Wheel_FR", floatArrayOf(0.85f, 0.34f, 1.35f)),
            SpecNode("Wheel_RL", floatArrayOf(-0.88f, 0.34f, -1.38f)),
            SpecNode("Wheel_RR", floatArrayOf(0.88f, 0.34f, -1.38f)),
            SpecNode("Exhaust_L", floatArrayOf(-0.38f, 0.30f, -2.25f), hasMesh = false),
            SpecNode("Exhaust_R", floatArrayOf(0.38f, 0.30f, -2.25f), hasMesh = false)
        )
        return buildMinimalGlb(nodes)
    }

    private fun buildSyntheticBikeGlb(): ByteArray {
        val nodes = listOf(
            SpecNode("BodyPaint", floatArrayOf(0f, 0.72f, 0f)),
            SpecNode("FrontFork", floatArrayOf(0f, 0.70f, 0.76f)),
            SpecNode("Rider", floatArrayOf(0f, 1.06f, -0.08f)),
            SpecNode("BrakeLights", floatArrayOf(0f, 0.82f, -0.96f)),
            SpecNode("Wheel_F", floatArrayOf(0f, 0.33f, 0.82f)),
            SpecNode("Wheel_R", floatArrayOf(0f, 0.33f, -0.78f)),
            SpecNode("Exhaust_R", floatArrayOf(0.18f, 0.42f, -0.98f), hasMesh = false)
        )
        return buildMinimalGlb(nodes)
    }

    private class SpecNode(
        val name: String,
        val translation: FloatArray,
        val hasMesh: Boolean = true
    )

    private fun buildMinimalGlb(specNodes: List<SpecNode>): ByteArray {
        // Shared small triangle mesh in BIN chunk: 3 VEC3 positions (36 bytes) + 3 VEC2 uvs (24 bytes) + 3 UINT indices (12 bytes) = 72 bytes
        val binStream = ByteArrayOutputStream()
        val bin = ByteBuffer.allocate(72).order(ByteOrder.LITTLE_ENDIAN)
        // Triangle positions around node local origin (0,0,0)
        bin.putFloat(-0.20f); bin.putFloat(0.0f); bin.putFloat(0.20f)
        bin.putFloat(0.20f); bin.putFloat(0.0f); bin.putFloat(0.20f)
        bin.putFloat(0.0f); bin.putFloat(0.25f); bin.putFloat(-0.20f)
        // UVs
        bin.putFloat(0f); bin.putFloat(0f)
        bin.putFloat(1f); bin.putFloat(0f)
        bin.putFloat(0.5f); bin.putFloat(1f)
        // UINT indices (componentType 5125)
        bin.putInt(0); bin.putInt(1); bin.putInt(2)
        val binBytes = bin.array()
        binStream.write(binBytes)

        val nodesArr = JSONArray()
        val rootIndices = JSONArray()
        specNodes.forEachIndexed { idx, sn ->
            rootIndices.put(idx)
            val obj = JSONObject()
            obj.put("name", sn.name)
            obj.put("translation", JSONArray().apply {
                put(sn.translation[0].toDouble())
                put(sn.translation[1].toDouble())
                put(sn.translation[2].toDouble())
            })
            if (sn.hasMesh) obj.put("mesh", 0)
            nodesArr.put(obj)
        }

        val root = JSONObject().apply {
            put("asset", JSONObject().apply { put("version", "2.0") })
            put("scene", 0)
            put("scenes", JSONArray().put(JSONObject().apply { put("nodes", rootIndices) }))
            put("nodes", nodesArr)
            put(
                "meshes",
                JSONArray().put(
                    JSONObject().apply {
                        put(
                            "primitives",
                            JSONArray().put(
                                JSONObject().apply {
                                    put(
                                        "attributes",
                                        JSONObject().apply {
                                            put("POSITION", 0)
                                            put("TEXCOORD_0", 1)
                                        }
                                    )
                                    put("indices", 2)
                                    put("material", 0)
                                }
                            )
                        )
                    }
                )
            )
            put(
                "materials",
                JSONArray().put(
                    JSONObject().apply {
                        put(
                            "pbrMetallicRoughness",
                            JSONObject().apply {
                                put("baseColorFactor", JSONArray(listOf(1.0, 1.0, 1.0, 1.0)))
                                put("metallicFactor", 0.6)
                                put("roughnessFactor", 0.25)
                            }
                        )
                    }
                )
            )
            put(
                "buffers",
                JSONArray().put(JSONObject().apply { put("byteLength", binBytes.size) })
            )
            put(
                "bufferViews",
                JSONArray().apply {
                    put(JSONObject().apply { put("buffer", 0); put("byteOffset", 0); put("byteLength", 36) })
                    put(JSONObject().apply { put("buffer", 0); put("byteOffset", 36); put("byteLength", 24) })
                    put(JSONObject().apply { put("buffer", 0); put("byteOffset", 60); put("byteLength", 12) })
                }
            )
            put(
                "accessors",
                JSONArray().apply {
                    put(JSONObject().apply { put("bufferView", 0); put("componentType", 5126); put("count", 3); put("type", "VEC3") })
                    put(JSONObject().apply { put("bufferView", 1); put("componentType", 5126); put("count", 3); put("type", "VEC2") })
                    put(JSONObject().apply { put("bufferView", 2); put("componentType", 5125); put("count", 3); put("type", "SCALAR") })
                }
            )
        }

        val jsonRaw = root.toString().toByteArray(Charsets.UTF_8)
        val jsonPadLen = (4 - (jsonRaw.size % 4)) % 4
        val jsonChunkLen = jsonRaw.size + jsonPadLen

        val binPadLen = (4 - (binBytes.size % 4)) % 4
        val binChunkLen = binBytes.size + binPadLen

        val totalLen = 12 + 8 + jsonChunkLen + 8 + binChunkLen
        val out = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        // Header
        out.putInt(0x46546C67)
        out.putInt(2)
        out.putInt(totalLen)
        // JSON chunk
        out.putInt(jsonChunkLen)
        out.putInt(0x4E4F534A)
        out.put(jsonRaw)
        repeat(jsonPadLen) { out.put(0x20.toByte()) }
        // BIN chunk
        out.putInt(binChunkLen)
        out.putInt(0x004E4942)
        out.put(binBytes)
        repeat(binPadLen) { out.put(0.toByte()) }

        return out.array()
    }
}
