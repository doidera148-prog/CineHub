# Roadmap de Paridade — CineHub

Guia de evolução do CineHub baseado nos recursos do `notdxbi/dxbi-stremio, https://github.com/notdxbi/dxbi-stremio/tree/main/tv`, adaptado à arquitetura nativa do repositório: `web/` (JS/CSS local), `src-tauri/src/` (Rust + `libmpv`), `src-tauri/plugins/tauri-plugin-exoplayer/` (Kotlin + Jetpack Compose no Android Mobile e Compose for TV com `androidx.tv.material3`, `LazyRow`, `LazyColumn`, `FocusRequester`, `AndroidView` + `ExoPlayer/Media3`) e `google-tv/` (manifesto e recursos de TV).

**Regra:** Ao concluir 1 item, marque `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

## Fase 1 — Home, Catálogos e Visual (`web/`, `src-tauri/plugins/tauri-plugin-exoplayer/`, `google-tv/`)

- [x] **Abertura e Sons:** Animação rápida inicial com som opcional e efeitos sonoros configuráveis na interface.
- [ ] **Onboarding de Catálogos:** Instalação em 1 clique de catálogos gratuitos na primeira abertura sem addons (`web/app.js` e telas Compose).
- [ ] **Hero Billboard Rotativo:** Banner principal em tela cheia com logo/fallback em texto, sinopse, classificação, botões de ação e rotação via toque ou D-pad (`FocusRequester` e `androidx.tv.material3`).
- [ ] **Cards Expansíveis com Prévia:** Expansão ao focar pôster na `LazyRow` com gêneros, nota e trailer sem som via `AndroidView` + `ExoPlayer/Media3`.
- [ ] **Continuar Assistindo e Minha Lista:** Fileiras horizontais (`LazyRow`) com miniaturas largas e barra de progresso.
- [ ] **Selos de Episódios e No Ar Esta Semana:** Badges de novos episódios e fileira (`LazyRow`) com contagem para próximos lançamentos.
- [ ] **Personalização da Home:** Reordenar, ocultar e renomear fileiras (`LazyColumn`), salvando por perfil em `src-tauri/src/store.rs`.
- [ ] **Temas, Cor Dinâmica e Zoom:** Cores de destaque, extração de cor da capa mantendo contraste no Web e no tema Jetpack Compose, grade clássica e zoom de interface.
- [ ] **Títulos Já Assistidos:** Opção para esmaecer ou ocultar obras concluídas nas listas e buscas (`LazyRow`/`LazyColumn`).
- [ ] **Navegação Horizontal e Ver Todos:** Rolagem fluida (`LazyRow` + `LazyColumn` com `FocusRequester`), pôsteres adaptativos e tela "Ver Todos".

## Fase 2 — Detalhes, Metadados e Filtros (`web/app.js`, `src-tauri/src/`, `src-tauri/plugins/tauri-plugin-exoplayer/`)

- [ ] **Notas e Críticas:** Avaliações públicas e suporte opcional a chaves locais para metadados extras nos detalhes Web e Jetpack Compose.
- [ ] **Tags de Episódios e Finale:** Sinalização de episódios especiais/filler nas temporadas (`LazyRow`/`LazyColumn`) e ocultação de "Próximo Episódio" no fim da temporada.
- [ ] **Ordenação e Filtros de Streams:** Ordenar por qualidade/seeds/tamanho e filtrar por resolução, idioma, fonte, cache e HDR/Dolby Vision.
- [ ] **Reprodução Imediata com Fallback:** Botão principal (`FocusRequester`) que escolhe a melhor fonte e alterna automaticamente em caso de erro no `ExoPlayer/Media3` ou `libmpv`.

## Fase 3 — Player Avançado, Áudio e Legendas (`web/`, `src-tauri/src/`, `src-tauri/plugins/tauri-plugin-exoplayer/`)

- [ ] **Pular Abertura e Créditos:** Integração com `src-tauri/src/skip.rs` e botão flutuante (`androidx.tv.material3` + `FocusRequester`) sobre `AndroidView` + `ExoPlayer/Media3` e `libmpv`.
- [ ] **Próximo Episódio (Up Next):** Overlay Compose (`FocusRequester`) nos segundos finais sobre `AndroidView` (`ExoPlayer/Media3`) ou `libmpv` com pré-buffer.
- [ ] **Controles Rápidos, Relógio de Término e PiP:** Saltos rápidos, gestos no Android Mobile Compose, hora exata de término e Picture-in-Picture via `MediaSession` + `ExoPlayer/Media3`.
- [ ] **Imagem, Shaders e Som:** Remoção de barras pretas, zoom rápido, shaders GPU (`libmpv`), realce de diálogos e modo noturno (`DynamicsProcessing` no `ExoPlayer/Media3` e filtros `libmpv`).
- [ ] **Legendas Duplas e Sincronização:** Dois idiomas simultâneos (`SubtitleView` no `AndroidView` + `ExoPlayer/Media3` e `libass` no `libmpv`), alinhamento por fala recente (`LazyColumn` + `FocusRequester`) e estilo customizável.
- [ ] **Estatísticas em Tempo Real:** Painel com codecs (`ExoPlayer/Media3` `DecoderCounters` e `libmpv`), resolução, bitrate, buffer e peers.
- [ ] **Reconexão e Player Externo:** Retomada automática após queda temporária e envio para players externos com sincronização de progresso.
- [ ] **Captura de Janela no Desktop:** Composição compatível no `src-tauri/src/player.rs` (`libmpv`) sem tela preta.

## Fase 4 — Perfis, Controle Parental e Offline (`src-tauri/src/store.rs`, `src-tauri/src/torrent.rs`, `web/`, `src-tauri/plugins/tauri-plugin-exoplayer/`)

- [ ] **Perfis Locais e Ocultar Títulos:** Seleção de perfil em Kotlin + Jetpack Compose e Compose for TV (`LazyRow`, `androidx.tv.material3`, `FocusRequester`) com listas e itens ocultos isolados.
- [ ] **Perfil Infantil e PIN Parental:** Filtro por faixa etária e bloqueio de ajustes por teclado numérico (`FocusRequester`).
- [ ] **Sincronização Opcional (Opt-in):** Sincronização desativada por padrão de listas e layout entre aparelhos, mantendo PIN e dados sensíveis locais.
- [ ] **Downloads Offline:** Gerenciador (`LazyColumn` com `androidx.tv.material3`) integrado ao `src-tauri/src/torrent.rs` e `DownloadManager` do `ExoPlayer/Media3`.
- [ ] **Estatísticas de Uso:** Resumo local por perfil de horas assistidas e títulos concluídos.

## Fase 5 — Rede Local, Watch Parties e Addons (`web/app.js`, `src-tauri/src/`, `src-tauri/plugins/tauri-plugin-exoplayer/`)

- [ ] **Handoff de Torrents na LAN:** Descoberta na rede local para delegar downloads de TV/Mobile para o CineHub no PC.
- [ ] **Watch Parties Sincronizadas:** Salas com sincronização protegida de timestamp, chat, reações e pausa automática por buffering no `ExoPlayer/Media3` e `libmpv`.
- [ ] **Organizador e Backup de Addons:** Reordenação de prioridade (`LazyColumn` + `FocusRequester`), ativação de catálogos e exportação/importação de configuração.
- [ ] **Diagnóstico e Logs Sanitizados:** Modal acessível por toque/D-pad coletando status do proxy e player (`ExoPlayer/Media3` ou `libmpv`) via `src-tauri/src/diag.rs` sem expor tokens ou IPs privados.
