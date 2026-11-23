#!/usr/bin/env python3
"""Resolve the next CineHub release version without rewriting the source tree."""

import argparse
import json
import re
from pathlib import Path

VERSION_RE = re.compile(r"^CineHub (0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$")


def parse_version(value: str) -> tuple[int, int, int]:
    match = re.fullmatch(r"(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)", value)
    if not match:
        raise ValueError(f"Versão inválida: {value!r}")
    return tuple(map(int, match.groups()))


def resolve(current_version: str, releases: list[dict]) -> str:
    current = parse_version(current_version)
    published = []
    for release in releases:
        name = release.get("name") or ""
        match = VERSION_RE.fullmatch(name)
        if match:
            published.append(tuple(map(int, match.groups())))
    latest = max(published, default=current)
    if current > latest:
        result = current
    else:
        result = (latest[0], latest[1], latest[2] + 1)
    return ".".join(map(str, result))


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--current-version", required=True)
    parser.add_argument("--releases-json", required=True, type=Path)
    args = parser.parse_args()
    releases = json.loads(args.releases_json.read_text(encoding="utf-8"))
    if not isinstance(releases, list):
        raise SystemExit("A resposta de releases precisa ser uma lista JSON.")
    print(resolve(args.current_version, releases))


if __name__ == "__main__":
    main()
