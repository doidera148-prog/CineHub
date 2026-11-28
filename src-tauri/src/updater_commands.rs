//! Comandos do atualizador desktop.
//! A instalação só começa após confirmação explícita no frontend.

use serde::Serialize;
use std::sync::Mutex;
use tauri::{AppHandle, State};

#[cfg(not(target_os = "android"))]
use tauri_plugin_updater::{Update, UpdaterExt};

#[cfg(not(target_os = "android"))]
#[derive(Default)]
pub struct PendingUpdate(Mutex<Option<Update>>);

#[cfg(target_os = "android")]
#[derive(Default)]
pub struct PendingUpdate;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DesktopUpdateInfo {
    pub current_version: String,
    pub version: String,
    pub date: Option<String>,
    pub body: Option<String>,
}

#[tauri::command]
pub async fn check_desktop_update(
    app: AppHandle,
    pending: State<'_, PendingUpdate>,
) -> Result<Option<DesktopUpdateInfo>, String> {
    #[cfg(not(target_os = "android"))]
    {
        let update = app
            .updater()
            .map_err(|error| format!("Não foi possível iniciar o atualizador: {error}"))?
            .check()
            .await
            .map_err(|error| format!("Falha ao consultar atualizações: {error}"))?;

        let info = update.as_ref().map(|update| DesktopUpdateInfo {
            current_version: update.current_version.clone(),
            version: update.version.clone(),
            date: update.date.as_ref().map(ToString::to_string),
            body: update.body.clone(),
        });

        *pending
            .0
            .lock()
            .map_err(|_| "Estado do atualizador indisponível.".to_string())? = update;

        Ok(info)
    }

    #[cfg(target_os = "android")]
    {
        let _ = (app, pending);
        Err("O atualizador desktop não está disponível no Android.".to_string())
    }
}

#[tauri::command]
pub async fn install_desktop_update(
    _app: AppHandle,
    pending: State<'_, PendingUpdate>,
    expected_version: String,
) -> Result<(), String> {
    #[cfg(not(target_os = "android"))]
    {
        if expected_version.trim().is_empty() {
            return Err("Versão esperada inválida.".to_string());
        }

        let update = pending
            .0
            .lock()
            .map_err(|_| "Estado do atualizador indisponível.".to_string())?
            .take()
            .ok_or_else(|| "Nenhuma atualização pendente. Verifique novamente.".to_string())?;

        if update.version != expected_version {
            return Err(
                "A versão disponível mudou. Verifique novamente antes de instalar.".to_string(),
            );
        }

        update
            .download_and_install(|_chunk_length, _content_length| {}, || {})
            .await
            .map_err(|error| {
                format!("Falha ao baixar, validar assinatura ou instalar a atualização: {error}")
            })?;

        // Windows inicia o instalador e encerra o processo automaticamente.
        // Linux/macOS precisam reiniciar para carregar a versão recém-instalada.
        #[cfg(not(target_os = "windows"))]
        {
            _app.restart()
        }
        #[cfg(target_os = "windows")]
        {
            Ok(())
        }
    }

    #[cfg(target_os = "android")]
    {
        let _ = (_app, pending, expected_version);
        Err("O atualizador desktop não está disponível no Android.".to_string())
    }
}
