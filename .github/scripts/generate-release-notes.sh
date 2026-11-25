#!/usr/bin/env bash
set -euo pipefail

: "${GITHUB_REPOSITORY:?GITHUB_REPOSITORY ausente}"
: "${GITHUB_RUN_NUMBER:?GITHUB_RUN_NUMBER ausente}"
: "${GITHUB_SHA:?GITHUB_SHA ausente}"
: "${APP_VERSION:?APP_VERSION ausente}"

tag="build-${GITHUB_RUN_NUMBER}"
# A geração automática de notas é auxiliar; falhas da API não podem bloquear
# os artefatos já validados. // empty também trata body=null como saída vazia.
if ! gh api "repos/${GITHUB_REPOSITORY}/releases/generate-notes" \
  -f tag_name="$tag" \
  -f target_commitish="$GITHUB_SHA" \
  --jq '.body // empty' > release-notes.md; then
  echo "::warning::A API do GitHub não conseguiu gerar as notas automaticamente; usando texto padrão."
  : > release-notes.md
fi

if [ ! -s release-notes.md ]; then
  printf 'Atualização do CineHub (versão %s).\\n' "$APP_VERSION" > release-notes.md
fi

echo "Notas de lançamento preparadas para a versão: ${APP_VERSION}"
