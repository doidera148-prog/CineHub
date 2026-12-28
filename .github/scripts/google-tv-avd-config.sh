#!/usr/bin/env bash
set -euo pipefail

read_google_tv_avd_config_value() {
  local config_file="$1"
  local key="$2"

  awk -v key="$key" '
    function trim(value, cleaned) {
      cleaned = value
      sub(/^[[:space:]]+/, "", cleaned)
      sub(/[[:space:]]+$/, "", cleaned)
      return cleaned
    }

    index($0, "=") {
      separator = index($0, "=")
      config_key = trim(substr($0, 1, separator - 1))
      if (config_key == key) {
        count++
        value = trim(substr($0, separator + 1))
      }
    }

    END {
      if (count != 1) {
        exit 1
      }
      print value
    }
  ' "$config_file"
}

expect_google_tv_avd_value() {
  local config_file="$1"
  local key="$2"
  local expected="$3"
  local actual

  if ! actual="$(read_google_tv_avd_config_value "$config_file" "$key")"; then
    echo "::error::A propriedade Google TV está ausente ou duplicada: $key"
    return 1
  fi
  if [[ "$actual" != "$expected" ]]; then
    echo "::error::Configuração Google TV divergente: $key (esperado=$expected, recebido=$actual)"
    return 1
  fi
}

expect_google_tv_avd_memory_mib() {
  local config_file="$1"
  local key="$2"
  local expected_mib="$3"
  local actual

  if ! actual="$(read_google_tv_avd_config_value "$config_file" "$key")"; then
    echo "::error::A propriedade de memória Google TV está ausente ou duplicada: $key"
    return 1
  fi

  case "$actual" in
    *M | *m) actual="${actual%?}" ;;
  esac
  if [[ ! "$actual" =~ ^[0-9]+$ || "$actual" != "$expected_mib" ]]; then
    echo "::error::Memória Google TV divergente: $key (esperado=${expected_mib} MiB, recebido=$actual)"
    return 1
  fi
}

validate_google_tv_avd_config() {
  local config_file="$1"

  if [[ ! -s "$config_file" ]]; then
    echo "::error::Configuração AVD Google TV ausente: $config_file"
    return 1
  fi

  # Android Emulator may persist memory values either as raw MiB or with M suffix.
  expect_google_tv_avd_memory_mib "$config_file" hw.ramSize 1536 || return 1
  expect_google_tv_avd_memory_mib "$config_file" vm.heapSize 256 || return 1

  expect_google_tv_avd_value "$config_file" hw.cpu.ncore 2 || return 1
  expect_google_tv_avd_value "$config_file" hw.lcd.width 3840 || return 1
  expect_google_tv_avd_value "$config_file" hw.lcd.height 2160 || return 1
  expect_google_tv_avd_value "$config_file" hw.lcd.density 640 || return 1
  expect_google_tv_avd_value "$config_file" hw.gpu.enabled yes || return 1
  expect_google_tv_avd_value "$config_file" hw.gpu.mode auto || return 1

  echo "AVD Google TV validado: RAM=1536 MiB, heap=256 MiB, framebuffer=3840x2160, initial_density=640 dpi."
}
