package com.noxideus.visionclaude.platform

import android.content.Context
import android.os.PowerManager
import com.noxideus.visionclaude.core.model.BatteryOptimization
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Android's battery optimization for this app (ARCHITECTURE.md §8). Read only: the app never asks for the exemption. */
class AndroidBatteryOptimization @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : BatteryOptimization {
    override fun isOptimized(): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == false
}
