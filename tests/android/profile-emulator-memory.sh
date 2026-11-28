#!/usr/bin/env bash
# Mede o processo Android em um Google TV Emulator configurado em modo low-RAM.
# Uso: bash tests/android/profile-emulator-memory.sh [duracao_segundos] [intervalo_segundos] [diretorio_saida]
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=tests/android/adb-shell-retry.sh
source "$SCRIPT_DIR/adb-shell-retry.sh"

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
adb_shell() { adb_shell_checked "$SERIAL" "$1" "${2:-retry}"; }

IS_EMULATOR="$(adb_shell "getprop ro.kernel.qemu" | tr -d '\r')"
LOW_RAM="$(adb_shell "getprop ro.config.low_ram" | tr -d '\r')"
if [ "$IS_EMULATOR" != "1" ]; then
  echo "ERRO: o alvo ADB não é um Android Emulator." >&2
  exit 1
fi
if package_path="$(adb_shell "pm path $PACKAGE" 2>/dev/null)"; then
  :
else
  adb_status=$?
  echo "ERRO: não foi possível consultar o pacote pelo ADB (status=$adb_status)." >&2
  exit 1
fi
if ! grep -q '^package:' <<< "$(printf '%s\\n' "$package_path" | tr -d '\r')"; then
  echo "ERRO: pacote $PACKAGE não está instalado no emulador." >&2
  exit 1
fi

mkdir -p "$OUTPUT_DIR"
OUTPUT_DIR="$(cd "$OUTPUT_DIR" && pwd)"
START_EPOCH="$(date +%s)"
SYSTEM_MEMINFO="$(adb_shell "cat /proc/meminfo")"
MEM_TOTAL_KB="$(printf '%s\n' "$SYSTEM_MEMINFO" | awk '/MemTotal:/ { print $2; exit }')"
if ! [[ "$MEM_TOTAL_KB" =~ ^[0-9]+$ ]] || [ "$MEM_TOTAL_KB" -lt 900000 ] || [ "$MEM_TOTAL_KB" -gt 1800000 ]; then
  echo "ERRO: MemTotal fora do perfil esperado de 1,5 GiB: ${MEM_TOTAL_KB:-ausente} KiB." >&2
  exit 1
fi
{
  echo "package=$PACKAGE"
  echo "device_type=android_emulator"
  echo "manufacturer=$(adb_shell "getprop ro.product.manufacturer" | tr -d '\r')"
  echo "model=$(adb_shell "getprop ro.product.model" | tr -d '\r')"
  echo "android_release=$(adb_shell "getprop ro.build.version.release" | tr -d '\r')"
  echo "sdk=$(adb_shell "getprop ro.build.version.sdk" | tr -d '\r')"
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

diagnose_adb_failure() {
  local stage="$1"
  {
    echo "failure=adb_transport_unavailable:$stage"
    echo "timestamp_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "===== ADB devices ====="
    adb devices -l 2>&1 || true
    echo "===== host-side logcat ====="
    adb_cmd logcat -d -b all -v threadtime -t 500 2>&1 || true
  } > "$OUTPUT_DIR/adb-failure-diagnostics.txt"
  cat "$OUTPUT_DIR/adb-failure-diagnostics.txt" >&2
  exit 1
}

diagnose_shell_command_failure() {
  local stage="$1"
  local status="$2"
  {
    echo "failure=android_shell_command_failed:$stage"
    echo "status=$status"
    echo "timestamp_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "===== ADB devices ====="
    adb devices -l 2>&1 || true
    echo "===== host-side logcat ====="
    adb_cmd logcat -d -b all -v threadtime -t 500 2>&1 || true
  } > "$OUTPUT_DIR/android-shell-command-failure.txt"
  cat "$OUTPUT_DIR/android-shell-command-failure.txt" >&2
  exit 1
}

# Ações com efeito colateral usam uma única tentativa: se a resposta ADB
# se perder depois de o Android executar o comando, não repetimos o efeito.
adb_action() {
  local stage="$1"
  local command="$2"
  local output="" status=0
  if output="$(adb_shell_checked "$SERIAL" "$command" once)"; then
    if [ -n "$output" ]; then
      printf '%s\n' "$output"
    fi
    return 0
  else
    status=$?
  fi
  if [ "$status" -eq 125 ]; then
    diagnose_adb_failure "$stage (transporte ADB após execução one-shot)"
  fi
  diagnose_shell_command_failure "$stage" "$status"
}

ensure_app_running() {
  local stage="$1"
  local app_pid="" adb_status=0
  if app_pid="$(adb_shell "pidof $PACKAGE" 2>/dev/null)"; then
    :
  else
    adb_status=$?
    if [ "$adb_status" -ne 1 ]; then
      diagnose_adb_failure "$stage (status=$adb_status)"
    fi
  fi
  if [ -z "$app_pid" ]; then
    diagnose_failure "CineHub não permaneceu ativo: $stage"
  fi
  record_event "$SAMPLE" "process_alive:$stage:pid=$app_pid"
}

launch_app() {
  adb_action "launch CineHub" "monkey -p $PACKAGE -c android.intent.category.LEANBACK_LAUNCHER -v 1"
  sleep 8
  ensure_app_running "após abrir o launcher"
}

capture_sample() {
  local sample="$1"
  local timestamp snapshot pss rss available pid elapsed system_meminfo adb_status=0
  timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
  snapshot="$OUTPUT_DIR/meminfo-$sample-$timestamp.txt"
  if adb_shell "dumpsys meminfo $PACKAGE" > "$snapshot" 2>&1; then
    :
  else
    adb_status=$?
    if [ "$adb_status" -eq 125 ]; then
      diagnose_adb_failure "dumpsys meminfo na amostra $sample"
    fi
    echo "::error::dumpsys meminfo falhou na amostra $sample (status=$adb_status); a amostra não será considerada válida." >&2
    exit 1
  fi
  pss="$(sed -nE 's/.*TOTAL PSS:[[:space:]]*([0-9,]+).*/\1/p' "$snapshot" | head -n 1 | tr -d ',')"
  rss="$(sed -nE 's/.*TOTAL RSS:[[:space:]]*([0-9,]+).*/\1/p' "$snapshot" | head -n 1 | tr -d ',')"
  if system_meminfo="$(adb_shell "cat /proc/meminfo")"; then
    :
  else
    adb_status=$?
    diagnose_adb_failure "captura da memória do sistema (status=$adb_status)"
  fi
  available="$(printf '%s\n' "$system_meminfo" | awk '/MemAvailable:/ { print $2; exit }')"
  if pid="$(adb_shell "pidof $PACKAGE")"; then
    :
  else
    adb_status=$?
    if [ "$adb_status" -eq 1 ]; then
      diagnose_failure "CineHub encerrou durante a amostra $sample"
    fi
    diagnose_adb_failure "consulta de PID na amostra $sample (status=$adb_status)"
  fi
  elapsed="$(($(date +%s) - START_EPOCH))"
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
    "$sample" "$timestamp" "$elapsed" "$pid" "$pss" "$rss" "$available" "$(basename "$snapshot")" \
    >> "$OUTPUT_DIR/samples.tsv"
  record_event "$sample" "memory_snapshot"
}

SAMPLE=0
app_pid=""
if app_pid="$(adb_shell "pidof $PACKAGE" 2>/dev/null)"; then
  :
else
  adb_status=$?
  if [ "$adb_status" -ne 1 ]; then
    diagnose_adb_failure "verificação inicial do processo (status=$adb_status)"
  fi
fi
if [ -z "$app_pid" ]; then
  launch_app
fi
record_event 0 "profile_start"

SAMPLE_COUNT=$(((DURATION_SECONDS + INTERVAL_SECONDS - 1) / INTERVAL_SECONDS))
for sample in $(seq 1 "$SAMPLE_COUNT"); do
  SAMPLE="$sample"
  case "$sample" in
    3)
      key=19
      adb_action "D-pad keycode=$key" "input keyevent $key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    6)
      key=20
      adb_action "D-pad keycode=$key" "input keyevent $key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    9)
      key=21
      adb_action "D-pad keycode=$key" "input keyevent $key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    12)
      key=22
      adb_action "D-pad keycode=$key" "input keyevent $key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    8)
      adb_action "trim RUNNING_MODERATE" "am send-trim-memory $PACKAGE RUNNING_MODERATE"
      record_event "$sample" "trim_memory:RUNNING_MODERATE"
      ensure_app_running "após trim RUNNING_MODERATE"
      ;;
    15)
      key=23
      adb_action "D-pad keycode=$key" "input keyevent $key"
      record_event "$sample" "dpad_keyevent:$key"
      ensure_app_running "após D-pad keycode=$key"
      ;;
    18)
      adb_action "Home keyevent" "input keyevent 3"
      sleep 2
      ensure_app_running "em background"
      adb_action "trim BACKGROUND" "am send-trim-memory $PACKAGE BACKGROUND"
      record_event "$sample" "trim_memory:BACKGROUND"
      adb_action "trim COMPLETE" "am send-trim-memory $PACKAGE COMPLETE"
      record_event "$sample" "trim_memory:COMPLETE"
      launch_app
      ;;
    24|30)
      adb_action "force-stop CineHub" "am force-stop $PACKAGE"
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
