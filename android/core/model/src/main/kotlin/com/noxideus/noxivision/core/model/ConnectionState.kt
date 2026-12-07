package com.noxideus.noxivision.core.model

/**
 * Connection to the server, as the transport sees it (docs/ARCHITECTURE.md §6.2).
 * "Connected" means the server's `{"type":"status","status":"connected"}` frame
 * arrived, not merely that the socket opened (PROTOCOL.md §1.2).
 */
sealed interface ConnectionState {
    /** Not connected and not trying (never connected, or the user disconnected). */
    data object Idle : ConnectionState

    /** Socket opening or waiting for the server's status frame. [attempt] 0 = first try. */
    data class Connecting(val attempt: Int) : ConnectionState

    data object Connected : ConnectionState

    /** The last try failed; the next one starts after [delayMs]. */
    data class Reconnecting(
        val attempt: Int,
        val delayMs: Long,
        val cause: ConnectionFailure,
    ) : ConnectionState

    /** HTTP 401 on the upgrade: the token is wrong. No automatic retry. */
    data object AuthFailed : ConnectionState

    /** HTTP 401 from the Gateway: the gateway key is missing or wrong (PROTOCOL.md §2.1). No automatic retry. */
    data object KeyRejected : ConnectionState

    /**
     * `/health` answered, but not as the server the connection mode asks for: [found] is the
     * other Noxi Vision server, or null for something else (PROTOCOL.md §3). No automatic retry.
     */
    data class WrongServer(val found: ServerType?) : ConnectionState
}

/** Stopped for a reason the user has to fix in Settings; saving them connects again. */
val ConnectionState.needsSettingsFix: Boolean
    get() = this == ConnectionState.AuthFailed || this == ConnectionState.KeyRejected || this is ConnectionState.WrongServer

/** True while the transport is connected or trying to (re)connect. */
val ConnectionState.isActive: Boolean
    get() = this is ConnectionState.Connecting ||
        this is ConnectionState.Connected ||
        this is ConnectionState.Reconnecting

sealed interface ConnectionFailure {
    /** The server could not be reached at all. */
    data class Unreachable(val reason: UnreachableReason) : ConnectionFailure

    /** The server answered the upgrade with an HTTP error other than 401. */
    data class HttpError(val code: Int) : ConnectionFailure

    /** The socket opened but never got the server's status frame in time. */
    data object HandshakeTimeout : ConnectionFailure

    /** An open connection was closed or broke. */
    data object Dropped : ConnectionFailure

    /**
     * HTTP 403 on the upgrade: the server takes only paired phones and this is not one of them, or
     * its signature failed (PROTOCOL.md §1.9). Retried with backoff, so `noxivision.sh pair` on the
     * server lets it in at the next try.
     */
    data object NotPaired : ConnectionFailure
}

enum class UnreachableReason { TIMEOUT, REFUSED, DNS, NO_ROUTE, OTHER }
