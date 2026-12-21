package com.cinehub.exoplayer

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView

/**
 * Utilities for retiring the Tauri runtime WebView when Android replaces its host Activity.
 *
 * Tauri 2 keeps plugin instances process-wide and does not call Plugin.load() again for a
 * replacement WebView. The ExoPlayer plugin therefore discovers the new WebView from the
 * recreated Tauri Activity and explicitly rebinds its session bridge.
 */
internal object ComposeRuntimeWebViewLifecycle {
    private const val RETIRE_SCRIPT = "window.__CINEHUB_RETIRE_RUNTIME__?.();"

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
     * Remove and destroy the old WebView before WryActivity.onDestroy() runs.
     * Tauri's native teardown still receives the Activity lifecycle callback afterwards.
     */
    fun destroy(webView: WebView) {
        runCatching { webView.stopLoading() }
        runCatching {
            (webView.parent as? ViewGroup)?.removeView(webView)
        }
        runCatching { webView.destroy() }
    }
}
