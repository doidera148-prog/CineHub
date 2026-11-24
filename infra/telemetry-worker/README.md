# CineHub Telemetry Worker

Endpoint intermediário entre os clientes CineHub e o GitHub. A chave privada da GitHub App permanece exclusivamente nos secrets do Cloudflare Worker.

## Recursos de segurança

- Aceita somente eventos e plataformas permitidos; não aceita logs brutos nem anexos.
- Sanitiza URLs, magnets, IPs, hashes e valores de credenciais.
- Limita o corpo a 8 KiB e a taxa a 10 requisições por IP/minuto (KV); a chave temporária usa SHA-256 do IP, nunca o IP bruto, e expira em 120 segundos.
- Se o KV estiver indisponível, rejeita temporariamente a requisição em vez de aceitar eventos sem proteção.
- Não repete automaticamente envios com falha no cliente, pois a Issue pode ter sido criada antes de uma falha de resposta.
- Deduplica eventos iguais por fingerprint durante 30 dias.
- Usa token de instalação de GitHub App de curta duração; nenhum PAT fica no cliente.
- Não executa código enviado pelo dispositivo e não faz merge nem publica releases.
- Em falhas upstream, registra no log do Worker somente a etapa (installation_token ou create_issue) e o status HTTP, sem registrar credenciais ou payload.

## Configuração

1. Crie uma Cloudflare KV namespace e substitua o ID em wrangler.toml.
2. Crie uma GitHub App para o repositório CineHub com permissão de repositório Issues: Read and write. Não conceda Contents, Actions, Administration ou Pull requests.
3. Instale a App somente em doidera148-prog/CineHub.
4. Configure os secrets do Worker: GITHUB_APP_ID, GITHUB_APP_PRIVATE_KEY e GITHUB_INSTALLATION_ID.
5. Publique com Wrangler: npx wrangler deploy.
6. Verifique https://SEU-WORKER.workers.dev/health.

Não coloque os valores dos secrets em commits, Issues ou mensagens. O cliente CineHub usa o endpoint publicado `https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events`. Mantenha `ALLOWED_ORIGINS` alinhado às origens Tauri usadas nos builds.

## Diagnóstico operacional

Consulte os logs do Worker no Cloudflare Dashboard. O evento telemetry_upstream_failed informa apenas stage e reason sanitizados, suficientes para distinguir falhas na emissão do token de instalação de falhas ao criar a Issue.

## API

POST /v1/events, JSON:

    {
      "event": "frontend.error",
      "message": "Falha ao carregar a tela",
      "version": "0.2.6",
      "platform": "android"
    }

Eventos aceitos: frontend.error, frontend.unhandled_rejection, playback.error, playback.start_failure, updater.error, catalog.error, ui.anomaly, performance.slow_operation.

Plataformas aceitas: android, android-tv, windows, linux, macos, unknown.

A resposta não expõe tokens nem mensagens internas do GitHub. O limite por IP é uma proteção básica, não uma barreira contra abuso distribuído. Antes de habilitar envio em produção, implemente consentimento explícito no cliente e teste com uma instalação isolada.
