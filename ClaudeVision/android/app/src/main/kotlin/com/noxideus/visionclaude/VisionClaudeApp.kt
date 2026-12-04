package com.noxideus.visionclaude

import android.app.Application
import com.noxideus.visionclaude.wearables.GlassesSdk
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class VisionClaudeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // PARITY H1: once per process, before anything uses the glasses.
        GlassesSdk.initialize(this)
    }
}
