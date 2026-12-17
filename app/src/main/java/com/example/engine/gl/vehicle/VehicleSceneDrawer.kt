package com.example.engine.gl.vehicle

import android.opengl.GLES20
import android.opengl.Matrix
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.WorldProgram
import com.example.engine.gl.gltf.GlbNodeBucket
import com.example.model.VehicleType
import kotlin.math.PI
import kotlin.math.abs

/**
 * Shared OpenGL ES 2.0 vehicle hierarchy drawer used identically by both
 * [com.example.engine.gl.Showroom3DViewport] and [com.example.engine.gl.RacingGlRenderer].
 *
 * Handles animated child node transforms with zero per-frame allocations:
 * - Chassis & body panels + texture binding
 * - Taillight / brake light dynamic emission flare
 * - Cars: 4-wheel spin + front wheel steering around hub pivots
 * - Bikes: 2-wheel spin + front fork steering + rider counter-lean / speed tuck
 */
class VehicleSceneDrawer {

    private val subModelMatrix = FloatArray(16)
    private val subMvpMatrix = FloatArray(16)

    private var lastBoundTexId: Int = -1

    fun draw(
        wp: WorldProgram,
        gpuModel: GpuVehicleModel,
        baseModelMatrix: FloatArray,
        viewProjMatrix: FloatArray,
        steerInput: Float,
        rollDeg: Float,
        wheelSpinRad: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        alpha: Float = 1.0f,
        showroomLightsBoost: Float? = null
    ) {
        lastBoundTexId = -1
        GLES20.glUniform1f(wp.uAlpha, alpha)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glUniform1i(wp.uTexture, 0)

        // 1. Chassis & Body Shell
        Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, baseModelMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
        drawBatches(wp, gpuModel.bodyBatches)

        // 2. Brake Lights / Taillight Bar Flare
        val brakeIntensity = showroomLightsBoost ?: when {
            isBraking -> 2.2f
            isNitro -> 1.5f
            else -> 0.75f
        }
        GLES20.glUniform1f(wp.uEmissionScale, brakeIntensity)
        drawBatches(wp, gpuModel.brakeBatches)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)

        val frontSteerDeg = -steerInput * 22f
        val spinDeg = (wheelSpinRad * 180f / PI.toFloat()) % 360f

        // 3. Articulated Bike Front Fork Assembly
        if (gpuModel.frontForkBatches.isNotEmpty()) {
            System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
            Matrix.translateM(subModelMatrix, 0, 0f, gpuModel.frontForkPivotY, gpuModel.frontForkPivotZ)
            if (abs(frontSteerDeg) > 0.25f) {
                Matrix.rotateM(subModelMatrix, 0, frontSteerDeg, 0f, 1f, 0f)
            }
            Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            drawBatches(wp, gpuModel.frontForkBatches)
        }

        // 4. Articulated Bike Rider (subtle counter-lean / hang-off into corners)
        if (gpuModel.riderBatches.isNotEmpty()) {
            System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
            Matrix.translateM(subModelMatrix, 0, 0f, gpuModel.riderPivotY, gpuModel.riderPivotZ)
            val extraRiderLean = (rollDeg * 0.28f).coerceIn(-12f, 12f)
            if (abs(extraRiderLean) > 0.2f) {
                Matrix.rotateM(subModelMatrix, 0, extraRiderLean, 0f, 0f, 1f)
            }
            Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            drawBatches(wp, gpuModel.riderBatches)
        }

        // 5. Spinning & Steering Wheels
        val wheels = gpuModel.wheelBatches
        val mounts = gpuModel.wheelMounts
        for (i in wheels.indices) {
            val w = wheels[i]
            val mount = mounts.getOrNull(i)
            val isFront = mount?.isFront ?: (
                w.bucket == GlbNodeBucket.WHEEL_FL ||
                    w.bucket == GlbNodeBucket.WHEEL_FR ||
                    w.bucket == GlbNodeBucket.WHEEL_F
                )

            System.arraycopy(baseModelMatrix, 0, subModelMatrix, 0, 16)
            Matrix.translateM(subModelMatrix, 0, w.pivotX, w.pivotY, w.pivotZ)

            if (isFront && abs(frontSteerDeg) > 0.4f) {
                val steerPivotWeight = if (gpuModel.vehicleType == VehicleType.BIKE) 0.72f else 1.0f
                Matrix.rotateM(subModelMatrix, 0, frontSteerDeg * steerPivotWeight, 0f, 1f, 0f)
            }
            Matrix.rotateM(subModelMatrix, 0, spinDeg, 1f, 0f, 0f)

            val wScale = mount?.widthScale ?: 1f
            val rScale = mount?.radiusScale ?: 1f
            if (wScale != 1f || rScale != 1f) {
                Matrix.scaleM(subModelMatrix, 0, wScale, rScale, rScale)
            }

            Matrix.multiplyMM(subMvpMatrix, 0, viewProjMatrix, 0, subModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, subModelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, subMvpMatrix, 0)
            drawSingleBatch(wp, w)
        }

        GLES20.glUniform1f(wp.uAlpha, 1.0f)
    }

    private fun drawBatches(wp: WorldProgram, batches: List<GpuVehicleBatch>) {
        for (i in batches.indices) {
            drawSingleBatch(wp, batches[i])
        }
    }

    private fun drawSingleBatch(wp: WorldProgram, batch: GpuVehicleBatch) {
        if (batch.indexCount <= 0 || batch.vboId == 0 || batch.iboId == 0) return
        if (lastBoundTexId != batch.textureId) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, batch.textureId)
            lastBoundTexId = batch.textureId
        }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, batch.vboId)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, batch.iboId)

        val stride = MeshBuilder.BYTES_PER_VERTEX
        GLES20.glEnableVertexAttribArray(wp.aPosition)
        GLES20.glVertexAttribPointer(wp.aPosition, 3, GLES20.GL_FLOAT, false, stride, 0)

        GLES20.glEnableVertexAttribArray(wp.aNormal)
        GLES20.glVertexAttribPointer(wp.aNormal, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)

        GLES20.glEnableVertexAttribArray(wp.aTexCoord)
        GLES20.glVertexAttribPointer(wp.aTexCoord, 2, GLES20.GL_FLOAT, false, stride, 6 * 4)

        GLES20.glEnableVertexAttribArray(wp.aColor)
        GLES20.glVertexAttribPointer(wp.aColor, 4, GLES20.GL_FLOAT, false, stride, 8 * 4)

        GLES20.glDrawElements(GLES20.GL_TRIANGLES, batch.indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glDisableVertexAttribArray(wp.aPosition)
        GLES20.glDisableVertexAttribArray(wp.aNormal)
        GLES20.glDisableVertexAttribArray(wp.aTexCoord)
        GLES20.glDisableVertexAttribArray(wp.aColor)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }
}
