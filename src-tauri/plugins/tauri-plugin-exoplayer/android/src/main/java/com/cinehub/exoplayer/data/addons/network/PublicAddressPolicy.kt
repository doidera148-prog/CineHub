package com.cinehub.exoplayer.data.addons.network

import java.net.InetAddress

/**
 * Classifies IP addresses using the same public-address policy as the Rust addon client.
 *
 * Keep this policy in parity with `cinehub_core::addon::ip_is_public`. It is deliberately
 * independent of HTTP so the networking data source can inject it into DNS resolution and
 * validate every redirect before connecting.
 */
internal object PublicAddressPolicy {
    fun isPublic(address: InetAddress): Boolean = isPublicAddressBytes(address.address)

    internal fun isPublicAddressBytes(address: ByteArray): Boolean = when (address.size) {
        4 -> isPublicIpv4(address, 0)
        16 -> isPublicIpv6(address)
        else -> false
    }

    private fun isPublicIpv4(address: ByteArray, offset: Int): Boolean {
        val a = unsigned(address[offset])
        val b = unsigned(address[offset + 1])
        val c = unsigned(address[offset + 2])

        val privateRange = a == 10 ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168)
        val loopback = a == 127
        val linkLocal = a == 169 && b == 254
        val documentation = (a == 192 && b == 0 && c == 2) ||
            (a == 198 && b == 51 && c == 100) ||
            (a == 203 && b == 0 && c == 113)
        val cgnat = a == 100 && b in 64..127
        val ietfProtocolAssignment = a == 192 && b == 0 && c == 0
        val networkTestRange = a == 198 && b in 18..19
        val deprecatedSixToFourRelay = a == 192 && b == 88 && c == 99
        val reserved = a == 0 || a >= 240
        val multicast = a in 224..239

        return !(privateRange ||
            loopback ||
            linkLocal ||
            documentation ||
            cgnat ||
            ietfProtocolAssignment ||
            networkTestRange ||
            deprecatedSixToFourRelay ||
            reserved ||
            multicast)
    }

    private fun isPublicIpv6(address: ByteArray): Boolean {
        if (isIpv4Mapped(address)) {
            return isPublicIpv4(address, 12)
        }

        if (hasNat64WellKnownPrefix(address)) {
            return isPublicIpv4(address, 12)
        }

        val first = segment(address, 0)
        val second = segment(address, 1)

        // Only IPv6 Global Unicast (2000::/3) is accepted.
        val globalUnicast = first and 0xe000 == 0x2000
        val ietfProtocolAssignment = first == 0x2001 && second < 0x0200

        // Globally reachable exceptions within 2001::/23, matching the Rust policy.
        val pcpTurnAnycast = second == 0x0001 &&
            (2..6).all { segment(address, it) == 0 } &&
            segment(address, 7) in 1..3
        val amt = second == 0x0003
        val as112 = second == 0x0004 && segment(address, 2) == 0x0112
        val orchidV2 = second in 0x0020..0x002f
        val droneRemoteId = second in 0x0030..0x003f
        val globallyReachableException = pcpTurnAnycast ||
            amt ||
            as112 ||
            orchidV2 ||
            droneRemoteId

        val documentation = (first == 0x2001 && second == 0x0db8) ||
            (first == 0x3fff && second and 0xf000 == 0)
        val sixToFour = first == 0x2002
        val srv6Sid = first == 0x5f00

        return globalUnicast &&
            !(ietfProtocolAssignment && !globallyReachableException) &&
            !documentation &&
            !sixToFour &&
            !srv6Sid
    }

    private fun isIpv4Mapped(address: ByteArray): Boolean =
        (0..9).all { address[it] == 0.toByte() } &&
            address[10] == 0xff.toByte() &&
            address[11] == 0xff.toByte()

    private fun hasNat64WellKnownPrefix(address: ByteArray): Boolean =
        address[0] == 0.toByte() &&
            address[1] == 0x64.toByte() &&
            address[2] == 0xff.toByte() &&
            address[3] == 0x9b.toByte() &&
            (4..11).all { address[it] == 0.toByte() }

    private fun segment(address: ByteArray, index: Int): Int {
        val offset = index * 2
        return (unsigned(address[offset]) shl 8) or unsigned(address[offset + 1])
    }

    private fun unsigned(value: Byte): Int = value.toInt() and 0xff
}
