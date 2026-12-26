#!/usr/bin/env bash
set -euo pipefail

source tests/android/adb-shell-retry.sh
source .github/scripts/find-apk-with-native-abi.sh

started_at=$SECONDS
AVD_NAME="${CINEHUB_AVD_NAME:-cinehub_google_tv_api36}"
ADB_SERIAL="${ANDROID_SERIAL:-}"
AVD_CONFIG="${ANDROID_AVD_HOME:-$HOME/.android/avd}/$AVD_NAME.avd/config.ini"

if [[ ! "$ADB_SERIAL" =~ ^emulator-[0-9]+$ ]]; then
  echo "::error::ReactiveCircus não forneceu ANDROID_SERIAL de um AVD Android Emulator."
  printf 'ANDROID_SERIAL=%s\n' "${ANDROID_SERIAL:-ausente}"
  exit 1
fi
export ANDROID_SERIAL="$ADB_SERIAL"

if [[ -z "${ANDROID_HOME:-}" || -z "${ANDROID_AVD_HOME:-}" ]]; then
  echo "::error::ReactiveCircus não exportou ANDROID_HOME/ANDROID_AVD_HOME."
  exit 1
fi
if [[ ! -s "$AVD_CONFIG" ]]; then
  echo "::error::Configuração do AVD Google TV não encontrada: $AVD_CONFIG"
  exit 1
fi

# O emulador pode normalizar config.ini durante o boot. A imagem selecionada
# deve ser validada no snapshot imutável capturado pelo pre-launch hook.
AVD_CONFIG_EVIDENCE="test-evidence/google-tv-avd-config.ini"
if [[ ! -s "$AVD_CONFIG_EVIDENCE" ]]; then
  echo "::error::Snapshot pré-boot da configuração Google TV não encontrado: $AVD_CONFIG_EVIDENCE"
  exit 1
fi
image_sysdir="$(sed -n 's/^image\.sysdir\.1=//p' "$AVD_CONFIG_EVIDENCE" | head -n 1)"
case "$image_sysdir" in
  *system-images/android-36/google-tv/x86_64*) ;;
  *)
    echo "::error::O snapshot pré-boot não selecionou a imagem Google TV API 36 x86_64."
    printf 'image.sysdir.1=%s\n' "$image_sysdir"
    exit 1
    ;;
esac
mkdir -p test-evidence
# The emulator may normalize memory sizes (e.g. 1536 -> 1536M) on boot.
# Keep the post-boot snapshot and validate the effective values semantically.
cp "$AVD_CONFIG" test-evidence/google-tv-avd-config-after-boot.ini
source .github/scripts/google-tv-avd-config.sh
validate_google_tv_avd_config "$AVD_CONFIG"

android --no-metrics --sdk="$ANDROID_HOME" -V | tee test-evidence/android-cli-version.txt
{
  echo "action=ReactiveCircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d (v2.38.0)"
  echo "avd_name=$AVD_NAME"
  echo "avd_serial=$ADB_SERIAL"
  echo "emulator_port=${EMULATOR_PORT:-unknown}"
  echo "system_image=$image_sysdir"
  echo "configured_physical_framebuffer=3840x2160"
  echo "configured_initial_density_dpi=640"
  echo "capture_gpu=auto"
  echo "started_at_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
} >test-evidence/google-tv-emulator-action-start.txt
# This console query is diagnostic only; a temporary ADB transport drop must
# not prevent the runtime checks below from retrying against the booted guest.
if ! adb -s "$ADB_SERIAL" emu avd name >>test-evidence/google-tv-emulator-action-start.txt 2>&1; then
  echo "avd_console_name=temporarily_unavailable" >>test-evidence/google-tv-emulator-action-start.txt
fi
dump_emulator_diagnostics() {
  echo "===== Diagnóstico Google TV / ReactiveCircus ====="
  adb devices -l || true
  adb -s "$ADB_SERIAL" get-state || true
  adb -s "$ADB_SERIAL" shell getprop sys.boot_completed || true
  adb -s "$ADB_SERIAL" logcat -d -b all -t 500 2>/dev/null | tail -n 500 || true
}

mapfile -t online_emulators < <(adb devices | awk '$1 ~ /^emulator-[0-9]+$/ && $2 == "device" { print $1 }')
if [[ "${#online_emulators[@]}" -ne 1 ]]; then
  echo "::error::Esperado exatamente um emulador Google TV online; encontrados: ${#online_emulators[@]}."
  dump_emulator_diagnostics
  exit 1
fi
if [[ "${online_emulators[0]}" != "$ADB_SERIAL" ]]; then
  echo "::error::O emulador online não corresponde ao ANDROID_SERIAL exportado pela Action."
  printf 'ANDROID_SERIAL=%s\nEmulador online=%s\n' "$ADB_SERIAL" "${online_emulators[0]}"
  dump_emulator_diagnostics
  exit 1
fi

timeout 30s adb -s "$ADB_SERIAL" wait-for-device
adb_state=""
for attempt in {1..15}; do
  adb_state="$(adb -s "$ADB_SERIAL" get-state 2>/dev/null | tr -d '\r' || true)"
  if [[ "$adb_state" == "device" ]]; then
    break
  fi
  sleep 1
done
if [[ "$adb_state" != "device" ]]; then
  echo "::error::ReactiveCircus não estabilizou o transporte ADB após o boot: state=${adb_state:-indisponível}."
  dump_emulator_diagnostics
  exit 1
fi
export CINEHUB_ADB_COMMAND_TIMEOUT_SECONDS="${CINEHUB_ADB_COMMAND_TIMEOUT_SECONDS:-30}"
adb_read() {
  local remote_command="$1"
  adb_shell_checked "$ADB_SERIAL" "$remote_command"
}
if ! booted="$(adb_read 'getprop sys.boot_completed' | tr -d '\r')"; then
  echo "::error::Não foi possível confirmar sys.boot_completed após estabilizar ADB."
  dump_emulator_diagnostics
  exit 1
fi
if [[ "$booted" != "1" ]]; then
  echo "::error::ReactiveCircus retornou antes de o boot Android concluir: boot_completed=$booted."
  dump_emulator_diagnostics
  exit 1
fi

# Valida o guest que realmente iniciou, não apenas a configuração pré-boot.
# Leituras repetem apenas quando o adbd não confirma que criou o shell remoto.
if ! runtime_avd_name="$(adb_read 'getprop ro.boot.qemu.avd_name' | tr -d '\r')"; then
  echo "::error::Não foi possível ler o nome do AVD no guest Google TV."
  dump_emulator_diagnostics
  exit 1
fi
if ! runtime_api_level="$(adb_read 'getprop ro.build.version.sdk' | tr -d '\r')"; then
  echo "::error::Não foi possível ler a API Android do guest Google TV."
  dump_emulator_diagnostics
  exit 1
fi
if ! runtime_characteristics="$(adb_read 'getprop ro.build.characteristics' | tr -d '\r')"; then
  echo "::error::Não foi possível ler build characteristics do guest Google TV."
  dump_emulator_diagnostics
  exit 1
fi
if ! runtime_features="$(adb_read 'pm list features' | tr -d '\r')"; then
  echo "::error::Não foi possível ler os recursos do guest Google TV."
  dump_emulator_diagnostics
  exit 1
fi
if [[ "$runtime_avd_name" != "$AVD_NAME" ]]; then
  echo "::error::O guest iniciado não corresponde ao AVD Google TV solicitado."
  printf 'AVD esperado: %s\nAVD iniciado: %s\n' "$AVD_NAME" "$runtime_avd_name"
  exit 1
fi
if [[ "$runtime_api_level" != "36" ]]; then
  echo "::error::O guest Google TV deveria executar API 36."
  printf 'API esperada: 36\nAPI iniciada: %s\n' "$runtime_api_level"
  exit 1
fi
if ! grep -Fxq 'feature:android.software.leanback' <<<"$runtime_features"; then
  echo "::error::O guest iniciado não declara android.software.leanback."
  printf '%s\n' "$runtime_features"
  exit 1
fi
{
  printf 'avd_name=%s\n' "$runtime_avd_name"
  printf 'api_level=%s\n' "$runtime_api_level"
  printf 'build_characteristics=%s\n' "$runtime_characteristics"
  echo 'leanback_feature=true'
} >test-evidence/google-tv-runtime-profile.txt

# Inicia o app no baseline 720p; 1080p e 4K serão aplicados depois.
adb_read 'wm size 1280x720' >/dev/null
adb_read 'wm density 213' >/dev/null
sleep 5
baseline_size="$(adb_read 'wm size' | tr -d '\r')"
baseline_density="$(adb_read 'wm density' | tr -d '\r')"
if [[ "$baseline_size" != *"Override size: 1280x720"* ]]; then
  echo "::error::Não foi possível aplicar o baseline 720p ao AVD."
  printf '%s\n' "$baseline_size"
  exit 1
fi
if [[ "$baseline_density" != *"Override density: 213"* ]]; then
  echo "::error::Não foi possível aplicar densidade tvdpi ao AVD."
  printf '%s\n' "$baseline_density"
  exit 1
fi

if ! apk="$(find_apk_with_native_abi x86_64 signed/*.apk)"; then
  echo "::error::APK com bibliotecas nativas x86_64 para o teste no emulador não foi gerado."
  find signed -maxdepth 1 -type f -name '*.apk' -print | sort
  exit 1
fi
adb install -r "$apk"
elapsed=$((SECONDS - started_at))
echo "Emulador pronto e APK instalado em ${elapsed}s."
# Preserve o buffer crash: ele contém stack traces que podem desaparecer
# quando os buffers gerais são limpos ou sobrescritos durante o boot do Google TV.
mkdir -p test-evidence
adb logcat -b crash -d -v threadtime >test-evidence/prelaunch-crash-buffer.txt || true
# Limpa apenas buffers ruidosos; não apaga o buffer crash.
adb logcat -b main -b system -b events -c
# Em Google TV, iniciar pela categoria Leanback evita depender do launcher de celular.
# Verifica a sobrevivência do processo após a abertura e cada tecla.
# Se houver encerramento, coleta motivo de saída, atividade em primeiro plano,
# processos e logcat completo antes de falhar o job.
diagnose_app_exit() {
  local stage="$1"
  echo "::error::CineHub não permaneceu ativo: $stage."
  echo "===== Estado do ADB ====="
  adb devices -l || true
  echo "===== Processos CineHub ====="
  adb shell ps -A | grep -i 'cinehub\|com.cinehub.app' || true
  echo "===== Atividade em primeiro plano ====="
  adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity|Resumed:' || true
  echo "===== Motivos de encerramento registrados pelo Android ====="
  adb shell dumpsys activity exit-info com.cinehub.app || true
  echo "===== Buffer crash (preservado desde antes do launch) ====="
  adb logcat -b crash -d -v threadtime -t 500 | tee test-evidence/postlaunch-crash-buffer.txt || true
  echo "===== Exceções Android nos demais buffers ====="
  adb logcat -d -b main -b system -b events -v threadtime -t 1200 | grep -i -E 'FATAL EXCEPTION|AndroidRuntime|am_crash|am_kill|Force finishing|Killing .*com.cinehub.app|Process .*com.cinehub.app|libc.*(fatal|signal)|tombstone' | tail -n 250 || true
  echo "===== Últimas linhas do logcat ====="
  adb logcat -d -b all -v threadtime -t 500 | tail -n 500 || true
  echo "===== Evidência de saída do processo ====="
  adb shell dumpsys activity exit-info com.cinehub.app >test-evidence/android-exit-info.txt 2>&1 || true
  cat test-evidence/android-exit-info.txt || true
  exit 1
}
transient_recovery_attempted=0
diagnose_adb_unavailable() {
  local stage="$1"
  {
    echo "failure=adb_transport_unavailable:$stage"
    echo "timestamp_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "===== Estado do ADB ====="
    adb devices -l 2>&1 || true
    echo "===== Últimas linhas do emulador ====="
    adb -s "$ADB_SERIAL" logcat -d -b all -v threadtime -t 500 2>/dev/null | tail -n 200 || true
    echo "===== Logcat disponível ====="
    adb logcat -d -b all -v threadtime -t 500 2>&1 || true
  } >test-evidence/adb-failure-diagnostics.txt
  cat test-evidence/adb-failure-diagnostics.txt >&2
  exit 1
}
diagnose_android_shell_failure() {
  local stage="$1"
  local status="$2"
  {
    echo "failure=android_shell_command_failed:$stage"
    echo "status=$status"
    echo "timestamp_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "===== Estado do ADB ====="
    adb devices -l 2>&1 || true
    echo "===== Logcat disponível ====="
    adb logcat -d -b all -v threadtime -t 500 2>&1 || true
  } >test-evidence/android-shell-command-failure.txt
  cat test-evidence/android-shell-command-failure.txt >&2
  exit 1
}
adb_action() {
  local stage="$1"
  local command="$2"
  local output="" status=0
  if output="$(adb_shell_checked "$ADB_SERIAL" "$command" safe-fork-retry)"; then
    if [ -n "$output" ]; then
      printf '%s\n' "$output"
    fi
    return 0
  else
    status=$?
  fi
  if [ "$status" -eq 125 ]; then
    diagnose_adb_unavailable "$stage (transporte ADB após execução one-shot)"
  fi
  diagnose_android_shell_failure "$stage" "$status"
}
check_app_alive() {
  local stage="$1"
  local app_pid="" pid_status=0
  if app_pid="$(adb_shell_checked "$ADB_SERIAL" "pidof com.cinehub.app")"; then
    :
  else
    pid_status=$?
    if [ "$pid_status" -ne 1 ]; then
      diagnose_adb_unavailable "$stage (pidof status=$pid_status)"
    fi
  fi

  if [ -z "$app_pid" ]; then
    local exit_info="" exit_info_status=0
    if exit_info="$(adb_shell_checked "$ADB_SERIAL" "dumpsys activity exit-info com.cinehub.app")"; then
      :
    else
      exit_info_status=$?
      if [ "$exit_info_status" -eq 125 ]; then
        diagnose_adb_unavailable "$stage (consulta de exit-info)"
      fi
    fi

    # Google TV images can transiently kill dependent apps when the GMS
    # persistent process/provider restarts during first-boot provisioning.
    # Recover only this explicit platform exit reason, once; all app crashes
    # and other exit reasons remain hard failures.
    if [ "$transient_recovery_attempted" -eq 0 ] &&
      grep -Fq 'reason=12 (DEPENDENCY DIED)' <<<"$exit_info" &&
      grep -Fq 'com.google.android.gms/.fonts.provider.FontsProvider' <<<"$exit_info" &&
      grep -Fq 'com.google.android.gms.persistent' <<<"$exit_info"; then
      transient_recovery_attempted=1
      echo "::warning::Android encerrou o CineHub porque o processo do provedor FontsProvider do Google Play Services morreu. Aguardando estabilização e repetindo a inicialização uma única vez."
      sleep 15
      adb_action "GMS recovery launch" "monkey -p com.cinehub.app -c android.intent.category.LEANBACK_LAUNCHER -v 1"
      sleep 20
      if app_pid="$(adb_shell_checked "$ADB_SERIAL" "pidof com.cinehub.app")"; then
        :
      else
        pid_status=$?
        if [ "$pid_status" -ne 1 ]; then
          diagnose_adb_unavailable "$stage após recuperação GMS (pidof status=$pid_status)"
        fi
      fi
    fi

    if [ -z "$app_pid" ]; then
      diagnose_app_exit "$stage"
    fi
  fi
  echo "CineHub ativo ($stage), PID: $app_pid"
}
# O teste precisa começar em estado first-run determinístico.
# Limpa somente os dados do app no AVD descartável; nunca altera dados do host.
adb_action "reset first-run consent state" "pm clear com.cinehub.app"
# O launcher só é repetido quando o adbd confirma que não criou o shell.
adb_action "launch CineHub" "monkey -p com.cinehub.app -c android.intent.category.LEANBACK_LAUNCHER -v 1"
sleep 20
check_app_alive "após a inicialização"
# Não enviar D-pad aqui: a primeira tela pode ser o consentimento obrigatório.
# O teste instrumentado real localiza e aciona Permitir antes de navegar.
mkdir -p test-evidence
adb exec-out screencap -p >test-evidence/google-tv-first-run-consent.png
test -s test-evidence/google-tv-first-run-consent.png
file test-evidence/google-tv-first-run-consent.png | grep -Fq 'PNG image data'
# O primeiro screenshot é explicitamente o consentimento. Para validar a Home
# real da Activity de produção, opt-out somente neste AVD descartável de CI.
adb_action "dump first-run consent hierarchy" "uiautomator dump /sdcard/cinehub-consent.xml"
adb_action "read first-run consent hierarchy" "cat /sdcard/cinehub-consent.xml" >"test-evidence/google-tv-first-run-consent.xml"
# Use the actual Google TV remote action. The production Compose consent
# explicitly focuses "Não permitir" first; do not synthesize touchscreen taps.
adb_action "activate default first-run consent denial with Google TV D-pad" "input keyevent KEYCODE_DPAD_CENTER"
sleep 12
check_app_alive "após a escolha de consentimento no AVD"
adb_action "dump production Home hierarchy" "uiautomator dump /sdcard/cinehub-home.xml"
adb_action "read production Home hierarchy" "cat /sdcard/cinehub-home.xml" >"$RUNNER_TEMP/cinehub-home.xml"
python3 - "$RUNNER_TEMP/cinehub-home.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
labels = [
    (node.attrib.get("text", "") + " " + node.attrib.get("content-desc", "")).strip()
    for node in root.iter("node")
]
if any("Ajude a melhorar o CineHub" in label for label in labels):
    raise SystemExit("A tela ainda está no consentimento; a Home de produção não foi aberta.")
if not any(label in {"Início", "Pesquisar", "Biblioteca"} for label in labels):
    raise SystemExit(f"Não foi possível identificar a navegação da Home de produção: {labels}")
PY
adb exec-out screencap -p >test-evidence/google-tv-home-after-consent.png
test -s test-evidence/google-tv-home-after-consent.png
file test-evidence/google-tv-home-after-consent.png | grep -Fq 'PNG image data'

validate_home_profile() {
  local profile="$1"
  local resolution="$2"
  local density="$3"
  local expected_width="$4"
  local expected_height="$5"
  local screenshot="test-evidence/google-tv-home-${profile}.png"
  local context="test-evidence/display-profiles.txt"

  # The AVD boots at 640 dpi so WindowManager loads the xxxhdpi 3840 px
  # config_maxUiWidth before display overrides are applied. For 4K, restore
  # that boot-time density and physical framebuffer instead of forcing a size.
  if [[ "$profile" == "4k" ]]; then
    adb_action "restore 4K native display density" "wm density reset"
    adb_action "restore 4K native display resolution" "wm size reset"
  else
    adb_action "set ${profile} display resolution" "wm size ${resolution}"
    adb_action "set ${profile} display density" "wm density ${density}"
  fi
  sleep 5
  check_app_alive "após configurar ${profile}"

  local size_state density_state logical_size_dp max_ui_width_state max_ui_width expected_max_ui_width
  size_state="$(adb_action "verify ${profile} display resolution" "wm size")"
  density_state="$(adb_action "verify ${profile} display density" "wm density")"
  max_ui_width_state="$(adb_action "read Android TV config_maxUiWidth for ${profile}" "cmd overlay lookup --verbose android android:integer/config_maxUiWidth")"
  max_ui_width="$(printf '%s\n' "$max_ui_width_state" | tail -n 1)"
  case "$density" in
    213) expected_max_ui_width=1280 ;;
    320) expected_max_ui_width=1920 ;;
    640) expected_max_ui_width=3840 ;;
    *)
      echo "::error::Densidade não mapeada para os buckets Android TV suportados: ${density} dpi."
      return 1
      ;;
  esac
  if ! [[ "$max_ui_width" =~ ^[0-9]+$ ]]; then
    echo "::error::Não foi possível ler config_maxUiWidth efetivo do Android TV."
    printf '%s\n' "$max_ui_width_state"
    return 1
  fi
  if [[ "$max_ui_width" != "0" && "$max_ui_width" != "$expected_max_ui_width" ]]; then
    echo "::error::config_maxUiWidth não corresponde ao bucket de densidade do perfil ${profile}."
    printf 'Esperado: 0 (sem limite no SDK) ou %s px; recebido: %s px\n' "$expected_max_ui_width" "$max_ui_width"
    printf '%s\n' "$max_ui_width_state"
    return 1
  fi
  if [[ "$size_state" != *"Physical size: 3840x2160"* ]]; then
    echo "::error::O framebuffer físico nativo 4K foi alterado durante o perfil ${profile}."
    printf '%s\n%s\n' "$size_state" "$density_state"
    return 1
  fi
  if [[ "$profile" == "4k" ]]; then
    if [[ "$size_state" == *"Override size:"* ]]; then
      echo "::error::O perfil 4K deve restaurar o framebuffer físico sem override de resolução."
      printf '%s\n' "$size_state"
      return 1
    fi
  elif [[ "$size_state" != *"Override size: ${resolution}"* ]]; then
    echo "::error::O override de resolução ${resolution} não foi aplicado exatamente no perfil ${profile}."
    printf '%s\n' "$size_state"
    return 1
  fi
  if [[ "$density_state" != *"Physical density: 640"* ]]; then
    echo "::error::A densidade física nativa do AVD mudou durante o perfil ${profile}."
    printf '%s\n' "$density_state"
    return 1
  fi
  if [[ "$profile" == "4k" ]]; then
    if [[ "$density_state" == *"Override density:"* ]]; then
      echo "::error::O perfil 4K deve restaurar a densidade inicial xxxhdpi sem override."
      printf '%s\n' "$density_state"
      return 1
    fi
  elif [[ "$density_state" != *"Override density: ${density}"* ]]; then
    echo "::error::O override de densidade ${density} dpi não foi aplicado no perfil ${profile}."
    printf '%s\n' "$density_state"
    return 1
  fi
  logical_size_dp="$(
    python3 - "$resolution" "$density" <<'PY'
import sys
width, height = map(int, sys.argv[1].split("x"))
density = int(sys.argv[2])
print(f"{round(width * 160 / density)}x{round(height * 160 / density)}")
PY
  )"
  if [[ ("${profile}" == "1080p" || "${profile}" == "4k") &&
    "$logical_size_dp" != "960x540" ]]; then
    echo "::error::O perfil ${profile} deveria expor 960x540 dp, recebeu ${logical_size_dp} dp."
    return 1
  fi

  local activity_dump="test-evidence/google-tv-home-${profile}-activity.txt"
  adb_action "capture ${profile} foreground Activity" "dumpsys activity activities" >"$activity_dump"
  local resumed_activity display_state
  resumed_activity="$(grep -E 'topResumedActivity|mResumedActivity' "$activity_dump" | head -n 1 || true)"
  display_state="$(
    grep -A 2 -E 'Display: mDisplayId=0' "$activity_dump" |
      grep -m1 -E '(^|[[:space:]])cur=' || true
  )"
  if [[ "$resumed_activity" != *"com.cinehub.app"* ||
    "$resumed_activity" != *"CineHubComposeShellActivity"* ]]; then
    echo "::error::A captura ${profile} não está na Activity Compose de produção."
    printf 'Activity em primeiro plano: %s\n' "$resumed_activity"
    cat "$activity_dump"
    return 1
  fi
  if [[ "$display_state" != *"cur=${resolution}"* ||
    "$display_state" != *"app=${resolution}"* ]]; then
    echo "::error::A área ativa do Android difere da resolução pedida no perfil ${profile}."
    printf 'Display: %s\n' "$display_state"
    printf 'Display ativo completo:\n'
    grep -A 2 -E 'Display: mDisplayId=0' "$activity_dump" || true
    return 1
  fi
  {
    printf 'profile=%s\n' "$profile"
    printf 'resolution=%s\n' "$resolution"
    printf 'density_dpi=%s\n' "$density"
    printf 'logical_size_dp=%s\n' "$logical_size_dp"
    printf 'config_maxUiWidth_px=%s\n' "$max_ui_width"
    printf 'wm_size_state=%s\n' "${size_state//$'\n'/; }"
    printf 'wm_density_state=%s\n' "${density_state//$'\n'/; }"
    printf 'activity_display_state=%s\n' "$display_state"
    printf 'screenshot=%s\n' "$screenshot"
  } >>"$context"

  adb exec-out screencap -p >"$screenshot"
  test -s "$screenshot"
  python3 - "$screenshot" "$expected_width" "$expected_height" <<'PY'
import struct
import sys
from pathlib import Path

image_path = Path(sys.argv[1])
expected_width, expected_height = map(int, sys.argv[2:4])
with image_path.open("rb") as image_file:
    header = image_file.read(24)
if header[:8] != b"\x89PNG\r\n\x1a\n":
    raise SystemExit(f"{image_path}: captura não é PNG")
width, height = struct.unpack(">II", header[16:24])
if (width, height) != (expected_width, expected_height):
    raise SystemExit(
        f"{image_path}: esperado {expected_width}x{expected_height}, "
        f"recebido {width}x{height}"
    )
PY
}

mkdir -p test-evidence
printf 'profile=720p\nresolution=1280x720\ndensity_dpi=213\nlogical_size_dp=962x541\nscreenshot=test-evidence/google-tv-home-after-consent.png\n' >>test-evidence/display-profiles.txt
validate_home_profile "1080p" "1920x1080" 320 1920 1080
validate_home_profile "4k" "3840x2160" 640 3840 2160

# Restore the low-cost baseline before the instrumented suite and recording.
adb_action "restore Google TV baseline resolution" "wm size 1280x720"
adb_action "restore Google TV baseline density" "wm density 213"
sleep 5
check_app_alive "após restaurar perfil de 720p"
mkdir -p test-evidence/compose-focus
cat >test-evidence/compose-focus/capture-context.txt <<'EOF'
production-home screenshots: CineHubComposeShellActivity, launched from LEANBACK_LAUNCHER after explicit telemetry opt-out in the disposable CI AVD. Each 1080p/4K capture is accepted only when topResumedActivity/mResumedActivity still identifies com.cinehub.app/CineHubComposeShellActivity.
google-tv-first-run-consent.png: the real first-run production consent screen before the AVD-only opt-out.
screen-recording/*.mp4: continuous AVD recording; includes production startup and separate instrumented CineHubTvDpadTestHostActivity sessions.
compose-focus screenshots captured by the instrumentation cleanup hook may show whichever Activity is foreground at test completion; inspect activity.txt and window-hierarchy.xml before classifying them.
Test-host Home uses synthetic catalog data and is not a production-app screenshot.
EOF
# A Activity Compose é exported=false e o teste instrumentado a inicia
# pelo próprio runner. Não usar run-as: o pacote de teste pode apontar
# para um target não-debuggable. A evidência é coletada do logcat e do
# framebuffer do emulador, sem habilitar debuggable no APK de produção.
mkdir -p test-evidence/compose-focus
# Evidência é coletada também em falhas: o trap roda antes do upload-artifact.
# Cada comando ADB é best-effort para não mascarar o erro original do Gradle.
SCREEN_RECORD_DIR="test-evidence/screen-recording"
SCREEN_RECORD_STOP="$RUNNER_TEMP/cinehub-screenrecord.stop"
SCREEN_RECORD_LOG="$RUNNER_TEMP/cinehub-screenrecord.log"
SCREEN_RECORD_PID=""
mkdir -p "$SCREEN_RECORD_DIR"
rm -f "$SCREEN_RECORD_STOP"
SCREEN_RECORD_STOPPED=false
stop_screen_recording() {
  if [ "${SCREEN_RECORD_STOPPED:-false}" = true ]; then
    return 0
  fi
  SCREEN_RECORD_STOPPED=true
  # Encerra a captura após os testes para não contaminar o perfil de memória.
  touch "$SCREEN_RECORD_STOP"
  adb -s "$ADB_SERIAL" shell "kill -INT \$(pidof screenrecord)" >/dev/null 2>&1 || true
  if [ -n "${SCREEN_RECORD_PID:-}" ]; then
    wait "$SCREEN_RECORD_PID" 2>/dev/null || true
    SCREEN_RECORD_PID=""
  fi
  if [ -f "$SCREEN_RECORD_LOG" ]; then
    cp "$SCREEN_RECORD_LOG" test-evidence/screen-recording/recording.log 2>/dev/null || true
  fi
  if compgen -G "test-evidence/screen-recording/*.mp4" >/dev/null; then
    {
      echo "format=MP4"
      echo "resolution=1280x720"
      echo "bitrate=2000000"
      echo "segment_limit_seconds=170"
      echo "started_before=connectedDebugAndroidTest"
      echo "ended_after=connectedDebugAndroidTest"
      find test-evidence/screen-recording -maxdepth 1 -name '*.mp4' -printf '%f %s bytes\\n' | sort
    } >test-evidence/screen-recording/recording-index.txt
  else
    echo "::warning::Nenhum segmento MP4 válido foi produzido pelo emulador."
  fi
}
collect_google_tv_evidence() {
  set +e
  stop_screen_recording
  evidence="test-evidence/compose-focus"
  mkdir -p "$evidence" test-evidence/android-test-results
  UI_EVIDENCE_REMOTE="/sdcard/Download/cinehub-marco1-evidence"
  mkdir -p "$evidence/ui-states"
  adb -s "$ADB_SERIAL" pull "$UI_EVIDENCE_REMOTE" "$evidence/ui-states" >/dev/null 2>&1
  adb -s "$ADB_SERIAL" logcat -d -b all -v threadtime >"$evidence/logcat-full.txt" 2>&1
  adb -s "$ADB_SERIAL" logcat -d -v threadtime -s CineHubFocusDiag:I "*:S" >"$evidence/focus-logcat.txt" 2>&1
  adb -s "$ADB_SERIAL" exec-out screencap -p >"$evidence/focus-screen.png" 2>/dev/null
  if [ -s "$evidence/focus-screen.png" ] && ! file "$evidence/focus-screen.png" | grep -Fq "PNG image data"; then
    rm -f "$evidence/focus-screen.png"
  fi
  adb -s "$ADB_SERIAL" shell dumpsys activity activities >"$evidence/activity.txt" 2>&1
  adb -s "$ADB_SERIAL" shell dumpsys window windows >"$evidence/windows.txt" 2>&1
  adb -s "$ADB_SERIAL" shell dumpsys input >"$evidence/input.txt" 2>&1
  adb -s "$ADB_SERIAL" shell dumpsys accessibility >"$evidence/accessibility.txt" 2>&1
  adb -s "$ADB_SERIAL" shell dumpsys meminfo com.cinehub.app >"$evidence/app-meminfo.txt" 2>&1
  adb -s "$ADB_SERIAL" shell uiautomator dump /sdcard/cinehub-window.xml >"$evidence/uiautomator-dump-command.txt" 2>&1
  adb -s "$ADB_SERIAL" pull /sdcard/cinehub-window.xml "$evidence/window-hierarchy.xml" >>"$evidence/uiautomator-dump-command.txt" 2>&1
  cp "$RUNNER_TEMP/google-tv-instrumented-tests.log" "$evidence/gradle-instrumented-tests.log" 2>/dev/null
  cp -R src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected "$RUNNER_TEMP/cinehub-android-test-results" 2>/dev/null
  cp -R src-tauri/plugins/tauri-plugin-exoplayer/android/build/reports/androidTests/connected "$RUNNER_TEMP/cinehub-android-test-reports" 2>/dev/null
  if [ -d "$RUNNER_TEMP/cinehub-android-test-results" ]; then
    cp -R "$RUNNER_TEMP/cinehub-android-test-results/." test-evidence/android-test-results/
  fi
  if [ -d "$RUNNER_TEMP/cinehub-android-test-reports" ]; then
    mkdir -p test-evidence/android-test-reports
    cp -R "$RUNNER_TEMP/cinehub-android-test-reports/." test-evidence/android-test-reports/
  fi
  {
    echo "run_id=$GITHUB_RUN_ID"
    echo "run_attempt=$GITHUB_RUN_ATTEMPT"
    echo "commit=$GITHUB_SHA"
    echo "adb_serial=$ADB_SERIAL"
    echo "captured_at_utc=$(date -u +%Y-%m-%dT%H:%M:%SZ)"
    echo "test_command=connectedDebugAndroidTest"
    echo "gradle_log_present=$([ -s "$RUNNER_TEMP/google-tv-instrumented-tests.log" ] && echo yes || echo no)"
    find test-evidence -type f -printf "%p %s bytes\\n" | sort
  } >"$evidence/diagnostics-manifest.txt"
  find test-evidence -type f -printf "%p %s bytes\\n" | sort
}
trap collect_google_tv_evidence EXIT
# Remove stale images so every collected screenshot belongs to this test run.
UI_EVIDENCE_REMOTE="/sdcard/Download/cinehub-marco1-evidence"
adb -s "$ADB_SERIAL" shell rm -rf "$UI_EVIDENCE_REMOTE"
# Gravação contínua do emulador Google TV em segmentos MP4 de até 170s.
record_emulator_screen() {
  local segment=0 remote status
  while [ ! -f "$SCREEN_RECORD_STOP" ]; do
    segment=$((segment + 1))
    remote="/sdcard/cinehub-instrumented-tests-$(printf '%03d' "$segment").mp4"
    adb -s "$ADB_SERIAL" shell rm -f "$remote" >/dev/null 2>&1 || true
    status=0
    adb -s "$ADB_SERIAL" shell screenrecord --time-limit 170 --bit-rate 2000000 --size 1280x720 "$remote" >/dev/null 2>&1 || status=$?
    if adb -s "$ADB_SERIAL" pull "$remote" "$SCREEN_RECORD_DIR/$(printf 'segment-%03d.mp4' "$segment")" >/dev/null 2>&1; then
      if [ ! -s "$SCREEN_RECORD_DIR/$(printf 'segment-%03d.mp4' "$segment")" ] || ! file "$SCREEN_RECORD_DIR/$(printf 'segment-%03d.mp4' "$segment")" | grep -Eqi 'ISO Media|MP4'; then
        rm -f "$SCREEN_RECORD_DIR/$(printf 'segment-%03d.mp4' "$segment")"
        echo "Segmento $segment descartado: MP4 vazio ou inválido."
      fi
    else
      echo "Não foi possível recuperar o segmento $segment (screenrecord status=$status)."
    fi
    adb -s "$ADB_SERIAL" shell rm -f "$remote" >/dev/null 2>&1 || true
    [ -f "$SCREEN_RECORD_STOP" ] && break
    [ "$status" -ne 0 ] && sleep 2
  done
}
record_emulator_screen >"$SCREEN_RECORD_LOG" 2>&1 &
SCREEN_RECORD_PID=$!
sleep 2
if ! kill -0 "$SCREEN_RECORD_PID" 2>/dev/null; then
  echo "::error::O processo local de gravação da TV não iniciou."
  cat "$SCREEN_RECORD_LOG" || true
  exit 1
fi
recording_started=false
for attempt in $(seq 1 10); do
  if adb -s "$ADB_SERIAL" shell pidof screenrecord >/dev/null 2>&1; then
    recording_started=true
    break
  fi
  sleep 1
done
if [ "$recording_started" != true ]; then
  echo "::error::O screenrecord remoto não iniciou no emulador Google TV."
  cat "$SCREEN_RECORD_LOG" || true
  exit 1
fi
(
  cd src-tauri/gen/android
  # Preserva o código de saída do Gradle através do tee.
  set -o pipefail
  # O plugin Android ainda possui tarefas incompatíveis com a serialização
  # do configuration cache. Desabilitá-lo aqui não afeta o build cache.
  for attempt in 1 2 3; do
    log_file="$RUNNER_TEMP/google-tv-instrumented-tests.log"
    if ./gradlew --no-configuration-cache -Pandroid.experimental.androidTest.useUnifiedTestPlatform=false connectedDebugAndroidTest 2>&1 | tee "$log_file"; then
      break
    else
      gradle_status=${PIPESTATUS[0]}
    fi

    # Maven Central pode aplicar rate limit (HTTP 429) em runners
    # compartilhados. Repetir apenas falhas transitórias de resolução.
    if [ "$attempt" -ge 3 ] || ! grep -Eqi 'HTTP 429|status code 429|Too Many Requests' "$log_file"; then
      exit "$gradle_status"
    fi

    delay=$((attempt * 20))
    echo "::warning::Maven Central respondeu HTTP 429; repetindo testes instrumentados em ${delay}s (tentativa $((attempt + 1))/3)."
    sleep "$delay"
  done
)
mkdir -p test-evidence/compose-focus/ui-states
if ! adb -s "$ADB_SERIAL" pull \
  "$UI_EVIDENCE_REMOTE" \
  "test-evidence/compose-focus/ui-states"; then
  echo "::error::Não foi possível recuperar as capturas instrumentadas Google TV."
  exit 1
fi
for screenshot in google-tv-home-retry-test-host.png google-tv-card-expanded-test-host.png; do
  if [ ! -s "test-evidence/compose-focus/ui-states/cinehub-marco1-evidence/$screenshot" ]; then
    echo "::error::Captura instrumentada Google TV ausente: $screenshot"
    exit 1
  fi
done
# A captura de tela é evidência dos testes, não parte da medição de memória.
# O trap mantém a coleta em caso de falha; aqui encerramos antes do perfil.
stop_screen_recording
# PRs e pushes usam smoke curto; o perfil completo continua no nightly/manual.
mkdir -p memory-profile
if [[ "$GITHUB_EVENT_NAME" == "schedule" || "$GITHUB_EVENT_NAME" == "workflow_dispatch" ]]; then
  profile_duration=180
  echo "Executando perfil completo de memória (180s)."
else
  profile_duration=30
  echo "Executando smoke de memória (30s); perfil completo fica no nightly/manual."
fi
bash tests/android/profile-emulator-memory.sh "$profile_duration" 5 memory-profile
check_app_alive "após os testes instrumentados da shell Jetpack Compose"
# Valida a Activity em primeiro plano e guarda evidência visual do estado final.
adb_shell_checked "$ADB_SERIAL" "dumpsys activity activities" >"$RUNNER_TEMP/cinehub-activity.txt"
if ! grep -E 'mResumedActivity|topResumedActivity|Resumed:' "$RUNNER_TEMP/cinehub-activity.txt" | grep -Fq 'com.cinehub.app'; then
  echo "::error::CineHub permanece em execução, mas não está em primeiro plano no Google TV."
  cat "$RUNNER_TEMP/cinehub-activity.txt"
  exit 1
fi
mkdir -p test-evidence
adb exec-out screencap -p >test-evidence/google-tv-home-after-instrumentation.png
test -s test-evidence/google-tv-home-after-instrumentation.png
file test-evidence/google-tv-home-after-instrumentation.png | grep -Fq 'PNG image data'
test "$(stat -c '%s' test-evidence/google-tv-home-after-instrumentation.png)" -gt 10000
adb_action "dump final foreground Home hierarchy" "uiautomator dump /sdcard/cinehub-home-final.xml"
adb_action "read final foreground Home hierarchy" "cat /sdcard/cinehub-home-final.xml" >"$RUNNER_TEMP/cinehub-home-final.xml"
python3 - "$RUNNER_TEMP/cinehub-home-final.xml" <<'PY'
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
labels = [
    (node.attrib.get("text", "") + " " + node.attrib.get("content-desc", "")).strip()
    for node in root.iter("node")
]
if any("Ajude a melhorar o CineHub" in label for label in labels):
    raise SystemExit("Screenshot final incorreto: consentimento ainda está em primeiro plano.")
if not any(label in {"Início", "Pesquisar", "Biblioteca"} for label in labels):
    raise SystemExit(f"Screenshot final sem navegação Home identificável: {labels}")
PY
cp "$RUNNER_TEMP/cinehub-activity.txt" test-evidence/
adb logcat -d -b all -v threadtime -t 1000 >test-evidence/google-tv-logcat.txt
