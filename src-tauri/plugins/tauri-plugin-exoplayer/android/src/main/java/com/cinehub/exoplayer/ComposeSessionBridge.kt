package com.cinehub.exoplayer

import android.app.Activity
import android.webkit.WebView
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * Process-local transport for the single foreground Compose session.
 *
 * Both endpoints are weakly held. The bridge never owns an Activity/WebView
 * lifecycle and drops callbacks after detach or session replacement.
 */
internal object ComposeSessionBridge {
    private data class Session(
        val id: String,
        val webView: WeakReference<WebView>,
        var activity: WeakReference<Activity>?,
        val sequence: AtomicLong = AtomicLong(0),
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var pendingWebView: WeakReference<WebView>? = null
    @Volatile private var active: Session? = null

    fun registerWebView(webView: WebView) {
        pendingWebView = WeakReference(webView)
    }

    fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    @Synchronized
    fun attach(activity: Activity, sessionId: String): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) return false
        val webView = pendingWebView?.get() ?: active?.webView?.get() ?: return false
        val current = active
        if (current == null || current.id != sessionId) {
            active = Session(sessionId, WeakReference(webView), WeakReference(activity))
        } else {
            current.activity = WeakReference(activity)
        }
        return true
    }

    fun updateSnapshot(sessionId: String, screen: String, payload: String): Boolean {
        val current = active ?: return false
        if (current.id != sessionId) return false
        val activity = current.activity?.get() as? CineHubComposeShellActivity ?: return false
        mainHandler.post {
            val latest = active
            if (latest?.id == sessionId && latest.activity?.get() === activity) {
                activity.updateComposeSnapshot(screen, payload)
            }
        }
        return true
    }

    fun emit(sessionId: String, type: String, payload: Map<String, String> = emptyMap()): Boolean {
        val session = active ?: return false
        if (session.id != sessionId) return false
        val event = ComposeSessionEvent(
            sessionId = sessionId,
            sequence = session.sequence.incrementAndGet(),
            type = type,
            payload = payload,
        )
        val normalized = ComposeSessionEventPolicy.normalize(event) ?: return false
        val webView = session.webView.get() ?: return false
        val json = JSONObject().apply {
            put("sessionId", normalized.sessionId)
            put("sequence", normalized.sequence)
            put("type", normalized.type)
            put("payload", JSONObject(normalized.payload))
        }.toString()
        val script = "window.CineHubNative?.onEvent?.($json)"
        mainHandler.post {
            val current = active
            if (current?.id == sessionId && current.webView.get() === webView) {
                webView.evaluateJavascript(script, null)
            }
        }
        return true
    }

    @Synchronized
    fun detach(activity: Activity, sessionId: String) {
        val current = active ?: return
        if (current.id != sessionId || current.activity?.get() !== activity) return
        if (activity.isChangingConfigurations) {
            current.activity = null
        } else {
            active = null
        }
    }

    @Synchronized
    fun clearWebView(webView: WebView) {
        if (pendingWebView?.get() === webView) pendingWebView = null
        val current = active ?: return
        if (current.webView.get() === webView) active = null
    }
}
