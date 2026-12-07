package com.noxideus.noxivision.assistant

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.Contact
import com.noxideus.noxivision.core.model.ContactPhone
import com.noxideus.noxivision.core.model.MediaCommand
import com.noxideus.noxivision.core.model.PhoneActions
import com.noxideus.noxivision.platform.ActivityStarter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone tools on Android (ARCHITECTURE.md §6.8): contacts from ContactsContract, calls placed
 * through Telecom, texts sent with SmsManager from the default SIM, reminders as alarms
 * ([Reminders]), and media keys for whatever is playing. WhatsApp through the rows it adds to the
 * contacts (calls) and its click-to-chat link (messages). [AssistantController] asks for the
 * permissions and the user's yes before it calls these.
 */
@Singleton
class AndroidPhoneActions @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val reminders: Reminders,
    private val starter: ActivityStarter,
) : PhoneActions {

    override suspend fun findContacts(query: String, limit: Int): List<Contact> = withContext(Dispatchers.IO) {
        if (!granted(Manifest.permission.READ_CONTACTS)) return@withContext emptyList()
        val names = LinkedHashMap<Long, String>()
        // The filter URI matches the start of any word of a name, as the Contacts app's search does.
        context.contentResolver.query(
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
        contacts(names)
    }

    override suspend fun contactForNumber(number: String): Contact? = withContext(Dispatchers.IO) {
        if (!granted(Manifest.permission.READ_CONTACTS)) return@withContext null
        val names = LinkedHashMap<Long, String>()
        context.contentResolver.query(
            Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)),
            arrayOf(ContactsContract.PhoneLookup.CONTACT_ID, ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(1)?.let { names[cursor.getLong(0)] = it }
        }
        contacts(names).firstOrNull()
    }

    /** The contacts with these ids and names, with their numbers, addresses and WhatsApp. */
    private fun contacts(names: Map<Long, String>): List<Contact> {
        if (names.isEmpty()) return emptyList()
        val resolver = context.contentResolver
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
        val onWhatsApp = HashSet<Long>()
        resolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.CONTACT_ID),
            "${ContactsContract.Data.CONTACT_ID} IN ($ids) AND ${ContactsContract.Data.MIMETYPE} IN (?, ?)",
            WHATSAPP_CALL_TYPES,
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) onWhatsApp += cursor.getLong(0)
        }
        return names.map { (id, name) ->
            Contact(
                name = name,
                // The same number saved twice (with and without the country code's spacing) counts once.
                phones = phones[id].orEmpty().distinctBy { it.number.filter { c -> c.isDigit() || c == '+' } },
                emails = emails[id].orEmpty().distinctBy { it.lowercase() },
                id = id.toString(),
                whatsApp = id in onWhatsApp,
            )
        }
    }

    /**
     * WhatsApp adds a "Voice call" row to each contact it knows; opening that row starts the call,
     * as the Contacts app does. The row for the contact's mobile number when there are several.
     */
    override suspend fun callOnWhatsApp(contact: Contact, appVisible: Boolean): ActionOutcome = withContext(Dispatchers.IO) {
        val contactId = contact.id?.toLongOrNull() ?: return@withContext ActionOutcome(false, "${contact.name} is not on WhatsApp.")
        val rows = ArrayList<Triple<Long, String, String>>()
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1),
            "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?)",
            arrayOf(contactId.toString(), *WHATSAPP_CALL_TYPES),
            null,
        )?.use { cursor ->
            while (cursor.moveToNext()) rows += Triple(cursor.getLong(0), cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty())
        }
        val mobile = contact.bestPhone?.number?.filter(Char::isDigit)?.takeLast(NUMBER_TAIL)
        val row = rows.firstOrNull { mobile != null && it.third.filter(Char::isDigit).endsWith(mobile) } ?: rows.firstOrNull()
            ?: return@withContext ActionOutcome(false, "${contact.name} is not on WhatsApp.")
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, row.first), row.second)
            .setPackage(if (row.second == WHATSAPP_BUSINESS_CALL) WHATSAPP_BUSINESS else WHATSAPP)
        starter.start(intent, appVisible)?.let { return@withContext ActionOutcome(false, it) }
        ActionOutcome(true, "Calling ${contact.name} on WhatsApp now.")
    }

    /** WhatsApp's click-to-chat link: the chat opens with the message in its box, not sent. */
    override suspend fun writeOnWhatsApp(number: String, message: String, appVisible: Boolean): ActionOutcome {
        val app = listOf(WHATSAPP, WHATSAPP_BUSINESS).firstOrNull(::installed)
            ?: return ActionOutcome(false, "WhatsApp is not installed on the phone.")
        val international = international(number)
            ?: return ActionOutcome(false, "The number $number has no country code, and the phone's country is unknown.")
        val link = Uri.parse("https://api.whatsapp.com/send").buildUpon()
            .appendQueryParameter("phone", international)
            .appendQueryParameter("text", message)
            .build()
        starter.start(Intent(Intent.ACTION_VIEW, link).setPackage(app), appVisible)?.let { return ActionOutcome(false, it) }
        return ActionOutcome(true, "WhatsApp's chat is open with the message written.")
    }

    /** The number with its country code, digits only, as WhatsApp's links take it. */
    private fun international(number: String): String? {
        val trimmed = number.trim()
        if (trimmed.startsWith("+")) return trimmed.filter(Char::isDigit)
        if (trimmed.startsWith("00")) return trimmed.filter(Char::isDigit).drop(2)
        val telephony = context.getSystemService(TelephonyManager::class.java)
        val country = listOf(telephony?.simCountryIso, telephony?.networkCountryIso, Locale.getDefault().country)
            .firstOrNull { !it.isNullOrBlank() }
            ?.uppercase(Locale.ROOT)
            ?: return null
        return PhoneNumberUtils.formatNumberToE164(trimmed, country)?.filter(Char::isDigit)
    }

    private fun installed(packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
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
        const val WHATSAPP = "com.whatsapp"
        const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
        const val WHATSAPP_CALL = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        const val WHATSAPP_BUSINESS_CALL = "vnd.android.cursor.item/vnd.com.whatsapp.w4b.voip.call"
        val WHATSAPP_CALL_TYPES = arrayOf(WHATSAPP_CALL, WHATSAPP_BUSINESS_CALL)

        /** Numbers are matched on their last digits: the country code may be written or not. */
        const val NUMBER_TAIL = 9
    }
}
