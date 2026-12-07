package com.noxideus.noxivision.core.data.settings

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.data.SecretCipher
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ElevenLabsSettings
import com.noxideus.noxivision.core.model.ElevenLabsVoices
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.SpeechSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreSettingsRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        scope.cancel()
    }

    /** Reversible and obviously different from the plaintext. */
    private class FakeCipher : SecretCipher {
        var failDecrypt = false
        override fun encrypt(plaintext: String) = "enc:" + plaintext.reversed()
        override fun decrypt(blob: String) =
            if (failDecrypt || !blob.startsWith("enc:")) null else blob.removePrefix("enc:").reversed()
    }

    private fun repository(file: File, cipher: SecretCipher) = DataStoreSettingsRepository(
        dataStore = DataStoreFactory.create(
            serializer = StoredSettingsSerializer,
            corruptionHandler = ReplaceFileCorruptionHandler { StoredSettings() },
            scope = scope,
            produceFile = { file },
        ),
        cipher = cipher,
    )

    @Test
    fun `fresh install has defaults`() = runBlocking {
        val repo = repository(File(folder.root, "settings.json"), FakeCipher())
        assertThat(repo.current()).isEqualTo(AppSettings())
    }

    @Test
    fun `camera settings are saved, clamped to the offered ranges, and keep the server`() = runBlocking {
        val repo = repository(File(folder.root, "settings.json"), FakeCipher())
        repo.updateServer(ServerSettings("192.168.1.20", 18790, "tok"))

        repo.updateCamera(FrameConfig(frameIntervalMs = 2_500, jpegQuality = 60))
        assertThat(repo.current().camera).isEqualTo(FrameConfig(2_500, 60))

        repo.updateCamera(FrameConfig(frameIntervalMs = 100, jpegQuality = 101))
        assertThat(repo.current().camera).isEqualTo(FrameConfig(500, 100))
        assertThat(repo.current().server.token).isEqualTo("tok")
    }

    @Test
    fun `speech settings are saved, normalized and clamped`() = runBlocking {
        val repo = repository(File(folder.root, "settings.json"), FakeCipher())
        repo.updateSpeech(SpeechSettings(languageTag = "ar_MA", pauseThresholdMs = 2_000))
        assertThat(repo.current().speech).isEqualTo(SpeechSettings("ar-MA", 2_000))

        repo.updateSpeech(SpeechSettings(languageTag = "", pauseThresholdMs = 10))
        assertThat(repo.current().speech).isEqualTo(SpeechSettings("en-US", 500))
    }

    @Test
    fun `the Hey Claude switch is kept with the speech settings`() = runBlocking {
        val repo = repository(File(folder.root, "settings.json"), FakeCipher())
        assertThat(repo.current().speech.wakeWord).isFalse()
        assertThat(repo.current().speech.heyMeta).isTrue()
        repo.updateSpeech(SpeechSettings("fr-FR", 2_000, wakeWord = true, heyMeta = false))
        assertThat(repo.current().speech).isEqualTo(SpeechSettings("fr-FR", 2_000, wakeWord = true, heyMeta = false))
    }

    @Test
    fun `the phone voice is kept with the speech settings, and an unknown one reads as George`() = runBlocking {
        val repo = repository(File(folder.root, "settings.json"), FakeCipher())
        assertThat(repo.current().speech.phoneVoice).isEqualTo("bm_george")
        repo.updateSpeech(SpeechSettings(phoneVoice = "bm_lewis"))
        assertThat(repo.current().speech.phoneVoice).isEqualTo("bm_lewis")
        repo.updateSpeech(SpeechSettings(phoneVoice = "af_heart"))
        assertThat(repo.current().speech.phoneVoice).isEqualTo("bm_george")
    }

    @Test
    fun `location sharing starts on, not asked yet, and both are kept`() = runBlocking {
        val repo = repository(File(folder.root, "settings.json"), FakeCipher())
        assertThat(repo.current().location).isEqualTo(LocationSettings(shareWithClaude = true, permissionAsked = false))
        repo.updateLocation(LocationSettings(shareWithClaude = false, permissionAsked = true))
        assertThat(repo.current().location).isEqualTo(LocationSettings(shareWithClaude = false, permissionAsked = true))
    }

    @Test
    fun `the ElevenLabs key is stored encrypted and an empty key removes it`() = runBlocking {
        val file = File(folder.root, "settings.json")
        val repo = repository(file, FakeCipher())

        repo.updateElevenLabs(ElevenLabsSettings(apiKey = " sk_live_key ", voiceId = "CYw3kZ02Hs0563khs1Fj"))
        assertThat(file.readText()).doesNotContain("sk_live_key")
        assertThat(repo.current().elevenLabs).isEqualTo(ElevenLabsSettings("sk_live_key", "CYw3kZ02Hs0563khs1Fj"))

        repo.updateElevenLabs(ElevenLabsSettings(apiKey = "", voiceId = "unknown"))
        assertThat(repo.current().elevenLabs).isEqualTo(ElevenLabsSettings("", ElevenLabsVoices.DEFAULT_ID))
    }

    @Test
    fun `an undecryptable ElevenLabs key reads as empty and is flagged`() = runBlocking {
        val cipher = FakeCipher()
        val repo = repository(File(folder.root, "settings.json"), cipher)
        repo.updateElevenLabs(ElevenLabsSettings(apiKey = "sk"))
        cipher.failDecrypt = true
        assertThat(repo.current().elevenLabs.apiKey).isEmpty()
        assertThat(repo.current().secretsUnreadable).isTrue()
    }

    @Test
    fun `token is stored encrypted and read back decrypted`() = runBlocking {
        val file = File(folder.root, "settings.json")
        val repo = repository(file, FakeCipher())

        repo.updateServer(ServerSettings(host = " 192.168.1.20 ", port = 18790, token = " abc123token "))

        val raw = file.readText()
        assertThat(raw).doesNotContain("abc123token")
        assertThat(raw).contains("192.168.1.20")
        assertThat(repo.current().server).isEqualTo(ServerSettings("192.168.1.20", 18790, "abc123token"))
        assertThat(repo.current().secretsUnreadable).isFalse()
    }

    @Test
    fun `https is saved with the server and read back`() = runBlocking {
        val file = File(folder.root, "settings.json")
        val repo = repository(file, FakeCipher())

        repo.updateServer(ServerSettings(host = "noxivision.example.com", port = 443, token = "t", secure = true))

        assertThat(repo.current().server).isEqualTo(ServerSettings("noxivision.example.com", 443, "t", secure = true))
        assertThat(file.readText()).contains("\"secure\":true")
    }

    @Test
    fun `blank token is stored as no token`() = runBlocking {
        val file = File(folder.root, "settings.json")
        val repo = repository(file, FakeCipher())

        repo.updateServer(ServerSettings(host = "mac.local", port = 18790, token = "   "))

        assertThat(file.readText()).doesNotContain("enc:")
        assertThat(repo.current().server.token).isEmpty()
        assertThat(repo.current().secretsUnreadable).isFalse()
    }

    @Test
    fun `undecryptable token reads as empty and is flagged`() = runBlocking {
        val cipher = FakeCipher()
        val repo = repository(File(folder.root, "settings.json"), cipher)
        repo.updateServer(ServerSettings(host = "mac.local", port = 18790, token = "abc"))

        cipher.failDecrypt = true // e.g. the Keystore key was reset

        val settings = repo.current()
        assertThat(settings.server.token).isEmpty()
        assertThat(settings.server.host).isEqualTo("mac.local")
        assertThat(settings.secretsUnreadable).isTrue()
    }

    @Test
    fun `connection mode and gateway key are saved, the key encrypted`() = runBlocking {
        val file = File(folder.root, "settings.json")
        val repo = repository(file, FakeCipher())

        repo.updateServer(ServerSettings("mac.local", 18790, token = "", mode = ConnectionMode.GATEWAY, gatewayKey = " gk-secret "))

        val raw = file.readText()
        assertThat(raw).doesNotContain("gk-secret")
        assertThat(raw).contains("\"mode\":\"gateway\"")
        assertThat(repo.current().server).isEqualTo(ServerSettings("mac.local", 18790, "", ConnectionMode.GATEWAY, "gk-secret"))
    }

    @Test
    fun `a Phase 6 file loads as Auto, and an unknown mode too`() = runBlocking {
        val old = File(folder.root, "old.json").apply {
            writeText("""{"version":1,"server":{"host":"mac.local","port":18790,"tokenCipher":"enc:cba"}}""")
        }
        assertThat(repository(old, FakeCipher()).current().server)
            .isEqualTo(ServerSettings("mac.local", 18790, "abc", ConnectionMode.AUTO, ""))

        val newer = File(folder.root, "newer.json").apply {
            writeText("""{"version":1,"server":{"host":"mac.local","port":18790,"mode":"carrier-pigeon"}}""")
        }
        assertThat(repository(newer, FakeCipher()).current().server.mode).isEqualTo(ConnectionMode.AUTO)
    }

    @Test
    fun `an undecryptable gateway key reads as empty and is flagged`() = runBlocking {
        val cipher = FakeCipher()
        val repo = repository(File(folder.root, "settings.json"), cipher)
        repo.updateServer(ServerSettings("mac.local", 18790, "", ConnectionMode.GATEWAY, "gk"))

        cipher.failDecrypt = true

        assertThat(repo.current().server.gatewayKey).isEmpty()
        assertThat(repo.current().secretsUnreadable).isTrue()
    }

    @Test
    fun `corrupt file falls back to defaults`() = runBlocking {
        val file = File(folder.root, "settings.json").apply { writeText("{garbage") }
        val repo = repository(file, FakeCipher())
        assertThat(repo.current()).isEqualTo(AppSettings())
    }
}
