package com.noxideus.noxivision.feature.session

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noxideus.noxivision.core.model.Assistant
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.ConfirmKind
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.ui.component.ButtonStyle
import com.noxideus.noxivision.core.ui.component.IconTile
import com.noxideus.noxivision.core.ui.component.NoxiButton
import com.noxideus.noxivision.core.ui.component.NoxiCard
import com.noxideus.noxivision.core.ui.component.NoxiSheet
import com.noxideus.noxivision.core.ui.component.RowDivider
import com.noxideus.noxivision.core.ui.component.SectionFooter
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.core.ui.theme.Graphite
import com.noxideus.noxivision.core.ui.theme.Radius
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class ConfirmationViewModel @Inject constructor(
    private val assistant: AssistantController,
    session: SessionController,
) : ViewModel() {
    val pending: StateFlow<Confirmation?> = assistant.pending

    /** The session state: which confirmation was read aloud and waits for a spoken answer. */
    val session: StateFlow<SessionState> = session.state

    fun answer(id: String, answer: ConfirmAnswer) = assistant.answer(id, answer)
}

/**
 * Shows the assistant's confirmation over any screen (ARCHITECTURE.md §6.8), as [PermissionHost]
 * shows permission rationales. The same confirmation is read aloud and takes a spoken yes or no.
 */
@Composable
fun ConfirmationHost(viewModel: ConfirmationViewModel = hiltViewModel()) {
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val confirmation = pending ?: return
    key(confirmation.id) {
        ConfirmSheet(
            confirmation = confirmation,
            listening = session.voiceConfirm == confirmation.id,
            onAnswer = { viewModel.answer(confirmation.id, it) },
        )
    }
}

/**
 * The rationale sheet's layout (DESIGN.md §9): the kind's glyph on a tile, who acts and what, then
 * exactly what goes out, field by field, and the answer buttons: the verb, "Always allow" for a tool
 * that only reads, and Cancel. A swipe away is Cancel.
 */
@Composable
internal fun ConfirmSheet(confirmation: Confirmation, listening: Boolean, onAnswer: (ConfirmAnswer) -> Unit) {
    var answered by remember { mutableStateOf(false) }
    NoxiSheet(onDismissRequest = { if (!answered) onAnswer(ConfirmAnswer.DENY) }) { closer ->
        fun reply(answer: ConfirmAnswer) {
            answered = true
            closer.close { onAnswer(answer) }
        }
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            IconTile(confirmation.kind.icon(), tint = Graphite.Ink, size = 56.dp, iconSize = 28.dp, radius = Radius.Tile)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(confirmation.app, style = MaterialTheme.typography.labelMedium, color = Graphite.Label3)
                Text(confirmTitle(LocalContext.current, confirmation), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            }
            confirmation.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Graphite.Label2) }
            if (confirmation.fields.isNotEmpty()) {
                NoxiCard {
                    confirmation.fields.forEachIndexed { index, field ->
                        if (index > 0) RowDivider()
                        Column(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(field.name, style = MaterialTheme.typography.labelMedium, color = Graphite.Label3)
                            Text(field.value, style = MaterialTheme.typography.bodyLarge, color = Graphite.Ink)
                        }
                    }
                }
            }
            if (listening) {
                SectionFooter(
                    confirmation.alternate?.let { stringResource(R.string.confirm_voice_alternate, it) }
                        ?: stringResource(R.string.confirm_voice),
                )
            }
            Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NoxiButton(
                    text = stringResource(confirmVerb(confirmation)),
                    onClick = { reply(ConfirmAnswer.ALLOW) },
                    style = ButtonStyle.PRIMARY,
                    modifier = Modifier.fillMaxWidth(),
                )
                confirmation.alternate?.let { alternate ->
                    NoxiButton(
                        text = alternate,
                        onClick = { reply(ConfirmAnswer.ALTERNATE) },
                        style = ButtonStyle.TINTED,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (confirmation.offerAlways) {
                    NoxiButton(
                        text = stringResource(R.string.confirm_always),
                        onClick = { reply(ConfirmAnswer.ALWAYS) },
                        style = ButtonStyle.TINTED,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                NoxiButton(
                    text = stringResource(R.string.confirm_cancel),
                    onClick = { reply(ConfirmAnswer.DENY) },
                    style = ButtonStyle.GHOST,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (confirmation.offerAlways) SectionFooter(stringResource(R.string.confirm_always_footer))
        }
    }
}

@DrawableRes
fun ConfirmKind.icon(): Int = when (this) {
    ConfirmKind.CALL -> NoxiIcons.Call
    ConfirmKind.TEXT -> NoxiIcons.Sms
    ConfirmKind.REPLY -> NoxiIcons.Reply
    ConfirmKind.EMAIL -> NoxiIcons.Mail
    ConfirmKind.CALENDAR -> NoxiIcons.Event
    ConfirmKind.SCREEN -> NoxiIcons.Smartphone
    ConfirmKind.OTHER -> NoxiIcons.Assistant
}

/** The sheet's and the notification's title: "Call Sara Alaoui?", "Send this text?", "Send message?". */
fun confirmTitle(context: Context, confirmation: Confirmation): String = when (confirmation.kind) {
    ConfirmKind.CALL -> context.getString(R.string.confirm_title_call, confirmation.recipient.orEmpty())
    ConfirmKind.TEXT -> context.getString(if (confirmation.app == Assistant.WHATSAPP) R.string.confirm_title_message else R.string.confirm_title_text)
    ConfirmKind.SCREEN -> context.getString(R.string.confirm_title_screen, confirmation.fields.firstOrNull()?.value.orEmpty())
    ConfirmKind.REPLY -> context.getString(R.string.confirm_title_reply, confirmation.app)
    else -> context.getString(R.string.confirm_title_prompt, confirmation.action)
}

/** The yes button's word: Call, Send, Press, or Allow; "Phone call" and "Send as a text" beside WhatsApp. */
@StringRes
fun confirmVerb(confirmation: Confirmation): Int = when {
    confirmation.kind == ConfirmKind.CALL && confirmation.alternate != null -> R.string.confirm_call_phone
    confirmation.kind == ConfirmKind.TEXT && confirmation.alternate != null -> R.string.confirm_send_text
    confirmation.kind == ConfirmKind.SCREEN -> R.string.confirm_press
    confirmation.kind == ConfirmKind.CALL -> R.string.confirm_call
    confirmation.kind == ConfirmKind.TEXT || confirmation.kind == ConfirmKind.REPLY -> R.string.confirm_send
    confirmation.action.startsWith("Send", ignoreCase = true) -> R.string.confirm_send
    else -> R.string.confirm_allow
}
