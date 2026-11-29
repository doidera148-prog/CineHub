# Stable release watchdog

O workflow principal mantém um único agendamento nativo do GitHub Actions: **03:37 em `America/Maceio`**. O evento externo é uma contingência para o caso de o GitHub não criar a execução `schedule`.

## Como funciona

1. O `schedule` diário tenta publicar Stable depois de todos os jobs obrigatórios passarem.
2. Um agendador externo envia `repository_dispatch` diariamente às **05:00 em `America/Maceio`** com o evento `stable-watchdog`.
3. O mesmo workflow verifica commits desde a última Stable. Se a Stable do dia já foi publicada, a execução termina no job `prepare-release` e não inicia os builds.
4. Se a execução agendada foi perdida ou falhou antes de publicar, o fallback executa os testes e pode publicar a Stable.
5. A concorrência agrupa `schedule` e `repository_dispatch` sem cancelar uma execução em andamento. O job `release` tem um bloqueio próprio e repete a verificação de ancestralidade/commits imediatamente antes da publicação, evitando duas Stable para o mesmo commit.

O watchdog é externo: não depende do agendador `schedule` do GitHub Actions. O repositório apenas recebe o evento de contingência.

## Configurar o agendador externo

Use um serviço de cron HTTP independente e programe uma requisição diária para **05:00, fuso `America/Maceio`**.

Crie um Fine-grained Personal Access Token ou GitHub App installation token restrito a este repositório, com **Contents: Read and write**. Guarde-o como segredo no serviço externo; não o coloque em arquivos do repositório, workflow ou URL.

Requisição:

```http
POST https://api.github.com/repos/doidera148-prog/CineHub/dispatches
Accept: application/vnd.github+json
Authorization: Bearer <TOKEN_GUARDADO_NO_SERVICO>
X-GitHub-Api-Version: 2022-11-28
Content-Type: application/json

{
  "event_type": "stable-watchdog",
  "client_payload": {
    "source": "external-scheduler"
  }
}
```

Uma resposta HTTP **204** confirma que o GitHub aceitou o evento. Isso não significa que uma Stable foi publicada: os testes e os gates do workflow continuam obrigatórios.

## Teste manual

É possível enviar a mesma requisição manualmente para validar o fallback. Antes do teste, confira o histórico em [GitHub Actions](https://github.com/doidera148-prog/CineHub/actions).

## Segurança e idempotência

- O token externo precisa apenas criar o evento do repositório; o job usa o `GITHUB_TOKEN` com as permissões mínimas do workflow.
- O fallback não ignora testes, não força uma versão e não publica quando não há commits novos desde a última Stable.
- Uma falha da consulta ao GitHub, da validação de ancestralidade ou de qualquer job bloqueia a publicação.
- O fallback não cria uma segunda agenda nativa no GitHub, evitando depender do agendador que pode perder eventos.

A referência da API é a documentação oficial de [Create a repository dispatch event](https://docs.github.com/en/rest/repos/repos#create-a-repository-dispatch-event).
