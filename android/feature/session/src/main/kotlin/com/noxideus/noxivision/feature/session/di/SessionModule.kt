package com.noxideus.noxivision.feature.session.di

import com.noxideus.noxivision.core.model.CameraCapture
import com.noxideus.noxivision.core.model.SessionConnection
import com.noxideus.noxivision.feature.session.AssistantController
import com.noxideus.noxivision.feature.session.AssistantPort
import com.noxideus.noxivision.feature.session.CameraHold
import com.noxideus.noxivision.feature.session.CaptureController
import com.noxideus.noxivision.feature.session.SessionController
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {
    @Binds
    abstract fun sessionConnection(controller: SessionController): SessionConnection

    @Binds
    abstract fun assistant(controller: AssistantController): AssistantPort

    @Binds
    abstract fun cameraCapture(controller: CaptureController): CameraCapture

    @Binds
    abstract fun cameraHold(controller: CaptureController): CameraHold
}
