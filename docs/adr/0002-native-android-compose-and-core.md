# ADR-0002: Aplicação Android nativa com Compose e backend desacoplado

- **Status:** aceita; migração em andamento
- **Data:** 2026-12-30
- **Substitui:** partes do ADR-0001 que mantinham Tauri/WebView/JavaScript como host ou adaptador de dados no Android
- **Escopo:** Android móvel e Google TV

## Contexto

A interface Android/Google TV anterior foi removida para reconstrução. A direção atual exige que Android móvel use Jetpack Compose e Google TV use Compose for TV, sem renderização de interface WebView e sem JavaScript como intermediário de acesso ao backend.

O Google recomenda uma arquitetura Android em camadas, com UI e Data claramente separadas, fluxo unidirecional de dados (UDF), estado de UI observável, ViewModels no nível de tela, coroutines/Flow e coleta consciente do ciclo de vida. A camada Domain é adicionada quando simplifica lógica complexa ou reutilizada. As recomendações oficiais são classificadas por força e devem ser aplicadas conforme sua finalidade, sem transformar opções em requisitos universais.

## Decisão

## Progresso da implementação

- Criado o crate `src-tauri/core` (`cinehub-core`) para separar os módulos de domínio/dados do host Tauri e permitir que o desktop continue usando Rust sem dependência do runtime visual.
- Movidos para esse crate os módulos `addon` e `store`; o host desktop reexporta os módulos para preservar consumidores atuais sem duplicar a implementação Rust.
- Essa extração é uma etapa de desacoplamento do desktop, **não uma decisão de manter esses serviços em Rust no Android**. Cliente HTTP de addons, protocolo Stremio e persistência local são candidatos explícitos à migração para Kotlin/Android APIs.
- O crate está preparado como `rlib` e `cdylib`, mas ainda não expõe uma API JNI. Não considerar a integração Kotlin/Rust pronta nem adicionar esse crate ao app Android sem justificativa por serviço.
- A primeira camada de navegação Compose foi estruturada com chaves `NavKey` serializáveis, identidade independente dos rótulos localizados, `rememberNavBackStack` e `NavDisplay`.
- Mobile usa `NavigationSuiteScaffold`, que adapta automaticamente o componente de navegação ao espaço da janela; Google TV usa `NavigationDrawer`/`NavigationDrawerItem` do TV Material. As duas experiências mantêm back stacks próprias e o estado de navegação é serializável.
- Os testes unitários cobrem serialização/round-trip das rotas, unicidade dos rótulos e substituição da rota raiz. As telas permanecem placeholders honestos: catálogo, busca, biblioteca e addons ainda não estão ligados a repositories/ViewModels nativos.
- Esta etapa não remove a `TauriActivity`, `:tauri-android` nem o plugin Tauri; o host Compose continua transitório. A independência do host e a primeira camada Data Kotlin ainda são trabalho pendente.
- A Activity Android, os plugins Tauri, o Wry/WebView e a inicialização atual ainda não foram substituídos. A aplicação Android independente continua pendente.
- Os demais módulos (`commands`, `media_proxy`, `image_proxy`, `torrent`, `kodi`, `updater_commands`) ainda exigem decomposição: separar regras/serviços reutilizáveis dos adaptadores Tauri e avaliar migração Kotlin por domínio.

### 1. Host Android

- Android passa a ser um aplicativo nativo Kotlin com uma única Activity como host de Compose.
- Compose é a única camada de apresentação Android.
- Compose for TV fornece os componentes e padrões de interação apropriados para Google TV.
- Tauri/Wry/WebView não fazem parte do caminho de inicialização, renderização, navegação ou acesso a dados do Android.
- JavaScript não participa da comunicação entre a UI Android e os serviços de aplicação.
- O frontend Vanilla JS permanece restrito às plataformas desktop/PWA enquanto essas plataformas não forem migradas por uma decisão separada.

### 2. Camadas Android

A arquitetura Android deve seguir a estrutura recomendada pelo Android:

- **UI:** Composables de tela, estado imutável, ViewModels no nível da tela e navegação.
- **Domain:** casos de uso somente quando houver lógica complexa ou compartilhada entre ViewModels.
- **Data:** repositories como pontos de acesso aos dados e data sources específicos.
- **Platform integration:** adaptadores Kotlin para Media3, permissões, notificações, atualização, serviços do sistema e APIs Android.

A UI não acessa diretamente JNI, rede, armazenamento ou engines. ViewModels não mantêm referências a Activity, Context ou Resources. A UI observa estado e envia ações; o estado é atualizado pela fonte de verdade apropriada.

### 3. Estado, concorrência e navegação

- Usar UDF e uma única fonte de verdade por domínio.
- ViewModels expõem estado observável, preferencialmente StateFlow, e recebem ações por métodos.
- Usar coroutines e Flow entre camadas; operações de usuário usam funções suspend e escopo apropriado.
- Coletar estado no Compose de forma consciente do ciclo de vida, com collectAsStateWithLifecycle quando aplicável.
- Não enviar eventos efêmeros do ViewModel para a UI como canal de navegação; processar ações e refletir o resultado em estado.
- Usar arquitetura single-activity e Navigation 3 conforme a recomendação Android vigente para aplicações com múltiplas telas.
- Usar Hilt ou injeção manual; dada a quantidade de telas, ViewModels, serviços e tarefas do CineHub, Hilt deve ser avaliado como opção recomendada, sem criar dependência antes de confirmar a configuração do projeto.

### 4. Compose móvel, adaptabilidade e Google TV

- Mobile usa Jetpack Compose e componentes Material 3 apropriados.
- Google TV usa Compose for TV e componentes TV Material apropriados.
- As experiências visuais e de interação podem ser distintas, mas compartilham repositories, modelos, casos de uso e serviços.
- Layouts móveis devem responder ao espaço real da janela e às window size classes de largura e altura, usando layouts adaptativos canônicos quando aplicáveis.
- TV deve considerar distância de visualização, foco visível, D-pad, OK, Back, semântica e restauração de foco.
- **Regra de produto obrigatória:** não introduzir dimensões numéricas fixas em dp na UI de produção. Esta é uma restrição do CineHub, não uma exigência textual do Google. O layout deve derivar medidas das constraints, classes de tamanho e tokens adaptativos adequados, sem substituir a adaptabilidade por proporções arbitrárias universais.

### 5. Kotlin e Rust: fronteira de migração

- Kotlin é a linguagem principal para a aplicação Android e para os novos módulos de aplicação.
- Migrar para Kotlin tudo que puder ser implementado com APIs Android/JVM/Kotlin sem perda inaceitável de segurança, compatibilidade, desempenho, memória ou manutenção.
- Rust permanece somente nos componentes cuja permanência seja justificada por evidência técnica: dependência nativa sem substituto viável, requisitos de desempenho/recursos, maturidade e risco de regressão.
- Não manter Rust apenas por conveniência histórica nem reescrever módulos automaticamente sem análise de equivalência.
- Antes de migrar ou manter cada serviço, registrar dependências, contratos, restrições de segurança, perfil de recursos e testes de paridade.
- A mesma lógica de negócio não deve existir em Kotlin e Rust simultaneamente depois da conclusão da migração daquele domínio.

### 6. Integração Kotlin ↔ Rust

Quando um componente Rust precisar permanecer:

**Contrato transitório para o domínio de addons no Android:**

- Kotlin é o único proprietário de escrita de `addons.json` no Android. O caminho do arquivo deve ser obtido da inicialização Rust (não reconstruído a partir de `filesDir`), para preservar exatamente o local de dados já usado pelo Tauri e evitar stores paralelos.
- Rust mantém apenas um snapshot em memória para os serviços de catálogo ainda não migrados. Esse snapshot é derivado do estado persistido Kotlin e nunca é uma segunda fonte de verdade.
- Após uma gravação atômica bem-sucedida no repository Kotlin, a camada Data publica o snapshot completo pela ponte JNI. Rust valida o JSON e substitui o snapshot sob o lock de escrita; não persiste esse payload.
- A sincronização é de snapshot completo, não uma sequência de mutações parciais. Isso evita estados intermediários divergentes e permite recuperação repetindo a publicação idempotente.
- A inicialização Android não executa instaladores automáticos nem gravações Rust de addons. Os comandos Rust de instalação/remoção permanecem exclusivos do fluxo desktop enquanto esse domínio não for migrado integralmente.
- A leitura inicial deve respeitar a mesma ordem: Rust inicializa o runtime e carrega o estado persistido; Kotlin abre o mesmo arquivo; a publicação inicial confirma o snapshot Kotlin antes de liberar os ViewModels que dependem do catálogo.
- Se a publicação JNI falhar depois da persistência, o arquivo Kotlin continua sendo a fonte de verdade. A camada Data deve sinalizar falha de sincronização e permitir republicar o snapshot; não deve tentar compensar gravando novamente pelo Rust.
- Desktop mantém integralmente o fluxo atual Rust, incluindo instaladores padrão e persistência. Nenhuma alteração Android pode mudar sua propriedade de dados.

Esse contrato é transitório: quando catálogo, meta e demais consumidores de addons forem migrados para Kotlin, a leitura Rust e a ponte de snapshot serão removidas junto com os consumidores, não mantidas como uma API genérica permanente.


Quando um componente Rust precisar permanecer:

- Kotlin acessa uma API nativa explícita e tipada, isolada em um módulo de integração.
- A ponte pode usar JNI/FFI; JNI é uma decisão técnica do CineHub compatível com Android, não uma arquitetura prescrita pelo Google.
- Não recriar um mecanismo genérico equivalente ao Tauri invoke.
- Manter poucas fronteiras JNI, operações de granularidade adequada e payloads limitados.
- Evitar callbacks JNI de alta frequência e tráfego de objetos grandes. Operações longas devem ter contratos explícitos de início, consulta/estado consolidado, cancelamento e encerramento.
- A camada Data encapsula a ponte por meio de repositories e data sources; ViewModels e Composables nunca chamam JNI diretamente.
- Definir versionamento de contrato, erros tipados, ownership de memória, segurança de threads e ciclo de vida do runtime antes de expor a primeira operação.

### 7. Serviços Android e player

- Media3/ExoPlayer permanece como engine de reprodução Android.
- Separar engine, sessão de reprodução, integração de plataforma e apresentação Compose.
- A UI do player Android deve ser Compose; componentes View/PlayerView só podem permanecer como integração técnica isolada se não houver alternativa Compose suportada e a necessidade for demonstrada.
- Atualização, notificações, permissões e tarefas persistentes devem usar APIs Android apropriadas e ser expostas pela camada Data/Domain.
- O estado de aplicação não deve ficar armazenado em Activity ou em Composables efêmeros.

### 8. Segurança e comportamento preservados

Toda substituição deve preservar, no mínimo:

- Política anti-SSRF e bloqueio de destinos privados/reservados para addons e proxy, com a exceção Kodi explicitamente isolada.
- Isolamento de tokens por stream e episódio.
- Proxy HTTP/HLS, Range, redirecionamentos e limites atuais; DASH não deve ser introduzido implicitamente.
- Estado local-first, persistência e migrações idempotentes.
- Cancelamento, shutdown e liberação de recursos de torrents e streams.
- Telemetria com consentimento, eventos allowlisted e sem URLs, tokens ou dados pessoais.
- Limites reais de RAM, CPU e I/O em TV Boxes Android de entrada.

### 9. Testes e desempenho

Seguir as recomendações Android atuais, incluindo:

- Testes unitários de ViewModels e seus Flows.
- Testes unitários de repositories, data sources e regras de domínio.
- Testes úteis de navegação e UI como regressão de CI.
- Preferência por fakes quando adequados.
- Macrobenchmark para inicialização e renderização; Baseline Profiles e R8 conforme aplicabilidade.
- Testes de integração da ponte nativa, incluindo erros, cancelamento, concorrência e ciclo de vida.
- Testes reais de D-pad/foco e validação visual em Google TV.
- Medição em hardware de referência para memória, CPU, I/O, inicialização, buffering e estabilidade.

Testes legados de UI Web/Compose removida não devem ser preservados por inércia. Testes de serviços e contratos que continuam suportados devem ser mantidos ou substituídos por testes equivalentes; não remover cobertura de segurança ou backend compartilhado.

## Sequência de execução

1. Inventariar o estado Android atual e as dependências Tauri/WebView/JavaScript que ainda são necessárias apenas ao host antigo.
2. Criar o módulo de aplicação Android nativa e definir a Activity Compose como entry point, sem ativar a interface antiga.
3. Definir módulos e contratos UI/Data/Domain e o grafo de dependências; adotar Navigation 3 e DI conforme as recomendações vigentes.
4. Separar serviços de aplicação dos adaptadores Tauri no backend Rust; identificar quais módulos podem migrar diretamente para Kotlin e quais justificam Rust.
5. Implementar a primeira integração real de dados por repository, validando a fronteira nativa somente se ainda necessária.
6. Migrar serviços Android e Media3 para adaptadores nativos independentes de Tauri.
7. Construir a experiência Compose móvel e Compose for TV com layouts adaptativos e sem dp numérico fixo.
8. Migrar os domínios restantes um a um, com testes de paridade e medições.
9. Remover dependências Tauri/Wry/WebView do build Android somente quando nenhum fluxo Android depender delas.
10. Manter Tauri e a UI desktop/PWA fora dessa remoção até uma migração desktop separada.

## Critérios para remover um componente legado

Um componente só pode ser removido quando:

- todas as chamadas e consumidores foram identificados;
- existe substituto funcional com contrato equivalente;
- testes de segurança, comportamento e integração relevantes passam;
- o build e a inicialização Android não dependem do componente antigo;
- não há regressão de memória, desempenho, reprodução ou persistência;
- evidências de CI e validação visual pertencem ao HEAD exato.

## Fontes oficiais

- [Recomendações para arquitetura Android](https://developer.android.com/topic/architecture/recommendations)
- [Guia de arquitetura de aplicativos](https://developer.android.com/topic/architecture)
- [Camada de UI](https://developer.android.com/topic/architecture/ui-layer)
- [Camada de dados](https://developer.android.com/topic/architecture/data-layer)
- [Use Jetpack Compose on Android TV](https://developer.android.com/training/tv/playback/compose)
- [Window size classes](https://developer.android.com/develop/adaptive-apps/guides/use-window-size-classes)
- [Navigation 3](https://developer.android.com/guide/navigation/navigation-3)
- [JNI tips — Android NDK](https://developer.android.com/ndk/guides/jni-tips)

As recomendações oficiais devem ser consultadas novamente antes de cada implementação, pois APIs e orientações podem evoluir.
