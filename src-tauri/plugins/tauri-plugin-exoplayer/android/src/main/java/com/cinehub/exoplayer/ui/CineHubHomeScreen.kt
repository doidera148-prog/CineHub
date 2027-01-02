package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card as TvCard
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Text as TvText

@Composable
internal fun MobileHomeHub(onSelectCategory: (CineHubDestination) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("O que você quer assistir?", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Escolha uma categoria para explorar os catálogos instalados.",
            style = MaterialTheme.typography.bodyLarge
        )
        homeCategoryDestinations.forEach { destination ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(destination.title, style = MaterialTheme.typography.titleLarge)
                        Text(
                            when (destination) {
                                CineHubDestination.MOVIES -> "Filmes e longas"
                                CineHubDestination.SERIES -> "Séries e temporadas"
                                else -> "Catálogos de anime"
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Button(onClick = { onSelectCategory(destination) }) {
                        Text("Explorar")
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvHomeHub(onSelectCategory: (CineHubDestination) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        TvText(
            "O que você quer assistir?",
            style = TvMaterialTheme.typography.displayMedium
        )
        TvText(
            "Escolha uma categoria para explorar os catálogos instalados.",
            style = TvMaterialTheme.typography.bodyLarge
        )
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            items(homeCategoryDestinations, key = { it.name }) { destination ->
                TvCard(
                    onClick = { onSelectCategory(destination) },
                    modifier = Modifier.width(320.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TvText(
                            destination.title,
                            style = TvMaterialTheme.typography.headlineMedium
                        )
                        TvText(
                            when (destination) {
                                CineHubDestination.MOVIES -> "Filmes e longas"
                                CineHubDestination.SERIES -> "Séries e temporadas"
                                else -> "Catálogos de anime"
                            },
                            style = TvMaterialTheme.typography.bodyLarge
                        )
                    }
                }
            }
        }
    }
}
