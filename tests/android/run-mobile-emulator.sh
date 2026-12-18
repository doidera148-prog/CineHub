#!/usr/bin/env bash
set -euo pipefail

EVIDENCE="$GITHUB_WORKSPACE/test-evidence/mobile"
MOBILE_LOG="$RUNNER_TEMP/cinehub-mobile-instrumented-tests.log"
ANDROID_TEST_RESULTS="src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected"
EMULATOR_LOG="$RUNNER_TEMP/cinehub-mobile-emulator.log"
MOBILE_SERIAL=""

mkdir -p "$EVIDENCE"

cleanup() {
  set +e
  if [ -n "$MOBILE_SERIAL" ]; then
    adb -s "$MOBILE_SERIAL" shell "kill -INT \$(pidof screenrecord)" >/dev/null 2>&1
  fi
  if [ -n "$MOBILE_SERIAL" ]; then
    adb -s "$MOBILE_SERIAL" logcat -d -b all -v threadtime >"$EVIDENCE/logcat-full.txt" 2>&1
    adb -s "$MOBILE_SERIAL" logcat -d -b crash -v threadtime >"$EVIDENCE/crash-buffer.txt" 2>&1
    adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/final-screen.png" 2>/dev/null
    if [ -s "$EVIDENCE/final-screen.png" ] && ! file "$EVIDENCE/final-screen.png" | grep -Fq "PNG image data"; then
      rm -f "$EVIDENCE/final-screen.png"
    fi
    adb -s "$MOBILE_SERIAL" shell dumpsys activity activities >"$EVIDENCE/activity.txt" 2>&1
    adb -s "$MOBILE_SERIAL" shell dumpsys meminfo com.cinehub.app >"$EVIDENCE/app-meminfo.txt" 2>&1
  fi
  if [ -f "$EMULATOR_LOG" ]; then
    cp "$EMULATOR_LOG" "$EVIDENCE/emulator.log"
  fi
  find "$EVIDENCE" -maxdepth 1 -name '*.png' -printf '%f %s bytes\n' | sort >"$EVIDENCE/screen-capture-index.txt"
  if [ -s "$MOBILE_LOG" ]; then
    cp "$MOBILE_LOG" "$EVIDENCE/gradle-instrumented-tests.log"
  fi
  if [ -d src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected ]; then
    mkdir -p "$EVIDENCE/android-test-results"
    cp -R src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected/. "$EVIDENCE/android-test-results/" 2>/dev/null
  fi
  if [ -n "$MOBILE_SERIAL" ]; then
    adb -s "$MOBILE_SERIAL" emu kill >/dev/null 2>&1
  fi
  {
    echo "device_profile=Android mobile phone"
    echo "avd=cinehub-mobile-api34-x86_64"
    echo "resolution=1080x1920"
    echo "density=420"
    echo "run_id=$GITHUB_RUN_ID"
    echo "run_attempt=$GITHUB_RUN_ATTEMPT"
    echo "commit=$GITHUB_SHA"
    echo "test_command=connectedDebugAndroidTest"
    echo "gradle_log_present=$([ -s "$MOBILE_LOG" ] && echo yes || echo no)"
    find "$EVIDENCE" -type f -printf '%p %s bytes\n' | sort
  } >"$EVIDENCE/diagnostics-manifest.txt"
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
for attempt in $(seq 1 60); do
  MOBILE_SERIAL=$(adb devices | awk '$1 ~ /^emulator-[0-9]+$/ && $2 == "device" {print $1; exit}')
  [ -n "$MOBILE_SERIAL" ] && break
  sleep 5
done
if [ -z "$MOBILE_SERIAL" ]; then
  echo "::error::O emulador Android mobile não apareceu no ADB."
  tail -n 200 "$EMULATOR_LOG" || true
  exit 1
fi

for attempt in $(seq 1 96); do
  booted=$(adb -s "$MOBILE_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
  [ "$booted" = "1" ] && break
  sleep 5
done
if [ "$(adb -s "$MOBILE_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" != "1" ]; then
  echo "::error::O emulador Android mobile não concluiu o boot."
  tail -n 200 "$EMULATOR_LOG" || true
  exit 1
fi

adb -s "$MOBILE_SERIAL" shell settings put system accelerometer_rotation 0
adb -s "$MOBILE_SERIAL" shell settings put system user_rotation 0
adb -s "$MOBILE_SERIAL" logcat -b main -b system -b events -c

# Capturas pontuais preservam evidência visual sem manter o encoder ativo
# durante a suíte instrumentada, reduzindo pressão de memória no AVD.
adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/pre-instrumentation-screen.png"
test -s "$EVIDENCE/pre-instrumentation-screen.png"
file "$EVIDENCE/pre-instrumentation-screen.png" | grep -Fq 'PNG image data'
adb -s "$MOBILE_SERIAL" shell dumpsys meminfo >"$EVIDENCE/pre-instrumentation-device-meminfo.txt"
adb -s "$MOBILE_SERIAL" shell dumpsys meminfo com.cinehub.app >"$EVIDENCE/pre-instrumentation-app-meminfo.txt" 2>&1 || true

# Preserve o resultado dos testes, mas sempre tente abrir o app real para
# capturar a Home/consentimento mesmo quando alguma asserção instrumentada falhar.
test_status=0
if (
  cd src-tauri/gen/android
  set -o pipefail
  ./gradlew --no-configuration-cache -Pandroid.experimental.androidTest.useUnifiedTestPlatform=false connectedDebugAndroidTest 2>&1 | tee "$MOBILE_LOG"
); then
  echo "Testes instrumentados mobile concluídos."
else
  test_status=$?
  echo "::warning::A suíte instrumentada mobile terminou com código $test_status; a captura do app real continuará."
fi

if [ "$test_status" -eq 0 ]; then
  if ! python3 - "$ANDROID_TEST_RESULTS" <<'PY'
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

results_dir = Path(sys.argv[1])
expected = {
    "doubleTapAndHorizontalDragSeekThroughPlayerViewTouchListener",
    "confirmedSingleTapShowsMedia3ControllerWithoutReentrantTouchDispatch",
    "pinchZoomAndTemporarySpeedAreAppliedAndRestored",
    "longPressCleanupRestoresPlaybackSpeedWhenTouchSequenceIsInterrupted",
    "verticalSwipeChangesWindowBrightnessAndKeepsPlayerSeekPositionUntouched",
}
reports = sorted(results_dir.rglob("TEST-*.xml")) if results_dir.is_dir() else []
if not reports:
    raise SystemExit(f"No connected Android JUnit XML reports found under {results_dir}")

found = {}
for report in reports:
    try:
        root = ET.parse(report).getroot()
    except ET.ParseError as error:
        raise SystemExit(f"Invalid Android JUnit XML report {report}: {error}") from error
    for case in root.iter("testcase"):
        if case.attrib.get("classname", "").endswith(".PlayerTouchGesturesInstrumentedTest"):
            name = case.attrib.get("name", "").split("[", 1)[0]
            found.setdefault(name, []).append((report, case))

problems = []
for name in sorted(expected):
    cases = found.get(name, [])
    if len(cases) != 1:
        problems.append(f"{name}: expected exactly one Mobile result, found {len(cases)}")
        continue
    report, case = cases[0]
    for result_tag in ("skipped", "failure", "error"):
        if case.find(result_tag) is not None:
            problems.append(f"{name}: contains <{result_tag}> in {report}")

unexpected = sorted(set(found) - expected)
if unexpected:
    problems.append("Unexpected PlayerTouchGestures test cases: " + ", ".join(unexpected))
if problems:
    raise SystemExit("Player gesture JUnit validation failed:\n- " + "\n- ".join(problems))

print(
    "PlayerTouchGestures Mobile JUnit gate passed: "
    + ", ".join(sorted(expected))
    + "; all five discovered exactly once with no skips or failures."
)
PY
  then
    test_status=1
    echo "::error::Os testes de gestos do player não foram comprovados no relatório JUnit Mobile."
  fi
fi

# A captura acontece depois da instrumentação: nenhum screenrecord ou encoder
# permanece ativo enquanto os testes Compose/Media3 consomem memória do AVD.
adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/post-instrumentation-screen.png" 2>/dev/null || true
if [ -s "$EVIDENCE/post-instrumentation-screen.png" ] && ! file "$EVIDENCE/post-instrumentation-screen.png" | grep -Fq 'PNG image data'; then
  rm -f "$EVIDENCE/post-instrumentation-screen.png"
fi
adb -s "$MOBILE_SERIAL" shell dumpsys meminfo >"$EVIDENCE/post-instrumentation-device-meminfo.txt" 2>&1 || true
adb -s "$MOBILE_SERIAL" shell dumpsys meminfo com.cinehub.app >"$EVIDENCE/post-instrumentation-app-meminfo.txt" 2>&1 || true

launch_status=0
APP_APK="$GITHUB_WORKSPACE/signed/app-x86_64-release.apk"
if [ ! -s "$APP_APK" ]; then
  launch_status=1
  echo "::error::APK de produção x86_64 ausente: $APP_APK"
else
  # connectedDebugAndroidTest instala o host de testes do plugin, não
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
