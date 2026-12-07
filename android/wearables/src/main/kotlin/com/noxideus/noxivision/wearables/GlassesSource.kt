package com.noxideus.noxivision.wearables

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.meta.wearable.dat.camera.Camera
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.types.PhotoData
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
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSource
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesCapture
import com.noxideus.noxivision.core.model.PhotoCapture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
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
 * A session starts only once DAT reports the glasses connected, compatible and unfolded, and
 * only after the previous one reached STOPPED (Meta's lifecycle guide); until then the problem
 * shows. A session that ends by itself (glasses gone or folded, stream broken) shows the error
 * and starts again 3 s later, waiting for the glasses to come back if they are gone. Glasses that
 * just came back can refuse a session for a moment, so up to [MAX_RETRIES] attempts in a row may
 * fail before it waits for the user (PARITY H11); a session that streamed resets the count.
 *
 * DAT does not always end a session whose glasses went away (MockDeviceKit's power-off leaves it
 * STARTED, without video), so an attempt also ends when the glasses stay unavailable or the video
 * stops, and a frame older than [STALE_FRAME_MS] is never handed out. Main thread, except frames.
 */
@Singleton
class GlassesSource @Inject constructor(
    private val bridge: GlassesActivityBridge,
) : FrameSource, GlassesPreviewHost, GlassesCapture {

    override val type = FrameSourceType.GLASSES

    private val _status = MutableStateFlow<FrameSourceStatus>(FrameSourceStatus.Disconnected)
    override val status: StateFlow<FrameSourceStatus> = _status.asStateFlow()

    private val latest = AtomicReference<ByteArray?>(null)

    /** `elapsedRealtime` of the last video frame from the glasses (stream thread). */
    @Volatile
    private var lastVideoAt = 0L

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

    /** The session stopped last; DAT refuses a new one for the glasses until it is STOPPED. */
    private var stopping: DeviceSession? = null

    @Volatile
    private var decoder: HevcDecoder? = null
    private var processor: GlassesFrameProcessor? = null

    /** The last problem reported during this attempt; it stays shown until the stream runs again. */
    private var lastError: FrameError? = null

    /** The recording being written (record_video), fed from the stream thread. */
    @Volatile
    private var recorder: HevcRecorder? = null

    /** A recording the session's end closed: its length, for [stopRecording]. */
    @Volatile
    private var endedRecordingMs: Long? = null

    private val _recording = MutableStateFlow(false)
    override val recording: StateFlow<Boolean> = _recording.asStateFlow()

    /** The stream is up and sends video: a photo can be taken and a recording started. */
    @Volatile
    private var streaming = false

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

    /** Null once the video stopped: an old picture is never sent as the current one (PARITY H11). */
    override fun latestJpeg(): ByteArray? =
        latest.get()?.takeIf { SystemClock.elapsedRealtime() - lastVideoAt <= STALE_FRAME_MS }

    override fun setPreviewShown(shown: Boolean) {
        val viewers = if (shown) previewViewers.incrementAndGet() else previewViewers.decrementAndGet().coerceAtLeast(0)
        if (viewers == 0) _previewFrames.value = null
    }

    /**
     * A full photo from the glasses while they stream (DAT's `Stream.capturePhoto`): HEIC as the
     * glasses send it, or a bitmap made JPEG.
     */
    override suspend fun capturePhoto(): PhotoCapture {
        val stream = withContext(Dispatchers.Main.immediate) { camera?.stream?.takeIf { streaming } }
            ?: return PhotoCapture.Failed("the glasses are not streaming")
        val result = stream.capturePhoto()
        val data = result.getOrNull()
            ?: return PhotoCapture.Failed(result.errorOrNull()?.description ?: "the glasses did not take it")
        return withContext(Dispatchers.Default) {
            when (data) {
                is PhotoData.HEIC -> {
                    val buffer = data.data.duplicate()
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    PhotoCapture.Taken(bytes, "image/heic")
                }
                is PhotoData.Bitmap -> {
                    val out = ByteArrayOutputStream()
                    data.bitmap.compress(Bitmap.CompressFormat.JPEG, PHOTO_QUALITY, out)
                    PhotoCapture.Taken(out.toByteArray(), "image/jpeg")
                }
                else -> PhotoCapture.Failed("the glasses sent a photo format this app does not know")
            }
        }
    }

    override fun startRecording(file: FileDescriptor): Boolean {
        if (!streaming || recorder != null) return false
        endedRecordingMs = null
        recorder = HevcRecorder(file) { decoder?.videoSize }
        _recording.value = true
        Log.d(TAG, "recording started")
        return true
    }

    override suspend fun stopRecording(): Long = withContext(Dispatchers.Default) {
        val active = recorder
        recorder = null
        _recording.value = false
        val ms = active?.finish() ?: endedRecordingMs ?: 0
        endedRecordingMs = null
        Log.d(TAG, "recording stopped: $ms ms")
        ms
    }

    private suspend fun runWithRetry() {
        var retries = 0
        try {
            while (true) {
                val attempt = runOnce()
                teardown()
                Log.w(TAG, "glasses session ended: ${attempt.error}")
                _status.value = FrameSourceStatus.Error(attempt.error)
                // A drop after the glasses streamed is a new problem, with its own retries.
                if (attempt.streamed) retries = 0
                if (retries >= MAX_RETRIES || !attempt.error.retryable()) return
                retries++
                delay(RETRY_DELAY_MS)
            }
        } finally {
            teardown()
        }
    }

    /** How one attempt ended. */
    private class Attempt(val error: FrameError, val streamed: Boolean = false)

    /** One attempt, from the checks to the end of the session. */
    private suspend fun runOnce(): Attempt = coroutineScope {
        lastError = null
        precheck()?.let { return@coroutineScope Attempt(it) }
        // First, before anything else asks DAT about the glasses: on the S26 (2026-12-06) a camera
        // permission check made 1.3 s after a stop, while that session was still stopping, hung for
        // 10 s and failed, so "Hey Claude" right after a conversation went without a picture.
        awaitStopped()
        awaitGlasses()?.let { return@coroutineScope Attempt(it) }
        _status.value = FrameSourceStatus.Connecting
        cameraPermission()?.let { return@coroutineScope Attempt(it) }

        val created = Wearables.createSession(AutoDeviceSelector())
        val session = created.getOrNull()
            ?: return@coroutineScope Attempt(created.errorOrNull()?.toFrameError() ?: FrameError.GLASSES_SDK_ERROR)
        this@GlassesSource.session = session
        val ended = CompletableDeferred<FrameError>()
        var streamed = false

        // Collected before start(), so no state is missed (Meta's guide): undispatched, since
        // after Meta AI's permission answer a plain launch would only run once this suspends.
        launch(start = CoroutineStart.UNDISPATCHED) {
            session.errors.collect { error ->
                Log.w(TAG, "glasses session error: ${error.description}")
                val frameError = error.toFrameError() ?: return@collect
                showError(frameError)
                // start() refused at once (no glasses it can use): the session stays IDLE, and
                // nothing else would end the attempt before the start timeout.
                if (session.state.value == DeviceSessionState.IDLE) ended.complete(frameError)
            }
        }
        launch(start = CoroutineStart.UNDISPATCHED) {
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
        // Meta's checklist: release on STOPPED or on loss of availability.
        launch {
            GlassesSdk.knownGlasses()
                .distinctUntilChangedBy { it.availability() }
                .collectLatest { glasses ->
                    if (glasses.availability() == GlassesAvailability.READY) return@collectLatest
                    Log.w(TAG, "glasses unavailable during the session (${glasses.describe()})")
                    delay(LINK_LOSS_GRACE_MS)
                    ended.complete(lastError ?: glasses.availability().lossError())
                }
        }
        session.start()

        val result = ended.await()
        coroutineContext.cancelChildren()
        Attempt(result, streamed)
    }

    /** The SDK started and the app is registered. */
    private fun precheck(): FrameError? = when {
        !GlassesSdk.ready -> FrameError.GLASSES_SDK_ERROR
        Wearables.registrationState.value != RegistrationState.REGISTERED -> FrameError.GLASSES_NOT_REGISTERED
        else -> null
    }

    /**
     * Meta's lifecycle guide: monitor availability, and start a session once the glasses are
     * connected. Until DAT reports them connected, compatible and unfolded, the problem shows
     * (closed hinges, the drop's, or "not found") and this waits; the permission check and the
     * session would only fail. Null once they are ready; the error if they need an update first.
     */
    private suspend fun awaitGlasses(): FrameError? {
        var waited = false
        val availability = GlassesSdk.knownGlasses()
            .onEach { glasses ->
                val now = glasses.availability()
                if (now == GlassesAvailability.READY || now == GlassesAvailability.UPDATE_REQUIRED) return@onEach
                if (!waited) Log.d(TAG, "waiting for the glasses (${glasses.describe()})")
                waited = true
                val shown = (_status.value as? FrameSourceStatus.Error)?.error
                _status.value = FrameSourceStatus.Error(
                    when {
                        now == GlassesAvailability.FOLDED -> FrameError.GLASSES_HINGES_CLOSED
                        shown == null || shown == FrameError.GLASSES_HINGES_CLOSED -> FrameError.GLASSES_NOT_FOUND
                        else -> shown
                    },
                )
            }
            .map { it.availability() }
            .first { it == GlassesAvailability.READY || it == GlassesAvailability.UPDATE_REQUIRED }
        if (waited) Log.d(TAG, "glasses available: $availability")
        return if (availability == GlassesAvailability.UPDATE_REQUIRED) FrameError.GLASSES_UPDATE_REQUIRED else null
    }

    /** DAT refuses a new session while the last one has not reached STOPPED. */
    private suspend fun awaitStopped() {
        val old = stopping ?: return
        stopping = null
        val stopped = withTimeoutOrNull(STOP_TIMEOUT_MS) { old.state.first { it == DeviceSessionState.STOPPED } }
        if (stopped == null) Log.w(TAG, "the last glasses session did not stop (${old.state.value})")
    }

    /** Camera access granted in Meta AI (asked there if needed, PARITY H5). */
    private suspend fun cameraPermission(): FrameError? {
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
        var videoExpected = false
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            stream.errorStream.collect { error ->
                Log.w(TAG, "glasses stream error: ${error.description}")
                error.toFrameError()?.let(::showError)
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var active = false
            stream.state.collect { state ->
                Log.d(TAG, "glasses stream: $state")
                val streamingNow = state.phase() == StreamPhase.STREAMING
                if (streamingNow && !videoExpected) lastVideoAt = SystemClock.elapsedRealtime()
                videoExpected = streamingNow
                streaming = streamingNow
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
        // Streaming without video: the glasses went away and DAT did not end the session.
        scope.launch {
            while (true) {
                delay(STALL_CHECK_MS)
                if (!videoExpected || SystemClock.elapsedRealtime() - lastVideoAt < VIDEO_STALL_MS) continue
                val glasses = GlassesSdk.glassesNow()
                Log.w(TAG, "glasses video stopped (${glasses.describe()})")
                ended.complete(lastError ?: glasses.availability().lossError())
                break
            }
        }
        stream.start().onFailure { error, _ ->
            Log.w(TAG, "glasses stream did not start: ${error.description}")
            ended.complete(error.toFrameError() ?: FrameError.GLASSES_STREAM_FAILED)
        }
    }

    /** Stream thread. */
    private fun onVideoFrame(frame: VideoFrame) {
        lastVideoAt = SystemClock.elapsedRealtime()
        if (!frame.isCompressed) return
        // A copy: the SDK may reuse its buffer, and its position stays untouched.
        val source = frame.buffer.duplicate()
        val data = ByteArray(source.remaining())
        source.get(data)
        decoder?.submit(data, frame.presentationTimeUs, frame.width, frame.height)
        recorder?.write(data, frame.presentationTimeUs, frame.width, frame.height)
    }

    private fun showError(error: FrameError) {
        lastError = error
        latest.set(null)
        _status.value = FrameSourceStatus.Error(error)
    }

    private fun teardown() {
        streaming = false
        // A recording ends with the stream; what was written is kept for stopRecording.
        recorder?.let {
            recorder = null
            endedRecordingMs = it.finish()
            _recording.value = false
            Log.d(TAG, "recording ended with the glasses' session")
        }
        camera?.let {
            try {
                it.close()
            } catch (e: Exception) {
                Log.w(TAG, "glasses camera did not close", e)
            }
        }
        camera = null
        session?.let {
            it.stop()
            stopping = it
        }
        session = null
        decoder?.release()
        decoder = null
        processor?.shutdown()
        processor = null
        latest.set(null)
        _previewFrames.value = null
    }

    private companion object {
        const val TAG = "NoxiVision"

        /** iOS streams at 30 fps (PARITY H6). */
        const val FRAME_RATE = 30

        /** A photo the glasses send as a bitmap is saved as a JPEG of this quality. */
        const val PHOTO_QUALITY = 95

        /** PARITY H11. */
        const val RETRY_DELAY_MS = 3_000L

        /** Attempts in a row that never streamed before the user has to tap Try again. */
        const val MAX_RETRIES = 3

        /** Waiting for the glasses to stream; then the attempt counts as timed out. */
        const val START_TIMEOUT_MS = 30_000L

        /** Waiting for the last session to stop before a new one; then it is tried anyway. */
        const val STOP_TIMEOUT_MS = 5_000L

        /** Glasses unavailable this long during a session end it (a link can blink while reconnecting). */
        const val LINK_LOSS_GRACE_MS = 5_000L

        /** No video this long while streaming ends the attempt. */
        const val VIDEO_STALL_MS = 10_000L
        const val STALL_CHECK_MS = 1_000L

        /** A JPEG is handed out only while video arrived this recently. */
        const val STALE_FRAME_MS = 3_000L
    }
}
