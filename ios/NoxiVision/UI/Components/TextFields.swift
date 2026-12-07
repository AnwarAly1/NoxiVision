import SwiftUI

/// `.field` (Android `NoxiTextField`): a filled surface step, no border, radius 16; focus draws a
/// 1.5 pt ink ring and an error a danger one, with the reason under the field. The label sits above
/// the field in 13 / 500, as NoxForge's forms do. Keyboard settings (`.keyboardType`,
/// `.textInputAutocapitalization`, `.autocorrectionDisabled`, `.submitLabel`, `.onSubmit`) apply
/// from outside, as on any `TextField`.
struct NoxiTextField: View {
    @Binding var text: String
    var label: String?
    var placeholder: String?
    var error: String?
    var isSecure: Bool
    /// Grows downward like Android's multi-line field, from [minLines] up to [maxLines] (nil: no
    /// limit). Ignored when [isSecure].
    var multiline: Bool
    var minLines: Int
    var maxLines: Int?
    var container: Color
    var trailing: AnyView?
    @FocusState private var focused: Bool
    @Environment(\.isEnabled) private var isEnabled

    init(
        text: Binding<String>,
        label: String? = nil,
        placeholder: String? = nil,
        error: String? = nil,
        isSecure: Bool = false,
        multiline: Bool = false,
        minLines: Int = 1,
        maxLines: Int? = nil,
        container: Color = Graphite.surface2,
        trailing: AnyView? = nil
    ) {
        _text = text
        self.label = label
        self.placeholder = placeholder
        self.error = error
        self.isSecure = isSecure
        self.multiline = multiline
        self.minLines = max(1, minLines)
        self.maxLines = maxLines
        self.container = container
        self.trailing = trailing
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Radius.md, style: .circular)
        VStack(alignment: .leading, spacing: 8) {
            if let label {
                Text(label)
                    .noxiText(.captionStrong)
                    .foregroundStyle(Graphite.label3)
                    .padding(.horizontal, 2)
            }
            HStack(spacing: 12) {
                ZStack(alignment: multiline ? .topLeading : .leading) {
                    if text.isEmpty, let placeholder {
                        Text(placeholder)
                            .noxiText(.body)
                            .foregroundStyle(Graphite.label3)
                            .lineLimit(multiline ? nil : 1)
                            .allowsHitTesting(false)
                            .accessibilityHidden(true)
                    }
                    field
                        .noxiText(.body)
                        .foregroundStyle(isEnabled ? Graphite.ink : Graphite.label3)
                        .tint(Graphite.ink)
                        .focused($focused)
                        .accessibilityLabel(label ?? placeholder ?? "")
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if let trailing {
                    trailing.foregroundStyle(Graphite.label2)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 16)
            .frame(minHeight: 56)
            .background(shape.fill(container))
            .overlay {
                if error != nil {
                    shape.strokeBorder(Graphite.danger, lineWidth: 1.5)
                } else if focused {
                    shape.strokeBorder(Graphite.ink, lineWidth: 1.5)
                }
            }
            .contentShape(shape)
            .onTapGesture {
                if isEnabled { focused = true }
            }
            if let error {
                Text(error)
                    .noxiText(.caption)
                    .foregroundStyle(Graphite.danger)
                    .padding(.horizontal, 2)
            }
        }
    }

    @ViewBuilder
    private var field: some View {
        if isSecure {
            SecureField("", text: $text)
        } else if multiline {
            if let maxLines {
                TextField("", text: $text, axis: .vertical)
                    .lineLimit(minLines...max(minLines, maxLines))
            } else {
                TextField("", text: $text, axis: .vertical)
                    .lineLimit(minLines...)
            }
        } else {
            TextField("", text: $text)
        }
    }
}

/// A form row (DESIGN.md §9, Android `FormTextRow`): the name on the left, the value typed on the
/// right, in the same 54 pt row, as iOS Settings and NoxForge's grouped forms draw them. A tap
/// anywhere on the row puts the cursor in the field. An error turns the name red and says why under
/// it. [trailing] holds the row's own buttons (paste, show: `RowIconButton`).
struct FormTextRow: View {
    let label: String
    @Binding var value: String
    var placeholder: String?
    var error: String?
    var isSecure: Bool
    var trailing: AnyView?
    @FocusState private var focused: Bool
    @Environment(\.isEnabled) private var isEnabled

    init(
        _ label: String,
        value: Binding<String>,
        placeholder: String? = nil,
        error: String? = nil,
        isSecure: Bool = false,
        trailing: AnyView? = nil
    ) {
        self.label = label
        _value = value
        self.placeholder = placeholder
        self.error = error
        self.isSecure = isSecure
        self.trailing = trailing
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Text(label)
                    .noxiText(.body)
                    .foregroundStyle(error != nil ? Graphite.danger : Graphite.ink)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                ZStack(alignment: .trailing) {
                    if value.isEmpty, let placeholder {
                        Text(placeholder)
                            .noxiText(.body)
                            .foregroundStyle(Graphite.label3)
                            .lineLimit(1)
                            .truncationMode(.tail)
                            .allowsHitTesting(false)
                            .accessibilityHidden(true)
                    }
                    field
                        .noxiText(.body)
                        .multilineTextAlignment(.trailing)
                        .foregroundStyle(isEnabled ? Graphite.ink : Graphite.label3)
                        .tint(Graphite.ink)
                        .focused($focused)
                        .accessibilityLabel(label)
                }
                .frame(maxWidth: .infinity, alignment: .trailing)
                if let trailing {
                    trailing
                }
            }
            .frame(minHeight: 42)
            if let error {
                Text(error)
                    .noxiText(.caption)
                    .foregroundStyle(Graphite.danger)
                    .padding(.bottom, 6)
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, trailing != nil ? 4 : 16)
        .padding(.vertical, 6)
        .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
        .contentShape(Rectangle())
        .onTapGesture {
            if isEnabled { focused = true }
        }
    }

    @ViewBuilder
    private var field: some View {
        if isSecure {
            SecureField("", text: $value)
        } else {
            TextField("", text: $value)
        }
    }
}
