package com.example.engine.stunt

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import com.example.engine.gl.AdaptiveQualityManager
import com.example.engine.gl.CpuMeshData
import com.example.engine.gl.FrustumCuller
import com.example.engine.gl.GlShaders
import com.example.engine.gl.GlTexturePack
import com.example.engine.gl.GlTextures
import com.example.engine.gl.MeshBuilder
import com.example.engine.gl.ParticlePool3D
import com.example.engine.gl.ParticleProgram
import com.example.engine.gl.PerformanceDiagnostics
import com.example.engine.gl.QualityProfile
import com.example.engine.gl.QualitySettings
import com.example.engine.gl.SkyProgram
import com.example.engine.gl.WorldProgram
import com.example.engine.gl.vehicle.VehicleGpuCache
import com.example.engine.gl.vehicle.VehicleLod
import com.example.engine.gl.vehicle.VehicleSceneDrawer
import com.example.model.SceneryType
import com.example.model.StuntCourse
import com.example.model.Vehicle
import com.example.model.VehicleType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max

private class StuntGpuMesh(
    val vboId: Int,
    val iboId: Int,
    val indexCount: Int
) {
    fun release() {
        val ids = intArrayOf(vboId, iboId)
        GLES20.glDeleteBuffers(ids.size, ids, 0)
    }
}

private class StuntGpuChunk(
    val deckGpu: StuntGpuMesh,
    val propsGpu: StuntGpuMesh,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val boundingRadius: Float
) {
    fun release() {
        deckGpu.release()
        propsGpu.release()
    }
}

/**
 * Dedicated OpenGL ES 2.0 3D renderer for Solo Stunt mode.
 * Reuses the existing GL shader pack, procedural textures, VehicleGpuCache,
 * VehicleSceneDrawer, and ParticlePool3D while rendering open-ended stunt geometry
 * (ramps, open chasm gaps, vertical loops, corkscrews) and full 3D chassis rotations.
 */
class StuntGlRenderer(
    private val course: StuntCourse,
    private val geometry: StuntCourseGeometry,
    private val playerVehicle: Vehicle,
    private val tripleBuffer: StuntTripleBuffer,
    private val diagnostics: PerformanceDiagnostics? = null,
    private val qualityManager: AdaptiveQualityManager? = null,
    context: Context? = null,
    private val onRenderFinished: (() -> Unit)? = null
) : GLSurfaceView.Renderer {

    private val visualTrack = course.toVisualTrackTemplate()
    private val localSnapshot = StuntRenderSnapshot()
    private val frustumCuller = FrustumCuller()
    private val particles = ParticlePool3D(180)
    private val sampleScratch = StuntSurfaceSample()
    private val obstaclePoseScratch = StuntObstaclePose()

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
    private var textures: GlTexturePack? = null
    private var skyQuadVbo: Int = 0
    private val vehicleCache = VehicleGpuCache(context?.applicationContext)
    private val vehicleDrawer = VehicleSceneDrawer()

    private var gpuChunks: List<StuntGpuChunk> = emptyList()
    private var obstacleBoxGpu: StuntGpuMesh? = null

    private var viewportWidth = 1
    private var viewportHeight = 1
    private var aspectRatio = 1.77f
    private var lastFrameNanos = 0L
    private var lastSimRunTime = -1f
    private var particleEmitAccum = 0f
    private var supportsEglPresentationTime = false
    private var surfaceReleased = false

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        surfaceReleased = false
        GLES20.glClearColor(
            course.fogColor.red,
            course.fogColor.green,
            course.fogColor.blue,
            1f
        )
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        GLES20.glFrontFace(GLES20.GL_CCW)

        worldProg = GlShaders.createWorldProgram()
        skyProg = GlShaders.createSkyProgram()
        particleProg = GlShaders.createParticleProgram()
        textures = GlTextures.createTrackTextures(visualTrack)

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

        val built = StuntTrackMeshBuilder.buildCourseGeometry(geometry, chunkCount = 10)
        val uploaded = ArrayList<StuntGpuChunk>(built.chunks.size)
        for (chunk in built.chunks) {
            uploaded.add(
                StuntGpuChunk(
                    deckGpu = uploadMesh(chunk.deckMesh),
                    propsGpu = uploadMesh(chunk.propsMesh),
                    centerX = chunk.centerX,
                    centerY = chunk.centerY,
                    centerZ = chunk.centerZ,
                    boundingRadius = chunk.boundingRadius
                )
            )
        }
        gpuChunks = uploaded
        obstacleBoxGpu = uploadMesh(buildObstacleBoxCpuMesh())

        vehicleCache.getOrLoad(playerVehicle, VehicleLod.LOD0)

        val glRendererName = try {
            GLES20.glGetString(GLES20.GL_RENDERER)
        } catch (_: Throwable) {
            null
        }
        qualityManager?.configureInitialFromHardware(glRendererName)
        diagnostics?.qualityProfileLabel = (qualityManager?.currentProfile ?: QualityProfile.BALANCED).name

        val initial = tripleBuffer.acquireReadSlot()
        localSnapshot.interpolateFrom(initial.prev, initial.curr, initial.alpha)

        supportsEglPresentationTime = try {
            val dpy = EGL14.eglGetCurrentDisplay()
            val exts = EGL14.eglQueryString(dpy, EGL14.EGL_EXTENSIONS) ?: ""
            exts.contains("EGL_ANDROID_presentation_time")
        } catch (_: Throwable) {
            false
        }

        lastFrameNanos = System.nanoTime()
        lastSimRunTime = -1f
        Log.d(TAG, "Stunt GL initialized: ${gpuChunks.size} chunks, vehicle=${playerVehicle.id}")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportWidth = width.coerceAtLeast(1)
        viewportHeight = height.coerceAtLeast(1)
        aspectRatio = viewportWidth.toFloat() / viewportHeight.toFloat()
        GLES20.glViewport(0, 0, viewportWidth, viewportHeight)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (surfaceReleased) {
            onRenderFinished?.invoke()
            return
        }

        val now = System.nanoTime()
        try {
            val dt = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            lastFrameNanos = now

            val frame = tripleBuffer.acquireReadSlot()
            localSnapshot.interpolateFrom(frame.prev, frame.curr, frame.alpha)

            val camX = localSnapshot.camPosX
            val camY = localSnapshot.camPosY
            val camZ = localSnapshot.camPosZ
            val quality = qualityManager?.currentSettings ?: QualitySettings.FOR_BALANCED

            val rawSimDt = if (lastSimRunTime >= 0f && localSnapshot.runTime >= lastSimRunTime) {
                (localSnapshot.runTime - lastSimRunTime).coerceIn(0f, 0.05f)
            } else {
                dt
            }
            lastSimRunTime = localSnapshot.runTime
            val simParticleDt = if (rawSimDt > 0.0001f) rawSimDt else dt

            particles.update(simParticleDt)
            emitParticles(simParticleDt, quality)

            val farPlane = (quality.maxChunkDrawDistMeters + 140f).coerceIn(380f, 640f)
            Matrix.perspectiveM(projMatrix, 0, localSnapshot.camFovDeg, aspectRatio, 0.45f, farPlane)
            Matrix.setLookAtM(
                viewMatrix, 0,
                camX, camY, camZ,
                localSnapshot.camTargetX, localSnapshot.camTargetY, localSnapshot.camTargetZ,
                localSnapshot.camUpX, localSnapshot.camUpY, localSnapshot.camUpZ
            )
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
            Matrix.invertM(invViewProjMatrix, 0, viewProjMatrix, 0)
            frustumCuller.extractPlanes(viewProjMatrix)

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            drawSkyDome()

            val wp = worldProg ?: return
            val texPack = textures ?: return
            GLES20.glUseProgram(wp.programId)

            val sunDirX = if (course.isNight) -0.45f else 0.55f
            val sunDirY = if (course.isNight) 0.52f else 0.72f
            val sunDirZ = if (course.isNight) 0.72f else -0.42f
            GLES20.glUniform3f(wp.uCameraPos, camX, camY, camZ)
            GLES20.glUniform3f(wp.uSunDir, sunDirX, sunDirY, sunDirZ)
            val sunGain = if (course.isNight) 0.76f else 1.08f
            GLES20.glUniform3f(wp.uSunColor, course.sunColor.red * sunGain, course.sunColor.green * sunGain, course.sunColor.blue * sunGain)
            if (course.isNight) {
                GLES20.glUniform3f(wp.uSkyAmbient, 0.30f, 0.32f, 0.48f)
                GLES20.glUniform3f(wp.uGroundAmbient, 0.14f, 0.14f, 0.22f)
            } else {
                GLES20.glUniform3f(wp.uSkyAmbient, 0.46f, 0.52f, 0.62f)
                GLES20.glUniform3f(wp.uGroundAmbient, 0.24f, 0.23f, 0.21f)
            }
            GLES20.glUniform3f(wp.uFogColor, course.fogColor.red, course.fogColor.green, course.fogColor.blue)
            GLES20.glUniform1f(wp.uFogDensity, course.fogDensity)
            GLES20.glUniform1f(wp.uWetness, course.surfaceType.baseWetness)
            GLES20.glUniform1f(wp.uAlpha, 1.0f)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
            GLES20.glUniform1f(wp.uLightningFlash, 0f)
            GLES20.glUniform1f(wp.uSpecularScale, quality.specularScale)

            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, identityMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, viewProjMatrix, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform1i(wp.uTexture, 0)

            var drawnChunks = 0
            val chunkDistLimit = quality.maxChunkDrawDistMeters + 60f
            val maxDistSq = chunkDistLimit * chunkDistLimit
            var lastTex = -1
            for (i in gpuChunks.indices) {
                val chunk = gpuChunks[i]
                val dx = chunk.centerX - camX
                val dy = chunk.centerY - camY
                val dz = chunk.centerZ - camZ
                val distSq = dx * dx + dy * dy + dz * dz
                val maxReach = chunkDistLimit + chunk.boundingRadius
                if (distSq > maxReach * maxReach && distSq > maxDistSq) continue
                if (!frustumCuller.isSphereVisible(chunk.centerX, chunk.centerY, chunk.centerZ, chunk.boundingRadius)) {
                    continue
                }
                drawnChunks++

                if (lastTex != texPack.roadTexId) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texPack.roadTexId)
                    lastTex = texPack.roadTexId
                }
                drawMesh(wp, chunk.deckGpu)

                if (lastTex != texPack.atlasTexId) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texPack.atlasTexId)
                    lastTex = texPack.atlasTexId
                }
                drawMesh(wp, chunk.propsGpu)
            }
            diagnostics?.activeChunks = drawnChunks
            drawDynamicObstacles(wp, texPack, camX, camY, camZ, chunkDistLimit)

            particles.beginFrame()
            drawPlayerVehicle3D(wp)

            particles.appendActiveParticles(camX, camY, camZ)
            drawParticlesAndShadows(texPack.particleTexId)

            if (supportsEglPresentationTime && frame.targetPresentNanos > 0L) {
                try {
                    val dpy = EGL14.eglGetCurrentDisplay()
                    val surf = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
                    if (dpy != EGL14.EGL_NO_DISPLAY && surf != EGL14.EGL_NO_SURFACE) {
                        EGLExt.eglPresentationTimeANDROID(dpy, surf, frame.targetPresentNanos)
                    }
                } catch (_: Throwable) {
                }
            }

            diagnostics?.recordGlSubmit(System.nanoTime() - now)
        } finally {
            onRenderFinished?.invoke()
        }
    }

    private fun drawPlayerVehicle3D(wp: WorldProgram) {
        val gpuVeh = vehicleCache.getOrLoad(playerVehicle, VehicleLod.LOD0)

        // Projected deck contact shadow & airborne landing alignment beacon (suppressed cleanly over open chasm gaps)
        val proj = geometry.projectWorldPointXZ(localSnapshot.worldX, localSnapshot.worldZ, localSnapshot.courseDist)
        if (proj.isWithinDeckWidth) {
            val heightAbove = localSnapshot.worldY - proj.deckY
            if (heightAbove in -0.6f..38f) {
                geometry.sampleAtDistance(proj.distanceMeters, sampleScratch)
                val sx = sampleScratch.posX + sampleScratch.rightX * proj.lateralMeters
                val sy = sampleScratch.posY + sampleScratch.rightY * proj.lateralMeters
                val sz = sampleScratch.posZ + sampleScratch.rightZ * proj.lateralMeters
                val shadowAlpha = ((1f - heightAbove.coerceAtLeast(0f) / 38f) * 0.72f).coerceIn(0.16f, 0.72f)
                particles.addGroundShadowQuad(
                    sx, sy, sz,
                    sampleScratch.rightX, sampleScratch.rightY, sampleScratch.rightZ,
                    sampleScratch.tanX, sampleScratch.tanY, sampleScratch.tanZ,
                    sampleScratch.upX, sampleScratch.upY, sampleScratch.upZ,
                    gpuVeh.shadowHalfWidth, gpuVeh.shadowHalfLength, shadowAlpha
                )
                if (localSnapshot.isAirborne && heightAbove > 0.8f) {
                    val onEdge = kotlin.math.abs(proj.lateralMeters) > (proj.halfWidth * 0.72f)
                    val hr = if (onEdge) 1.0f else course.accentColor.red
                    val hg = if (onEdge) 0.72f else course.accentColor.green
                    val hb = if (onEdge) 0.15f else course.accentColor.blue
                    particles.addTintedGroundQuad(
                        sx, sy, sz,
                        sampleScratch.rightX, sampleScratch.rightY, sampleScratch.rightZ,
                        sampleScratch.tanX, sampleScratch.tanY, sampleScratch.tanZ,
                        sampleScratch.upX, sampleScratch.upY, sampleScratch.upZ,
                        gpuVeh.shadowHalfWidth * 1.45f,
                        gpuVeh.shadowHalfLength * 1.35f,
                        hr, hg, hb,
                        alpha = 0.42f,
                        lift = 0.055f
                    )
                }
            }
        }

        val clampedHeave = if (localSnapshot.isAirborne) 0f else max(-0.02f, localSnapshot.suspensionOffset * 0.16f)

        modelMatrix[0] = localSnapshot.basisRightX; modelMatrix[1] = localSnapshot.basisRightY; modelMatrix[2] = localSnapshot.basisRightZ; modelMatrix[3] = 0f
        modelMatrix[4] = localSnapshot.basisUpX; modelMatrix[5] = localSnapshot.basisUpY; modelMatrix[6] = localSnapshot.basisUpZ; modelMatrix[7] = 0f
        modelMatrix[8] = localSnapshot.basisFwdX; modelMatrix[9] = localSnapshot.basisFwdY; modelMatrix[10] = localSnapshot.basisFwdZ; modelMatrix[11] = 0f
        modelMatrix[12] = localSnapshot.worldX + localSnapshot.basisUpX * clampedHeave
        modelMatrix[13] = localSnapshot.worldY + localSnapshot.basisUpY * clampedHeave
        modelMatrix[14] = localSnapshot.worldZ + localSnapshot.basisUpZ * clampedHeave
        modelMatrix[15] = 1f

        val appliedRoll: Float
        if (!localSnapshot.isAirborne) {
            if (abs(localSnapshot.driftAngle) > 0.2f) {
                Matrix.rotateM(modelMatrix, 0, -localSnapshot.driftAngle * 0.58f, 0f, 1f, 0f)
            }
            appliedRoll = if (playerVehicle.type == VehicleType.BIKE) {
                localSnapshot.rollDeg
            } else {
                (localSnapshot.rollDeg * 0.68f).coerceIn(-4.2f, 4.2f)
            }
            if (abs(appliedRoll) > 0.08f) {
                Matrix.rotateM(modelMatrix, 0, appliedRoll, 0f, 0f, 1f)
            }
            if (abs(localSnapshot.pitchDeg) > 0.08f) {
                Matrix.rotateM(modelMatrix, 0, localSnapshot.pitchDeg, 1f, 0f, 0f)
            }
        } else {
            appliedRoll = 0f
        }

        vehicleDrawer.draw(
            wp = wp,
            gpuModel = gpuVeh,
            baseModelMatrix = modelMatrix,
            viewProjMatrix = viewProjMatrix,
            steerInput = if (localSnapshot.isAirborne) 0f else localSnapshot.steerInput,
            rollDeg = appliedRoll,
            wheelSpinRad = localSnapshot.wheelSpinRad,
            isBraking = localSnapshot.isBraking,
            isNitro = localSnapshot.isNitroActive,
            alpha = if (localSnapshot.isRecovering) 0.55f else 1.0f
        )
    }

    private fun emitParticles(dt: Float, quality: QualitySettings) {
        particleEmitAccum += dt
        if (particleEmitAccum < quality.particleEmitIntervalSec) return
        particleEmitAccum = 0f

        val cap = quality.maxActiveParticles
        val wx = localSnapshot.worldX
        val wy = localSnapshot.worldY
        val wz = localSnapshot.worldZ

        if (!localSnapshot.isAirborne && localSnapshot.isDrifting && localSnapshot.speedKmh > 65f) {
            val rearX = wx - localSnapshot.basisFwdX * 1.4f + localSnapshot.basisUpX * 0.25f
            val rearY = wy - localSnapshot.basisFwdY * 1.4f + localSnapshot.basisUpY * 0.25f
            val rearZ = wz - localSnapshot.basisFwdZ * 1.4f + localSnapshot.basisUpZ * 0.25f
            particles.spawn(
                rearX - localSnapshot.basisRightX * 0.65f, rearY, rearZ - localSnapshot.basisRightZ * 0.65f,
                0f, 1.1f, 0f, 0.40f, 0.46f,
                0.88f, 0.90f, 0.95f, 0.55f,
                activeCap = cap
            )
            particles.spawn(
                rearX + localSnapshot.basisRightX * 0.65f, rearY, rearZ + localSnapshot.basisRightZ * 0.65f,
                0f, 1.1f, 0f, 0.40f, 0.46f,
                0.88f, 0.90f, 0.95f, 0.55f,
                activeCap = cap
            )
        }

        if (localSnapshot.isNitroActive) {
            val gpuVeh = vehicleCache.getOrLoad(playerVehicle, VehicleLod.LOD0)
            val offsets = gpuVeh.exhaustOffsets
            if (offsets.isNotEmpty()) {
                for (i in offsets.indices) {
                    val off = offsets[i]
                    val fx = wx + localSnapshot.basisRightX * off.first + localSnapshot.basisUpX * off.second + localSnapshot.basisFwdX * off.third
                    val fy = wy + localSnapshot.basisRightY * off.first + localSnapshot.basisUpY * off.second + localSnapshot.basisFwdY * off.third
                    val fz = wz + localSnapshot.basisRightZ * off.first + localSnapshot.basisUpZ * off.second + localSnapshot.basisFwdZ * off.third
                    particles.spawn(
                        fx, fy, fz,
                        -localSnapshot.basisFwdX * 4f, -localSnapshot.basisFwdY * 4f + 0.3f, -localSnapshot.basisFwdZ * 4f,
                        0.18f, 0.45f,
                        0.15f, 0.85f, 1.0f, 0.95f,
                        activeCap = cap
                    )
                }
            } else {
                val back = gpuVeh.shadowHalfLength
                particles.spawn(
                    wx - localSnapshot.basisFwdX * back + localSnapshot.basisUpX * 0.38f,
                    wy - localSnapshot.basisFwdY * back + localSnapshot.basisUpY * 0.38f,
                    wz - localSnapshot.basisFwdZ * back + localSnapshot.basisUpZ * 0.38f,
                    -localSnapshot.basisFwdX * 4f, -localSnapshot.basisFwdY * 4f + 0.3f, -localSnapshot.basisFwdZ * 4f,
                    0.18f, 0.45f,
                    0.15f, 0.85f, 1.0f, 0.95f,
                    activeCap = cap
                )
            }
        }
    }

    private fun drawSkyDome() {
        val sp = skyProg ?: return
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(sp.programId)

        GLES20.glUniformMatrix4fv(sp.uInvViewProj, 1, false, invViewProjMatrix, 0)
        GLES20.glUniform3f(sp.uSkyTop, course.skyColorTop.red, course.skyColorTop.green, course.skyColorTop.blue)
        GLES20.glUniform3f(sp.uSkyBottom, course.skyColorBottom.red, course.skyColorBottom.green, course.skyColorBottom.blue)
        val sunDirX = if (course.isNight) -0.45f else 0.55f
        val sunDirY = if (course.isNight) 0.42f else 0.50f
        val sunDirZ = if (course.isNight) 0.72f else -0.42f
        GLES20.glUniform3f(sp.uSunDir, sunDirX, sunDirY, sunDirZ)
        GLES20.glUniform3f(sp.uSunColor, course.sunColor.red, course.sunColor.green, course.sunColor.blue)
        GLES20.glUniform1f(sp.uTime, localSnapshot.runTime)
        GLES20.glUniform1f(sp.uNightStars, if (course.isNight) 1f else 0f)
        GLES20.glUniform1f(sp.uAurora, 0f)
        GLES20.glUniform1f(sp.uRetroSun, if (course.scenery == SceneryType.NEON_GRID) 1f else 0f)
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

    private fun drawParticlesAndShadows(particleTexId: Int) {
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

    private fun drawMesh(wp: WorldProgram, gpuMesh: StuntGpuMesh) {
        if (gpuMesh.indexCount <= 0) return
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, gpuMesh.vboId)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, gpuMesh.iboId)

        val stride = MeshBuilder.BYTES_PER_VERTEX
        GLES20.glEnableVertexAttribArray(wp.aPosition)
        GLES20.glVertexAttribPointer(wp.aPosition, 3, GLES20.GL_FLOAT, false, stride, 0)

        GLES20.glEnableVertexAttribArray(wp.aNormal)
        GLES20.glVertexAttribPointer(wp.aNormal, 3, GLES20.GL_FLOAT, false, stride, 3 * 4)

        GLES20.glEnableVertexAttribArray(wp.aTexCoord)
        GLES20.glVertexAttribPointer(wp.aTexCoord, 2, GLES20.GL_FLOAT, false, stride, 6 * 4)

        GLES20.glEnableVertexAttribArray(wp.aColor)
        GLES20.glVertexAttribPointer(wp.aColor, 4, GLES20.GL_FLOAT, false, stride, 8 * 4)

        GLES20.glDrawElements(GLES20.GL_TRIANGLES, gpuMesh.indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glDisableVertexAttribArray(wp.aPosition)
        GLES20.glDisableVertexAttribArray(wp.aNormal)
        GLES20.glDisableVertexAttribArray(wp.aTexCoord)
        GLES20.glDisableVertexAttribArray(wp.aColor)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun uploadMesh(cpu: CpuMeshData): StuntGpuMesh {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        val vboId = ids[0]
        val iboId = ids[1]

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cpu.vertices.size * 4, cpu.toVertexBuffer(), GLES20.GL_STATIC_DRAW)

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cpu.indices.size * 2, cpu.toIndexBuffer(), GLES20.GL_STATIC_DRAW)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        return StuntGpuMesh(vboId, iboId, cpu.indexCount)
    }

    private fun drawDynamicObstacles(
        wp: WorldProgram,
        texPack: GlTexturePack,
        camX: Float,
        camY: Float,
        camZ: Float,
        drawDist: Float
    ) {
        val box = obstacleBoxGpu ?: return
        if (geometry.resolvedObstacles.isEmpty()) return

        val maxDistSq = (drawDist + 40f) * (drawDist + 40f)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texPack.atlasTexId)
        GLES20.glUniform1f(wp.uEmissionScale, 1.35f)

        for (i in geometry.resolvedObstacles.indices) {
            geometry.sampleDynamicObstaclePose(i, localSnapshot.runTime, obstaclePoseScratch)
            val dx = obstaclePoseScratch.worldX - camX
            val dy = obstaclePoseScratch.worldY - camY
            val dz = obstaclePoseScratch.worldZ - camZ
            if (dx * dx + dy * dy + dz * dz > maxDistSq) continue

            modelMatrix[0] = obstaclePoseScratch.rightX; modelMatrix[1] = obstaclePoseScratch.rightY; modelMatrix[2] = obstaclePoseScratch.rightZ; modelMatrix[3] = 0f
            modelMatrix[4] = obstaclePoseScratch.upX;    modelMatrix[5] = obstaclePoseScratch.upY;    modelMatrix[6] = obstaclePoseScratch.upZ;    modelMatrix[7] = 0f
            modelMatrix[8] = obstaclePoseScratch.fwdX;   modelMatrix[9] = obstaclePoseScratch.fwdY;   modelMatrix[10] = obstaclePoseScratch.fwdZ;  modelMatrix[11] = 0f
            modelMatrix[12] = obstaclePoseScratch.worldX
            modelMatrix[13] = obstaclePoseScratch.worldY
            modelMatrix[14] = obstaclePoseScratch.worldZ
            modelMatrix[15] = 1f

            if (abs(obstaclePoseScratch.rollDeg) > 0.25f) {
                Matrix.rotateM(modelMatrix, 0, obstaclePoseScratch.rollDeg, 0f, 0f, 1f)
            }
            Matrix.scaleM(
                modelMatrix, 0,
                obstaclePoseScratch.halfWidthM,
                obstaclePoseScratch.halfHeightM,
                obstaclePoseScratch.halfDepthM
            )
            Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, mvpMatrix, 0)
            drawMesh(wp, box)
        }

        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
    }

    private fun buildObstacleBoxCpuMesh(): CpuMeshData {
        val mb = MeshBuilder(initialVertices = 24, initialIndices = 36)
        // Barrier hazard tile UV (col=1, row=0 in 4x4 atlas)
        val u0 = 0.258f; val v0 = 0.008f; val u1 = 0.492f; val v1 = 0.242f
        val r = 1.0f; val g = 0.34f; val b = 0.14f; val mode = 0.85f
        fun quad(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            x2: Float, y2: Float, z2: Float,
            x3: Float, y3: Float, z3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            val i0 = mb.addVertex(x0, y0, z0, nx, ny, nz, u0, v0, r, g, b, mode)
            val i1 = mb.addVertex(x1, y1, z1, nx, ny, nz, u0, v1, r, g, b, mode)
            val i2 = mb.addVertex(x2, y2, z2, nx, ny, nz, u1, v1, r, g, b, mode)
            val i3 = mb.addVertex(x3, y3, z3, nx, ny, nz, u1, v0, r, g, b, mode)
            mb.addTriangle(i0, i1, i2)
            mb.addTriangle(i0, i2, i3)
        }
        // CCW outward faces on [-1..+1]^3 unit cube
        quad(-1f, -1f, +1f, +1f, -1f, +1f, +1f, +1f, +1f, -1f, +1f, +1f, 0f, 0f, +1f)
        quad(+1f, -1f, -1f, -1f, -1f, -1f, -1f, +1f, -1f, +1f, +1f, -1f, 0f, 0f, -1f)
        quad(+1f, -1f, +1f, +1f, -1f, -1f, +1f, +1f, -1f, +1f, +1f, +1f, +1f, 0f, 0f)
        quad(-1f, -1f, -1f, -1f, -1f, +1f, -1f, +1f, +1f, -1f, +1f, -1f, -1f, 0f, 0f)
        quad(-1f, +1f, +1f, +1f, +1f, +1f, +1f, +1f, -1f, -1f, +1f, -1f, 0f, +1f, 0f)
        quad(-1f, -1f, -1f, +1f, -1f, -1f, +1f, -1f, +1f, -1f, -1f, +1f, 0f, -1f, 0f)
        return mb.build()
    }

    fun release() {
        surfaceReleased = true
        for (chunk in gpuChunks) {
            chunk.release()
        }
        gpuChunks = emptyList()
        obstacleBoxGpu?.release()
        obstacleBoxGpu = null
        vehicleCache.release()
        textures?.release()
        textures = null
        if (skyQuadVbo != 0) {
            val ids = intArrayOf(skyQuadVbo)
            GLES20.glDeleteBuffers(1, ids, 0)
            skyQuadVbo = 0
        }
        worldProg?.let { GLES20.glDeleteProgram(it.programId) }
        skyProg?.let { GLES20.glDeleteProgram(it.programId) }
        particleProg?.let { GLES20.glDeleteProgram(it.programId) }
        worldProg = null
        skyProg = null
        particleProg = null
    }

    companion object {
        private const val TAG = "ApexStuntGlRenderer"
    }
}
