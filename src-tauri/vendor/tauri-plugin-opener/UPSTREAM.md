# Tauri Opener local security backport

This directory contains Tauri Opener 2.7.3 with a narrowly scoped Linux/BSD D-Bus security update.

## Provenance

- Base plugin: `tauri-apps/plugins-workspace`, Rust package `tauri-plugin-opener` 2.7.3.
- zbus 6.9 port: upstream-derived commit [661df88d8cbee52b66730028567046f45613e8a6](https://github.com/mendsec/plugins-workspace/commit/661df88d8cbee52b66730028567046f45613e8a6).
- Advisory addressed: [RUSTSEC-2026-0724](https://rustsec.org/advisories/RUSTSEC-2026-0724).

The Linux/BSD D-Bus calls use zbus 6.9's async API and execute on a private current-thread Tokio runtime on a dedicated thread. This avoids nesting a blocking runtime inside a Tauri async command and keeps D-Bus work off a potentially occupied Tauri worker.

## CineHub compatibility

The local manifest intentionally uses Tauri 2.x and tauri-plugin 2.x version ranges. Cargo therefore retains the versions already selected by CineHub (Tauri 2.12.5 / tauri-plugin 2.7.3). The newer upstream workspace pins are not imported, avoiding an unrelated Tauri 2.13 / Wry 0.58 upgrade.

Keep the platform, permissions, and JavaScript support files with the Rust sources; they are part of the Opener plugin package.
