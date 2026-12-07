package com.noxideus.noxivision.assistant

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.noxideus.noxivision.R

/**
 * The Quick Settings tile "Screen control": off before opening an app that refuses to run beside it
 * (a bank), on again after. Turning it on needs the phone unlocked, and either the switch
 * permission ([ScreenSwitch]) or a tap in Android's accessibility settings, which the tile opens.
 */
class ScreenControlTile : TileService() {

    private val switch by lazy { ScreenSwitch(this) }

    override fun onStartListening() {
        super.onStartListening()
        show()
    }

    override fun onClick() {
        super.onClick()
        if (switch.isOn()) {
            switch.turn(on = false)
            show(on = false)
            return
        }
        // Screen control reads other apps: not from the lock screen.
        if (isLocked) unlockAndRun(::turnOn) else turnOn()
    }

    private fun turnOn() {
        if (switch.turn(on = true)) {
            show(on = true)
        } else {
            openAccessibilitySettings()
        }
    }

    // The Intent form is the only one below Android 14, and runs only there.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun show(on: Boolean = switch.isOn()) {
        val tile = qsTile ?: return
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = getString(if (on) R.string.screen_tile_on else R.string.screen_tile_off)
        tile.updateTile()
    }
}
