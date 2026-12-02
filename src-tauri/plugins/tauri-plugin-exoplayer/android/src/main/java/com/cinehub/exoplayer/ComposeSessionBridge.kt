package com.cinehub.exoplayer

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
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
        val pendingSnapshots: ComposeSessionPendingSnapshots = ComposeSessionPendingSnapshots(),
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var pendingWebView: WeakReference<WebView>? = null
    @Volatile private var active: Session? = null

    fun registerWebView(webView: WebView) {
        pendingWebView = WeakReference(webView)
    }

    fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    /**
     * Reserves the session before startActivity(). JavaScript may issue its first
     * update as soon as the open command resolves, before Activity.onCreate()
     * reaches attach(); keep only the newest snapshot for each screen meanwhile.
     */
    @Synchronized
    fun beginSession(sessionId: String): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) return false
        val webView = pendingWebView?.get() ?: active?.webView?.get() ?: return false
        active = Session(sessionId, WeakReference(webView), null)
        return true
    }

    @Synchronized
    fun attach(activity: Activity, sessionId: String): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) return false
        val current = active?.takeIf { it.id == sessionId } ?: return false
        val composeActivity = activity as? CineHubComposeShellActivity ?: return false
        if (current.webView.get() == null && pendingWebView?.get() == null) return false
        current.activity = WeakReference(composeActivity)
        val queued = current.pendingSnapshots.drain()
        if (queued.isNotEmpty()) {
            mainHandler.post {
                val latest = active
                if (latest?.id == sessionId && latest.activity?.get() === composeActivity) {
                    queued.forEach { (screen, payload) ->
                        composeActivity.updateComposeSnapshot(screen, payload)
                    }
                }
            }
        }
        return true
    }

    @Synchronized
    fun updateSnapshot(sessionId: String, screen: String, payload: String): Boolean {
        val current = active?.takeIf { it.id == sessionId } ?: return false
        val activity = current.activity?.get() as? CineHubComposeShellActivity
        if (activity == null) {
            // Bounded by the existing screen allowlist: latest state wins per screen.
            current.pendingSnapshots.put(screen, payload)
            return true
        }
        mainHandler.post {
            val latest = active
            if (latest?.id == sessionId && latest.activity?.get() === activity) {
                activity.updateComposeSnapshot(screen, payload)
            }
        }
        return true
    }

    @Synchronized
    fun cancelSession(sessionId: String) {
        if (active?.id == sessionId && active?.activity?.get() == null) active = null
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
