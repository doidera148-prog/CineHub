#!/usr/bin/env bash
# Registra uma fase manual na mesma linha temporal da captura de memória.
# Uso: bash tests/android/mark-torrent-profile-phase.sh <diretorio_saida> <fase> [nota]
set -euo pipefail

if [[ $# -lt 2 || $# -gt 3 ]]; then
  echo "Uso: $0 <diretorio_saida> <fase> [nota]" >&2
  exit 2
fi

OUTPUT_DIR="$1"
PHASE="$2"
NOTE="${3:-}"

if [[ ! -d "$OUTPUT_DIR" || ! -f "$OUTPUT_DIR/metadata.txt" ]]; then
  echo "ERRO: diretório de captura inválido (metadata.txt ausente)." >&2
  exit 1
fi
if ! [[ "$PHASE" =~ ^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$ ]]; then
  echo "ERRO: fase deve usar apenas letras, números, ponto, _ ou - (até 64 caracteres)." >&2
  exit 2
fi

OUTPUT_DIR="$(cd "$OUTPUT_DIR" && pwd)"
START_EPOCH="$(awk -F= '$1 == "started_epoch" { print $2; exit }' "$OUTPUT_DIR/metadata.txt")"
if ! [[ "$START_EPOCH" =~ ^[0-9]+$ ]]; then
  echo "ERRO: started_epoch ausente ou inválido em metadata.txt." >&2
  exit 1
fi

# Notas são opcionais e locais. Removemos separadores de linha/coluna para preservar o TSV.
NOTE="$(printf '%s' "$NOTE" | tr '\r\n\t' '   ' | tr -s ' ')"
NOW_EPOCH="$(date +%s)"
TIMESTAMP="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
ELAPSED="$((NOW_EPOCH - START_EPOCH))"
MARKERS="$OUTPUT_DIR/phase-markers.tsv"

if [[ ! -f "$MARKERS" ]]; then
  printf 'timestamp_utc\telapsed_seconds\tphase\tnote\n' > "$MARKERS"
fi
printf '%s\t%s\t%s\t%s\n' "$TIMESTAMP" "$ELAPSED" "$PHASE" "$NOTE" >> "$MARKERS"
printf 'Fase registrada: %s (+%ss) em %s\n' "$PHASE" "$ELAPSED" "$MARKERS"
