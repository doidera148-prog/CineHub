package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerActivityDestroyGuardTest {
    @Test
    fun cleanupRunsOnlyForTheHostActivity() {
        val hostActivity = Any()
        val unrelatedActivity = Any()
        var cleanupCount = 0
        val guard = PlayerActivityDestroyGuard(hostActivity) { cleanupCount++ }

        guard.onActivityDestroyed(unrelatedActivity)

        assertEquals(0, cleanupCount)
    }

    @Test
    fun cleanupRunsAtMostOnceWhenHostActivityIsDestroyed() {
        val hostActivity = Any()
        var cleanupCount = 0
        val guard = PlayerActivityDestroyGuard(hostActivity) { cleanupCount++ }

        guard.onActivityDestroyed(hostActivity)
        guard.onActivityDestroyed(hostActivity)

        assertEquals(1, cleanupCount)
    }
}
