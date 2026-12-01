package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme

/** Debug-only host that exercises the first-run native diagnostics consent surface. */
class ComposeTelemetryConsentHostActivity : ComponentActivity() {
    internal var decisionResult: Boolean? = null
        private set

    companion object {
        const val EXTRA_DECISION = "com.cinehub.exoplayer.test.TELEMETRY_CONSENT_DECISION"

        @Volatile
        var lastDecision: Boolean? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                CineHubComposeTelemetryConsent { allowed ->
                    decisionResult = allowed
                    lastDecision = allowed
                    setResult(
                        Activity.RESULT_OK,
                        Intent().putExtra(EXTRA_DECISION, allowed),
                    )
                    finish()
                }
            }
        }
    }
}
