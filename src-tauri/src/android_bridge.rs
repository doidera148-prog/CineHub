//! JNI bridge for the native Android Compose host.
//!
//! The bridge exposes narrow, serialized operations and reuses the same backend functions
//! as Tauri commands. Kotlin callers must invoke it from a background dispatcher.

use std::{collections::HashSet, sync::OnceLock};

use jni::{
    objects::{JClass, JString},
    sys::jstring,
    JNIEnv,
};
use serde_json::{json, Value};
use tauri::Manager;

use crate::{addon::Installed, commands, AppState};

const MAX_ADDON_SNAPSHOT_BYTES: usize = 1024 * 1024;
const MAX_INSTALLED_ADDONS: usize = 512;
const MAX_MEDIA_PROXY_URL_BYTES: usize = 8 * 1024;
const MAX_MEDIA_PROXY_HINTS_BYTES: usize = 16 * 1024;
const MAX_MEDIA_PROXY_MIME_BYTES: usize = 256;

fn parse_addon_snapshot(raw: &str) -> Result<Vec<Installed>, String> {
    if raw.len() > MAX_ADDON_SNAPSHOT_BYTES {
        return Err("snapshot de addons excede 1 MiB".to_owned());
    }
    let installed: Vec<Installed> = serde_json::from_str(raw)
        .map_err(|error| format!("snapshot de addons inválido: {error}"))?;
    if installed.len() > MAX_INSTALLED_ADDONS {
        return Err("quantidade de addons excede o limite".to_owned());
    }

    let mut urls = HashSet::with_capacity(installed.len());
    let mut ids = HashSet::with_capacity(installed.len());
    for addon in &installed {
        if addon.transport_url.trim().is_empty()
            || addon.transport_url.len() > 2048
            || addon.manifest.id.trim().is_empty()
            || addon.manifest.name.trim().is_empty()
            || !urls.insert(addon.transport_url.as_str())
            || !ids.insert(addon.manifest.id.as_str())
        {
            return Err("snapshot contém addon inválido ou duplicado".to_owned());
        }
    }
    Ok(installed)
}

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

/// Returns the exact addons.json path selected by Tauri for this Android installation.
#[no_mangle]
pub extern "system" fn Java_com_cinehub_exoplayer_ui_CineHubRustBridge_nativeAddonStorePath(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let handle = APP_HANDLE
            .get()
            .ok_or_else(|| "backend Rust ainda não inicializou".to_owned())?;
        let state = handle.state::<AppState>();
        Ok::<String, String>(state.store_path.to_string_lossy().into_owned())
    }))
    .unwrap_or_else(|_| Err("falha interna ao obter caminho do armazenamento".to_owned()));

    match result.and_then(|path| env.new_string(path).map_err(|error| error.to_string())) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Replaces only the in-memory catalog snapshot. Kotlin remains the Android persistence owner.
#[no_mangle]
pub extern "system" fn Java_com_cinehub_exoplayer_ui_CineHubRustBridge_nativeReplaceAddonSnapshot(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    snapshot_json: JString<'_>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let raw: String = env
            .get_string(&snapshot_json)
            .map_err(|error| format!("snapshot JNI inválido: {error}"))?
            .into();
        let snapshot = parse_addon_snapshot(&raw)?;
        let handle = APP_HANDLE
            .get()
            .ok_or_else(|| "backend Rust ainda não inicializou".to_owned())?;
        let state = handle.state::<AppState>();
        tauri::async_runtime::block_on(async {
            *state.addons.write().await = snapshot;
        });
        Ok::<(), String>(())
    }))
    .unwrap_or_else(|_| Err("falha interna ao sincronizar addons".to_owned()));

    let payload = match result {
        Ok(()) => json!({ "ok": true }),
        Err(error) => json!({ "ok": false, "error": error }),
    };
    match env.new_string(payload.to_string()) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Registers an addon media URL through the shared SSRF-safe local media proxy.
#[no_mangle]
pub extern "system" fn Java_com_cinehub_exoplayer_ui_CineHubRustBridge_nativeMediaProxyUrl(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    media_url: JString<'_>,
    behavior_hints_json: JString<'_>,
    mime_type: JString<'_>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let raw_url: String = env
            .get_string(&media_url)
            .map_err(|error| format!("URL de mídia JNI inválida: {error}"))?
            .into();
        if raw_url.trim().is_empty() || raw_url.len() > MAX_MEDIA_PROXY_URL_BYTES {
            return Err("URL de mídia vazia ou acima do limite permitido".to_owned());
        }

        let raw_hints: String = env
            .get_string(&behavior_hints_json)
            .map_err(|error| format!("behaviorHints JNI inválido: {error}"))?
            .into();
        if raw_hints.len() > MAX_MEDIA_PROXY_HINTS_BYTES {
            return Err("behaviorHints excede 16 KiB".to_owned());
        }
        let behavior_hints = if raw_hints.trim().is_empty() {
            None
        } else {
            Some(
                serde_json::from_str::<Value>(&raw_hints)
                    .map_err(|error| format!("behaviorHints JSON inválido: {error}"))?,
            )
        };

        let raw_mime_type: String = env
            .get_string(&mime_type)
            .map_err(|error| format!("MIME type JNI inválido: {error}"))?
            .into();
        if raw_mime_type.len() > MAX_MEDIA_PROXY_MIME_BYTES {
            return Err("MIME type excede 256 bytes".to_owned());
        }

        let handle = APP_HANDLE
            .get()
            .ok_or_else(|| "backend Rust ainda não inicializou".to_owned())?;
        let state = handle.state::<AppState>();
        tauri::async_runtime::block_on(commands::media_proxy_url_for_state(
            &state,
            &raw_url,
            behavior_hints.as_ref(),
            (!raw_mime_type.is_empty()).then_some(raw_mime_type.as_str()),
        ))
    }))
    .unwrap_or_else(|_| Err("falha interna ao registrar mídia no proxy".to_owned()));

    let payload = match result {
        Ok(data) => json!({ "ok": true, "data": data }),
        Err(error) => json!({ "ok": false, "error": error }),
    };
    match env.new_string(payload.to_string()) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// Revokes one local playback URL and all child HLS resources owned by its token.
#[no_mangle]
pub extern "system" fn Java_com_cinehub_exoplayer_ui_CineHubRustBridge_nativeMediaProxyClose(
    mut env: JNIEnv<'_>,
    _class: JClass<'_>,
    proxy_url: JString<'_>,
) -> jstring {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let raw_url: String = env
            .get_string(&proxy_url)
            .map_err(|error| format!("URL local JNI inválida: {error}"))?
            .into();
        if raw_url.trim().is_empty() || raw_url.len() > MAX_MEDIA_PROXY_URL_BYTES {
            return Err("URL local vazia ou acima do limite permitido".to_owned());
        }

        let handle = APP_HANDLE
            .get()
            .ok_or_else(|| "backend Rust ainda não inicializou".to_owned())?;
        let state = handle.state::<AppState>();
        tauri::async_runtime::block_on(commands::media_proxy_close_for_state(
            &state,
            &raw_url,
        ))
    }))
    .unwrap_or_else(|_| Err("falha interna ao encerrar sessão do proxy".to_owned()));

    let payload = match result {
        Ok(()) => json!({ "ok": true }),
        Err(error) => json!({ "ok": false, "error": error }),
    };
    match env.new_string(payload.to_string()) {
        Ok(value) => value.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_invalid_snapshot_without_parsing_partial_state() {
        assert!(parse_addon_snapshot("{broken").is_err());
        assert!(parse_addon_snapshot(&" ".repeat(MAX_ADDON_SNAPSHOT_BYTES + 1)).is_err());
    }

    #[test]
    fn accepts_empty_snapshot() {
        assert!(parse_addon_snapshot("[]").unwrap().is_empty());
    }
}
