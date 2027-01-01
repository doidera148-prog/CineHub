package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinehub.exoplayer.data.addons.HomeCatalog
import com.cinehub.exoplayer.data.addons.HomeCatalogRepository
import com.cinehub.exoplayer.data.addons.InstalledAddon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import androidx.tv.material3.Card as TvCard
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Text as TvText

private const val MAX_VISIBLE_CATALOGS = 30
private const val MAX_VISIBLE_METAS = 20

internal data class HomeCatalogUiState(
    val catalogs: List<HomeCatalog> = emptyList(),
    val selectedCatalog: HomeCatalog? = null,
    val metas: List<JsonElement> = emptyList(),
    val isLoading: Boolean = true,
    val isFetching: Boolean = false,
    val error: String? = null
)

internal class HomeCatalogViewModel(
    private val kind: String,
    private val loadInstalled: suspend () -> List<InstalledAddon>,
    private val repository: HomeCatalogRepository = HomeCatalogRepository()
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeCatalogUiState())
    val state = mutableState.asStateFlow()

    // Every new operation invalidates older completions, including transports that do not
    // promptly react to coroutine cancellation.
    private var requestGeneration = 0L
    private var refreshJob: Job? = null
    private var catalogJob: Job? = null

    init { refresh() }

    fun refresh() {
        val generation = ++requestGeneration
        refreshJob?.cancel()
        catalogJob?.cancel()
        mutableState.update {
            it.copy(
                catalogs = emptyList(),
                selectedCatalog = null,
                metas = emptyList(),
                isLoading = true,
                isFetching = false,
                error = null
            )
        }
        refreshJob = viewModelScope.launch {
            try {
                val catalogs = repository.homeCatalogs(loadInstalled(), kind)
                    .take(MAX_VISIBLE_CATALOGS)
                if (generation != requestGeneration) return@launch
                mutableState.update { it.copy(catalogs = catalogs, isLoading = false) }
                catalogs.firstOrNull()?.let(::selectCatalog)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation != requestGeneration) return@launch
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        error = error.message ?: "Não foi possível carregar os catálogos."
                    )
                }
            }
        }
    }

    fun selectCatalog(catalog: HomeCatalog) {
        if (mutableState.value.isFetching) return
        val generation = ++requestGeneration
        catalogJob?.cancel()
        mutableState.update {
            it.copy(selectedCatalog = catalog, metas = emptyList(), isFetching = true, error = null)
        }
        catalogJob = viewModelScope.launch {
            try {
                val metas = repository.fetchPage(catalog).take(MAX_VISIBLE_METAS)
                if (generation != requestGeneration) return@launch
                mutableState.update { it.copy(metas = metas, isFetching = false) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation != requestGeneration) return@launch
                mutableState.update {
                    it.copy(
                        isFetching = false,
                        error = error.message ?: "Falha ao consultar este catálogo."
                    )
                }
            }
        }
    }
}

private class HomeCatalogViewModelFactory(private val kind: String) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        require(modelClass.isAssignableFrom(HomeCatalogViewModel::class.java)) {
            "ViewModel não suportado: ${modelClass.name}"
        }
        return HomeCatalogViewModel(
            kind = kind,
            loadInstalled = { CineHubNativeAddonStore.loadInstalledAddons() }
        ) as T
    }
}

@Composable
internal fun HomeCatalogScreen(kind: String, television: Boolean) {
    val screenModel: HomeCatalogViewModel = viewModel(
        key = "home-catalog-$kind",
        factory = HomeCatalogViewModelFactory(kind)
    )
    val state by screenModel.state.collectAsState()
    if (television) {
        TvHomeCatalogContent(
            kind = kind,
            state = state,
            onSelectCatalog = screenModel::selectCatalog
        )
        return
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(
            horizontal = 16.dp,
            vertical = 16.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = when (kind) { "movie" -> "Filmes"; "series" -> "Séries"; else -> "Animes" },
            style = MaterialTheme.typography.headlineMedium
        )
        if (state.isLoading) {
            CircularProgressIndicator()
        } else if (state.catalogs.isEmpty()) {
            Text("Nenhum catálogo compatível encontrado. Instale um addon em Addons.")
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.catalogs, key = { "${it.addonId}:${it.catalogId}" }) { catalog ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(catalog.title, style = MaterialTheme.typography.titleMedium)
                            Text(catalog.addonName, style = MaterialTheme.typography.bodySmall)
                            Button(
                                onClick = { screenModel.selectCatalog(catalog) },
                                enabled = !state.isFetching
                            ) {
                                Text(
                                    if (state.selectedCatalog == catalog) {
                                        "Selecionado"
                                    } else {
                                        "Abrir catálogo"
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
        if (state.isFetching) CircularProgressIndicator()
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.selectedCatalog?.let {
            Text("Resultados: ${it.title}", style = MaterialTheme.typography.titleLarge)
        }
        state.metas.forEachIndexed { index, meta ->
            val title = meta.jsonObject["name"]?.jsonPrimitive?.contentOrNull ?: "Item ${index + 1}"
            Text(title, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private fun catalogKind(destination: CineHubDestination): String? = when (destination) {
    CineHubDestination.HOME, CineHubDestination.MOVIES -> "movie"
    CineHubDestination.SERIES -> "series"
    CineHubDestination.ANIME -> "anime"
    else -> null
}

@Composable
internal fun MobileDestinationContent(destination: CineHubDestination) {
    val kind = catalogKind(destination)
    when {
        kind != null -> HomeCatalogScreen(kind, television = false)
        destination == CineHubDestination.ADDONS -> AddonManagementScreen()
        else -> Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text(destination.title, style = MaterialTheme.typography.headlineMedium)
            Text("Esta seção será conectada à camada de dados nativa.")
        }
    }
}

@Composable
internal fun TvDestinationContent(destination: CineHubDestination) {
    val kind = catalogKind(destination)
    when {
        kind != null -> HomeCatalogScreen(kind, television = true)
        destination == CineHubDestination.ADDONS -> AddonManagementScreen()
        else -> Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text(destination.title, style = MaterialTheme.typography.displayMedium)
            Text("Esta seção será conectada à camada de dados nativa.")
        }
    }
}

@Composable
private fun TvHomeCatalogContent(
    kind: String,
    state: HomeCatalogUiState,
    onSelectCatalog: (HomeCatalog) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        TvText(
            text = when (kind) {
                "movie" -> "Filmes"
                "series" -> "Séries"
                else -> "Animes"
            },
            style = TvMaterialTheme.typography.displayMedium
        )
        when {
            state.isLoading -> CircularProgressIndicator()
            state.catalogs.isEmpty() -> TvText(
                "Nenhum catálogo compatível encontrado. Instale um addon em Addons.",
                style = TvMaterialTheme.typography.bodyLarge
            )
            else -> {
                TvText("Catálogos", style = TvMaterialTheme.typography.titleLarge)
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    items(
                        items = state.catalogs,
                        key = { "${it.addonId}:${it.catalogId}" }
                    ) { catalog ->
                        TvCard(
                            onClick = { if (!state.isFetching) onSelectCatalog(catalog) },
                            modifier = Modifier.width(300.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TvText(
                                    catalog.title,
                                    style = TvMaterialTheme.typography.titleLarge
                                )
                                TvText(
                                    catalog.addonName,
                                    style = TvMaterialTheme.typography.bodyMedium
                                )
                                if (state.selectedCatalog == catalog) {
                                    TvText(
                                        "Selecionado",
                                        style = TvMaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (state.isFetching) {
            CircularProgressIndicator()
        }
        state.error?.let {
            TvText(it, color = TvMaterialTheme.colorScheme.error)
        }
        state.selectedCatalog?.let { selected ->
            TvText(
                "Resultados: ${selected.title}",
                style = TvMaterialTheme.typography.headlineSmall
            )
        }
        if (state.metas.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(state.metas.size) { index ->
                    val meta = state.metas[index]
                    val title = meta.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                        ?: "Item ${index + 1}"
                    Column(
                        modifier = Modifier.width(240.dp).padding(20.dp)
                    ) {
                        TvText(
                            title,
                            style = TvMaterialTheme.typography.titleMedium
                        )
                    }
                }
            }
        }
    }
}

