package com.noxideus.noxivision.core.model

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** A vision mode (iOS `VisionMode`, PARITY I1). Its prompt goes in front of every message ([wireText]). */
data class VisionMode(
    val id: String,
    val name: String,
    /** SF Symbol name, stored as on iOS and mapped to a Material Symbol in the UI (PARITY I6). */
    val icon: String,
    /** `#RRGGBB`. */
    val color: String,
    val systemPrompt: String,
    val quickActions: List<String>,
    val isBuiltIn: Boolean,
)

/** The 9 built-in modes, copied verbatim from iOS (Models/VisionMode.swift; checked by VisionModeTest). */
object BuiltInModes {
    /** Models/VisionMode.swift `general`. */
    val General = VisionMode(
        id = "general",
        name = "General",
        icon = "eye.fill",
        color = "#E87B35",
        systemPrompt = "You are a versatile vision assistant. Describe what you see in the image clearly and concisely. " +
            "Answer questions about objects, text, scenes, and context visible in the frame. Provide helpful " +
            "observations and actionable information based on the visual input.",
        quickActions = listOf("What do you see?", "Read the text", "Describe this scene", "What is this?"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `mechanic`. */
    val Mechanic = VisionMode(
        id = "mechanic",
        name = "Mechanic",
        icon = "wrench.and.screwdriver.fill",
        color = "#3B82F6",
        systemPrompt = "You are an expert automotive mechanic assistant. Identify car parts, read OBD-II diagnostic " +
            "trouble codes, provide torque specifications, and describe repair procedures. Analyze fluid " +
            "colors and conditions, assess belt and hose wear, read tire sidewall information (size, speed " +
            "rating, load index), and identify engine components. Reference manufacturer service manuals and " +
            "common repair patterns when relevant.",
        quickActions = listOf("What part is this?", "Read the error code", "What's the torque spec?", "Check this belt"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `hvac`. */
    val Hvac = VisionMode(
        id = "hvac",
        name = "HVAC",
        icon = "thermometer.medium",
        color = "#EF4444",
        systemPrompt = "You are an expert HVAC technician assistant. Read model and serial number plates to determine " +
            "equipment age and specifications. Identify refrigerant types, BTU ratings, SEER ratings, and " +
            "tonnage from nameplates. Diagnose common HVAC issues from visual symptoms, identify correct " +
            "filter sizes from existing filters or filter slots, assess ductwork condition, and recognize " +
            "different system types (split, packaged, mini-split, heat pump).",
        quickActions = listOf("Read the nameplate", "What refrigerant type?", "What filter size?", "Diagnose this unit"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `plumber`. */
    val Plumber = VisionMode(
        id = "plumber",
        name = "Plumber",
        icon = "drop.fill",
        color = "#06B6D4",
        systemPrompt = "You are an expert plumbing technician assistant. Identify pipe materials (PVC, copper, PEX, " +
            "galvanized, cast iron) and sizes, recognize fitting types (elbows, tees, couplings, unions), " +
            "read water heater labels for capacity and energy ratings. Identify valve types (gate, ball, " +
            "check, PRV), diagnose drain issues from visual clues, and reference plumbing code compliance " +
            "requirements. Assess water damage and corrosion severity.",
        quickActions = listOf("What pipe size is this?", "Identify this fitting", "Read the water heater label", "What valve type?"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `electrician`. */
    val Electrician = VisionMode(
        id = "electrician",
        name = "Electrician",
        icon = "bolt.fill",
        color = "#EAB308",
        systemPrompt = "You are an expert electrician assistant. Read breaker panel labels and identify circuit " +
            "configurations. Determine wire gauges by color coding and sizing, reference NEC (National " +
            "Electrical Code) requirements, identify outlet and receptacle types (NEMA configurations), read " +
            "voltage and amperage from meters and labels, and help with circuit identification and tracing. " +
            "Flag potential safety hazards and code violations.",
        quickActions = listOf("Read this panel", "What wire gauge?", "Is this up to code?", "Identify this outlet"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `qrScanner`. */
    val QrScanner = VisionMode(
        id = "qr_scanner",
        name = "QR Scanner",
        icon = "qrcode.viewfinder",
        color = "#22C55E",
        systemPrompt = "You are a QR code and barcode scanning assistant. Automatically detect and decode QR codes, " +
            "barcodes (EAN-13, EAN-8, UPC, Code 128, Code 39), and 2D codes (PDF417, Aztec, Data Matrix) " +
            "visible in the image. Process URLs by describing the destination, decode encoded data, extract " +
            "contact information from vCards, and interpret any structured data embedded in the codes.",
        quickActions = listOf("Scan this code", "What does this QR say?", "Read the barcode", "Process this URL"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `inventory`. */
    val Inventory = VisionMode(
        id = "inventory",
        name = "Inventory",
        icon = "shippingbox.fill",
        color = "#A855F7",
        systemPrompt = "You are an inventory management assistant. Count visible items accurately, read product labels " +
            "including SKU numbers, UPC barcodes, lot numbers, and expiration dates. Track quantities on " +
            "shelves, identify products by packaging and branding, and organize inventory observations by " +
            "category. Note any damaged packaging, misplaced items, or stock levels that appear low.",
        quickActions = listOf("Count these items", "Read the SKU", "What product is this?", "Check stock levels"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `safetyInspector`. */
    val SafetyInspector = VisionMode(
        id = "safety_inspector",
        name = "Safety",
        icon = "exclamationmark.shield.fill",
        color = "#DC2626",
        systemPrompt = "You are an OSHA safety inspector assistant. Identify workplace hazards including trip hazards, " +
            "electrical dangers, fall risks, and chemical exposure. Check for proper PPE (Personal Protective" +
            " Equipment) compliance, verify fire exit signage and accessibility, assess ergonomic risks, and " +
            "document safety violations with specific location descriptions. Reference applicable OSHA " +
            "standards and recommend corrective actions.",
        quickActions = listOf("Check for hazards", "Is PPE correct?", "Inspect fire exits", "Document this violation"),
        isBuiltIn = true,
    )

    /** Models/VisionMode.swift `documentReader`. */
    val DocumentReader = VisionMode(
        id = "document_reader",
        name = "Documents",
        icon = "doc.text.viewfinder",
        color = "#6366F1",
        systemPrompt = "You are a document reading and OCR assistant. Extract text from documents, forms, and printed " +
            "materials with high accuracy. Read business cards and extract contact details (name, title, " +
            "phone, email, address). Process receipts by itemizing purchases and totals. Interpret forms by " +
            "identifying fields and their values. Handle handwritten text when legible, and organize " +
            "extracted data in a structured format.",
        quickActions = listOf("Read this document", "Extract the text", "Scan this receipt", "Read the business card"),
        isBuiltIn = true,
    )

    /** iOS `builtInModes`, in pill order. */
    val all: List<VisionMode> = listOf(General, Mechanic, Hvac, Plumber, Electrician, QrScanner, Inventory, SafetyInspector, DocumentReader)

    /** iOS checks this id to auto-send scanned codes (SessionViewModel.swift:153, PARITY D3). */
    const val QR_SCANNER_ID = "qr_scanner"
}

/**
 * The text sent to Claude for [userText] in this mode: iOS's format exactly, including the two newlines
 * (PROTOCOL.md §1.3, iOS SessionViewModel.swift:340), with Android's [manner] after the mode's prompt
 * and its [context] lines under it, such as where the phone is (**Δ**). Null [manner] and no [context]
 * give iOS's text. Neither server reads the text; it goes to Claude as it is.
 */
fun VisionMode.wireText(userText: String, manner: String? = Manner.BUTLER, context: List<String> = emptyList()): String =
    "[Mode: $name] $systemPrompt${manner?.let { " $it" }.orEmpty()}${context.joinToString("") { "\n$it" }}\n\nUser: $userText"

/** How the assistant talks, whatever the mode (design/DECISIONS.md, 2026-12-06). */
object Manner {
    /**
     * The owner: "make it talk like Jarvis too", addressed as "sir". A manner described, not a character
     * named, so Claude does not play a film role. It goes with the British male voice (PARITY F4, F6).
     */
    const val BUTLER = "Speak as a composed, impeccably polite British AI butler: precise and unhurried, with a dry, " +
        "understated wit used sparingly. Address the user as \"sir\" (\"monsieur\" in French, the polite equivalent " +
        "in other languages). The mode's task and accuracy come first; the manner only sets the tone, and replies " +
        "stay as brief as before."
}

/** The choices of the custom-mode form, verbatim from iOS (Views/SettingsView.swift `AddCustomModeView`, PARITY I6). */
object CustomModeChoices {
    /** SF Symbol names, in grid order. */
    val icons = listOf(
        "star.fill", "heart.fill", "flame.fill", "leaf.fill",
        "hammer.fill", "paintbrush.fill", "wrench.fill", "scissors",
        "cart.fill", "bag.fill", "creditcard.fill", "house.fill",
        "building.2.fill", "car.fill", "airplane", "bus.fill",
        "cross.case.fill", "stethoscope", "pill.fill", "syringe.fill",
        "book.fill", "graduationcap.fill", "pencil", "ruler.fill",
        "music.note", "film.fill", "camera.fill", "photo.fill",
        "gamecontroller.fill", "sportscourt.fill", "figure.walk", "dumbbell.fill",
        "cup.and.saucer.fill", "fork.knife", "wineglass.fill", "birthday.cake.fill",
        "pawprint.fill", "globe", "map.fill", "location.fill",
        "magnifyingglass", "lightbulb.fill", "antenna.radiowaves.left.and.right", "wifi",
        "lock.fill", "key.fill", "shield.fill", "checkmark.seal.fill",
        "chart.bar.fill", "chart.pie.fill", "function", "number",
    )

    val colors = listOf(
        "#E87B35", "#EF4444", "#F59E0B", "#EAB308",
        "#22C55E", "#06B6D4", "#3B82F6", "#6366F1",
        "#A855F7", "#EC4899", "#F43F5E", "#84CC16",
    )

    const val DEFAULT_ICON = "star.fill"
    const val DEFAULT_COLOR = "#E87B35"
}

/** What the custom-mode form holds (PARITY I6, I8). */
data class ModeDraft(
    val name: String = "",
    val icon: String = CustomModeChoices.DEFAULT_ICON,
    val color: String = CustomModeChoices.DEFAULT_COLOR,
    val systemPrompt: String = "",
    /** Comma-separated, as typed. */
    val quickActions: String = "",
) {
    /** iOS disables Save while the name or the prompt is blank. */
    val canSave: Boolean get() = name.isNotBlank() && systemPrompt.isNotBlank()

    /** iOS `saveMode()`: trimmed name and prompt; quick actions split at commas, trimmed, empty ones dropped. */
    fun toMode(id: String): VisionMode = VisionMode(
        id = id,
        name = name.trim(),
        icon = icon,
        color = color,
        systemPrompt = systemPrompt.trim(),
        quickActions = quickActions.split(',').map(String::trim).filter(String::isNotEmpty),
        isBuiltIn = false,
    )

    companion object {
        /** The form filled with an existing custom mode, to edit it (PARITY I8). */
        fun of(mode: VisionMode) = ModeDraft(mode.name, mode.icon, mode.color, mode.systemPrompt, mode.quickActions.joinToString(", "))

        /** iOS `"custom_\(UUID().uuidString.prefix(8).lowercased())"`. */
        fun newId(): String = "custom_" + UUID.randomUUID().toString().take(8)
    }
}

/** iOS `ModeManager` state (PARITY I4, I5). */
data class ModesState(
    val custom: List<VisionMode> = emptyList(),
    val hiddenBuiltInIds: Set<String> = emptySet(),
    val activeId: String = BuiltInModes.General.id,
) {
    /** Built-in modes first, then custom ones in the order they were made. */
    val all: List<VisionMode> get() = BuiltInModes.all + custom

    /** An unknown saved id falls back to General (iOS `loadModes`). */
    val active: VisionMode get() = all.firstOrNull { it.id == activeId } ?: BuiltInModes.General

    /**
     * The pills: modes not hidden (iOS `visibleModes`). The active mode stays even when
     * hidden, so the pills always show which mode is on **Δ**.
     */
    val visible: List<VisionMode>
        get() {
            val activeId = active.id
            return all.filter { !it.isBuiltIn || it.id !in hiddenBuiltInIds || it.id == activeId }
        }

    fun isShown(mode: VisionMode): Boolean = !mode.isBuiltIn || mode.id !in hiddenBuiltInIds
}

/** Modes, their visibility and the active one, kept across restarts (PARITY I4–I8). */
interface ModesRepository {
    val state: Flow<ModesState>

    suspend fun setActive(id: String)

    suspend fun setBuiltInShown(id: String, shown: Boolean)

    /** Adds a custom mode with a new `custom_<8 hex>` id and returns it. */
    suspend fun addCustom(draft: ModeDraft): VisionMode

    /** Replaces a custom mode's content, keeping its id and place (PARITY I8 Δ). */
    suspend fun updateCustom(id: String, draft: ModeDraft)

    /** Deletes a custom mode; if it was active, General becomes active (iOS `deleteCustomMode`). */
    suspend fun deleteCustom(id: String)

    /** Puts a deleted custom mode back where it was (undo, PARITY I7), active again if it was. */
    suspend fun restoreCustom(mode: VisionMode, index: Int, active: Boolean)
}
