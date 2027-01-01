package com.asmr.livestudio

import android.content.Context
import android.graphics.SurfaceTexture
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.pedro.encoder.input.sources.video.VideoSource
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class FocusCameraXSource(
    private val context: Context
) : VideoSource(), LifecycleOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    @Volatile
    var camera: Camera? = null
        private set

    @Volatile
    private var running = false

    @Volatile
    private var released = false

    private var cameraProvider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var cameraSurface: Surface? = null
    private var inputTexture: SurfaceTexture? = null

    private val mainExecutor = ContextCompat.getMainExecutor(context)

    private val surfaceExecutor: ExecutorService =
        Executors.newSingleThreadExecutor()

    private var lensFacing = CameraSelector.LENS_FACING_BACK

    override fun create(
        width: Int,
        height: Int,
        fps: Int,
        rotation: Int
    ): Boolean {
        if (released) return false

        return try {
            val selector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(width, height),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            preview = Preview.Builder()
                .setTargetFrameRate(Range(fps, fps))
                .setResolutionSelector(selector)
                .build()

            true
        } catch (e: Exception) {
            preview = null
            false
        }
    }

    override fun start(surfaceTexture: SurfaceTexture) {
        if (released) return

        inputTexture = surfaceTexture

        mainExecutor.execute {
            if (released) return@execute

            try {
                if (lifecycleRegistry.currentState ==
                    Lifecycle.State.DESTROYED
                ) {
                    return@execute
                }

                if (lifecycleRegistry.currentState ==
                    Lifecycle.State.INITIALIZED
                ) {
                    lifecycleRegistry.handleLifecycleEvent(
                        Lifecycle.Event.ON_CREATE
                    )
                }

                if (lifecycleRegistry.currentState ==
                    Lifecycle.State.CREATED
                ) {
                    lifecycleRegistry.handleLifecycleEvent(
                        Lifecycle.Event.ON_START
                    )
                }

                if (preview == null) {
                    preview = Preview.Builder().build()
                }

                val texture = surfaceTexture
                val previewUseCase = preview ?: return@execute

                texture.setDefaultBufferSize(width, height)

                previewUseCase.setSurfaceProvider { request ->

                    val surface = Surface(texture)
                    cameraSurface = surface

                    request.provideSurface(
                        surface,
                        surfaceExecutor
                    ) {
                        if (cameraSurface === surface) {
                            cameraSurface = null
                        }
                        surface.release()
                    }
                }

                val providerFuture =
                    ProcessCameraProvider.getInstance(context)

                providerFuture.addListener({

                    if (released) return@addListener

                    try {
                        val provider = providerFuture.get()
                        cameraProvider = provider

                        provider.unbind(previewUseCase)

                        val selector = CameraSelector.Builder()
                            .requireLensFacing(lensFacing)
                            .build()

                        camera = provider.bindToLifecycle(
                            this,
                            selector,
                            previewUseCase
                        )

                        running = true

                    } catch (e: Exception) {
                        camera = null
                        running = false
                    }

                }, mainExecutor)

            } catch (e: Exception) {
                camera = null
                running = false
            }
        }
    }

    override fun stop() {
        mainExecutor.execute {
            running = false

            try {
                val provider = cameraProvider
                val useCase = preview

                if (provider != null && useCase != null) {
                    provider.unbind(useCase)
                }
            } catch (_: Exception) {
            }

            camera = null

            cameraSurface?.let {
                try {
                    it.release()
                } catch (_: Exception) {
                }
            }

            cameraSurface = null

            if (lifecycleRegistry.currentState ==
                Lifecycle.State.STARTED
            ) {
                lifecycleRegistry.handleLifecycleEvent(
                    Lifecycle.Event.ON_STOP
                )
            }
        }
    }

    override fun release() {
        if (released) return
        released = true

        mainExecutor.execute {
            running = false

            try {
                val provider = cameraProvider
                val useCase = preview

                if (provider != null && useCase != null) {
                    provider.unbind(useCase)
                }
            } catch (_: Exception) {
            }

            camera = null

            cameraSurface?.let {
                try {
                    it.release()
                } catch (_: Exception) {
                }
            }

            cameraSurface = null
            inputTexture = null
            preview = null

            if (lifecycleRegistry.currentState !=
                Lifecycle.State.DESTROYED
            ) {
                if (lifecycleRegistry.currentState ==
                    Lifecycle.State.STARTED
                ) {
                    lifecycleRegistry.handleLifecycleEvent(
                        Lifecycle.Event.ON_STOP
                    )
                }

                lifecycleRegistry.handleLifecycleEvent(
                    Lifecycle.Event.ON_DESTROY
                )
            }

            surfaceExecutor.shutdown()
        }
    }

    override fun isRunning(): Boolean = running
}
