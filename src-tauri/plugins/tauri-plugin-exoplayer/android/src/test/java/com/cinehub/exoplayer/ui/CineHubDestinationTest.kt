package com.cinehub.exoplayer.ui

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CineHubDestinationTest {
    @Test
    fun everyDestinationHasUniquePresentationAndStableSerializedIdentity() {
        val destinations = CineHubDestination.entries
        val serializer = CineHubDestination.serializer()

        assertTrue(destinations.all { it.title.isNotBlank() })
        assertEquals(destinations.size, destinations.map { it.title }.toSet().size)

        val encoded = destinations.map { destination ->
            Json.encodeToString(serializer, destination)
        }
        val decoded = encoded.map { value ->
            Json.decodeFromString(serializer, value)
        }

        assertEquals(destinations, decoded)
    }

    @Test
    fun mobileNavigationKeepsFiveShortDestinationsAndMovesSettingsToTheTopBar() {
        assertEquals(
            listOf(
                CineHubDestination.HOME,
                CineHubDestination.MOVIES,
                CineHubDestination.SEARCH,
                CineHubDestination.LIBRARY,
                CineHubDestination.ADDONS
            ),
            mobileTopLevelDestinations
        )
        assertEquals(5, mobileTopLevelDestinations.size)
        assertFalse(CineHubDestination.SETTINGS in mobileTopLevelDestinations)
    }

    @Test
    fun homeHubProvidesAllMediaCategoriesWithoutExpandingMobileNavigation() {
        assertEquals(
            listOf(
                CineHubDestination.MOVIES,
                CineHubDestination.SERIES,
                CineHubDestination.ANIME
            ),
            homeCategoryDestinations
        )
        assertTrue(homeCategoryDestinations.all { it in CineHubDestination.entries })
        assertEquals(5, mobileTopLevelDestinations.size)
    }

    @Test
    fun selectingHomeCategoryPushesAndBackReturnsToHome() {
        val backStack = mutableListOf<NavKey>(CineHubDestination.HOME)

        selectHomeCategory(backStack, CineHubDestination.SERIES)
        assertEquals(
            listOf(CineHubDestination.HOME, CineHubDestination.SERIES),
            backStack
        )

        backStack.removeAt(backStack.lastIndex)
        assertEquals(listOf(CineHubDestination.HOME), backStack)

        selectHomeCategory(backStack, CineHubDestination.ANIME)
        selectHomeCategory(backStack, CineHubDestination.ANIME)
        assertEquals(
            listOf(CineHubDestination.HOME, CineHubDestination.ANIME),
            backStack
        )
    }

    @Test
    fun selectingTopLevelDestinationReplacesTheRootWithoutGrowingTheStack() {
        val backStack = mutableListOf<NavKey>(
            CineHubDestination.HOME,
            CineHubDestination.MOVIES
        )

        selectTopLevelDestination(backStack, CineHubDestination.SEARCH)

        assertEquals(listOf(CineHubDestination.SEARCH), backStack)

        selectTopLevelDestination(backStack, CineHubDestination.SEARCH)

        assertEquals(listOf(CineHubDestination.SEARCH), backStack)
    }
}
