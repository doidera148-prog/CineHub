#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

source "$REPO_ROOT/.github/scripts/google-tv-avd-config.sh"

CONFIG="$TMP_DIR/google-tv-config.ini"

# Mirrors the actual post-boot serialization captured from Android Emulator:
# whitespace is inserted around '=', while the values remain unchanged.
cat >"$CONFIG" <<'CONFIG'
hw.ramSize = 1536
vm.heapSize = 256
hw.cpu.ncore = 2
hw.lcd.width = 3840
hw.lcd.height = 2160
hw.lcd.density = 320
hw.gpu.enabled = yes
hw.gpu.mode = auto
CONFIG
validate_google_tv_avd_config "$CONFIG" | grep -Fq 'framebuffer=3840x2160'

# Also accept memory values serialized with an explicit MiB suffix.
sed -i 's/^hw.ramSize = 1536$/hw.ramSize = 1536M/; s/^vm.heapSize = 256$/vm.heapSize = 256M/' "$CONFIG"
validate_google_tv_avd_config "$CONFIG" | grep -Fq 'RAM=1536 MiB'

# Raw values without whitespace remain supported for the pre-boot config.
sed -i 's/^hw.ramSize = 1536M$/hw.ramSize=1536/; s/^vm.heapSize = 256M$/vm.heapSize=256/' "$CONFIG"
validate_google_tv_avd_config "$CONFIG" | grep -Fq 'heap=256 MiB'

# Reject a real configuration regression.
sed -i 's/^hw.ramSize=1536$/hw.ramSize = 1024M/' "$CONFIG"
if validate_google_tv_avd_config "$CONFIG" >/dev/null 2>&1; then
  echo "A validação aceitou RAM diferente do perfil Google TV esperado." >&2
  exit 1
fi

# Reject duplicate keys even when only one occurrence has whitespace.
sed -i 's/^hw.ramSize = 1024M$/hw.ramSize = 1536M/' "$CONFIG"
printf 'hw.ramSize=1024M\n' >>"$CONFIG"
if validate_google_tv_avd_config "$CONFIG" >/dev/null 2>&1; then
  echo "A validação aceitou propriedades de RAM duplicadas." >&2
  exit 1
fi

echo "OK: configuração AVD Google TV validada com serialização pós-boot, memória e framebuffer 4K."
