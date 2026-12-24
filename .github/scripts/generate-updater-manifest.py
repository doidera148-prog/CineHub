#!/usr/bin/env python3
"""Build and cryptographically verify a signed Tauri v2 static updater manifest."""

# First-stage release validation is intentionally Windows-only.

from __future__ import annotations

import base64
import json
import os
import subprocess
import sys
import tempfile
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote


def updater_target(filename: str) -> str | None:
    """Return native Tauri targets for the supported automatic-update bundles.

    NSIS (.exe), AppImage and the macOS app archive are automatic-update
    channels. MSI and DEB remain manual-install packages.
    """
    name = filename.lower()
    if name.endswith(".app.tar.gz"):
        return "darwin-aarch64"
    if name.endswith(".exe"):
        return "windows-x86_64"
    if name.endswith(".appimage"):
        return "linux-x86_64"
    return None


def build_manifest(
    artifact_root: Path,
    version: str,
    repository: str,
    release_tag: str,
    notes: str,
    public_key: str | None = None,
) -> dict:
    if not version or not repository or not release_tag:
        raise ValueError("version, repository e release_tag são obrigatórios")

    platforms: dict[str, dict[str, str]] = {}
    allowed_targets = (
        {"windows-x86_64"}
        if release_tag == "updater-homologation"
        else {"windows-x86_64", "darwin-aarch64", "linux-x86_64"}
    )
    with tempfile.TemporaryDirectory(prefix="cinehub-updater-key-") as temp_dir:
        public_key_path: Path | None = None
        if public_key:
            try:
                decoded_key = base64.b64decode(public_key.strip(), validate=True)
                key_lines = [
                    line.strip()
                    for line in decoded_key.decode("utf-8").splitlines()
                    if line.strip()
                ]
            except (ValueError, UnicodeDecodeError) as error:
                raise ValueError(
                    "Chave pública minisign inválida em tauri.conf.json"
                ) from error

            if len(key_lines) < 2 or not key_lines[0].startswith(
                "untrusted comment: minisign public key:"
            ):
                raise ValueError("Formato da chave pública minisign inválido")

            public_key_path = Path(temp_dir) / "updater.pub"
            public_key_path.write_bytes(decoded_key)

        for signature_path in sorted(artifact_root.rglob("*.sig")):
            payload_name = signature_path.name[:-4]
            target = updater_target(payload_name)
            if target is None or target not in allowed_targets:
                continue

            payload_path = signature_path.with_name(payload_name)
            if not payload_path.is_file():
                raise ValueError(
                    f"Pacote correspondente à assinatura não existe: {payload_path}"
                )

            if target in platforms:
                raise ValueError(f"Mais de um artefato encontrado para {target}")

            signature = signature_path.read_text(encoding="utf-8").strip()
            if not signature:
                raise ValueError(f"Assinatura vazia: {signature_path}")

            try:
                decoded_signature = base64.b64decode(signature, validate=True)
                decoded_signature_text = decoded_signature.decode("utf-8")
            except (ValueError, UnicodeDecodeError) as error:
                raise ValueError(
                    f"Assinatura Tauri não contém um envelope minisign Base64 válido: {payload_name}"
                ) from error

            if not decoded_signature_text.startswith(
                "untrusted comment: signature from tauri secret key\n"
            ):
                raise ValueError(
                    f"Envelope de assinatura Tauri inválido: {payload_name}"
                )

            if public_key_path is not None:
                decoded_signature_path = Path(temp_dir) / f"{target}.minisig"
                decoded_signature_path.write_text(
                    decoded_signature_text,
                    encoding="utf-8",
                )
                try:
                    verification = subprocess.run(
                        [
                            "minisign",
                            "-Vm",
                            str(payload_path),
                            "-x",
                            str(decoded_signature_path),
                            "-p",
                            str(public_key_path),
                        ],
                        check=False,
                        capture_output=True,
                        text=True,
                    )
                except OSError as error:
                    raise ValueError(
                        "Não foi possível executar minisign para validar os artefatos"
                    ) from error

                if verification.returncode != 0:
                    raise ValueError(
                        f"Assinatura minisign inválida para o artefato: {payload_name}"
                    )

            encoded_name = quote(payload_name, safe="")
            url = (
                f"https://github.com/{repository}/releases/download/"
                f"{quote(release_tag, safe='')}/{encoded_name}"
            )
            platforms[target] = {"url": url, "signature": signature}

    # A homologação inicial valida somente Windows. Os canais Linux/macOS
    # entram no manifesto Stable apenas quando suas homologações forem concluídas.
    required = allowed_targets
    missing = sorted(required.difference(platforms))
    if missing:
        raise ValueError(
            "Artefatos assinados obrigatórios ausentes: " + ", ".join(missing)
        )

    manifest = {
        "version": version,
        "notes": notes.strip(),
        "pub_date": datetime.now(timezone.utc)
        .isoformat(timespec="seconds")
        .replace("+00:00", "Z"),
        "platforms": platforms,
    }
    return manifest


def main() -> int:
    try:
        config = json.loads(
            Path("src-tauri/tauri.conf.json").read_text(encoding="utf-8")
        )
        public_key = config.get("plugins", {}).get("updater", {}).get("pubkey")
        if not public_key:
            raise ValueError("Chave pública do updater ausente em tauri.conf.json")

        manifest = build_manifest(
            artifact_root=Path("artifacts"),
            version=os.environ["APP_VERSION"],
            repository=os.environ["GITHUB_REPOSITORY"],
            release_tag=os.environ["RELEASE_TAG"],
            notes=Path("release-notes.md").read_text(encoding="utf-8"),
            public_key=public_key,
        )
        Path("latest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
    except (KeyError, OSError, ValueError) as error:
        print(f"::error::Não foi possível gerar latest.json: {error}", file=sys.stderr)
        return 1

    print("latest.json gerado com plataformas: " + ", ".join(manifest["platforms"]))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
