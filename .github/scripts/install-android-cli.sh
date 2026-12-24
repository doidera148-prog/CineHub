#!/usr/bin/env bash
set -euo pipefail

: "${HOME:?HOME não está definido}"
: "${RUNNER_TEMP:?RUNNER_TEMP não está definido}"
: "${GITHUB_PATH:?GITHUB_PATH não está definido}"
: "${ANDROID_HOME:?ANDROID_HOME não está definido}"

readonly INSTALLER="$RUNNER_TEMP/android-cli-install.sh"
readonly INSTALL_URL="https://dl.google.com/android/cli/latest/linux_x86_64/install.sh"

curl --fail --location --silent --show-error \
  --proto '=https' --tlsv1.2 --connect-timeout 10 --max-time 120 \
  --retry 3 --retry-all-errors \
  --output "$INSTALLER" "$INSTALL_URL"
bash -n "$INSTALLER"
bash "$INSTALLER"

ANDROID_BIN="$(command -v android || true)"
if [[ -z "$ANDROID_BIN" ]]; then
  ANDROID_BIN="$(find -L "$HOME" -maxdepth 8 -type f -name android \
    -perm /111 -print -quit 2>/dev/null || true)"
fi
if [[ -z "$ANDROID_BIN" || ! -x "$ANDROID_BIN" ]]; then
  echo "::error::A instalação local da Android CLI não disponibilizou o executável android."
  exit 1
fi

ANDROID_BIN_DIR="$(dirname "$ANDROID_BIN")"
echo "$ANDROID_BIN_DIR" >> "$GITHUB_PATH"
export PATH="$ANDROID_BIN_DIR:$PATH"

command -v android
android --no-metrics --sdk="$ANDROID_HOME" -V
