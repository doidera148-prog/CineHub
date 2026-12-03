//! Cliente do protocolo de addons do Stremio.
//!
//! Um addon é um servidor HTTP que publica `manifest.json` e responde às rotas:
//!   /catalog/{tipo}/{id}.json            (ou /catalog/{tipo}/{id}/search=texto.json)
//!   /meta/{tipo}/{id}.json
//!   /stream/{tipo}/{id}.json

use std::collections::{HashMap, HashSet};
use std::fmt::Write as _;
use std::net::{IpAddr, SocketAddr};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use reqwest::dns::{Addrs, Name, Resolve, Resolving};
use reqwest::{Client, Url};
use serde::{Deserialize, Serialize};
use serde_json::Value;

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Manifest {
    pub id: String,
    pub version: String,
    pub name: String,
    #[serde(default)]
    pub description: Option<String>,
    #[serde(default)]
    pub logo: Option<String>,
    #[serde(default)]
    pub types: Vec<String>,
    #[serde(default)]
    pub id_prefixes: Option<Vec<String>>,
    #[serde(default)]
    pub resources: Vec<Resource>,
    #[serde(default)]
    pub catalogs: Vec<CatalogDef>,
}

/// Recurso pode ser apenas o nome ("meta") ou um objeto com tipos e prefixos próprios.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
#[serde(untagged)]
pub enum Resource {
    Name(String),
    Detailed(ResourceDetail),
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ResourceDetail {
    pub name: String,
    #[serde(default)]
    pub types: Option<Vec<String>>,
    #[serde(default)]
    pub id_prefixes: Option<Vec<String>>,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CatalogDef {
    #[serde(rename = "type")]
    pub kind: String,
    pub id: String,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub extra: Vec<ExtraDef>,
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ExtraDef {
    pub name: String,
    #[serde(default)]
    pub is_required: bool,
}

impl CatalogDef {
    /// Catálogos que exigem um parâmetro (ex.: busca) não entram na página inicial.
    pub fn requires_extra(&self) -> bool {
        self.extra.iter().any(|e| e.is_required)
    }

    pub fn supports_search(&self) -> bool {
        self.extra.iter().any(|e| e.name == "search")
    }

    pub fn supports_skip(&self) -> bool {
        self.extra.iter().any(|e| e.name == "skip")
    }
}

/// Addon instalado: URL do manifest e o manifest já lido.
#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct Installed {
    pub transport_url: String,
    pub manifest: Manifest,
}

impl Installed {
    /// Endereço base das rotas do addon (o manifest sem "/manifest.json").
    pub fn base(&self) -> String {
        // Query e fragmento não fazem parte do caminho das rotas: "…/manifest.json?key=x"
        // vira "…" (antes, o sufixo não era encontrado e as rotas ficavam quebradas).
        let without_query = self
            .transport_url
            .split(['?', '#'])
            .next()
            .unwrap_or(&self.transport_url);
        without_query
            .strip_suffix("/manifest.json")
            .unwrap_or(without_query)
            .to_string()
    }

    /// Verifica se o addon responde ao recurso para este tipo e id, como o Stremio faz.
    pub fn supports(&self, resource: &str, kind: &str, id: &str) -> bool {
        let m = &self.manifest;
        m.resources.iter().any(|r| {
            let (name, types, prefixes) = match r {
                Resource::Name(n) => (n.as_str(), None, None),
                Resource::Detailed(d) => {
                    (d.name.as_str(), d.types.as_ref(), d.id_prefixes.as_ref())
                }
            };
            if name != resource {
                return false;
            }
            let types = types.unwrap_or(&m.types);
            let prefixes = prefixes.or(m.id_prefixes.as_ref());
            types.iter().any(|t| t == kind)
                && prefixes.is_none_or(|p| p.iter().any(|pre| id.starts_with(pre.as_str())))
        })
    }
}

/// Identificação enviada aos addons: sempre a versão real do app.
const USER_AGENT: &str = concat!("CineHub/", env!("CARGO_PKG_VERSION"));

/// Máximo de redirecionamentos seguidos ao falar com um addon.
const ADDON_MAX_REDIRECTS: usize = 5;

/// Resolvedor de DNS que entrega só endereços públicos. Como a conexão usa estes endereços,
/// um nome que aponte para a rede interna é recusado mesmo que a checagem anterior tenha passado.
pub(crate) struct PublicResolver;

impl Resolve for PublicResolver {
    fn resolve(&self, name: Name) -> Resolving {
        let host = name.as_str().to_string();
        Box::pin(async move {
            let found: Vec<SocketAddr> = tokio::net::lookup_host((host.as_str(), 0))
                .await?
                .filter(|a| ip_is_public(a.ip()))
                .collect();
            if found.is_empty() {
                return Err("endereço não permitido ou inexistente".into());
            }
            Ok(Box::new(found.into_iter()) as Addrs)
        })
    }
}

/// Cliente para os addons. Segue redirecionamentos, mas só até um limite e só para
/// endereços públicos (literais checados aqui; nomes checados pelo resolvedor).
pub fn client() -> Client {
    let policy = reqwest::redirect::Policy::custom(|attempt| {
        if attempt.previous().len() >= ADDON_MAX_REDIRECTS {
            attempt.error("redirecionamentos demais")
        } else if !literal_host_is_public(attempt.url().as_str()) {
            attempt.error("redirecionamento para endereço não permitido")
        } else {
            attempt.follow()
        }
    });
    Client::builder()
        .timeout(Duration::from_secs(30))
        .user_agent(USER_AGENT)
        .redirect(policy)
        .dns_resolver(Arc::new(PublicResolver))
        .build()
        .expect("não foi possível criar o cliente HTTP")
}

/// Tamanho máximo de uma resposta de addon (8 MiB). Evita que um addon mal configurado
/// consuma toda a memória do aparelho.
pub const MAX_BODY: usize = 8 * 1024 * 1024;

const CACHE_TTL: Duration = Duration::from_secs(6 * 60 * 60);
const MAX_STALE_WHILE_REVALIDATE: Duration = Duration::from_secs(12 * 60 * 60);
const MAX_STALE_IF_ERROR: Duration = Duration::from_secs(24 * 60 * 60);
const CACHE_MAX_ENTRIES: usize = 500;
/// Limite do cache pelo tamanho das respostas originais (o valor já decodificado ocupa mais).
const CACHE_MAX_BYTES: usize = 8 * 1024 * 1024;

/// Recurso que o addon respondeu 404 (ou equivalente): não é pedido de novo por um tempo.
const MISS_TTL: Duration = Duration::from_secs(60);
/// Tentativas em erros passageiros (conexão ou 5xx) e a pausa entre elas.
const ATTEMPTS: u32 = 2;
const RETRY_DELAY: Duration = Duration::from_millis(400);

struct CacheEntry {
    /// Quando foi gravada: junto com `ttl`, define a validade.
    stored: Instant,
    ttl: Duration,
    stale_while_revalidate: Duration,
    stale_if_error: Duration,
    /// Último uso (contador): define quem sai primeiro quando o cache enche (LRU).
    used: u64,
    value: Value,
    size: usize,
}

#[derive(Default)]
struct CacheInner {
    map: HashMap<String, CacheEntry>,
    misses: HashMap<String, Instant>,
    refreshing: HashSet<String>,
    bytes: usize,
    tick: u64,
}

/// Cache em memória das respostas dos addons, para não refazer as mesmas chamadas.
/// Quando enche, sai primeiro o item menos usado recentemente (e não tudo de uma vez).
#[derive(Clone, Default)]
pub struct Cache {
    inner: Arc<Mutex<CacheInner>>,
}

impl Cache {
    fn get(&self, key: &str) -> Option<Value> {
        let mut inner = self.inner.lock().ok()?;
        inner.tick += 1;
        let tick = inner.tick;
        let entry = inner.map.get_mut(key)?;
        if entry.stored.elapsed() >= entry.ttl {
            return None;
        }
        entry.used = tick;
        Some(entry.value.clone())
    }

    fn stale_while_revalidate(&self, key: &str) -> Option<Value> {
        let mut inner = self.inner.lock().ok()?;
        inner.tick += 1;
        let tick = inner.tick;
        let entry = inner.map.get_mut(key)?;
        let age = entry.stored.elapsed();
        if age < entry.ttl || age >= entry.ttl.saturating_add(entry.stale_while_revalidate) {
            return None;
        }
        entry.used = tick;
        Some(entry.value.clone())
    }
    fn stale_if_error(&self, key: &str) -> Option<Value> {
        let mut inner = self.inner.lock().ok()?;
        inner.tick += 1;
        let tick = inner.tick;
        let entry = inner.map.get_mut(key)?;
        let age = entry.stored.elapsed();
        if age < entry.ttl || age >= entry.ttl.saturating_add(entry.stale_if_error) {
            return None;
        }
        entry.used = tick;
        Some(entry.value.clone())
    }
    fn begin_refresh(&self, key: &str) -> bool {
        self.inner
            .lock()
            .map(|mut inner| inner.refreshing.insert(key.to_string()))
            .unwrap_or(false)
    }
    fn finish_refresh(&self, key: &str) {
        if let Ok(mut inner) = self.inner.lock() {
            inner.refreshing.remove(key);
        }
    }
    /// Lembra que o recurso não existe, para não pedir de novo logo em seguida.
    fn note_miss(&self, key: String) {
        let Ok(mut inner) = self.inner.lock() else {
            return;
        };
        if inner.misses.len() >= CACHE_MAX_ENTRIES {
            inner.misses.clear();
        }
        inner.misses.insert(key, Instant::now());
    }

    fn recently_missing(&self, key: &str) -> bool {
        self.inner
            .lock()
            .ok()
            .and_then(|i| i.misses.get(key).map(|t| t.elapsed() < MISS_TTL))
            .unwrap_or(false)
    }

    fn put(
        &self,
        key: String,
        value: Value,
        size: usize,
        ttl: Duration,
        stale_while_revalidate: Duration,
        stale_if_error: Duration,
    ) {
        let Ok(mut inner) = self.inner.lock() else {
            return;
        };
        // Não admite uma única entrada maior que o orçamento total.
        if size > CACHE_MAX_BYTES {
            return;
        }
        // Regravar a mesma chave substitui a antiga antes de medir o espaço.
        if let Some(old) = inner.map.remove(&key) {
            inner.bytes = inner.bytes.saturating_sub(old.size);
        }
        while !inner.map.is_empty()
            && (inner.map.len() >= CACHE_MAX_ENTRIES
                || inner.bytes.saturating_add(size) > CACHE_MAX_BYTES)
        {
            let Some(oldest) = inner
                .map
                .iter()
                .min_by_key(|(_, e)| e.used)
                .map(|(k, _)| k.clone())
            else {
                break;
            };
            if let Some(removed) = inner.map.remove(&oldest) {
                inner.bytes = inner.bytes.saturating_sub(removed.size);
            }
        }
        inner.tick += 1;
        let used = inner.tick;
        inner.bytes += size;
        inner.map.insert(
            key,
            CacheEntry {
                stored: Instant::now(),
                ttl,
                stale_while_revalidate,
                stale_if_error,
                used,
                value,
                size,
            },
        );
    }

    #[cfg(test)]
    fn len(&self) -> usize {
        self.inner.lock().map(|i| i.map.len()).unwrap_or(0)
    }
}

pub async fn fetch_manifest(client: &Client, url: &str) -> Result<Manifest, String> {
    let body = read_capped(client, url, MAX_BODY).await?;
    serde_json::from_slice(&body).map_err(|e| format!("manifest inválido: {e}"))
}

/// Falha ao buscar um recurso, classificada para decidir entre tentar de novo, guardar o 404 ou só relatar.
enum Failure {
    /// Conexão ou 5xx: pode melhorar numa nova tentativa.
    Transient(String),
    /// Limitação temporária do provedor (HTTP 429); nunca deve virar cache de ausência.
    RateLimited(String, Duration),
    /// 4xx: o recurso não existe para este addon.
    NotFound(String),
    /// Outros erros (corpo grande demais, status inesperado).
    Other(String),
}

impl Failure {
    fn message(self) -> String {
        match self {
            Failure::Transient(m) | Failure::NotFound(m) | Failure::Other(m) => m,
            Failure::RateLimited(m, _) => m,
        }
    }
}

/// Corpo de um recurso e até quanto tempo pode ficar no cache (zero = não guardar).
struct Fetched {
    body: Vec<u8>,
    ttl: Duration,
    stale_while_revalidate: Duration,
    stale_if_error: Duration,
}

/// Streams mudam com frequência e respostas vazias não podem ficar presas no cache longo.
/// Só catálogos/metadados mantêm cache; buscas de fontes são sempre consultadas novamente.
fn resource_cache_policy(
    url: &str,
    headers: &reqwest::header::HeaderMap,
) -> (Duration, Duration, Duration) {
    if url.contains("/stream/") {
        return (Duration::ZERO, Duration::ZERO, Duration::ZERO);
    }
    cache_policy(headers)
}

/// Lê max-age e janelas stale com limites locais.
fn cache_policy(headers: &reqwest::header::HeaderMap) -> (Duration, Duration, Duration) {
    let Some(cc) = headers
        .get(reqwest::header::CACHE_CONTROL)
        .and_then(|v| v.to_str().ok())
        .map(str::to_ascii_lowercase)
    else {
        return (CACHE_TTL, Duration::ZERO, Duration::ZERO);
    };
    if cc
        .split(',')
        .map(str::trim)
        .any(|d| matches!(d, "no-store" | "no-cache"))
    {
        return (Duration::ZERO, Duration::ZERO, Duration::ZERO);
    }
    let directive = |name: &str| {
        cc.split(',')
            .map(str::trim)
            .find_map(|d| d.strip_prefix(name))
            .and_then(|v| v.trim().trim_matches('"').parse::<u64>().ok())
            .map(Duration::from_secs)
            .unwrap_or(Duration::ZERO)
    };
    let ttl = if cc.contains("max-age=") {
        directive("max-age=")
    } else {
        CACHE_TTL
    }
    .min(CACHE_TTL);
    (
        ttl,
        directive("stale-while-revalidate=").min(MAX_STALE_WHILE_REVALIDATE),
        directive("stale-if-error=").min(MAX_STALE_IF_ERROR),
    )
}

async fn fetch_once(client: &Client, url: &str, max: usize) -> Result<Fetched, Failure> {
    let mut resp = client
        .get(url)
        .send()
        .await
        .map_err(|e| Failure::Transient(format!("falha ao conectar: {e}")))?;
    let status = resp.status();
    if status == reqwest::StatusCode::TOO_MANY_REQUESTS {
        let retry_after = resp
            .headers()
            .get(reqwest::header::RETRY_AFTER)
            .and_then(|value| value.to_str().ok())
            .and_then(|value| value.trim().parse::<u64>().ok())
            .map(|seconds| Duration::from_secs(seconds.clamp(1, 30)))
            .unwrap_or(Duration::from_secs(2));
        return Err(Failure::RateLimited(
            format!("HTTP {status} (limite de requisições)"),
            retry_after,
        ));
    }
    if status.is_server_error() {
        return Err(Failure::Transient(format!("HTTP {status}")));
    }
    if status.is_client_error() {
        return Err(Failure::NotFound(format!("HTTP {status}")));
    }
    let (ttl, mut stale_while_revalidate, mut stale_if_error) =
        resource_cache_policy(url, resp.headers());
    // Fallback local apenas para catálogos: não servir streams, metadados ou legendas
    // antigos além da política publicada pelo addon.
    if !ttl.is_zero() && url.contains("/catalog/") {
        if stale_while_revalidate.is_zero() {
            stale_while_revalidate = MAX_STALE_WHILE_REVALIDATE;
        }
        if stale_if_error.is_zero() {
            stale_if_error = MAX_STALE_IF_ERROR;
        }
    }
    let body = read_body(&mut resp, max).await.map_err(Failure::Other)?;
    Ok(Fetched {
        body,
        ttl,
        stale_while_revalidate,
        stale_if_error,
    })
}

/// Busca com novas tentativas só para erros passageiros.
async fn fetch_retrying(client: &Client, url: &str, max: usize) -> Result<Fetched, Failure> {
    let mut last = None;
    let mut next_delay = RETRY_DELAY;
    for attempt in 0..ATTEMPTS {
        if attempt > 0 {
            tokio::time::sleep(next_delay).await;
        }
        match fetch_once(client, url, max).await {
            Ok(f) => return Ok(f),
            Err(Failure::Transient(m)) => {
                last = Some(Failure::Transient(m));
                next_delay = RETRY_DELAY;
            }
            Err(Failure::RateLimited(m, retry_after)) => {
                last = Some(Failure::RateLimited(m, retry_after));
                next_delay = retry_after;
            }
            Err(other) => return Err(other),
        }
    }
    Err(last.unwrap_or_else(|| Failure::Transient("sem resposta".into())))
}

/// Estimativa conservadora do heap ocupado por um JSON já desserializado.
/// Inclui nós, buffers de strings/chaves e capacidade estrutural aproximada; o
/// tamanho do corpo HTTP sozinho subestima bastante arrays e objetos pequenos.
fn estimated_json_heap(value: &Value) -> usize {
    let node = std::mem::size_of::<Value>();
    match value {
        Value::Null | Value::Bool(_) | Value::Number(_) => node,
        Value::String(text) => node.saturating_add(text.len()),
        Value::Array(items) => items.iter().fold(
            node.saturating_add(items.len().saturating_mul(std::mem::size_of::<Value>())),
            |total, item| total.saturating_add(estimated_json_heap(item)),
        ),
        Value::Object(fields) => fields.iter().fold(
            node.saturating_add(fields.len().saturating_mul(
                std::mem::size_of::<(String, Value)>() + 3 * std::mem::size_of::<usize>(),
            )),
            |total, (key, item)| {
                total
                    .saturating_add(key.len())
                    .saturating_add(estimated_json_heap(item))
            },
        ),
    }
}

fn store_fetched(cache: &Cache, url: &str, fetched: Fetched) -> Result<Value, String> {
    let value: Value =
        serde_json::from_slice(&fetched.body).map_err(|e| format!("resposta inválida: {e}"))?;
    if !fetched.ttl.is_zero() {
        let estimated_size = fetched
            .body
            .len()
            .saturating_add(url.len())
            .saturating_add(estimated_json_heap(&value));
        cache.put(
            url.to_string(),
            value.clone(),
            estimated_size,
            fetched.ttl,
            fetched.stale_while_revalidate,
            fetched.stale_if_error,
        );
    }
    Ok(value)
}
fn spawn_cache_refresh(client: &Client, cache: &Cache, url: &str) {
    if !cache.begin_refresh(url) {
        return;
    }
    let client = client.clone();
    let cache = cache.clone();
    let url = url.to_string();
    tokio::spawn(async move {
        if let Ok(fetched) = fetch_retrying(&client, &url, MAX_BODY).await {
            let _ = store_fetched(&cache, &url, fetched);
        }
        cache.finish_refresh(&url);
    });
}
/// Serve cache antigo enquanto atualiza em segundo plano ou em falhas transitórias.
async fn fetch_value(client: &Client, cache: &Cache, url: &str) -> Result<Value, String> {
    if let Some(value) = cache.get(url) {
        return Ok(value);
    }
    if let Some(stale) = cache.stale_while_revalidate(url) {
        spawn_cache_refresh(client, cache, url);
        return Ok(stale);
    }
    let stale_fallback = cache.stale_if_error(url);
    if cache.recently_missing(url) {
        return stale_fallback
            .ok_or_else(|| "o addon não tem este recurso (tentativa recente)".into());
    }
    let fetched = if let Some(stale) = stale_fallback.as_ref() {
        match tokio::time::timeout(
            Duration::from_secs(7),
            fetch_retrying(client, url, MAX_BODY),
        )
        .await
        {
            Ok(result) => result,
            Err(_) => return Ok(stale.clone()),
        }
    } else {
        fetch_retrying(client, url, MAX_BODY).await
    };
    match fetched {
        Ok(response) => store_fetched(cache, url, response),
        Err(Failure::NotFound(message)) => {
            cache.note_miss(url.to_string());
            stale_fallback.ok_or(message)
        }
        Err(failure) => stale_fallback.ok_or_else(|| failure.message()),
    }
}

/// Lê um catálogo. `extra` vem já codificado, ex.: "search=dark" ou vazio.
pub async fn catalog(
    client: &Client,
    cache: &Cache,
    a: &Installed,
    kind: &str,
    id: &str,
    extra: &str,
) -> Result<Vec<Value>, String> {
    let url = if extra.is_empty() {
        format!("{}/catalog/{}/{}.json", a.base(), enc(kind), enc(id))
    } else {
        format!(
            "{}/catalog/{}/{}/{}.json",
            a.base(),
            enc(kind),
            enc(id),
            extra
        )
    };
    let v = fetch_value(client, cache, &url).await?;
    Ok(v.get("metas")
        .and_then(Value::as_array)
        .cloned()
        .unwrap_or_default())
}

pub async fn meta(
    client: &Client,
    cache: &Cache,
    a: &Installed,
    kind: &str,
    id: &str,
) -> Result<Option<Value>, String> {
    let url = format!("{}/meta/{}/{}.json", a.base(), enc(kind), enc(id));
    let v = fetch_value(client, cache, &url).await?;
    Ok(v.get("meta").filter(|m| !m.is_null()).cloned())
}

pub async fn streams(
    client: &Client,
    cache: &Cache,
    a: &Installed,
    kind: &str,
    id: &str,
) -> Result<Vec<Value>, String> {
    let url = format!("{}/stream/{}/{}.json", a.base(), enc(kind), enc(id));
    let v = fetch_value(client, cache, &url).await?;
    Ok(v.get("streams")
        .and_then(Value::as_array)
        .cloned()
        .unwrap_or_default())
}

/// Legendas externas do recurso "subtitles" (rota /subtitles/{tipo}/{id}.json).
pub async fn subtitles(
    client: &Client,
    cache: &Cache,
    a: &Installed,
    kind: &str,
    id: &str,
) -> Result<Vec<Value>, String> {
    let url = format!("{}/subtitles/{}/{}.json", a.base(), enc(kind), enc(id));
    let v = fetch_value(client, cache, &url).await?;
    Ok(v.get("subtitles")
        .and_then(Value::as_array)
        .cloned()
        .unwrap_or_default())
}

/// Baixa um recurso até `max` bytes. Respostas maiores são recusadas.
pub async fn read_capped(client: &Client, url: &str, max: usize) -> Result<Vec<u8>, String> {
    fetch_retrying(client, url, max)
        .await
        .map(|f| f.body)
        .map_err(Failure::message)
}

/// Limite de redirecionamentos seguidos ao baixar uma legenda.
const MAX_REDIRECTS: usize = 3;

/// Cliente que NÃO segue redirecionamentos sozinho: cada destino é validado antes.
pub fn client_no_redirect() -> Client {
    Client::builder()
        .timeout(Duration::from_secs(20))
        .user_agent(USER_AGENT)
        .redirect(reqwest::redirect::Policy::none())
        .dns_resolver(Arc::new(PublicResolver))
        .build()
        .expect("não foi possível criar o cliente HTTP")
}

/// true se o endereço IP é público (não loopback, privado, reservado, etc.).
/// IPv6 mapeado para IPv4 (::ffff:a.b.c.d) é avaliado como o IPv4 correspondente.
pub fn ip_is_public(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => {
            let [a, b, c, _] = v4.octets();
            let reserved = a == 0                        // 0.0.0.0/8
                || (a == 100 && (b & 0xc0) == 64)        // 100.64.0.0/10 (CGNAT, ex.: Tailscale)
                || (a == 192 && b == 0 && c == 0)        // 192.0.0.0/24 (protocolos IETF)
                || (a == 198 && (b & 0xfe) == 18)        // 198.18.0.0/15 (testes de rede)
                || (a == 192 && b == 88 && c == 99)      // 192.88.99.0/24 (relay 6to4 obsoleto)
                || a >= 240; // 240.0.0.0/4 (reservado)
            !(v4.is_private()
                || v4.is_loopback()
                || v4.is_link_local()
                || v4.is_unspecified()
                || v4.is_broadcast()
                || v4.is_documentation()
                || v4.is_multicast()
                || reserved)
        }
        IpAddr::V6(v6) => {
            if let Some(v4) = v6.to_ipv4_mapped() {
                return ip_is_public(IpAddr::V4(v4));
            }

            let octets = v6.octets();
            // Preserve DNS64/NAT64 on IPv6-only networks, but validate the embedded IPv4
            // address too. Otherwise a public translation prefix could tunnel to RFC1918.
            const NAT64_WELL_KNOWN_PREFIX: [u8; 12] =
                [0x00, 0x64, 0xff, 0x9b, 0, 0, 0, 0, 0, 0, 0, 0];
            if octets[..12] == NAT64_WELL_KNOWN_PREFIX {
                let embedded =
                    std::net::Ipv4Addr::new(octets[12], octets[13], octets[14], octets[15]);
                return ip_is_public(IpAddr::V4(embedded));
            }

            let segments = v6.segments();
            // Accept only IPv6 Global Unicast (2000::/3). Special-purpose ranges
            // inside that allocation are filtered below using the IANA registry.
            let global_unicast = segments[0] & 0xe000 == 0x2000;
            let ietf_protocol_assignment = segments[0] == 0x2001 && segments[1] < 0x0200;
            let globally_reachable_ietf_exception = (segments[1] == 0x0001
                    && segments[2..7].iter().all(|segment| *segment == 0)
                    && matches!(segments[7], 1..=3))
                    || segments[1] == 0x0003 // 2001:3::/32 (AMT)
                    || (segments[1] == 0x0004 && segments[2] == 0x0112) // AS112-v6
                    || (0x0020..=0x002f).contains(&segments[1]) // ORCHIDv2
                    || (0x0030..=0x003f).contains(&segments[1]); // Drone Remote ID

            let documentation = segments[0] == 0x2001 && segments[1] == 0x0db8
                || (segments[0] == 0x3fff && segments[1] & 0xf000 == 0);
            let six_to_four = segments[0] == 0x2002;
            let srv6_sid = segments[0] == 0x5f00;

            global_unicast
                && !(ietf_protocol_assignment && !globally_reachable_ietf_exception)
                && !documentation
                && !six_to_four
                && !srv6_sid
        }
    }
}

/// Checagem só dos literais (sem rede): esquema, nomes locais e IPs escritos diretamente.
pub fn literal_host_is_public(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    if !matches!(url.scheme(), "http" | "https") {
        return false;
    }
    let Some(host) = url.host_str() else {
        return false;
    };
    let host = host
        .trim_start_matches('[')
        .trim_end_matches(']')
        .to_lowercase();
    if host == "localhost" || host.ends_with(".local") || host.ends_with(".localhost") {
        return false;
    }
    match host.parse::<IpAddr>() {
        Ok(ip) => ip_is_public(ip),
        Err(_) => true,
    }
}

/// Checagem completa: o host precisa resolver para pelo menos um IP público.
/// Respostas DNS mistas podem ocorrer em redes móveis, DNS filtrado ou split-horizon;
/// isso não abre acesso à rede privada porque PublicResolver filtra novamente os IPs
/// no momento da conexão HTTP e só entrega endereços públicos ao cliente.
pub async fn is_safe_url(raw: &str) -> bool {
    if !literal_host_is_public(raw) {
        return false;
    }
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    let Some(host) = url.host_str() else {
        return false;
    };
    let host = host
        .trim_start_matches('[')
        .trim_end_matches(']')
        .to_string();
    if host.parse::<IpAddr>().is_ok() {
        return true; // IP literal já verificado acima
    }
    let port = url.port_or_known_default().unwrap_or(443);
    match tokio::net::lookup_host((host, port)).await {
        Ok(addrs) => addrs.into_iter().any(|addr| ip_is_public(addr.ip())),
        Err(_) => false,
    }
}

/// Baixa uma legenda pública, validando cada redirecionamento e limitando o tamanho.
pub async fn fetch_public_capped(
    client: &Client,
    raw: &str,
    max: usize,
) -> Result<Vec<u8>, String> {
    let mut current = Url::parse(raw).map_err(|_| "URL inválida".to_string())?;
    for _ in 0..=MAX_REDIRECTS {
        if !is_safe_url(current.as_str()).await {
            return Err("destino bloqueado por segurança".into());
        }
        let mut resp = client
            .get(current.clone())
            .send()
            .await
            .map_err(|e| format!("falha ao conectar: {e}"))?;
        if resp.status().is_redirection() {
            let location = resp
                .headers()
                .get(reqwest::header::LOCATION)
                .and_then(|v| v.to_str().ok())
                .ok_or_else(|| "redirecionamento sem destino".to_string())?;
            current = current
                .join(location)
                .map_err(|_| "redirecionamento inválido".to_string())?;
            continue;
        }
        return read_body(&mut resp, max).await;
    }
    Err("redirecionamentos demais".into())
}

async fn read_body(resp: &mut reqwest::Response, max: usize) -> Result<Vec<u8>, String> {
    let status = resp.status();
    if !status.is_success() {
        return Err(format!("HTTP {status}"));
    }
    if resp
        .content_length()
        .is_some_and(|length| length > max as u64)
    {
        return Err("resposta grande demais".into());
    }
    let capacity = resp.content_length().unwrap_or(0).min(max as u64) as usize;
    let mut body = Vec::with_capacity(capacity);
    while let Some(chunk) = resp
        .chunk()
        .await
        .map_err(|e| format!("falha ao ler resposta: {e}"))?
    {
        if body.len().saturating_add(chunk.len()) > max {
            return Err("resposta grande demais".into());
        }
        body.extend_from_slice(&chunk);
    }
    Ok(body)
}

/// Lê uma resposta já recebida sem permitir que seu corpo ultrapasse o limite.
pub async fn read_response_capped(
    resp: &mut reqwest::Response,
    max: usize,
) -> Result<Vec<u8>, String> {
    read_body(resp, max).await
}

/// Codifica um segmento de URL, mantendo ":" (usado em ids como "tt123:1:2").
pub fn enc(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || b"-_.~:".contains(&b) {
            out.push(b as char);
        } else {
            let _ = write!(out, "%{b:02X}");
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    fn installed(json: &str) -> Installed {
        Installed {
            transport_url: "https://addon.example/manifest.json".into(),
            manifest: serde_json::from_str(json).unwrap(),
        }
    }

    #[tokio::test]
    async fn response_reader_rejects_chunked_body_over_limit() {
        use axum::{
            body::{Body, Bytes},
            http::Response,
            routing::get,
            Router,
        };

        let app = Router::new().route(
            "/",
            get(|| async {
                let chunks = futures::stream::iter(vec![
                    Ok::<_, std::io::Error>(Bytes::from_static(b"1234")),
                    Ok::<_, std::io::Error>(Bytes::from_static(b"5678")),
                ]);
                Response::new(Body::from_stream(chunks))
            }),
        );
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap();
        let server = tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });

        let client = reqwest::Client::new();
        let mut response = client
            .get(format!("http://{address}/"))
            .send()
            .await
            .unwrap();
        assert_eq!(response.content_length(), None);
        assert!(read_body(&mut response, 6).await.is_err());

        server.abort();
    }

    #[test]
    fn resource_matching_follows_stremio_rules() {
        let a = installed(
            r#"{"id":"x","version":"1","name":"X","types":["movie","series"],
                "idPrefixes":["tt"],
                "resources":["catalog","meta",{"name":"stream","types":["movie"],"idPrefixes":["tt"]}]}"#,
        );
        assert!(a.supports("meta", "series", "tt123"));
        assert!(!a.supports("meta", "series", "xx1"));
        assert!(a.supports("stream", "movie", "tt1"));
        assert!(!a.supports("stream", "series", "tt1"));
    }

    #[test]
    fn base_ignores_query_and_fragment() {
        let mut a = installed(r#"{"id":"x","version":"1","name":"X"}"#);
        a.transport_url = "https://addon.example/manifest.json?key=abc".into();
        assert_eq!(a.base(), "https://addon.example");
        a.transport_url = "https://addon.example/cfg/tok/manifest.json#x".into();
        assert_eq!(a.base(), "https://addon.example/cfg/tok");
    }

    #[test]
    fn decoded_json_cache_estimate_includes_heap_and_keys() {
        let value = serde_json::json!({
            "items": ["one", "two", "three"],
            "metadata": { "provider": "anime-provider" }
        });
        let estimate = estimated_json_heap(&value);
        let encoded = serde_json::to_vec(&value).unwrap().len();
        assert!(estimate > encoded);
    }

    #[test]
    fn cache_rejects_single_entry_over_memory_budget() {
        let cache = Cache::default();
        cache.put(
            "oversized".into(),
            Value::Null,
            CACHE_MAX_BYTES + 1,
            CACHE_TTL,
            Duration::ZERO,
            Duration::ZERO,
        );
        assert_eq!(cache.len(), 0);
    }

    #[test]
    fn cache_evicts_least_recently_used_first() {
        let cache = Cache::default();
        for i in 0..CACHE_MAX_ENTRIES {
            cache.put(
                format!("k{i}"),
                Value::Null,
                1,
                CACHE_TTL,
                Duration::ZERO,
                Duration::ZERO,
            );
        }
        // Usa k0: ele passa a ser o mais recente, então quem sai é k1.
        assert!(cache.get("k0").is_some());
        cache.put(
            "novo".into(),
            Value::Null,
            1,
            CACHE_TTL,
            Duration::ZERO,
            Duration::ZERO,
        );
        assert_eq!(cache.len(), CACHE_MAX_ENTRIES);
        assert!(cache.get("k0").is_some());
        assert!(cache.get("k1").is_none());
        assert!(cache.get("novo").is_some());
    }

    #[test]
    fn stream_responses_are_never_cached_even_without_cache_control() {
        use reqwest::header::{HeaderMap, HeaderValue, CACHE_CONTROL};

        let mut headers = HeaderMap::new();
        assert_eq!(
            resource_cache_policy(
                "https://addon.example/stream/anime/tt123:1:1.json",
                &headers
            ),
            (Duration::ZERO, Duration::ZERO, Duration::ZERO)
        );
        headers.insert(
            CACHE_CONTROL,
            HeaderValue::from_static("public, max-age=3600"),
        );
        assert_eq!(
            resource_cache_policy(
                "https://addon.example/stream/series/tt123:1:1.json",
                &headers
            ),
            (Duration::ZERO, Duration::ZERO, Duration::ZERO)
        );
        assert_eq!(
            resource_cache_policy("https://addon.example/catalog/anime/top.json", &headers).0,
            Duration::from_secs(3600)
        );
    }

    #[test]
    fn cache_control_sets_how_long_a_response_is_kept() {
        use reqwest::header::{HeaderMap, HeaderValue, CACHE_CONTROL};
        let mut h = HeaderMap::new();
        assert_eq!(cache_policy(&h).0, CACHE_TTL);
        // A política genérica não concede stale por padrão; o fallback é aplicado
        // em fetch_once somente para respostas de catálogo.
        assert_eq!(cache_policy(&h).1, Duration::ZERO);
        assert_eq!(cache_policy(&h).2, Duration::ZERO);
        h.insert(
            CACHE_CONTROL,
            HeaderValue::from_static("public, max-age=120"),
        );
        assert_eq!(cache_policy(&h).0, Duration::from_secs(120));
        h.insert(CACHE_CONTROL, HeaderValue::from_static("max-age=99999"));
        assert_eq!(cache_policy(&h).0, CACHE_TTL);
        h.insert(CACHE_CONTROL, HeaderValue::from_static("no-store"));
        assert_eq!(cache_policy(&h).0, Duration::ZERO);
    }

    #[tokio::test]
    async fn http_429_is_rate_limited_and_never_a_cached_miss() {
        use axum::{http::StatusCode, routing::get, Router};

        let app = Router::new().route(
            "/",
            get(|| async {
                (
                    StatusCode::TOO_MANY_REQUESTS,
                    [(reqwest::header::RETRY_AFTER, "3")],
                    "rate limited",
                )
            }),
        );
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let address = listener.local_addr().unwrap();
        let server = tokio::spawn(async move {
            axum::serve(listener, app).await.unwrap();
        });

        let result = fetch_once(
            &reqwest::Client::new(),
            &format!("http://{address}/"),
            MAX_BODY,
        )
        .await;
        match result {
            Err(Failure::RateLimited(message, delay)) => {
                assert!(message.contains("429"));
                assert_eq!(delay, Duration::from_secs(3));
            }
            other => panic!(
                "HTTP 429 deveria ser RateLimited, recebido: {}",
                match other {
                    Ok(_) => "Ok".to_string(),
                    Err(error) => error.message(),
                }
            ),
        }

        server.abort();
    }

    #[test]
    fn cache_control_parses_stale_windows_with_safe_caps() {
        use reqwest::header::{HeaderMap, HeaderValue, CACHE_CONTROL};
        let mut headers = HeaderMap::new();
        headers.insert(
            CACHE_CONTROL,
            HeaderValue::from_static(
                "public, max-age=21600, stale-while-revalidate=43200, stale-if-error=86400",
            ),
        );
        assert_eq!(
            cache_policy(&headers),
            (
                CACHE_TTL,
                Duration::from_secs(12 * 60 * 60),
                Duration::from_secs(24 * 60 * 60),
            )
        );
    }
    #[test]
    fn stale_cache_entries_are_available_inside_declared_windows() {
        let cache = Cache::default();
        cache.put(
            "anime".into(),
            serde_json::json!({"metas":[1]}),
            16,
            Duration::ZERO,
            Duration::from_secs(60),
            Duration::from_secs(120),
        );
        assert!(cache.get("anime").is_none());
        assert!(cache.stale_while_revalidate("anime").is_some());
        assert!(cache.stale_if_error("anime").is_some());
    }
    #[test]
    fn cache_refresh_is_coalesced_per_url() {
        let cache = Cache::default();
        assert!(cache.begin_refresh("anime"));
        assert!(!cache.begin_refresh("anime"));
        cache.finish_refresh("anime");
        assert!(cache.begin_refresh("anime"));
    }

    #[test]
    fn missing_resources_are_remembered_briefly() {
        let cache = Cache::default();
        assert!(!cache.recently_missing("https://a/x.json"));
        cache.note_miss("https://a/x.json".into());
        assert!(cache.recently_missing("https://a/x.json"));
    }

    #[test]
    fn base_and_encoding() {
        let a = installed(r#"{"id":"x","version":"1","name":"X"}"#);
        assert_eq!(a.base(), "https://addon.example");
        assert_eq!(enc("tt1:1:2"), "tt1:1:2");
        assert_eq!(enc("ação"), "a%C3%A7%C3%A3o");
    }

    #[test]
    fn animestream_manifest_shape_deserializes_with_catalog_extras() {
        let manifest: Manifest = serde_json::from_str(
            r#"{
                "id":"community.animestream",
                "version":"1.6.0",
                "name":"AnimeStream",
                "types":["anime","series","movie"],
                "idPrefixes":["tt","kitsu","mal"],
                "resources":["catalog",{
                    "name":"meta",
                    "types":["series","movie","anime"],
                    "idPrefixes":["tt","kitsu","mal"]
                }],
                "catalogs":[{
                    "type":"anime",
                    "id":"anime-season-releases",
                    "name":"Season Releases",
                    "extra":[
                        {"name":"genre","options":["2026 - Fall"],"isRequired":false},
                        {"name":"skip","isRequired":false}
                    ]
                },{
                    "type":"series",
                    "id":"anime-series-search",
                    "name":"Anime Series",
                    "extra":[{"name":"search","isRequired":true},{"name":"skip"}]
                }]
            }"#,
        )
        .expect("manifesto oficial do AnimeStream deve ser desserializável");

        assert_eq!(manifest.id, "community.animestream");
        assert!(manifest.resources.iter().any(|resource| matches!(
            resource,
            Resource::Detailed(detail) if detail.name == "meta"
                && detail.types.as_ref().is_some_and(|types| types.iter().any(|kind| kind == "anime"))
        )));
        assert_eq!(manifest.catalogs.len(), 2);
        assert!(!manifest.catalogs[0].requires_extra());
        assert!(manifest.catalogs[0].supports_skip());
        assert!(manifest.catalogs[1].requires_extra());
        assert!(manifest.catalogs[1].supports_search());
    }

    #[test]
    fn catalog_flags() {
        let c: CatalogDef = serde_json::from_str(
            r#"{"type":"movie","id":"s","extra":[{"name":"search","isRequired":true}]}"#,
        )
        .unwrap();
        assert!(c.requires_extra());
        assert!(c.supports_search());
    }
}
