package com.noxideus.visionclaude.media.camera

import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/** Lets the UI show the camera's preview without owning the camera (ARCHITECTURE.md §8). */
interface CameraPreviewHost {
    fun attachPreview(surfaceProvider: Preview.SurfaceProvider)

    /** Detaches [surfaceProvider] if it is still the attached one. */
    fun detachPreview(surfaceProvider: Preview.SurfaceProvider)
}

/** Edge-to-edge, aspect-fill camera preview (PARITY C2). */
@Composable
fun CameraPreview(host: CameraPreviewHost, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView-based: behaves inside Compose layouts and animations.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    AndroidView(factory = { view }, modifier = modifier)
    DisposableEffect(host, view) {
        val provider = view.surfaceProvider
        host.attachPreview(provider)
        onDispose { host.detachPreview(provider) }
    }
}
