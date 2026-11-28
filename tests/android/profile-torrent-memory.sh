#!/usr/bin/env bash
# Captura PSS/RSS e estado térmico do CineHub durante testes manuais de torrent.
# Uso: bash tests/android/profile-torrent-memory.sh [duracao_segundos] [intervalo_segundos] [diretorio_saida]
set -euo pipefail

PACKAGE="com.cinehub.app"
DURATION_SECONDS="${1:-600}"
INTERVAL_SECONDS="${2:-5}"
OUTPUT_DIR="${3:-artifacts/android-torrent-profile-$(date -u +%Y%m%dT%H%M%SZ)}"

if ! command -v adb >/dev/null 2>&1; then
  echo "ERRO: adb não encontrado no PATH." >&2
  exit 1
fi
if ! [[ "$DURATION_SECONDS" =~ ^[1-9][0-9]*$ ]] || ! [[ "$INTERVAL_SECONDS" =~ ^[1-9][0-9]*$ ]]; then
  echo "Uso: $0 [duracao_segundos>0] [intervalo_segundos>0] [diretorio_saida]" >&2
  exit 2
fi
if [[ "$(adb get-state 2>/dev/null || true)" != "device" ]]; then
  echo "ERRO: conecte exatamente um dispositivo Android autorizado via adb." >&2
  exit 1
fi
if ! adb shell pm path "$PACKAGE" 2>/dev/null | tr -d '\r' | grep -q '^package:'; then
  echo "ERRO: pacote $PACKAGE não está instalado no dispositivo." >&2
  exit 1
fi

mkdir -p "$OUTPUT_DIR"
OUTPUT_DIR="$(cd "$OUTPUT_DIR" && pwd)"
start_epoch=$(date +%s)
{
  echo "package=$PACKAGE"
  echo "duration_seconds=$DURATION_SECONDS"
  echo "interval_seconds=$INTERVAL_SECONDS"
  echo "started_epoch=$start_epoch"
  echo "started_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "device=$(adb shell getprop ro.product.manufacturer | tr -d '\r') $(adb shell getprop ro.product.model | tr -d '\r')"
  echo "android_release=$(adb shell getprop ro.build.version.release | tr -d '\r')"
  echo "sdk=$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
} > "$OUTPUT_DIR/metadata.txt"

echo "Capturando $PACKAGE por ${DURATION_SECONDS}s; saída: $OUTPUT_DIR"
end_epoch=$((start_epoch + DURATION_SECONDS))
sample=0

while (( $(date +%s) < end_epoch )); do
  sample=$((sample + 1))
  timestamp=$(date -u +%Y%m%dT%H%M%SZ)
  snapshot="$OUTPUT_DIR/meminfo-$sample-$timestamp.txt"
  {
    echo "timestamp_utc=$timestamp"
    echo "host_elapsed_seconds=$(($(date +%s) - start_epoch))"
    echo "---- pidof ----"
    adb shell pidof "$PACKAGE" 2>&1 || true
    echo "---- dumpsys meminfo ----"
    adb shell dumpsys meminfo "$PACKAGE" 2>&1 || true
  } > "$snapshot"
  printf 'sample=%s timestamp=%s file=%s\n' "$sample" "$timestamp" "$(basename "$snapshot")" >> "$OUTPUT_DIR/index.txt"
  sleep "$INTERVAL_SECONDS"
done

{
  echo "finished_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "samples=$sample"
  echo "---- thermalservice ----"
  adb shell dumpsys thermalservice 2>&1 || true
  echo "---- cpuinfo ----"
  adb shell dumpsys cpuinfo 2>&1 || true
  echo "---- recent error logcat ----"
  adb logcat -d -v threadtime -t 5000 '*:E' 2>&1 || true
} > "$OUTPUT_DIR/final-diagnostics.txt"

echo "Captura concluída: $OUTPUT_DIR"
echo "Use mark-torrent-profile-phase.sh em outro terminal para marcar cada etapa da captura."
