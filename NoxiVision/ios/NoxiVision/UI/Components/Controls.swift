import SwiftUI

/// A disabled control fades to .3 (Android `DISABLED_ALPHA`).
let noxiDisabledOpacity: Double = 0.3

// MARK: - Pill buttons

/// `.btn` variants (Android `ButtonStyle`).
enum PillStyle {
    /// The accent: the one main action of a screen.
    case primary
    /// A surface step: every other action.
    case tinted
    /// No fill: a quiet action beside another.
    case ghost
    /// Outlined in danger, never filled, so it can never look like the confirm button.
    case danger
}

/// A NoxForge pill button (Android `NoxiButton`): 16 / 600, full radius, 52 pt tall or 44 pt beside
/// text ([small], 14 / 600), an icon before the words when it helps. It sinks .99 (.97 small) and
/// steps up a surface while pressed. [fullWidth] stretches it across its container.
struct PillButton: View {
    let title: String
    var style: PillStyle
    var small: Bool
    var icon: NoxiIcon?
    var fullWidth: Bool
    let action: () -> Void

    init(
        _ title: String,
        style: PillStyle = .tinted,
        small: Bool = false,
        icon: NoxiIcon? = nil,
        fullWidth: Bool = false,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.style = style
        self.small = small
        self.icon = icon
        self.fullWidth = fullWidth
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let icon {
                    NoxiIconView(icon, size: small ? 18 : 20)
                }
                Text(title)
                    .noxiText(small ? .buttonSmall : .bodyStrong)
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
        }
        .buttonStyle(PillButtonStyle(style: style, small: small, fullWidth: fullWidth))
    }
}

/// The pill's look as a `ButtonStyle`, for a button whose label is not just words.
struct PillButtonStyle: ButtonStyle {
    var style: PillStyle = .tinted
    var small: Bool = false
    var fullWidth: Bool = false

    func makeBody(configuration: Configuration) -> some View {
        PillButtonBody(label: configuration.label, pressed: configuration.isPressed, style: style, small: small, fullWidth: fullWidth)
    }
}

private struct PillButtonBody<Label: View>: View {
    let label: Label
    let pressed: Bool
    let style: PillStyle
    let small: Bool
    let fullWidth: Bool
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        label
            .foregroundStyle(content)
            .padding(.horizontal, small ? 16 : 24)
            .padding(.vertical, 8)
            .frame(maxWidth: fullWidth ? .infinity : nil, minHeight: small ? 44 : 52)
            .background(Capsule().fill(container))
            .overlay {
                if style == .danger {
                    Capsule().strokeBorder(Graphite.danger, lineWidth: 1.5)
                }
            }
            .contentShape(Capsule())
            .animation(nil, value: pressed)
            .scaleEffect(pressed ? (small ? PressDepth.medium : PressDepth.large) : 1)
            .animation(Motion.respecting(reduceMotion, Motion.press), value: pressed)
            .opacity(isEnabled ? 1 : noxiDisabledOpacity)
    }

    private var container: Color {
        switch style {
        case .primary: return pressed ? Graphite.accentPressed : Graphite.accent
        case .tinted: return pressed ? Graphite.surface3 : Graphite.surface2
        case .ghost: return pressed ? Graphite.surface2 : Color.clear
        case .danger: return pressed ? Graphite.danger.opacity(0.12) : Color.clear
        }
    }

    private var content: Color {
        switch style {
        case .primary: return Graphite.onAccent
        case .tinted: return Graphite.ink
        case .ghost: return pressed ? Graphite.ink : Graphite.label2
        case .danger: return Graphite.danger
        }
    }
}

// MARK: - Round icon buttons

/// `.iconbtn`: a round 44 pt button (back, close, settings, header actions). It sinks .93 and steps
/// up to [pressedContainer] while pressed.
struct RoundIconButton: View {
    let icon: NoxiIcon
    let accessibilityLabel: String?
    var size: CGFloat
    var iconSize: CGFloat
    var container: Color
    var pressedContainer: Color
    var tint: Color
    /// What a tap does, for VoiceOver (Android `onClickLabel`).
    var accessibilityHint: String?
    let action: () -> Void

    init(
        _ icon: NoxiIcon,
        accessibilityLabel: String?,
        size: CGFloat = 44,
        iconSize: CGFloat = 20,
        container: Color = Graphite.surface2,
        pressedContainer: Color = Graphite.surface3,
        tint: Color = Graphite.ink,
        accessibilityHint: String? = nil,
        action: @escaping () -> Void
    ) {
        self.icon = icon
        self.accessibilityLabel = accessibilityLabel
        self.size = size
        self.iconSize = iconSize
        self.container = container
        self.pressedContainer = pressedContainer
        self.tint = tint
        self.accessibilityHint = accessibilityHint
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            NoxiIconView(icon, size: iconSize)
        }
        .buttonStyle(RoundIconButtonStyle(size: size, container: container, pressedContainer: pressedContainer, tint: tint))
        .noxiAccessibilityLabel(accessibilityLabel)
        .noxiAccessibilityHint(accessibilityHint)
    }
}

/// The round icon button's look as a `ButtonStyle`.
struct RoundIconButtonStyle: ButtonStyle {
    var size: CGFloat = 44
    var container: Color = Graphite.surface2
    var pressedContainer: Color = Graphite.surface3
    var tint: Color = Graphite.ink

    func makeBody(configuration: Configuration) -> some View {
        RoundIconButtonBody(label: configuration.label, pressed: configuration.isPressed, size: size, container: container, pressedContainer: pressedContainer, tint: tint)
    }
}

private struct RoundIconButtonBody<Label: View>: View {
    let label: Label
    let pressed: Bool
    let size: CGFloat
    let container: Color
    let pressedContainer: Color
    let tint: Color
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        label
            .foregroundStyle(tint)
            .frame(width: size, height: size)
            .background(Circle().fill(pressed ? pressedContainer : container))
            .contentShape(Circle())
            .animation(nil, value: pressed)
            .scaleEffect(pressed ? PressDepth.small : 1)
            .animation(Motion.respecting(reduceMotion, Motion.press), value: pressed)
            .opacity(isEnabled ? 1 : noxiDisabledOpacity)
    }
}

/// A small round glyph button inside a row (paste, show): 40 pt, no fill until pressed, label 2.
struct RowIconButton: View {
    let icon: NoxiIcon
    let accessibilityLabel: String
    var enabled: Bool = true
    let action: () -> Void

    init(_ icon: NoxiIcon, accessibilityLabel: String, enabled: Bool = true, action: @escaping () -> Void) {
        self.icon = icon
        self.accessibilityLabel = accessibilityLabel
        self.enabled = enabled
        self.action = action
    }

    var body: some View {
        RoundIconButton(
            icon,
            accessibilityLabel: accessibilityLabel,
            size: 40,
            container: .clear,
            pressedContainer: Graphite.surface2,
            tint: Graphite.label2,
            action: action
        )
        .disabled(!enabled)
    }
}

// MARK: - Chips

/// `.chip`: one line, full radius, 13 / 500, at least 40 pt tall. A selected chip takes the accent.
struct NoxiChip: View {
    let text: String
    var selected: Bool
    var icon: NoxiIcon?
    var iconTint: Color?
    var container: Color
    let action: () -> Void

    init(
        _ text: String,
        selected: Bool = false,
        icon: NoxiIcon? = nil,
        iconTint: Color? = nil,
        container: Color = Graphite.surface2,
        action: @escaping () -> Void
    ) {
        self.text = text
        self.selected = selected
        self.icon = icon
        self.iconTint = iconTint
        self.container = container
        self.action = action
    }

    var body: some View {
        let content = selected ? Graphite.onAccent : Graphite.ink
        Button(action: action) {
            HStack(spacing: 6) {
                if let icon {
                    NoxiIconView(icon, size: 16)
                        .foregroundStyle(selected ? content : (iconTint ?? content))
                }
                Text(text)
                    .noxiText(NoxiTextStyle.captionStrong.weight(selected ? .semibold : .medium))
                    .lineLimit(1)
                    .fixedSize()
            }
        }
        .buttonStyle(NoxiChipStyle(selected: selected, container: container))
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }
}

private struct NoxiChipStyle: ButtonStyle {
    let selected: Bool
    let container: Color

    func makeBody(configuration: Configuration) -> some View {
        NoxiChipBody(label: configuration.label, pressed: configuration.isPressed, selected: selected, container: container)
    }
}

private struct NoxiChipBody<Label: View>: View {
    let label: Label
    let pressed: Bool
    let selected: Bool
    let container: Color
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        label
            .foregroundStyle(selected ? Graphite.onAccent : Graphite.ink)
            .padding(.horizontal, 12)
            .frame(minHeight: 40)
            .background(Capsule().fill(selected ? Graphite.accent : (pressed ? Graphite.surface3 : container)))
            .contentShape(Capsule())
            .animation(nil, value: pressed)
            .scaleEffect(pressed ? PressDepth.small : 1)
            .animation(Motion.respecting(reduceMotion, Motion.press), value: pressed)
    }
}

// MARK: - Segmented control

/// `.seg`: options on a pill track; the selected one sits on a tinted thumb (`accentSoft`) with a
/// hairline (`accentLine`), in full ink at 600, the others in label 2 at 500. The thumb lands, it
/// does not slide. Each option is at least 44 pt tall.
struct SegmentedControl<Option: Equatable>: View {
    let options: [Option]
    let selected: Option
    let onSelect: (Option) -> Void
    let label: (Option) -> String
    var icon: (Option) -> NoxiIcon?

    init(
        options: [Option],
        selected: Option,
        onSelect: @escaping (Option) -> Void,
        label: @escaping (Option) -> String,
        icon: @escaping (Option) -> NoxiIcon? = { _ in nil }
    ) {
        self.options = options
        self.selected = selected
        self.onSelect = onSelect
        self.label = label
        self.icon = icon
    }

    var body: some View {
        HStack(spacing: 0) {
            ForEach(options.indices, id: \.self) { index in
                let option = options[index]
                let isSelected = option == selected
                // Label 2, not NoxForge's label 3: label 3 is under 4.5:1 on this track.
                let color = isSelected ? Graphite.ink : Graphite.label2
                Button {
                    onSelect(option)
                } label: {
                    HStack(spacing: 6) {
                        if let glyph = icon(option) {
                            NoxiIconView(glyph, size: 16)
                        }
                        Text(label(option))
                            .noxiText(NoxiTextStyle.captionStrong.weight(isSelected ? .semibold : .medium))
                            .lineLimit(1)
                    }
                    .foregroundStyle(color)
                    .padding(.horizontal, 8)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .background {
                        if isSelected {
                            Capsule()
                                .fill(Graphite.accentSoft)
                                .overlay(Capsule().strokeBorder(Graphite.accentLine, lineWidth: 1))
                        }
                    }
                }
                .buttonStyle(NoxiPressStyle(depth: PressDepth.none, wash: true, shape: Capsule()))
                .accessibilityAddTraits(isSelected ? [.isSelected] : [])
            }
        }
        .padding(3)
        .background(Capsule().fill(Graphite.surface2))
    }
}

// MARK: - Switch

/// The switch's track and knob as Android draws it (Material 3, Graphite colours): a 52 × 32 track,
/// the accent with an on-accent knob when on, surface 3 with a label 3 knob when off; one knob size,
/// 24 pt, growing to 28 while pressed.
struct NoxiSwitchTrack: View {
    let isOn: Bool
    var pressed: Bool = false
    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let knob: CGFloat = pressed ? 28 : 24
        ZStack(alignment: .leading) {
            Capsule().fill(isOn ? Graphite.accent : Graphite.surface3)
            Circle()
                .fill(isOn ? Graphite.onAccent : Graphite.label3)
                .frame(width: knob, height: knob)
                .offset(x: (isOn ? 36 : 16) - knob / 2)
        }
        .frame(width: 52, height: 32)
        .animation(Motion.respecting(reduceMotion, Motion.settle(duration: Motion.answer)), value: isOn)
        .animation(Motion.respecting(reduceMotion, Motion.press), value: pressed)
        .opacity(isEnabled ? 1 : 0.38)
        .accessibilityHidden(true)
    }
}

/// A switch on its own (Android `NoxiSwitch`), for the end of a row. VoiceOver reads it as the
/// system's switch, named [accessibilityLabel]. A 48 pt target around the 32 pt track.
struct NoxiSwitch: View {
    @Binding var isOn: Bool
    var accessibilityLabel: String

    init(isOn: Binding<Bool>, accessibilityLabel: String = "") {
        _isOn = isOn
        self.accessibilityLabel = accessibilityLabel
    }

    var body: some View {
        Button {
            isOn.toggle()
        } label: {
            Color.clear.frame(width: 52, height: 32)
        }
        .buttonStyle(NoxiSwitchButtonStyle(isOn: isOn))
        .accessibilityRepresentation {
            Toggle(accessibilityLabel, isOn: $isOn)
                .toggleStyle(.switch)
        }
    }
}

private struct NoxiSwitchButtonStyle: ButtonStyle {
    let isOn: Bool

    func makeBody(configuration: Configuration) -> some View {
        NoxiSwitchTrack(isOn: isOn, pressed: configuration.isPressed)
            .padding(.vertical, 8)
            .contentShape(Rectangle())
    }
}

/// `Toggle` in the NoxForge switch: the label on the left, the switch on the right, a tap anywhere
/// toggles. VoiceOver reads it as the system's switch. Use `.toggleStyle(.noxi)`.
struct NoxiSwitchStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        Button {
            configuration.isOn.toggle()
        } label: {
            configuration.label
        }
        .buttonStyle(NoxiSwitchLabeledStyle(isOn: configuration.isOn))
        .accessibilityRepresentation {
            Toggle(isOn: configuration.$isOn) {
                configuration.label
            }
            .toggleStyle(.switch)
        }
    }
}

private struct NoxiSwitchLabeledStyle: ButtonStyle {
    let isOn: Bool

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 12) {
            configuration.label
                .frame(maxWidth: .infinity, alignment: .leading)
            NoxiSwitchTrack(isOn: isOn, pressed: configuration.isPressed)
        }
        .contentShape(Rectangle())
    }
}

extension ToggleStyle where Self == NoxiSwitchStyle {
    /// The NoxForge switch.
    static var noxi: NoxiSwitchStyle { NoxiSwitchStyle() }
}

// MARK: - Slider

/// A slider in the ink ladder, as Android draws it (Material 3): a 16 pt track, the accent fill up to
/// a 4 × 44 pt accent handle (2 pt wide while dragged) with a 6 pt gap each side, surface 3 after
/// it, no tick marks. [steps] are the positions strictly between the two ends, as Compose counts
/// them (0: continuous). [onEditingChanged] gets true when a drag starts and false when it ends
/// (Android `onValueChangeFinished`). VoiceOver reads it as the system's slider.
struct NoxiSlider: View {
    @Binding var value: Double
    let range: ClosedRange<Double>
    var steps: Int
    var onEditingChanged: (Bool) -> Void
    @State private var dragging = false
    @Environment(\.isEnabled) private var isEnabled

    init(value: Binding<Double>, in range: ClosedRange<Double>, steps: Int = 0, onEditingChanged: @escaping (Bool) -> Void = { _ in }) {
        _value = value
        self.range = range
        self.steps = max(0, steps)
        self.onEditingChanged = onEditingChanged
    }

    private static let trackHeight: CGFloat = 16
    private static let handleWidth: CGFloat = 4
    private static let handleHeight: CGFloat = 44
    private static let pressedHandleWidth: CGFloat = 2
    private static let gap: CGFloat = 6
    /// The track's corners beside the handle.
    private static let inside: CGFloat = 2

    private var stepSize: Double? {
        steps > 0 ? (range.upperBound - range.lowerBound) / Double(steps + 1) : nil
    }

    private var fraction: CGFloat {
        let span = range.upperBound - range.lowerBound
        guard span > 0 else { return 0 }
        return CGFloat(min(max((value - range.lowerBound) / span, 0), 1))
    }

    var body: some View {
        GeometryReader { proxy in
            let width = proxy.size.width
            let handle = dragging ? Self.pressedHandleWidth : Self.handleWidth
            // The handle's centre runs from half its resting width to the far end less that.
            let centre = Self.handleWidth / 2 + fraction * max(0, width - Self.handleWidth)
            let activeEnd = max(0, centre - handle / 2 - Self.gap)
            let inactiveStart = min(width, centre + handle / 2 + Self.gap)
            ZStack(alignment: .leading) {
                if activeEnd > 0 {
                    UnevenRoundedRectangle(
                        topLeadingRadius: Self.trackHeight / 2,
                        bottomLeadingRadius: Self.trackHeight / 2,
                        bottomTrailingRadius: Self.inside,
                        topTrailingRadius: Self.inside
                    )
                    .fill(Graphite.accent)
                    .frame(width: activeEnd, height: Self.trackHeight)
                }
                if width - inactiveStart > 0 {
                    UnevenRoundedRectangle(
                        topLeadingRadius: Self.inside,
                        bottomLeadingRadius: Self.inside,
                        bottomTrailingRadius: Self.trackHeight / 2,
                        topTrailingRadius: Self.trackHeight / 2
                    )
                    .fill(Graphite.surface3)
                    .frame(width: width - inactiveStart, height: Self.trackHeight)
                    .offset(x: inactiveStart)
                }
                RoundedRectangle(cornerRadius: handle / 2)
                    .fill(Graphite.accent)
                    .frame(width: handle, height: Self.handleHeight)
                    .offset(x: centre - handle / 2)
            }
            .frame(width: width, height: Self.handleHeight)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        if !dragging {
                            dragging = true
                            onEditingChanged(true)
                        }
                        update(x: drag.location.x, width: width)
                    }
                    .onEnded { _ in
                        dragging = false
                        onEditingChanged(false)
                    }
            )
        }
        .frame(height: Self.handleHeight)
        .opacity(isEnabled ? 1 : 0.38)
        .accessibilityRepresentation {
            if let stepSize {
                Slider(value: $value, in: range, step: stepSize, onEditingChanged: onEditingChanged)
            } else {
                Slider(value: $value, in: range, onEditingChanged: onEditingChanged)
            }
        }
    }

    private func update(x: CGFloat, width: CGFloat) {
        let travel = max(1, width - Self.handleWidth)
        let f = Double(min(max((x - Self.handleWidth / 2) / travel, 0), 1))
        var next = range.lowerBound + f * (range.upperBound - range.lowerBound)
        if let stepSize {
            next = range.lowerBound + ((next - range.lowerBound) / stepSize).rounded() * stepSize
        }
        next = min(max(next, range.lowerBound), range.upperBound)
        if next != value { value = next }
    }
}

// MARK: - Spinner

/// Android's `CircularProgressIndicator` in Graphite: an arc in [color] turning on a [track] ring.
/// Still with Reduce Motion, as Android's is with animations off.
struct NoxiSpinner: View {
    var color: Color = Graphite.label2
    var track: Color = Graphite.label4
    var lineWidth: CGFloat = 2
    var size: CGFloat = 16
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    // Explicit: the private environment value would make the memberwise one private.
    init(color: Color = Graphite.label2, track: Color = Graphite.label4, lineWidth: CGFloat = 2, size: CGFloat = 16) {
        self.color = color
        self.track = track
        self.lineWidth = lineWidth
        self.size = size
    }

    var body: some View {
        TimelineView(.animation(minimumInterval: nil, paused: reduceMotion)) { context in
            let t = reduceMotion ? 0 : context.date.timeIntervalSinceReferenceDate
            // The arc grows and shrinks every 1.332 s while the whole turns, as Material's does.
            let phase = t.truncatingRemainder(dividingBy: 1.332) / 1.332
            let sweep = 0.1 + 0.65 * (0.5 - 0.5 * cos(2 * Double.pi * phase))
            let turn = (t * 360 / 1.568).truncatingRemainder(dividingBy: 360) + phase * 270
            ZStack {
                Circle()
                    .stroke(track, lineWidth: lineWidth)
                Circle()
                    .trim(from: 0, to: sweep)
                    .stroke(color, style: StrokeStyle(lineWidth: lineWidth, lineCap: .round))
                    .rotationEffect(.degrees(turn - 90))
            }
            .padding(lineWidth / 2)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

// MARK: - Accessibility helpers

extension View {
    /// `accessibilityLabel`, or nothing when [label] is nil.
    @ViewBuilder
    func noxiAccessibilityLabel(_ label: String?) -> some View {
        if let label {
            accessibilityLabel(label)
        } else {
            self
        }
    }

    /// `accessibilityHint`, or nothing when [hint] is nil.
    @ViewBuilder
    func noxiAccessibilityHint(_ hint: String?) -> some View {
        if let hint {
            accessibilityHint(hint)
        } else {
            self
        }
    }
}
