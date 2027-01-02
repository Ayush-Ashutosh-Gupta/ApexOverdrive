package com.example.engine.gl

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.util.Log
import android.view.View
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.boat.BoatMeshBuilder
import com.example.engine.boat.BoatSceneDrawer
import com.example.engine.boat.GpuBoatModel
import com.example.engine.gl.vehicle.GpuVehicleModel
import com.example.engine.gl.vehicle.VehicleGpuCache
import com.example.engine.gl.vehicle.VehicleSceneDrawer
import com.example.model.Aircraft
import com.example.model.Boat
import com.example.model.Vehicle
import com.example.model.VehicleType
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private class ShowroomGlRenderer(
    private val appContext: Context,
    initialVehicle: Vehicle?,
    initialAircraft: Aircraft? = null,
    initialBoat: Boat? = null
) : GLSurfaceView.Renderer {

    private val pendingVehicle = AtomicReference<Vehicle?>(initialVehicle)
    private val pendingAircraft = AtomicReference<Aircraft?>(initialAircraft)
    private val pendingBoat = AtomicReference<Boat?>(initialBoat)

    private var activeGpuModel: GpuVehicleModel? = null
    private var activeVehicleId: String = ""

    private var activeAircraftModel: GpuAircraftModel? = null
    private var activeAircraftId: String = ""

    private var activeBoatModel: GpuBoatModel? = null
    private var activeBoatId: String = ""

    // Thread-safe touch drag accumulators (scaled x1000 fixed-point to avoid boxed allocations)
    private val pendingDragYawMilli = AtomicInteger(0)
    private val pendingDragPitchMilli = AtomicInteger(0)
    private val lastDragNanos = AtomicLong(0L)

    private var worldProg: WorldProgram? = null
    private val vehicleCache = VehicleGpuCache(appContext)
    private val sceneDrawer = VehicleSceneDrawer()
    private val aircraftDrawer = AircraftSceneDrawer()
    private val boatDrawer = BoatSceneDrawer()

    private var turntableVbo = 0
    private var turntableIbo = 0
    private var turntableIndexCount = 0

    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    private var aspect = 1.6f
    private var lastNanos = 0L
    private var yawDeg = 32f
    private var pitchDeg = 15.5f
    private var wheelSpinRad = 0f
    private var propSpinDeg = 0f
    private var switchEase = 1.0f

    fun setVehicle(v: Vehicle) {
        pendingAircraft.set(null)
        pendingBoat.set(null)
        pendingVehicle.set(v)
    }

    fun setAircraft(a: Aircraft) {
        pendingVehicle.set(null)
        pendingBoat.set(null)
        pendingAircraft.set(a)
    }

    fun setBoat(b: Boat) {
        pendingVehicle.set(null)
        pendingAircraft.set(null)
        pendingBoat.set(b)
    }

    fun onUserDrag(deltaX: Float, deltaY: Float) {
        pendingDragYawMilli.addAndGet((deltaX * 320f).toInt())
        pendingDragPitchMilli.addAndGet((deltaY * 140f).toInt())
        lastDragNanos.set(System.nanoTime())
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.048f, 0.056f, 0.076f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        GLES20.glFrontFace(GLES20.GL_CCW)

        worldProg = GlShaders.createWorldProgram()
        val accent = pendingBoat.get()?.accentColor ?: pendingAircraft.get()?.accentColor ?: pendingVehicle.get()?.accentColor
        uploadTurntableDisc(accent?.red ?: 0.22f, accent?.green ?: 0.74f, accent?.blue ?: 0.98f)
        activeVehicleId = ""
        activeGpuModel = null
        activeAircraftId = ""
        activeAircraftModel = null
        activeBoatId = ""
        activeBoatModel = null
        lastNanos = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        aspect = w.toFloat() / h.toFloat()
        GLES20.glViewport(0, 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastNanos = now

        val targetBoat = pendingBoat.get()
        val targetAircraft = if (targetBoat == null) pendingAircraft.get() else null
        val targetVeh = if (targetBoat == null && targetAircraft == null) pendingVehicle.get() else null

        if (targetBoat != null) {
            if (activeGpuModel != null) {
                activeGpuModel = null
                activeVehicleId = ""
            }
            if (activeAircraftModel != null) {
                activeAircraftModel?.release()
                activeAircraftModel = null
                activeAircraftId = ""
            }
            if (targetBoat.id != activeBoatId) {
                activeBoatModel?.release()
                activeBoatModel = BoatMeshBuilder.uploadToGpu(targetBoat)
                activeBoatId = targetBoat.id
                uploadTurntableDisc(
                    targetBoat.accentColor.red,
                    targetBoat.accentColor.green,
                    targetBoat.accentColor.blue
                )
                switchEase = 0.0f
            }
        } else if (targetAircraft != null) {
            if (activeGpuModel != null) {
                activeGpuModel = null
                activeVehicleId = ""
            }
            if (activeBoatModel != null) {
                activeBoatModel?.release()
                activeBoatModel = null
                activeBoatId = ""
            }
            if (targetAircraft.id != activeAircraftId) {
                activeAircraftModel?.release()
                activeAircraftModel = AircraftMeshBuilder.uploadToGpuFromGlb(appContext, targetAircraft)
                if (activeAircraftModel == null) {
                    android.util.Log.e("ApexAircraft", "GLB load failed for ${targetAircraft.id}; using procedural fallback")
                    activeAircraftModel = AircraftMeshBuilder.uploadToGpu(targetAircraft)
                }
                activeAircraftId = targetAircraft.id
                uploadTurntableDisc(
                    targetAircraft.accentColor.red,
                    targetAircraft.accentColor.green,
                    targetAircraft.accentColor.blue
                )
                switchEase = 0.0f
            }
        } else if (targetVeh != null) {
            if (activeAircraftModel != null) {
                activeAircraftModel?.release()
                activeAircraftModel = null
                activeAircraftId = ""
            }
            if (activeBoatModel != null) {
                activeBoatModel?.release()
                activeBoatModel = null
                activeBoatId = ""
            }
            if (targetVeh.id != activeVehicleId) {
                // Showroom strictly keeps 1 vehicle in GPU memory at a time
                activeGpuModel = vehicleCache.getOrLoadExclusiveShowroom(targetVeh)
                activeVehicleId = targetVeh.id
                uploadTurntableDisc(
                    targetVeh.accentColor.red,
                    targetVeh.accentColor.green,
                    targetVeh.accentColor.blue
                )
                switchEase = 0.0f
            }
        }
        switchEase = (switchEase + dt * 4.5f).coerceIn(0f, 1f)

        val dragYaw = pendingDragYawMilli.getAndSet(0) / 1000f
        val dragPitch = pendingDragPitchMilli.getAndSet(0) / 1000f
        if (dragYaw != 0f || dragPitch != 0f) {
            yawDeg = (yawDeg + dragYaw) % 360f
            if (yawDeg < 0f) yawDeg += 360f
            pitchDeg = (pitchDeg + dragPitch).coerceIn(5f, 42f)
        } else {
            val idleSec = (now - lastDragNanos.get()) / 1_000_000_000f
            if (idleSec > 1.8f) {
                yawDeg = (yawDeg + dt * 18f) % 360f
                pitchDeg += (15.5f - pitchDeg) * (dt * 2.4f).coerceAtMost(1f)
            }
        }
        wheelSpinRad = (wheelSpinRad + dt * 1.45f) % RenderWorldSnapshot.WHEEL_WRAP_RAD
        propSpinDeg = (propSpinDeg + dt * 1080f) % 360f

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val wp = worldProg ?: return

        val isBoat = activeBoatModel != null
        val isAircraft = activeAircraftModel != null
        val isBike = activeGpuModel?.vehicleType == VehicleType.BIKE
        val baseDist = when {
            isBoat -> 6.65f
            isAircraft -> (activeAircraftModel?.modelExtent ?: 10f) * 1.4f
            isBike -> 3.45f
            else -> 5.85f
        }
        val easedDist = baseDist + (1f - switchEase) * 0.65f
        val pitchRad = pitchDeg * (PI.toFloat() / 180f)
        val camY = (if (isAircraft) 0.72f else if (isBoat) 0.56f else 0.48f) + sin(pitchRad) * easedDist
        val camZ = cos(pitchRad) * easedDist
        val lookY = when {
            isBoat -> 0.55f
            isAircraft -> 0.85f
            isBike -> 0.78f
            else -> 0.54f
        }

        Matrix.perspectiveM(projMatrix, 0, 36f, aspect, 0.3f, 60f)
        Matrix.setLookAtM(
            viewMatrix, 0,
            0f, camY, camZ,
            0f, lookY, 0f,
            0f, 1f, 0f
        )
        Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES20.glUseProgram(wp.programId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, vehicleCache.getDefaultWhiteTextureId())
        GLES20.glUniform1i(wp.uTexture, 0)

        GLES20.glUniform3f(wp.uCameraPos, 0f, camY, camZ)
        GLES20.glUniform3f(wp.uSunDir, 0.52f, 0.78f, 0.50f)
        GLES20.glUniform3f(wp.uSunColor, 1.12f, 1.08f, 1.02f)
        GLES20.glUniform3f(wp.uSkyAmbient, 0.42f, 0.46f, 0.56f)
        GLES20.glUniform3f(wp.uGroundAmbient, 0.14f, 0.15f, 0.19f)
        GLES20.glUniform3f(wp.uFogColor, 0.048f, 0.056f, 0.076f)
        GLES20.glUniform1f(wp.uFogDensity, 0.010f)
        GLES20.glUniform1f(wp.uWetness, 0.32f)
        GLES20.glUniform1f(wp.uAlpha, 1.0f)
        GLES20.glUniform1f(wp.uEmissionScale, 1.0f)
        GLES20.glUniform1f(wp.uLightningFlash, 0f)
        GLES20.glUniform1f(wp.uSpecularScale, 1.10f)

        // Draw Turntable Platform
        GLES20.glUniformMatrix4fv(wp.uModelMatrix, 1, false, identityMatrix, 0)
        GLES20.glUniformMatrix4fv(wp.uMvpMatrix, 1, false, viewProjMatrix, 0)
        drawVbo(wp, turntableVbo, turntableIbo, turntableIndexCount)

        val boatModel = activeBoatModel
        if (boatModel != null) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, 0.52f, 0f)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            val scaleEase = (0.94f + 0.06f * switchEase) * boatModel.showroomScale
            Matrix.scaleM(modelMatrix, 0, scaleEase, scaleEase, scaleEase)

            val showroomRudder = sin(yawDeg * PI.toFloat() / 90f) * 0.45f
            boatDrawer.draw(
                wp = wp,
                gpuModel = boatModel,
                baseModelMatrix = modelMatrix,
                viewProjMatrix = viewProjMatrix,
                rudderAngle = showroomRudder,
                isBoosting = false,
                alpha = 1.0f
            )
            return
        }

        val airModel = activeAircraftModel
        if (airModel != null) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, 0.88f, 0f)
            Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
            val scaleEase = (0.94f + 0.06f * switchEase) * airModel.showroomScale
            Matrix.scaleM(modelMatrix, 0, scaleEase, scaleEase, scaleEase)

            aircraftDrawer.draw(
                wp = wp,
                gpuModel = airModel,
                baseModelMatrix = modelMatrix,
                viewProjMatrix = viewProjMatrix,
                propSpinDeg = propSpinDeg,
                gearDeployFraction = 1.0f,
                emissionBoost = 1.45f,
                alpha = 1.0f
            )
            return
        }

        // Draw Spinning Vehicle through unified scene hierarchy drawer
        val gpuModel = activeGpuModel ?: return
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        val scaleEase = 0.94f + 0.06f * switchEase
        if (scaleEase < 0.999f) {
            Matrix.scaleM(modelMatrix, 0, scaleEase, scaleEase, scaleEase)
        }

        val steerInput = sin(yawDeg * PI.toFloat() / 90f) * 0.56f
        val showroomBikeLean = if (isBike) steerInput * 7.5f else 0f

        sceneDrawer.draw(
            wp = wp,
            gpuModel = gpuModel,
            baseModelMatrix = modelMatrix,
            viewProjMatrix = viewProjMatrix,
            steerInput = steerInput,
            rollDeg = showroomBikeLean,
            wheelSpinRad = wheelSpinRad,
            isBraking = false,
            isNitro = true,
            alpha = 1.0f,
            showroomLightsBoost = 1.45f
        )
    }

    private fun uploadTurntableDisc(ar: Float, ag: Float, ab: Float) {
        if (turntableVbo != 0 || turntableIbo != 0) {
            GLES20.glDeleteBuffers(2, intArrayOf(turntableVbo, turntableIbo), 0)
            turntableVbo = 0
            turntableIbo = 0
        }

        val mb = MeshBuilder(160, 320)
        val sides = 40
        val rad = 2.85f
        val step = (2.0 * PI / sides).toFloat()
        val cIdx = mb.addVertex(0f, 0f, 0f, 0f, 1f, 0f, 0.5f, 0.5f, 0.14f, 0.16f, 0.22f, 0.85f)
        for (i in 0..sides) {
            val a = i * step
            mb.addVertex(cos(a) * rad, 0f, sin(a) * rad, 0f, 1f, 0f, 0.5f, 0.5f, 0.07f, 0.08f, 0.12f, 0.65f)
        }
        for (i in 1..sides) {
            mb.addTriangle(cIdx, i + 1, i)
        }

        val rInner = 2.85f
        val rOuter = 2.94f
        val base = mb.vertexCount
        for (i in 0..sides) {
            val a = i * step
            mb.addVertex(cos(a) * rInner, 0.015f, sin(a) * rInner, 0f, 1f, 0f, 0.5f, 0.5f, ar, ag, ab, 1.55f)
            mb.addVertex(cos(a) * rOuter, 0.015f, sin(a) * rOuter, 0f, 1f, 0f, 0.5f, 0.5f, ar, ag, ab, 1.55f)
        }
        for (i in 0 until sides) {
            val v0 = base + i * 2
            val v1 = v0 + 1
            val v2 = v0 + 2
            val v3 = v0 + 3
            mb.addTriangle(v0, v2, v1)
            mb.addTriangle(v1, v2, v3)
        }

        val cpu = mb.build()
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)
        turntableVbo = ids[0]; turntableIbo = ids[1]; turntableIndexCount = cpu.indexCount
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, turntableVbo)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, cpu.vertices.size * 4, cpu.toVertexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, turntableIbo)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, cpu.indices.size * 2, cpu.toIndexBuffer(), GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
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

    fun release() {
        activeGpuModel = null
        activeAircraftModel?.release()
        activeAircraftModel = null
        activeBoatModel?.release()
        activeBoatModel = null
        vehicleCache.release()
        if (turntableVbo != 0 || turntableIbo != 0) {
            GLES20.glDeleteBuffers(2, intArrayOf(turntableVbo, turntableIbo), 0)
            turntableVbo = 0; turntableIbo = 0
        }
        worldProg?.let { GLES20.glDeleteProgram(it.programId) }
        worldProg = null
    }
}

@Composable
fun Showroom3DViewport(
    vehicle: Vehicle,
    modifier: Modifier = Modifier
) {
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }
    if (isRobolectric) return

    val context = LocalContext.current.applicationContext
    val renderer = remember(context) { ShowroomGlRenderer(context, initialVehicle = vehicle, initialAircraft = null, initialBoat = null) }

    LaunchedEffect(vehicle.id) {
        renderer.setVehicle(vehicle)
    }

    Showroom3DSurfaceContainer(renderer = renderer, modifier = modifier)
}

@Composable
fun Showroom3DViewport(
    aircraft: Aircraft,
    modifier: Modifier = Modifier
) {
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }
    if (isRobolectric) return

    val context = LocalContext.current.applicationContext
    val renderer = remember(context) { ShowroomGlRenderer(context, initialVehicle = null, initialAircraft = aircraft, initialBoat = null) }

    LaunchedEffect(aircraft.id) {
        renderer.setAircraft(aircraft)
    }

    Showroom3DSurfaceContainer(renderer = renderer, modifier = modifier)
}

@Composable
fun Showroom3DViewport(
    boat: Boat,
    modifier: Modifier = Modifier
) {
    val isRobolectric = remember { Build.FINGERPRINT.contains("robolectric", ignoreCase = true) }
    if (isRobolectric) return

    val context = LocalContext.current.applicationContext
    val renderer = remember(context) { ShowroomGlRenderer(context, initialVehicle = null, initialAircraft = null, initialBoat = boat) }

    LaunchedEffect(boat.id) {
        renderer.setBoat(boat)
    }

    Showroom3DSurfaceContainer(renderer = renderer, modifier = modifier)
}

@Composable
private fun Showroom3DSurfaceContainer(
    renderer: ShowroomGlRenderer,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var glView by remember { mutableStateOf<GLSurfaceView?>(null) }

    DisposableEffect(lifecycleOwner, glView) {
        val obs = LifecycleEventObserver { _, event ->
            val v = glView ?: return@LifecycleEventObserver
            try {
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> v.onPause()
                    Lifecycle.Event.ON_RESUME -> v.onResume()
                    else -> Unit
                }
            } catch (t: Throwable) {
                Log.w("ApexShowroom3D", "Lifecycle warning", t)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    DisposableEffect(Unit) {
        onDispose {
            val v = glView
            if (v != null) {
                try {
                    v.queueEvent { renderer.release() }
                    v.onPause()
                } catch (_: Throwable) {
                }
            }
        }
    }

    Box(
        modifier = modifier.pointerInput(Unit) {
            detectDragGestures { change, dragAmount ->
                change.consume()
                renderer.onUserDrag(dragAmount.x, dragAmount.y)
            }
        }
    ) {
        AndroidView(
            factory = { ctx ->
                GLSurfaceView(ctx).apply {
                    setEGLContextClientVersion(2)
                    setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                    setRenderer(renderer)
                    renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    glView = this
                }
            },
            modifier = Modifier.matchParentSize()
        )
    }
}
