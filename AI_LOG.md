<!-- prettier-ignore -->
[2026-12-13] [test] Corrige a busca do controle de consentimento usando o rótulo acessível, pois dpadFocusTrace substitui a testTag estática; remove import obsoleto. CineHubFullJourneyTest.kt, AI_LOG.md.
[2026-12-13] [test] Rola diretamente até o controle de consentimento de telemetria na jornada mobile, evitando busca de descendente pela árvore semântica mesclada. CineHubFullJourneyTest.kt, AI_LOG.md.
[2026-12-13] [fix] Descarta segmentos MP4 sem duração ou frames suficientes e reduz a carga da captura Google TV para preservar a jornada sem anexar fragmentos inválidos. merge-screen-recordings.sh, test-merge-screen-recordings.sh, build.yml, AI_LOG.md.
[2026-12-13] [fix] Melhora contraste dos textos Addons na TV, evita repetição de solicitações iniciais de foco, amplia as asserções da jornada e repete execuções interrompidas pelo runner Android. CineHubComposeShellActivity.kt, CineHubFullJourneyTest.kt, build.yml, AI_LOG.md.
[2026-12-13] [style] Posiciona prettier-ignore antes de todo o bloco de registros para preservar o log cronológico sem reformatar as linhas. AI_LOG.md.
[2026-12-13] [test] Sincroniza a troca para Addons no thread principal do Compose na jornada Google TV, preservando as verificações de conteúdo e rolagem. src-tauri/plugins/tauri-plugin-exoplayer/android/src/androidTest/java/com/cinehub/exoplayer/CineHubFullJourneyTest.kt, AI_LOG.md.
[2026-12-12] [fix] Corrige a formatação shfmt das duas condições aritméticas de espera do emulador Android, sem alterar os timeouts. tests/android/run-mobile-emulator.sh, AI_LOG.md.
[2026-12-13] [fix] Aplica o diff canônico do Ruff 0.14.10 nos dois pontos de quebra de linha do teste de workflow Android, preservando as asserções. tests/python/test_build_workflow.py, AI_LOG.md.
[2026-12-13] [fix] Remove agrupamentos redundantes e normaliza a concatenação de strings no teste Android para corresponder ao Ruff 0.14.10. tests/python/test_build_workflow.py.
[2026-12-13] [fix] Resolve conflito de integração com main preservando o histórico Android da PR e os registros de paridade já incorporados; adiciona o roadmap à branch. AI_LOG.md, PARITY_ROADMAP.md.
[2026-12-13] [fix] Isola as jornadas Android por método e limita Gradle/ADB, permitindo executar mobile mesmo quando Google TV falhar; preserva evidências e evita testes ignorados entre plataformas. build.yml, run-mobile-emulator.sh e test_build_workflow.py.
[2026-12-13] [fix] Limita a espera pelo dispositivo Google TV a 4 min e pelo boot Android a 6 min, aplica timeout curto às consultas ADB e detecta encerramento prematuro do emulador em build.yml; cobre os limites em test_build_workflow.py.
[2026-12-12] [fix] Restringe as execuções instrumentadas Android ao task :tauri-plugin-exoplayer:connectedDebugAndroidTest no job Google TV e no runner mobile; evita executar o agregado de todos os módulos Tauri quando os testes e a Activity host pertencem somente ao ExoPlayer.
[2026-12-12] [fix] Executa a suíte instrumentada ampla Google TV apenas no nightly/manual; PRs e pushes passam diretamente à jornada dedicada Compose, evitando bloqueio do runner após resultados de testes mobile ignorados no AVD TV em build.yml.
[2026-12-12] [fix] Limita a duração individual de cada chamada ADB no job Google TV (45s padrão, 90s pull, 180s install e 190s screenrecord), evitando que comandos shell/transferências bloqueados consumam o timeout global de 18 minutos em build.yml.
[2026-12-12] [fix] Adiciona a tag semântica compose-addons-list à LazyColumn nativa de add-ons da TV, permitindo que a jornada Google TV role e valide o catálogo comunitário na tela realmente renderizada em CineHubComposeShellActivity.kt.
[2026-12-12] [fix] Posiciona prettier-ignore imediatamente antes do primeiro registro, sem linha em branco intermediária, para que o Prettier reconheça a diretiva em AI_LOG.md.
[2026-12-12] [fix] Ajusta a diretiva prettier-ignore e separa o comentário do bloco de registros para que o Prettier valide AI_LOG.md sem reformatar o histórico.
[2026-12-12] [test] Faz a própria LazyColumn de add-ons rolar até o cabeçalho do catálogo comunitário na jornada Google TV e valida sua visibilidade, evitando performScrollTo direto em nó interno sem ancestral rolável resolvido em CineHubFullJourneyTest.kt.
[2026-12-12] [test] Faz a jornada Google TV rolar a LazyColumn de add-ons até o cabeçalho do catálogo comunitário antes da asserção, evitando falso negativo por item fora da composição/viewport em CineHubFullJourneyTest.kt.
[2026-12-12] [test] Ajusta a jornada Google TV para dispensar o teclado virtual antes de validar a navegação D-pad do campo de busca ao botão Buscar; a evidência mostrou que o IME interceptava as teclas enquanto estava aberto em CineHubFullJourneyTest.kt.
[2026-12-12] [fix] Substitui a tentativa silenciosa de FocusRequester.requestFocus() por FocusManager.moveFocus(Down), usando o resultado Boolean real para confirmar a navegação D-pad da busca Google TV em CineHubComposeShellActivity.kt.
[2026-12-12] [fix] Corrige o uso do retorno Unit de FocusRequester.requestFocus(), considera sucesso quando a chamada não lança exceção e preserva o fallback FocusManager em CineHubComposeShellActivity.kt.
[2026-12-12] [fix] Trata DPAD_DOWN da busca Google TV no preview do grupo de foco, com transferência explícita via FocusRequester e fallback FocusManager; registra foco real do campo e botão em CineHubComposeShellActivity.kt.
[2026-12-12] [fix] Remove o interceptor que consumia DPAD_DOWN no campo de busca da TV e deixa o Compose aplicar dpadRoute; adiciona assertIsEnabled antes da navegação em CineHubComposeShellActivity.kt e CineHubFullJourneyTest.kt.
[2026-12-12] [fix] Solicita foco do botão Buscar no ACTION_DOWN inicial do D-pad Down, evitando perder ACTION_UP ao consumir a tecla em CineHubComposeShellActivity.kt.
[2026-12-12] [fix] Remove import performScrollTo não utilizado em CineHubFullJourneyTest.kt para liberar a validação KtLint do source set androidTest.
[2026-12-12] [fix] Garante transferência explícita do foco do campo de busca para o botão Buscar ao pressionar D-pad Down no Google TV em CineHubComposeShellActivity.kt.
[2026-12-12] [higiene] Remove bytecode Python versionado e ignora __pycache__/ e *.py[cod] em .gitignore.
[2026-12-12] [fix] Restaura o estilo selecionado dos canais Estável/Beta no Android usando CineHubSettingsButton em CineHubComposeShellActivity.kt.
[2026-12-12] [feat] Adiciona filtro explícito de origem das streams (Remux, BluRay, WEB-DL, WEBRip, HDTV e Outras) em web/app.js e web/lib.js, com testes unitários e Playwright.
[2026-12-11] [fix] Corrige troca de canal do atualizador Android durante consultas concorrentes e atualiza feedback visual em web/app.js; adiciona regressão em tests/python/test_build_workflow.py.
[2026-12-13] [style] Aplica a formatação canônica do Prettier 3.6.2 em PARITY_ROADMAP.md após validação no CI.
[2026-12-13] [style] Formata integralmente PARITY_ROADMAP.md para adequação ao Prettier e evitar falha no lint da PR #345.
