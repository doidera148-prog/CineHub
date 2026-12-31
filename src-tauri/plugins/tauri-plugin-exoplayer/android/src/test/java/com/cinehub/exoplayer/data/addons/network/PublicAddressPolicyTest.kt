package com.cinehub.exoplayer.data.addons.network

import org.junit.Assert.assertEquals
import org.junit.Test

class PublicAddressPolicyTest {
    @Test
    fun acceptsPublicIpv4AndRejectsPrivateOrSpecialPurposeRanges() {
        assertPolicy(true, ipv4(1, 1, 1, 1))
        assertPolicy(true, ipv4(8, 8, 8, 8))
        assertPolicy(false, ipv4(0, 0, 0, 0))
        assertPolicy(false, ipv4(10, 1, 2, 3))
        assertPolicy(false, ipv4(100, 64, 0, 1))
        assertPolicy(false, ipv4(100, 127, 255, 254))
        assertPolicy(false, ipv4(127, 0, 0, 1))
        assertPolicy(false, ipv4(169, 254, 1, 1))
        assertPolicy(false, ipv4(172, 16, 0, 1))
        assertPolicy(false, ipv4(172, 31, 255, 254))
        assertPolicy(false, ipv4(192, 0, 0, 1))
        assertPolicy(false, ipv4(192, 0, 2, 1))
        assertPolicy(false, ipv4(192, 88, 99, 1))
        assertPolicy(false, ipv4(192, 168, 1, 1))
        assertPolicy(false, ipv4(198, 18, 0, 1))
        assertPolicy(false, ipv4(198, 19, 255, 254))
        assertPolicy(false, ipv4(198, 51, 100, 1))
        assertPolicy(false, ipv4(203, 0, 113, 1))
        assertPolicy(false, ipv4(224, 0, 0, 1))
        assertPolicy(false, ipv4(240, 0, 0, 1))
        assertPolicy(false, ipv4(255, 255, 255, 255))
    }

    @Test
    fun acceptsGlobalIpv6AndRejectsNonGlobalOrReservedRanges() {
        assertPolicy(true, ipv6(0x2606, 0x4700, 0x4700, 0, 0, 0, 0, 0x1111))
        assertPolicy(false, ipv6(0xfc00, 0, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0xfe80, 0, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0, 0, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0xff02, 0, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0x2001, 0x0db8, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0x3fff, 0, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0x2002, 0, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0x5f00, 0, 0, 0, 0, 0, 0, 1))
    }

    @Test
    fun allowsOnlyTheExplicitlyGloballyReachableIetfExceptions() {
        assertPolicy(false, ipv6(0x2001, 0x0002, 0, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x0001, 0, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x0001, 0, 0, 0, 0, 0, 3))
        assertPolicy(false, ipv6(0x2001, 0x0001, 0, 0, 0, 0, 0, 4))
        assertPolicy(true, ipv6(0x2001, 0x0003, 0, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x0004, 0x0112, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0x2001, 0x0004, 0x0113, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x0020, 0, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x002f, 0, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x0030, 0, 0, 0, 0, 0, 1))
        assertPolicy(true, ipv6(0x2001, 0x003f, 0, 0, 0, 0, 0, 1))
        assertPolicy(false, ipv6(0x2001, 0x0040, 0, 0, 0, 0, 0, 1))
    }

    @Test
    fun mappedIpv4AddressesAreClassifiedByTheirIpv4Value() {
        assertPolicy(true, ipv6(0, 0, 0, 0, 0, 0xffff, 0x0808, 0x0808))
        assertPolicy(false, ipv6(0, 0, 0, 0, 0, 0xffff, 0x0a00, 0x0001))
    }

    @Test
    fun nat64WellKnownPrefixValidatesTheEmbeddedIpv4Address() {
        assertPolicy(true, nat64(ipv4(8, 8, 8, 8)))
        assertPolicy(false, nat64(ipv4(10, 0, 0, 1)))
        assertPolicy(false, nat64(ipv4(192, 168, 1, 1)))
    }

    @Test
    fun invalidAddressLengthsFailClosed() {
        assertPolicy(false, byteArrayOf())
        assertPolicy(false, byteArrayOf(1, 2, 3))
        assertPolicy(false, ByteArray(15))
        assertPolicy(false, ByteArray(17))
    }

    private fun assertPolicy(expected: Boolean, address: ByteArray) {
        assertEquals(expected, PublicAddressPolicy.isPublicAddressBytes(address))
    }

    private fun ipv4(a: Int, b: Int, c: Int, d: Int): ByteArray =
        byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())

    private fun ipv6(vararg segments: Int): ByteArray {
        require(segments.size == 8)
        return ByteArray(16) { index ->
            val segment = segments[index / 2]
            if (index % 2 == 0) {
                (segment ushr 8).toByte()
            } else {
                segment.toByte()
            }
        }
    }

    private fun nat64(ipv4: ByteArray): ByteArray =
        byteArrayOf(
            0x00,
            0x64,
            0xff.toByte(),
            0x9b.toByte(),
            0,
            0,
            0,
            0,
            0,
            0,
            0,
            0
        ) + ipv4
}
