package com.noxideus.noxivision.feature.settings

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HostInputTest {

    @Test
    fun `plain hosts are kept`() {
        assertThat(HostInput.parse(" 192.168.1.20 ")).isEqualTo(HostInput.Parsed("192.168.1.20", null))
        assertThat(HostInput.parse("my-mac.local")).isEqualTo(HostInput.Parsed("my-mac.local", null))
    }

    @Test
    fun `pasted URLs give host, port and whether the scheme is secure`() {
        assertThat(HostInput.parse("http://192.168.1.20:18790/")).isEqualTo(HostInput.Parsed("192.168.1.20", 18790, secure = false))
        assertThat(HostInput.parse("ws://mac.local:18791/ws?token=abc")).isEqualTo(HostInput.Parsed("mac.local", 18791, secure = false))
        assertThat(HostInput.parse("HTTPS://mac.local")).isEqualTo(HostInput.Parsed("mac.local", null, secure = true))
        assertThat(HostInput.parse("https://noxivision.example.com/health"))
            .isEqualTo(HostInput.Parsed("noxivision.example.com", null, secure = true))
        assertThat(HostInput.parse("wss://noxivision.example.com:8443/ws")).isEqualTo(HostInput.Parsed("noxivision.example.com", 8443, secure = true))
    }

    @Test
    fun `no scheme says nothing about https`() {
        assertThat(HostInput.parse("noxivision.example.com").secure).isNull()
        assertThat(HostInput.parse("192.168.1.20:18790").secure).isNull()
    }

    @Test
    fun `host and port typed together`() {
        assertThat(HostInput.parse("192.168.1.20:18790")).isEqualTo(HostInput.Parsed("192.168.1.20", 18790))
    }

    @Test
    fun `ipv6 literals`() {
        assertThat(HostInput.parse("[fe80::1]:18790")).isEqualTo(HostInput.Parsed("fe80::1", 18790))
        assertThat(HostInput.parse("fe80::1")).isEqualTo(HostInput.Parsed("fe80::1", null))
    }
}
