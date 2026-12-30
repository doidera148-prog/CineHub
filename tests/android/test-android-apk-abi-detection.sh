#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

source "$REPO_ROOT/.github/scripts/find-apk-with-native-abi.sh"

MOCK_BIN="$TMP_DIR/bin"
mkdir -p "$MOCK_BIN"
export PATH="$MOCK_BIN:$PATH"

cat >"$MOCK_BIN/unzip" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail

[[ "$1" == "-Z1" ]] || exit 64
case "$2" in
  *arm64.apk)
    printf 'lib/arm64-v8a/libcinehub.so\n'
    ;;
  *x86_64.apk)
    printf 'lib/x86_64/libcinehub.so\n'
    ;;
  *without-native-libs.apk)
    ;;
  *)
    echo "APK inesperado no mock: $2" >&2
    exit 65
    ;;
esac

# Emit enough data after the first matching line to trigger SIGPIPE if the
# consumer regresses to grep -q and exits before unzip finishes writing.
for ((index = 0; index < 100000; index++)); do
  printf 'assets/filler/%06d.bin\n' "$index"
done
MOCK
chmod +x "$MOCK_BIN/unzip"

ARM64_APK="$TMP_DIR/app-arm64.apk"
X86_64_APK="$TMP_DIR/app-x86_64.apk"
EMPTY_APK="$TMP_DIR/app-without-native-libs.apk"
: >"$ARM64_APK"
: >"$X86_64_APK"
: >"$EMPTY_APK"

selected="$(find_apk_with_native_abi x86_64 "$ARM64_APK" "$X86_64_APK")"
[[ "$selected" == "$X86_64_APK" ]] || {
  echo "O detector selecionou um APK incorreto: $selected" >&2
  exit 1
}

if find_apk_with_native_abi x86_64 "$ARM64_APK" "$EMPTY_APK" >/dev/null; then
  echo "O detector aceitou um APK sem bibliotecas x86_64." >&2
  exit 1
fi

if find_apk_with_native_abi 'x86_64|.*' "$X86_64_APK" >/dev/null 2>&1; then
  echo "O detector aceitou uma expressão ABI inválida." >&2
  exit 1
fi

echo "OK: detector seleciona APK x86_64 sem SIGPIPE sob pipefail e rejeita ABIs ausentes/inválidas."
