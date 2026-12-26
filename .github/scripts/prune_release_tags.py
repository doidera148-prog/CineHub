#!/usr/bin/env python3
"""Select old CineHub release tags while preserving the newest releases per channel."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any


def obsolete_tags(
    releases: list[dict[str, Any]], channel: str, keep: int = 10
) -> list[str]:
    if channel == "stable":
        prerelease = False
        prefix = "build-"
    elif channel == "beta":
        prerelease = True
        prefix = "beta-build-"
    else:
        raise ValueError(f"Canal desconhecido: {channel}")

    if keep < 0:
        raise ValueError("keep não pode ser negativo")

    tags = [
        release["tagName"]
        for release in releases
        if isinstance(release, dict)
        and release.get("isPrerelease") is prerelease
        and isinstance(release.get("tagName"), str)
        and release["tagName"].startswith(prefix)
    ]
    # gh release list retorna as releases mais recentes primeiro.
    return tags[keep:]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("releases_json", type=Path)
    parser.add_argument("channel", choices=("stable", "beta"))
    parser.add_argument("--keep", type=int, default=10)
    args = parser.parse_args()

    releases = json.loads(args.releases_json.read_text(encoding="utf-8"))
    if not isinstance(releases, list):
        raise SystemExit("A resposta de releases precisa ser uma lista JSON.")
    for tag in obsolete_tags(releases, args.channel, args.keep):
        print(tag)


if __name__ == "__main__":
    main()
