# Arquitetura da API web do CineHub (PWA)

## Restrição de custo

A API da PWA deve operar sem contratação de plano, cobrança por uso ou dependência de Containers. GitHub Pages hospeda apenas arquivos estáticos e não executa backend Rust.

A proposta anterior de executar Rust em Cloudflare Containers foi descartada porque Containers exigem Workers Paid nesta conta. Não fazer upgrade.

## Primeira etapa: sem API pública

A primeira entrega gratuita deve limitar-se à interface estática, instalação PWA, navegação compatível e armazenamento local. Não simular respostas de catálogo nem declarar recursos Tauri como funcionais no Safari.

O backend atual está acoplado ao processo nativo: AppState, armazenamento em arquivo, cliente reqwest e comandos Tauri são inicializados em src-tauri/src/lib.rs. O cliente de addons em src-tauri/src/addon.rs contém validações de rede que não podem ser presumidas equivalentes em JavaScript/Workers.

## Possível etapa futura: Cloudflare Worker Free

Um Worker Free poderá ser avaliado somente como gateway estreito para operações públicas de catálogos padrão e metadados. Essa opção não reutiliza diretamente o backend Rust e só será aceita após revisão de segurança e confirmação das cotas/custos vigentes.

Rotas candidatas:

- GET /v1/catalogs/{kind}
- GET /v1/catalogs/{kind}/{catalogId}
- GET /v1/meta/{kind}/{contentId}
- GET /health

Regras obrigatórias:

1. Upstreams e caminhos mapeados no código do servidor; cliente não escolhe host, esquema, porta ou URL.
2. Sem /proxy?url=, sem URL de addon fornecida pelo usuário e sem encaminhamento genérico.
3. Redirects manuais; validar cada destino contra allowlist exata e limite pequeno de saltos.
4. HTTPS obrigatório; bloquear IP literal, localhost, redes privadas, link-local e protocolos/portas não permitidos.
5. Validar parâmetros, tipo de conteúdo, status, JSON e tamanho máximo.
6. Timeout, concorrência e rate limit compatíveis com as cotas gratuitas; falhar fechado ao exceder limites.
7. CORS somente para a origem HTTPS exata da PWA, sem \* com credenciais.
8. Não registrar buscas, títulos, IDs de conteúdo, URLs de addons, tokens ou cabeçalhos sensíveis.
9. Cache apenas para respostas públicas e normalizadas; nunca mídia, streams, dados pessoais ou respostas privadas.
10. Testar redirects, DNS/SSRF, payload excessivo, CORS, rate limit e upstream indisponível.

Uma validação DNS anterior a fetch não deve ser apresentada como proteção completa contra DNS rebinding se o runtime não permitir fixar a conexão ao IP validado. Nesse caso, manter apenas upstreams fixos e redirects desativados ou rejeitar a operação.

## Fora do escopo gratuito inicial

- Addons personalizados e destinos arbitrários escolhidos pelo usuário.
- Proxy genérico de streams.
- Torrent, filesystem e integrações nativas.
- Backend Rust hospedado em serviço pago.
- Sincronização de biblioteca/histórico em nuvem.

A reprodução no Safari só poderá ser habilitada para URLs e formatos compatíveis com HTML5/Safari e com autorização de origem; nunca prometer suporte universal.

## Critérios de aceite

- A interface estática funciona sob subpath do GitHub Pages.
- Ausência de Tauri é tratada sem exceções ou falsas confirmações.
- Recursos indisponíveis aparecem claramente desabilitados.
- Nenhum segredo é enviado ao navegador.
- Nenhum endpoint aceita destino de rede do cliente.
- API só é ativada após comprovar segurança e operação dentro do plano gratuito, sem cobrança.

## Estado

Nenhum endpoint foi implementado ou publicado. Nenhum Worker, Container, binding, secret, DNS ou serviço de hospedagem foi alterado.
