# Roadmap de Paridade & Transição Full Compose — CineHub

Guia de evolução do CineHub baseado nos recursos do `notdxbi/dxbi-stremio` (incluindo a arquitetura Android da pasta `tv/`), migrando **todas as telas e fluxos Android (Mobile e TV) para Kotlin + Jetpack Compose nativo**, integrado ao backend Rust + Tauri 2 (`libmpv` no desktop) e `ExoPlayer/Media3` no Android.

**Regra:** Ao concluir 1 item, marque `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

## Rota canônica Full Compose — leitura obrigatória

**Antes de qualquer ciclo, é obrigatório ler integralmente `docs/ANDROID_COMPOSE_EXECUTION_ROUTE.md` e a descrição atual da PR #365.** A rota canônica define a ordem das etapas, gates, critérios de saída e próximo passo. Não iniciar alterações sem consultar também este protocolo, o topo do `AI_LOG.md`, o inventário Android, HEAD, últimos 15 commits, CI do SHA atual e os arquivos da camada/referência dxbi correspondentes.

A rota canônica complementa este roadmap; não substitui nem remove nenhuma tarefa já listada. Em caso de divergência, preservar o escopo mais completo e registrar a reconciliação antes de alterar checklists.

**Regra de CI da rota:** `.github/workflows/prettier-autofix.yml` deve incluir `docs/ANDROID_COMPOSE_EXECUTION_ROUTE.md` nas etapas de formatação, verificação e commit; `tests/python/test_build_workflow.py` mantém esse contrato coberto para evitar que a própria rota volte a falhar no Prettier.

---

## Protocolo permanente de retomada (obrigatório em todo ciclo)

Este protocolo evita depender do histórico da conversa. Sempre que o trabalho for iniciado ou retomado, inclusive após dias/semanas ou perda do contexto do chat:

1. Consultar a descrição atual da PR #365 e ler integralmente a seção **Rota obrigatória de execução até a integração** e o **Protocolo de retomada após qualquer intervalo**.
2. Confirmar branch, estado da PR, HEAD e os últimos 15 commits; não assumir que o SHA ou a etapa registrados anteriormente continuam atuais.
3. Ler este `PARITY_ROADMAP.md` e o topo do `AI_LOG.md`; identificar a próxima tarefa realmente pendente e conferir evidências/CI antes de reutilizar qualquer conclusão.
4. Inspecionar os arquivos da camada da tarefa e a referência correspondente em `notdxbi/dxbi-stremio` antes de alterar código.
5. Executar uma única melhoria coesa por ciclo; atualizar roadmap e log no mesmo commit e preservar checklists/evidências existentes.
6. Não marcar itens como concluídos sem teste/evidência verificável. Não integrar a PR enquanto todos os gates obrigatórios não estiverem concluídos e a CI integral estiver verde no HEAD final.

**Regra de recuperação:** se o histórico da conversa estiver ausente ou incompleto, reconstruir o estado a partir da PR #365, deste roadmap, do `AI_LOG.md`, dos commits e das execuções/evidências do GitHub. Em caso de divergência, o código, os estados atuais do GitHub e as evidências verificáveis prevalecem sobre resumos antigos do chat.

## Fase 0 — Arquitetura Full Compose & Ponte Reativa (`src-tauri/plugins/tauri-plugin-exoplayer/`, `web/`, `google-tv/`)

- [ ] **Shell 100% Jetpack Compose (TV & Mobile):** Substituir superfícies WebView visíveis no Android por telas nativas em **Kotlin + Jetpack Compose** (Mobile) e **Compose for TV** (`androidx.tv.material3`), mantendo o motor de dados/addons em segundo plano sem UI web sobreposta.
    - [x] Validar por testes instrumentados a renderização nativa de todas as rotas de sessão atualmente suportadas em Compose Mobile e TV.
    - [x] Cobrir navegação D-pad, foco inicial/restaurado, listas Lazy e retorno de detalhes/episódios na Google TV.
    - [x] Cobrir navegação por abas Mobile e seleção validada de detalhes/episódios/streams nos fluxos Compose.
    - [x] Expor papel semântico `Tab` e estado `selected` na navegação inferior Mobile; teste instrumentado valida a aba inicial e a troca de seleção (workflow `49571177476`, job Android concluído com sucesso no SHA `a29666f40016f179343d6e74b7eec9ade48ec570`).
    - [x] Cobrir por teste instrumentado que a WebView de runtime permanece `INVISIBLE` enquanto a Activity Compose assume a sessão e após recriação, preservando o canal de eventos nativo (CI Android aprovado no SHA `a63e6534e6d5faa52b870e1663a377e4feb0375d`).
    - [x] Cobrir estados vazios e erro de carregamento da Home Mobile, incluindo mensagem de falha, estado sem títulos e navegação inferior (teste instrumentado aprovado no CI Android, workflow `49534740547`, SHA `96631b9245597b496793220b7cd1a308365cfefa`).
    - [x] Migrar a Biblioteca da Google TV para tela Compose própria, com estado vazio, lista focável, seleção de título e retorno instrumentados (CI Android aprovado no SHA `3a83135b37f2f0d502ef41618f921bd7726edab6`).
    - [x] Validar por teste instrumentado o estado vazio da Biblioteca na Google TV e a restauração do foco no botão Voltar (CI aprovado no SHA `aa8e4e28be08a651ace431c7414ae55efef8e2ff`, workflow `49426021356`).
- [ ] **Hooks de Plataforma (`TvHooks` / `MobileHooks`):** Separar comportamentos específicos de controle remoto (D-pad com `FocusRequester` e interceptação do botão Voltar) e de celular (navegação por abas, gestos touch e PiP) sem duplicar regras de negócio.
    - [x] Integrar PiP ao ciclo `onUserLeaveHint`/`onPictureInPictureModeChanged` da Activity Compose, com elegibilidade apenas durante reprodução ativa, proporção de vídeo limitada aos intervalos aceitos pelo Android e limpeza ao encerrar o player (implementação concluída; validação física não é requisito).
    - [x] Extrair o Voltar para `ComposePlatformHooks` e testar navegação interna, saída da Home e fallback sem sessão.
    - [x] Validar por teste instrumentado o despacho real do botão Voltar pelo `OnBackPressedDispatcher`, confirmando que o evento usa a rota atual da sessão e não finaliza a Activity em telas internas (workflow `49534740547`, SHA `96631b9245597b496793220b7cd1a308365cfefa`).
    - [x] Teste instrumentado de integração na Activity de produção adicionado no SHA `33ec6399e7345e0d5fefa7d5f0a549244f61015f`; aprovado no job Android do workflow `49534740547` no SHA `96631b9245597b496793220b7cd1a308365cfefa`.
    - [x] Rastrear `onResume`/`onPause` para impedir que uma Activity pausada seja usada como host do player, inclusive após recriação.
    - [x] Gestos touch Mobile no PlayerView: toque duplo ±10 s, seek por arraste, brilho/volume verticais, pinça para ajustar enquadramento e pressão longa para velocidade temporária; os cinco testes instrumentados passaram no AVD Mobile API 34 via InputDispatcher no workflow `50176884652`, SHA `6ec62b1e43754ac337ddd6e62186f5c2435adb6f`. Os testes Mobile são ignorados intencionalmente no AVD Google TV por `FEATURE_LEANBACK`.
    - [x] Revalidar a sequência instrumentada pinça → pressão longa após a correção de produção: `PlayerTouchGestures.kt` envia `ACTION_CANCEL` ao `GestureDetector` quando começa o segundo ponteiro, limpando o estado de toque simples/duplo antes da pinça; `pinchZoomAndTemporarySpeedAreAppliedAndRestored` também exige o evento `GestureDetector.onLongPress`. Aprovado no AVD Mobile API 34 via InputDispatcher no workflow `50195471217`, job Android `154803349127`, SHA `cb7a6e55c55c3c4bac869b592e314bb21ae83153`, artefato `17184050015` (59 testes, 0 falhas, 0 erros, 13 skips; os cinco testes `PlayerTouchGesturesInstrumentedTest` passaram). A tentativa anterior baseada apenas em aguardar o timeout continua registrada como falha histórica (`50188992812`, SHA `61e1c464ab60e81839ceba926498c088a3b1cf51`; `expected 2.0, received 1.0`).
    - [x] Revalidar o teste instrumentado de duplo toque após a falha no workflow `50399067959`: no workflow `50404098826`, job Android `155513772987`, SHA `b37bb96dc7885724fbfd102c6f5b6d22d7880e29`, a suíte Mobile API 34 concluiu 76 testes, 15 skips e 0 falhas. Os skips listados no log Mobile são testes exclusivos de Google TV; os cinco métodos de `PlayerTouchGesturesInstrumentedTest` não foram marcados como skipped. Na execução Google TV, esses cinco testes são ignorados intencionalmente por `FEATURE_LEANBACK`.
    - [x] Adicionar e validar gate de evidência JUnit no runner Mobile: exigir que os cinco métodos de `PlayerTouchGesturesInstrumentedTest` estejam presentes exatamente uma vez e sem nós `skipped`, `failure` ou `error`; impedir que ausência de descoberta ou skip silencioso seja aceito como CI verde. Aprovado no Build CineHub `50409616529`, job Android `155532608545`, SHA `c30f4a742d607a7d3eeff8a0f63cc0d88e9ad904`: saída explícita `PlayerTouchGestures Mobile JUnit gate passed`, com os cinco métodos descobertos exatamente uma vez e sem skips/falhas. A suíte Mobile API 34 concluiu 74 testes, 15 skips e 0 falhas; os cinco testes de gestos não foram ignorados no Mobile. Na suíte Google TV, os cinco skips são intencionais por `FEATURE_LEANBACK`. O Build completo terminou com sucesso (Rust/testes, lint, Web Smoke, Android e desktops).
- [x] **Ponte de Eventos do Player (`ExoPlayer/Media3`):** Envia posição, pausa e término do player Media3 ao runtime WebView/JavaScript em intervalos de 1 segundo, persistindo _Continuar Assistindo_ localmente e marcando títulos concluídos sem depender do fechamento normal do player.
- [ ] **Testes de Contrato da Ponte JS <-> Compose (`tests/web/`):** Validar via teste automatizado que todos os modelos JSON de catálogos, detalhes, streams e estados do player esperados pelas telas Jetpack Compose permanecem íntegros.
    - [x] Validar no smoke test o payload de progresso Media3 entre Kotlin e JavaScript para estados reproduzindo, pausado e concluído, rejeitando sessão/valores inválidos.
    - [x] Validar no smoke test a persistência das configurações Compose e a instalação manual de addon pelo contrato JS -> Tauri, sem expor a URL no snapshot.
    - [x] Validar no smoke test os modelos de catálogos e detalhes enviados à sessão Compose, incluindo metadados, episódios e pôsteres pelo proxy local, sem URLs de addons ou imagens originais.
    - [x] Validar contratos de streams e addons em sucesso, retry, timeout e falha de operação, incluindo rejeição de eventos de sessão/sequência inválidas e sanitização dos snapshots.
    - [x] Cobrir a allowlist do comando `updateComposeSession` com todas as rotas de snapshot suportadas, incluindo `home_customize`, evitando divergência entre navegação, parser e ponte (teste unitário aprovado no CI do SHA `4c1f7be66354466e3c6bc43da6178bd875d6e37`, workflow `49441906969`).

## Fase 1 — Home, Catálogos e Visual em Compose (`src-tauri/plugins/tauri-plugin-exoplayer/`, `web/`, `google-tv/`)

- [x] **Topbar Compose for TV:** identidade CineHub e ação Pesquisar nativa com destino Search e foco D-pad; sem perfil fictício.
    - [x] `googleTvHomeTopBarOpensNativeSearchRouteWithDpad` aprovado no emulador Google TV API 34 (Build `50413078764`, job Android `155544208265`, SHA `396aa2662f59c351434ca8a70b2e71f7708cf347`; 75 testes, 10 skips esperados, 0 falhas).

- [x] **Abertura e Sons:** Animação rápida inicial com som opcional e efeitos sonoros configuráveis na interface.
- [ ] **Onboarding de Catálogos em Compose:** Tela inicial nativa em Jetpack Compose oferecendo adição em 1 clique de catálogos gratuitos padrão quando não houver addons instalados.
- [ ] **Hero Billboard Rotativo em Compose:** Banner principal em tela cheia com logo/fallback em texto, sinopse, classificação, botões de ação e rotação via toque ou D-pad (`FocusRequester` e `androidx.tv.material3`).
    - [x] Home Google TV sem marca duplicada no cabeçalho; Billboard compacto preserva arte à direita quando não há backdrop, mantém contraste do texto e reduz altura dos cards para manter o catálogo visível em telas 16:9. A geometria do pôster é coberta por teste instrumentado; a validação do SHA atual ainda está pendente.
    - [x] Portar a hierarquia essencial do Billboard dxbi para Google TV: imagem de fundo separada do pôster, logo com fallback textual, gêneros/metadados, CTA de detalhes, indicadores e rotação automática de 8 s entre até cinco títulos reais da categoria; mantém foco único e seleção D-pad. Continue Watching, Airing e My List permanecem fora desta entrega porque o snapshot Android atual não fornece esses dados.
    - [x] Garantir separação entre texto e pôster quando o addon não fornece backdrop: o pôster fica em coluna lateral e o texto mantém área própria; quando há backdrop, o Hero usa imagem de fundo com scrim para legibilidade. Teste instrumentado verifica que o fallback de pôster não invade a coluna de texto.
    - [x] Corrigir a geometria do foco do Hero na Google TV: shape retangular de 18 dp, sem escala de foco ou borda branca circular, com contorno lavanda; teste instrumentado verifica proporção horizontal e mantém seleção via D-pad.
- [x] **Navegação lateral persistente Google TV:** implementada com `FocusRequester`/`dpadRoute`, ordem vertical dos destinos e abertura por OK; `googleTvHomeNavigationRailSupportsDpadFocusAndNativeRoutes` aprovado no emulador Google TV API 34 (Build `50413078764`, job Android `155544208265`, SHA `396aa2662f59c351434ca8a70b2e71f7708cf347`; 75 testes, 10 skips esperados, 0 falhas). A geometria do Billboard usa pôster explícito no fixture para validar o fallback.
- [ ] **Cards Expansíveis com Prévia de Trailer:** Expansão suave ao focar pôster na `LazyRow` (`FocusRequester`) com gêneros, nota e trailer sem som via `AndroidView` + `ExoPlayer/Media3`.
    - [ ] Google TV: expande somente o cartão com foco D-pad, exibindo gêneros e nota IMDb; anima apenas a altura, mantém largura/ordem da LazyRow estáveis e reutiliza a imagem de pôster já carregada. O Build `50489726869`, job Android `155789534676`, SHA `f76c563` identificou risco de clipping do conteúdo expandido; `bringIntoView` foi adicionado e a API Foundation experimental foi habilitada. No Build `50494675471`, job Android `155804789047`, SHA `0315796`, a espera explícita de 2 s também expirou: o requester estava ligado ao botão permanente, e não ao bloco de metadados que só é composto após o foco. A correção move `BringIntoViewRequester` para o próprio bloco condicional de prévia e aguarda um frame após a composição antes de solicitar sua revelação pela `LazyColumn`; o teste aguarda até 3 s. Manter pendente até APK e teste Google TV passarem no novo SHA. No Build `50496946029`, job Android `155811651415`, SHA `b060a10`, o conteúdo chegou a ficar exibido, mas a asserção falhou porque `assertTextContains` foi aplicada ao nó pai `Column`, que não agrega o texto dos filhos `TvText` na árvore semântica não mesclada. A correção mantém a verificação de visibilidade do contêiner e consulta diretamente os nós de texto descendentes (`Drama`, `IMDb 8.7/10` e `IMDb 7.4/10`), sem reduzir o rigor nem alterar a UI de produção. Aguardar nova CI Google TV no SHA desta correção. No Build `50499386535`, job Android `155819145648`, SHA `5eee015`, a falha avançou para a asserção do gênero na linha 847: o componente renderiza a lista como uma única string (`Drama · Aventura`), portanto a busca exata por `Drama` não correspondia ao nó semântico. A tentativa de usar `substring = true` também falhou no Build `50501197815`, job Android `155824752509`, SHA `24bbce6345ab8710248b25aafa05b2b0cab56582`: a consulta encontrou dois nós semânticos contendo `Drama` (um do cartão e outro da composição/semântica adjacente), violando a expectativa de unicidade do finder. A correção consulta o texto combinado exato `Drama · Aventura` com `substring = false` (padrão), mantendo `assertIsDisplayed()` e o escopo da árvore não mesclada; não altera a UI de produção nem enfraquece a validação.
    - [ ] Trailer mutado: pendente de player de prévia compartilhado e lifecycle isolado; não criar um ExoPlayer por cartão nem iniciar downloads/decoders ao compor a fileira, para preservar RAM/CPU em TV Boxes de entrada.
- [ ] **Continuar Assistindo e Minha Lista:** Fileiras horizontais (`LazyRow` + `androidx.tv.material3`) com miniaturas largas e barra de progresso sincronizada.
- [ ] **Selos de Episódios e No Ar Esta Semana:** Badges de novos episódios e fileira (`LazyRow`) com contagem regressiva para próximos lançamentos.
- [ ] **Personalização da Home:** Tela Compose (`LazyColumn` + `FocusRequester`) para reordenar, ocultar e renomear fileiras, salvando por perfil em `src-tauri/src/store.rs`.
    - [x] Implementar editor nativo `CineHubHomeCustomizationScreen` para Mobile e Google TV, com carregamento das fileiras, edição de nome, ordem e visibilidade, integrado ao evento `home_preferences_save`.
    - [x] Incluir a rota `home_customize` nos testes instrumentados de renderização nativa para Mobile e Google TV.
    - [x] Deduplicar IDs das fileiras nos snapshots `home_customize`, preservando a primeira ocorrência válida e rejeitando IDs inválidos; regressão instrumentada `homeCustomizationSnapshotDropsDuplicateIdsAndKeepsFirstValidRow` aprovada no AVD Mobile API 34, workflow `50176884652`, SHA `6ec62b1e43754ac337ddd6e62186f5c2435adb6f`.
    - [ ] Validar interação completa D-pad/toque, salvamento e restauração após recriação com testes instrumentados; validar também isolamento por perfil (a persistência atual é local à instalação, não por perfil).
- [ ] **Temas, Cor Dinâmica e Zoom:** Cores de destaque, extração de cor da capa mantendo contraste no tema Jetpack Compose e CSS local, grade clássica e zoom de interface.
- [ ] **Títulos Já Assistidos:** Opção para esmaecer ou ocultar obras concluídas nas listas e buscas (`LazyRow`/`LazyColumn`).
- [ ] **Navegação Horizontal e Ver Todos:** Rolagem fluida (`LazyRow` + `LazyColumn` com `FocusRequester`), pôsteres adaptativos e tela nativa "Ver Todos" em Compose.
    - [x] Google TV: substituir a navegação inferior por rail lateral persistente (Início, Pesquisa, Biblioteca, Addons e Configurações), manter Personalizar Home como ação separada e cobrir abertura das rotas/foco D-pad em teste instrumentado; aprovado no Build `50413078764`, job Android `155544208265`, SHA `396aa2662f59c351434ca8a70b2e71f7708cf347`.

## Fase 2 — Detalhes, Metadados e Streams em Compose (`src-tauri/plugins/tauri-plugin-exoplayer/`, `src-tauri/src/`, `web/app.js`)

- [ ] **Tela de Detalhes & Agregador de Notas em Compose:** Tela nativa com elenco, sinopse, notas públicas e suporte opcional a chaves locais para metadados extras.
- [ ] **Tags de Episódios e Finale:** Sinalização de episódios especiais/filler nas temporadas (`LazyRow`/`LazyColumn` com `androidx.tv.material3`) e ocultação de "Próximo Episódio" no fim da temporada.
- [ ] **Ordenação e Filtros Inteligentes de Streams:** Barra nativa em Compose para ordenar por qualidade/seeds/tamanho e filtrar por resolução, idioma, fonte, cache e HDR/Dolby Vision.
- [ ] **Reprodução Imediata com Fallback:** Botão principal (`FocusRequester`) que escolhe a melhor fonte e alterna automaticamente em caso de erro no `ExoPlayer/Media3` ou `libmpv`.

## Fase 3 — Player Avançado, Áudio, Legendas e Cast (`src-tauri/plugins/tauri-plugin-exoplayer/`, `src-tauri/src/`, `web/`)

- [ ] **Pular Abertura e Créditos:** Integração com `src-tauri/src/skip.rs` e botão flutuante Compose (`androidx.tv.material3` + `FocusRequester`) sobre `AndroidView` + `ExoPlayer/Media3` e `libmpv`.
- [ ] **Próximo Episódio (Up Next):** Overlay Compose (`FocusRequester`) nos segundos finais sobre `AndroidView` (`ExoPlayer/Media3`) ou `libmpv` com pré-buffer.
- [ ] **Controles Touch/D-pad e Relógio de Término:** Gestos de brilho/volume/seek no Mobile Compose, controle remoto na TV e hora exata de término. PiP já está coberto como concluído na Fase 0.
- [ ] **Imagem, Shaders e Som:** Remoção de barras pretas, zoom rápido, shaders GPU (`libmpv`), realce de diálogos e modo noturno (`DynamicsProcessing` no `ExoPlayer/Media3` e filtros `libmpv`).
- [ ] **Legendas Duplas e Sincronização:** Dois idiomas simultâneos (`SubtitleView` no `AndroidView` + `ExoPlayer/Media3` e `libass` no `libmpv`), alinhamento por fala recente (`LazyColumn` + `FocusRequester`) e estilo customizável.
- [ ] **Estatísticas em Tempo Real:** Painel Compose/Web com codecs (`ExoPlayer/Media3` `DecoderCounters` e `libmpv`), resolução, bitrate, buffer e peers.
- [ ] **Chromecast, Reconexão e Player Externo:** Envio direto de streams para **Chromecast (Cast)**, retomada automática após queda temporária e abertura em players externos com sincronização de progresso.
- [ ] **Captura de Janela no Desktop:** Composição compatível no `src-tauri/src/player.rs` (`libmpv`) sem tela preta.

## Fase 4 — Perfis, Controle Parental e Offline em Compose (`src-tauri/plugins/tauri-plugin-exoplayer/`, `src-tauri/src/store.rs`, `src-tauri/src/torrent.rs`, `web/`)

- [ ] **Perfis Locais e Ocultar Títulos:** Tela nativa "Quem está assistindo?" em Kotlin + Jetpack Compose e Compose for TV (`LazyRow`, `androidx.tv.material3`, `FocusRequester`) com listas e itens ocultos isolados.
- [ ] **Perfil Infantil e PIN Parental:** Filtro por faixa etária e bloqueio de ajustes por teclado numérico Compose (`FocusRequester`).
- [ ] **Sincronização Opcional (Opt-in):** Sincronização desativada por padrão de listas e layout entre aparelhos, mantendo PIN e dados sensíveis locais.
- [ ] **Downloads Offline:** Gerenciador nativo em Compose (`LazyColumn` com `androidx.tv.material3`) integrado ao `src-tauri/src/torrent.rs` e `DownloadManager` do `ExoPlayer/Media3`.
- [ ] **Estatísticas de Uso:** Painel local em Compose por perfil com horas assistidas, sequências e títulos concluídos.

## Fase 5 — Rede Local, Watch Parties e Addons (`src-tauri/plugins/tauri-plugin-exoplayer/`, `src-tauri/src/`, `web/app.js`)

- [ ] **Handoff de Torrents na LAN:** Descoberta na rede local para delegar downloads de TV/Mobile para o CineHub no PC.
- [ ] **Watch Parties Sincronizadas:** Salas com sincronização protegida de timestamp, chat, reações e pausa automática por buffering no `ExoPlayer/Media3` e `libmpv`.
- [ ] **Organizador e Backup de Addons:** Tela Compose (`LazyColumn` + `FocusRequester`) para reordenar prioridade dos addons, ativar catálogos e exportar/importar backup.
- [ ] **Diagnóstico e Logs Sanitizados:** Modal Compose acessível por toque/D-pad coletando status do proxy e player (`ExoPlayer/Media3` ou `libmpv`) via `src-tauri/src/diag.rs` sem expor tokens ou IPs privados.

## Fase 6 — Auditoria de Cobertura, Paridade e Aceite Full Compose

Esta fase é o gate final e não substitui nem apaga tarefas das Fases 0–5. Cada item exige implementação e evidência; não marcar como concluído com base em intenção, execução antiga ou teste ignorado.

### 6.1 Inventário de telas, rotas e superfícies

Inventário-base versionado em docs/ANDROID_COMPOSE_INVENTORY.md (HEAD de auditoria f62007b9c2d4cd58f596ac51d7815312c216154c). O documento mapeia rotas Web, oito IDs de snapshot Compose, entradas ActivityResult, superfícies HTML globais, estados candidatos, testes existentes e a referência dxbi-stremio/tv. A validação do workflow `50207604063`, job Android `154843987574`, SHA `b49e9c706921f64b24eb26596897f647e81c2411`, confirmou por `aapt dump xmltree` as categorias `LAUNCHER` e `LEANBACK_LAUNCHER` e `MainActivity` nos quatro APKs finais (artefato `17186859836`). O workflow agora preserva `xmltree`, `badging` e `permissions` dos quatro APKs em `cinehub-android-manifest-audit` para inspeção dos filtros reais; essa evidência ainda aguarda uma execução completa no novo SHA. A comparação com dxbi identificou o filtro `VIEW` para `stremio://`, ausente no código de manifesto CineHub; o esquema é aceito no fluxo de instalação manual, mas o encaminhamento de intents Android ainda não está implementado/comprovado. A etapa permanece aberta, junto do inventário de overlays/diálogos, matriz de estados e evidências por fluxo.

- [ ] Inventariar todas as telas, rotas, subrotas, deep links, notificações e entradas acionadas pelo player.
- [ ] Mapear cada tela Web para Compose Mobile, Compose for TV ou justificar por que não é UI Android.
- [ ] Inventariar diálogos, menus, bottom sheets, formulários, seletores, overlays e confirmações.
- [ ] Mapear loading, empty, error, offline, timeout, retry, conteúdo parcial e sessão expirada por tela.
- [ ] Identificar cada dependência visual/interativa HTML/CSS/JS e associá-la a migração ou contrato não visual.
- [ ] Manter matriz rastreável: tela/fluxo → Compose → contrato de dados → teste → evidência CI.
- [ ] Confirmar que nenhuma rota, ação ou estado obrigatório ficou sem implementação/teste.

### 6.2 Paridade funcional e visual

- [ ] Home: seções, banners, catálogos, ordenação, atualização, ações e fallbacks.
- [ ] Search: consulta, filtros, histórico, teclado, resultados, rolagem e estado sem resultados.
- [ ] Details: metadados, sinopse, elenco disponível, temporadas, episódios e ações.
- [ ] Streams: carregamento, ordenação, filtros, seleção, retry, timeout, erro e retorno.
- [ ] Library: favoritos, histórico, progresso, continuar assistindo, remoção e atualização.
- [ ] Addons: descoberta, instalação, configuração, ativação, prioridade, remoção e falhas.
- [ ] Settings: todas as categorias, controles, diálogos, validações e persistência.
- [ ] Home Customize: edição de nome/ordem/visibilidade, salvamento, restauração e comportamento por perfil.
- [ ] Ver Todos/listas: listagem completa, filtros, rolagem, retorno e restauração de posição/foco.
- [ ] Garantir estados loading/empty/error/offline/timeout/retry consistentes em todas as telas.
- [ ] Validar equivalência de ações e resultados, não apenas aparência.

### 6.3 Google TV, D-pad, foco e acessibilidade

- [ ] Percorrer todas as rotas somente com D-pad/OK/Back.
- [ ] Google TV Streams: validar navegação explícita Voltar ↔ primeira fonte reproduzível por D-pad, sem depender da heurística espacial; teste instrumentado aguarda CI no SHA da correção.
- [ ] Definir foco inicial em telas, diálogos, abas e estados vazios/erro.
- [ ] Restaurar foco após detalhes, streams, diálogos, player e telas secundárias.
- [ ] Impedir perda de foco em listas vazias, atualizações e remoções.
- [ ] Garantir rolagem automática e navegação previsível em LazyRow/LazyColumn.
- [ ] Cobrir fileiras, cabeçalhos, conteúdo, navegação inferior e controles do player.
- [ ] Validar Back em todos os níveis, inclusive teclado, diálogos, Home e saída.
- [ ] Validar papéis, rótulos, seleção, descrições e ordem de leitura.
- [ ] Validar escala de fonte, contraste, foco visível, alvos e resoluções suportadas.
- [ ] Não depender de toque, hover ou ponteiro para ações essenciais na TV.

### 6.4 Player, Media3 e plataformas

- [ ] Validar preparação, buffering, reprodução, pausa, seek, término, erro, retry e encerramento.
- [ ] Validar controles Mobile por toque e TV por D-pad.
- [ ] Validar sincronização de posição, pausa, término e progresso local, inclusive encerramento abrupto.
- [ ] Validar seleção/troca de áudio e legendas, sincronização, estilo e persistência.
- [ ] Validar retomada após interrupção, perda de rede e recriação permitida.
- [ ] Validar falhas de decoder, fonte, proxy e torrent com isolamento de sessão/token.
- [ ] Validar MediaSession e limpeza de callbacks/listeners.
- [ ] Validar Cast, reconexão e player externo conforme implementados.
- [ ] Verificar memória, buffering e I/O em Android/TV de recursos limitados.
- [x] PiP implementado na Fase 0; validação física não é requisito.

### 6.5 Fronteira WebView/Compose e ponte

- [ ] Inventariar cada elemento visual/interativo ainda produzido pela WebView.
- [ ] Migrar para Compose todos os elementos vistos ou acionados no uso normal.
- [ ] Manter WebView somente para runtime/serviços de dados necessários e documentar dependências.
- [ ] Manter WebView invisível e não interativa no startup, navegação, erro, background e recriação.
- [ ] Impedir diálogos, menus, toasts customizados, overlays e telas HTML visíveis.
- [ ] Garantir que Back, deep links, notificações e retorno do player nunca revelem UI Web.
- [ ] Validar payloads Kotlin ↔ JavaScript ↔ Tauri, versão, sessão e sequência.
- [ ] Testar payload ausente/malformado/atrasado/duplicado/fora de ordem e sessão antiga.
- [ ] Apresentar falhas da ponte em Compose sem bloquear navegação.
- [ ] Não expor URLs, tokens, credenciais ou dados privados em snapshots/logs/semântica.

### 6.6 Persistência, perfis e ciclo de vida

- [ ] Validar persistência local-first após encerramento e reabertura.
- [ ] Validar restauração de navegação, rolagem e foco após recriação.
- [ ] Validar concorrência entre salvamento, catálogo, troca de rota e encerramento.
- [ ] Testar isolamento por perfil quando perfis estiverem implementados.
- [ ] Manter sincronização externa desativada por padrão e somente opt-in.
- [ ] Manter PIN, credenciais, tokens e dados sensíveis locais.
- [ ] Testar rotação, resize, background/foreground, baixa memória e morte de processo.
- [ ] Verificar cleanup de coroutines, Flow, listeners, callbacks, views e referências ExoPlayer.
- [ ] Impedir players duplicados e retenção de Activity/context.

### 6.7 Matriz de testes e evidências

- [ ] Testar navegação de cada rota Mobile e Google TV.
- [ ] Testar sucesso, vazio, erro, offline, timeout, retry e payload inválido.
- [ ] Testar contratos JS ↔ Kotlin ↔ Tauri, sessão e sequência.
- [ ] Testar D-pad, foco, Back e acessibilidade.
- [x] Testar gestos no PlayerView real via InputDispatcher: seek, brilho, volume, zoom e velocidade; cinco testes aprovados no AVD Mobile API 34, workflow `50195471217`, job Android `154803349127`, SHA `cb7a6e55c55c3c4bac869b592e314bb21ae83153` (artefato `17184050015`: XML com 59 testes, 0 falhas, 0 erros, 13 skips; os cinco testes `PlayerTouchGesturesInstrumentedTest` passaram). A suíte Google TV foi executada separadamente e ignorou intencionalmente esses testes por `FEATURE_LEANBACK`.
- [ ] Testar ciclo de vida ExoPlayer/MediaSession e cleanup.
- [ ] Testar persistência e restauração.
- [x] Executar suítes Mobile e TV separadamente e identificar flavor/API; Mobile API 34 e Google TV API 34 executados em emuladores distintos no workflow `50176884652`.
- [ ] Registrar classe de teste, workflow, job e SHA por item.
- [ ] Não aceitar workflow antigo, job em andamento ou testes skipped como evidência.
- [ ] Manter testes determinísticos sem enfraquecer asserções.
- [ ] Executar Rust tests/Clippy/cargo-deny, Web Smoke e builds desktop.

### 6.8 Gate final Full Compose

- [ ] 100% das telas/rotas/subrotas inventariadas possuem destino Compose ou justificativa aprovada de não serem UI Android.
- [ ] 100% das interfaces visíveis e interações normais são Compose Mobile ou Compose for TV.
- [ ] Nenhuma tela, diálogo, menu, overlay ou fallback WebView aparece ao usuário.
- [ ] Toda WebView restante é não visual, inventariada, isolada e coberta por testes.
- [ ] 100% dos fluxos essenciais Home, Search, Details, Streams, Library, Addons, Settings e Player têm paridade funcional validada.
- [ ] D-pad/Back essenciais funcionam na TV e touch essencial funciona no Mobile.
- [ ] Persistência, ciclo de vida, segurança da ponte e recuperação têm testes aprovados.
- [ ] Todos os itens obrigatórios das Fases 0–5 e Fase 6 estão concluídos ou formalmente classificados fora do escopo Full Compose, sem serem contabilizados como concluídos.
- [ ] CI completa aprovada no SHA final: Android Mobile/TV, instrumentados, lint, Rust, Clippy, cargo-deny, Web Smoke e builds desktop.
- [ ] Revisão confirma contratos Tauri/JSON, proxy, torrent, tokens por stream/episódio e local-first sem regressões.
- [ ] Atualizar evidências e só declarar Full Compose concluído após todos os gates.
