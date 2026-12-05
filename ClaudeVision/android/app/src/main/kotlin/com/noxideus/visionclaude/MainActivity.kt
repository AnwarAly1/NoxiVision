package com.noxideus.visionclaude

import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.noxideus.visionclaude.core.model.SimulatedGlasses
import com.noxideus.visionclaude.core.ui.theme.VisionClaudeTheme
import com.noxideus.visionclaude.feature.session.SessionController
import com.noxideus.visionclaude.navigation.AppNavHost
import com.noxideus.visionclaude.permission.PermissionHost
import com.noxideus.visionclaude.wearables.GlassesActivityBridge
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Single activity (ARCHITECTURE.md §1). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var session: SessionController

    @Inject
    lateinit var glasses: GlassesActivityBridge

    @Inject
    lateinit var simulatedGlasses: SimulatedGlasses

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Meta AI is opened from here and comes back through the `visionclaude` link (PARITY H3–H5).
        glasses.attach(this)
        glasses.handleIntent(this, intent)
        // Debug builds: `am start --ez mwdat_ui_testing true` lets Meta's MockDevice MCP drive the
        // simulated glasses (ARCHITECTURE.md §7.4). Release builds ignore it.
        if (savedInstanceState == null && intent.getBooleanExtra(SimulatedGlasses.EXTRA_MOCK_TEST_SERVER, false)) {
            simulatedGlasses.startTestServer()
        }
        // PARITY C9: the screen stays on while the app is open (iOS isIdleTimerDisabled).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The volume keys set the media volume, which replies play at, even between replies.
        volumeControlStream = AudioManager.STREAM_MUSIC
        // The camera runs while the app is in the foreground, Settings included, as under the iOS settings sheet.
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) = session.onUiStarted()

                override fun onStop(owner: LifecycleOwner) = session.onUiStopped()
            },
        )
        setContent {
            VisionClaudeTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppNavHost()
                    PermissionHost()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        glasses.handleIntent(this, intent)
    }
}
