# Plano de Layout Adaptativo — Google TV / Jetpack Compose

**PR:** [#365 — Fundação Compose + Home](https://github.com/doidera148-prog/CineHub/pull/365)  
**Branch:** `fix/android-compose-shell-hide-webview`  
**Estado:** especificação e checklist de implementação; nenhum item abaixo é considerado concluído apenas pela documentação.  
**Auditoria das fontes:** 22/12/2026. As páginas oficiais podem evoluir; conferir a versão atual antes de alterar APIs/dependências.

## 1. Objetivo

Eliminar clipping, sobreposição e perda de conteúdo na Home Google TV por meio de layout baseado nas restrições reais do Compose. O sistema deve adaptar Billboard, categorias, cabeçalhos, cards e listas à área efetivamente disponível, mantendo legibilidade a distância, D-pad, foco, rolagem, margens de segurança e consumo compatível com TV Boxes de entrada.

Esta especificação aplica-se à Home Google TV da PR #365. Ela não autoriza migração de framework, alteração dos contratos Rust/Tauri ou mudança de arquitetura dos players.

## 2. O que as diretrizes oficiais significam para TVs

### 2.1 Canvas e densidade: não detectar 720p/1080p/4K para redimensionar tudo

O guia de TV recomenda projetar no canvas MDPI de **960 × 540 px**, usando `dp` e recursos gráficos de referência 1080p. O sistema Android pode escalar os recursos para 720p. O guia também fornece densidades típicas de painel: 720p/tvdpi, 1080p/xhdpi e 4K/xxxhdpi.

**Decisão para o CineHub:** não implementar ramificações por resolução física, marca, modelo ou nome de TV. Usar as dimensões `dp` realmente entregues pelo Android/Compose e as restrições locais de cada região. Resoluções e densidades diferentes continuam na matriz de validação para detectar variações reais de fabricante, escala e recursos.

A referência de 960 × 540 é um canvas de design MDPI, não uma garantia de que qualquer janela, modo de exibição ou dispositivo sempre entregará exatamente esse tamanho lógico.

### 2.1.1 Matriz física, density e área de UI do AVD

O AOSP Android TV não usa um teto universal de 1920 px. O commit de 26/06/2024 configurou `config_maxUiWidth` por bucket de densidade: **tvdpi = 1280 px, xhdpi = 1920 px e xxxhdpi = 3840 px**. A altura e a density são escaladas para manter a proporção. O SDK overlay do Android, por outro lado, declara `config_maxUiWidth=0` para não restringir a resolução nativa do display. Portanto, a regra correta é consultar o recurso efetivo da imagem em execução; não inferir o limite apenas pela resolução ou fixar 1920 para todas as TVs.

**Decisão para o CineHub:** configurar o AVD com framebuffer físico 3840 × 2160 e validar três perfis de saída da UI:

- **720p/tvdpi:** UI 1280 × 720 @213 dpi, aproximadamente 962 × 541 dp.
- **1080p/xhdpi:** UI 1920 × 1080 @320 dpi, 960 × 540 dp.
- **4K físico/xxxhdpi:** restaurar o tamanho nativo com `wm size reset`, aplicar 640 dpi e exigir UI 3840 × 2160, 960 × 540 dp.

O gate lê `android:integer/config_maxUiWidth` usando `cmd overlay lookup --verbose` depois de aplicar a density do perfil. A CI usa o AVD **Google TV API 36 x86_64** (Android 16, imagem estável rev. 4; Emulator ≥35.2.10), pacote `system-images;android-36;google-tv;x86_64`, para validar o overlay atual por density. A tentativa com API 35/x86_64 foi rejeitada pelo SDK Manager (`Failed to find package`); a imagem Google TV API 34/x86 anteriormente testada retornou `config_maxUiWidth=1920` mesmo em `xxxhdpi`, então não serve como baseline 4K. Para tvdpi, xhdpi e xxxhdpi aceita o valor correspondente (1280, 1920 ou 3840) ou `0`, que significa que o SDK overlay não impõe limite. Qualquer outro valor falha com o dump do recurso para diagnóstico.

Em 4K, o gate verifica separadamente:

1. `wm size` informa framebuffer físico 3840 × 2160.
2. `wm density` mantém a densidade física base de 320 e o override efetivo de 640 dpi.
3. Se `wm size` reportar override, ele deve ser 3840 × 2160; um override 1920 × 1080 não pode ser aceito como 4K.
4. `dumpsys activity` da `CineHubComposeShellActivity` informa `cur=3840x2160` e `app=3840x2160`.
5. A área lógica é 960 × 540 dp e o PNG mede exatamente 3840 × 2160.

| Perfil      | Framebuffer físico do AVD | UI / PNG esperado | Density UI | Limite AOSP por density |   Área lógica |
| ----------- | ------------------------: | ----------------: | ---------: | ----------------------: | ------------: |
| 720p/tvdpi  |               3840 × 2160 |        1280 × 720 |    213 dpi |            1280 px ou 0 | ~962 × 541 dp |
| 1080p/xhdpi |               3840 × 2160 |       1920 × 1080 |    320 dpi |            1920 px ou 0 |  960 × 540 dp |
| 4K/xxxhdpi  |               3840 × 2160 |       3840 × 2160 |    640 dpi |            3840 px ou 0 |  960 × 540 dp |

**Limite explícito:** a captura de UI 4K valida o layout Compose e a resolução de superfície da aplicação no AVD. Não valida por si só reprodução de vídeo 4K, HDR, HDCP, superfícies Media3/ExoPlayer compostas por hardware ou desempenho de uma GPU física. Para esses requisitos são necessários testes dedicados de reprodução/surface e, quando pertinente, hardware real. A AVD com SwiftShader continua sendo renderização gráfica por software.

**Fontes AOSP/Google:**

- [Configurar config_maxUiWidth por density — AOSP Android TV (26/06/2024)](https://android.googlesource.com/device/google/atv/%2B/6b0eaafdbe7456087a97555726341efab3e2d1cc) — tvdpi 1280, xhdpi 1920 e xxxhdpi 3840; inclui teste em TVs 2K e 4K.
- [SDK overlay do Android TV](https://android.googlesource.com/device/google/atv/%2B/933f694/sdk_overlay/frameworks/base/core/res/res/values/config.xml) — define `config_maxUiWidth=0` para não limitar a resolução nativa.
- [cmd overlay lookup — AOSP](https://android.googlesource.com/platform/frameworks/base/%2B/4ea02d10de97) — consulta o valor do recurso usando a configuração e overlays efetivos.
- [Create and manage virtual devices — Android Developers](https://developer.android.com/studio/run/managing-avds) — resolução do display simulado e precedência das configurações do AVD.

### 2.2 Overscan, margens e fundo

O guia oficial descreve uma margem segura de aproximadamente 5% (48 dp nas laterais e 27 dp em cima/baixo no canvas 960 × 540) e também apresenta valores arredondados de 58 dp laterais e 28 dp verticais para seu grid. A maioria das TVs modernas não tem overscan, mas elementos essenciais devem continuar afastados das bordas. Fundos e elementos decorativos podem preencher a tela inteira e não devem ser recortados pela margem segura.

**Decisão para o CineHub:** revisar as margens existentes sem somar duas vezes padding de overscan e WindowInsets. Preservar fundo full-bleed; manter textos, foco, ações e controles dentro da área segura. Documentar qual valor foi aplicado e por quê.

### 2.3 Navegação de TV e distância de visualização

TV é uma interface de 10 pés: textos e controles precisam ser legíveis à distância. O D-pad deve ter percurso previsível em quatro direções; nenhuma ação essencial pode depender de toque ou swipe. O foco deve possuir indicação visual clara, com estados default/focused/pressed distintos.

**Decisão para o CineHub:** manter Compose for TV, controles acionáveis por D-pad/OK/Back, hierarquia visual de conteúdo e foco visível. Adaptação de tamanho nunca pode esconder controles focáveis nem criar saltos de foco.

### 2.4 Orçamento de conteúdo do Billboard compacto

O guia de tipografia do Android TV define `labelLarge` como o papel tipográfico para texto de botões. Portanto, o CTA “Ver detalhes” não deve ser rebaixado para uma legenda para caber em um Billboard baixo. O espaço deve ser recuperado primeiro dos elementos secundários.

**Implementação na PR #365 (regra local por altura disponível):**

- Quando `heroHeightDp < 140`, omitir o selo secundário “DESTAQUE”.
- Usar `headlineSmall` para o título de destaque e `bodyMedium` para os metadados; manter o CTA em `labelLarge`. O papel `headline` é o recomendado para títulos de carrosséis em destaque; `title` é mais adequado para cards e listas.
- Reduzir apenas o espaçamento interno e o padding vertical do texto. Manter título/metadados em uma linha com ellipsis quando necessário.
- Não ocultar o CTA, não diminuir sua tipografia e não alterar o dimensionamento por resolução física, fabricante ou modelo.
- Manter o fundo/arte do Billboard em full-bleed; somente a cópia e os controles essenciais precisam permanecer totalmente dentro dos limites do componente e da área segura.

**Regressões cobertas pelos testes adicionados:**

- Em 720p, medir os limites superior/inferior do nó “Ver detalhes” e exigir que estejam dentro dos limites do Billboard; a primeira fileira e seus textos continuam visíveis.
- No card focado, inspecionar os nós reais de gênero e nota IMDb e exigir que seus limites permaneçam dentro do pôster; ao mover o foco, a prévia anterior deve desaparecer e a nova deve aparecer.
- Esses testes verificam bounds/semantics. O aceite visual ainda exige screenshot/vídeo de produção no SHA final; bounds verdes não substituem inspeção de imagem.

**Fonte de tipografia:** [Typography — Android TV Design](https://developer.android.com/design/ui/tv/guides/styles/typography) (botões usam `labelLarge`; títulos, body e labels têm papéis distintos).  
**Fonte de layout:** [Layouts — Android TV Design](https://developer.android.com/design/ui/tv/guides/styles/layouts) (canvas 960 × 540 MDPI, área segura/overscan e conteúdo essencial visível).

## 3. APIs e recursos Google/Android aplicáveis

| Recurso                                             | Uso correto                                                                                                 | Decisão                                                                                               |
| --------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------- |
| `dp` / `sp` e densidade Android                     | Escalonamento lógico de dimensões e textos entre densidades.                                                | Obrigatório; sem pixels físicos hardcoded.                                                            |
| `BoxWithConstraints`                                | Adaptar a composição às constraints que o pai realmente concede.                                            | Mecanismo principal para dimensionamento local da Home.                                               |
| `Layout` / medição Compose                          | Medir e posicionar filhos quando uma distribuição dinâmica exigir orçamento explícito.                      | Usar somente se `Row`/`Column`/`weight` e constraints locais não forem suficientes.                   |
| `WindowInsets` (`safeDrawing`, `safeContent`)       | Evitar que conteúdo importante fique sob UI do sistema/áreas inseguras.                                     | Considerar os insets efetivos da Activity; não confundir com overscan da TV.                          |
| `WindowSizeClass` / `currentWindowAdaptiveInfoV2()` | Decisões estruturais sobre tamanho da janela (por exemplo, layouts multi-pane ou janelas redimensionáveis). | Complementar e opcional; não usar para diferenciar 720p, 1080p e 4K em tela cheia de TV.              |
| Foundation `LazyRow` / `LazyColumn`                 | Catálogos grandes, composição sob demanda e scroll orientado por foco a partir do Foundation 1.7.0.         | Manter; já são usados no CineHub.                                                                     |
| `BringIntoViewSpec` / `LocalBringIntoViewSpec`      | Ajustar pivot/posição do item focado quando o design exige isso.                                            | Manter a implementação atual, que segue o padrão oficial de pivot de 30%, salvo regressão comprovada. |
| `focusRestorer()`, `focusGroup()`, `FocusRequester` | Agrupar destinos, restaurar foco e controlar transições D-pad.                                              | Manter e ampliar testes, sem criar outro motor de foco.                                               |
| Lazy keys / `contentType`                           | Preservar identidade e reutilizar composição apenas entre itens de estrutura compatível.                    | Auditar; não trocar IDs estáveis existentes por índices.                                              |
| Coil e carregamento de imagem limitado              | Decodificar imagens conforme o tamanho visível e evitar pressão de bitmap/heap.                             | Obrigatório; não decodificar arte 4K em tamanho integral para cards pequenos.                         |

### Por que `WindowAdaptiveInfoV2` não é o motor principal da Home TV

`currentWindowAdaptiveInfoV2()` retorna informações/classes da janela e suporta classes de largura L/XL. O guia de Adaptive Apps usa classes de janela para decisões que mudam quando a janela dobra, gira ou é redimensionada (incluindo multi-window). Já o guia de TV fornece um canvas de design 16:9 e dimensões em `dp`.

Em uma TV full-screen, a classe de janela pode permanecer a mesma em painéis com resoluções físicas diferentes. Portanto, ela não resolve o defeito atual de uma fileira que recebe altura insuficiente. Para esse problema, as constraints locais de Compose e a medição da área útil são mais diretas.

Não adicionar `androidx.compose.material3.adaptive` apenas para “detectar resolução”. Reavaliar essa dependência somente se CineHub passar a suportar janelas redimensionáveis ou se surgir uma necessidade real de rearranjo estrutural de panes.

## 4. Auditoria do código atual

Fontes lidas no HEAD `f13bb860c0be495c2f5832277550ff29c51eee09`:

- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/CineHubTvDisplayProfile.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/CineHubComposeShellActivity.kt`
- `src-tauri/plugins/tauri-plugin-exoplayer/android/build.gradle.kts`
- `CineHubTvDisplayAdapterTest.kt` e `CineHubComposeShellActivityTest.kt`.

### O que já existe e deve ser preservado

- `CineHubTvSessionScreen` já utiliza `BoxWithConstraints` e resolve um perfil a partir de dimensões em dp, sem identificar fabricante/modelo.
- A Home já usa `LazyColumn` aninhada com `LazyRow`, chaves estáveis e estados de rolagem.
- `FocusPositionedTvCatalogList` usa `BringIntoViewSpec` via `LocalBringIntoViewSpec`; o cálculo segue o exemplo oficial de pivot e já existe teste que percorre oito cards horizontalmente e entra na fileira seguinte verticalmente.
- Há `focusRestorer`, `focusGroup`, `FocusRequester` e rotas D-pad explícitas.
- O build declara Compose BOM `2024.12.01`, Compose UI test `1.7.6` e `androidx.tv:tv-material:1.0.1`. Confirmar a versão resolvida de `androidx.compose.foundation`/runtime no Gradle antes de qualquer decisão de migração; a documentação de listas de TV requer 1.7.0 ou superior.
- O módulo usa Coil; manter carregamento e cache limitados para a memória das TVs.

### Lacuna observada

O perfil global ainda usa percentuais e limites fixos para dimensões de componentes. Exemplos no HEAD auditado: Billboard calculado como fração da altura global; card calculado como `posterHeight + 72dp`; dimensões resolvidas antes de medir especificamente o espaço restante da coluna de conteúdo.

O screenshot real da Activity de produção em 1280 × 720 mostrou a primeira fileira no limite inferior, com título/metadados comprimidos ou cortados. O teste de navegação horizontal/vertical passou, mas visibilidade do título e do preview ainda falhou no SHA anterior `dacc3c5e`. O commit `f13bb86` reduziu o Billboard e ajustou o texto/asserções; ele é uma correção intermediária, não prova de que o orçamento de layout esteja resolvido.

**Hipótese arquitetural a validar:** o problema não é simplesmente a resolução do painel. A composição superior consome uma porção variável da altura disponível e a lista recebe somente o restante; a dimensão fixa de card/metadata não é conciliada com a altura real do viewport da Home.

## 5. Arquitetura de implementação aprovada

1. **Medir a região correta.** Obter constraints do conteúdo principal depois de considerar as dimensões da janela, insets realmente presentes e a margem segura aplicada uma única vez. Não inferir espaço útil da altura física do painel.
2. **Criar métricas locais da Home.** Separar dimensões de rail, topo, Billboard, categorias, estados e catálogos. O perfil global pode fornecer tokens/base, mas cada região deve receber constraints reais do pai.
3. **Calcular um orçamento vertical.** A composição deve reservar espaço para o primeiro catálogo (título da seção, pôster, título e metadados essenciais) e distribuir o espaço restante para o Billboard/elementos secundários. Em janelas baixas, reduzir gradualmente apenas o que for secundário; não cortar texto/controles essenciais e não permitir sobreposição.
4. **Dimensionar cards pelo conteúdo e proporção.** Largura conforme a região de catálogo; pôster mantém proporção apropriada ao tipo de conteúdo; altura de texto/metadados calculada por estilos/limites conhecidos, sem uma soma mágica global. Não reduzir a legibilidade para “fazer caber”.
5. **Usar scroll como comportamento, não como correção de clipping.** `LazyColumn`/`LazyRow` devem manter o item focado visível; o viewport ainda precisa ser medido e a primeira fileira inicial deve apresentar conteúdo útil. Não aceitar card parcialmente cortado como solução de scroll.
6. **Preservar eixo/foco.** Manter o pivot customizado documentado; provar que Down entra na fileira correta, Up retorna, Right/Left percorrem os cards, e foco/seleção sobrevivem a snapshot/recomposição.
7. **Tratar insets separadamente de overscan.** Observar os valores de WindowInsets do modo real da Activity TV. Aplicar `safeDrawing` somente para áreas de sistema que de fato ocupem a janela; não acrescentar esse padding sobre uma margem de overscan já aplicada.
8. **Proteger RAM/I/O.** Usar imagens dimensionadas para o destino, virtualização das listas, chaves estáveis, cancelamento de cargas fora de tela e ausência de players/decoders por card.

Não introduzir dependência Material 3 Adaptive para esta implementação. Não migrar para RecyclerView, View system, React ou uma nova biblioteca de navegação.

## 6. Checklist de implementação

### Fase A — baseline e contrato de medidas

- [ ] Revalidar CI e artefatos do commit de código que serve de base; registrar SHA, workflow, job, AVD e falhas conhecidas.
- [ ] Confirmar via Gradle a versão resolvida de Compose Foundation e Runtime; exigir >= 1.7.0 para o comportamento recomendado de foco/scroll em Lazy layouts.
- [ ] Capturar dimensões `screenWidthDp`, `screenHeightDp`, density, fontScale, constraints do root e constraints locais da coluna principal em log/diagnóstico de teste.
- [ ] Distinguir dimensão da janela, insets de sistema e margem de overscan; verificar se qualquer padding está sendo aplicado em duplicidade.
- [ ] Criar testes puros para as métricas de Home cobrindo constraints pequenas, de referência e grandes, incluindo valores extremos sem dimensões negativas.

### Fase B — orçamento adaptativo da Home

- [ ] Substituir percentuais/limites globais usados como substituto do espaço disponível por métricas específicas derivadas das constraints locais.
- [ ] Medir/considerar o espaço efetivamente ocupado por topo, Billboard, indicadores, categorias, status/retry e cabeçalho das seções.
- [ ] Garantir área mínima suficiente para a primeira fileira, título da seção, pôster e metadados essenciais dentro do viewport inicial.
- [ ] Adaptar o Billboard ao espaço residual disponível; preservar CTA, texto legível e foco. A compactação não pode depender do modelo do fabricante.
- [ ] Definir comportamento quando a altura é insuficiente: compactar elementos secundários em ordem explícita e permitir scroll natural do catálogo; nunca sobrepor/cortar elementos essenciais.
- [ ] Remover cálculos do tipo `posterHeight + constante global` quando a altura real exigida pelo conteúdo puder ser calculada a partir dos estilos e limites textuais.
- [ ] Validar mudança de constraints em runtime (recriação/configuration change/redimensionamento suportado), sem estado obsoleto ou reinicialização desnecessária.

### Fase C — cards, listas e foco

- [ ] Manter proporções intencionais por tipo de arte/card; validar o pôster vertical sem stretch/crop indevido e o Billboard horizontal.
- [ ] Garantir que título, subtítulo, gêneros e nota IMDb respeitem a largura real do card, com política de linhas/ellipsis explícita sem remover metadado essencial.
- [ ] Manter `LazyRow`/`LazyColumn`, keys estáveis, estados de lista e `BringIntoViewSpec` customizado apenas onde o pivot melhorar a navegação.
- [ ] Revisar se todas as listas heterogêneas precisam de `contentType`; não adicionar tipos artificiais quando uma lista é homogênea.
- [ ] Confirmar que o foco nunca fica fora dos limites de viewport horizontal/vertical e que previews expandidos não são cortados.
- [ ] Confirmar restauração do card/categoria após navegação, snapshots progressivos e recriação de Activity.

### Fase D — visual, densidade, legibilidade e memória

- [ ] Validar 720p/tvdpi (1280×720 @213 dpi), 1080p/xhdpi (1920×1080 @320 dpi) e framebuffer físico 4K com UI xxxhdpi 3840×2160 @640 dpi; registrar config_maxUiWidth, resolução física, área ativa, density e dp.
- [ ] Validar cenários com menos altura lógica disponível, sem fingir que mudança de resolução física equivale a uma janela menor.
- [ ] Validar fontScale padrão e ampliado (1.3 e 1.5 quando suportado pelo ambiente), títulos longos, subtítulos longos, falta de backdrop/logo e estados loading/empty/error/partial/offline/retry.
- [ ] Conferir margem segura, foco próximo às bordas, contraste, tamanhos de texto/controle e ausência de conteúdo importante sob UI do sistema.
- [ ] Verificar que recursos de imagem possuem qualidade apropriada à TV e que Coil decodifica bitmaps em dimensões compatíveis com o destino.
- [ ] Medir memória/graphics e jank de Home e rolagem em ambiente representativo de TV Box/AVD; não reter imagens offscreen nem instanciar player por card.

### Fase E — aceitação e evidências

- [ ] Instrumentação executa na Activity Compose de produção; separar explicitamente screenshots da Activity de produção e do host sintético de D-pad.
- [ ] Testes instrumentados verificam geometria/bounds de Billboard, primeira fileira, título, subtítulo, preview, foco e viewport em cada configuração suportada.
- [ ] Testes de navegação percorrem pelo menos oito cards horizontalmente, descem para fileira inferior e retornam; foco continua visível nos dois eixos.
- [ ] Inspecionar screenshots e vídeos reais de Home inicial, Billboard focado/compactado, card focado/expandido, listas inferiores, estado vazio, erro e retry.
- [ ] Artefatos visuais são inspecionados manualmente a cada novo commit/PR que altere a interface; CI geométrica verde não substitui revisão visual.
- [ ] Registrar evidências por SHA: resolução/density/fontScale, AVD, versão do app, workflow/job, JUnit, screenshot e trecho de vídeo.
- [ ] Não encerrar checklist por screenshot isolado, teste host sintético, teste skipped, job cancelado, evidência de SHA anterior ou alegação de “layout automático”.

## 7. Critérios de conclusão

A arquitetura adaptativa somente pode ser considerada concluída quando:

- A primeira fileira e os elementos essenciais aparecem inteiros dentro da área útil nas configurações testadas.
- Nenhum texto/controle importante é cortado, sobreposto ou inacessível.
- O Billboard cede espaço quando necessário, sem saltos bruscos e sem roubar foco.
- Navegação D-pad e scroll horizontal/vertical continuam previsíveis.
- A interface mantém proporções e legibilidade em densidades distintas e escalas de fonte ampliadas.
- Não existe regressão relevante de RAM, CPU, I/O, carregamento de imagem ou fluidez em TV Boxes de entrada.
- Todos os testes aplicáveis e a CI estão verdes no SHA final, e os screenshots/vídeos desse mesmo SHA foram inspecionados.

## 8. Fora do escopo / decisões para evitar regressões

- Não usar `WindowSizeClass` para descobrir se a TV é 720p, 1080p ou 4K.
- Não introduzir `currentWindowAdaptiveInfoV2()`/Material 3 Adaptive somente para corrigir a altura da Home TV.
- Não adicionar heurísticas por marca/modelo de televisão.
- Não aplicar margens de overscan e WindowInsets duas vezes; manter fundos em full-bleed.
- Não resolver clipping reduzindo fontes abaixo de tamanhos legíveis ou ocultando controles essenciais.
- Não multiplicar instâncias ExoPlayer, bitmaps ou snapshots para antecipar a UI.
- Não refazer o `BringIntoViewSpec` atual sem uma regressão que demonstre necessidade.

## 9. Referências oficiais Google / Android Developers

As páginas abaixo foram consultadas em 22/12/2026. São especificações e referências primárias para as decisões desta PR.

### Design e qualidade para Android TV

1. [Layouts — Android TV Design](https://developer.android.com/design/ui/tv/guides/styles/layouts) — canvas 960 × 540 MDPI, densidade, recursos 1080p, overscan, grid e padrões de layout.
2. [Build TV layouts](https://developer.android.com/training/tv/playback/compose/layouts) — orientação landscape, rail lateral, sizing relativo `dp`/`sp`, overscan, legibilidade a 10 pés, densidade 720p/1080p/4K e memória de bitmaps.
3. [TV navigation](https://developer.android.com/training/tv/get-started/navigation) — princípios e teste de navegação D-pad.
4. [Navigation on TV](https://developer.android.com/design/ui/tv/guides/foundations/navigation-on-tv) — traversal espacial e comportamento de setas/seleção.
5. [Focus system — TV Design](https://developer.android.com/design/ui/tv/guides/styles/focus-system) — estados default/focused/pressed, foco único, grupos e indicadores visuais.
6. [Typography — TV Design](https://developer.android.com/design/ui/tv/guides/styles/typography) — tamanho, legibilidade e tipografia para visualização a distância.
7. [Cards — TV Design](https://developer.android.com/design/ui/tv/guides/components/cards) — anatomia, estados, proporções 16:9/1:1/2:3 e espaçamento.
8. [TV apps checklists](https://developer.android.com/training/tv/publishing/checklist) — lista de qualidade: layout, overscan, D-pad, controles, assets e experiência TV.
9. [Optimize memory usage — Android TV](https://developer.android.com/training/tv/playback/memory) — alvos/limites e prevenção de pressão de memória em TVs com pouca RAM.

### Compose, medidas, insets, foco e listas

10. [Compose layout basics](https://developer.android.com/develop/ui/compose/layouts/basics) — layouts responsivos e `BoxWithConstraints`.
11. [Constraints and modifier order](https://developer.android.com/develop/ui/compose/layouts/constraints-modifiers) — medição, constraints e efeito da ordem dos modifiers.
12. [About window insets](https://developer.android.com/develop/ui/compose/system/insets) e [Set up window insets](https://developer.android.com/develop/ui/compose/system/insets-ui) — `safeDrawing`, `safeContent`, edge-to-edge e proteção contra UI de sistema.
13. [Focus in Compose](https://developer.android.com/develop/ui/compose/touch-input/focus) — foco e travessia direcional.
14. [Focus groups](https://developer.android.com/develop/ui/compose/touch-input/focus/focus-group) — agrupamento e navegação entre regiões.
15. [Focus restoration](https://developer.android.com/develop/ui/compose/touch-input/focus/focus-restoration) — restauração em contêineres roláveis e limite entre runtime focus e state restoration.
16. [Scrollable layouts for TV](https://developer.android.com/training/tv/playback/compose/lists) — Lazy layouts Foundation 1.7+, rolagem orientada por foco, `BringIntoViewSpec` e migração de TV Foundation.
17. [Lazy lists and grids](https://developer.android.com/develop/ui/compose/lists) — virtualização, chaves, contentType e medição de desempenho.
18. [Compose performance best practices](https://developer.android.com/develop/ui/compose/performance/bestpractices) — chaves estáveis, contentType, recomposição e reutilização de slots.

### APIs adaptativas e tamanho de janela

19. [Get started with adaptive apps](https://developer.android.com/develop/adaptive-apps/guides/get-started-with-adaptive-apps) — uso de window size classes, layouts adaptativos, entradas e testes multi-form-factor.
20. [Use window size classes](https://developer.android.com/develop/adaptive-apps/guides/use-window-size-classes) — adaptação quando a janela dobra, gira ou muda de tamanho.
21. [WindowAdaptiveInfo](https://developer.android.com/reference/kotlin/androidx/compose/material3/adaptive/WindowAdaptiveInfo) — dados que orientam decisões de adaptação.
22. [currentWindowAdaptiveInfoV2](https://developer.android.com/reference/kotlin/androidx/compose/material3/adaptive/currentWindowAdaptiveInfoV2.composable) — API V2, substituta de `currentWindowAdaptiveInfo`, com classes L/XL por padrão; disponível no artefato `androidx.compose.material3.adaptive:adaptive` a partir de 1.3.0.
23. [WindowSizeClass](https://developer.android.com/reference/kotlin/androidx/compose/material3/windowsizeclass/WindowSizeClass) — classes de largura/altura da janela e breakpoints.
24. [Featured carousels — TV Design](https://developer.android.com/design/ui/tv/guides/components/featured-carousel) — anatomia do bloco de conteúdo (headline, detalhes e ação), scrim e hierarquia do destaque.
25. [Create and manage virtual devices — Android Developers](https://developer.android.com/studio/run/managing-avds) — resolução total em pixels do display simulado, hardware profiles e precedência das configurações do AVD.

## 10. Histórico de implementação

| SHA        | Alteração                                                                                                                                                                                                                                        | Build / job                                                                                                                         | Evidência visual                                                                                                                 | Estado                                                                                                                                        |
| ---------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ----------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------- |
| `dacc3c5e` | Pivot D-pad e teste de dois eixos; detectado clipping de título/preview em 720p.                                                                                                                                                                 | Build `51060660791`, job Android `157655901837`.                                                                                    | Screenshot real de produção e JUnit inspecionados; duas falhas de visibilidade no Android.                                       | Baseline com falha conhecida.                                                                                                                 |
| `f13bb86`  | Billboard 18%, preview limitado à largura, bounds de título/subtítulo no teste.                                                                                                                                                                  | Build `51093177049`, job Android `157768387093` (estado a reconsultar para aceite).                                                 | Artefato visual ainda não usado como aceite deste plano no momento da criação.                                                   | Correção intermediária; arquitetura adaptativa pendente.                                                                                      |
| `0273fa3`  | Compacta o Billboard baixo, mantém CTA e adiciona bounds do CTA + preview por texto/bounds do pôster.                                                                                                                                            | Build `51111203011` cancelado após commit seguinte.                                                                                 | Sem novo artefato; alteração ainda não aceita visualmente.                                                                       | Implementação aguardando CI/artefatos.                                                                                                        |
| `f009ef8`  | Mantém CTA em `labelLarge`, conforme a escala tipográfica para botões do Android TV.                                                                                                                                                             | Build `51111474540`: falhou em KtLint por duas linhas acima de 120 caracteres.                                                      | Sem APK/screenshot do novo código; etapas Android posteriores ignoradas.                                                         | Estilo corrigido em `109756f`; revalidar.                                                                                                     |
| `109756f`  | Quebra as duas linhas KtLint sem relaxar `max_line_length`.                                                                                                                                                                                      | Build `51116229337` no SHA desse commit; andamento a conferir.                                                                      | Ainda sem artefato de instrumentação/produção no momento da atualização.                                                         | Validação pendente; não marcar aceite.                                                                                                        |
| `3877f72`  | A tentativa de 4K usou `wm size 3840x2160` sobre framebuffer físico 1280 × 720; a Activity registrou display ativo 1920 × 1080 a 640 dpi (480 × 270 dp). O PNG “4K” veio em 1920 × 1080: logotipo quebra, controles crescem e fileira é cortada. | Build `51119042464`, job Android `157859833233`; artefato `17573338594`.                                                            | Capturas da Activity Compose de produção 720p/1080p/“4K”; o arquivo 4K falhou o gate de dimensão e foi inspecionado visualmente. | Falha de configuração do AVD confirmada; não considerar captura 4K nem aprovar o layout com ela.                                              |
| `fdd73c9`  | Configura framebuffer nativo 3840 × 2160 no `config.ini` do AVD; aplica o baseline 720p antes do launch e valida resolução real, densidade, área lógica 960 × 540 dp e PNG.                                                                      | Build/Android do novo HEAD ainda pendente.                                                                                          | Aguardando novos screenshots 720p/1080p/4K e inspeção visual do mesmo SHA.                                                       | Correção da infraestrutura de teste; aceite visual ainda aberto.                                                                              |
| `d61de09`  | Mantém `headlineSmall` no título do Billboard também quando recolhido, com ellipsis; teste instrumentado 720p move foco pelo D-pad e verifica bounds do título no hero compacto e remoção do CTA recolhido.                                      | Build `51127281628` / CodeQL `51127281460` pendentes neste SHA.                                                                     | Aguardando screenshots 720p/1080p/4K e inspeção visual do mesmo SHA.                                                             | Ajuste tipográfico e teste geométrico adicionados; não representa aceite visual.                                                              |
| `d4d3cb9`  | Tentou remover o override 1080p com `wm size reset` e validar a resolução física 4K sem override.                                                                                                                                                | Build `51150943485`, job Android `157971257224`, SHA `d04bd19`; falhou no gate 4K.                                                  | O runner confirmou `Physical size: 3840x2160`, mas o comando deixou `Override size: 1920x1080`.                                  | Estratégia de reset rejeitada na prática; substituída por aplicação explícita de `wm size 3840x2160` e validação do override igual ao físico. |
| `9c88455`  | Aplica `wm size 3840x2160` explicitamente no framebuffer físico 4K; exige override lógico, `cur`, `app` e PNG em 3840 × 2160.                                                                                                                    | Build `51177671465` / CodeQL `51177670967` iniciados neste SHA.                                                                     | Aguardando artefatos 720p/1080p/4K; não transferir evidência anterior.                                                           | Validação em andamento; aceite visual aberto.                                                                                                 |
| `01a3edf`  | Mantém `gradlePluginPortal()` em `pluginManagement` do CodeQL, além do espelho Google para dependências Maven Central, evitando perder o marcador `org.gradle.kotlin.kotlin-dsl`.                                                                | CodeQL do novo HEAD pendente.                                                                                                       | O run `51134195386` falhou porque o único repositório consultado para o plugin marker era o espelho Maven Central.               | Correção de configuração; aguarda nova análise Java/Kotlin.                                                                                   |
| `8f3e262`  | Adiciona testes de regressão para o fluxo de resolução 4K e o Gradle Plugin Portal no CodeQL; a estratégia de reset do display foi rejeitada após falha observada no AVD.                                                                        | Build/CodeQL do novo HEAD pendentes.                                                                                                | Aguardando artefatos 720p/1080p/4K produzidos no SHA final e inspeção visual real.                                               | Cobertura de CI adicionada; aceite visual permanece aberto.                                                                                   |
| `32e42930` | A tentativa de `wm size reset` ainda manteve UI 1920×1080; a auditoria identificou que a leitura anterior de limite universal de 1920 px ignorava a configuração AOSP por density (xxxhdpi=3840 px).                                             | Build `51187401255`: falhou no teste Ruff e no gate 4K; CodeQL `51187401270`: success.                                              | O AVD confirmou framebuffer físico 3840×2160, mas a UI continuou em 1920×1080.                                                   | Diagnóstico refinado pelo AOSP 2024: o gate precisa consultar config_maxUiWidth por density e validar xxxhdpi em 3840×2160.                   |
| `e0b36bb`  | O AVD Google TV API 34/x86 resolveu `config_maxUiWidth=1920` mesmo com qualifier `xxxhdpi`; o gate identificou corretamente que essa imagem não comprova o novo overlay AOSP de 4K.                                                              | Build `51196760240`, job Android `158129500096`; CodeQL `51196760498` success.                                                      | Artefato `17606378815`: Home de produção 720p/1080p inspecionadas; o gate 4K parou antes de gerar screenshot 4K.                 | Falha de compatibilidade da imagem de teste, não falha da Activity Compose; AVD movido para API 35/x86_64.                                    |
| `d253aaa`  | O SDK Manager rejeitou `system-images;android-35;google-tv;x86_64` como pacote inexistente; o job Android parou antes de iniciar o AVD. Ruff também detectou uma linha em branco ausente no teste Python.                                        | Build `51204182844`: Android falhou ao resolver o pacote, lint falhou em Ruff; testes, builds desktop, Web Smoke e CodeQL passaram. | Sem captura 4K nesta execução; os screenshots anteriores pertencem ao SHA `e0b36bb`.                                             | Corrigir para o pacote estável publicado Google TV API 36 x86_64 e corrigir o espaçamento Ruff.                                               |
| `TBD`      | API 35 Google TV x86_64 não existe no catálogo do SDK Manager. A CI passa a usar Google TV API 36 x86_64 (Android 16, rev. 4; Emulator ≥35.2.10), mantendo assert de density/4K sem fallback para imagem genérica.                               | Build/CodeQL do SHA novo.                                                                                                           | Capturas 720p/1080p/4K e vídeo da Activity de produção, todos do mesmo SHA; revisão visual manual.                               | Não aceito até CI verde e revisão real dos artefatos.                                                                                         |

| `0aa19a6` | Extração inicial das métricas dos cards do perfil global; substituída na revisão seguinte para evitar uma camada de medição adicional. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Iteração intermediária, não aceita. |
| `8ba9b5b` | Primeira tentativa de ler a largura do painel com BoxWithConstraints; substituída pelo modifier de LazyItemScope para evitar composição adiada desnecessária. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Iteração intermediária, não aceita. |
| `29cae99` | Testes unitários iniciais para a função de largura local; substituídos quando a implementação passou a usar modifiers oficiais. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Iteração intermediária, não aceita. |
| `0f54a63` | Registra a primeira leitura de constraints locais no plano adaptativo; texto refinado após adotar LazyItemScope. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Documentação intermediária. |
| `7948bf6` | Remove as dimensões fixas de card do perfil global. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Refatoração intermediária. |
| `d284598` | Aplica medição de largura no painel com BoxWithConstraints; substituída por fillParentMaxWidth/aspectRatio após revisão da orientação oficial de preferir modifiers quando suficientes. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Iteração intermediária, não aceita. |
| `9f70452` | Ajusta testes para a tentativa anterior de medição local; substituídos para remover dependência de helper não utilizado na implementação final. | Nenhum run associado ao SHA. | Nenhum artefato visual novo. | Testes intermediários. |
| `0a6faf8` | Implementação final usa LazyItemScope.fillParentMaxWidth(fraction) + widthIn para dimensionar cada item pela largura da LazyRow; aspectRatio deriva a altura da arte; o card não impõe altura total nem footer fixo. | Nenhum run associado ao SHA. | Nenhuma captura/vídeo do SHA; inspeção visual pendente. | Código final da alteração, ainda não validado por CI/artefatos. |
| `7384577` | Remove comentário obsoleto sobre footer fixo e esclarece que as métricas restantes no perfil são usadas para miniaturas da Biblioteca. | Nenhum run associado ao SHA. | Nenhuma captura/vídeo do SHA; inspeção visual pendente. | HEAD atual; CI e aceite visual bloqueados por ausência de execução/artefatos. |
| `f29e049` | Estende o teste instrumentado da Home para conferir a proporção real do pôster e garantir que o card contenha título/subtítulo sem altura total fixa. | Nenhum run associado ao SHA. | Sem screenshots/vídeo novos; inspeção visual pendente. | Teste adicionado, ainda não executado no CI. |

A tabela deve receber uma nova linha para cada commit de implementação e seus artefatos. Não transferir sucesso ou screenshot de SHA anterior para o SHA atual.

## 9. Auditoria normativa — documentação oficial consultada em 22/12/2026

Esta seção separa o que o Android Developers efetivamente orienta das decisões locais de implementação. Uma decisão local não deve ser descrita como requisito do Google.

### 9.1 Regras oficiais aplicáveis

1. **Decisões estruturais no nível da janela:** usar as métricas da janela do aplicativo e WindowSizeClass; não usar resolução física, diagonal, fabricante ou categoria comercial do dispositivo como substituto do espaço disponível. A classe pode mudar durante a execução.
2. **Composables reutilizáveis:** não devem depender implicitamente das métricas globais da janela. Um componente interno deve responder ao espaço que seu pai realmente lhe concede.
3. **Adaptação local:** para mudar disposição, preferir modifiers/custom layouts quando suficientes. Usar BoxWithConstraints quando for necessário escolher conteúdo/composição conforme as constraints locais; a documentação alerta que ele posterga a composição para a fase de layout e pode adicionar trabalho.
4. **Material 3 Adaptive:** usar os componentes adaptativos quando o padrão de interface for apropriado. currentWindowAdaptiveInfoV2() é a API atual para obter WindowAdaptiveInfo com classes L/XL por padrão; currentWindowAdaptiveInfo() está substituída/depreciada na linha 1.3.0. Isso não significa que todo componente de uma tela de TV deva virar um scaffold de múltiplos painéis.
5. **TV:** projetar no canvas de referência 960 × 540 dp/MDPI; usar dp para dimensões e sp para tipografia; manter conteúdo essencial na área segura; não recortar o fundo para a área segura; usar layouts eixos horizontal/vertical com percurso D-pad previsível.
6. **Foco TV:** garantir que todos os controles visíveis sejam alcançáveis pelo D-pad, com estado focado claramente identificável. O framework faz a navegação direcional automaticamente na maioria dos casos; customizações só devem resolver problemas reproduzidos. Listas lazy já funcionam como grupos de foco; focusRestorer é o mecanismo documentado para restaurar o filho anteriormente focado.
7. **Teste:** validar mudanças de layout nos breakpoints aplicáveis e em dispositivos/configurações relevantes. Para TV, testar a navegação com controle D-pad e inspecionar os estados visuais reais.

### 9.2 Classes de tamanho de janela — breakpoints oficiais

| Eixo    |  Compact |     Medium |    Expanded |        Large | Extra-large |
| ------- | -------: | ---------: | ----------: | -----------: | ----------: |
| Largura | < 600 dp | 600–839 dp | 840–1199 dp | 1200–1599 dp |   ≥ 1600 dp |
| Altura  | < 480 dp | 480–899 dp |    ≥ 900 dp |            — |           — |

As classes de largura e altura são independentes. A documentação indica que largura costuma ser a dimensão principal, mas altura também deve ser considerada quando limita o layout. Essas classes orientam decisões de alto nível; não são presets para converter 720p, 1080p ou 4K em tamanhos de cards.

### 9.3 Consequências para a implementação existente

A função resolveCineHubTvDisplayProfile(widthDp, heightDp) calcula tokens a partir das constraints reais da janela em dp; não consulta resolução física nem fabricante. Na Home, a largura dos cards é obtida com LazyItemScope.fillParentMaxWidth(fraction) a partir da viewport da LazyRow. A altura da arte não recebe fração, altura fixa ou aspectRatio: AsyncImage mede a imagem pelas dimensões intrínsecas da fonte, mantendo ContentScale.Fit; o placeholder sem imagem envolve apenas o conteúdo textual disponível. A proporção e a altura variam, portanto, com a arte realmente fornecida. O fator horizontal 0.154 é uma decisão visual relativa à largura disponível para determinar quantos cards aparecem na fileira; não é um valor do Google nem um tamanho em pixels. As dimensões fixas remanescentes em CineHubTvDisplayProfile aplicam-se apenas às miniaturas compactas da Biblioteca.

Antes de alterar essa lógica, a implementação deve ser avaliada por nível:

- **Janela/raiz:** obter e propagar o estado adaptativo da janela para decisões estruturais, quando houver mais de uma estrutura de layout a escolher.
- **Componente interno:** usar as constraints locais do pai para decisões próprias; não recalcular o card a partir de dimensões globais quando ele recebe uma área menor por causa de rail, padding ou cabeçalho.
- **Arte:** preservar a proporção real da imagem fornecida pelo contrato de dados. A documentação Android TV consultada não determina proporções universais diferentes para filme, série ou anime; portanto, não inventar essas proporções nem inferi-las apenas de contentKind.
- **Texto:** manter tipografia e conteúdo legíveis à distância, evitando comprimir ou cortar metadados para obedecer a uma altura fixa. A documentação não fornece uma fórmula universal para altura de footer; medir/organizar o conteúdo é decisão de implementação.
- **Custo:** não adicionar BoxWithConstraints em todos os cards automaticamente. A própria documentação alerta para o custo de composição adiada; usar apenas onde a mudança de composição conforme constraints for necessária.

### 9.4 Critérios de aceite derivados das fontes oficiais

- [ ] Decisões estruturais usam a janela do app e classes oficiais, sem heurísticas de resolução física/modelo.
- [ ] Componentes reutilizáveis respondem às constraints que realmente recebem.
- [ ] BoxWithConstraints é usado somente onde a composição muda conforme constraints; justificativa registrada.
- [ ] Não há proporção de arte inventada por tipo de conteúdo; a proporção vem do contrato/arte disponível ou de um fallback explicitamente documentado.
- [ ] Conteúdo essencial respeita a margem segura de TV; fundos continuam full-bleed.
- [ ] D-pad alcança todos os controles visíveis, segue eixos previsíveis e apresenta foco visível; restauração de foco é testada em listas.
- [ ] Screenshots e vídeos da Activity de produção são inspecionados no SHA final. Testes de bounds/semantics não substituem inspeção visual.

### 9.5 Fontes oficiais primárias

- [Adaptive do's and don'ts](https://developer.android.com/develop/adaptive-apps/guides/adaptive-dos-and-donts) — métricas da janela, APIs atuais e recomendações/anti-padrões.
- [Support different display sizes](https://developer.android.com/develop/adaptive-apps/guides/support-different-display-sizes) — distinção entre app-level e individual composables; uso de constraints locais e custo de BoxWithConstraints.
- [Use window size classes](https://developer.android.com/develop/adaptive-apps/guides/use-window-size-classes) — breakpoints, escopo das classes e estratégia de testes.
- [Android TV — Layouts](https://developer.android.com/design/ui/tv/guides/styles/layouts) — canvas 960 × 540, margens seguras, grades e padrões de navegação.
- [Android TV — Navigation on TV](https://developer.android.com/design/ui/tv/guides/foundations/navigation-on-tv) — navegação D-pad, direções e controles alcançáveis.
- [Android TV — Focus system](https://developer.android.com/design/ui/tv/guides/styles/focus-system) — estados de foco e indicadores.
- [Compose — Focus in Compose](https://developer.android.com/develop/ui/compose/touch-input/focus) e [Restore focus](https://developer.android.com/develop/ui/compose/touch-input/focus/focus-restoration) — comportamento padrão, grupos e restauração de foco.
- [Compose Material 3 Adaptive release notes](https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive) — versões e mudanças de API.

### Correção posterior — remoção da proporção fixa dos cards

A auditoria confirmou que aspectRatio(10.5f / 16f) ainda impunha uma geometria universal à arte e que o teste instrumentado validava exatamente essa proporção. Isso contrariava a intenção de adaptação por constraints.

Correção aplicada:

- remover aspectRatio(10.5f / 16f) do artwork da Home;
- dimensionar a área de arte com LazyItemScope.fillParentMaxHeight(fraction = 0.62f), usando a altura máxima concedida à LazyRow;
- manter a largura do card proporcional à largura disponível na própria LazyRow, sem os limites arbitrários de 80–220 dp;
- manter as dimensões da Biblioteca separadas, pois são outro componente/uso;
- substituir a asserção de proporção fixa por verificações de geometria positiva e largura contida no card.

O fator vertical 0.62 foi removido: a Home deixa a imagem determinar sua própria altura intrínseca e deixa o fallback envolver o conteúdo. A aprovação ainda depende de CI e inspeção visual do SHA produzido por esta correção; não transferir evidências dos SHAs anteriores.

### Revisão adaptativa — imagem intrínseca e constraints reais

A tentativa anterior utilizou `fillParentMaxHeight(fraction = 0.62f)` dentro de uma `LazyRow` que é medida como conteúdo de um item da `LazyColumn`. A altura do eixo de rolagem externo pode ser ilimitada durante a medição do item; nesse caso, `fillParentMaxHeight` não fornece o limite finito esperado. O fator vertical foi removido.

A Home agora:

- obtém a largura do card a partir da viewport horizontal da própria `LazyRow`;
- permite que `AsyncImage` meça a altura conforme as dimensões intrínsecas do bitmap carregado;
- usa `ContentScale.Fit` para não cortar imagens com proporções diferentes;
- dimensiona o fallback pela tipografia/metadados existentes, sem simular um pôster com proporção fixa;
- evita `SubcomposeAsyncImage` na lista de cards, usando `AsyncImage` sem subcomposição, para não adicionar custo de composição em cada item lazy.

Isso não significa que o Google prescreva uma proporção, fração ou largura específica para pôsteres. O único token numérico restante na largura é uma escolha visual proporcional à largura efetivamente disponível, independente de resolução física. Os critérios de aceite devem ser confirmados em imagens reais e em configurações de janela diferentes.


## 11. Alinhamento dos cards do catálogo com Compose for TV — 23/12/2026

A Home TV passa a usar o componente oficial `ClassicCard` do `androidx.tv.material3`, que organiza imagem, título, subtítulo e descrição e fornece estados e interações de foco da biblioteca. A arte de pôster usa `CardDefaults.VerticalImageAspectRatio`, em vez de uma proporção calculada pelo CineHub. A prévia de gêneros e avaliação ocupa o slot de descrição e aparece apenas quando o card recebe foco.

Fontes oficiais:
- [TV Cards](https://developer.android.com/design/ui/tv/guides/components/cards) — variantes, blocos de conteúdo, proporções comuns e largura conforme a quantidade de cards visíveis.
- [ClassicCard API](https://developer.android.com/reference/kotlin/androidx/tv/material3/ClassicCard.composable) — componente e slots de imagem/conteúdo.
- [CardDefaults API](https://developer.android.com/reference/kotlin/androidx/tv/material3/CardDefaults) — proporções vertical/horizontal e estados padrão de foco.

Este commit cobre somente o padrão dos cards da Home TV. Não aprova as métricas personalizadas ainda existentes no perfil global, o Billboard, a navegação lateral, a adaptação do restante do app nem a inspeção visual. Esses pontos permanecem pendentes e não devem ser descritos como conformes ao Google até serem auditados e validados separadamente.
