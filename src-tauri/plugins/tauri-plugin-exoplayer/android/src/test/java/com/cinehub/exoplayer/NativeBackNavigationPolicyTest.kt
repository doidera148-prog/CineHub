package com.cinehub.exoplayer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeBackNavigationPolicyTest {
    @Test
    fun webViewConsumesBackOnlyWhenItReturnsOne() {
        assertTrue(NativeBackNavigationPolicy.isHandledByWebView("1"))
    }

    @Test
    fun androidFinishesActivityWhenWebViewDoesNotConsumeBack() {
        listOf(null, "0", "", "true", "null", " 1 ").forEach { result ->
            assertFalse(
                "Resultado inesperado do WebView: $result",
                NativeBackNavigationPolicy.isHandledByWebView(result),
            )
            assertTrue(
                "A Activity deve encerrar sem retornar ao histórico do WebView: $result",
                NativeBackNavigationPolicy.shouldFinishActivity(result),
            )
        }
    }
}
