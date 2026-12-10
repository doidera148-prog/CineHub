# Plano de migração Kotlin + Jetpack Compose

Este plano acompanha o ADR-0001 e a Epic [#316 — paridade funcional com dx.bi](https://github.com/doidera148-prog/CineHub/issues/316). A meta é reduzir progressivamente Rust e JavaScript sem criar uma reescrita paralela, preservando a arquitetura híbrida até cada substituição passar por testes de equivalência.

## Estado atual confirmado

- UI/runtime multiplataforma: Tauri 2 / Wry, frontend `web/` em HTML/CSS/Vanilla JS.
- Backend: Rust em `src-tauri/src/`; addons Stremio, persistência, proxy HTTP/HLS, librqbit e Kodi permanecem no backend.
- Android player: Kotlin + AndroidX Media3/ExoPlayer no plugin `tauri-plugin-exoplayer`.
- Android updater: Kotlin no plugin `tauri-plugin-android-updater`.
- Torrent: librqbit.
- Proxy: Rust/Axum, HTTP progressivo + HLS; DASH fora do escopo.
- Desktop: libmpv/FFmpeg no Windows e Video.js/WebView no Linux/macOS (build padrão).
- PR #299 foi incorporada: consolidou a fundação Compose e a separação de experiências mobile/TV.
- PR #311 foi incorporada: concluiu a etapa da Home mobile Material 3, sem alterar a experiência TV.
- PR #313 está aberta/em draft: integra a Biblioteca à sessão Compose persistente. Foram corrigidos os bloqueios conhecidos de KtLint e shfmt; a nova CI está em execução. Ainda exige jornadas completas, JUnit e MP4s válidos de mobile e Google TV antes de aprovação visual.
- PR #305 foi encerrada como supersedida pela #311; não reaproveitar sua branch antiga.
- PR #307 foi encerrada por divergência; o incremento de progresso do atualizador foi reaplicado em branch limpa na #319.
- PR #308 foi incorporada à `main` após CI completo verde, atualizando `softprops/action-gh-release` para v3.0.5.
- PR #310 atualiza Playwright para 1.65.2; testes web e lint passaram na execução anterior, mas Android falhou por KtLint/KVM. Revalidar após a correção compartilhada #321, sem atribuir essas falhas ao Playwright.
- PR #317 atualiza este roadmap e deve permanecer alinhada ao estado real das PRs.
- PR #318 adiciona somente a primeira etapa de métricas locais de frames descartados no Media3. A formatação KtLint compartilhada foi corrigida; ainda não é diagnóstico unificado nem paridade com desktop/mpv.
- PR #319 adiciona progresso do download do APK no atualizador Android. As correções KtLint compartilhadas foram aplicadas e o workflow temporário removido; aguarda nova CI e validação de UX em dispositivo.
- PR #321 corrige KtLint em fontes Compose/ExoPlayer e androidTest, além de ajustar permissões KVM antes dos emuladores. A CI completa está em execução; não considerar a base estabilizada até Android e toda a matriz ficarem verdes.

## Estado das etapas Compose

| Etapa | Entrega                                                      | Estado confirmado                                                   |
| ----- | ------------------------------------------------------------ | ------------------------------------------------------------------- |
| 0     | ADR e direção arquitetural                                   | Concluída como decisão; baseline de métricas ainda incompleto       |
| 1A    | Fundação/shell Compose Android e separação mobile/TV         | Incorporada em #299; validar jornada integral                       |
| 1B    | Navegação, D-pad, Back, foco e restauração                   | Parcial; requer regressão em hardware/emuladores e vídeos completos |
| 1C    | Home, catálogos, busca e detalhes                            | Home mobile incorporada em #311; paridade completa ainda pendente   |
| 1D    | Biblioteca, addons, configurações e estados                  | Biblioteca em integração na #313; não concluída                     |
| 2A    | Módulos KMP de modelos e contratos                           | Não iniciada/sem evidência confirmada                               |
| 2B    | Casos de uso compartilhados                                  | Não iniciada/sem evidência confirmada                               |
| 2C    | Adaptador IPC formal para backend Rust                       | Não iniciada/sem evidência confirmada                               |
| 3     | HTTP, persistência, cache e telemetria Kotlin                | Não iniciada; manter implementações atuais                          |
| 4     | Benchmark e eventual substituição de torrent/proxy           | Não iniciada; nenhuma substituição autorizada por este roadmap      |
| 5     | Compose Multiplatform Desktop e remoção progressiva do Tauri | Futuro, condicionado à estabilidade Android                         |

## Paridade funcional com dx.bi

A referência é https://github.com/notdxbi/dxbi-stremio. O objetivo é implementar no CineHub os recursos úteis, com código e UX próprios, sem importar o monólito do plugin nem reproduzir serviços ou mecanismos de rede que contrariem o modelo de segurança do CineHub.

### Matriz de funcionalidades

| Área                     | Direção no CineHub                                                                                   | Prioridade |
| ------------------------ | ---------------------------------------------------------------------------------------------------- | ---------- |
| Home cinematográfica     | Hero com dados reais, fileiras configuráveis, Continue Watching, recomendações e personalização      | Alta       |
| Biblioteca               | Listas, grupos, ordenação, filtros, histórico e estado consistente entre interfaces                  | Alta       |
| Perfis locais            | Múltiplos espectadores, estado isolado, perfil infantil, classificação etária, PIN e títulos ocultos | Alta       |
| Descoberta               | Elenco, avaliações, reviews, trailers e metadados enriquecidos, com carregamento sob demanda         | Média      |
| Streams/Quick Play       | Filtros por qualidade/idioma/HDR/fonte, escolha lembrada e fallback controlado                       | Alta       |
| Player                   | Stats técnicos, buffer, dropped frames, bitrate declarado, codecs, HDR, seek preview e Up Next       | Alta       |
| Áudio/legendas           | Sync, dual subtitles e painel picture/sound quando o backend suportar, sem controles fictícios       | Média      |
| Skip/episódios           | Intro, recap, créditos e próximo episódio somente quando houver metadados confiáveis                 | Alta       |
| Android/Google TV        | D-pad/foco restaurável, overlays TV, modo Lite e otimização para pouca RAM                           | Alta       |
| Android mobile           | Gestos, orientação, PiP, MediaSession e controles de mídia                                           | Média      |
| Casting/players externos | Chromecast e seleção explícita de player externo, com tratamento de falhas                           | Média      |
| Downloads offline        | Fila limitada, pausa/retomada, espaço, persistência e política separada para HTTP e torrent          | Média      |
| Watch party              | Sincronização opcional, salas, reconexão e modelo de ameaça antes de ativar                          | Baixa      |
| Diagnóstico              | Relatórios sanitizados, correlação por etapa e detecção de anomalias                                 | Alta       |
| Integrações              | Discord Rich Presence, trailers e fontes externas opcionais                                          | Baixa      |
| Onboarding/atualização   | Consentimento claro, importação e atualização verificável                                            | Média      |

A matriz não declara ausência de recursos existentes: cada item precisa de inventário no código e testes antes de ser marcado como pronto. Evitar duplicar funcionalidades já presentes em Rust, JavaScript ou Kotlin.

## Ordem de execução recomendada

1. **Estabilização da base Compose:** validar #313 com jornadas completas mobile/Google TV; manter dependências pequenas e independentes, sem empilhar mudanças não relacionadas.
2. **Baseline e contratos:** inventariar comandos/eventos Tauri, modelos e persistência; registrar cold start, RAM PSS, CPU/I/O e tempo até primeiro frame.
3. **Home/descoberta:** completar hero, fileiras configuráveis, Continue Watching e recomendações sem duplicar chamadas de catálogo.
4. **Biblioteca/perfis:** consolidar modelo local versionado, migração idempotente, isolamento por perfil e controles parentais.
5. **Player/streams:** evoluir #318 de contador Media3 para contrato parcial versionado e adapters Media3/mpv; publicar UI local no máximo 1 Hz, sem aumentar polling de 200 ms nem enviar métricas à telemetria remota. Depois, integrar filtros de streams, seleção lembrada, legendas, skip e Up Next.
6. **Mobile/TV:** completar paridade de interação por classe de dispositivo; manter Compose for TV na TV e Material 3 no mobile.
7. **Downloads offline:** implementar fila com limites de concorrência, armazenamento e recuperação após encerramento.
8. **Diagnóstico e integrações:** relatórios sanitizados e integrações externas estritamente opcionais.
9. **Watch party/sincronização:** somente após modelo de ameaça, consentimento explícito e definição de serviço; nunca tornar conta ou nuvem obrigatórias.
10. **Estabilização:** jornadas completas, gravações, benchmarks em hardware real e regressão multiplataforma.

## Regras de arquitetura e segurança

- Rust continua proprietário de addons, persistência, proxy, librqbit, Kodi e políticas de rede até cada fluxo ter substituição validada.
- Android/Google TV mantém Media3/ExoPlayer; Windows mantém libmpv; Linux/macOS mantêm o caminho atual.
- Frontend web permanece Vanilla JS. Compose migra progressivamente conforme ADR-0001.
- Local-first por padrão; sem conta ou sincronização remota obrigatória.
- Proxy permanece em loopback, com anti-SSRF, validação de DNS/redirecionamentos, bloqueio de IPs privados/reservados, headers allowlisted, sessões expirantes e tokens isolados por stream/episódio. Exceção Kodi continua isolada.
- DASH permanece fora do escopo.
- Não elevar peers, concorrência, buffers, pré-carregamento ou cache sem medições em TV Box de entrada.
- Rede, telemetria, sincronização e integrações externas devem ser opt-in, documentadas e revogáveis.
- Relatórios nunca devem incluir URLs completas, tokens, cookies, nomes de arquivos ou identificadores pessoais.
- Verificar licença e NOTICE de cada componente externo. Não reutilizar nome, marca ou logo dx.bi.

## Critérios obrigatórios por PR

- Testes unitários, contratos e integração; Clippy `-D warnings`, cargo-deny, lint JS/Kotlin e CI verde.
- Testar Android mobile e Google TV separadamente.
- Para alterações visuais, exigir gravações MP4 completas e válidas das jornadas mobile e Google TV, análise temporal integral (não apenas screenshots), checkpoints, logs e regressão visual. Sem gravação válida, revisão visual permanece bloqueada.
- Medir cold start, RAM PSS, CPU/I/O, tempo até primeiro frame, seeks e retomada em dispositivo de entrada.
- Não mesclar mudanças de persistência sem migração idempotente, fallback e plano de rollback.

## Baseline a coletar antes de substituir engines

- APK por ABI e tamanho instalado.
- Cold start e tempo até primeira tela interativa.
- RAM PSS em idle, catálogo, player e torrent.
- CPU e I/O durante torrent com limites atuais.
- Tempo até primeiro frame em HTTP e HLS.
- Seek repetido, Range, troca de episódio e encerramento de sessão.
- Testes em Android TV de entrada e emulador Google TV.
