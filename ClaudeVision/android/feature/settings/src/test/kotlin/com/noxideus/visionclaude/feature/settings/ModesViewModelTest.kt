package com.noxideus.visionclaude.feature.settings

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.ModeDraft
import com.noxideus.visionclaude.core.model.ModesRepository
import com.noxideus.visionclaude.core.model.ModesState
import com.noxideus.visionclaude.core.model.VisionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

/** PARITY I5–I8: the Vision Modes section and the custom mode form. */
@OptIn(ExperimentalCoroutinesApi::class)
class ModesViewModelTest {

    /** In memory, with the rules of the DataStore repository (tested in core:data). */
    private class FakeModes(initial: ModesState = ModesState()) : ModesRepository {
        val stored = MutableStateFlow(initial)
        override val state: Flow<ModesState> = stored
        private var ids = 0

        override suspend fun setActive(id: String) {
            stored.value = stored.value.copy(activeId = id)
        }

        override suspend fun setBuiltInShown(id: String, shown: Boolean) {
            val hidden = stored.value.hiddenBuiltInIds
            stored.value = stored.value.copy(hiddenBuiltInIds = if (shown) hidden - id else hidden + id)
        }

        override suspend fun addCustom(draft: ModeDraft): VisionMode {
            val mode = draft.toMode("custom_${++ids}")
            stored.value = stored.value.copy(custom = stored.value.custom + mode)
            return mode
        }

        override suspend fun updateCustom(id: String, draft: ModeDraft) {
            stored.value = stored.value.copy(custom = stored.value.custom.map { if (it.id == id) draft.toMode(id) else it })
        }

        override suspend fun deleteCustom(id: String) {
            val s = stored.value
            stored.value = s.copy(custom = s.custom.filterNot { it.id == id }, activeId = if (s.activeId == id) "general" else s.activeId)
        }

        override suspend fun restoreCustom(mode: VisionMode, index: Int, active: Boolean) {
            val s = stored.value
            val custom = s.custom.toMutableList().apply { add(index.coerceIn(0, size), mode) }
            stored.value = s.copy(custom = custom, activeId = if (active) mode.id else s.activeId)
        }
    }

    private val chef = ModeDraft(name = "Chef", systemPrompt = "You are a chef.", quickActions = "What can I cook?").toMode("custom_chef")
    private val tutor = ModeDraft(name = "Tutor", systemPrompt = "You are a tutor.").toMode("custom_tutor")

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ---------------------------------------------------------------------------------------
    // Settings section
    // ---------------------------------------------------------------------------------------

    @Test
    fun `the section lists the active mode, the built-in switches and the custom modes`() = runTest {
        val repo = FakeModes(ModesState(custom = listOf(chef), hiddenBuiltInIds = setOf("plumber"), activeId = "custom_chef"))
        val vm = ModesViewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        val state = vm.state.value
        assertThat(state.loaded).isTrue()
        assertThat(state.active).isEqualTo(chef)
        assertThat(state.builtIn.map { it.mode }).isEqualTo(BuiltInModes.all)
        assertThat(state.builtIn.filterNot { it.shown }.map { it.mode.id }).containsExactly("plumber")
        assertThat(state.custom).containsExactly(chef)
    }

    @Test
    fun `a switch shows or hides a built-in mode`() = runTest {
        val repo = FakeModes()
        val vm = ModesViewModel(repo)
        vm.setShown("hvac", false)
        assertThat(repo.stored.value.hiddenBuiltInIds).containsExactly("hvac")
        vm.setShown("hvac", true)
        assertThat(repo.stored.value.hiddenBuiltInIds).isEmpty()
    }

    @Test
    fun `Undo puts a deleted mode back in its place, active again`() = runTest {
        val repo = FakeModes(ModesState(custom = listOf(chef, tutor), activeId = "custom_chef"))
        val vm = ModesViewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.delete(chef)
        assertThat(vm.deleted.value).isEqualTo(DeletedMode(chef, index = 0, wasActive = true))
        assertThat(repo.stored.value.custom).containsExactly(tutor)
        assertThat(repo.stored.value.activeId).isEqualTo("general")

        vm.undoDelete()
        assertThat(vm.deleted.value).isNull()
        assertThat(repo.stored.value.custom).containsExactly(chef, tutor).inOrder()
        assertThat(repo.stored.value.activeId).isEqualTo("custom_chef")
    }

    @Test
    fun `a deletion stands once its snackbar closes`() = runTest {
        val repo = FakeModes(ModesState(custom = listOf(chef, tutor)))
        val vm = ModesViewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.state.collect {} }

        vm.delete(tutor)
        vm.deletionSettled(tutor)
        assertThat(vm.deleted.value).isNull()
        vm.undoDelete()
        assertThat(repo.stored.value.custom).containsExactly(chef)
    }

    // ---------------------------------------------------------------------------------------
    // Custom mode form
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a new mode needs a name and a prompt, and is saved as iOS saves it`() = runTest {
        val repo = FakeModes()
        val vm = ModeEditorViewModel(repo, SavedStateHandle())
        assertThat(vm.isNew).isTrue()
        assertThat(vm.draft).isEqualTo(ModeDraft())

        vm.onNameChange("  Gardener ")
        vm.save()
        assertThat(repo.stored.value.custom).isEmpty()

        vm.onIconSelected("leaf.fill")
        vm.onColorSelected("#22C55E")
        vm.onPromptChange("You are a gardener. ")
        vm.onQuickActionsChange("What plant is this?, , Is it healthy? ")
        vm.save()

        assertThat(repo.stored.value.custom).containsExactly(
            VisionMode(
                id = "custom_1",
                name = "Gardener",
                icon = "leaf.fill",
                color = "#22C55E",
                systemPrompt = "You are a gardener.",
                quickActions = listOf("What plant is this?", "Is it healthy?"),
                isBuiltIn = false,
            ),
        )
        assertThat(vm.closed).isTrue()
        // A new mode does not become active, as on iOS.
        assertThat(repo.stored.value.activeId).isEqualTo("general")
    }

    @Test
    fun `editing keeps the mode's id and place`() = runTest {
        val repo = FakeModes(ModesState(custom = listOf(chef, tutor)))
        val vm = ModeEditorViewModel(repo, SavedStateHandle(mapOf(ModeEditorViewModel.MODE_ID_ARG to "custom_chef")))
        assertThat(vm.isNew).isFalse()
        assertThat(vm.loaded).isTrue()
        assertThat(vm.draft).isEqualTo(ModeDraft.of(chef))

        vm.onNameChange("Pastry Chef")
        vm.save()
        assertThat(repo.stored.value.custom.map { it.id to it.name })
            .containsExactly("custom_chef" to "Pastry Chef", "custom_tutor" to "Tutor").inOrder()
        assertThat(vm.closed).isTrue()
    }

    @Test
    fun `Delete in the form deletes the mode and closes`() = runTest {
        val repo = FakeModes(ModesState(custom = listOf(chef)))
        val vm = ModeEditorViewModel(repo, SavedStateHandle(mapOf(ModeEditorViewModel.MODE_ID_ARG to "custom_chef")))
        vm.delete()
        assertThat(repo.stored.value.custom).isEmpty()
        assertThat(vm.closed).isTrue()
    }

    @Test
    fun `a mode deleted meanwhile closes the form`() = runTest {
        val vm = ModeEditorViewModel(FakeModes(), SavedStateHandle(mapOf(ModeEditorViewModel.MODE_ID_ARG to "custom_gone")))
        assertThat(vm.closed).isTrue()
    }

    @Test
    fun `the form survives the process being killed`() = runTest {
        val repo = FakeModes(ModesState(custom = listOf(chef)))
        val handle = SavedStateHandle(mapOf(ModeEditorViewModel.MODE_ID_ARG to "custom_chef"))
        ModeEditorViewModel(repo, handle).onPromptChange("Half typed")

        // A new ViewModel on the same saved state: the typed text wins over the stored mode.
        val restored = ModeEditorViewModel(repo, handle)
        assertThat(restored.loaded).isTrue()
        assertThat(restored.draft.systemPrompt).isEqualTo("Half typed")
        assertThat(restored.draft.name).isEqualTo("Chef")
    }
}
