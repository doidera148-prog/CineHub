# Protocolo de validação de engenharia

Este protocolo define o mínimo necessário para implementar, revisar e concluir mudanças no CineHub. O objetivo é detectar inconsistências cedo e impedir que código, testes, documentação e evidências descrevam comportamentos diferentes.

## 1. Diagnóstico antes da alteração

Antes de editar:

1. Confirmar branch, SHA, estado da PR e commits recentes.
2. Ler a implementação atual, os contratos chamados e os testes relacionados.
3. Localizar falhas e decisões anteriores para não repetir nem reverter trabalho já feito.
4. Identificar plataformas, superfícies, persistência, navegação e componentes que podem ser afetados.
5. Separar fatos observados de hipóteses ainda não comprovadas.

A análise deve registrar o sintoma reproduzível, a causa raiz demonstrada (ou o diagnóstico pendente), o escopo e o critério objetivo de aceite.

## 2. Planejamento e implementação

Antes de escrever código, definir:

- arquivos/módulos afetados e contratos que precisam permanecer compatíveis;
- comportamento esperado antes e depois da mudança;
- regressões possíveis e os testes que as detectam;
- comandos/execuções necessários para validar a solução;
- evidência necessária para declarar o trabalho concluído.

Implementação, regressões e documentação que descreve o novo comportamento devem ser atualizadas em conjunto. Não alterar uma expectativa de teste apenas para fazê-la concordar com a implementação: validar primeiro se o comportamento esperado continua correto.

Fazer uma única melhoria de alto valor por ciclo. Não aproveitar a alteração para refatorar áreas não relacionadas.

## 3. Estratégia de testes alinhada ao Android

Usar uma pirâmide de testes, não concentrar toda a confiança em testes end-to-end:

1. **Testes locais/unitários:** muitos, rápidos e isolados; cobrem políticas, parsers, normalização, cálculos, estados e contratos.
2. **Testes de componente/Compose:** verificam composables e componentes com semantics reais, assertions e ações do utilizador.
3. **Testes de integração/instrumentados:** cobrem Activity, lifecycle, navegação, foco, D-pad e comunicação entre módulos.
4. **Testes de aplicação/AVD e evidência visual:** menos numerosos, mais caros e com maior fidelidade; exercitam a Activity de produção e os fluxos críticos em Mobile e Google TV.

Para Compose, preferir a árvore de semantics, matchers, assertions e ações fornecidas pelo framework. Garantir sincronização/idle antes das assertions. Não depender apenas de comparação de pixels ou de strings presentes no YAML para afirmar que uma funcionalidade funciona.

Para layouts adaptativos, testar dimensões e tamanhos de janela diferentes de forma automatizada. Registrar separadamente pixels físicos, densidade efetiva, área lógica em dp e tamanho do screenshot. A resolução física não deve ser usada como substituto das constraints que o Compose realmente recebe.

## 4. Validação de UI Google TV

Para alterações visuais, os artefatos devem pertencer ao mesmo SHA que está sendo revisado e identificar:

- AVD/API, framebuffer físico, densidade, área ativa em pixels e área lógica em dp;
- versão do app e Activity Compose de produção em primeiro plano;
- screenshot PNG, gravação de navegação, dump de Activity e resultado JUnit;
- estado exercitado (Home normal, foco/expansão, loading, vazio, erro e retry, quando aplicável).

O AOSP Android TV configura `config_maxUiWidth` por bucket de density: tvdpi=1280 px, xhdpi=1920 px e xxxhdpi=3840 px. Para evitar imagens antigas que não contêm esse overlay por density, o AVD de CI é fixado em **Google TV API 36 x86_64** (Android 16, Google TV image rev. 4; Emulator ≥35.2.10). A tentativa API 35/x86_64 foi rejeitada pelo SDK Manager como pacote inexistente; API 34/x86 reportou 1920 px em `xxxhdpi` e foi rejeitada como baseline 4K. O SDK overlay pode retornar 0 (sem limite). A CI consulta o recurso efetivo com `cmd overlay lookup`; em 4K/xxxhdpi usa framebuffer 3840×2160 + 640 dpi e exige área lógica 960×540 dp, `cur/app=3840×2160` e PNG 3840×2160. Não presumir um teto universal de 1920 px nem aceitar override 1080p residual como 4K.

Esse teste não valida superfícies Media3/ExoPlayer, vídeo 4K, HDR, HDCP ou desempenho de GPU física. Essas áreas exigem testes específicos de reprodução e/ou dispositivos reais.

A inspeção visual deve conferir clipping, sobreposição, proporções, legibilidade a distância, margens seguras, foco visível e navegação D-pad horizontal e vertical. Testes geométricos verdes não substituem essa inspeção.

## 5. CI e análise de falhas

Antes de publicar, executar os testes rápidos e específicos disponíveis. Depois do commit:

1. confirmar o SHA efetivamente publicado;
2. consultar apenas as execuções que testam esse SHA;
3. verificar todos os jobs obrigatórios, não apenas o estado geral do workflow;
4. abrir logs completos de cada falha e identificar a primeira causa, não apenas o último exit code;
5. baixar artefatos e inspecionar screenshots/vídeos quando houver mudança de UI;
6. registrar links, SHA, jobs e limites das evidências na PR.

Quando ocorrer uma falha, interromper a sequência de alterações, recolher logs/artefatos e atualizar o diagnóstico. Não remover asserts, reduzir cobertura, ignorar warnings, aumentar skips ou relaxar critérios apenas para obter CI verde.

Sucesso em um SHA anterior, job cancelado, teste ignorado ou screenshot sem identidade da Activity não pode ser transferido para o SHA atual.

## 6. Critérios de conclusão

Uma alteração só pode ser marcada como concluída quando:

- a causa raiz e o comportamento esperado estão claros;
- implementação, testes e documentação estão alinhados;
- lint, análise estática e testes aplicáveis passam;
- Build e CodeQL terminam com sucesso no mesmo SHA final;
- não há jobs obrigatórios pendentes, cancelados ou ignorados sem justificativa;
- os artefatos de produção exigidos foram inspecionados no SHA final;
- a PR registra as evidências e os limites de cobertura;
- os itens de checklist marcados têm evidência direta.

Se um critério não puder ser comprovado, mantê-lo explicitamente pendente. Não declarar zero defeitos nem confundir commit publicado com correção validada.

## 7. Referências oficiais

- [Testing strategies — Android Developers](https://developer.android.com/training/testing/fundamentals/strategies): pirâmide de testes e custo de encontrar bugs.
- [Fundamentals of testing Android apps](https://developer.android.com/training/testing/fundamentals): escopos, testes locais e instrumentados.
- [Test your Compose layout](https://developer.android.com/develop/ui/compose/testing): semantics, APIs de teste e sincronização.
- [Test different screen and window sizes](https://developer.android.com/training/testing/different-screens): regressões automatizadas entre tamanhos/form factors.
- [Android TV layouts](https://developer.android.com/design/ui/tv/guides/styles/layouts): canvas 960×540 dp, overscan e layout de TV.
- [AOSP Android TV: config_maxUiWidth por density](https://android.googlesource.com/device/google/atv/%2B/6b0eaafdbe7456087a97555726341efab3e2d1cc): tvdpi=1280, xhdpi=1920, xxxhdpi=3840.
- [AOSP SDK overlay](https://android.googlesource.com/device/google/atv/%2B/933f694/sdk_overlay/frameworks/base/core/res/res/values/config.xml): `config_maxUiWidth=0` permite resolução nativa.
- [AOSP cmd overlay lookup](https://android.googlesource.com/platform/frameworks/base/%2B/4ea02d10de97): inspeciona o recurso resolvido para a configuração/density ativa.
