package com.noxideus.visionclaude.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.noxideus.visionclaude.feature.session.SessionScreen
import com.noxideus.visionclaude.feature.settings.ModeEditorScreen
import com.noxideus.visionclaude.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object SessionRoute

@Serializable
data object SettingsRoute

/** The custom mode form; [modeId] names the mode to edit, null makes a new one (ModeEditorViewModel.MODE_ID_ARG). */
@Serializable
data class ModeEditorRoute(val modeId: String? = null)

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = SessionRoute) {
        composable<SessionRoute> {
            SessionScreen(onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } })
        }
        composable<SettingsRoute> {
            SettingsScreen(
                // A second tap while the screen is leaving would pop the screen below it too.
                onBack = dropUnlessResumed { navController.popBackStack() },
                onOpenModeEditor = { modeId -> navController.navigate(ModeEditorRoute(modeId)) { launchSingleTop = true } },
            )
        }
        composable<ModeEditorRoute> {
            ModeEditorScreen(onClose = dropUnlessResumed { navController.popBackStack() })
        }
    }
}
