#!/usr/bin/env bash
# Mede o processo Android em um Google TV Emulator configurado em modo low-RAM.
# Uso: bash tests/android/profile-emulator-memory.sh [duracao_segundos] [intervalo_segundos] [diretorio_saida]
set -euo pipefail

PACKAGE="com.cinehub.app"
DURATION_SECONDS=180
INTERVAL_SECONDS=5
OUTPUT_DIR="artifacts/android-emulator-profile-$(date -u +%Y%m%dT%H%M%SZ)"

if [ "$#" -ge 1 ]; then DURATION_SECONDS="$1"; fi
if [ "$#" -ge 2 ]; then INTERVAL_SECONDS="$2"; fi
if [ "$#" -ge 3 ]; then OUTPUT_DIR="$3"; fi

if ! command -v adb >/dev/null 2>&1; then
  echo "ERRO: adb não encontrado no PATH." >&2
  exit 1
fi
if ! [[ "$DURATION_SECONDS" =~ ^[1-9][0-9]*$ ]] || ! [[ "$INTERVAL_SECONDS" =~ ^[1-9][0-9]*$ ]]; then
  echo "Uso: $0 [duracao_segundos>0] [intervalo_segundos>0] [diretorio_saida]" >&2
  exit 2
fi

SERIALS="$(adb devices | awk '$1 ~ /^emulator-/ && $2 == "device" { print $1 }')"
SERIAL_COUNT="$(printf '%s\n' "$SERIALS" | awk 'NF { count++ } END { print count+0 }')"
if [ "$SERIAL_COUNT" -ne 1 ]; then
  echo "ERRO: esperado exatamente um Android Emulator autorizado; encontrados: $SERIAL_COUNT." >&2
  adb devices -l >&2 || true
  exit 1
fi
SERIAL="$(printf '%s\n' "$SERIALS" | head -n 1)"
adb_cmd() { adb -s "$SERIAL" "$@"; }

IS_EMULATOR="$(adb_cmd shell getprop ro.kernel.qemu | tr -d '\r')"
LOW_RAM="$(adb_cmd shell getprop ro.config.low_ram | tr -d '\r')"
if [ "$IS_EMULATOR" != "1" ]; then
  echo "ERRO: o alvo ADB não é um Android Emulator." >&2
  exit 1
fi
if ! adb_cmd shell pm path "$PACKAGE" 2>/dev/null | tr -d '\r' | grep -q '^package:'; then
  echo "ERRO: pacote $PACKAGE não está instalado no emulador." >&2
  exit 1
fi

mkdir -p "$OUTPUT_DIR"
OUTPUT_DIR="$(cd "$OUTPUT_DIR" && pwd)"
START_EPOCH="$(date +%s)"
MEM_TOTAL_KB="$(adb_cmd shell cat /proc/meminfo | awk '/MemTotal:/ { print $2; exit }' | tr -d '\r')"
if ! [[ "$MEM_TOTAL_KB" =~ ^[0-9]+$ ]] || [ "$MEM_TOTAL_KB" -lt 900000 ] || [ "$MEM_TOTAL_KB" -gt 1800000 ]; then
  echo "ERRO: MemTotal fora do perfil esperado de 1,5 GiB: ${MEM_TOTAL_KB:-ausente} KiB." >&2
  exit 1
fi
{
  echo "package=$PACKAGE"
  echo "device_type=android_emulator"
  echo "manufacturer=$(adb_cmd shell getprop ro.product.manufacturer | tr -d '\r')"
  echo "model=$(adb_cmd shell getprop ro.product.model | tr -d '\r')"
  echo "android_release=$(adb_cmd shell getprop ro.build.version.release | tr -d '\r')"
  echo "sdk=$(adb_cmd shell getprop ro.build.version.sdk | tr -d '\r')"
  echo "ro.config.low_ram=$LOW_RAM"
  echo "low_ram_api_flag_verified=false"
  echo "mem_total_kb=$MEM_TOTAL_KB"
  echo "memory_profile=1536MiB_virtual_ram_with_trim_events"
  echo "duration_seconds=$DURATION_SECONDS"
  echo "interval_seconds=$INTERVAL_SECONDS"
  echo "started_epoch=$START_EPOCH"
  echo "started_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
} > "$OUTPUT_DIR/metadata.txt"
printf 'sample\ttimestamp_utc\telapsed_seconds\tpid\ttotal_pss_kb\ttotal_rss_kb\tmem_available_kb\tsnapshot\n' > "$OUTPUT_DIR/samples.tsv"
printf 'timestamp_utc\tsample\taction\n' > "$OUTPUT_DIR/events.tsv"

record_event() {
  printf '%s\t%s\t%s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$1" "$2" >> "$OUTPUT_DIR/events.tsv"
}

diagnose_failure() {
  local reason="$1"
  {
    echo "failure=$reason"
    echo "timestamp_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "pid=$(adb_cmd shell pidof "$PACKAGE" 2>&1 || true)"
    echo "===== process exit info ====="
    adb_cmd shell dumpsys activity exit-info "$PACKAGE" 2>&1 || true
    echo "===== foreground activity ====="
    adb_cmd shell dumpsys activity activities 2>&1 | grep -E 'mResumedActivity|topResumedActivity|Resumed:' || true
    echo "===== app crash / ANR logcat ====="
    adb_cmd logcat -d -b all -v threadtime -t 2000 2>&1 \
      | grep -i -E 'FATAL EXCEPTION|AndroidRuntime|am_crash|ANR in com.cinehub.app|com.cinehub.app.*(fatal|crash|exception)' \
      | tail -n 200 || true
    echo "===== emulator memory ====="
    adb_cmd shell cat /proc/meminfo 2>&1 || true
  } > "$OUTPUT_DIR/failure-diagnostics.txt"
  cat "$OUTPUT_DIR/failure-diagnostics.txt" >&2
  exit 1
}

ensure_app_running() {
  local stage="$1"
  local app_pid
  app_pid="$(adb_cmd shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
  if [ -z "$app_pid" ]; then
    diagnose_failure "CineHub não permaneceu ativo: $stage"
  fi
  record_event "$SAMPLE" "process_alive:$stage:pid=$app_pid"
}

launch_app() {
  adb_cmd shell monkey -p "$PACKAGE" -c android.intent.category.LEANBACK_LAUNCHER -v 1 >/dev/null
  sleep 8
  ensure_app_running "após abrir o launcher"
}

capture_sample() {
  local sample="$1"
  local timestamp snapshot pss rss available pid elapsed
  timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
  snapshot="$OUTPUT_DIR/meminfo-$sample-$timestamp.txt"
  adb_cmd shell dumpsys meminfo "$PACKAGE" > "$snapshot" 2>&1 || true
  pss="$(sed -nE 's/.*TOTAL PSS:[[:space:]]*([0-9,]+).*/\1/p' "$snapshot" | head -n 1 | tr -d ',')"
  rss="$(sed -nE 's/.*TOTAL RSS:[[:space:]]*([0-9,]+).*/\1/p' "$snapshot" | head -n 1 | tr -d ',')"
  available="$(adb_cmd shell cat /proc/meminfo | awk '/MemAvailable:/ { print $2; exit }' | tr -d '\r')"
  pid="$(adb_cmd shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
  elapsed="$(($(date +%s) - START_EPOCH))"
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
    "$sample" "$timestamp" "$elapsed" "$pid" "$pss" "$rss" "$available" "$(basename "$snapshot")" \
    >> "$OUTPUT_DIR/samples.tsv"
  record_event "$sample" "memory_snapshot"
}

if [ -z "$(adb_cmd shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' || true)" ]; then
  SAMPLE=0
  launch_app
fi
record_event 0 "profile_start"

SAMPLE_COUNT=$(((DURATION_SECONDS + INTERVAL_SECONDS - 1) / INTERVAL_SECONDS))
for sample in $(seq 1 "$SAMPLE_COUNT"); do
  SAMPLE="$sample"
  case "$sample" in
    3)
      key=19
      adb_cmd shell input keyevent "$key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    6)
      key=20
      adb_cmd shell input keyevent "$key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    9)
      key=21
      adb_cmd shell input keyevent "$key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    12)
      key=22
      adb_cmd shell input keyevent "$key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    8)
      adb_cmd shell am send-trim-memory "$PACKAGE" RUNNING_MODERATE
      record_event "$sample" "trim_memory:RUNNING_MODERATE"
      ensure_app_running "após trim RUNNING_MODERATE"
      ;;
    15)
      key=23
      adb_cmd shell input keyevent "$key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    18)
      adb_cmd shell input keyevent 3
      sleep 2
      ensure_app_running "em background"
      adb_cmd shell am send-trim-memory "$PACKAGE" BACKGROUND
      record_event "$sample" "trim_memory:BACKGROUND"
      adb_cmd shell am send-trim-memory "$PACKAGE" COMPLETE
      record_event "$sample" "trim_memory:COMPLETE"
      launch_app
      ;;
    24|30)
      adb_cmd shell am force-stop "$PACKAGE"
      record_event "$sample" "force_stop"
      sleep 2
      launch_app
      record_event "$sample" "relaunch"
      ;;
  esac

  capture_sample "$sample"
  sleep "$INTERVAL_SECONDS"
done

ensure_app_running "fim da captura"
{
  echo "finished_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "samples=$SAMPLE_COUNT"
  echo "===== system meminfo ====="
  adb_cmd shell cat /proc/meminfo 2>&1 || true
  echo "===== thermalservice (emulator only; not device thermal validation) ====="
  adb_cmd shell dumpsys thermalservice 2>&1 || true
  echo "===== cpuinfo ====="
  adb_cmd shell dumpsys cpuinfo 2>&1 || true
  echo "===== app exit info ====="
  adb_cmd shell dumpsys activity exit-info "$PACKAGE" 2>&1 || true
  echo "===== app crash / ANR logcat ====="
  adb_cmd logcat -d -b all -v threadtime -t 2000 2>&1 \
    | grep -i -E 'FATAL EXCEPTION|AndroidRuntime|am_crash|ANR in com.cinehub.app|com.cinehub.app.*(fatal|crash|exception)' \
    | tail -n 200 || true
} > "$OUTPUT_DIR/final-diagnostics.txt"

echo "Perfil de RAM restrita do emulador concluído: $OUTPUT_DIR"
echo "Consulte metadata.txt, samples.tsv, events.tsv e os dumps meminfo-*.txt."
