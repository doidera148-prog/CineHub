#!/usr/bin/env bash
set -euo pipefail

REPO_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

AVD_NAME="cinehub_google_tv_api36"
SDK_DIR="$TMP_DIR/sdk"
AVD_DIR="$TMP_DIR/avd"
EVIDENCE_DIR="$TMP_DIR/evidence"
MOCK_BIN="$TMP_DIR/bin"
ADB_CALL_LOG="$TMP_DIR/adb-calls"

mkdir -p \
  "$SDK_DIR/system-images/android-36/google-tv/x86_64" \
  "$AVD_DIR/$AVD_NAME.avd" \
  "$MOCK_BIN"
cat >"$AVD_DIR/$AVD_NAME.avd/config.ini" <<'CONFIG'
avd.ini.encoding=UTF-8
image.sysdir.1=system-images/android-36/google-tv/x86_64/
CONFIG

cat >"$MOCK_BIN/adb" <<'MOCK_ADB'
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
  *)
    echo "Comando ADB inesperado: $*" >&2
    exit 64
    ;;
esac
MOCK_ADB
chmod +x "$MOCK_BIN/adb"

ANDROID_HOME="$SDK_DIR" \
  ANDROID_AVD_HOME="$AVD_DIR" \
  CINEHUB_AVD_NAME="$AVD_NAME" \
  CINEHUB_EVIDENCE_DIR="$EVIDENCE_DIR" \
  ADB_CALL_LOG="$ADB_CALL_LOG" \
  PATH="$MOCK_BIN:$PATH" \
  bash "$REPO_ROOT/.github/scripts/configure-google-tv-avd.sh"

[[ "$(sed -n '1p' "$ADB_CALL_LOG")" == "start-server" ]]
[[ "$(sed -n '2p' "$ADB_CALL_LOG")" == "devices -l" ]]
grep -Fq '* daemon started successfully' "$EVIDENCE_DIR/google-tv-adb-server-start.txt"
grep -Fqx 'List of devices attached' "$EVIDENCE_DIR/google-tv-adb-host-before-boot.txt"
grep -Fqx 'physical_framebuffer_before_boot=3840x2160' "$EVIDENCE_DIR/google-tv-avd-profile.txt"

echo "OK: daemon ADB é iniciado e validado antes do boot do AVD Google TV."
