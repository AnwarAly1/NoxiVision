package com.noxideus.visionclaude.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.ModesRepository
import com.noxideus.visionclaude.core.model.VisionMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** A built-in mode with its Show switch (PARITY I5). */
data class BuiltInModeRow(val mode: VisionMode, val shown: Boolean)

data class ModesUiState(
    val loaded: Boolean = false,
    val active: VisionMode = BuiltInModes.General,
    val builtIn: List<BuiltInModeRow> = BuiltInModes.all.map { BuiltInModeRow(it, shown = true) },
    val custom: List<VisionMode> = emptyList(),
)

/** A custom mode just deleted, kept so the deletion can be undone (PARITY I7 Δ). */
data class DeletedMode(val mode: VisionMode, val index: Int, val wasActive: Boolean)

/** The Vision Modes section of Settings (iOS SettingsView `modesSection`, PARITY I5–I7). */
@HiltViewModel
class ModesViewModel @Inject constructor(
    private val modes: ModesRepository,
) : ViewModel() {

    val state: StateFlow<ModesUiState> = modes.state
        .map { stored ->
            ModesUiState(
                loaded = true,
                active = stored.active,
                builtIn = BuiltInModes.all.map { BuiltInModeRow(it, stored.isShown(it)) },
                custom = stored.custom,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ModesUiState())

    private val _deleted = MutableStateFlow<DeletedMode?>(null)

    /** The last deletion, until it is undone or its snackbar closes. */
    val deleted: StateFlow<DeletedMode?> = _deleted.asStateFlow()

    fun setShown(id: String, shown: Boolean) {
        viewModelScope.launch { modes.setBuiltInShown(id, shown) }
    }

    fun delete(mode: VisionMode) {
        val current = state.value
        val index = current.custom.indexOfFirst { it.id == mode.id }
        if (index < 0) return
        _deleted.value = DeletedMode(mode, index, wasActive = current.active.id == mode.id)
        viewModelScope.launch { modes.deleteCustom(mode.id) }
    }

    fun undoDelete() {
        val deleted = _deleted.value ?: return
        _deleted.value = null
        viewModelScope.launch { modes.restoreCustom(deleted.mode, deleted.index, deleted.wasActive) }
    }

    /** The snackbar closed without Undo: the deletion stands. */
    fun deletionSettled(mode: VisionMode) {
        if (_deleted.value?.mode?.id == mode.id) _deleted.value = null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
