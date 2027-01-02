package com.cinehub.exoplayer.ui

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/**
 * Stable, serializable identifiers for Android destinations.
 *
 * Keep presentation labels outside the serialized identity so saved back stacks do not depend
 * on localized strings.
 */
@Serializable
internal enum class CineHubDestination : NavKey {
    HOME,
    MOVIES,
    SERIES,
    ANIME,
    SEARCH,
    LIBRARY,
    ADDONS,
    SETTINGS;

    val title: String
        get() = when (this) {
            HOME -> "Início"
            MOVIES -> "Filmes"
            SERIES -> "Séries"
            ANIME -> "Animes"
            SEARCH -> "Pesquisar"
            LIBRARY -> "Biblioteca"
            ADDONS -> "Addons"
            SETTINGS -> "Configurações"
        }

    val navigationMark: String
        get() = when (this) {
            HOME -> "I"
            MOVIES -> "F"
            SERIES -> "S"
            ANIME -> "A"
            SEARCH -> "P"
            LIBRARY -> "B"
            ADDONS -> "+"
            SETTINGS -> "⚙"
        }
}

internal val homeCategoryDestinations = listOf(
    CineHubDestination.MOVIES,
    CineHubDestination.SERIES,
    CineHubDestination.ANIME
)

internal val mobileTopLevelDestinations = listOf(
    CineHubDestination.HOME,
    CineHubDestination.MOVIES,
    CineHubDestination.SEARCH,
    CineHubDestination.LIBRARY,
    CineHubDestination.ADDONS
)

/**
 * Top-level navigation replaces the current root instead of growing an unbounded back stack.
 * Detail destinations will be pushed separately when their real screens are introduced.
 */
internal fun selectTopLevelDestination(
    backStack: MutableList<NavKey>,
    destination: CineHubDestination
) {
    if (backStack.lastOrNull() == destination) return

    backStack.clear()
    backStack.add(destination)
}

/** Pushes a category from the Home hub so Back returns to Home instead of exiting. */
internal fun selectHomeCategory(
    backStack: MutableList<NavKey>,
    destination: CineHubDestination
) {
    require(destination in homeCategoryDestinations) {
        "Categoria não suportada no hub: ${destination.name}"
    }
    if (backStack.lastOrNull() != destination) {
        backStack.add(destination)
    }
}
