package com.cinehub.exoplayer

import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Color
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResult
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.tauri.annotation.ActivityCallback
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.PluginManager
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import java.io.File
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import org.json.JSONArray

@InvokeArg
class PlayArgs {
    lateinit var url: String
    var startMs: Long = 0
    var progressSessionId: String? = null

    /** Lista JSON de legendas VTT em base64, com idioma, rótulo e preferência inicial. */
    var subtitles: String? = null
    var subtitlesDisabled: Boolean = false
    var audioLanguage: String? = null
    var subtitleLanguage: String? = null

    /** Rótulo do próximo episódio, quando houver, para oferecer reprodução automática ao terminar. */
    var nextEpisodeLabel: String? = null

    /** Trechos para pular, como JSON: [{"type":"intro","start":5,"end":90}, ...] (opcional). */
    var segments: String? = null
}

internal object TrackLanguagePreference {
    fun normalize(value: String?): String? {
        val raw = value?.trim()?.lowercase()?.replace('_', '-') ?: return null
        if (raw.isBlank() || raw == "und" || raw == "unknown") return null
        val token = raw.substringBefore('-').substringBefore(' ')
        return when (token) {
            "por", "pt", "portuguese", "português" -> "pt"
            "eng", "en", "english" -> "en"
            "spa", "es", "spanish" -> "es"
            "fre", "fra", "fr", "french" -> "fr"
            "ger", "deu", "de", "german" -> "de"
            "ita", "it" -> "it"
            "jpn", "ja" -> "ja"
            "zho", "chi", "zh" -> "zh"
            "kor", "ko" -> "ko"
            "rus", "ru" -> "ru"
            else -> token.takeIf { it.matches(Regex("[a-z]{2,3}")) }
        }
    }
}

/** Classificação conservadora: Android anterior à API 29 não expõe o indicador confiável. */
internal object DecoderTypePolicy {
    const val HARDWARE = "hardware"
    const val SOFTWARE = "software"
    const val UNKNOWN = "desconhecido"

    fun classify(apiLevel: Int, isHardwareAccelerated: Boolean?, isSoftwareOnly: Boolean?): String {
        if (apiLevel < 29) return UNKNOWN
        return when {
            isHardwareAccelerated == true && isSoftwareOnly != true -> HARDWARE
            isSoftwareOnly == true && isHardwareAccelerated != true -> SOFTWARE
            else -> UNKNOWN
        }
    }
}

/**
 * Media3 allocator target, not a hard cap for total process RAM (codec, surface and OS memory
 * are separate). Keep one active player within a smaller, explicit buffering budget.
 */
internal data class PlayerBufferConfig(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int
)

internal object PlayerBufferPolicy {
    const val LOW_RAM_TARGET_BYTES = 32 * 1024 * 1024
    const val NORMAL_TARGET_BYTES = 64 * 1024 * 1024

    fun forDevice(isLowRamDevice: Boolean): PlayerBufferConfig = if (isLowRamDevice) {
        PlayerBufferConfig(10_000, 20_000, 1_000, 2_500, LOW_RAM_TARGET_BYTES)
    } else {
        PlayerBufferConfig(15_000, 30_000, 1_000, 2_500, NORMAL_TARGET_BYTES)
    }
}

/** Validação isolada para permitir testes unitários sem iniciar a Activity/player. */
internal object ExoPlayerUrlValidator {
    fun isPlayableUrl(raw: String): Boolean = try {
        // java.net.URI funciona em testes JVM locais; android.net.Uri é um stub
        // nesses testes e retorna valores nulos fora de um dispositivo Android.
        val uri = java.net.URI(raw.trim())
        (
            uri.scheme.equals("http", ignoreCase = true) ||
                uri.scheme.equals("https", ignoreCase = true)
            ) &&
            !uri.host.isNullOrBlank()
    } catch (_: Exception) {
        false
    }
}

/** Mantém os seletores externos acessíveis enquanto recebem foco pelo D-pad. */
internal object PlayerControllerFocusPolicy {
    const val AUTO_HIDE_TIMEOUT_MS = 6_000

    enum class FocusNode { PLAY_PAUSE, PROGRESS, AUDIO, SUBTITLES, SKIP, NEXT_EPISODE, NEXT_CANCEL }
    enum class FocusDirection { UP, DOWN, LEFT, RIGHT }

    fun timeoutMs(overlayControlHasFocus: Boolean): Int =
        if (overlayControlHasFocus) 0 else AUTO_HIDE_TIMEOUT_MS

    /** Move focus before hiding the audio selector after a dynamic track update. */
    fun fallbackAfterAudioSelectorHidden(audioSelectorHasFocus: Boolean): FocusNode? =
        if (audioSelectorHasFocus) FocusNode.SUBTITLES else null

    /** Caminho previsível do D-pad entre reprodução, progresso e controles sobrepostos. */
    fun nextFocusTarget(
        current: FocusNode,
        direction: FocusDirection,
        hasAudioSelector: Boolean,
        hasSkipButton: Boolean = false,
        hasNextEpisode: Boolean = false
    ): FocusNode? = when (current) {
        FocusNode.PLAY_PAUSE -> when (direction) {
            FocusDirection.UP -> if (hasAudioSelector) FocusNode.AUDIO else FocusNode.SUBTITLES
            FocusDirection.DOWN -> FocusNode.PROGRESS
            FocusDirection.LEFT, FocusDirection.RIGHT -> null
        }
        FocusNode.PROGRESS -> when (direction) {
            FocusDirection.UP -> FocusNode.SUBTITLES
            FocusDirection.DOWN -> FocusNode.PLAY_PAUSE
            FocusDirection.LEFT, FocusDirection.RIGHT -> null
        }
        FocusNode.AUDIO -> when (direction) {
            FocusDirection.UP -> null
            FocusDirection.DOWN -> FocusNode.SUBTITLES
            FocusDirection.LEFT -> when {
                hasNextEpisode -> FocusNode.NEXT_EPISODE
                hasSkipButton -> FocusNode.SKIP
                else -> FocusNode.PLAY_PAUSE
            }
            FocusDirection.RIGHT -> null
        }
        FocusNode.SUBTITLES -> when (direction) {
            FocusDirection.UP -> if (hasAudioSelector) FocusNode.AUDIO else FocusNode.PLAY_PAUSE
            FocusDirection.DOWN -> FocusNode.PROGRESS
            FocusDirection.LEFT -> when {
                hasNextEpisode -> FocusNode.NEXT_EPISODE
                hasSkipButton -> FocusNode.SKIP
                else -> FocusNode.PLAY_PAUSE
            }
            FocusDirection.RIGHT -> null
        }
        FocusNode.SKIP -> when (direction) {
            FocusDirection.UP, FocusDirection.LEFT -> null
            FocusDirection.DOWN -> FocusNode.PLAY_PAUSE
            FocusDirection.RIGHT -> when {
                hasNextEpisode -> FocusNode.NEXT_EPISODE
                hasAudioSelector -> FocusNode.AUDIO
                else -> FocusNode.SUBTITLES
            }
        }
        FocusNode.NEXT_EPISODE -> when (direction) {
            FocusDirection.UP -> FocusNode.SUBTITLES
            FocusDirection.DOWN -> FocusNode.PLAY_PAUSE
            FocusDirection.LEFT -> if (hasSkipButton) FocusNode.SKIP else null
            FocusDirection.RIGHT -> FocusNode.NEXT_CANCEL
        }
        FocusNode.NEXT_CANCEL -> when (direction) {
            FocusDirection.UP -> FocusNode.SUBTITLES
            FocusDirection.DOWN -> FocusNode.PLAY_PAUSE
            FocusDirection.LEFT -> FocusNode.NEXT_EPISODE
            FocusDirection.RIGHT -> if (hasAudioSelector) FocusNode.AUDIO else FocusNode.SUBTITLES
        }
    }
}

/** Regras puras do temporizador de reprodução automática do próximo episódio. */
internal object NextEpisodeAutoPlayPolicy {
    const val COUNTDOWN_SECONDS = 10

    fun hasNextEpisode(label: String?): Boolean = !label.isNullOrBlank()

    fun shouldStart(hasNextEpisode: Boolean, cancelled: Boolean, secondsRemaining: Int): Boolean =
        hasNextEpisode && !cancelled && secondsRemaining <= 0

    fun shouldDismissCountdownOnBack(panelVisible: Boolean, countdownActive: Boolean): Boolean =
        panelVisible && countdownActive

    fun shouldShowCompletionExit(playbackEnded: Boolean, hasNextEpisode: Boolean): Boolean =
        playbackEnded && !hasNextEpisode
}

/** Trecho a pular (abertura, recapitulação, créditos), em segundos. */
private data class Skip(val kind: String, val start: Double, val end: Double) {
    val label: String
        get() = when (kind) {
            "intro" -> "Pular abertura"
            "recap" -> "Pular recapitulação"
            "preview" -> "Pular prévia"
            "credits" -> "Pular créditos"
            else -> "Pular"
        }
}

/**
 * Coloca a janela nativa do player em modo imersivo e edge-to-edge.
 * Os insets do sistema não devem reservar uma faixa lateral em paisagem;
 * o vídeo continua usando RESIZE_MODE_FIT para preservar sua proporção.
 */
internal object PlayerFullscreenWindowPolicy {
    fun apply(window: Window) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@InvokeArg
class ComposeSessionOpenArgs {
    var payload: String = ""
}

@InvokeArg
class ComposeSessionUpdateArgs {
    lateinit var sessionId: String
    lateinit var screen: String
    var revision: Long = 0
    var payload: String = ""
}

@InvokeArg
class ComposeDetailArgs {
    var payload: String = ""
}

@InvokeArg
class ComposeStreamsArgs {
    var payload: String = ""
}

@InvokeArg
class ComposeSearchResultsArgs {
    var payload: String = ""
}

@InvokeArg
class ComposeLibraryArgs {
    var payload: String = ""
}

@InvokeArg
class ComposeAddonsArgs {
    var payload: String = ""
}

@InvokeArg
class ComposeSettingsArgs {
    var payload: String = ""
}

internal enum class ComposeRecoveryLaunchResult {
    NOT_REQUIRED,
    ALREADY_PENDING,
    STARTED,
    FAILED
}

/** Centraliza a criação do Intent e a reivindicação/release do relançamento da Activity. */
internal object ComposeRecoveryActivityLauncher {
    fun launch(
        context: Context,
        recovery: ComposeSessionBridge.RecoveryState,
        traceId: String,
        startActivity: (Intent) -> Unit
    ): ComposeRecoveryLaunchResult {
        if (!recovery.activityRestartRequired) {
            return ComposeRecoveryLaunchResult.NOT_REQUIRED
        }
        if (!ComposeSessionBridge.claimRecoveryActivityLaunch(recovery.sessionId)) {
            return ComposeRecoveryLaunchResult.ALREADY_PENDING
        }

        val intent = Intent(context, CineHubComposeShellActivity::class.java)
            .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, recovery.sessionId)
            .putExtra(CineHubComposeShellActivity.EXTRA_DIAGNOSTIC_TRACE_ID, traceId)
        return try {
            startActivity(intent)
            Log.i(
                "CineHubComposeInit",
                "stage=session_relaunch result=started revision=${recovery.revision}"
            )
            ComposeRecoveryLaunchResult.STARTED
        } catch (error: Exception) {
            ComposeSessionBridge.releaseRecoveryActivityLaunch(recovery.sessionId)
            Log.e(
                "CineHubComposeInit",
                "stage=session_relaunch result=failed error_type=${error.javaClass.simpleName}"
            )
            ComposeRecoveryLaunchResult.FAILED
        }
    }
}

/** Player Android/Google TV em tela cheia, com controles Media3 acessíveis por toque e D-pad. */
@TauriPlugin
class ExoPlayerPlugin(activity: Activity) : Plugin(activity) {
    private companion object {
        const val COMPOSE_INIT_TAG = "CineHubComposeInit"
    }

    private val hostActivityClassName = activity.javaClass.name

    @Volatile
    private var hostActivityReference: WeakReference<Activity>? = WeakReference(activity)

    @Volatile
    private var diagnosticWebViewReference: WeakReference<WebView>? = null

    @Volatile
    private var nativeBackCallback: OnBackPressedCallback? = null

    @Volatile
    private var runtimeLifecycleCallbacks: Application.ActivityLifecycleCallbacks? = null

    // Weak keys/values let API 28's post-destroy fallback still find the WebView belonging
    // to the Activity being destroyed, even if a replacement Activity has already rebound.
    private val runtimeWebViewsByActivity = WeakHashMap<Activity, WeakReference<WebView>>()

    private fun currentHostActivity(): Activity? =
        PluginManager.activity?.takeIf {
            !it.isFinishing && !it.isDestroyed && !it.isChangingConfigurations
        } ?: hostActivityReference?.get()?.takeIf {
            !it.isFinishing && !it.isDestroyed && !it.isChangingConfigurations
        }

    private fun activityFromContext(context: Context): Activity? {
        var current = context
        while (true) {
            if (current is Activity) return current
            if (current !is ContextWrapper) return null
            val next = current.baseContext
            if (next === current) return null
            current = next
        }
    }

    private fun currentDiagnosticWebView(): WebView? = diagnosticWebViewReference?.get()

    private fun isTauriHostActivity(activity: Activity): Boolean =
        activity.javaClass.name == hostActivityClassName

    private fun registerRuntimeLifecycleCallbacks(application: Application) {
        if (runtimeLifecycleCallbacks != null) return

        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityPostStarted(activity: Activity) {
                bindRuntimeWebView(activity, "activity_post_started")
            }

            override fun onActivityResumed(activity: Activity) {
                bindRuntimeWebView(activity, "activity_resumed")
            }

            override fun onActivityPostResumed(activity: Activity) {
                // AppPlugin reattaches its generic Back callback from TauriActivity.onResume().
                // Reinstall CineHub's route-aware callback last, after all Activity callbacks.
                bindRuntimeWebView(activity, "activity_post_resumed", forceBackHandler = true)
            }

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) {
                // API 28 does not expose onActivityPreDestroyed(). This fallback runs
                // after Wry's teardown; API 29+ uses the pre-destroy hook below.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    cleanupTauriActivityRuntime(activity, "activity_destroyed_fallback")
                }
            }

            override fun onActivityPostCreated(activity: Activity, savedInstanceState: Bundle?) {
                bindRuntimeWebView(activity, "activity_post_created")
            }

            override fun onActivityPreDestroyed(activity: Activity) {
                cleanupTauriActivityRuntime(activity, "activity_pre_destroyed")
            }
        }

        application.registerActivityLifecycleCallbacks(callbacks)
        runtimeLifecycleCallbacks = callbacks
    }

    private fun bindRuntimeWebView(
        activity: Activity,
        source: String,
        suppliedWebView: WebView? = null,
        forceBackHandler: Boolean = false
    ) {
        if (
            !isTauriHostActivity(activity) ||
            activity.isFinishing ||
            activity.isDestroyed ||
            activity.isChangingConfigurations
        ) {
            return
        }

        // PluginManager passes the exact WebView as soon as Wry creates it. Lifecycle callbacks
        // keep the view-tree lookup only as a fallback for an already-attached runtime.
        val webViews = suppliedWebView?.let { listOf(it) }
            ?: ComposeRuntimeWebViewLifecycle.findWebViews(activity.window.decorView)
        val webView = webViews.firstOrNull()
        if (webView == null) {
            Log.w(COMPOSE_INIT_TAG, "stage=runtime_webview_rebind result=deferred source=$source")
            return
        }
        if (webViews.size > 1) {
            Log.w(
                COMPOSE_INIT_TAG,
                "stage=runtime_webview_rebind result=multiple_webviews count=${webViews.size}"
            )
        }

        val previousActivity = currentHostActivity()
        val previousWebView = currentDiagnosticWebView()
        val activityChanged = previousActivity !== activity
        val webViewChanged = previousWebView !== webView

        hostActivityReference = WeakReference(activity)
        synchronized(runtimeWebViewsByActivity) {
            runtimeWebViewsByActivity[activity] = WeakReference(webView)
        }
        if (webViewChanged && previousWebView != null) {
            // Retire the detached JavaScript realm before switching the native bridge.
            ComposeRuntimeWebViewLifecycle.retire(previousWebView)
        }
        diagnosticWebViewReference = WeakReference(webView)
        ComposeSessionBridge.registerWebView(webView)

        if (activityChanged || webViewChanged || nativeBackCallback == null || forceBackHandler) {
            installNativeBackHandler(activity, webView)
        }
        Log.i(
            COMPOSE_INIT_TAG,
            "stage=runtime_webview_rebind result=accepted source=$source " +
                "activity_changed=$activityChanged webview_changed=$webViewChanged"
        )
    }

    private fun cleanupTauriActivityRuntime(activity: Activity, source: String) {
        if (!isTauriHostActivity(activity)) return

        val trackedWebView = synchronized(runtimeWebViewsByActivity) {
            runtimeWebViewsByActivity.remove(activity)?.get()
        }
        val webViews = (
            ComposeRuntimeWebViewLifecycle.findWebViews(activity.window.decorView) +
                listOfNotNull(trackedWebView)
            ).distinctBy { System.identityHashCode(it) }
        webViews.forEach { webView ->
            // ExoPlayerPlugin.onWebViewDestroyed() performs the WebView teardown and notifies
            // every process-wide Tauri plugin, including AppPlugin's channels and Back callback.
            PluginManager.onWebViewDestroyed(webView)
        }

        if (hostActivityReference?.get() === activity) {
            hostActivityReference = null
            nativeBackCallback?.remove()
            nativeBackCallback = null
        }
        Log.i(
            COMPOSE_INIT_TAG,
            "stage=runtime_webview_cleanup source=$source destroyed=${webViews.size}"
        )
    }

    private fun installNativeBackHandler(activity: Activity, webView: WebView) {
        val componentActivity = activity as? ComponentActivity ?: return
        nativeBackCallback?.remove()

        val activityReference = WeakReference(activity)
        val webViewReference = WeakReference(webView)
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val targetWebView = webViewReference.get()
                    ?.takeIf { currentDiagnosticWebView() === it }
                if (targetWebView == null) {
                    isEnabled = false
                    activityReference.get()?.finish()
                    return
                }
                targetWebView.evaluateJavascript(
                    "(window.__cinehubBack && window.__cinehubBack()) ? 1 : 0"
                ) { handled ->
                    if (
                        NativeBackNavigationPolicy.isHandledByWebView(handled)
                    ) {
                        return@evaluateJavascript
                    }
                    // Wry's fallback would call WebView.goBack() whenever canGoBack() is true.
                    // The page has already decided there is no in-app destination: finish instead.
                    isEnabled = false
                    activityReference.get()?.finish()
                }
            }
        }
        componentActivity.onBackPressedDispatcher.addCallback(componentActivity, callback)
        nativeBackCallback = callback
    }

    /** Inicia uma única Activity Compose de longa duração e devolve seu identificador. */
    @Command
    fun openComposeSession(invoke: Invoke) {
        Log.i(COMPOSE_INIT_TAG, "stage=open_command_received")
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeSessionOpenArgs::class.java)
        } catch (error: Exception) {
            Log.e(
                COMPOSE_INIT_TAG,
                "stage=parse_arguments result=rejected " +
                    "error_type=${error.javaClass.simpleName}"
            )
            invoke.reject("payload inválido para abrir a sessão Compose")
            return
        }
        val traceId = runCatching {
            org.json.JSONObject(args.payload).optString("_diagnosticId")
        }.getOrNull()?.takeIf {
            it.matches(Regex("[A-Za-z0-9-]{1,40}"))
        } ?: "missing"
        Log.i(
            COMPOSE_INIT_TAG,
            "stage=parse_arguments result=accepted trace_id=$traceId " +
                "payload_chars=${args.payload.length}"
        )
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
            Log.w(
                COMPOSE_INIT_TAG,
                "stage=payload_validation result=rejected reason=payload_too_large"
            )
            invoke.reject("snapshot inicial Compose excede o limite permitido")
            return
        }
        // A WebView reload creates a fresh JS bridge. Reattach it to the existing
        // native session instead of opening a second Activity or losing the current screen.
        val recovery = ComposeSessionBridge.recoveryState()
        if (recovery != null) {
            when (
                ComposeRecoveryActivityLauncher.launch(
                    activity,
                    recovery,
                    traceId
                ) { intent ->
                    activity.startActivity(intent)
                }
            ) {
                ComposeRecoveryLaunchResult.FAILED -> {
                    invoke.reject("não foi possível restaurar a interface Compose")
                    return
                }
                ComposeRecoveryLaunchResult.STARTED -> {
                    Log.i(
                        COMPOSE_INIT_TAG,
                        "stage=session_relaunch requested revision=${recovery.revision}"
                    )
                }
                ComposeRecoveryLaunchResult.ALREADY_PENDING -> {
                    Log.i(
                        COMPOSE_INIT_TAG,
                        "stage=session_relaunch result=already_pending"
                    )
                }
                ComposeRecoveryLaunchResult.NOT_REQUIRED -> Unit
            }
            Log.i(
                COMPOSE_INIT_TAG,
                "stage=session_recovered result=accepted revision=${recovery.revision} " +
                    "activity_restart_required=${recovery.activityRestartRequired}"
            )
            invoke.resolve(
                JSObject().apply {
                    put("sessionId", recovery.sessionId)
                    put("revision", recovery.revision)
                    put("screen", recovery.screen)
                    put("snapshot", recovery.payload)
                    put("resumed", true)
                }
            )
            return
        }
        val sessionId = ComposeSessionBridge.newSessionId()
        if (!ComposeSessionBridge.beginSession(sessionId, args.payload)) {
            Log.e(COMPOSE_INIT_TAG, "stage=begin_session result=rejected trace_id=$traceId")
            invoke.reject("runtime WebView ainda não está associado à ponte Compose")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SESSION_ID, sessionId)
                .putExtra(CineHubComposeShellActivity.EXTRA_DIAGNOSTIC_TRACE_ID, traceId)
            Log.i(COMPOSE_INIT_TAG, "stage=start_activity requested trace_id=$traceId")
            activity.startActivity(intent)
            Log.i(COMPOSE_INIT_TAG, "stage=start_activity result=accepted trace_id=$traceId")
            invoke.resolve(
                JSObject().apply {
                    put("sessionId", sessionId)
                    put("revision", ComposeSessionBridge.INITIAL_SNAPSHOT_REVISION)
                    put("screen", "home")
                    put("resumed", false)
                }
            )
        } catch (error: Exception) {
            Log.e(
                COMPOSE_INIT_TAG,
                "stage=start_activity result=failed trace_id=$traceId " +
                    "error_type=${error.javaClass.simpleName}"
            )
            ComposeSessionBridge.cancelSession(sessionId)
            invoke.reject("não foi possível iniciar a sessão Compose")
        }
    }

    /** Atualiza um snapshot sem recriar a Activity nem reiniciar a sessão nativa. */
    @Command
    fun updateComposeSession(invoke: Invoke) {
        val args = try {
            invoke.parseArgs(ComposeSessionUpdateArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("argumentos inválidos para atualizar a sessão Compose")
            return
        }
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS ||
            args.revision <= 0 ||
            !ComposeSessionScreenPolicy.accepts(args.screen) ||
            !args.sessionId.matches(Regex("[A-Za-z0-9_-]{16,64}"))
        ) {
            invoke.reject("snapshot Compose fora dos limites permitidos")
            return
        }
        if (!ComposeSessionBridge.updateSnapshot(
                args.sessionId,
                args.revision,
                args.screen,
                args.payload
            )
        ) {
            invoke.reject("sessão Compose inexistente ou encerrada")
            return
        }
        invoke.resolve(JSObject().apply { put("updated", true) })
    }

    /** Abre a tela de pesquisa Compose; a consulta é executada pelo comando Rust existente. */
    @Command
    fun openComposeSearch(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SEARCH_MODE, true)
            startActivityForResult(invoke, intent, "onComposeSearchResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir a pesquisa Compose")
        }
    }

    @ActivityCallback
    fun onComposeSearchResult(invoke: Invoke, result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) {
            invoke.resolve(JSObject().apply { put("submitted", false) })
            return
        }
        val query = ComposeSearchPolicy.normalizeQuery(
            result.data?.getStringExtra(CineHubComposeShellActivity.EXTRA_SEARCH_QUERY)
        )
        if (query == null) {
            invoke.resolve(JSObject().apply { put("submitted", false) })
            return
        }
        invoke.resolve(
            JSObject().apply {
                put("submitted", true)
                put("query", query)
            }
        )
    }

    /** Exibe no Compose os resultados já obtidos pelo comando Rust search. */
    @Command
    fun openComposeSearchResults(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeSearchResultsArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("dados inválidos para resultados da pesquisa Compose")
            return
        }
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
            invoke.reject("resultados da pesquisa Compose excedem o limite permitido")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SEARCH_RESULTS_PAYLOAD, args.payload)
            startActivityForResult(invoke, intent, "onComposeSearchResultsResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir os resultados da pesquisa Compose")
        }
    }

    @ActivityCallback
    fun onComposeSearchResultsResult(invoke: Invoke, result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) {
            invoke.resolve(JSObject().apply { put("selected", false) })
            return
        }
        val data = result.data
        val selection = ComposeDetailSelectionPolicy.normalize(
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID),
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND),
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND)
        )
        if (selection == null) {
            invoke.reject("seleção de resultado da pesquisa inválida")
            return
        }
        invoke.resolve(
            JSObject().apply {
                put("selected", true)
                put("id", selection.id)
                put("kind", selection.kind)
                put("contentKind", selection.contentKind)
            }
        )
    }

    /** Abre o gerenciador de addons Compose; o backend Rust executa as operações. */
    @Command
    fun openComposeAddons(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeAddonsArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("dados inválidos para Addons Compose")
            return
        }
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
            invoke.reject("dados de Addons Compose excedem o limite permitido")
            return
        }
        try {
            val intent = Intent(
                activity,
                CineHubComposeShellActivity::class.java
            ).putExtra(CineHubComposeShellActivity.EXTRA_ADDONS_PAYLOAD, args.payload)
            startActivityForResult(invoke, intent, "onComposeAddonsResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir Addons Compose")
        }
    }

    @ActivityCallback
    fun onComposeAddonsResult(invoke: Invoke, result: ActivityResult) {
        val data = result.data
        val action = if (result.resultCode == Activity.RESULT_OK) {
            data?.getStringExtra(
                CineHubComposeShellActivity.EXTRA_ADDONS_ACTION
            )
        } else {
            null
        }
        val url = if (result.resultCode == Activity.RESULT_OK) {
            data?.getStringExtra(
                CineHubComposeShellActivity.EXTRA_ADDONS_URL
            )
        } else {
            null
        }
        val normalized = if (action.isNullOrBlank() && url.isNullOrBlank()) {
            null
        } else {
            ComposeAddonActionPolicy.normalize(
                action,
                url
            )
        }
        if ((!action.isNullOrBlank() || !url.isNullOrBlank()) && normalized == null) {
            invoke.reject("ação ou endereço de addon inválido")
            return
        }
        invoke.resolve(
            JSObject().apply {
                put("action", normalized?.action ?: "")
                put("url", normalized?.url ?: "")
            }
        )
    }

    /** Abre configurações Compose com snapshot de preferências locais. */
    @Command
    fun openComposeSettings(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeSettingsArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("dados inválidos para Configurações Compose")
            return
        }
        if (args.payload.length > 2_000) {
            invoke.reject("preferências Compose excedem o limite permitido")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD, args.payload)
            startActivityForResult(invoke, intent, "onComposeSettingsResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir Configurações Compose")
        }
    }

    @ActivityCallback
    fun onComposeSettingsResult(invoke: Invoke, result: ActivityResult) {
        val data = result.data
        val settingsResult = ComposeSettingsResultPolicy.normalize(
            result.resultCode == Activity.RESULT_OK,
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_ACTION),
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_SETTINGS_RESULT)
        )
        invoke.resolve(
            JSObject().apply {
                put("action", settingsResult?.action ?: "")
                put("settings", settingsResult?.payload ?: "")
            }
        )
    }

    /** Exibe os favoritos locais em Compose; o frontend continua persistindo as alterações. */
    @Command
    fun openComposeLibrary(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeLibraryArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("dados inválidos para a Biblioteca Compose")
            return
        }
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
            invoke.reject("dados da Biblioteca Compose excedem o limite permitido")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_LIBRARY_PAYLOAD, args.payload)
            startActivityForResult(invoke, intent, "onComposeLibraryResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir a Biblioteca Compose")
        }
    }

    @ActivityCallback
    fun onComposeLibraryResult(invoke: Invoke, result: ActivityResult) {
        val data = result.data
        val removedId = if (result.resultCode == Activity.RESULT_OK) {
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_LIBRARY_REMOVE_ID)
        } else {
            null
        }
        val selection = if (result.resultCode == Activity.RESULT_OK && removedId.isNullOrBlank()) {
            ComposeDetailSelectionPolicy.normalize(
                data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID),
                data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND),
                data?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND)
            )
        } else {
            null
        }
        invoke.resolve(
            JSObject().apply {
                put("removedId", removedId ?: "")
                put("selected", selection != null)
                if (selection != null) {
                    put("id", selection.id)
                    put("kind", selection.kind)
                    put("contentKind", selection.contentKind)
                }
            }
        )
    }

    /** Exibe fontes em Compose; URLs e tokens permanecem no processo Rust/WebView. */
    @Command
    fun openComposeStreams(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeStreamsArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("dados inválidos para fontes Compose")
            return
        }
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
            invoke.reject("lista de fontes Compose excede o limite permitido")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_STREAMS_PAYLOAD, args.payload)
            startActivityForResult(invoke, intent, "onComposeStreamsResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir a seleção de fontes Compose")
        }
    }

    @ActivityCallback
    fun onComposeStreamsResult(invoke: Invoke, result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) {
            invoke.resolve(JSObject().apply { put("selected", false) })
            return
        }
        val data = result.data
        val action = data?.getStringExtra(CineHubComposeShellActivity.EXTRA_STREAM_ACTION)
        val index = data?.getIntExtra(CineHubComposeShellActivity.EXTRA_STREAM_INDEX, -1) ?: -1
        if (action == "retry" && index == -1) {
            invoke.resolve(JSObject().apply { put("action", "retry") })
            return
        }
        if (action !in setOf("play", "external") ||
            index !in 0 until CineHubComposeShellActivity.MAX_STREAMS
        ) {
            invoke.reject("seleção de fonte Compose inválida")
            return
        }
        invoke.resolve(
            JSObject().apply {
                put("selected", true)
                put("index", index)
                put("action", action)
            }
        )
    }

    /** Abre detalhes Compose usando o snapshot já resolvido pelo comando Rust meta. */
    @Command
    fun openComposeDetail(invoke: Invoke) {
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        val args = try {
            invoke.parseArgs(ComposeDetailArgs::class.java)
        } catch (_: Exception) {
            invoke.reject("dados inválidos para detalhes Compose")
            return
        }
        if (args.payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
            invoke.reject("dados de detalhes Compose excedem o limite permitido")
            return
        }
        try {
            val intent = Intent(activity, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_DETAIL_PAYLOAD, args.payload)
            startActivityForResult(invoke, intent, "onComposeDetailResult")
        } catch (_: Exception) {
            invoke.reject("não foi possível abrir detalhes Compose")
        }
    }

    @ActivityCallback
    fun onComposeDetailResult(invoke: Invoke, result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) {
            invoke.resolve(JSObject().apply { put("selected", false) })
            return
        }
        val data = result.data
        val action = data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ACTION)
        if (action !in setOf("sources", "episode")) {
            invoke.reject("ação de detalhes Compose inválida")
            return
        }
        val selection = ComposeDetailSelectionPolicy.normalize(
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_ID),
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_DETAIL_KIND),
            data?.getStringExtra(CineHubComposeShellActivity.EXTRA_CONTENT_KIND)
        )
        if (selection == null) {
            invoke.reject("seleção de detalhes Compose inválida")
            return
        }
        invoke.resolve(
            JSObject().apply {
                put("selected", true)
                put("action", action)
                put("id", selection.id)
                put("kind", selection.kind)
                put("contentKind", selection.contentKind)
            }
        )
    }

    /**
     * Publica somente métricas escalares locais para a UI. Não usa o canal de telemetria remota.
     */
    private fun publishPlayerDiagnostics(snapshot: PlayerDiagnosticsSnapshot) {
        val targetWebView = currentDiagnosticWebView() ?: return
        val payload = org.json.JSONObject()
            .put("version", snapshot.version)
            .put("source", snapshot.source)
            .put("droppedVideoFrames", snapshot.droppedVideoFrames)
        snapshot.videoWidth?.let { payload.put("videoWidth", it) }
        snapshot.videoHeight?.let { payload.put("videoHeight", it) }
        snapshot.videoMimeType?.let { payload.put("videoMimeType", it) }
        snapshot.videoCodec?.let { payload.put("videoCodec", it) }
        snapshot.videoBitrateBps?.let { payload.put("videoBitrateBps", it) }
        snapshot.videoBitrateKind?.let { payload.put("videoBitrateKind", it) }
        snapshot.hdrType?.let { payload.put("hdrType", it) }
        snapshot.videoDecoderType?.let { payload.put("videoDecoderType", it) }
        snapshot.audioMimeType?.let { payload.put("audioMimeType", it) }
        snapshot.audioCodec?.let { payload.put("audioCodec", it) }
        snapshot.audioChannels?.let { payload.put("audioChannels", it) }
        snapshot.audioSampleRateHz?.let { payload.put("audioSampleRateHz", it) }
        snapshot.bufferedDurationMs?.let { payload.put("bufferedDurationMs", it) }
        val serializedPayload = org.json.JSONObject.quote(payload.toString())
        targetWebView.post {
            if (currentDiagnosticWebView() !== targetWebView) return@post
            targetWebView.evaluateJavascript(
                "window.dispatchEvent(new CustomEvent('cinehub:player-diagnostics'," +
                    "{detail:JSON.parse($serializedPayload)}))",
                null
            )
        }
    }

    private fun reportTelemetry(
        message: String,
        phase: String,
        codeRef: String,
        errorType: String = "unknown",
        level: String = "ERROR",
        durationMs: Long? = null,
        source: String = "application_log"
    ) {
        // Somente enums fechados atravessam a ponte. Nunca enviamos URLs, mensagens,
        // argumentos do player, nomes de arquivos ou caminhos locais.
        val allowedMessages =
            setOf(
                "falha decoder hardware",
                "falha decoder software",
                "falha decoder desconhecido",
                "falha player android",
                "falha codec video",
                "falha codec audio",
                "anomalia quadros descartados",
                "anomalia player lento",
                "timeout rede android",
                "falha rede android",
                "formato midia invalido"
            )
        val allowedPhases =
            setOf(
                "argument_validation",
                "media_validation",
                "player_initialization",
                "subtitle_configuration",
                "media_item_setup",
                "seek",
                "prepare",
                "decoder_initialization",
                "decoder_decoding",
                "decoder_runtime",
                "playback_runtime",
                "network_request",
                "media_parsing"
            )
        val allowedCodeRefs =
            setOf(
                "android.exoplayer.play.validate_args",
                "android.exoplayer.play.validate_media",
                "android.exoplayer.player.build",
                "android.exoplayer.subtitles.configure",
                "android.exoplayer.media_item.set",
                "android.exoplayer.player.seek",
                "android.exoplayer.player.prepare",
                "android.exoplayer.decoder.initialize",
                "android.exoplayer.decoder.decode",
                "android.exoplayer.playback.listener_error",
                "android.exoplayer.network.timeout",
                "android.exoplayer.network.request_error",
                "android.exoplayer.media.parse_error",
                "android.exoplayer.analytics.audio_codec_error",
                "android.exoplayer.analytics.video_codec_error",
                "android.exoplayer.analytics.dropped_frames",
                "android.exoplayer.analytics.startup_latency",
                "android.exoplayer.analytics.rebuffering"
            )
        if (message !in allowedMessages ||
            phase !in allowedPhases ||
            codeRef !in allowedCodeRefs ||
            source !in setOf("application_log", "slow_operation")
        ) {
            return
        }
        val safeTypes =
            setOf(
                "Error",
                "TypeError",
                "ReferenceError",
                "RangeError",
                "SyntaxError",
                "URIError",
                "EvalError",
                "PlaybackException",
                "IOException",
                "IllegalStateException",
                "IllegalArgumentException",
                "SecurityException",
                "CodecException",
                "DecoderException",
                "DecoderInitializationException",
                "AudioSinkWriteException"
            )
        val safeType = if (errorType in safeTypes) errorType else "unknown"
        val safeLevel = if (level == "WARN") "WARN" else "ERROR"
        val durationDetail = durationMs?.coerceAtLeast(0L)?.let { ", durationMs:$it" } ?: ""
        val targetWebView = currentDiagnosticWebView() ?: return
        targetWebView.post {
            // A callback queued for a previous Tauri WebView must not deliver
            // telemetry through a detached runtime after a reload.
            if (currentDiagnosticWebView() !== targetWebView) return@post
            val script =
                "window.CineHubTelemetry?.send('$safeLevel', '$message', " +
                    "{source:'$source', operation:'playback', " +
                    "component:'android_exoplayer', phase:'$phase', " +
                    "codeRef:'$codeRef', errorType:'$safeType'$durationDetail})"
            targetWebView.evaluateJavascript(script, null)
        }
    }

    private fun decoderType(decoderName: String): String {
        if (Build.VERSION.SDK_INT < 29) return DecoderTypePolicy.UNKNOWN
        return try {
            val codec = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
                .firstOrNull { it.name.equals(decoderName, ignoreCase = true) }
            DecoderTypePolicy.classify(
                Build.VERSION.SDK_INT,
                codec?.isHardwareAccelerated,
                codec?.isSoftwareOnly
            )
        } catch (_: Exception) {
            DecoderTypePolicy.UNKNOWN
        }
    }

    /**
     * A página fecha primeiro os overlays e retorna entre destinos. No menu lateral,
     * Voltar restaura o foco no item ativo; sem ação interna, o Android encerra a Activity.
     */
    override fun load(webView: WebView) {
        Log.i(COMPOSE_INIT_TAG, "stage=plugin_load_entered")
        super.load(webView)
        registerRuntimeLifecycleCallbacks(
            webView.context.applicationContext as Application
        )
        val activity = activityFromContext(webView.context)
            ?.takeIf {
                isTauriHostActivity(it) &&
                    !it.isFinishing &&
                    !it.isDestroyed &&
                    !it.isChangingConfigurations
            }
            ?: currentHostActivity()
        if (activity == null) {
            Log.e(COMPOSE_INIT_TAG, "stage=plugin_load result=deferred reason=host_activity_unavailable")
            ComposeSessionBridge.registerWebView(webView)
            diagnosticWebViewReference = WeakReference(webView)
            return
        }
        // Do not wait for Activity callbacks to discover a WebView in decorView: Wry supplies
        // the exact newly created instance through PluginManager.onWebViewCreated().
        hostActivityReference = WeakReference(activity)
        bindRuntimeWebView(activity, "plugin_webview_created", webView)
        // PluginManager loads every plugin synchronously for a new WebView. Reinstall after
        // that pass so CineHub's route-aware Back callback remains ahead of AppPlugin's fallback.
        webView.post {
            val activeHost = currentHostActivity()
            if (activeHost != null && currentDiagnosticWebView() === webView) {
                installNativeBackHandler(activeHost, webView)
            }
        }
        Log.i(COMPOSE_INIT_TAG, "stage=plugin_load_completed")
    }

    override fun onWebViewDestroyed(webView: WebView) {
        ComposeSessionBridge.unregisterWebView(webView)
        if (currentDiagnosticWebView() === webView) {
            diagnosticWebViewReference = null
            nativeBackCallback?.remove()
            nativeBackCallback = null
        }
        // The manager calls this before a replacement is loaded. Destroy here so a WebView
        // replaced without Activity recreation cannot keep an orphaned JavaScript realm alive.
        ComposeRuntimeWebViewLifecycle.retireAndDestroy(webView) { destroyed ->
            Log.i(
                COMPOSE_INIT_TAG,
                "stage=runtime_webview_destroyed source=plugin_manager destroyed=$destroyed"
            )
        }
        super.onWebViewDestroyed(webView)
    }

    override fun onWebViewReplaced() {
        currentDiagnosticWebView()?.let(ComposeSessionBridge::unregisterWebView)
        diagnosticWebViewReference = null
        nativeBackCallback?.remove()
        nativeBackCallback = null
        super.onWebViewReplaced()
    }

    @Command
    fun play(invoke: Invoke) {
        val args = try {
            invoke.parseArgs(PlayArgs::class.java)
        } catch (e: Exception) {
            reportTelemetry(
                "falha player android",
                "argument_validation",
                "android.exoplayer.play.validate_args",
                e.javaClass.simpleName
            )
            invoke.reject("argumentos inválidos para o player nativo")
            return
        }
        if (!ExoPlayerUrlValidator.isPlayableUrl(args.url)) {
            reportTelemetry(
                "falha player android",
                "media_validation",
                "android.exoplayer.play.validate_media",
                "IllegalArgumentException"
            )
            invoke.reject("endereço de vídeo inválido")
            return
        }
        val activity = currentHostActivity()
        if (activity == null) {
            invoke.reject("Activity principal do Android não está disponível")
            return
        }
        activity.runOnUiThread { openPlayer(invoke, args) }
    }

    private fun openPlayer(invoke: Invoke, args: PlayArgs) {
        // A Compose shell is the visible Activity; host PlayerView/Dialog there rather than
        // attaching a window to the hidden Tauri Activity underneath it.
        val playerActivity = ComposeSessionBridge.foregroundActivity() ?: currentHostActivity()
        if (playerActivity == null) {
            invoke.reject("Nenhuma Activity Android está disponível para abrir o player")
            return
        }
        val renderers = DefaultRenderersFactory(playerActivity)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        // Torrents podem levar vários segundos para entregar o próximo bloco quando há
        // poucos peers. O timeout HTTP padrão do ExoPlayer é curto para esse cenário,
        // causando "IO network timeout" mesmo com o servidor local ainda aguardando dados.
        val httpDataSource = DefaultHttpDataSource.Factory()
            .setConnectTimeoutMs(30_000)
            .setReadTimeoutMs(120_000)
            .setAllowCrossProtocolRedirects(true)
        val dataSource = DefaultDataSource.Factory(playerActivity, httpDataSource)
        val mediaSource = DefaultMediaSourceFactory(playerActivity).setDataSourceFactory(dataSource)
        val activityManager = playerActivity.getSystemService(
            Context.ACTIVITY_SERVICE
        ) as? ActivityManager
        val bufferConfig = PlayerBufferPolicy.forDevice(activityManager?.isLowRamDevice == true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                bufferConfig.minBufferMs,
                bufferConfig.maxBufferMs,
                bufferConfig.bufferForPlaybackMs,
                bufferConfig.bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(bufferConfig.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(0, false)
            .build()
        val player = try {
            ExoPlayer.Builder(playerActivity, renderers)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(mediaSource)
                .build()
        } catch (e: Exception) {
            reportTelemetry(
                "falha player android",
                "player_initialization",
                "android.exoplayer.player.build",
                e.javaClass.simpleName
            )
            invoke.reject("não foi possível inicializar o player Android")
            return
        }
        val preferences = playerActivity.getSharedPreferences(
            "cinehub_player_preferences",
            Context.MODE_PRIVATE
        )
        val preferredAudio =
            TrackLanguagePreference.normalize(preferences.getString("audioLanguage", null))
                ?: TrackLanguagePreference.normalize(args.audioLanguage)
        val preferredSubtitle =
            TrackLanguagePreference.normalize(preferences.getString("subtitleLanguage", null))
                ?: TrackLanguagePreference.normalize(args.subtitleLanguage)
        // A escolha feita pelo usuário prevalece; sem escolha salva, mantém português como padrão.
        val audioLanguages = listOfNotNull(preferredAudio, "pt-BR", "pt").distinct()
        val subtitleLanguages = listOfNotNull(preferredSubtitle, "pt-BR", "pt").distinct()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages(*audioLanguages.toTypedArray())
            .setPreferredTextLanguages(*subtitleLanguages.toTypedArray())
            .setTrackTypeDisabled(
                C.TRACK_TYPE_TEXT,
                preferences.getBoolean("subtitlesDisabled", args.subtitlesDisabled)
            )
            .build()

        val view = PlayerView(playerActivity).apply {
            this.player = player
            useController = true
            controllerShowTimeoutMs = PlayerControllerFocusPolicy.AUTO_HIDE_TIMEOUT_MS
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            keepScreenOn = true
            isFocusable = true
            isFocusableInTouchMode = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        val dialog = Dialog(playerActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)

        // Guarda a preferência pelo idioma da faixa, pois o ID muda entre arquivos.
        var availableAudioTracks: List<Pair<Tracks.Group, Int>> = emptyList()
        lateinit var audioButton: Button
        audioButton = Button(playerActivity).apply {
            id = View.generateViewId()
            text = "Áudio"
            isAllCaps = false
            visibility = View.GONE
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener {
                val tracks = availableAudioTracks
                if (tracks.isEmpty()) return@setOnClickListener
                val choices = tracks.mapIndexed { index, entry ->
                    val format = entry.first.getTrackFormat(entry.second)
                    format.label?.takeIf { it.isNotBlank() }
                        ?: format.language?.takeIf { it.isNotBlank() }
                        ?: "Áudio ${index + 1}"
                }
                val selected = tracks.indexOfFirst { it.first.isTrackSelected(it.second) }
                AlertDialog.Builder(playerActivity).setTitle("Faixa de áudio")
                    .setSingleChoiceItems(choices.toTypedArray(), selected) { dialog, which ->
                        val (group, trackIndex) = tracks[which]
                        player.trackSelectionParameters =
                            player.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                                .addOverride(
                                    TrackSelectionOverride(
                                        group.mediaTrackGroup,
                                        listOf(trackIndex)
                                    )
                                )
                                .build()
                        val format = group.getTrackFormat(trackIndex)
                        val language = TrackLanguagePreference.normalize(format.language)
                            ?: TrackLanguagePreference.normalize(format.label)
                        val editor = preferences.edit()
                        if (language == null) {
                            editor.remove("audioLanguage")
                        } else {
                            editor.putString("audioLanguage", language)
                        }
                        editor.apply()
                        audioButton.text = "Áudio: ${choices[which]} ▾"
                        dialog.dismiss()
                    }.setNegativeButton("Fechar", null).show()
            }
        }
        // Seletor de legendas: lista todas as faixas e oferece a opção Desativadas.
        var availableSubtitleTracks: List<Pair<Tracks.Group, Int>> = emptyList()
        lateinit var subtitleButton: Button
        subtitleButton = Button(playerActivity).apply {
            id = View.generateViewId()
            text = "Legendas ▾"
            isAllCaps = false
            visibility = View.GONE
            isFocusable = true
            isFocusableInTouchMode = true
            setOnClickListener {
                val tracks = availableSubtitleTracks
                if (tracks.isEmpty()) {
                    AlertDialog.Builder(playerActivity).setTitle("Legendas")
                        .setMessage("Nenhuma legenda disponível nesta fonte.")
                        .setPositiveButton("OK", null).show()
                } else {
                    val choices = mutableListOf("Desativadas")
                    tracks.forEachIndexed { index, entry ->
                        val format = entry.first.getTrackFormat(entry.second)
                        val language = format.language?.takeIf { it.isNotBlank() }
                        val label = format.label?.takeIf { it.isNotBlank() }
                            ?: language?.let { "Legenda ($it)" } ?: ("Legenda " + (index + 1))
                        choices.add(label)
                    }
                    val selected = if (player.trackSelectionParameters.disabledTrackTypes.contains(
                            C.TRACK_TYPE_TEXT
                        )
                    ) {
                        0
                    } else {
                        tracks.indexOfFirst { it.first.isTrackSelected(it.second) }.let {
                            if (it <
                                0
                            ) {
                                -1
                            } else {
                                it + 1
                            }
                        }
                    }
                    AlertDialog.Builder(playerActivity).setTitle("Legendas")
                        .setSingleChoiceItems(choices.toTypedArray(), selected) { dialog, which ->
                            val builder = player.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            if (which == 0) {
                                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                preferences.edit().putBoolean("subtitlesDisabled", true)
                                    .remove("subtitleLanguage").apply()
                                subtitleButton.text = "Legendas: desativadas ▾"
                            } else {
                                val (group, trackIndex) = tracks[which - 1]
                                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .addOverride(
                                        TrackSelectionOverride(
                                            group.mediaTrackGroup,
                                            listOf(trackIndex)
                                        )
                                    )
                                val format = group.getTrackFormat(trackIndex)
                                val language = TrackLanguagePreference.normalize(format.language)
                                    ?: TrackLanguagePreference.normalize(format.label)
                                val editor = preferences.edit().putBoolean(
                                    "subtitlesDisabled",
                                    false
                                )
                                if (language == null) {
                                    editor.remove("subtitleLanguage")
                                } else {
                                    editor.putString("subtitleLanguage", language)
                                }
                                editor.apply()
                                subtitleButton.text = "Legendas: " + choices[which] + " ▾"
                            }
                            player.trackSelectionParameters = builder.build()
                            dialog.dismiss()
                        }.setNegativeButton("Fechar", null).show()
                }
            }
        }
        // O botão de pular trecho é criado antes do mapa de foco para participar
        // da navegação D-pad assim que um segmento ficar ativo.
        val handler = Handler(Looper.getMainLooper())
        val density = playerActivity.resources.displayMetrics.density
        val skipButton = Button(playerActivity).apply {
            id = View.generateViewId()
            visibility = View.GONE
            isAllCaps = false
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val nextEpisodeLabel = args.nextEpisodeLabel?.trim()
            ?.takeIf { NextEpisodeAutoPlayPolicy.hasNextEpisode(it) }
        var playbackEnded = false
        val composeSessionId = ComposeSessionBridge.recoveryState()?.sessionId
        val playbackSessionId = args.progressSessionId?.takeIf {
            it.matches(Regex("[A-Za-z0-9_-]{16,64}"))
        }
        var progressPublishingActive = true
        fun publishPlayerProgress(ended: Boolean = playbackEnded) {
            if (!progressPublishingActive) return
            val sessionId = composeSessionId ?: return
            val playbackId = playbackSessionId ?: return
            ComposeSessionBridge.emitPlayerProgress(
                sessionId = sessionId,
                playbackId = playbackId,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                paused = !player.playWhenReady,
                ended = ended
            )
        }
        val progressTick = object : Runnable {
            override fun run() {
                if (!progressPublishingActive) return
                publishPlayerProgress()
                handler.postDelayed(this, 1_000)
            }
        }
        var finishedWithoutNextEpisode = false
        var nextEpisodeCountdownActive = false
        var nextEpisodeCountdownCancelled = false
        var autoNextRequested = false
        var countdownSecondsRemaining = NextEpisodeAutoPlayPolicy.COUNTDOWN_SECONDS
        val nextEpisodeButton = Button(playerActivity).apply {
            id = View.generateViewId()
            text = "Reproduzir agora"
            isAllCaps = false
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val cancelNextEpisodeButton = Button(playerActivity).apply {
            id = View.generateViewId()
            text = "Cancelar"
            isAllCaps = false
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val nextEpisodeStatus = TextView(playerActivity).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 2
            isFocusable = false
            isFocusableInTouchMode = false
        }
        val nextEpisodeActions = LinearLayout(playerActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isFocusable = false
            addView(nextEpisodeButton)
            addView(
                cancelNextEpisodeButton,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = (12 * density).toInt() }
            )
        }
        val nextEpisodePanel = LinearLayout(playerActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            isFocusable = false
            addView(
                nextEpisodeStatus,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * density).toInt() }
            )
            addView(
                nextEpisodeActions,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        var hasMultipleAudioTracks = false

        // A barra de progresso do Media3 (DefaultTimeBar) já aceita LEFT/RIGHT para
        // avançar e retroceder; aqui conectamos o movimento vertical aos controles
        // externos para que o D-pad não dependa apenas da busca geométrica do Android.
        fun updatePlayerFocusNavigation() {
            val focusViews = mutableMapOf<PlayerControllerFocusPolicy.FocusNode, View?>(
                PlayerControllerFocusPolicy.FocusNode.PLAY_PAUSE to
                    view.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause),
                PlayerControllerFocusPolicy.FocusNode.PROGRESS to
                    view.findViewById<View>(androidx.media3.ui.R.id.exo_progress),
                PlayerControllerFocusPolicy.FocusNode.AUDIO to audioButton,
                PlayerControllerFocusPolicy.FocusNode.SUBTITLES to subtitleButton
            )
            val hasSkipButton = skipButton.visibility == View.VISIBLE
            val hasNextEpisode = nextEpisodePanel.visibility == View.VISIBLE
            if (hasSkipButton) focusViews[PlayerControllerFocusPolicy.FocusNode.SKIP] = skipButton
            if (hasNextEpisode) {
                focusViews[PlayerControllerFocusPolicy.FocusNode.NEXT_EPISODE] = nextEpisodeButton
                if (cancelNextEpisodeButton.visibility == View.VISIBLE) {
                    focusViews[PlayerControllerFocusPolicy.FocusNode.NEXT_CANCEL] =
                        cancelNextEpisodeButton
                }
            }

            for ((node, source) in focusViews) {
                if (source == null) continue
                for (direction in PlayerControllerFocusPolicy.FocusDirection.values()) {
                    val targetNode = PlayerControllerFocusPolicy.nextFocusTarget(
                        node,
                        direction,
                        hasAudioSelector =
                        hasMultipleAudioTracks && audioButton.visibility == View.VISIBLE,
                        hasSkipButton = hasSkipButton,
                        hasNextEpisode = hasNextEpisode
                    ) ?: continue
                    val target = focusViews[targetNode] ?: continue
                    if (target.id == View.NO_ID) continue
                    when (direction) {
                        PlayerControllerFocusPolicy.FocusDirection.UP ->
                            source.nextFocusUpId =
                                target.id
                        PlayerControllerFocusPolicy.FocusDirection.DOWN ->
                            source.nextFocusDownId =
                                target.id
                        PlayerControllerFocusPolicy.FocusDirection.LEFT ->
                            source.nextFocusLeftId =
                                target.id
                        PlayerControllerFocusPolicy.FocusDirection.RIGHT ->
                            source.nextFocusRightId =
                                target.id
                    }
                }
            }
        }

        fun updateTrackButtons(visible: Boolean) {
            // Não remova da hierarquia um seletor que ainda está focado pelo D-pad.
            val keepFocusedOverlayButton = audioButton.hasFocus() ||
                subtitleButton.hasFocus() ||
                skipButton.hasFocus() ||
                nextEpisodeButton.hasFocus() ||
                cancelNextEpisodeButton.hasFocus()
            val shouldShow = visible || keepFocusedOverlayButton
            val showAudioSelector = hasMultipleAudioTracks && shouldShow
            // If the focused audio selector disappears after tracks change, move focus to
            // subtitles before setting it GONE. This avoids leaving TV remote navigation
            // without a focused view. shouldShow is true here because audio had focus.
            if (!showAudioSelector) {
                when (
                    PlayerControllerFocusPolicy.fallbackAfterAudioSelectorHidden(
                        audioButton.hasFocus()
                    )
                ) {
                    PlayerControllerFocusPolicy.FocusNode.SUBTITLES -> {
                        subtitleButton.visibility = View.VISIBLE
                        subtitleButton.requestFocus()
                    }
                    else -> Unit
                }
            }
            audioButton.visibility = if (showAudioSelector) View.VISIBLE else View.GONE
            // Botão fica disponível mesmo sem faixa para explicar que a fonte não oferece legenda.
            subtitleButton.visibility = if (shouldShow) View.VISIBLE else View.GONE
            updatePlayerFocusNavigation()
        }
        var activeVideoDecoderType = DecoderTypePolicy.UNKNOWN
        val playbackTelemetry = PlaybackTelemetryPolicy(SystemClock.elapsedRealtime())
        val playerDiagnostics = PlayerDiagnosticsPolicy()
        fun publishDiagnosticsIfDue() {
            playerDiagnostics.updateBufferedDuration(
                (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
            )
            if (playerDiagnostics.shouldPublish(SystemClock.elapsedRealtime())) {
                publishPlayerDiagnostics(playerDiagnostics.currentSnapshot())
            }
        }
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long
            ) {
                playbackTelemetry
                    .onRenderedFirstFrame(SystemClock.elapsedRealtime())
                    ?.let { duration ->
                        reportSlowPlayback("android.exoplayer.analytics.startup_latency", duration)
                    }
            }
            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long
            ) {
                activeVideoDecoderType = decoderType(decoderName)
                playerDiagnostics.updateVideoDecoderType(activeVideoDecoderType)
                publishDiagnosticsIfDue()
                android.util.Log.i(
                    "CineHubExoPlayer",
                    "Decoder de vídeo classificado como $activeVideoDecoderType"
                )
            }

            @OptIn(UnstableApi::class)
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                val hdrType = when (format.colorInfo?.colorTransfer) {
                    C.COLOR_TRANSFER_ST2084 -> "PQ"
                    C.COLOR_TRANSFER_HLG -> "HLG"
                    else -> null
                }
                playerDiagnostics.updateVideoFormat(
                    mimeType = format.sampleMimeType,
                    codec = format.codecs,
                    width = format.width,
                    height = format.height,
                    bitrateBps = format.bitrate,
                    hdr = hdrType
                )
                publishDiagnosticsIfDue()
            }

            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                playerDiagnostics.updateAudioFormat(
                    mimeType = format.sampleMimeType,
                    codec = format.codecs,
                    channels = format.channelCount,
                    sampleRateHz = format.sampleRate
                )
                publishDiagnosticsIfDue()
            }

            // Callbacks recuperáveis: não representam necessariamente falha fatal do player.
            override fun onVideoCodecError(
                eventTime: AnalyticsListener.EventTime,
                videoCodecError: Exception
            ) {
                reportTelemetry(
                    "falha codec video",
                    "decoder_runtime",
                    "android.exoplayer.analytics.video_codec_error",
                    videoCodecError.javaClass.simpleName,
                    "WARN"
                )
            }

            override fun onAudioCodecError(
                eventTime: AnalyticsListener.EventTime,
                audioCodecError: Exception
            ) {
                reportTelemetry(
                    "falha codec audio",
                    "decoder_runtime",
                    "android.exoplayer.analytics.audio_codec_error",
                    audioCodecError.javaClass.simpleName,
                    "WARN"
                )
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long
            ) {
                playerDiagnostics.onDroppedVideoFrames(droppedFrames)
                publishDiagnosticsIfDue()
                if (droppedFrames >= 30 && elapsedMs >= 1_000) {
                    reportTelemetry(
                        "anomalia quadros descartados",
                        "decoder_runtime",
                        "android.exoplayer.analytics.dropped_frames",
                        "unknown",
                        "WARN"
                    )
                }
            }
        })
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                availableAudioTracks = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_AUDIO }
                    .flatMap { group ->
                        (0 until group.length)
                            .filter { group.isTrackSupported(it) || group.isTrackSelected(it) }
                            .map { index -> group to index }
                    }
                hasMultipleAudioTracks = availableAudioTracks.size > 1
                availableSubtitleTracks = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_TEXT }
                    .flatMap { group ->
                        (0 until group.length)
                            .filter { group.isTrackSupported(it) || group.isTrackSelected(it) }
                            .map { index -> group to index }
                    }
                if (availableSubtitleTracks.isEmpty()) subtitleButton.text = "Legendas ▾"
                updateTrackButtons(view.isControllerFullyVisible)
                publishDiagnosticsIfDue()
            }
        })
        // Os botões sobrepostos não fazem parte do cronômetro de foco do Media3.
        // Enquanto Áudio, Legendas, Pular ou Próximo episódio estiver focado, mantenha os controles
        // visíveis; ao sair, restaure os 6 segundos normais de auto-ocultação.
        fun updateOverlayButtonFocusTimeout() {
            val overlayButtonHasFocus = audioButton.hasFocus() ||
                subtitleButton.hasFocus() ||
                skipButton.hasFocus() ||
                nextEpisodeButton.hasFocus() ||
                cancelNextEpisodeButton.hasFocus()
            view.setControllerShowTimeoutMs(
                PlayerControllerFocusPolicy.timeoutMs(overlayButtonHasFocus)
            )
            if (overlayButtonHasFocus) view.showController()
        }
        listOf(
            audioButton,
            subtitleButton,
            skipButton,
            nextEpisodeButton,
            cancelNextEpisodeButton
        ).forEach { button ->
            button.setOnFocusChangeListener { _, _ -> updateOverlayButtonFocusTimeout() }
        }
        view.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                val overlayButtonHasFocus = audioButton.hasFocus() ||
                    subtitleButton.hasFocus() ||
                    skipButton.hasFocus() ||
                    nextEpisodeButton.hasFocus() ||
                    cancelNextEpisodeButton.hasFocus()
                if (visibility != View.VISIBLE && overlayButtonHasFocus) view.showController()
                updateTrackButtons(visibility == View.VISIBLE)
            }
        )

        // Pular abertura, recapitulação e créditos: um botão sobre o vídeo enquanto o trecho toca.
        val skips = parseSkips(args.segments)
        var shownEnd: Double? = null
        skipButton.setOnClickListener {
            val end = skipButton.tag as? Double
            if (end != null) player.seekTo((end * 1000).toLong())
            val returnFocus = skipButton.hasFocus()
            skipButton.visibility = View.GONE
            shownEnd = null
            updatePlayerFocusNavigation()
            if (returnFocus) {
                view.findViewById<View>(
                    androidx.media3.ui.R.id.exo_play_pause
                )?.requestFocus()
            }
        }
        val skipTick = object : Runnable {
            override fun run() {
                val t = player.currentPosition / 1000.0
                val seg = skips.firstOrNull { t >= it.start && t < it.end - 0.5 }
                val end = seg?.end
                if (end != shownEnd) {
                    shownEnd = end
                    if (seg == null) {
                        val returnFocus = skipButton.hasFocus()
                        skipButton.visibility = View.GONE
                        if (returnFocus) {
                            view.findViewById<View>(
                                androidx.media3.ui.R.id.exo_play_pause
                            )?.requestFocus()
                        }
                    } else {
                        skipButton.text = seg.label + " ▶"
                        skipButton.tag = seg.end
                        skipButton.visibility = View.VISIBLE
                    }
                    updatePlayerFocusNavigation()
                }
                handler.postDelayed(this, 500)
            }
        }
        val nextEpisodeCountdownTick = object : Runnable {
            override fun run() {
                if (!nextEpisodeCountdownActive || nextEpisodeCountdownCancelled) return
                countdownSecondsRemaining--
                if (NextEpisodeAutoPlayPolicy.shouldStart(
                        hasNextEpisode = NextEpisodeAutoPlayPolicy.hasNextEpisode(nextEpisodeLabel),
                        cancelled = nextEpisodeCountdownCancelled,
                        secondsRemaining = countdownSecondsRemaining
                    )
                ) {
                    nextEpisodeCountdownActive = false
                    autoNextRequested = true
                    nextEpisodeStatus.text = "Abrindo próximo episódio…"
                    dialog.dismiss()
                    return
                }
                nextEpisodeStatus.text =
                    "Próximo: $nextEpisodeLabel em ${countdownSecondsRemaining}s"
                handler.postDelayed(this, 1_000)
            }
        }
        fun showPlaybackFinishedWithoutNextEpisode() {
            finishedWithoutNextEpisode = true
            nextEpisodeStatus.text = "Episódio concluído · Não há próximo episódio disponível"
            nextEpisodeButton.text = "Fechar player"
            cancelNextEpisodeButton.visibility = View.GONE
            nextEpisodePanel.visibility = View.VISIBLE
            updatePlayerFocusNavigation()
            view.showController()
            nextEpisodeButton.requestFocus()
        }
        fun startNextEpisodeCountdown() {
            if (!NextEpisodeAutoPlayPolicy.hasNextEpisode(nextEpisodeLabel) ||
                nextEpisodeCountdownActive ||
                nextEpisodeCountdownCancelled
            ) {
                return
            }
            finishedWithoutNextEpisode = false
            nextEpisodeButton.text = "Reproduzir agora"
            cancelNextEpisodeButton.visibility = View.VISIBLE
            nextEpisodeCountdownActive = true
            countdownSecondsRemaining = NextEpisodeAutoPlayPolicy.COUNTDOWN_SECONDS
            nextEpisodeStatus.text =
                "Próximo: $nextEpisodeLabel em ${countdownSecondsRemaining}s"
            nextEpisodePanel.visibility = View.VISIBLE
            updatePlayerFocusNavigation()
            view.showController()
            nextEpisodeButton.requestFocus()
            handler.postDelayed(nextEpisodeCountdownTick, 1_000)
        }
        nextEpisodeButton.setOnClickListener {
            if (finishedWithoutNextEpisode) {
                dialog.dismiss()
                return@setOnClickListener
            }
            if (!nextEpisodeCountdownActive ||
                nextEpisodeCountdownCancelled
            ) {
                return@setOnClickListener
            }
            nextEpisodeCountdownActive = false
            autoNextRequested = true
            handler.removeCallbacks(nextEpisodeCountdownTick)
            nextEpisodeStatus.text = "Abrindo próximo episódio…"
            dialog.dismiss()
        }
        fun cancelNextEpisodeCountdown() {
            val returnFocus = nextEpisodeButton.hasFocus() || cancelNextEpisodeButton.hasFocus()
            nextEpisodeCountdownCancelled = true
            nextEpisodeCountdownActive = false
            handler.removeCallbacks(nextEpisodeCountdownTick)
            nextEpisodePanel.visibility = View.GONE
            updatePlayerFocusNavigation()
            if (returnFocus) {
                view.findViewById<View>(androidx.media3.ui.R.id.exo_play_pause)?.requestFocus()
            }
        }
        cancelNextEpisodeButton.setOnClickListener {
            cancelNextEpisodeCountdown()
        }
        dialog.setOnKeyListener { _, keyCode, event ->
            val dismissCountdown = keyCode == KeyEvent.KEYCODE_BACK &&
                NextEpisodeAutoPlayPolicy.shouldDismissCountdownOnBack(
                    panelVisible = nextEpisodePanel.visibility == View.VISIBLE,
                    countdownActive = nextEpisodeCountdownActive && !nextEpisodeCountdownCancelled
                )
            if (!dismissCountdown) {
                false
            } else {
                // Consome DOWN e UP: um único Voltar fecha somente o aviso, sem
                // deixar o Dialog dispensar o player que já terminou de tocar.
                if (event.action == KeyEvent.ACTION_UP) cancelNextEpisodeCountdown()
                true
            }
        }
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                playbackTelemetry.resetForMediaItem(SystemClock.elapsedRealtime())
                playerDiagnostics.resetForMediaItem()
                publishPlayerDiagnostics(playerDiagnostics.currentSnapshot())
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                playbackTelemetry.onPlayWhenReadyChanged(
                    playWhenReady,
                    player.playbackState,
                    SystemClock.elapsedRealtime()
                )
                publishPlayerProgress()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                playbackTelemetry.onPlaybackStateChanged(
                    playbackState,
                    player.playWhenReady,
                    SystemClock.elapsedRealtime()
                )?.let { duration ->
                    reportSlowPlayback("android.exoplayer.analytics.rebuffering", duration)
                }
                if (playbackState == Player.STATE_ENDED) {
                    playbackEnded = true
                    publishPlayerProgress(ended = true)
                    if (NextEpisodeAutoPlayPolicy.shouldShowCompletionExit(
                            playbackEnded = true,
                            hasNextEpisode = NextEpisodeAutoPlayPolicy.hasNextEpisode(
                                nextEpisodeLabel
                            )
                        )
                    ) {
                        showPlaybackFinishedWithoutNextEpisode()
                    } else {
                        startNextEpisodeCountdown()
                    }
                }
            }
        })
        val frame = FrameLayout(playerActivity)
        frame.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        val buttonParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        )
        val margin = (24 * density).toInt()
        buttonParams.setMargins(margin, margin, 0, 0)
        frame.addView(skipButton, buttonParams)
        val audioButtonParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        )
        audioButtonParams.setMargins(0, margin, margin, 0)
        frame.addView(audioButton, audioButtonParams)
        val subtitleButtonParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        )
        subtitleButtonParams.setMargins(0, margin + (56 * density).toInt(), margin, 0)
        frame.addView(subtitleButton, subtitleButtonParams)
        val nextEpisodePanelParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        )
        nextEpisodePanelParams.setMargins(margin, 0, margin, (104 * density).toInt())
        frame.addView(nextEpisodePanel, nextEpisodePanelParams)
        val gestureFeedback = TextView(playerActivity).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            setBackgroundColor(0x99000000.toInt())
            gravity = Gravity.CENTER
            setPadding(
                (16 * density).toInt(),
                (8 * density).toInt(),
                (16 * density).toInt(),
                (8 * density).toInt()
            )
            visibility = View.GONE
            isFocusable = false
        }
        frame.addView(
            gestureFeedback,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        dialog.setContentView(
            frame,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        var errorMessage: String? = null
        val subtitleFiles = mutableListOf<File>()
        var answered = false
        var touchGestures: PlayerTouchGestures? = null
        var activityLifecycleCallbacksRegistered = false
        lateinit var activityLifecycleCallbacks: Application.ActivityLifecycleCallbacks
        fun answer() {
            if (answered) return
            answered = true
            publishPlayerProgress(playbackEnded)
            progressPublishingActive = false
            PlayerPictureInPictureBridge.detach(player)
            view.setOnTouchListener(null)
            touchGestures?.release()
            handler.removeCallbacks(progressTick)
            if (activityLifecycleCallbacksRegistered) {
                playerActivity.application.unregisterActivityLifecycleCallbacks(
                    activityLifecycleCallbacks
                )
                activityLifecycleCallbacksRegistered = false
            }
            handler.removeCallbacks(skipTick)
            handler.removeCallbacks(nextEpisodeCountdownTick)
            val position = player.currentPosition.coerceAtLeast(0L)
            val duration = player.duration.takeIf { it > 0L } ?: 0L
            view.player = null
            player.release()
            subtitleFiles.forEach { it.delete() }
            subtitleFiles.clear()
            if (errorMessage != null) {
                invoke.reject(errorMessage!!)
            } else {
                invoke.resolve(
                    JSObject().apply {
                        put("positionMs", position)
                        put("durationMs", duration)
                        put("ended", playbackEnded)
                        put("autoNext", autoNextRequested)
                    }
                )
            }
        }
        val activityDestroyGuard = PlayerActivityDestroyGuard(playerActivity) {
            // A destroyed Activity cannot host this PlayerView anymore. Dismiss when possible,
            // then release even if WindowManager has already removed the dialog's decor.
            runCatching {
                if (dialog.isShowing) dialog.dismiss()
            }.onFailure { error ->
                Log.w(
                    "CineHubPlayerLifecycle",
                    "stage=activity_destroy result=dialog_dismiss_failed",
                    error
                )
            }
            answer()
        }
        activityLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) {
                activityDestroyGuard.onActivityDestroyed(activity)
            }
        }
        playerActivity.application.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)
        activityLifecycleCallbacksRegistered = true

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val classification = PlaybackErrorPolicy.classify(error.errorCode)
                reportTelemetry(
                    classification.message,
                    classification.phase,
                    classification.codeRef,
                    "PlaybackException"
                )
                errorMessage = friendlyMessage(error)
                dialog.dismiss()
            }
        })
        dialog.setOnDismissListener { answer() }
        PlayerPictureInPictureBridge.attach(
            activity = playerActivity,
            player = player,
            playerView = view,
            overlayControls = listOf(skipButton, audioButton, subtitleButton, nextEpisodePanel)
        )
        dialog.show()
        dialog.window?.let(PlayerFullscreenWindowPolicy::apply)
        touchGestures = dialog.window?.let { window ->
            PlayerTouchGestures(
                window = window,
                playerView = view,
                player = player,
                feedback = gestureFeedback
            ).also { view.setOnTouchListener(it) }
        }
        view.requestFocus()
        handler.post(skipTick)

        val item = MediaItem.Builder().setUri(args.url)
        val subtitleConfigurations = mutableListOf<MediaItem.SubtitleConfiguration>()
        try {
            val subtitleArray = args.subtitles?.let { JSONArray(it) } ?: JSONArray()
            for (index in 0 until subtitleArray.length()) {
                val subtitle = subtitleArray.optJSONObject(index) ?: continue
                val encoded = subtitle.optString("data")
                if (encoded.isBlank()) continue
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                if (bytes.isEmpty()) continue
                val file = File.createTempFile("cinehub-subtitle-", ".vtt", playerActivity.cacheDir)
                file.writeBytes(bytes)
                subtitleFiles.add(file)
                val language =
                    subtitle.optString("language", "und").takeIf { it.isNotBlank() } ?: "und"
                val label =
                    subtitle.optString("label", "Legenda " + (index + 1)).takeIf { it.isNotBlank() }
                        ?: "Legenda " + (index + 1)
                val isDefault = subtitle.optBoolean("isDefault", false)
                subtitleConfigurations.add(
                    MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(file))
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setLanguage(language)
                        .setLabel(label)
                        .setSelectionFlags(if (isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                        .build()
                )
            }
        } catch (e: Exception) {
            reportTelemetry(
                "falha player android",
                "subtitle_configuration",
                "android.exoplayer.subtitles.configure",
                e.javaClass.simpleName
            )
            android.util.Log.w(
                "CineHubExoPlayer",
                "Não foi possível preparar uma ou mais legendas externas",
                e
            )
        }
        if (subtitleConfigurations.isNotEmpty()) {
            item.setSubtitleConfigurations(
                subtitleConfigurations
            )
        }
        try {
            player.setMediaItem(item.build())
        } catch (e: Exception) {
            reportTelemetry(
                "falha player android",
                "media_item_setup",
                "android.exoplayer.media_item.set",
                e.javaClass.simpleName
            )
            errorMessage = "não foi possível preparar a mídia para reprodução"
            dialog.dismiss()
            return
        }
        if (preferences.getBoolean("subtitlesDisabled", args.subtitlesDisabled)) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
            subtitleButton.text = "Legendas: desativadas ▾"
        }
        if (args.startMs > 0) {
            try {
                player.seekTo(args.startMs)
            } catch (e: Exception) {
                reportTelemetry(
                    "falha player android",
                    "seek",
                    "android.exoplayer.player.seek",
                    e.javaClass.simpleName
                )
                errorMessage = "não foi possível posicionar a reprodução"
                dialog.dismiss()
                return
            }
        }
        try {
            player.prepare()
        } catch (e: Exception) {
            reportTelemetry(
                "falha player android",
                "prepare",
                "android.exoplayer.player.prepare",
                e.javaClass.simpleName
            )
            errorMessage = "não foi possível preparar a reprodução"
            dialog.dismiss()
            return
        }
        player.playWhenReady = true
        publishPlayerProgress()
        handler.postDelayed(progressTick, 1_000)
    }

    private fun reportSlowPlayback(codeRef: String, durationMs: Long) {
        reportTelemetry(
            "anomalia player lento",
            "playback_runtime",
            codeRef,
            level = "WARN",
            durationMs = durationMs,
            source = "slow_operation"
        )
    }

    private fun parseSkips(json: String?): List<Skip> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Skip(o.getString("type"), o.getDouble("start"), o.getDouble("end"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun friendlyMessage(error: PlaybackException): String {
        val detail = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED ->
                "conexão sem criptografia bloqueada pelo sistema"
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "falha de rede ao baixar o vídeo. Verifique a conexão"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "o servidor recusou o vídeo"
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "o vídeo não foi encontrado no servidor"
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ->
                "formato de contêiner não suportado ou arquivo danificado"
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                "codec sem suporte neste aparelho"
            else -> "erro de reprodução"
        }
        return "O Android não conseguiu tocar: $detail (${error.errorCodeName})"
    }
}
