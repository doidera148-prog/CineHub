## Problema e diagnóstico

**Sintoma reproduzível:**

**Causa raiz comprovada (ou o que ainda falta comprovar):**

**Evidência do diagnóstico (logs, artefato, teste ou referência):**

## Plano e escopo

**Comportamento esperado:**

**Arquivos, módulos e contratos afetados:**

**Plataformas/superfícies afetadas:**

**Riscos de regressão e estratégia para mitigá-los:**

## Implementação e testes

- [ ] Implementação e regressões relacionadas foram atualizadas em conjunto.
- [ ] Testes unitários/políticas/parsers aplicáveis executados.
- [ ] Testes de componente/Compose (semantics, assertions e ações) aplicáveis executados.
- [ ] Testes instrumentados/integrados aplicáveis executados.
- [ ] Lint, formatação e análise estática aprovados.
- [ ] Documentação e checklists correspondem ao comportamento implementado.

**Comandos e resultados:**

## Evidência de CI — SHA exato

**HEAD SHA validado:**

**Build:**

**CodeQL:**

**Jobs pendentes, cancelados, ignorados ou com falha (e justificativa):**

## Revisão visual (obrigatória quando a UI mudar)

- [ ] Screenshot da Activity Compose de produção, não apenas host sintético.
- [ ] Vídeo/gravação de navegação, quando aplicável.
- [ ] D-pad horizontal e vertical verificados na Google TV, quando aplicável.
- [ ] Clipping, sobreposição, proporções, legibilidade, margens e foco inspecionados.
- [ ] Resolução física, área UI ativa, density, dp e dimensões PNG registrados.
- [ ] Todos os artefatos pertencem ao mesmo SHA declarado acima.

**AVD/dispositivo e configuração:**

**Links dos artefatos:**

**Achados visuais e correções:**

> Para Android TV, usar o AVD Google TV API 36 x86_64 (imagem estável rev. 4; Emulator ≥35.2.10) na CI e distinguir framebuffer físico, density e UI efetiva. O AOSP usa `config_maxUiWidth` por bucket (tvdpi=1280, xhdpi=1920, xxxhdpi=3840); o SDK overlay pode retornar 0. A CI consulta o recurso em runtime. O perfil 4K usa framebuffer 3840×2160 + xxxhdpi 640 dpi, área 960×540 dp e PNG/Activity 3840×2160. Isso não valida por si só superfícies de vídeo 4K ou desempenho de GPU física.

## Critério de conclusão

- [ ] Nenhum critério obrigatório foi relaxado para fazer o CI passar.
- [ ] Não há evidência antiga transferida para um SHA novo.
- [ ] Cada checklist marcado tem teste/evidência correspondente.
- [ ] Limitações e itens pendentes estão explícitos.

**Itens não aplicáveis (justificativa):**
