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


class AndroidCiCacheRegressionTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.android = android_job(WORKFLOW.read_text(encoding="utf-8"))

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
        sdk = self.android.split("- name: Android SDK e NDK", 1)[1].split(
            "- name: Extensão FFmpeg do Media3", 1
        )[0]
        action_step = self.android.split(
            "- name: Testes instrumentados e gravação em emulador mobile", 1
        )[1].split("- uses: actions/upload-artifact", 1)[0]

        self.assertNotIn(
            "Restaurar cache da imagem Android mobile API 35", self.android
        )
        self.assertNotIn("system-images/android-35/google_apis/x86_64", self.android)
        self.assertIn(
            'android --no-metrics --sdk="$ANDROID_HOME" sdk install',
            sdk,
        )
        self.assertIn(
            "uses: reactivecircus/android-emulator-runner@a421e43855164a8197daf9d8d40fe71c6996bb0d",
            action_step,
        )
        for required in (
            'api-level: "35"',
            'system-image-api-level: "35"',
            "target: google_apis",
            "arch: x86_64",
            "profile: pixel_2",
            "avd-name: cinehub_mobile_api35",
            'ram-size: "1536M"',
            'heap-size: "256M"',
            'emulator-port: "5556"',
            "script: bash tests/android/run-mobile-emulator.sh",
        ):
            with self.subTest(action_input=required):
                self.assertIn(required, action_step)

        for required in (
            'MOBILE_SERIAL="${ANDROID_SERIAL:-}"',
            'AVD_NAME="${CINEHUB_AVD_NAME:-cinehub_mobile_api35}"',
            'AVD_IMAGE_RELATIVE="system-images/android-35/google_apis/x86_64"',
            'if [ "$DEVICE_API_LEVEL" != "35" ]; then',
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


if __name__ == "__main__":
    unittest.main()
