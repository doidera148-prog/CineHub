# Roadmap de Paridade UX/UI e Recursos — CineHub × dxbi-stremio

Este arquivo guia os ciclos autônomos de evolução do **CineHub**, mapeando os
recursos do [notdxbi/dxbi-stremio](https://github.com/notdxbi/dxbi-stremio)
adaptados 100% à stack nativa do projeto (**JS/CSS local, Rust/Tauri 2 e
Kotlin/Compose for TV**), sem dependências externas.

> **Regra para o Agente:** Ao concluir 1 item deste roadmap em um ciclo, marque-o
> como `[x]` no mesmo commit e registre no `AI_LOG.md`.

---

## Fase 1 — Experiência Home, Catálogos e Visual Cinema (`web/app.js`, `web/style.css`, `web/google-tv.css`)

- [x] **Hero Billboard Rotativo na Home:** Banner principal em tela cheia com
      arte/logo do título, sinopse curta, classificação indicativa, botão
      "Assistir agora" (_Just press Play_) e rotação suave com suporte a D-pad e
      teclado.
- [x] **Hover Cards Expansíveis com Prévia:** Ao focar/passar o cursor em um
      pôster (desktop e TV), expandir o card suavemente exibindo gêneros, ano, nota e
      prévia de trailer sem som (com fallback seguro caso não haja trailer).
- [x] **Customização da Home (`Customise Home`):** Permitir reordenar, ocultar
      ou renomear fileiras de catálogos, salvando as preferências localmente no
      `store.rs`. A fileira Continuar assistindo permanece protegida; as
      preferências são por instalação enquanto o CineHub não possui perfis locais.
- [x] **Navegação Horizontal e "Ver Todos" Polidos:** Trilhos com setas e
      navegação D-pad preservada; cada fileira oferece "Ver todos" no fim do
      percurso, abrindo uma grade responsiva com paginação sob demanda e retorno
      do foco ao controle de origem.

## Fase 2 — Página de Detalhes, Metadados e Notas (`web/app.js`, `src-tauri/src/`)

- [ ] **Agregador de Avaliações em Um Só Lugar:** Exibir notas consolidadas
      (IMDb, Rotten Tomatoes, Metacritic, Letterboxd e Trakt) e resumo crítico
      diretamente na tela de detalhes do título.
- [ ] **Tags de Episódios e Filler (Animes/Séries):** Sinalizar episódios
      _filler_, recaps ou especiais nas listas de temporadas para facilitar
      maratonas.
- [ ] **Just Press Play (Seleção Inteligente de Fonte):** Botão de reprodução
      imediata que escolhe automaticamente o melhor stream disponível com base nas
      preferências de idioma/qualidade do usuário.

## Fase 3 — Player Avançado, Áudio, Legendas e Maratona (`web/`, `src-tauri/src/`, `tauri-plugin-exoplayer`)

- [ ] **Skip Intro & Skip Outro/Recap:** Integração completa com `skip.rs` e UI
      do player (Web e Compose/ExoPlayer) exibindo botão flutuante acessível por
      D-pad para pular abertura/encerramento.
- [ ] **Contagem Regressiva "Próximo Episódio" (_Up Next_):** Overlay discreto
      nos segundos finais do episódio com miniatura do próximo capítulo, botão
      "Assistir agora" e cancelamento rápido.
- [ ] **Controles Rápidos de Player & Miniaturas na Barra:** Atalhos de salto
      ±10s, Picture-in-Picture (PiP) e pré-visualização de tempo/miniaturas ao
      navegar na linha do tempo.
- [ ] **Painel de Imagem e Som (_Picture & Sound_):** Controles rápidos durante
      a reprodução para _Dialogue Boost_ (realce de voz), Modo Noturno (compressão
      dinâmica) e nitidez.
- [ ] **Legendas Duplas e Sincronização Fina:** Suporte a exibição simultânea de
      dois idiomas de legenda e ajuste de atraso/adiantamento (`±ms`) em tempo
      real.

## Fase 4 — Perfis Locais e Estatísticas (`src-tauri/src/store.rs`, `web/`, `google-tv/`)

- [ ] **Perfis "Quem está assistindo?" (_Who's Watching_):** Suporte a múltiplos
      perfis locais isolados, cada um com sua própria lista ("Minha Lista"),
      histórico de progresso ("Continuar Assistindo") e preferências.
- [ ] **Estatísticas de Visualização (_Watch Stats_):** Painel leve por perfil
      mostrando tempo assistido, gêneros mais vistos e títulos concluídos (100%
      local, sem telemetria externa).

## Fase 5 — Gerenciamento de Addons e Diagnóstico (`web/app.js`, `src-tauri/src/addon.rs`, `src-tauri/src/diag.rs`)

- [ ] **Organizador de Addons Integrado:** Interface limpa para reordenar
      prioridade dos addons instalados, ativar/desativar catálogos e verificar
      status de resposta respeitando as regras de segurança do `addon.rs`.
- [ ] **Relatório de Diagnóstico Amigável (_Report a Problem_):** Tela/modal que
      coleta logs sanitizados do `diag.rs` (versão do app, estado do proxy/player,
      últimos erros sem vazar tokens/IPs privados) pronto para cópia.

## Fase 6 — Otimização TV & Dispositivos com Pouca RAM (`google-tv/`, `web/google-tv.css`)

- [ ] **Modo Leve Automático para TV Boxes / Sticks (2 GB RAM):** Redução
      automática de animações pesadas, pré-carregamento conservador de imagens e
      foco D-pad de alto contraste inspirado nas otimizações TV do `dx.bi`.
