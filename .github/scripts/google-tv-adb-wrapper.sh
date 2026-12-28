#!/usr/bin/env bash
set -euo pipefail

real_adb="${BASH_SOURCE[0]}.cinehub-real"
if [[ ! -x "$real_adb" ]]; then
  echo "::error::ADB original não encontrado: $real_adb" >&2
  exit 127
fi

# ReactiveCircus v2.38.0 sends KEYCODE_MENU as soon as sys.boot_completed=1.
# That property does not guarantee InputManagerService or the ADB transport is
# stable. Require two consecutive healthy checks before sending the event once.
# All other ADB commands are forwarded unchanged.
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

  required_stable_checks=2
  stable_checks=0
  state_output=""
  boot_output=""
  service_output=""
  for ((attempt = 1; attempt <= max_attempts; attempt++)); do
    state_status=0
    state_output="$("$real_adb" -s "$serial" get-state 2>&1)" || state_status=$?
    state_output="${state_output//$'\r'/}"

    boot_status=1
    boot_output="skipped: ADB transport is not online"
    if [[ "$state_status" -eq 0 && "$state_output" == "device" ]]; then
      boot_status=0
      boot_output="$("$real_adb" -s "$serial" shell getprop sys.boot_completed 2>&1)" || boot_status=$?
      boot_output="${boot_output//$'\r'/}"
    fi

    service_status=1
    service_output="skipped: Android boot is not complete"
    if [[ "$boot_status" -eq 0 && "$boot_output" == "1" ]]; then
      service_status=0
      service_output="$("$real_adb" -s "$serial" shell service check input 2>&1)" || service_status=$?
    fi

    if [[ "$state_status" -eq 0 &&
      "$state_output" == "device" &&
      "$boot_status" -eq 0 &&
      "$boot_output" == "1" &&
      "$service_status" -eq 0 &&
      "$service_output" == *found* &&
      "$service_output" != *"not found"* ]]; then
      stable_checks=$((stable_checks + 1))
      if [[ "$stable_checks" -ge "$required_stable_checks" ]]; then
        echo "Google TV: ADB e serviço input estáveis em $stable_checks verificações; enviando KEYCODE_MENU uma única vez." >&2
        exec "$real_adb" "$@"
      fi
    else
      stable_checks=0
    fi

    if [[ "$attempt" -lt "$max_attempts" ]]; then
      sleep 1
    fi
  done

  echo "::error::Timeout aguardando ADB estável e serviço Android 'input' após ${max_attempts}s; KEYCODE_MENU não foi enviado." >&2
  printf 'ADB state: %s\nBoot completed: %s\nInput service: %s\n' \
    "$state_output" "$boot_output" "$service_output" >&2
  exit 124
fi

exec "$real_adb" "$@"
