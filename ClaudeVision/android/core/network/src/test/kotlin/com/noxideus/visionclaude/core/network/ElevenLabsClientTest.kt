package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ElevenLabsClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: ElevenLabsClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = ElevenLabsClient(OkHttpClient(), server.url("/"))
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `the request matches iOS`() = runBlocking {
        val mp3 = byteArrayOf(0x49, 0x44, 0x33, 0x04)
        server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", "audio/mpeg").body(Buffer().write(mp3)).build())

        val result = client.synthesize(apiKey = "sk_test", voiceId = "21m00Tcm4TlvDq8ikWAM", text = "Bonjour, ça va ?")

        assertThat(result).isInstanceOf(ElevenLabsResult.Audio::class.java)
        assertThat((result as ElevenLabsResult.Audio).mp3).isEqualTo(mp3)
        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertThat(request.method).isEqualTo("POST")
        assertThat(request.url.encodedPath).isEqualTo("/v1/text-to-speech/21m00Tcm4TlvDq8ikWAM/stream")
        assertThat(request.headers["xi-api-key"]).isEqualTo("sk_test")
        assertThat(request.headers["Accept"]).isEqualTo("audio/mpeg")
        assertThat(request.headers["Content-Type"]).startsWith("application/json")

        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertThat(body.keys).containsExactly("text", "model_id", "voice_settings", "optimize_streaming_latency")
        assertThat(body.string("text")).isEqualTo("Bonjour, ça va ?")
        assertThat(body.string("model_id")).isEqualTo("eleven_flash_v2_5")
        assertThat(body["optimize_streaming_latency"]!!.jsonPrimitive.int).isEqualTo(3)
        val voice = body["voice_settings"]!!.jsonObject
        assertThat(voice.keys).containsExactly("stability", "similarity_boost", "style", "use_speaker_boost")
        assertThat(voice["stability"]!!.jsonPrimitive.double).isEqualTo(0.5)
        assertThat(voice["similarity_boost"]!!.jsonPrimitive.double).isEqualTo(0.75)
        assertThat(voice["style"]!!.jsonPrimitive.double).isEqualTo(0.0)
        assertThat(voice["use_speaker_boost"]!!.jsonPrimitive.boolean).isTrue()
    }

    @Test
    fun `a rejected key is reported with its status`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("""{"detail":{"status":"invalid_api_key"}}""").build())
        assertThat(client.synthesize("bad", "21m00Tcm4TlvDq8ikWAM", "hi")).isEqualTo(ElevenLabsResult.Failed(401))
    }

    @Test
    fun `any status other than 200 fails, as on iOS`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(204).build())
        assertThat(client.synthesize("k", "v", "hi")).isEqualTo(ElevenLabsResult.Failed(204))
    }

    @Test
    fun `no answer fails without a status`() = runBlocking {
        server.close()
        assertThat(client.synthesize("k", "v", "hi")).isEqualTo(ElevenLabsResult.Failed(null))
    }

    @Test
    fun `text with quotes and newlines is escaped`() {
        val body = Json.parseToJsonElement(ElevenLabsClient.requestBody("He said \"hi\"\nthen left")).jsonObject
        assertThat(body.string("text")).isEqualTo("He said \"hi\"\nthen left")
    }

    private fun JsonObject.string(key: String) = this[key]!!.jsonPrimitive.content
}
