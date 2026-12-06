package com.noxideus.noxivision.feature.settings

import com.noxideus.noxivision.core.model.ModeDraft
import com.noxideus.noxivision.core.model.ModesRepository
import com.noxideus.noxivision.core.model.ModesState
import com.noxideus.noxivision.core.model.VisionMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** In memory, with the rules of the DataStore repository (tested in core:data). */
internal class FakeModes(initial: ModesState = ModesState()) : ModesRepository {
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
