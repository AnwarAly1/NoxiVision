package com.noxideus.visionclaude.feature.session.di

import com.noxideus.visionclaude.core.model.SessionConnection
import com.noxideus.visionclaude.feature.session.SessionController
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {
    @Binds
    abstract fun sessionConnection(controller: SessionController): SessionConnection
}
