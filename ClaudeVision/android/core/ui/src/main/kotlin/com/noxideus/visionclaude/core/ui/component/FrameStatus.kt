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
}
