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
        const val EXTRA_STREAMS_PAYLOAD = "com.cinehub.exoplayer.test.STREAMS_PAYLOAD"
    }

    internal var selectionResultCode: Int = Activity.RESULT_CANCELED
        private set
    internal var selectionResultData: Intent? = null
        private set

    private val detailLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result: ActivityResult ->
            selectionResultCode = result.resultCode
            selectionResultData = result.data
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(FrameLayout(this))

        if (savedInstanceState == null) {
            val streamsPayload = intent.getStringExtra(EXTRA_STREAMS_PAYLOAD)
            val detailPayload = intent.getStringExtra(EXTRA_PAYLOAD)
            val targetIntent =
                when {
                    !streamsPayload.isNullOrBlank() ->
                        Intent(this, CineHubComposeShellActivity::class.java)
                            .putExtra(
                                CineHubComposeShellActivity.EXTRA_STREAMS_PAYLOAD,
                                streamsPayload
                            )
                    !detailPayload.isNullOrBlank() ->
                        Intent(this, CineHubComposeShellActivity::class.java)
                            .putExtra(
                                CineHubComposeShellActivity.EXTRA_DETAIL_PAYLOAD,
                                detailPayload
                            )
                    else -> error("A detail or streams payload is required for this test host")
                }
            detailLauncher.launch(targetIntent)
        }
    }
}
