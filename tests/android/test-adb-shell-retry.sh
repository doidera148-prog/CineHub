#!/usr/bin/env bash
# Testa os cenários de transporte ADB sem depender de um emulador real.
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

export PATH="$TMP_DIR:$PATH"
export MOCK_ADB_STATE="$TMP_DIR/adb-attempts"
export CINEHUB_ADB_MAX_ATTEMPTS=3
export CINEHUB_ADB_RETRY_DELAY_SECONDS=0

cat >"$TMP_DIR/adb" <<'MOCK_ADB'
#!/usr/bin/env bash
set -euo pipefail

count=0
if [[ -f "$MOCK_ADB_STATE" ]]; then
  count="$(cat "$MOCK_ADB_STATE")"
fi
count=$((count + 1))
printf '%s' "$count" > "$MOCK_ADB_STATE"

case "$MOCK_ADB_MODE" in
  transient_then_success)
    if [[ "$count" -lt 3 ]]; then
      echo "adbd: failed to start subprocess: fork failed: Out of memory" >&2
      exit 1
    fi
    printf '24680\n__CINEHUB_ADB_SHELL_STATUS__:0\n'
    ;;
  process_absent)
    printf '__CINEHUB_ADB_SHELL_STATUS__:1\n'
    ;;
  persistent_transport_failure)
    echo "adbd: failed to start subprocess: fork failed: Out of memory" >&2
    exit 1
    ;;
  persistent_device_offline)
    echo "error: device offline" >&2
    exit 1
    ;;
  slow_transport)
    sleep 5
    printf '24680\n__CINEHUB_ADB_SHELL_STATUS__:0\n'
    ;;
  fork_failure_then_success)
    if [[ "$count" -lt 3 ]]; then
      echo "adbd: failed to start subprocess: fork failed: Out of memory" >&2
      exit 1
    fi
    printf '24680\n__CINEHUB_ADB_SHELL_STATUS__:0\n'
    ;;
  remote_command_failure)
    printf 'comando falhou\n__CINEHUB_ADB_SHELL_STATUS__:7\n'
    ;;
  *)
    echo "modo de teste desconhecido" >&2
    exit 64
    ;;
esac
MOCK_ADB
chmod +x "$TMP_DIR/adb"

# Duas falhas transitórias devem ser recuperadas sem perder o PID.
source "$SCRIPT_DIR/adb-shell-retry.sh"
export MOCK_ADB_MODE=transient_then_success
: >"$MOCK_ADB_STATE"
output="$(adb_shell_checked emulator-5554 "pidof com.cinehub.app")"
[[ "$output" == "24680" ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "3" ]]

# pidof sem processo retorna status 1, mas não é falha de transporte.
export MOCK_ADB_MODE=process_absent
: >"$MOCK_ADB_STATE"
status=0
output="$(adb_shell_checked emulator-5554 "pidof com.cinehub.app")" || status=$?
[[ "$status" -eq 1 ]]
[[ -z "$output" ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "1" ]]

# O esgotamento de retries usa o status reservado 125 e não vira PID ausente.
export MOCK_ADB_MODE=persistent_transport_failure
: >"$MOCK_ADB_STATE"
status=0
output="$(adb_shell_checked emulator-5554 "pidof com.cinehub.app")" || status=$?
[[ "$status" -eq 125 ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "3" ]]

# Ações não idempotentes só repetem quando o adbd confirma que não criou o shell.
export MOCK_ADB_MODE=fork_failure_then_success
: >"$MOCK_ADB_STATE"
output="$(adb_shell_checked emulator-5554 "input keyevent 21" safe-fork-retry)"
[[ "$output" == "24680" ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "3" ]]

# Em falha genérica de transporte, uma ação não idempotente nunca é repetida.
export MOCK_ADB_MODE=persistent_device_offline
: >"$MOCK_ADB_STATE"
status=0
output="$(adb_shell_checked emulator-5554 "input keyevent 21" safe-fork-retry)" || status=$?
[[ "$status" -eq 125 ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "1" ]]

# ADB shell travado recebe timeout por tentativa, em vez de bloquear o runner.
export MOCK_ADB_MODE=slow_transport
export CINEHUB_ADB_COMMAND_TIMEOUT_SECONDS=1
export CINEHUB_ADB_MAX_ATTEMPTS=2
: >"$MOCK_ADB_STATE"
status=0
output="$(adb_shell_checked emulator-5554 "getprop sys.boot_completed")" || status=$?
[[ "$status" -eq 125 ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "2" ]]
unset CINEHUB_ADB_COMMAND_TIMEOUT_SECONDS
export CINEHUB_ADB_MAX_ATTEMPTS=3

# Erros reais do comando remoto são preservados e não entram em retry.
export MOCK_ADB_MODE=remote_command_failure
: >"$MOCK_ADB_STATE"
status=0
output="$(adb_shell_checked emulator-5554 "comando-invalido")" || status=$?
[[ "$status" -eq 7 ]]
[[ "$output" == "comando falhou" ]]
[[ "$(cat "$MOCK_ADB_STATE")" == "1" ]]

echo "OK: retries ADB, processo ausente, falha persistente e erro remoto validados."
