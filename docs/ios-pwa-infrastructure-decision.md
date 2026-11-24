# Decisão de infraestrutura da API web do CineHub

Data da avaliação: 24/11/2026

## Decisão técnica

**Alvo recomendado: Cloudflare Workers + Cloudflare Containers**, com a API HTTP em um Worker e o serviço Rust em um Container. O Container é o lugar adequado para reaproveitar o backend Rust e suas regras de validação, em vez de reimplementar o protocolo de addons em JavaScript sem equivalência comprovada.

O Worker fica responsável por:
- receber e validar as rotas públicas da PWA;
- aplicar CORS de origem exata, limites de requisição e rate limiting;
- encaminhar somente as operações internas previstas para o Container;
- não aceitar URL, host, esquema, porta ou destino de rede fornecido pelo cliente.

O Container Rust fica responsável por:
- mapear IDs lógicos de provedores para uma lista fixa de upstreams;
- construir as rotas Stremio a partir de segmentos e parâmetros validados;
- buscar manifestos, catálogos e metadados;
- validar status, tipo de conteúdo, JSON e tamanho máximo;
- aplicar timeout, concorrência, cache e cancelamento;
- reutilizar as estruturas do módulo `addon.rs` sempre que compatível.

## Política de saída de rede

A configuração de produção deve usar o mecanismo de outbound interception de Containers:

1. Iniciar com `enableInternet = false`.
2. Registrar interceptadores apenas para hosts HTTPS exatos dos provedores aprovados.
3. Não usar curingas de subdomínio na primeira versão.
4. O interceptador deve verificar novamente o hostname e o método HTTP antes de encaminhar.
5. Redirecionamentos devem ser manuais e limitados; cada novo host precisa passar pela mesma allowlist.
6. Qualquer host não registrado, IP literal, porta não permitida ou protocolo diferente de HTTPS deve falhar fechado.
7. Não habilitar egress geral, sockets arbitrários, SSH público ou acesso a redes privadas.
8. Testar no runtime real se o resolvedor DNS personalizado do Rust e o outbound interception funcionam juntos. Não presumir que a conexão chega diretamente ao IP resolvido pelo Rust: a camada de interceptação pode encaminhar a requisição por um Worker. A garantia final precisa ser demonstrada com testes de DNS, SNI, redirects e destinos privados.

Hosts candidatos iniciais, derivados dos addons padrão já instalados pelo aplicativo:
- `v3-cinemeta.strem.io`
- `1fe84bc728af-stremio-anime-catalogs.baby-beamup.club`

Esses hosts ainda precisam passar por teste de disponibilidade, TLS, comportamento de redirects e validação do contrato antes de entrar na allowlist de produção. Não aceitar addons personalizados nesta fase.

## Estado da conta Cloudflare

A conexão autenticada identifica uma única conta Cloudflare. A consulta somente de leitura à API de Containers retornou HTTP 401 com a mensagem explícita de que o acesso a Containers exige o plano Workers Paid.

Consequências:
- Containers não estão habilitados para implantação nesta conta no estado atual.
- Nenhuma aplicação, imagem, namespace, binding ou recurso foi criado.
- Nenhuma alteração de plano ou cobrança foi realizada.
- Não solicitar nem executar upgrade automaticamente.

A documentação de preços consultada informa que o Workers Paid custa US$ 5/mês e inclui cotas mensais de Containers; uso excedente pode gerar cobrança. A documentação de Containers também informa que snapshots estão sem custo durante a beta pública. O custo real depende do uso e deve ser revisto antes de qualquer ativação.

## Alternativas avaliadas

### Worker puro
Não escolhido como backend principal nesta etapa. É simples para endpoints e validação HTTP, mas não reaproveita diretamente o cliente Rust e suas garantias de DNS/conexão. Poderá continuar como gateway fino.

### Hospedagem externa de Rust
Tecnicamente possível, mas exigiria selecionar, contratar e proteger outro provedor, manter deploy, firewall de saída, logs, atualizações e disponibilidade. Não foi criada conta nem contratado serviço externo.

### Cloudflare Containers
É o melhor encaixe com o backend Rust existente e oferece controle de saída por host com bloqueio por padrão. Está tecnicamente escolhido, mas bloqueado pela exigência de Workers Paid e ainda depende de prova de integração egress/DNS antes de ser considerado seguro para produção.

## Próxima sequência, sem publicação

1. Manter esta API isolada em branch e implementar um servidor Rust interno, sem endpoint público.
2. Criar testes de contrato com upstreams simulados, sem rede externa.
3. Validar em ambiente de desenvolvimento a integração do Container com outbound interception, DNS, TLS/SNI e redirects.
4. Antes de habilitar Containers, solicitar autorização explícita para eventual mudança de plano/custo.
5. Depois de aprovado, criar somente ambiente de preview com allowlist mínima e CORS de origem HTTPS específica.
6. Só após testes de segurança e aprovação separada considerar produção, domínio e DNS.

## Estado desta decisão

Este documento registra a escolha e as restrições encontradas. **Nenhum serviço ou endpoint foi implementado ou publicado.** A conta não foi atualizada, nenhum plano foi alterado e nenhum recurso Cloudflare foi criado.
