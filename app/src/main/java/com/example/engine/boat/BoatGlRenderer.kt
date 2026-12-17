package com.example.engine.boat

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
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.GlShaders
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.OceanProgram
import com.example.engine.gl.ParticlePool3D
import com.example.engine.gl.ParticleProgram
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.QualitySettings
import com.example.engine.gl.SkyProgram
import com.example.engine.gl.WorldProgram
import com.example.model.Boat
import com.example.model.BoatCatalog
import com.example.model.BoatCourse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

private class BoatGpuMesh(
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int
) {
    fun release() {
        if (vbo != 0 || ibo != 0) {
            GLES20.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
        }
    }
}

/**
 * Lightweight OpenGL ES 2.0 3D Boat Racing Renderer:
 *  - Atmospheric sky dome + horizon fog
 *  - GPU-displaced ocean grid centered & snapped around boat (zero swimming, zero per-frame mesh rebuilds)
 *  - Static islands, sea stacks, harbour docks & bridges
 *  - Wave-bobbing port/starboard buoys + pulsing active checkpoint beacon
 *  - Player + 3 AI rival boats via BoatSceneDrawer
 *  - Pooled 3D wake trails, bow spray, nitro mist & splashdown bursts
 */
class BoatGlRenderer(
    private val course: BoatCourse,
    private val worldData: CpuBoatWorld,
    private val playerBoat: Boat,
    private val tripleBuffer: BoatTripleBuffer,
    private val diagnostics: PerformanceDiagnostics? = null,
    private val qualityManager: AdaptiveQualityManager? = null,
    @Suppress("unused") private val context: Context? = null,
    private val onRenderFinished: (() -> Unit)? = null
) : GLSurfaceView.Renderer {

    private val waveField = OceanWaveField(course.waveConfig)
    private val localSnapshot = BoatRenderSnapshot()
    private val particles = ParticlePool3D(180)
    private val boatDrawer = BoatSceneDrawer()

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
    private var oceanProg: OceanProgram? = null

    private var whiteTexId = 0
    private var particleTexId = 0
    private var skyQuadVbo = 0
    private var oceanVbo = 0
    private var oceanIbo = 0
    private var oceanIndexCount = 0

    private var worldGpu: BoatGpuMesh? = null
    private var portBuoyGpu: BoatGpuMesh? = null
    private var starBuoyGpu: BoatGpuMesh? = null
    private var activeGateGpu: BoatGpuMesh? = null

    private val boatGpuCache = HashMap<String, GpuBoatModel>()

    private var aspectRatio = 1.77f
    private var lastFrameNanos = 0L
    private var lastSimTime = -1f
    private var wakeAccumSec = 0f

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
        oceanProg = GlShaders.createOceanProgram()

        whiteTexId = createWhiteTexture()
        particleTexId = createSoftParticleTexture()

        val skyVerts = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        val skyBuf: FloatBuffer = ByteBuffer.allocateDirect(skyVerts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(skyVerts); position(0) }
        val skyIds = IntArray(1)
        GLES20.glGenBuffers(1, skyIds, 0)
        skyQuadVbo = skyIds[0]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, skyVerts.size * 4, skyBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        uploadOceanGridMesh()

        worldGpu = uploadMesh(worldData.staticWorldMesh)
        portBuoyGpu = uploadMesh(worldData.portBuoyMesh)
        starBuoyGpu = uploadMesh(worldData.starboardBuoyMesh)
        activeGateGpu = uploadMesh(worldData.activeGateMesh)

        // Upload one hero hull for the player plus compact LOD1 silhouettes for every rival.
        boatGpuCache.clear()
        boatGpuCache["${playerBoat.id}:0"] = BoatMeshBuilder.uploadToGpu(playerBoat, com.example.engine.gl.vehicle.VehicleLod.LOD0)
        for (b in BoatCatalog.boats) {
            boatGpuCache["${b.id}:1"] = BoatMeshBuilder.uploadToGpu(b, com.example.engine.gl.vehicle.VehicleLod.LOD1)
        }

        lastFrameNanos = System.nanoTime()
        lastSimTime = -1f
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

            val simAdvanced = lastSimTime < 0f || abs(localSnapshot.simTimeSec - lastSimTime) > 1e-5f
            if (simAdvanced) {
                lastSimTime = localSnapshot.simTimeSec
                particles.update(renderDt)
            }

            val quality = qualityManager?.currentSettings ?: QualitySettings.FOR_BALANCED
            val farPlane = if (quality.maxChunkDrawDistMeters > 400f) 2400f else 1800f

            Matrix.perspectiveM(projMatrix, 0, localSnapshot.camFovDeg.coerceIn(50f, 80f), aspectRatio, 0.4f, farPlane)
            Matrix.setLookAtM(
                viewMatrix, 0,
                localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ,
                localSnapshot.camTargetX, localSnapshot.camTargetY, localSnapshot.camTargetZ,
                0f, 1f, 0f
            )
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
            Matrix.invertM(invViewProjMatrix, 0, viewProjMatrix, 0)

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            drawSkyDome()
            drawOceanSurface()
            drawWorldAndBoats(quality, simAdvanced, renderDt)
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
        GLES20.glUniform3f(sp.uSunDir, 0.48f, 0.44f, 0.62f)
        GLES20.glUniform3f(sp.uSunColor, 1.06f, 0.98f, 0.86f)
        GLES20.glUniform1f(sp.uTime, localSnapshot.simTimeSec)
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

    private fun drawOceanSurface() {
        val op = oceanProg ?: return
        if (oceanVbo == 0 || oceanIbo == 0 || oceanIndexCount <= 0) return

        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(op.programId)

        val snapStep = OCEAN_CELL_STEP
        val originX = floor(localSnapshot.player.x / snapStep) * snapStep
        val originZ = floor(localSnapshot.player.z / snapStep) * snapStep
        val wc = course.waveConfig

        GLES20.glUniformMatrix4fv(op.uViewProj, 1, false, viewProjMatrix, 0)
        GLES20.glUniform2f(op.uGridOrigin, originX, originZ)
        GLES20.glUniform3f(op.uCameraPos, localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ)
        GLES20.glUniform3f(op.uSunDir, 0.48f, 0.56f, 0.62f)
        GLES20.glUniform3f(op.uSunColor, 1.12f, 1.04f, 0.90f)
        GLES20.glUniform3f(op.uSkyHorizon, course.skyBottomColor.red, course.skyBottomColor.green, course.skyBottomColor.blue)
        GLES20.glUniform3f(op.uDeepColor, course.deepWaterColor.red, course.deepWaterColor.green, course.deepWaterColor.blue)
        GLES20.glUniform3f(op.uShallowColor, course.shallowWaterColor.red, course.shallowWaterColor.green, course.shallowWaterColor.blue)
        GLES20.glUniform3f(op.uFogColor, course.fogColor.red, course.fogColor.green, course.fogColor.blue)
        GLES20.glUniform1f(op.uTime, localSnapshot.simTimeSec)
        GLES20.glUniform4f(op.uWave1, wc.amp1, wc.freq1X, wc.freq1Z, wc.speed1)
        GLES20.glUniform4f(op.uWave2, wc.amp2, wc.freq2X, wc.freq2Z, wc.speed2)
        GLES20.glUniform4f(op.uWave3, wc.amp3, wc.freq3X, wc.freq3Z, wc.speed3)
        GLES20.glUniform1f(op.uFoamThreshold, wc.foamThreshold)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, oceanVbo)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, oceanIbo)
        GLES20.glEnableVertexAttribArray(op.aPosition)
        GLES20.glVertexAttribPointer(op.aPosition, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, oceanIndexCount, GLES20.GL_UNSIGNED_SHORT, 0)
        GLES20.glDisableVertexAttribArray(op.aPosition)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        GLES20.glEnable(GLES20.GL_CULL_FACE)
    }

    private fun drawWorldAndBoats(quality: QualitySettings, simAdvanced: Boolean, renderDt: Float) {
        val wp = worldProg ?: return
        GLES20.glUseProgram(wp.programId)
        GLES20.glUniform3f(wp.uCameraPos, localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ)
        GLES20.glUniform3f(wp.uSunDir, 0.48f, 0.68f, 0.56f)
        GLES20.glUniform3f(wp.uSunColor, 1.10f, 1.04f, 0.94f)
        GLES20.glUniform3f(wp.uSkyAmbient, 0.44f, 0.54f, 0.66f)
        GLES20.glUniform3f(wp.uGroundAmbient, 0.16f, 0.24f, 0.30f)
        GLES20.glUniform3f(wp.uFogColor, course.fogColor.red, course.fogColor.green, course.fogColor.blue)
        GLES20.glUniform1f(wp.uFogDensity, 0.00058f)
        GLES20.glUniform1f(wp.uWetness, 0.48f)
        GLES20.glUniform1f(wp.uAlpha, 1.0f)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        GLES20.glUniform1f(wp.uLightningFlash, 0f)
        GLES20.glUniform1f(wp.uSpecularScale, quality.specularScale)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, whiteTexId)
        GLES20.glUniform1i(wp.uTexture, 0)

        // 1. Static islands, sea stacks, docks & bridges
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, identityMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, viewProjMatrix, 0)
        worldGpu?.let { drawVbo(wp, it) }

        // 2. Wave-bobbing channel marker buoys within 580m
        val pBuoy = portBuoyGpu
        val sBuoy = starBuoyGpu
        if (pBuoy != null && sBuoy != null) {
            val maxDistSq = 580f * 580f
            for (i in worldData.channelBuoys.indices) {
                val b = worldData.channelBuoys[i]
                val dx = b.x - localSnapshot.camPosX
                val dz = b.z - localSnapshot.camPosZ
                if (dx * dx + dz * dz > maxDistSq) continue
                val waterY = waveField.sampleHeight(b.x, b.z, localSnapshot.simTimeSec)
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, b.x, waterY, b.z)
                Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
                drawVbo(wp, if (b.isPort) pBuoy else sBuoy)
            }
        }

        // 3. Active Checkpoint Gate Pulsing Beacon
        val gateMesh = activeGateGpu
        val activeWpIdx = localSnapshot.activeWaypointIndex.coerceIn(0, course.waypoints.lastIndex)
        if (gateMesh != null) {
            val activeWp = course.waypoints[activeWpIdx]
            val nextWp = course.waypoints[(activeWpIdx + 1) % course.waypoints.size]
            val gateHeadingDeg = atan2(nextWp.x - activeWp.x, nextWp.z - activeWp.z) * (180.0 / PI).toFloat()
            val waterY = waveField.sampleHeight(activeWp.x, activeWp.z, localSnapshot.simTimeSec)
            val pulse = 1.0f + 0.05f * sin(localSnapshot.simTimeSec * 5.0f)

            GLES20.glDisable(GLES20.GL_CULL_FACE)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, activeWp.x, waterY, activeWp.z)
            Matrix.rotateM(modelMatrix, 0, gateHeadingDeg, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, activeWp.gateRadiusM * 0.85f * pulse, 15f * pulse, 3f)
            Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
            GLES20.glUniform1f(wp.uEmissionScale, 1.9f)
            drawVbo(wp, gateMesh)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
        }

        // 4. Player Boat & 3 AI Rival Boats
        drawBoatPose(localSnapshot.player, playerBoat.id, isBoosting = localSnapshot.isBoostActive, wp = wp, isPlayer = true)
        for (i in 0 until localSnapshot.rivalCount) {
            val rp = localSnapshot.rivals[i]
            drawBoatPose(rp, rp.boatId, isBoosting = false, wp = wp, isPlayer = false)
        }

        // 5. Wake trails, bow spray, nitro mist & splashdown bursts
        particles.beginFrame()
        if (simAdvanced) {
            val maxCap = quality.maxActiveParticles.coerceAtMost(160)
            if (localSnapshot.justSplashedDown) {
                emitSplashdownBurst(localSnapshot.player, localSnapshot.splashIntensity, maxCap)
            }
            wakeAccumSec += renderDt
            if (wakeAccumSec >= 0.036f) {
                wakeAccumSec = 0f
                if (localSnapshot.player.wakeStrength > 0.08f) {
                    emitBoatWakeParticles(localSnapshot.player, localSnapshot.isBoostActive, maxCap)
                }
                for (i in 0 until localSnapshot.rivalCount) {
                    val rp = localSnapshot.rivals[i]
                    if (rp.speedMs > 8f) {
                        emitBoatWakeParticles(rp, isBoosting = false, maxCap = maxCap)
                    }
                }
            }
        }
        particles.appendActiveParticles(localSnapshot.camPosX, localSnapshot.camPosY, localSnapshot.camPosZ)
    }

    private fun drawBoatPose(
        pose: BoatPoseSnapshot,
        boatId: String,
        isBoosting: Boolean,
        wp: WorldProgram,
        isPlayer: Boolean
    ) {
        val model = boatGpuCache["$boatId:${if (isPlayer) 0 else 1}"]
            ?: boatGpuCache["${playerBoat.id}:0"]
            ?: return
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, pose.x, pose.y, pose.z)
        Matrix.rotateM(modelMatrix, 0, pose.headingDeg, 0f, 1f, 0f)
        // Positive pitchDeg = bow UP -> rotate -pitchDeg around +X in right-handed OpenGL
        Matrix.rotateM(modelMatrix, 0, -pose.pitchDeg, 1f, 0f, 0f)
        // Positive rollDeg = starboard down (right turn inward bank) -> rotate +rollDeg around +Z
        Matrix.rotateM(modelMatrix, 0, pose.rollDeg, 0f, 0f, 1f)

        boatDrawer.draw(
            wp = wp,
            gpuModel = model,
            baseModelMatrix = modelMatrix,
            viewProjMatrix = viewProjMatrix,
            rudderAngle = pose.rudderAngle,
            isBoosting = isBoosting,
            alpha = 1.0f
        )
    }

    private fun emitBoatWakeParticles(pose: BoatPoseSnapshot, isBoosting: Boolean, maxCap: Int) {
        val rad = pose.headingDeg * (PI.toFloat() / 180f)
        val fx = sin(rad); val fz = cos(rad)
        val rx = -cos(rad); val rz = sin(rad)
        val sternX = pose.x - fx * 3.8f
        val sternZ = pose.z - fz * 3.8f
        val strength = pose.wakeStrength.coerceIn(0.15f, 1.3f)

        // Stern prop wash foam
        particles.spawn(
            x = sternX,
            y = pose.y + 0.15f,
            z = sternZ,
            velX = -fx * 3.5f,
            velY = 1.2f * strength,
            velZ = -fz * 3.5f,
            lifetime = 0.65f,
            radius = 0.65f + strength * 0.55f,
            r = if (isBoosting) 0.55f else 0.90f,
            g = if (isBoosting) 0.95f else 0.97f,
            b = 1.0f,
            a = 0.72f,
            activeCap = maxCap
        )

        // V-wake port/starboard side spray
        if (pose.speedMs > 12f) {
            val midX = pose.x + fx * 0.5f
            val midZ = pose.z + fz * 0.5f
            particles.spawn(
                x = midX + rx * 1.3f,
                y = pose.y + 0.10f,
                z = midZ + rz * 1.3f,
                velX = rx * 3.2f,
                velY = 1.6f * strength,
                velZ = rz * 3.2f,
                lifetime = 0.52f,
                radius = 0.45f * strength,
                r = 0.92f, g = 0.98f, b = 1.0f, a = 0.62f,
                activeCap = maxCap
            )
            particles.spawn(
                x = midX - rx * 1.3f,
                y = pose.y + 0.10f,
                z = midZ - rz * 1.3f,
                velX = -rx * 3.2f,
                velY = 1.6f * strength,
                velZ = -rz * 3.2f,
                lifetime = 0.52f,
                radius = 0.45f * strength,
                r = 0.92f, g = 0.98f, b = 1.0f, a = 0.62f,
                activeCap = maxCap
            )
        }
    }

    private fun emitSplashdownBurst(pose: BoatPoseSnapshot, intensity: Float, maxCap: Int) {
        val burstCount = (6 + (intensity * 10f).toInt()).coerceIn(6, 16)
        val step = (2.0 * PI / burstCount).toFloat()
        for (k in 0 until burstCount) {
            val a = k * step
            val sp = (3.5f + intensity * 5.0f)
            particles.spawn(
                x = pose.x + cos(a) * 1.6f,
                y = pose.y + 0.25f,
                z = pose.z + sin(a) * 1.6f,
                velX = cos(a) * sp,
                velY = 3.2f + intensity * 4.2f,
                velZ = sin(a) * sp,
                lifetime = 0.68f,
                radius = 0.72f + intensity * 0.5f,
                r = 0.94f, g = 0.98f, b = 1.0f, a = 0.85f,
                activeCap = maxCap
            )
        }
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

    private fun uploadOceanGridMesh() {
        // Uniform 64x64 grid ([-256..+256], step 8m) + 1 outer skirt ring extending out to +/-1400m
        val n = OCEAN_GRID_DIVS // 64
        val halfSpan = (n / 2) * OCEAN_CELL_STEP // 256m
        val outerSpan = 1400f
        val ringVertCount = (n + 1) * (n + 1)
        val totalVerts = ringVertCount + 8
        val verts = FloatArray(totalVerts * 2)
        var vo = 0
        for (iz in 0..n) {
            val z = -halfSpan + iz * OCEAN_CELL_STEP
            for (ix in 0..n) {
                val x = -halfSpan + ix * OCEAN_CELL_STEP
                verts[vo++] = x
                verts[vo++] = z
            }
        }
        // Outer apron 4 corners of inner + 4 corners of far horizon
        val outerPts = floatArrayOf(
            -halfSpan, -halfSpan,
            halfSpan, -halfSpan,
            halfSpan, halfSpan,
            -halfSpan, halfSpan,
            -outerSpan, -outerSpan,
            outerSpan, -outerSpan,
            outerSpan, outerSpan,
            -outerSpan, outerSpan
        )
        System.arraycopy(outerPts, 0, verts, vo, outerPts.size)

        val gridIndices = n * n * 6
        val outerIndices = 4 * 6
        oceanIndexCount = gridIndices + outerIndices
        val indices = ShortArray(oceanIndexCount)
        var io = 0
        val row = n + 1
        for (iz in 0 until n) {
            for (ix in 0 until n) {
                val i0 = iz * row + ix
                val i1 = i0 + 1
                val i2 = i0 + row
                val i3 = i2 + 1
                indices[io++] = i0.toShort(); indices[io++] = i2.toShort(); indices[io++] = i1.toShort()
                indices[io++] = i1.toShort(); indices[io++] = i2.toShort(); indices[io++] = i3.toShort()
            }
        }
        val b = ringVertCount
        for (edge in 0 until 4) {
            val next = (edge + 1) % 4
            val in0 = b + edge
            val in1 = b + next
            val out0 = b + 4 + edge
            val out1 = b + 4 + next
            indices[io++] = in0.toShort(); indices[io++] = out0.toShort(); indices[io++] = in1.toShort()
            indices[io++] = in1.toShort(); indices[io++] = out0.toShort(); indices[io++] = out1.toShort()
        }

        val vBuf: FloatBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(verts); position(0) }
        val iBuf: ShortBuffer = ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply { put(indices); position(0) }

        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        oceanVbo = ids[0]
        oceanIbo = ids[1]
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, oceanVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, verts.size * 4, vBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, oceanIbo)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, iBuf, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun drawVbo(wp: WorldProgram, mesh: BoatGpuMesh) {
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

    private fun uploadMesh(cpu: CpuMeshData): BoatGpuMesh {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cpu.vertices.size * 4, cpu.toVertexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cpu.indices.size * 2, cpu.toIndexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        return BoatGpuMesh(ids[0], ids[1], cpu.indexCount)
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
        portBuoyGpu?.release(); portBuoyGpu = null
        starBuoyGpu?.release(); starBuoyGpu = null
        activeGateGpu?.release(); activeGateGpu = null
        for (model in boatGpuCache.values) {
            model.release()
        }
        boatGpuCache.clear()
        if (oceanVbo != 0 || oceanIbo != 0) {
            GLES20.glDeleteBuffers(2, intArrayOf(oceanVbo, oceanIbo), 0)
            oceanVbo = 0; oceanIbo = 0
        }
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
        oceanProg?.let { GLES20.glDeleteProgram(it.programId) }
        worldProg = null; skyProg = null; particleProg = null; oceanProg = null
    }

    companion object {
        private const val OCEAN_GRID_DIVS = 64
        private const val OCEAN_CELL_STEP = 8.0f
    }
}
