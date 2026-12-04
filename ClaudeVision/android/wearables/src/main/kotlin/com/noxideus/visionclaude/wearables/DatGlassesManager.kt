package com.noxideus.visionclaude.wearables

import android.util.Log
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.types.Device
import com.meta.wearable.dat.core.types.LinkState
import com.noxideus.visionclaude.core.model.ApplicationScope
import com.noxideus.visionclaude.core.model.GlassesInfo
import com.noxideus.visionclaude.core.model.GlassesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** iOS `RayBanManager`'s registration and device monitor (PARITY H2, H3, H8) on DAT. */
@Singleton
class DatGlassesManager @Inject constructor(
    private val bridge: GlassesActivityBridge,
    @param:ApplicationScope private val scope: CoroutineScope,
) : GlassesManager {

    private val _info = MutableStateFlow(GlassesInfo())
    override val info: StateFlow<GlassesInfo> = _info.asStateFlow()

    init {
        if (GlassesSdk.ready) observe()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observe() {
        scope.launch {
            Wearables.registrationState.collect { state ->
                Log.d(TAG, "glasses registration: $state")
                val registration = state.toModel()
                _info.update { it.copy(registration = registration, problem = it.problem.takeUnless { registration.clearsProblem() }) }
            }
        }
        scope.launch {
            Wearables.registrationErrorStream.collect { error ->
                Log.w(TAG, "glasses registration error: ${error.description}")
                error.toProblem()?.let { problem -> _info.update { it.copy(problem = problem) } }
            }
        }
        // The first glasses Meta AI knows, preferring connected ones (PARITY H8).
        scope.launch {
            Wearables.devices
                .flatMapLatest { ids ->
                    val flows = ids.mapNotNull { Wearables.devicesMetadata[it] }
                    if (flows.isEmpty()) flowOf(null) else combine(flows) { devices -> devices.pickShown() }
                }
                .collect { device ->
                    _info.update {
                        it.copy(
                            deviceName = device?.name?.takeIf(String::isNotBlank) ?: device?.deviceType?.description,
                            deviceConnected = device?.linkState == LinkState.CONNECTED,
                        )
                    }
                }
        }
    }

    override fun startRegistration(): Boolean {
        if (!GlassesSdk.ready) return false
        _info.update { it.copy(problem = null) }
        return bridge.withActivity { Wearables.startRegistration(it) } != null
    }

    override fun startUnregistration(): Boolean {
        if (!GlassesSdk.ready) return false
        return bridge.withActivity { Wearables.startUnregistration(it) } != null
    }

    override fun allowPermissionPrompt() = bridge.allowPermissionPrompts()

    private fun Array<Device>.pickShown(): Device? = firstOrNull { it.linkState == LinkState.CONNECTED } ?: firstOrNull()

    private companion object {
        const val TAG = "VisionClaude"
    }
}
