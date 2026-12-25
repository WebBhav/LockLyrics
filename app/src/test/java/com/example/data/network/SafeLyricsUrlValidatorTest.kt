package com.example.data.network

import java.net.InetAddress
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeLyricsUrlValidatorTest {

    @Test
    fun `allows trusted https hosts and relative paths resolved against trusted base`() {
        val absolute = SafeLyricsUrlValidator.validateTrustedHttpsUrl(
            "https://lrc.red/s/USQX91300809.ttml",
            SafeLyricsUrlValidator.BINI_LYRICS_ALLOWED_HOSTS,
        )
        assertNotNull(absolute)

        val relative = SafeLyricsUrlValidator.validateTrustedHttpsUrl(
            "/s/USQX91300809.ttml",
            SafeLyricsUrlValidator.BINI_LYRICS_ALLOWED_HOSTS,
            baseUrl = "https://lrc.red/api/v1".toHttpUrl(),
        )
        assertEqualsUrl("https://lrc.red/s/USQX91300809.ttml", relative?.toString())
    }

    @Test
    fun `blocks http, credentials, non-443 ports, IP literals, localhost, and untrusted hosts`() {
        val hosts = SafeLyricsUrlValidator.BINI_LYRICS_ALLOWED_HOSTS
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("http://lrc.red/s/USQX91300809.ttml", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://user:pass@lrc.red/s/a.ttml", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://lrc.red:8443/s/a.ttml", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://127.0.0.1/s/a.ttml", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://169.254.169.254/latest/meta-data", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://localhost/s/a.ttml", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://evil.example.com/s/a.ttml", hosts))
        assertNull(SafeLyricsUrlValidator.validateTrustedHttpsUrl("https://lrc.red.evil.com/s/a.ttml", hosts))
    }

    @Test
    fun `blocks loopback, private, CGNAT, and link-local addresses`() {
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("127.0.0.1")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("10.0.0.1")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("172.16.0.1")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("192.168.1.10")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("169.254.169.254")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("100.64.0.1")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("::1")))
        assertFalse(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("fc00::1")))
        assertTrue(SafeLyricsUrlValidator.isPublicRoutableAddress(InetAddress.getByName("1.1.1.1")))
    }

    private fun assertEqualsUrl(expected: String, actual: String?) {
        assertTrue("Expected $expected but got $actual", expected == actual)
    }
}
