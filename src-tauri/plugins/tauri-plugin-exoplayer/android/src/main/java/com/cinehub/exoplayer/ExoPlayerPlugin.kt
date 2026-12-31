package com.cinehub.exoplayer

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.media.MediaCodecList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.webkit.WebView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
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
import app.tauri.annotation.Command
import app.tauri.annotation.InvokeArg
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import app.tauri.plugin.Plugin
import app.tauri.plugin.PluginManager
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

    /** Trechos para pular, como JSON: [{"type":"intro","start":5,"end":90}, ...] (opcional). */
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

/** Reprodutor nativo Media3 para Android; a interface principal pertence ao WebView Tauri. */
@TauriPlugin
class ExoPlayerPlugin(activity: Activity) : Plugin(activity) {
    private companion object {
        const val RUNTIME_TAG = "CineHubRuntime"
    }

    private val hostActivityClassName = activity.javaClass.name

    @Volatile
    private var hostActivityReference: WeakReference<Activity>? = WeakReference(activity)

    @Volatile
    private var diagnosticWebViewReference: WeakReference<WebView>? = null

    @Volatile
    private var runtimeLifecycleCallbacks: Application.ActivityLifecycleCallbacks? = null

    // Weak keys/values let API 28's post-destroy fallback still find the WebView belonging
    // to the Activity being destroyed, even if a replacement Activity has already rebound.
    private val runtimeWebViewsByActivity = WeakHashMap<Activity, WeakReference<WebView>>()

    private fun currentHostActivity(): Activity? = hostActivityReference?.get()?.takeIf {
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
                bindRuntimeWebView(activity, "activity_post_resumed")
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
        suppliedWebView: WebView? = null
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
            ?: RuntimeWebViewLifecycle.findWebViews(activity.window.decorView)
        val webView = webViews.firstOrNull()
        if (webView == null) {
            Log.w(RUNTIME_TAG, "stage=runtime_webview_rebind result=deferred source=$source")
            return
        }
        if (webViews.size > 1) {
            Log.w(
                RUNTIME_TAG,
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
            RuntimeWebViewLifecycle.retire(previousWebView)
        }
        diagnosticWebViewReference = WeakReference(webView)

        Log.i(
            RUNTIME_TAG,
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
            RuntimeWebViewLifecycle.findWebViews(activity.window.decorView) +
                listOfNotNull(trackedWebView)
            ).distinctBy { System.identityHashCode(it) }
        webViews.forEach { webView ->
            // ExoPlayerPlugin.onWebViewDestroyed() performs the WebView teardown and notifies
            // every process-wide Tauri plugin, including AppPlugin's channels and Back callback.
            PluginManager.onWebViewDestroyed(webView)
        }

        if (hostActivityReference?.get() === activity) {
            hostActivityReference = null
        }
        Log.i(
            RUNTIME_TAG,
            "stage=runtime_webview_cleanup source=$source destroyed=${webViews.size}"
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

    /** Mantém o vínculo do WebView Tauri e libera seu runtime ao ser substituído/destruído. */
    override fun load(webView: WebView) {
        Log.i(RUNTIME_TAG, "stage=plugin_load_entered")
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
            Log.e(
                RUNTIME_TAG,
                "stage=plugin_load result=deferred reason=host_activity_unavailable"
            )
            diagnosticWebViewReference = WeakReference(webView)
            return
        }
        // Do not wait for Activity callbacks to discover a WebView in decorView: Wry supplies
        // the exact newly created instance through PluginManager.onWebViewCreated().
        // bindRuntimeWebView() must observe the previous host identity before replacing it.
        bindRuntimeWebView(activity, "plugin_webview_created", webView)
        Log.i(RUNTIME_TAG, "stage=plugin_load_completed")
    }

    override fun onWebViewDestroyed(webView: WebView) {
        if (currentDiagnosticWebView() === webView) {
            diagnosticWebViewReference = null
        }
        // The manager calls this before a replacement is loaded. Destroy here so a WebView
        // replaced without Activity recreation cannot keep an orphaned JavaScript realm alive.
        RuntimeWebViewLifecycle.retireAndDestroy(webView) { destroyed ->
            Log.i(
                RUNTIME_TAG,
                "stage=runtime_webview_destroyed source=plugin_manager destroyed=$destroyed"
            )
        }
        super.onWebViewDestroyed(webView)
    }

    override fun onWebViewReplaced() {
        diagnosticWebViewReference = null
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
        val playerActivity = currentHostActivity()
        if (playerActivity == null) {
            invoke.reject("Nenhuma Activity Android está disponível para abrir o player")
            return
        }

        val renderers = DefaultRenderersFactory(playerActivity)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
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
        } catch (error: Exception) {
            reportTelemetry(
                "falha player android",
                "player_initialization",
                "android.exoplayer.player.build",
                error.javaClass.simpleName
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

        // The player surface remains; every interactive Android playback control is retired.
        val playerView = PlayerView(playerActivity).apply {
            this.player = player
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            keepScreenOn = true
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
        }
        val dialog = Dialog(playerActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.setContentView(
            playerView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val handler = Handler(Looper.getMainLooper())
        val playbackSessionId = args.progressSessionId?.takeIf {
            it.matches(Regex("[A-Za-z0-9_-]{16,64}"))
        }
        var playbackEnded = false
        var progressPublishingActive = true
        fun publishPlayerProgress(ended: Boolean = playbackEnded) {
            if (!progressPublishingActive) return
            val playbackId = playbackSessionId ?: return
            val webView = currentDiagnosticWebView() ?: return
            val payload = org.json.JSONObject()
                .put("playbackId", playbackId)
                .put("positionMs", player.currentPosition.coerceAtLeast(0L))
                .put("durationMs", player.duration.takeIf { it > 0L } ?: 0L)
                .put("paused", !player.playWhenReady)
                .put("ended", ended)
            val script =
                "window.dispatchEvent(new CustomEvent(" +
                    "'cinehub:native-player-progress',{detail:$payload}))"
            webView.post {
                if (currentDiagnosticWebView() === webView) {
                    webView.evaluateJavascript(script, null)
                }
            }
        }
        val progressTick = object : Runnable {
            override fun run() {
                if (!progressPublishingActive) return
                publishPlayerProgress()
                handler.postDelayed(this, 1_000)
            }
        }

        var errorMessage: String? = null
        val subtitleFiles = mutableListOf<File>()
        var answered = false
        var activityLifecycleCallbacksRegistered = false
        lateinit var activityLifecycleCallbacks: Application.ActivityLifecycleCallbacks
        fun answer() {
            if (answered) return
            answered = true
            publishPlayerProgress(playbackEnded)
            progressPublishingActive = false
            handler.removeCallbacks(progressTick)
            if (activityLifecycleCallbacksRegistered) {
                playerActivity.application.unregisterActivityLifecycleCallbacks(
                    activityLifecycleCallbacks
                )
                activityLifecycleCallbacksRegistered = false
            }
            val position = player.currentPosition.coerceAtLeast(0L)
            val duration = player.duration.takeIf { it > 0L } ?: 0L
            playerView.player = null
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
                        put("autoNext", false)
                    }
                )
            }
        }

        val activityDestroyGuard = PlayerActivityDestroyGuard(playerActivity) {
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
                    dialog.dismiss()
                }
            }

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
        playerActivity.application.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)
        activityLifecycleCallbacksRegistered = true
        dialog.show()
        dialog.window?.let(PlayerFullscreenWindowPolicy::apply)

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
        } catch (error: Exception) {
            reportTelemetry(
                "falha player android",
                "subtitle_configuration",
                "android.exoplayer.subtitles.configure",
                error.javaClass.simpleName
            )
            Log.w(
                "CineHubExoPlayer",
                "Não foi possível preparar uma ou mais legendas externas",
                error
            )
        }
        if (subtitleConfigurations.isNotEmpty()) {
            item.setSubtitleConfigurations(subtitleConfigurations)
        }

        if (preferences.getBoolean("subtitlesDisabled", args.subtitlesDisabled)) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        }

        try {
            player.setMediaItem(item.build())
            if (args.startMs > 0) player.seekTo(args.startMs)
            player.prepare()
            player.playWhenReady = true
            publishPlayerProgress()
            handler.postDelayed(progressTick, 1_000)
        } catch (error: Exception) {
            reportTelemetry(
                "falha player android",
                "player_setup",
                "android.exoplayer.player.prepare",
                error.javaClass.simpleName
            )
            errorMessage = friendlyMessage(
                error as? PlaybackException ?: PlaybackException(
                    "falha ao preparar reprodução",
                    error,
                    androidx.media3.common.PlaybackException.ERROR_CODE_UNSPECIFIED
                )
            )
            dialog.dismiss()
        }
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
