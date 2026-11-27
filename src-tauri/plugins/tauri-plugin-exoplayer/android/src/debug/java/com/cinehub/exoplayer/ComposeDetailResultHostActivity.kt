package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts

/**
 * Debug-only parent Activity for instrumented tests.
 * This is installed in the target app UID so it can launch the private Compose Activity.
 */
class ComposeDetailResultHostActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PAYLOAD = "com.cinehub.exoplayer.test.DETAIL_PAYLOAD"
    }

    internal var selectionResultCode: Int = Activity.RESULT_CANCELED
        private set
    internal var selectionResultData: Intent? = null
        private set

    private val detailLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result: ActivityResult ->
        selectionResultCode = result.resultCode
        selectionResultData = result.data
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this))

        if (savedInstanceState == null) {
            val payload = intent.getStringExtra(EXTRA_PAYLOAD).orEmpty()
            check(payload.isNotBlank()) { "A detail payload is required for this test host" }
            val detailIntent = Intent(this, CineHubComposeShellActivity::class.java)
                .putExtra(CineHubComposeShellActivity.EXTRA_DETAIL_PAYLOAD, payload)
            detailLauncher.launch(detailIntent)
        }
    }
}
