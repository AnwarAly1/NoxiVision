package com.noxideus.visionclaude.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noxideus.visionclaude.core.ui.component.IconTile
import com.noxideus.visionclaude.core.ui.component.ScreenHeader
import com.noxideus.visionclaude.core.ui.component.Section
import com.noxideus.visionclaude.core.ui.component.VcButton
import com.noxideus.visionclaude.core.ui.component.VcCard
import com.noxideus.visionclaude.core.ui.icon.VcIcons
import com.noxideus.visionclaude.core.ui.theme.Graphite
import com.noxideus.visionclaude.core.ui.theme.Radius

/**
 * PARITY H13: iOS `RayBanInstructionsView`, adapted to Android: Meta AI from Google Play, Meta AI's
 * Android menu path to Developer Mode, the Nearby devices prompt and the December 2026
 * verification rule (ARCHITECTURE.md R1).
 */
@Composable
fun GlassesSetupScreen(onClose: () -> Unit) {
    Scaffold(
        containerColor = Graphite.Ground,
        topBar = {
            ScreenHeader(
                title = stringResource(R.string.glasses_setup_title),
                onBack = onClose,
                backDescription = stringResource(R.string.settings_back),
            )
        },
    ) { padding ->
        SettingsColumn(Modifier.padding(padding)) {
            Header()
            VcCard {
                Text(
                    stringResource(R.string.glasses_setup_verification),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Graphite.Ink,
                    modifier = Modifier.padding(16.dp),
                )
            }

            SetupGroup(R.string.glasses_setup_prerequisites, links = listOf(R.string.glasses_setup_link_meta_ai to GlassesLinks.META_AI_PLAY)) {
                Bullet(R.string.glasses_setup_pre_glasses)
                Bullet(R.string.glasses_setup_pre_meta_ai)
                Bullet(R.string.glasses_setup_pre_paired)
            }
            SetupGroup(R.string.glasses_setup_step1) {
                Step(1, R.string.glasses_setup_step_open_meta_ai)
                Step(2, R.string.glasses_setup_step_sign_in)
                Step(3, R.string.glasses_setup_step_pair)
                Step(4, R.string.glasses_setup_step_update)
            }
            SetupGroup(R.string.glasses_setup_step2) {
                Step(5, R.string.glasses_setup_step_app_info)
                Step(6, R.string.glasses_setup_step_dev_mode)
            }
            SetupGroup(R.string.glasses_setup_step3) {
                Step(7, R.string.glasses_setup_step_return)
                Step(8, R.string.glasses_setup_step_connect)
                Step(9, R.string.glasses_setup_step_source)
                Step(10, R.string.glasses_setup_step_camera)
                Step(11, R.string.glasses_setup_step_done)
            }
            SetupGroup(
                R.string.glasses_setup_troubleshooting,
                links = listOf(
                    R.string.glasses_setup_link_docs to GlassesLinks.DAT_DOCS,
                    R.string.glasses_setup_link_forum to GlassesLinks.DAT_FORUM,
                ),
            ) {
                Bullet(R.string.glasses_setup_trouble_not_found)
                Bullet(R.string.glasses_setup_trouble_refused)
                Bullet(R.string.glasses_setup_trouble_update)
                Bullet(R.string.glasses_setup_trouble_lost)
            }
        }
    }
}

@Composable
private fun Header() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconTile(VcIcons.Eyeglasses, tint = Graphite.Ink, container = Graphite.Surface, size = 56.dp, iconSize = 28.dp, radius = Radius.Tile)
        Column {
            Text(stringResource(R.string.glasses_setup_heading), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.glasses_setup_subheading), style = MaterialTheme.typography.bodyMedium, color = Graphite.Label2)
        }
    }
}

/** One part of the setup: its name above a card of steps, then its links as tinted pills. */
@Composable
private fun SetupGroup(
    @StringRes title: Int,
    links: List<Pair<Int, String>> = emptyList(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Section(title = stringResource(title)) {
        VcCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
        links.forEach { (label, url) ->
            VcButton(stringResource(label), onClick = { uriHandler.openUri(url) }, icon = VcIcons.OpenInNew, small = true)
        }
    }
}

@Composable
private fun Bullet(@StringRes text: Int) {
    Row {
        Box(
            Modifier
                .padding(top = 9.dp)
                .size(6.dp)
                .clip(CircleShape)
                .background(Graphite.Label3),
        )
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Step(number: Int, @StringRes text: Int) {
    Row {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Graphite.Surface2),
        ) {
            Text(number.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Graphite.Ink)
        }
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier
                .padding(start = 12.dp, top = 2.dp)
                .weight(1f),
        )
    }
}
