package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Directions
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.LocationSettings
import com.noxideus.noxivision.core.model.NavigationStart
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.SpeechItem
import com.noxideus.noxivision.core.model.TravelMode
import com.noxideus.noxivision.core.model.Trip
import com.noxideus.noxivision.core.model.Whereabouts
import com.noxideus.noxivision.core.model.wireText
import com.noxideus.noxivision.core.network.ServerEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Where the phone is goes with each message, and directions in a reply start Google Maps (ARCHITECTURE.md §6.7). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionLocationTest {

    private val transport = FakeTransport()
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val settings = FakeSettingsRepository(CONFIGURED)
    private val background = FakeBackgroundSession()
    private val output = FakeSpeechOutput()
    private val location = FakeLocationSource()
    private val navigator = FakeNavigator()

    private val here = Whereabouts(latitude = 33.5731, longitude = -7.5898, accuracyM = 10f, address = "Boulevard d'Anfa, Casablanca, Morocco")

    private fun TestScope.controller() = SessionController(
        transport, settings, FakeModesRepository(), permissions, requester, FakeNetworkMonitor(), background,
        FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), FakeSpeechToText(), output,
        FakeAudioRouter(), FakeWakeWordListener(), FakeEarcons(), location, navigator, FakeClock(now = 1_000), backgroundScope, AssistantPort.None,
    )

    private fun TestScope.connected(): SessionController = controller().also {
        it.onUiStarted()
        transport.connection.value = ConnectionState.Connected
    }

    private fun runLocationTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `each message says where the phone is, under the mode's prompt`() = runLocationTest {
        location.here = here
        val controller = connected()

        controller.sendText("Where am I?")

        assertThat(location.prepares).isEqualTo(1)
        assertThat(location.waits).containsExactly(SessionController.LOCATION_WAIT_MS)
        assertThat(transport.sent.single().text).isEqualTo(BuiltInModes.General.wireText("Where am I?", context = listOf(here.wireLine())))
    }

    @Test
    fun `with Google Maps there, Claude is told how to ask for directions`() = runLocationTest {
        location.here = here
        navigator.available = true
        val controller = connected()

        controller.sendText("Take me home")

        assertThat(transport.sent.single().text)
            .isEqualTo(BuiltInModes.General.wireText("Take me home", context = listOf(here.wireLine(), Directions.INSTRUCTION)))
    }

    @Test
    fun `sharing off, or no permission, sends no location`() = runLocationTest {
        location.here = here
        settings.state.value = CONFIGURED.copy(location = LocationSettings(shareWithClaude = false))
        val controller = connected()
        controller.sendText("one")
        assertThat(location.waits).isEmpty()
        assertThat(transport.sent.last().text).isEqualTo(BuiltInModes.General.wireText("one"))

        settings.state.value = CONFIGURED
        permissions.locationGranted = false
        transport.events.emit(ServerEvent.Reply("r1", "Yes.", audioUrl = null))
        controller.sendText("two")
        assertThat(location.prepares).isEqualTo(0)
        assertThat(transport.sent.last().text).isEqualTo(BuiltInModes.General.wireText("two"))
    }

    @Test
    fun `no place found sends the message without it`() = runLocationTest {
        val controller = connected()
        controller.sendText("hi")
        assertThat(transport.sent.single().text).isEqualTo(BuiltInModes.General.wireText("hi"))
    }

    @Test
    fun `the permission is asked once, at a Connect tap, and the answer does not matter`() = runLocationTest {
        permissions.locationGranted = false
        val controller = controller()

        controller.connect()
        assertThat(requester.pending.value).isEqualTo(AppPermission.LOCATION)
        requester.onResult(AppPermission.LOCATION, PermissionResult.DENIED)
        assertThat(transport.connects).hasSize(1)
        assertThat(settings.state.value.location.permissionAsked).isTrue()

        controller.connect()
        assertThat(requester.pending.value).isNull()
        assertThat(transport.connects).hasSize(2)
    }

    @Test
    fun `nothing is asked with sharing off, or at the launch's own connect`() = runLocationTest {
        permissions.locationGranted = false
        val controller = controller()
        controller.onAppStart()
        assertThat(requester.pending.value).isNull()

        settings.state.value = CONFIGURED.copy(location = LocationSettings(shareWithClaude = false))
        controller.connect()
        assertThat(requester.pending.value).isNull()
    }

    @Test
    fun `a location granted at Connect reaches the session service`() = runLocationTest {
        permissions.locationGranted = false
        val controller = controller()
        controller.onUiStarted()
        controller.connect()
        val starts = background.starts
        permissions.locationGranted = true
        requester.onResult(AppPermission.LOCATION, PermissionResult.GRANTED)
        assertThat(background.starts).isGreaterThan(starts)
    }

    @Test
    fun `directions start Maps once the reply has been read, without the tag, and the mic stays closed`() = runLocationTest {
        val controller = connected()
        controller.sendText("Take me to the Hassan II Mosque")

        transport.events.emit(ServerEvent.Reply("r1", "Very good, sir. [navigate: Hassan II Mosque, Casablanca]", audioUrl = null))

        val state = controller.state.value
        assertThat(state.transcript.last { it.role == Role.ASSISTANT }.text).isEqualTo("Very good, sir.")
        assertThat(output.queued).containsExactly(SpeechItem.Text("Very good, sir."))
        assertThat(navigator.started).isEmpty()

        output.finish()

        assertThat(navigator.started).containsExactly(Trip("Hassan II Mosque, Casablanca", TravelMode.DRIVING) to true)
        assertThat(controller.state.value.listening).isFalse()
    }

    @Test
    fun `the server's audio would read the tag out, so the phone reads the text`() = runLocationTest {
        val controller = connected()
        controller.sendText("Walk me to the medina")
        transport.events.emit(ServerEvent.Reply("r1", "This way, sir. [navigate walking: Old Medina, Casablanca]", audioUrl = "http://h/files/tts-1.mp3"))
        assertThat(output.queued).containsExactly(SpeechItem.Text("This way, sir."))

        // Without a tag, the server's audio plays as before.
        transport.events.emit(ServerEvent.Reply("r2", "Anything else, sir?", audioUrl = "http://h/files/tts-2.mp3"))
        assertThat(output.queued.last()).isEqualTo(SpeechItem.RemoteAudio("http://h/files/tts-2.mp3", "Anything else, sir?"))
    }

    @Test
    fun `interrupting the reply starts the directions at once, and an edit does not start them again`() = runLocationTest {
        val controller = connected()
        controller.sendText("Petrol, please")
        transport.events.emit(ServerEvent.Reply("r1", "The nearest one, sir. [navigate: petrol station]", audioUrl = null))

        controller.interruptSpeaking()
        assertThat(navigator.started.map { it.first }).containsExactly(Trip("petrol station"))

        transport.events.emit(ServerEvent.Reply("r1", "The nearest one, sir, two minutes away. [navigate: petrol station]", audioUrl = null))
        assertThat(navigator.started).hasSize(1)
    }

    @Test
    fun `a tag alone starts the directions at once, in the background too`() = runLocationTest {
        val controller = connected()
        controller.onUiStopped()
        controller.sendText("home")
        transport.events.emit(ServerEvent.Reply("r1", "[navigate: home]", audioUrl = null))
        assertThat(output.queued).isEmpty()
        assertThat(navigator.started).containsExactly(Trip("home") to false)
    }

    @Test
    fun `no Maps, or nothing could start them, shows why`() = runLocationTest {
        val controller = connected()
        navigator.result = NavigationStart.UNAVAILABLE
        controller.sendText("one")
        transport.events.emit(ServerEvent.Reply("r1", "[navigate: Rabat]", audioUrl = null))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.MapsUnavailable)

        navigator.result = NavigationStart.BLOCKED
        controller.sendText("two")
        transport.events.emit(ServerEvent.Reply("r2", "[navigate: Fez]", audioUrl = null))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.DirectionsBlocked)
    }
}
