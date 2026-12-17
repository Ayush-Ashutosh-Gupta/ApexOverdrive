package com.example.engine.gl

import android.opengl.GLES20
import android.opengl.Matrix
import com.example.model.Aircraft
import com.example.model.AircraftAirframeStyle
import com.example.model.AircraftCategory
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class PropMount(
    val offsetX: Float,
    val offsetY: Float,
    val offsetZ: Float,
    val radius: Float
)

data class CpuAircraftModel(
    val aircraftId: String,
    val bodyMesh: CpuMeshData,
    val gearMesh: CpuMeshData,
    val emissiveMesh: CpuMeshData,
    val propMesh: CpuMeshData?,
    val propMounts: List<PropMount>,
    val showroomScale: Float,
    val engineGlowZ: Float,
    val engineGlowPositions: List<FloatArray>
)

class GpuAircraftModel(
    val aircraftId: String,
    val showroomScale: Float,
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
    val propMounts: List<PropMount>
) {
    fun release() {
        val ids = IntArray(8)
        var n = 0
        if (bodyVbo != 0) ids[n++] = bodyVbo
        if (bodyIbo != 0) ids[n++] = bodyIbo
        if (gearVbo != 0) ids[n++] = gearVbo
        if (gearIbo != 0) ids[n++] = gearIbo
        if (emissiveVbo != 0) ids[n++] = emissiveVbo
        if (emissiveIbo != 0) ids[n++] = emissiveIbo
        if (propVbo != 0) ids[n++] = propVbo
        if (propIbo != 0) ids[n++] = propIbo
        if (n > 0) {
            GLES20.glDeleteBuffers(n, ids, 0)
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
            bodyVbo = bV, bodyIbo = bI, bodyIndexCount = cpu.bodyMesh.indexCount,
            gearVbo = gV, gearIbo = gI, gearIndexCount = cpu.gearMesh.indexCount,
            emissiveVbo = eV, emissiveIbo = eI, emissiveIndexCount = cpu.emissiveMesh.indexCount,
            propVbo = pV, propIbo = pI, propIndexCount = pCount,
            propMounts = cpu.propMounts
        )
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
        GLES20.glDisable(GLES20.GL_CULL_FACE) // double-sided wings/fins look crisp from any camera angle
        GLES20.glUniform1f(wp.uAlpha, alpha)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)

        Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
        drawVbo(wp, gpuModel.bodyVbo, gpuModel.bodyIbo, gpuModel.bodyIndexCount)

        if (gearDeployFraction > 0.08f && gpuModel.gearIndexCount > 0) {
            if (gearDeployFraction < 0.98f) {
                System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
                Matrix.scaleM(subModelMatrix, 0, 1f, gearDeployFraction, gearDeployFraction)
                Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            }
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

        if (gpuModel.propIndexCount > 0) {
            for (i in gpuModel.propMounts.indices) {
                val mount = gpuModel.propMounts[i]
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
