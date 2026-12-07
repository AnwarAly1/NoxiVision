import Foundation

/// A vision mode (PARITY I1). Its prompt goes in front of every message (`wireText`).
public struct VisionMode: Equatable, Hashable, Codable, Sendable, Identifiable {
    public var id: String
    public var name: String
    /// SF Symbol name (Android maps it to a Material Symbol, PARITY I6).
    public var icon: String
    /// `#RRGGBB`.
    public var color: String
    public var systemPrompt: String
    public var quickActions: [String]
    public var isBuiltIn: Bool

    public init(id: String, name: String, icon: String, color: String, systemPrompt: String, quickActions: [String], isBuiltIn: Bool) {
        self.id = id
        self.name = name
        self.icon = icon
        self.color = color
        self.systemPrompt = systemPrompt
        self.quickActions = quickActions
        self.isBuiltIn = isBuiltIn
    }

    /// The text sent to Claude for `userText` in this mode: the old iOS format exactly, including the two
    /// newlines (PROTOCOL.md §1.3), with the `manner` after the mode's prompt and the `context` lines
    /// under it, such as where the phone is. A nil `manner` and no `context` give the old iOS text.
    /// Neither server reads the text; it goes to Claude as it is.
    public func wireText(_ userText: String, manner: String? = Manner.butler, context: [String] = []) -> String {
        let mannerPart = manner.map { " " + $0 } ?? ""
        let contextPart = context.map { "\n" + $0 }.joined()
        return "[Mode: \(name)] \(systemPrompt)\(mannerPart)\(contextPart)\n\nUser: \(userText)"
    }
}

/// The 9 built-in modes, byte-identical to Android's `BuiltInModes` (Android's `VisionModeTest` reads
/// this file: keep each mode in this exact shape, one field per line).
public enum BuiltInModes {
    public static let general = VisionMode(
        id: "general",
        name: "General",
        icon: "eye.fill",
        color: "#E87B35",
        systemPrompt: "You are a versatile vision assistant. Describe what you see in the image clearly and concisely. Answer questions about objects, text, scenes, and context visible in the frame. Provide helpful observations and actionable information based on the visual input.",
        quickActions: ["What do you see?", "Read the text", "Describe this scene", "What is this?"],
        isBuiltIn: true
    )

    public static let mechanic = VisionMode(
        id: "mechanic",
        name: "Mechanic",
        icon: "wrench.and.screwdriver.fill",
        color: "#3B82F6",
        systemPrompt: "You are an expert automotive mechanic assistant. Identify car parts, read OBD-II diagnostic trouble codes, provide torque specifications, and describe repair procedures. Analyze fluid colors and conditions, assess belt and hose wear, read tire sidewall information (size, speed rating, load index), and identify engine components. Reference manufacturer service manuals and common repair patterns when relevant.",
        quickActions: ["What part is this?", "Read the error code", "What's the torque spec?", "Check this belt"],
        isBuiltIn: true
    )

    public static let hvac = VisionMode(
        id: "hvac",
        name: "HVAC",
        icon: "thermometer.medium",
        color: "#EF4444",
        systemPrompt: "You are an expert HVAC technician assistant. Read model and serial number plates to determine equipment age and specifications. Identify refrigerant types, BTU ratings, SEER ratings, and tonnage from nameplates. Diagnose common HVAC issues from visual symptoms, identify correct filter sizes from existing filters or filter slots, assess ductwork condition, and recognize different system types (split, packaged, mini-split, heat pump).",
        quickActions: ["Read the nameplate", "What refrigerant type?", "What filter size?", "Diagnose this unit"],
        isBuiltIn: true
    )

    public static let plumber = VisionMode(
        id: "plumber",
        name: "Plumber",
        icon: "drop.fill",
        color: "#06B6D4",
        systemPrompt: "You are an expert plumbing technician assistant. Identify pipe materials (PVC, copper, PEX, galvanized, cast iron) and sizes, recognize fitting types (elbows, tees, couplings, unions), read water heater labels for capacity and energy ratings. Identify valve types (gate, ball, check, PRV), diagnose drain issues from visual clues, and reference plumbing code compliance requirements. Assess water damage and corrosion severity.",
        quickActions: ["What pipe size is this?", "Identify this fitting", "Read the water heater label", "What valve type?"],
        isBuiltIn: true
    )

    public static let electrician = VisionMode(
        id: "electrician",
        name: "Electrician",
        icon: "bolt.fill",
        color: "#EAB308",
        systemPrompt: "You are an expert electrician assistant. Read breaker panel labels and identify circuit configurations. Determine wire gauges by color coding and sizing, reference NEC (National Electrical Code) requirements, identify outlet and receptacle types (NEMA configurations), read voltage and amperage from meters and labels, and help with circuit identification and tracing. Flag potential safety hazards and code violations.",
        quickActions: ["Read this panel", "What wire gauge?", "Is this up to code?", "Identify this outlet"],
        isBuiltIn: true
    )

    public static let qrScanner = VisionMode(
        id: "qr_scanner",
        name: "QR Scanner",
        icon: "qrcode.viewfinder",
        color: "#22C55E",
        systemPrompt: "You are a QR code and barcode scanning assistant. Automatically detect and decode QR codes, barcodes (EAN-13, EAN-8, UPC, Code 128, Code 39), and 2D codes (PDF417, Aztec, Data Matrix) visible in the image. Process URLs by describing the destination, decode encoded data, extract contact information from vCards, and interpret any structured data embedded in the codes.",
        quickActions: ["Scan this code", "What does this QR say?", "Read the barcode", "Process this URL"],
        isBuiltIn: true
    )

    public static let inventory = VisionMode(
        id: "inventory",
        name: "Inventory",
        icon: "shippingbox.fill",
        color: "#A855F7",
        systemPrompt: "You are an inventory management assistant. Count visible items accurately, read product labels including SKU numbers, UPC barcodes, lot numbers, and expiration dates. Track quantities on shelves, identify products by packaging and branding, and organize inventory observations by category. Note any damaged packaging, misplaced items, or stock levels that appear low.",
        quickActions: ["Count these items", "Read the SKU", "What product is this?", "Check stock levels"],
        isBuiltIn: true
    )

    public static let safetyInspector = VisionMode(
        id: "safety_inspector",
        name: "Safety",
        icon: "exclamationmark.shield.fill",
        color: "#DC2626",
        systemPrompt: "You are an OSHA safety inspector assistant. Identify workplace hazards including trip hazards, electrical dangers, fall risks, and chemical exposure. Check for proper PPE (Personal Protective Equipment) compliance, verify fire exit signage and accessibility, assess ergonomic risks, and document safety violations with specific location descriptions. Reference applicable OSHA standards and recommend corrective actions.",
        quickActions: ["Check for hazards", "Is PPE correct?", "Inspect fire exits", "Document this violation"],
        isBuiltIn: true
    )

    public static let documentReader = VisionMode(
        id: "document_reader",
        name: "Documents",
        icon: "doc.text.viewfinder",
        color: "#6366F1",
        systemPrompt: "You are a document reading and OCR assistant. Extract text from documents, forms, and printed materials with high accuracy. Read business cards and extract contact details (name, title, phone, email, address). Process receipts by itemizing purchases and totals. Interpret forms by identifying fields and their values. Handle handwritten text when legible, and organize extracted data in a structured format.",
        quickActions: ["Read this document", "Extract the text", "Scan this receipt", "Read the business card"],
        isBuiltIn: true
    )

    /// In pill order.
    public static let all: [VisionMode] = [general, mechanic, hvac, plumber, electrician, qrScanner, inventory, safetyInspector, documentReader]

    /// The QR Scanner mode auto-sends scanned codes (PARITY D3). Kotlin: `QR_SCANNER_ID`.
    public static let qrScannerId = "qr_scanner"
}

/// How the assistant talks, whatever the mode (design/DECISIONS.md, 2026-12-06).
public enum Manner {
    /// The owner: "make it talk like Jarvis too", addressed as "sir". A manner described, not a character
    /// named, so Claude does not play a film role. It goes with the British male voice (PARITY F4, F6).
    /// Kotlin: `BUTLER`.
    public static let butler = "Speak as a composed, impeccably polite British AI butler: precise and unhurried, with a dry, understated wit used sparingly. Address the user as \"sir\" (\"monsieur\" in French, the polite equivalent in other languages). The mode's task and accuracy come first; the manner only sets the tone, and replies stay as brief as before."
}
