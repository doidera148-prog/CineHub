# Roadmap de Paridade & Transição Full Compose — CineHub

Guia de evolução do CineHub baseado nos recursos do `notdxbi/dxbi-stremio` (incluindo a arquitetura Android da pasta `tv/`), migrando **todas as telas e fluxos Android (Mobile e TV) para Kotlin + Jetpack Compose nativo**, integrado ao backend Rust + Tauri 2 (`libmpv` no desktop) e `ExoPlayer/Media3` no Android.

**Regra:** Ao concluir 1 item, marque `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

## Estratégia de integração incremental por PR (20/12/2026)

O plano executável com escopo, dependências, critérios de aceite e gates dos seis marcos está em [`docs/ANDROID_COMPOSE_MILESTONES.md`](docs/ANDROID_COMPOSE_MILESTONES.md). Este roadmap continua sendo a fonte das checklists técnicas detalhadas e evidências; nenhuma tarefa é removida ou concluída apenas por sua atribuição a outro marco.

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
    - [x] Cobrir o estado sem addons com orientação de que os catálogos padrão são configurados automaticamente e indicar recuperação pela Comunidade/instalação manual; teste `emptyAddonStateExplainsAutomaticDefaultSetup` aprovado em AVD Android Mobile API 34 e Google TV API 34 (Build `50551060963`, job Android `155980130840`, SHA `176e5e42b5fc4d9dd64b68c809e1376d0de28501`; XML: Mobile 65 testes, 0 falhas/erros, 17 skips; Google TV 65 testes, 0 falhas/erros, 14 skips). A etapa de onboarding com adição de catálogos em um clique continua aberta; esta evidência cobre somente o estado vazio e a orientação.
- [ ] **Hero Billboard Rotativo em Compose:** Banner principal em tela cheia com logo/fallback em texto, sinopse, classificação, botões de ação e rotação via toque ou D-pad (`FocusRequester` e `androidx.tv.material3`).
    - [x] Home Google TV sem marca duplicada no cabeçalho; Billboard compacto preserva arte à direita quando não há backdrop, mantém contraste do texto e reduz altura dos cards para manter o catálogo visível em telas 16:9. A geometria do pôster é coberta por teste instrumentado; a validação do SHA atual ainda está pendente.
    - [x] Portar a hierarquia essencial do Billboard dxbi para Google TV: imagem de fundo separada do pôster, logo com fallback textual, gêneros/metadados, CTA de detalhes, indicadores e rotação automática de 8 s entre até cinco títulos reais da categoria; mantém foco único e seleção D-pad. Continue Watching, Airing e My List permanecem fora desta entrega porque o snapshot Android atual não fornece esses dados.
    - [x] Garantir separação entre texto e pôster quando o addon não fornece backdrop: o pôster fica em coluna lateral e o texto mantém área própria; quando há backdrop, o Hero usa imagem de fundo com scrim para legibilidade. Teste instrumentado verifica que o fallback de pôster não invade a coluna de texto.
    - [x] Corrigir a geometria do foco do Hero na Google TV: shape retangular de 18 dp, sem escala de foco ou borda branca circular, com contorno lavanda; teste instrumentado verifica proporção horizontal e mantém seleção via D-pad.
- [x] **Navegação lateral persistente Google TV:** implementada com `FocusRequester`/`dpadRoute`, ordem vertical dos destinos e abertura por OK; `googleTvHomeNavigationRailSupportsDpadFocusAndNativeRoutes` aprovado no emulador Google TV API 34 (Build `50413078764`, job Android `155544208265`, SHA `396aa2662f59c351434ca8a70b2e71f7708cf347`; 75 testes, 10 skips esperados, 0 falhas). A geometria do Billboard usa pôster explícito no fixture para validar o fallback.
- [ ] **Cards Expansíveis com Prévia de Trailer:** Expansão suave ao focar pôster na `LazyRow` (`FocusRequester`) com gêneros, nota e trailer sem som via `AndroidView` + `ExoPlayer/Media3`.
    - [x] Google TV: expande somente o cartão com foco D-pad, exibindo gêneros e nota IMDb; anima apenas a altura, mantém largura/ordem da LazyRow estáveis e reutiliza a imagem de pôster já carregada. Evidência final no Build `50503205108`, job Android `155830948667`, SHA `e88c5ba2c86a299de6cce7c437b0589ecedbeedc`: `focusedCatalogCardExpandsMetadataAndCollapsesWhenFocusMoves` passou no AVD Google TV API 34; XML oficial com 62 testes, 14 skips esperados, 0 falhas e 0 erros (artefato `17317220606`). O teste confirma expansão do cartão focado, exibição de `Drama · Aventura` e `IMDb 8.7/10`, e recolhimento após mover o foco. Build completo: lint, Web Smoke, Rust/testes, Android Mobile/TV e builds desktop concluídos com sucesso; CodeQL `50503205063` (cinco linguagens) e Prettier Autofix `50503200363` também aprovados no mesmo SHA. O job `release` ficou skipped por ser execução de PR e não é gate de validação. A implementação geométrica está concluída; trailer mutado segue pendente de player de prévia compartilhado e lifecycle isolado.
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

## Auditoria de regressão visual — Home Google TV (gravação 2026-12-19)

A gravação anexada mostra a Home em navegação real por D-pad, mudança de categorias, rotação do Billboard, abertura de Configurações e retorno à Home. Ela é evidência de comportamento visual observado, não prova isolada da causa interna. Os itens abaixo permanecem pendentes até implementação e teste instrumentado no AVD Google TV; não marcar como concluídos apenas pela gravação.

A auditoria e o plano executável de layout adaptativo, com referências oficiais do Google e critérios de aceite, estão em [`docs/ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md`](docs/ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md). Os itens abaixo devem seguir esse documento; nenhuma resolução isolada ou CI geométrica substitui inspeção visual real.

### Arquitetura adaptativa Google TV — implementação pendente

- [ ] **Medidas locais:** substituir heurísticas globais que tentam representar todo o layout por métricas derivadas das constraints reais das regiões Home; sem ramificações por resolução/modelo de TV.
- [ ] **Orçamento vertical:** medir topo, Billboard, indicadores, categorias, mensagens/status, cabeçalho de catálogo e primeira fileira; reservar espaço para pôster, título e metadados essenciais antes de distribuir o espaço restante.
- [ ] **Cards responsivos:** derivar largura/altura de região e proporção da arte; remover constantes globais para texto/metadados quando o tamanho real puder ser calculado; não sacrificar legibilidade.
- [ ] **Insets/overscan:** distinguir WindowInsets de margens seguras de TV, sem padding duplicado; manter backgrounds full-bleed e elementos essenciais dentro da área segura.
- [ ] **Foundation TV:** manter LazyRow/LazyColumn e BringIntoViewSpec atual; validar versão Foundation >= 1.7.0, foco/scroll nos dois eixos, keys estáveis e contentType quando a lista for heterogênea.
- [ ] **Validação visual por SHA:** capturar e inspecionar a Activity de produção em 720p/tvdpi, 1080p/xhdpi e 4K/xxxhdpi, além de altura lógica reduzida, escala de fonte ampliada, textos longos e estados normal/foco/empty/error/retry.
- [ ] **RAM e fluidez:** comprovar carregamento dimensionado de imagens, ausência de bitmaps retidos/decoders por card e scroll sem regressão em TV Box/AVD representativo.
- [ ] **Gate de evidência:** screenshots/vídeos e JUnit ligados ao mesmo SHA; teste skipped, host sintético ou captura antiga não conclui o item.

- [ ] **Integridade da Home durante transições:** manter a última composição válida enquanto categorias/catálogos atualizam; não limpar fileiras, Billboard ou navegação antes de uma resposta válida/substituição atômica.
- [ ] **Regressão de tela vazia/azul:** reproduzir alternância Home → Filmes → Séries → Animes → Configurações → Home e mudanças rápidas de foco; garantir que falha, resposta vazia, timeout, cancelamento ou resultado obsoleto não substituam conteúdo válido por uma superfície vazia/azul.
- [ ] **Concorrência e ordenação de respostas:** respostas assíncronas de categorias/catalog providers devem ser vinculadas à rota/categoria/sessão atual; ignorar respostas antigas, duplicadas ou fora de ordem sem apagar o estado atual.
    - [ ] Cobrir atomicidade da revisão: payload inválido não consome a revisão; retry válido com a mesma revisão é aceito; duplicata posterior não substitui o snapshot atual.
- [ ] **Recuperação do último snapshot durante reanexação:** testar atualização de snapshot enquanto a Activity está desacoplada, substituição da WebView de runtime, rejeição de revisão obsoleta e reanexação da Activity preservando o snapshot mais recente e o canal de eventos.
- [ ] **Estados de carregamento e erro:** loading, empty, partial, offline, timeout e retry devem ter apresentação Compose explícita, sem tela vazia transitória; retry deve preservar navegação e foco.
    - [ ] Publicar snapshots Home progressivos por categoria; não aguardar todas as categorias para atualizar a tela nem trocar uma categoria válida por placeholders durante o retry.
    - [ ] Preservar dados anteriormente válidos quando a descoberta de descritores ou o carregamento de uma categoria falhar.
    - [ ] Expor estado limitado no contrato JS → Kotlin → Compose, distinguindo loading, partial, empty, offline, timeout e error.
    - [ ] Permitir retry nativo por categoria, validando tipo, sessão e geração; manter o alvo de foco durante a tentativa.
    - [ ] Testar respostas atrasadas/falhas, preservação de categorias, retry, offline e timeout no Web Smoke e apresentação/foco em Mobile e Google TV; CI no SHA de implementação pendente.
- [ ] **Billboard e foco:** rotação automática não pode roubar foco D-pad, alterar o destino selecionado nem disparar navegação; pausar/reduzir rotação quando a Home não estiver em primeiro plano e retomar sem reinicialização visual abrupta.
    - [ ] Cobrir rotação em primeiro plano com teste instrumentado Google TV: manter o foco no Hero após dois ciclos e comprovar que a rotação não navega nem seleciona conteúdo.
    - [ ] Pausar o temporizador do Billboard quando a Activity entrar em background e retomar a contagem ao voltar a RESUMED, sem avançar o destaque enquanto pausada; cobrir pausa/retomada em teste instrumentado Google TV.
- [ ] **D-pad entre rail, Billboard, categorias e cards:** validar percurso completo com Up/Down/Left/Right/OK/Back, foco inicial, restauração após Configurações e retorno à Home, sem foco perdido ou salto inesperado.
- [ ] **Rolagem e visibilidade:** ao focar cards e fileiras inferiores, rolar a LazyColumn/LazyRow para manter item, metadados expandidos e indicador de foco inteiramente visíveis, sem clipping ou saltos.
- [ ] **Geometria em TV 16:9:** validar Billboard, rail, topbar, pôsteres, cards normais/focados, espaçamento e limites da primeira fileira nas resoluções suportadas; nenhum componente pode cobrir ou cortar outro.
- [ ] **Legibilidade e acessibilidade do foco:** conferir contraste de texto/ícones focados e não focados, estado selecionado, rótulos semânticos e escala de fonte; foco não pode depender apenas da cor.
- [ ] **Configurações e retorno:** navegar pelas categorias e controles com D-pad/OK/Back; garantir foco visível, estado ligado/desligado legível, persistência e retorno à Home sem reconstrução vazia.
- [ ] **Cobertura instrumentada de regressão:** adicionar teste que percorra as categorias e Configurações, injete respostas de catálogo atrasadas/fora de ordem e confirme que o conteúdo atual permanece exibido; incluir estado vazio/erro/retry e asserções de foco.
- [ ] **Evidência de aceite:** anexar XML JUnit, classe/métodos, Build, job, SHA e AVD Google TV API 34; exigir zero failures/errors e confirmar que o novo teste não foi skipped. Capturas/gravação complementam, mas não substituem asserções instrumentadas.

### Auditoria detalhada por prioridade — gravação Google TV de 2026-12-19

**Fonte e limites:** vídeo horizontal de 51,5 s, 1.366 frames (26,5102 fps; 1920×1072), revisado em sequência por amostras de 0,5 s e comparação dos trechos de transição. A gravação confirma o que aparece na tela, mas não identifica sozinha a causa interna. Todos os itens abaixo permanecem pendentes; não são declarações de bugs já reproduzidos em teste. A orientação da interface está correta no vídeo e não deve ser alterada por esta auditoria.

#### P0 — Integridade da sessão e recuperação (bloqueador)

- [ ] **Eliminar a superfície azul de inicialização durante uma sessão ativa (48,5–49,5 s):** reproduzir a sequência em Google TV e descobrir se há recriação da Activity, reinicialização do Compose, reinício da sessão, perda de Surface ou reentrada indevida na tela de boot. A mensagem “Iniciando interface nativa...” não pode aparecer em navegação normal.
    - [x] Validar o helper de relançamento da Activity após perda inesperada: `ComposeRecoveryActivityLauncher` centraliza a criação do Intent usado por `openComposeSession`; `latestSnapshotSurvivesRuntimeWebViewReplacementAndActivityRecreation` verifica classe de destino, sessionId e traceId, falha de `startActivity` com liberação do claim, retry bem-sucedido, bloqueio de duplicata e ausência de novo relançamento após attach. Aprovado no Build CineHub `50648125426`, job Android `156283333756`, SHA `eccfec2dbfba9fa821db020f4b418fc5c1afcca3`: AVD Mobile API 34, artefato JUnit `17375093993` (66 testes, 0 falhas, 0 erros, 17 skips); AVD Google TV API 34, artefato JUnit `17376430151` (66 testes, 0 falhas, 0 erros, 14 skips). O método alvo passou nos dois AVDs. CodeQL `50648125405` e Prettier `50648119722` também concluídos com sucesso. Limite: o teste valida o helper chamado por `openComposeSession`, não executa o comando Tauri completo nem simula morte do processo/surface.
- [x] **Manter a WebView de runtime invisível durante reanexação:** ao registrar/substituir a WebView enquanto a Activity Compose está temporariamente desacoplada, ocultá-la imediatamente; `runtimeWebViewRemainsInvisibleDuringComposeActivityReattachmentGap` passou no AVD Google TV API 34 no Build `50539980327`, job Android `155945418846`, SHA `e1085707bd80639bb858a424cabe629b636c928c` (XML JUnit do artefato `17331253939`; 2,219 s).
- [ ] **Preservar a rota/categoria após recuperação:** no vídeo, Animes/Frieren está visível em 47–48 s; após a tela azul, a Home reaparece em 49,5 s com o destaque inicial e fileiras ainda carregando. Preservar rota, categoria, posição de rolagem e foco anteriores quando a sessão for recuperável; se não for, apresentar recuperação explícita sem reiniciar silenciosamente em Filmes.
    - [ ] Persistir categoria selecionada, slide do Billboard, âncora de foco Home e chave estável do card focado durante detach/relaunch da Activity; restaurar o card quando ele ainda existir e usar o primeiro card como fallback quando o catálogo mudar. Teste instrumentado Google TV `googleTvHomeCategorySurvivesUnexpectedActivityRelaunch`; CI pendente.
    - [x] Persistir somente o estado compacto de navegação/foco da Home em SharedPreferences privadas e versionadas, carregando-o na criação de uma nova sessão após perda do estado em memória; teste instrumentado `homeUiStateSurvivesNewNativeSessionAfterInMemoryStateIsCleared` cobre sessão nova, chave de card e restauração dos índices/categoria. O teste simula a perda da sessão process-local, não encerra o processo Android real; validação de process death ponta a ponta permanece pendente.
- [x] **Salvar a seleção da Home na recriação da Activity:** persistir categoria, índice/alvo de foco e slide do Billboard com `rememberSaveable`; `googleTvHomeCategorySelectionSurvivesActivityRecreation` percorre Filmes → Séries → Animes pelo D-pad/OK e confirma a seleção e o Billboard antes/depois da recriação. Aprovado no AVD Google TV API 34 no Build `50539980327`, job Android `155945418846`, SHA `e1085707bd80639bb858a424cabe629b636c928c` (XML JUnit do artefato `17331253939`: 64 testes, 0 falhas, 0 erros, 14 skips; método passed em 2,212 s). O teste é ignorado no AVD Mobile por `FEATURE_LEANBACK`.
- [ ] **Preservar a última Home válida:** não limpar Billboard, categorias ou fileiras enquanto catálogo/metadata/imagens atualizam. Publicar novos dados atomicamente ou manter conteúdo anterior até o novo estado estar pronto.
- [ ] **Isolar respostas assíncronas por sessão, rota e categoria:** descartar resultados atrasados, duplicados, cancelados ou fora de ordem; resposta de Filmes não pode substituir Animes após troca rápida de categoria ou retorno de Configurações.
- [ ] **Cobrir recuperação de ciclo de vida:** testar onPause/onResume, background/foreground, recriação permitida da Activity, perda/retomada de Surface, baixa memória e retorno após player; garantir uma única sessão Compose ativa, sem loop de inicialização nem Activity duplicada.
- [ ] **Garantir falha degradada sem tela vazia:** erro, timeout, offline, catálogo vazio, falha de imagem ou ponte indisponível devem manter a estrutura da Home e exibir estado Compose com retry, sem tela azul/preta nem perda de navegação.

#### P1 — Layout cortado, foco e legibilidade funcional

- [ ] **Corrigir/validar o corte da fileira inferior:** em vários trechos da Home (0–5 s, 17–19 s e 41–47 s), pôsteres da fileira inferior aparecem parcialmente fora da área útil. Verificar altura do Billboard, espaçamentos, padding inferior, barras do sistema e viewport; garantir que cards focados e não focados possam ser vistos integralmente em 16:9.
- [ ] **Garantir rolagem vertical real da Home:** navegar até todas as fileiras e manter o card focado totalmente visível ao entrar/sair de cada LazyRow; sem clipping, salto, item escondido pela borda inferior ou foco fora da viewport.
- [ ] **Corrigir contraste dos controles focados em Configurações (29–35 s):** o foco aparece como faixa/pílula muito clara e o texto/ícone fica difícil de distinguir na gravação. Definir cores de conteúdo para cada estado (normal, focado, selecionado, desabilitado), contraste suficiente e indicador que não dependa apenas da cor.
- [ ] **Distinguir foco de seleção persistente:** a categoria ativa, o controle selecionado e o elemento que recebe D-pad devem ter estados visuais distintos e consistentes; não deixar controles parecerem simultaneamente ativos/focados.
- [ ] **Garantir foco único e estável no rail:** transições entre Início, Pesquisa, Biblioteca, Addons e Configurações não podem exibir dois itens focados ao mesmo tempo, perder foco ou deixar o foco em rota diferente da tela ativa.
- [ ] **Restaurar foco e posição ao voltar de Configurações:** retorno à Home deve restaurar a rota/categoria, posição da LazyColumn/LazyRow e elemento focado anteriormente, sem mover foco para item aleatório ou para fora da tela.
- [ ] **Revisar foco do Billboard (15,5–19,5 s):** o contorno envolve uma área grande do Hero. Confirmar que o alvo semântico/focável corresponde às ações do Billboard, que o contorno não cobre texto/arte de forma excessiva e que o foco não muda com a rotação automática.
- [ ] **Validar foco e rolagem dos controles de Configurações (25,5–36 s):** cada opção deve receber foco individual e previsível; o destaque não deve virar uma faixa de largura/altura desproporcional, ocultar rótulos ou deixar a opção parcialmente fora da viewport.
- [ ] **Validar estados visuais de carregamento das fileiras (17–18 s e 41–42 s):** placeholders circulares/vazios aparecem antes das imagens. Garantir placeholder intencional com dimensões e proporção finais, sem layout shift, flashes ou cards vazios indefinidos; erro de imagem deve ter fallback.
- [ ] **Sincronizar conteúdo da categoria com o Billboard e fileiras:** após cada troca, título, arte, metadados, ações e cards precisam pertencer ao mesmo snapshot/categoria; não misturar conteúdo antigo e novo.

#### P2 — Composição visual, navegação e acabamento 10-foot

- [ ] **Validar rotação automática do Billboard:** a gravação mostra mudanças de destaque em aproximadamente 5–8 s (You Can See Everything → En nombre de otro), 13–14 s (The Odyssey), 21–22 s (Clayface) e 41–47 s (Pride and Prejudice/Frieren em fileiras). Confirmar intervalo, transição sem flicker, fallback de arte e pausa quando a Home não estiver em primeiro plano; a rotação nunca pode roubar foco nem reiniciar conteúdo da categoria.
- [ ] **Revisar hierarquia e legibilidade do Hero:** título, descrição, ano/classificação, gêneros e ações precisam ser legíveis a distância de TV; texto não pode competir com arte, cortar linhas ou desaparecer em backdrop claro.
- [ ] **Revisar tamanho/legibilidade do rail lateral e topbar:** rótulos e controles devem permanecer legíveis em distância de sala e nas resoluções suportadas; estados focado/selecionado devem manter contraste.
- [ ] **Reequilibrar a tela de Configurações:** no trecho 25,5–36 s, os controles ficam concentrados em uma faixa da tela e sobra área ampla sem conteúdo à direita. Avaliar largura máxima, colunas, agrupamento e alinhamento, sem esticar controles de foco por toda a tela.
- [ ] **Revisar densidade e espaçamento de Configurações:** título, grupos, descrições, chips, toggles e opções devem ter hierarquia clara, área de foco proporcional e espaçamento consistente; textos secundários não podem ficar pequenos demais para TV.
- [ ] **Revisar a transição Configurações → Home (35,5–37 s):** validar que a tela anterior é removida após a transição e que não há composição dupla, conteúdo fantasma ou animação interrompida. A filmagem contém movimento da câmera neste trecho, portanto sobreposição não está confirmada e deve ser verificada diretamente no emulador.
- [ ] **Revisar a estabilidade visual das fileiras durante atualização:** manter dimensões dos cards, alinhamento e posição da rolagem quando imagens chegam; não deslocar a fileira inteira nem alterar altura do conteúdo após o foco.
- [ ] **Validar consistência de estilo:** rail, chips de categoria, botões do Billboard, cards e controles de Configurações precisam usar linguagem coerente para foco, seleção, estado desabilitado e interação sem ponteiro.

#### P3 — Acessibilidade, responsividade e evidência

- [ ] **Auditar contraste e semântica em todas as superfícies:** nomes acessíveis, papéis, estado selecionado/focado/desabilitado, ordem de leitura e descrição de ações para TalkBack/serviços de acessibilidade.
- [ ] **Testar escala de fonte e textos longos:** títulos, sinopses, traduções e rótulos longos não podem sobrepor arte, sair dos limites ou eliminar ações.
- [ ] **Validar resoluções e safe areas:** testar 720p, 1080p e densidades suportadas, overscan/safe area, barras do sistema e diferentes proporções sem cortar pôsteres, foco ou controles.
- [ ] **Capturar evidência antes/depois por estado:** Home inicial, cada categoria, Billboard focado/não focado, fileira inferior, Configurações no topo/meio/fim, retorno à Home, loading, erro/retry e recuperação de sessão.
- [ ] **Adicionar testes instrumentados de regressão:** percurso D-pad completo; alternância rápida Filmes/Séries/Animes; abrir/rolar/voltar de Configurações; respostas artificiais atrasadas e fora de ordem; carregamento de imagens; erro/offline/retry; lifecycle e restauração. Asserções devem verificar conteúdo, foco, bounds/visibilidade e ausência da tela de boot durante a sessão.
- [ ] **Registrar evidência no SHA exato:** XML JUnit, nomes dos testes, Build, job, SHA e AVD Google TV API 34; zero falhas/erros e nenhum teste novo skipped. Capturas/gravação complementam, mas não substituem asserções instrumentadas.

**Observações para evitar falsos positivos:** o vídeo foi gravado com o celular na horizontal e a interface da TV está na orientação correta; não abrir tarefa de rotação. O movimento da câmera entre 27–36 s produz borrões e impede afirmar que há ghosting/sobreposição; manter isso como verificação, não como bug confirmado. A troca automática de títulos do Billboard é observável e deve ser validada como comportamento, não presumida como defeito. Nenhum item desta auditoria pode ser marcado como concluído sem reprodução e evidência.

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
    - [ ] Cobrir a normalização de preferências Home válidas com categoria/alvo desconhecidos, índices fora do intervalo e chave de foco acima de 512 caracteres; confirmar fallback sem corromper a sessão.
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
- [x] Google TV Home — expansão/recolhimento de card por foco: `focusedCatalogCardExpandsMetadataAndCollapsesWhenFocusMoves`, Build `50503205108`, job Android `155830948667`, SHA `e88c5ba2c86a299de6cce7c437b0589ecedbeedc`; AVD Google TV API 34, 62 testes, 14 skips esperados, 0 falhas/erros (artefato `17317220606`).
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

## Auditoria de conflitos entre Compose, WebView, JavaScript e Android legado — checklist obrigatório

**Objetivo:** antes de corrigir novos sintomas visuais ou remover componentes antigos, identificar se há dois proprietários concorrentes para a mesma UI, estado, evento ou recurso Android. A convivência da WebView invisível com Compose é uma fronteira arquitetural intencional durante a migração: não remover runtime, comandos Tauri ou contratos JavaScript enquanto forem dependências reais. Esta auditoria não presume que todo sintoma da gravação seja causado pelo legado; cada hipótese deve ser classificada como **confirmada**, **descartada** ou **não reproduzida**, com evidência no SHA auditado.

### P0 — Integridade de sessão, superfícies e ciclo de vida

- [ ] **Inventariar todas as instâncias de UI/superfície:** Activity principal, Activity Compose, WebView runtime, conteúdo HTML de boot, Compose root, AndroidView, SurfaceView/TextureView do Media3, overlays, dialogs, windows e player Activity; documentar quem cria, anexa, mostra, oculta e destrói cada uma.
- [ ] **Descartar UI Web visível em qualquer transição:** startup frio/quente, attach/detach, onCreate/onNewIntent, onStart/onResume/onPause/onStop/onDestroy, background/foreground, recriação, retorno de player, falha de ponte, baixa memória e encerramento de sessão.
- [ ] **Rastrear a origem da tela azul/boot:** instrumentar timestamps e IDs de Activity, sessão Compose, WebView, Surface e rota; identificar se o frame azul vem do HTML boot, fundo da Activity, Surface sem frame, player ou reinicialização real. Não classificar por cor apenas.
- [ ] **Garantir uma única Activity/sessão Compose proprietária:** impedir Activity duplicada, openComposeSession concorrente, beginSession repetido, attach de sessão antiga e callbacks após detach; documentar idempotência e comportamento em chamadas repetidas.
- [ ] **Verificar concorrência entre attach/detach e registro da WebView:** cobrir WebView criada/substituída antes, durante e depois do attach; confirmar INVISIBLE, não interativa e sem flash de boot em todos os intervalos, inclusive recriação rápida.
- [ ] **Auditar lifecycle de Surface/Media3:** identificar se Compose, WebView ou player compartilham/recriam superfícies; testar perda/retomada de Surface, resize, retorno do player e decoder sem frame azul/preto nem dois players ativos.
- [ ] **Validar ownership e cleanup:** toda Activity/View/player deve ter proprietário único; cancelar coroutines, jobs, Flow collectors, timers, listeners, callbacks e referências em detach/destroy; nenhuma callback pode atualizar UI/sessão já encerrada.
- [ ] **Registrar evidência reproduzível da tela azul:** teste instrumentado que percorra o fluxo completo e capture estado/IDs/eventos no instante da regressão; XML JUnit e logs sanitizados vinculados ao Build/job/SHA/AVD.

**Auditoria de ownership e concorrência (19/12/2026):** `docs/ANDROID_COMPOSE_OWNERSHIP_AUDIT.md`. Matriz estática concluída; gap A1 recebeu isolamento de filas por geração e revalidação dos eventos. A revisão adicional encontrou chamadas de Settings/Details que ainda não propagavam o contexto esperado: troca de canal do atualizador, exportação de diagnóstico e publicação do snapshot Details. Esses caminhos agora propagam `sessionContext`, com regressão Playwright para resposta tardia do atualizador após troca de sessão. A validação da CI completa permanece pendente; não remover WebView nem classificar tela azul como resolvida com base nesta auditoria.

### P0 — Estado e eventos: uma fonte de verdade por domínio

- [x] **Criar matriz inicial de ownership por estado:** documentada em `docs/ANDROID_COMPOSE_OWNERSHIP_AUDIT.md` (HEAD auditado 698c83c); autoridade, espelhos e canais estão mapeados estaticamente. **Pendente:** comprovar em runtime a ausência de dupla escrita e cobrir os interleavings da fila de eventos.
- [ ] **Eliminar dupla escrita:** nenhum estado de navegação/visual pode ser alterado independentemente por Compose e JavaScript. Se o JS precisar emitir eventos, tratá-los como comandos versionados para o proprietário, não como segundo estado persistente.
- [ ] **Definir contrato de snapshot unidirecional e explícito:** documentar produtor, versão, sessionId, routeId, categoryId, sequence/revision, timestamp quando necessário, validade e política de rejeição; snapshots não podem redefinir silenciosamente estado local mais recente.
- [ ] **Auditar sincronização rota/categoria/conteúdo:** mudança de Filmes/Séries/Animes deve atualizar seleção e catálogo como uma transação coerente; impedir Billboard, cards, título e metadados de categorias diferentes no mesmo frame.
- [ ] **Auditar foco e navegação:** Compose é autoridade do foco D-pad e posição visual; eventos JS não podem redefinir foco/rota incidentalmente. Back, deep links, notificações e retorno do player devem entrar por comandos explícitos.
- [ ] **Auditar estados de loading/empty/error/retry:** definir quem inicia/finaliza loading, como cancelar requests e como manter último conteúdo válido; respostas vazias/erro não podem ser interpretadas como ordem para limpar a Home sem contrato explícito.
- [ ] **Definir precedência para restauração:** estado salvo (rememberSaveable/local store), snapshot recebido e estado inicial devem ter ordem determinística; Activity recreation não pode restaurar um valor antigo sobre uma interação mais recente.

### P0 — Concorrência e segurança da ponte JS ↔ Kotlin ↔ Tauri

- [ ] **Mapear todos os emissores e receptores:** @JavascriptInterface, evaluateJavascript, eventos Tauri, comandos, callbacks do plugin, listeners e handlers de web/app.js; registrar direção, payload, thread, lifecycle e consumidor.
- [ ] **Rastrear eventos duplicados/fora de ordem:** verificar listeners registrados mais de uma vez, inicialização repetida do JS, retries concorrentes, callback reentrante, promises não canceladas e resposta tardia de rota anterior.
- [ ] **Aplicar identidade e sequência a cada atualização assíncrona:** associar respostas a sessão, rota, categoria e geração/requestId; rejeitar IDs antigos, duplicados, cancelados, malformados e fora de ordem no ponto de entrada.
- [ ] **Testar interleavings determinísticos:** A→B→A rápido; Home→Settings→Home; Animes→Filmes com resposta Animes atrasada; sessão N encerrada antes da resposta N; retry concorrente; WebView substituída com callback pendente.
- [ ] **Auditar callbacks após destruição:** nenhuma resposta JS/Tauri pode chamar Activity antiga, View destruída ou atualizar snapshot depois do encerramento; validar cancelamento e tratamento de evaluateJavascript/bridge sem Activity.
- [ ] **Validar payloads ausentes, inválidos e incompatíveis:** versão desconhecida, campos ausentes, IDs vazios, tipo incorreto, tamanho excessivo, JSON inválido, null, array duplicado e payload parcial; falhar de forma degradada sem crash ou tela vazia.
- [ ] **Manter contratos e segurança:** não alterar nomes/formatos de comandos Tauri, @JavascriptInterface, rotas proxy/torrent, limites 8 MiB/2 MiB, tokens por stream/episódio e bloqueios SSRF; logs não podem incluir tokens, credenciais ou IPs privados.
- [ ] **Testar isolamento entre sessões/episódios:** evento do player, legenda, progresso, stream ou addon anterior não pode contaminar a sessão atual; confirmar tokens e callbacks por stream/episódio.

### P1 — Inventário e isolamento do legado visual

- [ ] **Catalogar HTML visível e acionável:** todos os elementos de web/index.html, templates dinâmicos, modais, toast, sidebar, player, menus, formulários, estados de boot/offline/busy e elementos criados por JS.
- [ ] **Catalogar CSS que ainda afeta superfícies Android:** style.css, google-tv.css e estilos inline; mapear regras globais, position: fixed, z-index, viewport, safe area, transforms, dimensões e overlays. Confirmar se cada regra é usada apenas no runtime invisível ou pode influenciar conteúdo/superfície compartilhada.
- [ ] **Catalogar JS ainda executado no Android:** inicialização de app.js, lib.js, tv-mode.js, remote-navigation.js, accessibility.js, torrent-playback.js, kodi.js e módulos relacionados; separar lógica de dados/contratos de lógica de apresentação/eventos de navegação.
- [ ] **Para cada elemento legado, classificar:** (a) UI migrada para Compose; (b) runtime não visual necessário; (c) código redundante comprovado; (d) dependência desconhecida. Não remover itens das classes (b) ou (d).
- [ ] **Provar que nenhum HTML/CSS é apresentado:** auditar visibilidade, alpha, tamanho, foco, acessibilidade, touch, teclado, D-pad, acessibilidade Android e captura de tela; INVISIBLE deve ser mantido em todas as transições, sem fallback que revele WebView.
- [ ] **Verificar que UI Compose não depende acidentalmente de DOM:** inventariar seletores, IDs, data-\* attributes, callbacks e evaluateJavascript consumidos pela UI nativa; preservar contratos até existir substituição e testes.
- [ ] **Separar ações de negócio de ações visuais:** JS pode continuar responsável por chamadas Tauri/rede/serialização necessárias, mas não deve abrir sidebar/modal/toast/rota visual concorrente à Compose.
- [ ] **Não remover web/ ou WebView por antecipação:** qualquer remoção exige prova de ausência de chamadas/contratos ativos, paridade de dados, testes Mobile/TV e plano de rollback; não adicionar dependências nem migrar frontend para framework.

### P1 — Player, Android Views e recursos compartilhados

- [ ] **Mapear superfícies e donos do player:** ExoPlayer/Media3, PlayerView/AndroidView, SurfaceView/TextureView, MediaSession, player Activity, Compose overlays e callbacks JS; garantir uma instância por sessão/plataforma.
- [ ] **Verificar duplicidade de listeners e eventos de progresso:** TimeChanged/PausedChanged/Ended, playback state, analytics/telemetria e persistência; cada listener deve ser registrado uma vez e removido no lifecycle correto.
- [ ] **Validar transições Home→Player→Home:** manter categoria, scroll, foco e catálogo; nenhum callback do player deve reconstruir Home ou revelar runtime Web.
- [ ] **Verificar conflitos de orientação, immersive mode, system UI e window flags:** identificar Activity que altera orientação/barras/screen-on/brightness; evitar restauração concorrente por Activity legada.
- [ ] **Verificar concorrência de imagem, catálogo e player em TV Boxes:** não duplicar downloads/decoders/players; limitar retenção de bitmap, listeners e buffers; preservar restrições de RAM/I/O.

### P2 — Estratégia de desativação segura e simplificação

- [ ] **Construir matriz de dependência antes de desativar qualquer caminho legado:** símbolo/arquivo → chamadores → contratos → substituto Compose/Rust → testes → evidência. Não remover por busca textual isolada.
- [ ] **Desativar uma única responsabilidade redundante por ciclo:** manter feature flag/rollback quando aplicável; não remover simultaneamente boot, ponte, navegação e player.
- [ ] **Eliminar somente emissores visuais duplicados comprovados:** impedir JS de abrir UI já migrada, mantendo comandos de dados e integrações ainda necessários.
- [x] **Navegação Web no host Compose:** manter `.skip-link` e `.sidebar` no template inerte `#legacy-web-navigation`, materializado somente fora do host Compose. O desktop conserva os oito destinos visíveis e navegáveis; o controle de recolhimento foi removido por estar oculto por CSS em todos os layouts e não possuir comportamento visual associado. Cobertura: `checkAndroidComposeNavigationStack` e `checkAndroidComposeStartupFailure` verificam que o shell legado não entra no DOM ativo do host Compose, inclusive na falha de inicialização; `checkLegacyWebNavigationHydratesDesktopShell` verifica a hidratação, visibilidade e navegação para Filmes. CI integral aprovada no SHA `902f322b566c4cefab32160b15803363039d1a1d`: Build `50700070438`, CodeQL `50700070442`, Prettier `50700065772` e Web Smoke dedicado `50700065720`.
- [ ] **Remover listeners, timers e callbacks redundantes após provar ausência de consumidores:** teste deve falhar se houver registro duplicado ou callback pós-destroy.
- [ ] **Documentar dependências restantes da WebView e critério de remoção:** runtime só poderá ser removido quando todas as dependências não visuais tiverem substituto testado.

### P3 — Matriz de auditoria, testes e evidências

- [ ] **Manter matriz de hipóteses:** cada possível conflito deve ser classificado como confirmado, descartado ou não reproduzido; registrar sintoma, mecanismo, arquivos/símbolos, reprodução, teste, SHA e evidência. Não converter suspeita em bug confirmado.
- [ ] **Criar teste de propriedade de estado:** verificar que somente o proprietário definido altera rota/categoria/foco/conteúdo e que eventos de consumidores não sobrescrevem o estado.
- [ ] **Criar testes de ponte e concorrência:** duplicação de listener, resposta atrasada, ordem invertida, cancelamento, sessão antiga, Activity destruída e WebView substituída.
- [ ] **Criar testes lifecycle/surface:** cold start, warm start, attach/detach, recreate, background/foreground, retorno de player, perda de Surface, baixa memória e encerramento.
- [ ] **Criar teste de não exposição Web:** verificar invisibilidade e ausência de interação/semântica acessível em todos os estados e transições.
- [ ] **Executar Mobile e Google TV separadamente:** instrumented tests sem skips dos novos casos, além de lint/KtLint, Rust tests/Clippy, Web Smoke e builds desktop conforme o workflow.
- [ ] **Registrar para cada item:** teste/classe/método, workflow, job, SHA exato, AVD/API, XML JUnit/log sanitizado e resultado; nenhum workflow antigo/em andamento ou teste skipped vale como evidência.
- [ ] **Atualizar inventário e PR preservando checklists existentes:** não apagar subtarefas, evidências ou itens já concluídos; não marcar auditoria como concluída sem cobertura de todas as superfícies.

**Critério de saída:** nenhum componente legado é removido nesta etapa apenas por suspeita. Primeiro concluir a matriz de ownership, os fluxos de eventos/lifecycle e a classificação das hipóteses. Depois selecionar uma única correção de maior impacto por ciclo, mantendo a WebView invisível como runtime até provar que suas responsabilidades foram substituídas.

### Ponte JavaScript Compose — isolamento de sessão e limite da fila (2026-12-19)

- Eventos são copiados para envelope imutável com `sessionId`, `generation`, `sequence`, `type` e `payload`; a fila revalida a identidade no momento da execução, não apenas no recebimento.
- `exit` da sessão atual invalida a identidade/generation de forma síncrona, sem esperar operações demoradas da fila; um `exit` antigo não pode encerrar a sessão substituta.
- Cada geração de sessão tem sua própria fila serial: uma operação lenta da sessão A não bloqueia eventos da sessão B. Cada fila rejeita novas entradas quando alcança 64 eventos pendentes, registrando anomalia sanitizada em vez de crescer indefinidamente.
- Teste Playwright determinístico: bloqueia uma atualização da sessão A, enfileira navegação A, satura a fila em 64 e confirma a rejeição do 65º evento; abre B e confirma que uma navegação B é processada antes de liberar A; depois libera A e verifica que eventos antigos não alteram B, rejeita `exit` de A e descarta metadados que retornam após uma nova sessão. A busca de streams recebe o mesmo contexto e não publica resultados obsoletos.
- `updateSession` e os helpers de snapshots Addons/Settings/Streams recebem contexto esperado e revalidam geração antes/depois das operações assíncronas, inclusive no retry interno do seletor nativo. A abertura de uma nova sessão também limpa metadados, seleção de stream e URLs de addons mantidos em memória da sessão anterior. A abertura de uma nova sessão também limpa metadados, seleção de stream e URLs de addons mantidos em memória da sessão anterior. Operações de negócio já iniciadas continuam sujeitas à semântica própria do comando; este ciclo não cancela instalação/ações irreversíveis em andamento.
- A fila continua serial por segurança de ordenação. Priorização/paralelização de ações demoradas permanece fora deste ciclo até que cada operação tenha política explícita de cancelamento e idempotência.

### Bloco 4 — recuperação de preferência Home corrompida (20/12/2026)

- A leitura do estado compacto da Home agora remove a preferência persistida quando o valor não é uma String, excede 2 KiB ou contém JSON malformado; a sessão continua com `ComposeHomeUiState()` padrão.
- Valores JSON válidos continuam passando pela normalização existente de categoria, índices, alvo de foco e chave de catálogo; não há alteração no formato versionado nem nos dados persistidos.
- Teste instrumentado `corruptOrOversizedPersistedHomeStateIsClearedBeforeStartingANewSession` cobre JSON malformado e payload acima do limite, verifica fallback e remoção da chave para evitar reparsing em sessões futuras.
- A validação CI Mobile/Google TV do SHA que contém a implementação permanece pendente; não marcar a subtarefa como concluída até o teste novo passar nos dois flavors.

### Bloco 5 — preferência Home com tipo incompatível (20/12/2026)

- Complementa a recuperação do Bloco 4 com um teste instrumentado que grava deliberadamente um inteiro na chave que deve conter String.
- Verifica que `loadHomeUiState` captura `ClassCastException`, inicia a sessão com `ComposeHomeUiState()` e remove a chave inválida.
- O teste restaura o valor original da preferência no teardown para não contaminar a suíte.
- A cobertura é específica para o caminho de tipo incompatível; aprovação Mobile e Google TV permanece pendente até a CI do SHA final.

## Mitigação de lifecycle da WebView Tauri — 21/12/2026

- Foi adicionada uma mitigação no plugin ExoPlayer para detectar a Activity Tauri recriada, localizar a WebView substituta, reanexar a mesma sessão Compose e reinstalar o Back handler.
- A WebView antiga é retirada da hierarquia e destruída no callback pré-destruição em API 29+. Em API 28, o fallback disponível é posterior ao onDestroy; a diferença temporal permanece documentada.
- O hook JavaScript de aposentadoria é best-effort e invalida sessionId/generation/fila antigas quando consegue executar; independentemente dele, a WebView é removida e destruída sincronamente antes do teardown Wry. ComposeSessionBridge preserva o último snapshot e a identidade da sessão durante o intervalo sem WebView.
- Foram adicionados testes instrumentados de descoberta/remoção/rebind e um teste Node de retirement do runtime. A CI desses testes no SHA final ainda precisa ser aprovada.
- **Não marcar lifecycle/ownership como concluído:** a classe base Plugin do Tauri mantém uma referência privada forte à Activity recebida no construtor. O plugin remove as referências fortes adicionais do CineHub e destrói a WebView antiga, mas não pode limpar o campo privado upstream.
- Limite upstream: WebView.destroy() encerra o runtime antigo, mas não cancela um invoke já enviado ao Rust; Tauri ainda pode rotear a resposta para a WebView substituta sem o callback ID. Isso requer isolamento/cancelamento por WebView no núcleo Tauri e permanece fora do alcance do plugin.
- O evento onBackButtonPress do AppPlugin também não é reanexado pelo Tauri após a recriação. O Back da UI Compose do CineHub tem caminho independente (ComposePlatformHooks instalado por cada Compose Activity) e teste de regressão após ActivityScenario.recreate; isso não corrige rotas Web arbitrárias.
- Gate restante: no AVD Mobile Android 15/API 35, antes de cada uma das seis mudanças, trazer com.cinehub.app/.MainActivity singleTask ao foreground com FLAG_ACTIVITY_CLEAR_TOP; não aplicar o trigger enquanto a Compose shell estiver no topo. Confirmar o mesmo PID do processo, um wm_relaunch_resume_activity real da MainActivity, cleanup pré-destruição, rebind com Activity e WebView novas e retorno da Compose shell após o open_compose_session Tauri. Forçar GC em cada transição e impedir qualquer amostra acima de baseline + 1 em Activities/WebViews. Executar junto da suíte Google TV API 34 no mesmo SHA e inspecionar JUnit, dumps, eventos e logcat. A mitigação continua app-level e não prova liberação de referências privadas do Tauri Core nem isolamento de IPC já enviado.

## Mitigação estrutural do lifecycle de plugins Tauri Android — atualização 21/12/2026

A primeira mitigação app-level foi insuficiente: no API 35, a MainActivity recriou, a WebView antiga foi destruída e o PluginManager não recarregou os plugins na WebView substituta. A falha confirmou o problema estrutural no Tauri 2.12.5 (PluginManager, PluginHandle, Plugin e AppPlugin).

- Foi criado .github/scripts/patch-tauri-android-lifecycle.py, patch determinístico e idempotente do código Android Tauri 2.12.5 no Cargo registry cache. O patcher exige versão exata em Cargo.lock e marcadores upstream; source drift bloqueia o build.
- PluginManager publica a Activity atual em onCreate/onResume e também a resolve pelo Context da WebView no callback de criação/load, cobrindo a corrida antes do fim de TauriActivity.onCreate(). Recarrega os handles para cada nova WebView e oferece callback de aposentadoria por identidade.
- PluginHandle deduplica por identidade de WebView, preserva loaded para compatibilidade e invalida listeners da página antiga antes do rebind. Callback de destroy obsoleto não limpa a WebView substituta.
- Plugin não guarda a Activity inicial fortemente e resolve a Activity corrente pelo manager.
- AppPlugin reanexa WebView e Back dispatcher à Activity atual, invalida canais no replacement e recalcula o estado do Back quando listeners mudam.
- ExoPlayerPlugin recebe o objeto WebView criado pelo Wry diretamente pelo PluginManager; busca na decorView fica como fallback. Aposenta/destrói a WebView antiga pelo novo hook e reinstala o Back route-aware depois do resume/load Tauri.
- Regressões adicionadas: fixtures Python (patch, idempotência, source drift), TauriPluginLifecycleInstrumentedTest (PluginHandle, Activity, AppPlugin, ExoPlayerPlugin) e verificações do workflow.

**Build local Android:** após cargo fetch --locked --manifest-path src-tauri/Cargo.toml, executar python3 .github/scripts/patch-tauri-android-lifecycle.py na raiz antes de cargo tauri android build. O workflow CI executa essa etapa automaticamente.

**Limites:** o patch não isola respostas de IPC que já estavam em voo no momento da destruição; isso continua exigindo suporte no núcleo Tauri. A ordem temporal de teardown API 24–28 ainda precisa de execução dedicada. Os testes com PluginManager exercitam plugins reais, mas usam um host AppCompatActivity de teste; o gate de APK real API 35 continua sendo o aceite de produção.

**Estado:** implementação e regressões no branch; CI final e seis transições de configuração ainda pendentes. Não marcar o lifecycle concluído até o Android API 35 provar rebind no mesmo PID e a suíte Google TV API 34 passar.
