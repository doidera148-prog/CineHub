package com.cinehub.exoplayer

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Utilities for retiring the Tauri runtime WebView when Android replaces its host Activity.
 *
 * Tauri 2 keeps plugin instances process-wide and does not call Plugin.load() again for a
 * replacement WebView. The ExoPlayer plugin therefore discovers the new WebView from the
 * recreated Tauri Activity and explicitly rebinds its session bridge.
 */
internal object ComposeRuntimeWebViewLifecycle {
    private const val RETIRE_SCRIPT = "window.__CINEHUB_RETIRE_RUNTIME__?.() === true"
    private const val DESTROY_FALLBACK_MS = 500L

    private val mainHandler = Handler(Looper.getMainLooper())

    fun findWebViews(root: View): List<WebView> {
        val found = mutableListOf<WebView>()

        fun visit(view: View) {
            if (view is WebView) {
                found += view
                return
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) {
                    visit(view.getChildAt(index))
                }
            }
        }

        visit(root)
        return found
    }

    fun retire(webView: WebView) {
        runCatching {
            webView.evaluateJavascript(RETIRE_SCRIPT, null)
        }
    }

    /**
     * Makes the previous surface non-visible immediately, then retires JavaScript before
     * destroying the WebView. The bounded fallback prevents a missing JS callback from
     * retaining the Activity tree indefinitely during process/lifecycle teardown.
     */
    fun retireAndDestroy(webView: WebView, onDestroyed: ((Boolean) -> Unit)? = null) {
        val destroyed = AtomicBoolean(false)
        fun finish(retired: Boolean) {
            if (destroyed.compareAndSet(false, true)) {
                val destroyedSuccessfully = destroy(webView)
                onDestroyed?.invoke(retired && destroyedSuccessfully)
            }
        }
        val destroyFallback = Runnable { finish(false) }

        runCatching { webView.visibility = View.INVISIBLE }
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
        }

        mainHandler.postDelayed(destroyFallback, DESTROY_FALLBACK_MS)
        try {
            webView.evaluateJavascript(RETIRE_SCRIPT) { result ->
                mainHandler.removeCallbacks(destroyFallback)
                finish(result == "true")
            }
        } catch (_: Exception) {
            mainHandler.removeCallbacks(destroyFallback)
            finish(false)
        }
    }

    /**
     * Removes and destroys a WebView. Call on the main thread before WryActivity.onDestroy().
     * Tauri's native teardown still receives its Activity lifecycle callback afterwards.
     */
    fun destroy(webView: WebView): Boolean {
        runCatching { webView.stopLoading() }
        val detached = runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.parent == null
        }.getOrDefault(false)
        val destroyed = runCatching {
            webView.destroy()
            true
        }.getOrDefault(false)
        return detached && destroyed
    }
}
