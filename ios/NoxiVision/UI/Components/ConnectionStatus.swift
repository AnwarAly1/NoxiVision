import NoxiCore
import SwiftUI

extension ConnectionState {
    /// NoxForge semantic colours: success when up, warning while trying, danger when down.
    var statusColor: Color {
        switch self {
        case .connected: return Graphite.success
        case .connecting, .reconnecting: return Graphite.warning
        case .idle, .authFailed, .keyRejected, .wrongServer: return Graphite.danger
        }
    }
}

/// Seconds before the next attempt, rounded up, as Android's `rememberRetryCountdown` starts.
func retrySeconds(delayMs: Int64) -> Int {
    Int((delayMs + 999) / 1000)
}

/// The connection in a word or two (Android `connectionHeadline`). While reconnecting it says how
/// many seconds are left: [secondsLeft], or the whole delay when nil. `ConnectionHeadlineText` counts
/// down by itself.
func connectionHeadline(_ state: ConnectionState, secondsLeft: Int? = nil) -> String {
    switch state {
    case .idle: return NoxiStrings.statusIdle
    case .connecting: return NoxiStrings.statusConnecting
    case .connected: return NoxiStrings.statusConnected
    case .authFailed: return NoxiStrings.statusTokenRejected
    case .keyRejected: return NoxiStrings.statusKeyRejected
    case .wrongServer: return NoxiStrings.statusWrongServer
    case .reconnecting(_, let delayMs, _):
        let seconds = secondsLeft ?? retrySeconds(delayMs: delayMs)
        return seconds > 0 ? NoxiStrings.statusReconnectingIn(seconds) : NoxiStrings.statusReconnectingNow
    }
}

/// Why the connection is not up, or nil when there is nothing to explain (Android `connectionDetail`).
func connectionDetail(_ state: ConnectionState) -> String? {
    switch state {
    case .reconnecting(_, _, let cause): return failureText(cause)
    case .authFailed: return NoxiStrings.causeToken
    case .keyRejected: return NoxiStrings.causeKey
    case .wrongServer(let found):
        switch found {
        case .some(.channel): return NoxiStrings.causeWrongServerChannel
        case .some(.gateway): return NoxiStrings.causeWrongServerGateway
        case .none: return NoxiStrings.causeWrongServerOther
        }
    case .idle, .connecting, .connected: return nil
    }
}

/// What went wrong with the last attempt (Android `failureText`).
func failureText(_ failure: ConnectionFailure) -> String {
    switch failure {
    case .unreachable(let reason): return unreachableText(reason)
    case .httpError(let code): return NoxiStrings.causeHTTP(code)
    case .handshakeTimeout: return NoxiStrings.causeHandshake
    case .dropped: return NoxiStrings.causeDropped
    case .notPaired: return AssistantStrings.causeNotPaired
    }
}

/// Why the server could not be reached (Android `unreachableText`).
func unreachableText(_ reason: UnreachableReason) -> String {
    switch reason {
    case .timeout: return NoxiStrings.causeTimeout
    case .refused: return NoxiStrings.causeRefused
    case .dns: return NoxiStrings.causeDNS
    case .noRoute: return NoxiStrings.causeNoRoute
    case .other: return NoxiStrings.causeUnreachable
    }
}

/// An 8 pt dot in a status colour. Never alone: a word beside it says the same thing.
struct StatusDot: View {
    let color: Color

    init(_ color: Color) {
        self.color = color
    }

    var body: some View {
        Circle()
            .fill(color)
            .frame(width: 8, height: 8)
            .accessibilityHidden(true)
    }
}

/// The connection's headline as text, counting the seconds down once per second while reconnecting
/// (Android `connectionHeadline` + `rememberRetryCountdown`). Style it from outside.
struct ConnectionHeadlineText: View {
    let state: ConnectionState

    init(_ state: ConnectionState) {
        self.state = state
    }

    var body: some View {
        if case .reconnecting(let attempt, let delayMs, _) = state {
            RetryCountdownText(attempt: attempt, delayMs: delayMs)
        } else {
            Text(connectionHeadline(state))
        }
    }
}

/// "Reconnecting in N s", then "Reconnecting…". A new attempt or delay starts the count again.
private struct RetryCountdownText: View {
    let attempt: Int
    let delayMs: Int64
    @State private var seconds: Int

    init(attempt: Int, delayMs: Int64) {
        self.attempt = attempt
        self.delayMs = delayMs
        _seconds = State(initialValue: retrySeconds(delayMs: delayMs))
    }

    private struct Key: Equatable {
        let attempt: Int
        let delayMs: Int64
    }

    var body: some View {
        Text(seconds > 0 ? NoxiStrings.statusReconnectingIn(seconds) : NoxiStrings.statusReconnectingNow)
            .task(id: Key(attempt: attempt, delayMs: delayMs)) {
                seconds = retrySeconds(delayMs: delayMs)
                while seconds > 0 {
                    try? await Task.sleep(nanoseconds: 1_000_000_000)
                    if Task.isCancelled { return }
                    seconds -= 1
                }
            }
    }
}

/// Dot + headline (+ an optional detail line), on Settings' connection card (Android
/// `ConnectionStatus`).
struct ConnectionStatusView: View {
    let state: ConnectionState
    var showDetail: Bool
    var headlineStyle: NoxiTextStyle

    init(_ state: ConnectionState, showDetail: Bool = true, headlineStyle: NoxiTextStyle = .body) {
        self.state = state
        self.showDetail = showDetail
        self.headlineStyle = headlineStyle
    }

    var body: some View {
        HStack(alignment: .center, spacing: 8) {
            StatusDot(state.statusColor)
            VStack(alignment: .leading, spacing: 0) {
                ConnectionHeadlineText(state)
                    .noxiText(headlineStyle)
                    .foregroundStyle(Graphite.ink)
                    .lineLimit(1)
                if showDetail, let detail = connectionDetail(state) {
                    Text(detail)
                        .noxiText(.caption)
                        .foregroundStyle(Graphite.label3)
                        .lineLimit(2)
                        .truncationMode(.tail)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}
