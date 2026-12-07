package com.noxideus.noxivision.core.ui.component

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.ui.R
import com.noxideus.noxivision.core.ui.theme.Graphite

/** iOS `frameSourceColor` in NoxForge's semantic colours: success, warning, danger, else label 3. */
fun FrameSourceStatus.statusColor(): Color = when (this) {
    FrameSourceStatus.Connected -> Graphite.Success
    FrameSourceStatus.Connecting -> Graphite.Warning
    is FrameSourceStatus.Error -> Graphite.Danger
    FrameSourceStatus.Disconnected -> Graphite.Label3
}

/** iOS `FrameSourceStatus.label` (PARITY C8). */
@Composable
fun frameStatusLabel(status: FrameSourceStatus): String = when (status) {
    FrameSourceStatus.Disconnected -> stringResource(R.string.noxi_frame_disconnected)
    FrameSourceStatus.Connecting -> stringResource(R.string.noxi_frame_connecting)
    FrameSourceStatus.Connected -> stringResource(R.string.noxi_frame_connected)
    is FrameSourceStatus.Error -> stringResource(R.string.noxi_frame_error, stringResource(frameErrorText(status.error)))
}

@StringRes
fun frameErrorText(error: FrameError): Int = when (error) {
    FrameError.NO_CAMERA -> R.string.noxi_frame_error_no_camera
    FrameError.IN_USE -> R.string.noxi_frame_error_in_use
    FrameError.DISABLED -> R.string.noxi_frame_error_disabled
    FrameError.DO_NOT_DISTURB -> R.string.noxi_frame_error_dnd
    FrameError.OTHER -> R.string.noxi_frame_error_other
    FrameError.GLASSES_NOT_REGISTERED -> R.string.noxi_frame_error_glasses_not_registered
    FrameError.GLASSES_NOT_FOUND -> R.string.noxi_frame_error_glasses_not_found
    FrameError.GLASSES_DISCONNECTED -> R.string.noxi_frame_error_glasses_disconnected
    FrameError.GLASSES_PERMISSION_DENIED -> R.string.noxi_frame_error_glasses_permission
    FrameError.GLASSES_HINGES_CLOSED -> R.string.noxi_frame_error_glasses_hinges
    FrameError.GLASSES_HOT -> R.string.noxi_frame_error_glasses_hot
    FrameError.GLASSES_BATTERY_LOW -> R.string.noxi_frame_error_glasses_battery
    FrameError.GLASSES_TIMEOUT -> R.string.noxi_frame_error_glasses_timeout
    FrameError.GLASSES_STREAM_FAILED -> R.string.noxi_frame_error_glasses_stream
    FrameError.GLASSES_UPDATE_REQUIRED -> R.string.noxi_frame_error_glasses_update
    FrameError.GLASSES_APP_UPDATE_REQUIRED -> R.string.noxi_frame_error_glasses_app_update
    FrameError.GLASSES_SDK_OUTDATED -> R.string.noxi_frame_error_glasses_sdk_outdated
    FrameError.GLASSES_META_AI_MISSING -> R.string.noxi_frame_error_glasses_meta_ai
    FrameError.GLASSES_BLUETOOTH_DENIED -> R.string.noxi_frame_error_glasses_bluetooth
    FrameError.GLASSES_SDK_ERROR -> R.string.noxi_frame_error_glasses_sdk
}
