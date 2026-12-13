[2026-12-13] [test] tests/web/smoke.mjs - usa user-agent desktop com tv-mode para testar o foco D-pad do WebView sem acionar a Home nativa Compose do Android.
[2026-12-13] [test] tests/web/smoke.mjs, tests/python/test_build_workflow.py - alinha o ID do cartão ao fixture real de catalog_page e torna a regressão CSS independente de whitespace.\n[2026-12-13] [ci] .github/workflows/prettier-autofix.yml - instala apenas o Chromium do Playwright e evita apt-get, bloqueado por 403 no repositório Microsoft do runner.
[2026-12-13] [test] tests/web/smoke.mjs, .github/workflows/prettier-autofix.yml - fixa o cartão do fixture para comprovar a chamada meta lazy e commita formatação antes dos smoke tests.
[2026-12-13] [fix] tests/web/smoke.mjs, .github/workflows/prettier-autofix.yml - simula pointer fino no teste do trailer e habilita autofix/validação dos CSS da Home na PR #352.
[2026-12-13] [security] src-tauri/tauri.conf.json - libera exclusivamente youtube-nocookie como origem de iframe para os trailers mutados da prévia, mantendo frame-src restrito.
[2026-12-13] [feat] web/app.js, web/style.css, web/google-tv.css, tests/web/smoke.mjs - adiciona hover cards com metadados completos buscados sob demanda, trailer muted no desktop e prévia leve por foco na TV.
[2026-12-13] [fix] .github/workflows/prettier-autofix.yml - habilita a formatação canônica dos arquivos do billboard na branch da PR #349, sem alterar o comportamento da aplicação.
[2026-12-13] [fix] tests/web/smoke.mjs, web/cinematic-home.css - reproduz a validação do proxy de imagens no Playwright e normaliza o espaçamento do CSS do billboard.
[2026-12-13] [fix] tests/web/smoke.mjs, web/cinematic-home.css - estabiliza o fixture do logo em todos os slides e corrige a formatação exigida pelo Prettier.
[2026-12-13] [feat] web/app.js, web/cinematic-home.css, tests/web/smoke.mjs - completa o billboard com logo, classificação indicativa, nota IMDb e gêneros, validando metadados opcionais e CTA.
[2026-12-13] [style] Aplica a formatação canônica do Prettier 3.6.2 em PARITY_ROADMAP.md após validação no CI.
[2026-12-13] [style] Formata integralmente PARITY_ROADMAP.md para adequação ao Prettier e evitar falha no lint da PR #345.
[2026-12-12] [fix] Restaura o estilo selecionado dos canais Estável/Beta no Android usando CineHubSettingsButton em CineHubComposeShellActivity.kt.
[2026-12-12] [feat] Adiciona filtro explícito de origem das streams (Remux, BluRay, WEB-DL, WEBRip, HDTV e Outras) em web/app.js e web/lib.js, com testes unitários e Playwright.
[2026-12-11] [fix] Corrige troca de canal do atualizador Android durante consultas concorrentes e atualiza feedback visual em web/app.js; adiciona regressão em tests/python/test_build_workflow.py.
