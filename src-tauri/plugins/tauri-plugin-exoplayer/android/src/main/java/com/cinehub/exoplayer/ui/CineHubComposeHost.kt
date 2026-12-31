package com.cinehub.exoplayer.ui

import android.app.Activity
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy

/**
 * Native Compose root mounted by the generated Tauri MainActivity.
 *
 * Android's Tauri configuration intentionally has no WebView windows. Tauri still owns
 * Rust initialization and the Activity lifecycle; Compose owns the visible Android UI.
 */
object CineHubComposeHost {
    @JvmStatic
    fun create(activity: Activity): View =
        ComposeView(activity).apply {
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed,
            )
            setContent {
                CineHubNativeApp()
            }
        }
}
