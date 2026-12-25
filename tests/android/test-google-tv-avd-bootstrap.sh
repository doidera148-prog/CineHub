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
  "-s emulator-5554 shell getprop sys.boot_completed")
    printf '1\n'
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
export CINEHUB_ADB_INPUT_SERVICE_TIMEOUT=5
export ADB_CALL_LOG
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
grep -Fqx 'input_service_wait_timeout_seconds=5' "$EVIDENCE_DIR/google-tv-adb-wrapper.txt"

# Simulate sys.boot_completed arriving before InputManagerService registration.
adb -s emulator-5554 shell input keyevent 82
[[ "$(cat "$ADB_SERVICE_CHECK_COUNT_FILE")" == "3" ]]
[[ "$(wc -l <"$ADB_KEYEVENT_LOG" | tr -d ' ')" == "1" ]]

# Non-target commands are forwarded without a service wait.
[[ "$(adb -s emulator-5554 shell getprop sys.boot_completed)" == "1" ]]
[[ "$(cat "$ADB_SERVICE_CHECK_COUNT_FILE")" == "3" ]]

# A missing service times out and must never inject the key event.
timeout_output=""
timeout_status=0
if timeout_output="$(ADB_INPUT_ALWAYS_MISSING=true CINEHUB_ADB_INPUT_SERVICE_TIMEOUT=2 adb -s emulator-5554 shell input keyevent 82 2>&1)"; then
  echo "::error::O wrapper aceitou o keyevent sem o serviço input." >&2
  exit 1
else
  timeout_status=$?
fi
[[ "$timeout_status" -eq 124 ]]
grep -Fq "KEYCODE_MENU não foi enviado" <<<"$timeout_output"
[[ "$(wc -l <"$ADB_KEYEVENT_LOG" | tr -d ' ')" == "1" ]]

echo "OK: bootstrap preserva o ADB oficial, aguarda o serviço input e nunca envia KEYCODE_MENU antes da prontidão."
