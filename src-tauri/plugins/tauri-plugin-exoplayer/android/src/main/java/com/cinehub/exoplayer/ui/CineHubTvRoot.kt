package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text

@Composable
internal fun CineHubTvRoot(destinations: List<String>) {
    var selectedDestination by rememberSaveable {
        mutableStateOf(destinations.first())
    }

    MaterialTheme {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val availableHeight = maxHeight
            val horizontalInset = maxWidth * 0.035f
            val verticalInset = availableHeight * 0.045f
            val navigationWidth = maxWidth * 0.19f
            val contentGap = maxWidth * 0.035f

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = horizontalInset,
                        vertical = verticalInset,
                    ),
                horizontalArrangement = Arrangement.spacedBy(contentGap),
            ) {
                Column(
                    modifier = Modifier
                        .width(navigationWidth)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(availableHeight * 0.012f),
                ) {
                    Text(
                        text = "CineHub",
                        style = MaterialTheme.typography.headlineLarge,
                    )
                    destinations.forEach { destination ->
                        Button(
                            onClick = {
                                selectedDestination = destination
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = destination)
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = availableHeight * 0.025f),
                    verticalArrangement = Arrangement.spacedBy(availableHeight * 0.025f),
                ) {
                    Text(
                        text = selectedDestination,
                        style = MaterialTheme.typography.displayMedium,
                    )
                    Text(
                        text = "Interface Google TV nativa",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(
                        text = "A estrutura Compose for TV está ativa. Os fluxos serão "
                            + "conectados ao backend Rust sem renderizar a interface antiga "
                            + "no WebView.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
        }
    }
}
