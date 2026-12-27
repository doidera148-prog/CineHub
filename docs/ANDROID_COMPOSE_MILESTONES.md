# Plano Executável de Marcos — Migração Android Full Compose

**PR atual:** [#365 — Fundação Compose + Home](https://github.com/doidera148-prog/CineHub/pull/365)  
**Branch atual:** `fix/android-compose-shell-hide-webview`  
**Referência de arquitetura:** [notdxbi/dxbi-stremio](https://github.com/notdxbi/dxbi-stremio), especialmente `tv/`.  
**Fontes de verdade:** este documento detalha os marcos; `PARITY_ROADMAP.md` mantém as checklists técnicas e evidências; `AI_LOG.md` registra cada entrega.

## 1. Regras de execução

- A meta continua sendo Full Compose em Mobile e Google TV; dividir a integração em PRs não reduz o escopo final.
- Cada marco é uma PR independente, criada a partir da `main` atualizada depois da integração confirmada do marco anterior.
- Não abrir a PR seguinte antecipadamente, salvo correção urgente independente que não dependa da etapa em andamento.
- Não apagar, resumir, mover para fora do roadmap ou marcar como concluída uma checklist por ela ter sido atribuída a outro marco. As checklists existentes em `PARITY_ROADMAP.md` continuam sendo a fonte técnica central.
- Cada PR declara explicitamente: itens incluídos, itens excluídos, dependências, arquivos/superfícies principais, testes e evidências exigidas.
- Se uma tarefa atravessar dois marcos, separar contrato/infraestrutura compartilhada da implementação visual/funcional; o primeiro marco entrega a API estável e testes de contrato, o segundo consome essa API sem duplicar regras de negócio.
- Nenhum item é concluído por mera existência de tela, compilação, mock, teste ignorado ou execução de CI em SHA diferente.
- Sem dependências novas e respeitando os contratos Tauri/JSON, segurança SSRF, limites de payload, isolamento de tokens e persistência local-first.
- PiP permanece concluído conforme registro existente; validação física não é requisito.

## 2. Gate comum obrigatório para todas as PRs

### 2.1 Escopo e revisão

- [ ] A PR lista as checklists do roadmap que atende e as que permanecem fora do escopo.
- [ ] Cada requisito tem comportamento esperado, estado de erro/fallback e critério verificável.
- [ ] A matriz rota/tela → Compose → contrato → teste está atualizada.
- [ ] O diff contém somente a entrega do marco e documentação/evidências relacionadas.
- [ ] Não há TODO, placeholder, dado fictício, fluxo sem ação ou regressão conhecida.

### 2.2 Testes por plataforma

- [ ] Testes unitários de políticas, normalização, sequência, estado e contratos afetados.
- [ ] Instrumentação Mobile em AVD Android API 34 ou ambiente suportado equivalente.
- [ ] Instrumentação Google TV em AVD Google TV API 34 ou ambiente suportado equivalente.
- [ ] Casos específicos de plataforma executam no ambiente correto; skips são identificados e justificados, nunca contabilizados como aprovação do teste-alvo.
- [ ] D-pad/OK/Back e foco são testados em TV; toque e gestos são testados em Mobile quando fizerem parte do fluxo.
- [ ] Estados de sucesso, vazio, loading, offline, timeout, erro, retry e payload inválido são cobertos conforme aplicável.

### 2.3 CI e segurança

- [ ] Build Android/Gradle e KtLint/lint concluídos com sucesso.
- [ ] Rust tests, Clippy com `-D warnings` e cargo-deny concluídos quando os contratos/backend forem afetados; no gate de integração global, todos são obrigatórios.
- [ ] Web Smoke e verificação JS concluídos quando a ponte/runtime Web for afetada; no gate global, ambos são obrigatórios.
- [ ] Builds desktop Linux/Windows/macOS, CodeQL e Prettier concluídos no SHA final conforme workflows do repositório.
- [ ] Nenhum job obrigatório pendente, falho, cancelado ou skipped sem justificativa aprovada.
- [ ] Artefatos JUnit identificam testes, contagens, falhas, erros, skips, AVD e flavor.
- [ ] Toda evidência aponta para o SHA exato que contém a implementação; commits posteriores exigem nova validação.
- [ ] Revisão confirma que SSRF, bloqueio de IP privado/loopback, exceções Kodi existentes, limites 8 MiB/2 MiB, tokens por stream/episódio e dados sensíveis não foram enfraquecidos.

### 2.4 Integração

- [ ] Todos os critérios específicos do marco estão concluídos.
- [ ] CI integral verde no HEAD final da PR.
- [ ] Descrição da PR atualizada com evidências, sem remover histórico/checklists.
- [ ] Estado da PR, branch base, HEAD e mergeability conferidos imediatamente antes da integração.
- [ ] Integração só ocorre com autorização aplicável; nunca presumir autorização de merge por o usuário ter pedido planejamento ou implementação.

## 3. Marco 1 — Fundação Compose + Home

**PR:** #365  
**Objetivo:** entregar o shell Android Compose confiável e a experiência Home funcional Mobile/TV, sem UI Web visível.

### Incluído

- Shell Compose e navegação de todas as rotas Android já declaradas, com destinos/estados de carregamento e retorno coerentes.
- Fronteira WebView exclusivamente runtime não visual: invisível, não focável, não interativa e sem overlays/diálogos HTML expostos.
- Ciclo de vida Activity/sessão, attach/detach, recriação, reanexação, recuperação e limpeza de callbacks.
- Contratos Kotlin ↔ JavaScript ↔ Tauri usados pelo Shell/Home: sessão, geração, sequência, snapshots, payload ausente/malformado, duplicado, atrasado e fora de ordem.
- Navegação Mobile por Compose e Google TV por D-pad/OK/Back, foco inicial/restaurado, rail, topbar e pesquisa nativa.
- Home com categorias e conteúdo real: Billboard, arte/fallback, ações, cards, fileiras, estados de seção, Continuar Assistindo/Minha Lista quando houver dados reais e personalização prevista no roadmap.
- Persistência local-first do estado visual compacto da Home, com validação/normalização e recuperação segura; sem persistir tokens, URLs ou snapshots volumosos.
- Estados Home loading/empty/partial/offline/timeout/error/retry e comportamento de foco em transições.
- Regressões P0 do Shell/Home: tela vazia/azul investigada sem atribuição especulativa, Activity duplicada, WebView substituída, snapshot obsoleto, foco/scroll e lifecycle.

### Fora do escopo funcional

- Implementação completa das telas Details e Streams; somente contratos/snapshots já necessários ao Shell podem ser preservados.
- Novos controles/recursos do Player, Cast, MediaSession e ajustes avançados.
- Criação do modelo de perfis, parental, downloads offline, Watch Parties e handoff LAN.
- Reescrita geral de Settings/Addons/Library além da fundação/rotas e funcionalidades já necessárias à Home.
- Remoção da WebView ou de contratos JS/Tauri sem matriz de dependências e migração comprovada.

### Fronteira de escopo: rotas disponíveis não significam telas concluídas

O Marco 1 exige que os oito destinos Compose já inventariados tenham entrada, estado de carregamento/erro apropriado, navegação/Back e retorno seguros. Isso é **fundação de navegação e contrato**, não aceite de paridade funcional de todas as telas.

- **Home:** implementação funcional incluída no Marco 1, nos limites abaixo.
- **Search:** somente abertura, submissão/retorno já suportados pelo contrato da Home e estado básico de rota; filtros, histórico, paginação e paridade integral ficam para marco posterior, se não forem dependência da Home.
- **Details e Streams:** somente destinos/contratos mínimos necessários para validar navegação e handoff a partir da Home; metadados completos, temporadas/episódios, filtros, ordenação, seleção e fallback funcional pertencem ao Marco 2.
- **Library, Addons e Settings:** somente shell Compose, estados básicos, navegação/Back e ações já implementadas e cobertas; paridade de abas, formulários, import/export, filtros e todos os campos não é critério de aceite do Marco 1.
- **Home Customize:** a tela e a integração mínima de salvar já existentes podem ser exercitadas; o Marco 1 exige apenas o fluxo explicitamente implementado nesta PR e teste de sua persistência/restauração quando anunciado como concluído. Isolamento por perfil pertence ao Marco 4. O teste Compose do callback de salvar foi adicionado no SHA `cbf0341`; sua execução Mobile/Google TV ainda precisa ser confirmada antes de marcar a personalização como concluída.
- **Player:** permanece fora do escopo de UI do Marco 1; a Activity Media3 existente não é declarada como Player Compose.

**Regra de aceite:** cada rota precisa demonstrar destino Compose real (não apenas ID aceito), estado definido, ausência de UI Web, Back/retorno sem crash e teste de renderização. Recursos completos de uma rota só podem ser marcados concluídos na checklist global quando todos os critérios do marco proprietário forem atendidos. Testes de renderização não comprovam paridade funcional.

### Critérios visuais e comportamentais verificáveis da Home

A adaptação da Home Google TV deve seguir a especificação e as checklists de [`docs/ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md`](ANDROID_TV_ADAPTIVE_LAYOUT_PLAN.md), que reúne as fontes oficiais Android TV/Compose, a auditoria do código atual, decisões de APIs e matriz de evidências. Os itens adaptativos permanecem abertos até a validação do SHA final.

- [ ] **Billboard:** teste instrumentado comprova conteúdo válido e fallback quando arte/metadados opcionais estão ausentes; rotação avança somente em foreground e pausa em background; atualização do item não move foco D-pad para fora do hero.
- [ ] **Rail/topbar:** teste Google TV percorre Home, Pesquisa, Biblioteca, Addons e Configurações com D-pad/OK/Back; foco inicial, foco restaurado e retorno ao conteúdo são assertivos.
- [ ] **Cards:** teste verifica dimensões/estado visual normal e expandido ao foco, sem clipping, sobreposição ou alteração da ordem dos itens.
- [ ] **Fileiras/scroll:** teste verifica navegação horizontal, mudança de fileira, foco após scroll e ausência de perda de seleção ao atualizar snapshot.
- [ ] **Estados:** Home apresenta loading, vazio, erro, parcial/offline e retry conforme payload/erro real; teste comprova que uma falha parcial não apaga conteúdo válido de outras fileiras.
- [ ] **Mobile:** teste instrumentado verifica layout adaptado, navegação por toque e retorno sem depender de controles D-pad.
- [ ] **Recriação:** teste verifica restauração de rota, posição/foco e preferências da Home nos cenários de recriação suportados; process death/Surface só podem ser declarados cobertos se houver teste específico.
- [ ] **Evidência visual:** anexar screenshots ou artefatos instrumentados representativos de Home Mobile e Google TV em estado normal, foco/expansão, vazio e erro; registrar SHA, workflow, job, flavor/AVD e JUnit.
- [ ] Não exigir comparação pixel-a-pixel com dxbi quando dimensões/recursos forem diferentes; avaliar hierarquia, comportamento, legibilidade, foco, scroll e fallback de forma reproduzível.

### Critérios de aceite específicos

- [ ] Nenhuma UI Web visível/interativa nos caminhos de startup, navegação, erro, background/foreground, recriação, reanexação e retorno de telas.
- [ ] Todas as rotas Compose previstas no inventário abrem, retornam e apresentam estado definido sem tela vazia indevida.
- [ ] Home Mobile e Google TV consomem snapshots reais e não criam catálogo, perfil, progresso ou favorito fictício.
- [ ] D-pad/OK/Back percorrem rail, topbar, Billboard, fileiras, estados vazios e ações Home sem perder foco.
- [ ] Foco/estado Home sobrevivem às recriações cobertas; limites de process death e Surface são explicitamente testados ou permanecem como risco aberto, nunca presumidos resolvidos.
- [ ] Respostas antigas/duplicadas/fora de ordem não substituem estado de sessão/rota atual.
- [ ] Testes Mobile e Google TV relevantes aprovados e CI integral verde no SHA final.

### Dependências para o Marco 2

- Snapshot/contrato estável para Details e Streams.
- Identidade de sessão e política de sequência/rejeição documentadas.
- Navegação para Details → Streams e retorno definida, sem transferir estado de player para a Home.

## 4. Marco 2 — Details + Streams

**PR futura:** criar somente após integração do Marco 1.  
**Objetivo:** migrar seleção e exploração de conteúdo para Compose, preservando contratos reais de metadados/addons.

### Incluído

- Tela Details Mobile/TV: arte, sinopse, metadados, notas públicas e elenco somente quando fornecidos.
- Temporadas, episódios, especiais/fillers, estados de conclusão e regra de próximo episódio conforme dados disponíveis.
- Tela Streams: carregamento, seleção, ordenação e filtros por campos presentes (qualidade, resolução, seeds, tamanho, idioma, fonte, cache, HDR/Dolby Vision).
- Estados de loading, vazio, erro, parcial, offline, timeout e retry.
- Escolha de fonte, retorno e fallback de fonte/player sem duplicar sessão/player.
- Concorrência de consultas: requestId/sessão/rota/episódio, cancelamento quando possível e rejeição de respostas obsoletas.
- Foco D-pad/Back e scroll/posição restaurados ao retornar.

### Fora do escopo

- Novos controles de reprodução, MediaSession, Cast, downloads, perfil e Watch Party.
- Mudanças no protocolo de addons ou backend de proxy sem necessidade demonstrada e revisão de segurança.

### Critérios de aceite específicos

- [ ] Details e Streams equivalentes em Mobile e Google TV para fluxos existentes.
- [ ] Nenhum metadado ausente é inventado; campos opcionais e imagens indisponíveis têm fallback.
- [ ] Filtros só aparecem quando suportados por metadados reais.
- [ ] A→B→A, troca rápida de episódio, retry concorrente, sessão encerrada e resposta atrasada não misturam resultados.
- [ ] Erro de uma fonte não apaga resultados válidos de outras fontes.
- [ ] Seleção preserva o vínculo correto de stream/episódio e tokens isolados.
- [ ] Testes de contrato, unitários e instrumentados Mobile/TV aprovados; CI integral verde.

### Dependências para o Marco 3

- Contrato de seleção de fonte estável, incluindo identidade do episódio, sessão e metadados de reprodução.
- Handoff para o player documentado, sem criar um segundo player.

## 5. Marco 3 — Player e integração de mídia

**PR futura:** após Marco 2.  
**Objetivo:** completar experiência de reprodução Android, mantendo desktop/libmpv e contratos de progresso.

### Incluído

- Controles Mobile por toque e Google TV por D-pad/OK/Back.
- Seek, pausa, velocidade, brilho/volume, zoom e overlays; abertura/créditos e próximo episódio.
- Áudio/legendas: seleção, sincronização, estilo, alinhamento e persistência conforme capacidades Media3.
- MediaSession, notificações/controles do sistema, ciclo de vida e limpeza de listeners/callbacks.
- PiP permanece concluído; não reabrir validação física como bloqueio.
- Cast, reconexão e player externo com sincronização de progresso, conforme capacidades e contratos existentes.
- Estatísticas reais de codec, resolução, bitrate, buffer e peers somente quando disponíveis.
- Fronteira desktop/libmpv preservada, sem duplicar regras de sessão entre players.
- Robustez em buffering, erro, retry, interrupção, background, recriação, encerramento abrupto e perda de Surface.

### Fora do escopo

- Perfis/parental e download manager offline, exceto integração com APIs existentes.
- Watch Party e handoff de torrent LAN.

### Critérios de aceite específicos

- [ ] Um único player ativo por sessão/plataforma; sem Activity/context/listener retido indevidamente.
- [ ] Estados de preparação, buffering, playing, paused, seek, ended, error, retry e release cobertos.
- [ ] Progresso local correto em pausa, término e encerramento abrupto; sessão antiga não atualiza a atual.
- [ ] Áudio/legendas e controles respeitam capacidades reais do player.
- [ ] Cast/reconexão/player externo não perdem identidade do episódio nem progresso.
- [ ] Testes instrumentados Mobile/TV cobrem lifecycle/controles; desktop/libmpv sem regressão.
- [ ] CI integral verde no SHA final.

### Dependências para o Marco 4

- Eventos de progresso/posição e ownership do player estáveis.
- APIs de download e persistência local documentadas antes de integrar UI offline.

## 6. Marco 4 — Perfis, privacidade e offline

**PR futura:** após Marco 3.  
**Objetivo:** acrescentar identidade local e uso offline sem quebrar local-first.

### Incluído

- Modelo de perfis locais, criação/seleção e isolamento de preferências, biblioteca, histórico e progresso.
- Perfil infantil, filtros etários e proteção de ajustes por PIN, com armazenamento seguro.
- Sincronização entre dispositivos somente opt-in, desativada por padrão; nunca enviar PIN ou segredo.
- Gerenciador Compose de downloads offline integrado ao motor torrent local e Media3.
- Estatísticas locais por perfil, sem telemetria de conteúdo assistido.
- Concorrência, persistência, migração de dados, baixa memória, cancelamento e cleanup.

### Fora do escopo

- Watch Parties, handoff LAN e reorganização de addons, que pertencem ao Marco 5.
- Serviços de sincronização remota ativos por padrão.

### Critérios de aceite específicos

- [ ] Trocar perfil não expõe biblioteca, progresso, preferências ou itens ocultos de outro perfil.
- [ ] PIN/credenciais não aparecem em logs, snapshots, telemetria ou backups sem proteção.
- [ ] Sync continua desativado até opt-in explícito e pode ser revogado.
- [ ] Downloads têm estados queued/downloading/paused/completed/failed/cancelled, limites e cleanup.
- [ ] Downloads não contornam SSRF, proxy, isolamento de tokens ou restrições do motor torrent.
- [ ] Persistência resiste a encerramento/reabertura e recuperação de falha.
- [ ] Testes de isolamento, privacidade, lifecycle e offline aprovados; CI integral verde.

### Dependências para o Marco 5

- Identidade de perfil e política de privacidade estáveis.
- Contratos de rede/compartilhamento definidos e explicitamente opt-in.

## 7. Marco 5 — Rede local e ecossistema

**PR futura:** após Marco 4.  
**Objetivo:** integrar dispositivos e recursos comunitários com consentimento e segurança.

### Incluído

- Handoff de torrents na LAN entre Android/TV e desktop.
- Watch Parties: sincronização protegida de timestamp, chat, reações e buffering.
- Organizador de addons Compose: prioridade, ativação, backup/importação e recuperação de falha.
- Diagnóstico e logs sanitizados em Compose.
- Descoberta, autorização, desconexão, timeout e recuperação de rede.

### Fora do escopo

- Não alterar regras centrais de segurança/proxy/torrent apenas para facilitar descoberta.
- Não habilitar compartilhamento ou sincronização sem ação/consentimento explícito.

### Critérios de aceite específicos

- [ ] Handoff exige pareamento/autorização e valida origem/destino; nenhum token de stream é compartilhado indevidamente.
- [ ] Watch Party define host/participante, drift, buffering, reconexão, saída e falha de rede.
- [ ] Dados compartilhados são mínimos; nenhuma credencial, PIN ou URL privada é exposta.
- [ ] Addon importado é validado antes de persistir; falha não corrompe a configuração atual.
- [ ] Diagnósticos sanitizam tokens, credenciais, IPs privados e URLs sensíveis.
- [ ] Testes de contrato, segurança, desconexão e concorrência aprovados; CI integral verde.

### Dependências para o Marco 6

- Funcionalidades de rede e addons estabilizadas.
- Todas as rotas e fluxos finais identificáveis na matriz de rastreabilidade.

## 8. Marco 6 — Auditoria final, paridade e aceite Full Compose

**PR final:** auditoria de fechamento, sem substituir checklists anteriores.  
**Objetivo:** provar cobertura ponta a ponta, qualidade e ausência de regressões.

### Incluído

- Inventário de telas, rotas, subrotas, deep links, notificações, player entry points, diálogos, menus, formulários e estados.
- Matriz rastreável tela/fluxo → Compose Mobile/TV → contrato → teste → workflow/job/SHA/artefato.
- Paridade funcional e visual de Home, Search, Details, Streams, Library, Addons, Settings, Home Customize e Player.
- D-pad/OK/Back, foco, acessibilidade, touch, resoluções/densidades, safe areas/overscan e textos longos.
- Auditoria de WebView/runtime: nenhuma UI visível/interativa; cada dependência restante documentada e coberta.
- Persistência, process death, lifecycle, Surface, baixa memória, cleanup e performance em TV Box representativo.
- Revisão de privacidade, SSRF, IPs privados/loopback, limites, tokens, local-first e contratos Tauri/JSON.
- Correção de lacunas encontradas; qualquer correção funcional relevante volta ao marco/PR apropriado ou abre PR corretiva antes do aceite.

### Critérios de aceite específicos

- [ ] Toda rota/subrota/estado tem destino Compose ou justificativa formal de não ser UI Android.
- [ ] Nenhuma UI Web aparece no uso normal; WebView restante é não visual, isolada e testada.
- [ ] Todos os fluxos essenciais possuem teste de sucesso, vazio, erro/offline/timeout/retry e retorno conforme aplicável.
- [ ] Todas as rotas TV são navegáveis por D-pad/OK/Back e Mobile por toque.
- [ ] Persistência, lifecycle, player, downloads, ponte e segurança têm evidência no SHA final.
- [ ] Performance/RAM/I/O/jank avaliados em ambiente representativo sem regressão relevante.
- [ ] CI integral verde no SHA final, sem jobs obrigatórios pendentes/falhos ou evidência de SHA antigo.
- [ ] Todas as checklists obrigatórias do roadmap concluídas ou formalmente aprovadas como fora do escopo Full Compose; itens fora do escopo nunca são contabilizados como concluídos.
- [ ] Só então declarar Full Compose concluído.

## 9. Mapa de propriedade das checklists existentes

As checklists não são duplicadas nem removidas; a tabela define quem é responsável por executá-las.

| Fonte atual em `PARITY_ROADMAP.md`               | Marco responsável                                                                                            |
| ------------------------------------------------ | ------------------------------------------------------------------------------------------------------------ |
| Fase 0 — Shell, hooks, contratos e lifecycle     | Marco 1; recursos específicos do player ficam no Marco 3                                                     |
| Fase 1 — Home, catálogos e experiência visual    | Marco 1                                                                                                      |
| Fase 2 — Details e seleção de streams            | Marco 2                                                                                                      |
| Fase 3 — Player, áudio, legendas e transmissão   | Marco 3                                                                                                      |
| Fase 4 — Perfis, controle parental e uso offline | Marco 4                                                                                                      |
| Fase 5 — Rede local, Watch Parties e addons      | Marco 5                                                                                                      |
| Fase 6.1, 6.2                                    | Marco 6, com execução antecipada dos inventários necessários em cada marco                                   |
| Fase 6.3                                         | Marco 1 para navegação/Home; Marco 2 para Details/Streams; Marco 3 para Player; Marco 6 para auditoria total |
| Fase 6.4                                         | Marco 3                                                                                                      |
| Fase 6.5                                         | Marco 1 para Shell/Home; demais contratos de fluxo nos marcos 2–5; Marco 6 para auditoria final              |
| Fase 6.6                                         | Marco 1 para lifecycle/Home; Marco 3 para Player; Marco 4 para perfis; Marco 6 para prova global             |
| Fase 6.7                                         | Todos os marcos, cada um registra suas evidências; Marco 6 audita completude                                 |
| Fase 6.8                                         | Marco 6, gate global                                                                                         |
| Checklists de regressão Google TV P0–P3          | Marco 1 para regressões de Shell/Home; Marco 6 para cobertura visual global                                  |
| Auditoria de ownership/legado/concorrência       | Marco 1 para Shell/ponte/Home; fluxo específico nos marcos respectivos; Marco 6 para encerramento            |

## 10. Modelo obrigatório para descrição de cada PR futura

Toda PR de marco deve começar com:

1. **Marco e objetivo** — uma frase verificável.
2. **Checklists do roadmap atendidas** — referências exatas às seções/subitens.
3. **Incluído** — telas, contratos, estados e plataformas.
4. **Excluído/transferido** — referências exatas que continuam abertas.
5. **Dependências** — contratos e marcos anteriores necessários.
6. **Critérios de aceite** — checklist específica, sem substituir o roadmap.
7. **Testes/evidências** — classe, flavor/AVD, workflow, job, SHA, artefato e contagens.
8. **Riscos conhecidos** — hipótese separada de bug reproduzido.
9. **Gate de integração** — CI verde no SHA final e autorização aplicável.

**Regra de parada:** se uma dependência essencial de marco anterior estiver instável, não implementar um workaround duplicado. Corrigir a dependência na PR responsável ou abrir correção isolada e só então prosseguir.
