package com.noxideus.noxivision.assistant

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.service.quicksettings.TileService
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Screen control (ARCHITECTURE.md §6.8): Android's accessibility service, which the user turns on
 * for Noxi Vision in Android's settings. It reads nothing by itself and keeps no events: the
 * screen is read and acted on only when Claude asks ([AndroidScreenControl]).
 */
class ScreenService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        Log.d(TAG, "screen control on")
        refreshTile()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (instance === this) instance = null
        if (_connected.value) Log.d(TAG, "screen control off")
        _connected.value = false
        refreshTile()
    }

    /** The Quick Settings tile shows the new state. */
    private fun refreshTile() {
        TileService.requestListeningState(this, ComponentName(this, ScreenControlTile::class.java))
    }

    companion object {
        private const val TAG = "NoxiVision"

        @Volatile
        var instance: ScreenService? = null
            private set

        private val _connected = MutableStateFlow(false)

        /** Android runs the service: the user turned screen control on. */
        val connected: StateFlow<Boolean> = _connected.asStateFlow()
    }
}
