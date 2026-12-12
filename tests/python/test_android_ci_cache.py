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

    def test_mobile_system_image_is_cached_before_sdk_installation(self):
        cache = self.android.find("Restaurar cache da imagem Android mobile API 34")
        sdk = self.android.find("Android SDK e NDK")
        self.assertGreaterEqual(cache, 0, "Cache da imagem mobile ausente")
        self.assertGreater(
            sdk, cache, "A imagem precisa ser restaurada antes do sdkmanager"
        )
        cache_block = self.android[cache:sdk]
        self.assertIn(
            "/usr/local/lib/android/sdk/system-images/android-34/google_apis/x86_64",
            cache_block,
        )
        self.assertIn(
            "android-api34-google-apis-x86_64-system-image-v1",
            cache_block,
        )
        self.assertNotIn(".android/avd", cache_block)


if __name__ == "__main__":
    unittest.main()
