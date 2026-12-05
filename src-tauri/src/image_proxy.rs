//! Proxy de imagens isolado do proxy HLS, com destinos públicos e limites estritos.
use axum::{
    body::Body,
    extract::{Path, State},
    http::{header, StatusCode},
    response::Response,
    routing::get,
    Router,
};
use futures::StreamExt;
use reqwest::{Client, Url};
use std::{
    collections::HashMap,
    net::SocketAddr,
    sync::Arc,
    time::{Duration, Instant},
};
use tokio::{
    net::TcpListener,
    sync::{Mutex, Semaphore},
};
use uuid::Uuid;

const MAX_BYTES: usize = 8 * 1024 * 1024;
const CACHE_BYTES: usize = 4 * 1024 * 1024;
const MAX_URLS: usize = 512;
const MAX_REDIRECTS: usize = 3;
const DNS_CONCURRENCY: usize = 4;
const MAX_DNS_HOSTS_PER_BATCH: usize = 64;
const DNS_LOOKUP_TIMEOUT: Duration = Duration::from_secs(3);
const DNS_BATCH_TIMEOUT: Duration = Duration::from_secs(8);
const TTL: Duration = Duration::from_secs(900);
const MIME: &[&str] = &[
    "image/jpeg",
    "image/png",
    "image/webp",
    "image/gif",
    "image/avif",
];

#[derive(Clone)]
struct Registered {
    url: Url,
    expires: Instant,
}
struct Cached {
    body: bytes::Bytes,
    mime: &'static str,
    touched: Instant,
}
#[derive(Clone)]
struct StateData {
    client: Client,
    urls: Arc<Mutex<HashMap<String, Registered>>>,
    cache: Arc<Mutex<HashMap<String, Cached>>>,
    cache_size: Arc<Mutex<usize>>,
    permits: Arc<Semaphore>,
    dns_permits: Arc<Semaphore>,
}
pub struct ImageProxy {
    address: SocketAddr,
    state: StateData,
}

impl ImageProxy {
    pub async fn start() -> Result<Arc<Self>, String> {
        let listener = TcpListener::bind(("127.0.0.1", 0))
            .await
            .map_err(|e| e.to_string())?;
        let address = listener.local_addr().map_err(|e| e.to_string())?;
        let client = Client::builder()
            .connect_timeout(Duration::from_secs(5))
            .redirect(reqwest::redirect::Policy::none())
            .user_agent("CineHub/0.2 image-proxy")
            .dns_resolver(Arc::new(crate::addon::PublicResolver))
            .build()
            .map_err(|e| e.to_string())?;
        let state = StateData {
            client,
            urls: Arc::new(Mutex::new(HashMap::new())),
            cache: Arc::new(Mutex::new(HashMap::new())),
            cache_size: Arc::new(Mutex::new(0)),
            permits: Arc::new(Semaphore::new(1)),
            dns_permits: Arc::new(Semaphore::new(DNS_CONCURRENCY)),
        };
        let app = Router::new()
            .route("/image/{token}", get(serve_image))
            .with_state(state.clone());
        tauri::async_runtime::spawn(async move {
            if let Err(e) = axum::serve(listener, app).await {
                eprintln!("image proxy: {e}");
            }
        });
        Ok(Arc::new(Self { address, state }))
    }

    pub async fn register_batch(
        &self,
        raw_urls: &[String],
    ) -> Result<HashMap<String, String>, String> {
        if raw_urls.len() > 256 {
            return Err("lote de imagens excede 256 URLs".into());
        }
        let mut candidates = Vec::new();
        let mut probes = HashMap::<String, String>::new();
        for raw in raw_urls {
            if raw.len() > 2048 {
                continue;
            }
            let Ok(url) = Url::parse(raw.trim()) else {
                continue;
            };
            if !valid_url(&url) {
                continue;
            }
            let key = dns_cache_key(&url);
            probes.entry(key.clone()).or_insert_with(|| url.to_string());
            candidates.push((raw.clone(), url, key));
        }
        if probes.len() > MAX_DNS_HOSTS_PER_BATCH {
            return Err("lote de imagens contém hosts demais para validação DNS".into());
        }

        // A semáforo é compartilhado por todos os lotes: mesmo chamadas IPC concorrentes
        // nunca iniciam mais de quatro verificações DNS simultâneas nesta instância.
        let dns_permits = Arc::clone(&self.state.dns_permits);
        let checks = futures::stream::iter(probes.into_iter().map(|(key, probe)| {
            let dns_permits = Arc::clone(&dns_permits);
            async move {
                let Ok(_permit) = dns_permits.acquire_owned().await else {
                    return (key, false);
                };
                let safe =
                    tokio::time::timeout(DNS_LOOKUP_TIMEOUT, crate::addon::is_safe_url(&probe))
                        .await
                        .unwrap_or(false);
                (key, safe)
            }
        }))
        .buffer_unordered(DNS_CONCURRENCY)
        .collect::<Vec<_>>();
        let safe_hosts: HashMap<String, bool> = tokio::time::timeout(DNS_BATCH_TIMEOUT, checks)
            .await
            .map_err(|_| "tempo limite ao validar hosts de imagens".to_string())?
            .into_iter()
            .collect();
        let safe_urls: Vec<(String, Url)> = candidates
            .into_iter()
            .filter_map(|(raw, url, key)| {
                safe_hosts
                    .get(&key)
                    .copied()
                    .unwrap_or(false)
                    .then_some((raw, url))
            })
            .collect();

        let now = Instant::now();
        let mut urls = self.state.urls.lock().await;
        urls.retain(|_, item| item.expires > now);
        let mut result = HashMap::new();
        for (raw, url) in safe_urls {
            let token = urls
                .iter()
                .find_map(|(token, item)| (item.url == url).then(|| token.clone()))
                .unwrap_or_else(|| Uuid::new_v4().simple().to_string());
            if !urls.contains_key(&token) {
                if urls.len() >= MAX_URLS {
                    continue;
                }
                urls.insert(
                    token.clone(),
                    Registered {
                        url,
                        expires: now + TTL,
                    },
                );
            } else if let Some(item) = urls.get_mut(&token) {
                item.expires = now + TTL;
            }
            result.insert(
                raw,
                format!(
                    "http://{}:{}/image/{token}",
                    self.address.ip(),
                    self.address.port()
                ),
            );
        }
        Ok(result)
    }
}

fn dns_cache_key(url: &Url) -> String {
    format!(
        "{}://{}:{}",
        url.scheme(),
        url.host_str().unwrap_or_default().to_ascii_lowercase(),
        url.port_or_known_default().unwrap_or_default()
    )
}

fn valid_url(url: &Url) -> bool {
    matches!(url.scheme(), "http" | "https")
        && url.host_str().is_some()
        && url.username().is_empty()
        && url.password().is_none()
        && !url.host_str().is_some_and(|h| {
            h.eq_ignore_ascii_case("localhost")
                || h.to_ascii_lowercase().ends_with(".local")
                || h.to_ascii_lowercase().ends_with(".localhost")
        })
}
fn redirect_target(current: &Url, location: &str) -> Result<Url, (StatusCode, String)> {
    let target = current
        .join(location)
        .map_err(|_| (StatusCode::BAD_GATEWAY, "invalid redirect".into()))?;
    if !valid_url(&target) || !crate::addon::literal_host_is_public(target.as_str()) {
        return Err((StatusCode::FORBIDDEN, "blocked destination".into()));
    }
    Ok(target)
}

async fn read_limited<S, E>(mut stream: S, max_bytes: usize) -> Result<bytes::Bytes, StatusCode>
where
    S: futures::Stream<Item = Result<bytes::Bytes, E>> + Unpin,
{
    let mut body = Vec::new();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.map_err(|_| StatusCode::BAD_GATEWAY)?;
        if body.len().saturating_add(chunk.len()) > max_bytes {
            return Err(StatusCode::PAYLOAD_TOO_LARGE);
        }
        body.extend_from_slice(&chunk);
    }
    Ok(bytes::Bytes::from(body))
}

fn image_mime(value: &str) -> Option<&'static str> {
    let mime = value.split(';').next()?.trim().to_ascii_lowercase();
    MIME.iter().copied().find(|allowed| *allowed == mime)
}
async fn serve_image(
    State(state): State<StateData>,
    Path(token): Path<String>,
) -> Result<Response, (StatusCode, String)> {
    if token.len() != 32 || !token.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err((StatusCode::NOT_FOUND, "not found".into()));
    }
    // Valida o token e atende cache hits antes de consumir o único slot de fetch.
    // Assim, tokens inválidos/cache hits não ficam presos atrás de uma transferência lenta.
    let target = {
        let mut urls = state.urls.lock().await;
        urls.retain(|_, v| v.expires > Instant::now());
        urls.get(&token).cloned()
    }
    .ok_or((StatusCode::NOT_FOUND, "expired".into()))?;
    if let Some((body, mime)) = get_cached(&state, target.url.as_str()).await {
        return respond(body, mime);
    }

    let _permit = state
        .permits
        .acquire()
        .await
        .map_err(|_| (StatusCode::SERVICE_UNAVAILABLE, "busy".into()))?;

    // Outro request pode ter preenchido o cache enquanto este aguardava o slot.
    // Revalida também o token para respeitar expiração durante a espera.
    let target = {
        let mut urls = state.urls.lock().await;
        urls.retain(|_, v| v.expires > Instant::now());
        urls.get(&token).cloned()
    }
    .ok_or((StatusCode::NOT_FOUND, "expired".into()))?;
    if let Some((body, mime)) = get_cached(&state, target.url.as_str()).await {
        return respond(body, mime);
    }
    let original_url = target.url;
    let mut url = original_url.clone();
    let mut final_response = None;
    for _ in 0..=MAX_REDIRECTS {
        if !valid_url(&url) {
            return Err((StatusCode::FORBIDDEN, "blocked destination".into()));
        }
        let safe =
            tokio::time::timeout(DNS_LOOKUP_TIMEOUT, crate::addon::is_safe_url(url.as_str()))
                .await
                .unwrap_or(false);
        if !safe {
            return Err((StatusCode::FORBIDDEN, "blocked destination".into()));
        }
        let response = state
            .client
            .get(url.clone())
            .timeout(Duration::from_secs(12))
            .send()
            .await
            .map_err(|_| (StatusCode::BAD_GATEWAY, "image fetch failed".into()))?;
        if response.status().is_redirection() {
            let location = response
                .headers()
                .get(header::LOCATION)
                .and_then(|v| v.to_str().ok())
                .ok_or((StatusCode::BAD_GATEWAY, "invalid redirect".into()))?;
            url = redirect_target(&url, location)?;
            continue;
        }
        if !response.status().is_success() {
            return Err((StatusCode::BAD_GATEWAY, "upstream rejected image".into()));
        }
        final_response = Some(response);
        break;
    }
    let response = final_response.ok_or((StatusCode::BAD_GATEWAY, "too many redirects".into()))?;
    let mime = response
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .and_then(image_mime)
        .ok_or((
            StatusCode::UNSUPPORTED_MEDIA_TYPE,
            "raster image required".into(),
        ))?;
    if response
        .content_length()
        .is_some_and(|n| n > MAX_BYTES as u64)
    {
        return Err((StatusCode::PAYLOAD_TOO_LARGE, "image exceeds 8 MiB".into()));
    }
    let body = read_limited(response.bytes_stream(), MAX_BYTES)
        .await
        .map_err(|status| {
            if status == StatusCode::PAYLOAD_TOO_LARGE {
                (status, "image exceeds 8 MiB".into())
            } else {
                (status, "incomplete image".into())
            }
        })?;
    // Cache pela URL registrada: evita duplicar a mesma imagem após redirects.
    put_cached(&state, original_url.as_str(), body.clone(), mime).await;
    respond(body, mime)
}
async fn get_cached(state: &StateData, url: &str) -> Option<(bytes::Bytes, &'static str)> {
    let mut cache = state.cache.lock().await;
    let entry = cache.get_mut(url)?;
    if entry.touched.elapsed() > TTL {
        let old = cache.remove(url)?;
        let mut size = state.cache_size.lock().await;
        *size = size.saturating_sub(old.body.len());
        return None;
    }
    entry.touched = Instant::now();
    Some((entry.body.clone(), entry.mime))
}
async fn put_cached(state: &StateData, url: &str, body: bytes::Bytes, mime: &'static str) {
    if body.len() > CACHE_BYTES {
        return;
    }
    let mut cache = state.cache.lock().await;
    let mut size = state.cache_size.lock().await;
    if let Some(old) = cache.remove(url) {
        *size = size.saturating_sub(old.body.len());
    }
    while size.saturating_add(body.len()) > CACHE_BYTES {
        let Some(key) = cache
            .iter()
            .min_by_key(|(_, v)| v.touched)
            .map(|(k, _)| k.clone())
        else {
            break;
        };
        if let Some(old) = cache.remove(&key) {
            *size = size.saturating_sub(old.body.len());
        }
    }
    *size += body.len();
    cache.insert(
        url.into(),
        Cached {
            body,
            mime,
            touched: Instant::now(),
        },
    );
}
fn respond(body: bytes::Bytes, mime: &'static str) -> Result<Response, (StatusCode, String)> {
    Response::builder()
        .status(StatusCode::OK)
        .header(header::CONTENT_TYPE, mime)
        .header("x-content-type-options", "nosniff")
        .header(header::CACHE_CONTROL, "private, max-age=300")
        .body(Body::from(body))
        .map_err(|_| (StatusCode::INTERNAL_SERVER_ERROR, "response error".into()))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn dns_cache_key_keeps_scheme_and_effective_port_distinct() {
        let https = Url::parse("https://cdn.example.org/poster.jpg").unwrap();
        let http = Url::parse("http://cdn.example.org/poster.jpg").unwrap();
        let custom_port = Url::parse("https://cdn.example.org:8443/poster.jpg").unwrap();

        assert_ne!(dns_cache_key(&https), dns_cache_key(&http));
        assert_ne!(dns_cache_key(&https), dns_cache_key(&custom_port));
    }

    #[test]
    fn rejects_svg_and_non_images() {
        assert_eq!(image_mime("image/svg+xml"), None);
        assert_eq!(image_mime("text/html"), None);
        assert_eq!(image_mime("image/png; charset=binary"), Some("image/png"));
        for mime in MIME {
            assert_eq!(image_mime(mime), Some(*mime));
        }
    }
    #[test]
    fn redirects_resolve_relative_paths_and_reject_unsafe_schemes_or_hosts() {
        let base = Url::parse("https://cdn.example.org/images/poster.jpg").unwrap();
        assert_eq!(
            redirect_target(&base, "../cover.webp").unwrap().as_str(),
            "https://cdn.example.org/cover.webp"
        );
        for location in [
            "file:///etc/passwd",
            "http://localhost/private.png",
            "https://host.local/private.png",
            "https://user:pass@cdn.example.org/private.png",
        ] {
            assert_eq!(
                redirect_target(&base, location).unwrap_err().0,
                StatusCode::FORBIDDEN,
                "{location}"
            );
        }
        assert_eq!(
            redirect_target(&base, "http://[::1]/private.png")
                .unwrap_err()
                .0,
            StatusCode::FORBIDDEN
        );
    }

    #[tokio::test]
    async fn streamed_body_limit_accepts_exact_limit_without_content_length() {
        let stream = futures::stream::iter(vec![
            Ok::<_, std::io::Error>(bytes::Bytes::from_static(b"1234")),
            Ok(bytes::Bytes::from_static(b"5678")),
        ]);
        let body = read_limited(stream, 8).await.unwrap();
        assert_eq!(body, bytes::Bytes::from_static(b"12345678"));
    }

    #[tokio::test]
    async fn streamed_body_limit_rejects_oversized_payload_without_content_length() {
        let stream = futures::stream::iter(vec![
            Ok::<_, std::io::Error>(bytes::Bytes::from_static(b"1234")),
            Ok(bytes::Bytes::from_static(b"5678")),
        ]);
        assert_eq!(
            read_limited(stream, 7).await.unwrap_err(),
            StatusCode::PAYLOAD_TOO_LARGE
        );
    }

    #[tokio::test]
    async fn streamed_body_limit_rejects_incomplete_upstream_stream() {
        let stream = futures::stream::iter(vec![
            Ok::<_, std::io::Error>(bytes::Bytes::from_static(b"1234")),
            Err(std::io::ErrorKind::BrokenPipe.into()),
        ]);
        assert_eq!(
            read_limited(stream, 8).await.unwrap_err(),
            StatusCode::BAD_GATEWAY
        );
    }

    #[test]
    fn rejects_local_and_credential_urls() {
        for raw in [
            "file:///tmp/a",
            "http://user:pass@example.com/a",
            "http://localhost/a",
            "https://host.local/a",
        ] {
            assert!(!valid_url(&Url::parse(raw).unwrap()));
        }
        assert!(valid_url(
            &Url::parse("https://cdn.example.org/a.webp").unwrap()
        ));
    }
}
