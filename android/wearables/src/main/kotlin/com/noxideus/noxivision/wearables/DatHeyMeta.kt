package com.noxideus.noxivision.wearables

import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.voiceinvocations.VoiceInvocationsStream
import com.meta.wearable.dat.core.voiceinvocations.isVoiceInvocationsIntent
import com.meta.wearable.dat.core.voiceinvocations.startVoiceInvocationsStream
import com.meta.wearable.dat.core.voiceinvocations.types.SessionState
import com.meta.wearable.dat.core.voiceinvocations.types.actions.LaunchApp
import com.meta.wearable.dat.core.voiceinvocations.types.actions.VoiceInvocation
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.HeyMeta
import com.noxideus.noxivision.core.model.HeyMetaCalls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * "Hey Meta, start Noxi Vision" on DAT's voice invocations (ARCHITECTURE.md §6.6). The line
 * ([VoiceInvocationsStream]) is open while Settings want it and the glasses are registered and
 * connected; it closes itself (STOPPED) when they go, and opens again when they are back. Each
 * call is answered to Meta AI, then handed to the session. The Wearables Developer Center app
 * needs the Voice Invocation capability, and its name is what the wearer says.
 */
@Singleton
class DatHeyMeta @Inject constructor(
    private val glasses: GlassesManager,
    @param:ApplicationScope private val scope: CoroutineScope,
) : HeyMeta {

    private val enabled = MutableStateFlow(false)

    private val _ready = MutableStateFlow(false)
    override val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val _calls = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val calls: Flow<Unit> = _calls.asSharedFlow()

    private val merger = HeyMetaCalls(scope, SystemClock::elapsedRealtime) {
        Log.d(TAG, "Hey Meta: call")
        _calls.tryEmit(Unit)
    }

    init {
        if (GlassesSdk.ready) {
            scope.launch {
                combine(enabled, glasses.info) { on, info ->
                    on && info.registration == GlassesRegistration.REGISTERED && info.deviceConnected
                }
                    .distinctUntilChanged()
                    .collectLatest { wanted -> if (wanted) keepOpen() }
            }
        }
    }

    override fun setEnabled(on: Boolean) {
        enabled.value = on
    }

    /** MainActivity was opened or brought back with [intent]: a call, if Meta AI sent it for one (then true). */
    fun onIntent(intent: Intent?): Boolean {
        if (intent == null || !GlassesSdk.ready || !isVoiceInvocationsIntent(intent)) return false
        Log.d(TAG, "Hey Meta: opened by Meta AI")
        merger.onIntent()
        return true
    }

    /** Opens the line, and again after it stops, waiting longer each time it fails to start. */
    private suspend fun keepOpen() {
        var retryMs = RETRY_MS
        while (true) {
            val started = openOnce()
            retryMs = if (started) RETRY_MS else min(retryMs * 2, MAX_RETRY_MS)
            delay(retryMs)
        }
    }

    /** One line, until it stops; true if it started. Closed on the way out, also when cancelled. */
    private suspend fun openOnce(): Boolean {
        val stream = Wearables.startVoiceInvocationsStream(AutoDeviceSelector())
        var started = false
        try {
            coroutineScope {
                val invocations = launch(start = CoroutineStart.UNDISPATCHED) { stream.invocations.collect(::answer) }
                val errors = launch(start = CoroutineStart.UNDISPATCHED) {
                    stream.errors.collect { Log.w(TAG, "Hey Meta: ${it.description}") }
                }
                // It starts by itself; one that never leaves STOPPED did not start (its errors say why).
                val opened = withTimeoutOrNull(START_TIMEOUT_MS) { stream.state.first { it != SessionState.STOPPED } }
                if (opened == null) {
                    Log.w(TAG, "Hey Meta line did not start")
                } else {
                    // Until it stops: the glasses went, or Meta AI closed it.
                    stream.state
                        .onEach { state ->
                            Log.d(TAG, "Hey Meta line: $state")
                            if (state == SessionState.STARTED) started = true
                            _ready.value = state == SessionState.STARTED
                        }
                        .first { it == SessionState.STOPPED }
                }
                invocations.cancel()
                errors.cancel()
            }
        } finally {
            _ready.value = false
            stream.close()
        }
        return started
    }

    /** Every invocation is answered exactly once (Meta's rule), before the mic opens. */
    private suspend fun answer(invocation: VoiceInvocation) {
        if (invocation !is LaunchApp) {
            Log.w(TAG, "Hey Meta: unknown invocation ${invocation::class.simpleName}")
            return
        }
        val answered = scope.launch { Log.d(TAG, "Hey Meta: answered (${invocation.responseHandle.sendSuccess(null)})") }
        // Meta AI lets go of the glasses once answered; a slow answer does not hold the call up.
        withTimeoutOrNull(ANSWER_WAIT_MS) { answered.join() }
        merger.onInvocation()
    }

    private companion object {
        const val TAG = "NoxiVision"

        /** A line that starts and stops is opened again after this; one that fails, after twice as long each time. */
        const val RETRY_MS = 5_000L
        const val MAX_RETRY_MS = 5 * 60_000L

        /** A new line leaves STOPPED within this, or it failed (its errors say why). */
        const val START_TIMEOUT_MS = 15_000L

        /** How long a call waits for Meta AI to take the answer. */
        const val ANSWER_WAIT_MS = 1_500L
    }
}
