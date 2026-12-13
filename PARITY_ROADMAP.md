# Roadmap Definitivo de Paridade 100% — CineHub × dxbi-stremio (v2.38.11)

Este arquivo guia os ciclos autônomos de evolução do CineHub, mapeando literalmente **todos** os recursos, comportamentos de UX e alvos de plataforma do `notdxbi/dxbi-stremio` (até a v2.38.11) adaptados à stack nativa do projeto (JS/CSS local, Rust/Tauri 2 e Kotlin/Compose + AndroidX Media3 para TV & Mobile), sem dependências externas.

**Regra para o Agente:** Ao concluir 1 item deste roadmap em um ciclo, marque-o como `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

## Fase 1 — Experiência Home, Catálogos, Temas e Visual Cinema (`web/app.js`, `web/style.css`, `web/google-tv.css`)

- [x] **Intro Cinematográfica e Efeitos Sonoros Opcionais:** Animação de abertura rápida ao iniciar com som original opcional (pulável com `Esc`/Voltar) e sons suaves de navegação de interface configuráveis.
- [x] **Onboarding Inicial de Catálogos:** Na primeira execução sem addons instalados, oferecer adição explícita em 1 clique de catálogos gratuitos padrão (_Streaming Catalogs_, _Anime Catalogs/MAL_ e _TMDB Collections_) na Home Web e na interface nativa Compose de Android/Google TV e mobile, com adiamento persistente e nova tentativa para falhas parciais.
- [ ] **Hero Billboard Rotativo na Home:** Banner principal em tela cheia com arte/logo do título (com fallback limpo em texto caso não haja logo no idioma ativo), sinopse curta, classificação indicativa, botão "Assistir agora" (_Just press Play_), "Mais Informações" e rotação suave com suporte a D-pad e teclado.
- [ ] **Hover Cards Expansíveis com Prévia de Trailer:** Ao focar/passar o cursor em um pôster (desktop e opcional na TV), expandir o card suavemente afastando os vizinhos, exibindo gêneros, ano, nota e prévia de trailer sem som (com botão de tela cheia e fallback seguro caso não haja trailer).
- [ ] **Cards Largos de "Continuar Assistindo" e "Minha Lista":** Miniaturas horizontais (_landscape_) com arte do título e barra de progresso em _Continuar Assistindo_, além de fileira dedicada para _Minha Lista_ (unificada ou separada por Filmes e Séries).
- [ ] **Selos de Novos Episódios e Fileira "No Ar Esta Semana" (Airing This Week):** Badges indicando novos episódios disponíveis em séries da biblioteca e fileira na Home com contagem regressiva para próximos lançamentos.
- [ ] **Customização da Home (Customise Home):** Permitir reordenar, ocultar ou renomear qualquer fileira de catálogo, salvando por perfil no `store.rs` (mantendo _Continuar assistindo_ protegida).
- [ ] **Cores Dinâmicas por Título, Temas e Zoom de Interface:** 8 cores de destaque (_accent colors_), modo _Match each title's colours_ (extrai cor dominante da capa para a página de detalhes/player mantendo contraste legível), alternância entre Visual Cinema e Grade Clássica, e slider de _Interface Zoom_.
- [ ] **Controle de Títulos Já Assistidos (Watched Titles):** Opção para esmaecer (_dim_) ou ocultar títulos já concluídos nas abas Descobrir, Busca e fileiras da Home.
- [ ] **Navegação Horizontal, Pôsteres Adaptativos e "Ver Todos":** Rolagem horizontal fluida por fileira, carregamento de pôsteres em alta resolução conforme o tamanho da tela (na TV, apenas o item focado), suporte completo a setas do teclado (ocultando cursor até o mouse mover) e modal/tela "Ver Todos" otimizada.

## Fase 2 — Página de Detalhes, Metadados, Notas e Filtros de Stream (`web/app.js`, `src-tauri/src/`)

- [ ] **Agregador de Avaliações e Críticas:** Exibir notas de IMDb, Kitsu/AniList (para animes), Rotten Tomatoes e Metacritic nos cards/detalhes, resumo crítico via Wikidata/Wikipedia e suporte opcional a chaves locais de **TMDB** (avaliações de público e fotos de elenco) e **MDBList** (Letterboxd, Trakt e RT Audience).
- [ ] **Tags de Episódios, Guia de Filler e Selo de Finale:** Sinalizar episódios _filler_, recaps ou especiais nas listas de temporadas (com opção de pular fillers automaticamente) e ocultar botão "Próximo Episódio" no último episódio da temporada.
- [ ] **Barra de Ordenação e Filtros Inteligentes de Streams:** Permitir ordenar streams por ordem de addon, qualidade, seeds ou tamanho, e filtrar por **Qualidade** (4K, 1080p, 720p, SD), **Idioma** (bandeiras/nome da release), **Fonte** (Remux, BluRay, WEB, HDTV), **Provedor/Addon**, **Instantâneo/Cached** (Debrid) e **HDR / Dolby Vision** (ocultando de fato os itens filtrados).
- [ ] **Just Press Play com Fallback Inteligente:** Botão de reprodução imediata que escolhe o melhor stream conforme idioma/qualidade preferidos e, em caso de falha de reprodução, tenta o próximo stream automaticamente (priorizando releases compatíveis e deixando Dolby Vision por último em dispositivos sem suporte).

## Fase 3 — Player Avançado, Shaders, Áudio, Legendas e Maratona (`web/`, `src-tauri/src/`, `media3` / `libmpv`)

- [ ] **Skip Intro, Recap & Créditos:** Integração com bases de tempo (`skip.rs` / TheIntroDB / AniSkip) e UI do player (Web e Compose + `androidx.media3`) exibindo botão flutuante acessível por D-pad/Enter para pular abertura/recap/créditos ou opção de pulo automático.
- [ ] **Contagem Regressiva "Próximo Episódio" (Up Next) & Pré-carregamento:** Overlay nos segundos finais com miniatura do próximo capítulo, pré-buffer antecipado para início instantâneo e cancelamento rápido.
- [ ] **Controles Rápidos, Relógio de Término, Miniaturas na Barra e PiP:** Atalhos de salto ±10s, teclas `0–9` para saltar porcentagens, relógio no canto superior mostrando hora atual e **hora exata em que o vídeo termina**, miniaturas ao navegar na linha do tempo, Picture-in-Picture (PiP via `MediaSession`), memória de volume/velocidade por perfil e guia de atalhos (`?`).
- [ ] **Painel de Imagem, Shaders e Som (Picture & Sound):**
    - _Imagem:_ Remoção automática de barras pretas embutidas (ideal para monitores ultrawide) e zoom rápido (`110%`, `125%`, `133%`).
    - _Shaders GPU (`libmpv`):_ **Anime4K v4** (restauração e upscaling em tempo real para animes), **Sharpen / AMD FidelityFX CAS** (nitidez para live-action) e modo **Auto** com rebaixamento automático caso a GPU não acompanhe.
    - _Som:_ **Dialogue Boost** (realce de vozes/canal central) e **Modo Noturno** (compressão dinâmica via `DynamicsProcessing` no Android Media3 e filtros `lavfi` no `libmpv`).
- [ ] **Legendas Duplas, Sincronização em 1 Clique e Personalização:** Exibição simultânea de dois idiomas de legenda (topo e base, via `SubtitleView` customizado no Media3 e `libass` no `libmpv`), janela de sincronização mostrando as falas recentes para alinhar clicando na frase ouvida (ou ajuste fino `±0.25s`), customização de cor/contorno/sombra/fonte instalada no sistema e opção de iniciar legendas desligadas por padrão.
- [ ] **Estatísticas Técnicas do Stream em Tempo Real (`Stats`):** Painel acionável por atalho (`D`) exibindo resolução, codecs de vídeo/áudio (`Media3.DecoderCounters`), HDR, bitrate, buffer, frames perdidos, velocidade de download e peers (para HTTP e torrents).
- [ ] **Reconexão Automática e Player Externo com Retorno de Progresso:** Retomar stream automaticamente se o servidor HTTP cair temporariamente no meio do episódio; opção _Open in mpv / VLC / MX Player / Infuse_ sincronizando o ponto de parada de volta ao histórico quando suportado.
- [ ] **Captura de Tela / Compartilhamento de Janela no Desktop:** Garantir composição de vídeo compatível com captura de janela no Discord e OBS sem tela preta.

## Fase 4 — Perfis Locais, Controle Parental, Offline e Estatísticas (`src-tauri/src/store.rs`, `src-tauri/src/torrent.rs`, `web/`, `google-tv/`)

- [ ] **Perfis "Quem está assistindo?" (Who's Watching) e Ocultar Títulos:** Múltiplos perfis locais isolados, cada um com sua _Minha Lista_, _Continuar Assistindo_, layout da Home, volume padrão, estatísticas e lista de **Títulos Ocultos** (para esconder itens indesejados da interface).
- [ ] **Perfis Infantis (Kids Profiles) e PIN Parental:** Perfis restritos por faixa etária (até 7, 12 ou 15 anos) filtrando catálogos e Hero Billboard por classificação indicativa, bloqueando acesso a Configurações/Addons por **PIN parental** e permitindo liberação manual pontual (_Allow for kids_).
- [ ] **Sincronização Opcional de Perfis na Rede/Nuvem (Opt-in):** Sincronização estritamente opcional (_desativada por padrão_, com aviso explícito de privacidade) de lista, títulos ocultos e layout da Home entre dispositivos do mesmo usuário, mantendo PIN parental, estatísticas e links privados 100% locais.
- [ ] **Downloads Offline:** Gerenciador local para baixar filmes e episódios (HTTP direto/Debrid ou via `librqbit`) com gestão de espaço e reprodução sem internet (integrado ao `DownloadManager` do Media3 no Android quando aplicável).
- [ ] **Estatísticas de Visualização (Watch Stats):** Painel local por perfil mostrando horas assistidas, sequências de dias (_streaks_), títulos concluídos e gêneros favoritos.

## Fase 5 — Rede Local, Watch Parties E2E, Addons e Diagnóstico (`web/app.js`, `src-tauri/src/`)

- [ ] **Handoff de Torrents na Rede Local (TV/Mobile -> PC):** Descoberta automática via LAN/mDNS de um nó CineHub rodando no PC para delegar o download/streaming de torrents, poupando RAM, armazenamento e bateria em TV Boxes, Sticks e iPhones.
- [ ] **Watch Parties Criptografadas de Ponta a Ponta (E2E):** Salas sincronizadas sem servidor central de mídia (compartilhando apenas ID do título, hash/release e timestamp via relays leves com criptografia E2E pela chave da sala), incluindo chat, reações, controle pelo host/moderadores, pausa automática por buffering e avanço conjunto de episódios.
- [ ] **Organizador, Ordenação e Backup de Addons:** Interface para reordenar prioridade dos addons, ativar/desativar catálogos, exportar/importar backup completo da configuração de addons e ordenar/filtrar a biblioteca pessoal (mais recentes, antigos, melhor avaliados, gênero, assistidos/não assistidos).
