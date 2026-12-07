import NoxiCore
import SwiftUI

/// The custom mode form (Android `ModeEditorScreen`, PARITY I6, I8): a live preview, the name, an
/// icon and a colour, the system prompt and the quick actions; Delete for an existing mode. Save
/// stays off while the name or the prompt is blank. Delete is followed by Undo on the Modes page,
/// never a confirm (DESIGN.md §11).
struct ModeEditorScreen: View {
    @StateObject private var editor: ModeEditorModel
    let onDelete: (String) -> Void
    let onClose: () -> Void

    init(store: SettingsStore, modeId: String?, onDelete: @escaping (String) -> Void, onClose: @escaping () -> Void) {
        _editor = StateObject(wrappedValue: ModeEditorModel(store: store, modeId: modeId))
        self.onDelete = onDelete
        self.onClose = onClose
    }

    var body: some View {
        PageScaffold(
            editor.isNew ? SettingsStrings.modeEditorTitleNew : SettingsStrings.modeEditorTitleEdit,
            compactTitle: true,
            backIcon: .close,
            backLabel: SettingsStrings.modeEditorCancel,
            actions: AnyView(
                PillButton(SettingsStrings.modeEditorSave, style: .primary, small: true) { editor.save() }
                    .disabled(!editor.draft.canSave)
            ),
            onBack: onClose
        ) {
            ModePreview(draft: editor.draft)
            NoxiCard {
                FormTextRow(
                    SettingsStrings.modeEditorName,
                    value: $editor.draft.name,
                    placeholder: SettingsStrings.modeEditorNamePlaceholder
                )
                .textInputAutocapitalization(.words)
                .submitLabel(.next)
            }
            GroupedSection(SettingsStrings.modeEditorIcon) {
                IconGrid(
                    selected: editor.draft.icon,
                    color: modeColor(hex: editor.draft.color),
                    onSelect: { editor.draft.icon = $0 }
                )
            }
            GroupedSection(SettingsStrings.modeEditorColor) {
                ColorGrid(selected: editor.draft.color, onSelect: { editor.draft.color = $0 })
            }
            GroupedSection(SettingsStrings.modeEditorPrompt, footer: SettingsStrings.modeEditorPromptHelp) {
                NoxiTextField(text: $editor.draft.systemPrompt, multiline: true, minLines: 4)
                    .textInputAutocapitalization(.sentences)
            }
            GroupedSection(SettingsStrings.modeEditorActions, footer: SettingsStrings.modeEditorActionsHelp) {
                NoxiTextField(text: $editor.draft.quickActions, placeholder: SettingsStrings.modeEditorActionsPlaceholder)
                    .textInputAutocapitalization(.sentences)
                    .submitLabel(.done)
            }
            if let modeId = editor.modeId {
                NoxiCard {
                    ListRow(
                        SettingsStrings.modeEditorDelete,
                        icon: .delete,
                        iconTint: Graphite.danger,
                        titleColor: Graphite.danger,
                        action: {
                            onDelete(modeId)
                            onClose()
                        }
                    )
                }
            }
        }
        // Saved, or the mode was deleted meanwhile: back to the Modes page.
        .onAppear { if editor.closed { onClose() } }
        .onChange(of: editor.closed) { if editor.closed { onClose() } }
    }
}

/// The mode as it will look in Settings: its tile, its name and the start of its prompt.
private struct ModePreview: View {
    let draft: ModeDraft

    var body: some View {
        NoxiCard {
            HStack(spacing: 12) {
                ModeIconTile(symbol: draft.icon, color: modeColor(hex: draft.color), size: 40, iconSize: 22)
                VStack(alignment: .leading, spacing: 2) {
                    Text(isBlank(draft.name) ? SettingsStrings.modeEditorUntitled : draft.name)
                        .noxiText(.bodyStrong)
                        .foregroundStyle(Graphite.ink)
                        .lineLimit(1)
                    Text(isBlank(draft.systemPrompt) ? SettingsStrings.modeEditorNoPrompt : draft.systemPrompt)
                        .noxiText(.caption)
                        .foregroundStyle(Graphite.label3)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(16)
        }
        .accessibilityElement(children: .combine)
    }

    private func isBlank(_ text: String) -> Bool {
        text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}

/// The old iOS form's 8 columns. NoxForge icon tiles (radius 14, surface 2, the glyph in label 2);
/// the chosen one steps up a surface, takes an ink ring and shows its glyph in the chosen colour.
private struct IconGrid: View {
    let selected: String
    let color: Color
    let onSelect: (String) -> Void

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 8), count: 8)

    var body: some View {
        LazyVGrid(columns: columns, spacing: 8) {
            ForEach(CustomModeChoices.icons, id: \.self) { icon in
                let isSelected = icon == selected
                Button {
                    NoxiHaptics.tick()
                    onSelect(icon)
                } label: {
                    Color.clear
                        .aspectRatio(1, contentMode: .fit)
                        .overlay {
                            ModeIconView(sfName: icon, size: 20, color: isSelected ? color : Graphite.label2)
                        }
                        .background(isSelected ? Graphite.surface3 : Graphite.surface2, in: noxiRounded(Radius.tile))
                        .overlay {
                            if isSelected {
                                noxiRounded(Radius.tile).strokeBorder(Graphite.ink, lineWidth: 1.5)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(iconLabel(icon))
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
    }

    /// VoiceOver name for an SF Symbol name: "birthday.cake.fill" reads "birthday cake".
    private func iconLabel(_ sfName: String) -> String {
        let base = sfName.hasSuffix(".fill") ? String(sfName.dropLast(".fill".count)) : sfName
        return base.replacingOccurrences(of: ".", with: " ")
    }
}

/// The old iOS form's 6 columns of circles in the mode colours; the chosen one has an ink ring and a check.
private struct ColorGrid: View {
    let selected: String
    let onSelect: (String) -> Void

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 8), count: 6)

    var body: some View {
        LazyVGrid(columns: columns, spacing: 8) {
            ForEach(CustomModeChoices.colors, id: \.self) { hex in
                let isSelected = hex == selected
                Button {
                    NoxiHaptics.tick()
                    onSelect(hex)
                } label: {
                    Circle()
                        .fill(modeColor(hex: hex))
                        .frame(width: 40, height: 40)
                        .overlay {
                            if isSelected {
                                Circle().strokeBorder(Graphite.ink, lineWidth: 2.5)
                                NoxiIconView(.check, size: 18)
                                    .foregroundStyle(Color.white)
                            }
                        }
                        .frame(maxWidth: .infinity)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(SettingsStrings.modeColorNames[hex] ?? hex)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
    }
}
