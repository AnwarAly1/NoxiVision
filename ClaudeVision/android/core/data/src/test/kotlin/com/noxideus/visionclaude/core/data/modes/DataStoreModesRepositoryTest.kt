package com.noxideus.visionclaude.core.data.modes

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.ModeDraft
import com.noxideus.visionclaude.core.model.ModesState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DataStoreModesRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
    }

    private val file get() = File(folder.root, "modes.json")

    private var ids = 0

    /** A new repository on the same file is what an app restart sees. */
    private fun repository(): DataStoreModesRepository {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }
        return DataStoreModesRepository(
            DataStoreFactory.create(
                serializer = StoredModesSerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { StoredModes() },
                scope = scope,
                produceFile = { file },
            ),
            newId = { "custom_%08x".format(++ids) },
        )
    }

    /** DataStore allows one instance per file at a time: the old one goes before the "restart". */
    private fun restart(): DataStoreModesRepository {
        scopes.forEach { it.cancel() }
        scopes.clear()
        return repository()
    }

    private suspend fun DataStoreModesRepository.now(): ModesState = state.first()

    private val chef = ModeDraft("Chef", "fork.knife", "#EF4444", "You are a chef.", "What can I cook?, Is this fresh?")

    @Test
    fun `a fresh install has General active, nothing hidden and no custom modes`() = runBlocking {
        assertThat(repository().now()).isEqualTo(ModesState())
    }

    @Test
    fun `custom modes, the active mode and hidden modes survive a restart`() = runBlocking {
        val repo = repository()
        val mode = repo.addCustom(chef)
        repo.setActive(mode.id)
        repo.setBuiltInShown("hvac", shown = false)

        val after = restart().now()
        assertThat(after.custom).containsExactly(mode)
        assertThat(after.active).isEqualTo(mode)
        assertThat(after.hiddenBuiltInIds).containsExactly("hvac")
        assertThat(file.readText()).contains("\"activeId\":\"custom_00000001\"")
    }

    @Test
    fun `an added mode gets a new custom id and the iOS field rules`() = runBlocking {
        val mode = repository().addCustom(chef.copy(name = " Chef "))
        assertThat(mode.id).isEqualTo("custom_00000001")
        assertThat(mode.name).isEqualTo("Chef")
        assertThat(mode.quickActions).containsExactly("What can I cook?", "Is this fresh?").inOrder()
        assertThat(mode.isBuiltIn).isFalse()
    }

    @Test
    fun `editing keeps the id and the place`() = runBlocking {
        val repo = repository()
        val first = repo.addCustom(chef)
        val second = repo.addCustom(chef.copy(name = "Gardener"))
        repo.updateCustom(first.id, chef.copy(name = "Pastry chef", quickActions = ""))
        val custom = repo.now().custom
        assertThat(custom.map { it.id }).containsExactly(first.id, second.id).inOrder()
        assertThat(custom.first().name).isEqualTo("Pastry chef")
        assertThat(custom.first().quickActions).isEmpty()
    }

    @Test
    fun `deleting the active mode makes General active, and undo puts both back`() = runBlocking {
        val repo = repository()
        val first = repo.addCustom(chef)
        val second = repo.addCustom(chef.copy(name = "Gardener"))
        repo.setActive(first.id)
        repo.deleteCustom(first.id)
        assertThat(repo.now().custom).containsExactly(second)
        assertThat(repo.now().active).isEqualTo(BuiltInModes.General)

        repo.restoreCustom(first, index = 0, active = true)
        assertThat(repo.now().custom).containsExactly(first, second).inOrder()
        assertThat(repo.now().active).isEqualTo(first)
    }

    @Test
    fun `deleting another mode keeps the active one`() = runBlocking {
        val repo = repository()
        val first = repo.addCustom(chef)
        repo.setActive("mechanic")
        repo.deleteCustom(first.id)
        assertThat(repo.now().activeId).isEqualTo("mechanic")
    }

    @Test
    fun `built-in modes can be hidden and shown, but not deleted`() = runBlocking {
        val repo = repository()
        repo.setBuiltInShown("plumber", shown = false)
        repo.setBuiltInShown("plumber", shown = false)
        assertThat(repo.now().hiddenBuiltInIds).containsExactly("plumber")
        repo.setBuiltInShown("plumber", shown = true)
        assertThat(repo.now().hiddenBuiltInIds).isEmpty()
        repo.deleteCustom("plumber")
        assertThat(repo.now().all).containsAtLeastElementsIn(BuiltInModes.all)
        // Only built-in modes have a visibility switch.
        repo.setBuiltInShown("custom_00000009", shown = false)
        assertThat(repo.now().hiddenBuiltInIds).isEmpty()
    }

    @Test
    fun `an unknown id cannot become active`() = runBlocking {
        val repo = repository()
        repo.setActive("custom_missing")
        assertThat(repo.now().activeId).isEqualTo(BuiltInModes.General.id)
    }

    @Test
    fun `a saved active id that no longer exists reads as General`() = runBlocking {
        file.writeText("""{"activeId":"custom_gone","custom":[]}""")
        assertThat(repository().now().active).isEqualTo(BuiltInModes.General)
    }

    @Test
    fun `a corrupt file falls back to the defaults`() = runBlocking {
        file.writeText("{not json")
        assertThat(repository().now()).isEqualTo(ModesState())
    }
}
