package com.noxideus.visionclaude.wearables

import android.content.Context
import android.util.Log
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Device
import com.meta.wearable.dat.core.types.WearablesError
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/**
 * DAT start-up (PARITY H1). Every other DAT call throws until [initialize] succeeded, so the
 * module checks [ready] first.
 */
object GlassesSdk {
    private const val TAG = "VisionClaude"

    @Volatile
    var ready: Boolean = false
        private set

    /** Once per process, from `Application.onCreate` (Meta's placement). */
    fun initialize(context: Context) {
        if (ready) return
        Wearables.initialize(context.applicationContext).fold(
            onSuccess = { ready = true },
            onFailure = { error, _ ->
                ready = error == WearablesError.ALREADY_INITIALIZED
                if (!ready) Log.w(TAG, "glasses SDK did not start: ${error.description}")
            },
        )
        if (ready) Log.d(TAG, "glasses SDK ready (developer mode: ${Wearables.isDevMode})")
    }

    /**
     * Every pair of glasses DAT knows, again on each change of the set or of one's link state
     * (Meta's device-availability pattern: `Wearables.devicesMetadata`). Only once [ready].
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    internal fun knownGlasses(): Flow<List<Device>> = Wearables.devices.flatMapLatest { ids ->
        val flows = ids.mapNotNull { Wearables.devicesMetadata[it] }
        if (flows.isEmpty()) flowOf(emptyList()) else combine(flows) { it.toList() }
    }

    /** [knownGlasses] as they are now. */
    internal fun glassesNow(): List<Device> = Wearables.devices.value.mapNotNull { Wearables.devicesMetadata[it]?.value }
}
