package com.cinehub.exoplayer

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class CineHubPlatformDetectionTest {
    @Test
    fun activityDetectsLeanbackFeatureWithoutChangingMobileClassification() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val expected = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        val intent =
            Intent(context, CineHubComposeShellActivity::class.java)
                .putExtra(
                    CineHubComposeShellActivity.EXTRA_SETTINGS_PAYLOAD,
                    """{"theme":"system"}"""
                )

        ActivityScenario.launch<CineHubComposeShellActivity>(intent).use { scenario ->
            scenario.onActivity { activity ->
                assertEquals(
                    "A seleção de experiência deve seguir a feature oficial " +
                        "LEANBACK do dispositivo",
                    expected,
                    activity.isGoogleTvDevice
                )
            }
        }
    }
}
