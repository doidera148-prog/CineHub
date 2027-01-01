package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3AdaptiveNavigationSuiteApi::class
)
@Composable
internal fun CineHubMobileRoot() {
    val backStack = rememberNavBackStack(CineHubDestination.HOME)
    val selectedDestination = backStack.lastOrNull() as? CineHubDestination
        ?: CineHubDestination.HOME

    MaterialTheme {
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                mobileTopLevelDestinations.forEach { destination ->
                    item(
                        selected = selectedDestination == destination,
                        onClick = {
                            selectTopLevelDestination(backStack, destination)
                        },
                        icon = {
                            Text(text = destination.navigationMark)
                        },
                        label = {
                            Text(text = destination.title)
                        }
                    )
                }
            }
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(text = selectedDestination.title)
                        },
                        actions = {
                            IconButton(
                                modifier = Modifier.semantics {
                                    contentDescription = CineHubDestination.SETTINGS.title
                                },
                                onClick = {
                                    selectTopLevelDestination(
                                        backStack,
                                        CineHubDestination.SETTINGS
                                    )
                                }
                            ) {
                                Text(
                                    text = CineHubDestination.SETTINGS.navigationMark,
                                    style = MaterialTheme.typography.titleLarge
                                )
                            }
                        }
                    )
                }
            ) { contentPadding ->
                NavDisplay(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding),
                    backStack = backStack,
                    onBack = {
                        if (backStack.size > 1) {
                            backStack.removeAt(backStack.lastIndex)
                        }
                    },
                    entryProvider = entryProvider {
                        entry<CineHubDestination> { destination ->
                            MobileDestinationContent(destination)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun MobileDestinationContent(destination: CineHubDestination) {
    if (destination == CineHubDestination.ADDONS) {
        AddonManagementScreen()
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Esta seção será conectada à camada de dados nativa.",
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}
