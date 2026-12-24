#!/usr/bin/env bash
set -euo pipefail

readonly AVD_NAME="google_tv_4k"
readonly ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
readonly AVD_CONFIG="$ANDROID_AVD_HOME/$AVD_NAME.avd/config.ini"
readonly EVIDENCE_DIR="${GITHUB_WORKSPACE:-$PWD}/artifacts/google-tv-4k"

fail() {
  echo "::error::$*" >&2
  exit 1
}

configure_avd() {
  [[ -s "$AVD_CONFIG" ]] || fail "ReactiveCircus não criou o AVD esperado: $AVD_CONFIG"

  local image_sysdir
  image_sysdir="$(awk -F= '$1 == "image.sysdir.1" { print $2; exit }' "$AVD_CONFIG")"
  [[ "$image_sysdir" == *"system-images/android-36/google-tv/x86_64"* ]] ||
    fail "A imagem precisa ser Google TV API 36 x86_64; recebida: ${image_sysdir:-ausente}"

  mkdir -p "$EVIDENCE_DIR"
  python3 - "$AVD_CONFIG" <<'PY'
import re
import sys
from pathlib import Path

config = Path(sys.argv[1])
settings = {
    "hw.lcd.width": "3840",
    "hw.lcd.height": "2160",
    "hw.lcd.density": "320",
    # Retain the selected TV profile while overriding its physical display.
    "skin.dynamic": "yes",
    "skin.name": "3840x2160",
    "skin.path": "3840x2160",
}
lines = config.read_text(encoding="utf-8").splitlines()
output = []
seen = set()

for line in lines:
    match = re.match(r"^\s*([^=]+?)\s*=", line)
    key = match.group(1).strip() if match else None
    if key not in settings:
        output.append(line)
        continue
    if key not in seen:
        output.append(f"{key}={settings[key]}")
        seen.add(key)

for key, value in settings.items():
    if key not in seen:
        output.append(f"{key}={value}")

config.write_text("\n".join(output) + "\n", encoding="utf-8")

for key, expected in settings.items():
    matches = [
        line.split("=", 1)[1].strip()
        for line in config.read_text(encoding="utf-8").splitlines()
        if re.match(rf"^\s*{re.escape(key)}\s*=", line)
    ]
    if matches != [expected]:
        raise SystemExit(f"{key}: esperado exatamente {expected}, recebido {matches}")
PY

  grep -Eq '^[[:space:]]*hw.ramSize[[:space:]]*=[[:space:]]*4096M?[[:space:]]*$' "$AVD_CONFIG" ||
    fail "A Action não aplicou ram-size=4096M ao AVD."
  grep -Eq '^[[:space:]]*hw.heapSize[[:space:]]*=[[:space:]]*512M?[[:space:]]*$' "$AVD_CONFIG" ||
    fail "A Action não aplicou heap-size=512M ao AVD."

  cp "$AVD_CONFIG" "$EVIDENCE_DIR/google-tv-4k-avd-config-before-boot.ini"
  {
    printf 'avd_name=%s\n' "$AVD_NAME"
    printf 'system_image=%s\n' "$image_sysdir"
    printf 'physical_framebuffer=3840x2160\n'
    printf 'physical_density_dpi=320\n'
    printf 'logical_resolution_dp=1920x1080\n'
    printf 'ram=4096M\n'
    printf 'heap=512M\n'
    printf 'gpu=swiftshader_indirect\n'
  } >"$EVIDENCE_DIR/google-tv-4k-profile.txt"

  # Start the host ADB daemon before the Action launches the emulator.
  adb start-server >"$EVIDENCE_DIR/adb-server-start.txt" 2>&1 ||
    fail "Não foi possível iniciar o daemon ADB antes do boot."
  adb devices -l >"$EVIDENCE_DIR/adb-host-before-boot.txt" 2>&1 ||
    fail "O daemon ADB não respondeu antes do boot."
}

capture_device_evidence() {
  local serial="${ANDROID_SERIAL:-}"
  [[ -n "$serial" ]] || return 0

  adb -s "$serial" logcat -d -b all -v threadtime -t 5000 \
    >"$EVIDENCE_DIR/google-tv-4k-logcat.txt" 2>&1 || true
  adb -s "$serial" exec-out screencap -p \
    >"$EVIDENCE_DIR/google-tv-4k-after-connected-check.png" 2>/dev/null || true
}

run_connected_checks() {
  : "${ANDROID_SERIAL:?ReactiveCircus não exportou ANDROID_SERIAL}"
  mkdir -p "$EVIDENCE_DIR"
  trap capture_device_evidence EXIT

  timeout 60s adb -s "$ANDROID_SERIAL" wait-for-device ||
    fail "ADB não ficou disponível para o emulador Google TV 4K."

  local state boot_completed api_level avd_name features display_size display_density
  state="$(adb -s "$ANDROID_SERIAL" get-state | tr -d '\r')"
  boot_completed="$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')"
  api_level="$(adb -s "$ANDROID_SERIAL" shell getprop ro.build.version.sdk | tr -d '\r')"
  avd_name="$(adb -s "$ANDROID_SERIAL" shell getprop ro.boot.qemu.avd_name | tr -d '\r')"
  features="$(adb -s "$ANDROID_SERIAL" shell pm list features | tr -d '\r')"
  display_size="$(adb -s "$ANDROID_SERIAL" shell wm size | tr -d '\r')"
  display_density="$(adb -s "$ANDROID_SERIAL" shell wm density | tr -d '\r')"

  [[ "$state" == "device" ]] || fail "ADB retornou estado inesperado: $state"
  [[ "$boot_completed" == "1" ]] || fail "Android ainda não concluiu o boot."
  [[ "$api_level" == "36" ]] || fail "Esperada API 36; recebida ${api_level:-ausente}."
  [[ "$avd_name" == "$AVD_NAME" ]] || fail "O guest iniciado não corresponde ao AVD $AVD_NAME."
  grep -Fxq 'feature:android.software.leanback' <<<"$features" ||
    fail "A imagem iniciada não declara android.software.leanback."
  grep -Fq 'Physical size: 3840x2160' <<<"$display_size" ||
    fail "Framebuffer físico não está em 3840x2160: $display_size"
  grep -Fq 'Physical density: 320' <<<"$display_density" ||
    fail "Densidade física não está em 320 dpi: $display_density"

  {
    printf 'serial=%s\n' "$ANDROID_SERIAL"
    printf 'avd_name=%s\n' "$avd_name"
    printf 'api_level=%s\n' "$api_level"
    printf 'boot_completed=%s\n' "$boot_completed"
    printf 'display_size=%s\n' "${display_size//$'\n'/; }"
    printf 'display_density=%s\n' "${display_density//$'\n'/; }"
    printf 'logical_resolution_dp=1920x1080\n'
  } >"$EVIDENCE_DIR/google-tv-4k-runtime.txt"

  adb -s "$ANDROID_SERIAL" exec-out screencap -p \
    >"$EVIDENCE_DIR/google-tv-4k-before-tests.png"
  python3 - "$EVIDENCE_DIR/google-tv-4k-before-tests.png" <<'PY'
import struct
import sys
from pathlib import Path

path = Path(sys.argv[1])
with path.open("rb") as image:
    header = image.read(24)
if header[:8] != b"\x89PNG\r\n\x1a\n":
    raise SystemExit("A captura do emulador não é um PNG válido.")
width, height = struct.unpack(">II", header[16:24])
if (width, height) != (3840, 2160):
    raise SystemExit(f"Captura esperada 3840x2160; recebida {width}x{height}.")
PY

  [[ -x ./gradlew ]] || fail "Gradle Wrapper ausente em $PWD."
  ./gradlew --no-daemon --max-workers=2 --console=plain connectedCheck
}

case "${1:-}" in
  configure)
    configure_avd
    ;;
  test)
    run_connected_checks
    ;;
  *)
    fail "Uso: $0 {configure|test}"
    ;;
esac
