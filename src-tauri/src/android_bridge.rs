//! JNI bridge for the native Android Compose host.
//!
//! The bridge exposes narrow, serialized operations and reuses the same backend functions
//! as Tauri commands. Kotlin callers must invoke it from a background dispatcher.

use std::sync::OnceLock;

use jni::{
    objects::{JClass, JString},
    sys::jstring,
    JNIEnv,
};
use serde_json::{json, Value};
use tauri::Manager;

use crate::{commands, AppState};

static APP_HANDLE: OnceLock<tauri::AppHandle> = OnceLock::new();

pub(super) fn initialize(handle: tauri::AppHandle) -> Result<(), String> {
    APP_HANDLE
        .set(handle)
        .map_err(|_| "ponte Android inicializada mais de uma vez".to_owned())
}

/// Returns catalog metadata using the shared Rust backend implementation.
#[no_mangle]
pub extern "system" fn Java_com_cinehub_exoplayer_ui_CineHubRustBridge_nativeHomeCatalogs(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    kind: JString<'_>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let kind: String = env
            .get_string(&kind)
            .map_err(|error| format!("tipo de catálogo JNI inválido: {error}"))?
            .into();
        let handle = APP_HANDLE
            .get()
            .ok_or_else(|| "backend Rust ainda não inicializou".to_owned())?;
        let state = handle.state::<AppState>();
        tauri::async_runtime::block_on(commands::home_catalogs_for_state(&state, &kind))
    }))
    .unwrap_or_else(|_| Err("falha interna ao executar a operação nativa".to_owned()));

    let payload: Value = match result {
        Ok(data) => json!({ "ok": true, "data": data }),
        Err(error) => json!({ "ok": false, "error": error }),
    };
    match env.new_string(payload.to_string()) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}
