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
    fun closeReturnsFocusToFeatured() {
        assertEquals(
            ComposeShellFocusPolicy.Node.FEATURED,
            ComposeShellFocusPolicy.next(
                ComposeShellFocusPolicy.Node.CLOSE,
                ComposeShellFocusPolicy.Direction.DOWN,
            ),
        )
    }

    @Test
    fun everyUnsupportedEdgeRemainsUnspecified() {
        ComposeShellFocusPolicy.Node.entries.forEach { node ->
            ComposeShellFocusPolicy.Direction.entries.forEach { direction ->
                val isExplicitEdge = when (node) {
                    ComposeShellFocusPolicy.Node.FEATURED ->
                        direction == ComposeShellFocusPolicy.Direction.UP ||
                            direction == ComposeShellFocusPolicy.Direction.DOWN
                    ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE ->
                        direction == ComposeShellFocusPolicy.Direction.UP
                    ComposeShellFocusPolicy.Node.CLOSE ->
                        direction == ComposeShellFocusPolicy.Direction.DOWN
                }
                if (!isExplicitEdge) {
                    assertNull(ComposeShellFocusPolicy.next(node, direction))
                }
            }
        }
    }
}
