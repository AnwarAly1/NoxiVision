package com.noxideus.visionclaude.core.network.health

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** PROTOCOL.md §1.6, §2.4 and the auto-detection table in §3. */
class HealthParserTest {

    @Test
    fun `channel server`() {
        val body = """{"status":"ok","mode":"channel","clients":1,"tts":true,"auth":"required"}"""
        assertThat(HealthParser.parse(body)).isEqualTo(ServerKind.Channel(clients = 1, tts = true, authRequired = true))
    }

    @Test
    fun `gateway server`() {
        val body = """{"status":"ok","uptime":123.4,"mcp":{"servers":[],"totalTools":0},"skills":{"count":0,"loaded":[]},"conversations":0}"""
        assertThat(HealthParser.parse(body)).isEqualTo(ServerKind.Gateway(123.4))
    }

    @Test
    fun `other modes and shapes are unknown`() {
        assertThat(HealthParser.parse("""{"status":"ok","mode":"something"}""")).isEqualTo(ServerKind.Unknown)
        assertThat(HealthParser.parse("""{"status":"ok"}""")).isEqualTo(ServerKind.Unknown)
        assertThat(HealthParser.parse("ok")).isEqualTo(ServerKind.Unknown)
        assertThat(HealthParser.parse("""[1,2]""")).isEqualTo(ServerKind.Unknown)
        assertThat(HealthParser.parse("""{"mode":"channel","clients":"many"}""")).isEqualTo(ServerKind.Unknown)
    }
}
