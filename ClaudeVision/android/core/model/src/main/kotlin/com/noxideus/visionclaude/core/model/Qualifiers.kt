package com.noxideus.visionclaude.core.model

import javax.inject.Qualifier

/** A process-wide [kotlinx.coroutines.CoroutineScope] on the main thread that outlives screens. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope
