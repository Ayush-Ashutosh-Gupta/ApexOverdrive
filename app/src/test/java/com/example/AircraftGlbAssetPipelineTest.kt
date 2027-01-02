package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.engine.gl.AircraftMeshBuilder
import com.example.engine.gl.gltf.VehicleManifest
import com.example.model.AircraftCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AircraftGlbAssetPipelineTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test
    fun testManifestResolvesAll16AircraftAssets() {
        val manifest = VehicleManifest.load(context)
        for (i in 1..16) {
            val id = "aircraft_%02d".format(i)
            val entry = manifest.getEntry(id)
            requireNotNull(entry) { "Missing manifest entry for $id" }
            assertEquals("PLANE", entry.category)
            assertTrue(entry.baseModelAsset.endsWith("_lod0.glb"))
            assertTrue(entry.lod1ModelAsset.endsWith("_lod1.glb"))
            assertTrue(VehicleManifest.assetExists(context.assets, entry.baseModelAsset))
            assertTrue(VehicleManifest.assetExists(context.assets, entry.lod1ModelAsset))
        }
        // cars and bikes still resolve
        for (prefix in listOf("car", "bike")) {
            for (i in 1..10) {
                val id = "${prefix}_%02d".format(i)
                val entry = manifest.getEntry(id)
                requireNotNull(entry) { "Missing manifest entry for $id" }
                assertTrue(VehicleManifest.assetExists(context.assets, entry.baseModelAsset))
                assertTrue(VehicleManifest.assetExists(context.assets, entry.lod1ModelAsset))
            }
        }
    }

    @Test
    fun testPlaneGlbsHaveValidHeadersAndTriangles() {
        for (i in 1..16) {
            for (lod in listOf(0, 1)) {
                val path = "vehicles/planes/aircraft_%02d_lod%d.glb".format(i, lod)
                val bytes = context.assets.open(path).use { it.readBytes() }
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                assertEquals(0x46546C67, buf.int) // glTF
                assertEquals(2, buf.int) // version
                assertEquals(bytes.size, buf.int) // declared length
                // first chunk JSON
                val c0len = buf.int
                val c0type = buf.int
                assertEquals(0x4E4F534A, c0type)
                val json = String(bytes, buf.position(), c0len, Charsets.UTF_8)
                buf.position(buf.position() + c0len)
                // second chunk BIN
                val c1len = buf.int
                val c1type = buf.int
                assertEquals(0x004E4942, c1type)
                // triangle count from indices
                val root = org.json.JSONObject(json)
                var tris = 0
                val meshes = root.optJSONArray("meshes") ?: org.json.JSONArray()
                for (m in 0 until meshes.length()) {
                    val prims = meshes.getJSONObject(m).optJSONArray("primitives") ?: org.json.JSONArray()
                    for (p in 0 until prims.length()) {
                        val prim = prims.getJSONObject(p)
                        val idx = prim.getInt("indices")
                        val acc = root.getJSONArray("accessors").getJSONObject(idx)
                        tris += acc.getInt("count") / 3
                    }
                }
                assertTrue("$path has zero triangles", tris > 0)
            }
        }
    }

    @Test
    fun testGlbPropellerSplit() {
        val a01 = com.example.model.AircraftCatalog.getAircraftById("aircraft_01")
        val m01 = com.example.engine.gl.AircraftMeshBuilder.uploadToGpuFromGlb(context, a01)
        org.junit.Assert.assertNotNull(m01)
        org.junit.Assert.assertTrue("aircraft_01 propIndexCount should be > 0", m01!!.propIndexCount > 0)
        org.junit.Assert.assertTrue("aircraft_01 propMounts should sit at nose",
            m01.propMounts.isNotEmpty() && m01.propMounts[0].offsetZ > 0f)

        val a07 = com.example.model.AircraftCatalog.getAircraftById("aircraft_07")
        val m07 = com.example.engine.gl.AircraftMeshBuilder.uploadToGpuFromGlb(context, a07)
        org.junit.Assert.assertNotNull(m07)
        org.junit.Assert.assertEquals("aircraft_07 propIndexCount should be 0", 0, m07!!.propIndexCount)
    }

    @Test
    fun testAllAircraftLoadFromGlbWithoutFallback() {
        for (i in 1..16) {
            val id = "aircraft_%02d".format(i)
            val aircraft = com.example.model.AircraftCatalog.getAircraftById(id)
            val model = com.example.engine.gl.AircraftMeshBuilder.uploadToGpuFromGlb(context, aircraft)
            org.junit.Assert.assertNotNull("$id should load from GLB", model)
            org.junit.Assert.assertTrue("$id should have body geometry", model!!.bodyIndexCount > 0)
            org.junit.Assert.assertTrue("$id should have gear geometry", model.gearIndexCount > 0)
            if (i <= 6) {
                org.junit.Assert.assertTrue("$id should have prop geometry", model.propIndexCount > 0)
                org.junit.Assert.assertTrue("$id should have nose prop mount",
                    model.propMounts.isNotEmpty() && model.propMounts.all { it.offsetZ > 0f })
                val expectedMounts = if (i <= 4) 1 else 2
                org.junit.Assert.assertEquals("$id prop mount count", expectedMounts, model.propMounts.size)
            } else {
                org.junit.Assert.assertEquals("$id should have no prop geometry", 0, model.propIndexCount)
                org.junit.Assert.assertTrue("$id should have no prop mounts", model.propMounts.isEmpty())
            }
        }
    }

}
