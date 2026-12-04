package com.noxideus.visionclaude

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
import com.noxideus.visionclaude.core.ui.theme.VisionClaudeTheme
import com.noxideus.visionclaude.feature.session.SessionController
import com.noxideus.visionclaude.navigation.AppNavHost
import com.noxideus.visionclaude.permission.PermissionHost
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Single activity (ARCHITECTURE.md §1). */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var session: SessionController

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // PARITY C9: the screen stays on while the app is open (iOS isIdleTimerDisabled).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
}
