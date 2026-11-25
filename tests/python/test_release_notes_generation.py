import os
import pathlib
import subprocess
import tempfile
import unittest


ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPT = ROOT / ".github" / "scripts" / "generate-release-notes.sh"


class ReleaseNotesGenerationTests(unittest.TestCase):
    def run_generator(self, scenario):
        with tempfile.TemporaryDirectory() as temporary_directory:
            directory = pathlib.Path(temporary_directory)
            fake_bin = directory / "bin"
            fake_bin.mkdir()
            fake_gh = fake_bin / "gh"
            fake_gh.write_text(
                """#!/usr/bin/env bash
set -euo pipefail
if [[ "$*" != *"--jq .body // empty"* ]]; then
  echo "filtro jq incorreto" >&2
  exit 3
fi
case "$GH_TEST_SCENARIO" in
  valid) printf '%s\n' 'Notas automáticas válidas.' ;;
  null|empty) : ;;
  malformed) echo 'unexpected end of JSON input' >&2; exit 1 ;;
  api_failure) echo 'GitHub API indisponível' >&2; exit 1 ;;
  *) echo 'cenário desconhecido' >&2; exit 2 ;;
esac
""",
                encoding="utf-8",
            )
            fake_gh.chmod(0o755)
            environment = os.environ.copy()
            environment.update(
                {
                    "PATH": f"{fake_bin}{os.pathsep}{environment.get('PATH', '')}",
                    "GH_TEST_SCENARIO": scenario,
                    "GITHUB_REPOSITORY": "doidera148-prog/CineHub",
                    "GITHUB_RUN_NUMBER": "999",
                    "GITHUB_SHA": "a" * 40,
                    "APP_VERSION": "0.2.17",
                }
            )
            result = subprocess.run(
                ["bash", str(SCRIPT)],
                cwd=directory,
                env=environment,
                capture_output=True,
                text=True,
                check=False,
            )
            notes = (directory / "release-notes.md").read_text(encoding="utf-8")
            return result, notes

    def test_valid_body_is_preserved(self):
        result, notes = self.run_generator("valid")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(notes, "Notas automáticas válidas.\n")

    def test_null_body_uses_versioned_fallback(self):
        result, notes = self.run_generator("null")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(notes, "Atualização do CineHub (versão 0.2.17).\n")

    def test_empty_body_uses_versioned_fallback(self):
        result, notes = self.run_generator("empty")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(notes, "Atualização do CineHub (versão 0.2.17).\n")

    def test_malformed_json_response_uses_versioned_fallback(self):
        result, notes = self.run_generator("malformed")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("unexpected end of JSON input", result.stderr)
        self.assertIn("::warning::", result.stdout)
        self.assertEqual(notes, "Atualização do CineHub (versão 0.2.17).\n")

    def test_api_failure_uses_versioned_fallback(self):
        result, notes = self.run_generator("api_failure")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(notes, "Atualização do CineHub (versão 0.2.17).\n")


if __name__ == "__main__":
    unittest.main()
