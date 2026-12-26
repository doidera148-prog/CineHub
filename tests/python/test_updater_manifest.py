import base64
import importlib.util
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch


SCRIPT = (
    Path(__file__).resolve().parents[2]
    / ".github"
    / "scripts"
    / "generate-updater-manifest.py"
)
SPEC = importlib.util.spec_from_file_location("generate_updater_manifest", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(MODULE)


class UpdaterManifestTests(unittest.TestCase):
    @staticmethod
    def encoded_signature() -> str:
        envelope = (
            "untrusted comment: signature from tauri secret key\n"
            "RURMD+test-signature-payload\n"
            "trusted comment: timestamp:1\n"
            "test-signature\n"
        )
        return base64.b64encode(envelope.encode("utf-8")).decode("ascii")

    def create_artifacts(self, root: Path) -> None:
        artifacts = {
            "windows/cinehub-setup.exe": self.encoded_signature(),
            "windows/cinehub.msi": self.encoded_signature(),
            "macos/CineHub.app.tar.gz": self.encoded_signature(),
            "linux/CineHub.AppImage": self.encoded_signature(),
            "linux/cinehub.deb": self.encoded_signature(),
        }
        for relative, signature in artifacts.items():
            payload = root / relative
            payload.parent.mkdir(parents=True, exist_ok=True)
            payload.write_bytes(b"test updater payload")
            Path(f"{payload}.sig").write_text(signature, encoding="utf-8")

    def test_manifest_maps_signed_artifacts_to_tauri_targets(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.create_artifacts(root)
            manifest = MODULE.build_manifest(
                root,
                "0.2.6",
                "doidera148-prog/CineHub",
                "build-1420",
                "Notas de versão",
            )

        self.assertEqual(manifest["version"], "0.2.6")
        self.assertEqual(manifest["notes"], "Notas de versão")
        self.assertEqual(
            set(manifest["platforms"]),
            {
                "windows-x86_64",
                "darwin-aarch64",
                "linux-x86_64",
            },
        )
        self.assertEqual(
            manifest["platforms"]["windows-x86_64"]["signature"],
            self.encoded_signature(),
        )
        self.assertIn(
            "/build-1420/cinehub-setup.exe",
            manifest["platforms"]["windows-x86_64"]["url"],
        )
        self.assertTrue(manifest["pub_date"].endswith("Z"))

    def test_windows_homologation_manifest_contains_only_windows_target(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.create_artifacts(root)
            manifest = MODULE.build_manifest(
                root,
                "0.2.6",
                "doidera148-prog/CineHub",
                "updater-homologation",
                "Homologação Windows",
            )

        self.assertEqual(set(manifest["platforms"]), {"windows-x86_64"})
        self.assertIn(
            "/updater-homologation/cinehub-setup.exe",
            manifest["platforms"]["windows-x86_64"]["url"],
        )

    def test_manifest_rejects_missing_required_signed_artifacts(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            payload = root / "CineHub.AppImage"
            payload.write_bytes(b"test")
            Path(f"{payload}.sig").write_text(
                self.encoded_signature(), encoding="utf-8"
            )

            with self.assertRaisesRegex(ValueError, "windows-x86_64"):
                MODULE.build_manifest(
                    root,
                    "0.2.6",
                    "doidera148-prog/CineHub",
                    "build-1420",
                    "",
                )

    def test_manifest_rejects_malformed_tauri_base64_signature(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            payload = root / "CineHub-setup.exe"
            payload.write_bytes(b"test")
            Path(f"{payload}.sig").write_text("not-base64!", encoding="utf-8")

            with self.assertRaisesRegex(
                ValueError,
                "envelope minisign Base64 válido",
            ):
                MODULE.build_manifest(
                    root,
                    "0.2.6",
                    "doidera148-prog/CineHub",
                    "updater-homologation",
                    "",
                )

    def test_manifest_rejects_signature_without_payload(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            signature = root / "CineHub.AppImage.sig"
            signature.write_text("sig", encoding="utf-8")

            with self.assertRaisesRegex(ValueError, "Pacote correspondente"):
                MODULE.build_manifest(
                    root,
                    "0.2.6",
                    "doidera148-prog/CineHub",
                    "build-1420",
                    "",
                )

    def test_manifest_verifies_each_signed_payload_with_minisign(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.create_artifacts(root)
            public_key = base64.b64encode(
                b"untrusted comment: minisign public key: test-key-id\nRWQ-test-public-key\n"
            ).decode("ascii")

            verified_envelopes: list[str] = []

            def verify_signature(command, **kwargs):
                signature_index = command.index("-x") + 1
                verified_envelopes.append(
                    Path(command[signature_index]).read_text(encoding="utf-8")
                )
                return subprocess.CompletedProcess(["minisign"], 0, "", "")

            with patch.object(
                MODULE.subprocess,
                "run",
                side_effect=verify_signature,
            ) as verify:
                MODULE.build_manifest(
                    root,
                    "0.2.6",
                    "doidera148-prog/CineHub",
                    "updater-homologation",
                    "Notas de homologação",
                    public_key=public_key,
                )

        self.assertEqual(verify.call_count, 1)
        self.assertEqual(len(verified_envelopes), 1)
        self.assertTrue(
            verified_envelopes[0].startswith(
                "untrusted comment: signature from tauri secret key\n"
            )
        )
        for call in verify.call_args_list:
            command = call.args[0]
            self.assertEqual(command[:2], ["minisign", "-Vm"])
            self.assertIn("-x", command)
            self.assertIn("-p", command)

    def test_manifest_rejects_a_cryptographically_invalid_signature(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            self.create_artifacts(root)
            public_key = base64.b64encode(
                b"untrusted comment: minisign public key: test-key-id\nRWQ-test-public-key\n"
            ).decode("ascii")

            with patch.object(
                MODULE.subprocess,
                "run",
                return_value=subprocess.CompletedProcess(
                    ["minisign"], 1, "", "signature verification failed"
                ),
            ):
                with self.assertRaisesRegex(ValueError, "Assinatura minisign inválida"):
                    MODULE.build_manifest(
                        root,
                        "0.2.6",
                        "doidera148-prog/CineHub",
                        "updater-homologation",
                        "",
                        public_key=public_key,
                    )

    def test_manifest_rejects_a_malformed_public_key(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            with self.assertRaisesRegex(
                ValueError, "Formato da chave pública minisign"
            ):
                MODULE.build_manifest(
                    Path(temp),
                    "0.2.6",
                    "doidera148-prog/CineHub",
                    "updater-homologation",
                    "",
                    public_key=base64.b64encode(b"not-a-minisign-key").decode("ascii"),
                )

    def test_signature_fixture_uses_real_minisign_envelope_newlines(self) -> None:
        decoded = base64.b64decode(self.encoded_signature(), validate=True)
        self.assertIn(b"untrusted comment: signature from tauri secret key\n", decoded)
        self.assertIn(b"trusted comment: timestamp:1\n", decoded)
        self.assertNotIn(b"\\n", decoded)


if __name__ == "__main__":
    unittest.main()
