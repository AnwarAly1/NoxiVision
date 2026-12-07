package com.noxideus.noxivision.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.noxideus.noxivision.feature.session.SessionScreen
import com.noxideus.noxivision.feature.settings.GlassesSetupScreen
import com.noxideus.noxivision.feature.settings.ModeEditorScreen
import com.noxideus.noxivision.feature.settings.ModesViewModel
import com.noxideus.noxivision.feature.settings.SettingsPage
import com.noxideus.noxivision.feature.settings.SettingsPageScreen
import com.noxideus.noxivision.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

@Serializable
data object SessionRoute

/** Settings and every page under it: they share one SettingsViewModel and one ModesViewModel. */
@Serializable
data object SettingsGraph

/** The index of subjects. */
@Serializable
data object SettingsRoute

/** A subject's page; [page] is a [SettingsPage] name. */
@Serializable
data class SettingsPageRoute(val page: String)

/** The glasses setup instructions (PARITY H13). */
@Serializable
data object GlassesSetupRoute

/** The custom mode form; [modeId] names the mode to edit, null makes a new one (ModeEditorViewModel.MODE_ID_ARG). */
@Serializable
data class ModeEditorRoute(val modeId: String? = null)

@Composable
fun AppNavHost() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = SessionRoute) {
        composable<SessionRoute> {
            SessionScreen(onOpenSettings = { navController.navigate(SettingsGraph) { launchSingleTop = true } })
        }
        navigation<SettingsGraph>(startDestination = SettingsRoute) {
            composable<SettingsRoute> { entry ->
                val graph = navController.settingsEntry(entry)
                SettingsScreen(
                    // A second tap while the screen is leaving would pop the screen below it too.
                    onBack = dropUnlessResumed { navController.popBackStack() },
                    onOpenPage = { page -> navController.navigate(SettingsPageRoute(page.name)) { launchSingleTop = true } },
                    viewModel = hiltViewModel(graph),
                    modesViewModel = hiltViewModel(graph),
                )
            }
            composable<SettingsPageRoute> { entry ->
                val graph = navController.settingsEntry(entry)
                val page = remember(entry) { SettingsPage.valueOf(entry.toRoute<SettingsPageRoute>().page) }
                SettingsPageScreen(
                    page = page,
                    onBack = dropUnlessResumed { navController.popBackStack() },
                    onOpenModeEditor = { modeId -> navController.navigate(ModeEditorRoute(modeId)) { launchSingleTop = true } },
                    onOpenGlassesSetup = { navController.navigate(GlassesSetupRoute) { launchSingleTop = true } },
                    viewModel = hiltViewModel(graph),
                    modesViewModel = hiltViewModel(graph),
                )
            }
            composable<GlassesSetupRoute> {
                GlassesSetupScreen(onClose = dropUnlessResumed { navController.popBackStack() })
            }
            composable<ModeEditorRoute> { entry ->
                val modes: ModesViewModel = hiltViewModel(navController.settingsEntry(entry))
                ModeEditorScreen(
                    onClose = dropUnlessResumed { navController.popBackStack() },
                    // The Modes page, under the editor, shows the Undo toast.
                    onDelete = modes::delete,
                )
            }
        }
    }
}

/** The settings graph's entry, which owns the ViewModels its pages share. */
@Composable
private fun NavController.settingsEntry(entry: NavBackStackEntry): NavBackStackEntry =
    remember(entry) { getBackStackEntry<SettingsGraph>() }
