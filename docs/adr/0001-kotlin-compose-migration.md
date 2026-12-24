# ADR-0001: migração progressiva para Kotlin e Compose

- **Status:** aceito como direção arquitetural; execução incremental
- **Data:** 2026-11-26
- **Escopo:** Android, Google TV e evolução multiplataforma

## Contexto

O CineHub atualmente combina Rust/Tauri 2, frontend HTML/CSS/JavaScript e integrações nativas Kotlin no Android. O frontend principal é servido por `web/`; o backend Rust concentra o cliente de addons Stremio, persistência, proxy HTTP/HLS e o motor BitTorrent librqbit. O player Android já usa Media3/ExoPlayer por um plugin Kotlin.

A migração total em um único passo aumentaria o risco de regressões em reprodução, atualização, telemetria, segurança de rede e compatibilidade desktop. Também seria incorreto substituir componentes de streaming sem medir memória, I/O, latência e comportamento de seeks em Android TV de entrada.

## Decisão

Adotar Kotlin como linguagem principal para novos componentes e para a migração progressiva da lógica de aplicação. Usar:

- **Kotlin Multiplatform (KMP)** para modelos, contratos, regras de domínio e serviços que possam ser compartilhados.
- **Jetpack Compose** no Android/Google TV.
- **Compose Multiplatform** para avaliar a interface desktop compartilhada, após a experiência Android estar estabilizada.
- **Ktor** como candidato para clientes HTTP compartilháveis, condicionado à preservação das políticas de segurança e limites atuais.
- **Media3/ExoPlayer** como player Android oficial.
- **JNI/FFI ou integração nativa específica** somente quando necessária para preservar libmpv e outras APIs nativas.

A arquitetura alvo será organizada por contratos e adaptadores. UI, domínio, rede, persistência e engines de mídia não devem depender diretamente uns dos outros.

## Limites que não serão removidos por antecipação

1. **Rust/Tauri:** permanece como runtime atual até cada fluxo ter substituição validada.
2. **librqbit:** não será removido até existir alternativa que suporte magnet, seleção de arquivos, streaming progressivo, Range, cancelamento, retomada e limites de recursos com resultados equivalentes.
3. **Proxy HTTP/HLS:** qualquer substituição deve manter bind em loopback, anti-SSRF com validação DNS e redirecionamentos, bloqueio de IPs privados/reservados, cabeçalhos allowlisted, sessões expirantes e tokens isolados por stream/episódio. DASH continua fora do escopo.
4. **Kodi:** continua como exceção explícita e isolada para destinos locais informados pelo usuário.
5. **Players desktop:** libmpv no Windows e Video.js/WebView no Linux/macOS continuam até haver integração Compose/nativa validada.
6. **Telemetria:** eventos allowlisted, consentimento, deduplicação e ausência de URLs, tokens, nomes de arquivos e dados pessoais devem permanecer equivalentes.
7. **Persistência:** local-first; nenhuma sincronização em nuvem será introduzida como efeito colateral.

## Sequência de migração

### Fase 0 — Fundação e contratos

- Inventariar APIs Tauri, comandos, eventos, modelos e dependências entre frontend e backend.
- Definir contratos independentes de UI para catálogo, metadados, streams, biblioteca, progresso, addons, player, torrent e telemetria.
- Estabelecer testes de contrato e métricas de referência de tamanho, inicialização, RAM, I/O e latência.
- Não duplicar regras de negócio em Kotlin e Rust sem uma estratégia explícita de compatibilidade.

### Fase 1 — Android/Google TV Compose

- Criar a aplicação/shell Compose Android e migrar a navegação, home, catálogos, detalhes, busca, biblioteca e configurações em etapas.
- Preservar Media3/ExoPlayer e os contratos atuais do player durante a migração.
- Implementar navegação D-pad, foco restaurável, Back, acessibilidade e layout 10-foot como requisitos de primeira classe.
- Executar o frontend antigo e o novo em caminhos de build separados durante a transição; não manter duas interfaces ativas na mesma sessão de produção.
- Só trocar o launcher principal após paridade funcional e testes em emulador e hardware.

### Fase 2 — Domínio compartilhado Kotlin

- Mover modelos e casos de uso para módulos KMP.
- Migrar primeiro operações sem dependência de streaming nativo: parsing/validação de manifests, modelos de catálogo, estado da biblioteca, preferências e regras de apresentação.
- Criar adaptadores temporários para o backend Rust via IPC/bridge, evitando que UI Compose conheça detalhes de Tauri.
- Comparar resultados Rust/Kotlin com testes de contrato antes de remover cada implementação antiga.

### Fase 3 — Rede, persistência e telemetria

- Migrar clientes HTTP, cache e persistência para Kotlin apenas após equivalência de limites, timeouts, cancelamento e proteção SSRF.
- Preservar armazenamento local e migrações idempotentes.
- Manter telemetria opt-in/consentida e schemas allowlisted.

### Fase 4 — Torrent e proxy

- Fazer benchmark de motores Kotlin/JVM/Android e alternativas nativas antes de escolher substituto para librqbit.
- Validar RAM, CPU, I/O, peers, janela de requests, buffering, Range, seek repetido, seleção de episódios e encerramento de sessões em TV Boxes de entrada.
- Substituir o proxy somente com suíte anti-SSRF, HLS, Range, redirecionamento e token isolation equivalente.
- Se nenhuma alternativa atender aos limites, manter Rust nesses componentes é preferível a uma regressão de produto.

### Fase 5 — Desktop e remoção do Tauri

- Avaliar Compose Multiplatform Desktop para Windows, Linux e macOS.
- Preservar libmpv/FFmpeg no Windows e o player adequado nas demais plataformas por adaptadores nativos.
- Migrar integração Kodi, atalhos, diálogos, atualizador e empacotamento.
- Remover Tauri/Wry e Rust apenas quando todas as plataformas e fluxos tiverem paridade, testes e rollback.

## Critérios obrigatórios para concluir cada migração

- Testes unitários e de contrato para comportamento antigo e novo.
- CI para Android e desktop aplicável; sem warnings no Clippy enquanto Rust existir.
- Testes de segurança para SSRF, DNS rebinding, redirecionamentos, tokens e dados sensíveis.
- Testes de reprodução HTTP progressiva, HLS, Range, legendas, áudio, seleção de episódios e encerramento.
- Testes D-pad/Back em Google TV e acessibilidade.
- Medição comparativa de RAM, CPU, I/O, tempo de inicialização e latência em hardware de referência.
- Plano de rollback por feature flag/build variant; nenhuma remoção de legado no mesmo PR que introduz a substituição.

## Consequências

A migração será mais longa do que uma reescrita integral, mas permite entregar melhorias incrementais, preservar releases funcionais e medir regressões. Kotlin/Compose passa a ser o destino arquitetural; Rust e JavaScript deixam de ser a escolha padrão para novos módulos, mas permanecem onde ainda oferecem menor risco ou melhor desempenho.
