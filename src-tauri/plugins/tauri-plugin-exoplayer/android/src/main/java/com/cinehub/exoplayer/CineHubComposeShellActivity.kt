package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Experimental native Compose shell.
 *
 * This Activity is intentionally not the production launcher. It can be opened
 * from the native plugin to validate TV focus/navigation without replacing Tauri.
 */
class CineHubComposeShellActivity : ComponentActivity() {
    internal var loadedCatalogCount: Int = 0
        private set
    internal var loadedDetailEpisodeCount: Int = 0
        private set
    internal var lastFocusedNodeName by mutableStateOf(ComposeShellFocusPolicy.Node.FEATURED.name)
        private set
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_LAST_FOCUSED_NODE, lastFocusedNodeName)
    }

    companion object {
        const val EXTRA_HOME_PAYLOAD = "com.cinehub.exoplayer.HOME_PAYLOAD"
        const val MAX_PAYLOAD_CHARS = 180_000
        const val MAX_ROWS = 18
        const val MAX_ITEMS_PER_ROW = 12
        const val EXTRA_DETAIL_ID = "com.cinehub.exoplayer.DETAIL_ID"
        const val EXTRA_DETAIL_KIND = "com.cinehub.exoplayer.DETAIL_KIND"
        const val EXTRA_CONTENT_KIND = "com.cinehub.exoplayer.CONTENT_KIND"
        const val EXTRA_DETAIL_ACTION = "com.cinehub.exoplayer.DETAIL_ACTION"
        const val EXTRA_DETAIL_PAYLOAD = "com.cinehub.exoplayer.DETAIL_PAYLOAD"
        const val MAX_DETAIL_EPISODES = 120
        private const val STATE_LAST_FOCUSED_NODE = "com.cinehub.exoplayer.LAST_FOCUSED_NODE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lastFocusedNodeName = savedInstanceState
            ?.getString(STATE_LAST_FOCUSED_NODE)
            ?.takeIf { saved -> ComposeShellFocusPolicy.Node.values().any { it.name == saved } }
            ?: ComposeShellFocusPolicy.Node.FEATURED.name
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })
        val detail = parseComposeDetail(intent.getStringExtra(EXTRA_DETAIL_PAYLOAD))
        if (detail != null) {
            loadedDetailEpisodeCount = detail.episodes.size
            setContent {
                CineHubComposeTheme {
                    CineHubComposeDetailScreen(detail, ::finish, ::selectDetailAction)
                }
            }
        } else {
            val catalogs = parsePreviewCatalogs(intent.getStringExtra(EXTRA_HOME_PAYLOAD))
            loadedCatalogCount = catalogs.size
            setContent {
                CineHubComposeTheme {
                    CineHubComposeShell(
                        catalogs = catalogs,
                        lastFocusedNode = lastFocusedNodeName,
                        onFocusNodeChanged = ::updateLastFocusedNode,
                        onClose = ::finish,
                        onSelect = ::selectItem,
                    )
                }
            }
        }
    }

    private fun updateLastFocusedNode(node: ComposeShellFocusPolicy.Node) {
        lastFocusedNodeName = node.name
    }

    private fun selectItem(item: PreviewItem) {
        selectDetailAction("open", item.id, item.kind, item.contentKind)
    }

    private fun selectDetailAction(action: String, id: String, kind: String, contentKind: String) {
        if (action !in setOf("sources", "episode", "open")) return
        val selection = ComposeDetailSelectionPolicy.normalize(id, kind, contentKind) ?: return
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(EXTRA_DETAIL_ID, selection.id)
                .putExtra(EXTRA_DETAIL_KIND, selection.kind)
                .putExtra(EXTRA_CONTENT_KIND, selection.contentKind)
                .putExtra(EXTRA_DETAIL_ACTION, action),
        )
        finish()
    }
}

@Composable
private fun CineHubComposeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8B5CF6),
            secondary = Color(0xFF38BDF8),
            background = Color(0xFF090B12),
            surface = Color(0xFF151925),
        ),
        content = content,
    )
}

private data class PreviewItem(
    val id: String,
    val kind: String,
    val contentKind: String,
    val title: String,
    val subtitle: String,
)

private data class PreviewCatalog(
    val title: String,
    val items: List<PreviewItem>,
)

private fun parsePreviewCatalogs(payload: String?): List<PreviewCatalog> {
    if (payload.isNullOrBlank() || payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) {
        return emptyList()
    }

    return try {
        val rows = org.json.JSONObject(payload).optJSONArray("rows") ?: return emptyList()
        buildList {
            for (rowIndex in 0 until minOf(rows.length(), CineHubComposeShellActivity.MAX_ROWS)) {
                val row = rows.optJSONObject(rowIndex) ?: continue
                val title = row.optString("title").trim().take(100)
                val metas = row.optJSONArray("metas") ?: continue
                if (title.isBlank()) continue
                val items = buildList {
                    for (itemIndex in 0 until minOf(metas.length(), CineHubComposeShellActivity.MAX_ITEMS_PER_ROW)) {
                        val meta = metas.optJSONObject(itemIndex) ?: continue
                        val name = meta.optString("name").trim().take(120)
                        val selection = ComposeDetailSelectionPolicy.normalize(
                            meta.optString("id"),
                            meta.optString("type"),
                            meta.optString("catalogKind"),
                        ) ?: continue
                        if (name.isBlank()) continue
                        val release = meta.optString("releaseInfo").trim().take(40)
                        add(
                            PreviewItem(
                                id = selection.id,
                                kind = selection.kind,
                                contentKind = selection.contentKind,
                                title = name,
                                subtitle = listOf(release, selection.kind).filter { it.isNotBlank() }.joinToString(" · "),
                            ),
                        )
                    }
                }
                if (items.isNotEmpty()) add(PreviewCatalog(title, items))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CineHubComposeShell(
    catalogs: List<PreviewCatalog>,
    lastFocusedNode: String,
    onFocusNodeChanged: (ComposeShellFocusPolicy.Node) -> Unit,
    onClose: () -> Unit,
    onSelect: (PreviewItem) -> Unit,
) {
    val featuredFocus = remember { FocusRequester() }
    val catalogFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val navigationFocus = remember { FocusRequester() }
    val inputModeManager = LocalInputModeManager.current
    val composeHostView = LocalView.current
    var closeTargetReady by remember { mutableStateOf(false) }
    var featuredTargetReady by remember { mutableStateOf(false) }
    var catalogTargetReady by remember { mutableStateOf(false) }
    var activeSection by remember { mutableStateOf("Início") }
    val focusRestoreTarget = remember { lastFocusedNode }
    var focusRestorePending by remember { mutableStateOf(true) }
    val reportFocusedNode: (ComposeShellFocusPolicy.Node) -> Unit = { node ->
        if (!focusRestorePending || node.name == focusRestoreTarget) {
            onFocusNodeChanged(node)
            if (node.name == focusRestoreTarget) focusRestorePending = false
        }
    }

    val (restoreRequester, restoreTargetReady) = when (focusRestoreTarget) {
        ComposeShellFocusPolicy.Node.CLOSE.name -> closeFocus to closeTargetReady
        ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE.name -> catalogFocus to catalogTargetReady
        else -> featuredFocus to featuredTargetReady
    }
    DisposableEffect(composeHostView, restoreRequester, restoreTargetReady) {
        if (!restoreTargetReady) {
            onDispose {}
        } else {
            fun requestRestoredFocus() {
                composeHostView.post {
                    if (composeHostView.isAttachedToWindow && composeHostView.hasWindowFocus()) {
                        composeHostView.isFocusable = true
                        composeHostView.isFocusableInTouchMode = true
                        if (!composeHostView.hasFocus()) composeHostView.requestFocus()
                        inputModeManager.requestInputMode(InputMode.Keyboard)
                        restoreRequester.requestFocus()
                    }
                }
            }
            val observer = composeHostView.viewTreeObserver
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
                if (hasFocus) requestRestoredFocus()
            }
            observer.addOnWindowFocusChangeListener(focusListener)
            requestRestoredFocus()
            onDispose {
                if (observer.isAlive) observer.removeOnWindowFocusChangeListener(focusListener)
            }
        }
    }

    val navigationItems = listOf("Início", "Filmes", "Séries", "Animes", "Biblioteca", "Configurações")
    val visibleCatalogs = remember(catalogs, activeSection) {
        when (activeSection) {
            "Filmes" -> catalogs.mapNotNull { catalog ->
                catalog.copy(items = catalog.items.filter { it.kind == "movie" })
                    .takeIf { it.items.isNotEmpty() }
            }
            "Séries" -> catalogs.mapNotNull { catalog ->
                catalog.copy(items = catalog.items.filter { it.kind == "series" && it.contentKind != "anime" })
                    .takeIf { it.items.isNotEmpty() }
            }
            "Animes" -> catalogs.mapNotNull { catalog ->
                catalog.copy(items = catalog.items.filter { it.kind == "anime" || it.contentKind == "anime" })
                    .takeIf { it.items.isNotEmpty() }
            }
            "Início" -> catalogs
            else -> emptyList()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(196.dp)
                    .fillMaxSize()
                    .background(Color(0xFF101521))
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "CineHub",
                    color = Color.White,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp, bottom = 6.dp),
                )
                Text(
                    text = "NAVEGAÇÃO",
                    color = Color(0xFF8792A5),
                    fontSize = 10.sp,
                    letterSpacing = 1.4.sp,
                    modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                )
                navigationItems.forEachIndexed { index, section ->
                    Button(
                        onClick = { activeSection = section },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(navigationFocus) else Modifier)
                            .then(
                                if (index == 0) Modifier.focusProperties { right = featuredFocus }
                                else Modifier
                            )
                            .testTag("compose-section-${section.lowercase().replace(' ', '-')}")
                            .height(46.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (activeSection == section) Color(0xFF34305A) else Color.Transparent,
                            contentColor = if (activeSection == section) Color.White else Color(0xFFB8C1D1),
                        ),
                    ) {
                        Text(section, modifier = Modifier.fillMaxWidth(), fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "PRÉVIA NATIVA\nJETPACK COMPOSE",
                    color = Color(0xFF8792A5),
                    fontSize = 10.sp,
                    lineHeight = 15.sp,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                contentPadding = PaddingValues(start = 32.dp, end = 40.dp, top = 24.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = activeSection,
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("compose-active-section"),
                            )
                            Text(
                                text = "Explore seu catálogo em uma interface Android nativa",
                                color = Color(0xFF9CA3AF),
                                fontSize = 13.sp,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = onClose,
                            modifier = Modifier
                                .testTag("compose-close")
                                .focusRequester(closeFocus)
                                .onGloballyPositioned { closeTargetReady = true }
                                .onFocusChanged {
                                    if (it.isFocused) reportFocusedNode(ComposeShellFocusPolicy.Node.CLOSE)
                                }
                                .onPreviewKeyEvent { event ->
                                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                                        featuredFocus.requestFocus()
                                        true
                                    } else false
                                }
                                .focusProperties {
                                    ComposeShellFocusPolicy.next(
                                        ComposeShellFocusPolicy.Node.CLOSE,
                                        ComposeShellFocusPolicy.Direction.DOWN,
                                    )?.let { down = it.requester(featuredFocus, catalogFocus, closeFocus) }
                                },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF252B3A)),
                        ) {
                            Text("Fechar prévia")
                        }
                    }
                }

                if (activeSection == "Início") {
                    item {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(204.dp),
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF20283A)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 30.dp, vertical = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "SUA CENTRAL DE ENTRETENIMENTO",
                                        color = Color(0xFFB8A8FF),
                                        fontSize = 10.sp,
                                        letterSpacing = 1.5.sp,
                                    )
                                    Text(
                                        text = "Tudo o que você gosta, em um só lugar",
                                        color = Color.White,
                                        fontSize = 25.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = if (catalogs.isEmpty()) {
                                            "Volte à Home do CineHub para carregar seus catálogos."
                                        } else {
                                            "${catalogs.sumOf { it.items.size }} títulos disponíveis nesta prévia"
                                        },
                                        color = Color(0xFFD1D5DB),
                                        fontSize = 14.sp,
                                    )
                                    Button(
                                        onClick = { activeSection = "Filmes" },
                                        modifier = Modifier
                                            .testTag("compose-featured")
                                            .focusRequester(featuredFocus)
                                            .onGloballyPositioned { featuredTargetReady = true }
                                            .onFocusChanged {
                                                if (it.isFocused) reportFocusedNode(ComposeShellFocusPolicy.Node.FEATURED)
                                            }
                                            .onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                                    closeFocus.requestFocus()
                                                    true
                                                } else false
                                            }
                                            .focusProperties {
                                                left = navigationFocus
                                                ComposeShellFocusPolicy.next(
                                                    ComposeShellFocusPolicy.Node.FEATURED,
                                                    ComposeShellFocusPolicy.Direction.UP,
                                                )?.let { up = it.requester(featuredFocus, catalogFocus, closeFocus) }
                                                ComposeShellFocusPolicy.next(
                                                    ComposeShellFocusPolicy.Node.FEATURED,
                                                    ComposeShellFocusPolicy.Direction.DOWN,
                                                )?.let { down = it.requester(featuredFocus, catalogFocus, closeFocus) }
                                            }
                                            .height(48.dp),
                                    ) {
                                        Text("Explorar catálogo")
                                    }
                                }
                                Spacer(Modifier.width(20.dp))
                                Box(
                                    modifier = Modifier
                                        .width(150.dp)
                                        .fillMaxSize()
                                        .background(Color(0xFF34305A), RoundedCornerShape(18.dp)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("CH", color = Color(0xFFCEC5FF), fontSize = 48.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (visibleCatalogs.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF151D2B)),
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = when (activeSection) {
                                        "Biblioteca" -> "Sua biblioteca aparece aqui"
                                        "Configurações" -> "Configurações nativas em planejamento"
                                        else -> "Nenhum título nesta seção"
                                    },
                                    color = Color.White,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = when (activeSection) {
                                        "Biblioteca" -> "Esta prévia ainda não lê favoritos ou progresso. Seus dados continuam preservados no CineHub atual."
                                        "Configurações" -> "A tela é apenas demonstrativa; nenhuma preferência de produção é alterada."
                                        else -> "Não há itens carregados para esta categoria no snapshot atual."
                                    },
                                    color = Color(0xFF9CA3AF),
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                } else {
                    itemsIndexed(visibleCatalogs) { catalogIndex, catalog ->
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                text = catalog.title,
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                itemsIndexed(catalog.items) { itemIndex, item ->
                                    val firstCatalogTile = catalogIndex == 0 && itemIndex == 0
                                    PreviewTile(
                                        item = item,
                                        testTag = when {
                                            firstCatalogTile -> "compose-first-catalog-tile"
                                            catalogIndex == 0 && itemIndex == 1 -> "compose-second-catalog-tile"
                                            else -> null
                                        },
                                        focusRequester = if (firstCatalogTile) catalogFocus else null,
                                        onFocusUp = if (firstCatalogTile) featuredFocus else null,
                                        onSelect = onSelect,
                                        onFocused = {
                                            if (firstCatalogTile) {
                                                reportFocusedNode(ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE)
                                            }
                                        },
                                        onTargetPositioned = if (firstCatalogTile) {
                                            { catalogTargetReady = true }
                                        } else null,
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "Prévia somente para leitura. Rede, addons, armazenamento, biblioteca e reprodução continuam sob controle do CineHub atual.",
                        color = Color(0xFF8792A5),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

private fun ComposeShellFocusPolicy.Node.requester(
    featuredFocus: FocusRequester,
    catalogFocus: FocusRequester,
    closeFocus: FocusRequester,
): FocusRequester = when (this) {
    ComposeShellFocusPolicy.Node.FEATURED -> featuredFocus
    ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE -> catalogFocus
    ComposeShellFocusPolicy.Node.CLOSE -> closeFocus
}

@Composable
private fun PreviewTile(
    item: PreviewItem,
    testTag: String?,
    focusRequester: FocusRequester?,
    onFocusUp: FocusRequester?,
    onSelect: (PreviewItem) -> Unit,
    onFocused: () -> Unit,
    onTargetPositioned: (() -> Unit)?,
) {
    var isFocused by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .width(220.dp)
            .height(116.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(
                onTargetPositioned?.let { callback ->
                    Modifier.onGloballyPositioned { callback() }
                } ?: Modifier,
            )
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .then(
                if (
                    onFocusUp != null &&
                    ComposeShellFocusPolicy.next(
                        ComposeShellFocusPolicy.Node.FIRST_CATALOG_TILE,
                        ComposeShellFocusPolicy.Direction.UP,
                    ) == ComposeShellFocusPolicy.Node.FEATURED
                ) {
                    Modifier.focusProperties { up = onFocusUp }
                } else {
                    Modifier
                },
            )
            .clickable { onSelect(item) }
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) Color(0xFF8B5CF6) else Color(0xFF394150),
                shape = RoundedCornerShape(16.dp),
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1B2231)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF1B2231))
                .padding(18.dp),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = item.title,
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                )
                if (item.subtitle.isNotBlank()) {
                    Text(
                        text = item.subtitle,
                        color = Color(0xFF9CA3AF),
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private data class ComposeDetailEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
)

private data class ComposeDetailData(
    val id: String,
    val kind: String,
    val contentKind: String,
    val name: String,
    val description: String,
    val subtitle: String,
    val genres: List<String>,
    val episodes: List<ComposeDetailEpisode>,
)

private fun parseComposeDetail(payload: String?): ComposeDetailData? {
    if (payload.isNullOrBlank() || payload.length > CineHubComposeShellActivity.MAX_PAYLOAD_CHARS) return null
    return try {
        val json = org.json.JSONObject(payload)
        val selection = ComposeDetailSelectionPolicy.normalize(
            json.optString("id"), json.optString("kind"), json.optString("contentKind"),
        ) ?: return null
        val name = json.optString("name").trim().take(160)
        if (name.isBlank()) return null
        val genresJson = json.optJSONArray("genres")
        val genres = buildList {
            for (index in 0 until minOf(genresJson?.length() ?: 0, 12)) {
                val genre = genresJson?.optString(index)?.trim()?.take(48).orEmpty()
                if (genre.isNotBlank()) add(genre)
            }
        }
        val videos = json.optJSONArray("videos")
        val episodes = buildList {
            for (index in 0 until minOf(videos?.length() ?: 0, CineHubComposeShellActivity.MAX_DETAIL_EPISODES)) {
                val video = videos?.optJSONObject(index) ?: continue
                val episodeId = video.optString("id").trim().take(256)
                if (episodeId.isBlank()) continue
                val episodeTitle = video.optString("title").trim().take(160)
                add(
                    ComposeDetailEpisode(
                        id = episodeId,
                        title = episodeTitle.ifBlank { "Episódio ${index + 1}" },
                        season = video.optInt("season", 0).coerceAtLeast(0),
                        episode = video.optInt("episode", 0).coerceAtLeast(0),
                    ),
                )
            }
        }
        val release = json.optString("releaseInfo").trim().take(80)
        val rating = json.optString("imdbRating").trim().take(24)
        ComposeDetailData(
            id = selection.id,
            kind = selection.kind,
            contentKind = selection.contentKind,
            name = name,
            description = json.optString("description").trim().take(1600),
            subtitle = listOf(release, rating.takeIf { it.isNotBlank() }?.let { "IMDb $it" })
                .filterNotNull().filter { it.isNotBlank() }.joinToString(" · "),
            genres = genres,
            episodes = episodes,
        )
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun CineHubComposeDetailScreen(
    detail: ComposeDetailData,
    onClose: () -> Unit,
    onSelect: (String, String, String, String) -> Unit,
) {
    val seasons = detail.episodes.map { it.season }.distinct().sorted()
    var selectedSeason by remember {
        mutableStateOf(seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: 0)
    }
    val visibleEpisodes = detail.episodes.filter { it.season == selectedSeason }.sortedBy { it.episode }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("CineHub", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onClose) { Text("Voltar") }
                }
            }
            item {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .background(Color(0xFF20283A), RoundedCornerShape(20.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(detail.name, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    if (detail.subtitle.isNotBlank()) Text(detail.subtitle, color = Color(0xFFCBD5E1), fontSize = 14.sp)
                    if (detail.genres.isNotEmpty()) Text(detail.genres.joinToString(" · "), color = Color(0xFF9CA3AF), fontSize = 13.sp)
                    if (detail.description.isNotBlank()) Text(detail.description, color = Color(0xFFE5E7EB), fontSize = 16.sp)
                    if (detail.episodes.isEmpty()) {
                        Button(onClick = { onSelect("sources", detail.id, detail.kind, detail.contentKind) }) {
                            Text("Ver fontes disponíveis")
                        }
                    } else {
                        Text("${detail.episodes.size} episódios", color = Color(0xFFCBD5E1), fontSize = 14.sp)
                    }
                }
            }
            if (seasons.size > 1) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Temporadas", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            seasons.forEach { season ->
                                Button(
                                    onClick = { selectedSeason = season },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (season == selectedSeason) Color(0xFF6D28D9) else Color(0xFF252B3A),
                                    ),
                                ) {
                                    Text(if (season == 0) "Especiais" else "Temporada $season")
                                }
                            }
                        }
                    }
                }
            }
            if (detail.episodes.isNotEmpty()) {
                item {
                    Text(
                        if (selectedSeason == 0) "Especiais" else "Temporada $selectedSeason",
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
                itemsIndexed(visibleEpisodes) { _, episode ->
                    Button(
                        onClick = {
                            val episodeKind = ComposeDetailSelectionPolicy.episodeKind(detail.kind, detail.contentKind)
                            onSelect("episode", episode.id, episodeKind, detail.contentKind)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B2231)),
                    ) {
                        Text(
                            text = "${if (episode.episode > 0) "${episode.episode}. " else ""}${episode.title}",
                            color = Color.White,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
