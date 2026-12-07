package com.noxideus.noxivision.wearables.di

import com.noxideus.noxivision.core.model.FrameSource
import com.noxideus.noxivision.core.model.GlassesCapture
import com.noxideus.noxivision.core.model.GlassesFrames
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.HeyMeta
import com.noxideus.noxivision.wearables.DatGlassesManager
import com.noxideus.noxivision.wearables.DatHeyMeta
import com.noxideus.noxivision.wearables.GlassesPreviewHost
import com.noxideus.noxivision.wearables.GlassesSource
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
    abstract fun glassesCapture(impl: GlassesSource): GlassesCapture

    @Binds
    abstract fun glassesManager(impl: DatGlassesManager): GlassesManager

    @Binds
    abstract fun heyMeta(impl: DatHeyMeta): HeyMeta
}
