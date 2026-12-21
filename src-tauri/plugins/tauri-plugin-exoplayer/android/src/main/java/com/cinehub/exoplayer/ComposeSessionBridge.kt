package com.cinehub.exoplayer

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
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
internal data class ComposeHomeUiState(
    val selectedCategory: String = "movie",
    val featuredIndex: Int = 0,
    val lastFocusedCategoryIndex: Int = 0,
    val lastFocusedHomeTarget: String = "featured",
    val focusedCatalogItemKey: String? = null
)

internal object ComposeSessionBridge {
    private data class Session(
        val id: String,
        var webView: WeakReference<WebView>,
        var activity: WeakReference<Activity>?,
        val applicationContext: Context,
        var isResumed: Boolean = false,
        var activityRestartRequired: Boolean = false,
        var activityRecoveryLaunchPending: Boolean = false,
        var runtimeWebViewReplaced: Boolean = false,
        var homeUiState: ComposeHomeUiState = ComposeHomeUiState(),
        val sequence: AtomicLong = AtomicLong(0),
        val pendingSnapshots: ComposeSessionPendingSnapshots = ComposeSessionPendingSnapshots()
    )

    private const val TAG = "CineHubComposeInit"
    internal const val HOME_UI_STATE_PREFERENCES = "cinehub_compose_home_ui_state_v1"
    internal const val HOME_UI_STATE_KEY = "state"
    const val INITIAL_SNAPSHOT_REVISION = 1L

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var pendingWebView: WeakReference<WebView>? = null

    @Volatile private var active: Session? = null

    @Synchronized
    fun registerWebView(webView: WebView) {
        pendingWebView = WeakReference(webView)
        // A Tauri WebView can be recreated while the Compose Activity survives.
        // Rebind the existing session instead of leaving emit() pointed at the old view.
        active?.let { current ->
            if (current.webView.get() !== webView) {
                current.runtimeWebViewReplaced = true
            }
            current.webView = WeakReference(webView)
            // Keep the runtime surface hidden throughout Activity detach/reattach gaps.
            // A replacement WebView must never expose the HTML boot screen behind Compose.
            hideRuntimeWebView(webView)
        }
        Log.i(TAG, "stage=webview_registered attached=true")
    }

    data class RecoveryState(
        val sessionId: String,
        val revision: Long,
        val screen: String,
        val payload: String,
        val activityRestartRequired: Boolean
    )

    fun newSessionId(): String = UUID.randomUUID().toString().replace("-", "")

    @Synchronized
    fun recoveryState(): RecoveryState? {
        val current = active ?: return null
        val attachedActivity = current.activity?.get()
        if (
            current.runtimeWebViewReplaced &&
            attachedActivity != null &&
            !attachedActivity.isChangingConfigurations &&
            (attachedActivity.isFinishing || attachedActivity.isDestroyed)
        ) {
            // The new Tauri runtime can arrive before the old Compose Activity's onDestroy().
            // Detach its identity now so the stale destroy callback cannot clear the session.
            current.activity = null
            current.isResumed = false
            current.activityRestartRequired = true
            current.activityRecoveryLaunchPending = false
            current.runtimeWebViewReplaced = false
            Log.w(
                TAG,
                "stage=session_recovery result=required " +
                    "reason=runtime_replaced_while_activity_finishing"
            )
        }
        // Keep the cached session recoverable while Android replaces the host Activity/WebView.
        // A new Tauri Activity rebinds its WebView through ExoPlayerPlugin.onResume().
        val snapshot = current.pendingSnapshots.current()
        return RecoveryState(
            sessionId = current.id,
            revision = snapshot?.revision ?: 0,
            screen = snapshot?.screen ?: "home",
            payload = snapshot?.payload.orEmpty(),
            activityRestartRequired = current.activityRestartRequired
        )
    }

    /**
     * Reserves the session before startActivity(). Duplicate opens must not replace
     * a reserved, attached, or configuration-change-detached session.
     */
    @Synchronized
    fun beginSession(sessionId: String, initialHomePayload: String): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))) {
            Log.w(TAG, "stage=begin_session result=rejected reason=invalid_session_id")
            return false
        }
        if (initialHomePayload.isBlank()) {
            Log.w(TAG, "stage=begin_session result=rejected reason=empty_initial_snapshot")
            return false
        }
        val existing = active
        if (existing != null) {
            if (existing.id == sessionId) return true
            val existingActivity = existing.activity?.get()
            if (
                existingActivity == null ||
                !existingActivity.isFinishing && !existingActivity.isDestroyed
            ) {
                Log.w(TAG, "stage=begin_session result=rejected reason=session_already_active")
                return false
            }
            active = null
        }
        val webView = pendingWebView?.get()
        if (webView == null) {
            Log.e(TAG, "stage=begin_session result=rejected reason=webview_not_registered")
            return false
        }
        val session = Session(
            id = sessionId,
            webView = WeakReference(webView),
            activity = null,
            applicationContext = webView.context.applicationContext,
            homeUiState = loadHomeUiState(webView.context.applicationContext)
        )
        if (!session.pendingSnapshots.put(INITIAL_SNAPSHOT_REVISION, "home", initialHomePayload)) {
            Log.e(TAG, "stage=begin_session result=rejected reason=initial_snapshot_seed_failed")
            return false
        }
        active = session
        Log.i(TAG, "stage=begin_session result=accepted initial_snapshot=stored")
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
        val registeredWebView = pendingWebView?.get()
        if (registeredWebView != null) {
            current.webView = WeakReference(registeredWebView)
        } else if (current.webView.get() == null) {
            Log.e(TAG, "stage=attach result=rejected reason=webview_reference_lost")
            return false
        }
        val initialSnapshot = current.pendingSnapshots.current()
        if (initialSnapshot == null) {
            active = null
            Log.e(TAG, "stage=attach result=rejected reason=initial_snapshot_missing")
            return false
        }
        if (
            !composeActivity.updateComposeSnapshot(
                initialSnapshot.screen,
                initialSnapshot.payload
            )
        ) {
            // Do not keep a poisoned session recoverable after rejecting its initial payload.
            active = null
            Log.e(TAG, "stage=attach result=rejected reason=initial_snapshot_invalid")
            return false
        }
        // onCreate() runs on the main thread, so the Activity has its initial state
        // before setContent() and does not need a large payload in its launch Intent.
        current.activity = WeakReference(composeActivity)
        current.isResumed = false
        current.activityRestartRequired = false
        current.activityRecoveryLaunchPending = false
        current.runtimeWebViewReplaced = false
        // Tauri's WebView remains mounted as the data/JavaScript runtime, but must
        // never draw a second UI underneath the full-screen native Compose shell.
        hideRuntimeWebView(current.webView.get())
        Log.i(
            TAG,
            "stage=attach result=accepted revision=${initialSnapshot.revision} " +
                "screen=${initialSnapshot.screen}"
        )
        return true
    }

    @Synchronized
    fun homeUiState(sessionId: String): ComposeHomeUiState =
        active?.takeIf { it.id == sessionId }?.homeUiState ?: ComposeHomeUiState()

    @Synchronized
    fun updateHomeUiState(sessionId: String, state: ComposeHomeUiState) {
        val current = active?.takeIf { it.id == sessionId } ?: return
        val normalized = normalizeHomeUiState(state)
        if (current.homeUiState == normalized) return
        current.homeUiState = normalized
        // Keep only compact navigation/focus metadata on-device; catalog payloads,
        // playback URLs, tokens and viewing progress remain owned by their existing stores.
        current.applicationContext.getSharedPreferences(
            HOME_UI_STATE_PREFERENCES,
            Context.MODE_PRIVATE
        ).edit().putString(HOME_UI_STATE_KEY, serializeHomeUiState(normalized)).apply()
    }

    private fun normalizeHomeUiState(state: ComposeHomeUiState): ComposeHomeUiState =
        state.copy(
            selectedCategory = state.selectedCategory.takeIf {
                it in setOf("movie", "series", "anime")
            } ?: "movie",
            featuredIndex = state.featuredIndex.coerceIn(0, 4),
            lastFocusedCategoryIndex = state.lastFocusedCategoryIndex.coerceIn(0, 2),
            lastFocusedHomeTarget = state.lastFocusedHomeTarget.takeIf {
                it in setOf("featured", "category", "catalog")
            } ?: "featured",
            focusedCatalogItemKey = state.focusedCatalogItemKey
                ?.takeIf { it.isNotBlank() && it.length <= 512 }
        )

    private fun loadHomeUiState(context: Context): ComposeHomeUiState {
        val preferences = context.getSharedPreferences(
            HOME_UI_STATE_PREFERENCES,
            Context.MODE_PRIVATE
        )
        val raw = try {
            preferences.getString(HOME_UI_STATE_KEY, null)
        } catch (_: ClassCastException) {
            clearInvalidHomeUiState(preferences)
            return ComposeHomeUiState()
        } ?: return ComposeHomeUiState()
        if (raw.length > 2_048) {
            clearInvalidHomeUiState(preferences)
            return ComposeHomeUiState()
        }
        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            clearInvalidHomeUiState(preferences)
            return ComposeHomeUiState()
        }
        return normalizeHomeUiState(
            ComposeHomeUiState(
                selectedCategory = json.optString("selectedCategory", "movie"),
                featuredIndex = json.optInt("featuredIndex", 0),
                lastFocusedCategoryIndex = json.optInt("lastFocusedCategoryIndex", 0),
                lastFocusedHomeTarget = json.optString("lastFocusedHomeTarget", "featured"),
                focusedCatalogItemKey = json.optString("focusedCatalogItemKey")
                    .takeIf { it.isNotBlank() && it != "null" }
            )
        )
    }

    private fun clearInvalidHomeUiState(preferences: android.content.SharedPreferences) {
        preferences.edit().remove(HOME_UI_STATE_KEY).apply()
    }

    private fun serializeHomeUiState(state: ComposeHomeUiState): String =
        JSONObject().apply {
            put("selectedCategory", state.selectedCategory)
            put("featuredIndex", state.featuredIndex)
            put("lastFocusedCategoryIndex", state.lastFocusedCategoryIndex)
            put("lastFocusedHomeTarget", state.lastFocusedHomeTarget)
            put("focusedCatalogItemKey", state.focusedCatalogItemKey)
        }.toString()

    @Synchronized
    fun updateSnapshot(
        sessionId: String,
        revision: Long,
        screen: String,
        payload: String
    ): Boolean {
        val current = active?.takeIf { it.id == sessionId } ?: return false
        // Ignore stale completions before parsing; asynchronous frontend work must
        // never roll the session back or spend CPU parsing an obsolete payload.
        val stored = current.pendingSnapshots.current()
        if (stored != null && revision <= stored.revision) return true

        // Validation and cache replacement are atomic: invalid payloads cannot
        // advance the revision or poison process-local recovery.
        val snapshot = current.pendingSnapshots.putIfValid(revision, screen, payload) {
            parseComposeSessionSnapshot(screen, payload)
        }
        if (snapshot == null) {
            Log.w(TAG, "stage=snapshot_update result=rejected reason=invalid_snapshot")
            return false
        }

        val activity = current.activity?.get() as? CineHubComposeShellActivity ?: return true
        mainHandler.post {
            val latest = active
            if (latest?.id == sessionId && latest.activity?.get() === activity) {
                activity.updateComposeSnapshot(snapshot)
            }
        }
        return true
    }

    /** Atualiza o estado foreground somente para a Activity dona da sessão ativa. */
    @Synchronized
    fun setActivityResumed(activity: Activity, sessionId: String, isResumed: Boolean) {
        val current = active?.takeIf { it.id == sessionId } ?: return
        if (current.activity?.get() !== activity) return
        current.isResumed = isResumed
    }

    /** Activity Compose atualmente retomada; usada como host visual do player nativo. */
    @Synchronized
    fun foregroundActivity(): CineHubComposeShellActivity? {
        val current = active ?: return null
        val activity = current.activity?.get() as? CineHubComposeShellActivity ?: return null
        return activity.takeIf {
            ComposePlatformHooks.isForegroundEligible(
                isResumed = current.isResumed,
                isFinishing = it.isFinishing,
                isDestroyed = it.isDestroyed
            )
        }
    }

    /**
     * Claims one Activity relaunch after an unexpected non-configuration destroy.
     * Configuration changes are recreated by Android and never use this path.
     */
    @Synchronized
    fun claimRecoveryActivityLaunch(sessionId: String): Boolean {
        val current = active?.takeIf { it.id == sessionId } ?: return false
        if (!current.activityRestartRequired || current.activityRecoveryLaunchPending) {
            return false
        }
        current.activityRecoveryLaunchPending = true
        return true
    }

    @Synchronized
    fun releaseRecoveryActivityLaunch(sessionId: String) {
        val current = active?.takeIf { it.id == sessionId } ?: return
        current.activityRecoveryLaunchPending = false
    }

    @Synchronized
    fun cancelSession(sessionId: String) {
        if (active?.id == sessionId && active?.activity?.get() == null) active = null
    }

    @Synchronized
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

    /** Sends bounded timing/state to the active WebView; media URLs and tokens are excluded. */
    @Synchronized
    fun emitPlayerProgress(
        sessionId: String,
        playbackId: String,
        positionMs: Long,
        durationMs: Long,
        paused: Boolean,
        ended: Boolean
    ): Boolean {
        if (!sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}")) ||
            !playbackId.matches(Regex("[A-Za-z0-9_-]{16,64}")) ||
            positionMs < 0L || durationMs < 0L
        ) {
            return false
        }
        val current = active?.takeIf { it.id == sessionId } ?: return false
        val webView = current.webView.get() ?: return false
        val json = JSONObject().apply {
            put("sessionId", sessionId)
            put("playbackId", playbackId)
            put("positionMs", positionMs)
            put("durationMs", durationMs)
            put("paused", paused)
            put("ended", ended)
        }.toString()
        val script = "window.CineHubNative?.onPlayerProgress?.($json)"
        mainHandler.post {
            if (active === current && current.webView.get() === webView) {
                webView.evaluateJavascript(script, null)
            }
        }
        return true
    }

    @Synchronized
    fun detach(activity: Activity, sessionId: String) {
        val current = active ?: return
        if (current.id != sessionId || current.activity?.get() !== activity) return
        // Android owns configuration-change recreation; do not launch a duplicate Activity.
        if (activity.isChangingConfigurations) {
            current.activity = null
            current.activityRestartRequired = false
            current.activityRecoveryLaunchPending = false
        } else if (activity.isFinishing) {
            active = null
        } else {
            // An unexpected destroy leaves the process-local session recoverable, but
            // the next JS bridge open must recreate the missing native presentation.
            current.activity = null
            current.activityRestartRequired = true
            current.activityRecoveryLaunchPending = false
        }
    }

    private fun hideRuntimeWebView(webView: WebView?) {
        webView ?: return
        val hide = Runnable {
            val current = active
            if (current?.webView?.get() === webView) {
                webView.visibility = View.INVISIBLE
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            hide.run()
        } else {
            mainHandler.post(hide)
        }
    }

    /**
     * Drops references to a destroyed runtime WebView without discarding its Compose session.
     * The latest snapshot remains available for the replacement Tauri Activity to recover.
     */
    @Synchronized
    fun unregisterWebView(webView: WebView) {
        if (pendingWebView?.get() === webView) pendingWebView = null
        val current = active ?: return
        if (current.webView.get() === webView) {
            current.webView = WeakReference(null)
            Log.i(TAG, "stage=webview_unregistered session_preserved=true")
        }
    }

    @Synchronized
    fun clearWebView(webView: WebView) {
        if (pendingWebView?.get() === webView) pendingWebView = null
        val current = active ?: return
        if (current.webView.get() === webView) active = null
    }
}
