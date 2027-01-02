package com.cinehub.exoplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaProxyUrlPolicyTest {
    @Test
    fun acceptsOnlyRootAndHlsChildTokensFromTheIpv4LoopbackProxy() {
        assertTrue(
            LocalMediaProxyUrlPolicy.isAllowed(
                "http://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef"
            )
        )
        assertTrue(
            LocalMediaProxyUrlPolicy.isAllowed(
                "http://127.0.0.1:65535/media/abcdef0123456789abcdef0123456789"
            )
        )
    }

    @Test
    fun rejectsRemoteLanAndAlternativeLoopbackHosts() {
        listOf(
            "https://cdn.example/media/0123456789abcdef0123456789abcdef",
            "http://192.168.1.10:43127/media/0123456789abcdef0123456789abcdef",
            "http://10.0.2.2:43127/media/0123456789abcdef0123456789abcdef",
            "http://localhost:43127/media/0123456789abcdef0123456789abcdef",
            "http://[::1]:43127/media/0123456789abcdef0123456789abcdef",
            "http://127.0.0.2:43127/media/0123456789abcdef0123456789abcdef"
        ).forEach { url ->
            assertFalse("URL não deveria ser aceita: $url", LocalMediaProxyUrlPolicy.isAllowed(url))
        }
    }

    @Test
    fun rejectsInvalidPortsPathsTokensAndUrlComponents() {
        listOf(
            "http://127.0.0.1/media/0123456789abcdef0123456789abcdef",
            "http://127.0.0.1:0/media/0123456789abcdef0123456789abcdef",
            "http://127.0.0.1:65536/media/0123456789abcdef0123456789abcdef",
            "http://127.0.0.1:43127/media/0123456789abcdef",
            "http://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef/child",
            "http://127.0.0.1:43127/other/0123456789abcdef0123456789abcdef",
            "http://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef?token=extra",
            "http://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef#fragment",
            "http://user@127.0.0.1:43127/media/0123456789abcdef0123456789abcdef",
            "http://127.0.0.1:43127/media/%30%31%32%33%34%35%36%37%38%39%61%62%63%64%65%66"
        ).forEach { url ->
            assertFalse("URL não deveria ser aceita: $url", LocalMediaProxyUrlPolicy.isAllowed(url))
        }
    }
}
