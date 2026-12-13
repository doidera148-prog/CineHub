# CineHub Telemetry Worker

Endpoint intermediário entre os clientes CineHub e o GitHub. A chave privada da GitHub App permanece exclusivamente nos secrets do Cloudflare Worker.

## Privacidade e segurança

- O envio remoto depende de consentimento explícito, salvo localmente e revogável em Configurações → Dados e privacidade. Se a escolha não puder ser salva, o envio permanece desativado.
- O cliente envia categorias técnicas fixas, subsistema, tipo de falha, severidade, origem diagnóstica, tipo de erro, grupo de operação, duração limitada quando aplicável, versão e plataforma. Subsistema/tipo/severidade são enums fechados; nunca envia mensagem bruta, título assistido, histórico, addon, URL, magnet, arquivo, stack trace, caminho local ou argumento de comando.
- Para limitar abusos, o Worker recebe o IP de conexão do Cloudflare, calcula um hash SHA-256 combinado com o minuto atual e usa somente esse hash como chave de rate limit no KV. A chave expira em até 120 segundos; o IP não é armazenado no KV nem incluído na Issue do GitHub. A infraestrutura Cloudflare pode processar metadados de conexão conforme seus próprios controles e políticas.
- Aceita somente eventos, plataformas e metadados diagnósticos permitidos; não aceita logs brutos nem anexos. Clientes antigos sem os campos novos recebem valores genéricos por compatibilidade.
- Sanitiza URLs, magnets, IPs, hashes e valores de credenciais.
- Limita o corpo a 8 KiB e a taxa a 10 requisições por IP/minuto (KV). O rate limit com KV é uma proteção básica e não é atômico sob concorrência; não deve ser tratado como barreira contra abuso distribuído.
- Coordena cada fingerprint por um Durable Object (disponível no plano gratuito), serializando entregas concorrentes entre isolates antes de consultar/criar Issues. O KV continua armazenando a janela de deduplicação por 30 dias. Cada repetição atualiza `count` e `lastSeen` e mantém `firstSeen` e o número da Issue. Antes de criar uma Issue, consulta o marcador de fingerprint no GitHub até três vezes (com pequenas esperas) para tolerar atraso de indexação e recuperar uma criação anterior cuja gravação KV tenha falhado; se a busca estiver indisponível, falha de forma segura e não cria uma Issue às cegas. O Durable Object elimina a corrida normal entre requisições concorrentes do mesmo fingerprint. Se a execução for interrompida após criar a Issue e antes de persistir o KV, a busca pelo marcador tenta recuperá-la na próxima entrega; como a busca do GitHub pode atrasar a indexação, a garantia permanece best-effort em falhas abruptas.
- Usa token de instalação de GitHub App de curta duração; nenhum PAT fica no cliente.
- Não executa código enviado pelo dispositivo e não faz merge nem publica releases.
- Em falhas upstream, registra somente a etapa e o status HTTP, sem registrar credenciais ou payload.

## Entrega e repetição

O cliente verifica o status HTTP. Repetições de rede, HTTP 429 e erros 5xx recebem no máximo duas novas tentativas, com espera limitada a 60 segundos (respeitando `Retry-After` do Worker); erros 4xx permanentes não são repetidos. O Worker devolve `Retry-After` em respostas 429. A interface não aguarda a telemetria para continuar funcionando.

As repetições são coordenadas por um Durable Object por fingerprint, que serializa entregas concorrentes entre isolates. A busca no GitHub continua como recuperação após falhas parciais entre a criação da Issue e a persistência KV. Não há promessa de exatamente uma vez em falhas abruptas e atrasos de indexação.

## Configuração

1. Crie uma Cloudflare KV namespace e substitua o ID em wrangler.toml.
2. Crie uma GitHub App para o repositório CineHub com permissão de repositório Issues: Read and write. Não conceda Contents, Actions, Administration ou Pull requests.
3. Instale a App somente em doidera148-prog/CineHub.
4. Configure os secrets do Worker: GITHUB_APP_ID, GITHUB_APP_PRIVATE_KEY e GITHUB_INSTALLATION_ID.
5. Publique com Wrangler: npx wrangler deploy.
6. Verifique https://SEU-WORKER.workers.dev/health.

Não coloque os valores dos secrets em commits, Issues ou mensagens. O cliente CineHub usa o endpoint publicado `https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events`. Mantenha `ALLOWED_ORIGINS` alinhado às origens Tauri usadas nos builds.

## Taxonomia global de diagnóstico

O catálogo de diagnóstico não é exclusivo do ExoPlayer. Os campos `component`, `operation`, `phase` e `code_ref` são enums fechados validados no cliente e novamente no Worker.

Componentes nativos são separados por domínio: catálogo, addons, reprodução, torrent, atualizador, armazenamento, pesquisa, diagnósticos e backend genérico. A camada web também possui categorias para catálogo, addons, pesquisa, armazenamento, atualizador, rede, runtime e carregamento de recursos. Operações incluem rede, permissões, configuração e backend, além dos domínios já existentes. Etapas padronizadas permitem registrar validação, início de requisição, validação de resposta, parsing, persistência, checagem de permissão, inicialização e encerramento.

A ponte Tauri classifica comandos por grupos fixos sem enviar o nome do comando ou seus argumentos. No grupo de addons, `list_addons`, `check_addon_manifest`, `install_addon` e `remove_addon` possuem etapas e referências de código próprias, mas somente esses enums fixos são enviados. O componente é derivado do grupo, evitando rotular toda falha como player Android. A API `CineHubTelemetry.report(level, details)` oferece uma entrada estruturada para novos subsistemas; valores fora das listas permitidas viram `unknown`. O Worker só aceita os enums conhecidos e continua aplicando compatibilidade para clientes antigos.

As referências de código continuam sendo identificadores simbólicos aprovados. Até que um ponto de captura seja instrumentado e mapeado contra o código real, a localização é apresentada como genérica; não se inventam caminhos ou funções.

## Diagnóstico operacional

Consulte os logs do Worker no Cloudflare Dashboard. O evento `telemetry_upstream_failed` informa somente a etapa e o status HTTP. A Issue de telemetria exibe evento, subsistema, tipo de falha, severidade, origem diagnóstica, tipo de erro, grupo de operação, duração quando aplicável, versão, plataforma, primeira ocorrência, última ocorrência e contagem de repetições para ajudar a separar falhas de player, torrent, catálogo, atualizador, armazenamento, ponte nativa, recursos da interface e lentidão. Falhas IPC são separadas por grupo de comando (catálogo, addons, player, torrent, atualizador, armazenamento, diagnósticos, pesquisa ou outros). Falhas de decoder Android identificam hardware/software quando o sistema fornece essa informação; versões anteriores à API 29 e metadados ambíguos são classificados como desconhecidos, sem inferência pelo nome do codec.

## API

POST /v1/events, JSON:

    {
      "event": "frontend.error",
      "message": "Falha ao carregar a tela",
      "version": "0.2.6",
      "platform": "android"
    }

Eventos aceitos: frontend.error, frontend.unhandled_rejection, playback.error, playback.start_failure, updater.error, catalog.error, ui.anomaly, performance.slow_operation. Subsistemas e tipos de falha aceitos são enums internos validados pelo Worker.

Plataformas aceitas: android, android-tv, windows, linux, macos, unknown.

A resposta não expõe tokens nem mensagens internas do GitHub. O consentimento explícito já está implementado no cliente; a recusa ou impossibilidade de persistir a escolha mantém o envio desativado.
