package com.noxideus.noxivision.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.ui.component.ListRow
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.Section
import com.noxideus.noxivision.core.ui.component.SegmentedControl
import com.noxideus.noxivision.core.ui.component.frameStatusLabel
import com.noxideus.noxivision.core.ui.component.statusColor
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.openAppSettings
import com.noxideus.noxivision.core.ui.theme.Graphite
import kotlin.math.roundToInt
import kotlin.math.roundToLong

internal class CameraActions(
    val onFrameIntervalChange: (Long) -> Unit,
    val onJpegQualityChange: (Int) -> Unit,
    val onChangeFinished: () -> Unit,
    val onSourceSelected: (FrameSourceType) -> Unit,
)

/**
 * Camera (PARITY H12, J4): which camera Claude sees through and its state, then how often a
 * picture is kept (0.5–5.0 s, step 0.5) and its JPEG quality (10–100 %, step 5). Both sources
 * use the same two.
 */
@Composable
internal fun CameraContent(state: SettingsUiState, actions: CameraActions) {
    val camera = state.camera
    val glassesActive = state.source == FrameSourceType.GLASSES
    Section(title = stringResource(R.string.settings_camera_source)) {
        SegmentedControl(
            options = FrameSourceType.entries,
            selected = state.source,
            onSelect = actions.onSourceSelected,
            label = { stringResource(if (it == FrameSourceType.GLASSES) R.string.settings_source_glasses else R.string.settings_source_phone) },
            icon = { if (it == FrameSourceType.GLASSES) NoxiIcons.Eyeglasses else NoxiIcons.Smartphone },
        )
        NoxiCard {
            ListRow(
                title = stringResource(if (glassesActive) R.string.settings_camera_glasses else R.string.settings_camera_phone),
                trailing = { StatusValue(state.cameraStatus.statusColor(), frameStatusLabel(state.cameraStatus)) },
            )
        }
    }
    Section(title = stringResource(R.string.settings_camera_frames), footer = stringResource(R.string.settings_camera_help)) {
        NoxiCard {
            SliderSetting(
                label = stringResource(R.string.settings_camera_interval),
                value = stringResource(R.string.settings_camera_interval_value, camera.frameIntervalMs / 1000.0),
                position = camera.frameIntervalMs.toFloat(),
                range = FrameConfig.FRAME_INTERVAL_RANGE_MS.let { it.first.toFloat()..it.last.toFloat() },
                steps = stepsBetween(FrameConfig.FRAME_INTERVAL_RANGE_MS.first, FrameConfig.FRAME_INTERVAL_RANGE_MS.last, FrameConfig.FRAME_INTERVAL_STEP_MS),
                onChange = { actions.onFrameIntervalChange(it.roundToLong()) },
                onChangeFinished = actions.onChangeFinished,
            )
            RowDivider()
            SliderSetting(
                label = stringResource(R.string.settings_camera_quality),
                value = stringResource(R.string.settings_camera_quality_value, camera.jpegQuality),
                position = camera.jpegQuality.toFloat(),
                range = FrameConfig.JPEG_QUALITY_RANGE.let { it.first.toFloat()..it.last.toFloat() },
                steps = stepsBetween(
                    FrameConfig.JPEG_QUALITY_RANGE.first.toLong(),
                    FrameConfig.JPEG_QUALITY_RANGE.last.toLong(),
                    FrameConfig.JPEG_QUALITY_STEP.toLong(),
                ),
                onChange = { actions.onJpegQualityChange(it.roundToInt()) },
                onChangeFinished = actions.onChangeFinished,
            )
        }
    }
}

/**
 * Background (ARCHITECTURE.md §8, PARITY L7): the session goes on with the screen off under a
 * notification. Battery optimization can still stop it; the app explains and links to its system
 * page, where Battery can be set to Unrestricted. It never asks for the exemption itself.
 */
@Composable
internal fun BackgroundContent(state: SettingsUiState) {
    val context = LocalContext.current
    Section(title = null, footer = stringResource(R.string.settings_background_help)) {
        NoxiCard {
            ListRow(
                title = stringResource(R.string.settings_battery),
                subtitle = stringResource(
                    if (state.batteryOptimized) R.string.settings_battery_optimized_help else R.string.settings_battery_unrestricted_help,
                ),
                trailing = {
                    StatusValue(
                        if (state.batteryOptimized) Graphite.Warning else Graphite.Success,
                        stringResource(if (state.batteryOptimized) R.string.settings_battery_optimized else R.string.settings_battery_unrestricted),
                    )
                },
                chevron = state.batteryOptimized,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = if (state.batteryOptimized) ({ context.openAppSettings() }) else null,
                onClickLabel = stringResource(R.string.settings_battery_open),
            )
            RowDivider()
            ListRow(
                title = stringResource(R.string.settings_notifications),
                subtitle = stringResource(
                    if (state.notificationsAllowed) R.string.settings_notifications_on_help else R.string.settings_notifications_off_help,
                ),
                trailing = {
                    StatusValue(
                        if (state.notificationsAllowed) Graphite.Success else Graphite.Warning,
                        stringResource(if (state.notificationsAllowed) R.string.settings_notifications_on else R.string.settings_notifications_off),
                    )
                },
                chevron = !state.notificationsAllowed,
                chevronIcon = NoxiIcons.OpenInNew,
                onClick = if (state.notificationsAllowed) null else ({ context.openAppSettings() }),
                onClickLabel = stringResource(R.string.settings_battery_open),
            )
        }
    }
}
