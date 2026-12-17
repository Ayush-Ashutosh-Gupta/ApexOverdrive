package com.example.engine.gl

import android.opengl.GLSurfaceView
import android.os.Build
import android.util.Log
import android.view.SurfaceHolder
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.RacingGameWorld

/**
 * Jetpack Compose viewport wrapping a dedicated hardware OpenGL ES 2.0 GLSurfaceView
 * paced via RENDERMODE_WHEN_DIRTY + Choreographer VSYNC + TripleBufferExchange,
 * with SurfaceHolder frame-rate configuration and safe Robolectric headless fallback.
 */
@Composable
fun Race3DViewport(
    world: RacingGameWorld,
    tripleBuffer: TripleBufferExchange,
    diagnostics: PerformanceDiagnostics,
    isPaused: Boolean,
    qualityManager: AdaptiveQualityManager? = null,
    onGlViewReady: (GLSurfaceView?) -> Unit,
    onSurfaceAvailable: (SurfaceHolder?) -> Unit,
    onRenderFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isRobolectric = remember {
        Build.FINGERPRINT.contains("robolectric", ignoreCase = true)
    }

    if (isRobolectric) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(world.track.skyColorTop, world.track.skyColorBottom, world.track.roadColor1)
                    )
                )
        )
        return
    }

    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    var glSurfaceView by remember(world) { mutableStateOf<GLSurfaceView?>(null) }

    val renderer = remember(world) {
        RacingGlRenderer(
            track = world.track,
            trackSpline = world.trackSpline,
            playerVehicle = world.playerVehicle,
            rivalVehicles = world.rivals.map { it.vehicle },
            tripleBuffer = tripleBuffer,
            diagnostics = diagnostics,
            qualityManager = qualityManager,
            ghostVehicle = world.ghostPlayback?.let {
                com.example.model.VehicleCatalog.getVehicleById(it.replay.vehicleId)
            },
            context = appContext,
            onRenderFinished = onRenderFinished
        )
    }

    val surfaceCallback = remember(world) {
        object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                onSurfaceAvailable(holder)
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                onSurfaceAvailable(holder)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                onSurfaceAvailable(null)
            }
        }
    }

    // Pause / Resume GL rendering thread cleanly when paused or backgrounded
    DisposableEffect(glSurfaceView, isPaused) {
        val view = glSurfaceView
        if (view != null) {
            try {
                if (isPaused) {
                    view.onPause()
                } else {
                    view.onResume()
                    view.requestRender()
                }
            } catch (t: Throwable) {
                Log.w("ApexRace3DViewport", "GLSurfaceView pause/resume warning", t)
            }
        }
        onDispose {}
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            val view = glSurfaceView ?: return@LifecycleEventObserver
            try {
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> view.onPause()
                    Lifecycle.Event.ON_RESUME -> if (!isPaused) {
                        view.onResume()
                        view.requestRender()
                    }
                    else -> Unit
                }
            } catch (t: Throwable) {
                Log.w("ApexRace3DViewport", "Lifecycle GL error", t)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(world) {
        onDispose {
            val view = glSurfaceView
            onGlViewReady(null)
            onSurfaceAvailable(null)
            if (view != null) {
                try {
                    view.holder.removeCallback(surfaceCallback)
                    view.queueEvent {
                        renderer.release()
                    }
                    view.onPause()
                } catch (t: Throwable) {
                    Log.w("ApexRace3DViewport", "Error releasing GL resources", t)
                }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            GLSurfaceView(ctx).apply {
                setEGLContextClientVersion(2)
                setEGLConfigChooser(8, 8, 8, 8, 16, 0)
                preserveEGLContextOnPause = true
                setRenderer(renderer)
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
                holder.addCallback(surfaceCallback)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                glSurfaceView = this
                onGlViewReady(this)
            }
        },
        modifier = modifier.fillMaxSize()
    )
}
