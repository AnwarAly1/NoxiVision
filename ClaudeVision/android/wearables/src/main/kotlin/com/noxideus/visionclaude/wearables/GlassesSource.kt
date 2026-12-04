package com.noxideus.visionclaude.wearables

import android.util.Log
import com.meta.wearable.dat.camera.Camera
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.VideoFrame
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import com.meta.wearable.dat.core.types.RegistrationState
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.FrameError
import com.noxideus.visionclaude.core.model.FrameSource
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.model.FrameSourceType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

/** Lets the UI show the glasses' video without owning the stream. */
interface GlassesPreviewHost {
    /** The newest preview picture while a preview is shown; null before the first one. */
    val previewFrames: StateFlow<GlassesPreviewFrame?>

    fun setPreviewShown(shown: Boolean)
}

/**
 * The glasses' camera (iOS `RayBanManager` as a `FrameSource`, PARITY H5–H11):
 * registration check → camera permission (asked in Meta AI) → DAT session → camera stream
 * (HEVC, `HIGH`, 30 fps) → decoder → JPEG every `frameIntervalMs` and a live preview.
 *
 * A session that ends by itself (glasses gone, stream broken) shows the error and starts again
 * once, 3 s later; then it waits for the user (PARITY H11). Main thread, except frames.
 */
@Singleton
class GlassesSource @Inject constructor(
    private val bridge: GlassesActivityBridge,
) : FrameSource, GlassesPreviewHost {

    override val type = FrameSourceType.GLASSES

    private val _status = MutableStateFlow<FrameSourceStatus>(FrameSourceStatus.Disconnected)
    override val status: StateFlow<FrameSourceStatus> = _status.asStateFlow()

    private val latest = AtomicReference<ByteArray?>(null)

    @Volatile
    private var config = FrameConfig()

    private val _previewFrames = MutableStateFlow<GlassesPreviewFrame?>(null)
    override val previewFrames: StateFlow<GlassesPreviewFrame?> = _previewFrames.asStateFlow()
    private val previewViewers = AtomicInteger(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Copies the SDK's frames and hands them to the decoder, in order. */
    private val streamDispatcher = Executors.newSingleThreadExecutor { Thread(it, "vc-glasses-stream") }.asCoroutineDispatcher()

    private var runJob: Job? = null

    // The running attempt (main thread; the decoder is also read by the stream thread).
    private var session: DeviceSession? = null
    private var camera: Camera? = null

    @Volatile
    private var decoder: HevcDecoder? = null
    private var processor: GlassesFrameProcessor? = null

    /** The last problem reported during this attempt; it stays shown until the stream runs again. */
    private var lastError: FrameError? = null

    override suspend fun start(config: FrameConfig) = withContext(Dispatchers.Main.immediate) {
        this@GlassesSource.config = config.coerced()
        if (runJob?.isActive == true) return@withContext
        runJob = scope.launch { runWithRetry() }
    }

    override suspend fun stop() = withContext(Dispatchers.Main.immediate) {
        val job = runJob ?: return@withContext
        runJob = null
        job.cancelAndJoin()
        _status.value = FrameSourceStatus.Disconnected
        Log.d(TAG, "glasses stopped")
    }

    override fun latestJpeg(): ByteArray? = latest.get()

    override fun setPreviewShown(shown: Boolean) {
        val viewers = if (shown) previewViewers.incrementAndGet() else previewViewers.decrementAndGet().coerceAtLeast(0)
        if (viewers == 0) _previewFrames.value = null
    }

    private suspend fun runWithRetry() {
        var retried = false
        try {
            while (true) {
                val error = runOnce()
                teardown()
                Log.w(TAG, "glasses session ended: $error")
                _status.value = FrameSourceStatus.Error(error)
                if (retried || !error.retryable()) return
                retried = true
                delay(RETRY_DELAY_MS)
            }
        } finally {
            teardown()
        }
    }

    /** One attempt, from the checks to the end of the session; returns why it ended. */
    private suspend fun runOnce(): FrameError = coroutineScope {
        lastError = null
        _status.value = FrameSourceStatus.Connecting
        precheck()?.let { return@coroutineScope it }

        val created = Wearables.createSession(AutoDeviceSelector())
        val session = created.getOrNull()
            ?: return@coroutineScope created.errorOrNull()?.toFrameError() ?: FrameError.GLASSES_SDK_ERROR
        this@GlassesSource.session = session
        val ended = CompletableDeferred<FrameError>()
        var streamed = false

        // Collected before start(), so no state is missed (Meta's guide).
        launch {
            session.errors.collect { error ->
                Log.w(TAG, "glasses session error: ${error.description}")
                error.toFrameError()?.let(::showError)
            }
        }
        launch {
            var active = false
            var cameraAdded = false
            session.state.collect { state ->
                Log.d(TAG, "glasses session: $state")
                when (state) {
                    DeviceSessionState.STARTED -> {
                        active = true
                        if (!cameraAdded) {
                            cameraAdded = true
                            startCamera(session, this@coroutineScope, ended) { streamed = true }
                        }
                    }
                    DeviceSessionState.STARTING, DeviceSessionState.PAUSED, DeviceSessionState.STOPPING -> active = true
                    DeviceSessionState.STOPPED -> if (active) ended.complete(lastError ?: FrameError.GLASSES_DISCONNECTED)
                    DeviceSessionState.IDLE -> Unit
                }
            }
        }
        launch {
            delay(START_TIMEOUT_MS)
            if (!streamed) ended.complete(lastError ?: FrameError.GLASSES_TIMEOUT)
        }
        session.start()

        val result = ended.await()
        coroutineContext.cancelChildren()
        result
    }

    /** Registered, and camera access granted in Meta AI (asked there if needed, PARITY H5). */
    private suspend fun precheck(): FrameError? {
        if (!GlassesSdk.ready) return FrameError.GLASSES_SDK_ERROR
        if (Wearables.registrationState.value != RegistrationState.REGISTERED) return FrameError.GLASSES_NOT_REGISTERED
        val checked = Wearables.checkPermissionStatus(Permission.CAMERA)
        val status = checked.getOrNull() ?: return checked.errorOrNull()?.toFrameError() ?: FrameError.GLASSES_SDK_ERROR
        if (status is PermissionStatus.Granted) return null
        Log.d(TAG, "asking Meta AI for the glasses camera")
        return if (bridge.requestPermission(Permission.CAMERA) is PermissionStatus.Granted) null else FrameError.GLASSES_PERMISSION_DENIED
    }

    private fun startCamera(session: DeviceSession, scope: CoroutineScope, ended: CompletableDeferred<FrameError>, onStreaming: () -> Unit) {
        val added = session.addCamera(StreamConfiguration(videoQuality = VideoQuality.HIGH, frameRate = FRAME_RATE, compressVideo = true))
        val camera = added.getOrNull() ?: run {
            ended.complete(added.errorOrNull()?.toFrameError() ?: FrameError.GLASSES_SDK_ERROR)
            return
        }
        this.camera = camera
        val processor = GlassesFrameProcessor(
            config = { config },
            previewWanted = { previewViewers.get() > 0 },
            onJpeg = latest::set,
            onPreview = { _previewFrames.value = it },
        ).also { processor = it }
        decoder = HevcDecoder(onImage = processor::onImage, onFailure = { ended.complete(FrameError.GLASSES_STREAM_FAILED) })

        val stream = camera.stream
        scope.launch {
            stream.errorStream.collect { error ->
                Log.w(TAG, "glasses stream error: ${error.description}")
                error.toFrameError()?.let(::showError)
            }
        }
        scope.launch {
            var active = false
            stream.state.collect { state ->
                Log.d(TAG, "glasses stream: $state")
                when (state.phase()) {
                    StreamPhase.STREAMING -> {
                        active = true
                        onStreaming()
                        lastError = null
                        _status.value = FrameSourceStatus.Connected
                    }
                    StreamPhase.ACTIVE -> {
                        active = true
                        if (lastError == null) _status.value = FrameSourceStatus.Connecting
                    }
                    StreamPhase.ENDED -> if (active) ended.complete(lastError ?: FrameError.GLASSES_DISCONNECTED)
                }
            }
        }
        scope.launch(streamDispatcher) { stream.videoStream.collect(::onVideoFrame) }
        stream.start().onFailure { error, _ ->
            Log.w(TAG, "glasses stream did not start: ${error.description}")
            ended.complete(error.toFrameError() ?: FrameError.GLASSES_STREAM_FAILED)
        }
    }

    /** Stream thread. */
    private fun onVideoFrame(frame: VideoFrame) {
        if (!frame.isCompressed) return
        // A copy: the SDK may reuse its buffer, and its position stays untouched.
        val source = frame.buffer.duplicate()
        val data = ByteArray(source.remaining())
        source.get(data)
        decoder?.submit(data, frame.presentationTimeUs, frame.width, frame.height)
    }

    private fun showError(error: FrameError) {
        lastError = error
        latest.set(null)
        _status.value = FrameSourceStatus.Error(error)
    }

    private fun teardown() {
        camera?.let {
            try {
                it.close()
            } catch (e: Exception) {
                Log.w(TAG, "glasses camera did not close", e)
            }
        }
        camera = null
        session?.stop()
        session = null
        decoder?.release()
        decoder = null
        processor?.shutdown()
        processor = null
        latest.set(null)
        _previewFrames.value = null
    }

    private companion object {
        const val TAG = "VisionClaude"

        /** iOS streams at 30 fps (PARITY H6). */
        const val FRAME_RATE = 30

        /** PARITY H11. */
        const val RETRY_DELAY_MS = 3_000L

        /** Waiting for the glasses to stream; then the attempt counts as timed out. */
        const val START_TIMEOUT_MS = 30_000L
    }
}
