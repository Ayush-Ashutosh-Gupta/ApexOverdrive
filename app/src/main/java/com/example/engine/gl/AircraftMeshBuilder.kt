package com.example.engine.gl

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import com.example.engine.gl.vehicle.VehicleAssetLoader
import com.example.engine.gl.vehicle.VehicleCpuModel
import com.example.engine.gl.vehicle.VehicleLod
import com.example.model.Aircraft
import com.example.model.AircraftAirframeStyle
import com.example.model.AircraftCategory
import com.example.model.Vehicle
import com.example.model.VehicleStyle
import com.example.model.VehicleType
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import java.util.LinkedHashMap

data class PropMount(
    val offsetX: Float,
    val offsetY: Float,
    val offsetZ: Float,
    val radius: Float
)

data class PropAssembly(
    val mount: PropMount,
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
)

data class CpuAircraftModel(
    val aircraftId: String,
    val bodyMesh: CpuMeshData,
    val gearMesh: CpuMeshData,
    val emissiveMesh: CpuMeshData,
    val propMesh: CpuMeshData?,
    val propMounts: List<PropMount>,
    val showroomScale: Float,
    val modelExtent: Float = 0f,
    val engineGlowZ: Float,
    val engineGlowPositions: List<FloatArray>
)

class GpuAircraftModel(
    val aircraftId: String,
    val showroomScale: Float,
    val modelExtent: Float = 0f,
    val bodyVbo: Int,
    val bodyIbo: Int,
    val bodyIndexCount: Int,
    val gearVbo: Int,
    val gearIbo: Int,
    val gearIndexCount: Int,
    val emissiveVbo: Int,
    val emissiveIbo: Int,
    val emissiveIndexCount: Int,
    val propVbo: Int,
    val propIbo: Int,
    val propIndexCount: Int,
    val propMounts: List<PropMount>,
    val propAssemblies: List<PropAssembly> = emptyList(),
    val bodyTextureId: Int = 0
) {
    fun release() {
        val ids = ArrayList<Int>()
        if (bodyVbo != 0) ids.add(bodyVbo)
        if (bodyIbo != 0) ids.add(bodyIbo)
        if (gearVbo != 0) ids.add(gearVbo)
        if (gearIbo != 0) ids.add(gearIbo)
        if (emissiveVbo != 0) ids.add(emissiveVbo)
        if (emissiveIbo != 0) ids.add(emissiveIbo)
        if (propAssemblies.isNotEmpty()) {
            for (a in propAssemblies) {
                if (a.vbo != 0) ids.add(a.vbo)
                if (a.ibo != 0) ids.add(a.ibo)
            }
        } else {
            if (propVbo != 0) ids.add(propVbo)
            if (propIbo != 0) ids.add(propIbo)
        }
        if (ids.isNotEmpty()) {
            val arr = ids.toIntArray()
            GLES20.glDeleteBuffers(arr.size, arr, 0)
        }
        if (bodyTextureId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(bodyTextureId), 0)
        }
    }
}

/**
 * Procedural OpenGL ES 2.0 3D aircraft builder & drawer.
 * Generates detailed category- and style-accurate airframes in metric world scale (+Z = nose forward, +Y = up),
 * with normalized showroom scaling so everything from ultralight biplanes to 68m quadjets inspects crisply.
 * Only 1 active GpuAircraftModel is held in GPU memory at a time.
 */
object AircraftMeshBuilder {

    fun buildCpuModel(aircraft: Aircraft): CpuAircraftModel = AircraftGeometry.build(aircraft)


    fun uploadToGpu(aircraft: Aircraft): GpuAircraftModel {
        val cpu = buildCpuModel(aircraft)
        val (bV, bI) = uploadMesh(cpu.bodyMesh)
        val (gV, gI) = uploadMesh(cpu.gearMesh)
        val (eV, eI) = uploadMesh(cpu.emissiveMesh)
        var pV = 0
        var pI = 0
        var pCount = 0
        cpu.propMesh?.let { pm ->
            val pair = uploadMesh(pm)
            pV = pair.first
            pI = pair.second
            pCount = pm.indexCount
        }
        return GpuAircraftModel(
            aircraftId = cpu.aircraftId,
            showroomScale = cpu.showroomScale,
            modelExtent = cpu.modelExtent,
            bodyVbo = bV, bodyIbo = bI, bodyIndexCount = cpu.bodyMesh.indexCount,
            gearVbo = gV, gearIbo = gI, gearIndexCount = cpu.gearMesh.indexCount,
            emissiveVbo = eV, emissiveIbo = eI, emissiveIndexCount = cpu.emissiveMesh.indexCount,
            propVbo = pV, propIbo = pI, propIndexCount = pCount,
            propMounts = cpu.propMounts
        )
    }

    /**
     * Attempts to load the aircraft's GLB asset through the shared VehicleAssetLoader/GlbParser
     * path. Returns a GpuAircraftModel built from the GLB geometry, or null if the asset is
     * missing or fails to parse, in which case callers fall back to the procedural mesh.
     */
    fun uploadToGpuFromGlb(context: Context, aircraft: Aircraft): GpuAircraftModel? {
        return try {
            val vehicle = Vehicle(
                id = aircraft.id,
                name = aircraft.name,
                type = VehicleType.PLANE,
                style = VehicleStyle.SUPERCAR,
                description = aircraft.description,
                primaryColor = aircraft.primaryColor,
                secondaryColor = aircraft.secondaryColor,
                accentColor = aircraft.accentColor,
                glowColor = aircraft.accentColor,
                topSpeedKmh = aircraft.maxSpeedKmh,
                acceleration = 0.5f,
                handling = aircraft.agilityRating,
                braking = 0.5f,
                nitroBoost = 0f
            )
            val cpuModel = VehicleAssetLoader.loadVehicle(context, vehicle, VehicleLod.LOD0)
            if (cpuModel.source != com.example.engine.gl.vehicle.ModelSource.GLB_ASSET) return null
            // Split batches: propeller/spinner -> prop VBO; gear -> gear VBO; rest -> body.
            fun mergeBuckets(pred: (com.example.engine.gl.gltf.GlbNodeBucket) -> Boolean): Triple<FloatArray, ShortArray, Pair<Int,Int>>? {
                var tv = 0; var ti = 0
                for (b in cpuModel.batches) if (pred(b.bucket)) { tv += b.cpuMesh.vertexCount; ti += b.cpuMesh.indexCount }
                if (tv == 0 || ti == 0) return null
                val mv = FloatArray(tv * MeshBuilder.FLOATS_PER_VERTEX)
                val mi = ShortArray(ti)
                var vo = 0; var io = 0; var vb = 0
                for (b in cpuModel.batches) if (pred(b.bucket)) {
                    val m = b.cpuMesh
                    System.arraycopy(m.vertices, 0, mv, vo, m.vertexCount * MeshBuilder.FLOATS_PER_VERTEX)
                    for (k in 0 until m.indexCount) mi[io + k] = (m.indices[k].toInt() + vb).toShort()
                    vo += m.vertexCount * MeshBuilder.FLOATS_PER_VERTEX
                    io += m.indexCount
                    vb += m.vertexCount
                }
                return Triple(mv, mi, Pair(tv, ti))
            }
            val bodyM = mergeBuckets { it != com.example.engine.gl.gltf.GlbNodeBucket.PROPELLER && it != com.example.engine.gl.gltf.GlbNodeBucket.GEAR }
            val gearM = mergeBuckets { it == com.example.engine.gl.gltf.GlbNodeBucket.GEAR }
            if (bodyM == null) return null
            val (bV, bI) = uploadMesh(CpuMeshData(bodyM.first, bodyM.second, bodyM.third.first, bodyM.third.second))
            var gV = 0; var gI = 0; var gCount = 0
            gearM?.let { gm ->
                val pair = uploadMesh(CpuMeshData(gm.first, gm.second, gm.third.first, gm.third.second))
                gV = pair.first; gI = pair.second; gCount = gm.third.second
            }

            // Prop assemblies: one per propIndex group; center each mesh on its own hub.
            val propGroups = LinkedHashMap<Int, ArrayList<com.example.engine.gl.vehicle.VehicleRenderBatchCpu>>()
            for (b in cpuModel.batches) {
                if (b.bucket != com.example.engine.gl.gltf.GlbNodeBucket.PROPELLER) continue
                val key = if (b.propIndex >= 0) b.propIndex else 0
                propGroups.getOrPut(key) { ArrayList() }.add(b)
            }
            val propAssemblies = ArrayList<PropAssembly>()
            val propMounts = ArrayList<PropMount>()
            var pCountTotal = 0
            var firstPropVbo = 0
            var firstPropIbo = 0
            for ((idx, batches) in propGroups) {
                // compute hub center from batch vertices
                var mnX=Float.MAX_VALUE; var mxX=-Float.MAX_VALUE
                var mnY=Float.MAX_VALUE; var mxY=-Float.MAX_VALUE
                var mnZ=Float.MAX_VALUE; var mxZ=-Float.MAX_VALUE
                for (b in batches) {
                    val m = b.cpuMesh
                    var k = 0
                    while (k < m.vertexCount) {
                        val base = k * MeshBuilder.FLOATS_PER_VERTEX
                        val x = m.vertices[base]; val y = m.vertices[base+1]; val z = m.vertices[base+2]
                        if (x < mnX) mnX = x; if (x > mxX) mxX = x
                        if (y < mnY) mnY = y; if (y > mxY) mxY = y
                        if (z < mnZ) mnZ = z; if (z > mxZ) mxZ = z
                        k++
                    }
                }
                val cx = if (mnX == Float.MAX_VALUE) 0f else (mnX + mxX) * 0.5f
                val cy = if (mnY == Float.MAX_VALUE) 0f else (mnY + mxY) * 0.5f
                val cz = if (mnZ == Float.MAX_VALUE) 0f else (mnZ + mxZ) * 0.5f
                // radius in XY plane
                var rad = 0f
                for (b in batches) {
                    val m = b.cpuMesh
                    var k = 0
                    while (k < m.vertexCount) {
                        val base = k * MeshBuilder.FLOATS_PER_VERTEX
                        val dx = m.vertices[base] - cx
                        val dy = m.vertices[base+1] - cy
                        rad = max(rad, sqrt(dx*dx + dy*dy))
                        k++
                    }
                }
                // merge this assembly's batches, centered
                var tv = 0; var ti = 0
                for (b in batches) { tv += b.cpuMesh.vertexCount; ti += b.cpuMesh.indexCount }
                if (tv == 0 || ti == 0) continue
                val mv = FloatArray(tv * MeshBuilder.FLOATS_PER_VERTEX)
                val mi = ShortArray(ti)
                var vo = 0; var io = 0; var vb = 0
                val center = floatArrayOf(cx, cy, cz)
                for (b in batches) {
                    val m = b.cpuMesh
                    var k = 0
                    while (k < m.vertexCount) {
                        val base = k * MeshBuilder.FLOATS_PER_VERTEX
                        mv[vo + base] = m.vertices[base] - cx
                        mv[vo + base + 1] = m.vertices[base + 1] - cy
                        mv[vo + base + 2] = m.vertices[base + 2] - cz
                        for (f in 3 until MeshBuilder.FLOATS_PER_VERTEX) {
                            mv[vo + base + f] = m.vertices[base + f]
                        }
                        k++
                    }
                    for (k in 0 until m.indexCount) mi[io + k] = (m.indices[k].toInt() + vb).toShort()
                    vo += m.vertexCount * MeshBuilder.FLOATS_PER_VERTEX
                    io += m.indexCount
                    vb += m.vertexCount
                }
                val (vbo, ibo) = uploadMesh(CpuMeshData(mv, mi, tv, ti))
                if (firstPropVbo == 0) { firstPropVbo = vbo; firstPropIbo = ibo }
                val mount = PropMount(cx, cy, cz, rad.coerceAtLeast(0.1f))
                propMounts.add(mount)
                propAssemblies.add(PropAssembly(mount, vbo, ibo, ti))
                pCountTotal += ti
            }

            // extent from body mesh
            var mnX=Float.MAX_VALUE; var mxX=-Float.MAX_VALUE
            var mnY=Float.MAX_VALUE; var mxY=-Float.MAX_VALUE
            var mnZ=Float.MAX_VALUE; var mxZ=-Float.MAX_VALUE
            var ii=0
            while (ii < bodyM.first.size) {
                val x=bodyM.first[ii]; val y=bodyM.first[ii+1]; val z=bodyM.first[ii+2]
                if (x<mnX) mnX=x; if (x>mxX) mxX=x
                if (y<mnY) mnY=y; if (y>mxY) mxY=y
                if (z<mnZ) mnZ=z; if (z>mxZ) mxZ=z
                ii += MeshBuilder.FLOATS_PER_VERTEX
            }
            val extent = max(mxX-mnX, max(mxY-mnY, mxZ-mnZ)).coerceAtLeast(0.1f)
            // No normalising: the model is drawn at its real metric size (span = catalog wingspanM).
            val scale = 1.0f

            // livery texture
            val entry = com.example.engine.gl.gltf.VehicleManifest.load(context).getEntry(aircraft.id)
            val liveryBytes = entry?.liveryTextureAsset?.let { path ->
                try { context.assets.open(path).use { it.readBytes() } } catch (_: Throwable) { null }
            }
            val bodyTexId = if (liveryBytes != null) {
                val bmp = BitmapFactory.decodeByteArray(liveryBytes, 0, liveryBytes.size)
                if (bmp != null) {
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
                    texId
                } else 0
            } else 0

            GpuAircraftModel(
                aircraftId = aircraft.id,
                showroomScale = scale,
                modelExtent = extent,
                bodyVbo = bV, bodyIbo = bI, bodyIndexCount = bodyM.third.second,
                gearVbo = gV, gearIbo = gI, gearIndexCount = gCount,
                emissiveVbo = 0, emissiveIbo = 0, emissiveIndexCount = 0,
                propVbo = firstPropVbo, propIbo = firstPropIbo, propIndexCount = pCountTotal,
                propMounts = propMounts,
                propAssemblies = propAssemblies,
                bodyTextureId = bodyTexId
            )
        } catch (t: Throwable) {
            null
        }
    }

    private fun uploadMesh(cpu: CpuMeshData): Pair<Int, Int> {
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
}

class AircraftSceneDrawer {
    private val subModelMatrix = FloatArray(16)
    private val subMvpMatrix = FloatArray(16)
    private var whiteTexId: Int = 0

    private fun ensureWhiteTexture() {
        if (whiteTexId != 0) return
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        whiteTexId = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, whiteTexId)
        val px = java.nio.ByteBuffer.allocateDirect(4).apply {
            put(255.toByte()); put(255.toByte()); put(255.toByte()); put(255.toByte()); position(0)
        }
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
    }

    fun draw(
        wp: WorldProgram,
        gpuModel: GpuAircraftModel,
        baseModelMatrix: FloatArray,
        viewProjMatrix: FloatArray,
        propSpinDeg: Float,
        gearDeployFraction: Float,
        emissionBoost: Float = 1.0f,
        alpha: Float = 1.0f
    ) {
        ensureWhiteTexture()
        GLES20.glDisable(GLES20.GL_CULL_FACE) // double-sided wings/fins look crisp from any camera angle
        GLES20.glUniform1f(wp.uAlpha, alpha)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(wp.uTexture, 0)

        // Body with livery texture (or white fallback)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (gpuModel.bodyTextureId != 0) gpuModel.bodyTextureId else whiteTexId)
        Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
        drawVbo(wp, gpuModel.bodyVbo, gpuModel.bodyIbo, gpuModel.bodyIndexCount)

        // Gear: always fully deployed (no origin scaling)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, whiteTexId)
        if (gearDeployFraction > 0.08f && gpuModel.gearIndexCount > 0) {
            Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            drawVbo(wp, gpuModel.gearVbo, gpuModel.gearIbo, gpuModel.gearIndexCount)
        }

        if (gpuModel.emissiveIndexCount > 0) {
            Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            GLES20.glUniform1f(wp.uEmissionScale, emissionBoost)
            drawVbo(wp, gpuModel.emissiveVbo, gpuModel.emissiveIbo, gpuModel.emissiveIndexCount)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        }

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, whiteTexId)
        if (gpuModel.propAssemblies.isNotEmpty()) {
            for (assembly in gpuModel.propAssemblies) {
                val mount = assembly.mount
                System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
                Matrix.translateM(subModelMatrix, 0, mount.offsetX, mount.offsetY, mount.offsetZ)
                Matrix.rotateM(subModelMatrix, 0, propSpinDeg, 0f, 0f, 1f)
                Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
                drawVbo(wp, assembly.vbo, assembly.ibo, assembly.indexCount)
            }
        } else if (gpuModel.propIndexCount > 0) {
            for (mount in gpuModel.propMounts) {
                System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
                Matrix.translateM(subModelMatrix, 0, mount.offsetX, mount.offsetY, mount.offsetZ)
                Matrix.rotateM(subModelMatrix, 0, propSpinDeg, 0f, 0f, 1f)
                Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
                drawVbo(wp, gpuModel.propVbo, gpuModel.propIbo, gpuModel.propIndexCount)
            }
        }

        GLES20.glUniform1f(wp.uAlpha, 1.0f)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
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
