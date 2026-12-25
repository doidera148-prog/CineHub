#!/usr/bin/env bash
set -euo pipefail

real_adb="${BASH_SOURCE[0]}.cinehub-real"
if [[ ! -x "$real_adb" ]]; then
  echo "::error::ADB original não encontrado: $real_adb" >&2
  exit 127
fi

# ReactiveCircus v2.38.0 sends KEYCODE_MENU as soon as sys.boot_completed=1.
# That property does not guarantee InputManagerService is registered yet.
# Wait only for the input service; all other ADB commands remain untouched.
if [[ "$#" -eq 6 &&
  "$1" == "-s" &&
  "$2" =~ ^emulator-[0-9]+$ &&
  "$3" == "shell" &&
  "$4" == "input" &&
  "$5" == "keyevent" &&
  "$6" == "82" ]]; then
  serial="$2"
  max_attempts="${CINEHUB_ADB_INPUT_SERVICE_TIMEOUT:-30}"
  if [[ ! "$max_attempts" =~ ^[1-9][0-9]*$ ]]; then
    echo "::error::CINEHUB_ADB_INPUT_SERVICE_TIMEOUT deve ser um inteiro positivo." >&2
    exit 64
  fi

  service_output=""
  for ((attempt = 1; attempt <= max_attempts; attempt++)); do
    service_status=0
    service_output="$("$real_adb" -s "$serial" shell service check input 2>&1)" || service_status=$?
    if [[ "$service_status" -eq 0 &&
      "$service_output" == *found* &&
      "$service_output" != *"not found"* ]]; then
      if [[ "$attempt" -gt 1 ]]; then
        echo "Google TV: serviço input ficou disponível após $((attempt - 1))s; enviando KEYCODE_MENU." >&2
      fi
      exec "$real_adb" "$@"
    fi
    if [[ "$attempt" -lt "$max_attempts" ]]; then
      sleep 1
    fi
  done

  echo "::error::Timeout aguardando o serviço Android 'input' após ${max_attempts}s; KEYCODE_MENU não foi enviado." >&2
  printf '%s\n' "$service_output" >&2
  exit 124
fi

exec "$real_adb" "$@"
