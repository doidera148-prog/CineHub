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

    def test_mobile_system_image_follows_cli_profile_and_is_validated_from_avd(
        self,
    ):
        mobile_runner = (
            ROOT / "tests" / "android" / "run-mobile-emulator.sh"
        ).read_text(encoding="utf-8")
        sdk = self.android.split("- name: Android SDK e NDK", 1)[1].split(
            "- name: Extensão FFmpeg do Media3", 1
        )[0]

        self.assertNotIn(
            "Restaurar cache da imagem Android mobile API 35", self.android
        )
        self.assertNotIn(
            "system-images/android-35/google_apis/x86_64", self.android
        )
        self.assertIn('"emulator"', sdk)
        self.assertIn(
            'android --no-metrics --sdk="$ANDROID_HOME" sdk install',
            sdk,
        )
        self.assertIn('AVD_NAME="medium_phone"', mobile_runner)
        self.assertIn(
            'android --no-metrics --sdk="$ANDROID_HOME" emulator create "$AVD_NAME"',
            mobile_runner,
        )
        self.assertIn(
            'AVD_IMAGE_RELATIVE="$(sed -n \'s/^image\\.sysdir\\.1=//p\' "$AVD_DIR/config.ini")"',
            mobile_runner,
        )
        self.assertIn(
            "system-images/android-[0-9]+/google_apis(_playstore)?/x86_64",
            mobile_runner,
        )
        self.assertIn(
            'if [[ ! -d "$ANDROID_HOME/$AVD_IMAGE_RELATIVE" ]]; then',
            mobile_runner,
        )
        self.assertNotIn("sdkmanager", mobile_runner)
        self.assertNotIn("avdmanager", mobile_runner)


if __name__ == "__main__":
    unittest.main()
