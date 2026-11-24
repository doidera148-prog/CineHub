# Plano: CineHub instalável no iPhone (PWA)

## Objetivo

Oferecer uma experiência CineHub instalável na tela inicial do iPhone, acessada pelo Safari e atualizada pela hospedagem web, sem exigir App Store, TestFlight ou assinatura Apple Developer.

Esta entrega é um plano técnico. Ela **não** declara a versão web pronta nem habilita uma publicação: a interface atual ainda depende do runtime nativo Tauri.

## Estado atual confirmado no código

- A interface está em \`web/\` e é compartilhada entre os alvos Tauri.
- \`web/app.js\` define \`invoke\` diretamente como \`window.__TAURI__.core.invoke\`; a aplicação chama comandos Rust para addons, catálogo, biblioteca, configurações, reprodução, torrent e diagnósticos.
- O build Tauri aponta \`frontendDist\` para \`../web\`.
- O fluxo Android tem player nativo Media3/ExoPlayer e atualizador APK próprio. Esses mecanismos não podem ser reutilizados pelo Safari.
- O repositório não tem atualmente um alvo iOS/PWA documentado como funcional.

Por isso, apenas acrescentar \`manifest.webmanifest\` e um service worker deixaria uma instalação visualmente possível, mas a aplicação falharia ao tentar acessar o backend Tauri.

## Arquitetura recomendada

1. **Frontend PWA separado por capacidade, compartilhando a UI quando seguro.** Introduzir uma camada de plataforma explícita (\`tauri\` ou \`web\`) em vez de presumir que \`window.__TAURI__\` existe. Não simular comandos nativos ausentes.
2. **API web própria e limitada.** Migrar operações compatíveis para endpoints HTTP autenticados/limitados, hospedados em infraestrutura controlada pelo projeto. Não fazer proxy genérico de URLs fornecidas pelo usuário. Reutilizar as validações de URL, DNS, redirecionamento, limites de resposta e bloqueio de redes privadas existentes no backend Rust; portar e testar essas proteções antes de expor operações de addons.
3. **Persistência local no navegador.** Usar IndexedDB para dados estruturados e migrações versionadas; manter dados pessoais no dispositivo por padrão. Não sincronizar histórico ou addons sem consentimento explícito.
4. **PWA instalável e atualização de recursos estáticos.** Adicionar manifesto, ícones, metadados Apple para tela inicial e service worker com cache versionado somente de HTML/CSS/JS/fontes/ícones próprios. Nunca armazenar em cache respostas privadas, credenciais, metadados personalizados, streams ou mídia. A atualização do shell deve ser atômica e oferecer recarregamento quando uma nova versão estiver pronta.
5. **Reprodução compatível com Safari.** Usar apenas reprodução HTML5/HLS quando suportada pelo Safari e pelos formatos/fontes autorizados. Torrent local, player ExoPlayer/libmpv, acesso a arquivos nativos, integrações Kodi e outras funções dependentes do sistema devem aparecer como indisponíveis na PWA, sem quebrar a navegação. Não prometer paridade total com Android.
6. **Hospedagem HTTPS.** Publicar os arquivos estáticos em hospedagem HTTPS (GitHub Pages ou Cloudflare Pages após validar visibilidade, domínio e configuração do projeto). A API deve permanecer em origem controlada e com CORS estrito. Não ativar Pages ou alterar DNS automaticamente nesta etapa.

## Segurança e conformidade

- Um service worker só controla páginas servidas por HTTPS (exceto localhost).
- Não usar a PWA para baixar ou executar código executável/nativo, nem para contornar as regras da Apple. Atualizações internas ficam limitadas aos recursos web publicados no servidor.
- Não embutir tokens, chaves privadas, credenciais de addons ou segredos de infraestrutura no frontend, manifesto, service worker ou repositório.
- Não armazenar respostas de addons ou mídia em cache compartilhado; tratar dados de addons como conteúdo não confiável.
- Manter telemetria desligada por padrão e respeitar a mesma escolha explícita do usuário. Não enviar títulos assistidos, histórico, URLs de addons ou credenciais.
- Exibir claramente limitações de recursos no iPhone e links para fontes externas somente quando apropriado.

## Etapas de implementação

### Etapa 1 — Base instalável (sem anunciar suporte completo)
- Criar manifesto e ícones de tamanhos adequados.
- Implementar service worker conservador para shell estático, com versionamento e testes de atualização/rollback.
- Adicionar layout e safe areas para iPhone, orientação e teclado virtual.
- Criar modo de inicialização web que mostre indisponibilidade de recursos nativos sem exceções não tratadas.
- Validar instalação pela opção “Adicionar à Tela de Início” do Safari.

### Etapa 2 — Recursos web reais
- Implementar e testar API web para manifesto, catálogo, metadados e streams de addons, com validação de rede no servidor.
- Implementar armazenamento local e exportação/importação compatíveis.
- Validar CORS, rate limits, limites de payload, cancelamento e erros de rede.

### Etapa 3 — Reprodução e lançamento
- Validar formatos de vídeo reais em iPhone físico e Safari.
- Desabilitar claramente recursos sem suporte web (incluindo torrent se não houver implementação segura e viável).
- Testar acessibilidade, privacidade, consumo de dados, atualização offline e recuperação de falhas.
- Só então publicar o PWA em domínio HTTPS e documentar como instalar.

## Critérios para considerar pronto

- Abrir a URL no Safari não produz erros de Tauri nem chamadas nativas inexistentes.
- A instalação na tela inicial abre em modo standalone com ícone e safe areas corretos.
- Atualizações do shell não deixam o usuário preso em uma mistura de versões.
- API de addons bloqueia SSRF, redirecionamentos para IPs privados, payloads excessivos e abuso de taxa.
- Nenhum segredo ou dado pessoal aparece em cache ou logs.
- Recursos indisponíveis são apresentados como tais; Android/desktop continuam funcionando sem regressões.
- Testes automatizados cobrem modo web, service worker, atualização de cache e falhas da API.

## Escopo desta PR

Somente documenta a arquitetura e as etapas necessárias. Não adiciona manifesto/service worker incompletos, não publica site, não altera Cloudflare/DNS, não muda o comportamento Android/desktop e não afirma que a PWA já está pronta para uso.
