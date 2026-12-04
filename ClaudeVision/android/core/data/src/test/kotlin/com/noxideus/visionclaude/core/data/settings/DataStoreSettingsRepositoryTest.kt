package com.noxideus.visionclaude.core.data.settings

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.data.SecretCipher
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.FrameConfig
import com.noxideus.visionclaude.core.model.ServerSettings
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
    fun `corrupt file falls back to defaults`() = runBlocking {
        val file = File(folder.root, "settings.json").apply { writeText("{garbage") }
        val repo = repository(file, FakeCipher())
        assertThat(repo.current()).isEqualTo(AppSettings())
    }
}
