package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeShellFocusPolicyTest {
    @Test
    fun featuredMovesDownToCatalogAndUpToClose() {
        assertEquals(
            ComposeShellFocusPolicy.Node.CATALOG,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.FEATURED,
                ComposeShellFocusPolicy.Direction.DOWN,
            ),
        )
        assertEquals(
            ComposeShellFocusPolicy.Node.CLOSE,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.FEATURED,
                ComposeShellFocusPolicy.Direction.UP,
            ),
        )
    }

    @Test
    fun catalogAndSettingsKeepVerticalNavigationPredictable() {
        assertEquals(
            ComposeShellFocusPolicy.Node.FEATURED,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.CATALOG,
                ComposeShellFocusPolicy.Direction.UP,
            ),
        )
        assertEquals(
            ComposeShellFocusPolicy.Node.SETTINGS,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.CATALOG,
                ComposeShellFocusPolicy.Direction.DOWN,
            ),
        )
        assertEquals(
            ComposeShellFocusPolicy.Node.CATALOG,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.SETTINGS,
                ComposeShellFocusPolicy.Direction.UP,
            ),
        )
    }

    @Test
    fun unsupportedDirectionsDoNotInventFocusTargets() {
        assertNull(
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.FEATURED,
                ComposeShellFocusPolicy.Direction.LEFT,
            ),
        )
        assertNull(
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.SETTINGS,
                ComposeShellFocusPolicy.Direction.DOWN,
            ),
        )
    }
}
