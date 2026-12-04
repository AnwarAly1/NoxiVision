package com.noxideus.visionclaude.wearables

import android.content.Context
import android.util.Log
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.WearablesError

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
}
