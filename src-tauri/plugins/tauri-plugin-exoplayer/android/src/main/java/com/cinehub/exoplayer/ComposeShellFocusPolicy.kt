package com.cinehub.exoplayer

/** Focus graph for the primary TV controls in the experimental Compose shell. */
internal object ComposeShellFocusPolicy {
    enum class Node { FEATURED, FIRST_CATALOG_TILE, CLOSE }
    enum class Direction { UP, DOWN, LEFT, RIGHT }

    fun next(current: Node, direction: Direction): Node? = when (current) {
        Node.FEATURED -> when (direction) {
            Direction.UP -> Node.CLOSE
            Direction.DOWN -> Node.FIRST_CATALOG_TILE
            Direction.LEFT, Direction.RIGHT -> null
        }
        Node.FIRST_CATALOG_TILE -> when (direction) {
            Direction.UP -> Node.FEATURED
            Direction.DOWN, Direction.LEFT, Direction.RIGHT -> null
        }
        Node.CLOSE -> when (direction) {
            Direction.DOWN -> Node.FEATURED
            Direction.UP, Direction.LEFT, Direction.RIGHT -> null
        }
    }
}
