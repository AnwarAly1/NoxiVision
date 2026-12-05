package com.noxideus.visionclaude.core.network

import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.ServerSettings
import okhttp3.HttpUrl

/** URL building for user-entered hosts (IP, hostname, IPv6). Plain HTTP on the LAN. */
object EndpointUrls {

    fun httpBase(endpoint: ServerEndpoint): HttpUrl? = httpBase(endpoint.host, endpoint.port)

    fun httpBase(host: String, port: Int): HttpUrl? = try {
        HttpUrl.Builder().scheme("http").host(host.trim()).port(port).build()
    } catch (e: IllegalArgumentException) {
        null
    }

    fun isValidHost(host: String): Boolean =
        host.isNotBlank() && httpBase(host, ServerSettings.DEFAULT_PORT) != null

    /** OkHttp maps http → ws for WebSocket requests. */
    fun webSocket(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("ws").build()

    fun health(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("health").build()

    fun upload(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("upload").build()

    /** Gateway `POST /chat` (PROTOCOL.md §2.3). */
    fun chat(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("chat").build()

    /** Gateway `GET /tools`: needs the key when one is set, so it tells whether the key is right. */
    fun tools(base: HttpUrl): HttpUrl = base.newBuilder().addPathSegment("tools").build()

    /** Resolves a server path such as `/files/tts-1.mp3` (PROTOCOL.md §1.2 rule 3). */
    fun resolve(base: HttpUrl, path: String): String? = base.resolve(path)?.toString()
}
