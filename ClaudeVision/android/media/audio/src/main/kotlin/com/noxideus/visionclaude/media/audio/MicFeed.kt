package com.noxideus.visionclaude.media.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.TimeUnit

/**
 * The app's own microphone for the recognizer (`RecognizerIntent.EXTRA_AUDIO_SOURCE`, API 33+), as iOS
 * taps the mic and appends its buffers to the recognition request (PARITY E4).
 *
 * The mic keeps recording across the recognizer sessions of one utterance. Between sessions the audio
 * waits in memory and goes to the next session first, so a recognizer that stops at a short pause loses
 * no words when it is started again.
 *
 * Main thread only. Each recording has its own reader and writer threads; only its writer ever writes
 * or closes a pipe's write end. It runs on any API level; recognizers read it from API 33.
 */
internal class MicFeed(private val context: Context, private val micRoute: MicRoute) {

    private var recording: Recording? = null

    /** The glasses' mic came or went while recording: the recording follows (PARITY G3). */
    private val routeListener: (AudioDeviceInfo?) -> Unit = { input -> recording?.prefer(input) }
    private var readEnd: ParcelFileDescriptor? = null

    /** A recognizer session is reading from this feed. */
    val isAttached: Boolean get() = readEnd != null

    /**
     * Starts recording if needed and returns the read end of a new pipe for the next recognizer
     * session: 16 kHz mono 16-bit PCM, the audio kept since the last session first. Null when the
     * mic can't be opened.
     */
    fun attach(): ParcelFileDescriptor? {
        val rec = recording ?: Recording.start(context, micRoute.preferredInput)?.also {
            recording = it
            micRoute.addListener(routeListener)
        } ?: return null
        val (read, write) = try {
            ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
        } catch (e: IOException) {
            Log.w(TAG, "no pipe for the mic", e)
            return null
        }
        // Never block the writer: a full pipe means the recognizer is not reading (yet). Recognizers read
        // the feed from API 33, so the API 30 call is always there when it matters.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val fd = write.fileDescriptor
                Os.fcntlInt(fd, OsConstants.F_SETFL, Os.fcntlInt(fd, OsConstants.F_GETFL, 0) or OsConstants.O_NONBLOCK)
            } catch (e: ErrnoException) {
                Log.w(TAG, "mic pipe stays blocking", e)
            }
        }
        // The recognizer gets its own copy of the read end when the session starts; ours closes at its end.
        readEnd?.closeQuietly()
        readEnd = read
        rec.use(write)
        return read
    }

    /** Ends the session's audio, so the recognizer finishes; the mic keeps recording into memory. */
    fun detach() {
        readEnd?.closeQuietly()
        readEnd = null
        recording?.use(null)
    }

    /** Stops recording and drops the audio not yet sent. */
    fun close() {
        detach()
        recording?.stop() ?: return
        recording = null
        micRoute.removeListener(routeListener)
        Log.d(TAG, "mic closed")
    }

    /** How long the current session has left its audio unread, in ms. */
    fun stalledMs(): Long = recording?.stalledMs() ?: 0L

    private class Recording(private val record: AudioRecord) {
        private val chunks = LinkedBlockingDeque<ByteArray>()
        private val lock = Object()

        // Guarded by lock: the write end the writer should use, and the ones it must close.
        private var target: ParcelFileDescriptor? = null
        private val retired = mutableListOf<ParcelFileDescriptor>()

        @Volatile private var running = true

        /** When writes started failing because the pipe is full; 0 while the reader keeps up. */
        @Volatile private var stalledSince = 0L

        fun use(write: ParcelFileDescriptor?) = synchronized(lock) {
            target?.let(retired::add)
            target = write
            stalledSince = 0L
            lock.notifyAll()
        }

        fun stalledMs(): Long = stalledSince.let { if (it == 0L) 0L else SystemClock.elapsedRealtime() - it }

        /** Records from [input] (the glasses' Bluetooth mic), or from the default mic when null. */
        fun prefer(input: AudioDeviceInfo?) {
            val ok = record.setPreferredDevice(input)
            Log.d(TAG, "mic input ${input?.type ?: "default"}: $ok")
        }

        fun stop() {
            running = false
            try {
                record.stop()
            } catch (_: IllegalStateException) {
            }
            record.release()
            synchronized(lock) { lock.notifyAll() }
        }

        private fun readLoop() {
            val buffer = ByteArray(CHUNK_BYTES)
            while (running) {
                val n = record.read(buffer, 0, buffer.size)
                if (n < 0) {
                    if (running) Log.w(TAG, "mic read failed: $n")
                    break
                }
                if (n == 0) continue
                chunks.offerLast(buffer.copyOf(n))
                while (chunks.size > MAX_CHUNKS) chunks.pollFirst()
            }
        }

        private fun writeLoop() {
            var current: ParcelFileDescriptor? = null
            try {
                while (running) {
                    current = takeTarget(current)
                    if (current == null) {
                        // No session: keep the audio for the next one.
                        synchronized(lock) { if (running && target == null) lock.wait(CHUNK_MS) }
                        continue
                    }
                    val chunk = chunks.pollFirst(CHUNK_MS, TimeUnit.MILLISECONDS) ?: continue
                    try {
                        // A chunk is smaller than PIPE_BUF, so it is written whole or not at all.
                        Os.write(current.fileDescriptor, chunk, 0, chunk.size)
                        stalledSince = 0L
                    } catch (e: ErrnoException) {
                        chunks.offerFirst(chunk)
                        if (e.errno == OsConstants.EAGAIN) {
                            if (stalledSince == 0L) stalledSince = SystemClock.elapsedRealtime()
                            Thread.sleep(CHUNK_MS)
                        } else {
                            // EPIPE: the recognizer closed its end. The audio waits for the next session.
                            synchronized(lock) { if (target === current) target = null }
                            current.closeQuietly()
                            current = null
                        }
                    } catch (_: InterruptedIOException) {
                        chunks.offerFirst(chunk)
                    }
                }
            } catch (_: InterruptedException) {
            } finally {
                current?.closeQuietly()
                synchronized(lock) {
                    target?.closeQuietly()
                    target = null
                    retired.forEach { it.closeQuietly() }
                    retired.clear()
                }
            }
        }

        /** The write end to use now; closes the ones the main thread retired. */
        private fun takeTarget(current: ParcelFileDescriptor?): ParcelFileDescriptor? = synchronized(lock) {
            retired.forEach { it.closeQuietly() }
            retired.clear()
            if (current != null && current !== target) current.closeQuietly()
            target
        }

        companion object {
            @SuppressLint("MissingPermission") // Checked first; the session only listens once it is granted.
            fun start(context: Context, input: AudioDeviceInfo?): Recording? {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
                val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, ENCODING)
                if (min <= 0) return null
                val record = try {
                    AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, ENCODING, maxOf(min, BUFFER_BYTES))
                } catch (e: IllegalArgumentException) {
                    Log.w(TAG, "mic refused the format", e)
                    return null
                } catch (e: SecurityException) {
                    Log.w(TAG, "mic not allowed", e)
                    return null
                }
                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    record.release()
                    return null
                }
                // The glasses' mic when the router chose it; a recognizer would not follow that route (PARITY G5).
                if (input != null) record.setPreferredDevice(input)
                try {
                    record.startRecording()
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "mic did not start", e)
                }
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    record.release()
                    return null
                }
                Log.d(TAG, "mic open (${if (input != null) "Bluetooth" else "default"} input)")
                return Recording(record).also {
                    Thread(it::readLoop, "vc-mic-read").start()
                    Thread(it::writeLoop, "vc-mic-write").start()
                }
            }
        }
    }

    companion object {
        private const val TAG = "VisionClaude"
        const val SAMPLE_RATE = 16_000
        const val CHANNELS = 1
        const val ENCODING = AudioFormat.ENCODING_PCM_16BIT

        private const val CHUNK_MS = 20L
        private const val CHUNK_BYTES = (SAMPLE_RATE * 2 * CHUNK_MS / 1000).toInt()
        private const val BUFFER_BYTES = SAMPLE_RATE * 2 / 2

        /** At most 10 s of audio waits for a session. */
        private const val MAX_CHUNKS = (10_000 / CHUNK_MS).toInt()

        private fun ParcelFileDescriptor.closeQuietly() {
            try {
                close()
            } catch (_: IOException) {
            }
        }
    }
}
