package com.noxideus.visionclaude.wearables.di

import com.noxideus.visionclaude.core.model.FrameSource
import com.noxideus.visionclaude.core.model.GlassesFrames
import com.noxideus.visionclaude.core.model.GlassesManager
import com.noxideus.visionclaude.wearables.DatGlassesManager
import com.noxideus.visionclaude.wearables.GlassesPreviewHost
import com.noxideus.visionclaude.wearables.GlassesSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class WearablesModule {
    @Binds
    @GlassesFrames
    abstract fun glassesFrames(impl: GlassesSource): FrameSource

    @Binds
    abstract fun glassesPreviewHost(impl: GlassesSource): GlassesPreviewHost

    @Binds
    abstract fun glassesManager(impl: DatGlassesManager): GlassesManager
}
