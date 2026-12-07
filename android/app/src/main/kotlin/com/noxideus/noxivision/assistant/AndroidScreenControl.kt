package com.noxideus.noxivision.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.ScreenControl
import com.noxideus.noxivision.core.model.ScreenElement
import com.noxideus.noxivision.core.model.ScreenGesture
import com.noxideus.noxivision.core.model.ScreenReading
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The screen for the assistant (read_screen, screen_action; ARCHITECTURE.md §6.8), through
 * [ScreenService]. A reading lists the app, its text, and what can be acted on, numbered:
 *
 *     [3] button "Send"
 *     [4] field "Message": "See you at 8"
 *     [5] item "Ali Benali, Are you coming?, 14:02"
 *
 * The numbers hold until the next reading. Password fields are named, never read or typed into.
 * Main thread.
 */
@Singleton
class AndroidScreenControl @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ScreenControl {

    override val enabled: StateFlow<Boolean> = ScreenService.connected

    private val switch = ScreenSwitch(context)

    override fun canTurnOn(): Boolean = switch.canTurnOn()

    override fun turn(on: Boolean): Boolean = switch.turn(on)

    /** The last reading's elements by number, with their nodes. */
    private var elements: Map<Int, Pair<ScreenElement, AccessibilityNodeInfo>> = emptyMap()

    override fun read(): ScreenReading? {
        val service = ScreenService.instance ?: return null
        val root = service.rootInActiveWindow ?: return null
        val app = appName(root.packageName?.toString())
        val reading = Reading(app)
        reading.walk(root, labelled = false, depth = 0)
        elements = reading.elements
        Log.d(TAG, "screen read: ${reading.elements.size} elements")
        return ScreenReading(app, reading.text())
    }

    override fun element(number: Int): ScreenElement? = elements[number]?.first

    override suspend fun act(gesture: ScreenGesture, element: Int?, text: String?): ActionOutcome = withContext(Dispatchers.Main) {
        val service = ScreenService.instance ?: return@withContext ActionOutcome(false, "Screen control is off.")
        val target = element?.let { number ->
            val (described, node) = elements[number] ?: return@withContext ActionOutcome(false, "No element $number: read the screen again.")
            // The screen changed since the reading: the node is gone.
            if (!node.refresh()) return@withContext ActionOutcome(false, "The screen changed: read it again.")
            described to node
        }
        val done = when (gesture) {
            ScreenGesture.TAP -> {
                val (described, node) = target ?: return@withContext ActionOutcome(false, "Which element? Give its number.")
                if (press(service, node)) "Pressed ${described.role} \"${described.label}\"." else null
            }
            ScreenGesture.TYPE -> {
                val (described, node) = target ?: return@withContext ActionOutcome(false, "Which field? Give its number.")
                if (described.secret) return@withContext ActionOutcome(false, "That is a password field: the user types passwords themselves.")
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text.orEmpty()) }
                if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "Typed into \"${described.label}\"." else null
            }
            ScreenGesture.SCROLL_DOWN, ScreenGesture.SCROLL_UP -> {
                val node = target?.second ?: service.rootInActiveWindow?.let(::firstScrollable)
                    ?: return@withContext ActionOutcome(false, "Nothing on the screen scrolls.")
                val action = if (gesture == ScreenGesture.SCROLL_DOWN) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (node.performAction(action)) "Scrolled ${if (gesture == ScreenGesture.SCROLL_DOWN) "down" else "up"}." else null
            }
            ScreenGesture.BACK -> if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) "Went back." else null
            ScreenGesture.HOME -> if (service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) "Went to the home screen." else null
        } ?: return@withContext ActionOutcome(false, "The app did not take the ${gesture.wire.replace('_', ' ')}.")
        // The app answers: what the user sees next is in the next reading.
        delay(SETTLE_MS)
        ActionOutcome(true, "$done Read the screen again to see what changed.")
    }

    override suspend fun pressWhatsAppSend(): ActionOutcome = withContext(Dispatchers.Main) {
        repeat(SEND_TRIES) {
            val root = ScreenService.instance?.rootInActiveWindow
            val app = root?.packageName?.toString()
            if (root != null && app in WHATSAPP_APPS) {
                val send = root.findAccessibilityNodeInfosByViewId("$app:id/send").firstOrNull { it.isVisibleToUser && it.isEnabled }
                if (send != null && send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    Log.d(TAG, "WhatsApp: sent")
                    return@withContext ActionOutcome(true, "Sent on WhatsApp.")
                }
            }
            delay(SEND_WAIT_MS)
        }
        Log.w(TAG, "WhatsApp: no Send button on the screen")
        ActionOutcome(
            false,
            "WhatsApp's Send button was not on the screen (the phone may be locked): the message is written in the chat, not sent. The user can tap Send.",
        )
    }

    /**
     * In [packageName]'s results for [query], presses the top result's Play button ("Play Without
     * Me"), or else the first entry of its results list. The words searched must show first (in the
     * search box), so nothing on the screen before the results is pressed. The label pressed, or
     * null when no results came within a few seconds.
     */
    suspend fun pressTopResult(packageName: String, query: String): String? = withContext(Dispatchers.Main) {
        val wanted = squash(query)
        val until = System.currentTimeMillis() + RESULTS_WAIT_MS
        delay(RESULTS_SETTLE_MS)
        while (System.currentTimeMillis() < until) {
            val service = ScreenService.instance ?: return@withContext null
            val root = service.rootInActiveWindow
            if (root != null && root.packageName?.toString() == packageName) {
                val nodes = ArrayList<AccessibilityNodeInfo>().also { visible(root, it, 0) }
                val anchor = nodes.indexOfFirst { node -> node.text?.let { squash(it.toString()) }?.let { it.isNotEmpty() && (wanted in it || it in wanted) } == true }
                if (anchor >= 0) {
                    val after = nodes.drop(anchor + 1)
                    val target = after.firstOrNull { isPlayButton(it) } ?: firstResult(after)
                    if (target != null) {
                        val label = (target.contentDescription ?: target.text)?.toString()?.trim().orEmpty().take(MAX_LABEL)
                        if (press(service, target)) return@withContext label
                    }
                }
            }
            delay(RESULTS_POLL_MS)
        }
        null
    }

    private fun visible(node: AccessibilityNodeInfo, into: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (depth > MAX_DEPTH || !node.isVisibleToUser) return
        into += node
        for (i in 0 until node.childCount) visible(node.getChild(i) ?: continue, into, depth + 1)
    }

    /** "Play Without Me", not "Play video" or "Play all". */
    private fun isPlayButton(node: AccessibilityNodeInfo): Boolean {
        val label = (node.contentDescription ?: node.text)?.toString()?.trim() ?: return false
        val match = PLAY.matchEntire(label) ?: return false
        return match.groupValues[2].lowercase() !in NOT_A_SONG && node.isEnabled
    }

    /** The first entry of a list named for results. */
    private fun firstResult(nodes: List<AccessibilityNodeInfo>): AccessibilityNodeInfo? {
        val list = nodes.firstOrNull { node ->
            node.isScrollable && listOfNotNull(node.viewIdResourceName, node.contentDescription?.toString()).any { "result" in it.lowercase() }
        } ?: return null
        return (0 until list.childCount).asSequence().mapNotNull(list::getChild).firstOrNull { it.isVisibleToUser && it.isClickable }
    }

    private fun squash(text: String) = text.lowercase().filter(Char::isLetterOrDigit)

    /** A click on the element, or the nearest clickable one around it, or a tap on its middle. */
    private suspend fun press(service: AccessibilityService, node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            current = current.parent
        }
        val bounds = Rect().also(node::getBoundsInScreen)
        if (bounds.isEmpty) return false
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, TAP_MS)).build()
        return service.dispatchGesture(gesture, null, null)
    }

    private fun firstScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            firstScrollable(node.getChild(i) ?: continue)?.let { return it }
        }
        return null
    }

    private fun appName(packageName: String?): String {
        packageName ?: return "the screen"
        val manager = context.packageManager
        return try {
            manager.getApplicationLabel(manager.getApplicationInfo(packageName, 0)).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    /** One reading of the screen: the lines for Claude and the numbered elements. */
    private class Reading(private val app: String) {
        private val lines = ArrayList<String>()
        val elements = LinkedHashMap<Int, Pair<ScreenElement, AccessibilityNodeInfo>>()
        private var length = 0

        fun text(): String = lines.joinToString("\n").ifEmpty { "(nothing readable)" } +
            if (length >= MAX_TEXT || elements.size >= MAX_ELEMENTS) "\n(more below: scroll to see it)" else ""

        /** [labelled]: an element above already shows this text as its label. */
        fun walk(node: AccessibilityNodeInfo, labelled: Boolean, depth: Int) {
            if (depth > MAX_DEPTH || length >= MAX_TEXT || elements.size >= MAX_ELEMENTS) return
            if (!node.isVisibleToUser) return
            val own = ownText(node)
            val role = role(node)
            var childrenLabelled = labelled
            if (role != null) {
                // A row or a card is named by the texts inside it, which are then not listed again; a list is just a list.
                val inner = if (own == null && role != "list") childText(node).takeIf { it.isNotEmpty() } else null
                if (inner != null) childrenLabelled = true
                val label = own ?: inner ?: node.viewIdResourceName?.substringAfter('/')?.replace('_', ' ') ?: role
                val number = elements.size + 1
                val element = ScreenElement(number, role, label.take(MAX_LABEL), app, secret = node.isPassword)
                elements[number] = element to node
                add(describe(element, node))
            } else if (own != null && !labelled) {
                add("\"${own.take(MAX_LABEL)}\"")
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i) ?: continue, childrenLabelled, depth + 1)
            }
        }

        private fun add(line: String) {
            lines += line
            length += line.length + 1
        }

        private fun describe(element: ScreenElement, node: AccessibilityNodeInfo): String = buildString {
            append("[${element.number}] ${element.role} \"${element.label}\"")
            when {
                element.secret -> append(" (password)")
                node.isEditable -> node.text?.toString()?.takeIf { it.isNotBlank() && it != element.label }?.let { append(": \"${it.take(MAX_LABEL)}\"") }
            }
            if (node.isCheckable) append(if (node.isChecked) " (on)" else " (off)")
            if (!node.isEnabled) append(" (disabled)")
            if (node.isScrollable) append(" (scrolls)")
        }

        /** What the node says of itself: its text, or its description for an icon. */
        private fun ownText(node: AccessibilityNodeInfo): String? {
            if (node.isPassword) return node.hintText?.toString()?.takeIf { it.isNotBlank() } ?: "Password"
            val text = node.text?.toString()?.trim()?.takeIf(String::isNotEmpty)
            val description = node.contentDescription?.toString()?.trim()?.takeIf(String::isNotEmpty)
            val hint = node.hintText?.toString()?.trim()?.takeIf(String::isNotEmpty)
            return if (node.isEditable) hint ?: description ?: text else text ?: description
        }

        /** A row or a card's label: the texts inside it. */
        private fun childText(node: AccessibilityNodeInfo): String {
            val parts = ArrayList<String>()
            fun collect(n: AccessibilityNodeInfo, depth: Int) {
                if (depth > LABEL_DEPTH || parts.size >= LABEL_PARTS) return
                for (i in 0 until n.childCount) {
                    val child = n.getChild(i) ?: continue
                    if (!child.isVisibleToUser) continue
                    if (!child.isPassword) {
                        (child.text ?: child.contentDescription)?.toString()?.trim()?.takeIf(String::isNotEmpty)?.let(parts::add)
                    }
                    collect(child, depth + 1)
                }
            }
            collect(node, 0)
            return parts.joinToString(", ")
        }

        private fun role(node: AccessibilityNodeInfo): String? {
            val type = node.className?.toString().orEmpty()
            return when {
                node.isEditable -> "field"
                node.isCheckable -> "switch"
                !node.isClickable && !node.isLongClickable -> if (node.isScrollable) "list" else null
                "Button" in type -> "button"
                else -> "item"
            }
        }
    }

    private companion object {
        const val TAG = "NoxiVision"
        const val MAX_DEPTH = 40
        const val MAX_ELEMENTS = 120
        const val MAX_TEXT = 6_000
        const val MAX_LABEL = 120
        const val LABEL_DEPTH = 3
        const val LABEL_PARTS = 4
        const val TAP_MS = 60L
        const val SETTLE_MS = 600L

        /** WhatsApp's chat takes a moment to open after its link. */
        const val SEND_TRIES = 20
        const val SEND_WAIT_MS = 300L

        val WHATSAPP_APPS = setOf("com.whatsapp", "com.whatsapp.w4b")

        /** A music app shows its results within a few seconds of its search opening. */
        const val RESULTS_WAIT_MS = 8_000L
        const val RESULTS_SETTLE_MS = 800L
        const val RESULTS_POLL_MS = 400L
        val PLAY = Regex("(?i)(play|lire|écouter|ecouter|reproducir|abspielen|riproduci|تشغيل)\\s+(.+)")
        val NOT_A_SONG = setOf("video", "vidéo", "all", "tout", "next", "suivant", "shuffle")
    }
}
