//! Proxy de imagens isolado do proxy HLS, com destinos públicos e limites estritos.
use axum::{
    body::Body,
    extract::{Path, State},
    http::{header, StatusCode},
    response::Response,
    routing::get,
    Router,
};
use std::{
    collections::HashMap,
    net::SocketAddr,
    sync::Arc,
    time::{Duration, Instant},
};
use futures::StreamExt;
use reqwest::{Client, Url};
use tokio::{
    net::TcpListener,
    sync::{Mutex, Semaphore},
};
use uuid::Uuid;

const MAX_BYTES: usize = 8 * 1024 * 1024;
const CACHE_BYTES: usize = 12 * 1024 * 1024;
const MAX_URLS: usize = 512;
const MAX_REDIRECTS: usize = 3;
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
            permits: Arc::new(Semaphore::new(4)),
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
        let mut safe_urls = Vec::new();
        let mut safe_hosts = HashMap::<String, bool>::new();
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
            let host = url.host_str().unwrap_or_default().to_ascii_lowercase();
            let safe = if let Some(safe) = safe_hosts.get(&host) {
                *safe
            } else {
                let safe = crate::addon::is_safe_url(url.as_str()).await;
                safe_hosts.insert(host, safe);
                safe
            };
            if safe {
                safe_urls.push((raw.clone(), url));
            }
        }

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
    let _permit = state
        .permits
        .acquire()
        .await
        .map_err(|_| (StatusCode::SERVICE_UNAVAILABLE, "busy".into()))?;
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
        if !valid_url(&url) || !crate::addon::is_safe_url(url.as_str()).await {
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
            url = url
                .join(location)
                .map_err(|_| (StatusCode::BAD_GATEWAY, "invalid redirect".into()))?;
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
    let mut stream = response.bytes_stream();
    let mut body = Vec::new();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.map_err(|_| (StatusCode::BAD_GATEWAY, "incomplete image".into()))?;
        if body.len().saturating_add(chunk.len()) > MAX_BYTES {
            return Err((StatusCode::PAYLOAD_TOO_LARGE, "image exceeds 8 MiB".into()));
        }
        body.extend_from_slice(&chunk);
    }
    let body = bytes::Bytes::from(body);
    put_cached(&state, url.as_str(), body.clone(), mime).await;
    if url != original_url {
        put_cached(&state, original_url.as_str(), body.clone(), mime).await;
    }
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
        .header("access-control-allow-origin", "*")
        .body(Body::from(body))
        .map_err(|_| (StatusCode::INTERNAL_SERVER_ERROR, "response error".into()))
}
#[cfg(test)]
mod tests {
    use super::*;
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
