package com.noxideus.visionclaude.core.ui.component

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import com.noxideus.visionclaude.core.model.FrameError
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.ui.R
import com.noxideus.visionclaude.core.ui.theme.StatusColors

/** iOS `frameSourceColor`: green connected, yellow connecting, red error, dim white otherwise. */
fun FrameSourceStatus.statusColor(): Color = when (this) {
    FrameSourceStatus.Connected -> StatusColors.Green
    FrameSourceStatus.Connecting -> StatusColors.Yellow
    is FrameSourceStatus.Error -> StatusColors.Red
    FrameSourceStatus.Disconnected -> Color.White.copy(alpha = 0.5f)
}

/** iOS `FrameSourceStatus.label` (PARITY C8). */
@Composable
fun frameStatusLabel(status: FrameSourceStatus): String = when (status) {
    FrameSourceStatus.Disconnected -> stringResource(R.string.vc_frame_disconnected)
    FrameSourceStatus.Connecting -> stringResource(R.string.vc_frame_connecting)
    FrameSourceStatus.Connected -> stringResource(R.string.vc_frame_connected)
    is FrameSourceStatus.Error -> stringResource(R.string.vc_frame_error, stringResource(frameErrorText(status.error)))
}

@StringRes
fun frameErrorText(error: FrameError): Int = when (error) {
    FrameError.NO_CAMERA -> R.string.vc_frame_error_no_camera
    FrameError.IN_USE -> R.string.vc_frame_error_in_use
    FrameError.DISABLED -> R.string.vc_frame_error_disabled
    FrameError.DO_NOT_DISTURB -> R.string.vc_frame_error_dnd
    FrameError.OTHER -> R.string.vc_frame_error_other
    FrameError.GLASSES_NOT_REGISTERED -> R.string.vc_frame_error_glasses_not_registered
    FrameError.GLASSES_NOT_FOUND -> R.string.vc_frame_error_glasses_not_found
    FrameError.GLASSES_DISCONNECTED -> R.string.vc_frame_error_glasses_disconnected
    FrameError.GLASSES_PERMISSION_DENIED -> R.string.vc_frame_error_glasses_permission
    FrameError.GLASSES_HINGES_CLOSED -> R.string.vc_frame_error_glasses_hinges
    FrameError.GLASSES_HOT -> R.string.vc_frame_error_glasses_hot
    FrameError.GLASSES_BATTERY_LOW -> R.string.vc_frame_error_glasses_battery
    FrameError.GLASSES_TIMEOUT -> R.string.vc_frame_error_glasses_timeout
    FrameError.GLASSES_STREAM_FAILED -> R.string.vc_frame_error_glasses_stream
    FrameError.GLASSES_UPDATE_REQUIRED -> R.string.vc_frame_error_glasses_update
    FrameError.GLASSES_META_AI_MISSING -> R.string.vc_frame_error_glasses_meta_ai
    FrameError.GLASSES_BLUETOOTH_DENIED -> R.string.vc_frame_error_glasses_bluetooth
    FrameError.GLASSES_SDK_ERROR -> R.string.vc_frame_error_glasses_sdk
}
