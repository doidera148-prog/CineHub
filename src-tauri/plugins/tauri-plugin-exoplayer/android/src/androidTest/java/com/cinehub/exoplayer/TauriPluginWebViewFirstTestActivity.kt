package com.cinehub.exoplayer

import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.tauri.plugin.PluginManager

/**
 * Simulates the narrow Wry creation window: a replacement WebView is supplied before
 * TauriActivity reaches its PluginManager.onCreate() call.
 */
class TauriPluginWebViewFirstTestActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this))
    }

    override fun onDestroy() {
        super.onDestroy()
        PluginManager.onDestroy(this)
    }
}
