# Plano de migração Kotlin + Jetpack Compose

Este plano acompanha o ADR-0001 e deve ser atualizado a cada etapa concluída. A meta é reduzir progressivamente Rust e JavaScript, não criar uma reescrita paralela sem integração.

## Estado inicial confirmado

- UI principal: `web/`, HTML/CSS/Vanilla JS.
- Runtime multiplataforma: Tauri 2 / Wry.
- Android player: Kotlin + AndroidX Media3/ExoPlayer no plugin `tauri-plugin-exoplayer`.
- Android updater: Kotlin no plugin `tauri-plugin-android-updater`.
- Backend: Rust em `src-tauri/src/`.
- Torrent: librqbit.
- Proxy: Rust/Axum, HTTP progressivo + HLS; sem DASH.
- Desktop: libmpv/FFmpeg no Windows e Video.js/WebView no Linux/macOS (build padrão).

## Ordem de execução

| Etapa | Entrega | Estado |
|---|---|---|
| 0 | ADR, inventário de contratos, baseline de testes e métricas | Em andamento |
| 1A | Shell Compose Android isolado, sem alterar launcher de produção | Concluída (Activity privada no plugin ExoPlayer; launcher Tauri preservado) |
| 1B | Navegação Compose, D-pad, Back e foco restaurável | Parcial (Home, menu lateral, D-pad e restauração de foco; ampliar cobertura por tela) |
| 1C | Home, catálogos, busca e detalhes em Compose | Parcial (Home/catálogos e detalhes em prévia somente para leitura; busca ainda pendente) |
| 1D | Biblioteca, addons, configurações e estados vazios/erro | Pendente |
| 2A | Módulos KMP de modelos e contratos | Pendente |
| 2B | Casos de uso de catálogo, addons e biblioteca | Pendente |
| 2C | Adaptador IPC temporário para o backend Rust | Pendente |
| 3 | HTTP, persistência, cache e telemetria Kotlin | Pendente |
| 4 | Benchmark e possível substituição de torrent/proxy | Pendente |
| 5 | Compose Multiplatform Desktop e remoção progressiva do Tauri | Pendente |

## Estado da prévia nativa

A primeira shell Compose já existe no plugin Android do ExoPlayer:
- `CineHubComposeShellActivity` é uma Activity privada e experimental; não substitui o launcher Tauri.
- A Home recebe um snapshot JSON limitado dos catálogos já carregados pelo backend Rust.
- A tela de detalhes recebe metadados e episódios já resolvidos pelo fluxo atual.
- A seleção retorna um resultado ao frontend, que continua responsável pela navegação e pelas operações de produção.
- O player Media3/ExoPlayer, a rede, os addons, a biblioteca persistente e o backend Rust não são duplicados na prévia.

Esta entrega melhora a Home com navegação lateral, seções de Filmes/Séries/Animes, estados demonstrativos para Biblioteca/Configurações e navegação D-pad entre menu e conteúdo. Biblioteca e Configurações continuam explicitamente demonstrativas; não leem nem alteram estado de produção.

A shell experimental não deve acessar diretamente APIs Rust, Tauri ou arquivos de armazenamento. A integração passa pelos comandos do plugin e snapshots limitados, permitindo validar Compose antes de migrar telas reais.

## Portões de segurança e desempenho

Nenhuma etapa pode:
- relaxar anti-SSRF, filtros DNS, bloqueio de IP privado ou validação de redirecionamento;
- compartilhar tokens entre streams ou episódios;
- introduzir armazenamento remoto/sincronização;
- ativar DASH;
- elevar limites de peers, requests, buffers ou concorrência sem benchmark;
- remover Media3, librqbit, proxy, libmpv ou Video.js sem substituto validado;
- trocar o launcher padrão antes de teste de regressão e rollback.

## Baseline que deve ser coletada antes de substituir engines

- APK por ABI e tamanho instalado.
- Cold start e tempo até primeira tela interativa.
- RAM PSS em idle, catálogo, player e torrent.
- CPU e I/O durante torrent com limites atuais.
- Tempo até primeiro frame em HTTP e HLS.
- Seek repetido, Range e troca de episódio.
- Teste em Android TV de entrada e emulador Google TV.
