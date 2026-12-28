#!/usr/bin/env bash
set -euo pipefail

find_apk_with_native_abi() {
  local abi="$1"
  shift

  if [[ ! "$abi" =~ ^[[:alnum:]_-]+$ ]]; then
    echo "ABI inválida para inspeção do APK: $abi" >&2
    return 2
  fi

  local candidate
  for candidate in "$@"; do
    [[ -f "$candidate" ]] || continue

    # Do not use grep -q: it closes the pipe early and can make unzip fail
    # with SIGPIPE under pipefail, hiding a valid APK.
    if unzip -Z1 "$candidate" | grep -E "^lib/${abi}/" >/dev/null; then
      printf '%s\n' "$candidate"
      return 0
    fi
  done

  return 1
}
