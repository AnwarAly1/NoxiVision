package com.noxideus.visionclaude.media.camera

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.FrameError
import com.noxideus.visionclaude.core.model.FrameSource
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.model.FrameSourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone's back camera (iOS CameraManager, PARITY C1–C8): CameraX `Preview` +
 * `ImageAnalysis` at about 1920×1080. One frame per `frameIntervalMs` becomes an
 * upright JPEG; only the latest is kept. Camera calls run on the main thread;
 * frames are encoded on a single background thread.
 */
@Singleton
class PhoneCameraSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : FrameSource, CameraPreviewHost {

    override val type = FrameSourceType.PHONE

    private val _status = MutableStateFlow<FrameSourceStatus>(FrameSourceStatus.Disconnected)
    override val status: StateFlow<FrameSourceStatus> = _status.asStateFlow()

    private val latest = AtomicReference<ByteArray?>(null)
    private val throttle = FrameThrottle()

    @Volatile
    private var config = FrameConfig()

    @Volatile
    private var running = false

    private val frameExecutor: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "vc-camera-frames") }

    // Main thread only.
    private var owner: SessionLifecycleOwner? = null
    private var camera: Camera? = null
    private var attachedSurface: Preview.SurfaceProvider? = null

    private val resolution = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(Size(TARGET_WIDTH, TARGET_HEIGHT), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
        )
        .build()

    private val preview: Preview = Preview.Builder().setResolutionSelector(resolution).build()

    private val analysis: ImageAnalysis = ImageAnalysis.Builder()
        .setResolutionSelector(resolution)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
        .build()
        .also { it.setAnalyzer(frameExecutor, ::analyze) }

    override suspend fun start(config: FrameConfig) = withContext(Dispatchers.Main.immediate) {
        this@PhoneCameraSource.config = config.coerced()
        if (running) return@withContext
        running = true
        throttle.reset()
        _status.value = FrameSourceStatus.Connecting
        try {
            val owner = owner ?: SessionLifecycleOwner().also { owner = it }
            if (camera == null) {
                val provider = ProcessCameraProvider.awaitInstance(context)
                if (!running) return@withContext
                camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis).also {
                    it.cameraInfo.cameraState.observe(owner, ::onCameraState)
                }
            }
            owner.resume()
            // A quick stop and start can leave CameraX in the same state, which LiveData does not deliver again.
            camera?.cameraInfo?.cameraState?.value?.let(::onCameraState)
            Log.d(TAG, "camera started (${this@PhoneCameraSource.config})")
        } catch (e: CancellationException) {
            // Cancelled before the camera was bound (for example, the screen closed): the next start retries.
            running = false
            owner?.pause()
            _status.value = FrameSourceStatus.Disconnected
            throw e
        } catch (e: IllegalArgumentException) {
            // No camera matches the back-camera selector.
            fail(FrameError.NO_CAMERA, e)
        } catch (e: Exception) {
            fail(FrameError.OTHER, e)
        }
    }

    override suspend fun stop() = withContext(Dispatchers.Main.immediate) {
        if (!running) return@withContext
        running = false
        owner?.pause()
        latest.set(null)
        _status.value = FrameSourceStatus.Disconnected
        Log.d(TAG, "camera stopped")
    }

    override fun latestJpeg(): ByteArray? = latest.get()

    override fun attachPreview(surfaceProvider: Preview.SurfaceProvider) {
        attachedSurface = surfaceProvider
        preview.surfaceProvider = surfaceProvider
    }

    override fun detachPreview(surfaceProvider: Preview.SurfaceProvider) {
        if (attachedSurface !== surfaceProvider) return
        attachedSurface = null
        preview.surfaceProvider = null
    }

    private fun fail(error: FrameError, cause: Exception) {
        Log.w(TAG, "camera unavailable: $error", cause)
        running = false
        owner?.pause()
        latest.set(null)
        _status.value = FrameSourceStatus.Error(error)
    }

    /** Maps CameraX state to the source status; CameraX reopens the camera after recoverable errors. */
    private fun onCameraState(state: CameraState) {
        if (!running) return
        val error = state.error
        _status.value = when {
            error != null -> FrameSourceStatus.Error(error.code.toFrameError())
            state.type == CameraState.Type.OPEN -> FrameSourceStatus.Connected
            else -> FrameSourceStatus.Connecting
        }
    }

    private fun analyze(image: ImageProxy) {
        try {
            val current = config
            if (!running || !throttle.shouldCapture(SystemClock.elapsedRealtime(), current.frameIntervalMs)) return
            val jpeg = JpegEncoder.encode(image.toBitmap(), image.imageInfo.rotationDegrees, current.jpegQuality)
            if (running) latest.set(jpeg)
        } catch (e: RuntimeException) {
            Log.w(TAG, "could not encode a frame", e)
        } finally {
            image.close()
        }
    }

    private fun Int.toFrameError(): FrameError = when (this) {
        CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> FrameError.IN_USE
        CameraState.ERROR_CAMERA_DISABLED -> FrameError.DISABLED
        CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> FrameError.DO_NOT_DISTURB
        else -> FrameError.OTHER
    }

    private companion object {
        const val TAG = "VisionClaude"

        /** iOS `.hd1920x1080` (PARITY C1). */
        const val TARGET_WIDTH = 1920
        const val TARGET_HEIGHT = 1080
    }
}
