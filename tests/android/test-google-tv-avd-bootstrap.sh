#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

AVD_NAME="cinehub_google_tv_api36"
SDK_DIR="$TMP_DIR/sdk"
AVD_DIR="$TMP_DIR/avd"
EVIDENCE_DIR="$TMP_DIR/evidence"
ADB_BIN_DIR="$SDK_DIR/platform-tools"
ADB_CALL_LOG="$TMP_DIR/adb-calls"
ADB_STATE_CHECK_COUNT_FILE="$TMP_DIR/adb-state-check-count"
ADB_BOOT_CHECK_COUNT_FILE="$TMP_DIR/adb-boot-check-count"
ADB_SERVICE_CHECK_COUNT_FILE="$TMP_DIR/adb-service-check-count"
ADB_KEYEVENT_LOG="$TMP_DIR/adb-keyevents"

mkdir -p \
  "$SDK_DIR/system-images/android-36/google-tv/x86_64" \
  "$AVD_DIR/$AVD_NAME.avd" \
  "$ADB_BIN_DIR"
cat >"$AVD_DIR/$AVD_NAME.avd/config.ini" <<'CONFIG'
avd.ini.encoding=UTF-8
image.sysdir.1=system-images/android-36/google-tv/x86_64/
CONFIG

cat >"$ADB_BIN_DIR/adb" <<'MOCK_ADB'
#!/usr/bin/env bash
set -euo pipefail

printf '%s\n' "$*" >>"$ADB_CALL_LOG"
case "$*" in
  "start-server")
    printf '* daemon started successfully\n'
    ;;
  "devices -l")
    printf 'List of devices attached\n'
    ;;
  "-s emulator-5554 get-state")
    count=0
    [[ ! -f "$ADB_STATE_CHECK_COUNT_FILE" ]] || count="$(cat "$ADB_STATE_CHECK_COUNT_FILE")"
    count=$((count + 1))
    printf '%s\n' "$count" >"$ADB_STATE_CHECK_COUNT_FILE"
    if [[ "${ADB_STATE_ALWAYS_OFFLINE:-false}" == true ]]; then
      printf 'error: device offline\n' >&2
      exit 1
    fi
    if [[ "${ADB_TRANSIENT_OFFLINE_FIRST_CHECK:-false}" == true && "$count" -eq 1 ]]; then
      printf 'error: device offline\n' >&2
      exit 1
    fi
    printf 'device\n'
    ;;
  "-s emulator-5554 shell getprop sys.boot_completed")
    count=0
    [[ ! -f "$ADB_BOOT_CHECK_COUNT_FILE" ]] || count="$(cat "$ADB_BOOT_CHECK_COUNT_FILE")"
    count=$((count + 1))
    printf '%s\n' "$count" >"$ADB_BOOT_CHECK_COUNT_FILE"
    printf '1\n'
    ;;
  "-s emulator-5554 shell service check input")
    count=0
    [[ ! -f "$ADB_SERVICE_CHECK_COUNT_FILE" ]] || count="$(cat "$ADB_SERVICE_CHECK_COUNT_FILE")"
    count=$((count + 1))
    printf '%s\n' "$count" >"$ADB_SERVICE_CHECK_COUNT_FILE"
    if [[ "${ADB_INPUT_ALWAYS_MISSING:-false}" == true || "$count" -lt 3 ]]; then
      printf 'Service input: not found\n'
    else
      printf 'Service input: found\n'
    fi
    ;;
  "-s emulator-5554 shell input keyevent 82")
    printf '%s\n' "$*" >>"$ADB_KEYEVENT_LOG"
    printf 'KEYCODE_MENU enviado\n'
    ;;
  *)
    echo "Comando ADB inesperado: $*" >&2
    exit 64
    ;;
esac
MOCK_ADB
chmod +x "$ADB_BIN_DIR/adb"

export ANDROID_HOME="$SDK_DIR"
export ANDROID_AVD_HOME="$AVD_DIR"
export CINEHUB_AVD_NAME="$AVD_NAME"
export CINEHUB_EVIDENCE_DIR="$EVIDENCE_DIR"
export CINEHUB_ADB_INPUT_SERVICE_TIMEOUT=7
export ADB_CALL_LOG
export ADB_STATE_CHECK_COUNT_FILE
export ADB_BOOT_CHECK_COUNT_FILE
export ADB_SERVICE_CHECK_COUNT_FILE
export ADB_KEYEVENT_LOG
export PATH="$ADB_BIN_DIR:$PATH"

bash "$REPO_ROOT/.github/scripts/configure-google-tv-avd.sh"

[[ -x "$ADB_BIN_DIR/adb.cinehub-real" ]]
[[ -x "$ADB_BIN_DIR/adb" ]]
[[ "$(sed -n '1p' "$ADB_CALL_LOG")" == "start-server" ]]
[[ "$(sed -n '2p' "$ADB_CALL_LOG")" == "devices -l" ]]
grep -Fq '* daemon started successfully' "$EVIDENCE_DIR/google-tv-adb-server-start.txt"
grep -Fqx 'List of devices attached' "$EVIDENCE_DIR/google-tv-adb-host-before-boot.txt"
grep -Fqx 'physical_framebuffer_before_boot=3840x2160' "$EVIDENCE_DIR/google-tv-avd-profile.txt"
grep -Fqx 'adb_wrapper=google-tv-adb-wrapper.sh' "$EVIDENCE_DIR/google-tv-adb-wrapper.txt"
grep -Fqx 'input_service_wait_timeout_seconds=7' "$EVIDENCE_DIR/google-tv-adb-wrapper.txt"
grep -Fqx 'input_service_stable_checks=2' "$EVIDENCE_DIR/google-tv-adb-wrapper.txt"

# Simulate an initial ADB transport disconnect and a delayed InputManagerService.
adb_output="$(ADB_TRANSIENT_OFFLINE_FIRST_CHECK=true adb -s emulator-5554 shell input keyevent 82 2>&1)"
printf '%s\n' "$adb_output"
[[ "$(cat "$ADB_STATE_CHECK_COUNT_FILE")" == "5" ]]
[[ "$(cat "$ADB_BOOT_CHECK_COUNT_FILE")" == "4" ]]
[[ "$(cat "$ADB_SERVICE_CHECK_COUNT_FILE")" == "4" ]]
[[ "$adb_output" == *"ADB e serviço input estáveis em 2 verificações"* ]]
[[ "$(wc -l <"$ADB_KEYEVENT_LOG" | tr -d ' ')" == "1" ]]

# Non-target commands are forwarded without any wrapper-side readiness checks.
[[ "$(adb -s emulator-5554 shell getprop sys.boot_completed)" == "1" ]]
[[ "$(cat "$ADB_STATE_CHECK_COUNT_FILE")" == "5" ]]
[[ "$(cat "$ADB_SERVICE_CHECK_COUNT_FILE")" == "4" ]]

# A missing input service times out and must never inject another key event.
timeout_output=""
timeout_status=0
if timeout_output="$(ADB_INPUT_ALWAYS_MISSING=true CINEHUB_ADB_INPUT_SERVICE_TIMEOUT=2 adb -s emulator-5554 shell input keyevent 82 2>&1)"; then
  echo "::error::O wrapper aceitou o keyevent sem o serviço input." >&2
  exit 1
else
  timeout_status=$?
fi
[[ "$timeout_status" -eq 124 ]]
grep -Fq "Timeout aguardando ADB estável e serviço Android 'input'" <<<"$timeout_output"
[[ "$(wc -l <"$ADB_KEYEVENT_LOG" | tr -d ' ')" == "1" ]]

# A device that remains offline must time out without sending the key event.
timeout_output=""
timeout_status=0
if timeout_output="$(ADB_STATE_ALWAYS_OFFLINE=true CINEHUB_ADB_INPUT_SERVICE_TIMEOUT=2 adb -s emulator-5554 shell input keyevent 82 2>&1)"; then
  echo "::error::O wrapper enviou o keyevent enquanto o ADB estava offline." >&2
  exit 1
else
  timeout_status=$?
fi
[[ "$timeout_status" -eq 124 ]]
grep -Fq 'ADB state: error: device offline' <<<"$timeout_output"
[[ "$(wc -l <"$ADB_KEYEVENT_LOG" | tr -d ' ')" == "1" ]]

echo "OK: bootstrap aguarda ADB estável e serviço input, enviando KEYCODE_MENU uma única vez."
