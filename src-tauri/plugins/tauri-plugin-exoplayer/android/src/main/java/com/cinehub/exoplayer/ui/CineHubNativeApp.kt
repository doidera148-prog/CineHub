package com.cinehub.exoplayer.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
fun CineHubNativeApp() {
    val context = LocalContext.current

    if (isTelevision(context)) {
        CineHubTvRoot()
    } else {
        CineHubMobileRoot()
    }
}

private fun isTelevision(context: Context): Boolean {
    val hasLeanback = context.packageManager.hasSystemFeature(
        PackageManager.FEATURE_LEANBACK,
    )
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return hasLeanback || uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}
