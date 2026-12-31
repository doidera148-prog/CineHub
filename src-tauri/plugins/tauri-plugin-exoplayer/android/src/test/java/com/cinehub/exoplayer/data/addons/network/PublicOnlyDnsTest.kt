package com.cinehub.exoplayer.data.addons.network

import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicOnlyDnsTest {
    @Test
    fun returnsOnlyPublicAddressesFromMixedDnsAnswers() {
        val publicIpv4 = address(1, 1, 1, 1)
        val privateIpv4 = address(10, 0, 0, 8)
        val publicIpv6 = InetAddress.getByAddress(
            byteArrayOf(
                0x26, 0x06, 0x47, 0x00, 0x47, 0x00, 0, 0,
                0, 0, 0, 0, 0, 0, 0x11, 0x11
            )
        )
        val dns = PublicOnlyDns(StaticDns(listOf(privateIpv4, publicIpv4, publicIpv6)))

        assertEquals(listOf(publicIpv4, publicIpv6), dns.lookup("addon.example"))
    }

    @Test
    fun rejectsHostnameWhenEveryResolvedAddressIsPrivate() {
        val dns = PublicOnlyDns(StaticDns(listOf(address(192, 168, 1, 10))))

        assertThrows(UnknownHostException::class.java) {
            dns.lookup("addon.example")
        }
    }

    @Test
    fun rejectsLocalHostnamesWithoutCallingSystemDns() {
        val delegate = StaticDns(listOf(address(1, 1, 1, 1)))
        val dns = PublicOnlyDns(delegate)

        listOf("localhost", "router.local", "service.localhost", "localhost.").forEach { host ->
            assertThrows(UnknownHostException::class.java) {
                dns.lookup(host)
            }
        }

        assertEquals(0, delegate.calls)
    }

    @Test
    fun failsClosedWhenDnsReturnsNoAddresses() {
        val dns = PublicOnlyDns(StaticDns(emptyList()))

        assertThrows(UnknownHostException::class.java) {
            dns.lookup("addon.example")
        }
    }

    private fun address(a: Int, b: Int, c: Int, d: Int): InetAddress =
        InetAddress.getByAddress(
            byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())
        )

    private class StaticDns(
        private val addresses: List<InetAddress>
    ) : Dns {
        var calls: Int = 0
            private set

        override fun lookup(hostname: String): List<InetAddress> {
            calls += 1
            return addresses
        }
    }
}
