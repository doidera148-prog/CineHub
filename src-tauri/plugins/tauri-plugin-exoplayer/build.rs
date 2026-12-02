const COMMANDS: &[&str] = &[
    "play",
    "open_compose_preview",
    "open_compose_detail",
    "open_compose_session",
    "update_compose_session",
];

fn main() {
    tauri_plugin::Builder::new(COMMANDS)
        .android_path("android")
        .build();
}
