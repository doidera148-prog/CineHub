package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CineHubMobileRoot(destinations: List<String>) {
    var selectedDestination by rememberSaveable {
        mutableStateOf(destinations.first())
    }

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(text = selectedDestination)
                    },
                )
            },
            bottomBar = {
                NavigationBar {
                    destinations
                        .filter { it in mobileDestinations }
                        .forEach { destination ->
                            NavigationBarItem(
                                selected = selectedDestination == destination,
                                onClick = {
                                    selectedDestination = destination
                                },
                                icon = {
                                    Text(text = destination.take(1))
                                },
                                label = {
                                    Text(text = destination)
                                },
                            )
                        }
                }
            },
        ) { contentPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            horizontal = maxWidth * 0.055f,
                            vertical = maxHeight * 0.035f,
                        ),
                    verticalArrangement = Arrangement.spacedBy(maxHeight * 0.025f),
                ) {
                    Text(
                        text = "CineHub",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "Interface Android nativa",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "A estrutura Compose está ativa. Os fluxos serão conectados "
                            + "ao backend Rust sem renderizar a interface antiga no WebView.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}

private val mobileDestinations = setOf(
    "Início",
    "Filmes",
    "Pesquisar",
    "Biblioteca",
    "Configurações",
)
