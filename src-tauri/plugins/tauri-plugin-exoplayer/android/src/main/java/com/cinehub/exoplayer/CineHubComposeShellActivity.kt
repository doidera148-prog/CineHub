package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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

    companion object {
        const val EXTRA_HOME_PAYLOAD = "com.cinehub.exoplayer.HOME_PAYLOAD"
        const val MAX_PAYLOAD_CHARS = 180_000
        const val MAX_ROWS = 18
        const val MAX_ITEMS_PER_ROW = 12
        const val EXTRA_DETAIL_ID = "com.cinehub.exoplayer.DETAIL_ID"
        const val EXTRA_DETAIL_KIND = "com.cinehub.exoplayer.DETAIL_KIND"
        const val EXTRA_CONTENT_KIND = "com.cinehub.exoplayer.CONTENT_KIND"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val catalogs = parsePreviewCatalogs(intent.getStringExtra(EXTRA_HOME_PAYLOAD))
        loadedCatalogCount = catalogs.size
        setContent {
            CineHubComposeTheme {
                CineHubComposeShell(
                    catalogs = catalogs,
                    onClose = ::finish,
                    onSelect = ::selectItem,
                )
            }
        }
    }

    private fun selectItem(item: PreviewItem) {
        val selection = ComposeDetailSelectionPolicy.normalize(item.id, item.kind, item.contentKind) ?: return
        setResult(
            Activity.RESULT_OK,
            Intent()
                .putExtra(EXTRA_DETAIL_ID, selection.id)
                .putExtra(EXTRA_DETAIL_KIND, selection.kind)
                .putExtra(EXTRA_CONTENT_KIND, selection.contentKind),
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

@Composable
private fun CineHubComposeShell(
    catalogs: List<PreviewCatalog>,
    onClose: () -> Unit,
    onSelect: (PreviewItem) -> Unit,
) {
    val featuredFocus = FocusRequester()
    val catalogFocus = FocusRequester()
    val closeFocus = FocusRequester()

    LaunchedEffect(Unit) {
        featuredFocus.requestFocus()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "CineHub",
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(18.dp))
                    Text(
                        text = "PRÉVIA NATIVA · JETPACK COMPOSE",
                        color = Color(0xFF9CA3AF),
                        fontSize = 12.sp,
                        letterSpacing = 1.2.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = onClose,
                        modifier = Modifier
                            .focusRequester(closeFocus)
                            .focusProperties { down = featuredFocus },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF252B3A)),
                    ) {
                        Text("Fechar prévia")
                    }
                }
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF20283A)),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Sua central de entretenimento",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (catalogs.isEmpty()) {
                                "Nenhum catálogo real foi recebido. Volte à Home do CineHub e abra a prévia novamente."
                            } else {
                                "Catálogos reais carregados pelo backend Rust. Prévia nativa somente para leitura."
                            },
                            color = Color(0xFFD1D5DB),
                            fontSize = 16.sp,
                        )
                        Button(
                            onClick = { },
                            modifier = Modifier
                                .focusRequester(featuredFocus)
                                .focusProperties {
                                    up = closeFocus
                                    down = catalogFocus
                                }
                                .height(52.dp),
                        ) {
                            Text("Explorar catálogo")
                        }
                    }
                }
            }

            itemsIndexed(catalogs) { catalogIndex, catalog ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = catalog.title,
                        color = Color.White,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        itemsIndexed(catalog.items) { itemIndex, item ->
                            val firstCatalogTile = catalogIndex == 0 && itemIndex == 0
                            PreviewTile(
                                item = item,
                                focusRequester = if (firstCatalogTile) catalogFocus else null,
                                onFocusUp = if (firstCatalogTile) featuredFocus else null,
                                onSelect = onSelect,
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Prévia somente para leitura. A rede, os addons, o armazenamento e o estado de produção continuam sob controle do CineHub/Rust.",
                    color = Color(0xFF9CA3AF),
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun PreviewTile(
    item: PreviewItem,
    focusRequester: FocusRequester?,
    onFocusUp: FocusRequester?,
    onSelect: (PreviewItem) -> Unit,
) {
    var isFocused by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .width(220.dp)
            .height(116.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(
                if (onFocusUp != null) Modifier.focusProperties { up = onFocusUp } else Modifier,
            )
            .clickable { onSelect(item) }
            .onFocusChanged { isFocused = it.isFocused }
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
