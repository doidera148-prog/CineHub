//! Comandos chamados pela interface web com `invoke`.

use std::{collections::HashMap, future::Future, time::Duration};

use futures::future::join_all;
use futures::stream::{self, StreamExt};
use serde_json::{json, Value};
use tauri::{Manager, State};

use crate::{
    addon::{self, CatalogDef, Installed},
    store, AppState,
};

/// Tamanho máximo de uma legenda baixada (2 MiB).
const MAX_SUBTITLE: usize = 2 * 1024 * 1024;

/// Tempo máximo geral para operações de addon que não têm política específica.
const ADDON_TIMEOUT: Duration = Duration::from_secs(15);
/// Scraping de fontes pode ser mais lento que catálogos; não cortar Torrentio aos 15 s.
const STREAM_ADDON_TIMEOUT: Duration = Duration::from_secs(25);
/// Primeira página de catálogo pode demorar mais em serviços compartilhados (ex.: Anime Catalogs).
/// Mantém o limite abaixo do timeout HTTP do cliente, sem cancelar respostas válidas aos 8 segundos.
const HOME_CATALOG_TIMEOUT: Duration = Duration::from_secs(25);
/// Busca não deve esperar o timeout completo de addons lentos; os resultados dos demais são preservados.
const SEARCH_ADDON_TIMEOUT: Duration = Duration::from_secs(6);
/// Limite total da busca para que muitos catálogos lentos não prendam a interface por dezenas de segundos.
const SEARCH_TOTAL_TIMEOUT: Duration = Duration::from_secs(15);

/// Aplica o tempo máximo a uma chamada a addon.
async fn bounded<T>(fut: impl Future<Output = Result<T, String>>) -> Result<T, String> {
    bounded_with_timeout(fut, ADDON_TIMEOUT).await
}

async fn bounded_with_timeout<T>(
    fut: impl Future<Output = Result<T, String>>,
    timeout: Duration,
) -> Result<T, String> {
    tokio::time::timeout(timeout, fut)
        .await
        .unwrap_or_else(|_| Err("o addon demorou demais para responder".into()))
}

async fn cancellable_with_timeout<T>(
    fut: impl Future<Output = Result<T, String>>,
    cancel: &mut tokio::sync::watch::Receiver<bool>,
    timeout: Duration,
) -> Result<T, String> {
    tokio::select! {
        result = bounded_with_timeout(fut, timeout) => result,
        changed = cancel.changed() => {
            let _ = changed;
            Err("requisição de catálogo cancelada".into())
        }
    }
}

#[tauri::command]
pub async fn list_addons(state: State<'_, AppState>) -> Result<Value, String> {
    let list = state.addons.read().await;
    Ok(Value::Array(
        list.iter()
            .map(|a| json!({ "transportUrl": a.transport_url, "manifest": a.manifest }))
            .collect(),
    ))
}

/// Verifica um manifesto público sem instalar nem alterar a lista de addons.
#[tauri::command]
pub async fn check_addon_manifest(
    state: State<'_, AppState>,
    url: String,
    expected_id: String,
    expected_version: String,
) -> Result<Value, String> {
    let url = normalize_url(&url)?;
    if !addon::is_safe_url(&url).await {
        return Err("endereço não permitido: o addon precisa estar em um domínio público".into());
    }
    let manifest = bounded(addon::fetch_manifest(&state.http, &url)).await?;
    if manifest.id != expected_id {
        return Err(format!(
            "ID do manifesto não corresponde ao catálogo ({})",
            manifest.id
        ));
    }
    if manifest.version.trim().is_empty() {
        return Err("manifesto sem versão válida".into());
    }
    Ok(json!({
        "ok": true,
        "name": manifest.name,
        "version": manifest.version,
        "versionMatches": manifest.version == expected_version,
    }))
}

/// Só publica a nova lista em memória depois que o arquivo foi gravado com sucesso.
fn persist_snapshot(
    path: &std::path::Path,
    current: &mut Vec<Installed>,
    next: Vec<Installed>,
) -> std::io::Result<()> {
    store::save(path, &next)?;
    *current = next;
    Ok(())
}

/// Prepara uma nova lista sem modificar o estado atual; a persistência é feita pelo chamador.
fn install_snapshot(current: &[Installed], installed: Installed) -> Result<Vec<Installed>, String> {
    if let Some(other) = current.iter().find(|addon| {
        addon.manifest.id == installed.manifest.id && addon.transport_url != installed.transport_url
    }) {
        return Err(format!(
            "já existe um addon com este id ({}). Remova-o antes de instalar outro endereço.",
            other.manifest.name
        ));
    }
    let mut snapshot = current.to_vec();
    snapshot.retain(|addon| addon.transport_url != installed.transport_url);
    snapshot.push(installed);
    Ok(snapshot)
}

#[tauri::command]
pub async fn install_addon(state: State<'_, AppState>, url: String) -> Result<Value, String> {
    let url = normalize_url(&url)?;
    // Só endereços públicos: um addon não pode apontar o app para a rede interna.
    if !addon::is_safe_url(&url).await {
        return Err(
            "endereço não permitido: informe um addon em endereço público (não local nem da rede interna)"
                .into(),
        );
    }
    let manifest = addon::fetch_manifest(&state.http, &url).await?;
    let installed = Installed {
        transport_url: url,
        manifest,
    };

    // Serializa alterações e persiste o snapshot antes de publicar o novo estado em memória.
    // Se o disco falhar, a lista ativa permanece intacta e a UI recebe o erro.
    let _save = state.save_lock.lock().await;
    let current = state.addons.read().await.clone();
    let snapshot = install_snapshot(&current, installed.clone())?;
    {
        let mut active = state.addons.write().await;
        persist_snapshot(&state.store_path, &mut active, snapshot)
            .map_err(|error| error.to_string())?;
    }
    Ok(json!({ "ok": true, "name": installed.manifest.name }))
}

#[tauri::command]
pub async fn remove_addon(state: State<'_, AppState>, url: String) -> Result<Value, String> {
    let _save = state.save_lock.lock().await;
    let current = state.addons.read().await.clone();
    let snapshot: Vec<Installed> = current
        .into_iter()
        .filter(|addon| addon.transport_url != url)
        .collect();
    {
        let mut active = state.addons.write().await;
        persist_snapshot(&state.store_path, &mut active, snapshot)
            .map_err(|error| error.to_string())?;
    }
    Ok(json!({ "ok": true }))
}

/// Página inicial: um trilho por catálogo de cada addon, para o tipo pedido.
#[tauri::command]
pub async fn home(state: State<'_, AppState>, kind: String) -> Result<Value, String> {
    let addons: Vec<Installed> = state.addons.read().await.clone();
    let mut jobs = Vec::new();
    for a in &addons {
        for c in &a.manifest.catalogs {
            if catalog_matches_kind(a, c, &kind) && !c.requires_extra() {
                jobs.push((a.clone(), c.clone()));
            }
        }
    }
    let rows = run_catalogs(&state, jobs, String::new(), HOME_CATALOG_TIMEOUT, None).await;
    Ok(json!({ "rows": rows }))
}

/// Lista os catálogos elegíveis sem aguardar chamadas HTTP; a interface busca cada trilho
/// individualmente e pode exibi-lo assim que o addon responder.
#[tauri::command]
pub async fn home_catalogs(state: State<'_, AppState>, kind: String) -> Result<Value, String> {
    let addons: Vec<Installed> = state.addons.read().await.clone();
    let mut rows: Vec<Value> = Vec::new();
    for addon in &addons {
        for catalog in &addon.manifest.catalogs {
            if catalog_matches_kind(addon, catalog, &kind) && !catalog.requires_extra() {
                rows.push(json!({
                    "title": catalog.name.clone().unwrap_or_else(|| catalog.id.clone()),
                    "addon": addon.manifest.name.clone(),
                    "addonId": addon.manifest.id.clone(),
                    "transportUrl": addon.transport_url.clone(),
                    "type": catalog.kind.clone(),
                    "contentKind": catalog_content_kind(addon, catalog),
                    "catalogId": catalog.id.clone(),
                    "pageable": catalog.supports_skip(),
                }));
            }
        }
    }
    Ok(json!({ "rows": rows }))
}

/// Addons de anime frequentemente publicam seus catálogos usando o tipo Stremio
/// "series". Na aba Anime, inclui esses catálogos quando o próprio addon ou catálogo
/// se identifica explicitamente como anime, mantendo a rota original "series".
fn catalog_matches_kind(addon: &Installed, catalog: &CatalogDef, requested: &str) -> bool {
    let addon_name = addon.manifest.name.to_ascii_lowercase();
    let catalog_name = catalog
        .name
        .as_deref()
        .unwrap_or_default()
        .to_ascii_lowercase();
    let catalog_id = catalog.id.to_ascii_lowercase();
    let is_anime = catalog.kind == "anime"
        || addon_name.contains("anime")
        || catalog_name.contains("anime")
        || catalog_id.contains("anime");

    if requested == "anime" {
        return is_anime && matches!(catalog.kind.as_str(), "anime" | "series" | "movie");
    }

    catalog.kind == requested && !is_anime
}

/// Preserva a classificação semântica do catálogo ao serializar resultados.
fn catalog_content_kind<'a>(addon: &Installed, catalog: &'a CatalogDef) -> &'a str {
    if catalog_matches_kind(addon, catalog, "anime") {
        "anime"
    } else {
        catalog.kind.as_str()
    }
}

/// Tamanho máximo do texto de busca, em caracteres.
const MAX_QUERY_CHARS: usize = 200;

/// Busca em todos os catálogos que aceitam o parâmetro "search".
#[tauri::command]
pub async fn search(
    state: State<'_, AppState>,
    q: String,
    kind: Option<String>,
) -> Result<Value, String> {
    let needle: String = q.trim().chars().take(MAX_QUERY_CHARS).collect();
    if needle.is_empty() {
        return Ok(json!({ "rows": [] }));
    }
    let addons: Vec<Installed> = state.addons.read().await.clone();
    let mut jobs = Vec::new();
    for a in &addons {
        for c in &a.manifest.catalogs {
            let matches_kind = match kind.as_deref() {
                Some(requested) => catalog_matches_kind(a, c, requested),
                None => matches!(c.kind.as_str(), "movie" | "series" | "anime"),
            };
            if c.supports_search() && matches_kind {
                jobs.push((a.clone(), c.clone()));
            }
        }
    }
    let extra = format!("search={}", addon::enc(&needle));
    let rows = run_catalogs(
        &state,
        jobs,
        extra,
        SEARCH_ADDON_TIMEOUT,
        Some(SEARCH_TOTAL_TIMEOUT),
    )
    .await;
    Ok(json!({ "rows": rows }))
}
/// Máximo de catálogos consultados ao mesmo tempo.
const MAX_PARALLEL: usize = 6;

async fn run_catalogs(
    state: &AppState,
    jobs: Vec<(Installed, CatalogDef)>,
    extra: String,
    timeout: Duration,
    total_timeout: Option<Duration>,
) -> Vec<Value> {
    let requests = jobs.into_iter().map(|(a, c)| {
        let http = state.http.clone();
        let cache = state.cache.clone();
        let extra = extra.clone();
        async move {
            let (metas, error) = match bounded_with_timeout(
                addon::catalog(&http, &cache, &a, &c.kind, &c.id, &extra),
                timeout,
            )
            .await
            {
                Ok(m) => (m, None),
                Err(e) => (Vec::new(), Some(format!("{}: {e}", a.manifest.name))),
            };
            json!({
                "title": c.name.clone().unwrap_or_else(|| c.id.clone()),
                "addon": a.manifest.name,
                "addonId": a.manifest.id,
                "transportUrl": a.transport_url,
                "type": c.kind,
                "contentKind": catalog_content_kind(&a, &c),
                "catalogId": c.id,
                "pageable": c.supports_skip(),
                "metas": metas,
                "error": error,
            })
        }
    });
    match total_timeout {
        Some(deadline) => collect_unordered_with_timeout(requests, MAX_PARALLEL, deadline).await,
        None => collect_unordered(requests, MAX_PARALLEL).await,
    }
}

/// Consome respostas conforme terminam, sem bloquear resultados rápidos atrás de um addon lento.
async fn collect_unordered<I, Fut, T>(jobs: I, limit: usize) -> Vec<T>
where
    I: IntoIterator<Item = Fut>,
    Fut: Future<Output = T>,
{
    stream::iter(jobs).buffer_unordered(limit).collect().await
}

/// Retorna resultados já concluídos quando o prazo total expira, cancelando apenas
/// as requisições restantes. Mantém o limite de concorrência para TVs com pouca RAM.
async fn collect_unordered_with_timeout<I, Fut, T>(
    jobs: I,
    limit: usize,
    timeout: Duration,
) -> Vec<T>
where
    I: IntoIterator<Item = Fut>,
    Fut: Future<Output = T>,
{
    let mut pending = stream::iter(jobs).buffer_unordered(limit);
    let deadline = tokio::time::Instant::now() + timeout;
    let mut results = Vec::new();
    while let Ok(Some(result)) = tokio::time::timeout_at(deadline, pending.next()).await {
        results.push(result);
    }
    results
}

/// Próxima página de um catálogo (paginação com `skip`), usada no botão "Carregar mais".
#[tauri::command]
pub async fn catalog_page(
    state: State<'_, AppState>,
    transport_url: String,
    kind: String,
    catalog_id: String,
    skip: u32,
    request_id: Option<String>,
) -> Result<Value, String> {
    let request_id = request_id.filter(|id| {
        !id.is_empty()
            && id.len() <= 64
            && id
                .bytes()
                .all(|byte| byte.is_ascii_alphanumeric() || b"-_".contains(&byte))
    });
    let addons = state.addons.read().await;
    let a = addons
        .iter()
        .find(|a| a.transport_url == transport_url)
        .ok_or("addon não está instalado")?
        .clone();
    drop(addons);
    let (cancel_tx, mut cancel_rx) = tokio::sync::watch::channel(false);
    if let Some(id) = request_id.as_ref() {
        state
            .catalog_requests
            .lock()
            .await
            .insert(id.clone(), cancel_tx);
    }
    let extra = if skip > 0 {
        format!("skip={skip}")
    } else {
        String::new()
    };
    let request = addon::catalog(&state.http, &state.cache, &a, &kind, &catalog_id, &extra);
    let timeout = if skip == 0 {
        HOME_CATALOG_TIMEOUT
    } else {
        ADDON_TIMEOUT
    };
    let result = if request_id.is_some() {
        cancellable_with_timeout(request, &mut cancel_rx, timeout).await
    } else {
        bounded_with_timeout(request, timeout).await
    };
    if let Some(id) = request_id {
        state.catalog_requests.lock().await.remove(&id);
    }
    let metas = result?;
    Ok(json!({ "metas": metas }))
}

/// Cancela uma chamada catalog_page em andamento. O futuro HTTP é descartado
/// imediatamente; a atualização SWR do cache, se já iniciada, continua independente.
#[tauri::command]
pub async fn cancel_catalog_request(
    state: State<'_, AppState>,
    request_id: String,
) -> Result<Value, String> {
    if request_id.is_empty()
        || request_id.len() > 64
        || !request_id
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || b"-_".contains(&byte))
    {
        return Err("identificador de requisição inválido".into());
    }
    if let Some(sender) = state.catalog_requests.lock().await.remove(&request_id) {
        let _ = sender.send(true);
    }
    Ok(json!({ "cancelled": true }))
}

/// Metadados: consulta em paralelo os addons com o recurso "meta" e mescla as respostas.
/// O primeiro addon tem prioridade; campos vazios são preenchidos com os dos demais.
#[tauri::command]
pub async fn meta(state: State<'_, AppState>, kind: String, id: String) -> Result<Value, String> {
    let addons: Vec<Installed> = state.addons.read().await.clone();
    let jobs = addons
        .iter()
        .filter(|a| a.supports("meta", &kind, &id))
        .map(|a| {
            let http = state.http.clone();
            let cache = state.cache.clone();
            let (kind, id, a) = (kind.clone(), id.clone(), a.clone());
            async move {
                let result = bounded(addon::meta(&http, &cache, &a, &kind, &id)).await;
                (a.manifest.name.clone(), result)
            }
        });

    let mut merged: Option<Value> = None;
    let mut first_name = String::new();
    for (name, result) in join_all(jobs).await {
        let Ok(Some(m)) = result else { continue };
        match merged.as_mut() {
            None => {
                first_name = name;
                merged = Some(m);
            }
            Some(base) => merge_missing(base, &m),
        }
    }
    match merged {
        Some(m) => Ok(json!({ "meta": m, "addon": first_name })),
        None => Ok(json!({ "meta": null })),
    }
}

/// Copia para `base` os campos que estão vazios nele e presentes em `extra`.
fn merge_missing(base: &mut Value, extra: &Value) {
    let (Some(b), Some(e)) = (base.as_object_mut(), extra.as_object()) else {
        return;
    };
    for (k, v) in e {
        let empty = match b.get(k) {
            None | Some(Value::Null) => true,
            Some(Value::String(s)) => s.is_empty(),
            Some(Value::Array(a)) => a.is_empty(),
            _ => false,
        };
        if empty && !v.is_null() {
            b.insert(k.clone(), v.clone());
        }
    }
}

/// Tipo Stremio usado para consultar um addon de streams.
/// "anime" é um contexto interno do CineHub; addons Stremio que só declaram "series"
/// ainda podem resolver episódios de anime quando o ID realmente satisfaz seus prefixos.
fn stream_kind_for_addon(
    addon: &Installed,
    requested_kind: &str,
    id: &str,
) -> Option<&'static str> {
    if addon.supports("stream", requested_kind, id) {
        return match requested_kind {
            "movie" => Some("movie"),
            "series" => Some("series"),
            "anime" => Some("anime"),
            _ => None,
        };
    }
    if requested_kind == "anime" && addon.supports("stream", "series", id) {
        return Some("series");
    }
    None
}

/// Fontes: junta as fontes de todos os addons com o recurso "stream", e as legendas
/// de addons com o recurso "subtitles". Cada fonte recebe um aviso quando o app não consegue tocá-la.
#[tauri::command]
pub async fn streams(
    state: State<'_, AppState>,
    kind: String,
    id: String,
) -> Result<Value, String> {
    let addons: Vec<Installed> = state.addons.read().await.clone();

    let mut skipped_addons: Vec<Value> = Vec::new();
    let stream_jobs = addons
        .iter()
        .filter_map(|a| match stream_kind_for_addon(a, &kind, &id) {
            Some(request_kind) => Some((a, request_kind)),
            None => {
                if a.manifest.resources.iter().any(|resource| match resource {
                    addon::Resource::Name(name) => name == "stream",
                    addon::Resource::Detailed(detail) => detail.name == "stream",
                }) {
                    skipped_addons.push(json!({
                        "addon": a.manifest.name,
                        "reason": "unsupported_kind_or_id",
                        "requestedKind": kind,
                        "idPrefix": id.split(':').next().unwrap_or("").chars().take(24).collect::<String>(),
                    }));
                }
                None
            }
        })
        .map(|(a, request_kind)| {
            let http = state.http.clone();
            let cache = state.cache.clone();
            let (request_kind, id, a) = (request_kind.to_string(), id.clone(), a.clone());
            async move {
                match bounded_with_timeout(
                    addon::streams(&http, &cache, &a, &request_kind, &id),
                    STREAM_ADDON_TIMEOUT,
                )
                .await
                {
                    Ok(list) => {
                        let result_count = list.len();
                        let attempted = json!({
                            "addon": a.manifest.name,
                            "kind": request_kind,
                            "resultCount": result_count,
                        });
                        let streams = list
                            .into_iter()
                            .map(|mut stream| {
                                annotate(&mut stream, &a.manifest.name);
                                stream
                            })
                            .collect::<Vec<Value>>();
                        (streams, None, Some(attempted))
                    }
                    Err(error) => {
                        let attempted = json!({
                            "addon": a.manifest.name,
                            "kind": request_kind,
                            "failed": true,
                        });
                        (
                            Vec::new(),
                            Some(json!({
                                "addon": a.manifest.name,
                                "kind": request_kind,
                                "error": error,
                            })),
                            Some(attempted),
                        )
                    }
                }
            }
        });
    let mut streams: Vec<Value> = Vec::new();
    let mut errors: Vec<Value> = Vec::new();
    let mut attempted_addons: Vec<Value> = Vec::new();
    for (list, error, attempted) in join_all(stream_jobs).await {
        streams.extend(list);
        errors.extend(error);
        attempted_addons.extend(attempted);
    }

    let sub_jobs = addons
        .iter()
        .filter(|a| a.supports("subtitles", &kind, &id))
        .map(|a| {
            let http = state.http.clone();
            let cache = state.cache.clone();
            let (kind, id, a) = (kind.clone(), id.clone(), a.clone());
            async move {
                bounded(addon::subtitles(&http, &cache, &a, &kind, &id))
                    .await
                    .unwrap_or_default()
            }
        });
    let subtitles: Vec<Value> = join_all(sub_jobs)
        .await
        .into_iter()
        .flatten()
        .filter(|s| s.get("url").and_then(Value::as_str).is_some())
        .collect();

    Ok(
        json!({ "streams": streams, "subtitles": subtitles, "errors": errors, "attemptedAddons": attempted_addons, "skippedAddons": skipped_addons }),
    )
}

/// Marca o que o app consegue fazer com cada fonte e adiciona o nome do addon.
fn annotate(s: &mut Value, addon_name: &str) {
    let hints = s.get("behaviorHints").cloned().unwrap_or(Value::Null);
    let needs_headers = hints.get("proxyHeaders").is_some_and(|v| !v.is_null());
    let not_web_ready = hints
        .get("notWebReady")
        .and_then(Value::as_bool)
        .unwrap_or(false);
    let url = s
        .get("url")
        .and_then(Value::as_str)
        .unwrap_or("")
        .to_string();
    let external = s
        .get("externalUrl")
        .and_then(Value::as_str)
        .map(str::to_string);
    let yt_id = s.get("ytId").and_then(Value::as_str).map(str::to_string);
    let has_info_hash = s.get("infoHash").is_some_and(|v| !v.is_null());
    let has_magnet = s
        .get("url")
        .and_then(Value::as_str)
        .is_some_and(|u| u.starts_with("magnet:?"));

    // Só links web: qualquer outro esquema (javascript:, file:, intent:…) é descartado.
    let external = external.filter(|u| is_http_url(u)).or_else(|| {
        yt_id
            .as_ref()
            .filter(|id| {
                id.chars()
                    .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
            })
            .map(|id| format!("https://www.youtube.com/watch?v={id}"))
    });

    let note: Option<&str> = if !url.is_empty() && !is_app_url(&url) {
        Some("link não suportado pelo app")
    } else if !url.is_empty() {
        if needs_headers {
            Some("exige cabeçalhos especiais; pode não tocar")
        } else if not_web_ready || url.to_lowercase().contains(".mkv") {
            Some("formato pode não tocar no player")
        } else {
            None
        }
    } else if external.is_some() {
        Some("abre no navegador")
    } else if has_info_hash || has_magnet {
        Some("torrent: será resolvido pelo motor local")
    } else {
        Some("sem link reproduzível")
    };

    if let Some(o) = s.as_object_mut() {
        // Um link com esquema desconhecido (file:, intent:, javascript:…) é descartado.
        if !url.is_empty() && !is_app_url(&url) {
            o.remove("url");
        }
        o.insert("addonName".into(), json!(addon_name));
        o.insert("note".into(), note.map_or(Value::Null, Value::from));
        o.insert(
            "externalUrl".into(),
            external.map_or(Value::Null, Value::from),
        );
    }
}

/// Esquemas que o app reproduz: http(s) e magnet (este último vai para o motor torrent).
/// Aceita somente URLs HTTP(S) sintaticamente válidas, com host, ou magnets válidos.
/// Não bloqueia IPs privados aqui: fontes locais podem ser intencionais e o torrent usa loopback.
fn is_http_url(raw: &str) -> bool {
    let raw = raw.trim();
    let Some((scheme, remainder)) = raw.split_once("://") else {
        return false;
    };
    if !matches!(scheme.to_ascii_lowercase().as_str(), "http" | "https") {
        return false;
    }
    // Url::parse normaliza barras extras (https:///host vira https://host).
    // Exigir autoridade explícita evita aceitar URLs malformadas após essa normalização.
    let authority = remainder.split(['/', '?', '#']).next().unwrap_or("");
    if authority.is_empty() {
        return false;
    }
    let Ok(url) = reqwest::Url::parse(raw) else {
        return false;
    };
    matches!(url.scheme(), "http" | "https") && url.host_str().is_some()
}

/// Esquemas que o app reproduz: HTTP(S) com autoridade válida e magnet para o motor torrent.
fn is_app_url(raw: &str) -> bool {
    if raw.trim().starts_with("magnet:?") {
        return reqwest::Url::parse(raw.trim()).is_ok_and(|url| url.scheme() == "magnet");
    }
    is_http_url(raw)
}

/// Legenda: baixa o arquivo (só URLs públicas, validando cada redirecionamento,
/// com limite de tamanho) e devolve em VTT.
#[tauri::command]
pub async fn subtitle(state: State<'_, AppState>, url: String) -> Result<String, String> {
    let bytes = addon::fetch_public_capped(&state.sub_http, &url, MAX_SUBTITLE).await?;
    Ok(srt_to_vtt(&String::from_utf8_lossy(&bytes)))
}

/// Cria uma URL local temporária para uma fonte HTTP progressiva.
/// Torrent não passa por este comando; HLS é recusado até a reescrita integral das playlists.
#[tauri::command]
pub async fn media_proxy_url(
    state: State<'_, AppState>,
    url: String,
    behavior_hints: Option<Value>,
    mime_type: Option<String>,
) -> Result<String, String> {
    let proxy = state
        .media_proxy
        .get_or_init(|| async { crate::media_proxy::MediaProxy::start().await })
        .await
        .as_ref()
        .map_err(Clone::clone)?;
    proxy
        .register(&url, behavior_hints.as_ref(), mime_type.as_deref())
        .await
}

/// Registra posters e backgrounds em lote no proxy de imagens seguro.
#[tauri::command]
pub async fn image_proxy_urls(
    state: State<'_, AppState>,
    urls: Vec<String>,
) -> Result<HashMap<String, String>, String> {
    let proxy = state
        .image_proxy
        .get_or_init(|| async { crate::image_proxy::ImageProxy::start().await })
        .await
        .as_ref()
        .map_err(Clone::clone)?;
    proxy.register_batch(&urls).await
}

/// Revoga a URL local de mídia e todos os recursos HLS filhos da reprodução.
#[tauri::command]
pub async fn media_proxy_close(state: State<'_, AppState>, url: String) -> Result<(), String> {
    if let Some(Ok(proxy)) = state.media_proxy.get() {
        proxy.unregister(&url).await?;
    }
    Ok(())
}

/// Retorna estatísticas do torrent ativo, sem iniciar uma sessão nova.
#[tauri::command]
pub async fn torrent_stats(
    state: State<'_, AppState>,
) -> Result<crate::torrent::TorrentNetworkStats, String> {
    let engine = state
        .torrent
        .as_ref()
        .ok_or("o motor de torrent não está disponível neste aparelho")?;
    Ok(engine.network_stats().await)
}

/// Abre um torrent (magnet ou bytes de .torrent) e devolve a URL local do arquivo de vídeo.
/// Recebe exatamente um dos dois. Só um torrent fica ativo por vez.
#[tauri::command]
pub async fn torrent_open(
    state: State<'_, AppState>,
    magnet: Option<String>,
    torrent_bytes: Option<Vec<u8>>,
    file_index: Option<usize>,
) -> Result<Value, String> {
    let engine = state
        .torrent
        .as_ref()
        .ok_or("o motor de torrent não está disponível neste aparelho")?;
    match (magnet, torrent_bytes) {
        (Some(m), None) => {
            let p = engine.add_magnet(m, file_index).await?;
            Ok(json!({
                "token": p.token,
                "streamUrl": p.stream_url,
                "name": p.name,
                "fileName": p.file_name,
                "mimeType": p.mime_type,
                "sizeBytes": p.size_bytes,
                "videos": p.videos,
            }))
        }
        (None, Some(bytes)) => {
            let p = engine.add_torrent_file(bytes, file_index).await?;
            Ok(json!({
                "token": p.token,
                "streamUrl": p.stream_url,
                "name": p.name,
                "fileName": p.file_name,
                "mimeType": p.mime_type,
                "sizeBytes": p.size_bytes,
                "videos": p.videos,
            }))
        }
        _ => Err("forneça exatamente um magnet ou um arquivo .torrent".into()),
    }
}

/// Troca o arquivo de vídeo de um torrent já aberto (episódio ou idioma escolhido pelo usuário).
#[tauri::command]
pub async fn torrent_select_file(
    state: State<'_, AppState>,
    token: String,
    file_index: usize,
) -> Result<Value, String> {
    let engine = state
        .torrent
        .as_ref()
        .ok_or("o motor de torrent não está disponível neste aparelho")?;
    let p = engine.select_file(&token, file_index).await?;
    Ok(json!({
        "token": p.token,
        "streamUrl": p.stream_url,
        "name": p.name,
        "fileName": p.file_name,
        "mimeType": p.mime_type,
        "sizeBytes": p.size_bytes,
        "videos": p.videos,
    }))
}

/// Encerra um torrent e invalida o token de reprodução local.
#[tauri::command]
pub async fn torrent_close(state: State<'_, AppState>, token: String) -> Result<bool, String> {
    let engine = state
        .torrent
        .as_ref()
        .ok_or("o motor de torrent não está disponível neste aparelho")?;
    engine.close(&token).await
}

/// Tamanho máximo de um backup da biblioteca (2 MiB).
const MAX_EXPORT_BYTES: usize = 2 * 1024 * 1024;

/// Salva o backup da biblioteca na pasta de dados do app e devolve o caminho do arquivo.
/// (No Android essa pasta é privada do app; o caminho é mostrado ao usuário.)
#[tauri::command]
pub async fn save_export(app: tauri::AppHandle, content: String) -> Result<String, String> {
    if content.len() > MAX_EXPORT_BYTES {
        return Err("backup grande demais para salvar".into());
    }
    let dir = app
        .path()
        .app_data_dir()
        .map_err(|e| format!("pasta de dados: {e}"))?
        .join("exports");
    std::fs::create_dir_all(&dir).map_err(|e| format!("pasta de exportação: {e}"))?;
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    let path = dir.join(format!("cinehub-dados-{stamp}.json"));
    std::fs::write(&path, content).map_err(|e| format!("não foi possível salvar: {e}"))?;
    Ok(path.display().to_string())
}

/// Grava o backup ou o diagnóstico no caminho escolhido pelo usuário no diálogo "Salvar como" (desktop).
/// Só aceita arquivos .json (backup) ou .txt (diagnóstico): não é um gravador genérico de arquivos.
#[tauri::command]
pub async fn write_export(path: String, content: String) -> Result<(), String> {
    if content.len() > MAX_EXPORT_BYTES {
        return Err("backup grande demais para salvar".into());
    }
    let target = std::path::Path::new(&path);
    let allowed = target
        .extension()
        .and_then(|e| e.to_str())
        .is_some_and(|e| e.eq_ignore_ascii_case("json") || e.eq_ignore_ascii_case("txt"));
    if !allowed {
        return Err("o arquivo precisa ser .json (backup) ou .txt (diagnóstico)".into());
    }
    std::fs::write(target, content).map_err(|e| format!("não foi possível salvar: {e}"))
}

pub(crate) fn srt_to_vtt(text: &str) -> String {
    let text = text.trim_start_matches('\u{feff}');
    if text.trim_start().starts_with("WEBVTT") {
        return text.to_string();
    }
    let body = text
        .lines()
        .map(|l| {
            if l.contains("-->") {
                l.replace(',', ".")
            } else {
                l.to_string()
            }
        })
        .collect::<Vec<_>>()
        .join("\n");
    format!("WEBVTT\n\n{body}\n")
}

/// Aceita a URL do manifest, "stremio://..." ou a base do addon (acrescenta /manifest.json).
fn normalize_url(raw: &str) -> Result<String, String> {
    let raw = raw.trim();
    if raw.is_empty() || raw.len() > 2048 {
        return Err("informe um endereço válido (máximo de 2048 caracteres)".into());
    }
    let normalized = raw
        .strip_prefix("stremio://")
        .map(|rest| format!("https://{rest}"))
        .unwrap_or_else(|| raw.to_string());
    let mut url =
        reqwest::Url::parse(&normalized).map_err(|_| "endereço do addon inválido".to_string())?;
    if !matches!(url.scheme(), "http" | "https")
        || url.host_str().is_none()
        || !url.username().is_empty()
        || url.password().is_some()
    {
        return Err("use um endereço http(s) público, sem usuário ou senha na URL".into());
    }
    // Acrescenta o caminho antes da query: /manifest.json?key=x precisa manter o parâmetro.
    let path = url.path().trim_end_matches('/');
    if !path.ends_with("/manifest.json") && path != "manifest.json" {
        let next = if path.is_empty() {
            "/manifest.json".to_string()
        } else {
            format!("{path}/manifest.json")
        };
        url.set_path(&next);
    }
    // Fragmentos nunca são enviados ao servidor e só criam URLs duplicadas no armazenamento.
    url.set_fragment(None);
    Ok(url.to_string())
}

#[cfg(test)]
mod tests {
    #[test]
    fn anime_streams_fall_back_to_series_only_when_addon_manifest_accepts_episode_id() {
        use crate::addon::{Manifest, Resource, ResourceDetail};

        let torrentio = Installed {
            transport_url: "https://torrentio.example/manifest.json".into(),
            manifest: Manifest {
                id: "torrentio".into(),
                version: "1".into(),
                name: "Torrentio".into(),
                description: None,
                logo: None,
                types: vec!["movie".into(), "series".into()],
                id_prefixes: Some(vec!["tt".into()]),
                resources: vec![Resource::Detailed(ResourceDetail {
                    name: "stream".into(),
                    types: Some(vec!["movie".into(), "series".into()]),
                    id_prefixes: None,
                })],
                catalogs: Vec::new(),
            },
        };

        assert_eq!(
            stream_kind_for_addon(&torrentio, "anime", "tt2298919:1:1"),
            Some("series")
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "anime", "kitsu:12345:1:1"),
            None,
            "não deve forçar um ID Kitsu em addon que só aceita IMDb"
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "series", "tt2298919:1:1"),
            Some("series")
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "movie", "tt2298919"),
            Some("movie")
        );
    }

    #[test]
    fn current_torrentio_manifest_accepts_anime_and_kitsu_episode_ids() {
        use crate::addon::{Manifest, Resource, ResourceDetail};

        let torrentio = Installed {
            transport_url: "https://torrentio.example/manifest.json".into(),
            manifest: Manifest {
                id: "com.stremio.torrentio.addon".into(),
                version: "0.0.15".into(),
                name: "Torrentio".into(),
                description: None,
                logo: None,
                types: vec![
                    "movie".into(),
                    "series".into(),
                    "anime".into(),
                    "other".into(),
                ],
                id_prefixes: None,
                resources: vec![Resource::Detailed(ResourceDetail {
                    name: "stream".into(),
                    types: Some(vec!["movie".into(), "series".into(), "anime".into()]),
                    id_prefixes: Some(vec!["tt".into(), "kitsu".into()]),
                })],
                catalogs: Vec::new(),
            },
        };

        assert_eq!(
            stream_kind_for_addon(&torrentio, "anime", "tt2298919:1:1"),
            Some("anime")
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "anime", "kitsu:12345:1:1"),
            Some("anime")
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "anime", "mal:12345:1:1"),
            None
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "series", "tt10919486:1:1"),
            Some("series"),
            "Torrentio deve aceitar IDs IMDb de episódios no tipo series"
        );
        assert_eq!(
            stream_kind_for_addon(&torrentio, "series", "mal:12345:1:1"),
            None,
            "o prefixo precisa respeitar os idPrefixes declarados no recurso stream"
        );
    }

    #[tokio::test]
    async fn catalog_request_cancellation_drops_pending_operation() {
        use std::sync::atomic::{AtomicBool, Ordering};
        use std::sync::Arc;

        let dropped = Arc::new(AtomicBool::new(false));
        let dropped_guard = dropped.clone();
        let request = async move {
            struct DropFlag(Arc<AtomicBool>);
            impl Drop for DropFlag {
                fn drop(&mut self) {
                    self.0.store(true, Ordering::SeqCst);
                }
            }
            let _guard = DropFlag(dropped_guard);
            std::future::pending::<Result<(), String>>().await
        };
        let (sender, mut receiver) = tokio::sync::watch::channel(false);
        let task = tokio::spawn(async move {
            cancellable_with_timeout(request, &mut receiver, Duration::from_secs(30)).await
        });
        tokio::task::yield_now().await;
        sender.send(true).unwrap();
        let result = task.await.unwrap();
        assert_eq!(result.unwrap_err(), "requisição de catálogo cancelada");
        assert!(
            dropped.load(Ordering::SeqCst),
            "o futuro HTTP precisa ser descartado"
        );
    }

    use super::*;

    fn addon_fixture(url: &str, id: &str, name: &str) -> Installed {
        Installed {
            transport_url: url.into(),
            manifest: addon::Manifest {
                id: id.into(),
                version: "1".into(),
                name: name.into(),
                description: None,
                logo: None,
                types: vec![],
                id_prefixes: None,
                resources: vec![],
                catalogs: vec![],
            },
        }
    }

    #[tokio::test]
    async fn search_deadline_returns_completed_results_without_waiting_for_slow_addons() {
        let jobs = [5_u64, 200, 10].into_iter().map(|delay| async move {
            tokio::time::sleep(Duration::from_millis(delay)).await;
            delay
        });
        let results = collect_unordered_with_timeout(jobs, 2, Duration::from_millis(100)).await;
        assert_eq!(results.len(), 2);
        assert!(results.contains(&5));
        assert!(results.contains(&10));
        assert!(!results.contains(&200));
    }

    #[tokio::test]
    async fn catalog_results_are_emitted_in_completion_order() {
        let jobs = [40_u64, 1].into_iter().map(|delay| async move {
            tokio::time::sleep(Duration::from_millis(delay)).await;
            if delay == 40 {
                1
            } else {
                2
            }
        });
        let results = collect_unordered(jobs, MAX_PARALLEL).await;
        assert_eq!(results, vec![2, 1]);
    }

    #[test]
    fn home_catalog_timeout_allows_slow_shared_catalog_services() {
        assert_eq!(HOME_CATALOG_TIMEOUT, Duration::from_secs(25));
        assert!(HOME_CATALOG_TIMEOUT > Duration::from_secs(20));
        assert!(HOME_CATALOG_TIMEOUT < Duration::from_secs(30));
    }

    #[tokio::test]
    async fn bounded_with_timeout_stops_slow_addon_without_waiting_for_default_timeout() {
        let result = bounded_with_timeout(
            async {
                tokio::time::sleep(Duration::from_millis(30)).await;
                Ok::<_, String>(())
            },
            Duration::from_millis(1),
        )
        .await;
        assert_eq!(result, Err("o addon demorou demais para responder".into()));
    }

    #[test]
    fn failed_addon_persistence_keeps_the_active_list_unchanged() {
        let blocker = std::env::temp_dir().join(format!(
            "cinehub-store-blocker-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        std::fs::write(&blocker, b"not a directory").unwrap();
        let path = blocker.join("addons.json");
        let original = addon_fixture("https://old.example/manifest.json", "old", "Old");
        let replacement = addon_fixture("https://new.example/manifest.json", "new", "New");
        let mut active = vec![original.clone()];
        let error = persist_snapshot(&path, &mut active, vec![replacement]);
        assert!(error.is_err());
        assert_eq!(active[0].transport_url, original.transport_url);
        assert_eq!(active[0].manifest.id, original.manifest.id);
        std::fs::remove_file(blocker).unwrap();
    }

    #[test]
    fn install_snapshot_replaces_same_url_and_rejects_duplicate_ids_without_mutation() {
        let existing = addon_fixture("https://old.example/manifest.json", "same", "Old");
        let current = vec![existing.clone()];
        let updated = addon_fixture("https://old.example/manifest.json", "same", "Updated");
        let next = install_snapshot(&current, updated).unwrap();
        assert_eq!(next.len(), 1);
        assert_eq!(next[0].manifest.name, "Updated");
        assert_eq!(current[0].manifest.name, "Old");

        let conflict = addon_fixture("https://other.example/manifest.json", "same", "Other");
        assert!(install_snapshot(&current, conflict).is_err());
        assert_eq!(current.len(), 1);
        assert_eq!(current[0].transport_url, existing.transport_url);
    }

    #[test]
    fn animes_season_catalogs_are_classified_as_anime_and_required_year_filter_is_excluded() {
        let addon = Installed {
            transport_url: "https://victorgveloso.github.io/animes-season-addon/manifest.json"
                .into(),
            manifest: addon::Manifest {
                id: "animes-season-addon".into(),
                version: "1.20.1".into(),
                name: "Animes' season".into(),
                description: None,
                logo: None,
                types: vec!["movie".into(), "series".into()],
                id_prefixes: Some(vec!["tt".into(), "kitsu".into()]),
                resources: vec![addon::Resource::Name("catalog".into())],
                catalogs: vec![],
            },
        };
        let seasons_series = CatalogDef {
            kind: "series".into(),
            id: "latest_anime_seasons".into(),
            name: Some("Anime Seasons".into()),
            extra: vec![addon::ExtraDef {
                name: "genre".into(),
                is_required: false,
            }],
        };
        let seasons_movie = CatalogDef {
            kind: "movie".into(),
            id: "latest_anime_seasons".into(),
            name: Some("Anime Seasons".into()),
            extra: vec![addon::ExtraDef {
                name: "genre".into(),
                is_required: false,
            }],
        };
        let archive = CatalogDef {
            kind: "series".into(),
            id: "archive_anime_seasons".into(),
            name: Some("Anime Years".into()),
            extra: vec![addon::ExtraDef {
                name: "genre".into(),
                is_required: true,
            }],
        };

        assert!(catalog_matches_kind(&addon, &seasons_series, "anime"));
        assert!(catalog_matches_kind(&addon, &seasons_movie, "anime"));
        assert_eq!(catalog_content_kind(&addon, &seasons_series), "anime");
        assert_eq!(catalog_content_kind(&addon, &seasons_movie), "anime");
        assert!(
            !catalog_matches_kind(&addon, &seasons_movie, "movie"),
            "catálogo identificado como anime não deve aparecer em Filmes"
        );
        assert!(
            !catalog_matches_kind(&addon, &seasons_series, "series"),
            "catálogo identificado como anime não deve aparecer em Séries"
        );
        assert!(
            !seasons_series.requires_extra(),
            "estação opcional não deve bloquear a Home"
        );
        assert!(
            !seasons_series.supports_skip(),
            "manifesto não declara paginação para Anime Seasons"
        );
        let paged_catalog = CatalogDef {
            kind: "series".into(),
            id: "paged".into(),
            name: Some("Catálogo paginado".into()),
            extra: vec![addon::ExtraDef {
                name: "skip".into(),
                is_required: false,
            }],
        };
        assert!(
            paged_catalog.supports_skip(),
            "skip declarado deve habilitar paginação"
        );
        assert!(
            archive.requires_extra(),
            "ano obrigatório não deve ser consultado sem filtro"
        );
        assert!(catalog_matches_kind(&addon, &archive, "anime"));
    }

    #[test]
    fn animestream_catalogs_are_included_in_anime_home_without_showing_search_only_catalogs() {
        let addon = Installed {
            transport_url: "https://animestream-addon.keypop3750.workers.dev/manifest.json".into(),
            manifest: addon::Manifest {
                id: "community.animestream".into(),
                version: "1.6.0".into(),
                name: "AnimeStream".into(),
                description: None,
                logo: None,
                types: vec!["anime".into(), "series".into(), "movie".into()],
                id_prefixes: Some(vec!["tt".into(), "kitsu".into(), "mal".into()]),
                resources: vec![addon::Resource::Name("catalog".into())],
                catalogs: vec![],
            },
        };
        for (id, kind) in [
            ("anime-top-rated", "anime"),
            ("anime-season-releases", "anime"),
            ("anime-airing", "anime"),
            ("anime-movies", "anime"),
        ] {
            let catalog = CatalogDef {
                kind: kind.into(),
                id: id.into(),
                name: Some(id.replace("anime-", "")),
                extra: vec![
                    addon::ExtraDef {
                        name: "genre".into(),
                        is_required: false,
                    },
                    addon::ExtraDef {
                        name: "skip".into(),
                        is_required: false,
                    },
                ],
            };
            assert!(catalog_matches_kind(&addon, &catalog, "anime"));
            assert!(!catalog.requires_extra());
            assert!(catalog.supports_skip());
        }

        for (id, kind) in [
            ("anime-series-search", "series"),
            ("anime-movies-search", "movie"),
        ] {
            let catalog = CatalogDef {
                kind: kind.into(),
                id: id.into(),
                name: Some("Anime search".into()),
                extra: vec![addon::ExtraDef {
                    name: "search".into(),
                    is_required: true,
                }],
            };
            assert!(catalog_matches_kind(&addon, &catalog, "anime"));
            assert!(catalog.requires_extra());
        }
    }

    #[test]
    fn anime_page_does_not_include_unrelated_series_catalogs() {
        let addon = Installed {
            transport_url: "https://catalog.example/manifest.json".into(),
            manifest: addon::Manifest {
                id: "catalog.series".into(),
                version: "1".into(),
                name: "Series Catalog".into(),
                description: None,
                logo: None,
                types: vec!["series".into()],
                id_prefixes: None,
                resources: vec![],
                catalogs: vec![],
            },
        };
        let catalog = CatalogDef {
            kind: "series".into(),
            id: "popular".into(),
            name: Some("Mais populares".into()),
            extra: vec![],
        };
        assert!(!catalog_matches_kind(&addon, &catalog, "anime"));
        assert!(
            catalog_matches_kind(&addon, &catalog, "series"),
            "catálogo comum de séries deve continuar visível em Séries"
        );
    }

    #[test]
    fn normalizes_install_urls() {
        assert_eq!(
            normalize_url("stremio://addon.example/manifest.json").unwrap(),
            "https://addon.example/manifest.json"
        );
        assert_eq!(
            normalize_url("https://a.example/").unwrap(),
            "https://a.example/manifest.json"
        );
        assert!(normalize_url("ftp://x").is_err());
        assert_eq!(
            normalize_url("https://a.example?token=abc").unwrap(),
            "https://a.example/manifest.json?token=abc"
        );
        assert_eq!(
            normalize_url("https://a.example/manifest.json?token=abc").unwrap(),
            "https://a.example/manifest.json?token=abc"
        );
        assert_eq!(
            normalize_url("https://a.example/addon/manifest.json#ignored").unwrap(),
            "https://a.example/addon/manifest.json"
        );
        assert!(normalize_url("https://user:pass@a.example").is_err());
        assert!(normalize_url("https://a.example/manifest.json?token=abc").is_ok());
        assert!(normalize_url(&"x".repeat(2049)).is_err());
    }

    #[test]
    fn literal_checks_cover_mapped_ipv6() {
        assert!(!addon::literal_host_is_public(
            "http://[::ffff:127.0.0.1]/x"
        ));
        assert!(!addon::literal_host_is_public(
            "http://[::ffff:192.168.0.1]/x"
        ));
        assert!(!addon::literal_host_is_public("http://localhost/x"));
        assert!(!addon::literal_host_is_public("http://127.0.0.1/x"));
        assert!(addon::literal_host_is_public("http://93.184.216.34/x"));
    }

    #[test]
    fn converts_srt_to_vtt() {
        let vtt = srt_to_vtt("1\n00:00:01,000 --> 00:00:02,500\nOlá\n");
        assert!(vtt.starts_with("WEBVTT"));
        assert!(vtt.contains("00:00:01.000 --> 00:00:02.500"));
    }

    #[test]
    fn external_links_must_be_web_urls() {
        let mut bad = json!({ "externalUrl": "javascript:alert(1)" });
        annotate(&mut bad, "A");
        assert!(bad["externalUrl"].is_null());

        let mut good = json!({ "externalUrl": "https://x.example/a" });
        annotate(&mut good, "A");
        assert_eq!(good["externalUrl"], "https://x.example/a");
    }

    #[test]
    fn stream_urls_require_a_valid_http_authority_but_keep_local_sources() {
        assert!(is_app_url("https://cdn.example/video.m3u8?token=a"));
        assert!(is_app_url("http://192.168.1.20:8080/video.mp4"));
        assert!(is_app_url("http://127.0.0.1:9000/stream/token"));
        assert!(is_app_url(
            "magnet:?xt=urn:btih:0123456789012345678901234567890123456789"
        ));
        assert!(!is_app_url("https:///missing-host/video.mp4"));
        assert!(!is_app_url("http://"));
        assert!(!is_app_url("file:///video.mp4"));
        assert!(!is_app_url("javascript:alert(1)"));
    }

    #[test]
    fn malformed_stream_urls_are_removed_without_rejecting_lan_urls() {
        let mut malformed = json!({ "url": "https:///missing-host/video.mp4" });
        annotate(&mut malformed, "A");
        assert!(malformed.get("url").is_none());

        let mut lan = json!({ "url": "http://192.168.1.20:8080/video.mp4" });
        annotate(&mut lan, "A");
        assert_eq!(lan["url"], "http://192.168.1.20:8080/video.mp4");
    }

    #[test]
    fn youtube_trailers_become_links_only_for_valid_ids() {
        let mut ok = json!({ "ytId": "abc-_1" });
        annotate(&mut ok, "A");
        assert_eq!(ok["externalUrl"], "https://www.youtube.com/watch?v=abc-_1");

        let mut bad = json!({ "ytId": "a/b" });
        annotate(&mut bad, "A");
        assert!(bad["externalUrl"].is_null());
    }

    #[test]
    fn merge_fills_only_empty_fields() {
        let mut base = json!({ "name": "A", "poster": "", "genres": [] });
        let extra = json!({ "name": "B", "poster": "p.jpg", "genres": ["x"] });
        merge_missing(&mut base, &extra);
        assert_eq!(base["name"], "A");
        assert_eq!(base["poster"], "p.jpg");
        assert_eq!(base["genres"][0], "x");
    }
}
