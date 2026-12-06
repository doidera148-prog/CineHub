//! Motor BitTorrent e servidor HTTP local com suporte a solicitações Range.

use std::{
    collections::{HashMap, HashSet},
    path::{Path, PathBuf},
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Mutex,
    },
    time::Duration,
};

use axum::{
    body::Body,
    extract::{Path as AxumPath, State},
    http::{header, HeaderMap, Response, StatusCode},
    routing::get,
    Router,
};
use librqbit::{
    api::TorrentIdOrHash, AddTorrent, AddTorrentOptions, ConnectionOptions, DhtSessionConfig,
    Magnet, ManagedTorrent, PeerConnectionOptions, Session, SessionOptions,
};
use serde::Serialize;
use tauri::async_runtime::JoinHandle;
use tokio::{
    io::{AsyncReadExt, AsyncSeekExt},
    sync::{watch, OnceCell, RwLock},
};
use tokio_util::io::ReaderStream;
use url::Url;
use uuid::Uuid;

const MAX_TORRENT_BYTES: usize = 8 * 1024 * 1024;
const PEER_BLOCKLIST_FILE: &str = "torrent-peer-blocklist.txt";
const MAX_MAGNET_BYTES: usize = 16 * 1024;
const MAX_MAGNET_TRACKERS: usize = 16;
const OPEN_TIMEOUT: Duration = Duration::from_secs(90);
/// Limita a espera por uma operação do player/torrent que ainda detém o estado ativo.
const SHUTDOWN_ACTIVE_LOCK_TIMEOUT: Duration = Duration::from_secs(5);
/// Bound individual range reads to keep seeks/buffering responsive on low-memory devices.
const MAX_RANGE_BYTES: u64 = 8 * 1024 * 1024;

#[derive(Clone)]
struct StreamFile {
    torrent: Arc<ManagedTorrent>,
    file_index: usize,
    size: u64,
    mime_type: &'static str,
    videos: Vec<Candidate>,
}

/// Um arquivo de vídeo dentro do torrent, para a interface escolher episódio ou idioma.
#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct VideoFile {
    pub index: usize,
    pub name: String,
    pub size_bytes: u64,
}

impl From<&Candidate> for VideoFile {
    fn from(c: &Candidate) -> Self {
        Self {
            index: c.index,
            name: c.name.clone(),
            size_bytes: c.size,
        }
    }
}

#[derive(Clone)]
struct HttpState {
    files: Arc<RwLock<HashMap<String, StreamFile>>>,
}

pub struct TorrentEngine {
    session: OnceCell<Arc<Session>>,
    download_dir: PathBuf,
    peer_blocklist_url: String,
    files: Arc<RwLock<HashMap<String, StreamFile>>>,
    active: tokio::sync::Mutex<Option<usize>>,
    listener: Mutex<Option<std::net::TcpListener>>,
    base_url: String,
    server_failed: Arc<AtomicBool>,
    shutdown_tx: watch::Sender<bool>,
    pending_cleanup: Mutex<HashSet<usize>>,
}

/// Mantém a tarefa do servidor observável e oferece encerramento idempotente.
pub struct TorrentServerTask {
    engine: Arc<TorrentEngine>,
    task: tokio::sync::Mutex<Option<JoinHandle<Result<(), String>>>>,
    shutdown_lock: tokio::sync::Mutex<()>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TorrentNetworkStats {
    pub active: bool,
    pub state: String,
    pub download_speed_bytes: u64,
    pub upload_speed_bytes: u64,
    pub peers: usize,
    pub peers_seen: usize,
    pub downloaded_bytes: u64,
    pub total_bytes: u64,
    pub error: Option<String>,
}

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TorrentPlayback {
    pub token: String,
    pub stream_url: String,
    pub name: String,
    pub file_name: String,
    pub mime_type: String,
    pub size_bytes: u64,
    pub videos: Vec<VideoFile>,
}

#[derive(Debug, Clone, PartialEq)]
struct Candidate {
    index: usize,
    name: String,
    size: u64,
    mime: &'static str,
}

struct Plan {
    name: String,
    file_index: usize,
    file_name: String,
    size: u64,
    mime: &'static str,
    videos: Vec<Candidate>,
}

/// Orçamento conservador para o único torrent ativo suportado pelo CineHub.
///
/// peer_limit é por torrent; o app serializa aberturas e mantém apenas um torrent ativo.
/// A janela limita solicitações de blocos pendentes por peer, reduzindo memória em trânsito
/// e a latência de seek em TV Boxes. runtime_worker_threads limita o pool bloqueante interno
/// do librqbit, não as threads do runtime Tokio/Tauri.
/// Deriva um namespace de armazenamento exclusivamente do infohash validado.
/// O nome do torrent não é identidade: releases diferentes podem compartilhar nome e arquivos.
fn torrent_storage_subfolder(add: &AddTorrent<'_>) -> Result<String, String> {
    let key = match add {
        AddTorrent::Url(url) => {
            let magnet = Magnet::parse(url.as_ref())
                .map_err(|error| format!("magnet sem infohash válido: {error:#}"))?;
            if let Some(info_hash) = magnet.as_id20() {
                format!("btih-{}", info_hash.as_string())
            } else if let Some(info_hash) = magnet.as_id32() {
                format!("btmh-{}", info_hash.as_string())
            } else {
                return Err("magnet sem infohash suportado".into());
            }
        }
        AddTorrent::TorrentFileBytes(bytes) => {
            let metadata = librqbit::torrent_from_bytes(bytes.as_ref())
                .map_err(|error| format!("arquivo torrent inválido: {error}"))?;
            format!("btih-{}", metadata.info_hash.as_string())
        }
    };

    // O valor é hexadecimal produzido pelo parser, nunca um caminho vindo do addon.
    Ok(key)
}

/// Remove trackers que possam alcançar redes privadas. Trackers UDP com hostname
/// são resolvidos e fixados em um IP público para evitar uma segunda resolução vulnerável.
async fn sanitize_tracker_url(raw: &str) -> Option<String> {
    let mut url = Url::parse(raw).ok()?;
    if !matches!(url.scheme(), "udp" | "http" | "https")
        || !url.username().is_empty()
        || url.password().is_some()
        || url.fragment().is_some()
    {
        return None;
    }

    let host = url.host_str()?;
    let host = host.trim_start_matches('[').trim_end_matches(']');
    let port = url.port_or_known_default()?;
    if let Ok(ip) = host.parse::<std::net::IpAddr>() {
        return crate::addon::ip_is_public(ip).then(|| url.to_string());
    }

    // HTTP(S) trackers would need the original Host/SNI while pinning DNS. librqbit's
    // internal tracker client does not expose that mapping, so hostname-based HTTP(S)
    // trackers are dropped rather than validated and then resolved again.
    if url.scheme() != "udp" {
        return None;
    }

    let resolved = tokio::time::timeout(
        Duration::from_secs(2),
        tokio::net::lookup_host((host, port)),
    )
    .await
    .ok()?
    .ok()?
    .map(|address| address.ip())
    .collect::<Vec<_>>();
    if resolved.is_empty() || resolved.iter().any(|ip| !crate::addon::ip_is_public(*ip)) {
        return None;
    }

    let pinned = resolved.first()?;
    let pinned_host = match pinned {
        std::net::IpAddr::V4(ip) => ip.to_string(),
        std::net::IpAddr::V6(ip) => format!("[{ip}]"),
    };
    url.set_host(Some(&pinned_host)).ok()?;
    Some(url.to_string())
}

/// Sanitiza apenas os parâmetros `tr`; os demais campos do magnet são preservados.
async fn sanitize_magnet_trackers(raw: &str) -> Result<String, String> {
    let mut magnet = Url::parse(raw).map_err(|_| "magnet inválido".to_string())?;
    if magnet.scheme() != "magnet" {
        return Err("esquema magnet inválido".into());
    }

    let pairs = magnet
        .query_pairs()
        .map(|(key, value)| (key.into_owned(), value.into_owned()))
        .collect::<Vec<_>>();
    let mut sanitized = Vec::with_capacity(pairs.len());
    let mut tracker_checks = Vec::new();

    for (key, value) in pairs {
        if key != "tr" {
            sanitized.push((key, value));
            continue;
        }
        if tracker_checks.len() >= MAX_MAGNET_TRACKERS {
            continue;
        }
        tracker_checks.push(async move {
            sanitize_tracker_url(&value)
                .await
                .map(|tracker| (key, tracker))
        });
    }

    sanitized.extend(
        futures::future::join_all(tracker_checks)
            .await
            .into_iter()
            .flatten(),
    );

    let mut query = magnet.query_pairs_mut();
    query.clear();
    for (key, value) in sanitized {
        query.append_pair(&key, &value);
    }
    drop(query);
    Ok(magnet.to_string())
}

/// Grava a blocklist embarcada em disco local para que librqbit a carregue via file://
/// sem depender de um serviço externo ou de rede durante a inicialização.
fn prepare_peer_blocklist(download_dir: &Path) -> Result<String, String> {
    let parent = download_dir.parent().unwrap_or(download_dir);
    let parent = std::fs::canonicalize(parent)
        .map_err(|error| format!("diretório da blocklist torrent: {error}"))?;
    let path = parent.join(PEER_BLOCKLIST_FILE);
    std::fs::write(
        &path,
        include_str!("../resources/torrent-peer-blocklist.txt"),
    )
    .map_err(|error| format!("não foi possível gravar a blocklist torrent: {error}"))?;
    Url::from_file_path(&path)
        .map(|url| url.to_string())
        .map_err(|_| "não foi possível converter a blocklist torrent para file://".into())
}

/// A sobrescrita só é permitida dentro do diretório exclusivo do infohash.
fn torrent_add_options(add: &AddTorrent<'_>) -> Result<AddTorrentOptions, String> {
    Ok(AddTorrentOptions {
        overwrite: true,
        sub_folder: Some(torrent_storage_subfolder(add)?),
        ..AddTorrentOptions::default()
    })
}

fn torrent_session_options(blocklist_url: String) -> SessionOptions {
    SessionOptions {
        blocklist_url: Some(blocklist_url),
        disable_local_service_discovery: true,
        dht: Some(DhtSessionConfig {
            persistence: None,
            ..DhtSessionConfig::default()
        }),
        peer_limit: Some(16),
        concurrent_init_limit: Some(1),
        runtime_worker_threads: Some(2),
        connect: Some(ConnectionOptions {
            peer_opts: Some(PeerConnectionOptions {
                max_request_window: Some(32),
                ..PeerConnectionOptions::default()
            }),
            ..ConnectionOptions::default()
        }),
        ..SessionOptions::default()
    }
}

impl TorrentEngine {
    pub fn new(download_dir: PathBuf) -> Result<Self, String> {
        // Nunca apague recursivamente o diretório recebido: ele fica sob app_data_dir
        // e pode conter arquivos que o usuário espera preservar após uma reinicialização.
        // Encerrar a sessão librqbit não é uma política de remoção dos arquivos baixados.
        std::fs::create_dir_all(&download_dir).map_err(|e| format!("pasta de torrents: {e}"))?;
        let peer_blocklist_url = prepare_peer_blocklist(&download_dir)?;
        let listener = std::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0))
            .map_err(|e| format!("não foi possível iniciar o servidor de mídia: {e}"))?;
        listener
            .set_nonblocking(true)
            .map_err(|e| format!("não foi possível configurar servidor de mídia: {e}"))?;
        let addr = listener
            .local_addr()
            .map_err(|e| format!("endereço do servidor de mídia: {e}"))?;

        let (shutdown_tx, _) = watch::channel(false);
        Ok(Self {
            session: OnceCell::new(),
            download_dir,
            peer_blocklist_url,
            files: Arc::new(RwLock::new(HashMap::new())),
            active: tokio::sync::Mutex::new(None),
            listener: Mutex::new(Some(listener)),
            base_url: format!("http://{addr}"),
            server_failed: Arc::new(AtomicBool::new(false)),
            shutdown_tx,
            pending_cleanup: Mutex::new(HashSet::new()),
        })
    }

    /// Solicita o encerramento do servidor sem bloquear a thread chamadora.
    pub fn request_shutdown(&self) {
        self.shutdown_tx.send_replace(true);
    }

    fn is_shutting_down(&self) -> bool {
        *self.shutdown_tx.borrow()
    }

    /// Registra IDs cuja limpeza compensatória falhou, para nova tentativa no shutdown.
    async fn delete_or_track(&self, session: &Session, id: usize) -> Result<(), String> {
        track_cleanup_with(&self.pending_cleanup, id, || async {
            session
                .delete(TorrentIdOrHash::Id(id), true)
                .await
                .map_err(|error| format!("{error:#}"))
        })
        .await
    }

    /// Repete a limpeza dos torrents órfãos conhecidos sem tocar no torrent ativo.
    async fn retry_pending_cleanup(&self, session: &Session) -> Result<(), String> {
        retry_pending_cleanup_with(&self.pending_cleanup, |id| async move {
            session
                .delete(TorrentIdOrHash::Id(id), true)
                .await
                .map_err(|error| format!("{error:#}"))
        })
        .await
    }

    /// Para as tarefas internas da sessão librqbit, mesmo se a remoção de um
    /// torrent tiver falhado ou o mutex ativo tiver excedido o timeout.
    async fn stop_session(&self) {
        if let Some(session) = self.session.get() {
            session.stop().await;
        }
    }

    /// Remove o torrent ativo depois que o listener deixou de aceitar requisições.
    async fn shutdown_active_torrent(&self) -> Result<(), String> {
        self.shutdown_active_torrent_with_lock_timeout(SHUTDOWN_ACTIVE_LOCK_TIMEOUT)
            .await
    }

    async fn shutdown_active_torrent_with_lock_timeout(
        &self,
        lock_timeout: Duration,
    ) -> Result<(), String> {
        // Uma abertura pode aguardar até OPEN_TIMEOUT. Não deixe o encerramento
        // do aplicativo preso indefinidamente esperando o mutex dessa operação.
        let mut active = tokio::time::timeout(lock_timeout, self.active.lock())
            .await
            .map_err(|_| {
                "operação de torrent ainda está em andamento; shutdown excedeu o limite de espera e preservou o estado ativo".to_string()
            })?;
        let Some(id) = *active else {
            self.files.write().await.clear();
            if self
                .pending_cleanup
                .lock()
                .map_err(|_| "registro de limpeza pendente indisponível".to_string())?
                .is_empty()
            {
                return Ok(());
            }
            let session = self.session().await?;
            return self.retry_pending_cleanup(&session).await;
        };
        let session = self.session().await?;
        delete_torrent_with_retry(&session, id)
            .await
            .map_err(|error| format!("não foi possível encerrar o torrent ativo: {error}"))?;
        *active = None;
        // Só invalida o estado local depois que a exclusão foi confirmada.
        self.files.write().await.clear();
        self.retry_pending_cleanup(&session).await
    }

    /// The local media endpoint binds only to loopback; stream URLs include a random token.
    pub async fn serve(self: Arc<Self>) -> Result<(), String> {
        let listener = self
            .listener
            .lock()
            .map_err(|_| "estado do servidor indisponível".to_string())?
            .take()
            .ok_or_else(|| "servidor de mídia já iniciado".to_string())?;
        let listener = tokio::net::TcpListener::from_std(listener)
            .map_err(|e| format!("listener do servidor de mídia: {e}"))?;
        let router = Router::new()
            .route("/stream/{token}", get(stream_file).head(head_stream_file))
            .with_state(HttpState {
                files: self.files.clone(),
            });
        let shutdown_rx = self.shutdown_tx.subscribe();
        let result = serve_router(listener, router, shutdown_rx).await;
        if result.is_err() {
            self.server_failed.store(true, Ordering::Relaxed);
        }
        result
    }

    async fn session(&self) -> Result<Arc<Session>, String> {
        self.session
            .get_or_try_init(|| async {
                let opts = torrent_session_options(self.peer_blocklist_url.clone());
                Session::new_with_opts(self.download_dir.clone(), opts)
                    .await
                    .map_err(|e| format!("[torrent_session_init_failed] não foi possível iniciar o motor torrent: {e:#}"))
            })
            .await
            .cloned()
    }

    pub async fn add_magnet(
        &self,
        magnet: String,
        file_index: Option<usize>,
    ) -> Result<TorrentPlayback, String> {
        let magnet = magnet.trim();
        if !magnet.starts_with("magnet:?") || magnet.len() > MAX_MAGNET_BYTES {
            return Err("link magnet inválido ou grande demais".into());
        }
        let sanitized_magnet = sanitize_magnet_trackers(magnet).await?;
        self.open(AddTorrent::from_url(&sanitized_magnet), file_index)
            .await
    }

    pub async fn add_torrent_file(
        &self,
        bytes: Vec<u8>,
        file_index: Option<usize>,
    ) -> Result<TorrentPlayback, String> {
        if bytes.is_empty() || bytes.len() > MAX_TORRENT_BYTES {
            return Err("arquivo .torrent vazio ou maior que 8 MiB".into());
        }
        self.open(AddTorrent::from_bytes(bytes), file_index).await
    }

    async fn open(
        &self,
        add: AddTorrent<'_>,
        requested: Option<usize>,
    ) -> Result<TorrentPlayback, String> {
        if self.server_failed.load(Ordering::Relaxed) {
            return Err("o servidor de mídia parou; reinicie o CineHub".into());
        }
        if self.is_shutting_down() {
            return Err("o servidor de mídia está sendo encerrado; reinicie o CineHub".into());
        }
        let mut active = self.active.lock().await;
        if self.is_shutting_down() {
            return Err("o servidor de mídia está sendo encerrado; reinicie o CineHub".into());
        }
        let session = self.session().await?;

        // A identidade é calculada antes de consumir AddTorrent. Isso permite retomar
        // arquivos deixados por encerramento forçado sem compartilhar caminhos entre torrents.
        let add_options = torrent_add_options(&add)?;
        let added = wait_with_timeout(OPEN_TIMEOUT, session.add_torrent(add, Some(add_options)))
            .await
            .map_err(|_| {
                "[torrent_add_timeout] o torrent não respondeu a tempo (sem fontes ou sem conexão)"
                    .to_string()
            })?
            .map_err(|e| format!("[torrent_add_failed] não foi possível abrir o torrent: {e:#}"))?;
        let handle = added
            .into_handle()
            .ok_or_else(|| "o torrent não produziu um arquivo reproduzível".to_string())?;
        let id = handle.id();
        let mut shutdown_rx = self.shutdown_tx.subscribe();

        // Se o shutdown chegar durante a inicialização, interrompe a espera e
        // remove o torrent recém-adicionado antes de liberar o mutex ativo.
        let initialized = wait_or_shutdown(
            tokio::time::timeout(OPEN_TIMEOUT, handle.wait_until_initialized()),
            &mut shutdown_rx,
        )
        .await;
        let initialized = match initialized {
            Ok(result) => result,
            Err(()) => {
                let cleanup = self.delete_or_track(&session, id).await;
                return Err(match cleanup {
                    Ok(()) => "abertura cancelada porque o aplicativo está encerrando".into(),
                    Err(error) => format!(
                        "abertura cancelada durante a inicialização; não foi possível limpar o torrent: {error}"
                    ),
                });
            }
        };
        match initialized {
            Ok(Ok(())) => {}
            Ok(Err(e)) => {
                let cleanup = self.delete_or_track(&session, id).await;
                return Err(match cleanup {
                    Ok(()) => format!("[torrent_metadata_init_failed] não foi possível inicializar o torrent: {e:#}"),
                    Err(cleanup_error) => format!(
                        "não foi possível inicializar o torrent: {e:#}; a limpeza também falhou: {cleanup_error}"
                    ),
                });
            }
            Err(_) => {
                let cleanup = self.delete_or_track(&session, id).await;
                return Err(match cleanup {
                    Ok(()) => "[torrent_metadata_timeout] a inicialização do torrent demorou demais".into(),
                    Err(cleanup_error) => format!(
                        "a inicialização do torrent demorou demais; a limpeza também falhou: {cleanup_error}"
                    ),
                });
            }
        }

        let plan_result =
            wait_or_shutdown(prepare(&session, &handle, requested), &mut shutdown_rx).await;
        let plan = match plan_result {
            Err(()) => {
                if *active != Some(id) {
                    if let Err(error) = self.delete_or_track(&session, id).await {
                        return Err(format!(
                            "abertura cancelada durante a preparação; não foi possível limpar o torrent: {error}"
                        ));
                    }
                }
                return Err("abertura cancelada porque o aplicativo está encerrando".into());
            }
            Ok(Ok(plan)) => plan,
            Ok(Err(error)) => {
                if *active != Some(id) {
                    if let Err(cleanup_error) = self.delete_or_track(&session, id).await {
                        return Err(format!(
                            "{error}; não foi possível limpar o torrent incompleto: {cleanup_error}"
                        ));
                    }
                }
                return Err(format!("[torrent_prepare_failed] {error}"));
            }
        };

        if *shutdown_rx.borrow() {
            if *active != Some(id) {
                if let Err(error) = self.delete_or_track(&session, id).await {
                    return Err(format!(
                        "abertura cancelada; não foi possível limpar o torrent: {error}"
                    ));
                }
            }
            return Err("abertura cancelada porque o aplicativo está encerrando".into());
        }

        if let Some(previous) = *active {
            if previous != id {
                if let Err(error) = delete_torrent_with_retry(&session, previous).await {
                    let cleanup = self.delete_or_track(&session, id).await;
                    let detail = cleanup
                        .err()
                        .map(|cleanup_error| {
                            format!("; a limpeza do novo torrent também falhou: {cleanup_error}")
                        })
                        .unwrap_or_default();
                    return Err(format!(
                        "não foi possível encerrar o torrent anterior: {error}{detail}"
                    ));
                }
                // O torrent anterior já foi removido. Se o shutdown chegar
                // daqui em diante, o novo ID precisa representar o estado real.
                *active = None;
            }
        }

        let token = Uuid::new_v4().simple().to_string();
        {
            let mut files = self.files.write().await;
            if *shutdown_rx.borrow() {
                drop(files);
                if *active != Some(id) {
                    if let Err(error) = self.delete_or_track(&session, id).await {
                        *active = Some(id);
                        return Err(format!(
                            "abertura cancelada; limpeza pendente do torrent {id}: {error}"
                        ));
                    }
                }
                return Err("abertura cancelada porque o aplicativo está encerrando".into());
            }
            *active = Some(id);
            files.clear();
            files.insert(
                token.clone(),
                StreamFile {
                    torrent: handle,
                    file_index: plan.file_index,
                    size: plan.size,
                    mime_type: plan.mime,
                    videos: plan.videos.clone(),
                },
            );
        }

        Ok(TorrentPlayback {
            stream_url: format!("{}/stream/{token}", self.base_url),
            token,
            name: plan.name,
            file_name: plan.file_name,
            mime_type: plan.mime.into(),
            size_bytes: plan.size,
            videos: plan.videos.iter().map(VideoFile::from).collect(),
        })
    }

    /// Snapshot leve da atividade de rede do torrent atualmente aberto.
    pub async fn network_stats(&self) -> TorrentNetworkStats {
        let handle = {
            let files = self.files.read().await;
            files.values().next().map(|entry| entry.torrent.clone())
        };
        let Some(handle) = handle else {
            return TorrentNetworkStats {
                active: false,
                state: "inativo".into(),
                download_speed_bytes: 0,
                upload_speed_bytes: 0,
                peers: 0,
                peers_seen: 0,
                downloaded_bytes: 0,
                total_bytes: 0,
                error: None,
            };
        };
        let stats = handle.stats();
        let (download_speed_bytes, upload_speed_bytes, peers, peers_seen) = match &stats.live {
            Some(live) => (
                (live.download_speed.mbps.max(0.0) * 125_000.0) as u64,
                (live.upload_speed.mbps.max(0.0) * 125_000.0) as u64,
                live.snapshot.peer_stats.live as usize,
                live.snapshot.peer_stats.seen as usize,
            ),
            None => (0, 0, 0, 0),
        };
        TorrentNetworkStats {
            active: true,
            state: stats.state.to_string(),
            download_speed_bytes,
            upload_speed_bytes,
            peers,
            peers_seen,
            downloaded_bytes: stats.progress_bytes,
            total_bytes: stats.total_bytes,
            error: stats.error.clone(),
        }
    }

    /// Troca o arquivo que toca dentro de um torrent já aberto (outro episódio, outro idioma).
    pub async fn select_file(&self, token: &str, index: usize) -> Result<TorrentPlayback, String> {
        const GONE: &str = "o torrent não está mais aberto; abra de novo";
        // Serializa a troca de arquivo com abertura e encerramento da sessão.
        let _active = self.active.lock().await;
        if self.is_shutting_down() {
            return Err("o servidor de mídia está sendo encerrado; reinicie o CineHub".into());
        }
        let (torrent, videos) = {
            let files = self.files.read().await;
            let entry = files.get(token).ok_or(GONE)?;
            (entry.torrent.clone(), entry.videos.clone())
        };
        let chosen = pick_video(&videos, Some(index))?;
        let session = self.session().await?;
        session
            .update_only_files(&torrent, &HashSet::from([chosen.index]))
            .await
            .map_err(|e| format!("não foi possível selecionar o arquivo: {e:#}"))?;
        // Cada seleção recebe um token próprio e imutável. Assim, requisições HTTP
        // iniciadas para o episódio anterior nunca passam a ler o novo arquivo por engano.
        let next_token = Uuid::new_v4().simple().to_string();
        let mut files = self.files.write().await;
        files.remove(token).ok_or(GONE)?;
        files.insert(
            next_token.clone(),
            StreamFile {
                torrent: torrent.clone(),
                file_index: chosen.index,
                size: chosen.size,
                mime_type: chosen.mime,
                videos: videos.clone(),
            },
        );
        Ok(TorrentPlayback {
            stream_url: format!("{}/stream/{next_token}", self.base_url),
            token: next_token,
            name: torrent.name().unwrap_or_else(|| "Torrent".into()),
            file_name: chosen.name.clone(),
            mime_type: chosen.mime.into(),
            size_bytes: chosen.size,
            videos: videos.iter().map(VideoFile::from).collect(),
        })
    }

    /// Encerra a sessão ativa associada ao token e invalida imediatamente sua URL local.
    pub async fn close(&self, token: &str) -> Result<bool, String> {
        let mut active = self.active.lock().await;
        let file = {
            let mut files = self.files.write().await;
            files.remove(token)
        };
        let Some(file) = file else {
            return Ok(false);
        };
        let id = file.torrent.id();
        if *active != Some(id) {
            self.files.write().await.insert(token.to_string(), file);
            return Ok(false);
        }

        let session = match self.session().await {
            Ok(session) => session,
            Err(error) => {
                self.files.write().await.insert(token.to_string(), file);
                return Err(error);
            }
        };
        if let Err(error) = delete_torrent_with_retry(&session, id).await {
            // Se o motor não conseguiu encerrar, restaura a rota para permitir nova tentativa.
            self.files.write().await.insert(token.to_string(), file);
            return Err(format!("não foi possível encerrar o torrent: {error}"));
        }

        *active = None;
        Ok(true)
    }
}

/// Executa o servidor HTTP com o mesmo mecanismo de shutdown usado em produção.
/// Separar esta etapa permite testar uma requisição em andamento sem precisar de
/// um torrent real ou de um tracker externo.
async fn serve_router(
    listener: tokio::net::TcpListener,
    router: Router,
    mut shutdown_rx: watch::Receiver<bool>,
) -> Result<(), String> {
    axum::serve(listener, router)
        .with_graceful_shutdown(async move {
            if !*shutdown_rx.borrow() {
                let _ = shutdown_rx.changed().await;
            }
        })
        .await
        .map_err(|error| format!("servidor de mídia parou: {error}"))
}

impl TorrentServerTask {
    /// Sinaliza o listener para o caso de reinício, sem aguardar o término.
    pub fn request_shutdown(&self) {
        self.engine.request_shutdown();
    }

    /// Inicia o servidor e conserva o JoinHandle para observar seu término.
    pub fn start(engine: Arc<TorrentEngine>) -> Arc<Self> {
        let serve_engine = engine.clone();
        let task = tauri::async_runtime::spawn(async move {
            let result = serve_engine.clone().serve().await;
            if let Err(error) = &result {
                // Também cobre falhas anteriores ao axum::serve (listener ausente,
                // conversão do socket ou tentativa duplicada de inicialização).
                serve_engine.server_failed.store(true, Ordering::Relaxed);
                eprintln!("aviso: servidor HTTP local de torrent falhou: {error}");
            }
            result
        });
        Arc::new(Self {
            engine,
            task: tokio::sync::Mutex::new(Some(task)),
            shutdown_lock: tokio::sync::Mutex::new(()),
        })
    }

    /// Para o listener, aguarda a tarefa e então tenta encerrar o torrent ativo.
    pub async fn shutdown(&self) -> Result<(), String> {
        // Serializa chamadas concorrentes: todas aguardam o mesmo shutdown real.
        let _shutdown = self.shutdown_lock.lock().await;
        self.engine.request_shutdown();
        let task = self.task.lock().await.take();
        let server_result = if let Some(mut task) = task {
            match tokio::time::timeout(Duration::from_secs(5), &mut task).await {
                Ok(Ok(result)) => result,
                Ok(Err(error)) => Err(format!("tarefa do servidor falhou: {error}")),
                Err(_) => {
                    task.abort();
                    let _ = task.await;
                    Err("servidor não concluiu o shutdown gracioso em 5 segundos; tarefa interrompida".into())
                }
            }
        } else {
            Ok(())
        };
        let torrent_result = self.engine.shutdown_active_torrent().await;
        // Session::stop pausa os torrents restantes e cancela as tarefas internas
        // do librqbit. Isso também precisa ocorrer se a limpeza acima falhar.
        self.engine.stop_session().await;
        match (server_result, torrent_result) {
            (Ok(()), Ok(())) => Ok(()),
            (Err(server), Ok(())) => Err(server),
            (Ok(()), Err(torrent)) => Err(torrent),
            (Err(server), Err(torrent)) => Err(format!("{server}; {torrent}")),
        }
    }
}

/// Aguarda uma operação assíncrona ou o sinal de shutdown. Ao receber shutdown,
/// cancela a future para que o chamador possa executar a limpeza compensatória.
async fn wait_or_shutdown<F, T>(future: F, shutdown_rx: &mut watch::Receiver<bool>) -> Result<T, ()>
where
    F: std::future::Future<Output = T>,
{
    if *shutdown_rx.borrow() {
        return Err(());
    }
    tokio::select! {
        result = future => Ok(result),
        changed = shutdown_rx.changed() => {
            let _ = changed;
            Err(())
        }
    }
}

/// Aplica timeout cancelável a uma operação de abertura, descartando sua future
/// quando o prazo expira (por exemplo, durante a resolução de metadados de magnet).
async fn wait_with_timeout<F, T>(duration: Duration, future: F) -> Result<T, ()>
where
    F: std::future::Future<Output = T>,
{
    tokio::time::timeout(duration, future).await.map_err(|_| ())
}

/// Executa a limpeza e registra o ID quando todas as tentativas falham.
/// A closure desacopla o controle de estado da implementação concreta de I/O.
async fn track_cleanup_with<F, Fut>(
    pending: &Mutex<HashSet<usize>>,
    id: usize,
    delete: F,
) -> Result<(), String>
where
    F: FnMut() -> Fut,
    Fut: std::future::Future<Output = Result<(), String>>,
{
    match retry_torrent_delete(delete).await {
        Ok(()) => Ok(()),
        Err(error) => {
            pending
                .lock()
                .map_err(|_| "registro de limpeza pendente indisponível".to_string())?
                .insert(id);
            Err(error)
        }
    }
}

/// Reprocessa IDs pendentes. Só remove um ID do conjunto após exclusão confirmada.
async fn retry_pending_cleanup_with<F, Fut>(
    pending: &Mutex<HashSet<usize>>,
    mut delete: F,
) -> Result<(), String>
where
    F: FnMut(usize) -> Fut,
    Fut: std::future::Future<Output = Result<(), String>>,
{
    let ids = pending
        .lock()
        .map_err(|_| "registro de limpeza pendente indisponível".to_string())?
        .iter()
        .copied()
        .collect::<Vec<_>>();
    let mut failures = Vec::new();

    for id in ids {
        match retry_torrent_delete(|| delete(id)).await {
            Ok(()) => {
                pending
                    .lock()
                    .map_err(|_| "registro de limpeza pendente indisponível".to_string())?
                    .remove(&id);
            }
            Err(error) => failures.push(format!("torrent {id}: {error}")),
        }
    }

    if failures.is_empty() {
        Ok(())
    } else {
        Err(format!(
            "não foi possível limpar torrents pendentes: {}",
            failures.join("; ")
        ))
    }
}

/// Repete exclusões que falham por condições transitórias do motor torrent.
async fn retry_torrent_delete<F, Fut>(mut delete: F) -> Result<(), String>
where
    F: FnMut() -> Fut,
    Fut: std::future::Future<Output = Result<(), String>>,
{
    let mut last_error = None;
    for attempt in 0..3 {
        match delete().await {
            Ok(()) => return Ok(()),
            Err(error) => {
                last_error = Some(error);
                if attempt < 2 {
                    tokio::time::sleep(Duration::from_millis(150 * (attempt as u64 + 1))).await;
                }
            }
        }
    }
    Err(last_error.unwrap_or_else(|| "falha desconhecida ao excluir torrent".into()))
}

async fn delete_torrent_with_retry(session: &Session, id: usize) -> Result<(), String> {
    retry_torrent_delete(|| async {
        session
            .delete(TorrentIdOrHash::Id(id), true)
            .await
            .map_err(|error| format!("{error:#}"))
    })
    .await
}

async fn prepare(
    session: &Arc<Session>,
    handle: &Arc<ManagedTorrent>,
    requested: Option<usize>,
) -> Result<Plan, String> {
    let files = handle
        .with_metadata(|metadata| {
            metadata
                .info
                .iter_file_details()
                .enumerate()
                .map(|(index, file)| (index, file.filename.to_string(), file.len))
                .collect::<Vec<_>>()
        })
        .map_err(|e| format!("metadados do torrent indisponíveis: {e:#}"))?;
    let videos = video_candidates(files);
    let chosen = pick_video(&videos, requested)?;
    session
        .update_only_files(handle, &HashSet::from([chosen.index]))
        .await
        .map_err(|e| format!("não foi possível selecionar o arquivo: {e:#}"))?;
    Ok(Plan {
        name: handle.name().unwrap_or_else(|| "Torrent".into()),
        file_index: chosen.index,
        file_name: chosen.name,
        size: chosen.size,
        mime: chosen.mime,
        videos,
    })
}

fn video_candidates(files: impl IntoIterator<Item = (usize, String, u64)>) -> Vec<Candidate> {
    files
        .into_iter()
        .filter_map(|(index, name, size)| {
            let extension = name
                .rsplit_once('.')
                .map(|(_, ext)| ext.to_ascii_lowercase())
                .unwrap_or_default();
            let mime = mime_for_extension(&extension)?;
            (size > 0).then_some(Candidate {
                index,
                name,
                size,
                mime,
            })
        })
        .collect()
}

fn is_auxiliary_video(name: &str) -> bool {
    let basename = name.rsplit(['/', '\\']).next().unwrap_or(name);
    let tokens: Vec<String> = basename
        .to_ascii_lowercase()
        .split(|c: char| !c.is_ascii_alphanumeric())
        .filter(|token| !token.is_empty())
        .map(str::to_string)
        .collect();
    [
        "sample",
        "trailer",
        "teaser",
        "extra",
        "extras",
        "featurette",
        "featurettes",
    ]
    .iter()
    .any(|word| tokens.iter().any(|token| token == word))
        || tokens.windows(2).any(|pair| pair == ["behind", "scenes"])
}

fn is_portuguese_video(name: &str) -> bool {
    let normalized = name.to_ascii_lowercase();
    let tokens: Vec<&str> = normalized
        .split(|c: char| !c.is_ascii_alphanumeric())
        .filter(|token| !token.is_empty())
        .collect();
    normalized.contains("portugu")
        || normalized.contains("pt-br")
        || tokens.iter().any(|token| {
            matches!(
                *token,
                "ptbr" | "dublado" | "dublada" | "dublagem" | "brazil" | "brazilian"
            )
        })
}

fn pick_video(candidates: &[Candidate], requested: Option<usize>) -> Result<Candidate, String> {
    match requested {
        Some(index) => candidates
            .iter()
            .find(|candidate| candidate.index == index)
            .cloned()
            .ok_or_else(|| "o índice informado não corresponde a um arquivo de vídeo".to_string()),
        None => candidates
            .iter()
            .max_by_key(|candidate| {
                (
                    !is_auxiliary_video(&candidate.name),
                    is_portuguese_video(&candidate.name),
                    candidate.size,
                )
            })
            .cloned()
            .ok_or_else(|| "este torrent não contém um formato de vídeo compatível".to_string()),
    }
}

async fn stream_file(
    State(state): State<HttpState>,
    AxumPath(token): AxumPath<String>,
    headers: HeaderMap,
) -> Response<Body> {
    let Some(file) = state.files.read().await.get(&token).cloned() else {
        return response_error(StatusCode::NOT_FOUND, "stream não encontrado");
    };
    if file.size == 0 {
        return media_response(StatusCode::OK, file.mime_type, 0, None, Body::empty());
    }
    let Ok((start, end, partial)) = parse_range(headers.get(header::RANGE), file.size) else {
        return range_not_satisfiable(file.size);
    };
    let mut stream = match file.torrent.clone().stream(file.file_index).await {
        Ok(stream) => stream,
        Err(error) => {
            return response_error(
                StatusCode::SERVICE_UNAVAILABLE,
                &format!("stream torrent: {error:#}"),
            )
        }
    };
    if let Err(error) = stream.seek(std::io::SeekFrom::Start(start)).await {
        return response_error(
            StatusCode::INTERNAL_SERVER_ERROR,
            &format!("seek torrent: {error}"),
        );
    }
    let length = end - start + 1;
    let body = Body::from_stream(ReaderStream::new(stream.take(length)));
    media_response(
        if partial {
            StatusCode::PARTIAL_CONTENT
        } else {
            StatusCode::OK
        },
        file.mime_type,
        length,
        partial.then_some((start, end, file.size)),
        body,
    )
}

async fn head_stream_file(
    State(state): State<HttpState>,
    AxumPath(token): AxumPath<String>,
    headers: HeaderMap,
) -> Response<Body> {
    let Some(file) = state.files.read().await.get(&token).cloned() else {
        return response_error(StatusCode::NOT_FOUND, "stream não encontrado");
    };
    if file.size == 0 {
        return media_response(StatusCode::OK, file.mime_type, 0, None, Body::empty());
    }
    let Ok((start, end, partial)) = parse_range(headers.get(header::RANGE), file.size) else {
        return range_not_satisfiable(file.size);
    };
    media_response(
        if partial {
            StatusCode::PARTIAL_CONTENT
        } else {
            StatusCode::OK
        },
        file.mime_type,
        end - start + 1,
        partial.then_some((start, end, file.size)),
        Body::empty(),
    )
}

fn media_response(
    status: StatusCode,
    mime: &str,
    length: u64,
    range: Option<(u64, u64, u64)>,
    body: Body,
) -> Response<Body> {
    let mut builder = Response::builder()
        .status(status)
        .header(header::CONTENT_TYPE, mime)
        .header(header::CONTENT_LENGTH, length.to_string())
        .header(header::ACCEPT_RANGES, "bytes");
    if let Some((start, end, size)) = range {
        builder = builder.header(header::CONTENT_RANGE, format!("bytes {start}-{end}/{size}"));
    }
    builder
        .body(body)
        .unwrap_or_else(|_| Response::new(Body::empty()))
}

fn range_not_satisfiable(size: u64) -> Response<Body> {
    Response::builder()
        .status(StatusCode::RANGE_NOT_SATISFIABLE)
        .header(header::CONTENT_RANGE, format!("bytes */{size}"))
        .header(header::ACCEPT_RANGES, "bytes")
        .body(Body::empty())
        .unwrap_or_else(|_| Response::new(Body::empty()))
}

/// Returns start, inclusive end, and whether the client requested a partial response.
fn parse_range(value: Option<&axum::http::HeaderValue>, size: u64) -> Result<(u64, u64, bool), ()> {
    if size == 0 {
        return Err(());
    }
    let Some(value) = value else {
        return Ok((0, size - 1, false));
    };
    let range = value
        .to_str()
        .map_err(|_| ())?
        .strip_prefix("bytes=")
        .ok_or(())?;
    if range.contains(',') {
        return Err(());
    }
    let (start, end) = range.split_once('-').ok_or(())?;
    if start.is_empty() {
        let suffix: u64 = end.parse().map_err(|_| ())?;
        if suffix == 0 {
            return Err(());
        }
        let length = suffix.min(size).min(MAX_RANGE_BYTES);
        return Ok((size - length, size - 1, true));
    }
    let start: u64 = start.parse().map_err(|_| ())?;
    let requested_end = if end.is_empty() {
        size - 1
    } else {
        end.parse().map_err(|_| ())?
    };
    if start >= size || requested_end < start {
        return Err(());
    }
    let bounded_end = requested_end
        .min(size - 1)
        .min(start.saturating_add(MAX_RANGE_BYTES - 1));
    Ok((start, bounded_end, true))
}

fn response_error(status: StatusCode, message: &str) -> Response<Body> {
    Response::builder()
        .status(status)
        .header(header::CONTENT_TYPE, "text/plain; charset=utf-8")
        .body(Body::from(message.to_owned()))
        .unwrap_or_else(|_| Response::new(Body::empty()))
}

fn mime_for_extension(extension: &str) -> Option<&'static str> {
    match extension {
        "mp4" | "m4v" => Some("video/mp4"),
        "mkv" => Some("video/x-matroska"),
        "webm" => Some("video/webm"),
        "mov" => Some("video/quicktime"),
        "avi" => Some("video/x-msvideo"),
        "mpeg" | "mpg" | "m2v" => Some("video/mpeg"),
        "ts" | "m2ts" => Some("video/mp2t"),
        "ogv" => Some("video/ogg"),
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_torrent_bytes() -> Vec<u8> {
        let mut bytes =
            b"d4:infod6:lengthi1e4:name8:clip.mp412:piece lengthi16384e6:pieces20:".to_vec();
        bytes.extend_from_slice(&[0u8; 20]);
        bytes.extend_from_slice(b"ee");
        bytes
    }

    #[test]
    fn torrent_storage_namespace_uses_validated_infohash_not_display_name() {
        let bytes = sample_torrent_bytes();
        let add = AddTorrent::from_bytes(bytes.clone());
        let folder = torrent_storage_subfolder(&add).expect("torrent válido deve ter infohash");
        assert!(folder.starts_with("btih-"));
        assert_eq!(
            folder,
            torrent_storage_subfolder(&AddTorrent::from_bytes(bytes)).unwrap()
        );

        let hash = folder.strip_prefix("btih-").unwrap();
        let magnet = AddTorrent::from_url(format!("magnet:?xt=urn:btih:{hash}"));
        assert_eq!(folder, torrent_storage_subfolder(&magnet).unwrap());

        let other = AddTorrent::from_url(format!("magnet:?xt=urn:btih:{}", "1".repeat(40)));
        assert_ne!(folder, torrent_storage_subfolder(&other).unwrap());
    }

    #[test]
    fn torrent_overwrite_is_enabled_only_with_hash_scoped_subfolder() {
        let add = AddTorrent::from_bytes(sample_torrent_bytes());
        let options = torrent_add_options(&add).expect("opções devem ser construídas");
        assert!(options.overwrite);
        assert!(options.sub_folder.as_deref().is_some_and(|folder| {
            folder.starts_with("btih-") && folder.len() == "btih-".len() + 40
        }));
        assert!(options.output_folder.is_none());
    }

    #[tokio::test]
    async fn interrupted_torrent_files_can_be_resumed_in_the_same_hash_namespace() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-resume-{}",
            Uuid::new_v4().simple()
        ));
        let bytes = sample_torrent_bytes();
        let add = AddTorrent::from_bytes(bytes.clone());
        let options = torrent_add_options(&add).unwrap();
        let output_folder = root.join(options.sub_folder.as_deref().unwrap());

        let session_options = SessionOptions {
            dht: None,
            disable_trackers: true,
            disable_local_service_discovery: true,
            listen: None,
            ..SessionOptions::default()
        };
        let first_session = Session::new_with_opts(root.clone(), session_options)
            .await
            .expect("primeira sessão deve iniciar");
        let first = first_session
            .add_torrent(add, Some(options))
            .await
            .expect("primeira abertura deve criar os arquivos")
            .into_handle()
            .expect("torrent deve produzir handle");
        first
            .wait_until_initialized()
            .await
            .expect("primeira inicialização deve concluir");
        let file_path = output_folder.join("clip.mp4");
        assert!(
            file_path.is_file(),
            "arquivo parcial deve existir após init"
        );
        first_session.stop().await;
        drop(first);
        drop(first_session);

        let second_session = Session::new_with_opts(
            root.clone(),
            SessionOptions {
                dht: None,
                disable_trackers: true,
                disable_local_service_discovery: true,
                listen: None,
                ..SessionOptions::default()
            },
        )
        .await
        .expect("segunda sessão deve iniciar");
        let add = AddTorrent::from_bytes(bytes);
        let options = torrent_add_options(&add).unwrap();
        let resumed = second_session
            .add_torrent(add, Some(options))
            .await
            .expect("arquivo existente do mesmo infohash deve ser reaberto")
            .into_handle()
            .expect("torrent retomado deve produzir handle");
        resumed
            .wait_until_initialized()
            .await
            .expect("retomada deve inicializar sem AlreadyExists");
        assert_eq!(std::fs::metadata(&file_path).unwrap().len(), 1);

        second_session.stop().await;
        drop(resumed);
        drop(second_session);
        std::fs::remove_dir_all(root).unwrap();
    }

    fn candidate(index: usize, size: u64, name: &str) -> Candidate {
        let extension = name.rsplit_once('.').map(|(_, ext)| ext).unwrap_or("");
        Candidate {
            index,
            name: name.into(),
            size,
            mime: mime_for_extension(extension).unwrap_or("video/mp4"),
        }
    }

    async fn local_torrent_fixture(
        engine: &TorrentEngine,
        session_dir: PathBuf,
    ) -> (Arc<Session>, Arc<ManagedTorrent>) {
        let session_options = SessionOptions {
            dht: None,
            disable_trackers: true,
            disable_local_service_discovery: true,
            listen: None,
            ..SessionOptions::default()
        };
        let session = Session::new_with_opts(session_dir, session_options)
            .await
            .expect("sessão local sem rede pública deve iniciar");
        let mut torrent_bytes =
            b"d4:infod6:lengthi1e4:name8:clip.mp412:piece lengthi16384e6:pieces20:".to_vec();
        torrent_bytes.extend_from_slice(&[0u8; 20]);
        torrent_bytes.extend_from_slice(b"ee");
        let added = session
            .add_torrent(AddTorrent::from_bytes(torrent_bytes), None)
            .await
            .expect("fixture .torrent local deve ser aceita");
        let handle = added
            .into_handle()
            .expect("fixture com metadados deve produzir um torrent");
        tokio::time::timeout(Duration::from_secs(3), handle.wait_until_initialized())
            .await
            .expect("metadados locais devem inicializar rapidamente")
            .expect("torrent local deve inicializar");
        engine
            .session
            .get_or_init(|| async { session.clone() })
            .await;
        (session, handle)
    }
    #[derive(Clone)]
    struct InflightRequestState {
        started: Arc<tokio::sync::Notify>,
        release: Arc<tokio::sync::Notify>,
    }

    async fn hold_http_request(State(state): State<InflightRequestState>) -> &'static str {
        state.started.notify_one();
        state.release.notified().await;
        "request-finished"
    }

    #[tokio::test]
    async fn graceful_shutdown_waits_for_in_flight_http_request() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("listener de teste deve iniciar em loopback");
        let address = listener.local_addr().unwrap();
        let (shutdown_tx, shutdown_rx) = watch::channel(false);
        let state = InflightRequestState {
            started: Arc::new(tokio::sync::Notify::new()),
            release: Arc::new(tokio::sync::Notify::new()),
        };
        let router = Router::new()
            .route("/in-flight", get(hold_http_request))
            .with_state(state.clone());
        let mut server_task = tokio::spawn(serve_router(listener, router, shutdown_rx));

        let mut connection = tokio::net::TcpStream::connect(address)
            .await
            .expect("cliente deve conectar ao servidor");
        connection
            .write_all(b"GET /in-flight HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
            .await
            .expect("cliente deve enviar requisição HTTP");
        tokio::time::timeout(Duration::from_secs(2), state.started.notified())
            .await
            .expect("handler deve iniciar antes do shutdown");

        shutdown_tx.send_replace(true);
        assert!(
            tokio::time::timeout(Duration::from_millis(100), &mut server_task)
                .await
                .is_err(),
            "servidor não deve concluir enquanto a requisição HTTP estiver bloqueada"
        );

        state.release.notify_one();
        let mut response = Vec::new();
        tokio::time::timeout(
            Duration::from_secs(2),
            connection.read_to_end(&mut response),
        )
        .await
        .expect("requisição em andamento deve terminar depois de liberada")
        .expect("cliente deve ler a resposta HTTP");
        assert!(
            response.starts_with(b"HTTP/1.1 200")
                && response
                    .windows(b"request-finished".len())
                    .any(|window| window == b"request-finished"),
            "resposta HTTP inesperada: {}",
            String::from_utf8_lossy(&response)
        );

        tokio::time::timeout(Duration::from_secs(2), server_task)
            .await
            .expect("servidor deve concluir após a requisição em andamento")
            .expect("tarefa do servidor não deve entrar em panic")
            .expect("shutdown gracioso deve terminar sem erro");
    }

    #[tokio::test]
    async fn graceful_shutdown_closes_idle_keep_alive_connection() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("listener de teste deve iniciar em loopback");
        let address = listener.local_addr().unwrap();
        let (shutdown_tx, shutdown_rx) = watch::channel(false);
        let router = Router::new().route("/health", get(|| async { "ok" }));
        let mut server_task = tokio::spawn(serve_router(listener, router, shutdown_rx));

        let mut connection = tokio::net::TcpStream::connect(address)
            .await
            .expect("cliente deve conectar ao servidor");
        connection
            .write_all(b"GET /health HTTP/1.1\r\nHost: localhost\r\nConnection: keep-alive\r\n\r\n")
            .await
            .expect("cliente deve enviar requisição HTTP");

        let mut response = Vec::new();
        tokio::time::timeout(Duration::from_secs(2), async {
            loop {
                let mut chunk = [0u8; 256];
                let read = connection.read(&mut chunk).await?;
                if read == 0 {
                    break;
                }
                response.extend_from_slice(&chunk[..read]);
                if response.windows(2).any(|window| window == b"ok") {
                    break;
                }
            }
            Ok::<(), std::io::Error>(())
        })
        .await
        .expect("servidor deve responder mantendo a conexão aberta")
        .expect("resposta HTTP deve ser lida");
        assert!(
            response.starts_with(b"HTTP/1.1 200")
                && response.windows(2).any(|window| window == b"ok"),
            "resposta HTTP inesperada: {}",
            String::from_utf8_lossy(&response)
        );

        shutdown_tx.send_replace(true);
        tokio::time::timeout(Duration::from_secs(2), &mut server_task)
            .await
            .expect("shutdown deve fechar conexão keep-alive ociosa")
            .expect("tarefa do servidor não deve entrar em panic")
            .expect("shutdown gracioso deve terminar sem erro");

        let mut trailing = Vec::new();
        tokio::time::timeout(
            Duration::from_secs(2),
            connection.read_to_end(&mut trailing),
        )
        .await
        .expect("socket keep-alive deve ser fechado pelo servidor")
        .expect("EOF da conexão deve ser observado");
    }

    #[tokio::test]
    async fn graceful_shutdown_finishes_after_client_disconnects_in_flight() {
        use tokio::io::AsyncWriteExt;

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .expect("listener de teste deve iniciar em loopback");
        let address = listener.local_addr().unwrap();
        let (shutdown_tx, shutdown_rx) = watch::channel(false);
        let state = InflightRequestState {
            started: Arc::new(tokio::sync::Notify::new()),
            release: Arc::new(tokio::sync::Notify::new()),
        };
        let router = Router::new()
            .route("/in-flight", get(hold_http_request))
            .with_state(state.clone());
        let mut server_task = tokio::spawn(serve_router(listener, router, shutdown_rx));

        let mut connection = tokio::net::TcpStream::connect(address)
            .await
            .expect("cliente deve conectar ao servidor");
        connection
            .write_all(
                b"GET /in-flight HTTP/1.1\r\nHost: localhost\r\nConnection: keep-alive\r\n\r\n",
            )
            .await
            .expect("cliente deve enviar requisição HTTP");
        tokio::time::timeout(Duration::from_secs(2), state.started.notified())
            .await
            .expect("handler deve iniciar antes da desconexão");

        drop(connection);
        shutdown_tx.send_replace(true);
        state.release.notify_one();

        tokio::time::timeout(Duration::from_secs(2), &mut server_task)
            .await
            .expect("shutdown deve concluir após o cliente desconectar")
            .expect("tarefa do servidor não deve entrar em panic")
            .expect("shutdown gracioso deve terminar sem erro");
    }

    #[test]
    fn engine_initialization_preserves_existing_files_in_download_directory() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-preserve-{}",
            Uuid::new_v4().simple()
        ));
        let download_dir = root.join("torrents");
        std::fs::create_dir_all(&download_dir).unwrap();
        let sentinel = download_dir.join("user-data.keep");
        std::fs::write(&sentinel, b"preserve across startup").unwrap();

        let engine = TorrentEngine::new(download_dir.clone())
            .expect("engine deve iniciar com diretório existente");
        assert_eq!(
            std::fs::read(&sentinel).unwrap(),
            b"preserve across startup",
            "inicializar o motor não pode remover arquivos preexistentes"
        );

        drop(engine);
        std::fs::remove_dir_all(root).unwrap();
    }

    #[tokio::test]
    async fn malformed_and_oversized_magnets_are_rejected_before_session_creation() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-invalid-magnet-{}",
            Uuid::new_v4().simple()
        ));
        let engine = TorrentEngine::new(root.clone()).unwrap();

        let malformed = engine
            .add_magnet("https://example.invalid/not-a-magnet".into(), None)
            .await
            .expect_err("URL que não é magnet deve ser rejeitada");
        assert!(malformed.contains("magnet inválido"));

        let oversized = format!("magnet:?xt=urn:btih:{}", "a".repeat(MAX_MAGNET_BYTES));
        let oversized_error = engine
            .add_magnet(oversized, None)
            .await
            .expect_err("magnet acima do limite deve ser rejeitado");
        assert!(oversized_error.contains("magnet inválido"));
        assert!(
            engine.session.get().is_none(),
            "entrada inválida não deve inicializar sessão nem rede"
        );

        drop(engine);
        std::fs::remove_dir_all(root).unwrap();
    }

    #[tokio::test]
    async fn empty_and_oversized_torrent_files_are_rejected_before_session_creation() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-invalid-file-{}",
            Uuid::new_v4().simple()
        ));
        let engine = TorrentEngine::new(root.clone()).unwrap();

        let empty = engine
            .add_torrent_file(Vec::new(), None)
            .await
            .expect_err("arquivo torrent vazio deve ser rejeitado");
        assert!(empty.contains("vazio"));

        let oversized = engine
            .add_torrent_file(vec![0; MAX_TORRENT_BYTES + 1], None)
            .await
            .expect_err("arquivo torrent acima do limite deve ser rejeitado");
        assert!(oversized.contains("8 MiB"));
        assert!(
            engine.session.get().is_none(),
            "arquivo inválido não deve inicializar sessão nem rede"
        );

        drop(engine);
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn byte_ranges_are_valid_and_bounded() {
        assert_eq!(parse_range(None, 100), Ok((0, 99, false)));
        let exact = axum::http::HeaderValue::from_static("bytes=10-19");
        assert_eq!(parse_range(Some(&exact), 100), Ok((10, 19, true)));
        let suffix = axum::http::HeaderValue::from_static("bytes=-10");
        assert_eq!(parse_range(Some(&suffix), 100), Ok((90, 99, true)));
        let suffix_larger_than_file = axum::http::HeaderValue::from_static("bytes=-1000");
        assert_eq!(
            parse_range(Some(&suffix_larger_than_file), 100),
            Ok((0, 99, true))
        );
        let oversized_suffix = axum::http::HeaderValue::from_static("bytes=-999999999");
        assert_eq!(
            parse_range(Some(&oversized_suffix), MAX_RANGE_BYTES * 3),
            Ok((MAX_RANGE_BYTES * 2, MAX_RANGE_BYTES * 3 - 1, true))
        );
        let open = axum::http::HeaderValue::from_static("bytes=50-");
        assert_eq!(parse_range(Some(&open), 100), Ok((50, 99, true)));
        let huge = axum::http::HeaderValue::from_static("bytes=0-99999999");
        assert_eq!(
            parse_range(Some(&huge), MAX_RANGE_BYTES * 3),
            Ok((0, MAX_RANGE_BYTES - 1, true))
        );
        let invalid = axum::http::HeaderValue::from_static("bytes=100-");
        assert!(parse_range(Some(&invalid), 100).is_err());
        assert!(parse_range(None, 0).is_err());
    }

    #[test]
    fn recognizes_supported_video_types_and_ignores_others() {
        assert_eq!(mime_for_extension("mp4"), Some("video/mp4"));
        assert_eq!(mime_for_extension("mkv"), Some("video/x-matroska"));
        assert_eq!(mime_for_extension("m2ts"), Some("video/mp2t"));
        assert_eq!(mime_for_extension("webm"), Some("video/webm"));
        assert_eq!(mime_for_extension("txt"), None);
        let found = video_candidates(vec![
            (0, "readme.txt".into(), 20),
            (1, "empty.mp4".into(), 0),
            (2, "film.MKV".into(), 30),
        ]);
        assert_eq!(found.iter().map(|c| c.index).collect::<Vec<_>>(), vec![2]);
    }

    #[test]
    fn trailer_detection_only_checks_video_basename() {
        assert!(is_auxiliary_video("Show/trailer-cut.mp4"));
        assert!(!is_auxiliary_video("Extras/Series.S01E01.mkv"));
        let files = [
            candidate(0, 10, "sample.mp4"),
            candidate(1, 200, "trailer.mp4"),
            candidate(2, 100, "Movie.mkv"),
        ];
        assert_eq!(pick_video(&files, None).map(|c| c.index), Ok(2));
    }

    #[test]
    fn automatic_selection_prefers_portuguese_video_over_larger_english_file() {
        let files = [
            candidate(0, 900, "Movie.1080p.ENG.mkv"),
            candidate(1, 600, "Movie.1080p.PT-BR.Dublado.mkv"),
        ];
        assert_eq!(pick_video(&files, None).map(|c| c.index), Ok(1));
    }

    #[test]
    fn explicit_file_index_overrides_portuguese_preference() {
        let files = [
            candidate(0, 900, "Movie.1080p.ENG.mkv"),
            candidate(1, 600, "Movie.1080p.PT-BR.mkv"),
        ];
        assert_eq!(pick_video(&files, Some(0)).map(|c| c.index), Ok(0));
    }

    #[test]
    fn requested_index_must_be_a_video() {
        let files = [candidate(0, 10, "a.mp4"), candidate(2, 50, "b.mp4")];
        assert_eq!(pick_video(&files, Some(2)).map(|c| c.index), Ok(2));
        assert!(pick_video(&files, Some(1)).is_err());
        assert!(pick_video(&[], None).is_err());
    }

    #[tokio::test]
    async fn injected_cleanup_failure_is_tracked_without_real_filesystem_io() {
        let pending = Mutex::new(HashSet::new());
        let attempts = Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let attempts_for_delete = attempts.clone();

        let error = track_cleanup_with(&pending, 73, move || {
            let attempt = attempts_for_delete.fetch_add(1, Ordering::SeqCst) + 1;
            async move { Err(format!("falha injetada #{attempt}")) }
        })
        .await
        .expect_err("falha injetada deve ser propagada");

        assert_eq!(error, "falha injetada #3");
        assert_eq!(attempts.load(Ordering::SeqCst), 3);
        assert!(pending.lock().unwrap().contains(&73));
    }

    #[tokio::test]
    async fn injected_pending_cleanup_failure_preserves_id_until_later_success() {
        let pending = Mutex::new(HashSet::from([11, 22]));
        let attempts = Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let attempts_for_delete = attempts.clone();

        let error = retry_pending_cleanup_with(&pending, move |id| {
            let attempts = attempts_for_delete.clone();
            async move {
                attempts.fetch_add(1, Ordering::SeqCst);
                if id == 11 {
                    Err("falha transitória injetada".to_string())
                } else {
                    Ok(())
                }
            }
        })
        .await
        .expect_err("a falha de um ID deve ser reportada");

        assert!(error.contains("torrent 11"));
        assert!(pending.lock().unwrap().contains(&11));
        assert!(!pending.lock().unwrap().contains(&22));
        assert_eq!(attempts.load(Ordering::SeqCst), 4);

        retry_pending_cleanup_with(&pending, |_id| async { Ok(()) })
            .await
            .expect("a tentativa seguinte deve limpar o ID recuperado");
        assert!(pending.lock().unwrap().is_empty());
    }

    #[tokio::test]
    async fn persistent_torrent_delete_failure_is_retried_exactly_three_times() {
        let attempts = Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let attempts_for_delete = attempts.clone();
        let error = retry_torrent_delete(move || {
            let attempt = attempts_for_delete.fetch_add(1, Ordering::SeqCst) + 1;
            async move { Err(format!("falha persistente #{attempt}")) }
        })
        .await
        .expect_err("três falhas consecutivas devem ser propagadas");

        assert_eq!(attempts.load(Ordering::SeqCst), 3);
        assert_eq!(error, "falha persistente #3");
    }

    #[tokio::test]
    async fn shutdown_preserves_active_id_and_stream_route_when_session_delete_fails() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-delete-failure-{}",
            Uuid::new_v4().simple()
        ));
        let engine = TorrentEngine::new(root.join("engine")).unwrap();
        let (session, handle) = local_torrent_fixture(&engine, root.join("session")).await;
        let torrent_id = handle.id();

        // Simula a remoção externa da sessão. O estado do CineHub ainda aponta
        // para o torrent e deve ser preservado quando a próxima exclusão falhar.
        session
            .delete(TorrentIdOrHash::Id(torrent_id), false)
            .await
            .expect("remoção inicial do fixture deve funcionar");
        *engine.active.lock().await = Some(torrent_id);
        let token = "preserve-after-delete-error".to_string();
        engine.files.write().await.insert(
            token.clone(),
            StreamFile {
                torrent: handle,
                file_index: 0,
                size: 1,
                mime_type: "video/mp4",
                videos: vec![],
            },
        );

        let error = engine
            .shutdown_active_torrent()
            .await
            .expect_err("Session::delete deve falhar para um ID já removido");
        assert!(
            error.contains("did not exist"),
            "erro de exclusão inesperado: {error}"
        );
        assert_eq!(
            *engine.active.lock().await,
            Some(torrent_id),
            "o ID ativo não pode ser apagado depois de uma exclusão malsucedida"
        );
        assert!(
            engine.files.read().await.contains_key(&token),
            "a rota/token de streaming precisa continuar disponível para recuperação"
        );

        session.stop().await;
        drop(engine);
        let _ = std::fs::remove_dir_all(root);
    }

    #[tokio::test]
    async fn magnet_resolution_timeout_drops_in_flight_add_operation() {
        use std::sync::atomic::{AtomicBool, Ordering as AtomicOrdering};

        struct DropFlag(Arc<AtomicBool>);
        impl Drop for DropFlag {
            fn drop(&mut self) {
                self.0.store(true, AtomicOrdering::Release);
            }
        }

        let dropped = Arc::new(AtomicBool::new(false));
        let future_dropped = dropped.clone();
        let operation = async move {
            let _drop_flag = DropFlag(future_dropped);
            std::future::pending::<()>().await;
        };

        let result = wait_with_timeout(Duration::from_millis(20), operation).await;
        assert!(
            result.is_err(),
            "a resolução sem resposta deve atingir timeout"
        );
        assert!(
            dropped.load(AtomicOrdering::Acquire),
            "a future de add_torrent deve ser descartada ao expirar o timeout"
        );
    }

    #[tokio::test]
    async fn shutdown_cancels_an_in_flight_open_phase() {
        use std::sync::atomic::{AtomicBool, Ordering as AtomicOrdering};

        struct DropFlag(Arc<AtomicBool>);
        impl Drop for DropFlag {
            fn drop(&mut self) {
                self.0.store(true, AtomicOrdering::Release);
            }
        }

        let (shutdown_tx, mut shutdown_rx) = watch::channel(false);
        let dropped = Arc::new(AtomicBool::new(false));
        let future_dropped = dropped.clone();
        let operation = async move {
            let _drop_flag = DropFlag(future_dropped);
            std::future::pending::<()>().await;
        };
        let task = tokio::spawn(async move { wait_or_shutdown(operation, &mut shutdown_rx).await });

        tokio::task::yield_now().await;
        shutdown_tx.send_replace(true);

        assert!(
            task.await
                .expect("task de teste não deve entrar em panic")
                .is_err(),
            "shutdown deve interromper a fase em andamento"
        );
        assert!(
            dropped.load(AtomicOrdering::Acquire),
            "a future da operação precisa ser descartada para permitir a limpeza compensatória"
        );
    }

    #[tokio::test]
    async fn shutdown_bounds_wait_for_in_flight_torrent_operation_and_preserves_state() {
        let directory = std::env::temp_dir().join(format!(
            "cinehub-torrent-lock-timeout-{}",
            Uuid::new_v4().simple()
        ));
        let engine = TorrentEngine::new(directory.clone()).unwrap();
        let mut active = engine.active.lock().await;
        *active = Some(42);

        let error = engine
            .shutdown_active_torrent_with_lock_timeout(Duration::from_millis(20))
            .await
            .expect_err("shutdown não deve esperar indefinidamente por operação ativa");
        assert!(
            error.contains("limite de espera"),
            "mensagem de timeout inesperada: {error}"
        );
        assert_eq!(
            *active,
            Some(42),
            "timeout não pode limpar o ID ativo antes da exclusão"
        );
        drop(active);
        let _ = std::fs::remove_dir_all(directory);
    }

    #[tokio::test]
    async fn open_waiting_for_active_lock_is_rejected_after_shutdown_is_requested() {
        let directory = std::env::temp_dir().join(format!(
            "cinehub-torrent-open-race-{}",
            Uuid::new_v4().simple()
        ));
        let engine = Arc::new(TorrentEngine::new(directory.clone()).unwrap());
        let mut active = engine.active.lock().await;
        *active = Some(42);

        let (started_tx, started_rx) = tokio::sync::oneshot::channel();
        let open_engine = engine.clone();
        let open_task = tokio::spawn(async move {
            let mut torrent_bytes =
                b"d4:infod6:lengthi1e4:name8:clip.mp412:piece lengthi16384e6:pieces20:".to_vec();
            torrent_bytes.extend_from_slice(&[0u8; 20]);
            torrent_bytes.extend_from_slice(b"ee");
            let _ = started_tx.send(());
            open_engine.add_torrent_file(torrent_bytes, Some(0)).await
        });
        started_rx.await.expect("operação de abertura deve iniciar");
        // A task já tentou adquirir o mutex e ficou aguardando a operação que
        // mantém o estado ativo. O shutdown deve impedir que ela publique novo token.
        engine.request_shutdown();
        drop(active);

        let error = tokio::time::timeout(Duration::from_secs(2), open_task)
            .await
            .expect("abertura deve terminar após liberar o mutex")
            .expect("task de abertura não deve entrar em panic")
            .expect_err("nova abertura deve ser recusada durante shutdown");
        assert!(error.contains("encerrado"), "erro inesperado: {error}");
        assert_eq!(*engine.active.lock().await, Some(42));
        assert!(engine.files.read().await.is_empty());
        let _ = std::fs::remove_dir_all(directory);
    }

    async fn assert_close_shutdown_order(root: PathBuf, shutdown_first: bool) {
        let engine = Arc::new(TorrentEngine::new(root.join("engine")).unwrap());
        let (session, handle) = local_torrent_fixture(&engine, root.join("session")).await;
        let id = handle.id();
        *engine.active.lock().await = Some(id);
        let token = "close-shutdown-race".to_string();
        engine.files.write().await.insert(
            token.clone(),
            StreamFile {
                torrent: handle.clone(),
                file_index: 0,
                size: 1,
                mime_type: "video/mp4",
                videos: vec![candidate(0, 1, "clip.mp4")],
            },
        );
        engine.request_shutdown();

        if shutdown_first {
            let (shutdown_result, close_result) =
                tokio::join!(engine.shutdown_active_torrent(), engine.close(&token));
            shutdown_result.expect("shutdown que obtém o mutex primeiro deve concluir");
            assert!(
                !close_result.expect("close posterior deve ser idempotente"),
                "close não deve encontrar rota depois que shutdown a removeu"
            );
        } else {
            let (close_result, shutdown_result) =
                tokio::join!(engine.close(&token), engine.shutdown_active_torrent());
            assert!(
                close_result.expect("close que obtém o mutex primeiro deve concluir"),
                "close deve remover o torrent enquanto ainda possui a rota"
            );
            shutdown_result.expect("shutdown posterior deve concluir com estado inativo");
        }

        assert_eq!(*engine.active.lock().await, None);
        assert!(engine.files.read().await.is_empty());
        assert!(!engine.network_stats().await.active);

        drop(handle);
        session.stop().await;
        drop(engine);
        let _ = std::fs::remove_dir_all(root);
    }

    #[tokio::test]
    async fn close_and_shutdown_are_safe_in_both_serialization_orders() {
        for (suffix, shutdown_first) in [("close-first", false), ("shutdown-first", true)] {
            let root = std::env::temp_dir().join(format!(
                "cinehub-torrent-{suffix}-{}",
                Uuid::new_v4().simple()
            ));
            assert_close_shutdown_order(root, shutdown_first).await;
        }
    }

    #[tokio::test]
    async fn select_file_racing_shutdown_cannot_recreate_stream_route() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-select-race-{}",
            Uuid::new_v4().simple()
        ));
        let engine = Arc::new(TorrentEngine::new(root.join("engine")).unwrap());
        let (session, handle) = local_torrent_fixture(&engine, root.join("session")).await;
        let id = handle.id();
        *engine.active.lock().await = Some(id);
        let token = "select-shutdown-race".to_string();
        engine.files.write().await.insert(
            token.clone(),
            StreamFile {
                torrent: handle.clone(),
                file_index: 0,
                size: 1,
                mime_type: "video/mp4",
                videos: vec![candidate(0, 1, "clip.mp4")],
            },
        );
        engine.request_shutdown();

        let (select_result, shutdown_result) = tokio::join!(
            engine.select_file(&token, 0),
            engine.shutdown_active_torrent()
        );
        let select_error = select_result
            .expect_err("seleção de arquivo deve ser recusada após sinalizar shutdown");
        assert!(
            select_error.contains("encerrado"),
            "erro inesperado: {select_error}"
        );
        shutdown_result.expect("shutdown deve encerrar torrent depois da seleção");
        assert_eq!(*engine.active.lock().await, None);
        assert!(engine.files.read().await.is_empty());
        assert!(!engine.network_stats().await.active);

        drop(handle);
        session.stop().await;
        drop(engine);
        let _ = std::fs::remove_dir_all(root);
    }

    #[tokio::test]
    async fn magnet_tracker_sanitizer_removes_private_and_unpinned_http_hosts() {
        let magnet = concat!(
            "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
            "&dn=fixture",
            "&tr=udp%3A%2F%2F127.0.0.1%3A6969%2Fannounce",
            "&tr=http%3A%2F%2F192.168.1.1%3A8080%2Fannounce",
            "&tr=udp%3A%2F%2F8.8.8.8%3A6969%2Fannounce",
            "&tr=https%3A%2F%2Ftracker.example%2Fannounce"
        );
        let sanitized = sanitize_magnet_trackers(magnet).await.unwrap();
        let parsed = Url::parse(&sanitized).unwrap();
        let pairs = parsed.query_pairs().collect::<Vec<_>>();

        assert!(pairs
            .iter()
            .any(|(key, value)| key == "xt" && value.starts_with("urn:btih:")));
        assert!(pairs
            .iter()
            .any(|(key, value)| key == "dn" && value == "fixture"));
        let trackers = pairs
            .iter()
            .filter(|(key, _)| key == "tr")
            .map(|(_, value)| value.as_ref())
            .collect::<Vec<_>>();
        assert_eq!(trackers, ["udp://8.8.8.8:6969/announce"]);
    }

    #[tokio::test]
    async fn session_loads_embedded_blocklist_and_rejects_non_public_peer_ranges() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-peer-blocklist-{}-{}",
            std::process::id(),
            Uuid::new_v4().simple()
        ));
        let download_dir = root.join("torrents");
        std::fs::create_dir_all(&download_dir).unwrap();
        let blocklist_url = prepare_peer_blocklist(&download_dir).unwrap();

        let session = Session::new_with_opts(
            root.clone(),
            SessionOptions {
                dht: None,
                disable_trackers: true,
                disable_local_service_discovery: true,
                listen: None,
                blocklist_url: Some(blocklist_url),
                ..SessionOptions::default()
            },
        )
        .await
        .expect("a sessão deve carregar a blocklist local");

        for raw in [
            "0.0.0.0",
            "10.1.2.3",
            "100.64.0.1",
            "127.0.0.1",
            "169.254.1.1",
            "172.16.0.1",
            "192.168.1.1",
            "224.0.0.1",
            "255.255.255.254",
            "::",
            "::1",
            "::ffff:192.168.1.1",
            "fc00::1",
            "fe80::1",
            "fec0::1",
            "ff02::1",
            "2001:db8::1",
        ] {
            let ip = raw.parse().unwrap();
            assert!(session.blocklist.has(ip), "{raw} must be blocked");
        }

        for raw in ["1.1.1.1", "8.8.8.8", "2606:4700:4700::1111"] {
            let ip = raw.parse().unwrap();
            assert!(!session.blocklist.has(ip), "{raw} must remain reachable");
        }

        session.stop().await;
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn torrent_session_options_apply_low_resource_limits() {
        let options = torrent_session_options("file:///tmp/cinehub-peer-blocklist.txt".into());

        assert_eq!(
            options.blocklist_url.as_deref(),
            Some("file:///tmp/cinehub-peer-blocklist.txt")
        );
        assert_eq!(options.peer_limit, Some(16));
        assert_eq!(options.concurrent_init_limit, Some(1));
        assert_eq!(options.runtime_worker_threads, Some(2));
        assert_eq!(
            options
                .connect
                .as_ref()
                .and_then(|connect| connect.peer_opts)
                .and_then(|peer| peer.max_request_window),
            Some(32)
        );
        assert!(options.disable_local_service_discovery);
        assert!(
            options
                .dht
                .as_ref()
                .is_some_and(|dht| dht.persistence.is_none()),
            "persistência DHT deve permanecer desativada"
        );
    }

    #[tokio::test]
    async fn graceful_shutdown_stops_initialized_librqbit_session() {
        let directory = std::env::temp_dir().join(format!(
            "cinehub-torrent-session-stop-{}",
            Uuid::new_v4().simple()
        ));
        // Keep the blocklist under this test's unique parent instead of the shared /tmp path.
        let engine = Arc::new(TorrentEngine::new(directory.join("torrents")).unwrap());
        let session = engine.session().await.expect("sessão deve inicializar");
        assert!(
            !session.cancellation_token().is_cancelled(),
            "sessão deve iniciar sem cancelamento"
        );

        let server = TorrentServerTask::start(engine);
        server
            .shutdown()
            .await
            .expect("shutdown sem torrent ativo deve concluir");

        assert!(
            session.cancellation_token().is_cancelled(),
            "shutdown deve cancelar as tarefas internas da sessão librqbit"
        );
        drop(session);
        let _ = std::fs::remove_dir_all(directory);
    }

    #[tokio::test]
    async fn graceful_shutdown_serves_http_then_closes_listener_and_is_idempotent() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let directory = std::env::temp_dir().join(format!(
            "cinehub-torrent-shutdown-{}",
            Uuid::new_v4().simple()
        ));
        let engine = Arc::new(TorrentEngine::new(directory.clone()).unwrap());
        let address: std::net::SocketAddr = engine
            .base_url
            .trim_start_matches("http://")
            .parse()
            .unwrap();
        let engine_for_assertions = engine.clone();
        let server = TorrentServerTask::start(engine);

        let mut connection = tokio::net::TcpStream::connect(address)
            .await
            .expect("listener deve aceitar conexão antes do shutdown");
        connection
            .write_all(
                b"GET /stream/not-found HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n",
            )
            .await
            .expect("deve enviar requisição HTTP");
        let mut response = Vec::new();
        tokio::time::timeout(
            Duration::from_secs(2),
            connection.read_to_end(&mut response),
        )
        .await
        .expect("endpoint HTTP deve responder dentro do limite")
        .expect("resposta HTTP deve ser lida");
        assert!(
            response.starts_with(b"HTTP/1.1 404"),
            "rota sem token deve responder 404; resposta: {}",
            String::from_utf8_lossy(&response)
        );
        drop(connection);

        let (first, second) = tokio::join!(server.shutdown(), server.shutdown());
        first.expect("primeiro shutdown deve concluir");
        second.expect("shutdown concorrente deve aguardar e concluir");
        assert!(engine_for_assertions.is_shutting_down());
        let open_error = engine_for_assertions
            .add_magnet(
                "magnet:?xt=urn:btih:0123456789012345678901234567890123456789".into(),
                None,
            )
            .await
            .expect_err("nova abertura deve ser recusada após o shutdown");
        assert!(
            open_error.contains("encerrado"),
            "mensagem inesperada ao bloquear abertura: {open_error}"
        );
        let select_error = engine_for_assertions
            .select_file("expired", 0)
            .await
            .expect_err("troca de arquivo deve ser recusada após o shutdown");
        assert!(
            select_error.contains("encerrado"),
            "mensagem inesperada ao bloquear troca de arquivo: {select_error}"
        );
        assert!(!engine_for_assertions.network_stats().await.active);
        server
            .shutdown()
            .await
            .expect("chamadas repetidas de shutdown devem ser seguras");

        assert!(
            tokio::net::TcpStream::connect(address).await.is_err(),
            "listener não deve aceitar conexões depois do shutdown"
        );
        let _ = std::fs::remove_dir_all(directory);
    }

    #[tokio::test]
    async fn failed_compensating_cleanup_is_tracked_for_later_retry() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-pending-cleanup-{}",
            Uuid::new_v4().simple()
        ));
        let engine = TorrentEngine::new(root.join("engine")).unwrap();
        let (session, handle) = local_torrent_fixture(&engine, root.join("session")).await;
        let id = handle.id();

        session
            .delete(TorrentIdOrHash::Id(id), false)
            .await
            .expect("remoção externa do fixture deve funcionar");
        let error = engine
            .delete_or_track(&session, id)
            .await
            .expect_err("falha de limpeza deve ser propagada");
        assert!(!error.is_empty());
        assert!(engine.pending_cleanup.lock().unwrap().contains(&id));

        session.stop().await;
        drop(handle);
        drop(engine);
        let _ = std::fs::remove_dir_all(root);
    }

    #[tokio::test]
    async fn shutdown_retry_clears_successfully_removed_pending_torrent() {
        let root = std::env::temp_dir().join(format!(
            "cinehub-torrent-pending-retry-{}",
            Uuid::new_v4().simple()
        ));
        let engine = TorrentEngine::new(root.join("engine")).unwrap();
        let (session, handle) = local_torrent_fixture(&engine, root.join("session")).await;
        let id = handle.id();
        engine.pending_cleanup.lock().unwrap().insert(id);

        engine
            .retry_pending_cleanup(&session)
            .await
            .expect("retry deve remover o torrent pendente");
        assert!(!engine.pending_cleanup.lock().unwrap().contains(&id));

        session.stop().await;
        drop(handle);
        drop(engine);
        let _ = std::fs::remove_dir_all(root);
    }
}
