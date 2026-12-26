# Decisão de infraestrutura gratuita da PWA do CineHub

Data da revisão: 24/11/2026

## Restrição financeira obrigatória

A versão para iPhone deve permanecer **100% gratuita** para o mantenedor e para o usuário. Não contratar planos, não habilitar faturamento, não adicionar serviços com cobrança por uso e não depender de assinatura Apple Developer.

A decisão anterior de Cloudflare Workers + Containers está **revogada** para este projeto: Containers exigem Workers Paid e podem gerar custos adicionais. Não fazer upgrade.

## Arquitetura escolhida

### 1. Frontend estático: GitHub Pages

- Hospedar somente os arquivos estáticos da PWA pelo GitHub Pages, em HTTPS.
- O repositório deve permanecer público se essa for a condição necessária para Pages gratuito no plano atual.
- Usar o caminho relativo do projeto (/CineHub/ ou ./) corretamente; não presumir hospedagem na raiz do domínio.
- Não publicar até validar o build, os caminhos, o service worker e a configuração de Pages.
- Nenhum domínio próprio, DNS ou compra de certificado é necessário para o endereço padrão github.io.

### 2. API: adiar até provar viabilidade gratuita e segura

GitHub Pages não executa Rust, Node ou funções de servidor. Portanto, não pode hospedar a API por conta própria.

Um Cloudflare Worker no plano Free pode ser avaliado como gateway mínimo, sem Containers e sem upgrade, mas **não está aprovado para produção por esta decisão**. Antes de qualquer uso, confirmar:

- acesso real ao plano Free e quotas atuais na conta;
- limites e política de cobrança, sem ativar Workers Paid;
- upstreams fixos e rotas explícitas;
- redirecionamentos manuais com validação de cada destino;
- sem parâmetro url, host, manifestUrl ou proxy genérico;
- CORS limitado à origem exata do GitHub Pages;
- limites de tamanho, timeout, concorrência e taxa;
- testes de host/IP privado, redirect, payload excessivo, CORS e indisponibilidade;
- nenhuma credencial ou segredo no frontend.

Se essas garantias não puderem ser demonstradas dentro do plano gratuito, a API fica adiada. Não substituir por proxy público de terceiros, scraping arbitrário ou fetch de URLs fornecidas pelo usuário.

### 3. Funcionalidades locais

- Persistência local no navegador via IndexedDB/localStorage, com versionamento e exportação quando necessário.
- Dados pessoais ficam no aparelho; sem sincronização remota por padrão.
- A PWA só anuncia recursos implementados de verdade.
- Recursos que dependem de Tauri/Rust, arquivos locais, torrent, integrações do sistema e player nativo permanecem indisponíveis no Safari até existir alternativa web segura.

## Custos e limites

- GitHub Pages: usar apenas dentro das condições e cotas gratuitas aplicáveis ao repositório/conta.
- Cloudflare Workers Free: apenas avaliação futura, respeitando cotas e sem habilitar faturamento ou upgrade.
- Não contratar hospedagem Rust, banco de dados, CDN, domínio ou serviço externo pago.
- Se o tráfego ou as cotas ultrapassarem os limites gratuitos, pausar a funcionalidade em vez de gerar cobrança.

## Segurança e privacidade

- HTTPS obrigatório para instalação PWA/service worker.
- Service worker armazena somente o shell estático próprio; nunca mídia, streams, dados privados, credenciais ou respostas personalizadas.
- Não registrar títulos pesquisados, histórico, URLs de addons, tokens ou cabeçalhos sensíveis.
- Telemetria permanece opt-in e separada.
- Não inserir segredos em arquivos publicados.
- Nenhum serviço de API pode aceitar destinos de rede escolhidos pelo cliente.

## Etapas sem cobrança ou publicação automática

1. Manter a implementação isolada na PR #74.
2. Corrigir e testar a base estática para o subpath do GitHub Pages.
3. Criar workflow de deploy somente depois da validação; inicialmente manual e sem execução automática.
4. Implementar experiência web progressiva que identifique capacidades disponíveis e indisponíveis.
5. Avaliar Worker Free em ambiente isolado, sem upgrade, sem deploy de produção e sem dados sensíveis.
6. Fazer testes em Safari/iPhone real antes de anunciar compatibilidade.
7. Solicitar autorização separada antes de publicar, habilitar Pages, configurar domínio/DNS ou executar deploy.

## Estado atual

- Nenhum upgrade pago foi feito.
- Nenhum recurso Cloudflare foi criado ou implantado.
- Nenhum Pages foi habilitado ou publicado.
- Nenhum DNS/domínio foi alterado.
- A PWA atual ainda é uma base de compatibilidade, não uma versão web completa.
