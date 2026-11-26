package com.cinehub.exoplayer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComposeShellFocusPolicyTest {
    @Test
    fun featuredConnectsToCloseAndFirstCatalogTile() {
        assertEquals(
            ComposeShellFocusPolicy.Node.CLOSE,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.FEATURED,
                ComposeShellFocusPolicy.Direction.UP,
            ),
        )
        assertEquals(
            ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.FEATURED,
                ComposeShellFocusPolicy.Direction.DOWN,
            ),
        )
    }

    @Test
    fun firstCatalogTileReturnsFocusToFeatured() {
        assertEquals(
            ComposeShellFocusPolicy.Node.FEATURED,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE,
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
                ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE,
                ComposeShellFocusPolicy.Direction.DOWN,
            ),
        )
    }
}
