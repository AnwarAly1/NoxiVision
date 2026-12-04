package com.noxideus.visionclaude.feature.session

import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.Clock
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.NetworkMonitor
import com.noxideus.visionclaude.core.model.PermissionChecker
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.ServerSettings
import com.noxideus.visionclaude.core.model.SettingsRepository
import com.noxideus.visionclaude.core.network.ClaudeTransport
import com.noxideus.visionclaude.core.network.OutgoingMessage
import com.noxideus.visionclaude.core.network.SendResult
import com.noxideus.visionclaude.core.network.ServerEvent
import com.noxideus.visionclaude.core.network.health.HealthChecker
import com.noxideus.visionclaude.core.network.health.HealthResult
import com.noxideus.visionclaude.core.network.health.ServerKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

class FakeTransport : ClaudeTransport {
    override val connection = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    override val events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 16)
    val connects = mutableListOf<ServerEndpoint>()
    var disconnects = 0
    var retries = 0
    val sent = mutableListOf<OutgoingMessage>()
    var sendResult = SendResult.SENT
    var conversationResets = 0

    override fun connect(endpoint: ServerEndpoint) {
        connects += endpoint
        connection.value = ConnectionState.Connecting(0)
    }

    override fun disconnect() {
        disconnects++
        connection.value = ConnectionState.Idle
    }

    override fun retryNow() {
        retries++
    }

    override suspend fun send(message: OutgoingMessage): SendResult {
        sent += message
        return sendResult
    }

    override fun resetConversation() {
        conversationResets++
    }
}

class FakeClock(var now: Long = 1_764_859_200_000L) : Clock {
    override fun nowMs() = now
}

class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state
    override suspend fun current(): AppSettings = state.first()
    override suspend fun updateServer(server: ServerSettings) {
        state.value = state.value.copy(server = server)
    }
}

class FakePermissionChecker(var granted: Boolean = true) : PermissionChecker {
    override fun isGranted(permission: AppPermission) = granted
}

class FakeNetworkMonitor : NetworkMonitor {
    override val isOnline = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
}

class FakeHealthChecker(var result: HealthResult = HealthResult.Ok(ServerKind.Channel(0, true, true))) : HealthChecker {
    val checked = mutableListOf<ServerEndpoint>()
    override suspend fun check(endpoint: ServerEndpoint): HealthResult {
        checked += endpoint
        return result
    }
}

val CONFIGURED = AppSettings(server = ServerSettings(host = "192.168.1.20", port = 18790, token = "tok"))
