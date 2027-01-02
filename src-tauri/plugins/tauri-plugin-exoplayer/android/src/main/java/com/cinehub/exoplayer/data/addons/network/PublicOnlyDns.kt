package com.cinehub.exoplayer.data.addons.network

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale
import okhttp3.Dns

/**
 * Resolves each connection to public IPs only.
 *
 * OkHttp connects to the InetAddress values returned here while retaining the original URL host
 * for HTTP Host and TLS SNI. Filtering inside DNS resolution avoids the check-then-resolve gap
 * that would exist if a hostname were validated separately before the request.
 */
internal class PublicOnlyDns(
    private val delegate: Dns = Dns.SYSTEM
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (isLocalHostname(hostname)) {
            throw UnknownHostException("Local addon host is not permitted.")
        }

        val publicAddresses = delegate.lookup(hostname).filter(PublicAddressPolicy::isPublic)
        if (publicAddresses.isEmpty()) {
            throw UnknownHostException("Addon host has no permitted public address.")
        }

        return publicAddresses
    }
}

internal fun isLocalHostname(hostname: String): Boolean {
    val normalized = hostname.trimEnd('.').lowercase(Locale.ROOT)
    return normalized == "localhost" ||
        normalized.endsWith(".localhost") ||
        normalized.endsWith(".local")
}
