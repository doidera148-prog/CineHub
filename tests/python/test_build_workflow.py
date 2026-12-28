import importlib.util
import os
import pathlib
import re
import subprocess
import tempfile
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github" / "workflows" / "build.yml"
UPDATER_MANIFEST_PATH = ROOT / ".github" / "scripts" / "generate-updater-manifest.py"
UPDATER_MANIFEST_SPEC = importlib.util.spec_from_file_location(
    "cinehub_updater_manifest", UPDATER_MANIFEST_PATH
)
if UPDATER_MANIFEST_SPEC is None or UPDATER_MANIFEST_SPEC.loader is None:
    raise RuntimeError(
        "Não foi possível carregar o gerador do manifesto do atualizador"
    )
UPDATER_MANIFEST = importlib.util.module_from_spec(UPDATER_MANIFEST_SPEC)
UPDATER_MANIFEST_SPEC.loader.exec_module(UPDATER_MANIFEST)


def job_block(workflow, name):
    match = re.search(
        rf"(?ms)^  {re.escape(name)}:\n(.*?)(?=^  [a-zA-Z0-9_-]+:\n|\Z)",
        workflow,
    )
    if not match:
        raise AssertionError(f"Job '{name}' não encontrado em build.yml")
    return match.group(1)


class BuildWorkflowRegressionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.workflow = WORKFLOW.read_text(encoding="utf-8")

    def test_mobile_recreation_gate_counts_actual_pre_destroy_cleanup_event(self):
        script = (ROOT / "tests/android/run-mobile-emulator.sh").read_text(
            encoding="utf-8"
        )
        plugin = (
            ROOT
            / "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt"
        ).read_text(encoding="utf-8")
        cleanup_block = script.split("    runtime_cleanup_count() {", 1)[1].split(
            "\n    }", 1
        )[0]
        pattern_match = re.search(r"grep -Ec '([^']+)'", cleanup_block)
        self.assertIsNotNone(
            pattern_match, "O contador deve usar o evento de cleanup realmente emitido."
        )
        pattern = pattern_match.group(1)
        self.assertEqual(
            pattern,
            r"stage=runtime_webview_cleanup source=activity_pre_destroyed destroyed=[1-9][0-9]*",
        )
        self.assertIn(
            'cleanupTauriActivityRuntime(activity, "activity_pre_destroyed")',
            plugin,
        )
        self.assertIn(
            '"stage=runtime_webview_cleanup source=$source destroyed=${webViews.size}"',
            plugin,
        )

        log_lines = "\n".join(
            (
                "I/CineHubComposeInit: stage=runtime_webview_cleanup source=activity_pre_destroyed destroyed=1",
                "I/CineHubComposeInit: stage=runtime_webview_cleanup source=activity_pre_destroyed destroyed=2",
                "I/CineHubComposeInit: stage=runtime_webview_cleanup source=activity_pre_destroyed destroyed=0",
                "I/CineHubComposeInit: stage=runtime_webview_cleanup source=plugin_manager destroyed=1",
                "I/CineHubComposeInit: stage=runtime_webview_destroyed source=activity_pre_destroyed destroyed=true",
            )
        )
        result = subprocess.run(
            ["grep", "-Ec", pattern],
            input=log_lines,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout.strip(), "2")

    def test_codeql_applies_tauri_lifecycle_patch_before_android_compilation(self):
        codeql = (ROOT / ".github" / "workflows" / "codeql.yml").read_text(
            encoding="utf-8"
        )
        android_init = codeql.index("run: cargo tauri android init")
        cargo_fetch = codeql.index("cargo fetch --locked", android_init)
        lifecycle_patch = codeql.index(
            "patch-tauri-android-lifecycle.py --cargo-lock Cargo.lock",
            android_init,
        )
        android_build = codeql.index(
            "cargo tauri android build --debug --target x86_64 --apk", android_init
        )
        self.assertIn("targets: x86_64-linux-android", codeql)
        self.assertNotIn("aarch64-linux-android", codeql)
        self.assertLess(android_init, cargo_fetch)
        self.assertLess(cargo_fetch, lifecycle_patch)
        self.assertLess(
            lifecycle_patch,
            android_build,
            "CodeQL must compile the same patched Tauri Android sources as the release build.",
        )

        mirror_step = codeql.index(
            "Configure Gradle repositories for CodeQL", lifecycle_patch
        )
        self.assertLess(lifecycle_patch, mirror_step)
        self.assertLess(mirror_step, android_build)
        self.assertIn(
            "https://maven-central.storage-download.googleapis.com/maven2/",
            codeql,
        )
        self.assertIn("settings.pluginManagement.repositories", codeql)
        self.assertIn("gradlePluginPortal()", codeql)
        self.assertIn("buildscript.repositories", codeql)
        self.assertIn("for attempt in 1 2 3", codeql)
        self.assertIn(
            "grep -Eiq 'HTTP 429|status code 429|Too Many Requests'",
            codeql,
        )

    def test_codeql_reuses_the_ubuntu_tauri_cli_cache(self):
        codeql = (ROOT / ".github" / "workflows" / "codeql.yml").read_text(
            encoding="utf-8"
        )
        cache_restore = codeql.index("id: tauri-cli-cache")
        install = codeql.index("name: Install Tauri CLI", cache_restore)
        cache_save = codeql.index("name: Save Tauri CLI cache", install)
        android_init = codeql.index("run: cargo tauri android init")

        self.assertIn(
            "key: tauri-cli-2.12.5-${{ runner.os }}-${{ runner.arch }}-ubuntu-24.04",
            codeql,
        )
        self.assertIn(
            "if: matrix.language == 'java-kotlin' && steps.tauri-cli-cache.outputs.cache-hit != 'true'",
            codeql,
        )
        self.assertLess(cache_restore, install)
        self.assertLess(install, cache_save)
        self.assertLess(cache_save, android_init)

    def test_workflow_has_expected_triggers_and_cancels_obsolete_builds(self):
        for trigger in (
            "push:",
            "pull_request:",
            "workflow_dispatch:",
            "repository_dispatch:",
        ):
            with self.subTest(trigger=trigger):
                self.assertIn(trigger, self.workflow)
        self.assertIn(
            "cancel-in-progress: ${{ github.event_name != 'schedule' && github.event_name != 'repository_dispatch' }}",
            self.workflow,
        )
        self.assertIn(
            "group: build-"
            + "$"
            + "{{ github.ref }}-"
            + "$"
            + "{{ (github.event_name == 'schedule' || github.event_name == 'repository_dispatch') && 'stable' || github.event_name }}",
            self.workflow,
        )
        self.assertIn("types: [stable-watchdog]", self.workflow)
        self.assertIn(
            "fetch-depth: ${{ (github.event_name == 'schedule' || github.event_name == 'repository_dispatch') && '0' || '1' }}",
            job_block(self.workflow, "prepare-release"),
        )

    def test_desktop_matrix_runs_on_pull_requests_for_required_platform_checks(self):
        desktop = job_block(self.workflow, "desktop")
        self.assertIn(
            "if: ${{ needs.prepare-release.outputs.should_release == 'true' }}", desktop
        )
        self.assertIn("platform: ${{ fromJSON(", desktop)
        self.assertIn('["ubuntu-24.04", "windows-latest", "macos-latest"]', desktop)
        self.assertIn('["windows-latest"]', desktop)
        self.assertNotIn(
            "github.event_name == 'pull_request'",
            desktop.split("platform:", 1)[1].splitlines()[0],
        )
        android = job_block(self.workflow, "android")
        self.assertIn(
            "github.event_name == 'pull_request' && github.event.pull_request.head.ref == 'feat/windows-auto-updater'",
            android,
        )

    def test_rust_toolchain_is_pinned_to_the_verified_ci_version(self):
        self.assertEqual(
            self.workflow.count("toolchain: 1.100.1"),
            5,
            "Todos os jobs Rust devem usar a mesma versão já validada no CI",
        )

    def test_workflow_declares_required_jobs_without_duplicates(self):
        expected = ("test", "lint", "web-smoke", "desktop", "android", "release")
        declared = re.findall(r"(?m)^  ([a-zA-Z0-9_-]+):\s*$", self.workflow)
        for name in expected:
            with self.subTest(job=name):
                self.assertIn(name, declared, f"Job obrigatório ausente: {name}")
        self.assertEqual(
            len(declared), len(set(declared)), "Há nomes de jobs duplicados"
        )

    def test_linux_jobs_select_mirror_before_apt_and_keep_retries(self):
        for name in ("test", "lint", "desktop"):
            with self.subTest(job=name):
                block = job_block(self.workflow, name)
                selection = block.find("select-ubuntu-mirror.sh")
                apt_commands = [
                    match.start()
                    for match in re.finditer(r"(?m)^\s+sudo apt-get\b", block)
                ]
                self.assertGreaterEqual(
                    selection, 0, "Job não seleciona espelho Ubuntu"
                )
                self.assertTrue(apt_commands, "Job não contém operações APT")
                self.assertLess(selection, min(apt_commands))
                for option in (
                    "Acquire::Retries=5",
                    "Acquire::http::Timeout=30",
                    "Acquire::https::Timeout=30",
                ):
                    with self.subTest(option=option):
                        self.assertIn(option, block)

    def test_playwright_system_dependencies_use_ubuntu_mirror_v3(self):
        web = job_block(self.workflow, "web-smoke")
        selection = web.find("select-ubuntu-mirror.sh")
        apt_config = web.find("99cinehub-network")
        playwright = web.find("playwright install --with-deps chromium")
        self.assertGreaterEqual(selection, 0)
        self.assertGreater(apt_config, selection)
        self.assertGreater(playwright, apt_config)
        self.assertIn('Acquire::Retries "5";', web)
        self.assertIn('Acquire::http::Timeout "30";', web)
        self.assertIn('Acquire::https::Timeout "30";', web)
        self.assertNotRegex(web, r"(?m)^\s*sudo apt-get\b")

    def test_lint_checks_workflow_and_runs_python_suite_exactly_once(self):
        lint = job_block(self.workflow, "lint")
        self.assertIn(".github/workflows/beta-after-merge.yml", lint)
        checks = (
            "cargo fmt --manifest-path src-tauri/Cargo.toml --all -- --check",
            "prettier@3.6.2",
            "node --check",
            "eslint@10.15.0",
            "python3 -m compileall -q .github/scripts src-tauri/google-tv tests/python",
            "python3 -m unittest discover -s tests/python -v",
            "cargo clippy --manifest-path src-tauri/Cargo.toml --all-targets --locked -- -D warnings",
            "cargo install cargo-deny --version 0.22.2 --locked",
            "cargo deny --log-level warn --manifest-path src-tauri/Cargo.toml --all-features check advisories bans licenses sources",
        )
        for command in checks:
            with self.subTest(command=command):
                self.assertIn(command, lint)

        self.assertNotIn(
            "EmbarkStudios/cargo-deny-action",
            lint,
            "O lint não deve depender da action Docker removida.",
        )
        self.assertIn("id: cargo-deny-cache", lint)
        self.assertIn("path: ~/.cargo/bin/cargo-deny", lint)
        self.assertIn(
            "key: cargo-deny-0.22.2-${{ runner.os }}-${{ runner.arch }}-rust-1.100.1-v1",
            lint,
        )
        self.assertIn(
            "if: steps.cargo-deny-cache.outputs.cache-hit != 'true'",
            lint,
        )
        self.assertIn(
            "if: success() && steps.cargo-deny-cache.outputs.cache-hit != 'true'",
            lint,
        )
        self.assertLess(
            lint.find("cargo install cargo-deny --version 0.22.2 --locked"),
            lint.find("cargo deny --log-level warn"),
            "O cargo-deny deve ser instalado antes da execução das auditorias.",
        )
        self.assertEqual(
            lint.count("python3 -m unittest discover -s tests/python -v"),
            1,
            "A suíte Python deve ser executada uma única vez",
        )
        self.assertIn('git diff --name-only -z "$FORMAT_BASE"...HEAD', lint)
        self.assertLess(
            lint.find("actions/setup-node@"),
            lint.find("npm install --prefix"),
        )
        self.assertIn("node_modules/.bin/prettier", lint)
        self.assertIn('--check "${files[@]}"', lint)
        self.assertLess(lint.find("actions/setup-node@"), lint.find("node --check"))
        self.assertIn("cargo install cargo-machete --version 0.8.0 --locked", lint)
        self.assertIn("cargo-machete-0.8.0-", lint)
        self.assertIn(
            "if: success() && steps.machete-cache.outputs.cache-hit != 'true'", lint
        )

    def test_prettier_autofix_formats_execution_route_end_to_end(self):
        workflow_path = ROOT / ".github" / "workflows" / "prettier-autofix.yml"
        workflow = workflow_path.read_text(encoding="utf-8")
        route = "docs/ANDROID_COMPOSE_EXECUTION_ROUTE.md"

        format_step = workflow.split(
            "- name: Aplicar formatação nos arquivos web, inventário Android e manifesto",
            1,
        )[1].split("- name: Validar formatação e integridade do diff", 1)[0]
        validation_step = workflow.split(
            "- name: Validar formatação e integridade do diff", 1
        )[1].split("- name: Commitar somente se houver alterações", 1)[0]
        commit_step = workflow.split(
            "- name: Commitar somente se houver alterações", 1
        )[1].split("- name: Executar smoke tests web", 1)[0]

        for step_name, step in (
            ("formatação", format_step),
            ("validação", validation_step),
            ("detecção de diff e commit", commit_step),
        ):
            with self.subTest(step=step_name):
                self.assertIn(route, step)

    def test_powershell_format_base_supports_scheduled_and_repository_dispatch_releases(
        self,
    ):
        desktop = job_block(self.workflow, "desktop")
        marker = "      - name: Verificar formatação PowerShell (PSScriptAnalyzer)"
        self.assertEqual(desktop.count(marker), 1)
        step_lines = desktop.split(marker, 1)[1].splitlines()
        step = []
        for line in step_lines[1:]:
            if line.startswith("      - "):
                break
            step.append(line)
        step_text = "\n".join(step)

        expected_values = (
            "PR_BASE_SHA: ${{ github.event.pull_request.base.sha }}",
            "PUSH_BASE_SHA: ${{ github.event.before }}",
            "git rev-parse HEAD^",
            "git diff --name-only $formatBase $env:GITHUB_SHA",
            "if ($LASTEXITCODE -ne 0)",
        )
        for expected in expected_values:
            self.assertIn(expected, step_text)
        self.assertNotIn("FORMAT_BASE:", step_text)

    def test_web_smoke_runs_security_and_regression_suites_once(self):
        web = job_block(self.workflow, "web-smoke")
        for command in (
            "npm ci",
            "npm ls --all",
            "npm audit --audit-level=high",
            "npx playwright install --with-deps chromium",
            "npm test",
            "node remote-navigation.test.mjs",
            "node search.test.mjs",
        ):
            with self.subTest(command=command):
                self.assertEqual(web.count(command), 1)

    def test_desktop_matrix_preserves_platforms_and_windows_mpv_build(self):
        desktop = job_block(self.workflow, "desktop")
        for platform in ("ubuntu-24.04", "windows-latest", "macos-latest"):
            with self.subTest(platform=platform):
                self.assertIn(platform, desktop)
        self.assertIn(
            "cargo tauri build --config tauri.windows.conf.json --features mpv",
            desktop,
        )
        self.assertIn(
            "cargo test --release --features mpv --all-targets --locked",
            desktop,
        )
        self.assertIn(
            "cargo test --release --features mpv --all-targets --locked", desktop
        )
        self.assertLess(
            desktop.find("cargo test --release --features mpv"),
            desktop.find("cargo tauri build --config tauri.windows.conf.json"),
        )
        self.assertIn("actions/upload-artifact@", desktop)
        self.assertIn("cinehub-" + "$" + "{{ matrix.platform }}", desktop)

    def test_build_caches_avoid_invalidations_from_generated_version_and_cache_browser_downloads(
        self,
    ):
        android = job_block(self.workflow, "android")
        desktop = job_block(self.workflow, "desktop")
        web = job_block(self.workflow, "web-smoke")
        gradle_keys = [
            line for line in android.splitlines() if "key: gradle-android-" in line
        ]
        self.assertEqual(len(gradle_keys), 2)
        self.assertTrue(all("tauri.conf.json" not in line for line in gradle_keys))
        self.assertTrue(all("Cargo.lock" not in line for line in gradle_keys))
        tauri_cli_keys = [
            line for line in desktop.splitlines() if "key: tauri-cli-2.12.5-" in line
        ]
        self.assertTrue(tauri_cli_keys, "O cache do Tauri CLI desktop deve existir.")
        self.assertTrue(
            all(
                "${{ matrix.platform == 'ubuntu-24.04' && '-ubuntu-24.04' || '' }}"
                in line
                for line in tauri_cli_keys
            ),
            "Somente Ubuntu 24.04 deve isolar o cache; Windows e macOS preservam as chaves existentes.",
        )
        self.assertIn(
            "if: success() && steps.gradle-cache.outputs.cache-hit != 'true'", android
        )
        self.assertIn(
            "GRADLE_OPTS: -Dorg.gradle.caching=true -Dorg.gradle.parallel=true", android
        )
        self.assertIn("cache: npm", web)
        self.assertIn("cache-dependency-path: tests/web/package-lock.json", web)
        self.assertIn("path: ~/.cache/ms-playwright", web)
        self.assertIn("key: playwright-browsers-", web)

    def test_android_compile_sdk37_keeps_target_sdk36_and_guards_agp_compatibility(
        self,
    ):
        android = job_block(self.workflow, "android")
        codeql = (ROOT / ".github" / "workflows" / "codeql.yml").read_text(
            encoding="utf-8"
        )
        for workflow_name, workflow in (("build", android), ("CodeQL", codeql)):
            with self.subTest(workflow=workflow_name):
                self.assertIn('"platforms/android-37.0"', workflow)
                self.assertIn(
                    'test -d "$ANDROID_HOME/platforms/android-37.0"', workflow
                )
                self.assertIn('("compileSdk", 37), ("targetSdk", 36)', workflow)
                self.assertIn("AGP >= 9.1.1", workflow)
        self.assertIn("compileSdk = 37", android)
        self.assertIn("targetSdk = 36", android)
        self.assertIn("minSdk = 24", android)
        plugin_gradle = (
            ROOT / "src-tauri/plugins/tauri-plugin-exoplayer/android/build.gradle.kts"
        ).read_text(encoding="utf-8")
        self.assertIn("compileSdk = 37", plugin_gradle)

    def test_compose_dependency_alignment_and_focus_restorer_api(self):
        gradle = (
            ROOT
            / "src-tauri"
            / "plugins"
            / "tauri-plugin-exoplayer"
            / "android/build.gradle.kts"
        ).read_text(encoding="utf-8")
        activity = (
            ROOT
            / "src-tauri"
            / "plugins"
            / "tauri-plugin-exoplayer"
            / "android/src/main/java/com/cinehub/exoplayer/CineHubComposeShellActivity.kt"
        ).read_text(encoding="utf-8")

        self.assertIn('platform("androidx.compose:compose-bom:2026.09.00")', gradle)
        self.assertIn("api(composeBom)", gradle)
        self.assertIn("sourceCompatibility = JavaVersion.VERSION_17", gradle)
        self.assertIn("targetCompatibility = JavaVersion.VERSION_17", gradle)
        self.assertIn('jvmTarget = JvmTarget.fromTarget("17")', gradle)
        self.assertNotIn("kotlinOptions", gradle)
        self.assertRegex(
            activity,
            r"Modifier\.focusRestorer\(\s*fallback\s*=\s*firstCatalogItemFocusRequester\s*\)",
        )
        self.assertNotIn(
            "Modifier.focusRestorer { firstCatalogItemFocusRequester }", activity
        )

    def test_android_preserves_four_abis_signing_and_google_tv_smoke(self):
        android = job_block(self.workflow, "android")
        android_tests = job_block(self.workflow, "android-tests")
        google_tv_script = (
            ROOT / "tests" / "android" / "run-google-tv-emulator.sh"
        ).read_text(encoding="utf-8")
        targets = (
            "aarch64-linux-android",
            "armv7-linux-androideabi",
            "i686-linux-android",
            "x86_64-linux-android",
        )
        target_line = next(
            (line for line in android.splitlines() if "targets:" in line), ""
        )
        for target in targets:
            with self.subTest(target=target):
                self.assertIn(target, target_line)
        for required in (
            "for abi in arm arm64 x86 x86_64; do",
            "app-$abi-release-unsigned.apk",
            "zipalign",
            '"$BT/apksigner" sign',
            '"$BT/apksigner" verify',
            "system-images/android-36/google-tv/x86_64",
            "profile: tv_1080p",
            "test-evidence/google-tv-home-after-consent.png",
            "test-evidence/google-tv-home-after-instrumentation.png",
            "test-evidence/compose-focus/capture-context.txt",
            "adb exec-out screencap -p",
            "topResumedActivity",
            "if: always()",
            'if [ "$GITHUB_EVENT_NAME" != "pull_request" ]; then',
            "bash tests/android/run-google-tv-emulator.sh",
            "adb install -r",
            'adb_shell_checked "$ADB_SERIAL" "$command" safe-fork-retry',
            'adb_action "launch CineHub" "monkey -p com.cinehub.app -c android.intent.category.LEANBACK_LAUNCHER -v 1"',
            'adb_action "reset first-run consent state" "pm clear com.cinehub.app"',
            "test-evidence/google-tv-first-run-consent.png",
            "test-evidence/google-tv-first-run-consent.xml",
            'adb_action "activate default first-run consent denial with Google TV D-pad" "input keyevent KEYCODE_DPAD_CENTER"',
            "connectedDebugAndroidTest",
            "check_app_alive",
        ):
            with self.subTest(required=required):
                self.assertIn(required, android + android_tests + google_tv_script)

        self.assertNotIn("input tap $consent_x", android + android_tests)
        self.assertNotIn("consent_tap=", android + android_tests)

        signing_secrets = (
            "ANDROID_KEYSTORE_BASE64",
            "ANDROID_KEYSTORE_PASSWORD",
            "ANDROID_KEY_ALIAS",
            "ANDROID_KEY_PASSWORD",
        )
        for secret in signing_secrets:
            with self.subTest(secret=secret):
                self.assertIn(f"secrets.{secret}", android)
                self.assertIn(
                    f"github.event_name != 'pull_request' && secrets.{secret} || ''",
                    android,
                )
        for required in (
            'if [ "$GITHUB_EVENT_NAME" = "pull_request" ]; then',
            "for secret in KEYSTORE_B64 KEYSTORE_PASS KEY_ALIAS KEY_PASS; do",
            'if [ -z "${!secret}" ]; then',
            "base64 -d > release.p12",
            "if [ ! -s release.p12 ]; then",
            'keytool -list -keystore release.p12 -storetype PKCS12 -storepass "$KEYSTORE_PASS" -alias "$KEY_ALIAS" > /dev/null',
            'echo "::error::Secret obrigatório ausente ou vazio: $secret"',
        ):
            with self.subTest(signing_guard=required):
                self.assertIn(required, android)
        self.assertNotIn('if [ -n "$KEYSTORE_B64" ]; then', android)

        abi_detector = (
            ROOT / ".github" / "scripts" / "find-apk-with-native-abi.sh"
        ).read_text(encoding="utf-8")
        self.assertIn(
            "find_apk_with_native_abi x86_64 signed/*.apk",
            google_tv_script,
        )
        self.assertIn('grep -E "^lib/${abi}/"', abi_detector)
        self.assertIn(
            "tests/android/test-google-tv-apk-abi-detection.sh",
            self.workflow,
        )

    def test_google_tv_emulator_uses_reactivecircus_and_preserves_4k(self):
        android = job_block(self.workflow, "android")
        android_tests = job_block(self.workflow, "android-tests")
        google_tv_matrix = android_tests.split("- id: google-tv", 1)[1].split(
            "- id: mobile", 1
        )[0]
        action_step = android_tests.split("- name: Executar testes instrumentados", 1)[
            1
        ].split("- uses: actions/upload-artifact", 1)[0]
        configure_script = (
            ROOT / ".github" / "scripts" / "configure-google-tv-avd.sh"
        ).read_text(encoding="utf-8")
        google_tv_script = (
            ROOT / "tests" / "android" / "run-google-tv-emulator.sh"
        ).read_text(encoding="utf-8")
        avd_config_validation = (
            ROOT / ".github" / "scripts" / "google-tv-avd-config.sh"
        ).read_text(encoding="utf-8")
        readme = (ROOT / "tests" / "android" / "README.md").read_text(encoding="utf-8")
        adb_wrapper = (
            ROOT / ".github" / "scripts" / "google-tv-adb-wrapper.sh"
        ).read_text(encoding="utf-8")
        bootstrap_test = (
            ROOT / "tests" / "android" / "test-google-tv-avd-bootstrap.sh"
        ).read_text(encoding="utf-8")

        self.assertIn("google-tv-adb-wrapper.sh", configure_script)
        self.assertIn("service check input", adb_wrapper)
        self.assertIn("CINEHUB_ADB_INPUT_SERVICE_TIMEOUT", adb_wrapper)
        self.assertIn("Service input: found", bootstrap_test)
        self.assertIn("KEYCODE_MENU não foi enviado", adb_wrapper)
        self.assertIn(
            "a421e43855164a8197daf9d8d40fe71c6996bb0d (v2.38.0)", google_tv_script
        )
        self.assertIn("a421e43855164a8197daf9d8d40fe71c6996bb0d", readme)

        self.assertIn(
            "uses: reactivecircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d",
            action_step,
        )
        self.assertEqual(
            self.workflow.count("uses: reactivecircus/android-emulator-runner@"),
            1,
            "A matriz usa uma única ação ReactiveCircus compartilhada pelos dois perfis.",
        )
        for required in (
            "api-level: ${{ matrix.api_level }}",
            "system-image-api-level: ${{ matrix.system_image_api_level }}",
            "target: ${{ matrix.target }}",
            "arch: x86_64",
            "profile: ${{ matrix.profile }}",
            "avd-name: ${{ matrix.avd_name }}",
            "force-avd-creation: true",
            "cores: 2",
            'ram-size: "1536M"',
            'heap-size: "256M"',
            "emulator-port: ${{ matrix.emulator_port }}",
            "emulator-boot-timeout: ${{ matrix.emulator_boot_timeout }}",
            "emulator-options: ${{ matrix.emulator_options }}",
            "disable-linux-hw-accel: false",
            "disable-animations: ${{ matrix.disable_animations }}",
            "disable-spellchecker: ${{ matrix.disable_spellchecker }}",
            "enable-hw-keyboard: ${{ matrix.enable_hw_keyboard }}",
            "channel: stable",
            "pre-emulator-launch-script: ${{ matrix.pre_emulator_launch_script }}",
            "script: ${{ matrix.test_script }}",
        ):
            with self.subTest(action_input=required):
                self.assertIn(required, action_step)
        for required in (
            'api_level: "37.0"',
            'system_image_api_level: "36"',
            "system_image_package: google-tv",
            "image_cache_suffix: google-tv-api36-x86_64-r4-density-overlay-v2",
            "target: google-tv",
            "profile: tv_1080p",
            "avd_name: cinehub_google_tv_api36",
            'emulator_port: "5554"',
            'emulator_boot_timeout: "600"',
            'emulator_options: "-no-window -gpu auto -no-snapshot -noaudio -no-boot-anim"',
            "emulator_timeout: 22",
            "pre_emulator_launch_script: bash .github/scripts/configure-google-tv-avd.sh",
            "test_script: bash tests/android/run-google-tv-emulator.sh",
            'adb_input_service_timeout: "30"',
        ):
            with self.subTest(matrix_input=required):
                self.assertIn(required, google_tv_matrix)

        for required in (
            "set_avd_value hw.lcd.width 3840",
            "set_avd_value hw.lcd.height 2160",
            "set_avd_value hw.lcd.density 640",
            "set_avd_value hw.ramSize 1536",
            "set_avd_value vm.heapSize 256",
            "set_avd_value hw.cpu.ncore 2",
            "set_avd_value hw.gpu.mode auto",
            "system-images/android-36/google-tv/x86_64",
        ):
            with self.subTest(avd_configuration=required):
                self.assertIn(required, configure_script)

        self.assertIn(
            "source .github/scripts/google-tv-avd-config.sh", google_tv_script
        )
        self.assertIn("validate_google_tv_avd_config", google_tv_script)
        for required in (
            "expect_google_tv_avd_memory_mib",
            "1536",
            "256",
            "hw.lcd.width 3840",
        ):
            with self.subTest(avd_validation=required):
                self.assertIn(required, avd_config_validation)
        self.assertIn(
            "bash tests/android/test-google-tv-avd-runtime-config.sh",
            android,
        )

        for required in (
            'validate_home_profile "1080p" "1920x1080" 320 1920 1080',
            'validate_home_profile "4k" "3840x2160" 640 3840 2160',
            '"Physical size: 3840x2160"',
            '"Physical density: 640"',
            "sys.boot_completed",
            'adb -s "$ADB_SERIAL" get-state',
            "ANDROID_SERIAL",
            "connectedDebugAndroidTest",
            "google-tv-home-after-instrumentation.png",
        ):
            with self.subTest(google_tv_test=required):
                self.assertIn(required, google_tv_script)

        self.assertNotIn("swiftshader_indirect", action_step + configure_script)
        self.assertNotIn("avdmanager", self.workflow)
        self.assertNotIn("sdkmanager", self.workflow)
        self.assertIn("exceção delimitada", readme)
        self.assertIn("3840×2160", readme)
        self.assertIn("640 dpi", readme)

        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            avd_home = root / ".android" / "avd"
            avd_config_dir = avd_home / "cinehub_google_tv_api36.avd"
            image_dir = (
                root / "sdk" / "system-images" / "android-36" / "google-tv" / "x86_64"
            )
            evidence_dir = root / "evidence"
            platform_tools_dir = root / "sdk" / "platform-tools"
            avd_config_dir.mkdir(parents=True)
            image_dir.mkdir(parents=True)
            platform_tools_dir.mkdir(parents=True)

            adb_mock = platform_tools_dir / "adb"
            adb_mock.write_text(
                """#!/usr/bin/env bash
set -euo pipefail
if [[ "$1" == "start-server" && "$#" -eq 1 ]]; then
  echo '* daemon started successfully'
elif [[ "$1" == "devices" && "${2:-}" == "-l" ]]; then
  echo 'List of devices attached'
else
  echo "Comando ADB inesperado: $*" >&2
  exit 64
fi
""",
                encoding="utf-8",
            )
            adb_mock.chmod(0o755)
            avd_config = avd_config_dir / "config.ini"
            avd_config.write_text(
                "\n".join(
                    (
                        "image.sysdir.1=system-images/android-36/google-tv/x86_64/",
                        "hw.device.name=tv_1080p",
                        "hw.ramSize=512",
                        "vm.heapSize=64",
                        "hw.cpu.ncore=1",
                        "hw.lcd.width=1920",
                        "hw.lcd.width=1280",
                        "hw.lcd.height=1080",
                        "hw.lcd.density=640",
                        "hw.gpu.enabled=no",
                        "hw.gpu.mode=swiftshader_indirect",
                    )
                )
                + "\n",
                encoding="utf-8",
            )
            env = os.environ.copy()
            env.update(
                {
                    "ANDROID_HOME": str(root / "sdk"),
                    "ANDROID_AVD_HOME": str(avd_home),
                    "CINEHUB_AVD_NAME": "cinehub_google_tv_api36",
                    "CINEHUB_EVIDENCE_DIR": str(evidence_dir),
                    "PATH": f"{platform_tools_dir}{os.pathsep}{env.get('PATH', '')}",
                }
            )
            result = subprocess.run(
                [
                    "bash",
                    str(ROOT / ".github" / "scripts" / "configure-google-tv-avd.sh"),
                ],
                cwd=ROOT,
                env=env,
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertTrue((platform_tools_dir / "adb.cinehub-real").is_file())
            self.assertTrue((platform_tools_dir / "adb").is_file())
            self.assertTrue((evidence_dir / "google-tv-adb-wrapper.txt").is_file())
            configured = avd_config.read_text(encoding="utf-8").splitlines()
            for required in (
                "hw.ramSize=1536",
                "vm.heapSize=256",
                "hw.cpu.ncore=2",
                "hw.lcd.width=3840",
                "hw.lcd.height=2160",
                "hw.lcd.density=640",
                "hw.gpu.enabled=yes",
                "hw.gpu.mode=auto",
            ):
                with self.subTest(configured_value=required):
                    self.assertEqual(configured.count(required), 1)
            self.assertFalse(any("swiftshader_indirect" in line for line in configured))
            self.assertTrue((evidence_dir / "google-tv-avd-config.ini").is_file())
            profile_evidence = (evidence_dir / "google-tv-avd-profile.txt").read_text(
                encoding="utf-8"
            )
            self.assertIn(
                "physical_framebuffer_before_boot=3840x2160", profile_evidence
            )
            self.assertIn("initial_density_before_boot=640", profile_evidence)

    def test_mobile_avd_uses_pinned_reactivecircus_api35_runner(self):
        android_tests = job_block(self.workflow, "android-tests")
        mobile_matrix = android_tests.split("- id: mobile", 1)[1].split("runs-on:", 1)[
            0
        ]
        mobile = (ROOT / "tests/android/run-mobile-emulator.sh").read_text(
            encoding="utf-8"
        )
        sdk_setup = android_tests.split("- name: Android SDK e NDK", 1)[1].split(
            "- name: Habilitar aceleração KVM no Ubuntu", 1
        )[0]
        action_step = android_tests.split("- name: Executar testes instrumentados", 1)[
            1
        ].split("- uses: actions/upload-artifact", 1)[0]

        self.assertLess(
            android_tests.index(
                "- name: Instalar Android CLI oficial sem privilégios elevados"
            ),
            android_tests.index("- name: Android SDK e NDK"),
        )
        self.assertIn(
            'android --no-metrics --sdk="$ANDROID_HOME" sdk install',
            sdk_setup,
        )
        self.assertNotIn("sdkmanager", sdk_setup)
        self.assertNotIn("avdmanager", android_tests)
        self.assertIn(
            "uses: reactivecircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d",
            action_step,
        )
        self.assertIn("targets: x86_64-linux-android", android_tests)
        self.assertNotIn("aarch64-linux-android", android_tests)
        for required in (
            "api-level: ${{ matrix.api_level }}",
            "system-image-api-level: ${{ matrix.system_image_api_level }}",
            "target: ${{ matrix.target }}",
            "arch: x86_64",
            "profile: ${{ matrix.profile }}",
            "avd-name: ${{ matrix.avd_name }}",
            "cores: 2",
            'ram-size: "1536M"',
            'heap-size: "256M"',
            "emulator-port: ${{ matrix.emulator_port }}",
            "emulator-boot-timeout: ${{ matrix.emulator_boot_timeout }}",
            "emulator-options: ${{ matrix.emulator_options }}",
            "disable-linux-hw-accel: false",
            "script: ${{ matrix.test_script }}",
        ):
            with self.subTest(action_input=required):
                self.assertIn(required, action_step)
        for required in (
            'api_level: "35"',
            'system_image_api_level: "35"',
            "system_image_package: google_apis",
            "target: google_apis",
            "profile: pixel_2",
            "avd_name: cinehub_mobile_api35",
            "image_cache_suffix: android-api35-google-apis-x86_64-v1",
            'emulator_port: "5556"',
            'emulator_boot_timeout: "480"',
            'emulator_options: "-no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim"',
            "emulator_timeout: 25",
            "test_script: bash tests/android/run-mobile-emulator.sh",
        ):
            with self.subTest(matrix_input=required):
                self.assertIn(required, mobile_matrix)

        for required in (
            'MOBILE_SERIAL="${ANDROID_SERIAL:-}"',
            'AVD_NAME="${CINEHUB_AVD_NAME:-cinehub_mobile_api35}"',
            'if [ "$DEVICE_API_LEVEL" != "35" ]; then',
            "system-images/android-35/google_apis/x86_64",
            "1080x1920",
            "420 dpi",
        ):
            with self.subTest(script_contract=required):
                self.assertIn(required, mobile)
        for forbidden in (
            "emulator create --list-profiles",
            'emulator create "$AVD_NAME"',
            "emulator start --cold --headless",
            'emulator stop "$MOBILE_SERIAL"',
            "android --no-metrics --sdk=",
        ):
            with self.subTest(manual_emulator_lifecycle=forbidden):
                self.assertNotIn(forbidden, mobile)

    def test_linux_shell_lint_runs_shellcheck_and_shfmt(self):
        shell_lint = self.workflow.split(
            "- name: Formatação de scripts shell (shfmt)", 1
        )[1].split("- name: Formatação TOML", 1)[0]

        self.assertIn("install -y shellcheck shfmt", shell_lint)
        self.assertIn('shellcheck --severity=warning -x "${files[@]}"', shell_lint)
        self.assertIn('shfmt -d -i 2 -ci "${files[@]}"', shell_lint)

    def test_android_cli_is_installed_user_locally_in_build_and_codeql(self):
        android = job_block(self.workflow, "android")
        codeql = (ROOT / ".github" / "workflows" / "codeql.yml").read_text(
            encoding="utf-8"
        )
        helper = (ROOT / ".github" / "scripts" / "install-android-cli.sh").read_text(
            encoding="utf-8"
        )

        self.assertIn("bash .github/scripts/install-android-cli.sh", android)
        self.assertIn("bash .github/scripts/install-android-cli.sh", codeql)
        self.assertIn("linux_x86_64/install.sh", helper)
        self.assertNotIn("install_root.sh", helper)
        self.assertNotIn("sudo", helper)
        self.assertIn('echo "$ANDROID_BIN_DIR" >>"$GITHUB_PATH"', helper)
        self.assertNotIn("sdkmanager", android)
        self.assertNotIn("sdkmanager", codeql)
        self.assertIn('android --no-metrics --sdk="$ANDROID_HOME" sdk install', codeql)

    def test_mobile_avd_tests_run_after_tv_provisioning_failure_when_apk_signed(
        self,
    ):
        android = job_block(self.workflow, "android")
        android_tests = job_block(self.workflow, "android-tests")
        signing = android.split("- name: Assinar APK", 1)[1].split(
            "- name: Verificar APK Google TV ARM64", 1
        )[0]
        google_tv = android_tests.split("- id: google-tv", 1)[1].split(
            "- id: mobile", 1
        )[0]
        mobile = android_tests.split("- id: mobile", 1)[1].split("runs-on:", 1)[0]

        self.assertIn("id: sign_apk", signing)
        self.assertIn("needs: [prepare-release, android]", android_tests)
        self.assertIn("fail-fast: false", android_tests)
        self.assertIn(
            "test_script: bash tests/android/run-google-tv-emulator.sh", google_tv
        )
        self.assertIn("test_script: bash tests/android/run-mobile-emulator.sh", mobile)
        self.assertIn("id: google-tv", android_tests)
        self.assertIn("id: mobile", android_tests)

    def test_google_tv_visual_evidence_distinguishes_production_home_and_test_host(
        self,
    ):
        android = job_block(self.workflow, "android")
        google_tv_script = (
            ROOT / "tests" / "android" / "run-google-tv-emulator.sh"
        ).read_text(encoding="utf-8")
        for required in (
            "test-evidence/google-tv-first-run-consent.png",
            "test-evidence/google-tv-first-run-consent.xml",
            "test-evidence/google-tv-home-after-consent.png",
            "test-evidence/google-tv-home-after-instrumentation.png",
            "test-evidence/compose-focus/capture-context.txt",
            "CineHubTvDpadTestHostActivity",
            "Test-host Home uses synthetic catalog data",
            "activate default first-run consent denial with Google TV D-pad",
        ):
            with self.subTest(required=required):
                self.assertIn(required, android + google_tv_script)

    def test_android_memory_profile_uses_short_smoke_and_full_scheduled_run(self):
        android = (ROOT / "tests" / "android" / "run-google-tv-emulator.sh").read_text(
            encoding="utf-8"
        )
        profile = android.split(
            "# PRs e pushes usam smoke curto; o perfil completo continua no nightly/manual.",
            1,
        )[1].split(
            'bash tests/android/profile-emulator-memory.sh "$profile_duration" 5 memory-profile',
            1,
        )[0]
        self.assertIn(
            'if [[ "$GITHUB_EVENT_NAME" == "schedule" || "$GITHUB_EVENT_NAME" == "workflow_dispatch" ]]; then',
            profile,
        )
        self.assertIn("profile_duration=180", profile)
        self.assertIn("profile_duration=30", profile)
        self.assertIn(
            'bash tests/android/profile-emulator-memory.sh "$profile_duration" 5 memory-profile',
            android,
        )
        self.assertNotIn(
            "bash tests/android/profile-emulator-memory.sh 180 5 memory-profile",
            android,
        )

    def test_android_screen_recording_stops_before_memory_profile(self):
        android = (ROOT / "tests" / "android" / "run-google-tv-emulator.sh").read_text(
            encoding="utf-8"
        )
        profile = android.index(
            "# PRs e pushes usam smoke curto; o perfil completo continua no nightly/manual."
        )
        stop = android.rindex("\nstop_screen_recording\n", 0, profile)
        self.assertLess(
            stop,
            profile,
            "A gravação deve terminar antes do perfil para não adicionar carga à medição.",
        )
        self.assertIn("stop_screen_recording() {", android)
        self.assertIn("  stop_screen_recording", android)
        self.assertIn('echo "ended_after=connectedDebugAndroidTest"', android)
        self.assertNotIn(
            'echo "ended_after=instrumented_tests_and_memory_profile"', android
        )

    def test_release_is_gated_by_all_build_jobs_and_publishes_all_formats(self):
        release = job_block(self.workflow, "release")
        for dependency in ("test", "lint", "web-smoke", "desktop", "android"):
            with self.subTest(dependency=dependency):
                self.assertRegex(
                    release,
                    rf"needs:\s*\[[^\]]*\b{dependency}\b",
                )
                self.assertIn(f"needs.{dependency}.result == 'success'", release)
        for artifact in ("*.apk", "*.msi", "*.exe", "*.dmg", "*.deb", "*.AppImage"):
            with self.subTest(artifact=artifact):
                self.assertIn(artifact, release)

    def test_workflow_uses_minimal_default_and_scoped_release_permissions(self):
        self.assertRegex(
            self.workflow,
            r"(?m)^permissions:\n  contents: read\s",
        )
        release = job_block(self.workflow, "release")
        self.assertRegex(
            release,
            r"(?m)^    permissions:\n      contents: write\s",
        )
        for job in ("test", "lint", "web-smoke", "desktop", "android"):
            with self.subTest(job=job):
                self.assertNotRegex(
                    job_block(self.workflow, job),
                    r"(?m)^    permissions:\n      contents: write",
                )

    def test_build_jobs_use_expected_runners_and_checkout_source(self):
        expected_runners = {
            "test": "runs-on: ubuntu-24.04",
            "lint": "runs-on: ubuntu-24.04",
            "web-smoke": "runs-on: ubuntu-24.04",
            "desktop": "runs-on: ${{ matrix.platform }}",
            "android": "runs-on: ubuntu-latest",
        }
        for name, runner_line in expected_runners.items():
            with self.subTest(job=name):
                block = job_block(self.workflow, name)
                self.assertIn(runner_line, block)
                self.assertIn("actions/checkout@", block)

    def test_android_signing_uses_repository_secrets_and_verifies_each_apk(self):
        android = job_block(self.workflow, "android")
        for secret in (
            "ANDROID_KEYSTORE_BASE64",
            "ANDROID_KEYSTORE_PASSWORD",
            "ANDROID_KEY_ALIAS",
            "ANDROID_KEY_PASSWORD",
        ):
            with self.subTest(secret=secret):
                self.assertIn(f"secrets.{secret}", android)
        self.assertIn(
            'find src-tauri/gen/android/app/build/outputs/apk -name "*-unsigned.apk"',
            android,
        )
        self.assertIn("while read -r apk; do", android)
        self.assertIn('"$BT/apksigner" sign', android)
        self.assertIn('"$BT/apksigner" verify --verbose "$out"', android)
        packaging = android.split(
            "- name: Empacotar projeto Android e APKs para testes paralelos", 1
        )[1].split("- uses: actions/upload-artifact", 1)[0]
        self.assertIn('cp -R signed "$prepared_dir/signed"', packaging)
        self.assertIn('cp -R audit "$prepared_dir/audit"', packaging)
        self.assertIn("android-project.tar.gz", packaging)
        self.assertIn("name: cinehub-android-prepared", android)
        self.assertIn("path: ${{ runner.temp }}/cinehub-android-prepared/", android)
        for audit_check in (
            "expected_release_signer",
            'aapt" dump permissions',
            "android.permission.REQUEST_INSTALL_PACKAGES",
            "android.permission.BIND_ACCESSIBILITY_SERVICE",
            'apksigner" verify --verbose --print-certs',
        ):
            with self.subTest(audit_check=audit_check):
                self.assertIn(audit_check, android)

    def test_android_mobile_evidence_is_uploaded_only_once(self):
        android_tests = job_block(self.workflow, "android-tests")
        self.assertEqual(
            android_tests.count("name: cinehub-android-mobile-evidence"),
            1,
            "A matriz Mobile deve publicar exatamente um artefato de evidência.",
        )
        tv_upload = android_tests.split("name: cinehub-android-phone-tv", 1)[1].split(
            "name: cinehub-android-mobile-evidence", 1
        )[0]
        mobile_upload = android_tests.split("name: cinehub-android-mobile-evidence", 1)[
            1
        ]
        self.assertIn("matrix.id", android_tests)
        self.assertIn("path: |", tv_upload)
        self.assertIn("path: test-evidence/mobile/**", mobile_upload)

    def test_android_updater_passes_transparent_source_and_requires_user_confirmation(
        self,
    ):
        updater = (
            ROOT
            / "src-tauri/plugins/tauri-plugin-android-updater/android/src/main/java/com/cinehub/updater/AndroidUpdaterPlugin.kt"
        ).read_text(encoding="utf-8")
        manifest = (
            ROOT
            / "src-tauri/plugins/tauri-plugin-android-updater/android/src/main/AndroidManifest.xml"
        ).read_text(encoding="utf-8")
        app_js = (ROOT / "web/app.js").read_text(encoding="utf-8")

        for required in (
            "params.setAppPackageName(activity.packageName)",
            "params.setAppLabel(APP_LABEL)",
            "params.setOriginatingUid(Process.myUid())",
            "params.setOriginatingUri(Uri.parse(downloadUrl))",
            "params.setReferrerUri(Uri.parse(RELEASES_PAGE_URL))",
            "params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)",
            "params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)",
            "startPackageInstaller(stagedApk, asset.downloadUrl)",
        ):
            with self.subTest(updater_metadata=required):
                self.assertIn(required, updater)

        self.assertIn("android.permission.REQUEST_INSTALL_PACKAGES", manifest)
        self.assertIn("android.permission.POST_NOTIFICATIONS", manifest)
        self.assertIn(
            "androidx.work:work-runtime-ktx:2.10.1",
            (
                ROOT
                / "src-tauri/plugins/tauri-plugin-android-updater/android/build.gradle.kts"
            ).read_text(encoding="utf-8"),
        )
        notification_worker = (
            ROOT
            / "src-tauri/plugins/tauri-plugin-android-updater/android/src/main/java/com/cinehub/updater/AndroidUpdateNotifications.kt"
        ).read_text(encoding="utf-8")
        self.assertIn(
            "PeriodicWorkRequestBuilder<AndroidUpdateNotificationWorker>",
            notification_worker,
        )
        self.assertIn("CHECK_INTERVAL_HOURS = 24L", notification_worker)
        self.assertIn("NetworkType.CONNECTED", notification_worker)
        self.assertIn("notificationKey(channel)", notification_worker)
        self.assertIn("fun configureNotifications(invoke: Invoke)", updater)
        self.assertIn("fun requestNotificationPermission(invoke: Invoke)", updater)
        self.assertIn("Build.VERSION.SDK_INT < 33", updater)
        self.assertIn('id="android-update-notifications"', app_js)
        self.assertIn("plugin:android-updater|configureNotifications", app_js)
        self.assertIn("plugin:android-updater|requestNotificationPermission", app_js)
        self.assertNotIn("Intent.ACTION_INSTALL_PACKAGE", updater)
        self.assertIn("A instalação sempre exige sua confirmação no Android", app_js)
        self.assertIn("Beta recebe versões antecipadas", app_js)
        self.assertIn('id="android-update-check"', app_js)
        self.assertIn("Baixar e instalar", app_js)
        self.assertIn("const UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000;", app_js)
        self.assertRegex(
            app_js,
            r"function\s+checkAndroidUpdate\s*\(\s*\{\s*manual\s*=\s*false\s*,\s*channel\s*=\s*selectedAndroidUpdateChannel\s*,?\s*\}\s*=\s*\{\s*\}\s*\)",
        )
        self.assertIn("store.get(androidUpdateLastCheckKey(channel), 0)", app_js)
        self.assertIn("checkAndroidUpdate({ manual: true })", app_js)
        self.assertIn('id="android-update-channel"', app_js)
        self.assertIn("androidUpdatePendingKey(selectedAndroidUpdateChannel)", app_js)
        self.assertRegex(
            app_js,
            r"call\s*\(\s*['\"]plugin:android-updater\|checkUpdate['\"]\s*,\s*\{\s*channel\s*,?\s*\}\s*\)",
        )
        self.assertIn("channel: selectedAndroidUpdateChannel", app_js)
        self.assertIn("fun selectLatestBetaRelease(releases: JSONArray)", updater)
        self.assertIn("AndroidUpdatePolicy.isTagForChannel(tagName, channel)", updater)
        self.assertIn("void checkAndroidUpdate().catch", app_js)
        self.assertRegex(
            app_js, r"pendingAndroidUpdate\s*\?\s*'Atualizar'\s*:\s*'Atualizações'"
        )
        self.assertIn("await askConfirm(", app_js)
        self.assertIn("Baixando e verificando atualização…", app_js)
        self.assertNotIn("android-update-install", app_js)

        self.assertIn("fun getSignatureDiagnostics(invoke: Invoke)", updater)
        self.assertIn('details + "\\nResultado:', updater)
        self.assertIn("DIAGNOSTICS_PREFS", updater)
        self.assertIn('id="android-signature-diagnostic"', app_js)
        self.assertIn('id="android-signature-copy"', app_js)
        self.assertIn("plugin:android-updater|getSignatureDiagnostics", app_js)
        self.assertIn("navigator.clipboard?.writeText", app_js)

    def test_android_updater_failure_releases_lock_and_deduplicates_ipc_telemetry(self):
        updater = (
            ROOT
            / "src-tauri/plugins/tauri-plugin-android-updater/android/src/main/java/com/cinehub/updater/AndroidUpdaterPlugin.kt"
        ).read_text(encoding="utf-8")
        app_js = (ROOT / "web/app.js").read_text(encoding="utf-8")

        self.assertIn("updaterOperationInProgress.set(false)", updater)
        self.assertNotIn("updaterDiagnosticPending", updater)
        self.assertIn("reportedError.telemetryReported = true", app_js)
        self.assertIn("if (error?.telemetryReported) return;", app_js)

    def test_native_ipc_failures_are_not_reported_twice_by_application_catches(self):
        app_js = (ROOT / "web/app.js").read_text(encoding="utf-8")
        self.assertIn("if (diagnosticDetails.telemetryReported !== true)", app_js)
        for marker in (
            "lastError?.telemetryReported === true",
            "err?.telemetryReported === true",
            "error?.telemetryReported === true",
            "e?.telemetryReported === true",
        ):
            with self.subTest(marker=marker):
                self.assertIn(marker, app_js)

    def test_google_tv_emulator_has_timeout_and_checks_boot_and_process(self):
        android_tests = job_block(self.workflow, "android-tests")
        google_tv_matrix = android_tests.split("- id: google-tv", 1)[1].split(
            "- id: mobile", 1
        )[0]
        action_step = android_tests.split("- name: Executar testes instrumentados", 1)[
            1
        ].split("- uses: actions/upload-artifact", 1)[0]
        self.assertIn("timeout-minutes: ${{ matrix.emulator_timeout }}", action_step)
        self.assertIn("emulator_timeout: 22", google_tv_matrix)
        self.assertIn(
            "emulator-boot-timeout: ${{ matrix.emulator_boot_timeout }}", action_step
        )
        self.assertIn('emulator_boot_timeout: "600"', google_tv_matrix)

        google_tv_script = (
            ROOT / "tests" / "android" / "run-google-tv-emulator.sh"
        ).read_text(encoding="utf-8")
        for check in (
            "sys.boot_completed",
            "adb devices",
            "adb install -r",
            'adb_shell_checked "$ADB_SERIAL" "$command" safe-fork-retry',
            'adb_action "launch CineHub" "monkey -p com.cinehub.app -c android.intent.category.LEANBACK_LAUNCHER -v 1"',
            'adb_action "reset first-run consent state" "pm clear com.cinehub.app"',
            "google-tv-first-run-consent.png",
            "Não enviar D-pad aqui",
            "connectedDebugAndroidTest",
            "check_app_alive",
            "diagnose_app_exit",
            "reason=12 (DEPENDENCY DIED)",
            "com.google.android.gms/.fonts.provider.FontsProvider",
            "transient_recovery_attempted=0",
            "Aguardando estabilização",
        ):
            with self.subTest(check=check):
                self.assertIn(check, google_tv_script)

    def test_google_tv_display_parser_reads_geometry_after_display_header(self):
        android = (ROOT / "tests" / "android" / "run-google-tv-emulator.sh").read_text(
            encoding="utf-8"
        )
        self.assertIn(
            "grep -A 2 -E 'Display: mDisplayId=0' \"$activity_dump\"",
            android,
        )
        self.assertIn(
            "grep -m1 -E '(^|[[:space:]])cur='",
            android,
        )
        self.assertNotIn(
            'display_state="$(grep -E \'Display: mDisplayId=0\' "$activity_dump" | head -n 1',
            android,
        )

        # Actual Android 14 dumpsys places active geometry immediately after
        # the "Display: mDisplayId=0" heading.
        activity_dump = (
            "  Display: mDisplayId=0 (organized)\n"
            "    init=3840x2160 640dpi mMinSizeOfResizeableTaskDp=220 "
            "base=1920x1080 320dpi cur=1920x1080 app=1920x1080 "
            "rng=1080x1080-1920x1920\n"
            "    deferred=false mLayoutNeeded=false\n"
        )
        result = subprocess.run(
            [
                "bash",
                "-o",
                "pipefail",
                "-c",
                "grep -A 2 -E 'Display: mDisplayId=0' | "
                "grep -m1 -E '(^|[[:space:]])cur='",
            ],
            input=activity_dump,
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("cur=1920x1080", result.stdout)

    def test_google_tv_profiles_follow_android_tv_density_qualified_ui_limits(self):
        android = (ROOT / "tests" / "android" / "run-google-tv-emulator.sh").read_text(
            encoding="utf-8"
        )
        configure_avd = (
            ROOT / ".github" / "scripts" / "configure-google-tv-avd.sh"
        ).read_text(encoding="utf-8")
        avd_config_validation = (
            ROOT / ".github" / "scripts" / "google-tv-avd-config.sh"
        ).read_text(encoding="utf-8")
        abi_detector = (
            ROOT / ".github" / "scripts" / "find-apk-with-native-abi.sh"
        ).read_text(encoding="utf-8")
        profile = android.split("validate_home_profile() {", 1)[1].split(
            "mkdir -p test-evidence", 1
        )[0]

        density_command = (
            'adb_action "set ${profile} display density" "wm density ${density}"'
        )
        resolution_command = (
            'adb_action "set ${profile} display resolution" "wm size ${resolution}"'
        )
        four_k_density_reset = (
            'adb_action "restore 4K native display density" "wm density reset"'
        )
        four_k_size_reset = (
            'adb_action "restore 4K native display resolution" "wm size reset"'
        )
        self.assertIn(four_k_density_reset, profile)
        self.assertIn(four_k_size_reset, profile)
        self.assertIn(density_command, profile)
        self.assertIn(resolution_command, profile)
        profile_ordering = profile.split('if [[ "$profile" == "4k" ]]; then', 1)[
            1
        ].split("  fi\n  sleep 5", 1)[0]
        four_k_order, lower_profiles_order = profile_ordering.split("  else\n", 1)
        self.assertLess(
            four_k_order.index(four_k_density_reset),
            four_k_order.index(four_k_size_reset),
            "4K must restore the boot-time xxxhdpi density before native resolution.",
        )
        self.assertLess(
            lower_profiles_order.index(resolution_command),
            lower_profiles_order.index(density_command),
            "Lower-resolution profiles must apply size before density overrides.",
        )
        self.assertIn("source .github/scripts/find-apk-with-native-abi.sh", android)
        self.assertIn("find_apk_with_native_abi x86_64 signed/*.apk", android)
        self.assertNotIn("grep -q '^lib/x86_64/'", android)
        self.assertIn("set_avd_value hw.lcd.width 3840", configure_avd)
        self.assertIn("set_avd_value hw.lcd.height 2160", configure_avd)
        self.assertIn("set_avd_value hw.lcd.density 640", configure_avd)
        self.assertIn(
            'expect_google_tv_avd_value "$config_file" hw.lcd.density 640',
            avd_config_validation,
        )
        self.assertIn(
            'expect_google_tv_avd_value "$config_file" hw.lcd.width 3840',
            avd_config_validation,
        )
        self.assertIn(
            'expect_google_tv_avd_value "$config_file" hw.lcd.height 2160',
            avd_config_validation,
        )
        for required in ("grep -E", ">/dev/null", "unzip -Z1"):
            with self.subTest(abi_detector=required):
                self.assertIn(required, abi_detector)
        self.assertIn(
            "bash tests/android/test-google-tv-apk-abi-detection.sh",
            self.workflow,
        )
        self.assertIn(
            "cmd overlay lookup --verbose android android:integer/config_maxUiWidth",
            profile,
        )
        self.assertIn("expected_max_ui_width=1280", profile)
        self.assertIn("expected_max_ui_width=1920", profile)
        self.assertIn("expected_max_ui_width=3840", profile)
        self.assertIn(
            '[[ "$max_ui_width" != "0" && '
            '"$max_ui_width" != "$expected_max_ui_width" ]]',
            profile,
        )
        self.assertIn('"Physical size: 3840x2160"', profile)
        self.assertIn('if [[ "$size_state" == *"Override size:"* ]]; then', profile)
        self.assertIn('"Override size: ${resolution}"', profile)
        self.assertIn('"Physical density: 640"', profile)
        self.assertIn(
            'if [[ "$density_state" == *"Override density:"* ]]; then', profile
        )
        self.assertIn('"Override density: ${density}"', profile)
        self.assertIn("logical_size_dp", profile)
        self.assertIn('"960x540"', profile)
        self.assertIn(
            'if [[ "$display_state" != *"cur=${resolution}"* ||',
            profile,
        )
        self.assertIn('"$display_state" != *"app=${resolution}"*', profile)
        self.assertIn(
            'validate_home_profile "4k" "3840x2160" 640 3840 2160',
            android,
        )
        self.assertNotIn(
            'validate_home_profile "4k" "1920x1080" 320 1920 1080',
            android,
        )

    def test_google_tv_cache_excludes_mutable_avd_userdata(self):
        android_tests = job_block(self.workflow, "android-tests")
        google_tv_matrix = android_tests.split("- id: google-tv", 1)[1].split(
            "- id: mobile", 1
        )[0]
        cache = android_tests.split(
            "      - name: Restaurar cache da imagem do sistema Android", 1
        )
        self.assertEqual(
            len(cache), 2, "Cache da imagem do sistema Android ausente ou duplicado"
        )
        cache_step = cache[1].split(
            "      # Mantém a Action ReactiveCircus como responsável por criar/iniciar cada AVD.",
            1,
        )[0]
        self.assertIn("matrix.system_image_api_level", cache_step)
        self.assertIn("matrix.system_image_package", cache_step)
        self.assertIn("matrix.image_cache_suffix", cache_step)
        self.assertIn("google-tv-api36-x86_64-r4-density-overlay-v2", google_tv_matrix)
        self.assertNotIn("~/.android/avd/", cache_step)
        self.assertNotIn("userdata-qemu.img.qcow2", cache_step)

    def test_windows_player_build_is_conditional_and_runs_targeted_test(self):
        desktop = job_block(self.workflow, "desktop")
        for required in (
            "if: matrix.platform == 'windows-latest'",
            "if: matrix.platform == 'windows-latest' && steps.mpv-cache.outputs.cache-hit != 'true'",
            "if: matrix.platform != 'windows-latest'",
            "if: matrix.platform == 'windows-latest'\n        working-directory: src-tauri",
            "--features mpv",
            "cargo test --release --features mpv --all-targets --locked",
        ):
            with self.subTest(required=required):
                self.assertIn(required, desktop)

    def test_merged_pull_request_dispatches_gated_beta_build(self):
        trigger = (ROOT / ".github" / "workflows" / "beta-after-merge.yml").read_text(
            encoding="utf-8"
        )
        self.assertIn("pull_request_target:", trigger)
        self.assertIn("types: [closed]", trigger)
        self.assertIn("github.event.pull_request.merged == true", trigger)
        self.assertIn("github.event.pull_request.base.ref == 'main'", trigger)
        self.assertIn("actions: write", trigger)
        self.assertIn("pull-requests: read", trigger)
        self.assertIn("gh api --paginate --jq '.[].filename'", trigger)
        self.assertIn("*.md", trigger)
        self.assertIn("dispatch_beta=true", trigger)
        self.assertIn("steps.changes.outputs.dispatch_beta == 'false'", trigger)
        self.assertIn('- cron: "13 * * * *"', trigger)
        self.assertIn("github.event_name == 'schedule'", trigger)
        self.assertIn(
            "actions/workflows/build.yml/runs?branch=main&per_page=100", trigger
        )
        self.assertIn("target_commitish", trigger)
        self.assertIn(
            '"queued", "in_progress", "waiting", "requested", "pending"', trigger
        )
        self.assertIn("steps.reconcile.outputs.dispatch_beta == 'true'", trigger)
        self.assertNotIn("actions/checkout", trigger)
        self.assertIn(
            "gh workflow run build.yml --repo",
            trigger,
        )
        self.assertIn("-f publish_beta=true", trigger)
        self.assertIn(
            "default: false",
            self.workflow,
        )
        self.assertIn(
            "github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main'",
            job_block(self.workflow, "release"),
        )
        self.assertIn("PUBLISH_BETA_INPUT: ${{ inputs.publish_beta }}", self.workflow)
        self.assertIn("CHECKOUT_REF: ${{ github.ref }}", self.workflow)
        self.assertIn(
            'if [ "$EVENT_NAME" = "workflow_dispatch" ] && [ "$PUBLISH_BETA_INPUT" = "true" ] && [ "$CHECKOUT_REF" != "refs/heads/main" ]; then',
            self.workflow,
        )
        self.assertNotIn(
            "(github.event_name == 'workflow_dispatch' && inputs.publish_beta)",
            self.workflow,
        )
        release = job_block(self.workflow, "release")
        self.assertIn(
            "github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main')) && format('beta-build-{0}', github.run_number)",
            release,
        )
        self.assertIn(
            "prerelease: ${{ github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main') }}",
            release,
        )
        self.assertIn(
            "make_latest: ${{ github.event_name == 'schedule' || github.event_name == 'repository_dispatch' }}",
            release,
        )

    def test_release_never_runs_for_pull_requests_and_waits_for_all_jobs(self):
        release = job_block(self.workflow, "release")
        self.assertIn("github.event_name == 'schedule'", release)
        self.assertIn("github.event_name == 'repository_dispatch'", release)
        self.assertIn("cancel-in-progress: false", release)
        self.assertIn(
            "github.event_name == 'push' && github.ref == 'refs/heads/main'", release
        )
        self.assertIn(
            "github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main'",
            release,
        )
        self.assertIn("always()", release)
        self.assertIn("id: stable-gate", release)
        self.assertIn("git merge-base --is-ancestor", release)
        self.assertIn(
            "needs: [prepare-release, test, lint, web-smoke, desktop, android, android-tests]",
            release,
        )
        for job in ("test", "lint", "web-smoke", "desktop", "android", "android-tests"):
            self.assertIn(f"needs.{job}.result == 'success'", release)

    def test_release_downloads_artifacts_and_publishes_notes_for_the_app_version(self):
        release = job_block(self.workflow, "release")
        checkout = release.find("actions/checkout@")
        extract_notes = release.find("Gerar notas automáticas da versão")
        download = release.find("actions/download-artifact@")
        publish = release.find("softprops/action-gh-release@")
        cleanup = release.find("gh release delete")
        self.assertGreaterEqual(checkout, 0)
        self.assertGreater(extract_notes, checkout)
        self.assertGreater(download, extract_notes)
        self.assertGreater(publish, download)
        self.assertGreater(cleanup, publish)
        self.assertIn("body_path: release-notes.md", release)
        self.assertIn(
            "softprops/action-gh-release@8a0cd651e5b2365bd640854a3fa5dfc70e4875f3 # v3.0.4",
            release,
        )
        self.assertIn("releases/generate-notes", release)
        self.assertIn("format('CineHub {0} Beta (build {1})'", release)
        self.assertIn(
            "prerelease: ${{ github.event_name == 'push' || (github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main') }}",
            release,
        )
        self.assertIn("format('beta-build-{0}', github.run_number)", release)
        self.assertIn("format('build-{0}', github.run_number)", release)
        self.assertIn("python3 .github/scripts/prune_release_tags.py", release)
        self.assertIn(
            "steps.stable-gate.outputs.should_publish == 'true' && !(github.event_name == 'push' && github.ref == 'refs/heads/feat/windows-auto-updater'",
            release,
        )
        self.assertNotIn("--cleanup-tag", release)
        self.assertIn("isPrerelease == false", self.workflow)
        cleanup_script = (
            ROOT / ".github" / "scripts" / "prune_release_tags.py"
        ).read_text(encoding="utf-8")
        self.assertIn('prefix = "build-"', cleanup_script)
        self.assertIn('prefix = "beta-build-"', cleanup_script)
        self.assertIn("return tags[keep:]", cleanup_script)
        self.assertIn("fail_on_unmatched_files: false", release)

    def test_release_notes_extractor_selects_one_version_and_fails_when_missing(self):
        script = ROOT / ".github" / "scripts" / "extract-release-notes.py"
        changelog_text = "\n".join(
            [
                "# Histórico de versões",
                "",
                "## 0.2.2",
                "Correção para a versão atual.",
                "",
                "## 0.2.1",
                "Notas antigas.",
                "",
            ]
        )
        with tempfile.TemporaryDirectory() as temporary_directory:
            directory = pathlib.Path(temporary_directory)
            changelog = directory / "CHANGELOG.md"
            output = directory / "release-notes.md"
            changelog.write_text(changelog_text, encoding="utf-8")
            result = subprocess.run(
                [
                    "python3",
                    str(script),
                    "--changelog",
                    str(changelog),
                    "--version",
                    "0.2.2",
                    "--output",
                    str(output),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            extracted = output.read_text(encoding="utf-8")
            self.assertEqual(extracted, "Correção para a versão atual.\n")
            self.assertNotIn("Notas antigas", extracted)

            missing = subprocess.run(
                [
                    "python3",
                    str(script),
                    "--changelog",
                    str(changelog),
                    "--version",
                    "9.9.9",
                    "--output",
                    str(output),
                ],
                capture_output=True,
                text=True,
                check=False,
            )
            self.assertNotEqual(missing.returncode, 0)
            self.assertIn("deve conter exatamente uma seção", missing.stderr)

    def test_android_and_emulator_critical_scripts_fail_fast(self):
        android = job_block(self.workflow, "android")
        android_tests = job_block(self.workflow, "android-tests")
        mobile = (ROOT / "tests/android/run-mobile-emulator.sh").read_text(
            encoding="utf-8"
        )
        google_tv_script = (
            ROOT / "tests" / "android" / "run-google-tv-emulator.sh"
        ).read_text(encoding="utf-8")
        for marker in (
            "      - name: Verificar geração dos APKs",
            "      - name: Assinar APK",
            "      - name: Verificar APK Google TV ARM64",
        ):
            with self.subTest(step=marker):
                self.assertIn(marker, android)
        for marker in (
            "      - name: Habilitar aceleração KVM no Ubuntu",
            "      - name: Executar testes instrumentados",
        ):
            with self.subTest(step=marker):
                self.assertIn(marker, android_tests)
        self.assertIn("set -euo pipefail", google_tv_script)
        self.assertGreaterEqual(
            android.count("set -euo pipefail")
            + android_tests.count("set -euo pipefail")
            + google_tv_script.count("set -euo pipefail"),
            4,
        )
        self.assertNotIn("system-images/android-35/google_apis/x86_64", android)
        self.assertIn('AVD_NAME="${CINEHUB_AVD_NAME:-cinehub_mobile_api35}"', mobile)
        self.assertIn("system-images/android-35/google_apis/x86_64", mobile)
        self.assertIn('MOBILE_SERIAL="${ANDROID_SERIAL:-}"', mobile)
        self.assertIn(
            "-Pandroid.testInstrumentationRunnerArguments.notClass="
            "com.cinehub.exoplayer.PlayerTouchGesturesInstrumentedTest",
            mobile,
        )
        self.assertIn(
            "excluded_from_Marco_1_not_counted_as_passed",
            mobile,
        )
        self.assertIn(
            "cargo tauri android build --debug --target x86_64 --apk --split-per-abi --ci",
            mobile,
        )
        self.assertNotIn(
            "./gradlew --no-configuration-cache :app:assembleX86_64Debug", mobile
        )
        self.assertIn("DEBUG_PROFILE_APK", mobile)
        self.assertIn('grep -Fq "DEBUGGABLE" <<<"$release_flags"', mobile)
        self.assertIn('grep -Fq "DEBUGGABLE" <<<"$profile_flags"', mobile)
        self.assertIn("restore_production_app()", mobile)
        self.assertIn("profile_variant=x86_64Debug", mobile)
        self.assertIn("production_variant=app-x86_64-release.apk", mobile)
        self.assertNotIn('if [ "$SYSTEM_DEBUGGABLE" != "1" ]', mobile)
        for lifecycle_trigger in (
            "wm density 520",
            "settings put system font_scale 1.3",
            "com.android.internal.systemui.navbar.gestural",
            "com.android.internal.systemui.navbar.threebutton",
            "stage=runtime_webview_cleanup source=activity_pre_destroyed "
            "destroyed=[1-9][0-9]*",
            "activity_changed=true webview_changed=true",
            "wm_relaunch_resume_activity",
            "com.cinehub.app/.MainActivity",
            "check_app_alive() {",
            "bring_tauri_host_to_foreground() {",
            "CineHubComposeShellActivity",
            "am dumpheap -g com.cinehub.app",
            "getprop ro.debuggable",
            "switch_navigation_overlay() {",
            'grep -Fq "[x] $target_overlay"',
            "baseline_activities",
            "final_activities",
            "baseline_webviews",
            "final_webviews",
        ):
            with self.subTest(lifecycle_trigger=lifecycle_trigger):
                self.assertIn(lifecycle_trigger, mobile)
        self.assertEqual(mobile.count("check_app_alive() {"), 1)
        self.assertLess(
            mobile.index("check_app_alive() {"),
            mobile.index('check_app_alive "após recriação Tauri por'),
            "A função de health-check deve ser definida antes da primeira chamada.",
        )
        self.assertIn(
            'bring_tauri_host_to_foreground "$stage"',
            mobile,
            "Cada mudança de configuração precisa ocorrer com MainActivity no foreground.",
        )
        self.assertIn("runtime_tauri_relaunch_count()", mobile)
        self.assertIn("previous_relaunches", mobile)
        self.assertIn("original_process_pid=%s", mobile)

        tauri_lifecycle_patch = (
            ROOT / ".github" / "scripts" / "patch-tauri-android-lifecycle.py"
        ).read_text(encoding="utf-8")
        self.assertIn(
            "Corrigir ownership e rebind do lifecycle Android Tauri",
            android,
        )
        self.assertIn(
            "python3 .github/scripts/patch-tauri-android-lifecycle.py",
            android,
        )
        self.assertLess(
            android.index("Preparar dependências de teste do Tauri Android"),
            android.index("Corrigir ownership e rebind do lifecycle Android Tauri"),
            "O código-fonte Tauri precisa estar em cache antes de aplicar o patch.",
        )
        for marker in (
            'SUPPORTED_TAURI_VERSION = "2.12.5"',
            "PluginManager.onWebViewDestroyed",
            "loadedWebViewReference",
            "resumedActivityReference",
            "onWebViewReplaced",
            "bindActivity(activity)",
            "activityFromContext(webView.context)",
            "updateActivityFromWebView(webView)",
        ):
            with self.subTest(tauri_patch=marker):
                self.assertIn(marker, tauri_lifecycle_patch)

    def test_windows_composition_host_selection_cleanup_and_fallback(self):
        wry = (ROOT / "src-tauri/vendor/wry/src/webview2/mod.rs").read_text(
            encoding="utf-8"
        )
        composition = (
            ROOT / "src-tauri/vendor/wry/src/webview2/composition.rs"
        ).read_text(encoding="utf-8")
        self.assertIn("CINEHUB_WEBVIEW2_COMPOSITION_POC", wry)
        self.assertIn(
            "style: CS_HREDRAW | CS_VREDRAW | CS_DBLCLKS,",
            wry,
            "O host WRY_WEBVIEW precisa habilitar WM_*DBLCLK para encaminhar duplo clique",
        )
        self.assertIn("Some(host) => host.controller.clone()", wry)
        self.assertIn("None => Self::create_controller(", wry)
        self.assertIn("host.shutdown();", wry)
        self.assertIn("CreateCoreWebView2CompositionController", composition)
        self.assertIn(
            "CreateCoreWebView2CompositionControllerCompletedHandler", composition
        )
        self.assertIn(
            "let result: webview2_com::Result<ICoreWebView2CompositionController>",
            composition,
        )
        self.assertIn(
            "DCompositionCreateDevice2::<_, IDCompositionDesktopDevice>", composition
        )
        self.assertIn(
            "let composition_controller = webview2_com::wait_with_pump(rx)??;",
            composition,
        )
        self.assertIn("SetRootVisualTarget", composition)
        self.assertIn("SetWindowSubclass", composition)
        registration = composition.split(
            "if let Err(error) = register_composition_surface(parent, &surface)", 1
        )
        self.assertEqual(
            len(registration), 2, "Falha de registro precisa de rollback explícito"
        )
        registration_cleanup = registration[1].split(
            "let mut input_state = Box::new", 1
        )[0]
        for cleanup in (
            "remove_CursorChanged(cursor_changed_token)",
            "SetRootVisualTarget(None::<&IUnknown>)",
            "device.Commit()",
        ):
            with self.subTest(registration_cleanup=cleanup):
                self.assertIn(cleanup, registration_cleanup)
        self.assertLess(
            composition.index("register_composition_surface(parent, &surface)"),
            composition.index("let mut input_state = Box::new"),
            "A superfície deve ser registrada antes de publicar o estado do callback",
        )
        self.assertIn(
            "let input_state_ptr = (&mut *input_state) as *mut CompositionInputState;",
            composition,
        )
        self.assertIn("let input_state = Box::into_raw(input_state);", composition)
        self.assertIn("unregister_composition_surface(parent.0 as isize);", composition)
        self.assertIn(
            "Shell::{DefSubclassProc, RemoveWindowSubclass, SetWindowSubclass}",
            composition,
        )
        self.assertIn("KeyboardAndMouse::{", composition)
        self.assertIn("Pointer::{", composition)
        self.assertIn(
            '"Win32_UI_Input_Pointer"',
            (ROOT / "src-tauri/vendor/wry/Cargo.toml").read_text(encoding="utf-8"),
        )
        self.assertIn(
            "GetPointerDeviceRects, GetPointerInfo, GetPointerPenInfo, GetPointerTouchInfo",
            composition,
        )
        self.assertIn("POINTER_INFO, POINTER_PEN_INFO, POINTER_TOUCH_INFO", composition)
        self.assertIn(
            "WM_POINTERDOWN | WM_POINTERUPDATE | WM_POINTERUP | WM_POINTERENTER | WM_POINTERLEAVE",
            composition,
        )
        self.assertIn("SendPointerInput(event_kind, &pointer_info)", composition)
        self.assertIn("SetPointerKind(native_info.pointerType.0 as u32)", composition)
        self.assertIn("SetTouchContact(contact)", composition)
        self.assertIn("SetTouchContactRaw(contact_raw)", composition)
        self.assertIn("SetPenPressure(pen_info.pressure)", composition)
        self.assertIn("himetric_client_origin", composition)
        self.assertIn("to_client_himetric_rect", composition)
        self.assertIn("SetPointerDeviceRect(pointer_device_rect_client)", composition)
        self.assertIn("screen_rect_to_client", composition)
        self.assertIn(
            "native_info.pointerType != PT_TOUCH && native_info.pointerType != PT_PEN",
            composition,
        )
        self.assertIn(
            "GetCapture, ReleaseCapture, SetCapture, TrackMouseEvent", composition
        )
        self.assertIn("Gdi::{ClientToScreen, ScreenToClient}", composition)
        self.assertIn("SetCursor(Some(cursor))", composition)
        self.assertIn(
            "WM_SETCURSOR if (lparam.0 as u16) == HTCLIENT as u16", composition
        )
        self.assertIn("state.composition_controller.Cursor(&mut cursor)", composition)
        self.assertIn("return windows::Win32::Foundation::LRESULT(1);", composition)
        self.assertIn("SetWindowSubclass(", composition)
        self.assertIn(".as_bool()", composition)
        self.assertIn("const WM_MOUSELEAVE: u32 = 0x02A3;", composition)
        self.assertNotIn(
            "WM_MOUSELEAVE,",
            composition.split("WindowsAndMessaging::{", 1)[1].split("}", 1)[0],
        )
        self.assertIn('Error::new(E_FAIL, "SetWindowSubclass failed")', composition)
        self.assertNotIn("Error::from_win32()", composition)
        self.assertIn(
            "composition_controller: ICoreWebView2CompositionController", composition
        )
        self.assertIn("controller: ICoreWebView2Controller", composition)
        self.assertIn(".composition_controller\n        .SendMouseInput(", composition)
        self.assertNotIn(
            "state\n        .controller\n        .SendMouseInput(", composition
        )
        self.assertIn("SendMouseInput", composition)
        for message in (
            "WM_MOUSEMOVE",
            "WM_MOUSELEAVE",
            "WM_LBUTTONDOWN",
            "WM_LBUTTONUP",
            "WM_RBUTTONDOWN",
            "WM_RBUTTONUP",
            "WM_MBUTTONDOWN",
            "WM_MBUTTONUP",
            "WM_XBUTTONDOWN",
            "WM_XBUTTONUP",
            "WM_MOUSEWHEEL",
            "WM_MOUSEHWHEEL",
        ):
            with self.subTest(message=message):
                self.assertIn(message, composition)
        self.assertIn("CursorChangedEventHandler", composition)
        self.assertIn("add_CursorChanged", composition)
        self.assertIn(
            "MoveFocus(COREWEBVIEW2_MOVE_FOCUS_REASON_PROGRAMMATIC)", composition
        )
        self.assertIn("controller.SetBounds(bounds)", composition)
        self.assertIn("TrackMouseEvent", composition)
        self.assertIn("SetCapture(hwnd)", composition)
        self.assertIn("ReleaseCapture()", composition)
        self.assertIn("remove_CursorChanged", composition)
        self.assertIn("RemoveWindowSubclass", composition)

        d3d11 = (ROOT / "src-tauri/src/player/d3d11.rs").read_text(encoding="utf-8")
        self.assertEqual(d3d11.count("pub(super) fn abi_layout_is_valid"), 1)
        self.assertIn('MPV_RENDER_API_TYPE_D3D11 == b"d3d11\\0"', d3d11)
        self.assertIn("ID3D11Device, ID3D11Texture2D", d3d11)
        self.assertIn("MPV_RENDER_PARAM_D3D11_INIT_PARAMS: u32 = 21", d3d11)
        self.assertIn("MPV_RENDER_PARAM_D3D11_FBO: u32 = 22", d3d11)
        self.assertIn("mpv_render_context_create", d3d11)
        self.assertIn("mpv_render_context_update", d3d11)
        self.assertIn("mpv_render_context_render", d3d11)
        self.assertIn("mpv_render_context_report_swap", d3d11)
        self.assertIn("mpv_render_context_set_update_callback", d3d11)
        self.assertIn("notify_render_update", d3d11)
        self.assertIn("frame_pending.swap(false", d3d11)
        self.assertIn("mpv_render_context_free", d3d11)
        self.assertIn("GetDeviceRemovedReason", d3d11)
        self.assertIn("is_device_loss_hresult", d3d11)
        self.assertIn("DeviceLost {", d3d11)
        self.assertIn("recreate_host_device", d3d11)
        self.assertIn("texture.as_raw()", d3d11)
        self.assertIn("abi_layout_is_valid", d3d11)
        for feature in (
            "Win32_Graphics_Direct3D",
            "Win32_Graphics_Direct3D11",
            "Win32_Graphics_Dxgi",
            "Win32_Graphics_Dxgi_Common",
        ):
            with self.subTest(windows_feature=feature):
                self.assertIn(
                    f'"{feature}"',
                    (ROOT / "src-tauri/Cargo.toml").read_text(encoding="utf-8"),
                )

        for required in (
            "create_smoke_swap_chain",
            "D3D_DRIVER_TYPE_HARDWARE",
            "D3D_DRIVER_TYPE_WARP",
            "CreateSwapChainForComposition(",
            "DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL",
            "DXGI_ALPHA_MODE_PREMULTIPLIED",
            "DXGI_FORMAT_B8G8R8A8_UNORM",
            "render_to_smoke_swap_chain",
            "swap_chain.Present(0",
            "present_result.0 < 0",
            "DXGI Present falhou no smoke test (HRESULT 0x{:08X})",
        ):
            with self.subTest(d3d11_runtime=required):
                self.assertIn(required, d3d11)
        smoke_imports = d3d11.split("pub(super) fn create_smoke_swap_chain", 1)[
            1
        ].split("let flags", 1)[0]
        for imported in (
            "DXGI_ALPHA_MODE_PREMULTIPLIED",
            "DXGI_FORMAT_B8G8R8A8_UNORM",
            "DXGI_SAMPLE_DESC",
        ):
            with self.subTest(smoke_import=imported):
                self.assertEqual(
                    smoke_imports.count(imported),
                    1,
                    f"Import DXGI duplicado no smoke test: {imported}",
                )

        self.assertIn(
            "let _ = unsafe { multithread.SetMultithreadProtected(true) };", d3d11
        )
        self.assertIn("let _ = multithread.SetMultithreadProtected(true);", composition)

        for required in (
            "D3D11CreateDevice",
            "D3D11_CREATE_DEVICE_BGRA_SUPPORT",
            "D3D11_CREATE_DEVICE_PREVENT_INTERNAL_THREADING_OPTIMIZATIONS",
            "ID3D11Multithread",
            "SetMultithreadProtected(true)",
            "CreateSwapChainForComposition",
            "DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL",
            "DXGI_SCALING_STRETCH",
            "DXGI_ALPHA_MODE_PREMULTIPLIED",
            "DXGI_FORMAT_B8G8R8A8_UNORM",
            "Flags: 0,",
            "cinehub_wry_composition_get_device",
            "cinehub_wry_composition_get_backbuffer",
            "cinehub_wry_composition_present",
            "cinehub_wry_composition_set_video_rect",
            "root_visual.AddVisual(&video_visual_base, false",
            "root_visual.AddVisual(&webview_visual_base, true",
            "SetRootVisualTarget(&webview_visual_base",
            "WM_CINEHUB_SET_VIDEO_RECT",
            "WM_CINEHUB_RECOVER_DEVICE",
            "last_backbuffer_error",
            "cinehub_wry_composition_get_backbuffer_error",
            "cinehub_wry_composition_recreate_device",
            "fn recreate_device(",
            "dcomp_target.take()",
            "SetRoot(None::<&IDCompositionVisual>)",
            "SetRootVisualTarget(None::<&IUnknown>)",
            "state.video_rect",
            "ResizeBuffers(",
        ):
            with self.subTest(required=required):
                self.assertIn(required, composition)

        self.assertIn("SetDefaultBackgroundColor(COREWEBVIEW2_COLOR", composition)
        self.assertIn("A: 0", composition)

        wry_mod = (ROOT / "src-tauri/vendor/wry/src/webview2/mod.rs").read_text(
            encoding="utf-8"
        )
        self.assertIn("CompositionHost::new(parent, hwnd, &env)", wry_mod)
        self.assertIn(
            '"Win32_Graphics_Dxgi"',
            (ROOT / "src-tauri/vendor/wry/Cargo.toml").read_text(encoding="utf-8"),
        )
        self.assertIn(
            '"Win32_Graphics_Direct3D"',
            (ROOT / "src-tauri/vendor/wry/Cargo.toml").read_text(encoding="utf-8"),
        )
        for required in (
            "cinehub_wry_composition_get_device",
            "cinehub_wry_composition_get_backbuffer",
            "cinehub_wry_composition_present",
            "ID3D11Device::from_raw",
            "ID3D11Texture2D::from_raw",
            "context.render(&texture)",
        ):
            with self.subTest(required=required):
                self.assertIn(required, d3d11)

        main_rs = (ROOT / "src-tauri/src/main.rs").read_text(encoding="utf-8")
        composition_enable = main_rs.index(
            'std::env::set_var("CINEHUB_WEBVIEW2_COMPOSITION_POC", "1")'
        )
        app_start = main_rs.index("cinehub_lib::run();")
        self.assertLess(
            composition_enable,
            app_start,
            "O modo WebView2 Composition precisa ser ativado antes de Tauri criar o WebView",
        )
        self.assertIn('#[cfg(all(windows, feature = "mpv"))]', main_rs)
        self.assertIn(
            'std::env::var_os("CINEHUB_DISABLE_WEBVIEW2_COMPOSITION")', main_rs
        )
        self.assertIn(
            'std::env::remove_var("CINEHUB_WEBVIEW2_COMPOSITION_POC")', main_rs
        )

        player = (ROOT / "src-tauri/src/player.rs").read_text(encoding="utf-8")
        self.assertIn("pub fn player_composition_enabled() -> bool", player)
        self.assertIn(
            "player::player_composition_enabled",
            (ROOT / "src-tauri/src/lib.rs").read_text(encoding="utf-8"),
        )
        self.assertIn(
            'init.set_option("vo", if composition_mode { "libmpv" } else { "gpu" })?',
            player,
        )
        self.assertIn(
            "super::mpv_d3d11::D3d11RenderContext::new(&mpv, &device)", player
        )
        self.assertIn("super::mpv_d3d11::render_to_host(parent, renderer)", player)
        self.assertIn("device_recovery_attempts == 0", player)
        self.assertIn("super::mpv_d3d11::recreate_host_device(parent)", player)
        self.assertIn("drop(render_context.take())", player)
        self.assertIn('init.set_option("vo", "libmpv")?', player)
        self.assertIn(
            'command("loadfile", &[frame_path_string.as_str(), "replace"])', player
        )
        self.assertIn(".render_to_smoke_swap_chain(&swap_chain)", player)
        self.assertIn("rendered_frame", player)
        self.assertEqual(
            job_block(self.workflow, "desktop").count(
                "cargo test --release --features mpv --all-targets --locked"
            ),
            1,
            "O teste de integração D3D11 deve executar uma única vez no build Windows",
        )
        self.assertIn("COMPOSITION_CLOSE_REQUESTED", player)
        self.assertIn("mpv_d3d11::set_video_rect(parent, x, y, width, height)", player)

        app_js = (ROOT / "web/app.js").read_text(encoding="utf-8")
        self.assertIn("call('player_composition_enabled')", app_js)
        self.assertIn("native-composition-mode", app_js)
        css = (ROOT / "web/style.css").read_text(encoding="utf-8")
        self.assertRegex(
            css,
            r"body\.native-composition-mode\s*\{\s*background:\s*transparent\s*!important;\s*\}",
        )
        self.assertIn("body.native-composition-mode #player .video-js", css)

    def test_optional_ffmpeg_asset_is_hash_verified_and_tampering_fails_the_android_job(
        self,
    ):
        android = job_block(self.workflow, "android")
        ffmpeg = android.split("      - name: Extensão FFmpeg do Media3", 1)[1].split(
            "      - uses: dtolnay/rust-toolchain@", 1
        )[0]
        approved_release = re.search(
            r"(?m)^          FFMPEG_RELEASE_TAG='([^']+)'$", ffmpeg
        )
        self.assertIsNotNone(
            approved_release,
            "O build Android precisa declarar o release FFmpeg aprovado",
        )
        self.assertEqual(approved_release.group(1), "ffmpeg-ext-1.4.1")
        self.assertIn('gh release download "$FFMPEG_RELEASE_TAG"', ffmpeg)
        self.assertIn(
            "8d7cc27e1fbae9673437909032d955cb16fd8993bc9b9e52b54a2ec34900b4cf", ffmpeg
        )
        self.assertIn("sha256sum --check --status", ffmpeg)
        self.assertIn('rm -f "$AAR"', ffmpeg)
        self.assertIn("::error::SHA-256 do AAR FFmpeg", ffmpeg)
        self.assertIn("::warning::Extensão FFmpeg aprovada ausente no PR", ffmpeg)
        self.assertNotIn("continue-on-error: true", ffmpeg)

        extension_workflow = (
            ROOT / ".github/workflows/ffmpeg-extension.yml"
        ).read_text(encoding="utf-8")
        candidate_release = re.search(
            r'(?m)^  RELEASE_TAG: "([^"]+)"$', extension_workflow
        )
        self.assertIsNotNone(
            candidate_release, "O workflow de extensão precisa declarar a tag candidata"
        )
        self.assertEqual(candidate_release.group(1), "ffmpeg-ext-1.4.1-r2")
        self.assertNotEqual(
            candidate_release.group(1),
            approved_release.group(1),
            "Um AAR candidato não pode ser consumido pelo Android antes da validação e promoção do SHA-256",
        )
        self.assertIn(
            "só então atualize FFMPEG_RELEASE_TAG e EXPECTED_SHA256", extension_workflow
        )

    def test_windows_mpv_archive_is_hash_verified_and_cache_key_includes_digest(self):
        desktop = job_block(self.workflow, "desktop")
        expected_sha256 = (
            "7c147cb7ceaba717414e782ef4398de728f679db6e86daaa8aeb175670cb7994"
        )
        self.assertIn(expected_sha256, desktop)
        self.assertIn("Get-FileHash -Path $archive -Algorithm SHA256", desktop)
        self.assertIn(
            "libmpv-dev-x86_64-20261108-git-55d3feb45c-sha256-7c147cb7ceab", desktop
        )

    def test_manual_libmpv_preparation_uses_the_same_pinned_checksum(self):
        script = (ROOT / ".github/scripts/prepare-libmpv.ps1").read_text(
            encoding="utf-8"
        )
        self.assertIn(
            "7c147cb7ceaba717414e782ef4398de728f679db6e86daaa8aeb175670cb7994", script
        )
        self.assertIn("Get-FileHash -Path $archivePath -Algorithm SHA256", script)
        self.assertIn(
            "https://sourceforge.net/projects/mpv-player-windows/files/libmpv/", script
        )
        self.assertNotIn("releases?per_page=10", script)

    def test_ffmpeg_extension_workflow_pins_source_commits_and_never_overwrites_release_assets(
        self,
    ):
        workflow = (ROOT / ".github/workflows/ffmpeg-extension.yml").read_text(
            encoding="utf-8"
        )
        self.assertIn(
            'MEDIA3_COMMIT: "c35a9d62baec57118ea898e271ac66819399649b"', workflow
        )
        self.assertIn(
            'FFMPEG_COMMIT: "573f2b81ebd97da81def2ba762e81b0328547004"', workflow
        )
        self.assertIn(
            'git -C "$RUNNER_TEMP/ffmpeg" fetch --depth 1 origin "$FFMPEG_COMMIT"',
            workflow,
        )
        self.assertIn('sha256sum "$AAR"', workflow)
        self.assertNotIn("--clobber", workflow)

    def test_workflow_yaml_parses_and_has_no_duplicate_mapping_keys(self):
        # Psych faz parte do Ruby disponível nos runners Ubuntu do GitHub Actions.
        # A inspeção da AST evita o problema do YAML 1.1 converter a chave "on" em booleano.
        ruby_check = r"""
require "psych"
def inspect_node(node, path = "$")
  return unless node
  if node.is_a?(Psych::Nodes::Mapping)
    seen = {}
    node.children.each_slice(2) do |key, value|
      if key.is_a?(Psych::Nodes::Scalar)
        name = key.value
        abort "Chave YAML duplicada em #{path}: #{name}" if seen.key?(name)
        seen[name] = true
      end
      inspect_node(value, "#{path}.#{key.respond_to?(:value) ? key.value : "?"}")
    end
  elsif node.respond_to?(:children)
    Array(node.children).each_with_index { |child, index| inspect_node(child, "#{path}[#{index}]") }
  end
end
ARGV.each do |path|
  root = Psych.parse_file(path).root
  abort "#{path} está vazio" unless root
  inspect_node(root, path)
end
"""
        result = subprocess.run(
            [
                "ruby",
                "-e",
                ruby_check,
                str(WORKFLOW),
                str(ROOT / ".github" / "workflows" / "beta-after-merge.yml"),
            ],
            capture_output=True,
            text=True,
            check=False,
        )
        self.assertEqual(
            result.returncode,
            0,
            f"YAML inválido ou com chaves duplicadas:\n{result.stderr}",
        )

    def test_job_dependencies_reference_existing_jobs_and_form_acyclic_graph(self):
        declared = set(re.findall(r"(?m)^  ([a-zA-Z0-9_-]+):\\s*$", self.workflow))
        dependencies = {}
        for name in declared:
            block = job_block(self.workflow, name)
            match = re.search(
                r"(?m)^    needs:\\s*(?:\\[([^\\]]*)\\]|([a-zA-Z0-9_-]+))", block
            )
            values = []
            if match:
                raw = match.group(1) if match.group(1) is not None else match.group(2)
                values = re.findall(r"[a-zA-Z0-9_-]+", raw)
            missing = set(values) - declared
            self.assertFalse(
                missing, f"Job {name} depende de jobs inexistentes: {sorted(missing)}"
            )
            dependencies[name] = values

        visiting = set()
        visited = set()

        def visit(name):
            self.assertNotIn(
                name, visiting, f"Ciclo de dependências envolvendo o job {name}"
            )
            if name in visited:
                return
            visiting.add(name)
            for dependency in dependencies[name]:
                visit(dependency)
            visiting.remove(name)
            visited.add(name)

        for name in declared:
            visit(name)

    def test_step_ids_are_unique_and_every_steps_reference_exists(self):
        for name in re.findall(r"(?m)^  ([a-zA-Z0-9_-]+):\\s*$", self.workflow):
            block = job_block(self.workflow, name)
            ids = re.findall(r"(?m)^        id: ([a-zA-Z0-9_-]+)\\s*$", block)
            self.assertEqual(
                len(ids), len(set(ids)), f"IDs de steps duplicados no job {name}"
            )
            referenced = set(re.findall(r"steps\\.([a-zA-Z0-9_-]+)\\.", block))
            missing = referenced - set(ids)
            self.assertFalse(
                missing,
                f"Job {name} referencia outputs de steps sem ID: {sorted(missing)}",
            )

    def test_github_expression_delimiters_are_balanced(self):
        # Evita expressões truncadas que podem passar por verificações de substring.
        self.assertEqual(
            self.workflow.count("${{"),
            self.workflow.count("}}"),
            "Há expressão GitHub Actions sem delimitador de abertura/fechamento correspondente",
        )

    def test_each_job_has_steps_and_each_step_has_one_execution_or_action(self):
        for name in re.findall(r"(?m)^  ([a-zA-Z0-9_-]+):\\s*$", self.workflow):
            block = job_block(self.workflow, name)
            self.assertRegex(
                block, r"(?m)^    steps:\\s*$", f"Job {name} não declara steps"
            )
            steps = re.findall(r"(?m)^      - (?:name:|uses:)", block)
            self.assertTrue(steps, f"Job {name} não contém etapas executáveis")
            self.assertEqual(
                len(steps),
                block.count("\\n      - "),
                f"Há etapa sem name/uses no job {name}",
            )

    def test_vendored_wry_webview2_source_is_complete_and_keeps_windows_version_use(
        self,
    ):
        wry_root = ROOT / "src-tauri/vendor/wry"
        webview2 = (wry_root / "src/webview2/mod.rs").read_text(encoding="utf-8")
        manifest = (wry_root / "Cargo.toml").read_text(encoding="utf-8")
        self.assertGreater(
            len(webview2.splitlines()),
            1900,
            "O módulo WebView2 do Wry parece truncado",
        )
        self.assertIn("fn is_windows_7()", webview2)
        self.assertIn("windows_version::OsVersion::current()", webview2)
        self.assertIn('windows-version = "0.1"', manifest)
        self.assertTrue(webview2.rstrip().endswith("}"))

    def test_desktop_updater_homologation_is_marker_gated_and_keeps_stable_separate(
        self,
    ):
        self.assertIn("branches: [main, feat/windows-auto-updater]", self.workflow)
        self.assertIn("IS_UPDATER_HOMOLOGATION", self.workflow)
        self.assertIn(
            "contains(github.event.head_commit.message, '[updater-homologation]')",
            self.workflow,
        )
        self.assertIn(
            "releases/download/updater-homologation/latest.json",
            self.workflow,
        )
        desktop = job_block(self.workflow, "desktop")
        self.assertIn("secrets.TAURI_SIGNING_PRIVATE_KEY || ''", desktop)
        build_steps = desktop.split("      - name: Gerar pacotes (macOS/Linux)", 1)[1]
        self.assertNotIn(
            "TAURI_SIGNING_PRIVATE_KEY: ${{ secrets.TAURI_SIGNING_PRIVATE_KEY }}",
            build_steps,
        )
        self.assertIn("secrets.TAURI_SIGNING_PRIVATE_KEY_PASSWORD || ''", build_steps)
        for job in ("test", "lint", "web-smoke", "desktop", "android"):
            with self.subTest(job=job):
                self.assertIn(
                    "needs.prepare-release.outputs.should_release == 'true'",
                    job_block(self.workflow, job),
                )
        release = job_block(self.workflow, "release")
        self.assertIn("'updater-homologation'", release)
        self.assertIn("overwrite_files: true", release)
        self.assertIn(
            "make_latest: ${{ github.event_name == 'schedule' || github.event_name == 'repository_dispatch' }}",
            release,
        )
        self.assertIn(
            "github.event_name == 'workflow_dispatch' && inputs.publish_beta && github.ref == 'refs/heads/main'",
            release,
        )
        manifest = (ROOT / ".github/scripts/generate-updater-manifest.py").read_text(
            encoding="utf-8"
        )
        self.assertIn('"minisign"', manifest)
        self.assertIn("Assinatura minisign inválida", manifest)
        self.assertIn("signature from tauri secret key", manifest)

    def test_desktop_updater_exposes_independent_stable_and_beta_manifests(self):
        release = job_block(self.workflow, "release")
        self.assertIn("format('beta-build-{0}', github.run_number)", release)
        self.assertIn("Atualizar manifesto do canal Beta", release)
        self.assertIn("gh release upload beta latest.json", release)
        self.assertIn(
            "releases/download/beta/latest.json",
            (ROOT / "src-tauri/src/updater_commands.rs").read_text(encoding="utf-8"),
        )
        updater = (ROOT / "web/app.js").read_text(encoding="utf-8")
        self.assertIn("desktop-update-channel", updater)
        self.assertIn("DESKTOP_UPDATE_CHANNEL_KEY", updater)
        self.assertIn("check_desktop_update', { channel }", updater)

    def test_updater_manifest_uses_native_tauri_targets_and_only_auto_update_packages(
        self,
    ):
        updater_target = UPDATER_MANIFEST.updater_target
        self.assertEqual(updater_target("CineHub-setup.exe"), "windows-x86_64")
        self.assertEqual(updater_target("CineHub_aarch64.app.tar.gz"), "darwin-aarch64")
        self.assertEqual(updater_target("CineHub_amd64.AppImage"), "linux-x86_64")
        self.assertIsNone(updater_target("CineHub.msi"))
        self.assertIsNone(updater_target("CineHub.deb"))
        self.assertIsNone(updater_target("CineHub.dmg"))

        with tempfile.TemporaryDirectory() as directory:
            artifact_root = pathlib.Path(directory)
            payloads = (
                "CineHub-setup.exe",
                "CineHub_aarch64.app.tar.gz",
                "CineHub_amd64.AppImage",
                "CineHub.msi",
                "CineHub.deb",
            )
            for filename in payloads:
                payload = artifact_root / filename
                payload.write_bytes(b"test-payload")
                payload.with_name(filename + ".sig").write_text(
                    "dW50cnVzdGVkIGNvbW1lbnQ6IHNpZ25hdHVyZSBmcm9tIHRhdXJpIHNlY3JldCBrZXkKUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUg==",
                    encoding="utf-8",
                )

            generated = UPDATER_MANIFEST.build_manifest(
                artifact_root=artifact_root,
                version="0.2.5",
                repository="doidera148-prog/CineHub",
                release_tag="updater-homologation",
                notes="Homologação",
            )

        self.assertEqual(
            set(generated["platforms"]),
            {"windows-x86_64"},
        )
        self.assertTrue(
            all(
                "/releases/download/updater-homologation/" in platform["url"]
                for platform in generated["platforms"].values()
            )
        )

    def test_updater_homologation_builds_and_publishes_windows_only(self):
        desktop = job_block(self.workflow, "desktop")
        android = job_block(self.workflow, "android")
        release = job_block(self.workflow, "release")
        self.assertIn("fromJSON(github.event_name == 'push'", desktop)
        self.assertIn("'[\"windows-latest\"]'", desktop)
        self.assertIn('\'["ubuntu-24.04", "windows-latest", "macos-latest"]\'', desktop)
        self.assertIn("'[updater-homologation]'", desktop)
        self.assertIn("&& !(github.event_name == 'push'", android)
        self.assertIn("needs.android.result == 'skipped'", release)
        self.assertIn("needs.android.result == 'success'", release)
        self.assertIn("runs-on: ubuntu-latest", android)

    def test_updater_manifest_rejects_duplicate_auto_update_targets(self):
        with tempfile.TemporaryDirectory() as directory:
            artifact_root = pathlib.Path(directory)
            for filename in ("CineHub-setup.exe", "CineHub-setup-duplicate.exe"):
                payload = artifact_root / filename
                payload.write_bytes(b"test-payload")
                payload.with_name(filename + ".sig").write_text(
                    "dW50cnVzdGVkIGNvbW1lbnQ6IHNpZ25hdHVyZSBmcm9tIHRhdXJpIHNlY3JldCBrZXkKUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUlJSUg==",
                    encoding="utf-8",
                )

            with self.assertRaisesRegex(ValueError, "Mais de um artefato encontrado"):
                UPDATER_MANIFEST.build_manifest(
                    artifact_root=artifact_root,
                    version="0.2.5",
                    repository="doidera148-prog/CineHub",
                    release_tag="updater-homologation",
                    notes="Homologação",
                )

    def test_updater_manifest_rejects_missing_windows_auto_update_target(self):
        with tempfile.TemporaryDirectory() as directory:
            artifact_root = pathlib.Path(directory)

            with self.assertRaisesRegex(
                ValueError,
                "Artefatos assinados obrigatórios ausentes: windows-x86_64",
            ):
                UPDATER_MANIFEST.build_manifest(
                    artifact_root=artifact_root,
                    version="0.2.5",
                    repository="doidera148-prog/CineHub",
                    release_tag="updater-homologation",
                    notes="Homologação",
                )

    def test_release_bootstraps_pinned_minisign_without_ubuntu_apt_package(self):
        release = job_block(self.workflow, "release")
        marker = "      - name: Instalar minisign para validar criptograficamente os artefatos"
        self.assertEqual(release.count(marker), 1)
        step_lines = release.split(marker, 1)[1].splitlines()
        step = []
        for line in step_lines[1:]:
            if line.startswith("      - "):
                break
            step.append(line)
        step_text = "\n".join(step)
        self.assertIn("jedisct1/minisign/releases/download/", step_text)
        self.assertIn("${version}/minisign-${version}-linux.tar.gz", step_text)
        self.assertIn("sha256sum --check -", step_text)
        self.assertIn(
            "9a599b48ba6eb7b1e80f12f36b94ceca7c00b7a5173c95c3efc88d9822957e73",
            step_text,
        )
        self.assertIn(
            "minisign-linux/x86_64/minisign",
            step_text,
            "A extração deve selecionar explicitamente o binário x86_64 do tarball multi-arquitetura",
        )
        self.assertIn(
            "2c74dffcc1c9a5ee55957c60971998ace2b89f22585631594ec2152c588af8db",
            step_text,
            "O executável extraído precisa ter SHA-256 fixado além do hash do arquivo compactado",
        )
        self.assertIn('"$install_dir/minisign" | sha256sum --check', step_text)
        self.assertIn("printf '%s  %s\\n' \\", step_text)
        self.assertNotIn("printf '%s  %s\\\\n' \\", step_text)
        self.assertNotIn(
            'tar -xzf "$archive" -C "$install_dir" --strip-components=2\\n', step_text
        )
        self.assertNotIn("apt-get install -y minisign", step_text)

    def test_updater_homologation_steps_use_bash_on_windows(self):
        desktop = job_block(self.workflow, "desktop")
        step_names = (
            "Direcionar builds de homologação para manifesto prerelease isolado",
            "Validar chaves de assinatura do atualizador",
        )
        for step_name in step_names:
            with self.subTest(step=step_name):
                marker = f"      - name: {step_name}"
                self.assertEqual(desktop.count(marker), 1)
                step_lines = desktop.split(marker, 1)[1].splitlines()
                step = []
                for line in step_lines[1:]:
                    if line.startswith("      - "):
                        break
                    step.append(line)
                self.assertIn("        shell: bash", step)

    def test_android_workmanager_reflection_classes_are_kept_by_r8(self):
        plugin = ROOT / "src-tauri/plugins/tauri-plugin-android-updater/android"
        gradle = (plugin / "build.gradle.kts").read_text(encoding="utf-8")
        rules = (plugin / "consumer-rules.pro").read_text(encoding="utf-8")

        self.assertIn('consumerProguardFiles("consumer-rules.pro")', gradle)
        self.assertIn(
            "-keep class androidx.work.impl.WorkDatabase_Impl",
            rules,
            "WorkManager's Room database is instantiated reflectively",
        )
        self.assertIn("public <init>();", rules)
        self.assertIn(
            "-keep class com.cinehub.updater.AndroidUpdateNotificationWorker",
            rules,
            "WorkManager persists and reflectively instantiates this Worker",
        )
        self.assertIn(
            "android.content.Context, androidx.work.WorkerParameters",
            rules,
        )

    def test_android_update_channel_switch_is_not_blocked_by_another_channel_check(
        self,
    ):
        app_js = (ROOT / "web/app.js").read_text(encoding="utf-8")
        self.assertIn("let androidUpdateCheckPromiseChannel = '';", app_js)
        self.assertIn("androidUpdateCheckPromiseChannel === channel", app_js)
        self.assertIn("if (androidUpdateCheckPromise === operation)", app_js)
        channel_action = app_js.split("case 'updater_action':", 1)[1].split(
            "case 'telemetry_consent':", 1
        )[0]
        load_settings = re.search(
            r"await\s+loadComposeSettings\s*\(",
            channel_action,
        )
        configure_notifications = re.search(
            r"await\s+call\s*\(\s*['\"]plugin:android-updater\|configureNotifications['\"]",
            channel_action,
        )
        check_update = re.search(
            r"await\s+checkAndroidUpdate\s*\(\s*\{\s*manual:\s*true\s*,\s*channel:\s*value\s*\}\s*\)",
            channel_action,
        )
        self.assertIsNotNone(load_settings)
        self.assertIsNotNone(configure_notifications)
        self.assertIsNotNone(check_update)
        self.assertLess(load_settings.start(), configure_notifications.start())
        self.assertLess(configure_notifications.start(), check_update.start())

    def test_pull_request_template_requires_root_cause_and_same_sha_evidence(self):
        template_path = ROOT / ".github" / "PULL_REQUEST_TEMPLATE.md"
        self.assertTrue(template_path.is_file())
        template = template_path.read_text(encoding="utf-8")

        required_sections = (
            "Problema e diagnóstico",
            "Causa raiz comprovada",
            "Plano e escopo",
            "Implementação e testes",
            "Evidência de CI — SHA exato",
            "HEAD SHA validado",
            "Revisão visual",
            "Todos os artefatos pertencem ao mesmo SHA",
            "Critério de conclusão",
        )
        for section in required_sections:
            with self.subTest(section=section):
                self.assertIn(section, template)


if __name__ == "__main__":
    unittest.main()
