package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.NavigationDrawer
import androidx.tv.material3.NavigationDrawerItem
import androidx.tv.material3.Text

@Composable
internal fun CineHubTvRoot() {
    val backStack = rememberNavBackStack(CineHubDestination.HOME)
    val selectedDestination = backStack.lastOrNull() as? CineHubDestination
        ?: CineHubDestination.HOME

    MaterialTheme {
        NavigationDrawer(
            modifier = Modifier.fillMaxSize(),
            drawerContent = {
                Column(
                    modifier = Modifier
                        .fillMaxHeight()
                        .selectableGroup()
                ) {
                    Text(
                        text = "CineHub",
                        style = MaterialTheme.typography.headlineLarge
                    )
                    CineHubDestination.entries.forEach { destination ->
                        NavigationDrawerItem(
                            selected = selectedDestination == destination,
                            onClick = {
                                selectTopLevelDestination(backStack, destination)
                            },
                            leadingContent = {
                                Text(text = destination.navigationMark)
                            }
                        ) {
                            Text(text = destination.title)
                        }
                    }
                }
            }
        ) {
            NavDisplay(
                modifier = Modifier.fillMaxSize(),
                backStack = backStack,
                onBack = {
                    if (backStack.size > 1) {
                        backStack.removeAt(backStack.lastIndex)
                    }
                },
                entryProvider = entryProvider {
                    entry<CineHubDestination> { destination ->
                        TvDestinationContent(destination)
                    }
                }
            )
        }
    }
}

@Composable
private fun TvDestinationContent(destination: CineHubDestination) {
    if (destination == CineHubDestination.ADDONS) {
        AddonManagementScreen()
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = destination.title,
                style = MaterialTheme.typography.displayMedium
            )
            Text(
                text = "Esta seção será conectada à camada de dados nativa.",
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}
