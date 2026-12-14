package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposePlatformHooksTest {
    @Test
    fun backWithoutSessionFinishesOnlyTheComposeActivity() {
        assertEquals(
            ComposePlatformHooks.BackAction.FINISH_ACTIVITY,
            ComposePlatformHooks.resolveBackAction(null, "home")
        )
    }

    @Test
    fun backFromNestedScreenNavigatesWithinTheActiveSession() {
        assertEquals(
            ComposePlatformHooks.BackAction.NAVIGATE_BACK,
            ComposePlatformHooks.resolveBackAction("session-1234567890123456", "settings")
        )
    }

    @Test
    fun backFromHomeExitsTheActiveSession() {
        assertEquals(
            ComposePlatformHooks.BackAction.EXIT_SESSION,
            ComposePlatformHooks.resolveBackAction("session-1234567890123456", "home")
        )
    }

    @Test
    fun backFromUnknownNonHomeRouteStillUsesSessionNavigation() {
        assertEquals(
            ComposePlatformHooks.BackAction.NAVIGATE_BACK,
            ComposePlatformHooks.resolveBackAction("session-1234567890123456", "unknown")
        )
    }
}
