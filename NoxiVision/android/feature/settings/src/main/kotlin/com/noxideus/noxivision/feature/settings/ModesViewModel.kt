package com.noxideus.noxivision.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ModesRepository
import com.noxideus.noxivision.core.model.VisionMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

/** Settings' Modes page (iOS SettingsView `modesSection`, PARITY I5–I8), shared by the mode editor. */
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

    /**
     * Deletes custom mode [id], kept in [deleted] so a toast can undo it. Reads the stored modes, so
     * it is right from the editor too, while the list is not on screen.
     */
    fun delete(id: String) {
        viewModelScope.launch {
            val stored = modes.state.first()
            val index = stored.custom.indexOfFirst { it.id == id }
            if (index < 0) return@launch
            _deleted.value = DeletedMode(stored.custom[index], index, wasActive = stored.active.id == id)
            modes.deleteCustom(id)
        }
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
