package com.noxideus.noxivision.permission

import android.Manifest
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.noxivision.R
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.ui.component.PermissionRationaleSheet
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** The platform permission behind an [AppPermission] on this OS version, or null if none is needed. */
fun AppPermission.manifestPermission(): String? = when (this) {
    AppPermission.LOCAL_NETWORK ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) Manifest.permission.ACCESS_LOCAL_NETWORK else null
    AppPermission.CAMERA -> Manifest.permission.CAMERA
    AppPermission.MICROPHONE -> Manifest.permission.RECORD_AUDIO
    AppPermission.BLUETOOTH ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_CONNECT else null
    AppPermission.NOTIFICATIONS ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null
}

@HiltViewModel
class PermissionViewModel @Inject constructor(
    private val requester: PermissionRequester,
) : ViewModel() {
    val pending: StateFlow<AppPermission?> = requester.pending

    fun onResult(permission: AppPermission, result: PermissionResult) = requester.onResult(permission, result)
}

/**
 * Serves [PermissionRequester] requests from anywhere in the app: rationale
 * first, then the system prompt (ARCHITECTURE.md §9).
 */
@Composable
fun PermissionHost(viewModel: PermissionViewModel = hiltViewModel()) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var systemPromptShown by remember(pending) { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val permission = pending ?: return@rememberLauncherForActivityResult
        val name = permission.manifestPermission()
        val result = when {
            granted -> PermissionResult.GRANTED
            // After a denial, "should show rationale" is false only when the system won't ask again.
            activity != null && name != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, name) ->
                PermissionResult.DENIED_PERMANENTLY
            else -> PermissionResult.DENIED
        }
        viewModel.onResult(permission, result)
    }

    val permission = pending ?: return
    val name = permission.manifestPermission()
    if (name == null) {
        LaunchedEffect(permission) { viewModel.onResult(permission, PermissionResult.GRANTED) }
        return
    }
    if (systemPromptShown) return

    val (icon, title, body) = when (permission) {
        AppPermission.LOCAL_NETWORK -> Triple(NoxiIcons.Lan, R.string.permission_local_network_title, R.string.permission_local_network_body)
        AppPermission.CAMERA -> Triple(NoxiIcons.PhotoCamera, R.string.permission_camera_title, R.string.permission_camera_body)
        AppPermission.MICROPHONE -> Triple(NoxiIcons.Mic, R.string.permission_microphone_title, R.string.permission_microphone_body)
        AppPermission.BLUETOOTH -> Triple(NoxiIcons.Bluetooth, R.string.permission_bluetooth_title, R.string.permission_bluetooth_body)
        AppPermission.NOTIFICATIONS -> Triple(NoxiIcons.Notifications, R.string.permission_notifications_title, R.string.permission_notifications_body)
    }
    PermissionRationaleSheet(
        icon = icon,
        title = stringResource(title),
        body = stringResource(body),
        continueLabel = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_action_continue),
        notNowLabel = stringResource(com.noxideus.noxivision.core.ui.R.string.noxi_action_not_now),
        onContinue = {
            systemPromptShown = true
            launcher.launch(name)
        },
        onNotNow = { viewModel.onResult(permission, PermissionResult.DENIED) },
    )
}
