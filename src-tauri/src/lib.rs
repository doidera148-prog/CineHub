//! CineHub: aplicativo de streaming compatível com os addons do Stremio.
//!
//! O backend (este crate) fala com os addons pelo protocolo do Stremio e expõe comandos
//! que a interface web chama via `invoke`. Roda no Windows, macOS, Linux, Android e Google TV.

#[cfg(target_os = "android")]
mod android_bridge;
pub mod commands;
pub mod diag;
pub mod image_proxy;
pub mod kodi;
pub mod media_proxy;
pub mod player;
pub mod skip;
pub mod torrent;
pub mod updater_commands;

use std::path::PathBuf;
use std::sync::Arc;

use tauri::Manager;
use tokio::sync::{watch, Mutex, RwLock};

pub use cinehub_core::{addon, store};

use addon::Installed;

pub struct AppState {
    pub http: reqwest::Client,
    /// Cliente para legendas: não segue redirecionamentos automáticos (validados à parte).
    pub sub_http: reqwest::Client,
    pub cache: Arc<addon::Cache>,
    pub addons: RwLock<Vec<Installed>>,
    /// Cancelamento explícito das chamadas de catálogo iniciadas pela interface.
    pub catalog_requests: Mutex<std::collections::HashMap<String, watch::Sender<bool>>>,
    pub store_path: PathBuf,
    /// Motor de torrent. `None` se ele não puder ser iniciado: o resto do app segue funcionando.
    pub torrent: Option<Arc<torrent::TorrentEngine>>,
    /// Tarefa do servidor HTTP local, mantida para shutdown e observação do resultado.
    pub torrent_server: Option<Arc<torrent::TorrentServerTask>>,
    /// Garante que as gravações de addons.json aconteçam uma de cada vez.
    pub save_lock: tokio::sync::Mutex<()>,
    /// Proxy HTTP progressivo, iniciado sob demanda e restrito ao loopback.
    pub media_proxy: tokio::sync::OnceCell<Result<Arc<media_proxy::MediaProxy>, String>>,
    /// Proxy de imagens independente do ciclo de vida do player.
    pub image_proxy: tokio::sync::OnceCell<Result<Arc<image_proxy::ImageProxy>, String>>,
}

/// Addons padrão instalados automaticamente quando ainda não estão na lista.
#[cfg(not(target_os = "android"))]
const DEFAULT_ADDON: &str = "https://v3-cinemeta.strem.io/manifest.json";
#[cfg(not(target_os = "android"))]
const DEFAULT_ANIME_ADDON: &str = "https://animestream-addon.keypop3750.workers.dev/manifest.json";
#[cfg(not(target_os = "android"))]
const LEGACY_DEFAULT_ANIME_ADDONS: &[&str] = &[
    "https://victorgveloso.github.io/animes-season-addon/manifest.json",
    "https://1fe84bc728af-stremio-anime-catalogs.baby-beamup.club/%7B%22cinemeta%22%3A%22on%22%2C%22search%22%3A%22on%22%2C%22myanimelist_top-all-time%22%3A%22on%22%2C%22myanimelist_top-airing%22%3A%22on%22%2C%22myanimelist_popular%22%3A%22on%22%2C%22myanimelist_most-favorited%22%3A%22on%22%2C%22anilist_trending-now%22%3A%22on%22%2C%22anilist_popular-this-season%22%3A%22on%22%2C%22anilist_upcoming-next-season%22%3A%22on%22%2C%22anilist_all-time-popular%22%3A%22on%22%2C%22anilist_top-anime%22%3A%22on%22%2C%22kitsu_top-airing%22%3A%22on%22%2C%22kitsu_most-popular%22%3A%22on%22%2C%22kitsu_highest-rated%22%3A%22on%22%2C%22kitsu_newest%22%3A%22on%22%2C%22anisearch_top-all-time%22%3A%22on%22%2C%22anisearch_trending%22%3A%22on%22%2C%22anisearch_popular%22%3A%22on%22%2C%22livechart_popular%22%3A%22on%22%7D/manifest.json",
    "https://1fe84bc728af-stremio-anime-catalogs.baby-beamup.club/%7B%22search%22%3A%22on%22%7D/manifest.json",
    "https://1fe84bc728af-stremio-anime-catalogs.baby-beamup.club/%7B%22cinemeta%22%3A%22on%22%2C%22search%22%3A%22on%22%2C%22myanimelist_top-all-time%22%3A%22on%22%2C%22myanimelist_top-airing%22%3A%22on%22%2C%22myanimelist_popular%22%3A%22on%22%2C%22myanimelist_most-favorited%22%3A%22on%22%2C%22anilist_trending-now%22%3A%22on%22%2C%22anilist_popular-this-season%22%3A%22on%22%2C%22anilist_upcoming-next-season%22%3A%22on%22%2C%22anilist_all-time-popular%22%3A%22on%22%2C%22anilist_top-anime%22%3A%22on%22%2C%22kitsu_top-airing%22%3A%22on%22%2C%22kitsu_most-popular%22%3A%22on%22%2C%22kitsu_highest-rated%22%3A%22on%22%2C%22kitsu_newest%22%3A%22on%22%2C%22anisearch_top-all-time%22%3A%22on%22%2C%22anisearch_trending%22%3A%22on%22%2C%22anisearch_popular%22%3A%22on%22%2C%22livechart_popular%22%3A%22on%22%2C%22notifymoe_airing-now%22%3A%22on%22%7D/manifest.json",
];
#[cfg(not(target_os = "android"))]
const DEFAULT_TORRENTIO_ADDON: &str = "https://torrentio.strem.fun/manifest.json";

/// Confere o contrato mínimo do AnimeStream antes de remover o addon anterior.
#[cfg(not(target_os = "android"))]
fn valid_default_anime_manifest(manifest: &addon::Manifest) -> bool {
    let has_resource = |name: &str| {
        manifest.resources.iter().any(|resource| match resource {
            addon::Resource::Name(resource_name) => resource_name == name,
            addon::Resource::Detailed(detail) => detail.name == name,
        })
    };

    manifest.id == "community.animestream"
        && !manifest.version.trim().is_empty()
        && manifest.types.iter().any(|kind| kind == "anime")
        && has_resource("catalog")
        && has_resource("meta")
        && manifest
            .catalogs
            .iter()
            .any(|catalog| catalog.kind == "anime")
}

/// Atualiza a instalação padrão e remove somente URLs legadas explicitamente conhecidas.
/// A função só é chamada depois que o novo manifesto foi baixado e validado.
#[cfg(not(target_os = "android"))]
fn upsert_default_addon(
    list: &mut Vec<Installed>,
    addon_url: &str,
    manifest: addon::Manifest,
    legacy_urls: &[&str],
) -> bool {
    let mut changed = false;
    for legacy_url in legacy_urls {
        let previous_len = list.len();
        list.retain(|installed| installed.transport_url != *legacy_url);
        changed |= list.len() != previous_len;
    }

    if let Some(installed) = list
        .iter_mut()
        .find(|installed| installed.transport_url == addon_url)
    {
        // O provedor pode alterar recursos, tipos e prefixos sem incrementar a versão.
        // Atualizar o manifesto completo evita manter filtros de compatibilidade obsoletos.
        if installed.manifest != manifest {
            installed.manifest = manifest;
            changed = true;
        }
    } else {
        list.push(Installed {
            transport_url: addon_url.into(),
            manifest,
        });
        changed = true;
    }
    changed
}

/// Instala um addon padrão com novas tentativas (espera crescente), pois a rede pode não
/// estar pronta logo ao abrir o app. A verificação é individual para não sobrescrever addons
/// instalados pelo usuário nem duplicar uma instalação existente.
#[cfg(not(target_os = "android"))]
async fn install_default_addon(
    handle: tauri::AppHandle,
    addon_url: &'static str,
    addon_name: &'static str,
    legacy_urls: &'static [&'static str],
) {
    let state = handle.state::<AppState>();
    let mut delay = std::time::Duration::from_secs(2);
    for attempt in 1..=5 {
        match addon::fetch_manifest(&state.http, addon_url).await {
            Ok(manifest) => {
                if addon_url == DEFAULT_ANIME_ADDON && !valid_default_anime_manifest(&manifest) {
                    eprintln!("{addon_name}: manifesto não corresponde ao contrato esperado; migração preservada.");
                    tokio::time::sleep(delay).await;
                    delay *= 2;
                    continue;
                }
                let _save = state.save_lock.lock().await;
                let mut snapshot = state.addons.read().await.clone();
                let changed = upsert_default_addon(&mut snapshot, addon_url, manifest, legacy_urls);
                if !changed {
                    return;
                }
                match store::save(&state.store_path, &snapshot) {
                    Ok(()) => *state.addons.write().await = snapshot,
                    Err(error) => {
                        eprintln!("aviso: não consegui salvar os addons; estado em memória preservado: {error}");
                    }
                }
                return;
            }
            Err(e) => {
                eprintln!("{addon_name}: tentativa {attempt} falhou ({e}).");
                tokio::time::sleep(delay).await;
                delay *= 2;
            }
        }
    }
}

/// Esc global, só durante o vídeo (o player registra e solta o atalho). Não depende do foco.
#[cfg(not(target_os = "android"))]
fn desktop_shortcuts<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    use tauri_plugin_global_shortcut::ShortcutState;
    tauri_plugin_global_shortcut::Builder::new()
        .with_handler(|_app, _shortcut, event| {
            if matches!(event.state, ShortcutState::Pressed) {
                player::request_close();
            }
        })
        .build()
}

#[cfg(target_os = "android")]
fn desktop_shortcuts<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    tauri::plugin::Builder::new("desktop-shortcuts").build()
}

/// Atualizador assinado dos instaladores desktop. O atualizador Android permanece independente.
#[cfg(not(target_os = "android"))]
fn desktop_updater<R: tauri::Runtime>(
) -> tauri::plugin::TauriPlugin<R, tauri_plugin_updater::Config> {
    tauri_plugin_updater::Builder::new().build()
}

#[cfg(target_os = "android")]
fn desktop_updater<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    tauri::plugin::Builder::new("desktop-updater").build()
}

/// Diálogo nativo "Salvar como" (desktop). No Android não existe: o plugin fica de fora.
#[cfg(not(target_os = "android"))]
fn desktop_dialog<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    tauri_plugin_dialog::init()
}

#[cfg(target_os = "android")]
fn desktop_dialog<R: tauri::Runtime>() -> tauri::plugin::TauriPlugin<R> {
    tauri::plugin::Builder::new("desktop-dialog").build()
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    let app = tauri::Builder::default()
        .plugin(tauri_plugin_opener::init())
        .plugin(tauri_plugin_exoplayer::init())
        .plugin(tauri_plugin_android_updater::init())
        .plugin(desktop_updater())
        .plugin(desktop_shortcuts())
        .plugin(desktop_dialog())
        .setup(|app| {
            let data_dir = app.path().app_data_dir()?;
            let store_path = data_dir.join("addons.json");
            let installed = store::load(&store_path)?;
            #[cfg(not(target_os = "android"))]
            let needs_cinemeta =
                !installed.iter().any(|a| a.transport_url == DEFAULT_ADDON);
            // O manifesto padrão de anime pode mudar sem alterar a versão publicada.
            // Sempre o revalidamos em segundo plano; falhas de rede preservam a instalação local.
            let torrent_dir = data_dir.join("torrents");
            let (torrent, torrent_server) = match torrent::TorrentEngine::new(torrent_dir) {
                Ok(engine) => {
                    let engine = Arc::new(engine);
                    let server = torrent::TorrentServerTask::start(engine.clone());
                    (Some(engine), Some(server))
                }
                Err(e) => {
                    eprintln!("aviso: motor de torrent indisponível: {e}");
                    (None, None)
                }
            };

            app.manage(updater_commands::PendingUpdate::default());

            app.manage(AppState {
                http: addon::client(),
                sub_http: addon::client_no_redirect(),
                cache: Arc::new(addon::Cache::default()),
                addons: RwLock::new(installed),
                catalog_requests: Mutex::new(std::collections::HashMap::new()),
                store_path,
                torrent,
                torrent_server,
                save_lock: tokio::sync::Mutex::new(()),
                media_proxy: tokio::sync::OnceCell::new(),
                image_proxy: tokio::sync::OnceCell::new(),
            });

            #[cfg(target_os = "android")]
            android_bridge::initialize(app.handle().clone()).map_err(std::io::Error::other)?;

            // Addon persistence is owned by Kotlin on Android. Rust starts with the
            // persisted snapshot and exposes only the in-memory catalog consumer.
            #[cfg(not(target_os = "android"))]
            {
                // Addon persistence is owned by Kotlin on Android. Rust starts with the
                // persisted snapshot and exposes only the in-memory catalog consumer.
                if needs_cinemeta {
                    let handle = app.handle().clone();
                    tauri::async_runtime::spawn(install_default_addon(
                        handle,
                        DEFAULT_ADDON,
                        "Cinemeta",
                        &[],
                    ));
                }
                // Atualiza o AnimeStream em toda inicialização, sem bloquear a Home.
                // install_default_addon só remove URLs legadas após validar o novo manifesto.
                let handle = app.handle().clone();
                tauri::async_runtime::spawn(install_default_addon(
                    handle,
                    DEFAULT_ANIME_ADDON,
                    "AnimeStream",
                    LEGACY_DEFAULT_ANIME_ADDONS,
                ));
                // Atualiza o manifesto do Torrentio em segundo plano em cada inicialização.
                // A comparação integral evita manter types/idPrefixes/resources obsoletos.
                let handle = app.handle().clone();
                tauri::async_runtime::spawn(install_default_addon(
                    handle,
                    DEFAULT_TORRENTIO_ADDON,
                    "Torrentio",
                    &[],
                ));
                
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            commands::list_addons,
            commands::check_addon_manifest,
            commands::install_addon,
            commands::remove_addon,
            commands::home,
            commands::home_catalogs,
            commands::get_home_preferences,
            commands::save_home_preferences,
            commands::search,
            commands::catalog_page,
            commands::cancel_catalog_request,
            commands::meta,
            commands::streams,
            commands::subtitle,
            commands::media_proxy_url,
            commands::image_proxy_urls,
            commands::torrent_stats,
            commands::torrent_open,
            commands::torrent_select_file,
            commands::torrent_close,
            commands::save_export,
            commands::write_export,
            kodi::kodi_addons,
            kodi::kodi_browse,
            kodi::kodi_play,
            diag::log_event,
            diag::diagnostics_text,
            diag::save_diagnostics,
            player::player_play,
            player::player_set_geometry,
            player::player_composition_enabled,
            player::player_close,
            player::player_set_fullscreen,
            player::player_control,
            skip::skip_segments,
            updater_commands::check_desktop_update,
            updater_commands::install_desktop_update,
        ])
        .build(tauri::generate_context!())
        .expect("erro ao iniciar o CineHub");

    // O loop de eventos precisa aguardar o shutdown assíncrono antes de permitir
    // que o processo/Activity termine. O segundo ExitRequested, disparado por
    // app_handle.exit(), passa porque shutdown_complete já estará marcado.
    let shutdown_started = Arc::new(std::sync::atomic::AtomicBool::new(false));
    let shutdown_complete = Arc::new(std::sync::atomic::AtomicBool::new(false));
    app.run(move |app_handle, event| {
        if let tauri::RunEvent::ExitRequested { api, code, .. } = event {
            // O Tauri ignora prevent_exit para reinício; não atrapalhamos esse fluxo.
            if code == Some(tauri::RESTART_EXIT_CODE) {
                let server = app_handle.state::<AppState>().torrent_server.clone();
                if let Some(server) = server {
                    server.request_shutdown();
                }
                return;
            }
            if shutdown_complete.load(std::sync::atomic::Ordering::Acquire) {
                return;
            }
            api.prevent_exit();
            if shutdown_started
                .compare_exchange(
                    false,
                    true,
                    std::sync::atomic::Ordering::AcqRel,
                    std::sync::atomic::Ordering::Acquire,
                )
                .is_err()
            {
                return;
            }
            let handle = app_handle.clone();
            let exit_code = code.unwrap_or(0);
            let completed = shutdown_complete.clone();
            tauri::async_runtime::spawn(async move {
                let server = handle.state::<AppState>().torrent_server.clone();
                if let Some(server) = server {
                    if let Err(error) = server.shutdown().await {
                        eprintln!("aviso: encerramento do servidor torrent: {error}");
                    }
                }
                completed.store(true, std::sync::atomic::Ordering::Release);
                handle.exit(exit_code);
            });
        }
    });
}

#[cfg(all(test, not(target_os = "android")))]
mod anime_default_tests {
    use super::*;

    fn fixture_addon(url: &str) -> Installed {
        Installed {
            transport_url: url.into(),
            manifest: addon::Manifest {
                id: "test.addon".into(),
                version: "1.0.0".into(),
                name: "Addon de teste".into(),
                description: None,
                logo: None,
                types: Vec::new(),
                id_prefixes: None,
                resources: Vec::new(),
                catalogs: Vec::new(),
            },
        }
    }

    fn fixture_manifest() -> addon::Manifest {
        addon::Manifest {
            id: "community.animestream".into(),
            version: "1.6.0".into(),
            name: "AnimeStream".into(),
            description: None,
            logo: None,
            types: vec!["anime".into(), "series".into(), "movie".into()],
            id_prefixes: Some(vec!["tt".into(), "kitsu".into(), "mal".into()]),
            resources: vec![
                addon::Resource::Name("catalog".into()),
                addon::Resource::Detailed(addon::ResourceDetail {
                    name: "meta".into(),
                    types: Some(vec!["series".into(), "movie".into(), "anime".into()]),
                    id_prefixes: Some(vec!["tt".into(), "kitsu".into(), "mal".into()]),
                }),
            ],
            catalogs: vec![addon::CatalogDef {
                kind: "anime".into(),
                id: "anime-top-rated".into(),
                name: Some("Top Rated".into()),
                extra: Vec::new(),
            }],
        }
    }

    #[test]
    fn animestream_manifest_must_match_contract_before_migration() {
        let manifest = fixture_manifest();
        assert!(valid_default_anime_manifest(&manifest));

        let mut wrong_id = manifest.clone();
        wrong_id.id = "unexpected.addon".into();
        assert!(!valid_default_anime_manifest(&wrong_id));

        let mut without_meta = manifest.clone();
        without_meta.resources.retain(|resource| {
            !matches!(
                resource,
                addon::Resource::Detailed(detail) if detail.name == "meta"
            )
        });
        assert!(!valid_default_anime_manifest(&without_meta));

        let mut without_anime_catalog = manifest;
        without_anime_catalog.catalogs.clear();
        assert!(!valid_default_anime_manifest(&without_anime_catalog));
    }

    #[test]
    fn animestream_migration_replaces_legacy_urls_and_preserves_custom_addons() {
        assert!(
            !DEFAULT_ANIME_ADDON.contains("notifymoe_airing-now"),
            "o manifesto padrão Rust não deve reativar o catálogo Notify.Moe desatualizado"
        );
        let custom_url = "https://custom.example/manifest.json";
        let mut installed: Vec<_> = LEGACY_DEFAULT_ANIME_ADDONS
            .iter()
            .map(|url| fixture_addon(url))
            .collect();
        installed.push(fixture_addon(custom_url));

        let changed = upsert_default_addon(
            &mut installed,
            DEFAULT_ANIME_ADDON,
            fixture_manifest(),
            LEGACY_DEFAULT_ANIME_ADDONS,
        );

        assert!(changed);
        assert_eq!(installed.len(), 2);
        assert!(installed
            .iter()
            .any(|item| item.transport_url == DEFAULT_ANIME_ADDON));
        assert!(installed
            .iter()
            .any(|item| item.transport_url == custom_url));
        assert!(!installed
            .iter()
            .any(|item| LEGACY_DEFAULT_ANIME_ADDONS.contains(&item.transport_url.as_str())));
    }

    #[test]
    fn default_addon_refresh_updates_manifest_even_when_version_is_unchanged() {
        let mut installed = vec![fixture_addon(DEFAULT_TORRENTIO_ADDON)];
        let mut refreshed = fixture_manifest();
        refreshed.id = installed[0].manifest.id.clone();
        refreshed.version = installed[0].manifest.version.clone();
        refreshed
            .resources
            .push(addon::Resource::Name("stream".into()));

        assert!(upsert_default_addon(
            &mut installed,
            DEFAULT_TORRENTIO_ADDON,
            refreshed.clone(),
            &[],
        ));
        assert_eq!(installed.len(), 1);
        assert_eq!(installed[0].manifest.resources, refreshed.resources);
        assert!(!upsert_default_addon(
            &mut installed,
            DEFAULT_TORRENTIO_ADDON,
            refreshed,
            &[],
        ));
    }

    #[test]
    fn animestream_default_migration_is_idempotent() {
        let mut installed = vec![Installed {
            transport_url: DEFAULT_ANIME_ADDON.into(),
            manifest: fixture_manifest(),
        }];
        assert!(!upsert_default_addon(
            &mut installed,
            DEFAULT_ANIME_ADDON,
            fixture_manifest(),
            LEGACY_DEFAULT_ANIME_ADDONS,
        ));
        assert_eq!(installed.len(), 1);
    }

    #[test]
    fn animestream_manifest_supports_all_declared_metadata_id_prefixes() {
        let installed = Installed {
            transport_url: DEFAULT_ANIME_ADDON.into(),
            manifest: fixture_manifest(),
        };
        for (kind, id) in [
            ("anime", "tt123"),
            ("series", "kitsu-456"),
            ("movie", "mal-789"),
        ] {
            assert!(installed.supports("meta", kind, id));
        }
        assert!(!installed.supports("stream", "series", "tt123"));
    }

    #[test]
    fn animestream_migration_updates_an_existing_default_manifest_version() {
        let mut installed = vec![fixture_addon(DEFAULT_ANIME_ADDON)];
        assert!(upsert_default_addon(
            &mut installed,
            DEFAULT_ANIME_ADDON,
            fixture_manifest(),
            LEGACY_DEFAULT_ANIME_ADDONS,
        ));
        assert_eq!(installed.len(), 1);
        assert_eq!(installed[0].manifest.id, "community.animestream");
        assert_eq!(installed[0].manifest.version, "1.6.0");
    }
}
