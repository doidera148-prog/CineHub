#!/usr/bin/env python3
"""Build a signed Tauri v2 static updater manifest from downloaded CI artifacts."""

from __future__ import annotations

import json
import os
import sys
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote


def updater_target(filename: str) -> str | None:
    name = filename.lower()
    if name.endswith(".app.tar.gz"):
        return "darwin-aarch64-app"
    if name.endswith(".exe"):
        return "windows-x86_64-nsis"
    if name.endswith(".msi"):
        return "windows-x86_64-msi"
    if name.endswith(".appimage"):
        return "linux-x86_64-appimage"
    if name.endswith(".deb"):
        return "linux-x86_64-deb"
    return None


def build_manifest(
    artifact_root: Path,
    version: str,
    repository: str,
    release_tag: str,
    notes: str,
) -> dict:
    if not version or not repository or not release_tag:
        raise ValueError("version, repository e release_tag são obrigatórios")

    platforms: dict[str, dict[str, str]] = {}
    for signature_path in sorted(artifact_root.rglob("*.sig")):
        payload_name = signature_path.name[:-4]
        target = updater_target(payload_name)
        if target is None:
            continue

        payload_path = signature_path.with_name(payload_name)
        if not payload_path.is_file():
            raise ValueError(f"Pacote correspondente à assinatura não existe: {payload_path}")

        signature = signature_path.read_text(encoding="utf-8").strip()
        if not signature:
            raise ValueError(f"Assinatura vazia: {signature_path}")

        if target in platforms:
            raise ValueError(f"Mais de um artefato encontrado para {target}")

        encoded_name = quote(payload_name, safe="")
        url = (
            f"https://github.com/{repository}/releases/download/"
            f"{quote(release_tag, safe='')}/{encoded_name}"
        )
        platforms[target] = {"url": url, "signature": signature}

    required = {
        "windows-x86_64-nsis",
        "windows-x86_64-msi",
        "darwin-aarch64-app",
        "linux-x86_64-appimage",
        "linux-x86_64-deb",
    }
    missing = sorted(required.difference(platforms))
    if missing:
        raise ValueError(
            "Artefatos assinados obrigatórios ausentes: " + ", ".join(missing)
        )

    manifest = {
        "version": version,
        "notes": notes.strip(),
        "pub_date": datetime.now(timezone.utc).isoformat(timespec="seconds").replace(
            "+00:00", "Z"
        ),
        "platforms": platforms,
    }
    return manifest


def main() -> int:
    try:
        manifest = build_manifest(
            artifact_root=Path("artifacts"),
            version=os.environ["APP_VERSION"],
            repository=os.environ["GITHUB_REPOSITORY"],
            release_tag=os.environ["RELEASE_TAG"],
            notes=Path("release-notes.md").read_text(encoding="utf-8"),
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
