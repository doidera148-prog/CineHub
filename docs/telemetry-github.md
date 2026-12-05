# Diagnósticos, telemetria e correção pelo GitHub

## Estado da implementação

O repositório agora contém um serviço intermediário em `infra/telemetry-worker/`. Ele recebe somente eventos técnicos permitidos, remove dados sensíveis, limita envios e cria Issues usando uma GitHub App instalada apenas no CineHub.

**O envio no cliente agora está implementado, mas permanece desligado por padrão.** Em Configurações → Dados e privacidade, o usuário pode ativar ou revogar o compartilhamento. Sem consentimento, nenhum evento é enviado. O cliente transmite somente categorias técnicas fixas, versão, plataforma, origem diagnóstica, tipo de erro, grupo de operação, componente, etapa e referência de código de uma lista fechada, além de duração limitada quando aplicável. Para falhas do Android ExoPlayer, os campos identificam etapas como validação de argumentos/mídia, criação do player, configuração de legendas, preparação, inicialização/decodificação do decoder e erro durante a reprodução. A referência é um identificador simbólico fixo (por exemplo, `android.exoplayer.player.prepare`), não um caminho de arquivo nem número de linha. Não transmite mensagem original, stack trace, caminhos locais, títulos assistidos, histórico, addons, URLs, magnets, IPs, arquivos ou credenciais. O envio é limitado localmente a cinco eventos por minuto. Falhas de rede, respostas HTTP 429 e erros 5xx recebem até duas novas tentativas, com esperas de 250 ms e 750 ms (ou o intervalo `Retry-After`, limitado a 60 segundos, quando informado pelo Worker). Respostas 4xx permanentes não são repetidas. O envio é assíncrono, não bloqueia a interface e é interrompido se o consentimento for revogado ou a conexão ficar indisponível antes de uma nova tentativa.

## Publicar o serviço de telemetria

Consulte [infra/telemetry-worker/README.md](../infra/telemetry-worker/README.md). Resumo:

1. Crie uma KV namespace no Cloudflare e configure o ID em `infra/telemetry-worker/wrangler.toml`.
2. Crie uma GitHub App exclusiva para o CineHub com somente a permissão de repositório **Issues: Read and write**.
3. Instale a App somente em `doidera148-prog/CineHub` e anote o Installation ID.
4. Configure no Worker os secrets `GITHUB_APP_ID`, `GITHUB_APP_PRIVATE_KEY` e `GITHUB_INSTALLATION_ID`.
5. Publique com Wrangler e teste o endpoint `/health` e o POST `/v1/events` antes de habilitar clientes.

A chave privada da App deve existir somente nos secrets do Cloudflare. Nunca a envie no chat, em Issues ou em commits.

O Worker aceita apenas nomes de eventos e plataformas definidos em seu código. Não aceita logs brutos nem anexos; remove URLs, magnets, IPs, hashes e valores de credenciais; limita o corpo a 8 KiB e aplica limite básico por IP. Eventos idênticos são agrupados por fingerprint por 30 dias. O endpoint é público e, portanto, a limitação de taxa não substitui monitoramento de abuso. O Worker usa o IP de origem somente como chave temporária de limitação de taxa no KV, com expiração de 120 segundos; ele não é incluído na Issue. A deduplicação concorrente é coordenada por Durable Objects, compatível com o plano gratuito da Cloudflare; o KV permanece como cache persistente da janela de 30 dias.

## Relatos manuais

O CineHub continua mantendo diagnósticos locais. Para abrir um relato:

1. Use a opção de exportar/salvar diagnóstico.
2. Revise o arquivo exportado antes de anexar.
3. Abra [um novo relato de erro](https://github.com/doidera148-prog/CineHub/issues/new?template=bug_report.yml).
4. Informe versão, plataforma, frequência, passos e comportamento esperado.

Não envie senhas, tokens, URLs privadas de addons, IPs ou dados pessoais.

## Correção automática com GitHub Copilot

O workflow `.github/workflows/copilot-issue-fix.yml` identifica Issues com o marcador específico do formulário de bug ou do Worker e tenta atribuí-las ao Copilot coding agent.

A API de atribuição exige um token **user-to-server**. Para um fine-grained PAT, a documentação do GitHub exige Metadata: read e Actions, Contents, Issues e Pull requests: read/write; para um classic PAT, exige o escopo `repo`. Também é necessário que o Copilot coding agent esteja disponível no plano e habilitado para o repositório. Um `HTTP 403` não identifica sozinho a causa: pode ser autorização/escopo, agente indisponível ou uma restrição de uso/conta. Se o limite de uso do Copilot tiver sido atingido, aguarde a renovação da cota ou ajuste o plano; não há correção segura por rotação automática do token. Nunca coloque o valor do token em logs ou Issues.

O agente deve investigar, testar e propor uma Pull Request. Nenhuma automação recebe permissão para mesclar PRs ou publicar releases. A PR continua sujeita aos checks e à revisão normal.

## Privacidade

- O envio no cliente fica desligado por padrão e só começa após ativação explícita em Configurações → Dados e privacidade. A escolha pode ser revogada a qualquer momento.
- Não coletar títulos assistidos, histórico, URLs de addons, magnets, IPs, tokens, senhas ou identificadores pessoais.
- Não enviar arquivos de diagnóstico completos automaticamente.
- O usuário deve poder desativar a telemetria; falha no envio nunca pode bloquear o uso do CineHub.


## Contexto técnico adicional (sem dados sensíveis)

As Issues automáticas incluem origem do diagnóstico, tipo de erro JavaScript em lista fechada, grupo de operação em lista fechada e duração em milissegundos quando aplicável. O cliente nunca envia stack trace, nome de arquivo, URL, caminho local, argumentos de comandos ou mensagem original. O Worker valida os campos e rejeita valores fora das listas ou durações fora de 0 a 600000 ms.
