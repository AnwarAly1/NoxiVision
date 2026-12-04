package com.noxideus.visionclaude.media.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The mic input the router chose (the glasses' Bluetooth mic, or null for the phone's), shared
 * with the app's own recording ([MicFeed]), which asks for it as its preferred device: a
 * recognizer in another process would not follow the communication route (PARITY G5).
 */
@Singleton
class MicRoute @Inject constructor() {

    @Volatile
    var preferredInput: AudioDeviceInfo? = null
        private set

    private val listeners = CopyOnWriteArrayList<(AudioDeviceInfo?) -> Unit>()

    fun set(input: AudioDeviceInfo?) {
        if (input?.id == preferredInput?.id) return
        preferredInput = input
        listeners.forEach { it(input) }
    }

    fun addListener(listener: (AudioDeviceInfo?) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (AudioDeviceInfo?) -> Unit) {
        listeners -= listener
    }
}

/** A Bluetooth device that can be the mic, as far as choosing one goes. */
internal data class MicCandidate(val type: Int, val name: String)

/**
 * PARITY G2: iOS takes a hands-free (HFP) input first, then BLE, then a name that looks like
 * the glasses. Here the type still comes first, and within a type a name containing "ray-ban",
 * "meta" or "oakley" **Δ** wins over another headset.
 */
internal object GlassesMicPicker {
    /** `TYPE_BLE_HEADSET` is API 31; routing to the glasses only runs on API 31+. */
    @SuppressLint("InlinedApi")
    val types = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET)
    private val glassesNames = listOf("ray-ban", "rayban", "meta", "oakley")

    fun looksLikeGlasses(name: String): Boolean = name.lowercase().let { lower -> glassesNames.any(lower::contains) }

    fun <T> pick(devices: List<T>, candidate: (T) -> MicCandidate): T? = devices
        .map { it to candidate(it) }
        .filter { (_, c) -> c.type in types }
        .minByOrNull { (_, c) ->
            val typeRank = if (c.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) 0 else 2
            typeRank + if (looksLikeGlasses(c.name)) 0 else 1
        }
        ?.first
}
