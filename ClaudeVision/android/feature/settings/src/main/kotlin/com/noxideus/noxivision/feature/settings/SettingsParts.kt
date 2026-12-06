package com.noxideus.noxivision.feature.settings

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.noxideus.noxivision.core.ui.component.NoxiSlider
import com.noxideus.noxivision.core.ui.component.NoxiSnackbarHost
import com.noxideus.noxivision.core.ui.component.RowIconButton
import com.noxideus.noxivision.core.ui.component.ScreenHeader
import com.noxideus.noxivision.core.ui.component.Spacing
import com.noxideus.noxivision.core.ui.component.StatusDot
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite

/**
 * A settings page: the header with Back, then the scrolling column of sections. The index has
 * the large title; a subject's page the compact one. Toasts rise from the foot.
 */
@Composable
internal fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    compactTitle: Boolean,
    snackbarHostState: SnackbarHostState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        containerColor = Graphite.Ground,
        topBar = {
            ScreenHeader(
                title = title,
                onBack = onBack,
                backDescription = stringResource(R.string.settings_back),
                compactTitle = compactTitle,
            )
        },
        snackbarHost = { snackbarHostState?.let { NoxiSnackbarHost(it) } },
    ) { padding ->
        SettingsColumn(Modifier.padding(padding), content)
    }
}

/** A settings page's scrolling column: the 16 dp gutter, 24 dp between sections. */
@Composable
internal fun SettingsColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.Gutter, end = Spacing.Gutter, top = 8.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.Section),
        content = content,
    )
}

/** Puts the clipboard's text, trimmed, into a field; nothing when the clipboard holds no text. */
@Composable
internal fun rememberPaste(): ((String) -> Unit) -> Unit {
    val context = LocalContext.current
    return { onText ->
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)
        if (!text.isNullOrBlank()) onText(text.toString().trim())
    }
}

/** Paste and show / hide, at the end of a secret's form row. */
@Composable
internal fun SecretRowActions(
    visible: Boolean,
    pasteDescription: String,
    showDescription: String,
    hideDescription: String,
    onPaste: () -> Unit,
    onToggleVisible: () -> Unit,
) {
    RowIconButton(icon = NoxiIcons.ContentPaste, contentDescription = pasteDescription, onClick = onPaste)
    RowIconButton(
        icon = if (visible) NoxiIcons.VisibilityOff else NoxiIcons.Visibility,
        contentDescription = if (visible) hideDescription else showDescription,
        onClick = onToggleVisible,
    )
}

/** A status at the end of a row: its dot in the semantic colour, then the word in label 2. */
@Composable
internal fun StatusValue(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusDot(color)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Graphite.Label2)
    }
}

/** A slider in a card: its name and value on one line, the track under them. */
@Composable
internal fun SliderSetting(
    label: String,
    value: String,
    position: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
    onChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodyLarge, color = Graphite.Label2)
        }
        NoxiSlider(value = position, onValueChange = onChange, valueRange = range, steps = steps, onValueChangeFinished = onChangeFinished)
    }
}

/** Material slider `steps`: the positions strictly between the two ends. */
internal fun stepsBetween(first: Long, last: Long, step: Long): Int = ((last - first) / step - 1).toInt()
