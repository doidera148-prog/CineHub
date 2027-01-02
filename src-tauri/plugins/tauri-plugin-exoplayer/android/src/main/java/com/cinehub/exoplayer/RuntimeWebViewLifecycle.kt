package com.cinehub.exoplayer

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView

/**
 * Utilities for retiring the Tauri runtime WebView when Android replaces its host Activity.
 *
 * Tauri 2 keeps plugin instances process-wide and does not call Plugin.load() again for a
 * replacement WebView. The ExoPlayer plugin therefore discovers the new WebView from the
 * recreated Tauri Activity and rebinds the replacement WebView without retaining the retired surface.
 */
internal object RuntimeWebViewLifecycle {
    private const val RETIRE_SCRIPT = "window.__CINEHUB_RETIRE_RUNTIME__?.() === true"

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

    /** Best-effort JS cleanup; the callback is useful for testing the page-side hook itself. */
    fun retire(webView: WebView, onRetired: ((Boolean) -> Unit)? = null) {
        try {
            webView.evaluateJavascript(RETIRE_SCRIPT) { result ->
                onRetired?.invoke(result == "true")
            }
        } catch (_: Exception) {
            onRetired?.invoke(false)
        }
    }

    /**
     * Hides and removes the old surface, requests page-side retirement, then destroys the
     * WebView synchronously. This must finish inside onActivityPreDestroyed, before
     * WryActivity.onDestroy() tears down its native WebView references.
     */
    fun retireAndDestroy(webView: WebView, onDestroyed: ((Boolean) -> Unit)? = null) {
        runCatching { webView.visibility = View.INVISIBLE }
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
        }

        // JavaScript retirement is best-effort; destroy() below is the definitive stop boundary.
        retire(webView)
        onDestroyed?.invoke(destroy(webView))
    }

    /** Removes and destroys a WebView on the main thread before the owning Activity is torn down. */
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
