package com.cinehub.exoplayer.ui

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.app.UiModeManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val destinations = listOf(
    "Início",
    "Filmes",
    "Séries",
    "Animes",
    "Pesquisar",
    "Biblioteca",
    "Addons",
    "Configurações",
)

@Composable
fun CineHubNativeApp() {
    val context = LocalContext.current
    val isTelevision = isTelevisionDevice(context)

    if (isTelevision) {
        CineHubTvRoot(destinations)
    } else {
        CineHubMobileRoot(destinations)
    }
}

private fun isTelevision(context: Context): Boolean {
    val hasLeanback = context.packageManager.hasSystemFeature(
        PackageManager.FEATURE_LEANBACK,
    )
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return hasLeanback || uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}
