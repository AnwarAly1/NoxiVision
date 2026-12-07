package com.noxideus.noxivision.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ServerEndpoint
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
    fun `secure endpoint uses https, and OkHttp turns it into wss for the socket`() {
        val base = EndpointUrls.httpBase(ServerEndpoint("noxivision.example.com", 443, "t", secure = true))!!
        assertThat(base.toString()).isEqualTo("https://noxivision.example.com/")
        assertThat(base.isHttps).isTrue()
        assertThat(EndpointUrls.webSocket(base).toString()).isEqualTo("https://noxivision.example.com/ws")
        assertThat(EndpointUrls.upload(base).toString()).isEqualTo("https://noxivision.example.com/upload")
        assertThat(EndpointUrls.httpBase("noxivision.example.com", 8443, secure = true).toString())
            .isEqualTo("https://noxivision.example.com:8443/")
    }

    @Test
    fun `plain endpoint stays http unless asked`() {
        assertThat(EndpointUrls.httpBase(ServerEndpoint("192.168.1.20", 18790, "t", secure = false))!!.isHttps).isFalse()
        assertThat(EndpointUrls.httpBase("192.168.1.20", 18790)!!.isHttps).isFalse()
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
