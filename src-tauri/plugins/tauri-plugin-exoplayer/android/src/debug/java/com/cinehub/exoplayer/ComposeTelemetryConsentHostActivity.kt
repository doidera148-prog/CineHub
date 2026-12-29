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
    companion object {
        const val EXTRA_DECISION = "com.cinehub.exoplayer.test.TELEMETRY_CONSENT_DECISION"
        const val EXTRA_MESSAGE = "com.cinehub.exoplayer.test.TELEMETRY_CONSENT_MESSAGE"

        @Volatile
        var lastDecision: Boolean? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val message = intent.getStringExtra(EXTRA_MESSAGE).orEmpty()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                ProvideCineHubAdaptiveLayout {
                    CineHubComposeTelemetryConsent(
                        onDecision = { allowed ->
                            lastDecision = allowed
                            setResult(
                                Activity.RESULT_OK,
                                Intent().putExtra(EXTRA_DECISION, allowed)
                            )
                            finish()
                        },
                        message = message
                    )
                }
            }
        }
    }
}
