#!/usr/bin/env python3
"""Prepare the pinned Tauri Android Gradle test sources on an isolated CI runner."""

from __future__ import annotations

import os
import subprocess
import tomllib
from pathlib import Path

SUPPORTED_TAURI_VERSION = "2.12.5"
OBSOLETE_DEPENDENCIES = (
    'androidTestImplementation("androidx.test.ext:junit:1.1.5")',
    'androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")',
)


def main() -> int:
    repository_root = Path(__file__).resolve().parents[2]
    cargo_lock_path = repository_root / "src-tauri" / "Cargo.lock"
    cargo_home = Path(os.environ.get("CARGO_HOME", Path.home() / ".cargo"))

    subprocess.run(
        [
            "cargo",
            "fetch",
            "--locked",
            "--manifest-path",
            str(repository_root / "src-tauri" / "Cargo.toml"),
        ],
        check=True,
    )

    with cargo_lock_path.open("rb") as lock_file:
        cargo_lock = tomllib.load(lock_file)

    tauri_versions = {
        package["version"]
        for package in cargo_lock.get("package", [])
        if package.get("name") == "tauri"
    }
    if tauri_versions != {SUPPORTED_TAURI_VERSION}:
        raise SystemExit(
            "The reviewed Android Gradle test preparation supports only Tauri "
            f"{SUPPORTED_TAURI_VERSION}; Cargo.lock contains {sorted(tauri_versions)}."
        )

    registry_sources = cargo_home / "registry" / "src"
    candidates = list(registry_sources.glob(f"*/tauri-{SUPPORTED_TAURI_VERSION}"))
    if len(candidates) != 1:
        raise SystemExit(
            "Expected exactly one source tree for Tauri "
            f"{SUPPORTED_TAURI_VERSION}; found {len(candidates)}."
        )

    tauri_root = candidates[0]
    gradle_file = tauri_root / "mobile" / "android" / "build.gradle.kts"
    sample_test = (
        tauri_root
        / "mobile"
        / "android"
        / "src"
        / "androidTest"
        / "java"
        / "app"
        / "tauri"
        / "ExampleInstrumentedTest.kt"
    )
    if not gradle_file.is_file():
        raise SystemExit(f"Tauri Android Gradle file is missing: {gradle_file}")

    lines = gradle_file.read_text(encoding="utf-8").splitlines(keepends=True)
    removed = sum(
        1
        for line in lines
        if any(dependency in line for dependency in OBSOLETE_DEPENDENCIES)
    )
    if removed != len(OBSOLETE_DEPENDENCIES):
        raise SystemExit(
            "Expected exactly two obsolete AndroidTest dependencies in the pinned "
            f"Tauri module; found {removed}. Build blocked to detect upstream drift."
        )

    filtered = [
        line
        for line in lines
        if not any(dependency in line for dependency in OBSOLETE_DEPENDENCIES)
    ]
    gradle_file.write_text("".join(filtered), encoding="utf-8")

    if sample_test.exists():
        sample_source = sample_test.read_text(encoding="utf-8")
        if "class ExampleInstrumentedTest" not in sample_source:
            raise SystemExit(
                "The upstream Tauri sample test changed unexpectedly; refusing "
                f"to remove it: {sample_test}"
            )
        sample_test.unlink()

    print(
        "Prepared Tauri Android Gradle test sources: removed two obsolete test "
        f"dependencies for Tauri {SUPPORTED_TAURI_VERSION}."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
