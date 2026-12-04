package com.noxideus.visionclaude.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.AnthropicOrange

/**
 * PARITY H13: iOS `RayBanInstructionsView`, adapted to Android: Meta AI from Google Play, Meta AI's
 * Android menu path to Developer Mode, the Nearby devices prompt and the December 2026
 * verification rule (ARCHITECTURE.md R1).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassesSetupScreen(onClose: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.glasses_setup_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(VcIcons.ArrowBack), contentDescription = stringResource(R.string.settings_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Header()
            VerificationNote()
            HorizontalDivider()

            SetupHeading(VcIcons.CheckCircle, R.string.glasses_setup_prerequisites)
            Bullet(R.string.glasses_setup_pre_glasses)
            Bullet(R.string.glasses_setup_pre_meta_ai)
            Bullet(R.string.glasses_setup_pre_paired)
            LinkButton(R.string.glasses_setup_link_meta_ai, GlassesLinks.META_AI_PLAY)
            HorizontalDivider()

            SetupHeading(VcIcons.Bluetooth, R.string.glasses_setup_step1)
            Step(1, R.string.glasses_setup_step_open_meta_ai)
            Step(2, R.string.glasses_setup_step_sign_in)
            Step(3, R.string.glasses_setup_step_pair)
            Step(4, R.string.glasses_setup_step_update)
            HorizontalDivider()

            SetupHeading(VcIcons.Settings, R.string.glasses_setup_step2)
            Step(5, R.string.glasses_setup_step_app_info)
            Step(6, R.string.glasses_setup_step_dev_mode)
            HorizontalDivider()

            SetupHeading(VcIcons.Eyeglasses, R.string.glasses_setup_step3)
            Step(7, R.string.glasses_setup_step_return)
            Step(8, R.string.glasses_setup_step_connect)
            Step(9, R.string.glasses_setup_step_source)
            Step(10, R.string.glasses_setup_step_camera)
            Step(11, R.string.glasses_setup_step_done)
            HorizontalDivider()

            SetupHeading(VcIcons.Error, R.string.glasses_setup_troubleshooting)
            Bullet(R.string.glasses_setup_trouble_not_found)
            Bullet(R.string.glasses_setup_trouble_refused)
            Bullet(R.string.glasses_setup_trouble_update)
            Bullet(R.string.glasses_setup_trouble_lost)
            LinkButton(R.string.glasses_setup_link_docs, GlassesLinks.DAT_DOCS)
            LinkButton(R.string.glasses_setup_link_forum, GlassesLinks.DAT_FORUM)
        }
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(AnthropicOrange.copy(alpha = 0.15f)),
        ) {
            Icon(painterResource(VcIcons.Eyeglasses), contentDescription = null, tint = AnthropicOrange, modifier = Modifier.size(28.dp))
        }
        Column(modifier = Modifier.padding(start = 16.dp)) {
            Text(stringResource(R.string.glasses_setup_heading), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.glasses_setup_subheading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VerificationNote() {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            stringResource(R.string.glasses_setup_verification),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(16.dp),
        )
    }
}

@Composable
private fun SetupHeading(icon: Int, @StringRes text: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(icon), contentDescription = null, tint = AnthropicOrange, modifier = Modifier.size(22.dp))
        Text(
            stringResource(text),
            style = MaterialTheme.typography.titleMedium,
            color = AnthropicOrange,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun Bullet(@StringRes text: Int) {
    Row(modifier = Modifier.padding(start = 4.dp)) {
        Box(
            Modifier
                .padding(top = 9.dp)
                .size(5.dp)
                .clip(CircleShape)
                .background(AnthropicOrange),
        )
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun Step(number: Int, @StringRes text: Int) {
    Row(modifier = Modifier.padding(start = 4.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(AnthropicOrange),
        ) {
            Text(number.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(start = 14.dp, top = 3.dp)
                .weight(1f),
        )
    }
}

@Composable
private fun LinkButton(@StringRes title: Int, url: String) {
    val uriHandler = LocalUriHandler.current
    TextButton(onClick = { uriHandler.openUri(url) }, modifier = Modifier.padding(start = 8.dp)) {
        Icon(painterResource(VcIcons.OpenInNew), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(title), modifier = Modifier.padding(start = 6.dp))
    }
}
