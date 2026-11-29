//! Comandos do atualizador desktop.
//! A instalação só começa após confirmação explícita no frontend.

use serde::Serialize;
use std::sync::Mutex;
use tauri::{AppHandle, State};

#[cfg(not(target_os = "android"))]
use tauri_plugin_updater::{Update, UpdaterExt};

#[cfg(not(target_os = "android"))]
#[derive(Default)]
pub struct PendingUpdate(Mutex<Option<(String, Update)>>);

#[cfg(target_os = "android")]
#[derive(Default)]
pub struct PendingUpdate;

#[cfg(not(target_os = "android"))]
const STABLE_ENDPOINT: &str =
    "https://github.com/doidera148-prog/CineHub/releases/latest/download/latest.json";
#[cfg(not(target_os = "android"))]
const BETA_ENDPOINT: &str =
    "https://github.com/doidera148-prog/CineHub/releases/download/beta/latest.json";

#[cfg(not(target_os = "android"))]
fn updater_endpoint(channel: &str) -> Result<&'static str, String> {
    match channel {
        "stable" => Ok(STABLE_ENDPOINT),
        "beta" => Ok(BETA_ENDPOINT),
        _ => Err("Canal de atualização inválido. Escolha stable ou beta.".to_string()),
    }
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct DesktopUpdateInfo {
    pub current_version: String,
    pub version: String,
    pub date: Option<String>,
    pub body: Option<String>,
    pub channel: String,
}

#[tauri::command]
pub async fn check_desktop_update(
    app: AppHandle,
    pending: State<'_, PendingUpdate>,
    channel: String,
) -> Result<Option<DesktopUpdateInfo>, String> {
    #[cfg(not(target_os = "android"))]
    {
        let endpoint = updater_endpoint(&channel)?
            .parse::<url::Url>()
            .map_err(|error| format!("Endpoint de atualização inválido: {error}"))?;
        let updater = app
            .updater_builder()
            .endpoints(vec![endpoint])
            .map_err(|error| format!("Endpoint de atualização recusado: {error}"))?
            .build()
            .map_err(|error| format!("Não foi possível iniciar o atualizador: {error}"))?;
        let update = updater
            .check()
            .await
            .map_err(|error| format!("Falha ao consultar o canal {channel}: {error}"))?;

        let info = update.as_ref().map(|update| DesktopUpdateInfo {
            current_version: update.current_version.clone(),
            version: update.version.clone(),
            date: update.date.as_ref().map(ToString::to_string),
            body: update.body.clone(),
            channel: channel.clone(),
        });

        *pending
            .0
            .lock()
            .map_err(|_| "Estado do atualizador indisponível.".to_string())? =
            update.map(|update| (channel, update));

        Ok(info)
    }

    #[cfg(target_os = "android")]
    {
        let _ = (app, pending, channel);
        Err("O atualizador desktop não está disponível no Android.".to_string())
    }
}

#[tauri::command]
pub async fn install_desktop_update(
    _app: AppHandle,
    pending: State<'_, PendingUpdate>,
    expected_version: String,
    channel: String,
) -> Result<(), String> {
    #[cfg(not(target_os = "android"))]
    {
        updater_endpoint(&channel)?;
        if expected_version.trim().is_empty() {
            return Err("Versão esperada inválida.".to_string());
        }

        let (pending_channel, update) = pending
            .0
            .lock()
            .map_err(|_| "Estado do atualizador indisponível.".to_string())?
            .take()
            .ok_or_else(|| "Nenhuma atualização pendente. Verifique novamente.".to_string())?;

        if pending_channel != channel {
            return Err(
                "O canal selecionado mudou. Verifique novamente antes de instalar.".to_string(),
            );
        }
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
        let _ = (_app, pending, expected_version, channel);
        Err("O atualizador desktop não está disponível no Android.".to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn desktop_updater_accepts_only_supported_channels() {
        assert_eq!(updater_endpoint("stable"), Ok(STABLE_ENDPOINT));
        assert_eq!(updater_endpoint("beta"), Ok(BETA_ENDPOINT));
        assert!(updater_endpoint("dev").is_err());
        assert!(updater_endpoint("Stable").is_err());
        assert!(updater_endpoint("").is_err());
    }

    #[test]
    fn desktop_channels_use_separate_manifest_locations() {
        assert_ne!(STABLE_ENDPOINT, BETA_ENDPOINT);
        assert!(STABLE_ENDPOINT.contains("/releases/latest/download/"));
        assert!(BETA_ENDPOINT.contains("/releases/download/beta/"));
    }
}
