import importlib.util
import tempfile
import unittest
from pathlib import Path


SCRIPT = Path(__file__).resolve().parents[2] / ".github" / "scripts" / "generate-updater-manifest.py"
SPEC = importlib.util.spec_from_file_location("generate_updater_manifest", SCRIPT)
MODULE = importlib.util.module_from_spec(SPEC)
assert SPEC and SPEC.loader
SPEC.loader.exec_module(MODULE)


class UpdaterManifestTests(unittest.TestCase):
    def create_artifacts(self, root: Path) -> None:
        artifacts = {
            "windows/cinehub-setup.exe": "sig-nsis",
            "windows/cinehub.msi": "sig-msi",
            "macos/CineHub.app.tar.gz": "sig-macos",
            "linux/CineHub.AppImage": "sig-appimage",
            "linux/cinehub.deb": "sig-deb",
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
                "windows-x86_64-nsis",
                "windows-x86_64-msi",
                "darwin-aarch64-app",
                "linux-x86_64-appimage",
                "linux-x86_64-deb",
            },
        )
        self.assertEqual(
            manifest["platforms"]["windows-x86_64-nsis"]["signature"],
            "sig-nsis",
        )
        self.assertIn(
            "/build-1420/cinehub-setup.exe",
            manifest["platforms"]["windows-x86_64-nsis"]["url"],
        )
        self.assertTrue(manifest["pub_date"].endswith("Z"))

    def test_manifest_rejects_missing_required_signed_artifacts(self) -> None:
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            payload = root / "CineHub.AppImage"
            payload.write_bytes(b"test")
            Path(f"{payload}.sig").write_text("sig", encoding="utf-8")

            with self.assertRaisesRegex(ValueError, "windows-x86_64"):
                MODULE.build_manifest(
                    root,
                    "0.2.6",
                    "doidera148-prog/CineHub",
                    "build-1420",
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


if __name__ == "__main__":
    unittest.main()
