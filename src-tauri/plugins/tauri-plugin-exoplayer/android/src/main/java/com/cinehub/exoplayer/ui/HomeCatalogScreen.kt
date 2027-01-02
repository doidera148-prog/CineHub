package com.cinehub.exoplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.tv.material3.Button as TvButton
import androidx.tv.material3.Card as TvCard
import androidx.tv.material3.MaterialTheme as TvMaterialTheme
import androidx.tv.material3.Text as TvText
import com.cinehub.exoplayer.data.addons.HomeCatalog
import com.cinehub.exoplayer.data.addons.HomeCatalogRepository
import com.cinehub.exoplayer.data.addons.InstalledAddon
import com.cinehub.exoplayer.data.addons.MediaMeta
import com.cinehub.exoplayer.data.addons.MediaStream
import com.cinehub.exoplayer.data.addons.MediaStreamSourceType
import com.cinehub.exoplayer.data.addons.MetaRepository
import com.cinehub.exoplayer.data.addons.StreamRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MAX_VISIBLE_CATALOGS = 30
private const val MAX_VISIBLE_METAS = 20

internal data class HomeCatalogUiState(
    val catalogs: List<HomeCatalog> = emptyList(),
    val selectedCatalog: HomeCatalog? = null,
    val metas: List<MediaMeta> = emptyList(),
    val isLoading: Boolean = true,
    val isFetching: Boolean = false,
    val selectedMeta: MediaMeta? = null,
    val isLoadingDetails: Boolean = false,
    val detailError: String? = null,
    val streams: List<MediaStream> = emptyList(),
    val isLoadingStreams: Boolean = false,
    val streamsLoaded: Boolean = false,
    val streamError: String? = null,
    val selectedStream: MediaStream? = null,
    val error: String? = null
)

internal class HomeCatalogViewModel(
    private val kind: String,
    private val loadInstalled: suspend () -> List<InstalledAddon>,
    private val repository: HomeCatalogRepository = HomeCatalogRepository(),
    private val metaRepository: MetaRepository = MetaRepository(),
    private val streamRepository: StreamRepository = StreamRepository()
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeCatalogUiState())
    val state = mutableState.asStateFlow()

    // Every new operation invalidates older completions, including transports that do not
    // promptly react to coroutine cancellation.
    private var requestGeneration = 0L
    private var refreshJob: Job? = null
    private var catalogJob: Job? = null
    private var detailJob: Job? = null
    private var streamJob: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        val generation = ++requestGeneration
        refreshJob?.cancel()
        catalogJob?.cancel()
        detailJob?.cancel()
        streamJob?.cancel()
        mutableState.update {
            it.copy(
                catalogs = emptyList(),
                selectedCatalog = null,
                metas = emptyList(),
                isLoading = true,
                isFetching = false,
                selectedMeta = null,
                isLoadingDetails = false,
                detailError = null,
                streams = emptyList(),
                isLoadingStreams = false,
                streamsLoaded = false,
                streamError = null,
                selectedStream = null,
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
        // A new selection supersedes the in-flight request. Generation checks prevent
        // late responses from replacing the currently selected catalog.
        val generation = ++requestGeneration
        catalogJob?.cancel()
        detailJob?.cancel()
        streamJob?.cancel()
        mutableState.update {
            it.copy(
                selectedCatalog = catalog,
                metas = emptyList(),
                selectedMeta = null,
                isFetching = true,
                isLoadingDetails = false,
                detailError = null,
                streams = emptyList(),
                isLoadingStreams = false,
                streamsLoaded = false,
                streamError = null,
                selectedStream = null,
                error = null
            )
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

    fun selectMeta(meta: MediaMeta) {
        val catalog = mutableState.value.selectedCatalog ?: return
        val generation = ++requestGeneration
        detailJob?.cancel()
        streamJob?.cancel()
        mutableState.update {
            it.copy(
                selectedMeta = null,
                isLoadingDetails = true,
                detailError = null,
                streams = emptyList(),
                isLoadingStreams = false,
                streamsLoaded = false,
                streamError = null,
                selectedStream = null
            )
        }
        detailJob = viewModelScope.launch {
            try {
                val type = meta.type ?: catalog.type
                val details = metaRepository.fetchMeta(catalog.addon, type, meta.id)
                if (generation != requestGeneration) return@launch
                mutableState.update {
                    it.copy(selectedMeta = details, isLoadingDetails = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation != requestGeneration) return@launch
                mutableState.update {
                    it.copy(
                        isLoadingDetails = false,
                        detailError = error.message ?: "Não foi possível carregar os detalhes."
                    )
                }
            }
        }
    }

    fun loadStreams() {
        val snapshot = mutableState.value
        val catalog = snapshot.selectedCatalog ?: return
        val meta = snapshot.selectedMeta ?: return
        if (snapshot.isLoadingStreams) return

        val generation = ++requestGeneration
        streamJob?.cancel()
        mutableState.update {
            it.copy(
                streams = emptyList(),
                isLoadingStreams = true,
                streamsLoaded = false,
                streamError = null,
                selectedStream = null
            )
        }
        streamJob = viewModelScope.launch {
            try {
                val type = meta.type ?: catalog.type
                val streams = streamRepository.fetchStreams(catalog.addon, type, meta.id)
                if (generation != requestGeneration) return@launch
                mutableState.update {
                    it.copy(
                        streams = streams,
                        isLoadingStreams = false,
                        streamsLoaded = true
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation != requestGeneration) return@launch
                mutableState.update {
                    it.copy(
                        isLoadingStreams = false,
                        streamsLoaded = true,
                        streamError = error.message ?: "Não foi possível buscar fontes."
                    )
                }
            }
        }
    }

    fun playStream(stream: MediaStream) {
        if (stream.sourceType != MediaStreamSourceType.DIRECT_URL || stream.url.isNullOrBlank()) {
            return
        }
        mutableState.update { it.copy(selectedStream = stream) }
    }

    fun closePlayback() {
        mutableState.update { it.copy(selectedStream = null) }
    }

    fun closeDetails() {
        ++requestGeneration
        detailJob?.cancel()
        streamJob?.cancel()
        mutableState.update {
            it.copy(
                selectedMeta = null,
                isLoadingDetails = false,
                detailError = null,
                streams = emptyList(),
                isLoadingStreams = false,
                streamsLoaded = false,
                streamError = null,
                selectedStream = null
            )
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
    state.selectedStream?.let { stream ->
        NativeMediaPlayerScreen(
            title = state.selectedMeta?.name ?: stream.title ?: stream.name ?: "Reproduzindo",
            mediaId = state.selectedMeta?.id ?: "direct-stream",
            stream = stream,
            television = television,
            onBack = screenModel::closePlayback
        )
        return
    }
    if (television) {
        TvHomeCatalogContent(
            kind = kind,
            state = state,
            onSelectCatalog = screenModel::selectCatalog,
            onSelectMeta = screenModel::selectMeta,
            onLoadStreams = screenModel::loadStreams,
            onPlayStream = screenModel::playStream,
            onCloseDetails = screenModel::closeDetails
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
            text = when (kind) {
                "movie" -> "Filmes"
                "series" -> "Séries"
                else -> "Animes"
            },
            style = MaterialTheme.typography.headlineMedium
        )
        if (state.selectedMeta == null && !state.isLoadingDetails) {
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
                                Button(onClick = { screenModel.selectCatalog(catalog) }) {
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
        }
        if (state.isFetching || state.isLoadingDetails) CircularProgressIndicator()
        if (state.isLoadingDetails) {
            Button(onClick = screenModel::closeDetails) { Text("Cancelar") }
        }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.detailError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.selectedMeta?.let { meta ->
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(onClick = screenModel::closeDetails) { Text("Voltar aos resultados") }
                Text(meta.name ?: meta.id, style = MaterialTheme.typography.headlineMedium)
                Button(
                    onClick = screenModel::loadStreams,
                    enabled = !state.isLoadingStreams
                ) {
                    Text(if (state.streamsLoaded) "Buscar fontes novamente" else "Buscar fontes")
                }
                if (state.isLoadingStreams) CircularProgressIndicator()
                state.streamError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (state.streamsLoaded && state.streams.isEmpty() && state.streamError == null) {
                    Text("Nenhuma fonte encontrada neste addon.")
                }
                if (state.streams.isNotEmpty()) {
                    Text("Fontes disponíveis", style = MaterialTheme.typography.titleLarge)
                    state.streams.forEach { stream ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(stream.title ?: stream.name ?: "Fonte sem título")
                                Text(stream.sourceType.displayLabel())
                                if (stream.sourceType == MediaStreamSourceType.DIRECT_URL &&
                                    !stream.url.isNullOrBlank()
                                ) {
                                    Button(onClick = { screenModel.playStream(stream) }) {
                                        Text("Reproduzir")
                                    }
                                } else {
                                    Text("Esta fonte ainda não está disponível no player nativo.")
                                }
                            }
                        }
                    }
                }
                meta.releaseInfo?.let { Text(it) }
                meta.imdbRating?.let { Text("IMDb: $it") }
                meta.runtime?.let { Text(it) }
                if (meta.genres.isNotEmpty()) Text(meta.genres.joinToString(" • "))
                meta.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
            }
        } ?: run {
            state.selectedCatalog?.let {
                Text("Resultados: ${it.title}", style = MaterialTheme.typography.titleLarge)
            }
            state.metas.forEach { meta ->
                Button(onClick = { screenModel.selectMeta(meta) }) {
                    Text(meta.name ?: meta.id)
                }
            }
        }
    }
}

private fun MediaStreamSourceType.displayLabel(): String = when (this) {
    MediaStreamSourceType.DIRECT_URL -> "Link direto"
    MediaStreamSourceType.TORRENT -> "Torrent"
    MediaStreamSourceType.YOUTUBE -> "YouTube"
    MediaStreamSourceType.EXTERNAL -> "Externo"
}

private fun catalogKind(destination: CineHubDestination): String? = when (destination) {
    CineHubDestination.MOVIES -> "movie"
    CineHubDestination.SERIES -> "series"
    CineHubDestination.ANIME -> "anime"
    else -> null
}

@Composable
internal fun MobileDestinationContent(
    destination: CineHubDestination,
    onSelectCategory: (CineHubDestination) -> Unit
) {
    val kind = catalogKind(destination)
    when {
        destination == CineHubDestination.HOME -> MobileHomeHub(onSelectCategory)
        kind != null -> HomeCatalogScreen(kind, television = false)
        destination == CineHubDestination.ADDONS -> AddonManagementScreen()
        else -> Column(Modifier.fillMaxSize().padding(16.dp)) {
            Text(destination.title, style = MaterialTheme.typography.headlineMedium)
            Text("Esta seção será conectada à camada de dados nativa.")
        }
    }
}

@Composable
internal fun TvDestinationContent(
    destination: CineHubDestination,
    onSelectCategory: (CineHubDestination) -> Unit
) {
    val kind = catalogKind(destination)
    when {
        destination == CineHubDestination.HOME -> TvHomeHub(onSelectCategory)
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
    onSelectCatalog: (HomeCatalog) -> Unit,
    onSelectMeta: (MediaMeta) -> Unit,
    onLoadStreams: () -> Unit,
    onPlayStream: (MediaStream) -> Unit,
    onCloseDetails: () -> Unit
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
        if (state.selectedMeta == null && !state.isLoadingDetails) {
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
                                onClick = { onSelectCatalog(catalog) },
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
        }
        if (state.isFetching || state.isLoadingDetails) CircularProgressIndicator()
        if (state.isLoadingDetails) {
            TvButton(onClick = onCloseDetails) { TvText("Cancelar") }
        }
        state.error?.let { TvText(it, color = TvMaterialTheme.colorScheme.error) }
        state.detailError?.let { TvText(it, color = TvMaterialTheme.colorScheme.error) }
        state.selectedMeta?.let { meta ->
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TvButton(onClick = onCloseDetails) { TvText("Voltar aos resultados") }
                TvText(meta.name ?: meta.id, style = TvMaterialTheme.typography.displaySmall)
                TvButton(onClick = onLoadStreams, enabled = !state.isLoadingStreams) {
                    TvText(if (state.streamsLoaded) "Buscar fontes novamente" else "Buscar fontes")
                }
                if (state.isLoadingStreams) CircularProgressIndicator()
                state.streamError?.let {
                    TvText(it, color = TvMaterialTheme.colorScheme.error)
                }
                if (state.streamsLoaded && state.streams.isEmpty() && state.streamError == null) {
                    TvText("Nenhuma fonte encontrada neste addon.")
                }
                if (state.streams.isNotEmpty()) {
                    TvText("Fontes disponíveis", style = TvMaterialTheme.typography.titleLarge)
                    state.streams.forEach { stream ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvText(
                                "${stream.title ?: stream.name ?: "Fonte sem título"} • " +
                                    stream.sourceType.displayLabel(),
                                style = TvMaterialTheme.typography.bodyMedium
                            )
                            if (stream.sourceType == MediaStreamSourceType.DIRECT_URL &&
                                !stream.url.isNullOrBlank()
                            ) {
                                TvButton(onClick = { onPlayStream(stream) }) {
                                    TvText("Reproduzir")
                                }
                            } else {
                                TvText("Esta fonte ainda não está disponível no player nativo.")
                            }
                        }
                    }
                }
                meta.releaseInfo?.let { TvText(it, style = TvMaterialTheme.typography.bodyLarge) }
                meta.imdbRating?.let {
                    TvText("IMDb: $it", style = TvMaterialTheme.typography.bodyLarge)
                }
                meta.runtime?.let { TvText(it, style = TvMaterialTheme.typography.bodyLarge) }
                if (meta.genres.isNotEmpty()) {
                    TvText(
                        meta.genres.joinToString(" • "),
                        style = TvMaterialTheme.typography.bodyMedium
                    )
                }
                meta.description?.let { TvText(it, style = TvMaterialTheme.typography.bodyLarge) }
            }
        } ?: run {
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
                    items(items = state.metas, key = MediaMeta::id) { meta ->
                        TvCard(
                            onClick = { onSelectMeta(meta) },
                            modifier = Modifier.width(240.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                TvText(
                                    meta.name ?: meta.id,
                                    style = TvMaterialTheme.typography.titleMedium
                                )
                                meta.releaseInfo?.let {
                                    TvText(it, style = TvMaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
