# Auditoria de ownership e concorrência — Android Compose / WebView / Tauri

**Branch:** `fix/android-compose-shell-hide-webview`  
**HEAD auditado:** `698c83c94b2f6cb27795f659c3f962a01562f872`  
**PR:** [#365 — Full Compose](https://github.com/doidera148-prog/CineHub/pull/365)  
**Tipo:** auditoria estática de código; não equivale a validação em dispositivo.

## 1. Resultado executivo

A arquitetura atual tem uma separação intencional, mas ainda híbrida:

1. **Compose Activity** desenha a interface Android e controla estado puramente visual (categoria Home, foco D-pad, scroll, item destacado e layout).
2. **JavaScript em WebView invisível** continua como orquestrador de fluxos e adaptador de dados: recebe ações Compose, chama comandos Tauri, coordena consultas e serializa snapshots.
3. **Rust/Tauri** executa operações de negócio, rede, addons, catálogo e persistência local.
4. **ComposeSessionBridge (Kotlin)** mantém a sessão process-local, conecta Activity e WebView e transporta eventos/snapshots.
5. **Media3/ExoPlayer** é uma superfície/fluxo nativo separado do snapshot Compose, com comunicação de progresso via ponte.

Portanto, a WebView não é apenas um componente antigo esquecido: ela ainda participa ativamente do caminho de dados. Ocultá-la é correto; removê-la agora quebraria contratos e operações. O risco real não é simplesmente “Compose versus legado”, mas a duplicação de alguns estados de navegação e a falta de revalidação de sessão em um ponto assíncrono da fila de eventos.

**Conclusão desta rodada:** ownership estático documentado; nenhuma remoção de legado recomendada. Há um gap de guarda de sessão na fila JS que merece um teste determinístico e correção isolada no próximo ciclo. Nenhuma causa da tela azul foi comprovada nesta auditoria estática.

## 2. Matriz de ownership observada

| Domínio                                                                       | Autoridade atual                                             | Espelho/consumidor                                                  | Canal                                         | Avaliação                                                |
| ----------------------------------------------------------------------------- | ------------------------------------------------------------ | ------------------------------------------------------------------- | --------------------------------------------- | -------------------------------------------------------- |
| UI Android visível, layout, composição e semântica                            | Compose Activity                                             | Nenhum DOM deve ser apresentado                                     | `setContent { CineHubPlatformSessionScreen }` | Separação correta                                        |
| Categoria Home (Filmes/Séries/Animes), foco, scroll e Billboard/índice visual | Estado Compose (`rememberSaveable` / `remember`)             | Snapshot fornece catálogo e metadados                               | Estado local da tela Compose                  | Compose deve continuar sendo o único escritor            |
| Rota/screen lógico e pilha de navegação                                       | JavaScript (`CineHubNative.currentScreen/navigationStack`)   | `sessionSnapshot.screen` na Activity                                | Eventos Compose → JS; snapshot JS → Kotlin    | Espelho intencional; exige sincronização                 |
| Conteúdo de tela e catálogo                                                   | Rust/Tauri para dados; JS monta/adapta snapshot              | Kotlin guarda último snapshot; Compose renderiza                    | Comandos Tauri + `update_compose_session`     | Fronteira coerente, mas payload tem múltiplos estágios   |
| Preferências persistentes e dados locais                                      | Rust/store e APIs locais existentes                          | JS lê/adapta; Compose exibe                                         | Tauri commands                                | Não transferir ownership para estado efêmero Compose     |
| Identidade da sessão e vínculo Activity/WebView                               | `ComposeSessionBridge.active`                                | JS guarda `CineHubNative.sessionId`                                 | `open_compose_session`, attach/detach         | Sessão nativa é autoridade; JS mantém handle             |
| Revisão de snapshot                                                           | JS `updateRevision`                                          | Kotlin `ComposeSessionPendingSnapshots.latestRevision`              | `update_compose_session`                      | Dois validadores monotônicos, não duas fontes de verdade |
| Sequência de eventos nativos                                                  | Kotlin `Session.sequence`                                    | JS `lastSequence`                                                   | `window.CineHubNative.onEvent`                | Kotlin emite; JS rejeita duplicados/antigos              |
| Processamento de ações Compose                                                | JS `handleNativeComposeEvent`                                | Rust executa operações; Compose recebe novo snapshot                | Fila `nativeComposeEventQueue`                | Encontrado gap de revalidação após enfileirar            |
| Player, decoder, Surface e MediaSession                                       | Plugin Android / Media3                                      | JS recebe progresso/diagnóstico; Rust mantém integrações existentes | Plugin + eventos JS                           | Não é ownership da tela Home; auditar separadamente      |
| Visibilidade da WebView                                                       | Kotlin bridge (`View.INVISIBLE`) + CSS nativo-pending/active | HTML mantém boot/fatal como estados transitórios                    | `registerWebView/attach`, classes do body     | Defesa em duas camadas; precisa de teste de transições   |

### Regra de arquitetura consolidada

- Compose é o único proprietário da apresentação e do estado visual Android.
- JavaScript é runtime/adaptador de dados e roteador de comandos durante a migração; não deve renderizar nem controlar foco da UI Android.
- Rust/Tauri permanece autoridade de operações e persistência.
- Kotlin bridge é autoridade de sessão, lifecycle de ligação e sequência de eventos.
- Snapshot em Compose é uma projeção da tela lógica; não é uma segunda store de navegação.
- WebView permanece invisível após a sessão nativa ser iniciada, mas continua viva enquanto houver dependências de runtime comprovadas.

## 3. Fluxo de inicialização reconstruído

1. `web/index.html` identifica Android + Tauri em `__CINEHUB_NATIVE_COMPOSE_HOST__`, não carrega CSS de acessibilidade/D-pad/TV da UI Web e define `android-compose-native-pending`.
2. O HTML mantém `android-compose-boot` como estado transitório; o restante do DOM é ocultado pela regra de `web/style.css`.
3. `web/app.js` inicializa serviços/ponte e chama `route()`. No Android/Tauri, `route()` bloqueia navegação hash legada e inicia apenas o bootstrap da Home uma vez.
4. `homePage()` não constrói o conteúdo visual Web no Android; ainda consulta catálogos/dados e serializa o snapshot.
5. `CineHubNative.openSession()` chama `plugin:exoplayer|open_compose_session`.
6. `ExoPlayerPlugin.openComposeSession()` tenta recuperar sessão ativa; caso não exista, cria ID, chama `ComposeSessionBridge.beginSession()` e inicia `CineHubComposeShellActivity`.
7. `ComposeSessionBridge.attach()` associa Activity e snapshot inicial. A Activity valida a sessão, instala Back handler e executa `setContent`.
8. Ao iniciar/reativar sessão, bridge oculta a WebView com `View.INVISIBLE`; após o snapshot ser aceito, JS marca o estado nativo ativo e CSS mantém o DOM legado oculto.
9. Ações de usuário em Compose viram eventos sequenciados Kotlin → WebView JS. JS chama comandos Tauri, monta dados e publica snapshot com revisão crescente Kotlin → Compose.
10. Em recriação da Activity, `detach()` preserva sessão e snapshot enquanto a Activity não está terminando; nova Activity faz attach à mesma sessão.

### Ponto importante sobre o boot

O elemento `android-compose-boot` é intencionalmente visível na WebView durante o bootstrap, antes de a Activity Compose assumir a interface. Depois do attach, a própria WebView fica `INVISIBLE`. A auditoria não encontrou evidência estática de que o boot HTML seja desenhado por cima da Compose após attach. Para explicar a tela azul, ainda é necessário capturar o estado real de Window/Surface/Activity no dispositivo.

## 4. Conflitos e gaps encontrados

### A1 — Revalidação de sessão após enfileirar evento JS

**Classificação:** corrigido e coberto por teste determinístico no HEAD de código `902f322b566c4cefab32160b15803363039d1a1d`.  
**Arquivos/símbolos:** `web/app.js`, `CineHubNative.onEvent()`, `nativeComposeEventQueue`, `isCurrentComposeEvent()`, `handleNativeComposeEvent()`.

- `onEvent()` valida sessão e sequência antes de aceitar o evento e captura `sessionId` + `generation` no envelope.
- O consumidor da fila revalida `isCurrentComposeEvent(queuedEvent)` imediatamente antes de chamar `handleNativeComposeEvent()`.
- O handler recebe o contexto imutável da sessão; `updateSession()` e operações assíncronas revalidam esse contexto antes de publicar snapshots ou executar efeitos posteriores.
- O evento `exit` invalida a sessão, incrementa a geração e reinicializa a fila, descartando envelopes anteriores.

**Evidência:** `checkAndroidComposeSessionQueueIsolation` suspende uma atualização aceita, substitui a sessão e verifica que o evento antigo não muda a tela nova; também cobre respostas atrasadas de metadados e do atualizador/configurações. A suíte Web Smoke passou no Build `50700070438` e no workflow dedicado `50700065720` para o SHA de código `902f322`.

**Limite:** o teste prova isolamento no runtime JS simulado; não prova que o cenário tenha ocorrido em produção nem explica a tela azul observada.

### A2 — Estado de navegação espelhado entre JS e Activity

**Classificação:** duplicação estrutural confirmada; conflito efetivo não demonstrado.

- JS mantém `currentScreen`, `navigationStack` e `snapshots`.
- Activity mantém `sessionSnapshot.screen` e o payload atual para renderização.
- Kotlin mantém o último snapshot aceito para recuperação.
- O fluxo esperado é unidirecional para o snapshot: JS publica revisão → Kotlin valida/cacheia → Compose renderiza.
- A pilha de navegação é mantida no JS; foco/categoria são mantidos no Compose.

**Risco:** qualquer novo caminho que altere `sessionSnapshot.screen` sem passar pelo snapshot revisionado, ou que altere `currentScreen` sem completar `updateSession()`, cria divergência.

**Decisão:** não mover estado nesta rodada. Acrescentar testes de contrato para comprovar que apenas JS altera rota lógica e apenas Compose altera estado visual.

### A3 — Visibilidade da WebView depende de attach e thread principal

**Classificação:** proteção de produção presente; marshaling de chamada fora da main thread agora coberto por instrumentação.

- `registerWebView()` atualiza a referência e chama `hideRuntimeWebView()` quando existe sessão ativa.
- `hideRuntimeWebView()` aplica `INVISIBLE` imediatamente na main thread; fora dela, agenda no Handler principal.
- `attach()` oculta novamente a WebView associada.
- `runtimeWebViewRemainsInvisibleDuringComposeActivityReattachmentGap` cobre a substituição durante detach/reattach na main thread.
- `runtimeWebViewRegisteredOffMainThreadIsHiddenOnMainThread` registra a WebView substituta em uma thread de trabalho, aguarda o looper principal e confirma que a superfície fica invisível antes da recriação/reattach da Activity.

**Risco residual:** o teste comprova o estado após o Runnable principal, não captura cada frame entre a criação da WebView e a execução do Runnable. O contrato do `Plugin.load()` não foi provado como exclusivamente main-thread nesta auditoria.

**Decisão:** manter a proteção atual. Não introduzir atraso/alteração de visibilidade; se a tela azul persistir, capturar lifecycle/frame no AVD antes de mudar o fluxo.

### A4 — Referência forte de WebView para diagnóstico

**Classificação:** retenção forte confirmada; vazamento não comprovado.

- `ExoPlayerPlugin.diagnosticWebView` mantém referência forte.
- Callbacks de diagnóstico/telemetria verificam identidade antes de executar JS, protegendo contra callback direcionado a WebView substituída.
- O plugin `load()` atualiza a referência, mas não foi encontrado uso de `ComposeSessionBridge.clearWebView()` em produção; a função aparece no bridge e nos testes.
- O ciclo de vida do objeto plugin e a liberação da WebView antiga precisam ser observados em reload/process recreation.

**Risco:** retenção da WebView antiga até o plugin ser substituído/coletado. Não declarar leak sem heap/lifecycle evidence.

**Decisão:** manter proteção de identidade. Próxima auditoria deve observar callback de diagnóstico, reload e coleta da WebView antiga; não remover o campo enquanto diagnóstico/telemetria dependerem dele.

### A5 — JavaScript de apresentação legado ainda é carregado

**Classificação:** runtime híbrido confirmado; exposição visual bloqueada por condições estáticas.

- `app.js`, `torrent-playback.js` e `kodi.js` continuam sendo carregados no Android.
- `tv-mode.js`, `remote-navigation.js` e `accessibility.js` são condicionados para não carregar no host Compose.
- `route()` retorna cedo para hashes legados após iniciar sessão Compose.
- `homePage()` evita criar DOM visual no Android, mas continua coletando dados e construindo snapshots.
- CSS oculta elementos DOM fora do boot/fatal, e a WebView é ocultada pela bridge após attach.

**Decisão:** separar futuramente módulos de dados e apresentação, mas não remover scripts inteiros por nome: `app.js` ainda contém contratos de dados, comandos Tauri, progresso do player, telemetria e snapshots necessários.

## 5. Comparação com dxbi-stremio

Arquivos consultados na referência:

- `README.md`
- `tv/README.md`
- `tv/app/src/main/java/com/notdxbi/dxbi/tv/MainActivity.kt`
- `tv/app/src/main/java/com/notdxbi/dxbi/tv/Bridge.kt`
- `tv/app/src/main/java/com/notdxbi/dxbi/tv/PhoneHooks.kt`
- `tv/app/src/tv/java/com/notdxbi/dxbi/tv/Phone.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/Phone.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/phone/Engine.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/PhonePlayer.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/PlayerGestures.kt`
- `tv/app/src/mobile/assets/dxbi-engine.js`

A referência confirma uma arquitetura de engine Web + UI Compose: a página permanece executando operações de Stremio, enquanto as telas Compose consomem modelos reduzidos e enviam ações por um protocolo explícito (`__dxbiEngine.handle` / `Bridge.engine`). `PhoneHooks` isola as extensões Mobile, e a variante TV fornece implementações no-op, evitando que a UI Mobile contamine o build TV. O player possui hooks próprios (`PlayerHost`/`PlayerHooks`) para manter responsabilidades de Media3 separadas.

**Aplicação ao CineHub:** a decisão de manter WebView invisível como runtime está alinhada ao padrão da referência; a oportunidade arquitetural é tornar o contrato de engine/snapshot mais explícito e testável, não remover o runtime antes da substituição. O CineHub tem sessão e revisão de snapshot; deve fortalecer identidade de sessão também na fila de eventos assíncrona.

## 6. Itens que permanecem sem prova

- [ ] A origem da tela azul (HTML boot, Window background, Surface sem frame, player ou reinicialização).
- [ ] Main-thread guarantee real de `ExoPlayerPlugin.load()` em todos os caminhos.
- [ ] Reprodução do interleaving A1 com troca de sessão e fila JS ocupada.
- [ ] Coleta/liberação da WebView antiga após reload e lifecycle do plugin.
- [ ] Ausência de flash de WebView em cold start, reload, attach/detach, background/foreground e baixa memória em Mobile e Google TV.
- [ ] Ownership e lifecycle completo de Surface/Media3/Player Activity; esta rodada apenas identificou a fronteira e não auditou o player inteiro.

## 7. Próxima sequência recomendada

1. [x] Teste determinístico JS para A1: `checkAndroidComposeSessionQueueIsolation` suspende uma atualização já aceita, abre outra sessão e comprova que o evento antigo não altera a tela da sessão nova.
2. [x] Revalidar sessão/generation na entrada da fila antes de executar `handleNativeComposeEvent`; `isCurrentComposeEvent` rejeita eventos antigos e as operações assíncronas recebem o contexto da sessão.
3. [x] Cobrir contaminação por respostas atrasadas: o mesmo teste verifica isolamento de metadados e do atualizador/configurações após troca de sessão.
4. Instrumentar lifecycle/visibilidade da WebView e origem da tela azul em AVD Mobile e Google TV; ainda não há prova física nova nesta rodada.
5. Só então escolher outro caminho visual legado comprovadamente redundante para desativação cirúrgica. Não excluir `app.js`, `torrent-playback.js` ou `kodi.js` por nome: a auditoria confirma dependências de runtime/contratos e exige separação funcional antes de qualquer remoção.

## 8. Arquivos inspecionados nesta auditoria

### CineHub — branch `fix/android-compose-shell-hide-webview`, HEAD `698c83c94b2f6cb27795f659c3f962a01562f872`

- `PARITY_ROADMAP.md`
- `AI_LOG.md`
- `README.md`
- `CHANGELOG.md`
- `docs/ANDROID_COMPOSE_EXECUTION_ROUTE.md`
- `docs/ANDROID_COMPOSE_INVENTORY.md`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/AndroidManifest.xml`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/build.gradle.kts`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/CineHubComposeShellActivity.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ComposeSessionBridge.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ComposeSessionEventPolicy.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ComposeSessionPendingSnapshots.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/androidTest/java/com/cinehub/exoplayer/CineHubComposeShellActivityTest.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/test/java/com/cinehub/exoplayer/ComposeSessionEventPolicyTest.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/test/java/com/cinehub/exoplayer/ComposeSessionPendingSnapshotsTest.kt`
- `web/app.js`
- `web/index.html`
- `web/style.css`
- `web/lib.js`
- `web/tv-mode.js`
- `web/remote-navigation.js`

### Referência `notdxbi/dxbi-stremio`

- `README.md`
- `tv/README.md`
- `tv/app/src/main/java/com/notdxbi/dxbi/tv/MainActivity.kt`
- `tv/app/src/main/java/com/notdxbi/dxbi/tv/Bridge.kt`
- `tv/app/src/main/java/com/notdxbi/dxbi/tv/PhoneHooks.kt`
- `tv/app/src/tv/java/com/notdxbi/dxbi/tv/Phone.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/Phone.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/phone/Engine.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/PhonePlayer.kt`
- `tv/app/src/mobile/java/com/notdxbi/dxbi/tv/PlayerGestures.kt`
- `tv/app/src/mobile/assets/dxbi-engine.js`

**Limite da evidência:** arquivos foram lidos via GitHub no HEAD indicado; não houve checkout local, execução de testes, heap dump, gravação de tela nova nem instrumentação em dispositivo nesta rodada.

## 9. Desativação do shell de navegação Web redundante — 20/12/2026

A primeira responsabilidade visual legada foi isolada sem remover o runtime nem os contratos de dados:

- O skip-link e a sidebar HTML foram movidos para `template#legacy-web-navigation`, inerte por padrão.
- O template só é materializado antes de `app.js` quando `__CINEHUB_NATIVE_COMPOSE_HOST__ !== true`; desktop/Web recebe os oito destinos de navegação na ordem existente.
- No host Compose, `.sidebar`, `#nav-main`, `[data-nav]` e `.skip-link` não entram no DOM ativo. Compose continua sendo o único proprietário da navegação visível Android.
- O antigo controle `#toggle-sidebar` e seu binding foram removidos: os estilos base e Google TV o mantinham oculto, e não havia regra para a classe `nav-collapsed`; portanto, o controle não era uma ação disponível ao usuário nem alterava o layout.
- Foram preservados `#main-content`, `#view`, a fila de eventos, snapshots, chamadas Tauri, boot/fatal de inicialização e os scripts de runtime. Nenhum arquivo JS de dados/player foi removido.

**Regressões adicionadas:** `checkAndroidComposeNavigationStack` e `checkAndroidComposeStartupFailure` exigem ausência da sidebar no DOM ativo, inclusive na falha de inicialização; `checkLegacyWebNavigationHydratesDesktopShell` comprova a hidratação, visibilidade dos oito links e navegação para Filmes. O teste de falha de inicialização não consulta mais estilos de um nó removido pela migração. CI aprovada no SHA `902f322b566c4cefab32160b15803363039d1a1d`: Build `50700070438` (lint, Rust, Web Smoke, macOS, Ubuntu, Windows e Android), CodeQL `50700070442`, Prettier `50700065772` e Web Smoke dedicado `50700065720`. O job Android executou testes unitários, iniciou a aplicação no emulador Google TV e concluiu testes instrumentados/gravação no emulador Mobile; não alegamos uma nova suíte instrumentada Google TV neste run.

## 10. Evidência de fila isolada e CI final — 21/12/2026

- A auditoria A1 foi revalidada no HEAD `902f322b566c4cefab32160b15803363039d1a1d`. `checkAndroidComposeSessionQueueIsolation` segura um evento aceito durante uma atualização assíncrona, abre uma nova sessão e verifica que a fila antiga não altera a tela atual; também cobre respostas atrasadas de metadados e do atualizador/configurações.
- A implementação já captura `sessionId` + `generation` no envelope, verifica `isCurrentComposeEvent` antes de executar o handler e revalida o contexto após awaits nas operações que atualizam a sessão. O evento `exit` também invalida a geração e reinicia a fila.
- No mesmo SHA, Web Smoke dedicado `50700065720`, Prettier + smoke `50700065772`, Build CineHub `50700070438` e CodeQL `50700070442` terminaram com sucesso. Build incluiu lint, testes Rust, Web Smoke, builds desktop macOS/Linux/Windows e job Android; Android concluiu testes unitários, instalação/inicialização em emulador Google TV e testes instrumentados/gravação no emulador Mobile.
- Limite: o job desta execução não registra uma suíte instrumentada Google TV; a evidência instrumentada Google TV anterior permanece vinculada ao SHA histórico citado na PR. A1 está coberto pelo smoke atual, mas o gate de revisão de escopo e a autorização de integração continuam pendentes.

## 11. Mitigação app-level para recriação da Activity Tauri — 21/12/2026

A issue upstream [tauri-apps/tauri #16668](https://github.com/tauri-apps/tauri/issues/16668) descreve recriação da Activity em que a instância anterior de WebView/runtime pode continuar viva, com JavaScript e IPC antigos, enquanto uma nova WebView é criada. A PR mantém a versão fixada em Tauri 2.12.5 / tauri-runtime-wry 2.12.3 / Wry 0.57.2; atualizar o crate isoladamente não é tratado como correção comprovada desse problema.

### Mitigação introduzida no CineHub

- ExoPlayerPlugin deixa de manter campos fortes próprios para Activity/WebView. O host atual e a WebView de diagnóstico passam a ser acessados por WeakReference.
- O plugin registra Application.ActivityLifecycleCallbacks. onActivityPostCreated, onActivityPostStarted, onActivityResumed e onActivityPostResumed tentam localizar a WebView na árvore real da Activity Tauri substituta; ao encontrá-la, atualizam a referência, chamam ComposeSessionBridge.registerWebView() e instalam o Back handler no dispatcher da Activity atual.
- A associação Activity → WebView usa chaves e valores fracos. Isso permite que o fallback API 28 localize a WebView da Activity que está sendo destruída, mesmo que a referência corrente já tenha sido atualizada.
- Em API 29+, onActivityPreDestroyed retira a WebView antiga antes do WryActivity.onDestroy(). Primeiro a superfície é ocultada e removida; o helper envia o hook `window.__CINEHUB_RETIRE_RUNTIME__` como best-effort e chama stopLoading()/destroy() sincronamente dentro do callback pré-destruição. O JavaScript não é aguardado: a destruição síncrona é a fronteira definitiva que impede timers/IPC da página antiga de continuarem após a Activity ser recriada.
- Em API 28, ActivityLifecycleCallbacks não fornece o callback pré-destruição; onActivityDestroyed é usado como fallback posterior. Não se afirma equivalência temporal com o caminho API 29+.
- ComposeSessionBridge.unregisterWebView() remove somente a referência da WebView destruída e preserva o objeto de sessão e o snapshot mais recente. A nova WebView pode reanexar a mesma sessão sem criar outra identidade.
- Os comandos Compose e a abertura do Player usam a Activity atual por referência fraca, evitando continuar usando o act capturado pelo construtor do plugin.

### Testes acrescentados

- Instrumentação Android: descoberta de WebView aninhada e destruição síncrona/removal da hierarquia; teste separado do hook JavaScript de aposentadoria; preservação de sessionId/revisão/payload ao desregistrar a WebView antiga; registro da substituta e attach da Activity Compose.
- Teste Node: hook de retirement idempotente, invalidação do runtime antigo, rejeição de novos comandos Tauri após retirement e bloqueio de eventos/progresso de sessão anterior.
- A execução dos novos testes e CI no SHA final desta mitigação permanece pendente até a conclusão dos workflows. Os testes de ponte/helper não equivalem, isoladamente, a uma reprodução end-to-end da recriação interna do Tauri em Android 15/16.

### Back após Activity recriada

A issue #16668 também registra que o callback de Back do AppPlugin Tauri continua associado à primeira Activity e não é reinstalado na Activity nova. O CineHub mantém uma fronteira distinta para a UI Android nativa: `ComposePlatformHooks.installBackHandler()` é chamado no `onCreate` de cada `CineHubComposeShellActivity`, resolve a rota atual do snapshot e emite o evento sequenciado pela sessão Compose. O teste `productionBackDispatcherSendsCurrentRouteToHiddenRuntimeWebView` agora recria a Activity antes de repetir Back e verifica que o evento `navigate/back` ainda chega ao runtime oculto e que a shell permanece aberta. Isso cobre o Back da UI Compose; não corrige o callback AppPlugin para uma UI Web/Tauri arbitrária, que continua como limitação upstream.

### IPC já enviado no instante da recriação

Destruir a WebView antiga encerra timers/listeners e impede novas chamadas originadas daquele contexto depois do teardown. Isso não cancela um `invoke` que já tenha sido enviado ao Rust antes da destruição. A issue #16668 relata que respostas de IPC iniciadas pelo contexto antigo podem ser entregues à WebView substituta, que então não encontra o callback ID. O plugin ExoPlayer e ComposeSessionBridge não controlam esse roteamento privado do núcleo Tauri; corrigir isso exige que Tauri associe cada IPC ao identificador da WebView de origem e descarte respostas após a destruição daquela origem. A sessão Compose continua protegida por sessionId/revision/sequence na ponte própria do CineHub, mas isso não equivale a isolamento de todos os comandos internos de Tauri.

O callback Back global do AppPlugin Tauri também é registrado na Activity inicial e não é reinstalado pelo PluginManager na substituta. A UI Android nativa do CineHub não depende desse callback: cada CineHubComposeShellActivity instala ComposePlatformHooks em seu onCreate e o teste instrumentado foi ampliado para recriar essa Activity antes de verificar navigate/back na sessão oculta. Rotas Web arbitrárias e o evento Tauri onBackButtonPress continuam fora da mitigação app-level.

### Limitação upstream que permanece

A classe base app.tauri.plugin.Plugin recebe e mantém uma referência forte privada à Activity original; o PluginManager também mantém a instância do plugin durante a vida do processo. O CineHub não consegue substituir esse campo privado pelo contrato público do plugin. A mitigação remove referências fortes adicionais introduzidas pelo CineHub, remove/destrói a WebView da árvore antiga e reanexa o runtime novo, mas **não comprova que a referência da Activity guardada dentro da classe base do Tauri foi liberada**. Uma correção integral desse ownership exige mudança upstream/fork ou API pública do Tauri.

### Reprodução end-to-end de configuração no CI — Android 15 Mobile + Google TV

- O APK de produção Mobile é executado em AVD Android 15/API 35 (Google APIs, x86_64, userdebug); Google TV permanece em AVD API 34. O manifesto binário confirmou MainActivity com launchMode=singleTask e sem density em configChanges.
- **Correção do falso positivo anterior:** a execução 50878047087 aplicou as mudanças com CineHubComposeShellActivity no topo. Isso recriava somente a shell. O runner agora traz explicitamente com.cinehub.app/.MainActivity para o foreground com FLAG_ACTIVITY_CLEAR_TOP (0x04000000) antes de cada mudança, espera a MainActivity ser a única Activity retomada e só então altera densidade, escala de fonte ou modo de navegação.
- O health-check compara os PIDs atuais com o PID capturado no lançamento inicial; uma morte/reinicialização do processo não pode ser confundida com recriação de Activity no mesmo processo.
- Cada uma das seis transições exige aumento do evento Android wm_relaunch_resume_activity para MainActivity, cleanup pré-destruição que registre WebView.destroy(), rebind com activity_changed=true e webview_changed=true, e retorno de CineHubComposeShellActivity ao foreground. O retorno da shell demonstra que a nova página JS conseguiu chamar open_compose_session e receber a resposta Tauri necessária para iniciar a nova sessão Compose.
- Depois de cada transição, am dumpheap -g força GC e dumpsys meminfo mede Activities/WebViews. Cada amostra deve permanecer em no máximo baseline + 1 para ambos os contadores, tolerando apenas a retenção upstream inicial conhecida; crescimento cumulativo reprova imediatamente. O HPROF temporário é removido e os dumps, eventos Android e logs Compose são anexados.
- A consulta JUnit Mobile também deixa de falhar por texto duplicado: o título do Hero recebe tag semântica própria e o teste exige o texto exato nesse nó.
  **Estado:** correção do teste Hero e do gate end-to-end implementada na branch; Build Android API 35 e Google TV API 34 ainda pendentes no novo HEAD. A3/A4 permanecem abertos até as seis recriações reais da MainActivity passarem e os artefatos serem inspecionados. A PR #365 permanece aberta e não integrada.

## 12. Correção estrutural do lifecycle Tauri Android — 21/12/2026

A falha reproduzida no gate API 35 não era somente uma busca precoce na árvore de views. O Tauri 2.12.5 mantém PluginManager e PluginHandle durante o processo; onWebViewCreated() só chamava load() quando o booleano global loaded era falso; a classe base Plugin mantinha a Activity inicial; e AppPlugin conservava WebView e dispatcher de Back da primeira Activity.

### Alteração implementada

- .github/scripts/patch-tauri-android-lifecycle.py aplica uma correção versionada somente ao código Android do crate Tauri 2.12.5 presente no cache Cargo. A versão é validada contra Cargo.lock, cada bloco upstream é substituído apenas se houver exatamente uma correspondência e a rotina é idempotente. Mudanças de upstream bloqueiam o build em vez de aplicar um patch aproximado.
- Plugin mantém a Activity inicial em WeakReference; currentActivity() resolve a Activity publicada pelo PluginManager e rejeita hosts em isChangingConfigurations, isFinishing ou isDestroyed.
- PluginManager.onCreate() e onResume() atualizam a Activity corrente. onWebViewCreated() e o load inicial extraem a Activity do Context da WebView antes de chamar os plugins, cobrindo a janela em que Wry cria a view antes de TauriActivity terminar onCreate(). onWebViewCreated() encaminha toda WebView nova aos handles existentes; onWebViewDestroyed() encaminha a aposentadoria por identidade.
- PluginHandle preserva a propriedade pública loaded, mas decide a carga pela identidade da WebView guardada em WeakReference. A mesma WebView não é carregada duas vezes; uma WebView substituta invalida os canais da anterior antes do novo load(). Callbacks atrasados para uma WebView antiga não podem apagar uma associação nova.
- AppPlugin deixa de reter Activity/WebView fortes. O callback de Back é anexado à Activity retomada atual, removido no pause/destroy e atualizado quando WebView/listener muda. load() também cobre a situação em que a WebView é carregada depois de onResume().
- ExoPlayerPlugin recebe a WebView exata fornecida por PluginManager, resolve a Activity pelo Context dessa WebView e usa a busca na hierarquia apenas como fallback. A destruição/retirement da WebView passa pelo novo hook do PluginManager; o callback route-aware do CineHub é reinstalado depois do resume e do carregamento dos plugins Tauri.

### Testes adicionados

- tests/python/test_tauri_android_lifecycle_patch.py: patch de fixtures, idempotência, falha fechada quando o código base de Plugin/AppPlugin muda.
- TauriPluginLifecycleInstrumentedTest: usa um host Android que encaminha lifecycle ao PluginManager e testa o mesmo PluginHandle após recriação, a ligação exata do ExoPlayerPlugin e a reanexação do AppPlugin/WebView/Back dispatcher.
- tests/python/test_build_workflow.py: verifica versão suportada, posição da etapa no build e presença dos hooks críticos.

### Aplicação em build local

Depois de buscar os crates bloqueados, executar na raiz do repositório:

    cargo fetch --locked --manifest-path src-tauri/Cargo.toml
    python3 .github/scripts/patch-tauri-android-lifecycle.py
    cd src-tauri
    cargo tauri android build --apk --split-per-abi

O workflow Android executa o patcher automaticamente depois do cargo fetch --locked. O script altera somente o cache local do crate; não modifica Cargo.lock, fontes do registry no repositório ou a versão do Tauri.

### Limites restantes e aceite

- O patch cobre o roteamento de lifecycle e WebView para os plugins Android carregados pelo PluginManager, incluindo AppPlugin. Não altera o roteamento privado de respostas IPC já enviadas ao Rust antes da destruição: um invoke em voo ainda precisa de isolamento por WebView no núcleo Tauri.
- Em API 24–28, o callback onActivityPreDestroyed não existe. A identidade/rebind por PluginHandle reduz a dependência desse callback, mas a ordem de teardown posterior do Wry nesses Androids ainda requer execução dedicada.
- Os testes instrumentados adicionados exercitam o PluginManager real e os plugins Tauri, mas usam um host AppCompatActivity de teste, não uma instância Wry em produção. O gate API 35 do APK real continua obrigatório.

**Estado:** correção de código, patcher e regressões adicionadas ao branch; CI no HEAD resultante ainda precisa compilar o código Tauri patchado e executar os novos testes nos AVDs. Não declarar o lifecycle aprovado até o gate Mobile API 35 provar relaunch/rebind/retorno Compose e a suíte Google TV API 34 passar. A PR #365 permanece aberta e sem merge.
