package com.noxideus.noxivision.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.network.ConnectionTestResult
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.FormTextRow
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSwitch
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.SectionFooter
import com.noxideus.noxivision.core.ui.component.SegmentedControl
import com.noxideus.noxivision.core.ui.component.unreachableText
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.theme.Graphite

internal class ServerActions(
    val onHostChange: (String) -> Unit,
    val onPortChange: (String) -> Unit,
    val onSecureChange: (Boolean) -> Unit,
    val onTokenChange: (String) -> Unit,
    val onToggleTokenVisible: () -> Unit,
    val onModeChange: (ConnectionMode) -> Unit,
    val onGatewayKeyChange: (String) -> Unit,
    val onToggleGatewayKeyVisible: () -> Unit,
    val onSave: () -> Unit,
    val onTest: () -> Unit,
)

/**
 * Server (PARITY J1–J3, J10): where the computer is (an address on the Wi-Fi, or an https one such
 * as a Cloudflare Tunnel), which server it runs, the secret each server
 * asks for, then Save and Test side by side and what the test found. The fields are form rows: the
 * name on the left, the value typed on the right.
 */
@Composable
internal fun ServerContent(state: SettingsUiState, actions: ServerActions) {
    val paste = rememberPaste()
    NoxiCard {
        FormTextRow(
            label = stringResource(R.string.settings_host),
            value = state.host,
            onValueChange = actions.onHostChange,
            placeholder = stringResource(R.string.settings_host_placeholder),
            error = state.hostError?.let { errorText(it, R.string.settings_error_host_invalid) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
        RowDivider()
        FormTextRow(
            label = stringResource(R.string.settings_port),
            value = state.port,
            onValueChange = actions.onPortChange,
            error = state.portError?.let { errorText(it, R.string.settings_error_port_invalid) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
        )
        RowDivider()
        ListRow(
            title = stringResource(R.string.settings_secure),
            subtitle = stringResource(R.string.settings_secure_short),
            // The row handles the tap, so TalkBack reads one switch with its name.
            trailing = { NoxiSwitch(checked = state.secure, onCheckedChange = null) },
            modifier = Modifier.toggleable(value = state.secure, role = Role.Switch, onValueChange = actions.onSecureChange),
        )
    }
    Section(title = stringResource(R.string.settings_server_type), footer = stringResource(modeHelp(state.mode))) {
        SegmentedControl(
            options = ConnectionMode.entries,
            selected = state.mode,
            onSelect = actions.onModeChange,
            label = { stringResource(modeLabel(it)) },
        )
    }
    if (state.mode != ConnectionMode.GATEWAY) {
        Section(title = stringResource(R.string.settings_server_is_channel), footer = stringResource(R.string.settings_token_help)) {
            NoxiCard {
                FormTextRow(
                    label = stringResource(R.string.settings_token),
                    value = state.token,
                    onValueChange = actions.onTokenChange,
                    placeholder = stringResource(R.string.settings_not_set),
                    error = state.tokenError?.let { errorText(it, R.string.settings_error_required) },
                    visualTransformation = if (state.tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    trailing = {
                        SecretRowActions(
                            visible = state.tokenVisible,
                            pasteDescription = stringResource(R.string.settings_token_paste),
                            showDescription = stringResource(R.string.settings_token_show),
                            hideDescription = stringResource(R.string.settings_token_hide),
                            onPaste = { paste(actions.onTokenChange) },
                            onToggleVisible = actions.onToggleTokenVisible,
                        )
                    },
                )
            }
        }
    }
    if (state.mode != ConnectionMode.CHANNEL) {
        Section(title = stringResource(R.string.settings_server_is_gateway), footer = stringResource(R.string.settings_gateway_key_help)) {
            NoxiCard {
                FormTextRow(
                    label = stringResource(R.string.settings_gateway_key),
                    value = state.gatewayKey,
                    onValueChange = actions.onGatewayKeyChange,
                    placeholder = stringResource(R.string.settings_optional),
                    visualTransformation = if (state.gatewayKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    trailing = {
                        SecretRowActions(
                            visible = state.gatewayKeyVisible,
                            pasteDescription = stringResource(R.string.settings_gateway_key_paste),
                            showDescription = stringResource(R.string.settings_gateway_key_show),
                            hideDescription = stringResource(R.string.settings_gateway_key_hide),
                            onPaste = { paste(actions.onGatewayKeyChange) },
                            onToggleVisible = actions.onToggleGatewayKeyVisible,
                        )
                    },
                )
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (state.secretsUnreadable) {
            SectionFooter(stringResource(R.string.settings_secrets_unreadable), color = Graphite.Danger)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoxiButton(
                text = stringResource(if (state.dirty || !state.loaded) R.string.settings_save else R.string.settings_saved),
                onClick = actions.onSave,
                style = ButtonStyle.PRIMARY,
                enabled = state.loaded && state.dirty,
                modifier = Modifier.weight(1f),
            )
            NoxiButton(
                text = stringResource(if (state.test == TestState.Running) R.string.settings_testing else R.string.settings_test),
                onClick = actions.onTest,
                enabled = state.loaded && state.test != TestState.Running,
                modifier = Modifier.weight(1f),
            )
        }
        TestResultView(state.test)
    }
}

internal fun modeLabel(mode: ConnectionMode): Int = when (mode) {
    ConnectionMode.AUTO -> R.string.settings_mode_auto
    ConnectionMode.CHANNEL -> R.string.settings_mode_channel
    ConnectionMode.GATEWAY -> R.string.settings_mode_gateway
}

private fun modeHelp(mode: ConnectionMode): Int = when (mode) {
    ConnectionMode.AUTO -> R.string.settings_mode_auto_help
    ConnectionMode.CHANNEL -> R.string.settings_mode_channel_help
    ConnectionMode.GATEWAY -> R.string.settings_mode_gateway_help
}

@Composable
private fun errorText(error: FieldError, invalidRes: Int): String = when (error) {
    FieldError.REQUIRED -> stringResource(R.string.settings_error_required)
    FieldError.INVALID -> stringResource(invalidRes)
}

@Composable
private fun TestResultView(test: TestState) {
    val context = LocalContext.current
    when (test) {
        TestState.Idle -> Unit
        TestState.Running -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Graphite.Ink)
            Text(stringResource(R.string.settings_testing), style = MaterialTheme.typography.bodyMedium, color = Graphite.Label2)
        }
        is TestState.PermissionDenied -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ResultLine(ok = false, text = stringResource(R.string.settings_test_permission))
            if (test.permanently) {
                NoxiButton(stringResource(R.string.settings_test_permission_open), onClick = { context.openAppSettings() }, small = true)
            }
        }
        is TestState.Done -> {
            val result = test.result
            ResultLine(ok = result is ConnectionTestResult.ChannelOk || result == ConnectionTestResult.GatewayOk, text = testResultText(result))
        }
    }
}

@Composable
private fun testResultText(result: ConnectionTestResult): String = when (result) {
    is ConnectionTestResult.ChannelOk -> stringResource(
        R.string.settings_test_ok,
        stringResource(
            when (result.serverTts) {
                true -> R.string.settings_test_tts_on
                false -> R.string.settings_test_tts_off
                null -> R.string.settings_test_tts_unknown
            },
        ),
    )
    ConnectionTestResult.TokenRejected -> stringResource(R.string.settings_test_token)
    is ConnectionTestResult.Unreachable -> stringResource(R.string.settings_test_unreachable, stringResource(unreachableText(result.reason)))
    is ConnectionTestResult.HttpError -> stringResource(R.string.settings_test_http, result.code)
    ConnectionTestResult.GatewayOk -> stringResource(R.string.settings_test_gateway_ok)
    ConnectionTestResult.GatewayKeyRejected -> stringResource(R.string.settings_test_gateway_key)
    is ConnectionTestResult.WrongServer -> stringResource(
        if (result.found == ServerType.GATEWAY) R.string.settings_test_wrong_gateway else R.string.settings_test_wrong_channel,
    )
    ConnectionTestResult.UnknownServer -> stringResource(R.string.settings_test_unknown)
    ConnectionTestResult.NoHandshake -> stringResource(R.string.settings_test_no_handshake)
    ConnectionTestResult.NotPaired -> stringResource(R.string.settings_test_not_paired)
    ConnectionTestResult.InvalidAddress -> stringResource(R.string.settings_test_invalid)
}

/** The test's verdict: a glyph in its status colour, then what it found in ink. */
@Composable
private fun ResultLine(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            painter = painterResource(if (ok) NoxiIcons.CheckCircle else NoxiIcons.Error),
            contentDescription = null,
            tint = if (ok) Graphite.Success else Graphite.Danger,
            modifier = Modifier.size(20.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Graphite.Ink)
    }
}
