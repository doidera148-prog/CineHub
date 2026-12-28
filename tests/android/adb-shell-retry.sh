#!/usr/bin/env bash
# Executa comandos shell no Android sem confundir falha transitória do adbd
# com encerramento do processo testado. Requer adb disponível no PATH.
# Uso: adb_shell_checked <serial> <comando-remoto>
adb_shell_checked() {
  if [[ $# -lt 2 || $# -gt 3 ]]; then
    echo "Uso: adb_shell_checked <serial> <comando-remoto> [retry|once]" >&2
    return 64
  fi

  local serial="$1"
  local command="$2"
  local retry_policy="${3:-retry}"
  local max_attempts="${CINEHUB_ADB_MAX_ATTEMPTS:-3}"
  local retry_delay="${CINEHUB_ADB_RETRY_DELAY_SECONDS:-2}"
  local command_timeout="${CINEHUB_ADB_COMMAND_TIMEOUT_SECONDS:-30}"
  local marker="__CINEHUB_ADB_SHELL_STATUS__"
  local remote_command
  local output=""
  local remote_status=""
  local cleaned_output=""
  local attempt

  if [[ "$retry_policy" == "once" ]]; then
    max_attempts=1
  elif [[ "$retry_policy" == "safe-fork-retry" ]]; then
    if ! [[ "$max_attempts" =~ ^[1-9][0-9]*$ ]]; then
      max_attempts=3
    fi
  elif [[ "$retry_policy" != "retry" ]]; then
    echo "Política de retry inválida: $retry_policy (use retry, once ou safe-fork-retry)." >&2
    return 64
  elif ! [[ "$max_attempts" =~ ^[1-9][0-9]*$ ]]; then
    max_attempts=3
  fi
  if ! [[ "$retry_delay" =~ ^[0-9]+$ ]]; then
    retry_delay=2
  fi
  if ! [[ "$command_timeout" =~ ^[1-9][0-9]*$ ]]; then
    command_timeout=30
  fi

  # O marcador é escrito por um builtin do shell remoto após o comando.
  # Sua ausência indica que o adbd não conseguiu iniciar/executar o shell.
  # O status remoto preserva falhas reais do comando (ex.: pidof retorna 1
  # quando o processo não existe), em vez de convertê-las em sucesso.
  remote_command="${command}; cinehub_adb_status=\$?; printf '\n%s:%s\n' '$marker' \"\$cinehub_adb_status\""

  for ((attempt = 1; attempt <= max_attempts; attempt++)); do
    output="$(timeout "${command_timeout}s" adb -s "$serial" shell "$remote_command" 2>&1)" || true
    output="$(printf '%s\n' "$output" | tr -d '\r')"
    remote_status="$(printf '%s\n' "$output" | awk -v prefix="$marker:" 'index($0, prefix) == 1 { status = substr($0, length(prefix) + 1) } END { if (status != "") print status }')"

    if [[ "$remote_status" =~ ^[0-9]+$ ]] &&
      ! grep -Eiq 'adbd: failed to start subprocess|failed to start subprocess|fork failed|device offline|device not found|no devices/emulators found|connection reset|error: closed|transport error' <<<"$output"; then
      cleaned_output="$(printf '%s\n' "$output" | awk -v prefix="$marker:" 'index($0, prefix) != 1 { print }')"
      if [[ -n "$cleaned_output" ]]; then
        printf '%s\n' "$cleaned_output"
      fi
      return "$remote_status"
    fi

    if [[ "$attempt" -lt "$max_attempts" ]]; then
      if [[ "$retry_policy" == "safe-fork-retry" ]] &&
        ! grep -Eiq 'adbd: failed to start subprocess|failed to start subprocess|fork failed' <<<"$output"; then
        break
      fi
      echo "::warning::ADB shell sem confirmação de execução (tentativa $attempt/$max_attempts); aguardando estabilização antes de repetir." >&2
      sleep "$((attempt * retry_delay))"
    fi
  done

  echo "::error::ADB não conseguiu executar o comando remoto após $max_attempts tentativas; isso não comprova encerramento do aplicativo." >&2
  if [[ -n "$output" ]]; then
    printf '%s\n' "$output" >&2
  fi
  return 125
}
