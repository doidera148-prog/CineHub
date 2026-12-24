#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

source "$REPO_ROOT/.github/scripts/google-tv-avd-config.sh"

CONFIG="$TMP_DIR/google-tv-config.ini"

# The emulator's post-boot serialization may append the M suffix.
cat >"$CONFIG" <<'CONFIG'
hw.ramSize=1536M
vm.heapSize=256M
hw.cpu.ncore=2
hw.lcd.width=3840
hw.lcd.height=2160
hw.lcd.density=320
hw.gpu.enabled=yes
hw.gpu.mode=auto
CONFIG
validate_google_tv_avd_config "$CONFIG" | grep -Fq 'framebuffer=3840x2160'

# Raw MiB values remain valid too.
sed -i 's/=1536M$/=1536/; s/=256M$/=256/' "$CONFIG"
validate_google_tv_avd_config "$CONFIG" | grep -Fq 'RAM=1536 MiB'

# Reject a real configuration regression rather than merely accepting suffixes.
sed -i 's/^hw.ramSize=1536$/hw.ramSize=1024M/' "$CONFIG"
if validate_google_tv_avd_config "$CONFIG" >/dev/null 2>&1; then
  echo "A validação aceitou RAM diferente do perfil Google TV esperado." >&2
  exit 1
fi

# Duplicate keys must not be silently interpreted as a valid configuration.
sed -i 's/^hw.ramSize=1024M$/hw.ramSize=1536M/' "$CONFIG"
printf 'hw.ramSize=1024M\n' >>"$CONFIG"
if validate_google_tv_avd_config "$CONFIG" >/dev/null 2>&1; then
  echo "A validação aceitou propriedades de RAM duplicadas." >&2
  exit 1
fi

echo "OK: configuração AVD Google TV validada com memória normalizada, 4K e detecção de conflitos."
