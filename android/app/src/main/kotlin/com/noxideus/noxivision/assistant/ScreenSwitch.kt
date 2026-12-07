package com.noxideus.noxivision.assistant

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.Log

/**
 * Turns screen control ([ScreenService]) on and off for real, so an app that refuses to run beside
 * an accessibility service (a bank, against screen-reading malware) sees it off.
 *
 * - Off: the service asks Android to disable it (`disableSelf`). No permission needed.
 * - On: only with `WRITE_SECURE_SETTINGS`, which no app can ask for: it is granted once over USB
 *   (`adb shell pm grant com.noxideus.noxivision android.permission.WRITE_SECURE_SETTINGS`). The
 *   app then adds its service to Android's list of enabled ones, leaving the others as they are.
 *   Without it the user turns it on in Android's accessibility settings.
 */
class ScreenSwitch(context: Context) {

    private val context = context.applicationContext
    private val service = ComponentName(this.context, ScreenService::class.java)

    /** Android lists the service as enabled (it may take a moment to run). */
    fun isOn(): Boolean = enabled().contains(service)

    fun canTurnOn(): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** True when it is done (or was so already). */
    fun turn(on: Boolean): Boolean {
        val done = if (on) turnOn() else turnOff()
        Log.d(TAG, "screen control ${if (on) "on" else "off"} from the app: $done")
        if (done) TileService.requestListeningState(context, ComponentName(context, ScreenControlTile::class.java))
        return done
    }

    private fun turnOff(): Boolean {
        if (!isOn()) return true
        ScreenService.instance?.let {
            it.disableSelf()
            return true
        }
        // Listed but not running (still starting): only the settings can take it out.
        if (!canTurnOn()) return false
        return write(enabled() - service)
    }

    private fun turnOn(): Boolean {
        if (isOn()) return true
        if (!canTurnOn()) return false
        if (!write(enabled() + service)) return false
        return try {
            Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        } catch (e: SecurityException) {
            false
        }
    }

    /** Android's enabled services, in their order. */
    private fun enabled(): List<ComponentName> =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .mapNotNull { ComponentName.unflattenFromString(it.trim()) }

    private fun write(services: List<ComponentName>): Boolean = try {
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            services.distinct().joinToString(":") { it.flattenToString() },
        )
    } catch (e: SecurityException) {
        false
    }

    private companion object {
        const val TAG = "NoxiVision"
    }
}
