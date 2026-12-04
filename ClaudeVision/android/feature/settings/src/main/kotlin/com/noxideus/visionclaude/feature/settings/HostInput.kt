package com.noxideus.visionclaude.feature.settings

/**
 * Accepts what people paste: `192.168.1.20`, `http://192.168.1.20:18790/`,
 * `ws://mac.local:18790/ws`, `192.168.1.20:18790`. Returns the bare host and the
 * port if one was included. IPv6 literals keep their colons (`[fe80::1]:18790`
 * gives host `fe80::1`, port 18790).
 */
internal object HostInput {

    data class Parsed(val host: String, val port: Int?)

    fun parse(raw: String): Parsed {
        var text = raw.trim()
        SCHEMES.firstOrNull { text.startsWith(it, ignoreCase = true) }?.let { text = text.substring(it.length) }
        text = text.substringBefore('/').substringBefore('?').substringBefore('#')

        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close > 0) {
                val host = text.substring(1, close)
                val port = text.substring(close + 1).removePrefix(":").toIntOrNull()
                return Parsed(host, port)
            }
        }
        if (text.count { it == ':' } == 1) {
            val host = text.substringBefore(':')
            val port = text.substringAfter(':').toIntOrNull()
            if (port != null) return Parsed(host, port)
        }
        return Parsed(text, null)
    }

    private val SCHEMES = listOf("https://", "http://", "wss://", "ws://")
}
