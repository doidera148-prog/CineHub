# Diagnósticos, telemetria e correção pelo GitHub

## Estado da implementação

O repositório agora contém um serviço intermediário em `infra/telemetry-worker/`. Ele recebe somente eventos técnicos permitidos, remove dados sensíveis, limita envios e cria Issues usando uma GitHub App instalada apenas no CineHub.

**A coleta automática nos aplicativos ainda não está ativada.** O Worker precisa ser publicado na conta Cloudflare do mantenedor e o endpoint precisa ser configurado no cliente junto de uma opção explícita de consentimento. Não há endpoint fictício nem credencial GitHub embutida no APK/desktop.

## Publicar o serviço de telemetria

Consulte [infra/telemetry-worker/README.md](../infra/telemetry-worker/README.md). Resumo:

1. Crie uma KV namespace no Cloudflare e configure o ID em `infra/telemetry-worker/wrangler.toml`.
2. Crie uma GitHub App exclusiva para o CineHub com somente a permissão de repositório **Issues: Read and write**.
3. Instale a App somente em `doidera148-prog/CineHub` e anote o Installation ID.
4. Configure no Worker os secrets `GITHUB_APP_ID`, `GITHUB_APP_PRIVATE_KEY` e `GITHUB_INSTALLATION_ID`.
5. Publique com Wrangler e teste o endpoint `/health` e o POST `/v1/events` antes de habilitar clientes.

A chave privada da App deve existir somente nos secrets do Cloudflare. Nunca a envie no chat, em Issues ou em commits.

O Worker aceita apenas nomes de eventos e plataformas definidos em seu código. Não aceita logs brutos nem anexos; remove URLs, magnets, IPs, hashes e valores de credenciais; limita o corpo a 8 KiB e aplica limite básico por IP. Eventos idênticos são agrupados por fingerprint por 30 dias. O endpoint é público e, portanto, a limitação de taxa não substitui monitoramento de abuso.

## Relatos manuais

O CineHub continua mantendo diagnósticos locais. Para abrir um relato:

1. Use a opção de exportar/salvar diagnóstico.
2. Revise o arquivo exportado antes de anexar.
3. Abra [um novo relato de erro](https://github.com/doidera148-prog/CineHub/issues/new?template=bug_report.yml).
4. Informe versão, plataforma, frequência, passos e comportamento esperado.

Não envie senhas, tokens, URLs privadas de addons, IPs ou dados pessoais.

## Correção automática com GitHub Copilot

O workflow `.github/workflows/copilot-issue-fix.yml` identifica Issues com o marcador específico do formulário de bug ou do Worker e tenta atribuí-las ao Copilot coding agent. Para isso, configure o secret `COPILOT_ASSIGNMENT_TOKEN` conforme a disponibilidade do Copilot coding agent na sua conta.

O agente deve investigar, testar e propor uma Pull Request. Nenhuma automação recebe permissão para mesclar PRs ou publicar releases. A PR continua sujeita aos checks e à revisão normal.

## Privacidade

- O envio automático no cliente permanecerá desligado até existir endpoint publicado e consentimento explícito nas configurações.
- Não coletar títulos assistidos, histórico, URLs de addons, magnets, IPs, tokens, senhas ou identificadores pessoais.
- Não enviar arquivos de diagnóstico completos automaticamente.
- O usuário deve poder desativar a telemetria; falha no envio nunca pode bloquear o uso do CineHub.
