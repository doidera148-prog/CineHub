//! Proxy HTTP local autenticado para fontes de vídeo.
//!
//! HTTP progressivo mantém streaming em blocos e Range; playlists HLS e todos os recursos
//! filhos são reescritos para URLs locais autenticadas. DASH permanece desabilitado.
use std::{
    collections::HashMap,
    net::SocketAddr,
    sync::Arc,
    time::{Duration, Instant},
};

use axum::{
    body::{Body, Bytes},
    extract::{Path, State},
    http::{header, HeaderMap, HeaderValue, Method, StatusCode},
    response::Response,
    routing::any,
    Router,
};
use futures::stream;
use reqwest::{Client, Url};
use serde_json::Value;
use tokio::{net::TcpListener, sync::RwLock};
use uuid::Uuid;

const MAX_REDIRECTS: usize = 3;
const MAX_PARENT_SESSIONS: usize = 128;
const MAX_CHILD_RESOURCES: usize = 4096;
const SESSION_TTL: Duration = Duration::from_secs(4 * 60 * 60);

#[derive(Clone)]
struct Target {
    url: Url,
    headers: Vec<(header::HeaderName, HeaderValue)>,
    force_hls: bool,
    // Every child resource belongs to one root playback token.
    scope: String,
    is_child: bool,
    expires: Instant,
}

fn count_targets(sessions: &HashMap<String, Target>, is_child: bool) -> usize {
    sessions
        .values()
        .filter(|target| target.is_child == is_child)
        .count()
}

type SharedChildTokens = Arc<RwLock<HashMap<(String, String), Vec<String>>>>;

#[derive(Clone)]
struct ProxyState {
    client: Client,
    sessions: Arc<RwLock<HashMap<String, Target>>>,
    // (root playback token, URL) -> resource tokens. Credentials remain in Target.
    child_tokens: SharedChildTokens,
    #[cfg(test)]
    allow_loopback_targets: bool,
}

pub struct MediaProxy {
    address: SocketAddr,
    state: ProxyState,
}

impl MediaProxy {
    /// Inicia em loopback e porta efêmera; nunca expõe o proxy à rede local.
    pub async fn start() -> Result<Arc<Self>, String> {
        let listener = TcpListener::bind(("127.0.0.1", 0))
            .await
            .map_err(|e| format!("proxy de mídia: {e}"))?;
        let address = listener.local_addr().map_err(|e| e.to_string())?;
        // Sem timeout total: streams podem durar horas. DNS continua fixado em IPs públicos.
        let client = Client::builder()
            .connect_timeout(Duration::from_secs(12))
            .redirect(reqwest::redirect::Policy::none())
            .user_agent("CineHub/0.2 media-proxy")
            .dns_resolver(Arc::new(crate::addon::PublicResolver))
            .build()
            .map_err(|e| format!("cliente do proxy: {e}"))?;
        let state = ProxyState {
            client,
            sessions: Arc::new(RwLock::new(HashMap::new())),
            child_tokens: Arc::new(RwLock::new(HashMap::new())),
            #[cfg(test)]
            allow_loopback_targets: false,
        };
        let app = Router::new()
            .route("/media/{token}", any(proxy_request))
            .with_state(state.clone());
        tauri::async_runtime::spawn(async move {
            if let Err(e) = axum::serve(listener, app).await {
                eprintln!("servidor proxy de mídia encerrou: {e}");
            }
        });
        Ok(Arc::new(Self { address, state }))
    }

    /// Registra uma URL validada e retorna uma URL local imprevisível.
    pub async fn register(
        &self,
        raw_url: &str,
        hints: Option<&Value>,
        mime_type: Option<&str>,
    ) -> Result<String, String> {
        let url = Url::parse(raw_url.trim()).map_err(|_| "URL de mídia inválida".to_string())?;
        if !matches!(url.scheme(), "http" | "https")
            || url.host_str().is_none()
            || !url.username().is_empty()
            || url.password().is_some()
        {
            return Err(
                "somente fontes HTTP/HTTPS válidas, sem credenciais embutidas, podem usar o proxy"
                    .into(),
            );
        }
        if url.path().to_ascii_lowercase().ends_with(".mpd") {
            return Err("DASH ainda não está habilitado no proxy".into());
        }
        if !is_safe_proxy_url(&self.state, url.as_str()).await {
            return Err("fonte bloqueada: o proxy só aceita destinos públicos".into());
        }
        let headers = parse_request_headers(hints)?;
        let token = Uuid::new_v4().simple().to_string();
        let mut sessions = self.state.sessions.write().await;
        sessions.retain(|_, v| v.expires > Instant::now());
        let parent_count = count_targets(&sessions, false);
        if parent_count >= MAX_PARENT_SESSIONS {
            return Err("limite de sessões do proxy atingido".into());
        }
        let force_hls = mime_type.is_some_and(|m| m.to_ascii_lowercase().contains("mpegurl"))
            || url.path().to_ascii_lowercase().ends_with(".m3u8");
        sessions.insert(
            token.clone(),
            Target {
                url,
                headers,
                force_hls,
                scope: token.clone(),
                is_child: false,
                expires: Instant::now() + SESSION_TTL,
            },
        );
        Ok(format!(
            "http://{}:{}/media/{}",
            self.address.ip(),
            self.address.port(),
            token
        ))
    }

    /// Revoga uma reprodução e todos os recursos HLS filhos associados ao token raiz.
    /// A operação é idempotente para permitir limpeza em múltiplos caminhos de encerramento.
    pub async fn unregister(&self, raw_url: &str) -> Result<(), String> {
        let url = Url::parse(raw_url).map_err(|_| "URL local do proxy inválida".to_string())?;
        let expected_host = self.address.ip().to_string();
        if url.scheme() != "http"
            || url.host_str() != Some(expected_host.as_str())
            || url.port() != Some(self.address.port())
            || !url.username().is_empty()
            || url.password().is_some()
            || url.query().is_some()
            || url.fragment().is_some()
        {
            return Err("URL não pertence a esta instância do proxy".into());
        }

        let token = url
            .path()
            .strip_prefix("/media/")
            .ok_or_else(|| "caminho de sessão inválido".to_string())?;
        if token.len() != 32 || !token.bytes().all(|byte| byte.is_ascii_hexdigit()) {
            return Err("token de sessão inválido".into());
        }

        // Lock order matches register_child: sessions before child_tokens.
        let mut sessions = self.state.sessions.write().await;
        sessions.retain(|_, target| target.scope.as_str() != token);
        let mut child_tokens = self.state.child_tokens.write().await;
        child_tokens.retain(|(scope, _), _| scope.as_str() != token);
        Ok(())
    }
}

/// Apenas cabeçalhos de requisição explicitamente úteis; bloqueia framing e hop-by-hop.
fn parse_request_headers(
    hints: Option<&Value>,
) -> Result<Vec<(header::HeaderName, HeaderValue)>, String> {
    let Some(obj) = hints
        .and_then(|v| v.get("proxyHeaders"))
        .and_then(|v| v.get("request"))
        .and_then(Value::as_object)
    else {
        return Ok(Vec::new());
    };
    let allowed = ["authorization", "cookie", "origin", "referer", "user-agent"];
    const MAX_HEADER_VALUE_BYTES: usize = 4096;
    const MAX_HEADER_CONTEXT_BYTES: usize = 8 * 1024;
    let mut out: Vec<(header::HeaderName, HeaderValue)> = Vec::new();
    let mut total_bytes = 0usize;
    for (name, value) in obj {
        if !allowed.iter().any(|v| name.eq_ignore_ascii_case(v)) {
            continue;
        }
        let value = value
            .as_str()
            .ok_or("proxyHeaders contém valor não textual")?;
        if value.len() > MAX_HEADER_VALUE_BYTES {
            return Err("proxyHeaders excede o limite permitido".into());
        }
        let name = header::HeaderName::from_bytes(name.as_bytes())
            .map_err(|_| "nome de cabeçalho inválido")?;
        if out.iter().any(|(existing, _)| existing == &name) {
            return Err("proxyHeaders contém cabeçalho duplicado".into());
        }
        total_bytes = total_bytes
            .checked_add(name.as_str().len())
            .and_then(|size| size.checked_add(value.len()))
            .ok_or("proxyHeaders excede o limite permitido")?;
        if total_bytes > MAX_HEADER_CONTEXT_BYTES {
            return Err("proxyHeaders excede 8 KiB".into());
        }
        let value = HeaderValue::from_str(value).map_err(|_| "valor de cabeçalho inválido")?;
        out.push((name, value));
    }
    Ok(out)
}

async fn proxy_request(
    State(state): State<ProxyState>,
    Path(token): Path<String>,
    method: Method,
    incoming: HeaderMap,
) -> Result<Response, (StatusCode, String)> {
    if token.len() != 32 || !token.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err((StatusCode::NOT_FOUND, "não encontrado".into()));
    }
    if method != Method::GET && method != Method::HEAD && method != Method::OPTIONS {
        return Err((
            StatusCode::METHOD_NOT_ALLOWED,
            "método não permitido".into(),
        ));
    }
    if method == Method::OPTIONS {
        return Response::builder()
            .status(StatusCode::NO_CONTENT)
            .header("access-control-allow-origin", "*")
            .header("access-control-allow-methods", "GET, HEAD, OPTIONS")
            .header("access-control-allow-headers", "Range, If-Range")
            .body(Body::empty())
            .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()));
    }
    let target = {
        let mut sessions = state.sessions.write().await;
        let now = Instant::now();
        sessions.retain(|_, v| v.expires > now);
        let refreshed = sessions.get_mut(&token).map(|target| {
            target.expires = now + SESSION_TTL;
            (target.clone(), target.scope.clone(), target.is_child)
        });
        refreshed.map(|(target, scope, is_child)| {
            if is_child {
                if let Some(root) = sessions.get_mut(&scope) {
                    root.expires = now + SESSION_TTL;
                }
            }
            target
        })
    }
    .ok_or((StatusCode::NOT_FOUND, "sessão expirada".into()))?;

    let original_origin = target.url.origin();
    let mut url = target.url;
    let mut response = None;
    for _ in 0..=MAX_REDIRECTS {
        if !url.username().is_empty()
            || url.password().is_some()
            || !is_safe_proxy_url(&state, url.as_str()).await
        {
            return Err((StatusCode::FORBIDDEN, "redirecionamento bloqueado".into()));
        }
        let mut request = match method {
            Method::HEAD => state.client.head(url.clone()),
            _ => state.client.get(url.clone()),
        };
        for (name, value) in &target.headers {
            let sensitive = *name == header::AUTHORIZATION
                || *name == header::COOKIE
                || *name == header::ORIGIN
                || *name == header::REFERER;
            if !sensitive || url.origin() == original_origin {
                request = request.header(name, value);
            }
        }
        if let Some(range) = incoming.get(header::RANGE) {
            request = request.header(header::RANGE, range);
        }
        if let Some(if_range) = incoming.get(header::IF_RANGE) {
            request = request.header(header::IF_RANGE, if_range);
        }
        let upstream = request
            .send()
            .await
            .map_err(|e| (StatusCode::BAD_GATEWAY, format!("falha na fonte: {e}")))?;
        if upstream.status().is_redirection() {
            let location = upstream
                .headers()
                .get(header::LOCATION)
                .and_then(|v| v.to_str().ok())
                .ok_or((StatusCode::BAD_GATEWAY, "redirect sem Location".into()))?;
            url = url
                .join(location)
                .map_err(|_| (StatusCode::BAD_GATEWAY, "redirect inválido".into()))?;
            continue;
        }
        response = Some(upstream);
        break;
    }
    let upstream = response.ok_or((StatusCode::BAD_GATEWAY, "redirecionamentos demais".into()))?;
    let status =
        StatusCode::from_u16(upstream.status().as_u16()).unwrap_or(StatusCode::BAD_GATEWAY);
    let content_type = upstream
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .to_ascii_lowercase();
    if content_type.contains("application/dash+xml")
        || url.path().to_ascii_lowercase().ends_with(".mpd")
    {
        return Err((
            StatusCode::UNSUPPORTED_MEDIA_TYPE,
            "manifestos DASH ainda não são suportados pelo proxy seguro".into(),
        ));
    }
    let declared_hls = target.force_hls
        || content_type.contains("mpegurl")
        || url.path().to_ascii_lowercase().ends_with(".m3u8");
    let mut upstream = upstream;
    // Inspeciona um prefixo pequeno para detectar playlists HLS servidas sem extensão/MIME.
    // O prefixo é preservado e reenviado intacto quando o recurso é mídia binária.
    let mut prefix = Vec::new();
    if !declared_hls && status.is_success() && method != Method::HEAD {
        while prefix.len() < 10 {
            let next = tokio::time::timeout(Duration::from_secs(45), upstream.chunk())
                .await
                .map_err(|_| (StatusCode::GATEWAY_TIMEOUT, "timeout lendo mídia".into()))?
                .map_err(|e| (StatusCode::BAD_GATEWAY, e.to_string()))?;
            let Some(chunk) = next else { break };
            prefix.extend_from_slice(&chunk);
        }
    }
    let is_hls = declared_hls
        || prefix.starts_with(b"#EXTM3U")
        || prefix.starts_with(b"\xef\xbb\xbf#EXTM3U");
    let mut builder = Response::builder().status(status);
    if is_hls && status.is_success() && method != Method::HEAD {
        // Limita durante a leitura: não usar bytes() aqui, pois poderia alocar uma resposta
        // ilimitada antes de verificar o tamanho.
        let mut bytes = prefix;
        if bytes.len() > 4 * 1024 * 1024 {
            return Err((
                StatusCode::PAYLOAD_TOO_LARGE,
                "playlist HLS excede 4 MiB".into(),
            ));
        }
        loop {
            let next = tokio::time::timeout(Duration::from_secs(45), upstream.chunk())
                .await
                .map_err(|_| {
                    (
                        StatusCode::GATEWAY_TIMEOUT,
                        "timeout lendo playlist HLS".into(),
                    )
                })?
                .map_err(|e| (StatusCode::BAD_GATEWAY, e.to_string()))?;
            let Some(chunk) = next else { break };
            if bytes.len() + chunk.len() > 4 * 1024 * 1024 {
                return Err((
                    StatusCode::PAYLOAD_TOO_LARGE,
                    "playlist HLS excede 4 MiB".into(),
                ));
            }
            bytes.extend_from_slice(&chunk);
        }
        let playlist = String::from_utf8(bytes)
            .map_err(|_| (StatusCode::BAD_GATEWAY, "playlist HLS não é UTF-8".into()))?;
        // Uma playlist alcançada por redirect cross-origin não pode herdar Authorization/Cookie
        // da origem inicial ao registrar segmentos e playlists filhas.
        let playlist_headers = headers_for_origin(&target.headers, url.origin() == original_origin);
        let rewritten =
            rewrite_playlist(&state, &target.scope, &url, &playlist_headers, &playlist).await?;
        builder = builder.header(header::CONTENT_TYPE, "application/vnd.apple.mpegurl");
        builder = builder.header(header::CACHE_CONTROL, "no-store");
        builder = builder
            .header("access-control-allow-origin", "*")
            .header("access-control-allow-methods", "GET, HEAD, OPTIONS")
            .header("access-control-allow-headers", "Range, If-Range")
            .header(
                "access-control-expose-headers",
                "Content-Length, Content-Range, Accept-Ranges",
            );
        return builder
            .body(Body::from(rewritten))
            .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()));
    }
    for name in [
        header::CONTENT_TYPE,
        header::CONTENT_LENGTH,
        header::CONTENT_RANGE,
        header::ACCEPT_RANGES,
        header::ETAG,
        header::LAST_MODIFIED,
    ] {
        if let Some(value) = upstream.headers().get(&name) {
            builder = builder.header(name, value);
        }
    }
    // O token é uma credencial local; não há cookies de sessão e o CORS não permite credenciais.
    builder = builder
        .header("access-control-allow-origin", "*")
        .header("access-control-allow-methods", "GET, HEAD, OPTIONS")
        .header("access-control-allow-headers", "Range, If-Range")
        .header(
            "access-control-expose-headers",
            "Content-Length, Content-Range, Accept-Ranges",
        );
    let body = if method == Method::HEAD || status == StatusCode::NO_CONTENT {
        Body::empty()
    } else {
        let pending = if prefix.is_empty() {
            None
        } else {
            Some(Bytes::from(prefix))
        };
        let chunks = stream::unfold((upstream, pending), |(mut resp, pending)| async move {
            if let Some(first) = pending {
                return Some((Ok::<_, std::io::Error>(first), (resp, None)));
            }
            match tokio::time::timeout(Duration::from_secs(45), resp.chunk()).await {
                Ok(Ok(Some(bytes))) => Some((Ok(bytes), (resp, None))),
                Ok(Ok(None)) => None,
                Ok(Err(e)) => Some((Err(std::io::Error::other(e.to_string())), (resp, None))),
                Err(_) => Some((
                    Err(std::io::Error::new(
                        std::io::ErrorKind::TimedOut,
                        "timeout lendo mídia",
                    )),
                    (resp, None),
                )),
            }
        });
        Body::from_stream(chunks)
    };
    builder
        .body(body)
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()))
}

/// Uses the production DNS/IP policy; tests may opt into literal loopback-only targets.
async fn is_safe_proxy_url(state: &ProxyState, raw_url: &str) -> bool {
    #[cfg(test)]
    if state.allow_loopback_targets {
        return Url::parse(raw_url)
            .ok()
            .and_then(|url| url.host_str().map(str::to_owned))
            .and_then(|host| host.parse::<std::net::IpAddr>().ok())
            .is_some_and(|ip| ip.is_loopback());
    }
    #[cfg(not(test))]
    let _ = state;
    crate::addon::is_safe_url(raw_url).await
}

/// Preserva autenticação e contexto de origem somente ao continuar na mesma origem.
fn headers_for_origin(
    headers: &[(header::HeaderName, HeaderValue)],
    same_origin: bool,
) -> Vec<(header::HeaderName, HeaderValue)> {
    if same_origin {
        return headers.to_vec();
    }
    headers
        .iter()
        .filter(|(name, _)| {
            *name != header::AUTHORIZATION
                && *name != header::COOKIE
                && *name != header::ORIGIN
                && *name != header::REFERER
        })
        .cloned()
        .collect()
}

/// Extrai as referências de uma linha HLS e seus intervalos de bytes.
fn playlist_line_references(line: &str) -> Result<Vec<(std::ops::Range<usize>, String)>, String> {
    let trimmed = line.trim();
    if trimmed.is_empty() {
        return Ok(Vec::new());
    }
    if !trimmed.starts_with('#') {
        let start = line.find(trimmed).ok_or("linha HLS inválida")?;
        return Ok(vec![(start..start + trimmed.len(), trimmed.to_string())]);
    }

    let mut references = Vec::new();
    let mut search_from = 0;
    while let Some(relative) = line[search_from..].find("URI=\"") {
        let start = search_from + relative + 5;
        let end = line[start..]
            .find('"')
            .map(|n| start + n)
            .ok_or("atributo URI inválido na playlist")?;
        references.push((start..end, line[start..end].to_string()));
        search_from = end + 1;
    }
    Ok(references)
}

async fn rewrite_playlist(
    state: &ProxyState,
    scope: &str,
    base: &Url,
    headers: &[(header::HeaderName, HeaderValue)],
    playlist: &str,
) -> Result<String, (StatusCode, String)> {
    let playlist = playlist.trim_start_matches('\u{feff}');
    let mut output = Vec::new();
    for line in playlist.lines() {
        let references = playlist_line_references(line).map_err(|_| {
            (
                StatusCode::BAD_GATEWAY,
                "atributo URI inválido na playlist".into(),
            )
        })?;
        let mut rewritten = line.to_string();
        // Substitui do fim para o início para preservar os offsets originais.
        for (range, original) in references.into_iter().rev() {
            let local = register_child(state, scope, base, &original, headers).await?;
            rewritten.replace_range(range, &local);
        }
        output.push(rewritten);
    }
    Ok(format!("{}\n", output.join("\n")))
}

/// Resolve uma referência HLS e rejeita esquemas, hosts e credenciais que não sejam HTTP(S).
/// A validação DNS/IP é feita separadamente por is_safe_url antes do registro.
fn resolve_playlist_reference(base: &Url, reference: &str) -> Result<Url, String> {
    let url = base
        .join(reference)
        .map_err(|_| "referência HLS inválida".to_string())?;
    if !matches!(url.scheme(), "http" | "https")
        || url.host_str().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return Err("referência HLS não permitida".into());
    }
    Ok(url)
}

async fn register_child(
    state: &ProxyState,
    scope: &str,
    base: &Url,
    reference: &str,
    headers: &[(header::HeaderName, HeaderValue)],
) -> Result<String, (StatusCode, String)> {
    let url = resolve_playlist_reference(base, reference).map_err(|_| {
        (
            StatusCode::BAD_GATEWAY,
            "URI filha inválida na playlist".into(),
        )
    })?;
    if !is_safe_proxy_url(state, url.as_str()).await {
        return Err((
            StatusCode::FORBIDDEN,
            "playlist referencia destino não permitido".into(),
        ));
    }

    let child_headers = if url.origin() == base.origin() {
        headers.to_vec()
    } else {
        headers
            .iter()
            .filter(|(name, _)| {
                *name != header::AUTHORIZATION
                    && *name != header::COOKIE
                    && *name != header::ORIGIN
                    && *name != header::REFERER
            })
            .cloned()
            .collect()
    };
    let key = (scope.to_owned(), url.as_str().to_owned());

    // Lock order is stable (sessions, then child_tokens). Tokens are reusable only
    // inside the same root playback scope and with identical request headers.
    let now = Instant::now();
    let mut sessions = state.sessions.write().await;
    sessions.retain(|_, target| target.expires > now);
    let mut child_tokens = state.child_tokens.write().await;
    child_tokens.retain(|(owner, _), tokens| {
        let owner_is_active = sessions
            .get(owner)
            .is_some_and(|target| !target.is_child && target.expires > now);
        tokens.retain(|token| {
            owner_is_active
                && sessions.get(token).is_some_and(|target| {
                    target.is_child && target.scope.as_str() == owner.as_str()
                })
        });
        !tokens.is_empty()
    });

    if let Some(tokens) = child_tokens.get(&key) {
        for token in tokens {
            if let Some(target) = sessions.get_mut(token) {
                if target.headers == child_headers {
                    target.expires = now + SESSION_TTL;
                    return Ok(format!("/media/{token}"));
                }
            }
        }
    }

    let child_count = count_targets(&sessions, true);
    if child_count >= MAX_CHILD_RESOURCES {
        return Err((
            StatusCode::TOO_MANY_REQUESTS,
            "limite de recursos HLS atingido".into(),
        ));
    }

    let token = Uuid::new_v4().simple().to_string();
    let force_hls = url.path().to_ascii_lowercase().ends_with(".m3u8");
    let expires = now + SESSION_TTL;
    sessions.insert(
        token.clone(),
        Target {
            url,
            headers: child_headers,
            force_hls,
            scope: scope.to_owned(),
            is_child: true,
            expires,
        },
    );
    child_tokens.entry(key).or_default().push(token.clone());
    Ok(format!("/media/{token}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn local_test_state() -> ProxyState {
        ProxyState {
            client: Client::builder()
                .redirect(reqwest::redirect::Policy::none())
                .build()
                .unwrap(),
            sessions: Arc::new(RwLock::new(HashMap::new())),
            child_tokens: Arc::new(RwLock::new(HashMap::new())),
            allow_loopback_targets: true,
        }
    }

    #[tokio::test]
    async fn unregister_root_revokes_only_its_own_hls_resources() {
        let state = local_test_state();
        let base = Url::parse("http://127.0.0.1:43127/live/index.m3u8").unwrap();
        let first_scope = add_test_target(&state, base.clone(), true).await;
        let second_scope = add_test_target(&state, base.clone(), true).await;
        let headers = Vec::new();

        register_child(&state, &first_scope, &base, "segment.ts", &headers)
            .await
            .unwrap();
        register_child(&state, &second_scope, &base, "segment.ts", &headers)
            .await
            .unwrap();

        let proxy = MediaProxy {
            address: "127.0.0.1:43127".parse().unwrap(),
            state: state.clone(),
        };
        let first_url = format!("http://127.0.0.1:43127/media/{first_scope}");
        proxy.unregister(&first_url).await.unwrap();
        proxy.unregister(&first_url).await.unwrap();

        let sessions = state.sessions.read().await;
        assert!(!sessions.contains_key(&first_scope));
        assert!(!sessions.values().any(|target| target.scope == first_scope));
        assert!(sessions.contains_key(&second_scope));
        drop(sessions);

        let child_tokens = state.child_tokens.read().await;
        assert!(!child_tokens.keys().any(|(scope, _)| scope == &first_scope));
        assert!(child_tokens.keys().any(|(scope, _)| scope == &second_scope));
    }

    #[tokio::test]
    async fn unregister_rejects_urls_from_other_proxy_origins() {
        let state = local_test_state();
        let proxy = MediaProxy {
            address: "127.0.0.1:43127".parse().unwrap(),
            state,
        };
        assert!(proxy
            .unregister("http://127.0.0.1:43128/media/0123456789abcdef0123456789abcdef")
            .await
            .is_err());
        assert!(proxy
            .unregister("https://127.0.0.1:43127/media/0123456789abcdef0123456789abcdef")
            .await
            .is_err());
    }

    #[test]
    fn child_resource_quota_is_independent_from_parent_session_quota() {
        let mut sessions = HashMap::new();
        for index in 0..130 {
            let token = format!("{index:032x}");
            sessions.insert(
                token,
                Target {
                    url: Url::parse("https://cdn.example/segment.ts").unwrap(),
                    headers: Vec::new(),
                    force_hls: false,
                    scope: "root".to_owned(),
                    is_child: true,
                    expires: Instant::now() + SESSION_TTL,
                },
            );
        }
        assert_eq!(count_targets(&sessions, false), 0);
        assert_eq!(count_targets(&sessions, true), 130);
    }

    async fn start_test_server(app: Router) -> SocketAddr {
        let listener = TcpListener::bind(("127.0.0.1", 0)).await.unwrap();
        let address = listener.local_addr().unwrap();
        tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });
        address
    }

    async fn add_test_target(state: &ProxyState, url: Url, force_hls: bool) -> String {
        let token = Uuid::new_v4().simple().to_string();
        state.sessions.write().await.insert(
            token.clone(),
            Target {
                url,
                headers: Vec::new(),
                force_hls,
                scope: token.clone(),
                is_child: false,
                expires: Instant::now() + SESSION_TTL,
            },
        );
        token
    }

    async fn request_test_resource(
        state: &ProxyState,
        token: String,
        headers: HeaderMap,
    ) -> Response {
        proxy_request(State(state.clone()), Path(token), Method::GET, headers)
            .await
            .unwrap()
    }

    fn rewritten_token(text: &str) -> String {
        let marker = "/media/";
        let start = text.find(marker).expect("proxy URL missing") + marker.len();
        text[start..]
            .split(|ch: char| !ch.is_ascii_hexdigit())
            .next()
            .unwrap()
            .to_string()
    }

    async fn master_playlist() -> &'static str {
        "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1200000\nvariant.m3u8\n"
    }

    async fn variant_playlist() -> &'static str {
        "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF:4,\nsegment.ts\n#EXT-X-ENDLIST\n"
    }

    async fn test_segment(headers: HeaderMap) -> Response {
        if headers
            .get(header::RANGE)
            .is_some_and(|value| value == "bytes=1-3")
        {
            Response::builder()
                .status(StatusCode::PARTIAL_CONTENT)
                .header(header::CONTENT_TYPE, "video/mp2t")
                .header(header::CONTENT_RANGE, "bytes 1-3/6")
                .header(header::ACCEPT_RANGES, "bytes")
                .body(Body::from("bcd"))
                .unwrap()
        } else {
            Response::builder()
                .header(header::CONTENT_TYPE, "video/mp2t")
                .body(Body::from("abcdef"))
                .unwrap()
        }
    }

    async fn capture_redirected_playlist_headers(
        State(seen): State<Arc<std::sync::Mutex<Vec<bool>>>>,
        headers: HeaderMap,
    ) -> &'static str {
        seen.lock().unwrap().push(
            headers.contains_key(header::AUTHORIZATION)
                || headers.contains_key(header::COOKIE)
                || headers.contains_key(header::ORIGIN)
                || headers.contains_key(header::REFERER),
        );
        "#EXTM3U\nsegment.ts\n"
    }

    async fn capture_redirected_segment_headers(
        State(seen): State<Arc<std::sync::Mutex<Vec<bool>>>>,
        headers: HeaderMap,
    ) -> &'static str {
        seen.lock().unwrap().push(
            headers.contains_key(header::AUTHORIZATION)
                || headers.contains_key(header::COOKIE)
                || headers.contains_key(header::ORIGIN)
                || headers.contains_key(header::REFERER),
        );
        "segment"
    }

    #[tokio::test]
    async fn hls_redirect_to_another_origin_drops_credentials_and_origin_context() {
        let seen = Arc::new(std::sync::Mutex::new(Vec::new()));
        let destination = Router::new()
            .route(
                "/redirected.m3u8",
                axum::routing::get(capture_redirected_playlist_headers),
            )
            .route(
                "/segment.ts",
                axum::routing::get(capture_redirected_segment_headers),
            )
            .with_state(seen.clone());
        let destination_address = start_test_server(destination).await;

        let redirect_target = format!("http://{destination_address}/redirected.m3u8");
        let redirect = Router::new().route(
            "/start.m3u8",
            axum::routing::get(move || async move {
                axum::response::Redirect::temporary(&redirect_target)
            }),
        );
        let redirect_address = start_test_server(redirect).await;

        let state = local_test_state();
        let token = Uuid::new_v4().simple().to_string();
        state.sessions.write().await.insert(
            token.clone(),
            Target {
                url: Url::parse(&format!("http://{redirect_address}/start.m3u8")).unwrap(),
                headers: vec![
                    (
                        header::AUTHORIZATION,
                        HeaderValue::from_static("Bearer integration-test-secret"),
                    ),
                    (
                        header::COOKIE,
                        HeaderValue::from_static("session=integration-test-secret"),
                    ),
                    (
                        header::ORIGIN,
                        HeaderValue::from_static("https://origin.example"),
                    ),
                    (
                        header::REFERER,
                        HeaderValue::from_static("https://origin.example/watch?id=private"),
                    ),
                ],
                force_hls: true,
                scope: token.clone(),
                is_child: false,
                expires: Instant::now() + SESSION_TTL,
            },
        );

        let playlist_response = request_test_resource(&state, token, HeaderMap::new()).await;
        assert_eq!(playlist_response.status(), StatusCode::OK);
        let playlist_body = axum::body::to_bytes(playlist_response.into_body(), 1024 * 1024)
            .await
            .unwrap();
        let playlist = String::from_utf8(playlist_body.to_vec()).unwrap();
        let segment_token = rewritten_token(
            playlist
                .lines()
                .find(|line| line.starts_with("/media/"))
                .expect("redirected segment URI missing"),
        );

        let segment_response = request_test_resource(&state, segment_token, HeaderMap::new()).await;
        assert_eq!(segment_response.status(), StatusCode::OK);
        assert_eq!(
            &axum::body::to_bytes(segment_response.into_body(), 1024)
                .await
                .unwrap()[..],
            b"segment"
        );
        assert_eq!(
            *seen.lock().unwrap(),
            vec![false, false],
            "cross-origin redirects must not forward credentials or origin context"
        );
    }

    #[tokio::test]
    async fn hls_proxy_integration_rewrites_master_variant_key_and_segment_range() {
        let origin = Router::new()
            .route("/master.m3u8", axum::routing::get(master_playlist))
            .route("/variant.m3u8", axum::routing::get(variant_playlist))
            .route("/segment.ts", axum::routing::get(test_segment))
            .route(
                "/key.bin",
                axum::routing::get(|| async {
                    (
                        [(header::CONTENT_TYPE, "application/octet-stream")],
                        "0123456789abcdef",
                    )
                }),
            );
        let origin_address = start_test_server(origin).await;
        let state = local_test_state();
        let master_url = Url::parse(&format!("http://{origin_address}/master.m3u8")).unwrap();
        let master_token = add_test_target(&state, master_url, true).await;

        let master_response = request_test_resource(&state, master_token, HeaderMap::new()).await;
        assert_eq!(master_response.status(), StatusCode::OK);
        let master_body = axum::body::to_bytes(master_response.into_body(), 1024 * 1024)
            .await
            .unwrap();
        let master_text = String::from_utf8(master_body.to_vec()).unwrap();
        assert!(master_text.contains("#EXTM3U"));
        let variant_token = rewritten_token(&master_text);

        let variant_response = request_test_resource(&state, variant_token, HeaderMap::new()).await;
        assert_eq!(variant_response.status(), StatusCode::OK);
        let variant_body = axum::body::to_bytes(variant_response.into_body(), 1024 * 1024)
            .await
            .unwrap();
        let variant_text = String::from_utf8(variant_body.to_vec()).unwrap();
        assert!(variant_text.contains("#EXT-X-KEY:METHOD=AES-128"));
        let key_token = rewritten_token(
            variant_text
                .split("URI=\"")
                .nth(1)
                .expect("AES-128 key URI missing"),
        );
        let segment_token = rewritten_token(
            variant_text
                .lines()
                .find(|line| line.starts_with("/media/"))
                .expect("segment URI missing"),
        );

        let key_response = request_test_resource(&state, key_token, HeaderMap::new()).await;
        assert_eq!(key_response.status(), StatusCode::OK);
        let key_body = axum::body::to_bytes(key_response.into_body(), 1024)
            .await
            .unwrap();
        assert_eq!(&key_body[..], b"0123456789abcdef");

        let mut range_headers = HeaderMap::new();
        range_headers.insert(header::RANGE, HeaderValue::from_static("bytes=1-3"));
        let segment_response = request_test_resource(&state, segment_token, range_headers).await;
        assert_eq!(segment_response.status(), StatusCode::PARTIAL_CONTENT);
        assert_eq!(
            segment_response
                .headers()
                .get(header::CONTENT_RANGE)
                .unwrap(),
            "bytes 1-3/6"
        );
        let segment_body = axum::body::to_bytes(segment_response.into_body(), 1024)
            .await
            .unwrap();
        assert_eq!(&segment_body[..], b"bcd");
    }

    #[tokio::test]
    async fn repeated_live_playlist_resources_reuse_tokens_without_sharing_credentials() {
        let state = local_test_state();
        let base = Url::parse("http://127.0.0.1:43127/live/index.m3u8").unwrap();
        let first_headers = vec![(
            header::AUTHORIZATION,
            HeaderValue::from_static("Bearer first-account"),
        )];
        let second_headers = vec![(
            header::AUTHORIZATION,
            HeaderValue::from_static("Bearer second-account"),
        )];

        let first_scope = add_test_target(&state, base.clone(), false).await;
        let second_scope = add_test_target(&state, base.clone(), false).await;

        let first = register_child(
            &state,
            &first_scope,
            &base,
            "segment-001.ts",
            &first_headers,
        )
        .await
        .unwrap();
        let repeated = register_child(
            &state,
            &first_scope,
            &base,
            "segment-001.ts",
            &first_headers,
        )
        .await
        .unwrap();
        let different_credentials = register_child(
            &state,
            &first_scope,
            &base,
            "segment-001.ts",
            &second_headers,
        )
        .await
        .unwrap();
        let different_session = register_child(
            &state,
            &second_scope,
            &base,
            "segment-001.ts",
            &first_headers,
        )
        .await
        .unwrap();

        assert_eq!(
            first, repeated,
            "refresh should reuse a token within one scope"
        );
        assert_ne!(
            first, different_credentials,
            "different credentials need different tokens"
        );
        assert_ne!(
            first, different_session,
            "different playback scopes need different tokens"
        );

        assert_eq!(state.sessions.read().await.len(), 5);
        let child_tokens = state.child_tokens.read().await;
        let resource_url = "http://127.0.0.1:43127/live/segment-001.ts".to_owned();
        assert_eq!(child_tokens.len(), 2);
        assert_eq!(
            child_tokens
                .get(&(first_scope.clone(), resource_url.clone()))
                .unwrap()
                .len(),
            2,
            "one scope may retain separate tokens for distinct header contexts"
        );
        assert_eq!(
            child_tokens
                .get(&(second_scope, resource_url))
                .unwrap()
                .len(),
            1,
            "another playback scope must own a separate child token"
        );
    }

    #[test]
    fn proxy_headers_rejects_untrusted_framing_headers() {
        let hints = serde_json::json!({"proxyHeaders":{"request":{
            "Host":"internal.example", "Connection":"keep-alive", "Referer":"https://example.com/"
        }}});
        let parsed = parse_request_headers(Some(&hints)).unwrap();
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].0, header::REFERER);
    }

    #[test]
    fn proxy_headers_rejects_invalid_values() {
        let hints = serde_json::json!({"proxyHeaders":{"request":{"Referer":42}}});
        assert!(parse_request_headers(Some(&hints)).is_err());
    }

    #[test]
    fn proxy_headers_reject_case_insensitive_duplicates() {
        let hints = serde_json::json!({"proxyHeaders":{"request":{
            "Authorization":"Bearer first",
            "authorization":"Bearer second"
        }}});
        assert!(parse_request_headers(Some(&hints)).is_err());
    }

    #[test]
    fn proxy_headers_enforces_a_cumulative_eight_kibibyte_limit() {
        let value = "x".repeat(4096);
        let hints = serde_json::json!({"proxyHeaders":{"request":{
            "Authorization":value,
            "Cookie":value
        }}});
        assert!(parse_request_headers(Some(&hints)).is_err());
    }

    #[test]
    fn hls_relative_references_resolve_against_playlist_directory() {
        let base = Url::parse("https://cdn.example/live/master.m3u8").unwrap();
        let resolved = resolve_playlist_reference(&base, "720p/variant.m3u8").unwrap();
        assert_eq!(
            resolved.as_str(),
            "https://cdn.example/live/720p/variant.m3u8"
        );
    }

    #[test]
    fn hls_root_relative_and_protocol_relative_references_resolve() {
        let base = Url::parse("https://cdn.example/live/master.m3u8").unwrap();
        assert_eq!(
            resolve_playlist_reference(&base, "/segments/one.ts")
                .unwrap()
                .as_str(),
            "https://cdn.example/segments/one.ts"
        );
        assert_eq!(
            resolve_playlist_reference(&base, "//media.example/segment.ts")
                .unwrap()
                .as_str(),
            "https://media.example/segment.ts"
        );
    }

    #[test]
    fn hls_query_only_reference_keeps_current_resource_path() {
        let base = Url::parse("https://cdn.example/live/index.m3u8?token=old").unwrap();
        let resolved = resolve_playlist_reference(&base, "?token=new").unwrap();
        assert_eq!(
            resolved.as_str(),
            "https://cdn.example/live/index.m3u8?token=new"
        );
    }

    #[test]
    fn hls_references_reject_non_http_schemes_and_embedded_credentials() {
        let base = Url::parse("https://cdn.example/live/master.m3u8").unwrap();
        assert!(resolve_playlist_reference(&base, "javascript:alert(1)").is_err());
        assert!(resolve_playlist_reference(&base, "data:text/plain,test").is_err());
        assert!(
            resolve_playlist_reference(&base, "https://user:pass@cdn.example/segment.ts").is_err()
        );
    }

    #[test]
    fn hls_media_playlist_extracts_segments_and_whitespace_safely() {
        let line = "  segments/part-001.ts?token=a  ";
        let refs = playlist_line_references(line).unwrap();
        assert_eq!(refs.len(), 1);
        assert_eq!(refs[0].1, "segments/part-001.ts?token=a");
        assert_eq!(&line[refs[0].0.clone()], refs[0].1);
        assert!(playlist_line_references("   ").unwrap().is_empty());
    }

    #[test]
    fn hls_master_playlist_extracts_nested_variants_and_renditions() {
        let variant = playlist_line_references("#EXT-X-STREAM-INF:BANDWIDTH=2500000").unwrap();
        assert!(variant.is_empty());
        let rendition = playlist_line_references(
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",URI=\"audio/pt.m3u8\"",
        )
        .unwrap();
        assert_eq!(rendition.len(), 1);
        assert_eq!(rendition[0].1, "audio/pt.m3u8");

        let iframe = playlist_line_references(
            "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=800000,URI=\"iframe/low.m3u8\"",
        )
        .unwrap();
        assert_eq!(iframe[0].1, "iframe/low.m3u8");
        let nested = playlist_line_references("video/1080p/index.m3u8").unwrap();
        assert_eq!(nested[0].1, "video/1080p/index.m3u8");
    }

    #[test]
    fn hls_key_map_part_and_preload_uri_attributes_are_extracted() {
        let lines = [
            "#EXT-X-KEY:METHOD=AES-128,URI=\"keys/key.bin\",IV=0x01",
            "#EXT-X-SESSION-KEY:METHOD=AES-128,URI=\"keys/session.bin\"",
            "#EXT-X-MAP:URI=\"init/init.mp4\",BYTERANGE=\"720@0\"",
            "#EXT-X-PART:DURATION=0.5,URI=\"parts/part-01.m4s\"",
            "#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"parts/part-02.m4s\"",
            "#EXT-X-RENDITION-REPORT:URI=\"../audio/index.m3u8\"",
        ];
        let expected = [
            "keys/key.bin",
            "keys/session.bin",
            "init/init.mp4",
            "parts/part-01.m4s",
            "parts/part-02.m4s",
            "../audio/index.m3u8",
        ];
        for (line, expected) in lines.into_iter().zip(expected) {
            let refs = playlist_line_references(line).unwrap();
            assert_eq!(refs.len(), 1, "{line}");
            assert_eq!(refs[0].1, expected, "{line}");
        }
    }

    #[test]
    fn hls_uri_attributes_reject_unterminated_quotes() {
        assert!(playlist_line_references("#EXT-X-KEY:METHOD=AES-128,URI=\"keys/key.bin").is_err());
    }

    #[test]
    fn blob_origin_does_not_recurse_for_nested_blob_urls() {
        // Regressão para RUSTSEC-2026-0592: 10 mil prefixos blob: não podem
        // causar recursão ilimitada nem stack overflow em Url::origin().
        let nested = format!("{}https://example.com/", "blob:".repeat(10_000));
        let url = Url::parse(&nested).expect("URL blob aninhada deve ser analisada");
        assert!(
            !url.origin().is_tuple(),
            "blob: aninhado sem esquema interno permitido deve ter origem opaca"
        );
    }

    #[test]
    fn redirected_hls_playlist_does_not_inherit_sensitive_headers() {
        let headers = vec![
            (
                header::AUTHORIZATION,
                HeaderValue::from_static("Bearer secret"),
            ),
            (header::COOKIE, HeaderValue::from_static("session=secret")),
            (
                header::ORIGIN,
                HeaderValue::from_static("https://origin.example"),
            ),
            (
                header::REFERER,
                HeaderValue::from_static("https://origin.example/watch?id=private"),
            ),
        ];

        let same_origin = headers_for_origin(&headers, true);
        assert_eq!(same_origin.len(), 4);

        let redirected = headers_for_origin(&headers, false);
        assert!(redirected.is_empty());
    }
}
