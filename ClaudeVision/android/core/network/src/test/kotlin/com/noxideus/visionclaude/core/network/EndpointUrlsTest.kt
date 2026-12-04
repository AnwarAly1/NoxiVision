package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.ServerEndpoint
import org.junit.Test

class EndpointUrlsTest {

    @Test
    fun `ipv4 host`() {
        val base = EndpointUrls.httpBase(ServerEndpoint("192.168.1.20", 18790, "t"))!!
        assertThat(base.toString()).isEqualTo("http://192.168.1.20:18790/")
        assertThat(EndpointUrls.webSocket(base).toString()).isEqualTo("http://192.168.1.20:18790/ws")
        assertThat(EndpointUrls.health(base).toString()).isEqualTo("http://192.168.1.20:18790/health")
    }

    @Test
    fun `hostname and surrounding spaces`() {
        val base = EndpointUrls.httpBase("  my-mac.local ", 8080)!!
        assertThat(base.toString()).isEqualTo("http://my-mac.local:8080/")
    }

    @Test
    fun `ipv6 literal gets brackets`() {
        assertThat(EndpointUrls.httpBase("fe80::1", 18790).toString()).isEqualTo("http://[fe80::1]:18790/")
    }

    @Test
    fun `invalid hosts are rejected`() {
        assertThat(EndpointUrls.httpBase("http://192.168.1.20", 18790)).isNull()
        assertThat(EndpointUrls.isValidHost("")).isFalse()
        assertThat(EndpointUrls.isValidHost("has space")).isFalse()
        assertThat(EndpointUrls.isValidHost("192.168.1.20")).isTrue()
    }

    @Test
    fun `audio path resolves against the server, as iOS builds it`() {
        val base = EndpointUrls.httpBase("192.168.1.20", 18790)!!
        assertThat(EndpointUrls.resolve(base, "/files/tts-1764859200456.mp3"))
            .isEqualTo("http://192.168.1.20:18790/files/tts-1764859200456.mp3")
    }
}
