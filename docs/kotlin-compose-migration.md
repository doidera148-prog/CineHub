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
| 1A | Shell Compose Android isolado, sem alterar launcher de produção | Pendente |
| 1B | Navegação Compose, D-pad, Back e foco restaurável | Pendente |
| 1C | Home, catálogos, busca e detalhes em Compose | Pendente |
| 1D | Biblioteca, addons, configurações e estados vazios/erro | Pendente |
| 2A | Módulos KMP de modelos e contratos | Pendente |
| 2B | Casos de uso de catálogo, addons e biblioteca | Pendente |
| 2C | Adaptador IPC temporário para o backend Rust | Pendente |
| 3 | HTTP, persistência, cache e telemetria Kotlin | Pendente |
| 4 | Benchmark e possível substituição de torrent/proxy | Pendente |
| 5 | Compose Multiplatform Desktop e remoção progressiva do Tauri | Pendente |

## Primeiro incremento de código

A próxima PR de implementação deve introduzir um módulo Android Compose experimental e independente, com:
- Activity/shell de demonstração sem substituir a Activity Tauri atual;
- dependências Compose alinhadas ao catálogo de versões do projeto;
- tema CineHub e componentes de navegação/foco para TV;
- testes JVM para políticas puras de foco e navegação;
- teste de compilação Android no CI;
- nenhuma dependência nova de torrent, proxy ou rede na UI.

A shell experimental não deve acessar diretamente APIs Rust, Tauri ou arquivos de armazenamento. A integração será feita por interfaces Kotlin injetadas, inicialmente com adaptadores fake em testes. Isso permite validar Compose e DPAD antes de migrar telas reais.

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
