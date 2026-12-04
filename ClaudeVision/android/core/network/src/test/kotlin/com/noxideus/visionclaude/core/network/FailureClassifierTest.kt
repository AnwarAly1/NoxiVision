package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.UnreachableReason
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class FailureClassifierTest {

    private fun okhttpWrapped(cause: Throwable) =
        ConnectException("Failed to connect to /192.168.1.20:18790").apply { initCause(cause) }

    @Test
    fun `dns failure`() {
        assertThat(FailureClassifier.unreachableReason(UnknownHostException("mac.local")))
            .isEqualTo(UnreachableReason.DNS)
    }

    @Test
    fun `connect timeout wrapped by okhttp`() {
        assertThat(FailureClassifier.unreachableReason(okhttpWrapped(SocketTimeoutException("connect timed out"))))
            .isEqualTo(UnreachableReason.TIMEOUT)
    }

    @Test
    fun `connection refused wrapped by okhttp`() {
        assertThat(FailureClassifier.unreachableReason(okhttpWrapped(ConnectException("Connection refused"))))
            .isEqualTo(UnreachableReason.REFUSED)
    }

    @Test
    fun `android style refused message`() {
        val error = ConnectException("failed to connect to /192.168.1.20 (port 18790) after 5000ms: isConnected failed: ECONNREFUSED (Connection refused)")
        assertThat(FailureClassifier.unreachableReason(error)).isEqualTo(UnreachableReason.REFUSED)
    }

    @Test
    fun `no route to host`() {
        assertThat(FailureClassifier.unreachableReason(okhttpWrapped(NoRouteToHostException("No route to host"))))
            .isEqualTo(UnreachableReason.NO_ROUTE)
        assertThat(FailureClassifier.unreachableReason(ConnectException("Network is unreachable")))
            .isEqualTo(UnreachableReason.NO_ROUTE)
    }

    @Test
    fun `anything else`() {
        assertThat(FailureClassifier.unreachableReason(IOException("unexpected end of stream")))
            .isEqualTo(UnreachableReason.OTHER)
    }

    @Test
    fun `an http response means an http error`() {
        val response = Response.Builder()
            .request(Request.Builder().url("http://localhost/ws").build())
            .protocol(Protocol.HTTP_1_1)
            .code(400)
            .message("Bad Request")
            .build()
        assertThat(FailureClassifier.classify(IOException("x"), response, opened = false))
            .isEqualTo(ConnectionFailure.HttpError(400))
    }

    @Test
    fun `failure after open means the connection dropped`() {
        assertThat(FailureClassifier.classify(SocketTimeoutException("sent ping but didn't receive pong"), null, opened = true))
            .isEqualTo(ConnectionFailure.Dropped)
    }

    @Test
    fun `failure before open means unreachable`() {
        assertThat(FailureClassifier.classify(UnknownHostException("x"), null, opened = false))
            .isEqualTo(ConnectionFailure.Unreachable(UnreachableReason.DNS))
    }
}
