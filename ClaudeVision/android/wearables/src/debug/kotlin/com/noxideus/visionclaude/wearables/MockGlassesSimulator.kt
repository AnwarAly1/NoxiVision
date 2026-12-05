package com.noxideus.visionclaude.wearables

import android.content.Context
import android.net.Uri
import android.util.Log
import com.meta.wearable.dat.mockdevice.MockDeviceKit
import com.meta.wearable.dat.mockdevice.api.GlassesModel
import com.meta.wearable.dat.mockdevice.api.MockDeviceKitConfig
import com.noxideus.visionclaude.core.model.SimulatedGlasses
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Debug builds: MockDeviceKit glasses (ARCHITECTURE.md §7.4). They start unregistered, so
 * "Connect glasses via Meta AI" runs too (the mock registers without Meta AI), then stream a
 * bundled HEVC clip. Meta AI's camera prompt answers Granted by default under the mock.
 */
@Singleton
class MockGlassesSimulator @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SimulatedGlasses {

    override val available: Boolean get() = GlassesSdk.ready

    private val _enabled = MutableStateFlow(false)
    override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    override fun setEnabled(enabled: Boolean) {
        if (!GlassesSdk.ready || enabled == _enabled.value) return
        val kit = MockDeviceKit.getInstance(context)
        if (!enabled) {
            kit.disable()
            _enabled.value = false
            Log.d(TAG, "simulated glasses off")
            return
        }
        kit.enable(MockDeviceKitConfig(initiallyRegistered = false))
        kit.setRegistrationResult(true)
        kit.pairGlasses(GlassesModel.OAKLEY_META_HSTN).fold(
            onSuccess = { glasses ->
                glasses.powerOn()
                glasses.unfold()
                glasses.don()
                feed()?.let { glasses.services.camera.setCameraFeed(it) }
                _enabled.value = true
                Log.d(TAG, "simulated glasses on")
            },
            onFailure = { error, _ ->
                Log.w(TAG, "simulated glasses not paired: ${error.description}")
                kit.disable()
            },
        )
    }

    /** Meta's documented debug setup, on its default port (the MCP connects there). */
    override fun startTestServer() {
        if (!GlassesSdk.ready) return
        setEnabled(true)
        MockDeviceKit.getInstance(context).startTestServer(TEST_SERVER_PORT).fold(
            onSuccess = { Log.d(TAG, "MockDevice test server on port $it") },
            onFailure = { error, _ -> Log.w(TAG, "MockDevice test server did not start: ${error.description}") },
        )
    }

    /** The bundled clip as a file: the mock reads a URI. */
    private fun feed(): Uri? {
        val file = File(context.cacheDir, FEED)
        return try {
            if (!file.exists()) context.assets.open(FEED).use { input -> file.outputStream().use { input.copyTo(it) } }
            Uri.fromFile(file)
        } catch (e: IOException) {
            Log.w(TAG, "no clip for the simulated glasses", e)
            null
        }
    }

    private companion object {
        const val TAG = "VisionClaude"

        /** 540×960 HEVC, as MockDeviceKit requires (made with ffmpeg's test pattern). */
        const val FEED = "mock_glasses_feed.mp4"

        /** MockDevice MCP's default. */
        const val TEST_SERVER_PORT = 8237
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SimulatedGlassesModule {
    @Binds
    abstract fun simulatedGlasses(impl: MockGlassesSimulator): SimulatedGlasses
}
