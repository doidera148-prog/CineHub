//! Integração Android para atualização via GitHub Releases.
//! A instalação é delegada ao PackageInstaller do sistema; não há instalação silenciosa.

use tauri::plugin::{Builder, TauriPlugin};
use tauri::Runtime;

pub fn init<R: Runtime>() -> TauriPlugin<R> {
    Builder::new("android-updater")
        .setup(|_app, _api| {
            #[cfg(target_os = "android")]
            _api.register_android_plugin("com.cinehub.updater", "AndroidUpdaterPlugin")?;
            Ok(())
        })
        .build()
}
