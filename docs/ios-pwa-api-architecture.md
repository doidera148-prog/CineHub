# Arquitetura da API web do CineHub (PWA)

## Decisão

A API web deve começar com consultas somente de leitura aos catálogos padrão e metadados. A primeira versão **não aceita URLs de addons fornecidas pelo navegador** e não oferece um proxy HTTP genérico.

O frontend PWA não pode chamar os comandos Tauri. O backend atual está acoplado ao processo nativo: `AppState`, armazenamento em arquivo, cliente `reqwest` e comandos Tauri são inicializados em `src-tauri/src/lib.rs`. Não existe hoje um serviço HTTP de produção para a PWA. O `axum` presente nas dependências é usado em serviços locais do aplicativo, não constitui uma API hospedada.

## O que pode ser reaproveitado

O cliente de addons em `src-tauri/src/addon.rs` já contém proteções importantes:

- aceita somente HTTP/HTTPS;
- rejeita hosts locais e IPs privados/reservados;
- resolve DNS e filtra os endereços entregues ao cliente no momento da conexão, reduzindo risco de DNS rebinding;
- valida redirecionamentos e limita sua quantidade;
- aplica timeout, tentativas limitadas e tamanho máximo de resposta (8 MiB);
- limita cache por TTL, quantidade de entradas e bytes.

Essas proteções não devem ser consideradas automaticamente portáveis para Cloudflare Workers ou outro runtime. O comportamento de resolução DNS e conexão precisa ser demonstrado e testado no runtime de destino. Uma checagem DNS feita antes de um `fetch` comum, sem vincular a conexão ao IP validado, não é proteção suficiente contra DNS rebinding.

## Contrato proposto — fase inicial

A implementação futura deve expor operações sem permitir que o cliente escolha o destino de rede:

- `GET /v1/catalogs/{kind}`: catálogos habilitados para o tipo solicitado, a partir de provedores padrão configurados no servidor.
- `GET /v1/catalogs/{kind}/{catalogId}`: uma página de catálogo; parâmetros de busca devem ser limitados em tamanho e codificados como dados, nunca como segmentos de URL arbitrários.
- `GET /v1/meta/{kind}/{contentId}`: metadados de um conteúdo identificado.
- `GET /health`: verificação mínima de disponibilidade, sem expor configuração, segredos ou detalhes internos.

O servidor mapeia identificadores lógicos para upstreams fixos configurados. Nenhum endpoint recebe `url`, `host`, `manifestUrl` ou destino equivalente controlado pelo usuário. Tipos, IDs, paginação e busca passam por validação estrita. Respostas JSON são validadas, limitadas em tamanho e tratadas como conteúdo não confiável.

## Limites de segurança obrigatórios

1. **Sem proxy aberto:** não implementar `/proxy?url=`, fetch arbitrário, nem instalação de addon remoto pela API nesta fase.
2. **Upstreams fixos:** lista de hosts e rotas permitidas mantida no servidor; HTTPS obrigatório sempre que o provedor suportar.
3. **Redirecionamentos:** desativados por padrão. Se um provedor exigir redirects, cada salto deve ser validado e limitado; não seguir para host fora da allowlist.
4. **DNS/SSRF:** bloquear loopback, redes privadas, link-local, multicast, endereços reservados, IPv4-mapped IPv6 e destinos internos de infraestrutura. A conexão precisa usar o resultado DNS validado, não apenas validar e depois resolver novamente.
5. **Abuso:** rate limit por cliente, timeout, concorrência limitada, tamanho máximo de resposta, limite de parâmetros e cancelamento de requisições.
6. **CORS:** permitir somente a origem HTTPS oficial da PWA quando ela for definida. Não usar `*` com credenciais. Não ampliar o CORS do Worker de telemetria para servir como API de catálogo.
7. **Privacidade:** não registrar títulos pesquisados, IDs de conteúdo, URLs completas de addons, tokens ou cabeçalhos sensíveis. Telemetria continua opt-in e separada.
8. **Cache:** cache compartilhado apenas para respostas públicas e normalizadas; nunca armazenar dados pessoais, credenciais, respostas privadas ou streams.
9. **Erros:** retornar erros genéricos ao cliente; detalhes técnicos ficam em logs sanitizados e com retenção curta.
10. **Testes:** cobrir hosts privados/literais, DNS rebinding, redirects, respostas enormes, timeout, rate limit, CORS indevido, JSON inválido e upstream indisponível.

## Por que não implementar o proxy de addons agora

Os addons são servidores externos escolhidos pelo usuário. Transformar a API em intermediária para qualquer URL faria o serviço público atuar como proxy e criaria risco de SSRF, abuso de banda e acesso a serviços internos. O cliente Rust atual consegue filtrar DNS no próprio transporte; não se deve substituir isso por uma checagem superficial no Worker.

A compatibilidade com addons personalizados fica explicitamente fora da primeira fase. Ela só poderá ser considerada quando houver um transporte servidor com resolução/conexão segura comprovável, allowlist por política, limites e testes específicos.

## Pré-requisitos antes de codificar e publicar

- Escolher o runtime de hospedagem da API e comprovar que ele permite impor as garantias de DNS/SSRF acima.
- Definir a origem HTTPS oficial da PWA e CORS estrito.
- Escolher provedores padrão e mapear apenas as rotas necessárias para catálogo/metadados.
- Criar testes automatizados e uma suíte de segurança independente.
- Configurar rate limiting e observabilidade sem dados sensíveis.
- Implantar primeiro em ambiente de preview; produção, DNS e publicação exigem autorização separada.

## Estado

Este documento registra a decisão e o contrato de segurança. **Nenhum endpoint foi implementado ou publicado**, nenhuma URL de addon é encaminhada por servidor e nenhum binding, secret, DNS ou serviço Cloudflare foi alterado.
