package com.noxideus.visionclaude.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.noxideus.visionclaude.core.model.NetworkMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject

/**
 * Emits true each time a default network becomes available (including a switch
 * from mobile data to Wi-Fi) or this app may use it again, false when none is left.
 */
class AndroidNetworkMonitor @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : NetworkMonitor {

    override val isOnline: Flow<Boolean> = callbackFlow {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
            }

            override fun onLost(network: Network) {
                trySend(manager.activeNetwork != null)
            }

            // Android blocks the network for apps in the background (no foreground service until
            // Phase 7) and unblocks it when the app comes back; the network itself never went away.
            override fun onBlockedStatusChanged(network: Network, blocked: Boolean) {
                if (!blocked) trySend(true)
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }
}
