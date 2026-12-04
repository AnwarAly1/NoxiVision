package com.noxideus.visionclaude.wearables

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Edge-to-edge, aspect-fill glasses video (PARITY H7), like the phone camera preview. */
@Composable
fun GlassesPreview(host: GlassesPreviewHost, modifier: Modifier = Modifier) {
    DisposableEffect(host) {
        host.setPreviewShown(true)
        onDispose { host.setPreviewShown(false) }
    }
    val frame by host.previewFrames.collectAsStateWithLifecycle()
    val current = frame ?: return
    // A new wrapper per frame: the bitmaps are reused, so the pixels changed under the same object.
    val image = remember(current.seq) { current.bitmap.asImageBitmap() }
    Image(bitmap = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}
