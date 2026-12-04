package com.noxideus.visionclaude.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.visionclaude.core.model.ModeDraft
import com.noxideus.visionclaude.core.model.ModesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * The custom mode form: iOS `AddCustomModeView` (PARITY I6), which here also edits and
 * deletes an existing custom mode (PARITY I8 Δ). The route's `modeId` argument names the mode
 * to edit; without it the form makes a new one. The form survives the process being killed.
 */
@HiltViewModel
class ModeEditorViewModel @Inject constructor(
    private val modes: ModesRepository,
    private val handle: SavedStateHandle,
) : ViewModel() {

    private val modeId: String? = handle[MODE_ID_ARG]

    val isNew: Boolean get() = modeId == null

    /** Snapshot state, so the text fields never lag behind the keyboard. */
    var draft by mutableStateOf(restoredDraft() ?: ModeDraft())
        private set

    /** False while an existing mode is read. */
    var loaded by mutableStateOf(isNew || handle.contains(KEY_NAME))
        private set

    /** Set once the form is saved, deleted, or its mode is gone: the screen closes. */
    var closed by mutableStateOf(false)
        private set

    private var busy = false

    init {
        if (!loaded) {
            viewModelScope.launch {
                val mode = modes.state.first().custom.firstOrNull { it.id == modeId }
                if (mode == null) {
                    closed = true
                } else {
                    update(ModeDraft.of(mode))
                    loaded = true
                }
            }
        }
    }

    fun onNameChange(name: String) = update(draft.copy(name = name))

    fun onIconSelected(icon: String) = update(draft.copy(icon = icon))

    fun onColorSelected(color: String) = update(draft.copy(color = color))

    fun onPromptChange(prompt: String) = update(draft.copy(systemPrompt = prompt))

    fun onQuickActionsChange(text: String) = update(draft.copy(quickActions = text))

    fun save() {
        val current = draft
        if (!loaded || !current.canSave || busy) return
        busy = true
        viewModelScope.launch {
            val id = modeId
            if (id == null) modes.addCustom(current) else modes.updateCustom(id, current)
            closed = true
        }
    }

    fun delete() {
        val id = modeId ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            modes.deleteCustom(id)
            closed = true
        }
    }

    private fun update(next: ModeDraft) {
        draft = next
        handle[KEY_NAME] = next.name
        handle[KEY_ICON] = next.icon
        handle[KEY_COLOR] = next.color
        handle[KEY_PROMPT] = next.systemPrompt
        handle[KEY_ACTIONS] = next.quickActions
    }

    private fun restoredDraft(): ModeDraft? {
        val name = handle.get<String>(KEY_NAME) ?: return null
        val defaults = ModeDraft()
        return ModeDraft(
            name = name,
            icon = handle[KEY_ICON] ?: defaults.icon,
            color = handle[KEY_COLOR] ?: defaults.color,
            systemPrompt = handle[KEY_PROMPT] ?: "",
            quickActions = handle[KEY_ACTIONS] ?: "",
        )
    }

    companion object {
        /** The navigation argument with the id of the custom mode to edit; absent for a new one. */
        const val MODE_ID_ARG = "modeId"

        private const val KEY_NAME = "draft.name"
        private const val KEY_ICON = "draft.icon"
        private const val KEY_COLOR = "draft.color"
        private const val KEY_PROMPT = "draft.prompt"
        private const val KEY_ACTIONS = "draft.actions"
    }
}
