package com.noxideus.noxivision

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.SimulatedGlasses
import com.noxideus.noxivision.core.model.isActive
import com.noxideus.noxivision.core.ui.component.NoxiSplash
import com.noxideus.noxivision.core.ui.component.splashSteps
import com.noxideus.noxivision.core.ui.theme.NoxiVisionTheme
import com.noxideus.noxivision.feature.session.ConfirmationHost
import com.noxideus.noxivision.feature.session.SessionController
import com.noxideus.noxivision.navigation.AppNavHost
import com.noxideus.noxivision.permission.PermissionHost
import com.noxideus.noxivision.wearables.DatHeyMeta
import com.noxideus.noxivision.wearables.GlassesActivityBridge
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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

    @Inject
    lateinit var settings: SettingsRepository

    @Inject
    lateinit var heyMeta: DatHeyMeta

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val splash = savedInstanceState == null && wantsSplash()
        if (splash) splashPlayed = true
        // Meta AI is opened from here and comes back through the `noxivision` link (PARITY H3–H5).
        glasses.attach(this)
        glasses.handleIntent(this, intent)
        // "Hey Meta, start Noxi Vision", or an opening, starts a conversation (ARCHITECTURE.md §6.6); not again when recreated.
        if (savedInstanceState == null) onOpened(intent)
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
        // The conversation an opening started is over: the app closes, as if swiped away (ARCHITECTURE.md §6.6).
        lifecycleScope.launch { session.closeApp.collect { finishAndRemoveTask() } }
        setContent {
            NoxiVisionTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    AppNavHost()
                    // The assistant's confirmations (ARCHITECTURE.md §6.8); a permission asked for an action shows over it.
                    ConfirmationHost()
                    PermissionHost()
                    // Over the session, which starts underneath while it plays.
                    LaunchSplash(show = splash)
                }
            }
        }
    }

    /**
     * The splash plays once per process, when the app is opened from the launcher: not when Meta AI
     * or a notification brings it back, not over a session already running ("Hey Claude" keeps one
     * going with the app closed), and not with animations turned off.
     */
    private fun wantsSplash(): Boolean {
        val fromLauncher = intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        val animations = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
        return fromLauncher && animations && !splashPlayed && !session.state.value.connection.isActive
    }

    @Composable
    private fun LaunchSplash(show: Boolean) {
        var visible by rememberSaveable { mutableStateOf(show) }
        if (!show) return
        val gateway by remember { settings.settings.map { it.server.mode == ConnectionMode.GATEWAY } }.collectAsState(initial = false)
        AnimatedVisibility(visible = visible, enter = EnterTransition.None, exit = fadeOut(tween(SPLASH_FADE_MS))) {
            NoxiSplash(steps = splashSteps(gateway), onFinished = { visible = false })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        glasses.handleIntent(this, intent)
        onOpened(intent)
    }

    /** A touch or a key: the conversation an opening started keeps the app open when it is over. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        session.onUserInteraction()
    }

    /**
     * Meta AI's call, or the app opened by its icon or by name through Bixby or Google, which send
     * the launcher's intent too: a conversation starts. The app's own notifications send it marked
     * ([bringBack]), and Recents sends none.
     */
    private fun onOpened(intent: Intent?) {
        if (heyMeta.onIntent(intent)) return
        val opened = intent?.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
            !intent.getBooleanExtra(EXTRA_BROUGHT_BACK, false)
        if (opened) session.onAppOpened()
    }

    companion object {
        /** The splash has played in this process. */
        private var splashPlayed = false

        /** The splash fades into the app. */
        private const val SPLASH_FADE_MS = 400

        private const val EXTRA_BROUGHT_BACK = "com.noxideus.noxivision.BROUGHT_BACK"

        /** Brings the one activity forward, as the launcher does, but not as an opening: nothing starts listening. */
        fun bringBack(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_BROUGHT_BACK, true)
    }
}
