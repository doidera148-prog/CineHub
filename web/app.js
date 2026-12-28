// CineHub — interface web. Fala com o backend Tauri via invoke.

const $ = (s) => document.querySelector(s);
const view = $('#view');
const player = $('#player');
const video = $('#video');
const toastEl = $('#toast');
const confirmDialog = $('#confirm');
const topQ = $('#q');

const PAGE_HINT = 20; // a partir deste tamanho, a fila mostra "Carregar mais"
const MAX_PROGRESS = 50; // quantidade de títulos guardados no progresso
const SEARCH_MAX_CHARS = 200;
const composingSearchInputs = new WeakSet();
const normalizeSearchQuery = (value) =>
    Array.from(String(value ?? '').trim())
        .slice(0, SEARCH_MAX_CHARS)
        .join('');
let debounceTimer = null;
let nativePlaybackIdSequence = 0;
function flushSearch(input, callback) {
    if (composingSearchInputs.has(input)) return;
    clearTimeout(debounceTimer);
    debounceTimer = null;
    callback(input.value);
}

const esc = (s) =>
    String(s ?? '').replace(
        /[&<>"']/g,
        (c) =>
            ({
                '&': '&amp;',
                '<': '&lt;',
                '>': '&gt;',
                '"': '&quot;',
                "'": '&#39;',
            })[c],
    );

// O modo web ainda não tem equivalência para os comandos nativos Rust/Tauri.
console.info(
    '[CineHubComposeInit] stage=web_app_bootstrap android=' +
        /Android/i.test(navigator.userAgent) +
        ' tauriInvoke=' +
        (typeof window.__TAURI__?.core?.invoke === 'function'),
);
// Não simule sucesso: a PWA mostra uma tela de compatibilidade até a API web existir.
const IS_TAURI = typeof window.__TAURI__?.core?.invoke === 'function';
let nativeRuntimeRetired = false;
window.__CINEHUB_RETIRE_RUNTIME__ = () => {
    if (nativeRuntimeRetired) return false;
    nativeRuntimeRetired = true;
    window.CineHubNative?.retireRuntime?.();
    window.dispatchEvent(new Event('cinehub:runtime-retired'));
    return true;
};
const invoke = (cmd, args) => {
    if (nativeRuntimeRetired)
        return Promise.reject(new Error('Runtime JavaScript do CineHub já foi aposentado.'));
    if (!IS_TAURI)
        return Promise.reject(
            new Error(
                'Este recurso ainda não está disponível na versão web do CineHub.',
            ),
        );
    return window.__TAURI__.core.invoke(cmd, args);
};

// Proxy de imagens: destinos remotos só são carregados após registro e validação no Rust.
const imageProxyFields = new Set([
    'poster',
    'background',
    'logo',
    'imageUrl',
    'thumbnail',
]);
const registeredImageProxyUrls = new Map();
const rememberImageProxyUrl = (raw, local) => {
    registeredImageProxyUrls.delete(raw);
    registeredImageProxyUrls.set(raw, {
        url: local,
        expiresAt: Date.now() + 14 * 60 * 1000,
    });
    while (registeredImageProxyUrls.size > 512) {
        registeredImageProxyUrls.delete(
            registeredImageProxyUrls.keys().next().value,
        );
    }
};
const getRegisteredImageProxyUrl = (raw) => {
    const entry = registeredImageProxyUrls.get(raw);
    if (!entry) return '';
    if (entry.expiresAt <= Date.now()) {
        registeredImageProxyUrls.delete(raw);
        return '';
    }
    registeredImageProxyUrls.delete(raw);
    registeredImageProxyUrls.set(raw, entry);
    return entry.url;
};
const isRegisteredImageProxyUrl = (value) => {
    if (typeof value !== 'string') return false;
    const now = Date.now();
    for (const entry of registeredImageProxyUrls.values()) {
        if (entry.expiresAt > now && entry.url === value) return true;
    }
    return false;
};
const getOriginalImageProxyUrl = (local) => {
    for (const [raw, entry] of registeredImageProxyUrls) {
        if (entry.url === local) return raw;
    }
    return '';
};
const isExternalImageUrl = (value) =>
    typeof value === 'string' &&
    /^https?:\/\//i.test(value) &&
    !isRegisteredImageProxyUrl(value);
async function proxyImageFields(value) {
    if (!IS_TAURI || !value || typeof value !== 'object') return value;
    const urls = new Set();
    const seen = new WeakSet();
    const collect = (node) => {
        if (!node || typeof node !== 'object' || seen.has(node)) return;
        seen.add(node);
        for (const [key, child] of Object.entries(node)) {
            const original =
                imageProxyFields.has(key) && typeof child === 'string'
                    ? getOriginalImageProxyUrl(child) || child
                    : child;
            if (
                imageProxyFields.has(key) &&
                isExternalImageUrl(original) &&
                !getRegisteredImageProxyUrl(original)
            )
                urls.add(original);
            else if (child && typeof child === 'object') collect(child);
        }
    };
    collect(value);
    const mapped = Object.create(null);
    const list = [...urls];
    for (let i = 0; i < list.length; i += 64) {
        const batch = list.slice(i, i + 64);
        try {
            const result = await call('image_proxy_urls', { urls: batch });
            for (const [raw, local] of Object.entries(result || {})) {
                if (
                    typeof local === 'string' &&
                    /^http:\/\/127\.0\.0\.1:\d+\/image\/[a-f0-9]{32}$/i.test(
                        local,
                    )
                ) {
                    mapped[raw] = local;
                    rememberImageProxyUrl(raw, local);
                }
            }
        } catch (error) {
            console.warn('[CineHub] image proxy registration failed:', error);
        }
    }
    const rewrite = (node) => {
        if (Array.isArray(node)) return node.map(rewrite);
        if (!node || typeof node !== 'object') return node;
        const out = {};
        for (const [key, child] of Object.entries(node)) {
            if (imageProxyFields.has(key) && typeof child === 'string') {
                const original = getOriginalImageProxyUrl(child) || child;
                out[key] = isExternalImageUrl(original)
                    ? mapped[original] ||
                      getRegisteredImageProxyUrl(original) ||
                      ''
                    : child;
            } else out[key] = rewrite(child);
        }
        return out;
    };
    return rewrite(value);
}
function installImageProxyObserver() {
    if (!IS_TAURI || !document.documentElement) return;
    const pending = new Map();
    let scheduled = false;
    const drain = async () => {
        try {
            while (pending.size) {
                const batch = [...pending.entries()].slice(0, 64);
                batch.forEach(([element]) => pending.delete(element));
                const urls = [...new Set(batch.map(([, item]) => item.raw))];
                let mapped = {};
                try {
                    mapped = await call('image_proxy_urls', { urls });
                    for (const [raw, local] of Object.entries(mapped || {})) {
                        if (
                            typeof local === 'string' &&
                            /^http:\/\/127\.0\.0\.1:\d+\/image\/[a-f0-9]{32}$/i.test(
                                local,
                            )
                        ) {
                            rememberImageProxyUrl(raw, local);
                        }
                    }
                } catch (error) {
                    console.warn('[CineHub] image proxy unavailable:', error);
                }
                for (const [element, item] of batch) {
                    const local = mapped?.[item.raw] || '';
                    if (element.isConnected) item.apply(local);
                }
            }
        } finally {
            scheduled = false;
            if (pending.size) {
                scheduled = true;
                queueMicrotask(drain);
            }
        }
    };
    const enqueue = (element, raw, apply) => {
        if (!isExternalImageUrl(raw)) return;
        const original = getOriginalImageProxyUrl(raw) || raw;
        const cached = getRegisteredImageProxyUrl(original);
        if (cached) {
            apply(cached);
            return;
        }
        pending.set(element, { raw: original, apply });
        if (!scheduled) {
            scheduled = true;
            queueMicrotask(drain);
        }
    };
    const inspectElement = (node) => {
        if (!(node instanceof Element)) return;
        if (
            (node instanceof HTMLImageElement ||
                node instanceof HTMLSourceElement) &&
            node.hasAttribute('srcset')
        ) {
            node.removeAttribute('srcset');
        }
        if (node instanceof HTMLImageElement && node.hasAttribute('src')) {
            const raw = node.getAttribute('src');
            if (isExternalImageUrl(raw)) {
                node.removeAttribute('src');
                enqueue(node, raw, (local) => {
                    if (local) node.setAttribute('src', local);
                });
            }
        }
        const style = node.getAttribute('style') || '';
        const match = style.match(/url\(["']?(https?:\/\/[^"')]+)["']?\)/i);
        if (match && isExternalImageUrl(match[1])) {
            const raw = match[1];
            node.style.backgroundImage = 'none';
            enqueue(node, raw, (local) => {
                node.style.backgroundImage = local
                    ? 'url("' + local + '")'
                    : 'none';
            });
        }
    };
    const inspect = (node) => {
        if (!(node instanceof Element)) return;
        inspectElement(node);
        node.querySelectorAll?.(
            'img[src], img[srcset], source[srcset], [style*="url("]',
        ).forEach(inspectElement);
    };
    new MutationObserver((records) => {
        for (const record of records) {
            if (record.type === 'childList') record.addedNodes.forEach(inspect);
            else inspectElement(record.target);
        }
    }).observe(document.documentElement, {
        subtree: true,
        childList: true,
        attributes: true,
        attributeFilter: ['src', 'srcset', 'style'],
    });
    inspect(document.documentElement);
}
if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', installImageProxyObserver, {
        once: true,
    });
} else {
    installImageProxyObserver();
}

// Correlaciona a inicialização Compose entre JavaScript, Rust/Tauri e o plugin Android.
let composeInitTraceSequence = 0;
const composeInitTraceId =
    globalThis.crypto?.randomUUID?.() ||
    `cinehub-${Date.now().toString(36)}-${(++composeInitTraceSequence).toString(36)}`;
const traceComposeInit = async (stage) => {
    if (!IS_TAURI || !/Android/i.test(navigator.userAgent)) return;
    try {
        await invoke('compose_init_trace', {
            stage,
            traceId: composeInitTraceId,
        });
    } catch {
        // Diagnóstico nunca pode bloquear ou alterar a inicialização da interface.
    }
};
void traceComposeInit('frontend_bootstrap');

/** Bounded, session-scoped bridge used by the Android-native Compose shell. */

const MAX_PENDING_NATIVE_COMPOSE_EVENTS = 64;
let nativeComposeEventQueue = {
    generation: 0,
    promise: Promise.resolve(),
    pending: 0,
};

function resetNativeComposeEventQueue(generation) {
    nativeComposeEventQueue = {
        generation,
        promise: Promise.resolve(),
        pending: 0,
    };
}

function isCurrentComposeEvent(event) {
    return Boolean(
        event &&
        event.sessionId === window.CineHubNative?.sessionId &&
        event.generation === window.CineHubNative?.sessionGeneration
    );
}

window.addEventListener('cinehub:native-session-event', (event) => {
    const queuedEvent = event.detail;
    const queue = nativeComposeEventQueue;
    queue.pending += 1;
    queue.promise = queue.promise
        .then(async () => {
            if (!isCurrentComposeEvent(queuedEvent)) return;
            await handleNativeComposeEvent(queuedEvent);
        })
        .catch((error) => {
            logEvent(
                'WARN',
                'evento da sessão Compose não pôde ser processado',
                {
                    source: 'native_ui',
                    component: 'compose_session',
                    phase: 'event_dispatch',
                    codeRef: 'web.app.compose_session.event_dispatch',
                },
            );
            console.warn('[CineHub] Compose event dispatch failed:', error);
        })
        .finally(() => {
            queue.pending = Math.max(0, queue.pending - 1);
        });
});

async function loadComposeAddons(message = '', expectedSessionContext = null) {
    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
    let response;
    try {
        response = await call('list_addons');
    } catch (error) {
        logEvent(
            'WARN',
            'não foi possível carregar a lista de addons Compose',
            {
                source: 'native_ui',
                component: 'compose_addons',
                phase: 'load',
                codeRef: 'web.app.compose_addons.load',
                telemetryReported: error?.telemetryReported === true,
            },
        );
        if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
        window.CineHubNative.addonUrls = Object.create(null);
        await window.CineHubNative.updateSession('addons', {
            title: 'Addons',
            installed: [],
            community: [],
            message:
                'Não foi possível carregar os addons. Verifique a conexão e tente novamente.',
        }, expectedSessionContext);
        return;
    }
    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
    const installed = (Array.isArray(response) ? response : []).slice(0, 80);
    const urls = Object.create(null);
    const installedItems = installed
        .map((entry, index) => {
            const id = 'installed-' + index;
            const url = String(entry?.transportUrl || '')
                .trim()
                .slice(0, 2_048);
            if (url) urls[id] = url;
            return {
                id,
                name: String(entry?.manifest?.name || 'Addon').slice(0, 100),
                description: String(entry?.manifest?.description || '').slice(
                    0,
                    280,
                ),
            };
        })
        .filter((entry) => urls[entry.id]);
    const communityItems = COMMUNITY_ADDONS.slice(0, 40)
        .map((addon, index) => {
            const id = 'community-' + index;
            const url = String(addon.url || '')
                .trim()
                .slice(0, 2_048);
            if (url) urls[id] = url;
            const isInstalled = installed.some(
                (entry) =>
                    entry?.manifest?.id === addon.id ||
                    entry?.transportUrl === url,
            );
            return {
                id,
                name: String(addon.name || 'Addon').slice(0, 100),
                description: String(addon.description || '').slice(0, 280),
                installed: isInstalled,
            };
        })
        .filter((entry) => urls[entry.id]);
    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
    window.CineHubNative.addonUrls = urls;
    await window.CineHubNative.updateSession('addons', {
        title: 'Addons',
        installed: installedItems,
        community: communityItems,
        message: String(message || '').slice(0, 240),
    }, expectedSessionContext);
}

async function loadComposeSettings(
    message = '',
    { refreshDiagnostics = true, refreshTorrentStats = true } = {},
    expectedSessionContext = null,
) {
    const release = pendingAndroidUpdate;
    let updateStatus = '';
    if (androidUpdateChecking) updateStatus = 'Consultando atualizações…';
    else if (androidUpdateInstallInProgress)
        updateStatus = 'Baixando e verificando o APK…';
    else if (androidUpdateStatusOverride)
        updateStatus = androidUpdateStatusOverride;
    else if (androidUpdateCheckError)
        updateStatus = 'Falha na consulta: ' + androidUpdateCheckError;
    else if (release?.updateAvailable)
        updateStatus =
            'Disponível: ' +
            String(release.releaseName || release.tagName || 'Nova versão') +
            ' · versionCode ' +
            String(release.latestVersionCode || '');
    else if (
        lastAndroidUpdateResult &&
        !lastAndroidUpdateResult.updateAvailable
    )
        updateStatus =
            'O CineHub está atualizado (' +
            String(
                lastAndroidUpdateResult.currentVersionName || 'versão atual',
            ) +
            ').';
    let updateDiagnostic = composeUpdateDiagnosticCache;
    if (refreshDiagnostics || !composeUpdateDiagnosticCached) {
        try {
            const result = await call(
                'plugin:android-updater|getSignatureDiagnostics',
            );
            updateDiagnostic = String(result?.diagnostic || '')
                .replace(/https?:\/\/\S+/gi, '[url omitida]')
                .replace(
                    /(?:[A-Za-z]:\\|\/(?:data|storage|sdcard|home|Users|tmp|cache)\/)[^\s,;]*/gi,
                    '[caminho omitido]',
                )
                .replace(/\b[^\s/@:]+:[^\s/@]+@/g, '[credenciais omitidas]@')
                .slice(0, 1_800);
        } catch {
            updateDiagnostic = 'Diagnóstico indisponível no momento.';
        }
        composeUpdateDiagnosticCache = updateDiagnostic;
        composeUpdateDiagnosticCached = true;
    }

    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
    const showTorrentStats = store.get('showTorrentStats', false) === true;
    let torrentStats = null;
    if (showTorrentStats) {
        if (refreshTorrentStats || composeTorrentStatsCache === null) {
            try {
                const stats = await call('torrent_stats');
                composeTorrentStatsCache = {
                    active: stats?.active === true,
                    download: formatRate(stats?.downloadSpeedBytes),
                    upload: formatRate(stats?.uploadSpeedBytes),
                    peers: Math.max(0, Number(stats?.peers) || 0),
                    peersSeen: Math.max(0, Number(stats?.peersSeen) || 0),
                    downloaded: formatBytes(stats?.downloadedBytes),
                    total: formatBytes(stats?.totalBytes),
                    state: String(stats?.state || '').slice(0, 64),
                    error: String(stats?.error || '').slice(0, 160),
                };
            } catch {
                composeTorrentStatsCache = {
                    active: false,
                    error: 'Não foi possível consultar as estatísticas neste momento.',
                };
            }
        }
        torrentStats = composeTorrentStatsCache;
    } else {
        composeTorrentStatsCache = null;
    }
    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
    await window.CineHubNative.updateSession('settings', {
        title: 'Configurações',
        theme: themePref(),
        subtitleLanguage: subPref(),
        skipSegments: skipPref(),
        telemetryEnabled: window.CineHubTelemetry?.isEnabled() === true,
        showTorrentStats,
        torrentStats,
        updateChannel: selectedAndroidUpdateChannel,
        updateStatus: String(
            updateStatus || 'Toque em Verificar para consultar atualizações.',
        ).slice(0, 320),
        updateNotes: String(release?.releaseNotes || '').slice(0, 1_000),
        updateAvailable: release?.updateAvailable === true,
        updatePermissionRequired: androidUpdatePermissionRequired,
        updateBusy: androidUpdateChecking || androidUpdateInstallInProgress,
        updateDownloading: androidUpdateInstallInProgress,
        updateProgress: androidUpdateProgress,
        updateDiagnostic,
        message: String(message || '').slice(0, 240),
    }, expectedSessionContext);
}

async function handleNativeComposeEvent(event) {
    if (!isCurrentComposeEvent(event)) return;
    const sessionContext = {
        sessionId: event.sessionId,
        generation: event.generation,
    };
    const payload =
        event?.payload && typeof event.payload === 'object'
            ? event.payload
            : {};
    const update = (screen, data) =>
        window.CineHubNative.updateSession(screen, data, sessionContext);
    const buildRows = (rows) => ({
        rows: (Array.isArray(rows) ? rows : []).slice(0, 18).map((row) => ({
            title: String(row.title || row.name || 'Catálogo').slice(0, 100),
            metas: (Array.isArray(row.metas) ? row.metas : [])
                .slice(0, 12)
                .map((meta) => ({
                    id: String(meta.id || '').slice(0, 256),
                    type: String(meta.type || row.type || '').slice(0, 20),
                    catalogKind:
                        meta.catalogKind === 'anime' ||
                        row.catalogKind === 'anime' ||
                        row.contentKind === 'anime'
                            ? 'anime'
                            : '',
                    name: String(meta.name || '').slice(0, 120),
                    releaseInfo: String(meta.releaseInfo || '').slice(0, 40),
                    poster: isWebUrl(meta.poster)
                        ? String(meta.poster).slice(0, 2048)
                        : '',
                }))
                .filter(
                    (meta) =>
                        meta.id &&
                        meta.name &&
                        ['movie', 'series', 'anime'].includes(meta.type),
                ),
        })),
    });

    switch (event.type) {
        case 'navigate': {
            const route = String(payload.route || '');
            if (route === 'back') {
                window.CineHubNative.pendingStreamSelection = null;
                const previous = window.CineHubNative.navigationStack.pop();
                if (previous) {
                    await update(previous.screen, previous.payload);
                } else {
                    const home =
                        window.CineHubNative.snapshots.home || '{"rows":[]}';
                    await update('home', home);
                }
                if (!previous || previous.screen === 'home') {
                    await window.CineHubNative.refreshHomeSnapshot?.(sessionContext);
                }
            } else if (route === 'home') {
                window.CineHubNative.navigationStack = [];
                const home =
                    window.CineHubNative.snapshots.home || '{"rows":[]}';
                await update('home', home);
                await window.CineHubNative.refreshHomeSnapshot?.(sessionContext);
            } else if (route === 'search') {
                window.CineHubNative.pushCurrentScreen('search');
                await update('search', { title: 'Pesquisar', rows: [] });
            } else if (route === 'library') {
                window.CineHubNative.pushCurrentScreen('library');
                const favorites = getFavs().slice(0, 216);
                const library = buildRows([
                    {
                        title: 'Minha biblioteca',
                        metas: favorites.map((favorite) => ({
                            id: favorite.id,
                            type: favorite.type,
                            catalogKind: favorite.catalogKind,
                            name: favorite.name,
                            releaseInfo: favorite.releaseInfo,
                        })),
                    },
                ]);
                await update('library', {
                    title: 'Minha biblioteca',
                    ...library,
                });
            } else if (route === 'home_customize') {
                window.CineHubNative.pushCurrentScreen('home_customize');
                const homeSnapshot = JSON.parse(
                    window.CineHubNative.snapshots.home || '{}',
                );
                const savedRows = new Map(
                    (window.CineHubNative.homePreferences?.rows || []).map(
                        (item) => [item.id, item],
                    ),
                );
                const customizationRows = (window.CineHubNative.homeRows || [])
                    .slice(0, 18)
                    .map((row, index) => {
                        const preference = savedRows.get(row.id);
                        return {
                            id: row.id,
                            title: String(
                                preference?.title || row.title || 'Catálogo',
                            ).slice(0, 100),
                            hidden: preference?.hidden === true,
                            order: Number.isInteger(preference?.order)
                                ? preference.order
                                : index,
                        };
                    })
                    .sort((left, right) => left.order - right.order);
                await update('home_customize', {
                    title: 'Personalizar Home',
                    customizationRows,
                    telemetryConsentRequired:
                        homeSnapshot.telemetryConsentRequired === true,
                });
            } else if (route === 'addons') {
                window.CineHubNative.pushCurrentScreen('addons');
                await loadComposeAddons('', sessionContext);
            } else if (route === 'settings') {
                window.CineHubNative.pushCurrentScreen('settings');
                try {
                    await call(
                        'plugin:android-updater|configureNotifications',
                        { channel: selectedAndroidUpdateChannel },
                    );
                } catch (error) {
                    logEvent(
                        'WARN',
                        'não foi possível agendar notificações do atualizador',
                        {
                            source: 'application_log',
                            operation: 'updater',
                            component: 'android_updater',
                            phase: 'updater_check_release',
                            codeRef:
                                'web.app.compose_updater.configure_notifications',
                            errorType: error?.name,
                        },
                    );
                }
                await loadComposeSettings('', {}, sessionContext);
            }
            break;
        }
        case 'home_catalog_retry': {
            const kind = String(payload.kind || '');
            if (
                !['movie', 'series', 'anime'].includes(kind) ||
                !isCurrentComposeEvent(sessionContext) ||
                window.CineHubNative.currentScreen !== 'home'
            ) {
                break;
            }
            void window.CineHubNative.retryHomeCatalog?.(kind, sessionContext).catch(
                (error) => {
                    logEvent(
                        'WARN',
                        'retry de catálogo Compose não pôde ser concluído',
                        {
                            source: 'native_ui',
                            component: 'compose_home',
                            phase: 'catalog_retry',
                            codeRef: 'web.app.compose_home.retry',
                            errorType: error?.name || 'unknown',
                        },
                    );
                },
            );
            break;
        }
        case 'search_submit': {
            const query = normalizeSearchQuery(payload.query);
            if (!query) return;
            try {
                const result = await call('search', { q: query, kind: null });
                const rows = buildRows(result?.rows);
                await update('search', { title: 'Resultados', ...rows });
            } catch (error) {
                logEvent('WARN', 'pesquisa Compose falhou', {
                    source: 'native_ui',
                    component: 'compose_search',
                    phase: 'search',
                    codeRef: 'web.app.compose_search.submit',
                    telemetryReported: error?.telemetryReported === true,
                });
                await update('search', {
                    title: 'Falha na pesquisa',
                    rows: [],
                    message:
                        'Não foi possível concluir a pesquisa. Verifique a conexão e tente novamente.',
                });
            }
            break;
        }
        case 'detail_open': {
            window.CineHubNative.pushCurrentScreen('details');
            const id = String(payload.id || '').trim();
            const kind = String(payload.kind || '');
            const contentKind = payload.contentKind === 'anime' ? 'anime' : '';
            if (
                !id ||
                id.length > 256 ||
                !['movie', 'series', 'anime'].includes(kind)
            )
                return;
            if (window.CineHubNative.sessionId) {
                let meta;
                try {
                    ({ meta } = await call('meta', { kind, id }));
                    if (!isCurrentComposeEvent(sessionContext)) return;
                } catch (error) {
                    if (!isCurrentComposeEvent(sessionContext)) return;
                    logEvent(
                        'WARN',
                        'não foi possível carregar os detalhes Compose',
                        {
                            source: 'native_ui',
                            component: 'compose_details',
                            phase: 'metadata',
                            codeRef: 'web.app.compose_details.load',
                            telemetryReported:
                                error?.telemetryReported === true,
                        },
                    );
                    await update('details', {
                        id,
                        kind,
                        contentKind,
                        name: 'Título indisponível',
                        description:
                            'Não foi possível carregar os detalhes. Verifique a conexão e tente novamente.',
                        videos: [],
                    });
                    return;
                }
                if (!meta) {
                    await update('details', {
                        id,
                        kind,
                        contentKind,
                        name: 'Título indisponível',
                        description:
                            'Não foi possível obter os metadados deste título.',
                        videos: [],
                    });
                    return;
                }
                window.CineHubNative.activeDetailMeta = meta;
                const detail = {
                    id: String(meta.id || id).slice(0, 256),
                    kind: String(meta.type || kind).slice(0, 20),
                    contentKind:
                        contentKind ||
                        (meta.catalogKind === 'anime' ? 'anime' : ''),
                    name: String(meta.name || '').slice(0, 160),
                    description: String(meta.description || '').slice(0, 1600),
                    releaseInfo: String(meta.releaseInfo || '').slice(0, 80),
                    imdbRating: String(meta.imdbRating || '').slice(0, 24),
                    genres: (Array.isArray(meta.genres) ? meta.genres : [])
                        .slice(0, 12)
                        .map((value) => String(value).slice(0, 48)),
                    videos: (Array.isArray(meta.videos) ? meta.videos : [])
                        .slice(0, 120)
                        .filter((video) => video && video.id)
                        .map((video) => ({
                            id: String(video.id).slice(0, 256),
                            title: String(
                                video.title || video.name || '',
                            ).slice(0, 160),
                            season: Number.isInteger(Number(video.season))
                                ? Number(video.season)
                                : 0,
                            episode: Number.isInteger(Number(video.episode))
                                ? Number(video.episode)
                                : 0,
                        })),
                };
                await window.CineHubNative.updateSession('details', detail, sessionContext);
            } else if (IS_ANDROID && IS_TAURI) {
                showAndroidComposeUnavailable(
                    'O CineHub não conseguiu conectar a interface nativa ao mecanismo local. Reinicie o aplicativo para tentar novamente.',
                );
            } else {
                const animeContext =
                    kind === 'anime' || contentKind === 'anime' ? '/anime' : '';
                location.hash =
                    '#/detail/' +
                    encodeURIComponent(kind) +
                    '/' +
                    encodeURIComponent(id) +
                    animeContext;
            }
            break;
        }
        case 'stream_select': {
            window.CineHubNative.pushCurrentScreen('streams');
            const id = String(payload.id || '').trim();
            const kind = String(payload.kind || '');
            if (
                !id ||
                id.length > 256 ||
                !['movie', 'series', 'anime'].includes(kind)
            )
                return;
            if (payload.action === 'sources') {
                try {
                    const { meta } = await call('meta', { kind, id });
                    if (!isCurrentComposeEvent(sessionContext)) return;
                    if (meta) {
                        await loadStreams(
                            kind,
                            id,
                            meta.name || 'Título',
                            meta,
                            sessionContext,
                        );
                    } else {
                        throw new Error('metadata_missing');
                    }
                } catch (error) {
                    if (!isCurrentComposeEvent(sessionContext)) return;
                    logEvent(
                        'WARN',
                        'não foi possível preparar a busca de fontes Compose',
                        {
                            source: 'native_ui',
                            component: 'compose_streams',
                            phase: 'metadata',
                            codeRef: 'web.app.compose_streams.metadata',
                            telemetryReported:
                                error?.telemetryReported === true,
                        },
                    );
                    window.CineHubNative.pendingStreamSelection = {
                        streams: [],
                        subtitles: [],
                        kind,
                        id,
                        label: 'Título',
                        meta: null,
                    };
                    await update('streams', {
                        heading: 'Fontes',
                        title: 'Título',
                        retryLabel: 'Buscar fontes novamente',
                        errorCount: 0,
                        options: [],
                        message:
                            'Não foi possível preparar a busca de fontes. Tente novamente.',
                    });
                }
            } else if (payload.action === 'episode') {
                const parent = window.CineHubNative.activeDetailMeta;
                const episode = Array.isArray(parent?.videos)
                    ? parent.videos.find((video) => video?.id === id)
                    : null;
                const label = episode
                    ? `${parent.name} · T${seasonNo(episode)}E${episodeNo(episode) ?? ''}`
                    : 'Episódio';
                await loadStreams(kind, id, label, {
                    ...(parent || {}),
                    type: kind,
                    seriesId: parent?.id,
                    name: label,
                }, sessionContext);
            }
            break;
        }
        case 'stream_pick': {
            const index = Number(payload.index);
            const action = String(payload.action || '');
            const pending = window.CineHubNative.pendingStreamSelection;
            if (
                !pending ||
                !Number.isInteger(index) ||
                index < -1 ||
                index >= pending.streams.length ||
                !['play', 'external', 'retry'].includes(action) ||
                (action === 'retry') !== (index === -1)
            )
                return;
            if (action === 'retry') {
                await loadStreams(
                    pending.kind,
                    pending.id,
                    pending.label,
                    pending.meta,
                    sessionContext,
                );
                break;
            }
            const selectedStream = pending.streams[index];
            if (!selectedStream) return;
            if (action === 'external' && isWebUrl(selectedStream.externalUrl)) {
                window.CineHubNative.pendingStreamSelection = null;
                await openExternal(selectedStream.externalUrl);
            } else if (
                action === 'play' &&
                (selectedStream.url ||
                    selectedStream.infoHash ||
                    selectedStream.hash)
            ) {
                window.CineHubNative.pendingStreamSelection = pending;
                const playback = isTorrentStream(selectedStream)
                    ? await openTorrentSource(
                          selectedStream,
                          pending.label,
                          pending.id,
                          pending.meta,
                          pending.subtitles || [],
                      )
                    : await play(
                          selectedStream,
                          pending.label,
                          pending.id,
                          pending.meta,
                          pending.subtitles || [],
                      );
                if (
                    playback === false &&
                    IS_ANDROID &&
                    IS_TAURI &&
                    window.CineHubNative.sessionId
                ) {
                    const currentSnapshot = JSON.parse(
                        window.CineHubNative.snapshots.streams || '{}',
                    );
                    await update('streams', {
                        ...currentSnapshot,
                        message:
                            'O ExoPlayer não conseguiu iniciar esta fonte. Escolha outra fonte ou tente novamente.',
                    });
                } else {
                    window.CineHubNative.pendingStreamSelection = null;
                    const previous = window.CineHubNative.navigationStack.pop();
                    if (previous)
                        await update(previous.screen, previous.payload);
                    else
                        await update(
                            'home',
                            window.CineHubNative.snapshots.home ||
                                '{"rows":[]}',
                        );
                }
            }
            break;
        }
        case 'library_remove': {
            const id = String(payload.id || '');
            if (!id || id.length > 256) return;
            store.set(
                'favs',
                getFavs().filter((favorite) => favorite.id !== id),
            );
            const favorites = getFavs().slice(0, 216);
            const rows = buildRows([
                { title: 'Minha biblioteca', metas: favorites },
            ]);
            await update('library', { title: 'Minha biblioteca', ...rows });
            break;
        }
        case 'addon_action': {
            const action = String(payload.action || '');
            const addonId = String(payload.addonId || '');
            const addonUrl = window.CineHubNative.addonUrls?.[addonId];
            if (
                !['install', 'remove'].includes(action) ||
                !addonUrl ||
                addonUrl.length > 2_048
            )
                return;
            let statusMessage = '';
            try {
                if (action === 'install') {
                    await call('install_addon', { url: addonUrl });
                    statusMessage = 'Addon instalado.';
                } else {
                    await call('remove_addon', { url: addonUrl });
                    statusMessage = 'Addon removido.';
                }
            } catch (error) {
                statusMessage =
                    'Não foi possível concluir a operação do addon.';
                logEvent('WARN', 'operação de addon Compose falhou', {
                    source: 'native_ui',
                    component: 'compose_addons',
                    phase: action,
                    codeRef: 'web.app.compose_addons.operation',
                    telemetryReported: error?.telemetryReported === true,
                });
            }
            await loadComposeAddons(statusMessage, sessionContext);
            break;
        }
        case 'addon_manual_install': {
            const url = String(payload.url || '').trim();
            if (
                url.length < 10 ||
                url.length > 2_048 ||
                !/^(https?:\/\/|stremio:\/\/)/i.test(url) ||
                /:\/\/[^/@]+@/.test(url)
            )
                return;
            let statusMessage = '';
            try {
                await call('install_addon', { url });
                statusMessage = 'Addon instalado.';
            } catch (error) {
                statusMessage = 'Não foi possível instalar o addon.';
                logEvent('WARN', 'instalação manual de addon Compose falhou', {
                    source: 'native_ui',
                    component: 'compose_addons',
                    phase: 'install',
                    codeRef: 'web.app.compose_addons.manual_install',
                    telemetryReported: error?.telemetryReported === true,
                });
            }
            await loadComposeAddons(statusMessage, sessionContext);
            break;
        }
        case 'updater_action': {
            const action = String(payload.action || '');
            const value = String(payload.value || '');
            let composeMessage = '';
            try {
                if (action === 'channel') {
                    if (!['stable', 'beta'].includes(value)) return;
                    selectedAndroidUpdateChannel = value;
                    store.set(ANDROID_UPDATE_CHANNEL_KEY, value);
                    androidUpdateStatusOverride = `Consultando o canal ${value === 'beta' ? 'Beta' : 'Estável'}…`;
                    await loadComposeSettings(
                        '',
                        {
                            refreshDiagnostics: false,
                            refreshTorrentStats: false,
                        },
                        sessionContext,
                    );
                    await call(
                        'plugin:android-updater|configureNotifications',
                        { channel: value },
                    );
                    pendingAndroidUpdate = store.get(
                        androidUpdatePendingKey(value),
                        null,
                    );
                    if (
                        !pendingAndroidUpdate ||
                        pendingAndroidUpdate.updateAvailable !== true
                    )
                        pendingAndroidUpdate = null;
                    lastAndroidUpdateResult = null;
                    androidUpdateCheckError = '';
                    androidUpdateStatusOverride = '';
                    androidUpdatePermissionRequired = false;
                    await checkAndroidUpdate({ manual: true, channel: value });
                } else if (action === 'check') {
                    androidUpdateStatusOverride = '';
                    androidUpdatePermissionRequired = false;
                    const result = await checkAndroidUpdate({ manual: true });
                    if (result?.updateAvailable)
                        toast(
                            'Nova versão disponível: ' +
                                String(
                                    result.releaseName ||
                                        result.tagName ||
                                        'CineHub',
                                ),
                        );
                    else toast('O CineHub está atualizado.');
                } else if (action === 'install') {
                    let release = pendingAndroidUpdate;
                    if (!release?.updateAvailable) {
                        release = await checkAndroidUpdate({ manual: true });
                    }
                    if (!release?.updateAvailable) {
                        toast('Nenhuma atualização disponível.');
                        await loadComposeSettings('', {}, sessionContext);
                        return;
                    }
                    androidUpdateInstallInProgress = true;
                    androidUpdateProgress = {
                        downloadedBytes: 0,
                        totalBytes: 0,
                        percent: null,
                        assetName: '',
                        phase: 'download',
                    };
                    await loadComposeSettings('', {}, sessionContext);
                    try {
                        const result = await withBusy(
                            'Baixando e verificando atualização…',
                            call('plugin:android-updater|downloadAndInstall', {
                                channel: selectedAndroidUpdateChannel,
                                expectedTagName: release.tagName,
                                expectedVersionCode: release.latestVersionCode,
                            }),
                        );
                        if (result.permissionRequired) {
                            androidUpdatePermissionRequired = true;
                            androidUpdateStatusOverride =
                                'O Android ainda não autorizou instalações desta fonte. Libere a permissão e tente novamente.';
                        } else {
                            pendingAndroidUpdate = null;
                            store.set(
                                androidUpdatePendingKey(
                                    selectedAndroidUpdateChannel,
                                ),
                                null,
                            );
                            androidUpdatePermissionRequired = false;
                            androidUpdateStatusOverride =
                                'APK validado e enviado ao instalador oficial. Confirme a atualização na tela do Android.';
                        }
                    } catch (error) {
                        androidUpdateStatusOverride =
                            'Falha ao preparar a atualização: ' +
                            String(error?.message || error);
                        logEvent(
                            'ERROR',
                            'falha ao preparar atualização Android',
                            {
                                source: 'application_log',
                                operation: 'updater',
                                component: 'android_updater',
                                phase: 'updater_install',
                                codeRef: 'web.app.compose_updater.install',
                                errorType: error?.name,
                            },
                        );
                    } finally {
                        androidUpdateInstallInProgress = false;
                        androidUpdateProgress = null;
                        await loadComposeSettings('', {}, sessionContext);
                    }
                } else if (action === 'permission') {
                    const result = await call(
                        'plugin:android-updater|requestInstallPermission',
                    );
                    androidUpdateStatusOverride = result.opened
                        ? 'Conclua a permissão nas configurações do Android e retorne ao CineHub.'
                        : 'Permissão liberada. Toque em Atualizar para continuar.';
                    if (!result.opened) androidUpdatePermissionRequired = false;
                } else if (action === 'notifications') {
                    const result = await call(
                        'plugin:android-updater|requestNotificationPermission',
                    );
                    composeMessage = result.granted
                        ? 'Notificações ativadas.'
                        : 'Permissão de notificações não concedida.';
                } else if (
                    action === 'signature' ||
                    action === 'copy_signature'
                ) {
                    const result = await call(
                        'plugin:android-updater|getSignatureDiagnostics',
                    );
                    const diagnostic = String(result?.diagnostic || '').slice(
                        0,
                        1_800,
                    );
                    if (action === 'copy_signature' && diagnostic) {
                        if (navigator.clipboard?.writeText) {
                            await navigator.clipboard.writeText(diagnostic);
                        } else {
                            const field = document.createElement('textarea');
                            field.value = diagnostic;
                            field.setAttribute('readonly', '');
                            field.style.position = 'fixed';
                            field.style.opacity = '0';
                            document.body.append(field);
                            field.select();
                            const copied = document.execCommand('copy');
                            field.remove();
                            if (!copied)
                                throw new Error(
                                    'A cópia não foi autorizada pelo sistema.',
                                );
                        }
                        composeMessage = 'Diagnóstico copiado.';
                    }
                }
            } catch (error) {
                androidUpdateStatusOverride =
                    'Operação de atualização falhou: ' +
                    String(error?.message || error);
                composeMessage =
                    'A operação do atualizador falhou. Consulte o status acima e tente novamente.';
                logEvent(
                    'WARN',
                    'operação do atualizador Android falhou na sessão Compose',
                    {
                        source: 'application_log',
                        operation: 'updater',
                        component: 'android_updater',
                        phase: action,
                        codeRef: 'web.app.compose_updater.action',
                        errorType: error?.name,
                    },
                );
            }
            await loadComposeSettings(composeMessage, {}, sessionContext);
            break;
        }
        case 'telemetry_consent': {
            const allowed = payload.allowed === 'true';
            const saved = window.CineHubTelemetry?.setEnabled(allowed) === true;
            const home = JSON.parse(
                window.CineHubNative.snapshots.home || '{"rows":[]}',
            );
            if (!saved) {
                // Não esconder o consentimento quando a preferência não foi persistida.
                // O backend de telemetria continua fail-closed e a escolha pode ser refeita.
                await update('home', {
                    ...home,
                    telemetryConsentRequired: true,
                    message:
                        'Não foi possível salvar sua escolha. O consentimento continua pendente e os diagnósticos permanecem desativados.',
                });
                break;
            }
            await update('home', { ...home, telemetryConsentRequired: false });
            break;
        }
        case 'diagnostics_export': {
            const exported = await exportDiagnostics();
            await loadComposeSettings(
                exported
                    ? 'Diagnóstico exportado.'
                    : 'Não foi possível exportar o diagnóstico.',
                {},
                sessionContext,
            );
            break;
        }
        case 'torrent_stats_refresh': {
            await loadComposeSettings('', {}, sessionContext);
            break;
        }
        case 'home_preferences_save': {
            let preferences;
            try {
                const submitted = JSON.parse(String(payload.preferences || ''));
                if (!Array.isArray(submitted) || submitted.length > 18)
                    throw new Error('invalid_rows');
                const seen = new Set();
                const normalizedRows = submitted.map((row, order) => {
                    const id = String(row?.id || '');
                    const title =
                        typeof row?.title === 'string'
                            ? row.title.trim().slice(0, 100)
                            : '';
                    if (!/^catalog-[a-f0-9]{16}$/.test(id) || seen.has(id))
                        throw new Error('invalid_row');
                    seen.add(id);
                    return {
                        id,
                        hidden: row.hidden === true,
                        title: title || null,
                        order,
                    };
                });
                const retainedRows = (
                    window.CineHubNative.homePreferences?.rows || []
                ).filter((row) => !seen.has(row.id));
                preferences = {
                    rows: [...normalizedRows, ...retainedRows].slice(0, 256),
                };
            } catch {
                toast(
                    'Não foi possível salvar: a lista de fileiras é inválida.',
                );
                break;
            }
            try {
                await call('save_home_preferences', { preferences });
                window.CineHubNative.homePreferences = preferences;
                const home = JSON.parse(
                    window.CineHubNative.snapshots.home || '{"rows":[]}',
                );
                const preferenceMap = new Map(
                    preferences.rows.map((item) => [item.id, item]),
                );
                const continueRow = (home.rows || []).find(
                    (row) => row.id === 'continue-watching',
                );
                const catalogRows = (window.CineHubNative.homeRows || [])
                    .slice(0, 18)
                    .map((row, index) => {
                        const preference = preferenceMap.get(row.id);
                        return {
                            id: row.id,
                            title: String(
                                preference?.title || row.title || 'Catálogo',
                            ).slice(0, 100),
                            order: Number.isInteger(preference?.order)
                                ? preference.order
                                : 10_000 + index,
                            hidden: preference?.hidden === true,
                            metas: (row.metas || [])
                                .slice(0, 12)
                                .map((meta) => ({
                                    id: String(meta.id || '').slice(0, 256),
                                    type: String(
                                        meta.type || row.type || '',
                                    ).slice(0, 20),
                                    catalogKind:
                                        meta.catalogKind === 'anime' ||
                                        row.contentKind === 'anime'
                                            ? 'anime'
                                            : '',
                                    name: String(meta.name || '').slice(0, 120),
                                    releaseInfo: String(
                                        meta.releaseInfo || '',
                                    ).slice(0, 40),
                                    poster: isWebUrl(meta.poster)
                                        ? String(meta.poster).slice(0, 2_048)
                                        : '',
                                }))
                                .filter(
                                    (meta) =>
                                        meta.id &&
                                        meta.name &&
                                        ['movie', 'series', 'anime'].includes(
                                            meta.type,
                                        ),
                                ),
                        };
                    })
                    .filter((row) => !row.hidden)
                    .sort((left, right) => left.order - right.order);
                home.rows = [
                    ...(continueRow ? [continueRow] : []),
                    ...catalogRows,
                ];
                await update('home', home);
                window.CineHubNative.navigationStack = [];
                toast('Preferências da Home salvas.');
            } catch (error) {
                toast(
                    'Não foi possível salvar: ' +
                        String(error?.message || error).slice(0, 160),
                );
            }
            break;
        }
        case 'settings_save': {
            let statusMessage = 'Configurações salvas.';
            if (['system', 'dark', 'light'].includes(payload.theme)) {
                store.set('theme', payload.theme);
                applyTheme(payload.theme);
            }
            if (['pt', 'en', 'off'].includes(payload.subtitleLanguage))
                store.set('subLang', payload.subtitleLanguage);
            if (
                payload.skipSegments === 'true' ||
                payload.skipSegments === 'false'
            ) {
                store.set(
                    'skipSegments',
                    payload.skipSegments === 'true' ? 'on' : 'off',
                );
            }
            if (
                payload.showTorrentStats === 'true' ||
                payload.showTorrentStats === 'false'
            ) {
                store.set(
                    'showTorrentStats',
                    payload.showTorrentStats === 'true',
                );
            }
            if (
                payload.telemetryEnabled === 'true' ||
                payload.telemetryEnabled === 'false'
            ) {
                const enabled =
                    window.CineHubTelemetry?.setEnabled(
                        payload.telemetryEnabled === 'true',
                    ) === true;
                if (payload.telemetryEnabled === 'true' && !enabled) {
                    statusMessage =
                        'Não foi possível ativar o envio de diagnósticos. A telemetria permanece desativada.';
                }
            }
            await loadComposeSettings(statusMessage, {}, sessionContext);
            break;
        }
        case 'focus_changed':
            break;
        case 'exit':
            window.CineHubNative.sessionId = null;
            break;
        default:
            break;
    }
}
window.CineHubNative = Object.assign(window.CineHubNative || {}, {
    sessionId: null,
    sessionGeneration: 0,
    lastSequence: 0,
    updateRevision: 0,
    snapshots: Object.create(null),
    currentScreen: 'home',
    navigationStack: [],
    activeDetailMeta: null,
    pendingStreamSelection: null,
    addonUrls: Object.create(null),
    retryHomeCatalog: null,
    refreshHomeSnapshot: null,
    retireRuntime() {
        this.sessionId = null;
        this.sessionGeneration += 1;
        this.updateRevision += 1;
        this.lastSequence = 0;
        this.navigationStack = [];
        this.activeDetailMeta = null;
        this.pendingStreamSelection = null;
        this.addonUrls = Object.create(null);
        resetNativeComposeEventQueue(this.sessionGeneration);
        return true;
    },
    async openSession(payload) {
        let normalized = payload;
        if (typeof normalized === 'string') {
            try {
                normalized = JSON.parse(normalized);
            } catch {
                /* mantém payload legado */
            }
        }
        if (normalized && typeof normalized === 'object')
            normalized = await proxyImageFields(normalized);
        const serialized =
            typeof normalized === 'string'
                ? normalized
                : JSON.stringify(normalized ?? {});
        const result = await call('plugin:exoplayer|open_compose_session', {
            payload: serialized,
        });
        if (
            !result?.sessionId ||
            !/^[A-Za-z0-9_-]{16,64}$/.test(result.sessionId)
        ) {
            throw new Error('Identificador de sessão Compose inválido.');
        }
        this.sessionId = result.sessionId;
        this.sessionGeneration = (this.sessionGeneration || 0) + 1;
        resetNativeComposeEventQueue(this.sessionGeneration);
        this.lastSequence = 0;
        this.updateRevision =
            Number.isSafeInteger(result.revision) && result.revision >= 0
                ? result.revision
                : 0;
        this.currentScreen = 'home';
        this.navigationStack = [];
        this.snapshots = Object.create(null);
        this.activeDetailMeta = null;
        this.pendingStreamSelection = null;
        this.addonUrls = Object.create(null);
        this.snapshots.home = serialized;
        const recoveredScreen = [
            'home',
            'search',
            'details',
            'streams',
            'library',
            'addons',
            'settings',
            'home_customize',
        ].includes(result.screen)
            ? result.screen
            : 'home';
        const recoveredSnapshot =
            typeof result.snapshot === 'string' ? result.snapshot : '';
        if (result.resumed === true && recoveredSnapshot) {
            this.currentScreen = recoveredScreen;
            this.snapshots[recoveredScreen] = recoveredSnapshot;
        }
        return result.sessionId;
    },
    pushCurrentScreen(targetScreen) {
        if (!this.currentScreen || this.currentScreen === targetScreen) return;
        const payload = this.snapshots[this.currentScreen];
        if (typeof payload !== 'string') return;
        this.navigationStack.push({ screen: this.currentScreen, payload });
        if (this.navigationStack.length > 12) this.navigationStack.shift();
    },
    async updateSession(screen, payload, expectedSessionContext = null) {
        if (nativeRuntimeRetired) throw new Error('Runtime JavaScript do CineHub já foi aposentado.');
        if (!this.sessionId) throw new Error('Sessão Compose não iniciada.');
        if (
            expectedSessionContext &&
            (expectedSessionContext.sessionId !== this.sessionId ||
                expectedSessionContext.generation !== this.sessionGeneration)
        ) {
            return { updated: false, superseded: true };
        }
        if (
            ![
                'home',
                'search',
                'details',
                'streams',
                'library',
                'addons',
                'settings',
                'home_customize',
            ].includes(screen)
        ) {
            throw new Error('Tela Compose não permitida.');
        }
        const sessionId = this.sessionId;
        const revision = ++this.updateRevision;
        let normalized = payload;
        if (typeof normalized === 'string') {
            try {
                normalized = JSON.parse(normalized);
            } catch {
                /* mantém payload legado */
            }
        }
        if (normalized && typeof normalized === 'object')
            normalized = await proxyImageFields(normalized);
        // Image proxying is asynchronous. A newer screen may have superseded this update
        // while it was waiting; never send the older snapshot to the native Activity.
        if (
            sessionId !== this.sessionId ||
            revision !== this.updateRevision ||
            (expectedSessionContext &&
                !isCurrentComposeEvent(expectedSessionContext))
        ) {
            return { updated: false, superseded: true };
        }
        const serialized =
            typeof normalized === 'string'
                ? normalized
                : JSON.stringify(normalized ?? {});
        if (serialized.length > 180_000)
            throw new Error('Snapshot Compose excede 180 KB.');
        const result = await call('plugin:exoplayer|update_compose_session', {
            sessionId,
            revision,
            screen,
            payload: serialized,
        });
        if (
            sessionId !== this.sessionId ||
            revision !== this.updateRevision ||
            (expectedSessionContext &&
                !isCurrentComposeEvent(expectedSessionContext))
        ) {
            return { updated: false, superseded: true };
        }
        this.snapshots[screen] = serialized;
        this.currentScreen = screen;
        return result;
    },
    onPlayerProgress(progress) {
        if (
            nativeRuntimeRetired ||
            !progress ||
            progress.sessionId !== this.sessionId ||
            typeof progress.playbackId !== 'string' ||
            !/^[A-Za-z0-9_-]{16,64}$/.test(progress.playbackId) ||
            !Number.isSafeInteger(progress.positionMs) ||
            progress.positionMs < 0 ||
            !Number.isSafeInteger(progress.durationMs) ||
            progress.durationMs < 0 ||
            typeof progress.paused !== 'boolean' ||
            typeof progress.ended !== 'boolean'
        ) {
            return false;
        }
        window.dispatchEvent(
            new CustomEvent('cinehub:native-player-progress', {
                detail: progress,
            }),
        );
        return true;
    },
    onEvent(event) {
        if (
            nativeRuntimeRetired ||
            !event ||
            event.sessionId !== this.sessionId ||
            !Number.isSafeInteger(event.sequence) ||
            event.sequence <= this.lastSequence ||
            ![
                'navigate',
                'search_submit',
                'detail_open',
                'stream_select',
                'stream_pick',
                'library_remove',
                'settings_save',
                'home_preferences_save',
                'home_catalog_retry',
                'telemetry_consent',
                'diagnostics_export',
                'torrent_stats_refresh',
                'addon_action',
                'addon_manual_install',
                'updater_action',
                'focus_changed',
                'exit',
            ].includes(event.type)
        ) {
            return false;
        }
        if (event.type === 'exit') {
            this.lastSequence = event.sequence;
            this.sessionId = null;
            this.sessionGeneration += 1;
            resetNativeComposeEventQueue(this.sessionGeneration);
            return true;
        }
        if (nativeComposeEventQueue.pending >= MAX_PENDING_NATIVE_COMPOSE_EVENTS) {
            logEvent(
                'WARN',
                'fila de eventos da sessão Compose atingiu o limite',
                {
                    source: 'native_ui',
                    component: 'compose_session',
                    phase: 'event_queue_overflow',
                    codeRef: 'web.app.compose_session.event_queue_overflow',
                },
            );
            return false;
        }
        let payload;
        try {
            payload = JSON.parse(JSON.stringify(event.payload ?? {}));
        } catch {
            return false;
        }
        this.lastSequence = event.sequence;
        const envelope = Object.freeze({
            sessionId: event.sessionId,
            generation: this.sessionGeneration,
            sequence: event.sequence,
            type: event.type,
            payload,
        });
        window.dispatchEvent(
            new CustomEvent('cinehub:native-session-event', { detail: envelope }),
        );
        return true;
    },
});
async function call(cmd, args, diagnosticContext = {}) {
    const started = globalThis.performance?.now?.() ?? Date.now();
    try {
        return await invoke(cmd, args);
    } catch (e) {
        const failureDurationMs = Math.max(
            0,
            (globalThis.performance?.now?.() ?? Date.now()) - started,
        );
        // Preserva apenas a categoria do comando. Nome, argumentos e resposta de erro
        // nunca são incluídos no evento remoto.
        const operation =
            window.CineHubTelemetry?.nativeCommandCategory(cmd) || 'other';
        const component =
            window.CineHubTelemetry?.nativeCommandComponent(cmd) ||
            'native_backend';
        const commandDiagnostic =
            window.CineHubTelemetry?.nativeCommandDiagnostic(cmd) || {};
        const nativeUpdaterDiagnostic =
            (await window.CineHubUpdaterDiagnostics?.readAfterFailure(
                invoke,
                cmd,
                operation,
                e,
            )) ?? null;
        const failureDiagnostic =
            window.CineHubTelemetry?.nativeCommandFailureDetails(
                cmd,
                nativeUpdaterDiagnostic,
                e,
            ) || {
                ...commandDiagnostic,
                phase:
                    nativeUpdaterDiagnostic?.phase ||
                    commandDiagnostic.phase ||
                    'native_bridge_call',
                durationMs:
                    nativeUpdaterDiagnostic?.durationMs ?? failureDurationMs,
                codeRef: commandDiagnostic.codeRef || 'web.app.native_call',
            };
        logEvent(
            'ERROR',
            window.CineHubTelemetry?.nativeCommandFailureMessage(cmd) ||
                'falha IPC other',
            {
                source: 'ipc',
                operation,
                errorType:
                    nativeUpdaterDiagnostic?.errorType ||
                    (e?.name && e.name !== 'Error'
                        ? e.name
                        : 'NativeCommandError'),
                component,
                ...failureDiagnostic,
                ...diagnosticContext,
            },
        );
        const reportedError = new Error(describeError(e));
        // O erro IPC já foi enviado com contexto nativo; evita duplicar o mesmo evento
        // no catch de inicialização como application_log.
        reportedError.telemetryReported = true;
        throw reportedError;
    } finally {
        const elapsed =
            (globalThis.performance?.now?.() ?? Date.now()) - started;
        const slowThreshold = cmd === 'catalog_page' ? 2500 : 8000;
        if (elapsed >= slowThreshold) {
            const operation =
                window.CineHubTelemetry?.nativeCommandCategory(cmd) || 'other';
            const commandDiagnostic =
                window.CineHubTelemetry?.nativeCommandDiagnostic(cmd) || {};
            logEvent('WARN', 'operação do backend lenta', {
                source: 'slow_operation',
                operation,
                durationMs: elapsed,
                component:
                    window.CineHubTelemetry?.nativeCommandComponent(cmd) ||
                    'native_backend',
                phase: 'native_bridge_call',
                codeRef: 'web.app.native_call',
                ...commandDiagnostic,
                ...diagnosticContext,
            });
        }
    }
}

// Registro local de diagnóstico: fica no aparelho e só sai se o usuário exportar.
// Passe só a descrição do erro, nunca títulos ou dados pessoais (o backend também redige endereços).
function logEvent(level, message, diagnosticDetails = {}) {
    try {
        invoke('log_event', {
            level,
            message: String(message ?? '').slice(0, 500),
        }).catch(() => {});
    } catch {
        /* sem backend (ex.: pré-visualização): nada a registrar */
    }
    // Um catch pode acrescentar contexto local a uma falha IPC já enviada por call().
    // Mantém o log local, mas não cria um segundo evento remoto para a mesma exceção.
    if (diagnosticDetails.telemetryReported !== true) {
        window.CineHubTelemetry?.send(level, message, diagnosticDetails);
    }
}
window.addEventListener('error', (e) => {
    if (e.target && e.target !== window) {
        const tag = String(e.target.tagName || '').toLowerCase();
        if (['script', 'link', 'img', 'video', 'audio'].includes(tag)) {
            logEvent('WARN', 'falha ao carregar recurso da interface', {
                source: 'resource_load',
                component: 'resource_loader',
                phase: 'resource_loading',
                codeRef: 'web.app.resource_load',
                operation:
                    {
                        script: 'script',
                        link: 'stylesheet',
                        img: 'image',
                        video: 'video',
                        audio: 'audio',
                    }[tag] || 'unknown',
            });
        }
        return;
    }
    logEvent('ERROR', 'erro de script não tratado', {
        source: 'window_error',
        errorType: e.error?.name,
        component: 'web_runtime',
        phase: 'script_execution',
        codeRef: 'web.app.window_error',
    });
});
window.addEventListener('unhandledrejection', (e) =>
    logEvent('ERROR', 'promessa rejeitada não tratada', {
        source: 'unhandled_rejection',
        errorType: e.reason?.name,
        component: 'web_runtime',
        phase: 'script_execution',
        codeRef: 'web.app.unhandled_rejection',
    }),
);

// Armazenamento local protegido: em janelas privadas ou com dados bloqueados, o app segue sem salvar.
const store = {
    get(key, fallback) {
        try {
            const raw = localStorage.getItem(key);
            return raw == null ? fallback : JSON.parse(raw);
        } catch {
            return fallback;
        }
    },
    set(key, value) {
        try {
            localStorage.setItem(key, JSON.stringify(value));
        } catch {
            /* sem armazenamento: nada a fazer */
        }
    },
    setMany(entries) {
        return writeStorageBatch(localStorage, entries);
    },
};

// ---------- Intro cinematográfica e sons locais ----------
// A abertura é vetorial/CSS: não baixa nem decodifica vídeo e não afeta o shell Compose Android.
const CINEMATIC_INTRO_DURATION_MS = 3_200;
let cinematicIntroState = null;
let cineHubAudioContext = null;

function cinematicIntroEnabled() {
    return store.get('cinematicIntro', true) !== false;
}
function introSoundEnabled() {
    return store.get('introSound', false) === true;
}
function navigationSoundsEnabled() {
    return store.get('navigationSounds', false) === true;
}
function getCineHubAudioContext() {
    if (cineHubAudioContext) return cineHubAudioContext;
    const AudioContextConstructor =
        window.AudioContext || window.webkitAudioContext;
    if (typeof AudioContextConstructor !== 'function') return null;
    try {
        cineHubAudioContext = new AudioContextConstructor();
        return cineHubAudioContext;
    } catch {
        return null;
    }
}
function scheduleCineHubTone(
    context,
    frequency,
    startAt,
    duration,
    volume,
    type = 'sine',
) {
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    oscillator.type = type;
    oscillator.frequency.setValueAtTime(frequency, startAt);
    gain.gain.setValueAtTime(0.0001, startAt);
    gain.gain.exponentialRampToValueAtTime(
        Math.max(0.0002, volume),
        startAt + 0.018,
    );
    gain.gain.exponentialRampToValueAtTime(0.0001, startAt + duration);
    oscillator.connect(gain);
    gain.connect(context.destination);
    oscillator.start(startAt);
    oscillator.stop(startAt + duration + 0.025);
}
async function playIntroSoundtrack() {
    const context = getCineHubAudioContext();
    if (!context) return false;
    try {
        if (context.state === 'suspended') await context.resume();
    } catch {
        return false;
    }
    if (context.state !== 'running') return false;
    const startAt = context.currentTime + 0.025;
    // Motivo original curto, sintetizado localmente: sem assets, rede ou dependências.
    [
        [196, 0],
        [261.63, 0.24],
        [329.63, 0.48],
        [392, 0.78],
        [523.25, 1.04],
    ].forEach(([frequency, offset], index) => {
        scheduleCineHubTone(
            context,
            frequency,
            startAt + offset,
            index === 4 ? 0.62 : 0.42,
            0.035 - index * 0.003,
        );
    });
    scheduleCineHubTone(context, 98, startAt + 0.48, 1.05, 0.018, 'triangle');
    return true;
}
async function playNavigationSound() {
    const context = getCineHubAudioContext();
    if (!context) return;
    try {
        if (context.state === 'suspended') await context.resume();
    } catch {
        return;
    }
    if (context.state === 'running') {
        scheduleCineHubTone(
            context,
            660,
            context.currentTime + 0.005,
            0.055,
            0.012,
        );
    }
}
function installNavigationSounds() {
    if (!IS_TAURI || IS_ANDROID) return;
    document.addEventListener(
        'keydown',
        (event) => {
            if (
                !navigationSoundsEnabled() ||
                event.repeat ||
                event.altKey ||
                event.ctrlKey ||
                event.metaKey
            )
                return;
            if (
                ![
                    'ArrowUp',
                    'ArrowDown',
                    'ArrowLeft',
                    'ArrowRight',
                    'Enter',
                    ' ',
                ].includes(event.key)
            )
                return;
            if (
                event.target instanceof Element &&
                event.target.closest(
                    'input, textarea, select, [contenteditable="true"], .cinematic-intro',
                )
            )
                return;
            void playNavigationSound();
        },
        true,
    );
    document.addEventListener(
        'pointerdown',
        (event) => {
            if (
                !navigationSoundsEnabled() ||
                !(event.target instanceof Element)
            )
                return;
            if (event.target.closest('.cinematic-intro')) return;
            if (event.target.closest('a, button, [role="button"], select'))
                void playNavigationSound();
        },
        true,
    );
    window.addEventListener(
        'pagehide',
        () => {
            if (cineHubAudioContext && cineHubAudioContext.state !== 'closed') {
                void cineHubAudioContext.close().catch(() => {});
                cineHubAudioContext = null;
            }
        },
        { once: true },
    );
}
function markCinematicIntroRouteReady() {
    const state = cinematicIntroState;
    if (!state) return;
    state.routeReady = true;
    if (state.minimumElapsed) state.finish();
}
function startCinematicIntro() {
    if (!IS_TAURI || IS_ANDROID || !cinematicIntroEnabled()) return;
    if (window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    try {
        if (sessionStorage.getItem('cinehub.cinematicIntroShown') === '1')
            return;
        sessionStorage.setItem('cinehub.cinematicIntroShown', '1');
    } catch {
        // O app continua normalmente se o WebView bloquear sessionStorage.
    }

    const overlay = document.createElement('section');
    overlay.className = 'cinematic-intro';
    overlay.setAttribute('role', 'dialog');
    overlay.setAttribute('aria-modal', 'true');
    overlay.setAttribute('aria-label', 'Abertura do CineHub');
    overlay.innerHTML = `
    <div class="cinematic-intro-orbit cinematic-intro-orbit-one" aria-hidden="true"></div>
    <div class="cinematic-intro-orbit cinematic-intro-orbit-two" aria-hidden="true"></div>
    <div class="cinematic-intro-content">
      <p class="cinematic-intro-kicker">SUA PRÓXIMA HISTÓRIA COMEÇA AQUI</p>
      <div class="cinematic-intro-wordmark" aria-label="CineHub"><span>CINE</span><span>HUB</span></div>
      <p class="cinematic-intro-tagline">Um universo de histórias. Em um só lugar.</p>
      <div class="cinematic-intro-actions">
        <button id="intro-enable-sound" class="cinematic-intro-sound" type="button">Ativar som</button>
        <button id="intro-skip" class="cinematic-intro-skip" type="button">Pular <span>Esc / Voltar</span></button>
      </div>
    </div>
    <div class="cinematic-intro-progress" aria-hidden="true"><span></span></div>`;
    const inertTargets = [
        document.querySelector('.sidebar'),
        document.querySelector('#main-content'),
        player,
    ]
        .filter(Boolean)
        .map((element) => ({ element, wasInert: element.inert }));
    inertTargets.forEach(({ element }) => {
        element.inert = true;
    });
    document.body.classList.add('cinematic-intro-active');
    document.body.append(overlay);

    let finished = false;
    const minTimer = setTimeout(() => {
        if (cinematicIntroState !== state) return;
        state.minimumElapsed = true;
        if (state.routeReady) finish();
    }, CINEMATIC_INTRO_DURATION_MS);
    const safetyTimer = setTimeout(() => finish(), 7_000);
    const finish = () => {
        if (finished) return;
        finished = true;
        clearTimeout(minTimer);
        clearTimeout(safetyTimer);
        document.removeEventListener('keydown', onKeyDown, true);
        document.removeEventListener('pointerdown', onIntroGesture, true);
        document.removeEventListener('keydown', onIntroGesture, true);
        document.body.classList.remove('cinematic-intro-active');
        inertTargets.forEach(({ element, wasInert }) => {
            element.inert = wasInert;
        });
        overlay.classList.add('is-leaving');
        setTimeout(() => overlay.remove(), 380);
        if (cinematicIntroState === state) cinematicIntroState = null;
        if (usingKeys) setTimeout(focusContent, 0);
    };
    const state = { finish, minimumElapsed: false, routeReady: false };
    cinematicIntroState = state;
    const onKeyDown = (event) => {
        if (
            event.target instanceof Element &&
            event.target.closest('dialog[open]')
        )
            return;
        if (
            event.key === 'Escape' ||
            event.key === 'Backspace' ||
            event.key === 'BrowserBack' ||
            event.key === 'GoBack' ||
            event.keyCode === 4
        ) {
            event.preventDefault();
            event.stopImmediatePropagation();
            finish();
        }
    };
    const soundButton = overlay.querySelector('#intro-enable-sound');
    soundButton.textContent = introSoundEnabled()
        ? 'Reproduzir som'
        : 'Ativar som';
    let introSoundPlayed = false;
    const onIntroGesture = (event) => {
        if (finished || introSoundPlayed || !introSoundEnabled()) return;
        if (
            event.type === 'keydown' &&
            ['Escape', 'Backspace', 'BrowserBack', 'GoBack'].includes(event.key)
        )
            return;
        if (
            event.target instanceof Element &&
            event.target.closest(
                'dialog[open], #intro-skip, #intro-enable-sound',
            )
        )
            return;
        if (event.target === overlay) return;
        introSoundPlayed = true;
        void playIntroSoundtrack();
    };
    if (introSoundEnabled()) {
        document.addEventListener('pointerdown', onIntroGesture, true);
        document.addEventListener('keydown', onIntroGesture, true);
    }
    document.addEventListener('keydown', onKeyDown, true);
    overlay.addEventListener('click', (event) => {
        if (event.target === overlay) finish();
    });
    overlay.querySelector('#intro-skip').addEventListener('click', finish);
    soundButton.addEventListener('click', async (event) => {
        event.stopPropagation();
        store.set('introSound', true);
        const played = await playIntroSoundtrack();
        soundButton.textContent = played ? 'Som ativado' : 'Áudio indisponível';
        soundButton.disabled = true;
    });
    if (document.body.classList.contains('tv-mode')) {
        setTimeout(
            () =>
                overlay
                    .querySelector('#intro-skip')
                    ?.focus({ preventScroll: true }),
            50,
        );
    }
}

const setView = (html) => {
    view.classList.remove('detail-with-panel');
    view.innerHTML = html;
};
const showError = (err) =>
    setView(`<p class="muted">Erro: ${esc(err.message || err)}</p>`);
const skeleton = (n = 6) =>
    `<div class="strip" aria-hidden="true">${'<div class="card"><div class="poster skel"></div></div>'.repeat(n)}</div>`;
const sectionOf = () =>
    location.hash.replace(/^#\/?/, '').split('?')[0].split('/')[0] || 'home';

// Avisos e confirmações dentro do app (substituem alert/confirm do navegador).
let toastTimer;
function toast(msg, ms = 4000) {
    toastEl.textContent = msg;
    toastEl.classList.remove('hidden');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => toastEl.classList.add('hidden'), ms);
}

// Aviso de conexão: aparece quando o aparelho fica sem rede.
function syncOnline() {
    $('#offline')?.classList.toggle('hidden', navigator.onLine !== false);
}
window.addEventListener('online', syncOnline);
window.addEventListener('offline', syncOnline);
syncOnline();

// Barra superior: transparente com gradiente sobre o destaque; sólida depois de rolar a página.
const topbarEl = document.querySelector('.sidebar');
const syncTopbar = () =>
    topbarEl && topbarEl.classList.toggle('solid', window.scrollY > 40);
window.addEventListener('scroll', syncTopbar, { passive: true });
syncTopbar();

// Indicador persistente de trabalho em andamento (ex.: abrir um torrent leva até 1 minuto).
// Fica visível até a operação terminar, com o tempo decorrido; não depende de toque, então
// funciona também com controle remoto de TV.
const busyEl = $('#busy');
const busyTasks = [];
let busyTimer = null;
function renderBusy() {
    if (!busyEl || !busyTasks.length) return;
    // Mostra a operação mais recente; a anterior continua contando até terminar.
    const task = busyTasks[busyTasks.length - 1];
    const secs = Math.floor((Date.now() - task.started) / 1000);
    busyEl.innerHTML = `<span class="spinner" aria-hidden="true"></span><span>${esc(task.text)} <span class="muted small">${secs} s</span></span>`;
}
function withBusy(text, promise) {
    const task = { text: String(text), started: Date.now() };
    busyTasks.push(task);
    if (busyEl) {
        busyEl.classList.remove('hidden');
        busyEl.setAttribute('aria-busy', 'true');
    }
    renderBusy();
    if (busyTimer === null) busyTimer = setInterval(renderBusy, 1000);
    return Promise.resolve(promise).finally(() => {
        const index = busyTasks.indexOf(task);
        if (index !== -1) busyTasks.splice(index, 1);
        if (!busyTasks.length) {
            if (busyTimer !== null) clearInterval(busyTimer);
            busyTimer = null;
            busyEl?.classList.add('hidden');
            busyEl?.setAttribute('aria-busy', 'false');
        } else {
            renderBusy();
        }
    });
}
const TORRENT_BUSY = 'Preparando torrent (pode levar até 90 segundos)';

// Quem abre um diálogo recebe o foco de volta quando ele fecha (o controle remoto não se perde).
function focusReturner() {
    const el = document.activeElement;
    return () => {
        // Keep app actions and D-pad navigation on the same visibility policy.
        const isVisible = window.CineHubFocus?.isVisible;
        if (
            el &&
            el !== document.body &&
            typeof isVisible === 'function' &&
            isVisible(el)
        ) {
            el.focus({ preventScroll: true });
        }
    };
}

function askConfirm(msg, okLabel) {
    return new Promise((resolve) => {
        $('#confirm-msg').textContent = msg;
        $('#confirm-ok').textContent = okLabel;
        const back = focusReturner();
        confirmDialog.addEventListener(
            'close',
            () => {
                back();
                resolve(confirmDialog.returnValue === 'ok');
            },
            { once: true },
        );
        confirmDialog.showModal();
    });
}

// Funções puras (URLs seguras, ordenação de fontes, próximo episódio) vêm de lib.js, testadas com node.
const {
    isWebUrl,
    cssUrl,
    str,
    num,
    mergeBackupData,
    createBackupData,
    writeStorageBatch,
    progressPercent,
    sortStreams,
    nextEpisode,
    torrentLanguage,
    isSeriesLike,
    typeLabel,
    qualityLabel,
    filterStreams,
    sortStreamsBy,
    activeSegment,
    resumePosition,
} = window.CineHubLib;

const STREAM_LANG = { pt: 'Português', en: 'Inglês', other: 'Outros' };
const STREAM_SORTS = [
    ['default', 'Ordem padrão'],
    ['quality', 'Maior qualidade'],
    ['pt', 'Português primeiro'],
];
const streamText = (s) => `${s.name || ''} ${s.title || ''}`;

// Abre um link externo no navegador do aparelho (window.open não funciona no WebView do Android).
async function openExternal(url) {
    try {
        await call('plugin:opener|open_url', { url });
    } catch (err) {
        toast(`Não consegui abrir o link: ${err.message}`);
    }
}

function isTorrentStream(stream) {
    return window.CineHubLib.isTorrentSource(stream);
}

function magnetFromInfoHash(hash, name = 'CineHub') {
    const clean = String(hash ?? '').trim();
    if (!clean) return '';
    return `magnet:?xt=urn:btih:${clean}&dn=${encodeURIComponent(name)}`;
}

const closingTorrentTokens = new Map();

async function closeTorrentToken(token) {
    if (!token) return false;
    // Reutiliza a mesma operação se vários eventos tentarem fechar a sessão ao mesmo tempo.
    const existing = closingTorrentTokens.get(token);
    if (existing) return existing;

    const closing = (async () => {
        let lastError = null;
        // Falhas transitórias de IPC/engine não devem descartar o único token capaz de fechar a sessão.
        for (let attempt = 0; attempt < 3; attempt++) {
            try {
                await call('torrent_close', { token });
                if (activeTorrentToken === token) activeTorrentToken = null;
                return true;
            } catch (err) {
                lastError = err;
                if (attempt < 2)
                    await new Promise((resolve) =>
                        setTimeout(resolve, 250 * (attempt + 1)),
                    );
            }
        }
        logEvent(
            'WARN',
            `encerrar torrent falhou após 3 tentativas: ${lastError?.message || String(lastError)}`,
            { telemetryReported: lastError?.telemetryReported === true },
        );
        return false;
    })();

    closingTorrentTokens.set(token, closing);
    try {
        return await closing;
    } finally {
        if (closingTorrentTokens.get(token) === closing)
            closingTorrentTokens.delete(token);
    }
}

const closingMediaProxyUrls = new Map();

async function closeMediaProxy(url) {
    const normalized = String(url || '').trim();
    if (!normalized) return false;
    const existing = closingMediaProxyUrls.get(normalized);
    if (existing) return existing;

    const closing = (async () => {
        let lastError = null;
        for (let attempt = 0; attempt < 3; attempt++) {
            try {
                await call('media_proxy_close', { url: normalized });
                return true;
            } catch (error) {
                lastError = error;
                if (attempt < 2)
                    await new Promise((resolve) =>
                        setTimeout(resolve, 150 * (attempt + 1)),
                    );
            }
        }
        logEvent('WARN', 'encerrar sessão do proxy de mídia falhou', {
            source: 'application_log',
            operation: 'media_proxy',
            component: 'session_cleanup',
            phase: 'close',
            telemetryReported: lastError?.telemetryReported === true,
        });
        return false;
    })();

    closingMediaProxyUrls.set(normalized, closing);
    try {
        return await closing;
    } finally {
        if (closingMediaProxyUrls.get(normalized) === closing)
            closingMediaProxyUrls.delete(normalized);
    }
}

async function closeActiveTorrent() {
    return closeTorrentToken(activeTorrentToken);
}

let torrentOpenInProgress = false;

async function updateComposeTorrentStatus(
    isBusy,
    message = '',
    retryLabel = '',
) {
    if (
        !IS_ANDROID ||
        !IS_TAURI ||
        !window.CineHubNative?.sessionId ||
        window.CineHubNative.currentScreen !== 'streams'
    )
        return;
    let snapshot;
    try {
        snapshot = JSON.parse(window.CineHubNative.snapshots.streams || '{}');
    } catch {
        return;
    }
    if (!Array.isArray(snapshot.options)) return;
    try {
        await window.CineHubNative.updateSession('streams', {
            ...snapshot,
            isBusy,
            message: String(message || '').slice(0, 240),
            retryLabel: isBusy
                ? ''
                : retryLabel ||
                  snapshot.retryLabel ||
                  'Buscar fontes novamente',
        });
    } catch {
        // A falha de atualização visual não pode cancelar uma operação de torrent válida.
        logEvent(
            'WARN',
            'não foi possível atualizar o status nativo do torrent',
            {
                source: 'native_ui',
                component: 'compose_streams',
                phase: 'torrent_status',
                codeRef: 'web.app.compose_streams.torrent_status',
            },
        );
    }
}

async function openTorrentSource(stream, label, id, meta, subs) {
    let openedToken = null;
    const currentUrl = String(stream?.url ?? '').trim();
    const magnet = currentUrl.startsWith('magnet:?')
        ? currentUrl
        : magnetFromInfoHash(
              stream?.infoHash ?? stream?.hash ?? '',
              label || meta?.name || 'CineHub',
          );
    if (!magnet) {
        toast('Fonte torrent inválida.');
        return IS_ANDROID && IS_TAURI ? false : undefined;
    }

    if (torrentOpenInProgress) return false;
    torrentOpenInProgress = true;
    const composeSnapshot = (() => {
        try {
            return JSON.parse(window.CineHubNative?.snapshots?.streams || '{}');
        } catch {
            return {};
        }
    })();
    const composeRetryLabel = String(
        composeSnapshot.retryLabel || 'Buscar fontes novamente',
    ).slice(0, 80);
    const torrentOpenStartedAt = Date.now();

    try {
        await updateComposeTorrentStatus(
            true,
            'Preparando torrent e obtendo metadados…',
            composeRetryLabel,
        );
        const result = await withBusy(
            TORRENT_BUSY,
            call('torrent_open', {
                magnet,
                torrentBytes: null,
                fileIndex: Number.isInteger(stream?.fileIndex)
                    ? stream.fileIndex
                    : null,
            }),
        );
        openedToken = result.token;
        activeTorrentToken = result.token;
        logEvent('INFO', 'metadados do torrent recebidos', {
            source: 'torrent',
            component: 'torrent_engine',
            phase: 'metadata_ready',
            durationMs: Math.max(0, Date.now() - torrentOpenStartedAt),
            videoFileCount: Array.isArray(result?.videos)
                ? Math.min(result.videos.length, 200)
                : 0,
        });
        await updateComposeTorrentStatus(
            true,
            'Torrent localizado. Preparando o arquivo para reprodução…',
            composeRetryLabel,
        );
        const chosen = await pickTorrentVideo(result);
        // Cancelar a seleção nativa não pode iniciar silenciosamente o primeiro arquivo.
        // O token da sessão recém-aberta precisa ser fechado antes de retornar.
        if (!chosen) {
            if (openedToken && activeTorrentToken === openedToken)
                await closeTorrentToken(openedToken);
            return false;
        }
        // A seleção de episódio pode devolver um token novo para isolar leituras HTTP antigas.
        openedToken = chosen.token || result.token;
        activeTorrentToken = openedToken;
        const fixed = {
            ...stream,
            url: chosen.streamUrl,
            mimeType: chosen.mimeType,
            name: chosen.name || stream?.name || label,
            torrentToken: openedToken,
        };
        await updateComposeTorrentStatus(
            true,
            'Arquivo preparado. Iniciando o player…',
            composeRetryLabel,
        );
        const playbackStartedAt = Date.now();
        const playback = await play(fixed, label, id, meta, subs);
        logEvent(
            playback === false ? 'WARN' : 'INFO',
            'resultado da inicialização do player torrent',
            {
                source: 'torrent',
                component: 'player',
                phase:
                    playback === false
                        ? 'playback_failed'
                        : 'play_command_accepted',
                durationMs: Math.max(0, Date.now() - playbackStartedAt),
            },
        );
        if (playback === false) {
            if (openedToken && activeTorrentToken === openedToken)
                await closeTorrentToken(openedToken);
            return false;
        }
        return true;
    } catch (err) {
        if (openedToken && activeTorrentToken === openedToken)
            await closeTorrentToken(openedToken);
        logEvent('WARN', 'abertura do torrent falhou', {
            source: 'torrent',
            component: 'torrent_engine',
            phase: 'open_failed',
            durationMs: Math.max(0, Date.now() - torrentOpenStartedAt),
            errorType: String(err?.name || 'Error').slice(0, 48),
            telemetryReported: err?.telemetryReported === true,
        });
        toast(window.CineHubLib.torrentOpenErrorMessage(err));
        return IS_ANDROID && IS_TAURI ? false : undefined;
    } finally {
        await updateComposeTorrentStatus(false, '', composeRetryLabel);
        torrentOpenInProgress = false;
    }
}

// Torrent com vários vídeos (episódios ou versões em idiomas diferentes): deixa o usuário escolher.
// Devolve o resultado do arquivo escolhido, ou o padrão se ele cancelar.
function pickTorrentVideo(result) {
    const videos = Array.isArray(result?.videos) ? result.videos : [];
    if (videos.length < 2 || !result.token) return Promise.resolve(result);
    const LANG = { pt: 'Português', en: 'Inglês', other: 'Outros' };
    const present = new Set(videos.map((v) => torrentLanguage(v.name)));
    const langs = ['pt', 'en', 'other'].filter((l) => present.has(l));
    const size = (bytes) =>
        bytes >= 1e9
            ? `${(bytes / 1e9).toFixed(1)} GB`
            : `${Math.round(bytes / 1e6)} MB`;
    if (/Android/i.test(navigator.userAgent)) {
        return (async () => {
            const visibleVideos = videos.slice(0, 200);
            const payload = JSON.stringify({
                heading: 'Escolha o arquivo',
                title: String(result.name || 'Torrent').slice(0, 160),
                retryLabel: '',
                options: visibleVideos.map((video) => ({
                    name: String(video.name || 'Arquivo')
                        .split(/[\\/]/)
                        .pop()
                        .slice(0, 120),
                    title: size(Number(video.sizeBytes) || 0),
                    addon: '',
                    note:
                        {
                            pt: 'Português',
                            en: 'Inglês',
                            other: 'Outro idioma',
                        }[torrentLanguage(video.name)] || '',
                    playable: true,
                    external: false,
                })),
            });
            const selection = await call(
                'plugin:exoplayer|open_compose_streams',
                { payload },
            );
            // No Android, cancelar significa cancelar a abertura, não aceitar o arquivo padrão.
            if (!selection?.selected) return null;
            const selectedIndex = Number(selection.index);
            if (
                !Number.isInteger(selectedIndex) ||
                selectedIndex < 0 ||
                selectedIndex >= visibleVideos.length
            ) {
                throw new Error('Seleção de arquivo torrent inválida.');
            }
            return call('torrent_select_file', {
                token: result.token,
                fileIndex: visibleVideos[selectedIndex].index,
            });
        })();
    }
    const dlg = document.createElement('dialog');
    dlg.className = 'torrent-pick';
    dlg.setAttribute('aria-labelledby', 'tp-title');
    dlg.innerHTML = `<form method="dialog" class="dialog-box">
    <h2 id="tp-title">Escolha o arquivo</h2>
    ${
        langs.length > 1
            ? `<label class="small">Idioma <select id="tp-lang">
      <option value="all">Todos</option>${langs.map((l) => `<option value="${l}">${LANG[l]}</option>`).join('')}
    </select></label>`
            : ''
    }
    <ul id="tp-list" class="tp-list"></ul>
    <div class="dialog-actions"><button value="cancel" class="chip">Cancelar</button></div>
  </form>`;
    const back = focusReturner();
    document.body.append(dlg);
    return new Promise((resolve) => {
        let chosen = null;
        const list = dlg.querySelector('#tp-list');
        const select = dlg.querySelector('#tp-lang');
        // Começa no português, quando o torrent tem.
        if (select) select.value = present.has('pt') ? 'pt' : 'all';
        const fill = () => {
            const lang = select ? select.value : 'all';
            list.innerHTML = '';
            for (const v of videos.filter(
                (x) => lang === 'all' || torrentLanguage(x.name) === lang,
            )) {
                const li = document.createElement('li');
                const btn = document.createElement('button');
                btn.type = 'button';
                btn.className = 'chip tp-item';
                btn.textContent = `${v.name.split(/[\\/]/).pop()} · ${size(v.sizeBytes)}`;
                btn.onclick = async () => {
                    btn.disabled = true;
                    try {
                        chosen = await call('torrent_select_file', {
                            token: result.token,
                            fileIndex: v.index,
                        });
                        dlg.close();
                    } catch (err) {
                        btn.disabled = false;
                        logEvent(
                            'WARN',
                            `escolher arquivo do torrent falhou: ${err.message || String(err)}`,
                            {
                                telemetryReported:
                                    err?.telemetryReported === true,
                            },
                        );
                        toast(err.message || String(err));
                    }
                };
                li.append(btn);
                list.append(li);
            }
        };
        if (select) select.onchange = fill;
        fill();
        dlg.addEventListener(
            'close',
            () => {
                dlg.remove();
                back();
                resolve(chosen || result);
            },
            { once: true },
        );
        dlg.showModal();
        // No Google TV o foco inicial do dialog pode cair no filtro de idioma.
        // Leva-o diretamente ao primeiro arquivo para que o DPAD percorra os episódios.
        requestAnimationFrame(() => {
            const firstItem = dlg.querySelector('.tp-item');
            if (firstItem && dlg.open) firstItem.focus({ preventScroll: true });
        });
    });
}

// Reproduz um torrent recém-aberto pelo backend (magnet ou arquivo .torrent).
async function playOpenedTorrent(input, fallbackName) {
    let openedToken = input.token || null;
    activeTorrentToken = openedToken;
    try {
        const result = await pickTorrentVideo(input);
        if (!result) {
            if (openedToken && activeTorrentToken === openedToken)
                await closeTorrentToken(openedToken);
            return false;
        }
        openedToken = result.token || openedToken;
        activeTorrentToken = openedToken;
        const name = result.name || fallbackName;
        const id = `torrent:${Date.now()}`;
        const fake = {
            url: result.streamUrl,
            name,
            fileName: result.fileName,
            mimeType: result.mimeType,
            torrentToken: openedToken,
        };
        const playback = await play(
            fake,
            name,
            id,
            { id, label: name, name, type: 'movie' },
            [],
        );
        // No Android, play() retorna false quando o ExoPlayer falha. Diferente do
        // fluxo de fontes Stremio, a abertura manual não tem fallback web: libere
        // explicitamente o token para não deixar o torrent ativo até o shutdown.
        if (playback === false) {
            if (openedToken && activeTorrentToken === openedToken) {
                await closeTorrentToken(openedToken);
            }
            toast(
                'O ExoPlayer não conseguiu iniciar este torrent. Verifique o diagnóstico e tente outra fonte.',
            );
            return false;
        }
        return playback;
    } catch (err) {
        if (openedToken && activeTorrentToken === openedToken)
            await closeTorrentToken(openedToken);
        throw err;
    }
}

// ---------- Páginas ----------

// IDs ativos permitem ao backend descartar requisições HTTP quando a rota muda.
const activeCatalogRequests = new Set();
let catalogRequestSequence = 0;
function newCatalogRequestId() {
    if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID();
    catalogRequestSequence = (catalogRequestSequence + 1) % 0x7fffffff;
    return `catalog-${Date.now().toString(36)}-${catalogRequestSequence.toString(36)}`;
}
function cancelActiveCatalogRequests() {
    for (const requestId of activeCatalogRequests) {
        invoke('cancel_catalog_request', { requestId }).catch(() => {});
    }
    activeCatalogRequests.clear();
}

// Busca os descritores localmente e limita a quatro downloads de catálogo simultâneos.
const MAX_INITIAL_CATALOG_REQUESTS = 4;

async function loadCatalogRows(
    kinds,
    alive,
    onRow,
    onStart = () => {},
    onKindError = () => {},
) {
    // Cada tipo é isolado: uma falha ao listar filmes não pode impedir séries/animes.
    const descriptors = await Promise.all(
        kinds.map(async (kind) => {
            try {
                const result = await call('home_catalogs', { kind });
                return (Array.isArray(result?.rows) ? result.rows : []).map(
                    (row, index) => ({
                        ...row,
                        contentKind: kind === 'anime' ? 'anime' : '',
                        _kind: kind,
                        _index: index,
                    }),
                );
            } catch (error) {
                if (alive()) onKindError(kind, error);
                return [];
            }
        }),
    );
    if (!alive()) return;
    const jobs = descriptors.flat();

    // Intercala provedores em vez de deixar os primeiros catálogos de um mesmo
    // provedor ocuparem todas as vagas iniciais (ex.: quatro listas do MAL).
    const interleavedJobs = window.CineHubLib.interleaveByProvider(
        jobs,
        (job) => {
            const catalogId = String(job.catalogId || '').toLocaleLowerCase();
            return job._kind === 'anime'
                ? catalogId.split(/[_-]/, 1)[0] ||
                      String(job.addon || 'anime').toLocaleLowerCase()
                : String(
                      job.addon || job.transportUrl || 'catalog',
                  ).toLocaleLowerCase();
        },
    );
    jobs.length = 0;
    for (const job of interleavedJobs) jobs.push(job);
    onStart(jobs, kinds);
    let cursor = 0;
    const worker = async () => {
        while (alive()) {
            const index = cursor++;
            if (index >= jobs.length) return;
            const descriptor = jobs[index];
            const catalogCodeRef =
                {
                    anime: 'web.app.catalog.anime',
                    movie: 'web.app.catalog.movie',
                    series: 'web.app.catalog.series',
                }[descriptor._kind] || 'unknown';
            const catalogId = String(
                descriptor.catalogId || '',
            ).toLocaleLowerCase();
            const providerPrefix = catalogId.split(/[_-]/, 1)[0];
            const catalogProvider = [
                'myanimelist',
                'anilist',
                'kitsu',
                'anisearch',
                'livechart',
                'cinemeta',
            ].includes(providerPrefix)
                ? providerPrefix
                : 'other';
            try {
                const requestId = newCatalogRequestId();
                activeCatalogRequests.add(requestId);
                let result;
                try {
                    result = await call(
                        'catalog_page',
                        {
                            transportUrl: descriptor.transportUrl,
                            kind: descriptor.type,
                            catalogId: descriptor.catalogId,
                            skip: 0,
                            requestId,
                        },
                        {
                            operation: 'catalog',
                            component: 'web_catalog',
                            phase: 'native_bridge_call',
                            codeRef: catalogCodeRef,
                            provider: catalogProvider,
                        },
                    );
                } finally {
                    activeCatalogRequests.delete(requestId);
                }
                if (!alive()) return;
                const metas = Array.isArray(result?.metas) ? result.metas : [];
                onRow({
                    ...descriptor,
                    metas:
                        descriptor._kind === 'anime'
                            ? metas.map((meta) =>
                                  window.CineHubLib.classifyAnimeCatalogMeta(
                                      meta,
                                      descriptor.addonId ||
                                          descriptor.catalogId,
                                      descriptor.contentKind,
                                  ),
                              )
                            : metas,
                });
            } catch (error) {
                if (!alive()) return;
                onRow({
                    ...descriptor,
                    metas: [],
                    error: String(error?.message || error),
                });
            }
        }
    };
    await Promise.all(
        Array.from(
            { length: Math.min(MAX_INITIAL_CATALOG_REQUESTS, jobs.length) },
            worker,
        ),
    );
}

async function homePage(alive) {
    const nativeCompose = IS_ANDROID && IS_TAURI;
    if (!nativeCompose) {
        setView(
            `<div class="home-toolbar"><button id="home-customize" class="chip small" type="button">⚙ Personalizar Home</button></div><div id="home-customize-panel" class="home-customize-panel" hidden></div><div id="billboard"></div><div id="catalog-health" class="catalog-health" role="status" aria-live="polite" hidden></div><div id="rows">${skeleton()}${skeleton()}</div>`,
        );
    }

    let rows = [];
    let allHomeRows = [];
    let homePreferences = { rows: [] };
    let pending = 0;
    const rowsByKind = { movie: [], series: [], anime: [] };
    const stagedRowsByKind = new Map();
    const pendingByKind = new Map();
    const loadingKinds = new Set();
    const descriptorFailures = new Set();
    const descriptorAttemptFailures = new Set();
    const failedCatalogs = new Map();
    const timeoutKinds = new Set();
    let catalogDiscoveryComplete = false;
    const retryingKinds = new Set();
    let activeHomeRetryContext = null;
    const catalogHealth = nativeCompose ? null : $('#catalog-health');
    const kindLabels = { movie: 'Filmes', series: 'Séries', anime: 'Animes' };
    const stableCatalogRowId = (row) => {
        const source = [
            String(row.addonId || row.addon || 'addon').trim(),
            String(row.type || row._kind || '').trim(),
            String(row.catalogId || '').trim(),
            String(row.contentKind || '').trim(),
        ].join('|');
        let first = 0x811c9dc5;
        let second = 0x9e3779b9;
        for (let index = 0; index < source.length; index++) {
            const code = source.charCodeAt(index);
            first = Math.imul(first ^ code, 0x01000193);
            second = Math.imul(second ^ (code + index), 0x85ebca6b);
        }
        return (
            'catalog-' +
            (first >>> 0).toString(16).padStart(8, '0') +
            (second >>> 0).toString(16).padStart(8, '0')
        );
    };
    const isCatalogTimeout = (error) => {
        const details = [
            error?.name,
            error?.code,
            error?.message,
            String(error || ''),
        ].join(' ').toLowerCase();
        return /timeout|timed out|tempo limite|deadline exceeded/.test(details);
    };
    const homeLoadState = () => {
        const failedKinds = new Set([
            ...descriptorFailures,
            ...[...failedCatalogs.keys()].map((key) => key.split(':')[0]),
        ]);
        const pendingKinds = [...loadingKinds].sort();
        const failed = [...failedKinds].sort();
        const hasContent = Object.values(rowsByKind).some((kindRows) =>
            kindRows.some((row) => Array.isArray(row.metas) && row.metas.length > 0),
        );
        let status = 'ready';
        if (pendingKinds.length > 0) {
            status = hasContent || failed.length > 0 ? 'partial' : 'loading';
        } else if (failed.length > 0) {
            status = !hasContent && navigator.onLine === false
                ? 'offline'
                : !hasContent && timeoutKinds.size > 0
                  ? 'timeout'
                  : hasContent
                    ? 'partial'
                    : 'error';
        } else if (!hasContent) {
            status = 'empty';
        }
        const messages = {
            loading: 'Carregando catálogos…',
            partial: 'Alguns catálogos ainda estão carregando ou não responderam. O conteúdo disponível foi mantido.',
            offline: 'Sem conexão. Verifique a rede e tente novamente.',
            timeout: 'A consulta dos catálogos demorou mais que o esperado. Tente novamente.',
            error: 'Não foi possível carregar os catálogos. Tente novamente.',
            empty: 'Nenhum catálogo disponível nesta instalação.',
        };
        return {
            status,
            pendingKinds,
            failedKinds: failed,
            retryingKinds: [...retryingKinds].sort(),
            message: messages[status] || '',
        };
    };
    const clearTimeoutKindIfHealthy = (kind) => {
        if (
            !descriptorFailures.has(kind) &&
            ![...failedCatalogs.keys()].some((key) => key.startsWith(`${kind}:`))
        ) {
            timeoutKinds.delete(kind);
        }
    };
    const applyHomePreferences = (sourceRows) => {
        const preferences = new Map(
            homePreferences.rows.map((item) => [item.id, item]),
        );
        const catalogs = sourceRows.map((row, index) => {
            const id = stableCatalogRowId(row);
            const preference = preferences.get(id);
            return {
                ...row,
                id,
                originalOrder: index,
                hidden: preference?.hidden === true,
                title:
                    typeof preference?.title === 'string' &&
                    preference.title.trim()
                        ? preference.title.trim().slice(0, 100)
                        : row.title,
            };
        });
        return catalogs
            .filter((row) => !row.hidden)
            .sort((left, right) => {
                const leftPreference = preferences.get(left.id);
                const rightPreference = preferences.get(right.id);
                const leftOrder = Number.isInteger(leftPreference?.order)
                    ? leftPreference.order
                    : 10_000 + left.originalOrder;
                const rightOrder = Number.isInteger(rightPreference?.order)
                    ? rightPreference.order
                    : 10_000 + right.originalOrder;
                return (
                    leftOrder - rightOrder ||
                    left.originalOrder - right.originalOrder
                );
            });
    };
    const renderHomeCustomization = () => {
        const panel = $('#home-customize-panel');
        const savedRows = new Map(
            homePreferences.rows.map((item) => [item.id, item]),
        );
        const list = allHomeRows
            .map((row, index) => {
                const preference = savedRows.get(row.id);
                return {
                    id: row.id,
                    title: String(
                        preference?.title || row.title || 'Catálogo',
                    ).slice(0, 100),
                    hidden: preference?.hidden === true,
                    order: Number.isInteger(preference?.order)
                        ? preference.order
                        : 10_000 + index,
                };
            })
            .sort((left, right) => left.order - right.order)
            .map(({ id, title, hidden }) => ({ id, title, hidden }));
        panel.hidden = false;
        $('#rows').hidden = true;
        $('#home-customize').textContent = '← Voltar à Home';
        panel.replaceChildren();
        const heading = document.createElement('div');
        heading.className = 'home-customize-heading';
        heading.innerHTML =
            '<div><h2>Personalizar Home</h2><p>Reordene, oculte ou renomeie suas fileiras. Continuar assistindo permanece no topo.</p></div>';
        const listElement = document.createElement('ol');
        listElement.className = 'home-customize-list';
        const draw = () => {
            listElement.replaceChildren();
            list.forEach((item, index) => {
                const entry = document.createElement('li');
                entry.className = 'home-customize-item';
                entry.dataset.rowIndex = String(index);
                const input = document.createElement('input');
                input.type = 'text';
                input.maxLength = 100;
                input.value = item.title;
                input.setAttribute('aria-label', 'Nome da fileira');
                input.addEventListener('input', () => {
                    item.title = input.value.slice(0, 100);
                });
                const controls = document.createElement('div');
                controls.className = 'home-customize-controls';
                const button = (label, action, disabled = false) => {
                    const control = document.createElement('button');
                    control.type = 'button';
                    control.className = 'chip small';
                    control.textContent = label;
                    control.disabled = disabled;
                    control.addEventListener('click', action);
                    return control;
                };
                controls.append(
                    button(
                        '↑',
                        () => {
                            [list[index - 1], list[index]] = [
                                list[index],
                                list[index - 1],
                            ];
                            draw();
                        },
                        index === 0,
                    ),
                    button(
                        '↓',
                        () => {
                            [list[index + 1], list[index]] = [
                                list[index],
                                list[index + 1],
                            ];
                            draw();
                        },
                        index === list.length - 1,
                    ),
                    button(item.hidden ? 'Mostrar' : 'Ocultar', () => {
                        item.hidden = !item.hidden;
                        draw();
                    }),
                );
                entry.append(input, controls);
                listElement.append(entry);
            });
        };
        draw();
        const actions = document.createElement('div');
        actions.className = 'home-customize-actions';
        const cancel = document.createElement('button');
        cancel.type = 'button';
        cancel.className = 'chip';
        cancel.textContent = 'Cancelar';
        cancel.addEventListener('click', closeHomeCustomization);
        const save = document.createElement('button');
        save.type = 'button';
        save.className = 'chip primary';
        save.textContent = 'Salvar alterações';
        save.addEventListener('click', async () => {
            save.disabled = true;
            try {
                const visibleIds = new Set(list.map((item) => item.id));
                const retained = homePreferences.rows.filter(
                    (item) => !visibleIds.has(item.id),
                );
                const preferences = {
                    rows: [
                        ...list.map((item, order) => ({
                            id: item.id,
                            hidden: item.hidden,
                            title: item.title.trim() || null,
                            order,
                        })),
                        ...retained,
                    ].slice(0, 256),
                };
                await call('save_home_preferences', { preferences });
                homePreferences = preferences;
                closeHomeCustomization();
                renderAvailableRows();
                toast('Preferências da Home salvas.');
            } catch (error) {
                toast(
                    'Não foi possível salvar: ' +
                        String(error?.message || error).slice(0, 180),
                );
                save.disabled = false;
            }
        });
        actions.append(cancel, save);
        panel.append(heading, listElement, actions);
    };
    const closeHomeCustomization = () => {
        const panel = $('#home-customize-panel');
        if (panel) panel.hidden = true;
        const rowContainer = $('#rows');
        if (rowContainer) rowContainer.hidden = false;
        const button = $('#home-customize');
        if (button) button.textContent = '⚙ Personalizar Home';
    };
    $('#home-customize')?.addEventListener('click', () => {
        if ($('#home-customize-panel')?.hidden === false) {
            closeHomeCustomization();
        } else {
            renderHomeCustomization();
        }
    });
    try {
        const saved = await call('get_home_preferences');
        if (saved && Array.isArray(saved.rows)) homePreferences = saved;
    } catch {
        logEvent(
            'WARN',
            'preferências da Home indisponíveis; usando ordem padrão',
            {
                source: 'native_ui',
                component: 'home_preferences',
                phase: 'load',
                codeRef: 'web.app.home_preferences.load',
            },
        );
    }

    const refreshCatalogHealth = () => {
        if (!catalogHealth) return;
        const failedKinds = new Set([
            ...descriptorFailures,
            ...[...failedCatalogs.keys()].map((key) => key.split(':')[0]),
        ]);
        catalogHealth.replaceChildren();
        catalogHealth.hidden =
            !catalogDiscoveryComplete || failedKinds.size === 0;
        if (!failedKinds.size) return;
        const message = document.createElement('p');
        message.textContent =
            'Alguns catálogos não carregaram. Os demais continuam disponíveis.';
        catalogHealth.append(message);
        for (const kind of failedKinds) {
            const button = document.createElement('button');
            button.type = 'button';
            button.className = 'chip small';
            button.dataset.retryKind = kind;
            button.textContent = retryingKinds.has(kind)
                ? `Tentando ${kindLabels[kind]}…`
                : `Tentar ${kindLabels[kind]} novamente`;
            button.disabled = loadingKinds.size > 0 || retryingKinds.has(kind);
            catalogHealth.append(button);
        }
    };

    const updatePendingCount = () => {
        pending = [...pendingByKind.values()].reduce(
            (total, count) => total + count,
            0,
        );
    };

    const onCatalogRow = (row) => {
        if (!nativeCompose) {
            const target = rowsByKind[row._kind];
            if (target && row._index < target.length) target[row._index] = row;
            const failureKey = `${row._kind}:${row._index}`;
            if (row.error) {
                failedCatalogs.set(failureKey, true);
                if (isCatalogTimeout(row.error)) timeoutKinds.add(row._kind);
            } else {
                failedCatalogs.delete(failureKey);
                clearTimeoutKindIfHealthy(row._kind);
            }
            pending = Math.max(0, pending - 1);
            renderAvailableRows();
            return;
        }
        const kind = row._kind;
        const target = stagedRowsByKind.get(kind);
        if (!target || !Number.isInteger(row._index)) return;
        const failureKey = `${kind}:${row._index}`;
        const previous = target[row._index];
        if (row.error) {
            failedCatalogs.set(failureKey, true);
            if (isCatalogTimeout(row.error)) timeoutKinds.add(kind);
            target[row._index] =
                previous && Array.isArray(previous.metas) && previous.metas.length > 0
                    ? { ...previous, error: row.error, stale: true }
                    : row;
        } else {
            target[row._index] = row;
            failedCatalogs.delete(failureKey);
            clearTimeoutKindIfHealthy(kind);
        }

        const remaining = Math.max(0, (pendingByKind.get(kind) || 0) - 1);
        if (remaining === 0) {
            rowsByKind[kind] = target.filter(Boolean);
            stagedRowsByKind.delete(kind);
            pendingByKind.delete(kind);
            loadingKinds.delete(kind);
            if (![...failedCatalogs.keys()].some((key) => key.startsWith(`${kind}:`))) {
                descriptorFailures.delete(kind);
            }
            clearTimeoutKindIfHealthy(kind);
        } else {
            pendingByKind.set(kind, remaining);
        }
        updatePendingCount();
        renderAvailableRows();
    };

    const onCatalogStart = (jobs, requestedKinds) => {
        catalogDiscoveryComplete = true;
        if (!nativeCompose) {
            for (const kind of requestedKinds) {
                if (descriptorAttemptFailures.has(kind)) continue;
                descriptorFailures.delete(kind);
                const descriptors = jobs
                    .filter((row) => row._kind === kind)
                    .sort((left, right) => left._index - right._index);
                const previousRows = new Map(
                    rowsByKind[kind].map((row) => [stableCatalogRowId(row), row]),
                );
                rowsByKind[kind] = descriptors.map((descriptor) => {
                    const previous = previousRows.get(stableCatalogRowId(descriptor));
                    return previous
                        ? { ...descriptor, ...previous, _kind: kind, _index: descriptor._index }
                        : { ...descriptor, metas: [] };
                });
                const validFailureKeys = new Set(
                    descriptors.map((row) => `${kind}:${row._index}`),
                );
                for (const key of [...failedCatalogs.keys()]) {
                    if (
                        key.startsWith(`${kind}:`) &&
                        !validFailureKeys.has(key)
                    ) {
                        failedCatalogs.delete(key);
                    }
                }
                clearTimeoutKindIfHealthy(kind);
            }
            pending += jobs.length;
            renderAvailableRows();
            return;
        }
        for (const kind of requestedKinds) {
            const rows = jobs
                .filter((row) => row._kind === kind)
                .sort((left, right) => left._index - right._index);
            if (descriptorAttemptFailures.has(kind)) {
                stagedRowsByKind.delete(kind);
                pendingByKind.delete(kind);
                loadingKinds.delete(kind);
                continue;
            }
            const validFailureKeys = new Set(
                rows.map((row) => `${kind}:${row._index}`),
            );
            for (const key of [...failedCatalogs.keys()]) {
                if (
                    key.startsWith(`${kind}:`) &&
                    !validFailureKeys.has(key)
                ) {
                    failedCatalogs.delete(key);
                }
            }
            const previousRows = new Map(
                rowsByKind[kind].map((row) => [stableCatalogRowId(row), row]),
            );
            const staged = [];
            for (const descriptor of rows) {
                const previous = previousRows.get(stableCatalogRowId(descriptor));
                staged[descriptor._index] = previous
                    ? { ...descriptor, ...previous, _kind: kind, _index: descriptor._index }
                    : { ...descriptor, metas: [] };
            }
            if (rows.length === 0) {
                rowsByKind[kind] = [];
                stagedRowsByKind.delete(kind);
                pendingByKind.delete(kind);
                loadingKinds.delete(kind);
                descriptorFailures.delete(kind);
                for (const key of [...failedCatalogs.keys()]) {
                    if (key.startsWith(`${kind}:`)) failedCatalogs.delete(key);
                }
                clearTimeoutKindIfHealthy(kind);
            } else {
                stagedRowsByKind.set(kind, staged);
                pendingByKind.set(kind, rows.length);
            }
        }
        updatePendingCount();
        renderAvailableRows();
    };

    const onCatalogKindError = (kind, error) => {
        descriptorAttemptFailures.add(kind);
        descriptorFailures.add(kind);
        if (!nativeCompose) {
            logEvent(
                'WARN',
                `listar catálogos de ${kind} falhou: ${String(error?.message || error)}`,
            );
            refreshCatalogHealth();
            return;
        }
        if (isCatalogTimeout(error)) timeoutKinds.add(kind);
        pendingByKind.delete(kind);
        stagedRowsByKind.delete(kind);
        loadingKinds.delete(kind);
        logEvent(
            'WARN',
            `listar catálogos de ${kind} falhou: ${String(error?.message || error)}`,
        );
        updatePendingCount();
        refreshCatalogHealth();
        renderAvailableRows();
    };

    const startHomeCatalogLoad = async (
        requestedKinds,
        expectedSessionContext = null,
        alreadyLoading = false,
    ) => {
        const kinds = [...new Set(requestedKinds)].filter((kind) =>
            ['movie', 'series', 'anime'].includes(kind) &&
            (alreadyLoading || !loadingKinds.has(kind)),
        );
        if (kinds.length === 0) return;
        for (const kind of kinds) {
            loadingKinds.add(kind);
            descriptorAttemptFailures.delete(kind);
            stagedRowsByKind.delete(kind);
            pendingByKind.delete(kind);
        }
        activeHomeRetryContext = expectedSessionContext;
        if (nativeCompose) {
            updatePendingCount();
            renderAvailableRows();
        }
        const requestAlive = () =>
            alive() &&
            (!expectedSessionContext ||
                (isCurrentComposeEvent(expectedSessionContext) &&
                    window.CineHubNative.currentScreen === 'home'));
        try {
            await loadCatalogRows(
                kinds,
                requestAlive,
                onCatalogRow,
                onCatalogStart,
                onCatalogKindError,
            );
        } catch (error) {
            if (requestAlive()) {
                for (const kind of kinds) {
                    descriptorFailures.add(kind);
                    if (isCatalogTimeout(error)) timeoutKinds.add(kind);
                    loadingKinds.delete(kind);
                    pendingByKind.delete(kind);
                    stagedRowsByKind.delete(kind);
                }
            }
            logEvent(
                'WARN',
                'não foi possível carregar os catálogos da Home',
                { telemetryReported: error?.telemetryReported === true },
            );
        } finally {
            for (const kind of kinds) {
                stagedRowsByKind.delete(kind);
                pendingByKind.delete(kind);
                loadingKinds.delete(kind);
                descriptorAttemptFailures.delete(kind);
            }
            if (nativeCompose) updatePendingCount();
            if (!expectedSessionContext || isCurrentComposeEvent(expectedSessionContext)) {
                renderAvailableRows();
            }
            if (activeHomeRetryContext === expectedSessionContext) {
                activeHomeRetryContext = null;
            }
        }
    };

    const retryHomeCatalogKind = async (kind, expectedSessionContext = null) => {
        if (
            !['movie', 'series', 'anime'].includes(kind) ||
            !alive() ||
            loadingKinds.size > 0 ||
            (expectedSessionContext &&
                (!isCurrentComposeEvent(expectedSessionContext) ||
                    window.CineHubNative.currentScreen !== 'home'))
        ) {
            return;
        }
        retryingKinds.add(kind);
        refreshCatalogHealth();
        renderAvailableRows();
        try {
            await startHomeCatalogLoad([kind], expectedSessionContext);
        } finally {
            retryingKinds.delete(kind);
            refreshCatalogHealth();
            renderAvailableRows();
        }
    };
    window.CineHubNative.retryHomeCatalog = retryHomeCatalogKind;

    catalogHealth?.addEventListener('click', async (event) => {
        const button = event.target.closest('button[data-retry-kind]');
        const kind = button?.dataset.retryKind;
        if (!kind || retryingKinds.has(kind) || loadingKinds.size > 0) return;
        await retryHomeCatalogKind(kind);
    });

    let composeSessionOpening = false;
    let latestComposeHomePayload = null;
    const logComposeInit = (stage, fields = {}) => {
        const details = Object.entries(fields)
            .map(
                ([key, value]) =>
                    key +
                    '=' +
                    String(value)
                        .replace(/[\\s\\r\\n]/g, '_')
                        .slice(0, 80),
            )
            .join(' ');
        console.info(
            '[CineHubComposeInit] stage=' +
                stage +
                (details ? ' ' + details : ''),
        );
    };
    const openNativeHome = async (expectedSessionContext = null) => {
        const isAndroid = /Android/i.test(navigator.userAgent);
        if (
            expectedSessionContext &&
            (!isCurrentComposeEvent(expectedSessionContext) ||
                window.CineHubNative.currentScreen !== 'home')
        ) {
            return;
        }
        if (isAndroid) await traceComposeInit('frontend_open_home_entered');
        const isAlive = alive();
        const nativeBridge = window.CineHubNative;
        logComposeInit('web_open_native_home_entered', {
            android: isAndroid,
            alive: isAlive,
            bridgeAvailable: Boolean(nativeBridge),
            openSessionType: typeof nativeBridge?.openSession,
            updateSessionType: typeof nativeBridge?.updateSession,
            sessionPresent: Boolean(nativeBridge?.sessionId),
        });
        if (!isAndroid || !isAlive) {
            logComposeInit('web_open_native_home_skipped', {
                reason: !isAndroid ? 'not_android' : 'app_not_alive',
            });
            return;
        }
        const snapshot = {
            _diagnosticId: composeInitTraceId,
            customizationRows: allHomeRows.slice(0, 18).map((row, index) => {
                const preference = homePreferences.rows.find(
                    (item) => item.id === row.id,
                );
                return {
                    id: row.id,
                    title: String(
                        preference?.title || row.title || 'Catálogo',
                    ).slice(0, 100),
                    hidden: preference?.hidden === true,
                    order: Number.isInteger(preference?.order)
                        ? preference.order
                        : index,
                };
            }),
            homeLoadState: homeLoadState(),
            rows: rows.slice(0, 18).map((row) => ({
                id: row.id,
                title: String(row.title || 'Catálogo').slice(0, 100),
                metas: (row.metas || [])
                    .slice(0, 12)
                    .map((meta) => ({
                        id: String(meta.id || '').slice(0, 256),
                        type: String(meta.type || '').slice(0, 20),
                        catalogKind:
                            meta.catalogKind === 'anime' ||
                            row.contentKind === 'anime'
                                ? 'anime'
                                : '',
                        name: String(meta.name || '').slice(0, 120),
                        releaseInfo: String(meta.releaseInfo || '').slice(
                            0,
                            40,
                        ),
                        poster: isWebUrl(meta.poster)
                            ? String(meta.poster).slice(0, 2048)
                            : '',
                    }))
                    .filter(
                        (meta) =>
                            meta.id &&
                            meta.name &&
                            ['movie', 'series', 'anime'].includes(meta.type),
                    ),
            })),
            telemetryConsentRequired:
                window.CineHubTelemetry?.hasDecision() !== true,
        };
        const payload = JSON.stringify(snapshot);
        latestComposeHomePayload = payload;
        if (payload.length > 180_000) {
            logEvent(
                'WARN',
                'snapshot da Home Compose excedeu o limite permitido',
                {
                    source: 'native_ui',
                    component: 'compose_home',
                    phase: 'payload_validation',
                    codeRef: 'web.app.compose_home.payload_limit',
                },
            );
            showAndroidComposeUnavailable(
                'Os dados iniciais excederam o limite seguro da interface nativa. Reinicie o aplicativo para tentar novamente.',
            );
            return;
        }
        if (composeSessionOpening) {
            logComposeInit('web_open_native_home_skipped', {
                reason: 'session_opening',
            });
            return;
        }
        try {
            if (!nativeBridge?.sessionId) {
                if (typeof nativeBridge?.openSession !== 'function') {
                    throw new Error('native_open_session_unavailable');
                }
                composeSessionOpening = true;
                logComposeInit('web_open_session_requested', {
                    payloadChars: payload.length,
                });
                await traceComposeInit('frontend_open_session_requested');
                try {
                    await nativeBridge.openSession(payload);
                    await traceComposeInit('frontend_open_session_resolved');
                    logComposeInit('web_open_session_resolved', {
                        sessionPresent: Boolean(nativeBridge.sessionId),
                    });
                } finally {
                    composeSessionOpening = false;
                }
                if (
                    latestComposeHomePayload &&
                    latestComposeHomePayload !== payload
                ) {
                    logComposeInit('web_update_home_after_open_requested');
                    await nativeBridge.updateSession(
                        'home',
                        latestComposeHomePayload,
                        expectedSessionContext,
                    );
                }
            } else {
                logComposeInit('web_update_home_requested', {
                    payloadChars: payload.length,
                });
                await nativeBridge.updateSession('home', payload, expectedSessionContext);
                logComposeInit('web_update_home_resolved');
            }
            markAndroidComposeActive();
            logComposeInit('web_compose_home_activated');
        } catch (error) {
            await traceComposeInit('frontend_open_home_failed');
            logComposeInit('web_compose_home_failed', {
                errorName: error?.name || 'unknown',
                errorMessage:
                    error?.message === 'native_open_session_unavailable'
                        ? 'native_open_session_unavailable'
                        : 'rejected',
                bridgeAvailable: Boolean(nativeBridge),
                openSessionType: typeof nativeBridge?.openSession,
            });
            logEvent('WARN', 'interface nativa Compose não pôde ser iniciada', {
                source: 'native_ui',
                component: 'compose_home',
                phase: 'native_bridge_call',
                codeRef: 'web.app.compose_home.open',
                telemetryReported: error?.telemetryReported === true,
            });
            showAndroidComposeUnavailable(
                'Não foi possível iniciar a interface nativa. A interface Web foi bloqueada para evitar uma navegação inconsistente. Reinicie o aplicativo para tentar novamente.',
            );
        }
    };

    window.CineHubNative.refreshHomeSnapshot = async (expectedSessionContext = null) => {
        if (
            !nativeCompose ||
            !alive() ||
            window.CineHubNative.currentScreen !== 'home' ||
            (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext))
        ) {
            return;
        }
        await openNativeHome(expectedSessionContext);
    };

    const renderAvailableRows = () => {
        if (!alive()) return;
        const animeRows = rowsByKind.anime.filter(Boolean).map((row) => ({
            ...row,
            contentKind: 'anime',
        }));
        const cont = continueWatchingRow();
        allHomeRows = [
            ...rowsByKind.movie.filter(Boolean),
            ...rowsByKind.series.filter(Boolean),
            ...animeRows,
        ].map((row) => ({ ...row, id: stableCatalogRowId(row) }));
        const continueRow = cont
            ? { ...cont, id: 'continue-watching', protected: true }
            : null;
        rows = [
            ...(continueRow ? [continueRow] : []),
            ...applyHomePreferences(allHomeRows),
        ];
        window.CineHubNative.homeRows = allHomeRows;
        window.CineHubNative.homePreferences = homePreferences;
        if (!nativeCompose && (pending === 0 || rows.length > 0)) {
            renderRows(
                rows,
                pending === 0
                    ? 'Nenhum catálogo disponível. Instale addons na aba Addons.'
                    : 'Carregando os outros catálogos…',
            );
            renderBillboard(rows);
        }
        refreshCatalogHealth();
        if (
            nativeCompose &&
            (!window.CineHubNative.sessionId ||
                window.CineHubNative.currentScreen === 'home')
        ) {
            void openNativeHome(activeHomeRetryContext);
        }
    };

    const initialKinds = ['movie', 'series', 'anime'];
    initialKinds.forEach((kind) => loadingKinds.add(kind));
    if (/Android/i.test(navigator.userAgent)) void openNativeHome();

    await startHomeCatalogLoad(initialKinds, null, true);
}
// Destaque no topo da tela inicial: até 6 títulos com imagem, em rodízio (como o destaque do dxbi).
// Troca a cada 9 s; pausa com o mouse ou o foco dentro dele, e quando a aba está oculta.
const BILLBOARD_INTERVAL_MS = 9000;
let billboardTimer = null;

function renderBillboard(rows) {
    const box = $('#billboard');
    clearInterval(billboardTimer);
    if (!box) return;
    const seen = new Set();
    const items = rows
        .flatMap((r) => r.metas || [])
        .filter(
            (x) =>
                (isWebUrl(x.background) || isWebUrl(x.poster)) &&
                !seen.has(`${x.type}:${x.id}`) &&
                seen.add(`${x.type}:${x.id}`),
        )
        .slice(0, 6);
    if (!items.length) {
        // Não remova o contêiner: a Home pode receber catálogos progressivamente.
        box.className = '';
        box.innerHTML = '';
        return;
    }
    const slideHtml = (m, i) => {
        const bg = isWebUrl(m.background) ? m.background : m.poster;
        const logo = isWebUrl(m.logo) ? m.logo : '';
        const kindLabel = typeLabel(m.type) || 'Filme';
        const info = [m.releaseInfo, kindLabel].filter(Boolean).join(' · ');
        const certificationValue = [
            m.certification,
            m.contentRating,
            m.ageRating,
        ].find(
            (value) =>
                typeof value === 'string' &&
                /^[A-Za-z0-9][A-Za-z0-9 +./-]{0,15}$/.test(value.trim()),
        );
        const certification = certificationValue
            ? certificationValue.trim()
            : '';
        const ratingValue = m.imdbRating;
        const numericRating =
            ratingValue == null || String(ratingValue).trim() === ''
                ? Number.NaN
                : Number(ratingValue);
        const imdbRating =
            Number.isFinite(numericRating) &&
            numericRating >= 0 &&
            numericRating <= 10
                ? numericRating.toFixed(1)
                : '';
        const genres = (Array.isArray(m.genres) ? m.genres : [])
            .filter((genre) => typeof genre === 'string' && genre.trim())
            .slice(0, 3)
            .map((genre) => genre.trim().slice(0, 28));
        const animeContext =
            m.catalogKind === 'anime' || m.type === 'anime' ? '/anime' : '';
        const href = `#/detail/${esc(m.type)}/${encodeURIComponent(m.id)}${animeContext}`;
        return `
      <div class="billboard-slide${i === 0 ? ' is-active' : ''}" data-i="${i}" style="background-image: ${cssUrl(bg)}">
        <div class="billboard-info">
          ${logo ? `<img class="billboard-logo" src="${esc(logo)}" alt="" decoding="async">` : ''}
          <h2>${esc(m.name)}</h2>
          <p class="meta-line">${esc(info)}</p>
          <div class="billboard-facts" aria-label="Informações do título">
            ${certification ? `<span class="billboard-certification" aria-label="Classificação indicativa ${esc(certification)}">${esc(certification)}</span>` : ''}
            ${imdbRating ? `<span class="billboard-rating">IMDb ${esc(imdbRating)}</span>` : ''}
            ${genres.map((genre) => `<span class="billboard-genre">${esc(genre)}</span>`).join('')}
          </div>
          ${m.description ? `<p class="billboard-description">${esc(m.description)}</p>` : ''}
          <div class="actions">
            <a class="btn-link btn-light" href="${href}">▶ Assistir agora</a>
            <a class="btn-link btn-grey" href="${href}">ⓘ Mais informações</a>
          </div>
        </div>
      </div>`;
    };
    box.className = 'billboard';
    box.setAttribute('aria-roledescription', 'destaques');
    box.setAttribute('aria-label', 'Destaques');
    box.innerHTML = `
    ${items.map(slideHtml).join('')}
    <div class="billboard-dots" role="group" aria-label="Controles dos destaques">
      ${items.map((m, i) => `<button class="billboard-dot${i === 0 ? ' is-active' : ''}" type="button" data-i="${i}" aria-label="Mostrar destaque: ${esc(m.name)}" aria-current="${i === 0 ? 'true' : 'false'}"></button>`).join('')}
      <button class="billboard-toggle" type="button" aria-pressed="false" aria-label="Pausar rotação automática">Pausar</button>
    </div>`;

    const slides = [...box.querySelectorAll('.billboard-slide')];
    const dots = [...box.querySelectorAll('.billboard-dot')];
    let index = 0;
    const show = (i) => {
        index = (i + slides.length) % slides.length;
        slides.forEach((el, k) =>
            el.classList.toggle('is-active', k === index),
        );
        dots.forEach((el, k) => {
            el.classList.toggle('is-active', k === index);
            el.setAttribute('aria-current', k === index ? 'true' : 'false');
        });
    };
    const toggle = box.querySelector('.billboard-toggle');
    const reducedMotion =
        window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ===
        true;
    const rotationEnabled = slides.length > 1 && !reducedMotion;
    let manuallyPaused = false;
    if (toggle) {
        toggle.disabled = !rotationEnabled;
        if (!rotationEnabled) {
            toggle.textContent = reducedMotion
                ? 'Movimento reduzido'
                : 'Destaque único';
            toggle.setAttribute(
                'aria-label',
                reducedMotion
                    ? 'Rotação desativada pela preferência de movimento reduzido'
                    : 'Não há outros destaques',
            );
        }
    }
    box.onclick = (e) => {
        const dot = e.target.closest('.billboard-dot');
        if (dot) {
            show(Number(dot.dataset.i));
            return;
        }
        if (e.target.closest('.billboard-toggle') && rotationEnabled) {
            manuallyPaused = !manuallyPaused;
            toggle.setAttribute('aria-pressed', String(manuallyPaused));
            toggle.textContent = manuallyPaused ? 'Retomar' : 'Pausar';
            toggle.setAttribute(
                'aria-label',
                manuallyPaused
                    ? 'Retomar rotação automática'
                    : 'Pausar rotação automática',
            );
        }
    };
    // Respeita movimento reduzido e oferece controle explícito da rotação automática.
    if (!rotationEnabled) return;
    billboardTimer = setInterval(() => {
        if (!box.isConnected) {
            clearInterval(billboardTimer);
            return;
        }
        const paused =
            manuallyPaused ||
            document.hidden ||
            box.matches(':hover') ||
            box.contains(document.activeElement);
        const onHome =
            location.hash === '' ||
            location.hash === '#' ||
            location.hash === '#/';
        if (!paused && onHome) show(index + 1);
    }, BILLBOARD_INTERVAL_MS);
}

function catalogKindOf(item) {
    return window.CineHubLib.catalogKindOf(item);
}

function catalogPersonalRows(kind) {
    const rows = [];
    const resume = continueWatchingRow(kind);
    if (resume) rows.push(resume);
    const saved = getFavs().filter(
        (item) => item && catalogKindOf(item) === kind && item.id && item.name,
    );
    if (saved.length)
        rows.push({
            title: 'Minha lista',
            addon: 'Sua biblioteca',
            metas: saved,
        });
    return rows;
}

async function catalogPage(kind, title, alive) {
    const isAnime = kind === 'anime';
    const animeSeen = isAnime ? new Set() : null;
    setView(`<h1>${title}</h1>
    <form id="catalog-search-form" class="catalog-search" role="search">
      <input id="catalog-search-input" type="search" maxlength="200" placeholder="Pesquisar ${isAnime ? 'animes' : kind === 'movie' ? 'filmes' : 'séries'} neste catálogo…" autocomplete="off" aria-label="Pesquisar ${isAnime ? 'animes' : kind === 'movie' ? 'filmes' : 'séries'}" aria-controls="catalog-search-results">
      <button type="submit">Pesquisar</button>
    </form>
    <p id="catalog-search-status" class="muted small" role="status" aria-live="polite"></p>
    <div id="catalog-search-results" hidden></div>
    <div id="personal-rows"></div><div id="rows">${skeleton()}${skeleton()}</div>`);

    const catalogSearchForm = $('#catalog-search-form');
    const catalogSearchInput = $('#catalog-search-input');
    const catalogSearchResults = $('#catalog-search-results');
    const catalogSearchStatus = $('#catalog-search-status');
    let catalogSearchSeq = 0;
    const runCatalogSearch = async (raw) => {
        const q = normalizeSearchQuery(raw);
        const seq = ++catalogSearchSeq;
        if (!q) {
            catalogSearchResults.hidden = true;
            catalogSearchResults.removeAttribute('aria-busy');
            catalogSearchResults.innerHTML = '';
            catalogSearchStatus.textContent = '';
            $('#rows').hidden = false;
            $('#personal-rows')?.removeAttribute('hidden');
            return;
        }
        catalogSearchResults.hidden = false;
        catalogSearchResults.setAttribute('aria-busy', 'true');
        catalogSearchResults.innerHTML = skeleton(4);
        $('#rows').hidden = true;
        $('#personal-rows')?.setAttribute('hidden', '');
        catalogSearchStatus.textContent = 'Pesquisando neste catálogo…';
        try {
            // O backend restringe a consulta aos catálogos do tipo solicitado.
            const result = await call('search', { q, kind });
            if (!alive() || seq !== catalogSearchSeq) return;
            const rows = Array.isArray(result?.rows)
                ? result.rows.map((row) =>
                      isAnime
                          ? {
                                ...row,
                                contentKind: 'anime',
                                metas: (row.metas || []).map((meta) =>
                                    window.CineHubLib.classifyAnimeCatalogMeta(
                                        meta,
                                        row.addonId || row.catalogId,
                                        row.contentKind || 'anime',
                                    ),
                                ),
                            }
                          : row,
                  )
                : [];
            renderRows(
                rows,
                `Nenhum resultado encontrado em ${title.toLocaleLowerCase()}.`,
                {
                    pageable: false,
                    targetId: 'catalog-search-results',
                    contentKind: isAnime ? 'anime' : '',
                },
            );
            catalogSearchResults.removeAttribute('aria-busy');
            const total = rows.reduce(
                (count, row) =>
                    count + (Array.isArray(row.metas) ? row.metas.length : 0),
                0,
            );
            catalogSearchStatus.textContent = total
                ? `${total} resultado${total === 1 ? '' : 's'} neste catálogo`
                : 'Nenhum resultado neste catálogo';
        } catch (error) {
            if (!alive() || seq !== catalogSearchSeq) return;
            catalogSearchResults.removeAttribute('aria-busy');
            catalogSearchResults.innerHTML = `<p class="muted">Erro: ${esc(error.message || error)}</p>`;
            catalogSearchStatus.textContent = 'Erro na pesquisa deste catálogo';
        }
    };
    catalogSearchInput.addEventListener('compositionstart', () =>
        composingSearchInputs.add(catalogSearchInput),
    );
    catalogSearchInput.addEventListener('compositionend', () =>
        composingSearchInputs.delete(catalogSearchInput),
    );
    catalogSearchInput.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && catalogSearchInput.value) {
            event.preventDefault();
            catalogSearchInput.value = '';
            flushSearch(catalogSearchInput, runCatalogSearch);
        }
    });
    catalogSearchForm.onsubmit = (event) => {
        event.preventDefault();
        flushSearch(catalogSearchInput, runCatalogSearch);
    };

    // Todas as abas usam as mesmas fileiras locais; apenas o tipo de conteúdo muda.
    const personalRows = catalogPersonalRows(kind);
    if (personalRows.length) {
        renderRows(personalRows, '', {
            pageable: false,
            targetId: 'personal-rows',
            contentKind: isAnime ? 'anime' : '',
            dedupeState: animeSeen,
        });
    } else {
        $('#personal-rows')?.remove();
    }

    let remoteRows = [];
    const emptyMessage = isAnime
        ? "Nenhum catálogo de anime foi encontrado. Instale Animes' season ou outro addon de catálogos na aba Addons."
        : 'Nenhum catálogo disponível para este tipo.';
    $('#rows').setAttribute('aria-busy', 'true');
    try {
        await loadCatalogRows([kind], alive, (row) => {
            remoteRows.push(row);
            if (!alive()) return;
            renderRows(remoteRows, emptyMessage, {
                contentKind: isAnime ? 'anime' : '',
                dedupeState: isAnime ? new Set(animeSeen) : null,
            });
        });
        if (!alive()) return;
        if (!remoteRows.length)
            renderRows([], emptyMessage, {
                contentKind: isAnime ? 'anime' : '',
            });
    } catch (error) {
        if (!alive()) return;
        const message = String(error?.message || error);
        logEvent(
            'WARN',
            `catálogo de ${isAnime ? 'animes' : kind} indisponível: ${message}`,
            { telemetryReported: error?.telemetryReported === true },
        );
        renderRows(
            remoteRows,
            remoteRows.length
                ? ''
                : `Não foi possível carregar os catálogos. ${message}`,
            {
                contentKind: isAnime ? 'anime' : '',
            },
        );
    } finally {
        if (alive()) $('#rows')?.removeAttribute('aria-busy');
    }
}

// Pesquisa: só executa após confirmação explícita (Enter ou botão); ignora respostas antigas.
let searchSeq = 0;
let focusSearchAfterNavigation = false;

function searchPage(raw) {
    const q = normalizeSearchQuery(raw);
    topQ.value = q;
    setView(`
    <h1>Pesquisar</h1>
    <form id="sf" role="search"><input id="sq" type="search" maxlength="200" value="${esc(q)}" placeholder="Digite um título…" autocomplete="off" aria-label="Pesquisar título" aria-controls="rows"><button type="submit">Pesquisar</button></form>
    <p id="search-status" class="muted small" role="status" aria-live="polite"></p>
    <div id="rows"></div>`);
    const input = $('#sq');
    // Esc limpa a busca atual sem deixar uma requisição anterior reescrever os resultados.
    input.addEventListener('keydown', (event) => {
        if (event.key === 'Escape' && input.value) {
            event.preventDefault();
            input.value = '';
            setSearch('');
        }
    });
    $('#sf').onsubmit = (event) => {
        event.preventDefault();
        flushSearch(input, (value) => setSearch(value));
    };
    input.addEventListener('compositionstart', () =>
        composingSearchInputs.add(input),
    );
    input.addEventListener('compositionend', () =>
        composingSearchInputs.delete(input),
    );
    if (focusSearchAfterNavigation) {
        focusSearchAfterNavigation = false;
        input.focus();
        input.select();
    }
    runSearch(q);
}

// Atualiza a busca: na página de pesquisa troca só a URL e refaz a busca; em outras páginas, navega.
function setSearch(raw) {
    const q = normalizeSearchQuery(raw);
    if (IS_ANDROID && IS_TAURI) {
        if (!window.CineHubNative?.sessionId) {
            showAndroidComposeUnavailable(
                'A pesquisa nativa não está disponível nesta sessão. Reinicie o aplicativo para tentar novamente.',
            );
        }
        return;
    }
    if (sectionOf() !== 'search') {
        location.hash = '#/search?q=' + encodeURIComponent(q);
        return;
    }
    history.replaceState(null, '', '#/search?q=' + encodeURIComponent(q));
    const sq = $('#sq');
    if (sq && document.activeElement !== sq) sq.value = q;
    if (document.activeElement !== topQ) topQ.value = q;
    runSearch(q);
}

async function runSearch(raw) {
    const q = normalizeSearchQuery(raw);
    const seq = ++searchSeq;
    const stillHere = () => seq === searchSeq && sectionOf() === 'search';
    const box = $('#rows');
    if (!box) return;
    const status = $('#search-status');
    if (!q) {
        box.innerHTML = '<p class="muted">Digite um título para pesquisar.</p>';
        box.removeAttribute('aria-busy');
        if (status) status.textContent = '';
        return;
    }
    box.innerHTML = skeleton(4);
    box.setAttribute('aria-busy', 'true');
    if (status) status.textContent = 'Pesquisando…';
    try {
        const result = await call('search', { q });
        if (!stillHere()) return;
        const rows = Array.isArray(result?.rows)
            ? result.rows.map((row) => {
                  if (row?.type !== 'anime') return row;
                  return {
                      ...row,
                      contentKind: 'anime',
                      metas: (row.metas || []).map((meta) =>
                          window.CineHubLib.classifyAnimeCatalogMeta(
                              meta,
                              row.addonId || row.catalogId,
                          ),
                      ),
                  };
              })
            : [];
        renderRows(
            rows,
            'Nenhum resultado. Verifique se há addons de catálogo com busca instalados.',
            { pageable: false },
        );
        // Quantidade anunciada para quem usa leitor de tela (o texto também fica visível).
        const total = rows.reduce(
            (count, row) =>
                count + (Array.isArray(row.metas) ? row.metas.length : 0),
            0,
        );
        if (status)
            status.textContent = total
                ? `${total} resultado${total === 1 ? '' : 's'}`
                : 'Nenhum resultado';
    } catch (error) {
        if (!stillHere()) return;
        box.innerHTML = `<p class="muted">Erro: ${esc(error.message)}</p>`;
        if (status) status.textContent = 'Erro na pesquisa';
    } finally {
        if (stillHere()) box.removeAttribute('aria-busy');
    }
}

function libraryPage() {
    const favs = getFavs();
    setView(`<h1>Biblioteca</h1>
    <div class="dataactions">
      <button id="export-data" class="chip">Exportar dados</button>
      <button id="import-data" class="chip">Importar dados</button>
      <button id="export-diag" class="chip">Exportar diagnóstico</button>
      <input id="import-file" type="file" accept="application/json,.json" hidden>
    </div>
    <label class="prefrow small">Idioma das legendas
      <select id="sub-lang">
        <option value="pt"${subPref() === 'pt' ? ' selected' : ''}>Português</option>
        <option value="en"${subPref() === 'en' ? ' selected' : ''}>Inglês</option>
        <option value="off"${subPref() === 'off' ? ' selected' : ''}>Sem legenda</option>
      </select>
    </label>
    <label class="prefrow small">Pular abertura e créditos
      <select id="skip-pref">
        <option value="on"${skipPref() ? ' selected' : ''}>Ligado</option>
        <option value="off"${skipPref() ? '' : ' selected'}>Desligado</option>
      </select>
    </label>
    <p class="muted small">Os tempos vêm de bases comunitárias (TheIntroDB e AniSkip). Desligue se não quiser que o título seja consultado nelas.</p>
    <label class="prefrow small">Tema
      <select id="theme-pref">
        <option value="system"${themePref() === 'system' ? ' selected' : ''}>Automático (do aparelho)</option>
        <option value="dark"${themePref() === 'dark' ? ' selected' : ''}>Escuro</option>
        <option value="light"${themePref() === 'light' ? ' selected' : ''}>Claro</option>
      </select>
    </label>
    <p class="muted small">Biblioteca e progresso ficam neste aparelho. Exporte um arquivo para levá-los a outro.</p>${
        favs.length
            ? `<div class="grid">${favs
                  .map(
                      (f) =>
                          `<div class="favcell">${cardHtml(f)}<button class="chip small" data-remove="${esc(f.id)}">Remover</button></div>`,
                  )
                  .join('')}</div>`
            : '<p class="muted">Sua biblioteca está vazia. Abra um título e clique em “Adicionar à biblioteca”.</p>'
    }`);
    $('#export-data').onclick = exportData;
    $('#export-diag').onclick = exportDiagnostics;
    $('#sub-lang').onchange = (e) => store.set('subLang', e.target.value);
    $('#skip-pref').onchange = (e) => store.set('skipSegments', e.target.value);
    $('#theme-pref').onchange = (e) => {
        store.set('theme', e.target.value);
        applyTheme(e.target.value);
    };
    view.querySelectorAll('[data-remove]').forEach((b) => {
        b.onclick = async () => {
            const ok = await askConfirm(
                'Remover este título da biblioteca?',
                'Remover',
            );
            if (!ok) return;
            store.set(
                'favs',
                getFavs().filter((f) => f.id !== b.dataset.remove),
            );
            libraryPage();
        };
    });
    $('#import-data').onclick = () => $('#import-file').click();
    $('#import-file').onchange = (e) => {
        const file = e.target.files[0];
        e.target.value = '';
        importData(file);
    };
}

// Salva um texto. No desktop abre o "Salvar como"; no Android (sem diálogo) usa a pasta do app.
async function saveText({
    content,
    defaultName,
    filterName,
    ext,
    label,
    fallback,
}) {
    let path;
    if (!IS_ANDROID) {
        try {
            path = await invoke('plugin:dialog|save', {
                options: {
                    defaultPath: defaultName,
                    filters: [{ name: filterName, extensions: [ext] }],
                },
            });
        } catch {
            path = undefined; // diálogo indisponível: usa o salvamento interno abaixo
        }
        if (path === null) {
            toast('Exportação cancelada.');
            return;
        }
        if (path) {
            await call('write_export', { path, content });
            toast(`${label} salvo em: ${path}`);
            return;
        }
    }
    const saved = await fallback();
    toast(`${label} salvo em: ${saved}`);
}

// Exporta biblioteca e progresso (backup .json). O backend grava o arquivo e informa o caminho.
// (Download por blob não funciona no WebView do Android.)
async function exportData() {
    const payload = createBackupData(getFavs(), store.get('progress', {}));
    const content = JSON.stringify(payload, null, 2);
    try {
        await saveText({
            content,
            defaultName: `cinehub-dados-${payload.exportedAt.slice(0, 10)}.json`,
            filterName: 'Backup do CineHub',
            ext: 'json',
            label: 'Backup',
            fallback: () => call('save_export', { content }),
        });
    } catch (err) {
        toast(`Não consegui exportar: ${err.message}`);
    }
}

// Exporta o diagnóstico (registro local, já redigido) como .txt para enviar a quem for ajudar.
async function exportDiagnostics() {
    try {
        const content = await call('diagnostics_text');
        await saveText({
            content,
            defaultName: `cinehub-diagnostico-${new Date().toISOString().slice(0, 10)}.txt`,
            filterName: 'Diagnóstico do CineHub',
            ext: 'txt',
            label: 'Diagnóstico',
            fallback: () => call('save_diagnostics'),
        });
        return true;
    } catch (err) {
        toast(`Não consegui exportar o diagnóstico: ${err.message}`);
        return false;
    }
}

// Tema: automático segue o aparelho; claro e escuro são escolhas fixas (guardadas neste aparelho).
function themePref() {
    const v = store.get('theme', 'dark');
    return v === 'light' || v === 'dark' ? v : 'system';
}
function applyTheme(pref) {
    const root = document.documentElement;
    if (pref === 'light' || pref === 'dark') root.dataset.theme = pref;
    else delete root.dataset.theme;
}
applyTheme(themePref());

// Idioma das legendas (preferência guardada neste aparelho).
const SUB_LANGS = {
    pt: /^(por|pt|portugu[eê]s)/i,
    en: /^(eng|en|english)/i,
    off: null,
};
function subPref() {
    const v = store.get('subLang', 'pt');
    return Object.prototype.hasOwnProperty.call(SUB_LANGS, v) ? v : 'pt';
}

function nativeTrackLanguage(track) {
    return (
        window.CineHubLib.normalizeTrackLanguage(track?.language) ||
        window.CineHubLib.normalizeTrackLanguage(track?.title)
    );
}

function nativeTrackForLanguage(tracks, language) {
    const preferred = window.CineHubLib.normalizeTrackLanguage(language);
    return (
        (Array.isArray(tracks) ? tracks : []).find(
            (track) => preferred && nativeTrackLanguage(track) === preferred,
        ) || null
    );
}

const MAX_IMPORT_BYTES = 2 * 1024 * 1024;
const MAX_FAVS = 500;

// Importa um backup: junta favoritos sem repetir e, no progresso, fica o registro mais recente.
async function importData(file) {
    if (!file) return;
    if (file.size > MAX_IMPORT_BYTES) {
        toast('Arquivo grande demais para importar.');
        return;
    }
    try {
        const data = JSON.parse(await file.text());
        const merged = mergeBackupData(
            getFavs(),
            store.get('progress', {}),
            data,
            MAX_FAVS,
            MAX_PROGRESS,
        );
        if (!store.setMany({ favs: merged.favs, progress: merged.progress })) {
            throw new Error(
                'não foi possível salvar os dados; verifique o espaço disponível no aparelho',
            );
        }

        toast('Dados importados.');
        libraryPage();
    } catch (err) {
        toast(`Não consegui importar: ${err.message}`);
    }
}

// Animes' season: catálogo estático de temporadas, sem busca, metadados ou streams próprios.
const ANIMES_SEASON_MANIFEST_URL =
    'https://victorgveloso.github.io/animes-season-addon/manifest.json';

const COMMUNITY_ADDONS = [
    {
        id: 'animes-season-addon',
        name: "Animes' season",
        version: '1.20.1',
        description:
            'Catálogo de temporadas atuais de anime e arquivo por ano. Não fornece busca, metadados independentes nem streams.',
        url: ANIMES_SEASON_MANIFEST_URL,
        logo: '',
        categories: ['anime', 'catalog'],
        tags: ['Anime', 'AniList', 'Temporadas', 'Catálogo'],
    },
    {
        id: 'community.anime.kitsu',
        name: 'Anime Kitsu',
        version: '0.0.10',
        description:
            'Catálogos de animes populares, em exibição e mais bem avaliados, com metadados do Kitsu.',
        url: 'https://anime-kitsu.strem.fun/manifest.json',
        logo: '',
        categories: ['anime', 'catalog'],
        tags: ['Anime', 'Catálogos', 'Metadados'],
    },
    {
        id: 'com.stremio.torrentio.catalog.addon',
        name: 'Torrent Catalogs',
        version: '1.0.2',
        description:
            'Catálogos de filmes, séries e animes organizados por torrents populares. Para catálogos de anime, requer o Anime Kitsu.',
        url: 'https://torrent-catalogs.strem.fun/manifest.json',
        logo: 'https://i.ibb.co/w4BnkC9/GwxAcDV.png',
        categories: ['catalog', 'anime'],
        tags: ['Filmes', 'Séries', 'Anime', 'Catálogos'],
    },
    {
        id: 'com.stremio.torrentio.addon',
        name: 'Torrentio',
        version: '0.0.15',
        description:
            'Addon comunitário de fontes de vídeo. A disponibilidade depende dos provedores e das configurações do serviço.',
        url: 'https://torrentio.strem.fun/manifest.json',
        logo: 'https://torrentio.strem.fun/images/logo_v1.png',
        categories: ['streams'],
        tags: ['Filmes', 'Séries', 'Anime', 'Streams'],
    },
    {
        id: 'stremio.addons.mediafusion|elfhosted',
        name: 'MediaFusion | ElfHosted',
        version: '6.2.0',
        description:
            'Addon versátil com fontes P2P, provedores debrid, catálogos e suporte a vários idiomas. Pode ser usado sem configurar uma conta premium em modos compatíveis.',
        url: 'https://mediafusion.elfhosted.com/manifest.json',
        logo: 'https://raw.githubusercontent.com/mhdzumair/MediaFusion/main/resources/images/mediafusion_logo.png',
        categories: ['streams'],
        tags: ['Filmes', 'Séries', 'Anime', 'Live TV', 'Debrid', 'P2P'],
    },
    {
        id: 'comet.elfhosted.com',
        name: 'Comet | ElfHosted',
        version: '2.0.0',
        description:
            'Busca fontes de filmes, séries e anime. A instância pública do ElfHosted entrega streams via debrid; requer configurar um provedor e sua chave.',
        url: 'https://comet.elfhosted.com/manifest.json',
        logo: 'https://raw.githubusercontent.com/g0ldyy/comet/refs/heads/main/comet/assets/icon.png',
        categories: ['streams'],
        tags: ['Filmes', 'Séries', 'Anime', 'Debrid', 'Torrents'],
    },
    {
        id: 'jackettio.elfhosted.com',
        name: 'Jackettio | ElfHosted',
        version: '1.7.0',
        description:
            'Pesquisa em indexadores configurados no Jackett e resolve resultados por serviços debrid. Requer configuração de Jackett e provedor compatível.',
        url: 'https://jackettio.elfhosted.com/manifest.json',
        logo: 'https://docs.elfhosted.com/images/logo.png',
        categories: ['streams'],
        tags: ['Filmes', 'Séries', 'Jackett', 'Debrid', 'Torrents'],
    },
    {
        id: 'pw.ers.netflix-catalog',
        name: 'Streaming Catalogs',
        version: '1.1.1',
        description:
            'Catálogos de tendências de Netflix, HBO Max, Disney+, Prime Video e Apple TV+. A seleção de serviços pode ser configurada no addon.',
        url: 'https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/manifest.json',
        logo: 'https://play-lh.googleusercontent.com/TBRwjS_qfJCSj1m7zZB93FnpJM5fSpMA_wUlFDLxWAb45T9RmwBvQd5cWR5viJJOhkI',
        categories: ['catalog'],
        tags: ['Filmes', 'Séries', 'Catálogos', 'Streaming'],
    },
    {
        id: 'brazilian-addon',
        name: 'Mico-Leão Dublado 🇧🇷',
        version: '1.0.0',
        description:
            'Catálogo de filmes dublados em português, com gêneros e busca. Desenvolvido para conteúdo brasileiro.',
        url: 'https://27a5b2bfe3c0-stremio-brazilian-addon.baby-beamup.club/manifest.json',
        logo: 'https://i.ibb.co/YyPbHVT/icon.png',
        categories: ['catalog'],
        tags: ['Brasil', 'Português', 'Filmes', 'Dublado'],
    },
    {
        id: 'tmdb-addon',
        name: 'The Movie Database Addon',
        version: '3.1.7',
        description:
            'Metadados e catálogos de filmes e séries com busca, tendências, lançamentos, filtros por gênero, ano e idioma. Integrações extras são opcionais.',
        url: 'https://94c8cb9f702d-tmdb-addon.baby-beamup.club/manifest.json',
        logo: 'https://94c8cb9f702d-tmdb-addon.baby-beamup.club/logo.png',
        categories: ['catalog'],
        tags: ['Filmes', 'Séries', 'Metadados', 'TMDB', 'Português'],
    },
];

async function addonsPage() {
    setView(`
    <div class="addons-heading"><div><h1>Addons</h1><p class="muted small">Amplie os catálogos e recursos do CineHub.</p></div></div>
    <div class="addon-tabs" role="tablist" aria-label="Seções de addons">
      <button type="button" id="community-tab" class="chip on" data-addon-tab="community" role="tab" aria-controls="community-panel" aria-selected="true" tabindex="0">Comunidade</button>
      <button type="button" id="installed-tab" class="chip" data-addon-tab="installed" role="tab" aria-controls="installed-panel" aria-selected="false" tabindex="-1">Instalados</button>
    </div>
    <section id="community-panel" class="addon-panel" role="tabpanel" aria-labelledby="community-tab" tabindex="0">
      <div class="community-status-bar"><p class="muted small">Catálogo selecionado e mantido pelo CineHub. São addons independentes de terceiros; confira a descrição e instale apenas serviços em que confia.</p><button id="check-community" type="button" class="chip small">Verificar disponibilidade</button></div>
      <div class="community-tools">
        <input id="community-search" type="search" placeholder="Buscar addons…" aria-label="Buscar addons da comunidade" autocomplete="off">
        <div class="community-filters" role="group" aria-label="Filtrar addons">
          <button type="button" class="chip small on" data-addon-filter="all" aria-pressed="true">Todos</button>
          <button type="button" class="chip small" data-addon-filter="catalog" aria-pressed="false">Catálogos</button>
          <button type="button" class="chip small" data-addon-filter="anime" aria-pressed="false">Anime</button>
          <button type="button" class="chip small" data-addon-filter="streams" aria-pressed="false">Streams</button>
        </div>
      </div>
      <div id="community-list" class="community-grid"><p class="muted">Carregando catálogo…</p></div>
    </section>
    <section id="installed-panel" class="addon-panel" role="tabpanel" aria-labelledby="installed-tab" tabindex="0" hidden>
      <div id="al" class="loading">Carregando addons instalados…</div>
    </section>
    <details class="addon-manual"><summary>Instalar addon por endereço</summary>
      <div class="muted small addon-install-guide">
        <p>Use esta opção quando recebeu o endereço de um addon confiável:</p>
        <ol><li>Copie o endereço completo do <code>manifest.json</code> ou o link <code>stremio://</code>.</li><li>Cole no campo abaixo e selecione <strong>Instalar</strong>.</li><li>O addon ficará disponível na seção <strong>Instalados</strong>. Você pode removê-lo a qualquer momento.</li></ol>
        <p>O CineHub não controla serviços de terceiros. Confira a origem e as permissões do addon antes de instalar.</p>
      </div>
      <form id="af" class="addform">
        <input id="au" type="url" placeholder="https://exemplo.com/manifest.json ou stremio://…" aria-label="Endereço do addon" autocomplete="url">
        <button type="submit">Instalar</button>
      </form>
    </details>
    <form id="tf" class="torrentform">
      <input id="tm" placeholder="Cole um magnet: ou use um arquivo .torrent" aria-label="Link magnet do torrent">
      <label class="torrentfile"><span>Selecionar .torrent</span><input id="torrent-file" type="file" accept=".torrent" hidden></label>
      <button type="submit" class="chip">Abrir torrent</button>
    </form>
    <p class="muted small">Addons compatíveis com o protocolo do Stremio. Instale apenas fontes que você tem autorização para acessar.</p>`);

    const communityPanel = $('#community-panel'),
        installedPanel = $('#installed-panel');
    const communityList = $('#community-list'),
        installedList = $('#al');
    let activeFilter = 'all',
        installed = [];
    const addonHealth = new Map();
    const COMMUNITY_CHECK_TTL = 15 * 60 * 1000;
    let communityLastCheckedAt = 0;
    let communityCheckPromise = null;
    const installedFor = (addon) =>
        installed.some(
            (entry) =>
                entry.manifest?.id === addon.id ||
                entry.transportUrl === addon.url,
        );

    const renderCommunity = () => {
        const query = ($('#community-search')?.value || '')
            .trim()
            .toLocaleLowerCase();
        const matches = COMMUNITY_ADDONS.filter((addon) => {
            const categoryMatch =
                activeFilter === 'all' ||
                addon.categories.includes(activeFilter);
            const content = [addon.name, addon.description, ...addon.tags]
                .join(' ')
                .toLocaleLowerCase();
            return categoryMatch && (!query || content.includes(query));
        });
        communityList.innerHTML = matches.length
            ? matches
                  .map((addon) => {
                      const done = installedFor(addon),
                          initial = esc(addon.name.slice(0, 1).toUpperCase());
                      return `<article class="community-addon">
        <div class="community-addon-head">
          ${isWebUrl(addon.logo) ? `<img src="${esc(addon.logo)}" alt="" loading="lazy">` : `<span class="logo-fallback" aria-hidden="true">${initial}</span>`}
          <div><h3>${esc(addon.name)}</h3><span class="muted small">v${esc(addon.version)}</span></div>
        </div>
        <p>${esc(addon.description)}</p>
        <p class="addon-health muted small" data-community-status="${esc(addon.id)}" data-state="${esc(addonHealth.get(addon.id)?.state || 'unknown')}" role="status">${esc(addonHealth.get(addon.id)?.label || 'Não verificado')}</p>
        <div class="community-tags">${addon.tags.map((tag) => `<span>${esc(tag)}</span>`).join('')}</div>
        <button type="button" class="community-install${done ? ' installed' : ''}" data-community-install="${esc(addon.id)}" ${done ? 'disabled' : ''}>${done ? '✓ Instalado' : '＋ Instalar'}</button>
      </article>`;
                  })
                  .join('')
            : '<p class="muted">Nenhum addon encontrado com esses filtros.</p>';
    };

    const renderInstalled = () => {
        installedList.className = '';
        installedList.innerHTML = installed.length
            ? installed.map(addonHtml).join('')
            : '<p class="muted">Nenhum addon instalado.</p>';
        installedList.querySelectorAll('button[data-url]').forEach((button) => {
            button.onclick = async () => {
                const ok = await askConfirm(
                    'Remover este addon? Os catálogos e fontes dele deixam de aparecer.',
                    'Remover',
                );
                if (!ok) return;
                try {
                    await call('remove_addon', { url: button.dataset.url });
                    await refreshInstalled();
                    toast('Addon removido.');
                } catch (err) {
                    toast(err.message);
                }
            };
        });
    };

    const refreshInstalled = async () => {
        installed = await call('list_addons');
        renderInstalled();
        renderCommunity();
    };
    const addonTabs = [...document.querySelectorAll('[data-addon-tab]')];
    const selectTab = (tab, moveFocus = false) => {
        communityPanel.hidden = tab !== 'community';
        installedPanel.hidden = tab !== 'installed';
        addonTabs.forEach((button) => {
            const selected = button.dataset.addonTab === tab;
            button.classList.toggle('on', selected);
            button.setAttribute('aria-selected', String(selected));
            button.tabIndex = selected ? 0 : -1;
            if (selected && moveFocus) button.focus({ preventScroll: true });
        });
        if (tab === 'community') checkCommunityAddons(false);
    };
    addonTabs.forEach((button) => {
        button.onclick = () => selectTab(button.dataset.addonTab);
        button.onfocus = () => selectTab(button.dataset.addonTab);
        button.onkeydown = (event) => {
            const index = addonTabs.indexOf(button);
            let next = null;
            if (event.key === 'ArrowRight' || event.key === 'ArrowDown')
                next = (index + 1) % addonTabs.length;
            else if (event.key === 'ArrowLeft' || event.key === 'ArrowUp')
                next = (index - 1 + addonTabs.length) % addonTabs.length;
            else if (event.key === 'Home') next = 0;
            else if (event.key === 'End') next = addonTabs.length - 1;
            if (next === null) return;
            event.preventDefault();
            selectTab(addonTabs[next].dataset.addonTab, true);
        };
    });
    document.querySelectorAll('[data-addon-filter]').forEach((button) => {
        button.onclick = () => {
            activeFilter = button.dataset.addonFilter;
            document
                .querySelectorAll('[data-addon-filter]')
                .forEach((filter) => {
                    const selected = filter === button;
                    filter.classList.toggle('on', selected);
                    filter.setAttribute('aria-pressed', String(selected));
                });
            renderCommunity();
        };
    });
    async function checkCommunityAddons(force = false) {
        if (communityCheckPromise) return communityCheckPromise;
        if (
            !force &&
            communityLastCheckedAt &&
            Date.now() - communityLastCheckedAt < COMMUNITY_CHECK_TTL
        )
            return;
        const checkButton = $('#check-community');
        if (checkButton) {
            checkButton.disabled = true;
            checkButton.textContent = 'Verificando…';
        }
        const queue = [...COMMUNITY_ADDONS];
        let cursor = 0;
        const worker = async () => {
            while (cursor < queue.length) {
                const addon = queue[cursor++];
                addonHealth.set(addon.id, {
                    state: 'checking',
                    label: 'Verificando disponibilidade…',
                });
                const status = communityList.querySelector(
                    `[data-community-status="${CSS.escape(addon.id)}"]`,
                );
                if (status) {
                    status.textContent = 'Verificando disponibilidade…';
                    status.dataset.state = 'checking';
                }
                try {
                    const result = await call('check_addon_manifest', {
                        url: addon.url,
                        expectedId: addon.id,
                        expectedVersion: addon.version,
                    });
                    const label = result.versionMatches
                        ? `Disponível · v${result.version}`
                        : `Disponível · versão publicada v${result.version} (catálogo v${addon.version})`;
                    addonHealth.set(addon.id, {
                        state: result.versionMatches ? 'ok' : 'version-differs',
                        label,
                    });
                } catch (error) {
                    const label = `Indisponível · ${String(error.message || error).slice(0, 140)}`;
                    addonHealth.set(addon.id, { state: 'error', label });
                }
                const current = communityList.querySelector(
                    `[data-community-status="${CSS.escape(addon.id)}"]`,
                );
                if (current) {
                    current.textContent = addonHealth.get(addon.id).label;
                    current.dataset.state = addonHealth.get(addon.id).state;
                }
            }
        };
        communityCheckPromise = (async () => {
            try {
                await Promise.all(
                    Array.from({ length: Math.min(3, queue.length) }, worker),
                );
                communityLastCheckedAt = Date.now();
                toast('Verificação dos addons concluída.');
            } finally {
                communityCheckPromise = null;
                if (checkButton) {
                    checkButton.disabled = false;
                    checkButton.textContent = 'Verificar novamente';
                }
            }
        })();
        return communityCheckPromise;
    }

    $('#community-search').addEventListener('input', renderCommunity);
    $('#check-community').onclick = () => checkCommunityAddons(true);
    communityList.addEventListener('click', async (event) => {
        const button = event.target.closest('[data-community-install]');
        if (!button || button.disabled) return;
        const addon = COMMUNITY_ADDONS.find(
            (entry) => entry.id === button.dataset.communityInstall,
        );
        if (!addon) return;
        button.disabled = true;
        button.textContent = 'Instalando…';
        try {
            const result = await call('install_addon', { url: addon.url });
            toast(`Addon instalado: ${result.name}`);
            await refreshInstalled();
        } catch (err) {
            logEvent(
                'WARN',
                `instalar addon da comunidade falhou: ${err.message}`,
                { telemetryReported: err?.telemetryReported === true },
            );
            toast(err.message || String(err));
            button.disabled = false;
            button.textContent = '＋ Instalar';
        }
    });

    $('#af').onsubmit = async (event) => {
        event.preventDefault();
        try {
            const result = await call('install_addon', { url: $('#au').value });
            toast(`Addon instalado: ${result.name}`);
            $('#au').value = '';
            await refreshInstalled();
            selectTab('installed');
        } catch (err) {
            const category = classifyAddonFailure(err);
            logEvent('WARN', 'instalação manual de addon falhou', {
                source: 'addon_install',
                component: 'addon_manager',
                phase: 'manifest_install',
                codeRef: 'web.app.addon_install',
                errorCategory: category,
                telemetryReported: err?.telemetryReported === true,
            });
            toast(addonFailureMessage(err));
        }
    };

    $('#tf').onsubmit = async (event) => {
        event.preventDefault();
        const input = $('#torrent-file'),
            magnet = $('#tm').value.trim();
        try {
            if (input.files && input.files.length) {
                const file = input.files[0];
                if (file.size > 8 * 1024 * 1024) {
                    toast('Arquivo .torrent maior que 8 MiB.');
                    return;
                }
                const bytes = new Uint8Array(await file.arrayBuffer());
                const result = await withBusy(
                    TORRENT_BUSY,
                    call('torrent_open', {
                        magnet: null,
                        torrentBytes: Array.from(bytes),
                        fileIndex: null,
                    }),
                );
                await playOpenedTorrent(result, file.name);
                return;
            }
            if (!magnet) {
                toast('Cole um magnet ou selecione um .torrent.');
                return;
            }
            const result = await withBusy(
                TORRENT_BUSY,
                call('torrent_open', {
                    magnet,
                    torrentBytes: null,
                    fileIndex: null,
                }),
            );
            await playOpenedTorrent(result, 'Torrent');
        } catch (err) {
            toast(err.message || String(err));
        }
    };

    selectTab('community');
    await refreshInstalled();
}
async function detailPage(kind, id, alive, contentKind = '') {
    setView(`<div class="hero skel-hero" aria-hidden="true"></div>`);
    const { meta: fetchedMeta } = await call('meta', { kind, id });
    if (!alive()) return;
    if (!fetchedMeta) {
        setView(
            '<p class="muted">Não encontrei informações deste título. Verifique se há um addon de metadados instalado.</p>',
        );
        return;
    }

    const meta =
        contentKind === 'anime'
            ? {
                  ...fetchedMeta,
                  catalogKind: 'anime',
                  catalogProvider: 'anime-route',
              }
            : fetchedMeta;
    const composeSession =
        IS_ANDROID && IS_TAURI && Boolean(window.CineHubNative?.sessionId);
    if (composeSession) {
        window.CineHubNative.activeDetailMeta = meta;
        const payload = {
            id: String(meta.id || id).slice(0, 256),
            kind: String(meta.type || kind).slice(0, 20),
            contentKind: contentKind === 'anime' ? 'anime' : '',
            name: String(meta.name || '').slice(0, 160),
            description: String(meta.description || '').slice(0, 1600),
            releaseInfo: String(meta.releaseInfo || '').slice(0, 80),
            imdbRating: String(meta.imdbRating || '').slice(0, 24),
            genres: (Array.isArray(meta.genres) ? meta.genres : [])
                .slice(0, 12)
                .map((value) => String(value).slice(0, 48)),
            videos: (Array.isArray(meta.videos) ? meta.videos : [])
                .slice(0, 120)
                .filter((video) => video && video.id)
                .map((video) => ({
                    id: String(video.id).slice(0, 256),
                    title: String(video.title || video.name || '').slice(
                        0,
                        160,
                    ),
                    season: Number.isInteger(Number(video.season))
                        ? Number(video.season)
                        : 0,
                    episode: Number.isInteger(Number(video.episode))
                        ? Number(video.episode)
                        : 0,
                })),
        };
        await window.CineHubNative.updateSession('details', payload);
        return;
    }
    let nativeDetailResult = null;
    if (/Android/i.test(navigator.userAgent)) {
        const payload = JSON.stringify({
            id: String(meta.id || id).slice(0, 256),
            kind: String(meta.type || kind).slice(0, 20),
            contentKind: contentKind === 'anime' ? 'anime' : '',
            name: String(meta.name || '').slice(0, 160),
            description: String(meta.description || '').slice(0, 1600),
            releaseInfo: String(meta.releaseInfo || '').slice(0, 80),
            imdbRating: String(meta.imdbRating || '').slice(0, 24),
            genres: (Array.isArray(meta.genres) ? meta.genres : [])
                .slice(0, 12)
                .map((value) => String(value).slice(0, 48)),
            videos: (Array.isArray(meta.videos) ? meta.videos : [])
                .slice(0, 120)
                .filter((video) => video && video.id)
                .map((video) => ({
                    id: String(video.id).slice(0, 256),
                    title: String(video.title || video.name || '').slice(
                        0,
                        160,
                    ),
                    season: Number.isInteger(Number(video.season))
                        ? Number(video.season)
                        : 0,
                    episode: Number.isInteger(Number(video.episode))
                        ? Number(video.episode)
                        : 0,
                })),
        });
        if (payload.length <= 180_000) {
            try {
                nativeDetailResult = await call(
                    'plugin:exoplayer|open_compose_detail',
                    { payload },
                );
            } catch {
                logEvent('WARN', 'prévia nativa de detalhes indisponível', {
                    source: 'native_ui',
                    component: 'compose_detail',
                    phase: 'native_bridge_call',
                    codeRef: 'web.app.compose_detail',
                });
            }
        }
        if (!alive()) return;
    }
    document.title = `${meta.name || 'Título'} · CineHub`;
    const bg = isWebUrl(meta.background) ? meta.background : '';
    const info = [meta.releaseInfo, (meta.genres || []).join(', ')]
        .filter(Boolean)
        .join(' · ');
    const rating = meta.imdbRating
        ? `<span class="rating" title="Nota IMDb">IMDb ${esc(meta.imdbRating)}</span>`
        : '';
    setView(`
    <div class="hero" style="${esc(heroStyle(bg))}">
      <div class="hero-info">
        <h1>${esc(meta.name)}</h1>
        <p class="muted">${rating}${esc(info)}</p>
        <p>${esc(meta.description || '')}</p>
        <div class="actions"><button id="fav"></button></div>
      </div>
    </div>
    <div id="body"></div>`);

    const favBtn = $('#fav');
    const paintFav = () =>
        (favBtn.textContent = isFav(meta.id)
            ? '★ Na biblioteca'
            : '☆ Adicionar à biblioteca');
    paintFav();
    favBtn.onclick = () => {
        toggleFav({ ...meta, type: meta.type || kind });
        paintFav();
    };

    // Filmes: as fontes ficam num painel ao lado da imagem, em telas largas (como no dxbi).
    if (isSeriesLike(meta.type || kind)) {
        renderSeries(meta);
        if (
            nativeDetailResult?.selected &&
            nativeDetailResult.action === 'sources'
        ) {
            const sourceKind =
                contentKind === 'anime' ||
                meta.catalogKind === 'anime' ||
                meta.type === 'anime'
                    ? 'anime'
                    : meta.type || kind;
            loadStreams(sourceKind, meta.id, meta.name, meta);
        } else if (
            nativeDetailResult?.selected &&
            nativeDetailResult.action === 'episode' &&
            nativeDetailResult.id
        ) {
            const episode = (meta.videos || []).find(
                (video) => video?.id === nativeDetailResult.id,
            );
            if (episode) {
                const number = episodeNo(episode);
                const label = `${meta.name} · T${seasonNo(episode)}E${number ?? ''}`;
                const episodeKind =
                    contentKind === 'anime' ||
                    meta.catalogKind === 'anime' ||
                    meta.type === 'anime' ||
                    nativeDetailResult.contentKind === 'anime'
                        ? 'anime'
                        : 'series';
                loadStreams(episodeKind, episode.id, label, {
                    ...meta,
                    type: episodeKind,
                    seriesId: meta.id,
                    poster: meta.poster,
                    name: label,
                });
            }
        }
    } else {
        view.classList.add('detail-with-panel');
        loadStreams(meta.type || kind, meta.id, meta.name, meta);
    }
}

// ---------- Componentes ----------

function renderRows(
    rows,
    emptyMsg,
    {
        pageable = true,
        targetId = 'rows',
        contentKind = '',
        dedupeState = null,
    } = {},
) {
    const box = $(`#${targetId}`);
    if (!box) return;
    box.className = '';
    box.innerHTML = '';
    if (!rows.length) {
        box.innerHTML = `<p class="muted">${esc(emptyMsg)}</p>`;
        return;
    }
    const effectiveKind =
        contentKind || rows.find((row) => row?.contentKind)?.contentKind || '';
    const animeSeen =
        effectiveKind === 'anime' ? dedupeState || new Set() : null;
    for (const row of rows) {
        const element = rowEl(
            row,
            pageable && Boolean(row.transportUrl) && row.pageable !== false,
            effectiveKind,
            animeSeen,
        );
        if (element) box.append(element);
    }
}

// Um trilho de catálogo. Quando o catálogo pode ser paginado, mostra "Carregar mais".
function rowEl(row, pageable, contentKind = '', animeSeen = null) {
    const sec = document.createElement('section');
    sec.className = 'row';
    sec.innerHTML = `<h2>${esc(row.title)} <span class="muted small">· ${esc(row.addon)}</span></h2>`;
    const wrap = document.createElement('div');
    wrap.className = 'strip-wrap';
    const strip = document.createElement('div');
    strip.className = 'strip';
    wrap.append(strip);
    sec.append(wrap);
    // Setas de paginação: só com o mouse (tabindex -1), o controle remoto anda pelos cartazes.
    const arrow = (dir) => {
        const b = document.createElement('button');
        b.type = 'button';
        b.className = `row-arrow ${dir}`;
        b.tabIndex = -1;
        b.setAttribute('aria-label', dir === 'prev' ? 'Anterior' : 'Próximo');
        b.textContent = dir === 'prev' ? '‹' : '›';
        b.onclick = () =>
            strip.scrollBy({
                left: (dir === 'prev' ? -1 : 1) * strip.clientWidth * 0.85,
                behavior: 'smooth',
            });
        return b;
    };
    const prev = arrow('prev');
    const next = arrow('next');
    wrap.append(prev, next);
    const updateArrows = () => {
        const max = strip.scrollWidth - strip.clientWidth;
        prev.hidden = max <= 0 || strip.scrollLeft <= 4;
        next.hidden = max <= 0 || strip.scrollLeft >= max - 4;
    };
    strip.addEventListener('scroll', updateArrows, { passive: true });
    if (typeof ResizeObserver === 'function')
        new ResizeObserver(updateArrows).observe(strip);

    const metas = row.metas || [];
    if (!metas.length) {
        strip.innerHTML = `<p class="muted small">${esc(row.error || 'Sem itens')}</p>`;
        return sec;
    }

    const seen = new Set();
    const append = (list) => {
        let added = 0;
        const candidates =
            contentKind === 'anime'
                ? window.CineHubLib.dedupeAnimeMetas(list, animeSeen || seen)
                : list.filter((m) => {
                      const key = `${m.type}:${m.id}`;
                      if (seen.has(key)) return false;
                      seen.add(key);
                      return true;
                  });
        for (const m of candidates) {
            strip.insertAdjacentHTML('beforeend', cardHtml(m, contentKind));
            added++;
        }
        updateArrows();
        return added;
    };
    const initialAdded = append(metas);
    const canLoadMore = pageable && metas.length >= PAGE_HINT;
    // Mesmo que todos os itens iniciais já tenham aparecido em outras fileiras,
    // mantenha o controle de paginação: páginas seguintes ainda podem ter animes novos.
    if (contentKind === 'anime' && initialAdded === 0 && !canLoadMore)
        return null;

    if (canLoadMore) {
        const more = document.createElement('button');
        more.className = 'chip more';
        more.setAttribute('data-focus-key', 'load-more');
        more.textContent = 'Carregar mais';
        let skip = metas.length;
        more.onclick = async () => {
            more.disabled = true;
            try {
                const { metas: next = [] } = await call('catalog_page', {
                    transportUrl: row.transportUrl,
                    kind: row.type,
                    catalogId: row.catalogId,
                    skip,
                });
                append(next);
                skip += next.length;
                if (!next.length) {
                    more.remove();
                    if (contentKind === 'anime' && !strip.children.length)
                        sec.remove();
                } else more.disabled = false;
            } catch (e) {
                toast(e.message);
                more.disabled = false;
            }
        };
        sec.append(more);
    }
    return sec;
}

function heroStyle(bg) {
    const img = cssUrl(bg);
    return img ? `background-image: ${img}` : '';
}

// Progresso guardado para um título (ou para um de seus episódios, em séries).
function progressFor(id) {
    const all = store.get('progress', {});
    if (all[id]) return all[id];
    const episodes = Object.values(all)
        .filter((progress) => progress && progress.seriesId === id)
        .sort((a, b) => (Number(b.updated) || 0) - (Number(a.updated) || 0));
    // Uma reprodução concluída não deve ocultar outro episódio que ainda pode ser retomado.
    return (
        episodes.find(
            (progress) =>
                !progress.watched &&
                progress.duration > 0 &&
                progress.t > 5 &&
                progress.t < progress.duration - 60,
        ) ||
        episodes[0] ||
        null
    );
}

// Detecta buffering prolongado sem registrar URL, fonte, título ou posição do vídeo.
let playbackStallTimer = null;
let playbackStallReported = false;
function beginPlaybackStallWatch() {
    if (playbackStallTimer !== null || playbackStallReported) return;
    playbackStallTimer = setTimeout(() => {
        playbackStallTimer = null;
        playbackStallReported = true;
        logEvent('WARN', 'reprodução aguardando dados por mais de 15 segundos');
    }, 15_000);
}
function clearPlaybackStallWatch() {
    if (playbackStallTimer !== null) clearTimeout(playbackStallTimer);
    playbackStallTimer = null;
    playbackStallReported = false;
}
video?.addEventListener('waiting', beginPlaybackStallWatch);
video?.addEventListener('stalled', beginPlaybackStallWatch);
video?.addEventListener('playing', clearPlaybackStallWatch);
video?.addEventListener('canplay', clearPlaybackStallWatch);
video?.addEventListener('pause', clearPlaybackStallWatch);
video?.addEventListener('emptied', clearPlaybackStallWatch);

// Cartaz remoto indisponível: substitui a imagem quebrada pelo título, sem deixar ícone de erro.
view.addEventListener(
    'error',
    (event) => {
        const img = event.target;
        if (!(img instanceof HTMLImageElement) || !img.matches('.poster-img'))
            return;
        const card = img.closest('.card');
        const placeholder = document.createElement('span');
        placeholder.className = 'poster-placeholder';
        placeholder.textContent =
            card?.querySelector('.title')?.textContent || 'Imagem indisponível';
        img.replaceWith(placeholder);
    },
    true,
);

function cardHtml(m) {
    // Metadados opcionais de catálogo são tratados como não confiáveis e limitados antes do HTML.
    const art = isWebUrl(m.poster)
        ? `<img class="poster-img" src="${esc(m.poster)}" alt="" loading="lazy" decoding="async">`
        : '';
    const label = [m.name, m.releaseInfo].filter(Boolean).join(', ');
    const p = m.progressRecord || progressFor(m.id);
    const pct = progressPercent(p);
    const bar =
        pct > 0
            ? `<div class="progress" aria-hidden="true"><span style="width:${pct.toFixed(1)}%"></span></div>`
            : '';
    const seen = p?.watched ? '<span class="seen">✓ Assistido</span>' : '';
    const animeContext =
        m.catalogKind === 'anime' || m.type === 'anime' ? '/anime' : '';
    const year = String(m.releaseInfo || m.year || '')
        .trim()
        .slice(0, 24);
    const hasRating =
        m.imdbRating !== undefined &&
        m.imdbRating !== null &&
        String(m.imdbRating).trim() !== '';
    const ratingValue = hasRating ? Number(m.imdbRating) : Number.NaN;
    const rating =
        Number.isFinite(ratingValue) && ratingValue >= 0 && ratingValue <= 10
            ? ratingValue.toFixed(1)
            : '';
    const genres = (
        Array.isArray(m.genres)
            ? m.genres
            : Array.isArray(m.genre)
              ? m.genre
              : []
    )
        .filter((genre) => typeof genre === 'string' && genre.trim())
        .slice(0, 3);
    const description = String(m.description || m.overview || '')
        .trim()
        .slice(0, 180);
    const trailerStreams = Array.isArray(m.trailerStreams)
        ? m.trailerStreams
        : [];
    const trailers = Array.isArray(m.trailers) ? m.trailers : [];
    const trailerCandidate =
        trailerStreams.find((item) =>
            /^[A-Za-z0-9_-]{11}$/.test(String(item?.ytId || '')),
        )?.ytId ||
        trailers.find((item) =>
            /^[A-Za-z0-9_-]{11}$/.test(String(item?.source || '')),
        )?.source ||
        '';
    const trailerId = /^[A-Za-z0-9_-]{11}$/.test(String(trailerCandidate))
        ? trailerCandidate
        : '';
    const previewArt = isWebUrl(m.background)
        ? m.background
        : isWebUrl(m.poster)
          ? m.poster
          : '';
    const facts = [
        year ? `<span class="card-preview-year">${esc(year)}</span>` : '',
        rating
            ? `<span class="card-preview-rating" aria-label="Nota IMDb ${esc(rating)}">★ ${esc(rating)}</span>`
            : '',
    ]
        .filter(Boolean)
        .join('');
    const previewGenres = genres
        .map((genre) => `<span>${esc(genre.trim().slice(0, 32))}</span>`)
        .join('');
    return `
    <a class="card" href="#/detail/${esc(m.type)}/${encodeURIComponent(m.id)}${animeContext}" aria-label="${esc(label)}" aria-expanded="false" data-meta-id="${esc(m.id)}" data-meta-kind="${esc(m.type)}" data-trailer-id="${esc(trailerId)}">
      <div class="poster">${art || esc(m.name)}${bar}${seen}</div>
      <div class="title">${esc(m.name)}</div>
      <div class="muted small">${esc(m.releaseInfo || '')}</div>
      <div class="card-preview" aria-hidden="true">
        <div class="card-preview-media" style="${previewArt ? `background-image:${cssUrl(previewArt)}` : ''}">
          <div class="card-preview-video"></div>
          <span class="card-preview-play" aria-hidden="true">▶</span>
        </div>
        <div class="card-preview-content">
          <div class="card-preview-facts">${facts}</div>
          <div class="card-preview-genres">${previewGenres}</div>
          <p class="card-preview-description">${esc(description || 'Prévia e informações adicionais não fornecidas pelo catálogo.')}</p>
          <span class="card-preview-trailer-label"${trailerId ? '' : ' hidden'}>Prévia do trailer · sem som</span>
        </div>
      </div>
    </a>`;
}

// A prévia é aberta somente após permanência real no cartão ou foco D-pad.
// O iframe é criado sob demanda e removido ao sair, interrompendo imediatamente a reprodução.
const cardPreviewState = { timer: null, card: null, panel: null, token: 0 };
function closeCardPreview(card = cardPreviewState.card) {
    if (!card) return;
    card.classList.remove('is-preview-open');
    card.setAttribute('aria-expanded', 'false');
    const preview =
        cardPreviewState.card === card
            ? cardPreviewState.panel
            : card.querySelector('.card-preview');
    if (preview) {
        preview.setAttribute('aria-hidden', 'true');
        preview.classList.remove('is-open');
        preview.querySelector('.card-preview-video')?.replaceChildren();
        preview.removeAttribute('style');
        if (preview.parentElement !== card) card.append(preview);
    }
    if (cardPreviewState.card === card) {
        cardPreviewState.card = null;
        cardPreviewState.panel = null;
    }
}
function scheduleCardPreview(card, delay) {
    if (!(card instanceof HTMLAnchorElement) || !card.matches('.card')) return;
    if (
        cardPreviewState.card === card &&
        card.classList.contains('is-preview-open')
    ) {
        clearTimeout(cardPreviewState.timer);
        return;
    }
    clearTimeout(cardPreviewState.timer);
    const token = ++cardPreviewState.token;
    cardPreviewState.timer = setTimeout(() => {
        cardPreviewState.timer = null;
        const active =
            card.matches(':hover') || card.contains(document.activeElement);
        if (!card.isConnected || !active || token !== cardPreviewState.token)
            return;
        if (cardPreviewState.card && cardPreviewState.card !== card)
            closeCardPreview(cardPreviewState.card);
        cardPreviewState.card = card;
        card.classList.add('is-preview-open');
        card.setAttribute('aria-expanded', 'true');
        const panel = card.querySelector('.card-preview');
        if (panel) {
            panel.setAttribute('aria-hidden', 'false');
            panel.classList.add('is-open');
            panel.style.position = 'fixed';
            panel.style.left = '0';
            panel.style.top = '0';
            document.body.append(panel);
            const rect = card.getBoundingClientRect();
            const panelRect = panel.getBoundingClientRect();
            const left = Math.max(
                12,
                Math.min(
                    window.innerWidth - panelRect.width - 12,
                    rect.left + rect.width / 2 - panelRect.width / 2,
                ),
            );
            const top = Math.max(
                12,
                Math.min(
                    window.innerHeight - panelRect.height - 12,
                    rect.top + rect.height / 2 - panelRect.height / 2,
                ),
            );
            panel.style.left = `${Math.round(left)}px`;
            panel.style.top = `${Math.round(top)}px`;
            cardPreviewState.panel = panel;
        }

        mountCardPreviewTrailer(card, card.dataset.trailerId || '');
        void enrichCardPreview(card, token);
    }, delay);
}
function mountCardPreviewTrailer(card, trailerId) {
    const videoBox = cardPreviewState.panel?.querySelector(
        '.card-preview-video',
    );
    if (!videoBox) return;
    const existing = videoBox.querySelector('iframe');
    if (!trailerId || !/^[A-Za-z0-9_-]{11}$/.test(trailerId)) {
        videoBox.replaceChildren();
        return;
    }
    if (existing?.dataset.trailerId === trailerId) return;
    videoBox.replaceChildren();
    if (
        document.body.classList.contains('tv-mode') ||
        !window.matchMedia?.('(hover: hover) and (pointer: fine)').matches
    )
        return;
    const frame = document.createElement('iframe');
    frame.title = 'Prévia do trailer sem som';
    frame.loading = 'lazy';
    frame.tabIndex = -1;
    frame.referrerPolicy = 'strict-origin-when-cross-origin';
    frame.allow = 'autoplay; encrypted-media';
    frame.dataset.trailerId = trailerId;
    frame.src = `https://www.youtube-nocookie.com/embed/${encodeURIComponent(trailerId)}?autoplay=1&mute=1&controls=0&playsinline=1&rel=0&modestbranding=1`;
    videoBox.append(frame);
}

// Busca o meta completo apenas depois de o usuário parar em um cartão.
// O cache e o single-flight evitam repetir chamadas quando o mesmo título aparece em várias fileiras.
const cardPreviewMetaCache = new Map();
const cardPreviewMetaInflight = new Map();
async function enrichCardPreview(card, token) {
    const id = card.dataset.metaId || '';
    const kind = card.dataset.metaKind || '';
    if (!IS_TAURI || !id || !['movie', 'series', 'anime'].includes(kind))
        return;
    const key = `${kind}:${id}`;
    let meta = cardPreviewMetaCache.get(key);
    if (!meta) {
        let pending = cardPreviewMetaInflight.get(key);
        if (!pending) {
            pending = call('meta', { kind, id })
                .then((result) => result?.meta || null)
                .catch(() => null)
                .finally(() => cardPreviewMetaInflight.delete(key));
            cardPreviewMetaInflight.set(key, pending);
        }
        meta = await pending;
        if (meta && typeof meta === 'object') {
            cardPreviewMetaCache.set(key, meta);
            while (cardPreviewMetaCache.size > 96) {
                cardPreviewMetaCache.delete(
                    cardPreviewMetaCache.keys().next().value,
                );
            }
        }
    }
    if (
        !meta ||
        !card.isConnected ||
        cardPreviewState.card !== card ||
        cardPreviewState.token !== token
    )
        return;

    const panel = cardPreviewState.panel;
    if (!panel) return;
    const year = String(meta.releaseInfo || meta.year || '')
        .trim()
        .slice(0, 24);
    const hasRating =
        meta.imdbRating !== undefined &&
        meta.imdbRating !== null &&
        String(meta.imdbRating).trim() !== '';
    const ratingValue = hasRating ? Number(meta.imdbRating) : Number.NaN;
    const rating =
        Number.isFinite(ratingValue) && ratingValue >= 0 && ratingValue <= 10
            ? ratingValue.toFixed(1)
            : '';
    const genres = (
        Array.isArray(meta.genres)
            ? meta.genres
            : Array.isArray(meta.genre)
              ? meta.genre
              : []
    )
        .filter((genre) => typeof genre === 'string' && genre.trim())
        .slice(0, 3);
    const facts = panel.querySelector('.card-preview-facts');
    facts?.replaceChildren();
    if (year) {
        const yearNode = document.createElement('span');
        yearNode.className = 'card-preview-year';
        yearNode.textContent = year;
        facts?.append(yearNode);
    }
    if (rating) {
        const ratingNode = document.createElement('span');
        ratingNode.className = 'card-preview-rating';
        ratingNode.setAttribute('aria-label', `Nota IMDb ${rating}`);
        ratingNode.textContent = `★ ${rating}`;
        facts?.append(ratingNode);
    }
    const genreBox = panel.querySelector('.card-preview-genres');
    genreBox?.replaceChildren();
    for (const genre of genres) {
        const node = document.createElement('span');
        node.textContent = genre.trim().slice(0, 32);
        genreBox?.append(node);
    }
    const description = String(meta.description || meta.overview || '')
        .trim()
        .slice(0, 180);
    const descriptionNode = panel.querySelector('.card-preview-description');
    if (descriptionNode && description)
        descriptionNode.textContent = description;

    const trailerStreams = Array.isArray(meta.trailerStreams)
        ? meta.trailerStreams
        : [];
    const trailers = Array.isArray(meta.trailers) ? meta.trailers : [];
    const candidate =
        trailerStreams.find((item) =>
            /^[A-Za-z0-9_-]{11}$/.test(String(item?.ytId || '')),
        )?.ytId ||
        trailers.find((item) =>
            /^[A-Za-z0-9_-]{11}$/.test(String(item?.source || '')),
        )?.source ||
        '';
    const trailerId = /^[A-Za-z0-9_-]{11}$/.test(String(candidate))
        ? candidate
        : '';
    card.dataset.trailerId = trailerId;
    const trailerLabel = panel.querySelector('.card-preview-trailer-label');
    if (trailerLabel) trailerLabel.hidden = !trailerId;
    mountCardPreviewTrailer(card, trailerId);
    const media = panel.querySelector('.card-preview-media');
    const previewArt = isWebUrl(meta.background)
        ? meta.background
        : isWebUrl(meta.poster)
          ? meta.poster
          : '';
    if (media)
        media.style.backgroundImage = previewArt ? cssUrl(previewArt) : '';
}

view.addEventListener('pointerover', (event) => {
    if (event.pointerType === 'touch') return;
    const card = event.target.closest?.('.card');
    if (card && view.contains(card)) scheduleCardPreview(card, 420);
});
view.addEventListener('pointerout', (event) => {
    const card = event.target.closest?.('.card');
    if (
        !card ||
        card.contains(event.relatedTarget) ||
        cardPreviewState.panel?.contains(event.relatedTarget)
    )
        return;
    clearTimeout(cardPreviewState.timer);
    cardPreviewState.token++;
    closeCardPreview(card);
});
view.addEventListener('focusin', (event) => {
    const card = event.target.closest?.('.card');
    if (card && view.contains(card))
        scheduleCardPreview(
            card,
            document.body.classList.contains('tv-mode') ? 750 : 420,
        );
});
view.addEventListener('focusout', (event) => {
    const card = event.target.closest?.('.card');
    if (!card || card.contains(event.relatedTarget)) return;
    clearTimeout(cardPreviewState.timer);
    cardPreviewState.token++;
    closeCardPreview(card);
});

function addonHtml(a) {
    const m = a.manifest;
    const resources = (m.resources || [])
        .map((r) => (typeof r === 'string' ? r : r.name))
        .join(', ');
    // Sem logo, mostra a inicial do nome em vez de um quadrado vazio.
    const initial = esc(
        String(m.name || '?')
            .trim()
            .charAt(0)
            .toUpperCase(),
    );
    return `
    <div class="addon">
      ${isWebUrl(m.logo) ? `<img src="${esc(m.logo)}" alt="" loading="lazy">` : `<span class="logo-fallback" aria-hidden="true">${initial}</span>`}
      <div>
        <strong>${esc(m.name)}</strong> <span class="muted small">v${esc(m.version)}</span>
        <p class="muted small">${esc(m.description || '')}</p>
        <p class="small">Recursos: ${esc(resources)} · Tipos: ${esc((m.types || []).join(', '))}</p>
      </div>
      <button class="danger" data-url="${esc(a.transportUrl)}">Remover</button>
    </div>`;
}

// Temporada e episódio vêm do addon e não são confiáveis: viram número antes de qualquer uso,
// e os textos passam por esc(). Sem número válido, o episódio aparece sem prefixo.
const { seasonOf: seasonNo, episodeOf: episodeNo } = window.CineHubLib;

function renderSeries(meta) {
    const videos = (meta.videos || []).filter((v) => v && v.id);
    const seasons = [...new Set(videos.map(seasonNo))].sort((a, b) => a - b);
    let season = seasons.find((s) => s > 0) ?? seasons[0];
    const body = $('#body');

    const draw = () => {
        const focused = body.contains(document.activeElement)
            ? {
                  watchId: document.activeElement.matches('.watch')
                      ? document.activeElement.dataset.watch
                      : null,
                  season: document.activeElement.matches('.seasons .chip')
                      ? document.activeElement.dataset.s
                      : null,
              }
            : null;
        const eps = videos
            .filter((v) => seasonNo(v) === season)
            .sort((a, b) => (episodeNo(a) ?? 0) - (episodeNo(b) ?? 0));
        const seasonName = (s) => (s === 0 ? 'Especiais' : `Temporada ${s}`);

        body.innerHTML = `
      <div class="seasons" role="group" aria-label="Temporadas">${seasons
          .map((s) => {
              const on = s === season;
              return `<button class="chip ${on ? 'on' : ''}" type="button" data-s="${s}" aria-pressed="${on}">${esc(seasonName(s))}</button>`;
          })
          .join('')}</div>
      <p class="muted small">${eps.length} ${eps.length === 1 ? 'episódio' : 'episódios'}</p>
      <div class="episodes">${eps
          .map((e) => {
              const no = episodeNo(e);
              const title = e.title || e.name || `Episódio ${no ?? ''}`.trim();
              const progress = progressFor(e.id);
              const seen = progress?.watched === true;
              const pct = Math.max(
                  0,
                  Math.min(100, Number(progressPercent(progress)) || 0),
              );
              const duration = e.runtime || e.duration || '';
              const description = e.overview || e.description || '';
              const thumbnail = isWebUrl(e.thumbnail)
                  ? `<img class="ep-thumb-img" src="${esc(e.thumbnail)}" alt="" loading="lazy" decoding="async">`
                  : '';
              const toggle = seen ? 'Desmarcar' : 'Marcar';
              return `<article class="ep-row${seen ? ' seen' : ''}">
            <button class="ep" type="button" data-id="${esc(e.id)}" aria-label="Reproduzir episódio ${no ?? ''}: ${esc(title)}">
              <span class="ep-thumb">${thumbnail || '<span class="ep-thumb-fallback" aria-hidden="true">EP</span>'}
                ${pct > 0 ? `<span class="ep-progress" aria-label="${pct.toFixed(0)}% assistido"><span style="width:${pct.toFixed(1)}%"></span></span>` : ''}
                ${seen ? '<span class="ep-seen-badge" aria-label="Assistido">✓</span>' : ''}
              </span>
              <span class="ep-copy">
                <span class="ep-heading"><span class="ep-number">${no == null ? 'EP' : `E${no}`}</span><span class="ep-title">${esc(title)}</span></span>
                ${duration ? `<span class="ep-duration">${esc(duration)}</span>` : ''}
                ${description ? `<span class="ep-description">${esc(description)}</span>` : ''}
              </span>
            </button>
            <button class="chip watch" type="button" data-watch="${esc(e.id)}" aria-pressed="${seen}" aria-label="${toggle} como assistido: ${esc(title)}" title="${toggle} como assistido">${seen ? '✓' : '○'}</button>
          </article>`;
          })
          .join('')}</div>
      <div id="streams"></div>`;

        body.querySelectorAll('.seasons .chip').forEach((b) => {
            b.onclick = () => {
                season = CineHubLib.num(b.dataset.s);
                draw();
            };
        });
        body.querySelectorAll('.watch').forEach((b) => {
            b.onclick = () => {
                const id = b.dataset.watch;
                setWatched(id, progressFor(id)?.watched !== true);
                draw();
            };
        });
        body.querySelectorAll('.ep').forEach((b) => {
            b.onclick = () => {
                const ep = eps.find((e) => e.id === b.dataset.id);
                const no = ep ? episodeNo(ep) : null;
                const label = `${meta.name} · T${season}E${no ?? ''}`;
                const epKind =
                    meta.catalogKind === 'anime' || meta.type === 'anime'
                        ? 'anime'
                        : 'series';
                loadStreams(epKind, b.dataset.id, label, {
                    ...meta,
                    type: epKind,
                    seriesId: meta.id,
                    poster: meta.poster,
                    name: label,
                });
            };
        });
        // innerHTML recria a lista; devolve o foco ao controle que disparou a atualização.
        if (focused?.watchId) {
            [...body.querySelectorAll('.watch')]
                .find((button) => button.dataset.watch === focused.watchId)
                ?.focus({ preventScroll: true });
        } else if (focused?.season !== null && focused?.season !== undefined) {
            [...body.querySelectorAll('.seasons .chip')]
                .find((button) => button.dataset.s === focused.season)
                ?.focus({ preventScroll: true });
        }
    };
    draw();
}

// Converte falhas técnicas de rede/addon em instruções acionáveis sem expor URLs,
// respostas HTTP, caminhos locais ou detalhes internos do backend na interface.
function classifyAddonFailure(error) {
    const value = String(error?.message || error || '').toLocaleLowerCase();
    if (/timeout|timed out|tempo limite|deadline/.test(value)) return 'timeout';
    if (
        /dns|resolve|name or service not known|host not found|connection refused|network|conexão|offline|unreachable/.test(
            value,
        )
    )
        return 'network';
    if (/401|403|unauthorized|forbidden|authentication|autentica/.test(value))
        return 'access';
    if (/404|410|not found/.test(value)) return 'missing';
    if (/manifest|json|parse|invalid|incompat|schema/.test(value))
        return 'manifest';
    if (/429|rate.?limit|too many requests/.test(value)) return 'rate';
    return 'unknown';
}
function addonFailureMessage(error) {
    return {
        timeout:
            'O addon demorou para responder. Tente novamente em instantes.',
        network:
            'Não foi possível conectar ao addon. Verifique sua conexão ou tente novamente.',
        access: 'O addon recusou o acesso. Verifique se o serviço exige autenticação.',
        missing: 'O endereço do addon não foi encontrado ou foi desativado.',
        manifest:
            'O addon retornou dados inválidos ou incompatíveis com o CineHub.',
        rate: 'O addon limitou as solicitações. Aguarde um pouco antes de tentar novamente.',
        unknown:
            'O addon não respondeu corretamente. Tente novamente ou verifique o serviço.',
    }[classifyAddonFailure(error)];
}
function streamFailureMessage(error) {
    const category = classifyAddonFailure(error);
    const message = {
        timeout: 'A busca de fontes demorou demais. Tente novamente.',
        network:
            'Não foi possível conectar aos addons. Verifique sua conexão e tente novamente.',
        access: 'Um serviço recusou a solicitação. Verifique a configuração do addon.',
        missing: 'O serviço solicitado não está disponível no momento.',
        manifest: 'Um addon retornou uma resposta incompatível.',
        rate: 'Os addons limitaram as solicitações. Aguarde e tente novamente.',
        unknown: 'Não foi possível buscar fontes agora. Tente novamente.',
    }[category];
    logEvent('WARN', 'falha ao buscar fontes', {
        source: 'addon_streams',
        component: 'addon_client',
        phase: 'stream_discovery',
        codeRef: 'web.app.load_streams',
        errorCategory: category,
        telemetryReported: error?.telemetryReported === true,
    });
    return message;
}

// Alguns addons de metadados devolvem o IMDb individual do episódio (ttEpisode),
// enquanto addons Stremio de streams esperam o ID da série + temporada + episódio.
// Só derivamos o formato padrão quando os dados do episódio e o ID da série são válidos.
function seriesEpisodeFallbackId(kind, id, meta) {
    if (!['series', 'anime'].includes(kind)) return '';
    const currentId = String(id || '').trim();
    if (/^(?:tt\d+|kitsu:\d+):\d+:\d+$/.test(currentId)) return '';

    const parentId = String(meta?.seriesId || meta?.id || '').trim();
    if (!/^(?:tt\d+|kitsu:\d+)$/.test(parentId)) return '';

    const episode = Array.isArray(meta?.videos)
        ? meta.videos.find(
              (video) => String(video?.id || '').trim() === currentId,
          )
        : null;
    if (!episode) return '';

    const season = Number(episode.season);
    const number = Number(episode.episode);
    if (
        !Number.isInteger(season) ||
        season < 0 ||
        !Number.isInteger(number) ||
        number < 1
    )
        return '';

    const fallbackId = `${parentId}:${season}:${number}`;
    return fallbackId !== currentId ? fallbackId : '';
}

// Fontes do título. Respostas de cliques antigos (outro episódio) são descartadas.
let streamsSeq = 0;
async function loadStreams(kind, id, label, meta, expectedSessionContext = null) {
    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
    const seq = ++streamsSeq;
    const streamsStartedAt = Date.now();
    const composeSession =
        IS_ANDROID && IS_TAURI && Boolean(window.CineHubNative?.sessionId);
    const first = $('#streams') || $('#body');
    // A tela Compose não renderiza containers HTML de detalhe/fontes. Ainda assim,
    // a busca permanece no runtime JS e o resultado segue para o snapshot nativo.
    if (!first && !composeSession) return;
    if (first)
        first.innerHTML =
            '<div class="loading">Buscando fontes nos addons…</div>';

    let result;
    try {
        result = await call('streams', { kind, id });
        if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;

        // Compatibilidade com catálogos que usam o IMDb próprio do episódio.
        // Primeiro consultamos o ID original; só fazemos uma segunda consulta quando
        // nenhum addon devolveu fontes e existe um ID Stremio de episódio inequívoco.
        if (!Array.isArray(result?.streams) || result.streams.length === 0) {
            const fallbackId = seriesEpisodeFallbackId(kind, id, meta);
            if (fallbackId) {
                try {
                    const fallbackResult = await call('streams', {
                        kind,
                        id: fallbackId,
                    });
                    if (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext)) return;
                    const fallbackStreams = Array.isArray(
                        fallbackResult?.streams,
                    )
                        ? fallbackResult.streams
                        : [];
                    logEvent(
                        fallbackStreams.length ? 'INFO' : 'WARN',
                        'tentativa de compatibilidade de ID de episódio do addon',
                        {
                            source: 'addon_streams',
                            component: 'addon_client',
                            phase: 'episode_id_fallback',
                            requestedKind: kind,
                            fallbackResultCount: fallbackStreams.length,
                            fallbackUsed: fallbackStreams.length > 0,
                        },
                    );
                    if (fallbackStreams.length > 0) result = fallbackResult;
                } catch (fallbackError) {
                    // Uma tentativa auxiliar nunca deve apagar o resultado original nem
                    // transformar uma resposta vazia válida em falha total da tela.
                    logEvent('WARN', 'fallback de ID de episódio falhou', {
                        source: 'addon_streams',
                        component: 'addon_client',
                        phase: 'episode_id_fallback',
                        errorCategory: classifyAddonFailure(fallbackError),
                        telemetryReported:
                            fallbackError?.telemetryReported === true,
                    });
                }
            }
        }
    } catch (err) {
        logEvent('WARN', 'busca de fontes falhou', {
            source: 'addon_streams',
            component: 'addon_client',
            phase: 'stream_lookup_failed',
            durationMs: Math.max(0, Date.now() - streamsStartedAt),
            errorType: String(err?.name || 'Error').slice(0, 48),
            telemetryReported: err?.telemetryReported === true,
        });
        if (
            seq === streamsSeq &&
            (!expectedSessionContext || isCurrentComposeEvent(expectedSessionContext)) &&
            /Android/i.test(navigator.userAgent) &&
            window.CineHubNative.sessionId
        ) {
            window.CineHubNative.pendingStreamSelection = {
                streams: [],
                subtitles: [],
                kind,
                id,
                label,
                meta,
            };
            await window.CineHubNative.updateSession('streams', {
                heading: 'Fontes',
                title: String(label || 'Título').slice(0, 160),
                retryLabel: 'Tentar novamente',
                errorCount: 0,
                options: [],
                message: streamFailureMessage(err),
            }, expectedSessionContext);
            return;
        }
        if (seq === streamsSeq) {
            const box = $('#streams') || $('#body');
            if (box) {
                box.innerHTML = '';
                const message = document.createElement('p');
                message.className = 'muted';
                message.textContent = streamFailureMessage(err);
                const retry = document.createElement('button');
                retry.type = 'button';
                retry.className = 'chip';
                retry.textContent = 'Tentar novamente';
                retry.onclick = () => loadStreams(kind, id, label, meta);
                box.append(message, retry);
            }
        }
        return;
    }
    if (
        seq !== streamsSeq ||
        (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext))
    ) return;
    logEvent('INFO', 'busca de fontes concluída', {
        source: 'addon_streams',
        component: 'addon_client',
        phase: 'stream_lookup_completed',
        durationMs: Math.max(0, Date.now() - streamsStartedAt),
        streamCount: Array.isArray(result?.streams)
            ? Math.min(result.streams.length, 200)
            : 0,
        addonErrorCount: Array.isArray(result?.errors)
            ? Math.min(result.errors.length, 100)
            : 0,
    });
    const { subtitles = [], errors = [] } = result;
    const attemptedAddons = Array.isArray(result.attemptedAddons)
        ? result.attemptedAddons
        : [];
    const skippedAddons = Array.isArray(result.skippedAddons)
        ? result.skippedAddons
        : [];
    if (attemptedAddons.length || skippedAddons.length) {
        logEvent(
            'INFO',
            'resultado da seleção de addons para busca de fontes',
            {
                source: 'addon_streams',
                component: 'addon_client',
                phase: 'stream_dispatch',
                requestedKind: kind,
                attemptedAddons: attemptedAddons.slice(0, 20).map((addon) => ({
                    addon: String(addon.addon || 'Addon').slice(0, 80),
                    kind: String(addon.kind || '').slice(0, 16),
                    resultCount: Number.isInteger(addon.resultCount)
                        ? addon.resultCount
                        : 0,
                    failed: addon.failed === true,
                })),
                skippedCount: skippedAddons.length,
            },
        );
    }
    if (skippedAddons.length) {
        logEvent(
            'WARN',
            'addons ignoraram fontes por incompatibilidade de tipo ou ID',
            {
                source: 'addon_streams',
                component: 'addon_client',
                phase: 'stream_compatibility',
                requestedKind: kind,
                skippedAddons: skippedAddons.slice(0, 20).map((addon) => ({
                    addon: String(addon.addon || 'Addon').slice(0, 80),
                    reason: String(
                        addon.reason || 'unsupported_kind_or_id',
                    ).slice(0, 48),
                    idPrefix: String(addon.idPrefix || '').slice(0, 24),
                })),
            },
        );
    }
    const torrentioSkipped = skippedAddons.some((addon) =>
        String(addon.addon || '')
            .toLowerCase()
            .includes('torrentio'),
    );
    const torrentioAttempt = attemptedAddons.find((addon) =>
        String(addon.addon || '')
            .toLowerCase()
            .includes('torrentio'),
    );
    const emptySourcesMessage = torrentioSkipped
        ? 'O Torrentio não aceita o identificador deste episódio. O catálogo precisa fornecer um ID compatível (IMDb ou Kitsu) para pesquisar torrents.'
        : torrentioAttempt && !torrentioAttempt.failed
          ? 'O Torrentio foi consultado, mas não retornou fontes para este episódio. Outros provedores também podem não ter este título indexado.'
          : 'Nenhuma fonte reproduzível encontrada. Verifique os addons instalados ou tente novamente.';
    // Fontes que tocam vêm primeiro, depois as de maior resolução (e dublagem em português).
    const allStreams = Array.isArray(result.streams) ? result.streams : [];
    const streams = sortStreams(allStreams);

    // A sessão Compose persistente recebe apenas metadados de apresentação.
    // A lista real de streams permanece no runtime JS e nunca sai para Kotlin.
    if (
        /Android/i.test(navigator.userAgent) &&
        window.CineHubNative.sessionId
    ) {
        const payload = JSON.stringify({
            heading: 'Fontes',
            title: String(label || 'Título').slice(0, 160),
            retryLabel: 'Buscar fontes novamente',
            errorCount: Math.min(errors.length, 100),
            message: streams.length ? '' : emptySourcesMessage,
            options: streams.slice(0, 200).map((stream) => ({
                name: String(stream.name || stream.addonName || 'Fonte').slice(
                    0,
                    120,
                ),
                title: String(stream.title || '').slice(0, 180),
                addon: String(stream.addonName || '').slice(0, 80),
                note: String(stream.note || '').slice(0, 180),
                playable: Boolean(
                    stream.url ||
                        stream.infoHash ||
                        stream.hash ||
                        String(stream.url || '').startsWith('magnet:?'),
                ),
                external: isWebUrl(stream.externalUrl),
            })),
        });
        window.CineHubNative.pendingStreamSelection = {
            streams: streams.slice(0, 200),
            subtitles: Array.isArray(subtitles) ? subtitles : [],
            kind,
            id,
            label,
            meta,
        };
        await window.CineHubNative.updateSession('streams', payload, expectedSessionContext);
        return;
    }

    const box = $('#streams') || $('#body');
    if (!box) return;
    box.innerHTML = '';

    // Addons que falharam aparecem aqui, mesmo quando outros devolveram fontes.
    const showErrors = () => {
        for (const e of errors) {
            const p = document.createElement('p');
            p.className = 'muted small';
            p.textContent = `${e.addon || 'Addon'}: ${addonFailureMessage(e.error)}`;
            box.append(p);
        }
    };

    // Android sem sessão Compose mantém compatibilidade com a Activity isolada.
    if (/Android/i.test(navigator.userAgent)) {
        const payload = JSON.stringify({
            heading: 'Fontes',
            title: String(label || 'Título').slice(0, 160),
            retryLabel: 'Buscar fontes novamente',
            errorCount: Math.min(errors.length, 100),
            message: streams.length ? '' : emptySourcesMessage,
            options: streams.slice(0, 200).map((stream) => ({
                name: String(stream.name || stream.addonName || 'Fonte').slice(
                    0,
                    120,
                ),
                title: String(stream.title || '').slice(0, 180),
                addon: String(stream.addonName || '').slice(0, 80),
                note: String(stream.note || '').slice(0, 180),
                playable: Boolean(
                    stream.url ||
                        stream.infoHash ||
                        stream.hash ||
                        String(stream.url || '').startsWith('magnet:?'),
                ),
                external: isWebUrl(stream.externalUrl),
            })),
        });
        try {
            const selection = await call(
                'plugin:exoplayer|open_compose_streams',
                { payload },
            );
            if (
                seq !== streamsSeq ||
                (expectedSessionContext && !isCurrentComposeEvent(expectedSessionContext))
            ) return;
            if (selection?.action === 'retry') {
                await loadStreams(kind, id, label, meta, expectedSessionContext);
                return;
            }
            if (!selection?.selected) return;
            const index = Number(selection.index);
            if (
                !Number.isInteger(index) ||
                index < 0 ||
                index >= Math.min(streams.length, 200)
            ) {
                logEvent('WARN', 'índice de fonte Compose inválido', {
                    source: 'native_ui',
                    component: 'compose_streams',
                    phase: 'selection_validation',
                    codeRef: 'web.app.compose_streams.invalid_index',
                });
                return;
            }
            const selectedStream = streams[index];
            if (
                selection.action === 'external' &&
                isWebUrl(selectedStream.externalUrl)
            ) {
                await openExternal(selectedStream.externalUrl);
            } else if (
                selection.action === 'play' &&
                (selectedStream.url ||
                    selectedStream.infoHash ||
                    selectedStream.hash)
            ) {
                if (isTorrentStream(selectedStream)) {
                    await openTorrentSource(
                        selectedStream,
                        label,
                        id,
                        meta,
                        subtitles || [],
                    );
                } else {
                    await play(
                        selectedStream,
                        label,
                        id,
                        meta,
                        subtitles || [],
                    );
                }
            }
        } catch (error) {
            logEvent('ERROR', 'seletor nativo de fontes falhou', {
                source: 'native_ui',
                component: 'compose_streams',
                phase: 'native_bridge_call',
                codeRef: 'web.app.compose_streams.open',
                telemetryReported: error?.telemetryReported === true,
            });
            toast('Não foi possível abrir as fontes nativas. Tente novamente.');
        }
        return;
    }

    if (!streams.length) {
        const message = document.createElement('p');
        message.className = 'muted';
        message.textContent = emptySourcesMessage;
        const retry = document.createElement('button');
        retry.type = 'button';
        retry.className = 'chip';
        retry.textContent = 'Buscar fontes novamente';
        retry.onclick = () => loadStreams(kind, id, label, meta);
        box.append(message, retry);
        showErrors();
        return;
    }

    const title = document.createElement('h3');
    title.textContent = 'Fontes';
    const refresh = document.createElement('button');
    refresh.type = 'button';
    refresh.className = 'chip small';
    refresh.textContent = '↻ Atualizar fontes';
    refresh.setAttribute('aria-label', 'Buscar fontes novamente nos addons');
    refresh.onclick = () => loadStreams(kind, id, label, meta);
    box.append(title, refresh);

    // Barra de filtro e ordenação (só aparece com 3 ou mais fontes, como no dxbi).
    const ui = {
        sort: 'default',
        quality: [],
        lang: [],
        addon: [],
        hdr: [],
        source: [],
    };
    const bar = document.createElement('div');
    bar.className = 'stream-bar';
    const list = document.createElement('div');
    list.className = 'stream-list';
    box.append(bar, list);
    const primary = document.createElement('button');
    primary.className = 'primary-play';
    primary.textContent = '▶ Assistir';
    primary.setAttribute('aria-label', 'Ir para as opções de reprodução');
    primary.onclick = () => {
        const firstPlayable = list.querySelector('.stream:not(.disabled)');
        if (!firstPlayable) return;
        firstPlayable.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
        firstPlayable.focus({ preventScroll: true });
    };
    box.prepend(primary);

    const groups = {
        quality: {
            label: 'Qualidade',
            values: [
                ...new Set(streams.map((s) => qualityLabel(streamText(s)))),
            ],
            name: (v) => v,
        },
        lang: {
            label: 'Idioma',
            values: [
                ...new Set(streams.map((s) => torrentLanguage(streamText(s)))),
            ],
            name: (v) => STREAM_LANG[v] || v,
        },
        addon: {
            label: 'Addon',
            values: [
                ...new Set(
                    streams.map((s) => str(s.addonName)).filter(Boolean),
                ),
            ],
            name: (v) => v,
        },
        hdr: {
            label: 'Vídeo',
            values: [
                ...new Set(
                    streams.map((s) =>
                        window.CineHubLib.streamHdrLabel(streamText(s)),
                    ),
                ),
            ],
            name: (v) => v,
        },
        source: {
            label: 'Origem',
            values: [
                ...new Set(
                    streams.map((s) =>
                        window.CineHubLib.streamSourceLabel(streamText(s)),
                    ),
                ),
            ],
            name: (v) => v,
        },
    };
    const paintBar = () => {
        const total = streams.length;
        const shown = sortStreamsBy(filterStreams(streams, ui), ui.sort).length;
        const chips = Object.entries(groups)
            .filter(([, g]) => g.values.length > 1)
            .map(
                ([key, g]) =>
                    `<div class="stream-group"><span class="small muted">${esc(g.label)}</span>${g.values
                        .map(
                            (v) =>
                                `<button type="button" class="chip small${ui[key].includes(v) ? ' on' : ''}" data-group="${key}" data-value="${esc(v)}" aria-pressed="${ui[key].includes(v)}">${esc(g.name(v))}</button>`,
                        )
                        .join('')}</div>`,
            )
            .join('');
        const anyFilter =
            ui.quality.length ||
            ui.lang.length ||
            ui.addon.length ||
            ui.hdr.length ||
            ui.source.length ||
            ui.sort !== 'default';
        bar.innerHTML = `
      <div class="stream-tools">
        <label class="small muted">Ordenar
          <select id="stream-sort">${STREAM_SORTS.map(([v, l]) => `<option value="${v}"${ui.sort === v ? ' selected' : ''}>${esc(l)}</option>`).join('')}</select>
        </label>
        <span class="small muted">${shown === total ? `${total} fontes` : `${shown} de ${total}`}</span>
        ${anyFilter ? '<button type="button" class="chip small" data-reset="1">Limpar</button>' : ''}
      </div>
      ${chips}`;
        bar.hidden = total < 3;
        paintList(sortStreamsBy(filterStreams(streams, ui), ui.sort));
    };
    bar.addEventListener('change', (e) => {
        if (e.target.id === 'stream-sort') {
            ui.sort = e.target.value;
            paintBar();
        }
    });
    bar.addEventListener('click', (e) => {
        const btn = e.target.closest('button');
        if (!btn) return;
        if (btn.dataset.reset) {
            Object.assign(ui, {
                sort: 'default',
                quality: [],
                lang: [],
                addon: [],
                hdr: [],
                source: [],
            });
        } else if (btn.dataset.group) {
            const set = new Set(ui[btn.dataset.group]);
            set.has(btn.dataset.value)
                ? set.delete(btn.dataset.value)
                : set.add(btn.dataset.value);
            ui[btn.dataset.group] = [...set];
        } else return;
        paintBar();
    });

    const paintList = (shown) => {
        list.innerHTML = '';
        if (!shown.length) {
            list.innerHTML = '';
            const message = document.createElement('p');
            message.className = 'muted small';
            message.textContent =
                'Nenhuma fonte corresponde aos filtros selecionados.';
            const clear = document.createElement('button');
            clear.type = 'button';
            clear.className = 'chip';
            clear.textContent = 'Limpar filtros e mostrar todas';
            clear.onclick = () => {
                Object.assign(ui, {
                    sort: 'default',
                    quality: [],
                    lang: [],
                    addon: [],
                    hdr: [],
                    source: [],
                });
                paintBar();
            };
            list.append(message, clear);
            primary.hidden = true;
            return;
        }
        primary.hidden = !shown.some((s) => isPlayable(s));
        for (const s of shown) {
            const playable = isPlayable(s);
            const b = document.createElement('button');
            b.className = 'stream' + (playable ? '' : ' disabled');
            b.disabled = !playable;
            const details = [s.addonName, s.note].filter(Boolean).join(' · ');
            b.innerHTML = `
        <strong>${esc(s.name || s.addonName)}</strong>
        <span>${esc((s.title || '').replace(/\n/g, ' · '))}</span>
        <em class="muted small">${esc(details)}</em>`;
            if (playable && (isTorrentStream(s) || s.url)) {
                b.onclick = async () => {
                    if (isTorrentStream(s)) {
                        await openTorrentSource(
                            s,
                            label,
                            id,
                            meta,
                            subtitles || [],
                        );
                        return;
                    }
                    await play(s, label, id, meta, subtitles || []);
                };
            } else if (isWebUrl(s.externalUrl)) {
                b.onclick = () => openExternal(s.externalUrl);
            }
            list.append(b);
        }
    };
    const isPlayable = (s) =>
        Boolean(
            s.url ||
                s.externalUrl ||
                s.infoHash ||
                s.hash ||
                String(s.url || '').startsWith('magnet:?'),
        );

    paintBar();
    showErrors();
}

// ---------- Cartão de prévia ----------
// Ao passar o mouse (ou focar com o controle remoto) sobre um título, abre um cartão com fundo,
// nota, dados e botões. Adaptado do cartão de prévia do dxbi.plugin.js (dx.bi, GPL-3.0-or-later),
// sem o efeito de empurrar os vizinhos. Fecha ao sair do cartão e da prévia.
const preview = {
    el: null,
    card: null,
    openTimer: null,
    closeTimer: null,
    token: 0,
};
const previewMeta = new Map();

function cardTarget(card) {
    const match = /^#\/detail\/([^/]+)\/([^/]+?)(?:\/(anime))?$/.exec(
        card.getAttribute('href') || '',
    );
    if (!match) return null;
    return {
        kind: decodeURIComponent(match[1]),
        id: decodeURIComponent(match[2]),
        ...(match[3] === 'anime' ? { catalogKind: 'anime' } : {}),
    };
}

function loadPreviewMeta(kind, id) {
    const key = `${kind}:${id}`;
    if (!previewMeta.has(key)) {
        previewMeta.set(
            key,
            call('meta', { kind, id })
                .then((r) => r.meta || null)
                .catch(() => null),
        );
    }
    return previewMeta.get(key);
}

function ensurePreviewEl() {
    if (preview.el) return preview.el;
    const el = document.createElement('div');
    el.className = 'preview-card';
    el.setAttribute('role', 'dialog');
    el.setAttribute('aria-label', 'Prévia do título');
    el.addEventListener('pointerenter', () => clearTimeout(preview.closeTimer));
    el.addEventListener('pointerleave', (e) => {
        if (e.pointerType !== 'touch') schedulePreviewClose();
    });
    el.addEventListener('focusout', (e) => {
        const next = e.relatedTarget;
        if (
            !el.contains(next) &&
            !(preview.card && preview.card.contains(next))
        )
            schedulePreviewClose();
    });
    document.body.append(el);
    preview.el = el;
    return el;
}

function schedulePreviewClose(delay = 180) {
    clearTimeout(preview.openTimer);
    clearTimeout(preview.closeTimer);
    preview.closeTimer = setTimeout(closePreview, delay);
}

function closePreview() {
    clearTimeout(preview.openTimer);
    clearTimeout(preview.closeTimer);
    preview.token++;
    preview.card = null;
    if (preview.el) preview.el.classList.remove('is-open');
}

// Fica sobre o cartaz; se não couber em cima, vai para baixo, sem sair da tela.
function positionPreview(el, card) {
    const r = card.getBoundingClientRect();
    const width = Math.min(340, window.innerWidth - 24);
    const left = Math.max(
        12,
        Math.min(
            r.left + r.width / 2 - width / 2,
            window.innerWidth - width - 12,
        ),
    );
    const height = el.offsetHeight || 260;
    let top = r.top - height - 10;
    if (top < 72) top = r.bottom + 10;
    top = Math.max(12, Math.min(top, window.innerHeight - height - 12));
    el.style.width = `${width}px`;
    el.style.left = `${Math.round(left)}px`;
    el.style.top = `${Math.round(top)}px`;
}

function paintPreview(el, card, target, meta) {
    const titleEl = card.querySelector('.title');
    const name = meta.name || (titleEl ? titleEl.textContent : '');
    const poster = card.querySelector('.poster-img')?.getAttribute('src') || '';
    const bg = isWebUrl(meta.background)
        ? meta.background
        : isWebUrl(meta.poster)
          ? meta.poster
          : poster;
    const year =
        meta.releaseInfo ||
        card.querySelector('.card .small, .small')?.textContent ||
        '';
    const facts = [
        meta.imdbRating
            ? `<span class="rating">IMDb ${esc(meta.imdbRating)}</span>`
            : '',
        year ? `<span>${esc(year)}</span>` : '',
        meta.runtime ? `<span>${esc(meta.runtime)}</span>` : '',
        typeLabel(target.kind)
            ? `<span>${esc(typeLabel(target.kind))}</span>`
            : '',
    ]
        .filter(Boolean)
        .join('');
    const genres = (meta.genres || []).slice(0, 3);
    const animeContext = target.catalogKind === 'anime' ? '/anime' : '';
    const href = `#/detail/${esc(target.kind)}/${encodeURIComponent(target.id)}${animeContext}`;
    el.innerHTML = `
    <div class="preview-media" style="background-image: ${cssUrl(bg)}">
      <div class="preview-name">${esc(name)}</div>
    </div>
    <div class="preview-body">
      <div class="preview-facts">${facts}</div>
      ${meta.description ? `<p class="preview-desc">${esc(meta.description)}</p>` : ''}
      ${genres.length ? `<div class="preview-genres">${genres.map((g) => `<span>${esc(g)}</span>`).join('')}</div>` : ''}
      <div class="preview-actions">
        <a class="btn-link btn-light" href="${href}">▶ Assistir</a>
        <a class="btn-link btn-grey" href="${href}">ⓘ Mais informações</a>
      </div>
    </div>`;
}

async function openPreview(card) {
    const target = cardTarget(card);
    if (!target) return;
    const token = ++preview.token;
    preview.card = card;
    const el = ensurePreviewEl();
    paintPreview(el, card, target, {});
    positionPreview(el, card);
    el.classList.add('is-open');
    const meta = (await loadPreviewMeta(target.kind, target.id)) || {};
    if (token !== preview.token || !card.isConnected) return;
    paintPreview(el, card, target, meta);
    positionPreview(el, card);
}

view.addEventListener('pointerover', (e) => {
    if (e.pointerType === 'touch') return;
    const card = e.target.closest('.card');
    if (!card) return;
    clearTimeout(preview.closeTimer);
    if (card === preview.card) return;
    clearTimeout(preview.openTimer);
    preview.openTimer = setTimeout(() => openPreview(card), 450);
});
view.addEventListener('pointerout', (e) => {
    if (e.pointerType === 'touch') return;
    const card = e.target.closest('.card');
    if (!card) return;
    if (
        e.relatedTarget &&
        (card.contains(e.relatedTarget) ||
            preview.el?.contains(e.relatedTarget))
    )
        return;
    clearTimeout(preview.openTimer);
    if (preview.card === card) schedulePreviewClose();
});
// A prévia permanece exclusiva do ponteiro (desktop). Não abre ao focar com controle remoto,
// evitando a mini janela sobre os cartazes na navegação da Google TV.
// Rolagem (inclusive a dos trilhos, que o controle remoto usa): o cartão acompanha o título.
view.addEventListener(
    'scroll',
    () => {
        if (preview.card && preview.el?.classList.contains('is-open'))
            positionPreview(preview.el, preview.card);
    },
    { capture: true, passive: true },
);
window.addEventListener(
    'scroll',
    () => {
        if (preview.card && preview.el?.classList.contains('is-open'))
            positionPreview(preview.el, preview.card);
    },
    { passive: true },
);
window.addEventListener('hashchange', closePreview);

// ---------- Player (Video.js, com HLS embutido) ----------

// Codecs e contêineres que o WebView do aparelho aceita. canPlayType responde
// '', 'maybe' ou 'probably'; o resultado é guardado como booleano.
const CODEC_TESTS = {
    h264: 'video/mp4; codecs="avc1.640028"',
    hevc: 'video/mp4; codecs="hvc1.1.6.L120.B0"',
    vp9: 'video/webm; codecs="vp09.00.41.08"',
    av1: 'video/mp4; codecs="av01.0.08M.08"',
    mkv: 'video/x-matroska',
    ts: 'video/mp2t',
};
const playbackSupport = {};
(function probeContainers() {
    const probe = document.createElement('video');
    for (const [k, type] of Object.entries(CODEC_TESTS)) {
        playbackSupport[k] = {
            supported: probe.canPlayType(type) !== '',
            hardware: null,
        };
    }
})();

// Pergunta ao sistema se a decodificação de cada codec é eficiente (geralmente, por hardware).
// É uma estimativa do WebView: o app não consegue forçar o hardware, só saber se ele existe.
async function probeHardwareDecode() {
    if (!navigator.mediaCapabilities?.decodingInfo) return;
    for (const k of ['h264', 'hevc', 'vp9', 'av1']) {
        try {
            const r = await navigator.mediaCapabilities.decodingInfo({
                type: 'file',
                video: {
                    contentType: CODEC_TESTS[k],
                    width: 1920,
                    height: 1080,
                    bitrate: 8000000,
                    framerate: 30,
                },
            });
            playbackSupport[k] = {
                supported: r.supported,
                hardware: r.powerEfficient,
            };
        } catch {
            playbackSupport[k] = {
                supported: playbackSupport[k].supported,
                hardware: null,
            };
        }
    }
}
probeHardwareDecode();

// Tipo do arquivo a partir da URL ou do tipo informado pela fonte.
function formatOf(src, mime) {
    if (mime) return mime;
    const path = String(src || '')
        .split('?')[0]
        .toLowerCase();
    if (/\.mkv$/.test(path)) return 'video/x-matroska';
    if (/\.ts$/.test(path)) return 'video/mp2t';
    if (/\.(avi|mpe?g)$/.test(path)) return 'video/x-msvideo';
    if (/\.m3u8$/.test(path)) return 'application/x-mpegURL';
    return '';
}

// Mensagem que explica o erro de reprodução, com base no código do MediaError.
function describePlaybackError(err, src, mime) {
    const code = err?.code;
    const format = formatOf(src, mime);
    if (code === 2)
        return 'Falha de rede ao baixar o vídeo. Verifique a conexão e tente de novo.';
    if (code === 3) {
        const hw =
            playbackSupport.hevc?.hardware === false
                ? ' Este aparelho não decodifica H.265 por hardware.'
                : '';
        return `O aparelho não conseguiu decodificar este vídeo (codec sem suporte ou arquivo danificado).${hw} Tente outra fonte.`;
    }
    if (code === 4) {
        if (format === 'video/x-matroska')
            return 'O player do aparelho não toca MKV. Escolha uma fonte MP4 ou WebM.';
        if (format === 'video/mp2t')
            return 'O player do aparelho não toca MPEG-TS. Escolha uma fonte MP4 ou WebM.';
        if (format === 'video/x-msvideo' || format === 'video/mpeg')
            return 'O player do aparelho não toca AVI/MPEG. Escolha uma fonte MP4 ou WebM.';
        return 'Formato ou codec não suportado por este aparelho. Tente outra fonte.';
    }
    return 'Não foi possível tocar esta fonte. Tente outra.';
}

// Android/Tauri usa exclusivamente Media3/ExoPlayer. O app.js ainda declara helpers
// compartilhados com o player web, então o host Compose recebe um adapter inerte
// em vez de instanciar Video.js (que nem sequer é baixado nesse caminho).
const vjsPlayer = window.__CINEHUB_NATIVE_COMPOSE_HOST__
    ? {
          on() {},
          off() {},
          one() {},
          src() {},
          play: () => Promise.resolve(),
          textTracks: () => [],
          removeRemoteTextTrack() {},
          addRemoteTextTrack() {},
          currentTime: () => 0,
          duration: () => 0,
          pause() {},
          paused: () => true,
          error: () => null,
      }
    : videojs(video, {
          controls: true,
          fluid: true,
          preload: 'auto',
          playsinline: true,
          playbackRates: [0.5, 0.75, 1, 1.25, 1.5, 2],
      });
let current = null; // { id, label, meta, stream, subs } da fonte em reprodução
let activeTorrentToken = null; // sessão torrent vinculada à reprodução atual
let playSeq = 0; // muda a cada fonte; legendas de fontes antigas são descartadas
let blobUrls = [];
let lastSave = 0;
let resumeHandler = null; // retomada da posição salva no próximo loadedmetadata

// Android usa ExoPlayer. No Windows, a reprodução é sempre feita pelo player HTML5
// dentro do WebView2; evita abrir uma janela externa do mpv e mantém os controles do CineHub.
const IS_ANDROID = /Android/i.test(navigator.userAgent);

function showAndroidComposeUnavailable(message) {
    if (!IS_ANDROID || !IS_TAURI) return;
    document.body.classList.remove(
        'android-compose-native-pending',
        'android-compose-native-active',
    );
    document.body.classList.add('android-compose-unavailable');

    let panel = document.getElementById('android-compose-fatal');
    if (!panel) {
        panel = document.createElement('main');
        panel.id = 'android-compose-fatal';
        panel.setAttribute('role', 'alert');

        const title = document.createElement('h1');
        title.textContent = 'Interface nativa indisponível';
        const description = document.createElement('p');
        description.id = 'android-compose-fatal-message';
        const retry = document.createElement('button');
        retry.type = 'button';
        retry.textContent = 'Reiniciar CineHub';
        retry.addEventListener('click', () => window.location.reload());

        panel.append(title, description, retry);
        document.body.append(panel);
    }

    const description = document.getElementById(
        'android-compose-fatal-message',
    );
    if (description) description.textContent = message;
}

function markAndroidComposeActive() {
    if (!IS_ANDROID || !IS_TAURI) return;
    document.body.classList.remove(
        'android-compose-native-pending',
        'android-compose-unavailable',
    );
    document.body.classList.add('android-compose-native-active');
    document.getElementById('android-compose-fatal')?.remove();
}

const UPDATE_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000;
const ANDROID_UPDATE_CHANNEL_KEY = 'androidUpdateChannel';
const ANDROID_UPDATE_PENDING_KEY = 'androidUpdatePendingRelease';
const getAndroidUpdateChannel = () =>
    store.get(ANDROID_UPDATE_CHANNEL_KEY, 'stable') === 'beta'
        ? 'beta'
        : 'stable';
const androidUpdateLastCheckKey = (channel) =>
    `androidUpdateLastCheckAt:${channel}`;
const androidUpdatePendingKey = (channel) =>
    `${ANDROID_UPDATE_PENDING_KEY}:${channel}`;
let selectedAndroidUpdateChannel = getAndroidUpdateChannel();
let pendingAndroidUpdate = store.get(
    androidUpdatePendingKey(selectedAndroidUpdateChannel),
    null,
);
if (
    !pendingAndroidUpdate ||
    typeof pendingAndroidUpdate !== 'object' ||
    !pendingAndroidUpdate.updateAvailable
)
    pendingAndroidUpdate = null;
let androidUpdateInstallInProgress = false;
let androidUpdateProgress = null;
let androidUpdateProgressUnlisten = null;
let androidUpdateProgressRefreshAt = 0;
let composeUpdateDiagnosticCache = '';
let composeUpdateDiagnosticCached = false;
let composeTorrentStatsCache = null;
let androidUpdateStatusOverride = '';
let androidUpdatePermissionRequired = false;
let lastAndroidUpdateResult = null;
let androidUpdateCheckError = '';
let androidUpdateChecking = false;
let androidUpdateCheckPromise = null;
let androidUpdateCheckPromiseChannel = '';
let refreshAndroidUpdateUi = null;

// Segue o EditalRadar: verifica silenciosamente na inicialização e limita a
// consulta automática a uma vez por janela de seis horas. A verificação manual
// sempre ignora o intervalo. Nunca baixa ou instala sem ação do usuário.
async function listenAndroidUpdaterProgress() {
    const listen = window.__TAURI__?.event?.listen;
    if (typeof listen !== 'function' || androidUpdateProgressUnlisten) return;
    try {
        androidUpdateProgressUnlisten = await listen(
            'plugin:android-updater|download-progress',
            (event) => {
                const payload =
                    event?.payload && typeof event.payload === 'object'
                        ? event.payload
                        : {};
                const downloadedBytes = Math.max(
                    0,
                    Number(payload.downloadedBytes) || 0,
                );
                const totalBytes = Math.max(0, Number(payload.totalBytes) || 0);
                const percent =
                    totalBytes > 0
                        ? Math.max(
                              0,
                              Math.min(
                                  100,
                                  Math.floor(
                                      (downloadedBytes * 100) / totalBytes,
                                  ),
                              ),
                          )
                        : null;
                androidUpdateProgress = {
                    downloadedBytes,
                    totalBytes,
                    percent,
                    assetName: String(payload.assetName || '').slice(0, 120),
                    phase: ['download', 'verify', 'ready'].includes(
                        payload.phase,
                    )
                        ? payload.phase
                        : 'download',
                };
                const now = Date.now();
                if (
                    window.CineHubNative?.currentScreen === 'settings' &&
                    (now - androidUpdateProgressRefreshAt >= 180 ||
                        percent === 100)
                ) {
                    androidUpdateProgressRefreshAt = now;
                    void loadComposeSettings('', {
                        refreshDiagnostics: false,
                        refreshTorrentStats: false,
                    });
                }
            },
        );
    } catch (error) {
        logEvent(
            'WARN',
            'não foi possível acompanhar o progresso do atualizador Android',
            {
                source: 'application_log',
                operation: 'updater',
                component: 'android_updater',
                phase: 'progress_listener',
                codeRef: 'web.app.compose_updater.progress_listener',
                errorType: error?.name,
            },
        );
    }
}
void listenAndroidUpdaterProgress();

async function checkAndroidUpdate({
    manual = false,
    channel = selectedAndroidUpdateChannel,
} = {}) {
    if (!IS_ANDROID) return null;
    if (channel !== 'stable' && channel !== 'beta')
        throw new Error('Canal de atualização inválido.');
    if (navigator.onLine === false) {
        if (manual)
            throw new Error(
                'Conecte-se à internet para verificar atualizações.',
            );
        return null;
    }

    const lastCheck = Number(store.get(androidUpdateLastCheckKey(channel), 0));
    const now = Date.now();
    if (
        !manual &&
        lastCheck > 0 &&
        now >= lastCheck &&
        now - lastCheck < UPDATE_CHECK_INTERVAL_MS
    ) {
        return null;
    }
    if (
        androidUpdateCheckPromise &&
        androidUpdateCheckPromiseChannel === channel
    ) {
        return androidUpdateCheckPromise;
    }

    androidUpdateChecking = true;
    androidUpdateCheckError = '';
    refreshAndroidUpdateUi?.();
    const operation = (async () => {
        const result = await call('plugin:android-updater|checkUpdate', {
            channel,
        });
        store.set(androidUpdateLastCheckKey(channel), Date.now());
        if (channel === selectedAndroidUpdateChannel) {
            lastAndroidUpdateResult = result;
            pendingAndroidUpdate = result.updateAvailable ? result : null;
            store.set(androidUpdatePendingKey(channel), pendingAndroidUpdate);
        }
        return result;
    })();
    androidUpdateCheckPromise = operation;
    androidUpdateCheckPromiseChannel = channel;

    try {
        return await operation;
    } catch (error) {
        if (channel === selectedAndroidUpdateChannel) {
            androidUpdateCheckError = error.message || String(error);
        }
        throw error;
    } finally {
        if (androidUpdateCheckPromise === operation) {
            androidUpdateChecking = false;
            androidUpdateCheckPromise = null;
            androidUpdateCheckPromiseChannel = '';
            refreshAndroidUpdateUi?.();
        }
    }
}
const DESKTOP_UPDATE_CHANNEL_KEY = 'desktopUpdateChannel';
function getDesktopUpdateChannel() {
    return store.get(DESKTOP_UPDATE_CHANNEL_KEY, 'stable') === 'beta'
        ? 'beta'
        : 'stable';
}

async function checkDesktopUpdateOnStartup() {
    if (IS_ANDROID || !IS_TAURI || navigator.onLine === false) return;
    const channel = getDesktopUpdateChannel();
    const storageKey = `desktopUpdateLastCheckAt:${channel}`;
    const lastCheck = Number(store.get(storageKey, 0));
    const now = Date.now();
    if (
        lastCheck > 0 &&
        now >= lastCheck &&
        now - lastCheck < UPDATE_CHECK_INTERVAL_MS
    )
        return;

    try {
        const update = await call('check_desktop_update', { channel });
        store.set(storageKey, Date.now());
        if (update) {
            const channelLabel = channel === 'beta' ? 'Beta' : 'Estável';
            toast(
                `CineHub ${update.version} (${channelLabel}) está disponível. Abra Configurações → Atualizações para revisar e instalar.`,
                7000,
            );
        }
    } catch (error) {
        logEvent(
            'WARN',
            'verificação automática de atualização desktop falhou',
            {
                source: 'application_log',
                operation: 'updater',
                component: 'desktop_updater',
                phase: 'updater_check_release',
                codeRef: 'web.app.desktop_updater.check_update',
                errorType: error?.name,
            },
        );
    }
}

const IS_WINDOWS = /Windows/i.test(navigator.userAgent);

// Baixa todas as legendas externas para que o usuário escolha no ExoPlayer.
async function subtitlePayload(stream, subs) {
    const selected = pickSubtitles(stream, subs).slice(0, 8);
    const tracks = await Promise.all(
        selected.map(async (sub) => {
            try {
                const vtt = await call('subtitle', { url: sub.url });
                const bytes = new TextEncoder().encode(vtt);
                let binary = '';
                for (const b of bytes) binary += String.fromCharCode(b);
                return {
                    data: btoa(binary),
                    language: sub.language,
                    label: sub.label,
                    isDefault: sub.isDefault,
                };
            } catch (e) {
                console.warn(
                    'legenda indisponível para o player nativo:',
                    sub.label,
                    e,
                );
                return null;
            }
        }),
    );
    return JSON.stringify(tracks.filter(Boolean));
}

// Texto legível para erros vindos do Tauri/plugins (que podem ser strings ou objetos).
function describeError(e) {
    if (typeof e === 'string') return e;
    if (e && typeof e.message === 'string') return e.message;
    try {
        return JSON.stringify(e);
    } catch {
        return String(e);
    }
}

// Motivo da última falha do player nativo (mostrado se o player web também não tocar).
let nativeFailure = null;
let nativePlayerActive = false;
let nativePlayerCompositionActive = false;
let nativeStateUnlisten = null;
let nativeSeeking = false;
let nativePlayerState = null;
let nativeTrackRestorePending = { audio: true, subtitle: true };
let nativeFullscreen = false;
let nativeControlsHideTimer = null;
let nativeKeyboardInteraction = false;
const NATIVE_CONTROLS_IDLE_MS = 2800;
const nativeControls = $('#native-controls');
const nativeSeek = $('#native-seek');

function showNativeControls(fromKeyboard = false) {
    if (!nativePlayerCompositionActive) return;
    nativeKeyboardInteraction = fromKeyboard;
    if (nativeControlsHideTimer !== null) clearTimeout(nativeControlsHideTimer);
    nativeControlsHideTimer = null;
    if (document.body.classList.contains('native-controls-idle')) {
        document.body.classList.remove('native-controls-idle');
        void syncNativePlayerGeometry();
    }
    nativeControlsHideTimer = setTimeout(() => {
        nativeControlsHideTimer = null;
        if (!nativePlayerCompositionActive) return;
        if (
            nativeKeyboardInteraction &&
            player.contains(document.activeElement)
        )
            return;
        document.body.classList.add('native-controls-idle');
        void syncNativePlayerGeometry();
    }, NATIVE_CONTROLS_IDLE_MS);
}

player.addEventListener('pointermove', () => showNativeControls(false));
player.addEventListener('pointerdown', () => showNativeControls(false));
player.addEventListener('keydown', () => showNativeControls(true));

function formatNativeTime(seconds) {
    const safe = Math.max(0, Math.floor(Number(seconds) || 0));
    const hours = Math.floor(safe / 3600);
    const minutes = Math.floor((safe % 3600) / 60);
    const remainder = safe % 60;
    return hours
        ? `${hours}:${String(minutes).padStart(2, '0')}:${String(remainder).padStart(2, '0')}`
        : `${minutes}:${String(remainder).padStart(2, '0')}`;
}

function nativeTrackLabel(track, index) {
    const parts = [
        track.title,
        track.language?.toUpperCase(),
        track.codec,
    ].filter((value) => typeof value === 'string' && value.trim());
    if (track.external) parts.push('externa');
    return parts.length ? parts.join(' · ') : `Faixa ${index + 1}`;
}

function updateNativeTrackSelectors(state) {
    const sync = (selectId, controlId, source, kind) => {
        const select = $(`#${selectId}`);
        const control = $(`#${controlId}`);
        const tracks = Array.isArray(source) ? source : [];
        const visible = tracks.length > 0;
        const wasHidden = control.hidden;
        control.hidden = !visible;
        let layoutChanged = wasHidden !== control.hidden;

        const signature = JSON.stringify(
            tracks.map((track) => [
                track.id,
                track.title,
                track.language,
                track.codec,
                track.external,
            ]),
        );
        if (select.dataset.trackSignature !== signature) {
            const options = [];
            if (kind === 'subtitle') options.push(new Option('Desativada', ''));
            tracks.forEach((track, index) => {
                options.push(
                    new Option(
                        nativeTrackLabel(track, index),
                        String(track.id),
                    ),
                );
            });
            select.replaceChildren(...options);
            select.dataset.trackSignature = signature;
            layoutChanged = true;
        }

        const active = tracks.find((track) => track.selected === true);
        const selectedValue = active
            ? String(active.id)
            : kind === 'subtitle'
              ? ''
              : String(tracks[0]?.id ?? '');
        if (select.value !== selectedValue) select.value = selectedValue;
        return layoutChanged;
    };

    const audioChanged = sync(
        'native-audio-track',
        'native-audio-track-control',
        state.audioTracks,
        'audio',
    );
    const subtitlesChanged = sync(
        'native-subtitle-track',
        'native-subtitle-track-control',
        state.subtitleTracks,
        'subtitle',
    );
    return audioChanged || subtitlesChanged;
}

function restoreNativeTrackPreferences(state) {
    const audioTracks = Array.isArray(state.audioTracks)
        ? state.audioTracks
        : [];
    if (nativeTrackRestorePending.audio && audioTracks.length) {
        const preferred = store.get('playerAudioLanguage', '');
        if (!preferred) nativeTrackRestorePending.audio = false;
        else {
            const match = nativeTrackForLanguage(audioTracks, preferred);
            if (match) {
                nativeTrackRestorePending.audio = false;
                const active = audioTracks.find(
                    (track) => track.selected === true,
                );
                if (match.id !== active?.id)
                    void sendNativePlayerControl('select-audio', match.id);
            }
        }
    }

    const subtitleTracks = Array.isArray(state.subtitleTracks)
        ? state.subtitleTracks
        : [];
    if (nativeTrackRestorePending.subtitle && subtitleTracks.length) {
        const disabled =
            store.get('playerSubtitlesDisabled', false) === true ||
            subPref() === 'off';
        if (disabled) {
            nativeTrackRestorePending.subtitle = false;
            if (subtitleTracks.some((track) => track.selected === true)) {
                void sendNativePlayerControl('select-subtitle');
            }
        } else {
            const preferred =
                store.get('playerSubtitleLanguage', '') || subPref();
            if (!preferred) nativeTrackRestorePending.subtitle = false;
            else {
                const match = nativeTrackForLanguage(subtitleTracks, preferred);
                if (match) {
                    nativeTrackRestorePending.subtitle = false;
                    const active = subtitleTracks.find(
                        (track) => track.selected === true,
                    );
                    if (match.id !== active?.id)
                        void sendNativePlayerControl(
                            'select-subtitle',
                            match.id,
                        );
                }
            }
        }
    }
}

function updateNativePlayerState(state) {
    if (!state || !nativePlayerCompositionActive) return;
    nativePlayerState = { ...state };
    if (updateNativeTrackSelectors(state)) void syncNativePlayerGeometry();
    restoreNativeTrackPreferences(state);
    const position = Math.max(0, Number(state.positionMs) / 1000 || 0);
    const duration = Math.max(0, Number(state.durationMs) / 1000 || 0);
    nativePlayerState = {
        ...nativePlayerState,
        ...state,
        positionSeconds: position,
        durationSeconds: duration,
    };
    nativeSeek.max = String(Math.max(1, duration));
    if (!nativeSeeking)
        nativeSeek.value = String(Math.min(position, duration || position));
    $('#native-current-time').textContent = formatNativeTime(position);
    $('#native-duration').textContent = formatNativeTime(duration);
    const paused = state.paused === true;
    const playButton = $('#native-play-pause');
    playButton.textContent = paused ? 'Reproduzir' : 'Pausar';
    playButton.setAttribute('aria-label', paused ? 'Reproduzir' : 'Pausar');
    playButton.title = paused ? 'Reproduzir' : 'Pausar';
    const muted = state.muted === true;
    const muteButton = $('#native-mute');
    muteButton.textContent = muted ? 'Ativar som' : 'Silenciar';
    muteButton.setAttribute('aria-label', muted ? 'Ativar som' : 'Silenciar');
    muteButton.title = muted ? 'Ativar som' : 'Silenciar';
    $('#native-volume').value = String(
        Math.max(0, Math.min(100, Number(state.volume) || 0)),
    );
    saveProgress(false, { t: position, duration });
    updateSkipAt(position);
}

async function listenNativePlayerState() {
    const listen = window.__TAURI__?.event?.listen;
    if (typeof listen !== 'function') return;
    try {
        nativeStateUnlisten = await listen('player-state', (event) => {
            updateNativePlayerState(event?.payload || event);
        });
    } catch (error) {
        logEvent(
            'WARN',
            `não consegui receber estado do libmpv: ${describeError(error)}`,
            { telemetryReported: error?.telemetryReported === true },
        );
    }
}

function stopNativePlayerStateListener() {
    if (typeof nativeStateUnlisten === 'function') {
        nativeStateUnlisten();
        nativeStateUnlisten = null;
    }
    nativePlayerState = null;
    nativeTrackRestorePending = { audio: false, subtitle: false };
    nativeSeeking = false;
    for (const [controlId, selectId] of [
        ['native-audio-track-control', 'native-audio-track'],
        ['native-subtitle-track-control', 'native-subtitle-track'],
    ]) {
        $(`#${controlId}`).hidden = true;
        const select = $(`#${selectId}`);
        select.replaceChildren();
        delete select.dataset.trackSignature;
    }
}

async function sendNativePlayerControl(action, value) {
    if (!nativePlayerCompositionActive) return false;
    const args = { action };
    if (value !== undefined) args.value = value;
    try {
        await call('player_control', args);
        return true;
    } catch (error) {
        logEvent(
            'WARN',
            `comando do player falhou (${action}): ${describeError(error)}`,
            { telemetryReported: error?.telemetryReported === true },
        );
        toast(`Não consegui controlar a reprodução: ${describeError(error)}`);
        return false;
    }
}

$('#native-rewind').onclick = () =>
    sendNativePlayerControl('seek-relative', -10);
$('#native-forward').onclick = () =>
    sendNativePlayerControl('seek-relative', 10);
$('#native-play-pause').onclick = () => sendNativePlayerControl('toggle-pause');
$('#native-mute').onclick = () => sendNativePlayerControl('toggle-mute');
$('#native-audio-track').addEventListener('change', (event) => {
    const id = Number(event.currentTarget.value);
    if (!Number.isSafeInteger(id) || id < 0) return;
    const track = nativePlayerState?.audioTracks?.find(
        (item) => item.id === id,
    );
    void sendNativePlayerControl('select-audio', id).then((success) => {
        if (success)
            store.set('playerAudioLanguage', nativeTrackLanguage(track));
    });
});
$('#native-subtitle-track').addEventListener('change', (event) => {
    const value = event.currentTarget.value;
    if (value === '') {
        void sendNativePlayerControl('select-subtitle').then((success) => {
            if (success) {
                store.set('playerSubtitlesDisabled', true);
                store.set('playerSubtitleLanguage', '');
            }
        });
        return;
    }
    const id = Number(value);
    if (!Number.isSafeInteger(id) || id < 0) return;
    const track = nativePlayerState?.subtitleTracks?.find(
        (item) => item.id === id,
    );
    void sendNativePlayerControl('select-subtitle', id).then((success) => {
        if (success) {
            store.set('playerSubtitlesDisabled', false);
            store.set('playerSubtitleLanguage', nativeTrackLanguage(track));
        }
    });
});

async function setNativeFullscreen(enabled, quiet = false) {
    if (!nativePlayerCompositionActive || nativeFullscreen === enabled)
        return false;
    try {
        await call('player_set_fullscreen', { enabled });
        nativeFullscreen = enabled;
        document.body.classList.toggle('native-player-fullscreen', enabled);
        const button = $('#native-fullscreen');
        button.textContent = enabled ? 'Sair da tela cheia' : 'Tela cheia';
        button.setAttribute(
            'aria-label',
            enabled ? 'Sair da tela cheia' : 'Tela cheia',
        );
        button.title = enabled ? 'Sair da tela cheia' : 'Tela cheia';
        button.setAttribute('aria-pressed', String(enabled));
        showNativeControls(false);
        await syncNativePlayerGeometry();
        return true;
    } catch (error) {
        logEvent('WARN', `alterar tela cheia falhou: ${describeError(error)}`, {
            telemetryReported: error?.telemetryReported === true,
        });
        if (!quiet)
            toast(`Não consegui alterar a tela cheia: ${describeError(error)}`);
        return false;
    }
}

$('#native-fullscreen').onclick = () => {
    void setNativeFullscreen(!nativeFullscreen);
};

nativeSeek.addEventListener('input', () => {
    nativeSeeking = true;
    $('#native-current-time').textContent = formatNativeTime(
        Number(nativeSeek.value),
    );
});
nativeSeek.addEventListener('change', () => {
    nativeSeeking = false;
    sendNativePlayerControl('seek-absolute', Number(nativeSeek.value));
});
$('#native-volume').addEventListener('change', (event) => {
    sendNativePlayerControl('set-volume', Number(event.currentTarget.value));
});

// Keep the UI state/listener lifecycle aligned with the backend's single native session.
let nativePlaybackQueue = Promise.resolve();
let nativePlaybackQueuePending = 0;

function playNative(stream, label, id, meta, subs, segments = []) {
    nativePlaybackQueuePending++;
    const playback = nativePlaybackQueue.then(() => {
        nativePlaybackQueuePending--;
        return playNativeSession(stream, label, id, meta, subs, segments);
    });
    nativePlaybackQueue = playback.then(
        () => undefined,
        () => undefined,
    );
    return playback;
}

async function playNativeSession(stream, label, id, meta, subs, segments = []) {
    skipSegs = segments;
    nativeFailure = null;
    const torrentToken = stream?.torrentToken || null;
    let completed = false;
    const nativePlaybackStartedAt = Date.now();
    const saved = store.get('progress', {})[id];
    const startMs = resumePosition(saved) * 1000;
    const compositionMode = IS_WINDOWS
        ? await call('player_composition_enabled').catch(() => false)
        : false;
    nativeControls.hidden = !compositionMode;
    nativePlayerCompositionActive = compositionMode;
    nativeTrackRestorePending = { audio: true, subtitle: true };
    nativeFullscreen = false;
    document.body.classList.remove(
        'native-player-fullscreen',
        'native-controls-idle',
    );
    $('#native-fullscreen').textContent = 'Tela cheia';
    $('#native-fullscreen').setAttribute('aria-label', 'Tela cheia');
    $('#native-fullscreen').title = 'Tela cheia';
    $('#native-fullscreen').setAttribute('aria-pressed', 'false');
    if (compositionMode) {
        showNativeControls(false);
        nativeSeek.value = '0';
        $('#native-current-time').textContent = '0:00';
        $('#native-duration').textContent = '0:00';
        $('#native-play-pause').textContent = 'Pausar';
        $('#native-mute').textContent = 'Silenciar';
        await listenNativePlayerState();
    }
    current = {
        id,
        label,
        meta,
        src: stream.url,
        mime: '',
        mediaProxyUrl: stream.mediaProxyUrl || null,
    };
    const progressSessionId = IS_ANDROID
        ? globalThis.crypto?.randomUUID?.() ||
          `android-${Date.now().toString(36)}-${(++nativePlaybackIdSequence).toString(36)}`
        : null;
    // Keep resume state durable before the native player command resolves or its Activity is destroyed.
    let lastNativePaused = false;
    let lastNativeEnded = false;
    const onNativePlayerProgress = (event) => {
        const progress = event?.detail;
        if (
            !IS_ANDROID ||
            progress?.playbackId !== progressSessionId ||
            current?.id !== id
        )
            return;
        const positionMs = Number(progress.positionMs);
        const durationMs = Number(progress.durationMs);
        if (
            !Number.isSafeInteger(positionMs) ||
            positionMs < 0 ||
            !Number.isSafeInteger(durationMs) ||
            durationMs < 0
        )
            return;
        const paused = progress.paused === true;
        const ended = progress.ended === true;
        if (ended) {
            if (!lastNativeEnded) {
                saveProgress(true, {
                    t: positionMs / 1000,
                    duration: durationMs / 1000,
                });
                markWatched(id);
            }
        } else {
            if (!paused) setWatched(id, false);
            saveProgress(paused && !lastNativePaused, {
                t: positionMs / 1000,
                duration: durationMs / 1000,
            });
        }
        lastNativePaused = paused;
        lastNativeEnded = ended;
    };
    if (IS_ANDROID)
        window.addEventListener(
            'cinehub:native-player-progress',
            onNativePlayerProgress,
        );
    document.title = `${label} · CineHub`;
    try {
        const command = IS_ANDROID ? 'plugin:exoplayer|play' : 'player_play';
        const args = { url: stream.url, startMs };
        // Android recebe todas as faixas para seleção no ExoPlayer; desktop usa a preferida.
        if (IS_ANDROID) {
            args.progressSessionId = progressSessionId;
            args.subtitles = await subtitlePayload(stream, subs);
            args.subtitlesDisabled = subPref() === 'off';
            args.audioLanguage = store.get('playerAudioLanguage', '');
            args.subtitleLanguage = subPref() === 'off' ? '' : subPref();
        } else args.subtitleUrl = pickSubtitles(stream, subs)[0]?.url ?? null;
        // Botão de pular no player nativo: tecla F12 (mpv, desktop) ou botão na tela (Android)
        args.segments = IS_ANDROID ? JSON.stringify(segments) : segments;
        if (IS_ANDROID) {
            const upcoming = nextEpisode(meta?.videos, id);
            if (upcoming) {
                args.nextEpisodeLabel = `${meta?.name || label} · T${upcoming.season ?? 0}E${upcoming.episode ?? ''}`;
            }
        }
        let playback;
        if (IS_WINDOWS) {
            // Mostra os controles do CineHub acima do vídeo nativo. Na composição,
            // a página ao fundo fica transparente para revelar o visual DirectComposition.
            nativePlayerActive = true;
            document.body.classList.toggle(
                'native-composition-mode',
                compositionMode,
            );
            showPlayer();
            keepScreenOn(true);
            playback = invoke(command, args);
            playback.catch(() => {});
            const ready = await waitForNativePlayerShape();
            if (!ready) {
                // A sobreposição HTML é melhoria visual, não pré-requisito para reproduzir.
                // Mantém o vídeo aberto com o OSC nativo do mpv e tenta aplicar os recortes
                // novamente caso a janela filha do libmpv ainda esteja sendo criada.
                toast(
                    'Vídeo iniciado. Os controles nativos do mpv serão usados enquanto a interface do CineHub é preparada.',
                );
                void retryNativePlayerGeometry();
            }
        } else {
            playback = invoke(command, args);
        }
        const res = await playback;
        completed = true;
        saveProgress(true, {
            t: (res?.positionMs || 0) / 1000,
            duration: (res?.durationMs || 0) / 1000,
        });
        // Ao rever um título concluído e sair antes do fim, ele volta a ser retomável.
        if (res?.ended === true) markWatched(id);
        else setWatched(id, false);
        return { ended: res?.ended === true, autoNext: res?.autoNext === true };
    } catch (e) {
        console.warn('player nativo indisponível, usando o do navegador:', e);
        // Guarda o motivo localmente para a interface; a telemetria recebe somente enums fixos.
        nativeFailure = describeError(e).slice(0, 300);
        const failureDurationMs = Math.max(
            0,
            Date.now() - nativePlaybackStartedAt,
        );
        const failureDiagnostics = IS_ANDROID
            ? {
                  source: 'ipc',
                  operation: 'video',
                  component: 'android_exoplayer',
                  phase: 'native_bridge_call',
                  codeRef: 'web.app.native_call',
                  errorType: e?.name,
                  durationMs: failureDurationMs,
              }
            : {};
        logEvent('WARN', `player nativo indisponível: ${nativeFailure}`, {
            ...failureDiagnostics,
            telemetryReported: e?.telemetryReported === true,
        });
        return false;
    } finally {
        if (IS_ANDROID) {
            window.removeEventListener(
                'cinehub:native-player-progress',
                onNativePlayerProgress,
            );
        }
        if (nativePlayerCompositionActive && nativeFullscreen) {
            await setNativeFullscreen(false, true);
        }
        if (nativeControlsHideTimer !== null)
            clearTimeout(nativeControlsHideTimer);
        nativeControlsHideTimer = null;
        if (IS_WINDOWS && nativePlayerActive) {
            nativePlayerActive = false;
            document.body.classList.remove('native-composition-mode');
            closePlayer(
                false,
                false,
                !completed || nativePlaybackQueuePending > 0,
                !completed,
            );
        }
        document.body.classList.remove(
            'native-player-fullscreen',
            'native-controls-idle',
        );
        nativeControls.hidden = true;
        nativePlayerCompositionActive = false;
        stopNativePlayerStateListener();
        current = null;
        document.title = 'CineHub';
        // O comando nativo só resolve quando o diálogo do player é fechado.
        // Em sucesso, libera o torrent; em falha, mantém a sessão para o fallback web.
        if (completed && torrentToken) await closeTorrentToken(torrentToken);
    }
}

async function play(stream, label, id, meta, subs) {
    hideNext();
    hidePlayerError();
    if (isTorrentStream(stream)) {
        await openTorrentSource(stream, label, id, meta, subs);
        return;
    }
    const retryStream = { ...stream };
    // Ao mudar para uma fonte não-torrent, libera a sessão anterior antes de iniciar outra.
    if (!stream?.torrentToken) await closeActiveTorrent();
    // Torrents já abertos são servidos pelo endpoint local do backend e nunca passam
    // pelo proxy HTTP público. Apenas fontes HTTP/HTTPS externas usam o proxy de mídia.
    if (window.CineHubLib.shouldUseMediaProxy(stream)) {
        try {
            const originalUrl = stream.url;
            stream = {
                ...stream,
                mimeType:
                    stream.mimeType ||
                    (/\.m3u8(\?|$)/i.test(originalUrl)
                        ? 'application/x-mpegURL'
                        : ''),
                url: await call('media_proxy_url', {
                    url: originalUrl,
                    behaviorHints: stream.behaviorHints || null,
                    mimeType: stream.mimeType || null,
                }),
                mediaProxyUrl: null,
            };
            stream.mediaProxyUrl = stream.url;
        } catch (e) {
            toast(
                `Fonte não pode ser reproduzida com segurança: ${describeError(e)}`,
            );
            return IS_ANDROID && IS_TAURI ? false : undefined;
        }
    }
    const segments = await skipSegmentsFor(id, meta);
    // No Windows, libmpv é o player principal para todos os formatos de mídia:
    // vídeo, áudio, contêineres e protocolos suportados pelo próprio mpv.
    // Não restringir por extensão: URLs sem extensão e streams também são válidos.
    if (IS_WINDOWS) {
        const nativePlayback = await playNative(
            stream,
            label,
            id,
            meta,
            subs,
            segments,
        );
        if (nativePlayback) {
            if (nativePlayback.ended) markWatched(id);
            if (nativePlayback.autoNext) await playNextEpisodeFor(meta, id);
            return;
        }
        // Não cair no HTML5 após falha do mpv: isso gerava uma mensagem falsa de formato
        // incompatível mesmo quando a causa era inicialização/configuração do player nativo.
        current = {
            id,
            label,
            meta,
            src: retryStream.url,
            mime: retryStream.mimeType || '',
            stream: retryStream,
            subs: Array.isArray(subs) ? subs : [],
        };
        showPlayer();
        showPlayerError(
            `O player nativo não conseguiu abrir esta fonte: ${nativeFailure || 'erro desconhecido'}`,
        );
        return;
    }
    const nativePlayback = await playNative(
        stream,
        label,
        id,
        meta,
        subs,
        segments,
    );
    if (nativePlayback) {
        if (stream.mediaProxyUrl) await closeMediaProxy(stream.mediaProxyUrl);
        if (nativePlayback.ended) markWatched(id);
        if (nativePlayback.autoNext) await playNextEpisodeFor(meta, id);
        return;
    }
    // Android/Google TV não deve abrir o Video.js escondido na WebView:
    // Media3/ExoPlayer é o player oficial e a falha retorna à seleção Compose.
    if (IS_ANDROID && IS_TAURI) {
        if (stream.mediaProxyUrl) await closeMediaProxy(stream.mediaProxyUrl);
        return false;
    }

    saveProgress(true);
    const seq = ++playSeq;
    skipSegs = segments;
    hideSkip();
    current = {
        id,
        label,
        meta,
        src: stream.url,
        mime: stream.mimeType || '',
        stream: retryStream,
        mediaProxyUrl: stream.mediaProxyUrl || null,
        subs: Array.isArray(subs) ? subs : [],
    };

    const src = { src: stream.url };
    if (
        stream.mimeType === 'application/x-mpegURL' ||
        /\.m3u8(\?|$)/i.test(stream.url)
    )
        src.type = 'application/x-mpegURL';
    clearTextTracks();
    vjsPlayer.src(src);
    const webSubtitle = pickSubtitles(stream, subs)[0];
    if (webSubtitle) addSubtitle(webSubtitle.url, seq);

    const saved = store.get('progress', {})[id];
    // Um único handler por vez: sem isso, cada vídeo novo empilha outro listener.
    if (resumeHandler) vjsPlayer.off('loadedmetadata', resumeHandler);
    resumeHandler = () => {
        if (seq !== playSeq) return;
        const resumeAt = resumePosition(saved, vjsPlayer.duration());
        if (resumeAt > 0) vjsPlayer.currentTime(resumeAt);
    };
    vjsPlayer.one('loadedmetadata', resumeHandler);

    document.title = `${label} · CineHub`;
    showPlayer();
    keepScreenOn(true);
    vjsPlayer.play().catch(() => {});
}

function showPlayer() {
    if (!history.state?.player)
        history.pushState({ player: true }, '', location.href);
    $('#player-title').textContent = current?.label || '';
    player.classList.remove('hidden');
}

function nativePlayerGeometry() {
    const box = document.querySelector('#player .player-box');
    if (!box) return null;
    const bounds = box.getBoundingClientRect();
    const scale = window.devicePixelRatio || 1;
    if (bounds.width < 16 || bounds.height < 16) return null;
    const cutouts = [
        '#close-player',
        '#player-title',
        '#next-ep',
        '#skip-seg',
        '#pip',
        '#native-controls',
    ]
        .map((selector) => document.querySelector(selector))
        .filter(
            (element) =>
                element &&
                !element.hidden &&
                element.getClientRects().length &&
                !document.body.classList.contains('native-controls-idle'),
        )
        .map((element) => {
            const rect = element.getBoundingClientRect();
            return {
                x: Math.round((rect.left - bounds.left) * scale),
                y: Math.round((rect.top - bounds.top) * scale),
                width: Math.max(1, Math.ceil(rect.width * scale)),
                height: Math.max(1, Math.ceil(rect.height * scale)),
            };
        });
    return {
        x: Math.round(bounds.left * scale),
        y: Math.round(bounds.top * scale),
        width: Math.max(1, Math.ceil(bounds.width * scale)),
        height: Math.max(1, Math.ceil(bounds.height * scale)),
        cutouts,
    };
}

async function syncNativePlayerGeometry() {
    if (
        !IS_WINDOWS ||
        !nativePlayerActive ||
        player.classList.contains('hidden')
    )
        return false;
    const geometry = nativePlayerGeometry();
    if (!geometry) return false;
    try {
        return (await call('player_set_geometry', geometry)) === true;
    } catch (error) {
        logEvent(
            'WARN',
            `atualizar região do player nativo falhou: ${describeError(error)}`,
            { telemetryReported: error?.telemetryReported === true },
        );
        return false;
    }
}

async function waitForNativePlayerShape() {
    // player_play cria a janela do mpv em outra thread; tenta aplicar a região
    // até o HWND existir, sem bloquear o início da reprodução.
    for (let attempt = 0; attempt < 40; attempt++) {
        if (await syncNativePlayerGeometry()) return true;
        await new Promise((resolve) => setTimeout(resolve, 50));
    }
    return false;
}

async function retryNativePlayerGeometry() {
    // Uma falha temporária de HWND/região não encerra o vídeo. Continua tentando
    // por alguns segundos enquanto a reprodução estiver ativa.
    for (let attempt = 0; attempt < 40 && nativePlayerActive; attempt++) {
        if (await syncNativePlayerGeometry()) return true;
        await new Promise((resolve) => setTimeout(resolve, 250));
    }
    return false;
}

if (typeof ResizeObserver !== 'undefined') {
    const nativePlayerObserver = new ResizeObserver(() => {
        if (nativePlayerActive) void syncNativePlayerGeometry();
    });
    for (const element of [
        document.querySelector('#player .player-box'),
        $('#close-player'),
        $('#player-title'),
        $('#next-ep'),
        $('#skip-seg'),
        $('#pip'),
        nativeControls,
    ]) {
        if (element) nativePlayerObserver.observe(element);
    }
}
window.addEventListener('resize', () => {
    if (nativePlayerActive) void syncNativePlayerGeometry();
});
window.addEventListener(
    'scroll',
    () => {
        if (nativePlayerActive) void syncNativePlayerGeometry();
    },
    true,
);

function requestPlayerClose() {
    if (nativePlayerActive) {
        void call('player_close').catch((error) =>
            toast(`Não consegui fechar o player: ${describeError(error)}`),
        );
        return;
    }
    closePlayer(false);
}

// Mantém a tela ligada enquanto o vídeo está aberto (quando o aparelho permite).
let wakeLock = null;
async function keepScreenOn(on) {
    try {
        if (on && 'wakeLock' in navigator && !wakeLock) {
            wakeLock = await navigator.wakeLock.request('screen');
            wakeLock.addEventListener('release', () => (wakeLock = null));
        } else if (!on && wakeLock) {
            await wakeLock.release();
            wakeLock = null;
        }
    } catch {
        wakeLock = null; // sem suporte ou negado: o app segue normalmente
    }
}
// Ao voltar para o app, o sistema pode ter soltado a tela ligada: pede de novo.
document.addEventListener('visibilitychange', () => {
    if (!document.hidden && !player.classList.contains('hidden'))
        keepScreenOn(true);
});

// Legendas: as da própria fonte + as de addons de legenda, só em português.
function pickSubtitles(stream, subs) {
    return window.CineHubLib.selectSubtitles(stream, subs, subPref());
}

function clearTextTracks() {
    const tracks = vjsPlayer.textTracks();
    for (let i = tracks.length - 1; i >= 0; i--)
        vjsPlayer.removeRemoteTextTrack(tracks[i]);
    blobUrls.forEach((u) => URL.revokeObjectURL(u));
    blobUrls = [];
}

async function addSubtitle(url, seq) {
    try {
        const vtt = await call('subtitle', { url });
        if (seq !== playSeq) return;
        const blobUrl = URL.createObjectURL(
            new Blob([vtt], { type: 'text/vtt' }),
        );
        blobUrls.push(blobUrl);
        vjsPlayer.addRemoteTextTrack(
            {
                kind: 'subtitles',
                label: 'Português',
                srclang: 'pt',
                src: blobUrl,
                default: true,
            },
            false,
        );
    } catch (e) {
        console.warn('legenda indisponível:', e);
    }
}

// Progresso: salva no máximo a cada 5 s (e sempre ao pausar ou fechar), guardando os 50 mais recentes.
// `pos` (em segundos) é usado pelo player nativo; sem ele, lê o player web.
// ---- Pular abertura, recapitulação e créditos (tempos das bases comunitárias, consultados pelo backend)
const skipPref = () => store.get('skipSegments', 'on') !== 'off';
let skipSegs = [];
let skipKey = null;
let skipEnd = null;
const skipBtn = $('#skip-seg');

// Espera no máximo 3 s pelos tempos: sem resposta o vídeo toca normalmente, só sem o botão.
async function skipSegmentsFor(id, meta) {
    const mediaId = meta && (meta.seriesId || meta.id);
    if (!skipPref() || !mediaId) return [];
    const timeout = new Promise((resolve) =>
        setTimeout(() => resolve({ segments: [] }), 3000),
    );
    try {
        const res = await Promise.race([
            call('skip_segments', {
                kind: meta.type || 'movie',
                id: mediaId,
                videoId: id,
            }),
            timeout,
        ]);
        return Array.isArray(res?.segments) ? res.segments : [];
    } catch {
        return [];
    }
}
function hideSkip() {
    skipKey = null;
    skipEnd = null;
    skipBtn.classList.add('hidden');
}
function updateSkipAt(position) {
    const seg = activeSegment(skipSegs, position);
    const key = seg ? `${seg.type}:${seg.end}` : null;
    if (key === skipKey) return;
    skipKey = key;
    skipEnd = seg ? seg.end : null;
    if (!seg) {
        skipBtn.classList.add('hidden');
        return;
    }
    skipBtn.textContent = `${SKIP_LABELS[seg.type] || 'Pular'} ▶`;
    skipBtn.classList.remove('hidden');
}
function updateSkip() {
    updateSkipAt(vjsPlayer.currentTime());
}
skipBtn.onclick = () => {
    if (skipEnd !== null) {
        if (nativePlayerCompositionActive)
            sendNativePlayerControl('seek-absolute', skipEnd);
        else vjsPlayer.currentTime(skipEnd);
    }
    hideSkip();
};

// Atalhos do player: 0–9 pulam para 0–90% do vídeo; ? mostra a lista.
document.addEventListener('keydown', (e) => {
    if (
        player.classList.contains('hidden') ||
        e.ctrlKey ||
        e.metaKey ||
        e.altKey
    )
        return;
    if (
        e.target instanceof HTMLInputElement ||
        e.target instanceof HTMLTextAreaElement
    )
        return;
    if (nativePlayerCompositionActive && e.key.toLowerCase() === 'f') {
        e.preventDefault();
        void setNativeFullscreen(!nativeFullscreen);
        return;
    }
    if (e.key === '?') {
        toast(
            '0–9: pular para 0–90% do vídeo · ?: esta lista · F: tela cheia',
            6000,
        );
        return;
    }
    const duration = nativePlayerCompositionActive
        ? nativePlayerState?.durationSeconds || 0
        : vjsPlayer.duration();
    const at = seekFraction(e.key, duration);
    if (at !== null) {
        e.preventDefault();
        if (nativePlayerCompositionActive)
            sendNativePlayerControl('seek-absolute', at / 1000);
        else vjsPlayer.currentTime(at);
    }
});

// Picture-in-picture: o vídeo segue numa janela flutuante enquanto o usuário usa outras telas.
const pipBtn = $('#pip');
const videoEl = $('#video');
if (
    document.pictureInPictureEnabled &&
    typeof videoEl.requestPictureInPicture === 'function'
)
    pipBtn.hidden = false;
pipBtn.onclick = async () => {
    try {
        if (document.pictureInPictureElement)
            await document.exitPictureInPicture();
        else await videoEl.requestPictureInPicture();
    } catch {
        toast('Não foi possível abrir a janela flutuante neste aparelho.');
    }
};

function saveProgress(force, pos) {
    if (!current) return;
    const now = Date.now();
    if (!force && now - lastSave < 5000) return;
    const t = pos ? pos.t : vjsPlayer.currentTime() || 0;
    if (t < 5) return;
    lastSave = now;

    const duration = pos ? pos.duration : vjsPlayer.duration() || 0;
    const all = store.get('progress', {});
    const meta = current.meta || {};
    all[current.id] = {
        t: Math.floor(t),
        duration: Math.floor(duration),
        label: current.label,
        seriesId: meta.seriesId || meta.id || current.id,
        type: meta.type,
        ...(meta.catalogKind === 'anime' ? { catalogKind: 'anime' } : {}),
        ...(meta.catalogProvider
            ? { catalogProvider: meta.catalogProvider }
            : {}),
        name: meta.name || current.label,
        poster: meta.poster || '',
        updated: now,
        watched: all[current.id]?.watched === true,
    };
    const kept = Object.entries(all)
        .sort((a, b) => (b[1].updated || 0) - (a[1].updated || 0))
        .slice(0, MAX_PROGRESS);
    store.set('progress', Object.fromEntries(kept));
}

vjsPlayer.on('playing', () => {
    if (current) setWatched(current.id, false);
});
vjsPlayer.on('timeupdate', () => {
    saveProgress(false);
    updateSkip();
});
vjsPlayer.on('pause', () => saveProgress(true));
// Terminou: marca como assistido (sai de "Continuar assistindo" e vira o selo nos cartazes)
// e oferece o próximo episódio, quando há.
vjsPlayer.on('ended', () => {
    if (current) {
        const finalProgress = window.CineHubLib.completedPlaybackProgress(
            vjsPlayer.currentTime(),
            vjsPlayer.duration(),
        );
        saveProgress(true, finalProgress);
        markWatched(current.id);
    }
    offerNext();
});

// Próximo episódio: o botão aparece no player e busca/toca a melhor fonte dele.
let nextUp = null; // { ep, meta } do próximo episódio oferecido
function offerNext() {
    const btn = $('#next-ep');
    const next = current ? nextEpisode(current.meta?.videos, current.id) : null;
    nextUp = next ? { ep: next, meta: current.meta } : null;
    if (!nextUp) {
        btn.classList.add('hidden');
        return;
    }
    btn.textContent = `Próximo: ${next.episode ?? ''}. ${next.title || next.name || 'Episódio'} ▶`;
    btn.classList.remove('hidden');
}
function hideNext() {
    nextUp = null;
    $('#next-ep').classList.add('hidden');
}
$('#next-ep').onclick = () => playNextEpisode();

async function playNextEpisodeFor(meta, currentId) {
    const ep = nextEpisode(meta?.videos, currentId);
    if (!ep) return;
    await loadEpisode(meta, ep);
}

async function loadEpisode(meta, ep) {
    const epKind =
        meta.catalogKind === 'anime' || meta.type === 'anime'
            ? 'anime'
            : 'series';
    const label = `${meta.name} · T${ep.season ?? 0}E${ep.episode ?? ''}`;
    try {
        const { streams = [], subtitles = [] } = await withBusy(
            'Buscando fontes do próximo episódio',
            call('streams', { kind: epKind, id: ep.id }),
        );
        const pick = sortStreams(Array.isArray(streams) ? streams : []).find(
            (s) => s.url || s.externalUrl || s.infoHash || s.hash,
        );
        if (!pick) {
            toast('Sem fontes para o próximo episódio.');
            return;
        }
        await play(
            pick,
            label,
            ep.id,
            { ...meta, type: epKind, seriesId: meta.id, name: label },
            subtitles,
        );
    } catch (err) {
        toast(`Não consegui abrir o próximo episódio: ${describeError(err)}`);
    }
}

async function playNextEpisode() {
    if (!nextUp) return;
    const { ep, meta } = nextUp;
    hideNext();
    await loadEpisode(meta, ep);
}
function markWatched(id) {
    setWatched(id, true);
}

// Marca ou desmarca um título/episódio como assistido, sem apagar o tempo já salvo.
function setWatched(id, on) {
    if (!id) return;
    const all = store.get('progress', {});
    const previous = all[id];
    // Desmarcar só altera um registro que já estava assistido; não cria progresso vazio.
    if (on !== true && (!previous || previous.watched !== true)) return;
    all[id] = {
        ...(previous || {
            t: 0,
            duration: 0,
            label: '',
            seriesId: id,
            type: '',
            name: '',
            poster: '',
        }),
        watched: on === true,
        updated: Date.now(),
    };
    const kept = Object.entries(all)
        .sort((a, b) => num(b[1]?.updated) - num(a[1]?.updated))
        .slice(0, MAX_PROGRESS);
    store.set('progress', Object.fromEntries(kept));
}
const playerErrorPanel = $('#player-error');
const playerErrorMessage = $('#player-error-message');

function hidePlayerError() {
    playerErrorPanel?.classList.add('hidden');
    if (playerErrorMessage) playerErrorMessage.textContent = '';
}

function showPlayerError(message) {
    if (!playerErrorPanel || !playerErrorMessage) {
        toast(message);
        return;
    }
    playerErrorMessage.textContent = message;
    playerErrorPanel.classList.remove('hidden');
    $('#player-error-retry').disabled = !current?.stream;
    $('#player-error-retry')?.focus({ preventScroll: true });
}

$('#player-error-retry')?.addEventListener('click', async () => {
    const failed = current;
    if (!failed?.stream) return;
    hidePlayerError();
    try {
        await play(
            failed.stream,
            failed.label,
            failed.id,
            failed.meta,
            failed.subs || [],
        );
    } catch (error) {
        showPlayerError(
            `Não foi possível tentar novamente: ${describeError(error)}`,
        );
    }
});

$('#player-error-sources')?.addEventListener('click', () =>
    requestPlayerClose(),
);

vjsPlayer.on('playing', hidePlayerError);
vjsPlayer.on('error', () => {
    if (!current) return;
    const err = vjsPlayer.error();
    console.warn('[player] erro', err?.code, err?.message, current.src);
    const reason = describePlaybackError(err, current.src, current.mime);
    logEvent(
        'ERROR',
        `reprodução falhou (código ${err?.code ?? '?'}): ${reason}`,
    );
    showPlayerError(
        nativeFailure ? `${reason} (player nativo: ${nativeFailure})` : reason,
    );
});

function closePlayer(
    fromHistory = false,
    save = true,
    preserveHistory = false,
    preserveTorrent = false,
) {
    if (player.classList.contains('hidden')) return;
    const mediaProxyUrl = current?.mediaProxyUrl;
    if (mediaProxyUrl) void closeMediaProxy(mediaProxyUrl);
    // Voltar do histórico também precisa encerrar a janela nativa, não apenas esconder a WebView.
    if (nativePlayerActive) {
        void call('player_close').catch((error) =>
            logEvent(
                'WARN',
                `fechar player nativo falhou: ${describeError(error)}`,
                { telemetryReported: error?.telemetryReported === true },
            ),
        );
    }
    // Esconde primeiro: se salvar o progresso falhar, o usuário ainda consegue sair do vídeo.
    player.classList.add('hidden');
    hidePlayerError();
    hideSkip();
    if (save) {
        try {
            saveProgress(true);
        } catch (e) {
            console.warn('progresso não salvo:', e);
        }
    }
    try {
        vjsPlayer.pause();
        clearTextTracks();
    } catch (e) {
        console.warn('falha ao limpar o player:', e);
    }
    if (!preserveTorrent) void closeActiveTorrent();
    current = null;
    hideNext();
    $('#player-title').textContent = '';
    keepScreenOn(false);
    document.title = 'CineHub';
    if (!fromHistory && !preserveHistory && history.state?.player)
        history.back();
}

// Fila de títulos com progresso parcial, do mais recente ao mais antigo.
function continueWatchingRow(kind = '') {
    const candidates = Object.values(store.get('progress', {}))
        .filter(
            (p) =>
                p &&
                !p.watched &&
                p.duration > 0 &&
                p.t > 5 &&
                p.t < p.duration - 60 &&
                (!kind || (p.seriesId && p.name && catalogKindOf(p) === kind)),
        )
        .sort((a, b) => (Number(b.updated) || 0) - (Number(a.updated) || 0));
    let items = candidates;
    if (kind) {
        const seen = new Set();
        items = candidates.filter((item) => {
            if (seen.has(item.seriesId)) return false;
            seen.add(item.seriesId);
            return true;
        });
    }
    items = items.slice(0, 20);
    if (!items.length) return null;
    return {
        title: 'Continuar assistindo',
        addon: 'CineHub',
        metas: items.map((p) => ({
            id: p.seriesId,
            type: p.type || kind,
            ...(catalogKindOf(p) === 'anime'
                ? {
                      catalogKind: 'anime',
                      ...(p.catalogProvider
                          ? { catalogProvider: p.catalogProvider }
                          : {}),
                  }
                : {}),
            name: p.name,
            poster: p.poster || '',
            releaseInfo: p.label || '',
            progressRecord: p,
        })),
    };
}

$('#close-player').onclick = requestPlayerClose;
document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !player.classList.contains('hidden'))
        requestPlayerClose();
});
window.addEventListener('popstate', () => {
    if (!player.classList.contains('hidden')) closePlayer(true);
});

// ---------- Configurações do aplicativo ----------
let torrentStatsTimer = null;
function formatBytes(value) {
    const n = Math.max(0, Number(value) || 0);
    if (n < 1024) return `${n.toFixed(0)} B`;
    const units = ['KB', 'MB', 'GB', 'TB'];
    let v = n / 1024,
        i = 0;
    while (v >= 1024 && i < units.length - 1) {
        v /= 1024;
        i++;
    }
    return `${v.toFixed(1)} ${units[i]}`;
}
function formatRate(value) {
    return `${formatBytes(value)}/s`;
}
async function settingsPage() {
    if (torrentStatsTimer !== null) clearInterval(torrentStatsTimer);
    torrentStatsTimer = null;
    const enabled = store.get('showTorrentStats', false) === true;
    setView(`
    <section class="settings-page">
      <header class="settings-heading">
        <div><p class="eyebrow">CINEHUB</p><h1>Configurações</h1><p class="muted">Ajuste a experiência do aplicativo neste aparelho.</p></div>
      </header>
      <section class="settings-section">
        <h2>Aparência</h2>
        <label class="prefrow">Tema
          <select id="theme-pref">
            <option value="system"${themePref() === 'system' ? ' selected' : ''}>Automático</option>
            <option value="dark"${themePref() === 'dark' ? ' selected' : ''}>Escuro</option>
            <option value="light"${themePref() === 'light' ? ' selected' : ''}>Claro</option>
          </select>
        </label>
      </section>
      <section class="settings-section">
        <h2>Intro e sons</h2>
        <label class="setting-toggle" for="cinematic-intro-pref">
          <span><strong>Animação de abertura</strong><small>Exibe a abertura cinematográfica ao iniciar o aplicativo. Pode ser pulada com Esc ou Voltar.</small></span>
          <input id="cinematic-intro-pref" type="checkbox"${cinematicIntroEnabled() ? ' checked' : ''}>
        </label>
        <label class="setting-toggle" for="intro-sound-pref">
          <span><strong>Som da abertura</strong><small>Habilita um motivo musical original sintetizado localmente. O som só começa após uma ação sua.</small></span>
          <input id="intro-sound-pref" type="checkbox"${introSoundEnabled() ? ' checked' : ''}>
        </label>
        <label class="setting-toggle" for="navigation-sounds-pref">
          <span><strong>Sons de navegação</strong><small>Reproduz toques discretos ao navegar com teclado, controle remoto ou mouse.</small></span>
          <input id="navigation-sounds-pref" type="checkbox"${navigationSoundsEnabled() ? ' checked' : ''}>
        </label>
      </section>
      <section class="settings-section">
        <h2>Reprodução</h2>
        <label class="prefrow">Idioma das legendas
          <select id="sub-lang">
            <option value="pt"${subPref() === 'pt' ? ' selected' : ''}>Português</option>
            <option value="en"${subPref() === 'en' ? ' selected' : ''}>Inglês</option>
            <option value="off"${subPref() === 'off' ? ' selected' : ''}>Sem legenda</option>
          </select>
        </label>
        <label class="prefrow">Pular abertura e créditos
          <select id="skip-pref">
            <option value="on"${skipPref() ? ' selected' : ''}>Ligado</option>
            <option value="off"${skipPref() ? '' : ' selected'}>Desligado</option>
          </select>
        </label>
      </section>
      <section class="settings-section">
        <h2>Rede e torrent</h2>
        <label class="setting-toggle" for="torrent-stats-pref">
          <span><strong>Estatísticas de rede do torrent</strong><small>Exibe velocidade de download e upload, peers conectados e progresso do torrent.</small></span>
          <input id="torrent-stats-pref" type="checkbox"${enabled ? ' checked' : ''}>
        </label>
        <div id="torrent-stats-panel" class="torrent-stats-panel"${enabled ? '' : ' hidden'}>
          <div class="stats-panel-head"><strong>Atividade do torrent</strong><button id="torrent-stats-refresh" class="chip small" type="button">Atualizar</button></div>
          <div id="torrent-stats-content" class="muted small" role="status" aria-live="polite">Consultando motor torrent…</div>
        </div>
        <p class="muted small">As estatísticas são consultadas somente enquanto esta opção está ligada e a tela de configurações está aberta.</p>
      </section>
      ${
          !IS_ANDROID
              ? `
      <section class="settings-section" id="desktop-update-section">
        <h2>Atualizações</h2>
        <p class="muted small">Escolha o canal de atualização. Estável recebe versões aprovadas; Beta recebe versões antecipadas, que podem conter falhas. O download e a instalação só começam depois da sua confirmação; a assinatura criptográfica é validada antes da instalação.</p>
        <label class="setting-toggle" for="desktop-update-channel">
          <span><strong>Canal de atualização</strong><small>Para uso diário, mantenha Estável. Beta é destinado a testes.</small></span>
          <select id="desktop-update-channel" aria-label="Canal de atualização">
            <option value="stable"${getDesktopUpdateChannel() === 'stable' ? ' selected' : ''}>Estável</option>
            <option value="beta"${getDesktopUpdateChannel() === 'beta' ? ' selected' : ''}>Beta</option>
          </select>
        </label>
        <p id="desktop-update-status" class="muted small" role="status" aria-live="polite">Toque em Verificar atualizações para consultar o canal selecionado.</p>
        <div class="dataactions">
          <button id="desktop-update-check" class="chip" type="button">Verificar atualizações</button>
          <button id="desktop-update-install" type="button" hidden>Baixar e instalar</button>
        </div>
        <p id="desktop-update-notes" class="muted small" hidden></p>
      </section>`
              : ''
      }
      ${
          IS_ANDROID
              ? `
      <section class="settings-section" id="android-update-section">
        <h2>Atualizações</h2>
        <p class="muted small">Escolha o canal de atualização. Estável recebe versões aprovadas; Beta recebe versões antecipadas, que podem conter falhas. A verificação ocorre ao iniciar o aplicativo e pode ser solicitada manualmente. A instalação sempre exige sua confirmação no Android.</p>
        <label class="setting-toggle" for="android-update-channel">
          <span><strong>Canal de atualização</strong><small>Beta é destinado a testes. Para uso diário, mantenha Estável.</small></span>
          <select id="android-update-channel" aria-label="Canal de atualização">
            <option value="stable"${getAndroidUpdateChannel() === 'stable' ? ' selected' : ''}>Estável</option>
            <option value="beta"${getAndroidUpdateChannel() === 'beta' ? ' selected' : ''}>Beta</option>
          </select>
        </label>
        <p id="android-update-status" class="muted small" role="status" aria-live="polite">Toque em Atualizações para consultar a versão mais recente.</p>
        <div class="dataactions">
          <button id="android-update-check" class="chip" type="button">Atualizações</button>
          <button id="android-update-notifications" class="chip" type="button">Ativar notificações</button>
          <button id="android-update-permission" class="chip" type="button" hidden>Permitir instalação</button>
        </div>
        <p id="android-update-permission-help" class="muted small" hidden>Ative a permissão para instalar apps desta fonte nas configurações do Android. Depois volte ao CineHub e toque em Atualizar.</p>
        <div id="android-update-notes" class="muted small" hidden></div>
        <div class="signature-diagnostic">
          <h3>Diagnóstico da assinatura</h3>
          <p class="muted small">Mostra a última verificação feita pelo atualizador. Use Copiar diagnóstico para enviar o resultado ao suporte.</p>
          <pre id="android-signature-diagnostic" class="muted small" role="status" aria-live="polite">Nenhum diagnóstico disponível. Tente preparar uma atualização primeiro.</pre>
          <div class="dataactions">
            <button id="android-signature-refresh" class="chip" type="button">Consultar diagnóstico</button>
            <button id="android-signature-copy" class="chip" type="button">Copiar diagnóstico</button>
          </div>
        </div>
      </section>`
              : ''
      }
      <section class="settings-section">
        <h2>Dados e privacidade</h2>
        <p class="muted small">Biblioteca, progresso e preferências ficam armazenados localmente neste aparelho.</p>
        <label class="setting-toggle" for="telemetry-consent">
          <span><strong>Compartilhar diagnósticos técnicos</strong><small>Opcional e desligado por padrão. Envia apenas categorias de erros, versão do app quando disponível e plataforma. Não envia títulos assistidos, histórico, addons, URLs, magnets, arquivos ou mensagens brutas. O envio pode consumir dados móveis.</small></span>
          <input id="telemetry-consent" type="checkbox"${window.CineHubTelemetry?.isEnabled() ? ' checked' : ''}>
        </label>
        <p id="telemetry-consent-status" class="muted small" role="status" aria-live="polite">Você pode alterar esta escolha a qualquer momento.</p>
        <div class="dataactions">
          <button id="open-library" class="chip" type="button">Abrir biblioteca</button>
          <button id="export-diag" class="chip" type="button">Exportar diagnóstico</button>
        </div>
      </section>
    </section>`);
    $('#theme-pref').onchange = (e) => {
        store.set('theme', e.target.value);
        applyTheme(e.target.value);
    };
    $('#sub-lang').onchange = (e) => store.set('subLang', e.target.value);
    $('#skip-pref').onchange = (e) => store.set('skipSegments', e.target.value);
    $('#cinematic-intro-pref').onchange = (event) =>
        store.set('cinematicIntro', event.target.checked);
    $('#intro-sound-pref').onchange = (event) =>
        store.set('introSound', event.target.checked);
    $('#navigation-sounds-pref').onchange = (event) =>
        store.set('navigationSounds', event.target.checked);
    $('#open-library').onclick = () => {
        if (IS_ANDROID && IS_TAURI) return;
        location.hash = '#/library';
    };
    $('#export-diag').onclick = exportDiagnostics;
    const telemetryConsent = $('#telemetry-consent');
    const telemetryStatus = $('#telemetry-consent-status');
    telemetryConsent.onchange = () => {
        const enabled =
            window.CineHubTelemetry?.setEnabled(telemetryConsent.checked) ===
            true;
        telemetryConsent.checked = enabled;
        telemetryStatus.textContent = enabled
            ? 'Compartilhamento ativado. Somente eventos técnicos futuros serão enviados.'
            : 'Compartilhamento desativado. Nenhum novo evento será enviado.';
    };
    if (!IS_ANDROID && IS_TAURI) {
        const updateStatus = $('#desktop-update-status');
        const channelSelect = $('#desktop-update-channel');
        const checkButton = $('#desktop-update-check');
        const installButton = $('#desktop-update-install');
        const updateNotes = $('#desktop-update-notes');
        let pendingDesktopUpdate = null;
        let checkingDesktopUpdate = false;
        let installingDesktopUpdate = false;

        channelSelect.onchange = () => {
            const channel = channelSelect.value === 'beta' ? 'beta' : 'stable';
            store.set(DESKTOP_UPDATE_CHANNEL_KEY, channel);
            pendingDesktopUpdate = null;
            installButton.hidden = true;
            updateNotes.hidden = true;
            updateStatus.textContent = `Canal alterado para ${channel === 'beta' ? 'Beta' : 'Estável'}. Verifique novamente para consultar esse canal.`;
        };

        checkButton.onclick = async () => {
            if (checkingDesktopUpdate || installingDesktopUpdate) return;
            const channel = getDesktopUpdateChannel();
            checkingDesktopUpdate = true;
            pendingDesktopUpdate = null;
            installButton.hidden = true;
            updateNotes.hidden = true;
            checkButton.disabled = true;
            channelSelect.disabled = true;
            updateStatus.textContent = `Consultando o canal ${channel === 'beta' ? 'Beta' : 'Estável'}…`;
            try {
                const update = await call('check_desktop_update', { channel });
                store.set(`desktopUpdateLastCheckAt:${channel}`, Date.now());
                if (!update) {
                    updateStatus.textContent = `O CineHub está atualizado no canal ${channel === 'beta' ? 'Beta' : 'Estável'}.`;
                    return;
                }
                pendingDesktopUpdate = update;
                updateStatus.textContent = `Nova versão disponível no canal ${channel === 'beta' ? 'Beta' : 'Estável'}: ${update.version} (instalada: ${update.currentVersion}).`;
                if (update.body) {
                    updateNotes.textContent = `Novidades: ${update.body}`;
                    updateNotes.hidden = false;
                }
                installButton.hidden = false;
            } catch (error) {
                updateStatus.textContent = `Não foi possível verificar atualizações: ${describeError(error)}`;
            } finally {
                checkingDesktopUpdate = false;
                checkButton.disabled = false;
                channelSelect.disabled = false;
            }
        };

        installButton.onclick = async () => {
            if (!pendingDesktopUpdate || installingDesktopUpdate) return;
            const release = pendingDesktopUpdate;
            const notes =
                release.body?.trim() ||
                'Melhorias de estabilidade e segurança.';
            const confirmed = await askConfirm(
                `Nova versão do CineHub: ${release.version}.\\n\\n${notes}\\n\\nDeseja baixar e instalar esta atualização agora?`,
                'Baixar e instalar',
            );
            if (!confirmed) return;

            installingDesktopUpdate = true;
            checkButton.disabled = true;
            installButton.disabled = true;
            updateStatus.textContent =
                'Baixando o instalador e validando a assinatura…';
            try {
                await withBusy(
                    'Baixando e verificando atualização assinada…',
                    call('install_desktop_update', {
                        expectedVersion: release.version,
                        channel: release.channel || getDesktopUpdateChannel(),
                    }),
                );
                pendingDesktopUpdate = null;
                installButton.hidden = true;
                updateStatus.textContent = IS_WINDOWS
                    ? 'O instalador foi iniciado. O CineHub será fechado para concluir a atualização.'
                    : 'Atualização instalada. O CineHub será reiniciado para carregar a nova versão.';
            } catch (error) {
                pendingDesktopUpdate = null;
                installButton.hidden = true;
                updateStatus.textContent = `Falha ao preparar a atualização: ${describeError(error)}. Verifique novamente antes de tentar outra vez.`;
            } finally {
                installingDesktopUpdate = false;
                checkButton.disabled = false;
                installButton.disabled = false;
            }
        };
    }
    if (IS_ANDROID) {
        const updateStatus = $('#android-update-status');
        const channelSelect = $('#android-update-channel');
        const checkButton = $('#android-update-check');
        const permissionButton = $('#android-update-permission');
        const notificationsButton = $('#android-update-notifications');
        const permissionHelp = $('#android-update-permission-help');
        void call('plugin:android-updater|configureNotifications', {
            channel: selectedAndroidUpdateChannel,
        }).catch((error) => {
            logEvent(
                'WARN',
                'não foi possível agendar verificações de atualização em segundo plano',
                {
                    source: 'application_log',
                    operation: 'updater',
                    component: 'android_updater',
                    phase: 'updater_check_release',
                    codeRef: 'web.app.updater.check_update',
                    errorType: error?.name,
                },
            );
        });
        notificationsButton.onclick = async () => {
            notificationsButton.disabled = true;
            try {
                const result = await call(
                    'plugin:android-updater|requestNotificationPermission',
                );
                toast(
                    result.granted
                        ? 'Notificações de atualização ativadas.'
                        : 'Autorize as notificações na solicitação do Android. Se já negou, libere-as nas configurações do sistema.',
                );
            } catch (error) {
                toast(`Não foi possível ativar notificações: ${error.message}`);
            } finally {
                notificationsButton.disabled = false;
            }
        };
        const updateNotes = $('#android-update-notes');
        const signatureDiagnostic = $('#android-signature-diagnostic');
        const signatureRefresh = $('#android-signature-refresh');
        const signatureCopy = $('#android-signature-copy');
        const loadSignatureDiagnostics = async () => {
            if (!signatureDiagnostic?.isConnected) return '';
            signatureRefresh.disabled = true;
            try {
                const result = await call(
                    'plugin:android-updater|getSignatureDiagnostics',
                );
                const diagnostic =
                    result?.diagnostic ||
                    'Nenhum diagnóstico disponível. Tente preparar uma atualização primeiro.';
                signatureDiagnostic.textContent = diagnostic;
                return diagnostic;
            } catch (error) {
                signatureDiagnostic.textContent = `Não foi possível consultar o diagnóstico: ${error.message}`;
                return '';
            } finally {
                if (signatureRefresh?.isConnected)
                    signatureRefresh.disabled = false;
            }
        };
        const copySignatureDiagnostics = async () => {
            const diagnostic = await loadSignatureDiagnostics();
            if (!diagnostic) return;
            try {
                if (navigator.clipboard?.writeText) {
                    await navigator.clipboard.writeText(diagnostic);
                } else {
                    const field = document.createElement('textarea');
                    field.value = diagnostic;
                    field.setAttribute('readonly', '');
                    field.style.position = 'fixed';
                    field.style.opacity = '0';
                    document.body.append(field);
                    field.select();
                    const copied = document.execCommand('copy');
                    field.remove();
                    if (!copied)
                        throw new Error(
                            'A cópia não foi autorizada pelo sistema.',
                        );
                }
                toast(
                    'Diagnóstico copiado. Agora você pode colá-lo na conversa.',
                );
            } catch (error) {
                toast(
                    `Não foi possível copiar o diagnóstico: ${error.message}`,
                );
            }
        };
        if (signatureRefresh)
            signatureRefresh.onclick = loadSignatureDiagnostics;
        if (signatureCopy) signatureCopy.onclick = copySignatureDiagnostics;
        void loadSignatureDiagnostics();
        const renderUpdateState = () => {
            if (!updateStatus.isConnected) return;
            checkButton.disabled =
                androidUpdateChecking || androidUpdateInstallInProgress;
            channelSelect.disabled =
                androidUpdateChecking || androidUpdateInstallInProgress;
            checkButton.textContent = androidUpdateChecking
                ? 'Verificando…'
                : pendingAndroidUpdate
                  ? 'Atualizar'
                  : 'Atualizações';

            if (androidUpdateChecking || androidUpdateInstallInProgress) {
                updateStatus.textContent = androidUpdateInstallInProgress
                    ? 'Preparando a atualização…'
                    : 'Consultando a última versão publicada…';
                permissionButton.hidden = true;
                permissionHelp.hidden = true;
                return;
            }
            if (androidUpdateStatusOverride) {
                updateStatus.textContent = androidUpdateStatusOverride;
                return;
            }
            if (pendingAndroidUpdate) {
                updateStatus.textContent = `Disponível: ${pendingAndroidUpdate.releaseName || 'Nova versão'} · ${formatBytes(pendingAndroidUpdate.apkSize)} · versionCode ${pendingAndroidUpdate.latestVersionCode}. Toque em Atualizar para continuar.`;
                permissionButton.hidden = !androidUpdatePermissionRequired;
                permissionHelp.hidden = !androidUpdatePermissionRequired;
                if (pendingAndroidUpdate.releaseNotes) {
                    updateNotes.textContent = `Novidades: ${pendingAndroidUpdate.releaseNotes}`;
                    updateNotes.hidden = false;
                } else {
                    updateNotes.hidden = true;
                }
                return;
            }
            permissionButton.hidden = true;
            permissionHelp.hidden = true;
            updateNotes.hidden = true;
            if (androidUpdateCheckError) {
                updateStatus.textContent = `Não foi possível verificar atualizações: ${androidUpdateCheckError}`;
            } else if (
                lastAndroidUpdateResult &&
                !lastAndroidUpdateResult.updateAvailable
            ) {
                updateStatus.textContent = `O CineHub está atualizado (versão ${lastAndroidUpdateResult.currentVersionName || 'atual'}).`;
            } else {
                updateStatus.textContent =
                    'A verificação automática ocorre ao iniciar o app. Toque em Atualizações para consultar agora.';
            }
        };

        refreshAndroidUpdateUi = renderUpdateState;
        renderUpdateState();

        const prepareAndroidUpdate = async () => {
            if (androidUpdateInstallInProgress) return;
            let release = pendingAndroidUpdate;
            if (!release) return;
            try {
                const latest = await checkAndroidUpdate({ manual: true });
                if (!latest?.updateAvailable) return;
                release = latest;
            } catch (error) {
                androidUpdateStatusOverride = `Não foi possível atualizar os dados da versão: ${error.message}`;
                renderUpdateState();
                return;
            }
            const notes =
                release.releaseNotes?.trim() ||
                'Melhorias de estabilidade e segurança.';
            const confirmed = await askConfirm(
                `Nova versão do CineHub disponível: ${release.tagName}.\n\n${notes}\n\nDeseja baixar e preparar a atualização agora?`,
                'Baixar e instalar',
            );
            if (!confirmed) return;

            androidUpdateInstallInProgress = true;
            checkButton.disabled = true;
            permissionButton.hidden = true;
            permissionHelp.hidden = true;
            updateStatus.textContent =
                'Baixando o APK e conferindo integridade e identidade do pacote…';
            try {
                const result = await withBusy(
                    'Baixando e verificando atualização…',
                    call('plugin:android-updater|downloadAndInstall', {
                        channel: selectedAndroidUpdateChannel,
                        expectedTagName: release.tagName,
                        expectedVersionCode: release.latestVersionCode,
                    }),
                );
                if (result.permissionRequired) {
                    androidUpdatePermissionRequired = true;
                    androidUpdateStatusOverride =
                        'O Android ainda não autorizou instalações desta fonte. Libere a permissão e toque em Atualizar novamente.';
                    updateStatus.textContent = androidUpdateStatusOverride;
                    permissionButton.hidden = false;
                    permissionHelp.hidden = false;
                    return;
                }
                pendingAndroidUpdate = null;
                store.set(
                    androidUpdatePendingKey(selectedAndroidUpdateChannel),
                    null,
                );
                androidUpdatePermissionRequired = false;
                androidUpdateStatusOverride =
                    'APK validado e enviado ao instalador oficial. Confirme a atualização na tela do Android para concluir.';
                updateStatus.textContent = androidUpdateStatusOverride;
                checkButton.textContent = 'Atualizações';
            } catch (error) {
                androidUpdateStatusOverride = `Falha ao preparar a atualização: ${error.message}`;
                updateStatus.textContent = androidUpdateStatusOverride;
                await loadSignatureDiagnostics();
            } finally {
                androidUpdateInstallInProgress = false;
                if (updateStatus.isConnected) {
                    checkButton.disabled = false;
                    if (pendingAndroidUpdate)
                        checkButton.textContent = 'Atualizar';
                }
            }
        };

        channelSelect.onchange = () => {
            const nextChannel =
                channelSelect.value === 'beta' ? 'beta' : 'stable';
            if (nextChannel === selectedAndroidUpdateChannel) return;
            selectedAndroidUpdateChannel = nextChannel;
            store.set(ANDROID_UPDATE_CHANNEL_KEY, nextChannel);
            void call('plugin:android-updater|configureNotifications', {
                channel: nextChannel,
            }).catch((error) => {
                logEvent(
                    'WARN',
                    'não foi possível atualizar o canal das notificações',
                    {
                        source: 'application_log',
                        operation: 'updater',
                        component: 'android_updater',
                        phase: 'updater_check_release',
                        codeRef: 'web.app.updater.check_update',
                        errorType: error?.name,
                    },
                );
            });
            pendingAndroidUpdate = store.get(
                androidUpdatePendingKey(nextChannel),
                null,
            );
            if (
                !pendingAndroidUpdate ||
                typeof pendingAndroidUpdate !== 'object' ||
                !pendingAndroidUpdate.updateAvailable
            ) {
                pendingAndroidUpdate = null;
            }
            lastAndroidUpdateResult = null;
            androidUpdateCheckError = '';
            androidUpdateStatusOverride = '';
            androidUpdatePermissionRequired = false;
            renderUpdateState();
            void checkAndroidUpdate({
                manual: true,
                channel: nextChannel,
            }).catch((error) => {
                androidUpdateCheckError = error.message || String(error);
                renderUpdateState();
            });
        };

        checkButton.onclick = async () => {
            if (pendingAndroidUpdate) {
                await prepareAndroidUpdate();
                return;
            }

            checkButton.disabled = true;
            androidUpdateStatusOverride = '';
            updateStatus.textContent = `Consultando o canal ${selectedAndroidUpdateChannel === 'beta' ? 'Beta' : 'Estável'}…`;
            permissionButton.hidden = true;
            permissionHelp.hidden = true;
            androidUpdatePermissionRequired = false;
            updateNotes.hidden = true;
            try {
                const result = await checkAndroidUpdate({ manual: true });
                if (!updateStatus.isConnected) return;
                if (result && result.updateAvailable) {
                    await prepareAndroidUpdate();
                } else if (result) {
                    toast('Você já está usando a versão mais recente.', 3500);
                }
            } catch (error) {
                androidUpdateCheckError = error.message || String(error);
                androidUpdateStatusOverride = `Não foi possível verificar atualizações: ${androidUpdateCheckError}`;
                if (updateStatus.isConnected)
                    updateStatus.textContent = androidUpdateStatusOverride;
            } finally {
                if (updateStatus.isConnected) renderUpdateState();
            }
        };

        permissionButton.onclick = async () => {
            permissionButton.disabled = true;
            try {
                const result = await call(
                    'plugin:android-updater|requestInstallPermission',
                );
                if (!result.opened) {
                    androidUpdatePermissionRequired = false;
                    permissionButton.hidden = true;
                    permissionHelp.hidden = true;
                }
                androidUpdateStatusOverride = result.opened
                    ? 'Conclua a permissão nas configurações do Android. Depois volte ao CineHub e toque em Atualizar.'
                    : 'A permissão para instalar apps já está liberada. Toque em Atualizar para continuar.';
                updateStatus.textContent = androidUpdateStatusOverride;
            } catch (error) {
                updateStatus.textContent = `Não foi possível abrir a permissão do Android: ${error.message}`;
            } finally {
                permissionButton.disabled = false;
            }
        };
    }
    const toggle = $('#torrent-stats-pref');
    const panel = $('#torrent-stats-panel');
    const content = $('#torrent-stats-content');
    const refresh = async () => {
        if (!toggle.checked || !content.isConnected) return;
        try {
            const s = await call('torrent_stats');
            if (!content.isConnected || !toggle.checked) return;
            if (!s.active) {
                content.innerHTML =
                    '<p>Nenhum torrent ativo no momento. Abra um torrent para acompanhar a rede.</p>';
                return;
            }
            const pct =
                s.totalBytes > 0
                    ? Math.min(100, (s.downloadedBytes / s.totalBytes) * 100)
                    : 0;
            content.innerHTML = `
        <div class="torrent-stat-grid">
          <div><span>Download</span><strong>${esc(formatRate(s.downloadSpeedBytes))}</strong></div>
          <div><span>Upload</span><strong>${esc(formatRate(s.uploadSpeedBytes))}</strong></div>
          <div><span>Peers conectados</span><strong>${esc(s.peers)}</strong></div>
          <div><span>Peers descobertos</span><strong>${esc(s.peersSeen)}</strong></div>
          <div><span>Baixado</span><strong>${esc(formatBytes(s.downloadedBytes))} / ${esc(formatBytes(s.totalBytes))}</strong></div>
          <div><span>Estado</span><strong>${esc(s.state || '—')}</strong></div>
        </div>
        <div class="stats-progress" role="progressbar" aria-label="Progresso do torrent" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${pct.toFixed(1)}"><span style="width:${pct.toFixed(1)}%"></span></div>
        ${s.error ? `<p class="muted small">${esc(s.error)}</p>` : ''}`;
        } catch (err) {
            if (content.isConnected)
                content.textContent = `Não foi possível obter as estatísticas: ${err.message}`;
        }
    };
    toggle.onchange = () => {
        store.set('showTorrentStats', toggle.checked);
        panel.hidden = !toggle.checked;
        if (torrentStatsTimer !== null) clearInterval(torrentStatsTimer);
        torrentStatsTimer = null;
        if (toggle.checked) {
            refresh();
            torrentStatsTimer = setInterval(refresh, 2000);
        }
    };
    $('#torrent-stats-refresh').onclick = refresh;
    if (enabled) {
        refresh();
        torrentStatsTimer = setInterval(refresh, 2000);
    }
}

// ---------- Biblioteca (favoritos no navegador) ----------

function getFavs() {
    const list = store.get('favs', []);
    return Array.isArray(list) ? list : [];
}

function isFav(id) {
    return getFavs().some((f) => f.id === id);
}

function toggleFav(meta) {
    const list = getFavs();
    const i = list.findIndex((f) => f.id === meta.id);
    if (i < 0 && list.length >= MAX_FAVS) {
        toast(
            `A biblioteca já tem ${MAX_FAVS} títulos. Remova algum para adicionar outro.`,
        );
        return;
    }
    if (i >= 0) list.splice(i, 1);
    else
        list.unshift({
            id: meta.id,
            type: meta.type,
            ...(meta.catalogKind === 'anime' ? { catalogKind: 'anime' } : {}),
            ...(meta.catalogProvider
                ? { catalogProvider: meta.catalogProvider }
                : {}),
            name: meta.name,
            poster: meta.poster || '',
            releaseInfo: meta.releaseInfo || '',
        });
    store.set('favs', list);
}

// ---------- Roteamento ----------

// Título da aba por seção (o título de um detalhe ou de um player é definido na própria página).
const PAGE_TITLES = {
    home: 'Início',
    movies: 'Filmes',
    series: 'Séries',
    animes: 'Animes',
    search: 'Pesquisar',
    library: 'Biblioteca',
    addons: 'Addons',
    settings: 'Configurações',
};

const NAV = {
    home: (alive) => homePage(alive),
    movies: (alive) => catalogPage('movie', 'Filmes', alive),
    series: (alive) => catalogPage('series', 'Séries', alive),
    animes: (alive) => catalogPage('anime', 'Animes', alive),
    search: () =>
        searchPage(
            new URLSearchParams(location.hash.split('?')[1] || '').get('q') ||
                '',
        ),
    library: () => libraryPage(),
    settings: () => settingsPage(),
    addons: () => addonsPage(),
};

let routeSeq = 0;
let androidComposeBootstrapStarted = false;
async function route() {
    if (IS_ANDROID && IS_TAURI) {
        // Mesmo eventos de hash externos/legados não podem reativar uma rota Web.
        if (sectionOf() !== 'home') history.replaceState(null, '', '#/');
        if (
            window.CineHubNative?.sessionId ||
            document.body.classList.contains('android-compose-unavailable') ||
            androidComposeBootstrapStarted
        )
            return;
        // A Home nativa só pode iniciar uma vez; um hashchange durante o carregamento
        // não deve disparar uma segunda descoberta/download dos mesmos catálogos.
        androidComposeBootstrapStarted = true;
    }
    if (!IS_TAURI) {
        document.body.classList.add('pwa-preview');
        document.title = 'CineHub · versão web';
        document
            .querySelectorAll('[data-nav]')
            .forEach((link) => link.removeAttribute('aria-current'));
        window.CineHubPwa?.render();
        return;
    }
    // Interrompe as chamadas da tela anterior antes de iniciar a próxima rota.
    cancelActiveCatalogRequests();
    const seq = ++routeSeq;
    const alive = () => seq === routeSeq;
    if (sectionOf() !== 'settings' && torrentStatsTimer !== null) {
        clearInterval(torrentStatsTimer);
        torrentStatsTimer = null;
    }

    const path = location.hash.replace(/^#\/?/, '').split('?')[0];
    const [section, kind, id, contentKind] = path.split('/');
    const active = section === 'detail' ? '' : section || 'home';
    document.body.classList.toggle('search-active', active === 'search');
    document.body.classList.toggle(
        'catalog-active',
        ['movies', 'series', 'animes'].includes(active),
    );
    document.body.classList.toggle('animes-active', active === 'animes');
    if (player.classList.contains('hidden') && section !== 'detail') {
        document.title = PAGE_TITLES[active]
            ? `${PAGE_TITLES[active]} · CineHub`
            : 'CineHub';
    }
    document.querySelectorAll('[data-nav]').forEach((a) => {
        const on = a.dataset.nav === active;
        a.classList.toggle('active', on);
        if (on) a.setAttribute('aria-current', 'page');
        else a.removeAttribute('aria-current');
    });

    try {
        if (section === 'detail')
            await detailPage(
                kind,
                decodeURIComponent(id || ''),
                alive,
                contentKind === 'anime' ? 'anime' : '',
            );
        else await (NAV[section || 'home'] || NAV.home)(alive);
    } catch (err) {
        if (alive()) showError(err);
    }
    if (alive()) {
        const announcer = $('#route-announcer');
        if (announcer) {
            const title =
                PAGE_TITLES[active] ||
                (section === 'detail' ? 'Detalhes' : 'Início');
            announcer.textContent = `Tela: ${title}`;
        }
        focusContent();
        markCinematicIntroRouteReady();
    }
}

let usingKeys = false;
// "/" foca a pesquisa (fora de campos de texto).
document.addEventListener('keydown', (e) => {
    if (IS_ANDROID && IS_TAURI) return;
    if (e.key !== '/' || e.ctrlKey || e.metaKey || e.altKey) return;
    const el = document.activeElement;
    const typing =
        el instanceof HTMLInputElement ||
        el instanceof HTMLTextAreaElement ||
        el?.isContentEditable;
    if (typing || !player.classList.contains('hidden') || confirmDialog.open)
        return;
    e.preventDefault();
    const section = sectionOf();
    if (document.body.classList.contains('tv-mode')) {
        if (section === 'search') {
            const searchInput = $('#sq');
            searchInput?.focus();
            searchInput?.select();
        } else {
            focusSearchAfterNavigation = true;
            location.hash = '#/search?q=' + encodeURIComponent(topQ.value);
        }
        return;
    }
    const catalogInput = ['movies', 'series', 'animes'].includes(section)
        ? $('#catalog-search-input')
        : null;
    if (catalogInput) {
        catalogInput.focus();
        catalogInput.select();
        return;
    }
    const target = topQ;
    target?.focus();
    target?.select();
});

document.addEventListener('keydown', () => (usingKeys = true), true);
document.addEventListener('pointerdown', () => (usingKeys = false), true);

function focusContent() {
    if (!usingKeys) return;
    const a = document.activeElement;
    if (a && a !== document.body && !a.closest('.sidebar')) return;
    const first = view.querySelector(
        '.strip a, #rows a, #view a[href], #view button:not([disabled])',
    );
    first?.focus({ preventScroll: true });
}

topQ.maxLength = SEARCH_MAX_CHARS;
topQ.addEventListener('compositionstart', () =>
    composingSearchInputs.add(topQ),
);
topQ.addEventListener('compositionend', () =>
    composingSearchInputs.delete(topQ),
);
$('#top-search-form').onsubmit = (event) => {
    event.preventDefault();
    flushSearch(topQ, (value) => setSearch(value));
};

// Solicita consentimento uma única vez, logo na primeira abertura do app.
function requestTelemetryConsent() {
    const telemetry = window.CineHubTelemetry;
    if (!telemetry || telemetry.hasDecision()) return;

    const dialog = document.createElement('dialog');
    dialog.setAttribute('aria-labelledby', 'telemetry-consent-title');
    dialog.setAttribute('aria-describedby', 'telemetry-consent-description');
    dialog.innerHTML = `
    <div class="dialog-box">
      <h2 id="telemetry-consent-title">Ajude a melhorar o CineHub</h2>
      <p id="telemetry-consent-description">Você permite o envio de diagnósticos técnicos para ajudar a identificar erros e melhorar o aplicativo?</p>
      <p class="muted small">Opcional. Enviamos somente categorias de erros, versão do app quando disponível e plataforma. Não enviamos títulos assistidos, histórico, addons, URLs, magnets, arquivos, mensagens brutas ou seu endereço IP para o GitHub. Para limitar abusos, o serviço recebe o endereço de rede da conexão, calcula um hash temporário e mantém essa chave no Cloudflare KV por até 2 minutos; a infraestrutura da Cloudflare também pode processar metadados de conexão. O hash não é incluído nas Issues. O envio pode consumir dados móveis. Você pode mudar sua escolha a qualquer momento em Configurações → Dados e privacidade.</p>
      <div class="dialog-actions">
        <button id="telemetry-consent-no" class="chip" type="button">Não permitir</button>
        <button id="telemetry-consent-yes" class="danger" type="button">Permitir</button>
      </div>
    </div>`;
    const saveChoice = (enabled) => {
        if (!telemetry.setEnabled(enabled)) {
            toast(
                'Não foi possível salvar sua escolha neste aparelho. O envio de diagnósticos permanecerá desativado.',
            );
            telemetry.setEnabled(false);
        }
        dialog.close();
        dialog.remove();
    };
    dialog
        .querySelector('#telemetry-consent-no')
        .addEventListener('click', () => saveChoice(false));
    dialog
        .querySelector('#telemetry-consent-yes')
        .addEventListener('click', () => saveChoice(true));
    dialog.addEventListener('cancel', (event) => {
        event.preventDefault();
        saveChoice(false);
    });
    document.body.append(dialog);
    dialog.showModal();
}

if (!IS_ANDROID) requestTelemetryConsent();
installNavigationSounds();
startCinematicIntro();

logEvent('INFO', `app iniciado (${IS_ANDROID ? 'android' : 'desktop'})`);
window.addEventListener('hashchange', route);
route();
if (IS_ANDROID) {
    void call('plugin:android-updater|configureNotifications', {
        channel: selectedAndroidUpdateChannel,
    }).catch((error) => {
        logEvent(
            'WARN',
            'não foi possível agendar notificações de atualização',
            {
                source: 'application_log',
                operation: 'updater',
                component: 'android_updater',
                phase: 'updater_check_release',
                codeRef: 'web.app.updater.check_update',
                errorType: error?.name,
            },
        );
    });
    void checkAndroidUpdate().catch((error) => {
        if (error?.telemetryReported) return;
        logEvent(
            'WARN',
            `verificação automática de atualização falhou: ${error.message || String(error)}`,
            {
                source: 'application_log',
                operation: 'updater',
                component: 'web_updater',
                phase: 'updater_check_release',
                codeRef: 'web.app.updater.check_update',
                errorType: error?.name,
            },
        );
    });
} else {
    void checkDesktopUpdateOnStartup();
}

// A navegação D-pad é centralizada em web/remote-navigation.js.
