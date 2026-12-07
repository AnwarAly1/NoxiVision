import Combine
import Foundation
import NoxiCore

/**
 * Settings and modes, kept across restarts (Android `DataStoreSettingsRepository` and
 * `ModesRepository`). Plain values go to UserDefaults; the Channel token, the gateway key and the
 * ElevenLabs key go to the Keychain only.
 */
@MainActor
final class SettingsStore: ObservableObject {
    @Published private(set) var settings: AppSettings
    @Published private(set) var modes: ModesState
    /** iOS only: the Apple voice picked for English replies (nil: the best British male voice). */
    @Published private(set) var systemVoiceId: String?

    private let defaults: UserDefaults

    private enum Key {
        static let host = "noxivision.server.host"
        static let port = "noxivision.server.port"
        static let mode = "noxivision.server.mode"
        static let secure = "noxivision.server.secure"
        static let frameInterval = "noxivision.camera.frameIntervalMs"
        static let jpegQuality = "noxivision.camera.jpegQuality"
        /** "phone" or "glasses": the source picked last. Missing: the phone. */
        static let source = "noxivision.camera.source"
        static let language = "noxivision.speech.language"
        static let pause = "noxivision.speech.pauseMs"
        static let wakeWord = "noxivision.speech.wakeWord"
        /** "Hey Meta, start Noxi Vision". Missing: on. */
        static let heyMeta = "noxivision.speech.heyMeta"
        /** `SettingsVersion` of what is stored. Missing: 0, from before versions. */
        static let version = "noxivision.settings.version"
        static let systemVoice = "noxivision.speech.systemVoice"
        static let elevenLabsVoice = "noxivision.elevenLabs.voice"
        static let shareLocation = "noxivision.location.share"
        static let locationAsked = "noxivision.location.asked"
        static let alwaysAllowed = "noxivision.assistant.alwaysAllowed"
        /** What the user asked Claude to remember, oldest first. */
        static let memory = "noxivision.assistant.memory"
        static let customModes = "noxivision.modes.custom"
        static let hiddenModes = "noxivision.modes.hidden"
        static let activeMode = "noxivision.modes.active"
        // Keychain accounts.
        static let token = "channel-token"
        static let gatewayKey = "gateway-key"
        static let elevenLabsKey = "elevenlabs-key"
    }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        Self.migrate(defaults)
        settings = Self.load(defaults)
        modes = Self.loadModes(defaults)
        systemVoiceId = defaults.string(forKey: Key.systemVoice)
    }

    // MARK: - Settings

    /** The token and the gateway key are stored in the Keychain; an empty one removes it. */
    func updateServer(_ server: ServerSettings) {
        defaults.set(server.host.trimmingCharacters(in: .whitespacesAndNewlines), forKey: Key.host)
        defaults.set(server.port, forKey: Key.port)
        defaults.set(Self.name(server.mode), forKey: Key.mode)
        defaults.set(server.secure, forKey: Key.secure)
        Keychain.write(server.token.trimmingCharacters(in: .whitespacesAndNewlines), for: Key.token)
        Keychain.write(server.gatewayKey.trimmingCharacters(in: .whitespacesAndNewlines), for: Key.gatewayKey)
        settings = Self.load(defaults)
    }

    func updateCamera(_ camera: FrameConfig) {
        let clamped = camera.coerced()
        defaults.set(clamped.frameIntervalMs, forKey: Key.frameInterval)
        defaults.set(clamped.jpegQuality, forKey: Key.jpegQuality)
        settings = Self.load(defaults)
    }

    /** The source picked, kept for the next start. */
    func updateSource(_ source: FrameSourceType) {
        let name = source == .glasses ? "glasses" : "phone"
        guard defaults.string(forKey: Key.source) != name else { return }
        defaults.set(name, forKey: Key.source)
        settings = Self.load(defaults)
    }

    func updateSpeech(_ speech: SpeechSettings) {
        defaults.set(SpeechLanguages.normalize(speech.languageTag) ?? SpeechLanguages.defaultTag, forKey: Key.language)
        defaults.set(min(max(speech.pauseThresholdMs, SpeechSettings.pauseThresholdRangeMs.lowerBound), SpeechSettings.pauseThresholdRangeMs.upperBound), forKey: Key.pause)
        defaults.set(speech.wakeWord, forKey: Key.wakeWord)
        defaults.set(speech.heyMeta, forKey: Key.heyMeta)
        settings = Self.load(defaults)
    }

    /** The key is stored in the Keychain; an empty key removes it. */
    func updateElevenLabs(_ elevenLabs: ElevenLabsSettings) {
        Keychain.write(elevenLabs.apiKey.trimmingCharacters(in: .whitespacesAndNewlines), for: Key.elevenLabsKey)
        defaults.set(ElevenLabsVoices.byId(elevenLabs.voiceId).id, forKey: Key.elevenLabsVoice)
        settings = Self.load(defaults)
    }

    func updateLocation(_ location: LocationSettings) {
        defaults.set(location.shareWithClaude, forKey: Key.shareLocation)
        defaults.set(location.permissionAsked, forKey: Key.locationAsked)
        settings = Self.load(defaults)
    }

    /** Tools that read, answered "Always allow", and the user's notes for Claude (ARCHITECTURE.md §6.8). */
    func updateAssistant(_ assistant: AssistantSettings) {
        defaults.set(assistant.alwaysAllowed.sorted(), forKey: Key.alwaysAllowed)
        defaults.set(assistant.memory, forKey: Key.memory)
        settings = Self.load(defaults)
    }

    func setSystemVoice(_ id: String?) {
        defaults.set(id, forKey: Key.systemVoice)
        systemVoiceId = id
    }

    // MARK: - Modes (PARITY I4–I8)

    func setActive(_ id: String) {
        guard modes.all.contains(where: { $0.id == id }) else { return }
        defaults.set(id, forKey: Key.activeMode)
        modes = Self.loadModes(defaults)
    }

    func setBuiltInShown(_ id: String, shown: Bool) {
        var hidden = modes.hiddenBuiltInIds
        if shown { hidden.remove(id) } else { hidden.insert(id) }
        defaults.set(Array(hidden).sorted(), forKey: Key.hiddenModes)
        modes = Self.loadModes(defaults)
    }

    /** Adds a custom mode with a new `custom_<8 hex>` id and returns it. */
    @discardableResult
    func addCustom(_ draft: ModeDraft) -> VisionMode {
        let mode = draft.toMode(id: ModeDraft.newId())
        saveCustom(modes.custom + [mode])
        return mode
    }

    /** Replaces a custom mode's content, keeping its id and place (PARITY I8). */
    func updateCustom(id: String, draft: ModeDraft) {
        saveCustom(modes.custom.map { $0.id == id ? draft.toMode(id: id) : $0 })
    }

    /** Deletes a custom mode; if it was active, General becomes active. */
    func deleteCustom(_ id: String) {
        if modes.activeId == id { defaults.set(BuiltInModes.general.id, forKey: Key.activeMode) }
        saveCustom(modes.custom.filter { $0.id != id })
    }

    /** Puts a deleted custom mode back where it was (Undo, PARITY I7), active again if it was. */
    func restoreCustom(_ mode: VisionMode, index: Int, active: Bool) {
        var custom = modes.custom.filter { $0.id != mode.id }
        custom.insert(mode, at: min(max(index, 0), custom.count))
        if active { defaults.set(mode.id, forKey: Key.activeMode) }
        saveCustom(custom)
    }

    private func saveCustom(_ custom: [VisionMode]) {
        let list: [[String: Any]] = custom.map {
            [
                "id": $0.id,
                "name": $0.name,
                "icon": $0.icon,
                "color": $0.color,
                "systemPrompt": $0.systemPrompt,
                "quickActions": $0.quickActions,
            ]
        }
        defaults.set(list, forKey: Key.customModes)
        modes = Self.loadModes(defaults)
    }

    // MARK: - Loading

    /** Once per version (Android `StoredSettings.migrated`): 3 turns "Hey Claude" off. */
    private static func migrate(_ defaults: UserDefaults) {
        let version = defaults.integer(forKey: Key.version)
        guard version < SettingsVersion.current else { return }
        let stored = SpeechSettings(wakeWord: defaults.bool(forKey: Key.wakeWord))
        defaults.set(SettingsVersion.migrate(stored, from: version).wakeWord, forKey: Key.wakeWord)
        defaults.set(SettingsVersion.current, forKey: Key.version)
    }

    private static func load(_ defaults: UserDefaults) -> AppSettings {
        let server = ServerSettings(
            host: defaults.string(forKey: Key.host) ?? "",
            port: defaults.object(forKey: Key.port) as? Int ?? ServerSettings.defaultPort,
            token: Keychain.read(Key.token),
            mode: mode(defaults.string(forKey: Key.mode)),
            gatewayKey: Keychain.read(Key.gatewayKey),
            secure: defaults.bool(forKey: Key.secure)
        )
        let camera = FrameConfig(
            frameIntervalMs: defaults.object(forKey: Key.frameInterval) as? Int64 ?? FrameConfig.defaultFrameIntervalMs,
            jpegQuality: defaults.object(forKey: Key.jpegQuality) as? Int ?? FrameConfig.defaultJpegQuality
        ).coerced()
        var speech = SpeechSettings()
        speech.languageTag = SpeechLanguages.normalize(defaults.string(forKey: Key.language) ?? "") ?? SpeechLanguages.defaultTag
        if let pause = defaults.object(forKey: Key.pause) as? Int64 { speech.pauseThresholdMs = pause }
        speech.wakeWord = defaults.bool(forKey: Key.wakeWord)
        speech.heyMeta = defaults.object(forKey: Key.heyMeta) as? Bool ?? true
        let elevenLabs = ElevenLabsSettings(
            apiKey: Keychain.read(Key.elevenLabsKey),
            voiceId: ElevenLabsVoices.byId(defaults.string(forKey: Key.elevenLabsVoice) ?? ElevenLabsVoices.defaultId).id
        )
        let location = LocationSettings(
            shareWithClaude: defaults.object(forKey: Key.shareLocation) as? Bool ?? true,
            permissionAsked: defaults.bool(forKey: Key.locationAsked)
        )
        let assistant = AssistantSettings(
            alwaysAllowed: Set(defaults.stringArray(forKey: Key.alwaysAllowed) ?? []),
            memory: defaults.stringArray(forKey: Key.memory) ?? []
        )
        let source: FrameSourceType = defaults.string(forKey: Key.source) == "glasses" ? .glasses : .phone
        return AppSettings(
            server: server,
            camera: camera,
            speech: speech,
            elevenLabs: elevenLabs,
            location: location,
            assistant: assistant,
            source: source
        )
    }

    private static func loadModes(_ defaults: UserDefaults) -> ModesState {
        let list = defaults.array(forKey: Key.customModes) as? [[String: Any]] ?? []
        let custom: [VisionMode] = list.compactMap { item in
            guard let id = item["id"] as? String, let name = item["name"] as? String,
                  let prompt = item["systemPrompt"] as? String else { return nil }
            return VisionMode(
                id: id,
                name: name,
                icon: item["icon"] as? String ?? CustomModeChoices.defaultIcon,
                color: item["color"] as? String ?? CustomModeChoices.defaultColor,
                systemPrompt: prompt,
                quickActions: item["quickActions"] as? [String] ?? [],
                isBuiltIn: false
            )
        }
        let hidden = Set(defaults.stringArray(forKey: Key.hiddenModes) ?? [])
        return ModesState(custom: custom, hiddenBuiltInIds: hidden, activeId: defaults.string(forKey: Key.activeMode) ?? BuiltInModes.general.id)
    }

    private static func name(_ mode: ConnectionMode) -> String {
        switch mode {
        case .auto: return "auto"
        case .channel: return "channel"
        case .gateway: return "gateway"
        }
    }

    private static func mode(_ name: String?) -> ConnectionMode {
        switch name {
        case "channel": return .channel
        case "gateway": return .gateway
        default: return .auto
        }
    }
}
