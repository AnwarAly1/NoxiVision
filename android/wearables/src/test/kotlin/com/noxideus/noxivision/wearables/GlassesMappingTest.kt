package com.noxideus.noxivision.wearables

import com.google.common.truth.Truth.assertThat
import com.meta.wearable.dat.camera.types.StreamError
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.core.types.Device
import com.meta.wearable.dat.core.types.DeviceCompatibility
import com.meta.wearable.dat.core.types.DeviceSessionError
import com.meta.wearable.dat.core.types.HingeState
import com.meta.wearable.dat.core.types.LinkState
import com.meta.wearable.dat.core.types.PermissionError
import com.meta.wearable.dat.core.types.RegistrationError
import com.meta.wearable.dat.core.types.RegistrationState
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.GlassesRegistrationProblem
import org.junit.Test

class GlassesMappingTest {

    @Test
    fun `registration states map one to one, AVAILABLE meaning not registered yet`() {
        assertThat(RegistrationState.AVAILABLE.toModel()).isEqualTo(GlassesRegistration.NOT_REGISTERED)
        assertThat(RegistrationState.REGISTERED.toModel()).isEqualTo(GlassesRegistration.REGISTERED)
        assertThat(RegistrationState.UNAVAILABLE.toModel()).isEqualTo(GlassesRegistration.UNAVAILABLE)
        assertThat(RegistrationState.entries.map { it.toModel() }.toSet()).containsExactlyElementsIn(GlassesRegistration.entries)
        assertThat(GlassesRegistration.REGISTERED.clearsProblem()).isTrue()
        assertThat(GlassesRegistration.NOT_REGISTERED.clearsProblem()).isFalse()
    }

    @Test
    fun `registration errors, with nothing shown for the already-done ones`() {
        assertThat(RegistrationError.META_AI_NOT_INSTALLED.toProblem()).isEqualTo(GlassesRegistrationProblem.META_AI_MISSING)
        assertThat(RegistrationError.UNAUTHORIZED.toProblem()).isEqualTo(GlassesRegistrationProblem.UNAUTHORIZED)
        assertThat(RegistrationError.FAILED_TO_REGISTER.toProblem()).isEqualTo(GlassesRegistrationProblem.FAILED)
        assertThat(RegistrationError.ALREADY_REGISTERED.toProblem()).isNull()
        assertThat(RegistrationError.ALREADY_UNREGISTERED.toProblem()).isNull()
    }

    @Test
    fun `stream states show as iOS shows them`() {
        assertThat(StreamState.STREAMING.phase()).isEqualTo(StreamPhase.STREAMING)
        assertThat(StreamState.STARTING.phase()).isEqualTo(StreamPhase.ACTIVE)
        assertThat(StreamState.PAUSED.phase()).isEqualTo(StreamPhase.ACTIVE)
        assertThat(StreamState.STOPPED.phase()).isEqualTo(StreamPhase.ENDED)
        assertThat(StreamState.CLOSED.phase()).isEqualTo(StreamPhase.ENDED)
    }

    @Test
    fun `stream errors map to glasses errors, the informational one to none`() {
        assertThat(StreamError.STREAM_ERROR.toFrameError()).isNull()
        assertThat(StreamError.HINGE_CLOSED.toFrameError()).isEqualTo(FrameError.GLASSES_HINGES_CLOSED)
        assertThat(StreamError.PEAK_POWER_LIMIT.toFrameError()).isEqualTo(FrameError.GLASSES_BATTERY_LOW)
        assertThat(StreamError.CRITICAL_STREAM_ERROR.toFrameError()).isEqualTo(FrameError.GLASSES_STREAM_FAILED)
        StreamError.entries.mapNotNull { it.toFrameError() }.forEach { assertThat(it.name).startsWith("GLASSES_") }
    }

    @Test
    fun `session errors map to glasses errors, bookkeeping ones to none`() {
        assertThat(DeviceSessionError.NO_ELIGIBLE_DEVICE.toFrameError()).isEqualTo(FrameError.GLASSES_NOT_FOUND)
        assertThat(DeviceSessionError.SESSION_ENDED_BY_DEVICE.toFrameError()).isEqualTo(FrameError.GLASSES_DISCONNECTED)
        assertThat(DeviceSessionError.NOT_REGISTERED.toFrameError()).isEqualTo(FrameError.GLASSES_NOT_REGISTERED)
        // Meta's version guide: not one "update" state, since each is fixed somewhere else.
        assertThat(DeviceSessionError.DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED.toFrameError())
            .isEqualTo(FrameError.GLASSES_APP_UPDATE_REQUIRED)
        assertThat(DeviceSessionError.INSUFFICIENT_SDK_VERSION.toFrameError()).isEqualTo(FrameError.GLASSES_SDK_OUTDATED)
        assertThat(DeviceSessionError.CAPABILITY_ALREADY_ADDED.toFrameError()).isNull()
        assertThat(DeviceSessionError.SESSION_IDLE.toFrameError()).isNull()
        DeviceSessionError.entries.mapNotNull { it.toFrameError() }.forEach { assertThat(it.name).startsWith("GLASSES_") }
    }

    @Test
    fun `permission errors map to glasses errors`() {
        assertThat(PermissionError.META_AI_NOT_INSTALLED.toFrameError()).isEqualTo(FrameError.GLASSES_META_AI_MISSING)
        assertThat(PermissionError.NO_DEVICE.toFrameError()).isEqualTo(FrameError.GLASSES_NOT_FOUND)
        PermissionError.entries.map { it.toFrameError() }.forEach { assertThat(it.name).startsWith("GLASSES_") }
    }

    @Test
    fun `only problems that can pass by themselves are retried`() {
        assertThat(FrameError.GLASSES_DISCONNECTED.retryable()).isTrue()
        assertThat(FrameError.GLASSES_NOT_FOUND.retryable()).isTrue()
        assertThat(FrameError.GLASSES_TIMEOUT.retryable()).isTrue()
        assertThat(FrameError.GLASSES_NOT_REGISTERED.retryable()).isFalse()
        assertThat(FrameError.GLASSES_PERMISSION_DENIED.retryable()).isFalse()
        // Retried: the retry waits until they are open again.
        assertThat(FrameError.GLASSES_HINGES_CLOSED.retryable()).isTrue()
        assertThat(FrameError.GLASSES_UPDATE_REQUIRED.retryable()).isFalse()
        assertThat(FrameError.GLASSES_APP_UPDATE_REQUIRED.retryable()).isFalse()
        assertThat(FrameError.GLASSES_SDK_OUTDATED.retryable()).isFalse()
        assertThat(FrameError.GLASSES_BATTERY_LOW.retryable()).isFalse()
    }

    @Test
    fun `a session can start only on connected, compatible glasses`() {
        assertThat(emptyList<Device>().availability()).isEqualTo(GlassesAvailability.ABSENT)
        assertThat(listOf(glasses(LinkState.DISCONNECTED)).availability()).isEqualTo(GlassesAvailability.ABSENT)
        assertThat(listOf(glasses(LinkState.CONNECTING)).availability()).isEqualTo(GlassesAvailability.ABSENT)
        assertThat(listOf(glasses(LinkState.CONNECTED)).availability()).isEqualTo(GlassesAvailability.READY)
        // Their version is still being read: wait for it, as the SDK's selector does.
        assertThat(listOf(glasses(LinkState.CONNECTED, DeviceCompatibility.UNDEFINED)).availability())
            .isEqualTo(GlassesAvailability.ABSENT)
    }

    @Test
    fun `folded glasses are waited for until they open`() {
        assertThat(listOf(glasses(LinkState.CONNECTED, hinges = HingeState.CLOSED)).availability())
            .isEqualTo(GlassesAvailability.FOLDED)
        assertThat(listOf(glasses(LinkState.CONNECTED, hinges = HingeState.OPEN)).availability())
            .isEqualTo(GlassesAvailability.READY)
        // Not reported yet: the session is tried.
        assertThat(listOf(glasses(LinkState.CONNECTED, hinges = HingeState.UNKNOWN)).availability())
            .isEqualTo(GlassesAvailability.READY)
        assertThat(listOf(glasses(LinkState.DISCONNECTED, hinges = HingeState.CLOSED)).availability())
            .isEqualTo(GlassesAvailability.ABSENT)
    }

    @Test
    fun `connected glasses that need an update say so, unless another pair is ready`() {
        val outdated = glasses(LinkState.CONNECTED, DeviceCompatibility.DEVICE_UPDATE_REQUIRED)
        assertThat(listOf(outdated).availability()).isEqualTo(GlassesAvailability.UPDATE_REQUIRED)
        assertThat(listOf(outdated).availability().updateError()).isEqualTo(FrameError.GLASSES_UPDATE_REQUIRED)
        assertThat(listOf(glasses(LinkState.CONNECTED, DeviceCompatibility.SDK_UPDATE_REQUIRED)).availability())
            .isEqualTo(GlassesAvailability.SDK_OUTDATED)
        assertThat(GlassesAvailability.SDK_OUTDATED.updateError()).isEqualTo(FrameError.GLASSES_SDK_OUTDATED)
        assertThat(GlassesAvailability.READY.updateError()).isNull()
        assertThat(listOf(outdated, glasses(LinkState.CONNECTED)).availability()).isEqualTo(GlassesAvailability.READY)
        // Not connected: nothing is known until they are.
        assertThat(listOf(glasses(LinkState.DISCONNECTED, DeviceCompatibility.DEVICE_UPDATE_REQUIRED)).availability())
            .isEqualTo(GlassesAvailability.ABSENT)
    }

    @Test
    fun `a lost session is named by how the glasses are now`() {
        assertThat(GlassesAvailability.ABSENT.lossError()).isEqualTo(FrameError.GLASSES_DISCONNECTED)
        assertThat(GlassesAvailability.FOLDED.lossError()).isEqualTo(FrameError.GLASSES_HINGES_CLOSED)
        // Still there, but the video stopped.
        assertThat(GlassesAvailability.READY.lossError()).isEqualTo(FrameError.GLASSES_STREAM_FAILED)
        GlassesAvailability.entries.forEach { assertThat(it.lossError().name).startsWith("GLASSES_") }
    }

    @Test
    fun `the log names each pair's link and compatibility`() {
        assertThat(emptyList<Device>().describe()).isEqualTo("none known")
        assertThat(listOf(glasses(LinkState.CONNECTING)).describe()).contains("CONNECTING COMPATIBLE hinges UNKNOWN")
    }

    private fun glasses(
        link: LinkState,
        compatibility: DeviceCompatibility = DeviceCompatibility.COMPATIBLE,
        hinges: HingeState = HingeState.UNKNOWN,
    ) = Device(name = "Oakley Meta HSTN", linkState = link, compatibility = compatibility, hingeState = hinges)
}
