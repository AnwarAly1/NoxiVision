package com.noxideus.noxivision.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.Contact
import com.noxideus.noxivision.core.model.ContactPhone
import com.noxideus.noxivision.core.model.MediaCommand
import com.noxideus.noxivision.core.model.PhoneActions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone tools on Android (ARCHITECTURE.md §6.8): contacts from ContactsContract, calls placed
 * through Telecom, texts sent with SmsManager from the default SIM, reminders as alarms
 * ([Reminders]), and media keys for whatever is playing. [AssistantController] asks for the
 * permissions and the user's yes before it calls these.
 */
@Singleton
class AndroidPhoneActions @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val reminders: Reminders,
) : PhoneActions {

    override suspend fun findContacts(query: String, limit: Int): List<Contact> = withContext(Dispatchers.IO) {
        if (!granted(Manifest.permission.READ_CONTACTS)) return@withContext emptyList()
        val resolver = context.contentResolver
        val names = LinkedHashMap<Long, String>()
        // The filter URI matches the start of any word of a name, as the Contacts app's search does.
        resolver.query(
            Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query.trim())),
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            null,
            null,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
        )?.use { cursor ->
            while (cursor.moveToNext() && names.size < limit) {
                val name = cursor.getString(1) ?: continue
                names[cursor.getLong(0)] = name
            }
        }
        if (names.isEmpty()) return@withContext emptyList()
        val ids = names.keys.joinToString(",")
        val phones = HashMap<Long, MutableList<ContactPhone>>()
        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
            ),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} IN ($ids)",
            null,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val number = cursor.getString(1)?.trim()?.takeIf(String::isNotEmpty) ?: continue
                phones.getOrPut(cursor.getLong(0)) { mutableListOf() } += ContactPhone(number, phoneLabel(cursor.getInt(2)))
            }
        }
        val emails = HashMap<Long, MutableList<String>>()
        resolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.CONTACT_ID, ContactsContract.CommonDataKinds.Email.ADDRESS),
            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} IN ($ids)",
            null,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val address = cursor.getString(1)?.trim()?.takeIf(String::isNotEmpty) ?: continue
                emails.getOrPut(cursor.getLong(0)) { mutableListOf() } += address
            }
        }
        names.map { (id, name) ->
            Contact(
                name = name,
                // The same number saved twice (with and without the country code's spacing) counts once.
                phones = phones[id].orEmpty().distinctBy { it.number.filter { c -> c.isDigit() || c == '+' } },
                emails = emails[id].orEmpty().distinctBy { it.lowercase() },
            )
        }
    }

    override suspend fun call(number: String): ActionOutcome {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            return ActionOutcome(false, "Noxi Vision may not place calls on this phone.")
        }
        return try {
            context.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), Bundle())
            ActionOutcome(true, "Calling $number now.")
        } catch (e: SecurityException) {
            Log.w(TAG, "call refused", e)
            ActionOutcome(false, "The phone refused to place the call.")
        }
    }

    override suspend fun sendText(number: String, message: String): ActionOutcome {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return ActionOutcome(false, "Noxi Vision may not send texts on this phone.")
        }
        return try {
            val sms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            // Android writes texts sent this way to the Messages app's history itself.
            sms.sendMultipartTextMessage(number, null, sms.divideMessage(message), null, null)
            ActionOutcome(true, "Text sent to $number.")
        } catch (e: RuntimeException) {
            // No SIM or no default one for texts, or the carrier refused.
            Log.w(TAG, "text not sent", e)
            ActionOutcome(false, "The phone could not send the text (${e.javaClass.simpleName}).")
        }
    }

    override suspend fun setReminder(atMs: Long, text: String): ActionOutcome {
        reminders.add(atMs, text)
        return ActionOutcome(true, "set")
    }

    override fun remindersExact(): Boolean = reminders.exact()

    override fun media(command: MediaCommand): ActionOutcome {
        val key = when (command) {
            MediaCommand.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            MediaCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        val audio = context.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        val done = when (command) {
            MediaCommand.PLAY -> "Playing."
            MediaCommand.PAUSE -> "Paused."
            MediaCommand.NEXT -> "Skipped to the next track."
            MediaCommand.PREVIOUS -> "Back to the previous track."
        }
        return ActionOutcome(true, "$done (The media key went to the app that last played.)")
    }

    private fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun phoneLabel(type: Int): String = when (type) {
        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "mobile"
        ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "home"
        ContactsContract.CommonDataKinds.Phone.TYPE_WORK, ContactsContract.CommonDataKinds.Phone.TYPE_WORK_MOBILE -> "work"
        else -> "other"
    }

    private companion object {
        const val TAG = "NoxiVision"
    }
}
