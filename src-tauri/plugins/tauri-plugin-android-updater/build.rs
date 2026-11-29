const COMMANDS: &[&str] = &[
    "check_update",
    "request_install_permission",
    "download_and_install",
];

fn main() {
    tauri_plugin::Builder::new(COMMANDS)
        .android_path("android")
        .build();
}
