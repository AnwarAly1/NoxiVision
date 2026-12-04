package com.noxideus.visionclaude.media.camera

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * The camera's own lifecycle, separate from the Activity (ARCHITECTURE.md §8):
 * resumed while the session wants frames, created otherwise. Phase 7 keeps it
 * resumed with the screen off, under the foreground service. Main thread only.
 */
internal class SessionLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }

    override val lifecycle: Lifecycle
        get() = registry

    fun resume() {
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun pause() {
        registry.currentState = Lifecycle.State.CREATED
    }
}
