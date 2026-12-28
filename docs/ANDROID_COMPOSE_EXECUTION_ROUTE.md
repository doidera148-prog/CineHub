# Rota Canônica de Execução — Full Compose Mobile e Google TV

**PR obrigatória:** [#365 — Fundação Compose + Home](https://github.com/doidera148-prog/CineHub/pull/365)  
**Branch de trabalho:** `fix/android-compose-shell-hide-webview`  
**Fonte de verdade:** este documento, `docs/ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md` (layout responsivo e validação visual da Google TV), `PARITY_ROADMAP.md`, `AI_LOG.md` e a descrição integral da PR #365.

## Integração incremental

## Plano executável e critérios de saída

O detalhamento normativo dos marcos, dependências, itens incluídos/excluídos, critérios de aceite, testes e gates está em [`docs/ANDROID_COMPOSE_MILESTONES.md`](ANDROID_COMPOSE_MILESTONES.md). A rota abaixo e as checklists deste documento devem ser interpretadas em conjunto com esse plano.

A PR #365 entrega somente o primeiro marco: Fundação Compose + Home. Details/Streams, Player, Perfis/Offline, Rede/Ecossistema e a auditoria Full Compose continuam no `PARITY_ROADMAP.md` e serão executados em PRs posteriores, sempre a partir da `main` atualizada após integração do marco anterior. Nenhuma checklist ou evidência histórica será removida. A integração de #365 não declara Full Compose concluído.

> **REGRA DE LEITURA OBRIGATÓRIA:** antes de qualquer ciclo, inclusive após perda do histórico do chat, ler integralmente esta rota, a descrição atual da PR #365 (especialmente a rota e os gates), o protocolo do `PARITY_ROADMAP.md`, o topo do `AI_LOG.md`, o inventário Android e os últimos 15 commits. Depois conferir HEAD/CI e ler os arquivos da camada e os arquivos correspondentes de `notdxbi/dxbi-stremio`. Não iniciar alterações sem essa leitura.

## Cadência de implementação e validação

A execução da PR #365 ocorre em blocos coesos, sem aguardar a matriz completa de CI após cada alteração pequena:

1. Agrupar tarefas relacionadas por fluxo (Shell/ponte, Home, Details/Streams, Player, perfis/offline e rede/addons), mantendo a ordem de prioridade P0 → P1 → P2 → P3 e as dependências explícitas.
2. Antes de cada bloco, auditar os arquivos da camada, o estado do roadmap, a descrição da PR, os últimos 15 commits e a referência dxbi correspondente.
3. Antes de qualquer alteração visual na Google TV, ler `docs/ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md` e conferir as referências oficiais/decisões de escopo. Durante a implementação, executar verificações locais/rápidas e testes direcionados da camada alterada. Corrigir imediatamente falhas determinísticas, regressões de contrato, segurança, compilação ou formatação; não acumular defeitos conhecidos.
4. Atualizar o roadmap e o AI_LOG no mesmo commit da entrega. Marcar como concluídas somente subtarefas com implementação e evidência adequada; não usar testes ignorados, workflows antigos ou resultados de outro SHA.
5. A validação integrada completa fica concentrada no gate final: Mobile e Google TV instrumentados separadamente, KtLint/Gradle, contratos JS↔Kotlin↔Tauri, Rust tests/Clippy/cargo-deny, Web Smoke, CodeQL, Prettier e builds desktop no SHA final.
6. Se uma verificação seletiva revelar risco sistêmico, ampliar a validação imediatamente. A cadência em blocos reduz esperas repetitivas, mas não autoriza deixar falhas conhecidas para o final.
7. Atualizar a descrição da PR preservando todos os checklists e evidências. Não integrar até todos os gates obrigatórios estarem comprovados e a CI final estar verde.

## 1. Objetivo e limites

Concluir a migração da interface Android do CineHub para:

- **Mobile:** Jetpack Compose nativo.
- **Google TV / Android TV:** Compose for TV nativo, com D-pad/OK/Back e foco previsível.
- **Motor de dados:** Rust + Tauri e os contratos existentes Kotlin ↔ JavaScript ↔ Tauri.
- **Player:** Media3/ExoPlayer no Android, mantendo as fronteiras atuais com desktop/libmpv.

Nenhuma tela, diálogo, menu, overlay ou fallback Web pode ficar visível/interativo no uso normal Android. WebView só pode permanecer invisível como runtime não visual enquanto houver dependência real, documentada e testada.

Restrições permanentes:

- Não introduzir React/Vue, Node/npm ou dependências novas.
- Não alterar `Cargo.toml`, `deny.toml`, `tests/web/package.json` ou `web/vendor/`.
- Não afrouxar SSRF, bloqueio de IP privado/loopback (exceto fluxos Kodi existentes), limites de payload, tokens por stream/episódio ou segurança da ponte.
- Manter local-first; sincronização externa somente opt-in explícito.
- Não criar conteúdo, progresso, perfis, ratings ou dados de catálogo fictícios para preencher UI.
- Respeitar RAM, CPU e I/O de TV Boxes Android de entrada; não manter catálogos/bitmaps/player duplicados em memória.
- Não declarar paridade concluída por aparência, compilação isolada ou teste skipped.

## 2. Protocolo obrigatório de retomada

Executar esta sequência **antes de cada alteração**:

1. Ler esta rota integralmente.
2. Ler a descrição atual da PR #365 integralmente; preservar todas as checklists/evidências e confirmar estado, branch, base, HEAD e SHA.
3. Ler `PARITY_ROADMAP.md`, o topo e entradas relevantes do `AI_LOG.md`, e `docs/ANDROID_COMPOSE_INVENTORY.md`.
4. Consultar os últimos 15 commits e comparar com o último ciclo para evitar repetição/gangorra.
5. Consultar workflows, jobs e logs associados ao HEAD atual. Somente execuções do SHA atual contam como evidência.
6. Identificar uma única tarefa pendente de maior prioridade, conferir dependências e critérios de aceite.
7. Ler diretamente os arquivos completos da camada que será alterada e os testes correspondentes.
8. Inspecionar a implementação equivalente em `notdxbi/dxbi-stremio`, incluindo `README.md`, `tv/README.md`, arquivos de UI Compose mobile, `Phone.kt`, `PhoneHooks.kt` e `PlayerHooks` quando pertinentes.
9. Implementar uma única melhoria coesa, com teste adequado, sem tocar superfícies não relacionadas.
10. Atualizar o roadmap e acrescentar uma linha no topo do AI_LOG no mesmo commit da implementação. Atualizar evidências/estado na PR sem apagar conteúdo anterior.
11. Verificar diff, formatação, testes locais possíveis e CI no SHA exato. Corrigir falhas causadas pela branch antes de avançar.

Se um arquivo da camada ou a referência não puder ser lido, bloquear a implementação e solicitar o conteúdo; nunca afirmar estabilidade com leitura vazia.

## 3. Ordem de execução e gates

### Etapa 0 — Estabilização e fundação Compose

- [ ] CI base do HEAD atual concluída e compreendida; corrigir falhas reais antes de novas funcionalidades.
- [ ] KtLint/lint Android passam sem ampliar regras globalmente nem esconder violações.
- [ ] Shell Mobile/TV e Activity lifecycle permanecem estáveis em navegação, background/foreground e recriação.
- [ ] WebView invisível e não interativa em todos os estados de sessão, erro e retorno.
- [ ] Contratos Kotlin ↔ JavaScript ↔ Tauri validados para payload ausente, inválido, duplicado, atrasado, fora de ordem e sessão antiga.
- [ ] Hooks de plataforma não duplicam regras de negócio e limpam observers/listeners/coroutines.
- [ ] Inventário de rotas, superfícies, estados, deep links, notificações e entradas do player rastreável a testes.

**Saída da etapa:** base Android reproduzível, sem falhas CI não explicadas, matriz de contratos e inventário atualizados.

### Etapa 1 — Home cinematográfica Google TV e Mobile

Implementar a direção aprovada: topo com identidade CineHub, pesquisa e acesso a perfil quando existir perfil real; rail lateral persistente; Billboard cinematográfico; fileiras de conteúdo reais; foco roxo e movimento discreto.

- [x] Topbar Compose for TV: identidade CineHub na rail e pesquisa acionável por D-pad com destino Search; `googleTvHomeTopBarOpensNativeSearchRouteWithDpad` aprovado no AVD Google TV API 34 no Build `50543761584`, job Android `155957345864`, SHA `89e17740fa7764bd4c5b12cba88ad53d56721239`, XML JUnit do artefato `17333545233` (1,280 s). Sem perfil fictício nem ação de topo sem destino.
- [ ] Perfil: integrar somente quando existir modelo/fluxo local de perfil; até lá, não exibir botão sem ação nem perfil fictício.
- [ ] Rail persistente: Início, Pesquisa, Biblioteca, Addons e Configurações; seleção semântica, foco visível, retorno e navegação D-pad.
- [ ] Billboard: backdrop/logo/título, sinopse e metadados disponíveis, fallback de arte, indicadores, rotação limitada e CTA funcional Assistir/Mais informações conforme contratos existentes.
- [ ] Cards: estados padrão/foco/selecionado, conteúdo/metadados reais, dimensões estáveis e sem clipping/overlap.
- [ ] Continuar Assistindo: derivar de progresso local real, com retomada correta; não simular progresso.
- [ ] Minha Lista: derivar da biblioteca/favoritos locais existentes; não simular favoritos.
- [ ] Lançamentos/Filmes/Séries/Animes: ordenar e filtrar somente com campos reais dos snapshots/addons; tratar ausência de dados.
- [ ] Loading, vazio, offline, erro, timeout, retry e conteúdo parcial por seção.
- [ ] Personalização: nome/ordem/visibilidade, persistência, restauração e isolamento por perfil quando perfis existirem.
- [ ] Mobile mantém composição e gestos apropriados sem fragmentar regras de negócio da TV.
- [ ] Validar resoluções/densidades suportadas, safe margins/overscan, textos longos, fonte escalada e orientação conforme `docs/ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md`; a checklist adaptativa desse documento permanece aberta até evidência visual por SHA.

**Saída da etapa:** Home visualmente coerente com o esboço, funcional com controle remoto/toque e alimentada exclusivamente por dados reais.

### Etapa 2 — Details, temporadas e episódios

- [ ] Migrar Details para Compose Mobile/TV com sinopse, arte, elenco e metadados disponíveis.
- [ ] Temporadas, episódios, especiais/fillers e estado de episódio concluído.
- [ ] Ações de assistir/retomar, biblioteca e navegação de retorno.
- [ ] Estados loading/vazio/erro/offline/timeout e payload parcial.
- [ ] Foco inicial/restaurado, D-pad/Back e scroll em listas longas.
- [ ] Testes de contrato e UI para conteúdo completo e campos opcionais.

**Saída:** Details e navegação episódica sem UI Web visível e com contratos testados.

### Etapa 3 — Streams e seleção de fonte

- [ ] Migrar seleção de streams para Compose Mobile/TV.
- [ ] Filtros/ordenação somente para metadados presentes: qualidade, resolução, seeds, tamanho, idioma, fonte, cache e HDR/Dolby Vision.
- [ ] Estados de busca, vazio, retry, timeout, falha parcial e erro.
- [ ] Seleção de fonte preserva sessão e tokens isolados por stream/episódio.
- [ ] Fallback entre fontes/players sem duplicar player nem corromper progresso.
- [ ] Testes de payload inválido, sessão expirada, atraso e concorrência.

**Saída:** escolha de fonte robusta, com fallback e segurança preservada.

### Etapa 4 — Player e integração de mídia

- [ ] Controles Mobile por toque e TV por D-pad/OK/Back.
- [ ] Abertura/créditos, próximo episódio, seek, relógio de término e overlays.
- [ ] Áudio, legendas, sincronização, estilo e persistência.
- [ ] MediaSession, callbacks e lifecycle sem vazamento ou player duplicado.
- [ ] Cast, reconexão e player externo, mantendo sincronização de progresso.
- [ ] PiP permanece concluído conforme registro existente; não exigir validação física.
- [ ] Estatísticas reais de codec/resolução/bitrate/buffer/peers quando fornecidas pelo player.
- [ ] Integração Android Media3 e preservação de desktop/libmpv sem fragmentar regras de sessão.
- [ ] Testes de buffering, erro, retry, interrupção, background, recriação e encerramento abrupto.

**Saída:** player estável em Mobile/TV e contratos de progresso/lifecycle cobertos.

### Etapa 5 — Biblioteca, addons e configurações

- [ ] Biblioteca: favoritos, histórico, progresso, continuar assistindo, remoção e atualização.
- [ ] Addons: descoberta, instalação, configuração, prioridade, ativação, remoção, backup/importação e falhas.
- [ ] Configurações: todas as categorias, validações, diálogos, persistência e acessibilidade.
- [ ] Ver Todos/listas adaptativas, filtros, posição e foco restaurados.
- [ ] Estados vazios/erro/offline/timeout/retry em cada tela.
- [ ] Testes de contrato e instrumentados para operações críticas.

**Saída:** todas as rotas de navegação principal com equivalência funcional e visual.

### Etapa 6 — Perfis, privacidade e offline

- [ ] Perfis locais reais, seleção e isolamento de biblioteca/progresso/preferências.
- [ ] Controle parental, filtros etários e PIN armazenado de forma segura.
- [ ] Sincronização entre dispositivos somente opt-in, desativada por padrão.
- [ ] Downloads offline integrados ao torrent local e Media3, com limites e cleanup.
- [ ] Estatísticas locais por perfil sem telemetria de conteúdo assistido.
- [ ] Testes de persistência, concorrência, recriação, morte de processo e baixa memória.

**Saída:** perfis/offline seguros e local-first.

### Etapa 7 — Rede e ecossistema

- [ ] Handoff de torrents LAN entre Android/TV e desktop.
- [ ] Watch Parties com sincronização protegida, buffering, chat e reações.
- [ ] Diagnóstico/logs sanitizados em Compose.
- [ ] Nenhum token, credencial, URL privada ou dado sensível em UI/logs/snapshots.
- [ ] Organizador de addons e exportação/importação de configurações.

**Saída:** integrações de rede documentadas, opt-in quando aplicável e cobertas por testes.

### Etapa 8 — Qualidade, performance e acessibilidade

- [ ] D-pad/OK/Back em todas as rotas, diálogos, listas e estados.
- [ ] Touch Mobile em todas as ações essenciais.
- [ ] Semântica, labels, ordem de leitura, contraste e foco visível.
- [ ] Resoluções/densidades Google TV, overscan, fonte escalada e textos longos.
- [ ] LazyRow/LazyColumn com chaves estáveis; sem carregar catálogo inteiro.
- [ ] Imagens dimensionadas, cache limitado, cancelamento offscreen e sem retenção de bitmaps.
- [ ] Recomposições, CPU, RAM, I/O, scroll/jank e inicialização medidos em TV Box/AVD representativo.
- [ ] Baixa memória, rede lenta/offline e catálogo grande.
- [ ] Cleanup de Flow/coroutines/listeners/observers/Activity/ExoPlayer.
- [ ] Sem regressão desktop, Rust, proxy, torrent, Kodi ou segurança.

**Saída:** relatório de performance/compatibilidade e testes de robustez.

### Etapa 9 — Auditoria final e integração

- [ ] Matriz completa: rota/tela/estado → Compose → contrato → teste → workflow/job/SHA.
- [ ] Todas as checklists Full Compose e gates G1–G7 da PR #365 concluídos ou itens formalmente aprovados fora do escopo, sem contá-los como concluídos.
- [ ] Nenhuma UI Web visível/interativa no uso Android.
- [ ] Auditoria de SSRF, IP privado/loopback, limites, tokens por stream/episódio, local-first e privacidade.
- [ ] Suítes Mobile e Google TV executadas separadamente; skips identificados e justificados.
- [ ] Testes Rust, Clippy `-D warnings`, cargo-deny, Web Smoke, builds desktop, Android build/instrumentados, KtLint/lint, CodeQL e Prettier aprovados no SHA final.
- [ ] Evidências registradas na PR sem remover checklists ou resultados anteriores.
- [ ] Roadmap e AI_LOG atualizados no mesmo commit das respectivas implementações.
- [ ] HEAD final e estado da PR revalidados imediatamente antes da integração.
- [ ] Merge somente após gates completos, CI integral verde e autorização de integração já concedida para a PR #365; nunca merge parcial.

## 4. Regras por ciclo

- Um ciclo = uma melhoria funcional/estabilidade coesa, normalmente 1–3 arquivos de código acoplados, além de roadmap/log.
- Não alternar camadas sem justificativa nem repetir arquivos/alterações recentes.
- Prioridade: bug real/estabilidade → próximo item Full Compose → cobertura de teste → performance/higiene → documentação.
- Cada item só muda para `[x]` após teste e evidência verificável no SHA que contém a implementação.
- Código completo, sem TODO/placeholders, sem enfraquecer asserts ou excluir testes.
- Não aplicar formatação de CI de forma automática com permissões de escrita; patch de formatador é artefato revisável, e correção deve ser commitada normalmente.
- Antes do commit: revisar diff e executar validações pertinentes.
- Após commit: verificar SHA, workflows e jobs; esperar conclusão integral, não confundir cancelado/skipped/queued com sucesso.
- Atualizar descrição PR preservando todo o conteúdo anterior e adicionando evidências novas.

## 5. Estado inicial desta rota (18/12/2026)

- PR #365 aberta, branch `fix/android-compose-shell-hide-webview`.
- HEAD auditado antes da criação desta rota: `e7e023976a46568b820f08bafb228e52ac65bb80`.
- CI desse SHA estava em execução na última auditoria: Build CineHub `50359177435`, CodeQL `50359177188`, Prettier `50359168521` (Prettier concluído com sucesso; Build e CodeQL ainda em execução). Não considerar a validação concluída.
- Home Google TV já tem Billboard com até cinco itens reais, rotação de 8 s, rail lateral e fileiras de catálogo; topbar dedicada, pesquisa no topo, perfil real, Continue Watching, Minha Lista e lançamentos continuam pendentes.
- A referência dxbi usa WebView no flavor TV e Compose no flavor Mobile; CineHub deve manter Compose for TV nativo e portar os comportamentos úteis, não copiar a arquitetura WebView.
- Próximo passo após a CI do SHA atual: resolver qualquer falha real dessa execução; depois implementar o próximo gate da Home com teste D-pad/OK/foco da rail e iniciar a topbar nativa sem inventar perfil. O item exato deve ser reconfirmado após leitura do HEAD/CI.

## 6. Referências obrigatórias

- PR: https://github.com/doidera148-prog/CineHub/pull/365
- Inventário: `docs/ANDROID_COMPOSE_INVENTORY.md`
- Roadmap: `PARITY_ROADMAP.md`
- Log: `AI_LOG.md`
- Referência: https://github.com/notdxbi/dxbi-stremio
- TV: https://github.com/notdxbi/dxbi-stremio/tree/main/tv

## 7. Evidência posterior — ciclo de vida Compose e Home Google TV (19/12/2026)

- HEAD documental de referência: `HEAD auditado antes desta correção documental: SHA c7609b20519be458f840bb1f6e91062b09e9e402; branch fix/android-compose-shell-hide-webview; PR #365. O SHA 89e17740fa7764bd4c5b12cba88ad53d56721239 é a última base com evidência instrumentada Android aprovada. O estado inicial da seção 5 acima é histórico e não representa o HEAD atual.
- No SHA de implementação `e1085707bd80639bb858a424cabe629b636c928c`, Build `50539980327`, job Android `155945418846`, AVD Google TV API 34: `googleTvHomeCategorySelectionSurvivesActivityRecreation` passou (2,212 s) e `runtimeWebViewRemainsInvisibleDuringComposeActivityReattachmentGap` passou (2,219 s). XML JUnit `17331253939`: 64 testes, 0 falhas, 0 erros e 14 skips esperados; o teste de categoria é específico de Leanback e é ignorado no AVD Mobile.
- Build, CodeQL (cinco linguagens) e Prettier Autofix do SHA `e1085707` concluíram com sucesso. Esses resultados comprovam os testes e workflows naquele SHA, não substituem a CI do HEAD posterior.
- No SHA `89e17740fa7764bd4c5b12cba88ad53d56721239`, Build CineHub `50543761584`, CodeQL `50543761567` e Prettier `50543758811` passaram. No SHA c7609b20519be458f840bb1f6e91062b09e9e402, Prettier 50547037130 passou; Build 50547042396 e CodeQL 50547042375 estavam em execução na consulta. A formatação subsequente gerou o SHA 7dfb60519e20337254f24e39c45a60453ca59cea, para o qual novas execuções de Build, CodeQL e Prettier foram iniciadas. Os resultados do SHA 89e17740 não validam esses HEADs posteriores.
- Evidência adicional no HEAD `89e17740`: `googleTvHomeTopBarOpensNativeSearchRouteWithDpad` também passou no AVD Google TV API 34. O XML do artefato `17333545233` registra 64 testes, 0 falhas, 0 erros e 14 skips esperados; os três testes citados nesta seção estão presentes sem `skipped`, `failure` ou `error`. Escopo comprovado: restauração da categoria/Billboard após recriação, invisibilidade WebView durante a janela de reanexação coberta e topbar/ação de pesquisa D-pad. Permanecem abertos o diagnóstico da tela azul, recuperação real de sessão, lifecycle/surface completo e demais gates Full Compose.

### Evidência — estado vazio de Addons (19/12/2026)

- A tela Compose agora informa que os catálogos padrão são configurados automaticamente ao iniciar e aponta alternativas pela Comunidade e instalação manual quando a lista permanece vazia.
- Teste instrumentado `CineHubComposeAddonsFlowTest.emptyAddonStateExplainsAutomaticDefaultSetup` aprovado nos AVDs Android Mobile API 34 e Google TV API 34.
- Build CineHub: `50551060963`; job Android: `155980130840`; SHA: `176e5e42b5fc4d9dd64b68c809e1376d0de28501`.
- Relatórios JUnit: Mobile 65 testes, 0 falhas, 0 erros, 17 skips; Google TV 65 testes, 0 falhas, 0 erros, 14 skips. Os skips são os casos condicionados à plataforma e não incluem o teste novo.
- Limite da evidência: não conclui o onboarding de instalação em um clique; a implementação automática de addons padrão continua no backend existente e não foi duplicada no Compose.

## Evidência — relançamento e retry da Activity Compose (20/12/2026)

- Commit de implementação: `eccfec2dbfba9fa821db020f4b418fc5c1afcca3` (`test(android-compose): cover recovery activity launch and retry`).
- O helper `ComposeRecoveryActivityLauncher`, utilizado por `openComposeSession`, foi exercitado pelo teste instrumentado `latestSnapshotSurvivesRuntimeWebViewReplacementAndActivityRecreation`.
- Cobertura: destino do Intent, preservação de `sessionId`/`traceId`, falha de `startActivity` com liberação do claim, retry, bloqueio de relançamento duplicado e caminho sem relançamento após attach.
- Build CineHub: `50648125426`; job Android: `156283333756`; SHA exato: `eccfec2dbfba9fa821db020f4b418fc5c1afcca3`.
- AVD Mobile API 34: artefato JUnit `17375093993`, 66 testes, 0 falhas, 0 erros, 17 skips; o método alvo passou.
- AVD Google TV API 34: artefato JUnit `17376430151`, 66 testes, 0 falhas, 0 erros, 14 skips; o método alvo passou.
- CodeQL `50648125405` e Prettier `50648119722`: sucesso.
- Limite da evidência: o teste instrumenta o helper real usado pelo plugin, mas não invoca o comando Tauri completo de ponta a ponta e não simula morte do processo, perda de Surface ou recuperação após process death. A tela azul do vídeo não pode ser declarada resolvida somente com este teste.

## Implementação em bloco — estado Home durante relançamento da Activity (20/12/2026)

- A sessão nativa mantém categoria selecionada, índice do Billboard, índice da categoria focada e alvo Home (Billboard/categoria/catálogo), separados do snapshot de catálogo.
- A nova Activity lê esse estado da sessão e o injeta como estado inicial Compose. O índice do Billboard permanece estável ao navegar para telas fora da Home e é limitado ao tamanho da categoria ao retornar.
- Se a Activity for relançada após foco em um card, o Compose restaura o alvo de catálogo; se a posição específica do card não estiver disponível na nova composição, usa o primeiro card da primeira fileira como fallback.
- Teste instrumentado novo: googleTvHomeCategorySurvivesUnexpectedActivityRelaunch; seleciona Animes por D-pad/OK, desacopla e fecha a Activity, relança outra para a mesma sessão e verifica categoria + Billboard Frieren.
- Limite: estado process-local; não é persistência após morte do processo Android. Posição exata do card/scroll continua pendente.
- CI no SHA de implementação: pendente.

## Bloco 2 — restauração do card focado na Home após relançamento (20/12/2026)

- `ComposeHomeUiState` inclui `focusedCatalogItemKey`; a ponte limita a chave a 512 caracteres e descarta valores vazios.
- A tela Google TV inicializa a chave a partir da sessão e a atualiza quando o foco muda. O mecanismo existente de recuperação usa a chave para rolar a fileira até o índice e solicitar foco ao card correspondente.
- Se a chave não corresponder mais ao catálogo atual, o primeiro card da primeira fileira passa a ser o alvo de fallback.
- O teste `googleTvHomeCategorySurvivesUnexpectedActivityRelaunch` move o D-pad para o card Frieren, confirma que a chave foi capturada e verifica que a mesma chave sobrevive ao detach/relançamento.
- Limite: a asserção confirma persistência da chave e o caminho de restauração implementado; não é um teste de morte do processo Android nem valida pixel/scroll físico em uma TV.
- CI do SHA desta alteração: pendente.

## Bloco 3 — persistência local do estado compacto da Home (20/12/2026)

- `ComposeSessionBridge` persiste em SharedPreferences privadas/versionadas somente categoria, índice do Billboard, categoria/alvo de foco e chave estável do card focado.
- A leitura acontece ao reservar uma nova sessão, não apenas ao reanexar a Activity; a nova composição recebe o estado recuperado pelo caminho já existente.
- A serialização é limitada a 2 KiB; valores são normalizados pela mesma allowlist/limites da sessão. Nenhum snapshot de catálogo, URL de mídia, token, credencial ou progresso de reprodução é persistido por este mecanismo.
- Teste instrumentado `homeUiStateSurvivesNewNativeSessionAfterInMemoryStateIsCleared` grava estado, remove a sessão process-local, registra uma nova WebView/sessão e verifica a restauração de categoria, Billboard e chave de foco.
- Limite: a regressão simula perda da sessão em memória e prova a leitura do armazenamento persistente; não mata o processo Android real nem substitui o gate ponta a ponta de process death. Perfis ainda não existem; a preferência é local à instalação e deverá ser particionada quando o modelo de perfis for implementado.

## Bloco 4 — autocorreção de preferência local inválida (20/12/2026)

- `ComposeSessionBridge.loadHomeUiState` agora remove o registro inválido se a preferência estiver com tipo inesperado, exceder 2 KiB ou não puder ser interpretada como JSON.
- A sessão segue sem bloqueio e usa os valores padrão; o próximo salvamento válido recria o registro no mesmo formato versionado.
- Teste `corruptOrOversizedPersistedHomeStateIsClearedBeforeStartingANewSession` cobre JSON inválido e valor acima do limite e restaura a preferência anterior no teardown.
- Item permanece pendente até CI instrumentada Mobile e Google TV no SHA final.

## Bloco 5 — cobertura de preferência Home com tipo incompatível (20/12/2026)

- Teste instrumentado `wrongTypedPersistedHomeStateIsClearedBeforeStartingANewSession` grava um inteiro onde o contrato espera String e confirma fallback, remoção da chave e restauração do estado anterior no teardown.
- Fecha a cobertura do ramo `ClassCastException` adicionado no Bloco 4 sem alterar o comportamento de produção ou o formato persistido.
- CI Mobile/Google TV no SHA desta cobertura: pendente.
