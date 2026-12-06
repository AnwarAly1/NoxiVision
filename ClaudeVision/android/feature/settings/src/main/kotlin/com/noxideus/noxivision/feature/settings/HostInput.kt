package com.noxideus.noxivision.feature.settings

/**
 * Accepts what people paste: `192.168.1.20`, `http://192.168.1.20:18790/`,
 * `ws://mac.local:18790/ws`, `192.168.1.20:18790`, `https://noxivision.example.com`. Returns the
 * bare host, the port if one was included, and whether the scheme asked for TLS (`https`, `wss`:
 * true; `http`, `ws`: false; none: null). IPv6 literals keep their colons (`[fe80::1]:18790`
 * gives host `fe80::1`, port 18790).
 */
internal object HostInput {

    data class Parsed(val host: String, val port: Int?, val secure: Boolean? = null)

    fun parse(raw: String): Parsed {
        var text = raw.trim()
        val scheme = SCHEMES.firstOrNull { text.startsWith(it, ignoreCase = true) }
        scheme?.let { text = text.substring(it.length) }
        val secure = scheme?.let { it in SECURE_SCHEMES }
        text = text.substringBefore('/').substringBefore('?').substringBefore('#')

        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close > 0) {
                val host = text.substring(1, close)
                val port = text.substring(close + 1).removePrefix(":").toIntOrNull()
                return Parsed(host, port, secure)
            }
        }
        if (text.count { it == ':' } == 1) {
            val host = text.substringBefore(':')
            val port = text.substringAfter(':').toIntOrNull()
            if (port != null) return Parsed(host, port, secure)
        }
        return Parsed(text, null, secure)
    }

    private val SCHEMES = listOf("https://", "http://", "wss://", "ws://")
    private val SECURE_SCHEMES = setOf("https://", "wss://")
}
