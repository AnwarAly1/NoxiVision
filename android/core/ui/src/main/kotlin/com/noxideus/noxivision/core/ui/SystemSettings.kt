package com.noxideus.noxivision.core.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** Opens this app's page in system settings (for permanently denied permissions). */
fun Context.openAppSettings() {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Opens the system page where "Appear on top" (display over other apps) is allowed for this app:
 * with it, Android lets the app open Google Maps for directions from the background (ARCHITECTURE.md
 * §6.7). The app's own page where a phone has no such screen.
 */
fun Context.openOverlaySettings() {
    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        openAppSettings()
    }
}

/**
 * Opens the system page where Noxi Vision is given notification access, so the assistant can read
 * and answer messages from other apps (ARCHITECTURE.md §6.8). Android 11+ opens this app's own
 * switch; older versions the list of apps.
 */
fun Context.openNotificationAccessSettings() {
    val listener = android.content.ComponentName(packageName, NOTIFICATION_LISTENER).flattenToString()
    val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener)
    } else {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        try {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            openAppSettings()
        }
    }
}

/** The app's message listener (`app/.../assistant/MessageListener`), named here so this module needs no app class. */
private const val NOTIFICATION_LISTENER = "com.noxideus.noxivision.assistant.MessageListener"

/** The app's screen control (`app/.../assistant/ScreenService`). */
private const val SCREEN_SERVICE = "com.noxideus.noxivision.assistant.ScreenService"

/**
 * Opens Android's accessibility settings, where the user turns on Noxi Vision's screen control
 * (its own page needs a permission only Settings has, so the list opens, the entry highlighted
 * where Settings supports it).
 */
fun Context.openAccessibilitySettings() {
    val component = android.content.ComponentName(packageName, SCREEN_SERVICE).flattenToString()
    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .putExtra(":settings:fragment_args_key", component)
        .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", component) })
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        openAppSettings()
    }
}

/** Opens "Alarms and reminders" for this app (Android 12+), so reminders ring on the minute. */
fun Context.openExactAlarmSettings() {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return openAppSettings()
    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        openAppSettings()
    }
}

/** Opens a web page in the browser. */
fun Context.openWebPage(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}
