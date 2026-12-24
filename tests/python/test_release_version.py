import importlib.util
import json
import pathlib
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPT = ROOT / ".github/scripts/resolve-release-version.py"
SPEC = importlib.util.spec_from_file_location("resolve_release_version", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class ReleaseVersionTests(unittest.TestCase):
    def test_increments_patch_after_latest_published_release(self):
        releases = [
            {"name": "CineHub 0.2.4"},
            {"name": "CineHub 0.2.5"},
            {"name": "Extensão FFmpeg 1.4.1"},
            {"name": "CineHub build 833"},
        ]
        self.assertEqual(MODULE.resolve("0.2.5", releases), "0.2.6")

    def test_respects_a_source_version_ahead_of_latest_release(self):
        self.assertEqual(MODULE.resolve("0.3.0", [{"name": "CineHub 0.2.9"}]), "0.3.0")

    def test_ignores_non_cinehub_and_malformed_release_names(self):
        releases = [
            {"name": "CineHub build 900"},
            {"name": "CineHub 0.2"},
            {"name": "Other 9.9.9"},
        ]
        self.assertEqual(MODULE.resolve("0.2.5", releases), "0.2.6")

    def test_rejects_invalid_current_version(self):
        with self.assertRaises(ValueError):
            MODULE.resolve("build-900", [])

    def test_build_workflow_applies_one_resolved_version_to_android_and_desktop(self):
        workflow = (ROOT / ".github/workflows/build.yml").read_text(encoding="utf-8")
        self.assertIn("prepare-release:", workflow)
        self.assertIn("needs.prepare-release.outputs.version", workflow)
        self.assertIn(
            "Aplicar versão resolvida antes de compilar os pacotes desktop", workflow
        )
        self.assertIn("Aplicar versão resolvida para o APK", workflow)
        self.assertIn("gh api", workflow)
        self.assertIn("releases/generate-notes", workflow)
        self.assertNotIn("steps.release-version.outputs.publish", workflow)

    def test_cli_reads_github_release_json(self):
        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / "releases.json"
            path.write_text(json.dumps([{"name": "CineHub 0.2.5"}]), encoding="utf-8")
            import subprocess

            result = subprocess.run(
                [
                    "python3",
                    str(SCRIPT),
                    "--current-version",
                    "0.2.5",
                    "--releases-json",
                    str(path),
                ],
                capture_output=True,
                text=True,
                check=True,
            )
            self.assertEqual(result.stdout.strip(), "0.2.6")


if __name__ == "__main__":
    unittest.main()
