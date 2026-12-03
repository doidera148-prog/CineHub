package com.cinehub.exoplayer

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebView
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject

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
        val pendingSnapshots: ComposeSessionPendingSnapshots = ComposeSessionPendingSnapshots()
    )

    private const val TAG = "CineHubComposeInit"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var pendingWebView: WeakReference<WebView>? = null

    @Volatile private var active: Session? = null

    fun registerWebView(webView: WebView) {
        pendingWebView = WeakReference(webView)
        Log.i(TAG, "stage=webview_registered attached=true")
    }

    fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    /**
     * Reserves the session before startActivity(). JavaScript may issue its first
     * update as soon as the open command resolves, before Activity.onCreate()
     * reaches attach(); keep only the newest snapshot for each screen meanwhile.
     */
    @Synchronized
    fun beginSession(sessionId: String): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) {
            Log.w(TAG, "stage=begin_session result=rejected reason=invalid_session_id")
            return false
        }
        val webView = pendingWebView?.get() ?: active?.webView?.get()
        if (webView == null) {
            Log.e(TAG, "stage=begin_session result=rejected reason=webview_not_registered")
            return false
        }
        active = Session(sessionId, WeakReference(webView), null)
        Log.i(TAG, "stage=begin_session result=accepted")
        return true
    }

    @Synchronized
    fun attach(activity: Activity, sessionId: String): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) {
            Log.w(TAG, "stage=attach result=rejected reason=invalid_session_id")
            return false
        }
        val current = active?.takeIf { it.id == sessionId }
        if (current == null) {
            Log.e(TAG, "stage=attach result=rejected reason=session_not_active")
            return false
        }
        val composeActivity = activity as? CineHubComposeShellActivity
        if (composeActivity == null) {
            Log.e(TAG, "stage=attach result=rejected reason=unexpected_activity")
            return false
        }
        if (current.webView.get() == null && pendingWebView?.get() == null) {
            Log.e(TAG, "stage=attach result=rejected reason=webview_reference_lost")
            return false
        }
        current.activity = WeakReference(composeActivity)
        val queued = current.pendingSnapshots.drain()
        Log.i(TAG, "stage=attach result=accepted pending_snapshots=${queued.size}")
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

    /** Activity Compose atualmente anexada; usada como host visual do player nativo. */
    @Synchronized
    fun foregroundActivity(): CineHubComposeShellActivity? =
        (active?.activity?.get() as? CineHubComposeShellActivity)
            ?.takeUnless { it.isFinishing || it.isDestroyed }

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
            payload = payload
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
        // A non-finishing Activity can be recreated by Android (configuration
        // change or process-level UI restoration). Keep the process-local session
        // and its bounded latest snapshots so the replacement Activity can attach.
        // A deliberate finish still invalidates the session; the WebView is the
        // owner of the runtime and clearWebView() remains the final cleanup point.
        if (activity.isChangingConfigurations || !activity.isFinishing) {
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
