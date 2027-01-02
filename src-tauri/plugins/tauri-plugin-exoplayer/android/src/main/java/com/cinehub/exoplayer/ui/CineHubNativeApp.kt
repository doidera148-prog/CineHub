package com.cinehub.exoplayer.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.cinehub.exoplayer.data.addons.AddonOperationResult

@Composable
fun CineHubNativeApp() {
    val context = LocalContext.current
    var retryToken by remember { mutableStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var syncError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(retryToken) {
        ready = false
        syncError = null
        try {
            when (val result = CineHubNativeAddonStore.loadAndSync()) {
                is AddonOperationResult.Synchronized -> ready = true
                is AddonOperationResult.DurableStateSyncPending -> ready = true
                is AddonOperationResult.Failed -> {
                    syncError = result.cause.message
                        ?: "Não foi possível carregar os addons."
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            syncError = error.message ?: "Não foi possível inicializar o armazenamento local."
        } catch (error: LinkageError) {
            syncError = error.message ?: "O backend nativo não está disponível."
        }
    }

    MaterialTheme {
        when {
            ready -> {
                if (isTelevision(context)) {
                    CineHubTvRoot()
                } else {
                    CineHubMobileRoot()
                }
            }
            else -> Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (syncError == null) {
                    CircularProgressIndicator()
                    Text("Preparando biblioteca…")
                } else {
                    Text(syncError.orEmpty())
                    Button(onClick = { retryToken++ }) {
                        Text("Tentar novamente")
                    }
                }
            }
        }
    }
}

private fun isTelevision(context: Context): Boolean {
    val hasLeanback = context.packageManager.hasSystemFeature(
        PackageManager.FEATURE_LEANBACK
    )
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return hasLeanback || uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
}
