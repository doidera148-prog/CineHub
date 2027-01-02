//! Comandos chamados pela interface web com `invoke`.

use std::{future::Future, time::Duration};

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

/// Carrega preferências locais de ordenação, ocultação e nomes das fileiras da Home.
#[tauri::command]
pub async fn get_home_preferences(
    state: State<'_, AppState>,
) -> Result<store::HomePreferences, String> {
    let path = state.store_path.with_file_name("home_preferences.json");
    store::load_home_preferences(&path)
        .map_err(|error| format!("não foi possível carregar preferências da Home: {error}"))
}

/// Salva preferências da Home após validação no backend e gravação atômica.
#[tauri::command]
pub async fn save_home_preferences(
    state: State<'_, AppState>,
    preferences: store::HomePreferences,
) -> Result<(), String> {
    store::validate_home_preferences(&preferences)
        .map_err(|error| format!("preferências da Home inválidas: {error}"))?;
    let _save = state.save_lock.lock().await;
    let path = state.store_path.with_file_name("home_preferences.json");
    store::save_home_preferences(&path, &preferences)
        .map_err(|error| format!("não foi possível salvar preferências da Home: {error}"))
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
#[cfg(not(target_os = "android"))]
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
#[cfg(not(target_os = "android"))]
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

#[cfg(target_os = "android")]
#[tauri::command]
pub async fn install_addon(_state: State<'_, AppState>, _url: String) -> Result<Value, String> {
    Err("instalação de addons pertence ao repositório Kotlin no Android".into())
}

#[cfg(not(target_os = "android"))]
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

#[cfg(target_os = "android")]
#[tauri::command]
pub async fn remove_addon(_state: State<'_, AppState>, _url: String) -> Result<Value, String> {
    Err("remoção de addons pertence ao repositório Kotlin no Android".into())
}

#[cfg(not(target_os = "android"))]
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
pub async fn home_catalogs_for_state(state: &AppState, kind: &str) -> Result<Value, String> {
    let addons: Vec<Installed> = state.addons.read().await.clone();
    let mut rows: Vec<Value> = Vec::new();
    for addon in &addons {
        for catalog in &addon.manifest.catalogs {
            if catalog_matches_kind(addon, catalog, kind) && !catalog.requires_extra() {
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

#[tauri::command]
pub async fn home_catalogs(state: State<'_, AppState>, kind: String) -> Result<Value, String> {
    home_catalogs_for_state(&state, &kind).await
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
/// Registra mídia usando a mesma instância e política do proxy para Tauri e JNI Android.
pub async fn media_proxy_url_for_state(
    state: &AppState,
    url: &str,
    behavior_hints: Option<&Value>,
    mime_type: Option<&str>,
) -> Result<String, String> {
    let proxy = state
        .media_proxy
        .get_or_init(|| async { crate::media_proxy::MediaProxy::start().await })
        .await
        .as_ref()
        .map_err(Clone::clone)?;
    proxy.register(url, behavior_hints, mime_type).await
}

#[tauri::command]
pub async fn media_proxy_url(
    state: State<'_, AppState>,
    url: String,
    behavior_hints: Option<Value>,
    mime_type: Option<String>,
) -> Result<String, String> {
    media_proxy_url_for_state(
        &state,
        &url,
        behavior_hints.as_ref(),
        mime_type.as_deref(),
    )
    .await
}

/// Revoga uma URL local de mídia e todos os recursos HLS filhos da reprodução.
pub async fn media_proxy_close_for_state(state: &AppState, url: &str) -> Result<(), String> {
    if let Some(Ok(proxy)) = state.media_proxy.get() {
        proxy.unregister(url).await?;
    }
    Ok(())
}

#[tauri::command]
pub async fn media_proxy_close(state: State<'_, AppState>, url: String) -> Result<(), String> {
    media_proxy_close_for_state(&state, &url).await
}

/// Registra posters e backgrounds em lote no proxy de imagens seguro.
#[tauri::command]
pub async fn image_proxy_urls(
    state: State<'_, AppState>,
    urls: Vec<String>,
) -> Result<std::collections::HashMap<String, String>, String> {
    let proxy = state
        .image_proxy
        .get_or_init(|| async { crate::image_proxy::ImageProxy::start().await })
        .await
        .as_ref()
        .map_err(Clone::clone)?;
    proxy.register_batch(&urls).await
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
#[path = "commands/tests.rs"]
mod tests;
