"""Regressões para as versões e invariantes do workflow principal de CI."""

import pathlib
import re
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github" / "workflows" / "build.yml"
WORKFLOW_DIR = ROOT / ".github" / "workflows"


class CiWorkflowTests(unittest.TestCase):
    def test_every_external_github_action_is_pinned_to_a_full_commit_sha(self):
        action_refs = []
        for path in sorted(WORKFLOW_DIR.glob("*.yml")):
            workflow = path.read_text(encoding="utf-8")
            matches = re.findall(
                r"(?m)^\s*(?:-\s*)?uses:\s*([^@\s]+)@([^\s#]+)",
                workflow,
            )
            for action, ref in matches:
                if action.startswith("./"):
                    continue
                action_refs.append((path.name, action, ref))
                self.assertRegex(
                    ref,
                    r"^[0-9a-f]{40}$",
                    f"{path.name} usa {action}@{ref}; fixe a Action por SHA completo",
                )
        self.assertGreater(len(action_refs), 0, "Nenhuma GitHub Action foi encontrada")

    def test_security_advisory_ignores_are_explicit_and_have_reasons(self):
        deny = (ROOT / "src-tauri/deny.toml").read_text(encoding="utf-8")
        ignores = re.findall(r'\{ id = "([^"]+)", reason = "([^"]+)" \}', deny)
        expected_advisories = {
            "RUSTSEC-2024-0370",
            "RUSTSEC-2026-0543",
        }
        self.assertEqual(
            {advisory for advisory, _ in ignores},
            expected_advisories,
        )
        self.assertEqual(len(ignores), len(expected_advisories))
        self.assertTrue(all(len(reason.strip()) >= 24 for _, reason in ignores))
        self.assertNotIn("RUSTSEC-2026-0724", deny)
        self.assertNotIn('ignore = ["*"]', deny)

    def test_cargo_lock_uses_patched_zbus_without_vulnerable_major(self):
        lock = (ROOT / "src-tauri/Cargo.lock").read_text(encoding="utf-8")
        zbus_packages = re.findall(
            r'\[\[package\]\]\s+name = "zbus"\s+version = "([^"]+)"',
            lock,
        )
        self.assertEqual(zbus_packages, ["6.9.0"])
        self.assertNotIn('name = "zbus"\nversion = "5.19.0"', lock)

    def test_readme_matches_blocking_security_checks_and_release_gate(self):
        readme = (ROOT / "README.md").read_text(encoding="utf-8")
        self.assertIn("essas verificações são bloqueantes", readme)
        self.assertIn(
            "todos os builds desktop (Linux, Windows e macOS) e Android passam",
            readme,
        )
        self.assertNotIn("etapas não bloqueantes", readme)
        self.assertNotIn("pelo menos um build de plataforma passam", readme)

if __name__ == "__main__":
    unittest.main()
