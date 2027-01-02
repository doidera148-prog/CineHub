package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
internal fun AddonManagementScreen() {
    val viewModel: AddonManagementViewModel = viewModel(
        factory = AddonManagementViewModelFactory()
    )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var addonUrl by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(state.installRequestId, state.installPersisted) {
        if (state.installPersisted == true) addonUrl = ""
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Gerenciar addons", style = MaterialTheme.typography.headlineMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(
                value = addonUrl,
                onValueChange = { addonUrl = it },
                modifier = Modifier.weight(1f),
                label = { Text("URL do addon") },
                singleLine = true,
                enabled = !state.isWorking
            )
            Button(
                onClick = {
                    viewModel.install(addonUrl)
                },
                enabled = !state.isWorking && addonUrl.isNotBlank()
            ) {
                Text("Instalar")
            }
        }

        if (state.isLoading) {
            Text("Carregando addons…")
        }
        state.error?.let { error ->
            Text(error, color = MaterialTheme.colorScheme.error)
            Button(
                onClick = viewModel::refresh,
                enabled = !state.isWorking
            ) {
                Text("Tentar novamente")
            }
        }
        state.message?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.primary)
        }

        if (state.installed.isEmpty() && !state.isLoading) {
            Text("Nenhum addon instalado.")
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.installed, key = { it.manifest.id }) { addon ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    addon.manifest.name,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    addon.manifest.id,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    addon.transportUrl,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Button(
                                onClick = { viewModel.remove(addon.manifest.id) },
                                enabled = !state.isWorking
                            ) {
                                Text("Remover")
                            }
                        }
                    }
                }
            }
        }
    }
}
