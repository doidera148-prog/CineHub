#!/usr/bin/env bash
set -euo pipefail

EVIDENCE="$GITHUB_WORKSPACE/test-evidence/mobile"
MOBILE_LOG="$RUNNER_TEMP/cinehub-mobile-instrumented-tests.log"
ANDROID_TEST_RESULTS="src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected"
MOBILE_SERIAL="${ANDROID_SERIAL:-}"
AVD_NAME="${CINEHUB_AVD_NAME:-cinehub_mobile_api35}"
DEVICE_API_LEVEL=""
CONFIG_RESTORE_REQUIRED=false
ORIGINAL_FONT_SCALE=""
ORIGINAL_DENSITY_OVERRIDE=""
ORIGINAL_NAV_OVERLAY=""
AVD_IMAGE_RELATIVE="system-images/android-35/google_apis/x86_64"
APP_APK="$GITHUB_WORKSPACE/signed/app-x86_64-release.apk"
DEBUG_PROFILE_APK="$GITHUB_WORKSPACE/src-tauri/gen/android/app/build/outputs/apk/x86_64/debug/app-x86_64-debug.apk"
DEBUG_PROFILE_INSTALLED=false

restore_device_configuration() {
  if [ -n "$ORIGINAL_FONT_SCALE" ]; then
    adb -s "$MOBILE_SERIAL" shell settings put system font_scale "$ORIGINAL_FONT_SCALE" >/dev/null 2>&1 || true
  fi
  if [ -n "$ORIGINAL_DENSITY_OVERRIDE" ]; then
    adb -s "$MOBILE_SERIAL" shell wm density "$ORIGINAL_DENSITY_OVERRIDE" >/dev/null 2>&1 || true
  else
    adb -s "$MOBILE_SERIAL" shell wm density reset >/dev/null 2>&1 || true
  fi
  if [ -n "$ORIGINAL_NAV_OVERLAY" ]; then
    for overlay in \
      com.android.internal.systemui.navbar.gestural \
      com.android.internal.systemui.navbar.threebutton; do
      if [ "$overlay" != "$ORIGINAL_NAV_OVERLAY" ]; then
        adb -s "$MOBILE_SERIAL" shell cmd overlay disable "$overlay" >/dev/null 2>&1 || true
      fi
    done
    adb -s "$MOBILE_SERIAL" shell cmd overlay enable "$ORIGINAL_NAV_OVERLAY" >/dev/null 2>&1 || true
  fi
  CONFIG_RESTORE_REQUIRED=false
}

mkdir -p "$EVIDENCE"

restore_production_app() {
  if [ "$DEBUG_PROFILE_INSTALLED" != true ]; then
    return 0
  fi
  if [ -z "$MOBILE_SERIAL" ] || [ ! -s "$APP_APK" ]; then
    echo "::error::Não foi possível restaurar o APK release do CineHub após o perfil de heap."
    return 1
  fi

  adb -s "$MOBILE_SERIAL" shell am force-stop com.cinehub.app >/dev/null 2>&1 || true
  adb -s "$MOBILE_SERIAL" uninstall com.cinehub.app >/dev/null 2>&1 || true
  if ! adb -s "$MOBILE_SERIAL" install "$APP_APK"; then
    echo "::error::Falha ao reinstalar o APK release assinado após o perfil de heap."
    return 1
  fi

  local release_component release_flags
  release_component="$(
    adb -s "$MOBILE_SERIAL" shell cmd package resolve-activity --brief \
      -a android.intent.action.MAIN \
      -c android.intent.category.LAUNCHER \
      -p com.cinehub.app 2>&1 | tr -d '\r' | tail -n 1
  )"
  if [[ "$release_component" != com.cinehub.app/* ]]; then
    echo "::error::O PackageManager não resolveu o launcher release após o perfil de heap."
    echo "Componente resolvido: $release_component"
    return 1
  fi
  release_flags="$(adb -s "$MOBILE_SERIAL" shell dumpsys package com.cinehub.app)"
  if grep -Fq "DEBUGGABLE" <<<"$release_flags"; then
    echo "::error::O APK release instalado foi marcado indevidamente como DEBUGGABLE."
    grep -E 'pkgFlags=|flags=' <<<"$release_flags" || true
    return 1
  fi
  if ! adb -s "$MOBILE_SERIAL" shell am start -W -n "$release_component"; then
    echo "::error::Não foi possível iniciar novamente o APK release de produção."
    return 1
  fi
  sleep 20
  app_pid="$(adb -s "$MOBILE_SERIAL" shell pidof com.cinehub.app 2>/dev/null | tr -d '\r' || true)"
  DEBUG_PROFILE_INSTALLED=false
  echo "APK release assinado restaurado para a captura final de produção."
}

capture_mobile_production_home() {
  local remote_hierarchy="/sdcard/cinehub-mobile-home.xml"
  local hierarchy="$EVIDENCE/mobile-home-production-hierarchy.xml"
  local tap_action
  local home_observations=0
  local attempt

  # First-run consent can be composed after Home's underlying navigation nodes.
  # Prefer consent whenever it exists and require several stable Home observations.
  for ((attempt = 1; attempt <= 30; attempt++)); do
    adb -s "$MOBILE_SERIAL" shell uiautomator dump "$remote_hierarchy" >/dev/null
    adb -s "$MOBILE_SERIAL" pull "$remote_hierarchy" "$hierarchy" >/dev/null

    tap_action="$(
      python3 - "$hierarchy" <<'PY'
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
nodes = list(root.iter("node"))
labels = {
    (node.attrib.get("text", "") + " " + node.attrib.get("content-desc", "")).strip()
    for node in nodes
}
consent_visible = any("Ajude a melhorar o CineHub" in label for label in labels)
denial = next(
    (node for node in nodes if node.attrib.get("text", "").strip() == "Não permitir"),
    None,
)

if consent_visible or denial is not None:
    if denial is None:
        print("pending")
    else:
        parents = {child: parent for parent in root.iter() for child in parent}
        target = denial
        while target is not None and target.attrib.get("clickable") != "true":
            target = parents.get(target)
        target = target or denial
        bounds = target.attrib.get("bounds") or denial.attrib.get("bounds", "")
        try:
            left_top, right_bottom = bounds.strip("[]").split("][")
            left, top = (int(value) for value in left_top.split(","))
            right, bottom = (int(value) for value in right_bottom.split(","))
        except (TypeError, ValueError) as error:
            raise SystemExit(f"Invalid consent button bounds: {bounds!r}") from error
        print(f"tap:{(left + right) // 2}:{(top + bottom) // 2}")
elif labels.intersection({"Início", "Pesquisar", "Biblioteca"}):
    print("home")
else:
    print("pending")
PY
    )"

    if [[ "$tap_action" == tap:* ]]; then
      IFS=: read -r _ tap_x tap_y <<<"$tap_action"
      adb -s "$MOBILE_SERIAL" shell input tap "$tap_x" "$tap_y"
      home_observations=0
      sleep 3
    elif [[ "$tap_action" == "home" ]]; then
      home_observations=$((home_observations + 1))
      if [ "$home_observations" -ge 4 ]; then
        break
      fi
      sleep 2
    else
      home_observations=0
      sleep 2
    fi
  done

  if [ "$home_observations" -lt 4 ]; then
    echo "::error::A Home Mobile de produção não estabilizou após tratar o consentimento de primeira execução."
    cat "$hierarchy"
    return 1
  fi

  adb -s "$MOBILE_SERIAL" shell uiautomator dump "$remote_hierarchy" >/dev/null
  adb -s "$MOBILE_SERIAL" pull "$remote_hierarchy" "$hierarchy" >/dev/null
  python3 - "$hierarchy" <<'PY'
import sys
import xml.etree.ElementTree as ET

root = ET.parse(sys.argv[1]).getroot()
labels = {
    (node.attrib.get("text", "") + " " + node.attrib.get("content-desc", "")).strip()
    for node in root.iter("node")
}
if any("Ajude a melhorar o CineHub" in label for label in labels):
    raise SystemExit("Mobile production screenshot is still on first-run consent.")
if not labels.intersection({"Início", "Pesquisar", "Biblioteca"}):
    raise SystemExit(f"Mobile production screenshot does not expose Home navigation: {sorted(labels)}")
PY

  adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/mobile-home-production.png"
  test -s "$EVIDENCE/mobile-home-production.png"
  file "$EVIDENCE/mobile-home-production.png" | grep -Fq "PNG image data"
  {
    echo "capture=production-release-app"
    echo "screen=Compose Home after explicit telemetry opt-out"
    echo "telemetry_consent=denied only on disposable CI emulator"
    echo "resolution=1080x1920"
    echo "density=420"
    echo "avd=$AVD_NAME"
    echo "android_api_level=$DEVICE_API_LEVEL"
    echo "commit=$GITHUB_SHA"
  } >"$EVIDENCE/mobile-home-production-context.txt"
  echo "Captura da Home Mobile de produção validada após opt-out no AVD descartável."
}

cleanup() {
  set +e
  if [ "$CONFIG_RESTORE_REQUIRED" = true ] && [ -n "$MOBILE_SERIAL" ]; then
    restore_device_configuration
  fi
  if ! restore_production_app; then
    echo "::error::Falha ao restaurar o APK release durante cleanup."
  fi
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
  find "$EVIDENCE" -maxdepth 1 -name '*.png' -printf '%f %s bytes\n' | sort >"$EVIDENCE/screen-capture-index.txt"
  if [ -s "$MOBILE_LOG" ]; then
    cp "$MOBILE_LOG" "$EVIDENCE/gradle-instrumented-tests.log"
  fi
  if [ -d src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected ]; then
    mkdir -p "$EVIDENCE/android-test-results"
    cp -R src-tauri/plugins/tauri-plugin-exoplayer/android/build/outputs/androidTest-results/connected/. "$EVIDENCE/android-test-results/" 2>/dev/null
  fi
  {
    echo "device_profile=ReactiveCircus pixel_2"
    echo "avd=$AVD_NAME"
    echo "android_api_level=$DEVICE_API_LEVEL"
    echo "android_system_image=$AVD_IMAGE_RELATIVE"
    echo "resolution=1080x1920"
    echo "density=420"
    echo "logical_size_dp=411x731"
    echo "run_id=$GITHUB_RUN_ID"
    echo "run_attempt=$GITHUB_RUN_ATTEMPT"
    echo "commit=$GITHUB_SHA"
    echo "test_command=connectedDebugAndroidTest"
    echo "instrumentation_exclusion=com.cinehub.exoplayer.PlayerTouchGesturesInstrumentedTest (Marco 3; not counted as passed)"
    echo "heap_profile_variant=x86_64Debug (debuggable profiling-only package)"
    echo "production_variant=app-x86_64-release.apk (signed; remains non-debuggable)"
    echo "gradle_log_present=$([ -s "$MOBILE_LOG" ] && echo yes || echo no)"
    find "$EVIDENCE" -type f -printf '%p %s bytes\n' | sort
  } >"$EVIDENCE/diagnostics-manifest.txt"
}
trap cleanup EXIT

# ReactiveCircus provisiona e inicia o AVD antes de executar este script.
# Este script valida a imagem/perfil entregue pela action; nunca cria, inicia ou encerra emuladores.
if [ -z "$MOBILE_SERIAL" ]; then
  echo "::error::ReactiveCircus não forneceu ANDROID_SERIAL ao script mobile."
  exit 1
fi

device_state=""
for ((attempt = 1; attempt <= 30; attempt++)); do
  device_state="$(adb devices | awk -v serial="$MOBILE_SERIAL" '$1 == serial {print $2; exit}')"
  [ "$device_state" = "device" ] && break
  sleep 2
done
if [ "$device_state" != "device" ]; then
  echo "::error::O emulador provisionado pelo ReactiveCircus não está disponível no ADB."
  adb devices -l
  exit 1
fi

DEVICE_API_LEVEL="$(adb -s "$MOBILE_SERIAL" shell getprop ro.build.version.sdk | tr -d '\r')"
if [ "$DEVICE_API_LEVEL" != "35" ]; then
  echo "::error::O runner mobile exige Android API 35; recebido: ${DEVICE_API_LEVEL:-ausente}."
  adb -s "$MOBILE_SERIAL" shell getprop ro.build.fingerprint || true
  exit 1
fi

for ((attempt = 1; attempt <= 60; attempt++)); do
  booted="$(adb -s "$MOBILE_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  [ "$booted" = "1" ] && break
  sleep 5
done
if [ "$(adb -s "$MOBILE_SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" != "1" ]; then
  echo "::error::O AVD ReactiveCircus API 35 não concluiu o boot."
  adb -s "$MOBILE_SERIAL" shell getprop || true
  exit 1
fi

display_size="$(adb -s "$MOBILE_SERIAL" shell wm size | tr -d '\r')"
display_density="$(adb -s "$MOBILE_SERIAL" shell wm density | tr -d '\r')"
if ! grep -Eq '(Physical|Override) size: 1080x1920' <<<"$display_size"; then
  echo "::error::O perfil Mobile precisa expor 1080x1920; recebido:"
  printf '%s\n' "$display_size"
  exit 1
fi
if ! grep -Eq '(Physical|Override) density: 420' <<<"$display_density"; then
  echo "::error::O perfil Mobile precisa expor 420 dpi; recebido:"
  printf '%s\n' "$display_density"
  exit 1
fi
{
  echo "avd=$AVD_NAME"
  echo "android_api_level=$DEVICE_API_LEVEL"
  echo "android_system_image=$AVD_IMAGE_RELATIVE"
  printf '%s\n' "$display_size" "$display_density"
  echo "logical_size_dp=411x731"
  adb -s "$MOBILE_SERIAL" shell getprop ro.build.fingerprint
} >"$EVIDENCE/device-profile.txt"

UI_EVIDENCE_REMOTE="/sdcard/Download/cinehub-marco1-evidence"
adb -s "$MOBILE_SERIAL" shell rm -rf "$UI_EVIDENCE_REMOTE"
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
  ./gradlew --no-configuration-cache \
    -Pandroid.experimental.androidTest.useUnifiedTestPlatform=false \
    -Pandroid.testInstrumentationRunnerArguments.notClass=com.cinehub.exoplayer.PlayerTouchGesturesInstrumentedTest \
    connectedDebugAndroidTest 2>&1 | tee "$MOBILE_LOG"
); then
  echo "Testes instrumentados mobile concluídos."
else
  test_status=$?
  echo "::warning::A suíte instrumentada mobile terminou com código $test_status; a captura do app real continuará."
fi

if [ "$test_status" -eq 0 ]; then
  if ! python3 - "$ANDROID_TEST_RESULTS" <<'PY'; then
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

results_dir = Path(sys.argv[1])
reports = sorted(results_dir.rglob("TEST-*.xml")) if results_dir.is_dir() else []
if not reports:
    raise SystemExit(f"No connected Android JUnit XML reports found under {results_dir}")

out_of_scope = []
for report in reports:
    try:
        root = ET.parse(report).getroot()
    except ET.ParseError as error:
        raise SystemExit(f"Invalid Android JUnit XML report {report}: {error}") from error
    for case in root.iter("testcase"):
        if case.attrib.get("classname", "").endswith(".PlayerTouchGesturesInstrumentedTest"):
            out_of_scope.append(f"{report}: {case.attrib.get('name', '')}")

if out_of_scope:
    raise SystemExit(
        "Marco 3 Player gesture tests leaked into the Marco 1 Mobile run:\n- "
        + "\n- ".join(out_of_scope)
    )

print(
    "Marco 1 Mobile JUnit scope passed: PlayerTouchGesturesInstrumentedTest "
    "was excluded with AndroidJUnitRunner notClass and is not counted as passed."
)
PY
    test_status=1
    echo "::error::O filtro de escopo Marco 1 não excluiu os testes instrumentados do Player."
  fi
  {
    echo "excluded_class=com.cinehub.exoplayer.PlayerTouchGesturesInstrumentedTest"
    echo "owning_milestone=Marco 3"
    echo "acceptance_status=excluded_from_Marco_1_not_counted_as_passed"
    echo "runner_filter=android.testInstrumentationRunnerArguments.notClass"
  } >"$EVIDENCE/scope-exclusions.txt"
fi
if [ "$test_status" -eq 0 ]; then
  UI_EVIDENCE_LOCAL="$EVIDENCE/compose-ui-test-host"
  mkdir -p "$UI_EVIDENCE_LOCAL"
  if ! adb -s "$MOBILE_SERIAL" pull "$UI_EVIDENCE_REMOTE" "$UI_EVIDENCE_LOCAL"; then
    echo "::error::Não foi possível recuperar as capturas Compose Mobile exportadas pelo teste."
    adb -s "$MOBILE_SERIAL" shell ls -la "$UI_EVIDENCE_REMOTE" || true
    test_status=1
  fi
  for screenshot in \
    mobile-home-normal-test-host.png \
    mobile-home-loading-test-host.png \
    mobile-home-empty-error-test-host.png \
    mobile-home-retry-test-host.png; do
    if [ ! -s "$UI_EVIDENCE_LOCAL/cinehub-marco1-evidence/$screenshot" ]; then
      echo "::error::Captura instrumentada Mobile ausente: $screenshot"
      test_status=1
    fi
  done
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
      adb -s "$MOBILE_SERIAL" logcat -b all -c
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
release_pid="$(adb -s "$MOBILE_SERIAL" shell pidof com.cinehub.app 2>/dev/null | tr -d '\r' || true)"
if [ -n "$release_pid" ]; then
  adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/app-launch.png"
  test -s "$EVIDENCE/app-launch.png"
  file "$EVIDENCE/app-launch.png" | grep -Fq "PNG image data"
  capture_mobile_production_home
  release_flags="$(adb -s "$MOBILE_SERIAL" shell dumpsys package com.cinehub.app)"
  if grep -Fq "DEBUGGABLE" <<<"$release_flags"; then
    echo "::error::O APK release de produção não pode ser DEBUGGABLE."
    grep -E 'pkgFlags=|flags=' <<<"$release_flags" || true
    launch_status=1
  fi
else
  echo "::error::CineHub release não permaneceu ativo após o lançamento no perfil mobile."
  launch_status=1
fi

if [ "$launch_status" -eq 0 ]; then
  if ! (
    cd src-tauri
    cargo tauri android build --debug --target x86_64 --apk --split-per-abi --ci
  ); then
    echo "::error::Não foi possível compilar a variante x86_64Debug usada somente para heap profiling."
    launch_status=1
  fi
fi
if [ "$launch_status" -eq 0 ] && [ ! -s "$DEBUG_PROFILE_APK" ]; then
  echo "::error::APK x86_64Debug ausente para heap profiling: $DEBUG_PROFILE_APK"
  find src-tauri/gen/android/app/build/outputs/apk -type f -name '*.apk' -print || true
  launch_status=1
fi
if [ "$launch_status" -eq 0 ]; then
  debug_badging="$("$ANDROID_HOME/build-tools/36.0.0/aapt" dump badging "$DEBUG_PROFILE_APK")"
  if ! grep -Fq "package: name='com.cinehub.app'" <<<"$debug_badging"; then
    echo "::error::A variante x86_64Debug não usa o applicationId de produção."
    printf '%s\n' "$debug_badging"
    launch_status=1
  fi
fi
if [ "$launch_status" -eq 0 ]; then
  adb -s "$MOBILE_SERIAL" shell am force-stop com.cinehub.app >/dev/null 2>&1 || true
  DEBUG_PROFILE_INSTALLED=true
  adb -s "$MOBILE_SERIAL" uninstall com.cinehub.app >/dev/null 2>&1 || true
  if ! adb -s "$MOBILE_SERIAL" install "$DEBUG_PROFILE_APK"; then
    echo "::error::Não foi possível instalar a variante x86_64Debug para heap profiling."
    launch_status=1
  fi
fi
if [ "$launch_status" -eq 0 ]; then
  profile_flags="$(adb -s "$MOBILE_SERIAL" shell dumpsys package com.cinehub.app)"
  if ! grep -Fq "DEBUGGABLE" <<<"$profile_flags"; then
    echo "::error::A variante x86_64Debug instalada não está marcada como DEBUGGABLE."
    grep -E 'pkgFlags=|flags=' <<<"$profile_flags" || true
    launch_status=1
  fi
fi
if [ "$launch_status" -eq 0 ]; then
  profile_component="$(
    adb -s "$MOBILE_SERIAL" shell cmd package resolve-activity --brief \
      -a android.intent.action.MAIN \
      -c android.intent.category.LAUNCHER \
      -p com.cinehub.app 2>&1 | tr -d '\r' | tail -n 1
  )"
  if [[ "$profile_component" != com.cinehub.app/* ]] ||
    ! adb -s "$MOBILE_SERIAL" shell am start -W -n "$profile_component"; then
    echo "::error::Não foi possível iniciar a variante debug do CineHub para heap profiling."
    echo "Componente resolvido: $profile_component"
    launch_status=1
  fi
fi
if [ "$launch_status" -eq 0 ]; then
  sleep 20
  adb -s "$MOBILE_SERIAL" exec-out screencap -p >"$EVIDENCE/debug-profile-screen.png"
  test -s "$EVIDENCE/debug-profile-screen.png"
  file "$EVIDENCE/debug-profile-screen.png" | grep -Fq "PNG image data"
  RECREATE_EVIDENCE="$EVIDENCE/activity-recreation"
  mkdir -p "$RECREATE_EVIDENCE"
  {
    echo "profile_variant=x86_64Debug"
    echo "profile_app_debuggable=true"
    echo "production_apk=signed/app-x86_64-release.apk"
    echo "production_app_debuggable=false"
    echo "production_screen=app-launch.png"
  } >"$RECREATE_EVIDENCE/profile-build.txt"
fi

app_pid="$(adb -s "$MOBILE_SERIAL" shell pidof com.cinehub.app 2>/dev/null | tr -d '\r' || true)"
if [ -n "$app_pid" ] && [ "$launch_status" -eq 0 ]; then
  RECREATE_EVIDENCE="$EVIDENCE/activity-recreation"
  mkdir -p "$RECREATE_EVIDENCE"
  SYSTEM_DEBUGGABLE="$(adb -s "$MOBILE_SERIAL" shell getprop ro.debuggable | tr -d '\r' || true)"
  echo "ro.debuggable=$SYSTEM_DEBUGGABLE" >"$RECREATE_EVIDENCE/system-build-properties.txt"
  ORIGINAL_FONT_SCALE="$(adb -s "$MOBILE_SERIAL" shell settings get system font_scale | tr -d '\r')"
  [[ "$ORIGINAL_FONT_SCALE" =~ ^[0-9]+([.][0-9]+)?$ ]] || ORIGINAL_FONT_SCALE="1.0"
  density_output="$(adb -s "$MOBILE_SERIAL" shell wm density | tr -d '\r')"
  ORIGINAL_DENSITY_OVERRIDE="$(printf '%s\n' "$density_output" | sed -n 's/^Override density: *\([0-9][0-9]*\)$/\1/p' | head -n 1)"
  overlay_output="$(adb -s "$MOBILE_SERIAL" shell cmd overlay list | tr -d '\r')"
  ORIGINAL_NAV_OVERLAY="$(printf '%s\n' "$overlay_output" | awk '/\[x\].*com\.android\.internal\.systemui\.navbar\.(gestural|threebutton)/ {print $2; exit}')"
  GESTURAL_OVERLAY="com.android.internal.systemui.navbar.gestural"
  THREE_BUTTON_OVERLAY="com.android.internal.systemui.navbar.threebutton"
  if ! grep -Fq "$GESTURAL_OVERLAY" <<<"$overlay_output" ||
    ! grep -Fq "$THREE_BUTTON_OVERLAY" <<<"$overlay_output" ||
    [ -z "$ORIGINAL_NAV_OVERLAY" ]; then
    echo "::error::O AVD Mobile precisa expor os overlays gestural/threebutton e um modo de navegação ativo."
    printf '%s\n' "$overlay_output" >"$RECREATE_EVIDENCE/navigation-overlays.txt"
    launch_status=1
  else
    CONFIG_RESTORE_REQUIRED=true

    capture_recreation_state() {
      local stage="$1"
      local heap_dump="/data/local/tmp/cinehub-recreation-$stage.hprof"
      if adb -s "$MOBILE_SERIAL" shell am dumpheap -g com.cinehub.app "$heap_dump" \
        >"$RECREATE_EVIDENCE/$stage-heap-dump.txt" 2>&1; then
        adb -s "$MOBILE_SERIAL" shell rm -f "$heap_dump" >/dev/null 2>&1 || true
      else
        echo "::error::Não foi possível forçar GC antes de medir Activities/WebViews ($stage)."
        cat "$RECREATE_EVIDENCE/$stage-heap-dump.txt"
        return 1
      fi

      adb -s "$MOBILE_SERIAL" shell dumpsys meminfo com.cinehub.app \
        >"$RECREATE_EVIDENCE/$stage-meminfo.txt" 2>&1
      local activities webviews
      activities="$(awk '/Activities:/ { for (i = 1; i <= NF; i++) if ($i == "Activities:") { print $(i + 1); exit } }' "$RECREATE_EVIDENCE/$stage-meminfo.txt")"
      webviews="$(awk '/WebViews:/ { for (i = 1; i <= NF; i++) if ($i == "WebViews:") { print $(i + 1); exit } }' "$RECREATE_EVIDENCE/$stage-meminfo.txt")"
      if [[ ! "$activities" =~ ^[0-9]+$ || ! "$webviews" =~ ^[0-9]+$ ]]; then
        echo "::error::Não foi possível extrair contagens Activities/WebViews após GC ($stage)."
        grep -E 'Activities:|WebViews:' "$RECREATE_EVIDENCE/$stage-meminfo.txt" || true
        return 1
      fi
      printf 'activities=%s\nwebviews=%s\n' "$activities" "$webviews" \
        >"$RECREATE_EVIDENCE/$stage-memory-counts.txt"

      adb -s "$MOBILE_SERIAL" shell dumpsys activity activities \
        >"$RECREATE_EVIDENCE/$stage-activities.txt" 2>&1
      adb -s "$MOBILE_SERIAL" logcat -d -v threadtime -s CineHubComposeInit:I '*:S' \
        >"$RECREATE_EVIDENCE/$stage-compose-lifecycle.txt" 2>&1
      adb -s "$MOBILE_SERIAL" logcat -d -b events -v brief \
        >"$RECREATE_EVIDENCE/$stage-activity-events.txt" 2>&1
    }

    check_app_alive() {
      local context="$1"
      local current_pids expected_pid
      current_pids="$(adb -s "$MOBILE_SERIAL" shell pidof com.cinehub.app 2>/dev/null | tr -d '\r' || true)"
      for expected_pid in $app_pid; do
        case " $current_pids " in
          *" $expected_pid "*) return 0 ;;
        esac
      done

      echo "::error::O processo original do CineHub encerrou ou mudou durante $context."
      echo "PID(s) original(is): $app_pid; PID(s) atual(is): ${current_pids:-ausente}"
      adb -s "$MOBILE_SERIAL" shell dumpsys activity activities \
        >"$RECREATE_EVIDENCE/failure-process-$context-activities.txt" 2>&1 || true
      return 1
    }

    bring_tauri_host_to_foreground() {
      local stage="$1"
      local resumed_activity=""
      local activity_dump="$RECREATE_EVIDENCE/$stage-main-foreground.txt"

      # MainActivity é singleTask. CLEAR_TOP encerra a shell Compose acima dela
      # e garante que a mudança seguinte seja entregue ao host Tauri real.
      if ! adb -s "$MOBILE_SERIAL" shell am start -W \
        -n com.cinehub.app/.MainActivity -f 0x04000000 \
        >"$RECREATE_EVIDENCE/$stage-main-start.txt" 2>&1; then
        echo "::error::Não foi possível trazer MainActivity Tauri ao foreground ($stage)."
        cat "$RECREATE_EVIDENCE/$stage-main-start.txt"
        return 1
      fi

      for ((attempt = 1; attempt <= 20; attempt++)); do
        if ! check_app_alive "ao trazer MainActivity ao foreground ($stage)"; then
          return 1
        fi
        adb -s "$MOBILE_SERIAL" shell dumpsys activity activities >"$activity_dump" 2>&1
        resumed_activity="$(
          grep -E 'mResumedActivity|topResumedActivity' "$activity_dump" || true
        )"
        if grep -Fq "MainActivity" <<<"$resumed_activity" &&
          ! grep -Fq "CineHubComposeShellActivity" <<<"$resumed_activity"; then
          printf '%s\n' "$resumed_activity" >"$RECREATE_EVIDENCE/$stage-tauri-host-foreground.txt"
          return 0
        fi
        sleep 1
      done

      echo "::error::MainActivity Tauri não assumiu o foreground antes de $stage."
      cat "$activity_dump"
      return 1
    }

    runtime_rebind_count() {
      adb -s "$MOBILE_SERIAL" logcat -d -v brief -s CineHubComposeInit:I '*:S' |
        grep -Fc 'activity_changed=true webview_changed=true' || true
    }

    runtime_cleanup_count() {
      adb -s "$MOBILE_SERIAL" logcat -d -v brief -s CineHubComposeInit:I '*:S' |
        grep -Ec 'stage=runtime_webview_cleanup source=activity_pre_destroyed destroyed=[1-9][0-9]*' || true
    }

    runtime_tauri_relaunch_count() {
      adb -s "$MOBILE_SERIAL" logcat -d -b events -v brief |
        grep -F 'wm_relaunch_resume_activity' |
        grep -F 'MainActivity' |
        wc -l | tr -d '[:space:]' || true
    }

    wait_for_tauri_rebind() {
      local stage="$1"
      local previous_rebinds="$2"
      local previous_cleanups="$3"
      local previous_relaunches="$4"
      local rebinds=0 cleanups=0 relaunches=0 resumed_activity=""
      for ((attempt = 1; attempt <= 30; attempt++)); do
        if ! check_app_alive "após recriação Tauri por $stage"; then
          return 1
        fi
        rebinds="$(runtime_rebind_count)"
        cleanups="$(runtime_cleanup_count)"
        relaunches="$(runtime_tauri_relaunch_count)"
        resumed_activity="$(
          adb -s "$MOBILE_SERIAL" shell dumpsys activity activities |
            grep -E 'mResumedActivity|topResumedActivity' || true
        )"
        if [ "$rebinds" -gt "$previous_rebinds" ] &&
          [ "$cleanups" -gt "$previous_cleanups" ] &&
          [ "$relaunches" -gt "$previous_relaunches" ] &&
          grep -Fq "CineHubComposeShellActivity" <<<"$resumed_activity"; then
          return 0
        fi
        sleep 1
      done
      echo "::error::MainActivity Tauri não foi recriada em $stage ou o cleanup/rebind/retorno Compose não terminou."
      adb -s "$MOBILE_SERIAL" shell dumpsys activity activities \
        >"$RECREATE_EVIDENCE/failure-$stage-activities.txt" 2>&1
      adb -s "$MOBILE_SERIAL" logcat -d -v threadtime -s CineHubComposeInit:I '*:S' \
        >"$RECREATE_EVIDENCE/failure-$stage-compose-lifecycle.txt" 2>&1
      adb -s "$MOBILE_SERIAL" logcat -d -b events -v brief \
        >"$RECREATE_EVIDENCE/failure-$stage-activity-events.txt" 2>&1
      return 1
    }

    switch_navigation_overlay() {
      local target_overlay="$1"
      local overlay_state

      if ! adb -s "$MOBILE_SERIAL" shell cmd overlay enable "$target_overlay"; then
        echo "::error::Não foi possível habilitar o overlay de navegação: $target_overlay."
        return 1
      fi
      if ! overlay_state="$(adb -s "$MOBILE_SERIAL" shell cmd overlay list)"; then
        echo "::error::Não foi possível verificar os overlays após a troca de navegação."
        return 1
      fi
      overlay_state="$(printf '%s\n' "$overlay_state" | tr -d '\r')"
      if ! grep -Fq "[x] $target_overlay" <<<"$overlay_state"; then
        echo "::error::O overlay solicitado não ficou ativo: $target_overlay."
        printf '%s\n' "$overlay_state"
        return 1
      fi
    }

    run_configuration_change() {
      local stage="$1"
      shift
      local previous_rebinds previous_cleanups previous_relaunches
      local stage_activities stage_webviews max_activities max_webviews

      # Nunca aplique o trigger com a Compose shell em primeiro plano: ela
      # também recebe density/fontScale e mascara a recriação da MainActivity.
      if ! bring_tauri_host_to_foreground "$stage"; then
        return 1
      fi

      previous_rebinds="$(runtime_rebind_count)"
      previous_cleanups="$(runtime_cleanup_count)"
      previous_relaunches="$(runtime_tauri_relaunch_count)"
      if ! "$@"; then
        echo "::error::Falha ao aplicar a mudança de configuração: $stage"
        return 1
      fi
      sleep 3
      if ! wait_for_tauri_rebind \
        "$stage" "$previous_rebinds" "$previous_cleanups" "$previous_relaunches"; then
        return 1
      fi
      if ! capture_recreation_state "$stage"; then
        return 1
      fi

      stage_activities="$(sed -n 's/^activities=//p' "$RECREATE_EVIDENCE/$stage-memory-counts.txt")"
      stage_webviews="$(sed -n 's/^webviews=//p' "$RECREATE_EVIDENCE/$stage-memory-counts.txt")"
      max_activities=$((baseline_activities + 1))
      max_webviews=$((baseline_webviews + 1))
      printf 'activities=%s\nwebviews=%s\nmax_activities=%s\nmax_webviews=%s\n' \
        "$stage_activities" "$stage_webviews" "$max_activities" "$max_webviews" \
        >"$RECREATE_EVIDENCE/$stage-memory-gate.txt"
      if [ "$stage_activities" -gt "$max_activities" ] ||
        [ "$stage_webviews" -gt "$max_webviews" ]; then
        echo "::error::Activities/WebViews ultrapassaram baseline + 1 imediatamente após $stage."
        cat "$RECREATE_EVIDENCE/$stage-memory-gate.txt"
        return 1
      fi
    }

    capture_recreation_state baseline
    baseline_activities="$(sed -n 's/^activities=//p' "$RECREATE_EVIDENCE/baseline-memory-counts.txt")"
    baseline_webviews="$(sed -n 's/^webviews=//p' "$RECREATE_EVIDENCE/baseline-memory-counts.txt")"
    if ! run_configuration_change density-520 \
      adb -s "$MOBILE_SERIAL" shell wm density 520; then
      launch_status=1
    fi
    if [ "$launch_status" -eq 0 ] && ! run_configuration_change density-reset \
      adb -s "$MOBILE_SERIAL" shell wm density reset; then
      launch_status=1
    fi
    if [ "$launch_status" -eq 0 ] && ! run_configuration_change font-scale-1_3 \
      adb -s "$MOBILE_SERIAL" shell settings put system font_scale 1.3; then
      launch_status=1
    fi
    if [ "$launch_status" -eq 0 ] && ! run_configuration_change font-scale-restore \
      adb -s "$MOBILE_SERIAL" shell settings put system font_scale "$ORIGINAL_FONT_SCALE"; then
      launch_status=1
    fi

    alternate_nav_overlay="$THREE_BUTTON_OVERLAY"
    if [ "$ORIGINAL_NAV_OVERLAY" = "$THREE_BUTTON_OVERLAY" ]; then
      alternate_nav_overlay="$GESTURAL_OVERLAY"
    fi
    if [ "$launch_status" -eq 0 ] && ! run_configuration_change navigation-mode-switch \
      switch_navigation_overlay "$alternate_nav_overlay"; then
      launch_status=1
    fi
    if [ "$launch_status" -eq 0 ] && ! run_configuration_change navigation-mode-restore \
      switch_navigation_overlay "$ORIGINAL_NAV_OVERLAY"; then
      launch_status=1
    fi

    if [ "$launch_status" -eq 0 ]; then
      final_rebinds="$(runtime_rebind_count)"
      final_cleanups="$(runtime_cleanup_count)"
      final_tauri_relaunches="$(runtime_tauri_relaunch_count)"
      final_activities="$(sed -n 's/^activities=//p' "$RECREATE_EVIDENCE/navigation-mode-restore-memory-counts.txt")"
      final_webviews="$(sed -n 's/^webviews=//p' "$RECREATE_EVIDENCE/navigation-mode-restore-memory-counts.txt")"
      max_activities=$((baseline_activities + 1))
      max_webviews=$((baseline_webviews + 1))
      printf 'main_activity_relaunches=%s\nactivity_changed_webview_changed_rebinds=%s\npre_destroy_webview_cleanups=%s\nbaseline_activities=%s\nfinal_activities=%s\nbaseline_webviews=%s\nfinal_webviews=%s\nmax_activities=%s\nmax_webviews=%s\noriginal_process_pid=%s\n' \
        "$final_tauri_relaunches" "$final_rebinds" "$final_cleanups" \
        "$baseline_activities" "$final_activities" "$baseline_webviews" "$final_webviews" \
        "$max_activities" "$max_webviews" "$app_pid" \
        >"$RECREATE_EVIDENCE/summary.txt"
      test "$final_tauri_relaunches" -ge 6
      test "$final_rebinds" -ge 6
      test "$final_cleanups" -ge 6
      if [ "$final_activities" -gt "$max_activities" ] ||
        [ "$final_webviews" -gt "$max_webviews" ]; then
        echo "::error::Activities/WebViews cresceram além da retenção upstream conhecida após seis recriações."
        cat "$RECREATE_EVIDENCE/summary.txt"
        launch_status=1
      fi
      if [ "$launch_status" -eq 0 ]; then
        adb -s "$MOBILE_SERIAL" logcat -d -v threadtime -s CineHubComposeInit:I '*:S' \
          >"$RECREATE_EVIDENCE/final-compose-lifecycle.txt" 2>&1
        adb -s "$MOBILE_SERIAL" logcat -d -b events -v brief \
          >"$RECREATE_EVIDENCE/final-activity-events.txt" 2>&1
        restore_device_configuration
        sleep 3
        check_app_alive "após restaurar densidade, escala de fonte e navegação"
        echo "Recriação Android 15 concluída: cleanup pré-destruição, rebind e contagem de memória estável nas seis transições."
      else
        echo "::error::O gate de recriação Android 15 ou a estabilidade de Activities/WebViews falhou."
      fi
    fi
  fi
else
  echo "::error::CineHub não permaneceu ativo após o lançamento no perfil mobile."
  launch_status=1
fi
if [ "$DEBUG_PROFILE_INSTALLED" = true ]; then
  if ! restore_production_app; then
    launch_status=1
  fi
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
