package com.noxideus.visionclaude.wearables

import com.noxideus.visionclaude.core.model.SimulatedGlasses
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Release builds have no MockDeviceKit (ARCHITECTURE.md §7.4). */
@Singleton
class NoSimulatedGlasses @Inject constructor() : SimulatedGlasses {
    override val available = false
    override val enabled: StateFlow<Boolean> = MutableStateFlow(false)

    override fun setEnabled(enabled: Boolean) = Unit
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SimulatedGlassesModule {
    @Binds
    abstract fun simulatedGlasses(impl: NoSimulatedGlasses): SimulatedGlasses
}
