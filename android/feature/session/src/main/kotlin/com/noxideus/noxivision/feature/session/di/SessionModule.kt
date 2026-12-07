package com.noxideus.noxivision.feature.session.di

import com.noxideus.noxivision.core.model.SessionConnection
import com.noxideus.noxivision.feature.session.AssistantController
import com.noxideus.noxivision.feature.session.AssistantPort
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
}
