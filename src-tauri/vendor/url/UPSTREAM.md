# Vendored URL security backport

This directory carries the upstream `url` crate source from
[servo/rust-url commit e9613c33733ef33015964ec7c1399961469983c](https://github.com/servo/rust-url/commit/e9613c33733ef33015964ec7c1399961469983c).

That upstream commit fixes `Url::origin()` for nested `blob:` URLs, following
the URL Standard: only inner `http:`, `https:`, and `file:` URLs may
contribute an origin; other inner schemes produce an opaque origin.

Local packaging changes:
- The package version is set to `2.5.9` so `cargo-deny` recognizes the
  advisory's fixed version. This is a local backport version, not a claim that
  crates.io has published `url 2.5.9`.
- Sibling-workspace path dependencies from the upstream repository are changed
  to their compatible crates.io requirements. In particular, this retains
  `form_urlencoded 1.2.2` so it stays unified with `serde_urlencoded` used by
  `reqwest 0.12.28`.

The local copy should be removed and replaced with the official crates.io
release once a fixed `url` version is published and verified.
