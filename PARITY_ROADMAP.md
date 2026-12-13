# Roadmap de Paridade UX/UI e Recursos — CineHub × dxbi-stremio

Este arquivo guia os ciclos autônomos de evolução do CineHub, mapeando 100% dos recursos do `notdxbi/dxbi-stremio` (até a v2.38.6) adaptados à stack nativa do projeto (JS/CSS local, Rust/Tauri 2 e Kotlin/Compose for TV), sem dependências externas.

**Regra para o Agente:** Ao concluir 1 item deste roadmap em um ciclo, marque-o como `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

## Fase 1 — Experiência Home, Catálogos e Visual Cinema (`web/app.js`, `web/style.css`, `web/google-tv.css`)
- [ ] **Onboarding Inicial de Catálogos:** Na primeira execução sem addons instalados, oferecer adição em 1 clique de catálogos gratuitos padrão para popular a Home imediatamente.
- [ ] **Hero Billboard Rotativo na Home:** Banner principal em tela cheia com arte/logo do título, sinopse curta, classificação indicativa, botão "Assistir agora" (*Just press Play*) e rotação suave com suporte a D-pad e teclado.
- [ ] **Hover Cards Expansíveis com Prévia:** Ao focar/passar o cursor em um pôster (desktop e TV), expandir o card suavemente exibindo gêneros, ano, nota e prévia de trailer sem som (com fallback seguro caso não haja trailer).
- [ ] **Customização da Home (Customise Home):** Permitir reordenar, ocultar ou renomear fileiras de catálogos, salvando as preferências localmente no `store.rs`. A fileira *Continuar assistindo* permanece protegida; as preferências são por instalação enquanto o CineHub não possui perfis locais.
- [ ] **Alternância de Layout Clássico / Cinema e Zoom de Interface:** Opção nas configurações para desativar o visual estilo Netflix (Hero Billboard + Hover Cards) retornando à grade clássica, além de slider de *Interface Zoom*.
- [ ] **Navegação Horizontal e "Ver Todos" Polidos:** Rolagem horizontal fluida por fileira com indicadores visuais claros, foco D-pad sem perda de posição e modal/tela "Ver Todos" otimizada.

## Fase 2 — Página de Detalhes, Metadados e Notas (`web/app.js`, `src-tauri/src/`)
- [ ] **Agregador de Avaliações em Um Só Lugar:** Exibir notas consolidadas (IMDb, Rotten Tomatoes, Metacritic, Letterboxd e Trakt) e resumo crítico diretamente na tela de detalhes do título.
- [ ] **Tags de Episódios e Filler (Animes/Séries):** Sinalizar episódios filler, recaps ou especiais nas listas de temporadas para facilitar maratonas.
- [ ] **Just Press Play (Seleção Inteligente de Fonte):** Botão de reprodução imediata que escolhe automaticamente o melhor stream disponível com base nas preferências de idioma/qualidade do usuário.

## Fase 3 — Player Avançado, Áudio, Legendas e Maratona (`web/`, `src-tauri/src/`, `tauri-plugin-exoplayer`)
- [ ] **Skip Intro & Skip Outro/Recap:** Integração completa com `skip.rs` e UI do player (Web e Compose/ExoPlayer) exibindo botão flutuante acessível por D-pad para pular abertura/encerramento.
- [ ] **Contagem Regressiva "Próximo Episódio" (Up Next):** Overlay discreto nos segundos finais do episódio com miniatura do próximo capítulo, botão "Assistir agora" e cancelamento rápido.
- [ ] **Controles Rápidos de Player & Miniaturas na Barra:** Atalhos de salto ±10s, Picture-in-Picture (PiP) e pré-visualização de tempo/miniaturas ao navegar na linha do tempo.
- [ ] **Painel de Imagem, Shaders e Som (Picture & Sound):** Controles rápidos durante a reprodução para *Dialogue Boost* (realce de voz), Modo Noturno (compressão dinâmica) e perfis de shaders GLSL nativos no `libmpv` (**Anime4K** para upscaling de animes e **AMD FidelityFX CAS** para nitidez adaptativa).
- [ ] **Legendas Duplas e Sincronização Fina:** Suporte a exibição simultânea de dois idiomas de legenda e ajuste de atraso/adiantamento (±ms) em tempo real.
- [ ] **Player Externo com Retorno de Progresso:** Opção para abrir o stream em players externos (VLC, mpv, MX Player) via Intent/CLI e registrar o ponto de parada de volta no *Continuar Assistindo*.

## Fase 4 — Perfis Locais, Offline e Estatísticas (`src-tauri/src/store.rs`, `src-tauri/src/torrent.rs`, `web/`, `google-tv/`)
- [ ] **Perfis "Quem está assistindo?" (Who's Watching):** Suporte a múltiplos perfis locais isolados, cada um com sua própria lista ("Minha Lista"), histórico de progresso ("Continuar Assistindo") e preferências.
- [ ] **Downloads Offline:** Gerenciador local para baixar filmes e episódios (HTTP direto ou via `librqbit`) com controle de armazenamento e reprodução sem conexão à internet.
- [ ] **Estatísticas de Visualização (Watch Stats):** Painel leve por perfil mostrando tempo assistido, gêneros mais vistos e títulos concluídos (100% local, sem telemetria externa).

## Fase 5 — Rede Local, Watch Parties, Addons e Integrações (`web/app.js`, `src-tauri/src/addon.rs`, `src-tauri/src/diag.rs`, `src-tauri/src/media_proxy.rs`)
- [ ] **Handoff de Torrents na Rede Local (TV -> PC):** Permitir que instâncias leves (Android TV / TV Box) descubram um nó CineHub no PC via mDNS/LAN e deleguem o download/streaming do `librqbit` pela rede local, poupando RAM e I/O do dispositivo TV.
- [ ] **Watch Parties (Sessões Sincronizadas):** Criação e entrada em salas para assistir em grupo com sincronização em tempo real de play, pause, seek e troca de episódio via WebSocket leve.
- [ ] **Organizador de Addons Integrado:** Interface limpa para reordenar prioridade dos addons instalados, ativar/desativar catálogos e verificar status de resposta respeitando as regras de segurança do `addon.rs`.
- [ ] **Discord Rich Presence Opcional (Desktop):** Exibição opcional do título assistido no Discord via IPC local (desativado por padrão, solicitando permissão uma única vez quando o Discord estiver em execução).
- [ ] **Relatório de Diagnóstico Amigável (Report a Problem):** Tela/modal que coleta logs sanitizados do `diag.rs` (versão do app, estado do proxy/player, últimos erros sem vazar tokens/IPs privados) pronto para cópia.

## Fase 6 — Otimização TV & Dispositivos com Pouca RAM (`google-tv/`, `web/google-tv.css`)
- [ ] **Modo Leve Automático para TV Boxes / Sticks (2 GB RAM):** Redução automática de animações pesadas, pré-carregamento conservador de imagens, foco D-pad de alto contraste e auto-scroll suave em listas longas de configurações inspirado nas otimizações TV do `dx.bi`.
