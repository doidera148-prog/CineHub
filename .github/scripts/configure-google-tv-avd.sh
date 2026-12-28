#!/usr/bin/env bash
set -euo pipefail

ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
AVD_NAME="${CINEHUB_AVD_NAME:-cinehub_google_tv_api36}"
AVD_CONFIG="$ANDROID_AVD_HOME/$AVD_NAME.avd/config.ini"
EVIDENCE_DIR="${CINEHUB_EVIDENCE_DIR:-test-evidence}"
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"

if [[ -z "${ANDROID_HOME:-}" ]]; then
  echo "::error::ANDROID_HOME não foi definido pelo runner."
  exit 1
fi
if [[ ! -s "$AVD_CONFIG" ]]; then
  echo "::error::ReactiveCircus não criou o AVD esperado: $AVD_CONFIG"
  exit 1
fi

image_sysdir="$(sed -n 's/^image\.sysdir\.1=//p' "$AVD_CONFIG" | head -n 1)"
case "$image_sysdir" in
  *system-images/android-36/google-tv/x86_64*) ;;
  *)
    echo "::error::O AVD precisa usar system-images/android-36/google-tv/x86_64."
    printf 'image.sysdir.1=%s\n' "$image_sysdir"
    exit 1
    ;;
esac

if [[ "$image_sysdir" = /* ]]; then
  image_dir="$image_sysdir"
else
  image_dir="$ANDROID_HOME/${image_sysdir%/}"
fi
if [[ ! -d "$image_dir" ]]; then
  echo "::error::Imagem Google TV API 36 não instalada: $image_dir"
  exit 1
fi

set_avd_value() {
  local key="$1"
  local value="$2"
  local temporary_config="$AVD_CONFIG.tmp"
  awk -F= -v setting="$key" '$1 != setting' "$AVD_CONFIG" >"$temporary_config"
  printf '%s=%s\n' "$key" "$value" >>"$temporary_config"
  mv "$temporary_config" "$AVD_CONFIG"
}

# Keep the Google TV hardware profile and provision the 4K/xxxhdpi display
# before Android boots. WindowManager reads config_maxUiWidth from this initial
# density; changing density later does not reliably refresh its cached limit.
set_avd_value hw.ramSize 1536
set_avd_value vm.heapSize 256
set_avd_value hw.cpu.ncore 2
set_avd_value hw.lcd.width 3840
set_avd_value hw.lcd.height 2160
set_avd_value hw.lcd.density 640
set_avd_value hw.gpu.enabled yes
set_avd_value hw.gpu.mode auto
set_avd_value hw.audioInput no
set_avd_value hw.audioOutput no
set_avd_value skin.dynamic yes
set_avd_value skin.name 3840x2160
set_avd_value skin.path 3840x2160

for expected in \
  "hw.ramSize=1536" \
  "vm.heapSize=256" \
  "hw.cpu.ncore=2" \
  "hw.lcd.width=3840" \
  "hw.lcd.height=2160" \
  "hw.lcd.density=640" \
  "hw.gpu.mode=auto"; do
  if ! grep -Fqx "$expected" "$AVD_CONFIG"; then
    echo "::error::Falha ao configurar o AVD Google TV: $expected"
    exit 1
  fi
done

mkdir -p "$EVIDENCE_DIR"
cp "$AVD_CONFIG" "$EVIDENCE_DIR/google-tv-avd-config.ini"
{
  echo "avd_name=$AVD_NAME"
  echo "system_image=$image_sysdir"
  echo "physical_framebuffer_before_boot=3840x2160"
  echo "initial_density_before_boot=640"
  echo "ram_mib=1536"
  echo "heap_mib=256"
  echo "cpu_cores=2"
  echo "gpu_mode=auto"
} >"$EVIDENCE_DIR/google-tv-avd-profile.txt"

# ReactiveCircus v2.38.0 uses sys.boot_completed as its boot signal and sends
# KEYCODE_MENU immediately. The wrapper also requires two consecutive healthy
# ADB/input-service checks, then forwards that one-shot event without retries.
ADB_EXECUTABLE="$ANDROID_HOME/platform-tools/adb"
ADB_DISCOVERED="$(command -v adb || true)"
if [[ ! -x "$ADB_EXECUTABLE" || -z "$ADB_DISCOVERED" ]]; then
  echo "::error::ADB oficial não encontrado em ANDROID_HOME/platform-tools."
  exit 1
fi
if [[ "$(readlink -f "$ADB_DISCOVERED")" != "$(readlink -f "$ADB_EXECUTABLE")" ]]; then
  echo "::error::O ADB resolvido pelo PATH não corresponde ao SDK selecionado."
  printf 'ADB no PATH: %s\nADB esperado: %s\n' "$ADB_DISCOVERED" "$ADB_EXECUTABLE"
  exit 1
fi
if [[ ! -s "$SCRIPT_DIR/google-tv-adb-wrapper.sh" ]]; then
  echo "::error::Wrapper de prontidão do serviço input ausente."
  exit 1
fi
REAL_ADB="${ADB_EXECUTABLE}.cinehub-real"
if [[ ! -x "$REAL_ADB" ]]; then
  mv "$ADB_EXECUTABLE" "$REAL_ADB"
fi
if [[ ! -x "$REAL_ADB" ]]; then
  echo "::error::Binário ADB original não foi preservado."
  exit 1
fi
install -m 0755 "$SCRIPT_DIR/google-tv-adb-wrapper.sh" "$ADB_EXECUTABLE"
{
  echo "adb_wrapper=google-tv-adb-wrapper.sh"
  echo "input_service_wait_timeout_seconds=${CINEHUB_ADB_INPUT_SERVICE_TIMEOUT:-30}"
  echo "input_service_stable_checks=2"
} >"$EVIDENCE_DIR/google-tv-adb-wrapper.txt"

# Start the host ADB daemon before ReactiveCircus launches the emulator.
# The action sends KEYCODE_MENU after sys.boot_completed; the host server
# must already be accepting clients when the emulator registers on port 5037.
if ! adb start-server >"$EVIDENCE_DIR/google-tv-adb-server-start.txt" 2>&1; then
  echo "::error::Não foi possível iniciar o daemon ADB antes do boot Google TV."
  cat "$EVIDENCE_DIR/google-tv-adb-server-start.txt"
  exit 1
fi
if ! adb devices -l >"$EVIDENCE_DIR/google-tv-adb-host-before-boot.txt" 2>&1; then
  echo "::error::O daemon ADB não respondeu antes do boot Google TV."
  cat "$EVIDENCE_DIR/google-tv-adb-host-before-boot.txt"
  exit 1
fi
if ! grep -Fqx "List of devices attached" "$EVIDENCE_DIR/google-tv-adb-host-before-boot.txt"; then
  echo "::error::Resposta inesperada do daemon ADB antes do boot Google TV."
  cat "$EVIDENCE_DIR/google-tv-adb-host-before-boot.txt"
  exit 1
fi
