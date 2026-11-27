const COMMANDS: &[&str] = &["play", "open_compose_preview"];

fn main() {
    tauri_plugin::Builder::new(COMMANDS)
        .android_path("android")
        .build();
}
