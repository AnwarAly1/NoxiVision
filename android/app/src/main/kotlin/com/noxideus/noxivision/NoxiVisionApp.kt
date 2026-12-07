package com.noxideus.noxivision

import android.app.Application
import com.noxideus.noxivision.assistant.Reminders
import com.noxideus.noxivision.core.model.DeviceKey
import com.noxideus.noxivision.wearables.GlassesSdk
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlin.concurrent.thread

@HiltAndroidApp
class NoxiVisionApp : Application() {
    @Inject
    lateinit var deviceKey: DeviceKey

    @Inject
    lateinit var reminders: Reminders

    override fun onCreate() {
        super.onCreate()
        // PARITY H1: once per process, before anything uses the glasses.
        GlassesSdk.initialize(this)
        // The phone's key is made once, off the main thread, before the first connection signs with it
        // (PROTOCOL.md §1.9); the reminders' alarms are set again, should Android have dropped them.
        thread(name = "noxi-start") {
            deviceKey.publicKey()
            reminders.scheduleAll()
        }
    }
}
