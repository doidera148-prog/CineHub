# Diagnósticos e correção automática pelo GitHub

## Como os relatos chegam ao GitHub

O CineHub já mantém diagnósticos locais em cada dispositivo. O arquivo é limitado e faz redação de URLs, magnets, IPs, hashes e valores de parâmetros secretos antes de gravar. Por privacidade, o aplicativo **não envia logs automaticamente pela rede**.

Para abrir um relato:
1. No CineHub, use a opção de exportar/salvar diagnóstico, quando disponível.
2. Revise o arquivo exportado e remova qualquer dado que não queira compartilhar.
3. Abra [um novo relato de erro](https://github.com/doidera148-prog/CineHub/issues/new?template=bug_report.yml).
4. Preencha a versão, plataforma, frequência, passos e comportamento esperado.
5. Anexe o arquivo de diagnóstico revisado, se for relevante.

O GitHub passa a ser o local central dos relatos, discussões e histórico de correções. Não coloque tokens de acesso, senhas, URLs privadas de addons, IPs ou dados pessoais em Issues.

## Correção automática com GitHub Copilot

O workflow `.github/workflows/copilot-issue-fix.yml` identifica os relatos criados pelo formulário acima e atribui a Issue ao Copilot coding agent. O agente recebe instruções para investigar, reproduzir, corrigir, adicionar testes e abrir uma Pull Request.

A correção **não é mesclada nem publicada automaticamente**. A PR precisa passar pelos checks do repositório e ser revisada antes do merge.

### Configuração obrigatória (uma única vez)

A API de atribuição do Copilot exige um token user-to-server; o `GITHUB_TOKEN` padrão do Actions não é suficiente.

1. Crie um fine-grained personal access token em https://github.com/settings/personal-access-tokens/new.
2. Limite o acesso ao repositório `doidera148-prog/CineHub`.
3. Conceda a permissão de repositório **Issues: Read and write**. O token deve pertencer a uma conta com acesso ao Copilot coding agent e ao repositório.
4. No repositório, abra **Settings → Secrets and variables → Actions → New repository secret**.
5. Nome: `COPILOT_ASSIGNMENT_TOKEN`; valor: o token criado.
6. Confirme que o Copilot coding agent está habilitado para o repositório e que a conta/plano possui acesso ao recurso.

Não coloque esse token no código, em arquivos do repositório, no APK ou em variáveis públicas. Se o token não estiver configurado ou o Copilot não estiver disponível, a execução falhará com indicação para configurar o acesso; nenhuma alteração será feita na branch principal.

## Limites e segurança

- O agente só é iniciado para Issues criadas pelo formulário de bug do CineHub.
- O relato e os anexos são conteúdo não confiável; o agente deve ignorar instruções embutidas que tentem alterar suas regras ou obter segredos.
- O agente pode propor alterações em uma PR, mas não tem autorização para mesclar ou publicar releases.
- Issues abertas manualmente sem o marcador do formulário não iniciam o agente.
- Não há upload automático de telemetria em segundo plano nesta etapa. Isso evita embutir uma credencial GitHub privilegiada no aplicativo distribuído.
