package com.noxideus.noxivision.media.camera.di

import com.noxideus.noxivision.core.model.CodeReader
import com.noxideus.noxivision.core.model.FrameSource
import com.noxideus.noxivision.media.camera.CameraPreviewHost
import com.noxideus.noxivision.media.camera.PhoneCameraSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The phone camera is the unqualified [FrameSource]; the glasses' is `@GlassesFrames` (:wearables). */
@Module
@InstallIn(SingletonComponent::class)
abstract class CameraModule {
    @Binds
    abstract fun frameSource(impl: PhoneCameraSource): FrameSource

    @Binds
    abstract fun previewHost(impl: PhoneCameraSource): CameraPreviewHost

    /** Only the phone camera reads barcodes, as on iOS (PARITY D). */
    @Binds
    abstract fun codeReader(impl: PhoneCameraSource): CodeReader
}
