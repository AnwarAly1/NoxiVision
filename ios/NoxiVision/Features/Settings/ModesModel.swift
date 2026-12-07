import Combine
import Foundation
import NoxiCore

/// Settings' Modes page (Android `ModesViewModel`, iOS SettingsView `modesSection`, PARITY I5–I8),
/// shared by the mode editor. A deletion, on the page or in the editor, is followed by an Undo
/// toast at the page's foot, never a confirm (DESIGN.md §11).
@MainActor
final class ModesModel: ObservableObject {
    /// A custom mode just deleted, kept so the deletion can be undone (PARITY I7 Δ).
    struct DeletedMode: Equatable {
        let mode: NoxiCore.VisionMode
        let index: Int
        let wasActive: Bool
    }

    private let store: SettingsStore
    /// The Modes page's toasts: the Undo of a deletion.
    let toasts = NoxiToastState()
    /// The last deletion, until it is undone or its toast closes.
    @Published private(set) var deleted: DeletedMode?
    private var bag: Set<AnyCancellable> = []

    init(store: SettingsStore) {
        self.store = store
        store.objectWillChange
            .sink { [weak self] _ in self?.objectWillChange.send() }
            .store(in: &bag)
    }

    var active: NoxiCore.VisionMode { store.modes.active }
    var custom: [NoxiCore.VisionMode] { store.modes.custom }

    /// The built-in modes with their Show switch (PARITY I5).
    var builtIn: [(mode: NoxiCore.VisionMode, shown: Bool)] {
        BuiltInModes.all.map { (mode: $0, shown: store.modes.isShown($0)) }
    }

    /// The modes in the wheel: every shown built-in and every custom one.
    var shownCount: Int {
        builtIn.filter(\.shown).count + custom.count
    }

    func setShown(_ id: String, shown: Bool) {
        store.setBuiltInShown(id, shown: shown)
    }

    /// Deletes custom mode [id] and offers Undo in a toast. Reads the stored modes, so it is right
    /// from the editor too.
    func delete(_ id: String) {
        let stored = store.modes
        guard let index = stored.custom.firstIndex(where: { $0.id == id }) else { return }
        let deletion = DeletedMode(mode: stored.custom[index], index: index, wasActive: stored.activeId == id)
        deleted = deletion
        store.deleteCustom(id)
        // One deletion's toast at a time: an earlier one closes, and its deletion stands.
        toasts.dismissAll()
        Task {
            let result = await toasts.show(
                SettingsStrings.modesDeleted(deletion.mode.name),
                actionLabel: SettingsStrings.modesUndo,
                icon: .delete
            )
            if result == .actionPerformed {
                undoDelete(deletion)
            } else {
                deletionSettled(deletion)
            }
        }
    }

    private func undoDelete(_ deletion: DeletedMode) {
        guard deleted == deletion else { return }
        deleted = nil
        store.restoreCustom(deletion.mode, index: deletion.index, active: deletion.wasActive)
    }

    /// The toast closed without Undo: the deletion stands.
    private func deletionSettled(_ deletion: DeletedMode) {
        if deleted == deletion { deleted = nil }
    }
}

/// The custom mode form (Android `ModeEditorViewModel`, iOS `AddCustomModeView`, PARITY I6), which
/// also edits an existing custom mode (PARITY I8 Δ). Its Delete goes through `ModesModel`, so the
/// Modes page can offer Undo.
@MainActor
final class ModeEditorModel: ObservableObject {
    /// The custom mode being edited; nil for a new one.
    let modeId: String?
    private let store: SettingsStore
    @Published var draft: ModeDraft
    /// Set once the form is saved or its mode is gone: the screen closes.
    @Published private(set) var closed = false

    init(store: SettingsStore, modeId: String?) {
        self.store = store
        self.modeId = modeId
        if let modeId {
            if let mode = store.modes.custom.first(where: { $0.id == modeId }) {
                draft = ModeDraft.of(mode)
            } else {
                draft = ModeDraft()
                closed = true
            }
        } else {
            draft = ModeDraft()
        }
    }

    var isNew: Bool { modeId == nil }

    func save() {
        guard draft.canSave, !closed else { return }
        if let modeId {
            store.updateCustom(id: modeId, draft: draft)
        } else {
            store.addCustom(draft)
        }
        closed = true
    }
}
