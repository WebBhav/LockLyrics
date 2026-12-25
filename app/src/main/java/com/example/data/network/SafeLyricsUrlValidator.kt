package com.example.data.network

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Validates outbound lyrics URLs and redirect hops so the app only connects to trusted HTTPS
 * hosts and never follows redirects to HTTP, credentials-bearing URLs, non-standard ports,
 * or loopback/private/link-local addresses.
 */
object SafeLyricsUrlValidator {

    val LRC_RED_HOSTS: Set<String> = setOf("lrc.red", "www.lrc.red")
    val BINI_LYRICS_ALLOWED_HOSTS: Set<String> = setOf(
        "lyrics-api.binimum.org",
        "lrc.red",
        "www.lrc.red",
    )
    val BETTER_LYRICS_HOSTS: Set<String> = setOf("api.betterlyrics.org")

    private val ipv4LiteralRegex: Regex? by lazy {
        runCatching { Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""") }.getOrNull()
    }

    fun validateTrustedHttpsUrl(
        rawUrl: String,
        allowedHosts: Set<String>,
        baseUrl: HttpUrl? = null,
    ): HttpUrl? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null

        val parsed = if (baseUrl != null) {
            baseUrl.resolve(trimmed)
        } else {
            trimmed.toHttpUrlOrNull()
        } ?: return null

        if (parsed.scheme != "https") return null
        if (parsed.port != 443) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null

        val host = parsed.host.lowercase().trimEnd('.')
        if (host.isEmpty()) return null
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) return null
        if (host.contains(':') || ipv4LiteralRegex?.matches(host) == true) return null

        val normalizedAllowlist = allowedHosts.map { it.lowercase().trimEnd('.') }.toSet()
        if (host !in normalizedAllowlist) return null

        return parsed
    }

    fun isPublicRoutableAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return false
        }

        if (address is Inet4Address) {
            val bytes = address.address
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // 0.0.0.0/8, 10.0.0.0/8, 100.64.0.0/10 (CGNAT), 127.0.0.0/8,
            // 169.254.0.0/16, 172.16.0.0/12, 192.168.0.0/16
            if (b0 == 0 || b0 == 10 || b0 == 127) return false
            if (b0 == 100 && b1 in 64..127) return false
            if (b0 == 169 && b1 == 254) return false
            if (b0 == 172 && b1 in 16..31) return false
            if (b0 == 192 && b1 == 168) return false
        } else if (address is Inet6Address) {
            val bytes = address.address
            val first = bytes[0].toInt() and 0xFF
            // Unique local addresses fc00::/7
            if ((first and 0xFE) == 0xFC) return false
        }
        return true
    }

    /**
     * OkHttp [Dns] wrapper that blocks resolution to loopback, private, link-local, or multicast
     * IP addresses before a socket connection is opened.
     */
    fun publicOnlyDns(delegate: Dns = Dns.SYSTEM): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = delegate.lookup(hostname)
            val publicAddresses = addresses.filter(::isPublicRoutableAddress)
            if (publicAddresses.isEmpty()) {
                throw SecurityException("Blocked non-public address for host $hostname")
            }
            return publicAddresses
        }
    }

    /**
     * Executes a GET request following up to [maxRedirects] HTTPS redirects while verifying every
     * intermediate and final target URL against [allowedHosts].
     */
    fun executeWithSafeRedirects(
        client: OkHttpClient,
        initialUrl: HttpUrl,
        allowedHosts: Set<String>,
        acceptHeader: String,
        maxRedirects: Int = 3,
    ): Response {
        var currentUrl = validateTrustedHttpsUrl(initialUrl.toString(), allowedHosts)
            ?: throw SecurityException("Untrusted initial URL: ${initialUrl.host}")

        var hops = 0
        while (true) {
            val request = Request.Builder()
                .url(currentUrl)
                .header("Accept", acceptHeader)
                .get()
                .build()
            val response = client.newCall(request).execute()
            val isRedirect = response.code in listOf(301, 302, 303, 307, 308)
            if (!isRedirect) {
                return response
            }

            val location = response.header("Location")
            response.close()
            if (location.isNullOrBlank()) {
                throw IllegalStateException("Redirect missing Location header (HTTP ${response.code})")
            }
            if (hops >= maxRedirects) {
                throw IllegalStateException("Too many redirects (>$maxRedirects)")
            }
            currentUrl = validateTrustedHttpsUrl(location, allowedHosts, baseUrl = currentUrl)
                ?: throw SecurityException("Blocked unsafe redirect target")
            hops++
        }
    }
}
