package com.noxideus.noxivision.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import com.noxideus.noxivision.assistant.ScreenService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opens another app's screen for the assistant (an app, a WhatsApp chat or call, music). Android
 * lets an app do that only while it is visible, with "Appear on top" allowed, or while its
 * accessibility service (screen control) runs; a foreground service is not enough.
 */
@Singleton
class ActivityStarter @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    fun canStartFromBackground(): Boolean = Settings.canDrawOverlays(context) || ScreenService.connected.value

    /** Null once started; otherwise why not, in words for Claude. */
    fun start(intent: Intent, appVisible: Boolean): String? {
        if (intent.resolveActivity(context.packageManager) == null) return "No app on the phone opens that."
        if (!appVisible && !canStartFromBackground()) {
            return "Android does not let Noxi Vision open apps from the background yet: the user can allow " +
                "\"Appear on top\" or turn on screen control (the app, Settings, Assistant)."
        }
        return try {
            context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            null
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "app did not start (${e.message})")
            "The app did not open."
        } catch (e: SecurityException) {
            Log.w(TAG, "app refused to start (${e.message})")
            "The app refused to be opened by another app."
        }
    }

    private companion object {
        const val TAG = "NoxiVision"
    }
}
