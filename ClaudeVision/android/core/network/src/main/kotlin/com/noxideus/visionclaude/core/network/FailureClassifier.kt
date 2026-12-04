package com.noxideus.visionclaude.core.network

import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.UnreachableReason
import okhttp3.Response
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Turns OkHttp failures into user-meaningful causes (PARITY A10). */
object FailureClassifier {

    /**
     * @param opened true if the WebSocket had opened before failing.
     * A 401 is not classified here: callers treat it as an auth failure.
     */
    fun classify(error: Throwable, response: Response?, opened: Boolean): ConnectionFailure = when {
        response != null -> ConnectionFailure.HttpError(response.code)
        opened -> ConnectionFailure.Dropped
        else -> ConnectionFailure.Unreachable(unreachableReason(error))
    }

    /**
     * OkHttp wraps the socket error ("Failed to connect to …"), so the whole cause
     * chain is searched. On Android 17, a LAN connect without ACCESS_LOCAL_NETWORK
     * shows up as a timeout.
     */
    fun unreachableReason(error: Throwable): UnreachableReason {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_DEPTH) {
            when (current) {
                is UnknownHostException -> return UnreachableReason.DNS
                is SocketTimeoutException -> return UnreachableReason.TIMEOUT
                is NoRouteToHostException -> return UnreachableReason.NO_ROUTE
                is ConnectException -> {
                    val message = current.message.orEmpty().lowercase()
                    when {
                        "refused" in message -> return UnreachableReason.REFUSED
                        "timed out" in message || "timeout" in message -> return UnreachableReason.TIMEOUT
                        "unreachable" in message -> return UnreachableReason.NO_ROUTE
                    }
                }
            }
            current = current.cause
            depth++
        }
        return UnreachableReason.OTHER
    }

    private const val MAX_DEPTH = 8
}
