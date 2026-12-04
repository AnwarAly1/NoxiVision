package com.noxideus.visionclaude.core.model

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ServerSettingsTest {

    @Test
    fun `complete only with host, token and a valid port`() {
        assertThat(ServerSettings("192.168.1.20", 18790, "t").isComplete).isTrue()
        assertThat(ServerSettings("", 18790, "t").isComplete).isFalse()
        assertThat(ServerSettings("192.168.1.20", 18790, " ").isComplete).isFalse()
        assertThat(ServerSettings("192.168.1.20", 0, "t").isComplete).isFalse()
        assertThat(ServerSettings("192.168.1.20", 65536, "t").isComplete).isFalse()
    }

    @Test
    fun `endpoint is trimmed`() {
        assertThat(ServerSettings(" mac.local ", 18790, " tok ").toEndpoint()).isEqualTo(ServerEndpoint("mac.local", 18790, "tok"))
    }

    @Test
    fun `toString never prints the token`() {
        assertThat(ServerSettings("h", 1, "s3cret-token").toString()).doesNotContain("s3cret-token")
        assertThat(ServerEndpoint("h", 1, "s3cret-token").toString()).doesNotContain("s3cret-token")
    }

    @Test
    fun `isActive covers connecting, connected and reconnecting only`() {
        assertThat(ConnectionState.Idle.isActive).isFalse()
        assertThat(ConnectionState.AuthFailed.isActive).isFalse()
        assertThat(ConnectionState.Connecting(0).isActive).isTrue()
        assertThat(ConnectionState.Connected.isActive).isTrue()
        assertThat(ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped).isActive).isTrue()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class PermissionCoordinatorTest {

    @Test
    fun `request suspends until the UI reports a result`() = runTest(UnconfinedTestDispatcher()) {
        val coordinator = PermissionCoordinator()
        val result = async { coordinator.request(AppPermission.LOCAL_NETWORK) }

        assertThat(coordinator.pending.value).isEqualTo(AppPermission.LOCAL_NETWORK)
        assertThat(result.isCompleted).isFalse()

        coordinator.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.GRANTED)
        assertThat(result.await()).isEqualTo(PermissionResult.GRANTED)
        assertThat(coordinator.pending.value).isNull()
    }

    @Test
    fun `a cancelled request clears the pending permission`() = runTest(UnconfinedTestDispatcher()) {
        val coordinator = PermissionCoordinator()
        val result = async { coordinator.request(AppPermission.LOCAL_NETWORK) }
        result.cancel()
        assertThat(coordinator.pending.value).isNull()
    }

    @Test
    fun `requests are served one at a time`() = runTest(UnconfinedTestDispatcher()) {
        val coordinator = PermissionCoordinator()
        val first = async { coordinator.request(AppPermission.LOCAL_NETWORK) }
        val second = async { coordinator.request(AppPermission.LOCAL_NETWORK) }

        coordinator.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.DENIED)
        assertThat(first.await()).isEqualTo(PermissionResult.DENIED)
        assertThat(second.isCompleted).isFalse()
        assertThat(coordinator.pending.value).isEqualTo(AppPermission.LOCAL_NETWORK)

        coordinator.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.GRANTED)
        assertThat(second.await()).isEqualTo(PermissionResult.GRANTED)
    }

    @Test
    fun `a result with nothing pending is ignored`() {
        val coordinator = PermissionCoordinator()
        coordinator.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.GRANTED)
        assertThat(coordinator.pending.value).isNull()
    }
}
