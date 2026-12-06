package com.noxideus.noxivision.media.audio

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Whether this installed version's model already ran without ending the app. A model the native
 * code can't run ends the whole app, and no `try` catches that; so the first runs of each installed
 * version happen under a mark, and if the app ended during them, the next start leaves the model
 * alone instead of ending it again.
 *
 * One small file in no-backup storage, named [name]: "trying <version>" while the first runs
 * happen, "ok <version>" after.
 */
internal class ModelCheck(context: Context, name: String) {
    private val file = File(context.noBackupFilesDir, name)
    private val version = installedAt(context)

    private fun read(): String? = try {
        file.takeIf { it.exists() }?.readText()
    } catch (_: IOException) {
        null
    }

    private fun write(text: String) {
        try {
            file.writeText(text)
        } catch (e: IOException) {
            Log.w(TAG, "${file.name}: not saved", e)
        }
    }

    fun endedAppBefore() = read() == "trying $version"

    fun passedBefore() = read() == "ok $version"

    fun markTrying() = write("trying $version")

    fun markPassed() = write("ok $version")

    fun clear() {
        file.delete()
    }

    private fun installedAt(context: Context): Long {
        val packages = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packages.getPackageInfo(context.packageName, 0)
        }
        return info.lastUpdateTime
    }

    private companion object {
        const val TAG = "NoxiVision"
    }
}
