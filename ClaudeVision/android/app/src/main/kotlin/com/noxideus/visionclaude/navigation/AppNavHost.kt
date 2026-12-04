package com.noxideus.visionclaude.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.noxideus.visionclaude.feature.session.SessionScreen
import com.noxideus.visionclaude.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object SessionRoute

@Serializable
data object SettingsRoute

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = SessionRoute) {
        composable<SessionRoute> {
            SessionScreen(onOpenSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } })
        }
        composable<SettingsRoute> {
            SettingsScreen(onBack = { navController.popBackStack() })
        }
    }
}
