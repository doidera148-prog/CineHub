package com.cinehub.exoplayer

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.tauri.plugin.PluginManager

/**
 * Small Activity that mirrors TauriActivity's PluginManager lifecycle forwarding.
 * It lets instrumentation exercise process-wide Tauri plugin instances across recreation.
 */
class TauriPluginLifecycleTestHostActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PluginManager.onCreate(this)
        setContentView(FrameLayout(this))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        PluginManager.onNewIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        PluginManager.onResume(this)
    }

    override fun onPause() {
        super.onPause()
        PluginManager.onPause(this)
    }

    override fun onRestart() {
        super.onRestart()
        PluginManager.onRestart(this)
    }

    override fun onStop() {
        super.onStop()
        PluginManager.onStop(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        PluginManager.onDestroy(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        PluginManager.onConfigurationChanged(newConfig)
    }
}
