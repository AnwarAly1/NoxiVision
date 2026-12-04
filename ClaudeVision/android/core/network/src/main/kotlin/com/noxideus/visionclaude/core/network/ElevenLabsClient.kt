package com.noxideus.visionclaude.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface ElevenLabsResult {
    /** The MP3 bytes of the whole reply. */
    class Audio(val mp3: ByteArray) : ElevenLabsResult

    /** HTTP [httpCode] other than 200, or no answer at all when null (timeout, no network). */
    data class Failed(val httpCode: Int?) : ElevenLabsResult
}

/**
 * The app's own ElevenLabs text-to-speech (PROTOCOL.md §4, PARITY F3): the same
 * request as iOS `ElevenLabsTTSClient` (`SpeechManager.swift:46-80`). Used only for
 * replies without server audio, when the user entered a key in the app.
 */
class ElevenLabsClient(
    client: OkHttpClient,
    private val baseUrl: HttpUrl = DEFAULT_BASE_URL,
) {
    // iOS `timeoutInterval = 15` is an idle timeout; the shared client's 5 s connect timeout is meant for the LAN.
    private val client = client.newBuilder()
        .connectTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        .build()

    suspend fun synthesize(apiKey: String, voiceId: String, text: String): ElevenLabsResult {
        val request = Request.Builder()
            .url(baseUrl.newBuilder().addPathSegments("v1/text-to-speech").addPathSegment(voiceId).addPathSegment("stream").build())
            .header("Content-Type", "application/json")
            .header("Accept", "audio/mpeg")
            .header("xi-api-key", apiKey)
            .post(requestBody(text).toRequestBody(JSON))
            .build()
        return try {
            client.newCall(request).await().use { response ->
                // iOS accepts exactly 200.
                if (response.code != 200) {
                    ElevenLabsResult.Failed(response.code)
                } else {
                    ElevenLabsResult.Audio(withContext(Dispatchers.IO) { response.body.bytes() })
                }
            }
        } catch (e: IOException) {
            ElevenLabsResult.Failed(httpCode = null)
        }
    }

    companion object {
        val DEFAULT_BASE_URL: HttpUrl = "https://api.elevenlabs.io".toHttpUrl()
        const val MODEL_ID = "eleven_flash_v2_5"
        private const val TIMEOUT_S = 15L
        private val JSON = "application/json".toMediaType()

        /** The iOS body, field for field. `optimize_streaming_latency` stays in the body for parity (PROTOCOL.md §4). */
        fun requestBody(text: String): String = buildJsonObject {
            put("text", text)
            put("model_id", MODEL_ID)
            putJsonObject("voice_settings") {
                put("stability", 0.5)
                put("similarity_boost", 0.75)
                put("style", 0.0)
                put("use_speaker_boost", true)
            }
            put("optimize_streaming_latency", 3)
        }.toString()
    }
}
