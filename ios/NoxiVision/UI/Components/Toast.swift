import Combine
import SwiftUI
import UIKit

/// How long a toast stays (DESIGN.md §7: 5 s or more).
enum NoxiToastDuration {
    /// 5 s: a confirmation.
    case short
    /// 10 s: a toast with an action (Undo): time to notice a mistake.
    case long
    /// Until it is closed or acted on.
    case indefinite

    var seconds: TimeInterval? {
        switch self {
        case .short: return 5
        case .long: return 10
        case .indefinite: return nil
        }
    }
}

/// How a toast went away (Compose `SnackbarResult`).
enum NoxiToastResult {
    case dismissed
    case actionPerformed
}

/// A toast's words, action and glyph (Android `NoxiToastVisuals`). Without a [duration] it stays
/// 10 s with an action and 5 s without.
struct NoxiToastData: Identifiable {
    let id = UUID()
    let message: String
    var actionLabel: String?
    var icon: NoxiIcon = .checkCircle
    var iconTint: Color = Graphite.label2
    var duration: NoxiToastDuration

    init(
        message: String,
        actionLabel: String? = nil,
        icon: NoxiIcon = .checkCircle,
        iconTint: Color = Graphite.label2,
        duration: NoxiToastDuration? = nil
    ) {
        self.message = message
        self.actionLabel = actionLabel
        self.icon = icon
        self.iconTint = iconTint
        self.duration = duration ?? (actionLabel != nil ? .long : .short)
    }
}

/// The toast queue (Compose `SnackbarHostState`): one toast at a time, the next when it goes.
/// Show one with `show` (waits for how it went) or `post` (an action closure, no waiting), and put a
/// `NoxiToastHost` where they appear: at the top of the session, at the foot of a page.
@MainActor
final class NoxiToastState: ObservableObject {
    /// The toast on screen.
    @Published private(set) var current: NoxiToastData?

    private struct Entry {
        let data: NoxiToastData
        let finish: (NoxiToastResult) -> Void
    }

    private var queue: [Entry] = []
    private var active: Entry?
    private var timer: Task<Void, Never>?

    init() {}

    /// Shows [message] once the toasts before it are gone, and returns how it went away.
    @discardableResult
    func show(
        _ message: String,
        actionLabel: String? = nil,
        icon: NoxiIcon = .checkCircle,
        duration: NoxiToastDuration? = nil
    ) async -> NoxiToastResult {
        let data = NoxiToastData(message: message, actionLabel: actionLabel, icon: icon, duration: duration)
        return await withCheckedContinuation { continuation in
            enqueue(Entry(data: data, finish: { continuation.resume(returning: $0) }))
        }
    }

    /// Shows [message] once the toasts before it are gone; [onAction] runs if its action is tapped.
    func post(
        _ message: String,
        actionLabel: String? = nil,
        icon: NoxiIcon = .checkCircle,
        duration: NoxiToastDuration? = nil,
        onAction: (() -> Void)? = nil
    ) {
        post(NoxiToastData(message: message, actionLabel: actionLabel, icon: icon, duration: duration), onAction: onAction)
    }

    /// Shows [data] once the toasts before it are gone; [onAction] runs if its action is tapped.
    func post(_ data: NoxiToastData, onAction: (() -> Void)? = nil) {
        enqueue(Entry(data: data, finish: { result in
            if result == .actionPerformed { onAction?() }
        }))
    }

    /// The action of the toast on screen was tapped.
    func performAction() {
        finishCurrent(.actionPerformed)
    }

    /// The toast on screen was closed, or its time ran out.
    func dismiss() {
        finishCurrent(.dismissed)
    }

    /// Takes every toast away, the queued ones too (each finishes as dismissed).
    func dismissAll() {
        let waiting = queue
        queue.removeAll()
        waiting.forEach { $0.finish(.dismissed) }
        dismiss()
    }

    private func enqueue(_ entry: Entry) {
        queue.append(entry)
        if active == nil { showNext() }
    }

    private func showNext() {
        guard !queue.isEmpty else {
            active = nil
            current = nil
            return
        }
        let entry = queue.removeFirst()
        active = entry
        current = entry.data
        UIAccessibility.post(notification: .announcement, argument: entry.data.message)
        if let seconds = entry.data.duration.seconds {
            let id = entry.data.id
            timer = Task { [weak self] in
                try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
                guard !Task.isCancelled, let self, self.active?.data.id == id else { return }
                self.dismiss()
            }
        }
    }

    private func finishCurrent(_ result: NoxiToastResult) {
        guard let entry = active else { return }
        timer?.cancel()
        timer = nil
        active = nil
        current = nil
        entry.finish(result)
        if !queue.isEmpty { showNext() }
    }
}

/// Where toasts appear: an overlay that slides the current one in from [edge] over 200 ms (at once
/// with Reduce Motion). Put it over the screen, aligned to the top (the session) or the foot (a page).
struct NoxiToastHost: View {
    @ObservedObject var state: NoxiToastState
    var edge: VerticalEdge
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    init(state: NoxiToastState, edge: VerticalEdge = .bottom) {
        self.state = state
        self.edge = edge
    }

    var body: some View {
        ZStack {
            if let toast = state.current {
                NoxiToast(data: toast, onAction: { state.performAction() }, onDismiss: { state.dismiss() })
                    .id(toast.id)
                    .transition(reduceMotion ? AnyTransition.identity : AnyTransition.move(edge: edge == .top ? Edge.top : Edge.bottom))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: edge == .top ? .top : .bottom)
        .animation(Motion.respecting(reduceMotion, Motion.standard(duration: Motion.fade)), value: state.current?.id)
    }
}

/// NoxForge's toast (index.css `.toast`): it floats, so it is the one card with a hairline and a
/// shadow. The glyph in a round surface step, the message (two lines), one action pill, close, and
/// a 2 pt hairline along its foot that counts down the time left.
struct NoxiToast: View {
    let data: NoxiToastData
    let onAction: () -> Void
    let onDismiss: () -> Void
    @State private var remaining: CGFloat = 1

    var body: some View {
        let shape = noxiRounded(Radius.card)
        HStack(spacing: 12) {
            ZStack {
                Circle().fill(Graphite.surface2)
                NoxiIconView(data.icon, size: 18)
                    .foregroundStyle(data.iconTint)
            }
            .frame(width: 32, height: 32)
            Text(data.message)
                .noxiText(.supporting)
                .foregroundStyle(Graphite.ink)
                .lineLimit(2)
                .truncationMode(.tail)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let label = data.actionLabel {
                PillButton(label, small: true, action: onAction)
            }
            RoundIconButton(
                .close,
                accessibilityLabel: NoxiStrings.actionDismiss,
                iconSize: 18,
                container: .clear,
                pressedContainer: Graphite.surface2,
                tint: Graphite.label2,
                action: onDismiss
            )
        }
        .padding(.leading, 12)
        .padding(.trailing, 4)
        .padding(.vertical, 8)
        .frame(minHeight: 56)
        .background(Graphite.surface)
        .overlay(shape.strokeBorder(Graphite.line, lineWidth: 1))
        .overlay(alignment: .bottomLeading) {
            if data.duration.seconds != nil {
                Rectangle()
                    .fill(Graphite.label3)
                    .frame(height: 2)
                    .scaleEffect(x: remaining, y: 1, anchor: .leading)
            }
        }
        .clipShape(shape)
        .shadow(color: Color.black.opacity(0.4), radius: 12, x: 0, y: 6)
        .padding(.horizontal, Spacing.gutter)
        .padding(.vertical, 8)
        .onAppear {
            if let seconds = data.duration.seconds {
                withAnimation(.linear(duration: seconds)) { remaining = 0 }
            }
        }
    }
}
