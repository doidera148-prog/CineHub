#!/usr/bin/env bash
set -euo pipefail

EVIDENCE="$GITHUB_WORKSPACE/test-evidence/mobile"
MOBILE_LOG="$RUNNER_TEMP/cinehub-mobile-journey-tests.log"
MOBILE_FULL_LOG="$RUNNER_TEMP/cinehub-mobile-full-instrumented-tests.log"
RECORD_STOP="$RUNNER_TEMP/cinehub-mobile-screenrecord.stop"
RECORD_LOG="$RUNNER_TEMP/cinehub-mobile-screenrecord.log"
EMULATOR_LOG="$RUNNER_TEMP/cinehub-mobile-emulator.log"
MOBILE_SERIAL=""
RECORD_PID=""
RECORDING_STATUS=1
full_suite_status=0
journey_status=0
test_status=1
launch_status=1
app_pid=""

mkdir -p "$EVIDENCE"
rm -f "$RECORD_STOP"

ADB_BIN="$(command -v adb)"
test -x "$ADB_BIN"
adb() {
  local timeout_seconds=20 arg
  for arg in "$@"; do
    case "$arg" in
      shell) timeout_seconds=30 ;;
      screenrecord) timeout_seconds=190 ;;
      install) timeout_seconds=180 ;;
      pull) timeout_seconds=90 ;;
    esac
  done
  if timeout --signal=TERM --kill-after=5s "${timeout_seconds}s" "$ADB_BIN" "$@"; then
    return 0
  else
    local status=$?
    if [ "$status" -eq 124 ] || [ "$status" -eq 137 ]; then
      echo "::error::ADB mobile excedeu ${timeout_seconds}s: $*" >&2
    fi
    return "$status"
  fi
}

cleanup() {
  set +e
  touch "$RECORD_STOP"
  if [ -n "$MOBILE_SERIAL" ]; then
    adb -s "$MOBILE_SERIAL" shell "kill -INT \$(pidof screenrecord)" >/dev/null 2>&1
  fi
  if [ -n "$RECORD_PID" ]; then
    wait "$RECORD_PID" 2>/dev/null
  fi
  if [ -n "$MOBILE_SERIAL" ]; then
    mkdir -p "$EVIDENCE/screenshots"
    screenshot_source="/sdcard/Android/data/com.cinehub.exoplayer.test/files/cinehub-journey"
    if adb -s "$MOBILE_SERIAL" shell test -d "$screenshot_source"; then
      adb -s "$MOBILE_SERIAL" pull "$screenshot_source/." "$EVIDENCE/screenshots/" || true
    else
      echo "::warning::Diretório de screenshots ausente no pacote alvo: $screenshot_source"
      adb -s "$MOBILE_SERIAL" shell ls -la "/sdcard/Android/data/com.cinehub.exoplayer/files" \
        >"$EVIDENCE/screenshot-source-diagnostics.txt" 2>&1 || true
    fi
    if bash tests/android/merge-screen-recordings.sh "$EVIDENCE" "$EVIDENCE/full-journey.mp4"; then
      RECORDING_STATUS=0
    else
      echo "::warning::Não foi possível consolidar a gravação MP4 mobile."
    fi
    adb -s "$MOBILE_SERIAL" logcat -d -b all -v threadtime >"$EVIDENCE/logcat-full.txt" 2>&1
    adb -s "$MOBILE_SERIAL" logcat -d -b crash -v threadtime >"$EVIDENCE/crash-buffer.txt" 2>&1
    adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/final-screen.png" 2>/dev/null
    if [ -s "$EVIDENCE/final-screen.png" ] && ! file "$EVIDENCE/final-screen.png" | grep -Fq "PNG image data"; then
      rm -f "$EVIDENCE/final-screen.png"
    fi
    adb -s "$MOBILE_SERIAL" shell dumpsys activity activities >"$EVIDENCE/activity.txt" 2>&1
    adb -s "$MOBILE_SERIAL" shell dumpsys meminfo com.cinehub.app >"$EVIDENCE/app-meminfo.txt" 2>&1
  fi
  if [ -f "$RECORD_LOG" ]; then
    cp "$RECORD_LOG" "$EVIDENCE/recording.log"
  fi
  if [ -f "$EMULATOR_LOG" ]; then
    cp "$EMULATOR_LOG" "$EVIDENCE/emulator.log"
  fi
  if [ -s "$MOBILE_FULL_LOG" ]; then
    cp "$MOBILE_FULL_LOG" "$EVIDENCE/gradle-full-suite.log"
  fi
  if [ -s "$MOBILE_LOG" ]; then
    cp "$MOBILE_LOG" "$EVIDENCE/gradle-journey-tests.log"
  fi
  if [ -d "$RUNNER_TEMP/cinehub-mobile-full-test-results" ]; then
    mkdir -p "$EVIDENCE/android-test-results/full-suite"
    cp -R "$RUNNER_TEMP/cinehub-mobile-full-test-results/." "$EVIDENCE/android-test-results/full-suite/" 2>/dev/null || true
  fi
  if [ -d src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected ]; then
    mkdir -p "$EVIDENCE/android-test-results/dedicated-journey"
    cp -R src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected/. "$EVIDENCE/android-test-results/dedicated-journey/" 2>/dev/null || true
  fi
  if [ -n "$MOBILE_SERIAL" ]; then
    adb -s "$MOBILE_SERIAL" emu kill >/dev/null 2>&1
  fi
  if [ -n "${EMULATOR_PID:-}" ]; then
    kill "$EMULATOR_PID" 2>/dev/null || true
    wait "$EMULATOR_PID" 2>/dev/null || true
  fi
  {
    echo "device_profile=Android mobile phone"
    echo "avd=cinehub-mobile-api34-x86_64"
    echo "resolution=1080x1920"
    echo "density=420"
    echo "run_id=$GITHUB_RUN_ID"
    echo "run_attempt=$GITHUB_RUN_ATTEMPT"
    echo "ci_merge_sha=$GITHUB_SHA"
    echo "pr_head_sha=${PR_HEAD_SHA:-unknown}"
    echo "pr_base_sha=${PR_BASE_SHA:-unknown}"
    echo "full_suite_command=:tauri-plugin-exoplayer:connectedDebugAndroidTest (unrecorded)"
    echo "journey_command=CineHubFullJourneyTest (recorded)"
    echo "full_suite_exit_code=$full_suite_status"
    echo "journey_exit_code=$journey_status"
    echo "gradle_log_present=$([ -s "$MOBILE_LOG" ] && echo yes || echo no)"
    echo "recording_status=$RECORDING_STATUS"
    find "$EVIDENCE" -type f -printf '%p %s bytes\n' | sort
  } >"$EVIDENCE/diagnostics-manifest.txt"
  SCREENSHOT_COUNT="$(find "$EVIDENCE/screenshots" -maxdepth 1 -type f -name '*.png' -size +0c | wc -l | tr -d ' ')"
  echo "screenshot_count=$SCREENSHOT_COUNT"
  if [ "${journey_status:-1}" -eq 0 ] && [ "${launch_status:-1}" -eq 0 ]; then
    if [ "$RECORDING_STATUS" -ne 0 ]; then
      echo "::error::A jornada mobile passou, mas a gravação MP4 não foi produzida/validada."
      exit 1
    fi
    if [ "$SCREENSHOT_COUNT" -lt 15 ]; then
      echo "::error::A jornada mobile gerou apenas $SCREENSHOT_COUNT de 15 screenshots."
      exit 1
    fi
  fi
}
trap cleanup EXIT

# Desliga o AVD Google TV antes de iniciar o celular para economizar RAM.
for serial in $(adb devices | awk '$1 ~ /^emulator-[0-9]+$/ && $2 == "device" {print $1}'); do
  adb -s "$serial" emu kill || true
done
for attempt in $(seq 1 30); do
  if ! adb devices | grep -qE '^emulator-[0-9]+[[:space:]]+device$'; then
    break
  fi
  sleep 2
done
if adb devices | grep -qE '^emulator-[0-9]+[[:space:]]+device$'; then
  echo "::error::O emulador Google TV não encerrou antes da inicialização mobile."
  adb devices -l
  exit 1
fi

SDKMANAGER=$(find "$ANDROID_HOME/cmdline-tools" -mindepth 2 -maxdepth 3 -type f -name sdkmanager | sort -V | tail -1)
SDKTOOLS=$(dirname "$SDKMANAGER")
if [ ! -d "$ANDROID_HOME/system-images/android-34/google_apis/x86_64" ]; then
  "$SDKMANAGER" "system-images;android-34;google_apis;x86_64"
fi

export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
AVD_NAME="cinehub-mobile-api34-x86_64"
AVD_DIR="$ANDROID_AVD_HOME/$AVD_NAME.avd"
if [ ! -s "$ANDROID_AVD_HOME/$AVD_NAME.ini" ] || [ ! -f "$AVD_DIR/config.ini" ]; then
  rm -rf "$AVD_DIR" "$ANDROID_AVD_HOME/$AVD_NAME.ini"
  printf 'no\n' | "$SDKTOOLS/avdmanager" create avd \
    --name "$AVD_NAME" \
    --package "system-images;android-34;google_apis;x86_64" \
    --device pixel_2 \
    --path "$AVD_DIR" \
    --force
fi

sed -i '/^hw.ramSize=/d; /^vm.heapSize=/d; /^hw.cpu.ncore=/d; /^hw.lcd.width=/d; /^hw.lcd.height=/d; /^hw.lcd.density=/d' "$AVD_DIR/config.ini"
cat >>"$AVD_DIR/config.ini" <<'EOF'
hw.ramSize=1536
vm.heapSize=256
hw.cpu.ncore=2
hw.lcd.width=1080
hw.lcd.height=1920
hw.lcd.density=420
EOF

# GitHub-hosted runners podem expor /dev/kvm sem conceder acesso ao usuário runner.
# Ajusta somente o owner do dispositivo efêmero para habilitar a aceleração do AVD.
if [[ -e /dev/kvm ]]; then
  sudo chown "$(id -un)" /dev/kvm
  sudo chmod u+rw /dev/kvm
  if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    echo "::error::O runner não recebeu acesso de leitura/escrita a /dev/kvm."
    ls -l /dev/kvm || true
    exit 1
  fi
else
  echo "::error::/dev/kvm não está disponível neste runner; não é possível iniciar o AVD x86_64 com aceleração."
  exit 1
fi

adb start-server
"$ANDROID_HOME/emulator/emulator" -avd "$AVD_NAME" -memory 1536 \
  -no-window -no-audio -no-boot-anim -no-snapshot -no-snapshot-save \
  -skip-adb-auth -accel on -gpu swiftshader_indirect >"$EMULATOR_LOG" 2>&1 &
EMULATOR_PID=$!
device_deadline=$((SECONDS + 240))
MOBILE_SERIAL=""
while (( SECONDS < device_deadline )); do
  if ! kill -0 "$EMULATOR_PID" 2>/dev/null; then
    echo "::error::O processo do emulador mobile encerrou antes de aparecer no ADB."
    tail -n 200 "$EMULATOR_LOG" || true
    exit 1
  fi
  MOBILE_SERIAL=$(adb devices | awk '$1 ~ /^emulator-[0-9]+$/ && $2 == "device" {print $1; exit}')
  [ -n "$MOBILE_SERIAL" ] && break
  sleep 5
done
if [ -z "$MOBILE_SERIAL" ]; then
  echo "::error::O emulador mobile não apareceu no ADB em 4 minutos."
  adb devices -l || true
  tail -n 200 "$EMULATOR_LOG" || true
  exit 1
fi

boot_deadline=$((SECONDS + 360))
booted=""
while (( SECONDS < boot_deadline )); do
  if ! kill -0 "$EMULATOR_PID" 2>/dev/null; then
    echo "::error::O processo do emulador mobile encerrou durante o boot."
    tail -n 200 "$EMULATOR_LOG" || true
    exit 1
  fi
  booted=$(adb -s "$MOBILE_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  [ "$booted" = "1" ] && break
  sleep 5
done
if [ "$booted" != "1" ]; then
  echo "::error::Android mobile conectou ao ADB, mas não concluiu o boot em 6 minutos."
  adb devices -l || true
  adb -s "$MOBILE_SERIAL" logcat -d -t 300 || true
  tail -n 200 "$EMULATOR_LOG" || true
  exit 1
fi

adb -s "$MOBILE_SERIAL" shell settings put system accelerometer_rotation 0
adb -s "$MOBILE_SERIAL" shell settings put system user_rotation 0
adb -s "$MOBILE_SERIAL" logcat -b main -b system -b events -c

record_mobile_screen() {
  local segment=0 remote status
  while [ ! -f "$RECORD_STOP" ]; do
    segment=$((segment + 1))
    remote="/sdcard/cinehub-mobile-tests-$(printf '%03d' "$segment").mp4"
    adb -s "$MOBILE_SERIAL" shell rm -f "$remote" >/dev/null 2>&1 || true
    status=0
    adb -s "$MOBILE_SERIAL" shell screenrecord --time-limit 170 --bit-rate 2500000 --size 720x1280 "$remote" >/dev/null 2>&1 || status=$?
    if adb -s "$MOBILE_SERIAL" pull "$remote" "$EVIDENCE/segment-$(printf '%03d' "$segment").mp4" >/dev/null 2>&1; then
      if [ ! -s "$EVIDENCE/segment-$(printf '%03d' "$segment").mp4" ] || ! file "$EVIDENCE/segment-$(printf '%03d' "$segment").mp4" | grep -Eqi 'ISO Media|MP4'; then
        rm -f "$EVIDENCE/segment-$(printf '%03d' "$segment").mp4"
      fi
    else
      echo "Falha ao recuperar segmento mobile $segment (screenrecord status=$status)."
    fi
    adb -s "$MOBILE_SERIAL" shell rm -f "$remote" >/dev/null 2>&1 || true
    [ -f "$RECORD_STOP" ] && break
    [ "$status" -ne 0 ] && sleep 2
  done
}
# A suíte ampla roda apenas no nightly/manual; PRs executam a jornada mobile
# específica, evitando repetir a mesma Activity e gastar tempo em testes de TV ignorados.
if [[ "${GITHUB_EVENT_NAME:-}" == "schedule" || "${GITHUB_EVENT_NAME:-}" == "workflow_dispatch" ]]; then
  if (
    cd src-tauri/gen/android
    set -o pipefail
    timeout --signal=TERM --kill-after=20s 8m ./gradlew --no-daemon --max-workers=2 --console=plain --no-configuration-cache -Pandroid.experimental.androidTest.useUnifiedTestPlatform=false :tauri-plugin-exoplayer:connectedDebugAndroidTest 2>&1 | tee "$MOBILE_FULL_LOG"
  ); then
    echo "Suíte instrumentada completa mobile concluída."
  else
    full_suite_status=$?
    echo "::warning::A suíte instrumentada completa mobile terminou com status $full_suite_status."
  fi
else
  echo "Suíte ampla mobile adiada para nightly/manual; PR executa somente a jornada mobile dedicada."
fi

# Preserve os resultados JUnit da suíte completa antes da execução isolada.
if [ -d src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected ]; then
  cp -R src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected \
    "$RUNNER_TEMP/cinehub-mobile-full-test-results" 2>/dev/null || true
fi
# Remove somente as capturas anteriores do pacote androidTest no AVD descartável.
adb -s "$MOBILE_SERIAL" shell rm -rf \
  /sdcard/Android/data/com.cinehub.exoplayer.test/files/cinehub-journey || true

record_mobile_screen >"$RECORD_LOG" 2>&1 &
RECORD_PID=$!
sleep 2
if ! kill -0 "$RECORD_PID" 2>/dev/null; then
  echo "::error::O processo local de gravação da tela mobile não iniciou."
  cat "$RECORD_LOG" || true
  exit 1
fi

recording_started=false
for attempt in $(seq 1 10); do
  if adb -s "$MOBILE_SERIAL" shell pidof screenrecord >/dev/null 2>&1; then
    recording_started=true
    break
  fi
  sleep 1
done
if [ "$recording_started" != true ]; then
  echo "::error::O screenrecord remoto não iniciou no emulador mobile."
  cat "$RECORD_LOG" || true
  touch "$RECORD_STOP"
  adb -s "$MOBILE_SERIAL" shell "kill -INT \$(pidof screenrecord)" >/dev/null 2>&1 || true
  wait "$RECORD_PID" 2>/dev/null || true
  exit 1
fi

# Reexecuta somente CineHubFullJourneyTest enquanto o screenrecord está ativo.
if (
  cd src-tauri/gen/android
  set -o pipefail
  timeout --signal=TERM --kill-after=20s 8m ./gradlew --no-daemon --max-workers=2 --console=plain --no-configuration-cache -Pandroid.experimental.androidTest.useUnifiedTestPlatform=false -Pandroid.testInstrumentationRunnerArguments.class=com.cinehub.exoplayer.CineHubFullJourneyTest#mobileJourneyCoversPrimaryTabsContentAndRecoveryStates :tauri-plugin-exoplayer:connectedDebugAndroidTest 2>&1 | tee "$MOBILE_LOG"
); then
  echo "Jornada instrumentada mobile concluída."
else
  journey_status=$?
  echo "::warning::A jornada dedicada mobile terminou com código $journey_status."
fi
# Para a gravação antes de instalar/iniciar o APK de produção ou coletar memória.
touch "$RECORD_STOP"
adb -s "$MOBILE_SERIAL" shell "kill -INT \$(pidof screenrecord)" >/dev/null 2>&1 || true
if [ -n "$RECORD_PID" ]; then
  wait "$RECORD_PID" 2>/dev/null || true
  RECORD_PID=""
fi
test_status="$journey_status"
if [ "$test_status" -eq 0 ] && [ "$full_suite_status" -ne 0 ]; then
  test_status="$full_suite_status"
fi

launch_status=0
APP_APK="$GITHUB_WORKSPACE/signed/app-x86_64-release.apk"
if [ ! -s "$APP_APK" ]; then
  launch_status=1
  echo "::error::APK de produção x86_64 ausente: $APP_APK"
else
  # :tauri-plugin-exoplayer:connectedDebugAndroidTest instala o host de testes do plugin, não
  # necessariamente o aplicativo CineHub distribuível. Instale o APK real
  # antes de consultar a Activity do pacote de produção.
  install_status=0
  adb -s "$MOBILE_SERIAL" install -r "$APP_APK" || install_status=$?
  if [ "$install_status" -ne 0 ]; then
    launch_status=1
    echo "::error::Falha ao instalar o APK de produção no emulador mobile."
    adb -s "$MOBILE_SERIAL" shell pm list packages -3 | sort || true
  else
    package_path="$(adb -s "$MOBILE_SERIAL" shell pm path com.cinehub.app 2>&1 | tr -d '\r' | head -n 1)"
    if [[ "$package_path" != package:* ]]; then
      launch_status=1
      echo "::error::O pacote com.cinehub.app não foi registrado após a instalação."
      echo "pm path: $package_path"
    else
      echo "APK de produção instalado: $package_path"
      launch_component="$(
        adb -s "$MOBILE_SERIAL" shell cmd package resolve-activity --brief \
          -a android.intent.action.MAIN \
          -c android.intent.category.LAUNCHER \
          -p com.cinehub.app 2>&1 | tr -d '\r' | tail -n 1
      )"
      if [[ "$launch_component" != com.cinehub.app/* ]]; then
        launch_status=1
        echo "::error::O PackageManager não resolveu MAIN/LAUNCHER para com.cinehub.app."
        echo "Componente resolvido: $launch_component"
        adb -s "$MOBILE_SERIAL" shell dumpsys package com.cinehub.app |
          grep -A 18 -B 4 -E 'Activity Resolver Table|android.intent.action.MAIN|android.intent.category.LAUNCHER' ||
          true
      elif adb -s "$MOBILE_SERIAL" shell am start -W -n "$launch_component"; then
        echo "Activity mobile iniciada: $launch_component"
      else
        launch_status=$?
        echo "::error::Não foi possível iniciar a Activity mobile: $launch_component"
      fi
    fi
  fi
fi
sleep 20
app_pid="$(adb -s "$MOBILE_SERIAL" shell pidof com.cinehub.app 2>/dev/null | tr -d '\r' || true)"
if [ -n "$app_pid" ]; then
  adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/app-launch.png"
  test -s "$EVIDENCE/app-launch.png"
  file "$EVIDENCE/app-launch.png" | grep -Fq 'PNG image data'
else
  echo "::error::CineHub não permaneceu ativo após o lançamento no perfil mobile."
  launch_status=1
fi
{
  echo "instrumented_tests_exit_code=$test_status"
  echo "app_launch_exit_code=$launch_status"
  echo "app_pid=${app_pid:-absent}"
} >"$EVIDENCE/app-launch-result.txt"

if [ "$test_status" -ne 0 ]; then
  exit "$test_status"
fi
if [ "$launch_status" -ne 0 ]; then
  exit "$launch_status"
fi
echo "Suíte instrumentada e captura do app mobile concluídas; evidências em test-evidence/mobile."
