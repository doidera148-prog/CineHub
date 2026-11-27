# Canais de atualização do CineHub

O CineHub publica dois canais separados no GitHub Releases.

## Estável

- Tag: `build-<run_number>`
- Release GitHub: normal (não prerelease).
- Publicação: execução agendada diária às 18h de Brasília.
- Fonte do atualizador Android: endpoint `/releases/latest`.
- Só publica quando todos os jobs obrigatórios de teste e build passam.
- Não publica se não houver commits desde a última release estável.

## Beta

- Tag: `beta-build-<run_number>`
- Release GitHub: prerelease.
- Publicação: push na `main`, depois de todos os jobs obrigatórios passarem.
- Fonte do atualizador Android: releases prerelease com tag `beta-build-*`; escolhe o maior build number.
- Destinado a testes antecipados; pode conter regressões.

## Android

Em Configurações → Atualizações, o usuário escolhe Estável (padrão) ou Beta. A preferência e os resultados pendentes são armazenados localmente e separados por canal. O atualizador reconsulta o canal selecionado antes do download, valida tag, versionCode, tamanho, SHA-256, pacote e certificado de assinatura. A instalação continua exigindo confirmação no instalador do Android.

O versionCode usa o número global de execução do workflow, compartilhado pelos dois canais, para manter builds posteriores maiores que os anteriores. Como o Android não permite downgrade normal, depois de instalar uma Beta mais recente, a volta para Estável só será oferecida quando uma release estável posterior tiver versionCode maior.

## Retenção

Cada canal mantém as 10 releases mais recentes. A limpeza de Beta não remove releases estáveis, e vice-versa.

## Segurança operacional

- Pull requests apenas validam; não publicam releases.
- Pushes na `main` publicam somente Beta.
- Apenas o cron publica Estável automaticamente.
- `workflow_dispatch` executa validação/build, mas não publica.
- Nenhum canal instala silenciosamente; o usuário confirma a instalação.
