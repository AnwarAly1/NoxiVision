package com.noxideus.visionclaude.core.data.modes

import androidx.datastore.core.DataStore
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.ModeDraft
import com.noxideus.visionclaude.core.model.ModesRepository
import com.noxideus.visionclaude.core.model.ModesState
import com.noxideus.visionclaude.core.model.VisionMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** iOS `ModeManager` (PARITY I4–I8) on a DataStore. */
class DataStoreModesRepository(
    private val dataStore: DataStore<StoredModes>,
    private val newId: () -> String = ModeDraft::newId,
) : ModesRepository {

    override val state: Flow<ModesState> = dataStore.data.map(StoredModes::toModel).distinctUntilChanged()

    override suspend fun setActive(id: String) {
        dataStore.updateData { stored ->
            if (stored.toModel().all.none { it.id == id }) stored else stored.copy(activeId = id)
        }
    }

    override suspend fun setBuiltInShown(id: String, shown: Boolean) {
        if (BuiltInModes.all.none { it.id == id }) return
        dataStore.updateData { stored ->
            val hidden = if (shown) stored.hiddenBuiltInIds - id else (stored.hiddenBuiltInIds + id).distinct()
            stored.copy(hiddenBuiltInIds = hidden)
        }
    }

    override suspend fun addCustom(draft: ModeDraft): VisionMode {
        val mode = draft.toMode(newId())
        dataStore.updateData { stored -> stored.copy(custom = stored.custom + StoredMode.of(mode)) }
        return mode
    }

    override suspend fun updateCustom(id: String, draft: ModeDraft) {
        val updated = StoredMode.of(draft.toMode(id))
        dataStore.updateData { stored ->
            stored.copy(custom = stored.custom.map { if (it.id == id) updated else it })
        }
    }

    override suspend fun deleteCustom(id: String) {
        dataStore.updateData { stored ->
            stored.copy(
                custom = stored.custom.filterNot { it.id == id },
                activeId = if (stored.activeId == id) BuiltInModes.General.id else stored.activeId,
            )
        }
    }

    override suspend fun restoreCustom(mode: VisionMode, index: Int, active: Boolean) {
        dataStore.updateData { stored ->
            if (stored.custom.any { it.id == mode.id }) return@updateData stored
            val custom = stored.custom.toMutableList().apply { add(index.coerceIn(0, size), StoredMode.of(mode)) }
            stored.copy(custom = custom, activeId = if (active) mode.id else stored.activeId)
        }
    }
}
