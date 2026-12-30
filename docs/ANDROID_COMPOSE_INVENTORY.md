> **Retomada obrigatória:** antes de cada ciclo, ler integralmente `docs/ANDROID_COMPOSE_EXECUTION_ROUTE.md`, a descrição atual da PR #365, `PARITY_ROADMAP.md` e o topo do `AI_LOG.md`; confirmar HEAD, últimos 15 commits e CI; depois reler os arquivos da camada e a referência dxbi correspondentes. A rota canônica define a ordem de implementação e os gates de saída. Este inventário não substitui essa leitura.

# Inventário Android: Web, Compose e fluxos de entrada

Branch auditada: fix/android-compose-shell-hide-webview
HEAD de referência: f62007b9c2d4cd58f596ac51d7815312c216154c
Objetivo: estabelecer a matriz inicial da Etapa 1 da PR #365. Este documento descreve o que o código atual demonstra; não declara paridade nem conclusão Full Compose.

## 1. Resumo executivo

A interface Web desktop/PWA possui oito rotas principais mais a rota dinâmica de detalhes. No Android/Tauri, a sessão Compose recebe oito identificadores de snapshot: home, search, details, streams, library, addons, settings e home_customize. Filmes, Séries e Animes não são snapshots distintos: são categorias internas da tela home.

A Activity Compose também possui entradas pontuais via Intent/ActivityResult para busca, resultados, detalhes, fontes, biblioteca, addons e configurações. O player Android é aberto separadamente pelo plugin Media3/ExoPlayer; não é uma tela do snapshot Compose.

Riscos imediatos:

- A matriz de rotas não prova cobertura de todas as subrotas, diálogos, estados ou ações.
- A WebView é mantida como runtime JavaScript e ponte; a cobertura de invisibilidade instrumentada já existe, mas precisa ser estendida a todas as entradas, falhas e transições.
- O player Android é uma Activity separada com UI Media3 nativa; sua posição na meta de UI Compose precisa ser decidida explicitamente.
- O HTML global ainda declara host de player, controles, erro, confirmação, busy/toast e offline. É necessário provar que nenhum desses elementos é apresentado no Android.
- O manifesto final Tauri é gerado durante o build e não existe como arquivo versionado. O `patch_manifest.py` acrescenta os launchers mobile/TV à `MainActivity`, mas não declara filtros `VIEW`. A referência dxbi declara `stremio://` como link externo de addon. No CineHub, `ComposeAddonActionPolicy` e `normalize_url` aceitam esse esquema no fluxo de instalação manual, porém isso não registra o esquema no Android nem prova recepção de intents externos.

## 2. Rotas e entradas Web

Fontes: web/app.js (NAV, route(), handleNativeComposeEvent()) e web/index.html.

| Rota/entrada               | Função Web / subfluxos observados                                                                               | Tratamento Android atual                                                                                                                  | Situação                                                                |
| -------------------------- | --------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------- |
| #/ / home                  | Home, catálogo, billboard, categorias Filmes/Séries/Animes, fileiras, preferências e personalização             | Snapshot home; categorias são estado local de CineHubPlatformSessionScreen / CineHubTvSessionScreen; home_customize abre snapshot próprio | Parcial; fileiras, ações e estados pendentes                            |
| #/movies                   | Catálogo de filmes, pesquisa contextual, paginação/atualização                                                  | Sem snapshot movies; categoria movie dentro de home                                                                                       | Paridade não demonstrada                                                |
| #/series                   | Catálogo de séries, pesquisa contextual, paginação/atualização                                                  | Sem snapshot series; categoria series dentro de home                                                                                      | Paridade não demonstrada                                                |
| #/animes                   | Catálogo de animes, pesquisa contextual e contexto anime                                                        | Sem snapshot animes; categoria anime dentro de home                                                                                       | Paridade não demonstrada                                                |
| #/search                   | Busca global, consulta, teclado, resultados e estado sem resultados                                             | Snapshot search; evento search_submit; entradas openComposeSearch e openComposeSearchResults                                              | Parcial; filtros/histórico/paginação pendentes                          |
| #/library                  | Favoritos, progresso, importar/exportar backup e preferências relacionadas                                      | Snapshot library; remover/selecionar título; EXTRA_LIBRARY_PAYLOAD                                                                        | Parcial; import/export/abas/estados pendentes                           |
| #/addons                   | Comunidade/Instalados, busca/filtros, health check, instalar/remover, instalação manual; entrada torrent/magnet | Snapshot addons; install/remove e instalação manual; EXTRA_ADDONS_PAYLOAD                                                                 | Parcial; busca/filtros/torrent/magnet e estados pendentes               |
| #/settings                 | Tema, intro/sons, legendas, skip, estatísticas torrent, atualização desktop/Android, telemetria e diagnósticos  | Snapshot settings; salvar, atualizar, exportar diagnóstico e estatísticas; EXTRA_SETTINGS_PAYLOAD                                         | Parcial; todos os campos, grupos e persistência precisam ser conferidos |
| #/detail/:kind/:id[/anime] | Metadados, sinopse, temporadas/episódios, seleção de fontes e episódio                                          | Snapshot details; detail_open carrega metadados; seleção retorna por ActivityResult                                                       | Parcial; elenco, especiais/fillers e ações adicionais não comprovados   |
| Seleção de fontes          | Busca, loading, opções, retry, player/external e seleção de episódio/arquivo                                    | Snapshot streams; stream_select e stream_pick; ActivityResult devolve índice/ação                                                         | Parcial; filtros/ordenação/estados pendentes                            |
| home_customize             | Editar nome, ordem e visibilidade das fileiras                                                                  | Snapshot home_customize; home_preferences_save                                                                                            | Parcial; persistência, recriação e isolamento por perfil pendentes      |

### Entradas diretas do plugin Android

ExoPlayerPlugin.kt expõe entradas nativas além da navegação hash:

- Sessão contínua: openComposeSession / updateComposeSession.
- Busca e resultados: openComposeSearch / openComposeSearchResults.
- Addons, configurações, biblioteca, fontes e detalhes: openComposeAddons, openComposeSettings, openComposeLibrary, openComposeStreams e openComposeDetail.
- Player: play abre a Activity do player Media3/ExoPlayer e publica progresso/diagnósticos ao runtime.
- A Activity usa extras explícitos EXTRA_SESSION_ID, EXTRA_SEARCH_MODE, EXTRA_SEARCH_RESULTS_PAYLOAD, EXTRA_ADDONS_PAYLOAD, EXTRA_SETTINGS_PAYLOAD, EXTRA_LIBRARY_PAYLOAD, EXTRA_STREAMS_PAYLOAD e EXTRA_DETAIL_PAYLOAD; resultados retornam por ActivityResult.

Não confundir entradas de ActivityResult com rotas persistentes do router Web. Cada entrada precisa de regra de Back, foco inicial/restaurado, cancelamento e retorno documentados.

## 3. Superfícies globais HTML e elementos dinâmicos

web/index.html declara:

- Inicialização/estado: android-compose-boot, route-announcer, offline, busy e toast.
- Navegação/pesquisa: sidebar, nav-main, main-content, top-search-form e view.
- Player: player, close-player, player-title, next-ep, skip-seg, pip, video, player-error, player-error-retry, player-error-sources, native-controls, seek/volume/áudio/legenda/fullscreen.
- Confirmação global: dialog#confirm.

app.js gera DOM dinamicamente para:

- Home/billboard, cards, fileiras, menus e personalização de Home.
- Pesquisa global e pesquisa contextual de catálogo.
- Biblioteca, importação/exportação e preferências associadas.
- Addons: tabs, filtros, pesquisa, verificação de saúde, instalação/remoção e formulário manual.
- Detalhes, temporadas/episódios, seleção e retry de streams.
- Configurações, grupos de preferências, atualização de app, permissões/notificações, telemetria e exportação de diagnóstico.
- Preview de conteúdo e overlays de player/erro/next/skip.
- Intro cinematográfica e sons de navegação.

| Superfície Web                      | Destino Android identificado                                                   | Lacuna                                                                    |
| ----------------------------------- | ------------------------------------------------------------------------------ | ------------------------------------------------------------------------- |
| Navegação lateral/topbar            | Bottom navigation Mobile; rotas/foco D-pad TV; busca nativa                    | Deep links e todas as transições/Back                                     |
| #view e páginas                     | Composables Home/Search/Library/Addons/Settings/Details/Streams/Home Customize | Estados e subfluxos incompletos                                           |
| Busy/toast/offline/announcer        | Mensagens/snapshots Compose e feedback Android                                 | Mapear origens e provar que HTML não aparece                              |
| dialog#confirm e diálogos dinâmicos | AlertDialog/diálogos Compose em alguns fluxos                                  | Inventariar cada confirmação, menu, seletor e formulário                  |
| Player Web + controles              | Activity Media3/ExoPlayer; progresso retorna ao runtime JS                     | UI atual não é tela de sessão Compose                                     |
| Erro/retry/next/skip/PiP            | Tratamento no player Media3/ExoPlayer                                          | Mapear estados e equivalência de ações                                    |
| Preview/hover                       | Cards/hero Compose abrem detalhes                                              | Preview semântico e ações secundárias não comprovados                     |
| Intro/sons                          | Não encontrada tela equivalente no shell Compose auditado                      | Decidir se é desktop-only ou requisito Android                            |
| Kodi panel/ações                    | Integração JS em web/kodi.js                                                   | Confirmar se existe entrada Android; não excluir sem verificar plataforma |

## 4. Modelo de telas Compose atual

parseComposeSessionSnapshot aceita oito IDs: home, search, details, streams, library, addons, settings e home_customize.

| Snapshot       | Mobile                                                | Google TV                               | Dados/ações principais                                      | Testes já localizados                                                                                    |
| -------------- | ----------------------------------------------------- | --------------------------------------- | ----------------------------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| home           | Home, categorias, fileiras, hero e navegação inferior | Home, categorias e navegação D-pad/foco | catálogo, pesquisa, detalhes, consentimento, personalização | CineHubComposeShellActivityTest.mobileHomeShowsExplicitEmptyCatalogAndErrorStates; renderização de rotas |
| search         | Busca e resultados                                    | Busca e resultados com foco D-pad       | search_submit, seleção de resultado                         | mobileComposeShellRendersEverySupportedSessionRouteNatively e equivalente TV                             |
| details        | Detalhes/episódios                                    | Detalhes/episódios com foco/restauração | detail_open, seleção de episódio/fontes                     | CineHubComposeSelectionFlowTest                                                                          |
| streams        | Opções/retry                                          | Opções/retry por D-pad                  | stream_pick play/external/retry                             | CineHubComposeSelectionFlowTest                                                                          |
| library        | Lista e seleção/remoção                               | Tela própria e foco                     | library_remove, seleção                                     | googleTvLibraryShowsExplicitEmptyStateAndRestoresBackFocus; renderização                                 |
| addons         | Instalados/comunidade e ações                         | Instalados/comunidade e D-pad           | addon_action, addon_manual_install                          | CineHubComposeAddonsFlowTest.addonOperationStatusIsRenderedInCompose                                     |
| settings       | Preferências e atualização                            | Configurações/foco D-pad                | settings_save, updater_action, diagnóstico/telemetria/stats | CineHubComposeSettingsFlowTest; testes de consentimento                                                  |
| home_customize | Personalização                                        | Personalização D-pad                    | home_preferences_save                                       | Renderização; interação/persistência pendentes                                                           |

A Activity possui entradas independentes de sessão para pesquisa, resultados, addons, configurações, biblioteca, streams e detalhes. Testes de renderização não substituem testes de cada contrato ActivityResult nem estados de erro/cancelamento.

## 5. Estados a rastrear por tela

Os estados abaixo são candidatos a provar, não afirmação de que todos já estão implementados.

| Tela/fluxo     | Loading                             | Empty                  | Error                          | Offline                        | Timeout                | Retry                        | Parcial                           | Sessão expirada            |
| -------------- | ----------------------------------- | ---------------------- | ------------------------------ | ------------------------------ | ---------------------- | ---------------------------- | --------------------------------- | -------------------------- |
| Home/catálogos | descoberta/carregamento por fileira | sem títulos/sem addons | falha de catálogo              | catálogo em cache/indisponível | addon lento            | atualizar catálogo           | fileiras parciais                 | snapshot/runtime perdido   |
| Search         | consulta                            | sem resultados         | erro da busca                  | sem rede                       | addon lento            | repetir consulta             | alguns addons responderam         | sessão inválida            |
| Details        | meta/episódios                      | sem vídeos/metadados   | meta falhou                    | cache/sem rede                 | addon lento            | reabrir detalhes             | meta sem alguns campos            | sessão inválida            |
| Streams        | busca/preparação torrent            | nenhuma fonte          | erro addon/player              | sem rede                       | busca/metadata timeout | buscar novamente/outra fonte | fontes parciais                   | seleção obsoleta           |
| Library        | carregamento                        | sem favoritos          | storage inválido               | operação local deve continuar  | geralmente N/A         | reabrir/recarregar           | item inválido isolado             | runtime reiniciado         |
| Addons         | comunidade/health check             | sem addons             | install/remove/manifest falhou | comunidade indisponível        | health check lento     | verificar/instalar novamente | parte da comunidade disponível    | ação obsoleta              |
| Settings       | release/diagnósticos                | sem atualização/dados  | permissão/IO falhou            | consulta indisponível          | endpoint lento         | verificar novamente          | algumas categorias disponíveis    | Activity/session recriada  |
| Home Customize | montar preferências                 | sem fileiras           | persistência falhou            | preservar local-first          | geralmente N/A         | salvar novamente             | IDs inválidos/removidos           | perfil/sessão mudou        |
| Player         | preparar/buffering                  | sem mídia/track        | decoder/proxy/torrent          | perda de rede                  | preparação lenta       | retry/outra fonte            | áudio sem vídeo/legendas ausentes | Activity/processo recriado |

Cada célula precisa ser ligada ao payload/bridge real, mensagem Compose, ação de recuperação e teste. Estados não aplicáveis devem ser justificados.

## 6. Deep links, notificações e entrada pelo player

- Os manifests versionados de `tauri-plugin-exoplayer` e `tauri-plugin-android-updater` não declaram filtros próprios de deep link. O manifest principal é gerado pelo Tauri e ajustado por `src-tauri/google-tv/patch_manifest.py`; o patch atual só garante categorias MAIN/LAUNCHER/LEANBACK_LAUNCHER e banner.
- A referência `notdxbi/dxbi-stremio/tv/app/src/main/AndroidManifest.xml` declara um filtro `VIEW` com `DEFAULT`, `BROWSABLE` e `stremio` para receber links externos de addons. CineHub aceita `stremio://` apenas como URL inserida no fluxo manual Compose/Web/Rust (`ComposeAddonActionPolicy.normalize` → `normalize_url`); não foi encontrada integração Android de intent VIEW/`onNewIntent`. Não adicionar filtro isolado antes de implementar o encaminhamento seguro até a ponte Tauri, pois isso poderia abrir o app sem instalar o addon.
- O worker de notificações de atualização cria PendingIntent para o launch intent do pacote com CLEAR_TOP | SINGLE_TOP; não foi encontrado payload de navegação para tela específica.
- A validação do workflow `50207604063`, job Android `154843987574`, no SHA `b49e9c706921f64b24eb26596897f647e81c2411`, executou `aapt dump xmltree` sobre os quatro APKs finais e confirmou `LAUNCHER`, `LEANBACK_LAUNCHER` e `MainActivity`; artefato `17186859836`. O dump integral não foi preservado nessa execução. A partir do próximo build, `.github/workflows/build.yml` publicará `cinehub-android-manifest-audit` com `aapt dump xmltree`, `badging` e `permissions` dos quatro APKs (arm, arm64, x86 e x86_64), permitindo concluir a auditoria dos filtros e permissões no manifesto efetivamente instalado.
- O player é iniciado pelo comando plugin:exoplayer|play; seu retorno inclui progresso Media3 → JavaScript (posição/pausa/término), lifecycle, próxima fonte/episódio e encerramento. Mapear todas as entradas de notificação/intent do player continua pendente.

## 7. Referência dxbi-stremio consultada

tv/README.md descreve a separação entre UI phone e shell TV e a ponte de reprodução. Arquivos lidos:

- tv/app/src/main/java/com/notdxbi/dxbi/tv/PhoneHooks.kt: contratos PlayerHost e PlayerHooks (data source, controls, started/changed/leaving/keep/release).
- tv/app/src/mobile/java/com/notdxbi/dxbi/tv/Phone.kt: Phone.Target para Player, External, Cast e Download; integração de páginas e player.
- tv/app/src/tv/java/com/notdxbi/dxbi/tv/Phone.kt: implementação no-op no flavor TV.
- tv/app/src/mobile/java/com/notdxbi/dxbi/tv/PhonePlayer.kt, PlayerGestures.kt e tv/app/src/main/java/com/notdxbi/dxbi/tv/PlayerControls.kt: hooks de player, gestos e controles.
- tv/app/src/mobile/java/com/notdxbi/dxbi/tv/phone/ui/: Home, Details, Search/Discover, Addons, Playback Settings, Customize Home, Library, Settings, StreamPicker, Downloads, Profiles, Stats e PartySheet.
- tv/app/src/mobile/java/com/notdxbi/dxbi/tv/Cast.kt, ExternalPlayer.kt e Downloads.kt: destinos Cast, app externo e downloads.

A referência separa capacidades phone por hooks e targets, mantendo flavor TV sem implementação phone. CineHub tem hooks de plataforma e player Media3, mas a matriz ainda precisa cobrir Cast, player externo, downloads, perfis, estatísticas, Watch Party e controles completos.

## 8. Testes/evidências existentes identificados

- CineHubComposeShellActivityTest: renderização das rotas suportadas Mobile/TV, Home vazio/erro Mobile, biblioteca TV vazia/foco, Activity/session recreation e invisibilidade WebView no cenário coberto.
- CineHubComposeSelectionFlowTest: seleção de episódio anime, fontes de filme, streams e arquivos torrent, busy/retry.
- CineHubComposeAddonsFlowTest: estado de operação de addon.
- CineHubComposeSettingsFlowTest: foco inicial e canal de atualização na TV.
- CineHubComposeTelemetryConsentTest: permitir/negar consentimento e erro de armazenamento.
- Evidência histórica: cinco testes de gestos Mobile do Player foram aprovados na Fase 0; a classe correspondente não existe na árvore atual e essa evidência não representa uma suíte executável no HEAD atual.
- Esses testes não provam cobertura integral de deep links, intents de notificação, estados por tela, todos os diálogos, persistência de personalização, todos os fluxos de player ou paridade de cada recurso dxbi.

## 9. Pendências para fechar a Etapa 1

1. Baixar e inspecionar o artefato `cinehub-android-manifest-audit` do próximo build após a mudança no workflow; verificar filtros MAIN/VIEW, esquemas, exported, permissões e Activities em cada ABI. A referência dxbi possui `stremio://` VIEW; CineHub ainda não tem encaminhamento Android comprovado, portanto não registrar o filtro sem completar o contrato de entrega à ponte.
2. Fazer inventário exaustivo de diálogos, menus, sheets, formulários, seletores e overlays gerados dinamicamente, incluindo ações/callbacks Android.
3. Percorrer estados reais dos payloads e falhas da ponte, associando cada estado a representação Compose e teste.
4. Fechar matriz completa tela/fluxo → Compose Mobile → Compose TV → contrato → teste → workflow/job/SHA.
5. Confirmar por testes que nenhuma entrada, erro, background/foreground ou recriação revela UI Web e que player não cria superfície visual Web no Android.
6. Classificar player Media3 Activity, intro, Kodi e demais superfícies como Compose Android, UI nativa não-Compose justificada ou desktop-only; não presumir exclusão.

Status: inventário-base criado. A Fase 6.1 e a Etapa 1 permanecem abertas até resolver as seis pendências. Nenhum item de paridade foi marcado como concluído por este documento.

## 10. Atualização de evidências — 19/12/2026

O campo `HEAD de referência` na abertura deste inventário identifica o snapshot usado na criação do documento (`f62007b9...`); não deve ser interpretado como HEAD atual da PR. Na branch `fix/android-compose-shell-hide-webview`, o HEAD documental consultado nesta atualização é `HEAD auditado antes desta correção documental: SHA c7609b20519be458f840bb1f6e91062b09e9e402; branch fix/android-compose-shell-hide-webview; PR #365. O último SHA com evidência instrumentada Android aprovada é 89e17740fa7764bd4c5b12cba88ad53d56721239.

No SHA de implementação `e1085707bd80639bb858a424cabe629b636c928c`, Build `50539980327`, job Android `155945418846`, AVD Google TV API 34, passaram os testes `googleTvHomeCategorySelectionSurvivesActivityRecreation` e `runtimeWebViewRemainsInvisibleDuringComposeActivityReattachmentGap`. O XML JUnit do artefato `17331253939` registra 64 testes, 0 falhas, 0 erros e 14 skips esperados. Isso comprova somente os dois cenários instrumentados; não comprova invisibilidade Web em todos os estados/entradas, recuperação após a tela azul, nem lifecycle/surface completo. A Fase 6.1 e a Etapa 1 continuam abertas.

No SHA `89e17740fa7764bd4c5b12cba88ad53d56721239`, Build CineHub `50543761584`, CodeQL `50543761567` e Prettier `50543758811` passaram. No SHA c7609b20519be458f840bb1f6e91062b09e9e402, Prettier 50547037130 passou; Build 50547042396 e CodeQL 50547042375 ainda estavam em execução na consulta. A formatação subsequente gerou o SHA 7dfb60519e20337254f24e39c45a60453ca59cea, que recebeu novas execuções de Build, CodeQL e Prettier. A evidência instrumentada citada acima pertence ao SHA 89e17740 e não valida os HEADs posteriores. O XML JUnit do artefato `17333545233` (AVD Google TV API 34) registra 64 testes, 0 falhas, 0 erros e 14 skips esperados; `googleTvHomeTopBarOpensNativeSearchRouteWithDpad`, `googleTvHomeCategorySelectionSurvivesActivityRecreation` e `runtimeWebViewRemainsInvisibleDuringComposeActivityReattachmentGap` passaram sem skip/falha/erro. Isso não fecha o inventário geral, a recuperação da tela azul nem o gate Full Compose.

## 11. Evidência de UX para estado vazio de Addons

A tela Compose de Addons explica agora que Cinemeta, AnimeStream e Torrentio são configurados automaticamente pelo backend ao iniciar; se a lista continuar vazia, orienta verificar a conexão e usar a Comunidade ou a instalação manual. O teste instrumentado `emptyAddonStateExplainsAutomaticDefaultSetup` passou nos AVDs Mobile API 34 e Google TV API 34 no Build `50551060963`, job Android `155980130840`, SHA `176e5e42b5fc4d9dd64b68c809e1376d0de28501`. Os relatórios JUnit registram 65 testes, 0 falhas/erros, 17 skips no Mobile e 65 testes, 0 falhas/erros, 14 skips na Google TV. Esta mudança melhora a orientação de recuperação, mas não conclui o onboarding com instalação em um clique nem a paridade integral da tela Addons.
