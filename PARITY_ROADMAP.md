# Roadmap de Paridade & Transição Full Compose — CineHub

Guia de evolução do CineHub baseado nos recursos do `notdxbi/dxbi-stremio` (incluindo a arquitetura Android da pasta `tv/`), migrando **todas as telas e fluxos Android (Mobile e TV) para Kotlin + Jetpack Compose nativo**, integrado ao backend Rust + Tauri 2 (`libmpv` no desktop) e `ExoPlayer/Media3` no Android.

**Regra:** Ao concluir 1 item, marque `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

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
    - [ ] Integrar PiP ao ciclo `onUserLeaveHint`/`onPictureInPictureModeChanged` da Activity Compose, com elegibilidade apenas durante reprodução ativa, proporção de vídeo limitada aos intervalos aceitos pelo Android e limpeza ao encerrar o player (implementado; implementado; aguarda validação manual em dispositivo).
    - [x] Extrair o Voltar para `ComposePlatformHooks` e testar navegação interna, saída da Home e fallback sem sessão.
    - [x] Validar por teste instrumentado o despacho real do botão Voltar pelo `OnBackPressedDispatcher`, confirmando que o evento usa a rota atual da sessão e não finaliza a Activity em telas internas (workflow `49534740547`, SHA `96631b9245597b496793220b7cd1a308365cfefa`).
    - [x] Teste instrumentado de integração na Activity de produção adicionado no SHA `33ec6399e7345e0d5fefa7d5f0a549244f61015f`; aprovado no job Android do workflow `49534740547` no SHA `96631b9245597b496793220b7cd1a308365cfefa`.
    - [x] Rastrear `onResume`/`onPause` para impedir que uma Activity pausada seja usada como host do player, inclusive após recriação.
    - [ ] Gestos touch Mobile no PlayerView: toque duplo ±10 s, seek por arraste, brilho/volume verticais, pinça para ajustar enquadramento e pressão longa para velocidade temporária (fixture instrumentado anexado à janela da Activity, com dimensões reais e controles Media3; sequência single/multitouch enviada pelo Instrumentation.sendPointerSync ao InputDispatcher do Android com coordenadas de tela, aguardando CI Android).
- [x] **Ponte de Eventos do Player (`ExoPlayer/Media3`):** Envia posição, pausa e término do player Media3 ao runtime WebView/JavaScript em intervalos de 1 segundo, persistindo _Continuar Assistindo_ localmente e marcando títulos concluídos sem depender do fechamento normal do player.
- [ ] **Testes de Contrato da Ponte JS <-> Compose (`tests/web/`):** Validar via teste automatizado que todos os modelos JSON de catálogos, detalhes, streams e estados do player esperados pelas telas Jetpack Compose permanecem íntegros.
    - [x] Validar no smoke test o payload de progresso Media3 entre Kotlin e JavaScript para estados reproduzindo, pausado e concluído, rejeitando sessão/valores inválidos.
    - [x] Validar no smoke test a persistência das configurações Compose e a instalação manual de addon pelo contrato JS -> Tauri, sem expor a URL no snapshot.
    - [x] Validar no smoke test os modelos de catálogos e detalhes enviados à sessão Compose, incluindo metadados, episódios e pôsteres pelo proxy local, sem URLs de addons ou imagens originais.
    - [x] Validar contratos de streams e addons em sucesso, retry, timeout e falha de operação, incluindo rejeição de eventos de sessão/sequência inválidas e sanitização dos snapshots.
    - [x] Cobrir a allowlist do comando `updateComposeSession` com todas as rotas de snapshot suportadas, incluindo `home_customize`, evitando divergência entre navegação, parser e ponte (teste unitário aprovado no CI do SHA `4c1f7be66354466e3c6bc43da6178bd875d6e37`, workflow `49441906969`).

## Fase 1 — Home, Catálogos e Visual em Compose (`src-tauri/plugins/tauri-plugin-exoplayer/`, `web/`, `google-tv/`)

- [x] **Abertura e Sons:** Animação rápida inicial com som opcional e efeitos sonoros configuráveis na interface.
- [ ] **Onboarding de Catálogos em Compose:** Tela inicial nativa em Jetpack Compose oferecendo adição em 1 clique de catálogos gratuitos padrão quando não houver addons instalados.
- [ ] **Hero Billboard Rotativo em Compose:** Banner principal em tela cheia com logo/fallback em texto, sinopse, classificação, botões de ação e rotação via toque ou D-pad (`FocusRequester` e `androidx.tv.material3`).
- [ ] **Cards Expansíveis com Prévia de Trailer:** Expansão suave ao focar pôster na `LazyRow` (`FocusRequester`) com gêneros, nota e trailer sem som via `AndroidView` + `ExoPlayer/Media3`.
- [ ] **Continuar Assistindo e Minha Lista:** Fileiras horizontais (`LazyRow` + `androidx.tv.material3`) com miniaturas largas e barra de progresso sincronizada.
- [ ] **Selos de Episódios e No Ar Esta Semana:** Badges de novos episódios e fileira (`LazyRow`) com contagem regressiva para próximos lançamentos.
- [ ] **Personalização da Home:** Tela Compose (`LazyColumn` + `FocusRequester`) para reordenar, ocultar e renomear fileiras, salvando por perfil em `src-tauri/src/store.rs`.
    - [x] Implementar editor nativo `CineHubHomeCustomizationScreen` para Mobile e Google TV, com carregamento das fileiras, edição de nome, ordem e visibilidade, integrado ao evento `home_preferences_save`.
    - [x] Incluir a rota `home_customize` nos testes instrumentados de renderização nativa para Mobile e Google TV.
    - [ ] Validar interação completa D-pad/toque, salvamento e restauração após recriação com testes instrumentados; validar também isolamento por perfil (a persistência atual é local à instalação, não por perfil).
- [ ] **Temas, Cor Dinâmica e Zoom:** Cores de destaque, extração de cor da capa mantendo contraste no tema Jetpack Compose e CSS local, grade clássica e zoom de interface.
- [ ] **Títulos Já Assistidos:** Opção para esmaecer ou ocultar obras concluídas nas listas e buscas (`LazyRow`/`LazyColumn`).
- [ ] **Navegação Horizontal e Ver Todos:** Rolagem fluida (`LazyRow` + `LazyColumn` com `FocusRequester`), pôsteres adaptativos e tela nativa "Ver Todos" em Compose.

## Fase 2 — Detalhes, Metadados e Streams em Compose (`src-tauri/plugins/tauri-plugin-exoplayer/`, `src-tauri/src/`, `web/app.js`)

- [ ] **Tela de Detalhes & Agregador de Notas em Compose:** Tela nativa com elenco, sinopse, notas públicas e suporte opcional a chaves locais para metadados extras.
- [ ] **Tags de Episódios e Finale:** Sinalização de episódios especiais/filler nas temporadas (`LazyRow`/`LazyColumn` com `androidx.tv.material3`) e ocultação de "Próximo Episódio" no fim da temporada.
- [ ] **Ordenação e Filtros Inteligentes de Streams:** Barra nativa em Compose para ordenar por qualidade/seeds/tamanho e filtrar por resolução, idioma, fonte, cache e HDR/Dolby Vision.
- [ ] **Reprodução Imediata com Fallback:** Botão principal (`FocusRequester`) que escolhe a melhor fonte e alterna automaticamente em caso de erro no `ExoPlayer/Media3` ou `libmpv`.

## Fase 3 — Player Avançado, Áudio, Legendas e Cast (`src-tauri/plugins/tauri-plugin-exoplayer/`, `src-tauri/src/`, `web/`)

- [ ] **Pular Abertura e Créditos:** Integração com `src-tauri/src/skip.rs` e botão flutuante Compose (`androidx.tv.material3` + `FocusRequester`) sobre `AndroidView` + `ExoPlayer/Media3` e `libmpv`.
- [ ] **Próximo Episódio (Up Next):** Overlay Compose (`FocusRequester`) nos segundos finais sobre `AndroidView` (`ExoPlayer/Media3`) ou `libmpv` com pré-buffer.
- [ ] **Controles Touch/D-pad, Relógio de Término e PiP:** Gestos de brilho/volume/seek no Mobile Compose, controle remoto na TV, hora exata de término e Picture-in-Picture via `MediaSession` + `ExoPlayer/Media3`.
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
