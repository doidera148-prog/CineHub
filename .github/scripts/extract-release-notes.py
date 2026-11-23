#!/usr/bin/env python3
"""Extrai as notas da versão exata configurada no CineHub para o GitHub Release."""

from __future__ import annotations

import argparse
import re
from pathlib import Path

VERSION_HEADING = re.compile(r"^## ([0-9]+\\.[0-9]+\\.[0-9]+)$")


def extract_release_notes(changelog: str, version: str) -> str:
    """Retorna somente o texto da seção SemVer solicitada."""
    lines = changelog.splitlines()
    headings = [
        (index, match.group(1))
        for index, line in enumerate(lines)
        if (match := VERSION_HEADING.fullmatch(line.strip()))
    ]
    matching = [(index, item) for index, item in headings if item == version]
    if len(matching) != 1:
        raise ValueError(
            f"CHANGELOG.md deve conter exatamente uma seção '## {version}'; "
            f"foram encontradas {len(matching)}."
        )

    start, _ = matching[0]
    end = next((index for index, _ in headings if index > start), len(lines))
    notes = "\n".join(lines[start + 1 : end]).strip()
    if not notes:
        raise ValueError(f"A seção da versão {version} não contém notas.")
    return notes


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--changelog", type=Path, required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    try:
        notes = extract_release_notes(
            args.changelog.read_text(encoding="utf-8"), args.version
        )
        args.output.write_text(notes + "\n", encoding="utf-8")
    except (OSError, ValueError) as error:
        parser.error(str(error))

    print(f"Notas da versão {args.version} preparadas em {args.output}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
