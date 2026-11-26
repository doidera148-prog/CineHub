package com.cinehub.exoplayer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CineHubComposeTheme {
                CineHubComposeShell(
                    onClose = ::finish,
                )
            }
        }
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

private data class PreviewCatalog(
    val title: String,
    val items: List<String>,
)

@Composable
private fun CineHubComposeShell(onClose: () -> Unit) {
    val featuredFocus = FocusRequester()
    val catalogFocus = FocusRequester()
    val closeFocus = FocusRequester()
    val catalogs = listOf(
        PreviewCatalog("Em alta", listOf("Destaques", "Novidades", "Populares", "Continuar assistindo")),
        PreviewCatalog("Filmes", listOf("Aventura", "Ficção científica", "Drama", "Comédia")),
        PreviewCatalog("Séries", listOf("Lançamentos", "Mais assistidas", "Em andamento", "Finalizadas")),
    )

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
                            text = "Interface experimental para validar navegação por controle remoto, foco e escala de TV.",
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
                        itemsIndexed(catalog.items) { itemIndex, label ->
                            val firstCatalogTile = catalogIndex == 0 && itemIndex == 0
                            PreviewTile(
                                label = label,
                                focusRequester = if (firstCatalogTile) catalogFocus else null,
                                onFocusUp = if (firstCatalogTile) featuredFocus else null,
                            )
                        }
                    }
                }
            }

            item {
                Text(
                    text = "Esta tela usa dados estáticos de demonstração. Nenhum catálogo, addon, player ou armazenamento de produção é alterado.",
                    color = Color(0xFF9CA3AF),
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun PreviewTile(
    label: String,
    focusRequester: FocusRequester?,
    onFocusUp: FocusRequester?,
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
            .onFocusChanged { isFocused = it.isFocused }
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) Color(0xFF8B5CF6) else Color(0xFF394150),
                shape = RoundedCornerShape(16.dp),
            )
            .focusable(),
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
            Text(
                text = label,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
