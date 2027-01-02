package com.example.engine.flight

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.AircraftMeshBuilder
import com.example.engine.gl.AircraftSceneDrawer
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.GlShaders
import com.example.engine.gl.GpuAircraftModel
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.ParticlePool3D
import com.example.engine.gl.ParticleProgram
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.QualitySettings
import com.example.engine.gl.SkyProgram
import com.example.engine.gl.WorldProgram
import com.example.model.Aircraft
import com.example.model.FlightCourse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max

private class FlightGpuMesh(
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
) {
    fun release() {
        val ids = intArrayOf(vbo, ibo)
        GLES20.glDeleteBuffers(2, ids, 0)
    }
}

/**
 * Hardware OpenGL ES 2.0 3D renderer for Solo Flight mode.
 * Draws dynamic atmospheric sky dome, world runway/canyon/island terrain,
 * highlighted sequential sky gates, the 1 active aircraft mesh via AircraftSceneDrawer,
 * and wingtip/exhaust/touchdown particle effects.
 */
class FlightGlRenderer(
    private val course: FlightCourse,
    private val worldData: CpuFlightWorld,
    private val aircraft: Aircraft,
    private val tripleBuffer: FlightTripleBuffer,
    private val diagnostics: PerformanceDiagnostics? = null,
    private val qualityManager: AdaptiveQualityManager? = null,
    @Suppress("unused") private val context: Context? = null,
    private val onRenderFinished: (() -> Unit)? = null
) : GLSurfaceView.Renderer {

    private val localSnapshot = FlightRenderSnapshot()
    private val particles = ParticlePool3D(140)
    private val aircraftDrawer = AircraftSceneDrawer()

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val invViewProjMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private var worldProg: WorldProgram? = null
    private var skyProg: SkyProgram? = null
    private var particleProg: ParticleProgram? = null
    private var whiteTexId = 0
    private var particleTexId = 0
    private var skyQuadVbo = 0

    private var worldGpu: FlightGpuMesh? = null
    private var ringGpu: FlightGpuMesh? = null
    private var aircraftGpu: GpuAircraftModel? = null

    private var aspectRatio = 1.77f
    private var lastFrameNanos = 0L
    private var lastSimRunTime = -1f
    private var particleAccum = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(course.fogColor.red, course.fogColor.green, course.fogColor.blue, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        GLES20.glFrontFace(GLES20.GL_CCW)

        worldProg = GlShaders.createWorldProgram()
        skyProg = GlShaders.createSkyProgram()
        particleProg = GlShaders.createParticleProgram()

        whiteTexId = createWhiteTexture()
        particleTexId = createSoftParticleTexture()

        val skyVerts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val skyBuf: FloatBuffer = ByteBuffer.allocateDirect(skyVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(skyVerts); position(0) }
        val bufIds = IntArray(1)
        GLES20.glGenBuffers(1, bufIds, 0)
        skyQuadVbo = bufIds[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, skyVerts.size * 4, skyBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        worldGpu = uploadMesh(worldData.worldMesh)
        ringGpu = uploadMesh(worldData.ringMesh)
        // Strictly 1 aircraft model uploaded at a time
        aircraftGpu = context?.let { AircraftMeshBuilder.uploadToGpuFromGlb(it, aircraft) }
        if (aircraftGpu == null) {
            android.util.Log.e("ApexAircraft", "GLB load failed for ${aircraft.id}; using procedural fallback")
            aircraftGpu = AircraftMeshBuilder.uploadToGpu(aircraft)
        }

        lastFrameNanos = System.nanoTime()
        lastSimRunTime = -1f
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        aspectRatio = w.toFloat() / h.toFloat()
        GLES20.glViewport(0, 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val renderDt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNanos = now

        try {
            val frame = tripleBuffer.acquireReadSlot()
            localSnapshot.interpolateFrom(frame.prev, frame.curr, frame.alpha)

            val simAdvanced = lastSimRunTime < 0f || abs(localSnapshot.runTime - lastSimRunTime) > 1e-5f
            if (simAdvanced) {
                lastSimRunTime = localSnapshot.runTime
                particles.update(renderDt)
            }

            val quality = qualityManager?.currentSettings ?: QualitySettings.FOR_BALANCED
            val farPlane = if (quality.maxChunkDrawDistMeters > 400f) 11500f else 8500f

            Matrix.perspectiveM(projMatrix, 0, localSnapshot.camFovDeg.coerceIn(48f, 82f), aspectRatio, 0.5f, farPlane)
            Matrix.setLookAtM(
                viewMatrix, 0,
                localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ,
                localSnapshot.camTargetX, localSnapshot.camTargetY, localSnapshot.camTargetZ,
                localSnapshot.camUpX, localSnapshot.camUpY, localSnapshot.camUpZ
            )
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
            Matrix.invertM(invViewProjMatrix, 0, viewProjMatrix, 0)

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            drawSkyDome()

            val wp = worldProg ?: return
            GLES20.glUseProgram(wp.programId)
            GLES20.glUniform3f(wp.uCameraPos, localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ)
            GLES20.glUniform3f(wp.uSunDir, 0.52f, 0.68f, -0.45f)
            GLES20.glUniform3f(wp.uSunColor, 1.08f, 1.04f, 0.96f)
            GLES20.glUniform3f(wp.uSkyAmbient, 0.45f, 0.54f, 0.68f)
            GLES20.glUniform3f(wp.uGroundAmbient, 0.22f, 0.24f, 0.22f)
            GLES20.glUniform3f(wp.uFogColor, course.fogColor.red, course.fogColor.green, course.fogColor.blue)
            GLES20.glUniform1f(wp.uFogDensity, 0.00018f)
            GLES20.glUniform1f(wp.uWetness, 0.12f)
            GLES20.glUniform1f(wp.uAlpha, 1.0f)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
            GLES20.glUniform1f(wp.uLightningFlash, 0f)
            GLES20.glUniform1f(wp.uSpecularScale, quality.specularScale)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, whiteTexId)
            GLES20.glUniform1i(wp.uTexture, 0)

            // 1. Draw Runway, Terrain, ATC Tower & Canyon
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, identityMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, viewProjMatrix, 0)
            worldGpu?.let { drawVbo(wp, it) }

            // 2. Draw Upcoming Sky Gates / Pylon Rings
            val rGpu = ringGpu
            if (rGpu != null) {
                GLES20.glDisable(GLES20.GL_CULL_FACE)
                val activeIdx = localSnapshot.activeGateIndex
                val maxDrawIdx = (activeIdx + 5).coerceAtMost(worldData.gates.size - 1)
                for (i in activeIdx..maxDrawIdx) {
                    val g = worldData.gates[i]
                    val isCurrent = i == activeIdx
                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(modelMatrix, 0, g.x, g.y, g.z)
                    val pulse = if (isCurrent) 1.0f + 0.06f * kotlin.math.sin(localSnapshot.runTime * 5.2f) else 0.92f
                    val s = g.radiusM * pulse
                    Matrix.scaleM(modelMatrix, 0, s, s, s)
                    Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)
                    GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, modelMatrix, 0)
                    GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
                    GLES20.glUniform1f(wp.uEmissionScale, if (isCurrent) 2.1f else 0.85f)
                    GLES20.glUniform1f(wp.uAlpha, if (isCurrent) 1.0f else 0.65f)
                    drawVbo(wp, rGpu)
                }
                GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
                GLES20.glUniform1f(wp.uAlpha, 1.0f)
                GLES20.glEnable(GLES20.GL_CULL_FACE)
            }

            // 3. Draw Active Player Aircraft from Orthonormal Basis
            val airGpu = aircraftGpu
            if (airGpu != null && !localSnapshot.isCrashed) {
                setMatrixFromBasis(
                    out = modelMatrix,
                    wx = localSnapshot.posX, wy = localSnapshot.posY, wz = localSnapshot.posZ,
                    rx = localSnapshot.rightX, ry = localSnapshot.rightY, rz = localSnapshot.rightZ,
                    ux = localSnapshot.upX, uy = localSnapshot.upY, uz = localSnapshot.upZ,
                    fx = localSnapshot.fwdX, fy = localSnapshot.fwdY, fz = localSnapshot.fwdZ
                )
                aircraftDrawer.draw(
                    wp = wp,
                    gpuModel = airGpu,
                    baseModelMatrix = modelMatrix,
                    viewProjMatrix = viewProjMatrix,
                    propSpinDeg = localSnapshot.propSpinDeg,
                    gearDeployFraction = localSnapshot.gearDeployFraction,
                    emissionBoost = if (localSnapshot.isBoostActive || localSnapshot.throttle > 0.92f) 2.5f else 1.35f,
                    alpha = 1.0f
                )
            }

            // 4. Wingtip contrails / Jet wake particles
            particles.beginFrame()
            if (simAdvanced && !localSnapshot.isCrashed && localSnapshot.airspeedKmh > 140f) {
                particleAccum += renderDt
                if (particleAccum >= 0.045f) {
                    particleAccum = 0f
                    val cap = quality.maxActiveParticles.coerceAtMost(120)
                    val halfWing = aircraft.wingspanM * 0.46f
                    val wx = localSnapshot.posX
                    val wy = localSnapshot.posY
                    val wz = localSnapshot.posZ
                    particles.spawn(
                        wx + localSnapshot.rightX * halfWing,
                        wy + localSnapshot.rightY * halfWing,
                        wz + localSnapshot.rightZ * halfWing,
                        0f, 0.2f, 0f,
                        0.42f, 0.48f,
                        0.92f, 0.96f, 1.0f, 0.42f,
                        activeCap = cap
                    )
                    particles.spawn(
                        wx - localSnapshot.rightX * halfWing,
                        wy - localSnapshot.rightY * halfWing,
                        wz - localSnapshot.rightZ * halfWing,
                        0f, 0.2f, 0f,
                        0.42f, 0.48f,
                        0.92f, 0.96f, 1.0f, 0.42f,
                        activeCap = cap
                    )
                }
            }
            particles.appendActiveParticles(localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ)
            drawParticles()

            diagnostics?.recordGlSubmit(System.nanoTime() - now)
        } finally {
            onRenderFinished?.invoke()
        }
    }

    private fun drawSkyDome() {
        val sp = skyProg ?: return
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(sp.programId)

        GLES20.glUniformMatrix4fv(sp.uInvViewProj, 1, false, invViewProjMatrix, 0)
        GLES20.glUniform3f(sp.uSkyTop, course.skyTopColor.red, course.skyTopColor.green, course.skyTopColor.blue)
        GLES20.glUniform3f(sp.uSkyBottom, course.skyBottomColor.red, course.skyBottomColor.green, course.skyBottomColor.blue)
        GLES20.glUniform3f(sp.uSunDir, 0.52f, 0.45f, -0.45f)
        GLES20.glUniform3f(sp.uSunColor, 1.0f, 0.94f, 0.82f)
        GLES20.glUniform1f(sp.uTime, localSnapshot.runTime)
        GLES20.glUniform1f(sp.uNightStars, 0f)
        GLES20.glUniform1f(sp.uAurora, 0f)
        GLES20.glUniform1f(sp.uRetroSun, 0f)
        GLES20.glUniform1f(sp.uLightningFlash, 0f)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES20.glEnableVertexAttribArray(sp.aPosition)
        GLES20.glVertexAttribPointer(sp.aPosition, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(sp.aPosition)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
    }

    private fun drawParticles() {
        if (particles.queuedIndexCount <= 0) return
        val pp = particleProg ?: return
        particles.uploadToBuffer()

        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)

        GLES20.glUseProgram(pp.programId)
        GLES20.glUniformMatrix4fv(pp.uViewProj, 1, false, viewProjMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, particleTexId)
        GLES20.glUniform1i(pp.uTexture, 0)

        val vb = particles.vertexBuffer
        val stride = 9 * 4
        vb.position(0)
        GLES20.glEnableVertexAttribArray(pp.aPosition)
        GLES20.glVertexAttribPointer(pp.aPosition, 3, GLES20.GL_FLOAT, false, stride, vb)
        vb.position(3)
        GLES20.glEnableVertexAttribArray(pp.aTexCoord)
        GLES20.glVertexAttribPointer(pp.aTexCoord, 2, GLES20.GL_FLOAT, false, stride, vb)
        vb.position(5)
        GLES20.glEnableVertexAttribArray(pp.aColor)
        GLES20.glVertexAttribPointer(pp.aColor, 4, GLES20.GL_FLOAT, false, stride, vb)

        particles.indexBuffer.position(0)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, particles.queuedIndexCount, GLES20.GL_UNSIGNED_SHORT, particles.indexBuffer)

        GLES20.glDisableVertexAttribArray(pp.aPosition)
        GLES20.glDisableVertexAttribArray(pp.aTexCoord)
        GLES20.glDisableVertexAttribArray(pp.aColor)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawVbo(wp: WorldProgram, mesh: FlightGpuMesh) {
        if (mesh.indexCount <= 0) return
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh.vbo)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.ibo)
        val stride = MeshBuilder.BYTES_PER_VERTEX
        GLES20.glEnableVertexAttribArray(wp.aPosition)
        GLES20.glVertexAttribPointer(wp.aPosition, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(wp.aNormal)
        GLES20.glVertexAttribPointer(wp.aNormal, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)
        GLES20.glEnableVertexAttribArray(wp.aTexCoord)
        GLES20.glVertexAttribPointer(wp.aTexCoord, 2, GLES20.GL_FLOAT, false, stride, 6 * 4)
        GLES20.glEnableVertexAttribArray(wp.aColor)
        GLES20.glVertexAttribPointer(wp.aColor, 4, GLES20.GL_FLOAT, false, stride, 8 * 4)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indexCount, GLES20.GL_UNSIGNED_SHORT, 0)
        GLES20.glDisableVertexAttribArray(wp.aPosition)
        GLES20.glDisableVertexAttribArray(wp.aNormal)
        GLES20.glDisableVertexAttribArray(wp.aTexCoord)
        GLES20.glDisableVertexAttribArray(wp.aColor)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun uploadMesh(cpu: CpuMeshData): FlightGpuMesh {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cpu.vertices.size * 4, cpu.toVertexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cpu.indices.size * 2, cpu.toIndexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        return FlightGpuMesh(ids[0], ids[1], cpu.indexCount)
    }

    private fun setMatrixFromBasis(
        out: FloatArray,
        wx: Float, wy: Float, wz: Float,
        rx: Float, ry: Float, rz: Float,
        ux: Float, uy: Float, uz: Float,
        fx: Float, fy: Float, fz: Float
    ) {
        // Standard OpenGL right-handed column-major basis (+X=left/basisRight, +Y=up, +Z=fwd, det=+1)
        out[0] = rx;  out[1] = ry;  out[2] = rz;  out[3] = 0f
        out[4] = ux;  out[5] = uy;  out[6] = uz;  out[7] = 0f
        out[8] = fx;  out[9] = fy;  out[10] = fz; out[11] = 0f
        out[12] = wx; out[13] = wy; out[14] = wz; out[15] = 1f
    }

    private fun createWhiteTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val bmp = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return ids[0]
    }

    private fun createSoftParticleTexture(): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val size = 32
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                size * 0.5f, size * 0.5f, size * 0.48f,
                intArrayOf(0xFFFFFFFF.toInt(), 0x88FFFFFF.toInt(), 0x00FFFFFF),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(size * 0.5f, size * 0.5f, size * 0.48f, paint)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return ids[0]
    }

    fun release() {
        worldGpu?.release(); worldGpu = null
        ringGpu?.release(); ringGpu = null
        aircraftGpu?.release(); aircraftGpu = null
        if (skyQuadVbo != 0) {
            GLES20.glDeleteBuffers(1, intArrayOf(skyQuadVbo), 0)
            skyQuadVbo = 0
        }
        val texIds = IntArray(2)
        var tCount = 0
        if (whiteTexId != 0) texIds[tCount++] = whiteTexId
        if (particleTexId != 0) texIds[tCount++] = particleTexId
        if (tCount > 0) GLES20.glDeleteTextures(tCount, texIds, 0)
        whiteTexId = 0; particleTexId = 0
        worldProg?.let { GLES20.glDeleteProgram(it.programId) }
        skyProg?.let { GLES20.glDeleteProgram(it.programId) }
        particleProg?.let { GLES20.glDeleteProgram(it.programId) }
        worldProg = null; skyProg = null; particleProg = null
    }
}
