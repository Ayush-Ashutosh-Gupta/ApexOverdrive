package com.example.engine.gl

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import com.example.engine.gl.vehicle.VehicleGpuCache
import com.example.engine.gl.vehicle.VehicleLod
import com.example.engine.gl.vehicle.VehicleSceneDrawer
import com.example.model.SceneryType
import com.example.model.Track
import com.example.model.Vehicle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

private class GpuMesh(
    val vboId: Int,
    val iboId: Int,
    val indexCount: Int
) {
    fun release() {
        val ids = intArrayOf(vboId, iboId)
        GLES20.glDeleteBuffers(ids.size, ids, 0)
    }
}

private class GpuChunk(
    val roadGpu: GpuMesh,
    val envGpu: GpuMesh,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val boundingRadius: Float
) {
    fun release() {
        roadGpu.release()
        envGpu.release()
    }
}

class RacingGlRenderer(
    private val track: Track,
    private val trackSpline: TrackSpline3D,
    private val playerVehicle: Vehicle,
    private val rivalVehicles: List<Vehicle>,
    private val tripleBuffer: TripleBufferExchange,
    private val diagnostics: PerformanceDiagnostics? = null,
    private val qualityManager: AdaptiveQualityManager? = null,
    private val ghostVehicle: Vehicle? = null,
    context: Context? = null,
    private val onRenderFinished: (() -> Unit)? = null
) : GLSurfaceView.Renderer {

    private val localSnapshot = RenderWorldSnapshot()
    private val fallbackCamera = ChaseCamera3D()
    private val frustumCuller = FrustumCuller()
    private val particles = ParticlePool3D(180)
    private val sampleScratch = SplineSample()

    // Active frame camera values (interpolated directly from sim state, with fallback)
    private var activeCamX = 0f
    private var activeCamY = 3f
    private var activeCamZ = -6f

    // Pre-allocated 4x4 matrices (zero allocations per frame)
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val invViewProjMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    // Shaders, textures & unified session vehicle cache
    private var worldProg: WorldProgram? = null
    private var skyProg: SkyProgram? = null
    private var particleProg: ParticleProgram? = null
    private var textures: GlTexturePack? = null
    private var skyQuadVbo: Int = 0
    private val vehicleCache = VehicleGpuCache(context?.applicationContext)
    private val vehicleDrawer = VehicleSceneDrawer()

    // Pre-built track GPU geometry
    private var gpuChunks: List<GpuChunk> = emptyList()

    // Timing & measured performance diagnostics
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var aspectRatio = 1.77f
    private var lastFrameNanos = 0L
    private var lastSimRunTime = -1f
    private var particleEmitAccum = 0f
    private var lastHandledCollisionId = 0
    private var supportsEglPresentationTime = false

    @Volatile var avgFrameTimeMs: Float = 16.6f
        private set
    @Volatile var lastDrawnChunks: Int = 0
        private set

    private var surfaceReleased = false
    // Locked once per surface so adaptive profile changes never pop the horizon.
    private var lockedChunkDrawDist = 300f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        surfaceReleased = false
        GLES20.glClearColor(
            track.fogColor.red,
            track.fogColor.green,
            track.fogColor.blue,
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
        textures = GlTextures.createTrackTextures(track)

        // Sky fullscreen quad VBO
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

        val glRendererName = try {
            GLES20.glGetString(GLES20.GL_RENDERER)
        } catch (_: Throwable) {
            null
        }
        qualityManager?.configureInitialFromHardware(glRendererName)
        lockedChunkDrawDist = qualityManager?.currentSettings?.maxChunkDrawDistMeters ?: 300f
        // Roadside detail is baked once per race load to match the detected hardware tier.
        val trackDetailLevel = when (qualityManager?.currentProfile ?: QualityProfile.BALANCED) {
            QualityProfile.PERFORMANCE -> 0
            QualityProfile.BALANCED -> 1
            QualityProfile.QUALITY -> 2
        }

        // Build & upload static 3D track chunks
        val builtTrack = TrackMeshBuilder.buildTrackGeometry(
            trackSpline,
            chunkCount = 12,
            detailLevel = trackDetailLevel
        )
        val uploadedChunks = ArrayList<GpuChunk>(builtTrack.chunks.size)
        for (chunk in builtTrack.chunks) {
            uploadedChunks.add(
                GpuChunk(
                    roadGpu = uploadMesh(chunk.roadDeckMesh),
                    envGpu = uploadMesh(chunk.environmentMesh),
                    centerX = chunk.centerX,
                    centerY = chunk.centerY,
                    centerZ = chunk.centerZ,
                    boundingRadius = chunk.boundingRadius
                )
            )
        }
        gpuChunks = uploadedChunks

        // Pre-build GPU meshes for session vehicles only (player + active rivals + optional ghost)
        // Upload both LOD0 and LOD1 here so mid-race distance transitions NEVER allocate or stall GLThread
        vehicleCache.getOrLoad(playerVehicle, VehicleLod.LOD0)
        for (rv in rivalVehicles) {
            vehicleCache.getOrLoad(rv, VehicleLod.LOD0)
            vehicleCache.getOrLoad(rv, VehicleLod.LOD1)
        }
        if (ghostVehicle != null) {
            vehicleCache.getOrLoad(ghostVehicle, VehicleLod.LOD0)
            vehicleCache.getOrLoad(ghostVehicle, VehicleLod.LOD1)
        }

        diagnostics?.qualityProfileLabel = (qualityManager?.currentProfile ?: QualityProfile.BALANCED).name

        val initialFrame = tripleBuffer.acquireReadSlot()
        localSnapshot.interpolateFrom(initialFrame.prev, initialFrame.curr, initialFrame.alpha)
        fallbackCamera.reset(trackSpline, localSnapshot.trackLength.coerceAtLeast(1000f), localSnapshot.playerZ, localSnapshot.playerX)

        supportsEglPresentationTime = try {
            val dpy = EGL14.eglGetCurrentDisplay()
            val exts = EGL14.eglQueryString(dpy, EGL14.EGL_EXTENSIONS) ?: ""
            exts.contains("EGL_ANDROID_presentation_time")
        } catch (_: Throwable) {
            false
        }

        lastFrameNanos = System.nanoTime()
        lastSimRunTime = -1f
        Log.d(
            TAG,
            "GL Surface initialized ($glRendererName): ${gpuChunks.size} track chunks, " +
                "${vehicleCache.loadedVehicleCount()} vehicle LODs (est ${vehicleCache.estimatedVramBytes() / 1024} KB), " +
                "quality=${qualityManager?.currentProfile ?: QualityProfile.BALANCED}, trackDetail=$trackDetailLevel"
        )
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

            // 1. Lock-free triple-buffer exchange & prev->curr state interpolation
            val frame = tripleBuffer.acquireReadSlot()
            localSnapshot.interpolateFrom(frame.prev, frame.curr, frame.alpha)

            val camX: Float
            val camY: Float
            val camZ: Float
            val targetX: Float
            val targetY: Float
            val targetZ: Float
            val upX: Float
            val upY: Float
            val upZ: Float
            val fovDeg: Float

            if (localSnapshot.hasCameraState) {
                camX = localSnapshot.camPosX
                camY = localSnapshot.camPosY
                camZ = localSnapshot.camPosZ
                targetX = localSnapshot.camTargetX
                targetY = localSnapshot.camTargetY
                targetZ = localSnapshot.camTargetZ
                upX = localSnapshot.camUpX
                upY = localSnapshot.camUpY
                upZ = localSnapshot.camUpZ
                fovDeg = localSnapshot.camFovDeg
            } else {
                fallbackCamera.update(dt, trackSpline, localSnapshot)
                camX = fallbackCamera.posX
                camY = fallbackCamera.posY
                camZ = fallbackCamera.posZ
                targetX = fallbackCamera.targetX
                targetY = fallbackCamera.targetY
                targetZ = fallbackCamera.targetZ
                upX = fallbackCamera.upX
                upY = fallbackCamera.upY
                upZ = fallbackCamera.upZ
                fovDeg = fallbackCamera.fovDeg
            }
            activeCamX = camX
            activeCamY = camY
            activeCamZ = camZ

            val quality = qualityManager?.currentSettings ?: QualitySettings.FOR_BALANCED

            val rawSimDt = if (lastSimRunTime >= 0f && localSnapshot.runTime >= lastSimRunTime) {
                (localSnapshot.runTime - lastSimRunTime).coerceIn(0f, 0.05f)
            } else {
                dt
            }
            lastSimRunTime = localSnapshot.runTime
            val simParticleDt = if (rawSimDt > 0.0001f) rawSimDt else dt

            particles.update(simParticleDt)
            emitVehicleParticles(simParticleDt, quality)

            // 2. Build View, Projection & Frustum
            val farPlane = (lockedChunkDrawDist + 150f).coerceIn(420f, 680f)
            Matrix.perspectiveM(projMatrix, 0, fovDeg, aspectRatio, 0.45f, farPlane)
            Matrix.setLookAtM(
                viewMatrix, 0,
                camX, camY, camZ,
                targetX, targetY, targetZ,
                upX, upY, upZ
            )
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)
            Matrix.invertM(invViewProjMatrix, 0, viewProjMatrix, 0)
            frustumCuller.extractPlanes(viewProjMatrix)

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            val lightningFlash = computeLightningPulse(localSnapshot.runTime)

            // 3. Draw Procedural Sky Dome
            drawSkyDome(lightningFlash)

            // 4. Draw Frustum-Culled 3D Track & Scenery Chunks
            val wp = worldProg ?: return
            val texPack = textures ?: return
            GLES20.glUseProgram(wp.programId)

            // Lighting & Atmosphere Uniforms
            val sunDirX = if (track.isNight) -0.45f else 0.55f
            val sunDirY = if (track.isNight) 0.52f else 0.72f
            val sunDirZ = if (track.isNight) 0.72f else -0.42f
            GLES20.glUniform3f(wp.uCameraPos, camX, camY, camZ)
            GLES20.glUniform3f(wp.uSunDir, sunDirX, sunDirY, sunDirZ)
            val sunGain = if (track.isNight) 0.72f else 1.08f
            GLES20.glUniform3f(wp.uSunColor, track.sunColor.red * sunGain, track.sunColor.green * sunGain, track.sunColor.blue * sunGain)
            if (track.isNight) {
                GLES20.glUniform3f(wp.uSkyAmbient, 0.28f, 0.30f, 0.46f)
                GLES20.glUniform3f(wp.uGroundAmbient, 0.14f, 0.14f, 0.22f)
            } else {
                GLES20.glUniform3f(wp.uSkyAmbient, 0.46f, 0.52f, 0.62f)
                GLES20.glUniform3f(wp.uGroundAmbient, 0.24f, 0.23f, 0.21f)
            }
            GLES20.glUniform3f(wp.uFogColor, track.fogColor.red, track.fogColor.green, track.fogColor.blue)
            GLES20.glUniform1f(wp.uFogDensity, track.fogDensity)
            GLES20.glUniform1f(wp.uWetness, track.surfaceType.baseWetness)
            GLES20.glUniform1f(wp.uAlpha, 1.0f)
            GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
            GLES20.glUniform1f(wp.uLightningFlash, lightningFlash)
            GLES20.glUniform1f(wp.uSpecularScale, quality.specularScale)
            GLES20.glUniform1f(wp.uFadeDist, lockedChunkDrawDist * 0.95f)

            GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, identityMatrix, 0)
            GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, viewProjMatrix, 0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glUniform1i(wp.uTexture, 0)

            var drawnChunks = 0
            val chunkDistLimit = lockedChunkDrawDist
            val maxDistSq = chunkDistLimit * chunkDistLimit
            var lastChunkTex = -1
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

                // Draw Road Surface with asphalt road texture
                if (lastChunkTex != texPack.roadTexId) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texPack.roadTexId)
                    lastChunkTex = texPack.roadTexId
                }
                drawMesh(wp, chunk.roadGpu)

                // Draw Kerbs, Barriers, Terrain, Bridges, Tunnels & Scenery Props with atlas texture
                if (lastChunkTex != texPack.atlasTexId) {
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texPack.atlasTexId)
                    lastChunkTex = texPack.atlasTexId
                }
                drawMesh(wp, chunk.envGpu)
            }
            lastDrawnChunks = drawnChunks
            diagnostics?.activeChunks = drawnChunks

            // 5. Draw 3D Player + Rivals + Projected Shadows + Particles
            particles.beginFrame()

            // Draw Player Vehicle (true manual world pose + heading)
            drawPlayerVehicle3D(
                wp = wp,
                vehicle = playerVehicle,
                snapshot = localSnapshot,
                quality = quality
            )

            // Draw Visible Rivals (distance-culled cleanly with LOD0 -> LOD1 scaling)
            for (i in 0 until localSnapshot.rivalCount) {
                val rival = localSnapshot.rivals[i]
                if (!rival.active) continue
                val rv = rival.vehicle ?: continue
                drawVehicle3D(
                    wp = wp,
                    vehicle = rv,
                    trackZ = rival.trackZ,
                    lateralX = rival.lateralX,
                    steerInput = 0f,
                    rollDeg = rival.rollDeg,
                    pitchDeg = 0f,
                    driftAngleDeg = 0f,
                    suspensionOffset = 0f,
                    wheelSpinRad = rival.wheelSpinRad,
                    isBraking = rival.isBraking,
                    isNitro = false,
                    alpha = 1.0f,
                    emitShadow = quality.shadowAllVehicles,
                    quality = quality
                )
            }

            // Draw Translucent Ghost Replay if active
            if (localSnapshot.hasGhost) {
                val gv = localSnapshot.ghostVehicle
                if (gv != null) {
                    GLES20.glEnable(GLES20.GL_BLEND)
                    GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                    GLES20.glDepthMask(false)
                    drawVehicle3D(
                        wp = wp,
                        vehicle = gv,
                        trackZ = localSnapshot.ghostZ,
                        lateralX = localSnapshot.ghostX,
                        steerInput = localSnapshot.ghostSteer,
                        rollDeg = -localSnapshot.ghostSteer * 10f,
                        pitchDeg = 0f,
                        driftAngleDeg = 0f,
                        suspensionOffset = 0f,
                        wheelSpinRad = localSnapshot.runTime * 20f,
                        isBraking = false,
                        isNitro = false,
                        alpha = 0.42f,
                        emitShadow = false,
                        quality = quality
                    )
                    GLES20.glDepthMask(true)
                    GLES20.glDisable(GLES20.GL_BLEND)
                }
            }

            // 6. Draw Projected Contact Shadows + Smoke/Nitro/Spark Particles
            particles.appendActiveParticles(activeCamX, activeCamY, activeCamZ)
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

            // Record CPU GL command-submission duration (clearly distinct from async GPU raster completion)
            val submitNanos = System.nanoTime() - now
            diagnostics?.recordGlSubmit(submitNanos)
            avgFrameTimeMs = avgFrameTimeMs * 0.90f + (submitNanos / 1_000_000f) * 0.10f
        } finally {
            onRenderFinished?.invoke()
        }
    }

    private fun drawSkyDome(lightningFlash: Float) {
        val sp = skyProg ?: return
        GLES20.glDepthMask(false)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(sp.programId)

        GLES20.glUniformMatrix4fv(sp.uInvViewProj, 1, false, invViewProjMatrix, 0)
        GLES20.glUniform3f(sp.uSkyTop, track.skyColorTop.red, track.skyColorTop.green, track.skyColorTop.blue)
        GLES20.glUniform3f(sp.uSkyBottom, track.skyColorBottom.red, track.skyColorBottom.green, track.skyColorBottom.blue)
        val sunDirX = if (track.isNight) -0.45f else 0.55f
        val sunDirY = if (track.isNight) 0.42f else 0.50f
        val sunDirZ = if (track.isNight) 0.72f else -0.42f
        GLES20.glUniform3f(sp.uSunDir, sunDirX, sunDirY, sunDirZ)
        GLES20.glUniform3f(sp.uSunColor, track.sunColor.red, track.sunColor.green, track.sunColor.blue)
        GLES20.glUniform1f(sp.uTime, localSnapshot.runTime)
        GLES20.glUniform1f(sp.uNightStars, if (track.isNight && !track.hasRain) 1f else 0f)
        GLES20.glUniform1f(sp.uAurora, if (track.scenery == SceneryType.ARCTIC_GLACIERS) 1f else 0f)
        GLES20.glUniform1f(sp.uRetroSun, if (track.scenery == SceneryType.RETRO_SYNTHWAVE || track.scenery == SceneryType.NEON_GRID) 1f else 0f)
        GLES20.glUniform1f(sp.uLightningFlash, lightningFlash)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, skyQuadVbo)
        GLES20.glEnableVertexAttribArray(sp.aPosition)
        GLES20.glVertexAttribPointer(sp.aPosition, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(sp.aPosition)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDepthMask(true)
    }

    private fun drawVehicle3D(
        wp: WorldProgram,
        vehicle: Vehicle,
        trackZ: Float,
        lateralX: Float,
        steerInput: Float,
        rollDeg: Float,
        pitchDeg: Float,
        driftAngleDeg: Float,
        suspensionOffset: Float,
        wheelSpinRad: Float,
        isBraking: Boolean,
        isNitro: Boolean,
        alpha: Float,
        emitShadow: Boolean,
        quality: QualitySettings
    ) {
        val trackLen = localSnapshot.trackLength.coerceAtLeast(1f)
        trackSpline.sampleAtNormalized(trackZ / trackLen, sampleScratch)

        val latMeters = lateralX * sampleScratch.halfWidth
        val wx = sampleScratch.posX + sampleScratch.rightX * latMeters
        val wy = sampleScratch.posY + sampleScratch.rightY * latMeters
        val wz = sampleScratch.posZ + sampleScratch.rightZ * latMeters

        // Quick distance cull for far rivals using adaptive quality cull distance
        val cdx = wx - activeCamX
        val cdy = wy - activeCamY
        val cdz = wz - activeCamZ
        val camDistSq = cdx * cdx + cdy * cdy + cdz * cdz
        val cullSq = quality.vehicleCullDistMeters * quality.vehicleCullDistMeters
        if (camDistSq > cullSq) return

        val lod1Sq = quality.vehicleLod1DistMeters * quality.vehicleLod1DistMeters
        val desiredLod = if (vehicle.id != playerVehicle.id && camDistSq > lod1Sq) {
            VehicleLod.LOD1
        } else {
            VehicleLod.LOD0
        }
        val gpuVeh = vehicleCache.getOrLoad(vehicle, desiredLod)

        // Ground contact shadow aligned to track plane
        if (emitShadow) {
            particles.addGroundShadowQuad(
                wx, wy, wz,
                sampleScratch.rightX, sampleScratch.rightY, sampleScratch.rightZ,
                sampleScratch.tanX, sampleScratch.tanY, sampleScratch.tanZ,
                sampleScratch.upX, sampleScratch.upY, sampleScratch.upZ,
                gpuVeh.shadowHalfWidth, gpuVeh.shadowHalfLength, 0.72f
            )
        }

        // Clamp negative suspension compression so wheels remain cleanly planted on sloped surfaces
        val clampedVisualHeave = max(-0.02f, suspensionOffset * 0.16f)

        // Base column-major track frame: +X=right, +Y=up, +Z=tan
        modelMatrix[0] = sampleScratch.rightX; modelMatrix[1] = sampleScratch.rightY; modelMatrix[2] = sampleScratch.rightZ; modelMatrix[3] = 0f
        modelMatrix[4] = sampleScratch.upX; modelMatrix[5] = sampleScratch.upY; modelMatrix[6] = sampleScratch.upZ; modelMatrix[7] = 0f
        modelMatrix[8] = sampleScratch.tanX; modelMatrix[9] = sampleScratch.tanY; modelMatrix[10] = sampleScratch.tanZ; modelMatrix[11] = 0f
        modelMatrix[12] = wx + sampleScratch.upX * clampedVisualHeave
        modelMatrix[13] = wy + sampleScratch.upY * clampedVisualHeave
        modelMatrix[14] = wz + sampleScratch.upZ * clampedVisualHeave
        modelMatrix[15] = 1f

        // Yaw into drift slip angle
        if (abs(driftAngleDeg) > 0.2f) {
            Matrix.rotateM(modelMatrix, 0, -driftAngleDeg * 0.58f, 0f, 1f, 0f)
        }
        // Body roll (cars get subtle outward suspension roll) or inward corner lean (bikes)
        val appliedRoll = if (vehicle.type == com.example.model.VehicleType.BIKE) {
            rollDeg
        } else {
            (rollDeg * 0.68f).coerceIn(-4.2f, 4.2f)
        }
        if (abs(appliedRoll) > 0.08f) {
            Matrix.rotateM(modelMatrix, 0, appliedRoll, 0f, 0f, 1f)
        }
        // Pitch squat / brake dive
        if (abs(pitchDeg) > 0.08f) {
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 1f, 0f, 0f)
        }

        vehicleDrawer.draw(
            wp = wp,
            gpuModel = gpuVeh,
            baseModelMatrix = modelMatrix,
            viewProjMatrix = viewProjMatrix,
            steerInput = steerInput,
            rollDeg = appliedRoll,
            wheelSpinRad = wheelSpinRad,
            isBraking = isBraking,
            isNitro = isNitro,
            alpha = alpha
        )
    }

    private fun drawPlayerVehicle3D(
        wp: WorldProgram,
        vehicle: Vehicle,
        snapshot: RenderWorldSnapshot,
        quality: QualitySettings
    ) {
        if (!snapshot.hasWorldPose) {
            drawVehicle3D(
                wp = wp,
                vehicle = vehicle,
                trackZ = snapshot.playerZ,
                lateralX = snapshot.playerX,
                steerInput = snapshot.steerInput,
                rollDeg = snapshot.rollDeg,
                pitchDeg = snapshot.pitchDeg,
                driftAngleDeg = snapshot.driftAngle,
                suspensionOffset = snapshot.suspensionOffset,
                wheelSpinRad = snapshot.wheelSpinRad,
                isBraking = snapshot.isBraking,
                isNitro = snapshot.isNitroActive,
                alpha = 1.0f,
                emitShadow = true,
                quality = quality
            )
            return
        }

        val trackLen = snapshot.trackLength.coerceAtLeast(1f)
        trackSpline.sampleAtNormalized(snapshot.playerZ / trackLen, sampleScratch)

        val wx = snapshot.worldX
        val wy = snapshot.worldY
        val wz = snapshot.worldZ

        val fwdX = sin(snapshot.headingRad)
        val fwdY = sampleScratch.tanY
        val fwdZ = cos(snapshot.headingRad)
        val fwdLen = sqrt(fwdX * fwdX + fwdY * fwdY + fwdZ * fwdZ).coerceAtLeast(1e-5f)
        val nfX = fwdX / fwdLen
        val nfY = fwdY / fwdLen
        val nfZ = fwdZ / fwdLen

        val upX = sampleScratch.upX
        val upY = sampleScratch.upY
        val upZ = sampleScratch.upZ

        // Right = Up x Forward (or horizontal orthogonalized: rightX = cos(h), rightZ = -sin(h))
        var rx = upY * nfZ - upZ * nfY
        var ry = upZ * nfX - upX * nfZ
        var rz = upX * nfY - upY * nfX
        val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-5f)
        rx /= rLen; ry /= rLen; rz /= rLen

        val gpuVeh = vehicleCache.getOrLoad(vehicle, VehicleLod.LOD0)

        particles.addGroundShadowQuad(
            wx, wy, wz,
            rx, ry, rz,
            nfX, nfY, nfZ,
            upX, upY, upZ,
            gpuVeh.shadowHalfWidth, gpuVeh.shadowHalfLength, 0.72f
        )

        val clampedVisualHeave = max(-0.02f, snapshot.suspensionOffset * 0.16f)
        modelMatrix[0] = rx; modelMatrix[1] = ry; modelMatrix[2] = rz; modelMatrix[3] = 0f
        modelMatrix[4] = upX; modelMatrix[5] = upY; modelMatrix[6] = upZ; modelMatrix[7] = 0f
        modelMatrix[8] = nfX; modelMatrix[9] = nfY; modelMatrix[10] = nfZ; modelMatrix[11] = 0f
        modelMatrix[12] = wx + upX * clampedVisualHeave
        modelMatrix[13] = wy + upY * clampedVisualHeave
        modelMatrix[14] = wz + upZ * clampedVisualHeave
        modelMatrix[15] = 1f

        if (abs(snapshot.driftAngle) > 0.2f) {
            Matrix.rotateM(modelMatrix, 0, -snapshot.driftAngle * 0.58f, 0f, 1f, 0f)
        }
        val appliedRoll = if (vehicle.type == com.example.model.VehicleType.BIKE) {
            snapshot.rollDeg
        } else {
            (snapshot.rollDeg * 0.68f).coerceIn(-6.5f, 6.5f)
        }
        if (abs(appliedRoll) > 0.08f) {
            Matrix.rotateM(modelMatrix, 0, appliedRoll, 0f, 0f, 1f)
        }
        if (abs(snapshot.pitchDeg) > 0.08f) {
            Matrix.rotateM(modelMatrix, 0, snapshot.pitchDeg, 1f, 0f, 0f)
        }

        vehicleDrawer.draw(
            wp = wp,
            gpuModel = gpuVeh,
            baseModelMatrix = modelMatrix,
            viewProjMatrix = viewProjMatrix,
            steerInput = snapshot.steerInput,
            rollDeg = appliedRoll,
            wheelSpinRad = snapshot.wheelSpinRad,
            isBraking = snapshot.isBraking,
            isNitro = snapshot.isNitroActive,
            alpha = 1.0f
        )
    }

    private fun emitVehicleParticles(dt: Float, quality: QualitySettings) {
        val cap = quality.maxActiveParticles

        // Immediate burst on collision events (LIGHT sparks, HEAVY sparks+smoke, SEVERE wreck burst)
        if (localSnapshot.collisionEventId != lastHandledCollisionId) {
            lastHandledCollisionId = localSnapshot.collisionEventId
            val sev = localSnapshot.collisionSeverityOrdinal
            if (sev >= 1) {
                val ix = localSnapshot.impactX
                val iy = localSnapshot.impactY + 0.45f
                val iz = localSnapshot.impactZ
                val sparkCount = when (sev) {
                    3 -> 28
                    2 -> 16
                    else -> 8
                }
                for (k in 0 until sparkCount) {
                    val ang = (k.toFloat() / sparkCount) * 6.283f
                    val spd = 3.5f + (k % 5) * 1.4f
                    particles.spawn(
                        ix, iy, iz,
                        cos(ang) * spd, 2.5f + (k % 3) * 1.3f, sin(ang) * spd,
                        0.14f, 0.36f,
                        1.0f, if (sev == 3) 0.48f else 0.78f, 0.16f, 0.96f,
                        activeCap = cap
                    )
                }
                if (sev >= 2) {
                    val smokeCount = if (sev == 3) 14 else 6
                    for (k in 0 until smokeCount) {
                        val ang = (k.toFloat() / smokeCount) * 6.283f
                        particles.spawn(
                            ix + cos(ang) * 0.45f, iy + 0.35f, iz + sin(ang) * 0.45f,
                            cos(ang) * 1.8f, 2.2f + (k % 2) * 0.9f, sin(ang) * 1.8f,
                            0.65f, 0.78f,
                            0.28f, 0.28f, 0.30f, 0.78f,
                            activeCap = cap
                        )
                    }
                }
            }
        }

        particleEmitAccum += dt
        if (particleEmitAccum < quality.particleEmitIntervalSec) return
        particleEmitAccum = 0f

        val trackLen = localSnapshot.trackLength.coerceAtLeast(1f)
        trackSpline.sampleAtNormalized(localSnapshot.playerZ / trackLen, sampleScratch)
        val wx: Float
        val wy: Float
        val wz: Float
        val fwdX: Float
        val fwdY: Float
        val fwdZ: Float
        val rightX: Float
        val rightZ: Float
        if (localSnapshot.hasWorldPose) {
            wx = localSnapshot.worldX
            wy = localSnapshot.worldY
            wz = localSnapshot.worldZ
            fwdX = sin(localSnapshot.headingRad)
            fwdY = sampleScratch.tanY
            fwdZ = cos(localSnapshot.headingRad)
            rightX = cos(localSnapshot.headingRad)
            rightZ = -sin(localSnapshot.headingRad)
        } else {
            val latMeters = localSnapshot.playerX * sampleScratch.halfWidth
            wx = sampleScratch.posX + sampleScratch.rightX * latMeters
            wy = sampleScratch.posY + sampleScratch.rightY * latMeters
            wz = sampleScratch.posZ + sampleScratch.rightZ * latMeters
            fwdX = sampleScratch.tanX
            fwdY = sampleScratch.tanY
            fwdZ = sampleScratch.tanZ
            rightX = sampleScratch.rightX
            rightZ = sampleScratch.rightZ
        }

        // Damaged engine smoke (< 50% integrity)
        if (localSnapshot.integrityPercent < 50f || localSnapshot.isWrecked) {
            val dark = if (localSnapshot.isWrecked) 0.20f else 0.42f
            particles.spawn(
                wx + fwdX * 0.9f, wy + 0.75f, wz + fwdZ * 0.9f,
                -fwdX * 1.2f, 2.4f, -fwdZ * 1.2f,
                0.48f, 0.65f,
                dark, dark, dark, 0.70f,
                activeCap = cap
            )
        }

        // Off-track dust / gravel spray behind tires
        if (localSnapshot.isOffTrack && localSnapshot.speedKmh > 28f) {
            val rearX = wx - fwdX * 1.35f + sampleScratch.upX * 0.18f
            val rearY = wy - fwdY * 1.35f + sampleScratch.upY * 0.18f
            val rearZ = wz - fwdZ * 1.35f + sampleScratch.upZ * 0.18f
            particles.spawn(
                rearX - rightX * 0.65f, rearY, rearZ - rightZ * 0.65f,
                -fwdX * 1.6f, 1.5f, -fwdZ * 1.6f,
                0.38f, 0.46f,
                0.62f, 0.54f, 0.40f, 0.62f,
                activeCap = cap
            )
            particles.spawn(
                rearX + rightX * 0.65f, rearY, rearZ + rightZ * 0.65f,
                -fwdX * 1.6f, 1.5f, -fwdZ * 1.6f,
                0.38f, 0.46f,
                0.62f, 0.54f, 0.40f, 0.62f,
                activeCap = cap
            )
        }

        // Drift Tire Smoke
        if (localSnapshot.isDrifting && localSnapshot.speedKmh > 65f) {
            val rearX = wx - fwdX * 1.4f + sampleScratch.upX * 0.25f
            val rearY = wy - fwdY * 1.4f + sampleScratch.upY * 0.25f
            val rearZ = wz - fwdZ * 1.4f + sampleScratch.upZ * 0.25f
            particles.spawn(
                rearX - rightX * 0.7f, rearY, rearZ - rightZ * 0.7f,
                0f, 1.1f, 0f, 0.42f, 0.48f,
                0.88f, 0.90f, 0.94f, 0.55f,
                activeCap = cap
            )
            particles.spawn(
                rearX + rightX * 0.7f, rearY, rearZ + rightZ * 0.7f,
                0f, 1.1f, 0f, 0.42f, 0.48f,
                0.88f, 0.90f, 0.94f, 0.55f,
                activeCap = cap
            )
        }

        // Nitro Exhaust Flame Plumes anchored to model exhaust offsets
        if (localSnapshot.isNitroActive || localSnapshot.isDriftBoostActive) {
            val gpuVeh = vehicleCache.getOrLoad(playerVehicle, VehicleLod.LOD0)
            val r = if (localSnapshot.isNitroActive) 0.15f else 1.0f
            val g = if (localSnapshot.isNitroActive) 0.85f else 0.72f
            val b = if (localSnapshot.isNitroActive) 1.0f else 0.15f
            val offsets = gpuVeh.exhaustOffsets
            if (offsets.isNotEmpty()) {
                for (i in offsets.indices) {
                    val off = offsets[i]
                    val fx = wx + rightX * off.first + sampleScratch.upX * off.second + fwdX * off.third
                    val fy = wy + sampleScratch.upY * off.second + fwdY * off.third
                    val fz = wz + rightZ * off.first + sampleScratch.upZ * off.second + fwdZ * off.third
                    particles.spawn(
                        fx, fy, fz,
                        -fwdX * 4f, 0.3f, -fwdZ * 4f,
                        0.18f, 0.45f,
                        r, g, b, 0.95f,
                        activeCap = cap
                    )
                }
            } else {
                val backDist = gpuVeh.shadowHalfLength
                val fx = wx - fwdX * backDist + sampleScratch.upX * 0.38f
                val fy = wy - fwdY * backDist + sampleScratch.upY * 0.38f
                val fz = wz - fwdZ * backDist + sampleScratch.upZ * 0.38f
                particles.spawn(
                    fx, fy, fz,
                    -fwdX * 4f, 0.3f, -fwdZ * 4f,
                    0.18f, 0.45f,
                    r, g, b, 0.95f,
                    activeCap = cap
                )
            }
        }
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

    private fun drawMesh(wp: WorldProgram, gpuMesh: GpuMesh) {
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

    private fun uploadMesh(cpu: CpuMeshData): GpuMesh {
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        val vboId = ids[0]
        val iboId = ids[1]

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            cpu.vertices.size * 4,
            cpu.toVertexBuffer(),
            GLES20.GL_STATIC_DRAW
        )

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, iboId)
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            cpu.indices.size * 2,
            cpu.toIndexBuffer(),
            GLES20.GL_STATIC_DRAW
        )

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        return GpuMesh(vboId, iboId, cpu.indexCount)
    }

    private fun computeLightningPulse(runTime: Float): Float {
        if (!track.hasLightning) return 0f
        val cycle = runTime % 5.4f
        return when {
            cycle in 0.0f..0.09f -> 0.85f
            cycle in 0.14f..0.22f -> 0.55f
            else -> 0f
        }
    }

    fun release() {
        surfaceReleased = true
        for (chunk in gpuChunks) {
            chunk.release()
        }
        gpuChunks = emptyList()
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
        private const val TAG = "ApexGlRenderer"
    }
}
