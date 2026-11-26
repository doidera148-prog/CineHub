package com.cinehub.exoplayer

/**
 * Pure focus rules for the experimental Compose TV shell.
 * The UI still relies on Compose focus traversal; this policy documents and
 * tests the expected directional graph for the primary navigation controls.
 */
internal object ComposeShellFocusPolicy {
    enum class Node { FEATURED, CATALOG, SETTINGS, CLOSE }
    enum class Direction { UP, DOWN, LEFT, RIGHT }

    fun next(current: Node, direction: Direction): Node? = when (current) {
        Node.FEATURED -> when (direction) {
            Direction.UP -> Node.CLOSE
            Direction.DOWN -> Node.CATALOG
            Direction.LEFT, Direction.RIGHT -> null
        }
        Node.CATALOG -> when (direction) {
            Direction.UP -> Node.FEATURED
            Direction.DOWN -> Node.SETTINGS
            Direction.LEFT, Direction.RIGHT -> null
        }
        Node.SETTINGS -> when (direction) {
            Direction.UP -> Node.CATALOG
            Direction.DOWN -> null
            Direction.LEFT -> null
            Direction.RIGHT -> Node.CLOSE
        }
        Node.CLOSE -> when (direction) {
            Direction.UP, Direction.RIGHT -> null
            Direction.DOWN -> Node.FEATURED
            Direction.LEFT -> Node.SETTINGS
        }
    }
}
