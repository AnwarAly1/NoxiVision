package com.noxideus.visionclaude.core.data.modes

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.ModesState
import com.noxideus.visionclaude.core.model.VisionMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * On-disk modes (`files/datastore/modes.json`), iOS `ModeManager`'s three UserDefaults keys
 * in one file. Built-in modes are never stored: they come from the code, so prompt updates
 * reach everyone.
 */
@Serializable
data class StoredModes(
    val version: Int = CURRENT_VERSION,
    val activeId: String = BuiltInModes.General.id,
    val hiddenBuiltInIds: List<String> = emptyList(),
    val custom: List<StoredMode> = emptyList(),
) {
    fun toModel() = ModesState(
        custom = custom.map(StoredMode::toModel),
        hiddenBuiltInIds = hiddenBuiltInIds.toSet(),
        activeId = activeId,
    )

    companion object {
        const val CURRENT_VERSION = 1
    }
}

@Serializable
data class StoredMode(
    val id: String,
    val name: String,
    val icon: String,
    val color: String,
    val systemPrompt: String,
    val quickActions: List<String> = emptyList(),
) {
    fun toModel() = VisionMode(id, name, icon, color, systemPrompt, quickActions, isBuiltIn = false)

    companion object {
        fun of(mode: VisionMode) = StoredMode(mode.id, mode.name, mode.icon, mode.color, mode.systemPrompt, mode.quickActions)
    }
}

object StoredModesSerializer : Serializer<StoredModes> {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override val defaultValue: StoredModes = StoredModes()

    override suspend fun readFrom(input: InputStream): StoredModes = try {
        json.decodeFromString(StoredModes.serializer(), input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("modes.json is not valid", e)
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("modes.json is not valid", e)
    }

    override suspend fun writeTo(t: StoredModes, output: OutputStream) {
        output.write(json.encodeToString(StoredModes.serializer(), t).encodeToByteArray())
    }
}
