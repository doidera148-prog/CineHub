import pathlib
import re
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github" / "workflows" / "build.yml"


def android_job(workflow):
    match = re.search(
        r"(?ms)^  android:\n(.*?)(?=^  [a-zA-Z0-9_-]+:\n|\Z)",
        workflow,
    )
    if not match:
        raise AssertionError("Job 'android' não encontrado em build.yml")
    return match.group(1)


def android_tests_job(workflow):
    match = re.search(
        r"(?ms)^  android-tests:\n(.*?)(?=^  [a-zA-Z0-9_-]+:\n|\Z)",
        workflow,
    )
    if not match:
        raise AssertionError("Job 'android-tests' não encontrado em build.yml")
    return match.group(1)


class AndroidCiCacheRegressionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        workflow = WORKFLOW.read_text(encoding="utf-8")
        cls.android = android_job(workflow)
        cls.android_tests = android_tests_job(workflow)

    def test_gradle_cache_restore_and_save_use_identical_dependency_keys(self):
        keys = [
            line.strip()
            for line in self.android.splitlines()
            if line.strip().startswith("key: gradle-android-")
        ]
        self.assertEqual(len(keys), 2, "Esperados restore e save do cache Gradle")
        self.assertEqual(
            keys[0],
            keys[1],
            "A chave de restore precisa ser idêntica à chave de save para permitir cache hit exato",
        )

    def test_mobile_system_image_uses_reactivecircus_api35_profile(self):
        mobile_runner = (
            ROOT / "tests" / "android" / "run-mobile-emulator.sh"
        ).read_text(encoding="utf-8")
        mobile_matrix = self.android_tests.split("- id: mobile", 1)[1].split(
            "runs-on:", 1
        )[0]
        sdk = self.android_tests.split("- name: Android SDK e NDK", 1)[1].split(
            "- name: Habilitar aceleração KVM no Ubuntu", 1
        )[0]
        action_step = self.android_tests.split(
            "- name: Executar testes instrumentados", 1
        )[1].split("- uses: actions/upload-artifact", 1)[0]

        self.assertIn("matrix.image_cache_suffix", self.android_tests)
        self.assertIn("android-api35-google-apis-x86_64-v1", mobile_matrix)
        self.assertIn("matrix.system_image_api_level", self.android_tests)
        self.assertIn("matrix.system_image_package", self.android_tests)
        self.assertNotIn("~/.android/avd/", self.android_tests)
        self.assertNotIn("userdata-qemu.img.qcow2", self.android_tests)
        self.assertIn(
            'android --no-metrics --sdk="$ANDROID_HOME" sdk install',
            sdk,
        )
        self.assertIn(
            "uses: reactivecircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d",
            action_step,
        )
        for required in (
            "api-level: ${{ matrix.api_level }}",
            "system-image-api-level: ${{ matrix.system_image_api_level }}",
            "target: ${{ matrix.target }}",
            "arch: x86_64",
            "profile: ${{ matrix.profile }}",
            "avd-name: ${{ matrix.avd_name }}",
            "emulator-port: ${{ matrix.emulator_port }}",
            "emulator-boot-timeout: ${{ matrix.emulator_boot_timeout }}",
            "emulator-options: ${{ matrix.emulator_options }}",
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
            with self.subTest(runtime_validation=required):
                self.assertIn(required, mobile_runner)
        for forbidden in (
            "emulator create --list-profiles",
            'emulator create "$AVD_NAME"',
            "emulator start --cold --headless",
            'emulator stop "$MOBILE_SERIAL"',
            "android --no-metrics --sdk=",
            "sdkmanager",
            "avdmanager",
        ):
            with self.subTest(manual_emulator_lifecycle=forbidden):
                self.assertNotIn(forbidden, mobile_runner)
