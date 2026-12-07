import Foundation

/// What the custom-mode form holds (PARITY I6, I8).
public struct ModeDraft: Equatable, Hashable, Codable, Sendable {
    public var name: String
    public var icon: String
    public var color: String
    public var systemPrompt: String
    /// Comma-separated, as typed.
    public var quickActions: String

    public init(
        name: String = "",
        icon: String = CustomModeChoices.defaultIcon,
        color: String = CustomModeChoices.defaultColor,
        systemPrompt: String = "",
        quickActions: String = ""
    ) {
        self.name = name
        self.icon = icon
        self.color = color
        self.systemPrompt = systemPrompt
        self.quickActions = quickActions
    }

    /// Save stays disabled while the name or the prompt is blank (Kotlin `isNotBlank`: Unicode whitespace).
    public var canSave: Bool { !Kt.isBlank(name) && !Kt.isBlank(systemPrompt) }

    /// Trimmed name and prompt; quick actions split at commas, trimmed, empty ones dropped.
    public func toMode(id: String) -> VisionMode {
        let actions = quickActions.unicodeScalars
            .split(separator: ",", omittingEmptySubsequences: false)
            .map { Kt.trim(String(String.UnicodeScalarView($0))) }
            .filter { !$0.isEmpty }
        return VisionMode(
            id: id,
            name: Kt.trim(name),
            icon: icon,
            color: color,
            systemPrompt: Kt.trim(systemPrompt),
            quickActions: actions,
            isBuiltIn: false
        )
    }

    /// The form filled with an existing custom mode, to edit it (PARITY I8).
    public static func of(_ mode: VisionMode) -> ModeDraft {
        ModeDraft(
            name: mode.name,
            icon: mode.icon,
            color: mode.color,
            systemPrompt: mode.systemPrompt,
            quickActions: mode.quickActions.joined(separator: ", ")
        )
    }

    /// `custom_` and the first 8 hex digits of a random UUID, lower case.
    public static func newId() -> String {
        "custom_" + UUID().uuidString.lowercased().prefix(8)
    }
}

/// The modes, their visibility and the active one (PARITY I4, I5).
public struct ModesState: Equatable, Hashable, Codable, Sendable {
    public var custom: [VisionMode]
    public var hiddenBuiltInIds: Set<String>
    public var activeId: String

    public init(custom: [VisionMode] = [], hiddenBuiltInIds: Set<String> = [], activeId: String = BuiltInModes.general.id) {
        self.custom = custom
        self.hiddenBuiltInIds = hiddenBuiltInIds
        self.activeId = activeId
    }

    /// Built-in modes first, then custom ones in the order they were made.
    public var all: [VisionMode] { BuiltInModes.all + custom }

    /// An unknown saved id falls back to General.
    public var active: VisionMode { all.first { $0.id == activeId } ?? BuiltInModes.general }

    /// The pills: modes not hidden. The active mode stays even when hidden, so the pills always show
    /// which mode is on.
    public var visible: [VisionMode] {
        let activeId = active.id
        return all.filter { !$0.isBuiltIn || !hiddenBuiltInIds.contains($0.id) || $0.id == activeId }
    }

    public func isShown(_ mode: VisionMode) -> Bool {
        !mode.isBuiltIn || !hiddenBuiltInIds.contains(mode.id)
    }
}
