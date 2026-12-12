const MAX_BODY_BYTES = 8 * 1024;
const MAX_MESSAGE_CHARS = 240;
const ALLOWED_EVENTS = new Set([
    "frontend.error",
    "frontend.unhandled_rejection",
    "playback.error",
    "playback.start_failure",
    "updater.error",
    "catalog.error",
    "ui.anomaly",
    "performance.slow_operation",
]);
const ALLOWED_PLATFORMS = new Set([
    "android",
    "android-tv",
    "windows",
    "linux",
    "macos",
    "unknown",
]);
const ALLOWED_SUBSYSTEMS = new Set([
    "runtime",
    "playback",
    "torrent",
    "catalog",
    "updater",
    "storage",
    "native_bridge",
    "performance",
    "resources",
    "ui",
    "addons",
    "search",
    "network",
    "permissions",
    "configuration",
    "backend",
]);
const ALLOWED_FAILURES = new Set([
    "unhandled_promise",
    "start_failed",
    "playback_pipeline",
    "torrent_session",
    "catalog_source",
    "update_flow",
    "storage_operation",
    "ipc_operation",
    "operation_timeout",
    "update_slow_operation",
    "script_error",
    "playback_stall",
    "resource_load_failure",
    "decoder_failure",
    "decoder_hardware_failure",
    "decoder_software_failure",
    "decoder_unknown_failure",
    "ipc_catalog",
    "ipc_addons",
    "ipc_playback",
    "ipc_torrent",
    "ipc_updater",
    "ipc_storage",
    "ipc_diagnostics",
    "ipc_search",
    "ipc_other",
    "network_failure",
    "addon_failure",
    "search_failure",
    "backend_failure",
    "permission_failure",
    "configuration_failure",
    "uncategorized",
]);
const ALLOWED_SEVERITIES = new Set(["error", "warning"]);
const ALLOWED_DIAGNOSTIC_SOURCES = new Set([
    "application_log",
    "window_error",
    "unhandled_rejection",
    "ipc",
    "slow_operation",
    "resource_load",
    "torrent",
    "addon_streams",
    "native_ui",
]);
const ALLOWED_ERROR_TYPES = new Set([
    "Error",
    "TypeError",
    "ReferenceError",
    "RangeError",
    "SyntaxError",
    "URIError",
    "EvalError",
    "PlaybackException",
    "IOException",
    "GitHubRateLimitException",
    "Http4xxException",
    "Http5xxException",
    "InvalidReleaseResponseException",
    "SocketTimeoutException",
    "ConnectTimeoutException",
    "ResponseTimeoutException",
    "ReadTimeoutException",
    "InterruptedIOException",
    "UnknownHostException",
    "ConnectException",
    "SSLException",
    "IllegalStateException",
    "IllegalArgumentException",
    "SecurityException",
    "CodecException",
    "DecoderException",
    "DecoderInitializationException",
    "AudioSinkWriteException",
    "NativeCommandError",
    "unknown",
]);
const ALLOWED_OPERATIONS = new Set([
    "catalog",
    "addons",
    "playback",
    "torrent",
    "updater",
    "storage",
    "diagnostics",
    "search",
    "other",
    "script",
    "stylesheet",
    "image",
    "video",
    "audio",
    "network",
    "permissions",
    "configuration",
    "backend",
    "unknown",
]);
const ALLOWED_COMPONENTS = new Set([
    "android_exoplayer",
    "android_updater",
    "web_player",
    "torrent_engine",
    "native_bridge",
    "web_runtime",
    "resource_loader",
    "catalog",
    "storage",
    "native_catalog",
    "addon_manager",
    "native_playback",
    "native_torrent",
    "native_updater",
    "native_storage",
    "native_search",
    "native_diagnostics",
    "native_backend",
    "compose_streams",
    "addon_client",
    "player",
    "web_catalog",
    "web_addons",
    "web_search",
    "web_storage",
    "web_updater",
    "web_network",
    "network",
    "permissions",
    "configuration",
    "unknown",
]);
const ALLOWED_PHASES = new Set([
    "argument_validation",
    "media_validation",
    "player_initialization",
    "subtitle_configuration",
    "media_item_setup",
    "seek",
    "prepare",
    "decoder_initialization",
    "decoder_decoding",
    "decoder_runtime",
    "playback_runtime",
    "native_bridge_call",
    "addon_list",
    "addon_manifest_check",
    "manifest_install",
    "addon_remove",
    "torrent_open",
    "torrent_select_file",
    "torrent_close",
    "torrent_stats",
    "torrent_status",
    "metadata_ready",
    "playback_failed",
    "play_command_accepted",
    "open_failed",
    "stream_lookup_failed",
    "stream_lookup_completed",
    "updater_check_release",
    "updater_download_install",
    "updater_permission",
    "updater_release_fetch",
    "updater_apk_download",
    "updater_digest_verify",
    "updater_signature_verify",
    "updater_package_install",
    "updater_unknown",
    "script_execution",
    "resource_loading",
    "request_start",
    "response_validation",
    "data_parsing",
    "state_persistence",
    "permission_check",
    "initialization",
    "shutdown",
    "unknown",
]);
const ALLOWED_CODE_REFS = new Set([
    "android.exoplayer.play.validate_args",
    "android.exoplayer.play.validate_media",
    "android.exoplayer.player.build",
    "android.exoplayer.subtitles.configure",
    "android.exoplayer.media_item.set",
    "android.exoplayer.player.seek",
    "android.exoplayer.player.prepare",
    "android.exoplayer.network.timeout",
    "android.exoplayer.network.request_error",
    "android.exoplayer.network.resource_not_found",
    "android.exoplayer.media.parse_error",
    "android.exoplayer.decoder.initialize",
    "android.exoplayer.decoder.decode",
    "android.exoplayer.playback.listener_error",
    "android.exoplayer.analytics.audio_codec_error",
    "android.exoplayer.analytics.video_codec_error",
    "android.exoplayer.analytics.dropped_frames",
    "android.exoplayer.analytics.startup_latency",
    "android.exoplayer.analytics.rebuffering",
    "web.app.native_call",
    "web.app.addons.list",
    "web.app.addons.check_manifest",
    "web.app.addon_install",
    "web.app.addons.remove",
    "web.app.compose_streams.torrent_status",
    "web.app.torrent.open",
    "web.app.torrent.select_file",
    "web.app.torrent.close",
    "web.app.torrent.stats",
    "web.app.updater.check_update",
    "web.app.updater.download_install",
    "web.app.updater.request_install_permission",
    "web.app.unhandled_rejection",
    "web.app.window_error",
    "web.app.resource_load",
    "unknown",
]);
const CODE_REF_LOCATIONS = {
    "android.exoplayer.play.validate_args":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#play",
    "android.exoplayer.play.validate_media":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#play",
    "android.exoplayer.player.build":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer",
    "android.exoplayer.subtitles.configure":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer",
    "android.exoplayer.media_item.set":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer",
    "android.exoplayer.player.seek":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer",
    "android.exoplayer.player.prepare":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer",
    "android.exoplayer.network.timeout":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.network.request_error":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.network.resource_not_found":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.media.parse_error":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.decoder.initialize":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.decoder.decode":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.playback.listener_error":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlayerError)",
    "android.exoplayer.analytics.audio_codec_error":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (AnalyticsListener.onAudioCodecError)",
    "android.exoplayer.analytics.video_codec_error":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (AnalyticsListener.onVideoCodecError)",
    "android.exoplayer.analytics.dropped_frames":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (AnalyticsListener.onDroppedVideoFrames)",
    "android.exoplayer.analytics.startup_latency":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (AnalyticsListener.onRenderedFirstFrame)",
    "android.exoplayer.analytics.rebuffering":
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ExoPlayerPlugin.kt#openPlayer (Player.Listener.onPlaybackStateChanged)",
    "web.app.native_call": "web/app.js#call",
    "web.app.addons.list":
        "web/app.js#loadComposeAddons or refreshInstalled; src-tauri/src/commands.rs#list_addons",
    "web.app.addons.check_manifest":
        "web/app.js#checkCommunityAddons; src-tauri/src/commands.rs#check_addon_manifest",
    "web.app.addon_install":
        "web/app.js#addon_action or addon_manual_install; src-tauri/src/commands.rs#install_addon",
    "web.app.addons.remove":
        "web/app.js#addon_action or renderInstalled; src-tauri/src/commands.rs#remove_addon",
    "web.app.compose_streams.torrent_status":
        "web/app.js#updateComposeTorrentStatus",
    "web.app.torrent.open": "web/app.js#openTorrentSource (torrent_open)",
    "web.app.torrent.select_file":
        "web/app.js#pickTorrentVideo (torrent_select_file)",
    "web.app.torrent.close": "web/app.js#closeTorrentToken (torrent_close)",
    "web.app.torrent.stats": "web/app.js#call (torrent_stats)",
    "web.app.updater.check_update": "web/app.js#call (checkUpdate)",
    "web.app.updater.download_install": "web/app.js#call (downloadAndInstall)",
    "web.app.updater.request_install_permission":
        "web/app.js#call (requestInstallPermission)",
    "web.app.unhandled_rejection": "web/app.js#unhandledrejection",
    "web.app.window_error": "web/app.js#window.error",
    "web.app.resource_load": "web/app.js#resource.load",
    unknown: "não identificado",
};

function json(data, status = 200, origin = "", extraHeaders = {}) {
    const headers = {
        "content-type": "application/json; charset=utf-8",
        "cache-control": "no-store",
        vary: "Origin",
        ...extraHeaders,
    };
    if (origin) headers["access-control-allow-origin"] = origin;
    return new Response(JSON.stringify(data), { status, headers });
}

export function cleanText(value, max = MAX_MESSAGE_CHARS) {
    return (
        String(value ?? "")
            // Header boundaries are ambiguous in free text; discard the rest of that line to prevent
            // values such as "Authorization: Bearer <token>" from leaking the second whitespace token.
            .replace(
                /(^|[\s{"',])["']?(proxy-authorization|set-cookie|authorization|cookie|x-api-key|x-auth-token)["']?[ \t]*:[^\r\n]*/gim,
                "$1$2=[redacted]",
            )
            .replace(/https?:\/\/\S+/gi, "[url]")
            .replace(/magnet:\S+/gi, "[magnet]")
            .replace(/\b(?:\d{1,3}\.){3}\d{1,3}\b/g, "[ip]")
            .replace(/\b[\da-f]{32,64}\b/gi, "[hash]")
            .replace(
                /(^|[^a-z0-9])(token|secret|password|apikey|api_key|authorization|cookie|session|credential|csrf|jwt|x-api-key|x-auth-token)\s*[:=]\s*[^\s,;]+/gim,
                "$1$2=[redacted]",
            )
            .replace(/[\r\n\t]+/g, " ")
            .slice(0, max)
    );
}

async function readBoundedBody(request, maxBytes) {
    const reader = request.body?.getReader();
    if (!reader) return { text: "" };
    const chunks = [];
    let totalBytes = 0;
    try {
        while (true) {
            const { done, value } = await reader.read();
            if (done) break;
            const chunk =
                value instanceof Uint8Array ? value : new Uint8Array(value);
            totalBytes += chunk.byteLength;
            if (totalBytes > maxBytes) {
                try {
                    await reader.cancel("payload_too_large");
                } catch {
                    /* stream already closed */
                }
                return { tooLarge: true };
            }
            chunks.push(chunk);
        }
        const bytes = new Uint8Array(totalBytes);
        let offset = 0;
        for (const chunk of chunks) {
            bytes.set(chunk, offset);
            offset += chunk.byteLength;
        }
        return {
            text: new TextDecoder("utf-8", { fatal: true }).decode(bytes),
        };
    } catch {
        return { invalid: true };
    } finally {
        try {
            reader.releaseLock();
        } catch {
            /* canceled or already released */
        }
    }
}

function base64url(bytes) {
    let binary = "";
    for (const byte of bytes) binary += String.fromCharCode(byte);
    return btoa(binary)
        .replace(/=/g, "")
        .replace(/\+/g, "-")
        .replace(/\//g, "_");
}

async function githubInstallationToken(env) {
    const now = Math.floor(Date.now() / 1000);
    const header = base64url(
        new TextEncoder().encode(JSON.stringify({ alg: "RS256", typ: "JWT" })),
    );
    const payload = base64url(
        new TextEncoder().encode(
            JSON.stringify({
                iat: now - 30,
                exp: now + 8 * 60,
                iss: env.GITHUB_APP_ID,
            }),
        ),
    );
    const unsigned = header + "." + payload;
    const pem = env.GITHUB_APP_PRIVATE_KEY.replace(/\\n/g, "\n");
    const body = pem.replace(
        /-----BEGIN (?:RSA )?PRIVATE KEY-----|-----END (?:RSA )?PRIVATE KEY-----|\s/g,
        "",
    );
    let der = Uint8Array.from(atob(body), (c) => c.charCodeAt(0));
    if (pem.includes("BEGIN RSA PRIVATE KEY")) {
        const derLength = (length) => {
            if (length < 128) return Uint8Array.of(length);
            const bytes = [];
            for (let n = length; n > 0; n = Math.floor(n / 256))
                bytes.unshift(n & 255);
            return Uint8Array.of(0x80 | bytes.length, ...bytes);
        };
        const algorithm = Uint8Array.from([
            0x30, 0x0d, 0x06, 0x09, 0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01,
            0x01, 0x01, 0x05, 0x00,
        ]);
        const version = Uint8Array.from([0x02, 0x01, 0x00]);
        const octetHeader = Uint8Array.from([0x04, ...derLength(der.length)]);
        const inner = new Uint8Array(
            version.length + algorithm.length + octetHeader.length + der.length,
        );
        inner.set(version, 0);
        inner.set(algorithm, version.length);
        inner.set(octetHeader, version.length + algorithm.length);
        inner.set(der, version.length + algorithm.length + octetHeader.length);
        der = new Uint8Array([0x30, ...derLength(inner.length), ...inner]);
    }
    const key = await crypto.subtle.importKey(
        "pkcs8",
        der,
        { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
        false,
        ["sign"],
    );
    const signature = await crypto.subtle.sign(
        "RSASSA-PKCS1-v1_5",
        key,
        new TextEncoder().encode(unsigned),
    );
    const jwt = unsigned + "." + base64url(new Uint8Array(signature));
    const response = await fetch(
        `https://api.github.com/app/installations/${env.GITHUB_INSTALLATION_ID}/access_tokens`,
        {
            method: "POST",
            headers: {
                authorization: `Bearer ${jwt}`,
                accept: "application/vnd.github+json",
                "x-github-api-version": "2022-11-28",
                "user-agent": "CineHub-Telemetry",
            },
        },
    );
    if (!response.ok)
        throw new Error(`GitHub installation token: HTTP ${response.status}`);
    return (await response.json()).token;
}

async function updateIssueOccurrences(env, token, occurrence) {
    const summary = [
        "### Ocorrências",
        "",
        "- **Primeira ocorrência:** " + occurrence.firstSeen,
        "- **Última ocorrência:** " + occurrence.lastSeen,
        "- **Total recebido:** " + occurrence.count,
    ].join("\n");
    const previous = String(occurrence.body || "");
    const body = previous.includes("### Ocorrências")
        ? previous.slice(0, previous.indexOf("### Ocorrências")).trimEnd() +
          "\n\n" +
          summary
        : (previous + "\n\n" + summary).trim();
    const response = await fetch(
        "https://api.github.com/repos/" +
            env.GITHUB_REPOSITORY +
            "/issues/" +
            occurrence.issue,
        {
            method: "PATCH",
            headers: {
                authorization: "Bearer " + token,
                accept: "application/vnd.github+json",
                "content-type": "application/json",
                "x-github-api-version": "2022-11-28",
                "user-agent": "CineHub-Telemetry",
            },
            body: JSON.stringify({ body }),
        },
    );
    if (!response.ok)
        throw new Error("GitHub issue update: HTTP " + response.status);
    return body;
}
async function findIssueByFingerprint(env, token, fingerprint) {
    const marker = `<!-- cinehub-fingerprint:${fingerprint} -->`;
    const query = `repo:${env.GITHUB_REPOSITORY} is:issue in:body "${marker}"`;
    const url =
        "https://api.github.com/search/issues?q=" +
        encodeURIComponent(query) +
        "&per_page=1";
    // Esta busca roda dentro do coordenador por fingerprint. As tentativas também
    // recuperam uma Issue criada antes de uma interrupção, caso o KV ainda não a registre.
    for (const delayMs of [0, 250, 750]) {
        if (delayMs)
            await new Promise((resolve) => setTimeout(resolve, delayMs));
        const response = await fetch(url, {
            headers: {
                authorization: "Bearer " + token,
                accept: "application/vnd.github+json",
                "x-github-api-version": "2022-11-28",
                "user-agent": "CineHub-Telemetry",
            },
        });
        if (!response.ok)
            throw new Error(
                "GitHub issue recovery search: HTTP " + response.status,
            );
        const result = await response.json();
        if (!result || !Array.isArray(result.items)) {
            throw new Error("GitHub issue recovery search: invalid response");
        }
        const issue = result.items.find((item) =>
            String(item.body || "").includes(marker),
        );
        if (issue) return issue;
    }
    return null;
}

async function createIssue(env, token, event, fingerprint) {
    const title = `[Telemetria] ${event.event}: ${event.message.slice(0, 90)}`;
    const body = [
        "<!-- cinehub-telemetry -->",
        "<!-- cinehub-auto-fix -->",
        `<!-- cinehub-fingerprint:${fingerprint} -->`,
        "## Relatório automático do CineHub",
        "",
        "> Relatório técnico sanitizado. Não contém logs brutos, títulos assistidos, URLs de addons ou identificadores pessoais.",
        "",
        `- **Evento:** ${event.event}`,
        `- **Versão:** ${event.version}`,
        `- **Plataforma:** ${event.platform}`,
        `- **Subsistema:** ${event.subsystem}`,
        `- **Tipo de falha:** ${event.failure}`,
        `- **Severidade:** ${event.severity}`,
        `- **Origem diagnóstica:** ${event.diagnosticSource}`,
        `- **Tipo de erro:** ${event.errorType}`,
        `- **Operação:** ${event.operation}`,
        `- **Componente:** ${event.component}`,
        `- **Etapa:** ${event.phase}`,
        `- **Referência de código:** ${event.codeRef}`,
        `- **Localização sugerida:** ${CODE_REF_LOCATIONS[event.codeRef] || CODE_REF_LOCATIONS.unknown}`,
        ...(event.durationMs === null
            ? []
            : [`- **Duração:** ${event.durationMs} ms`]),
        `- **Deduplicação:** envios idênticos serão suprimidos por 30 dias`,
        "",
        "### Mensagem",
        event.message,
        "",
        "### Observação",
        "Issue criada automaticamente. Investigue a causa raiz, acrescente testes e proponha a correção em uma PR. Não faça merge nem publique releases.",
    ].join("\n");
    const response = await fetch(
        `https://api.github.com/repos/${env.GITHUB_REPOSITORY}/issues`,
        {
            method: "POST",
            headers: {
                authorization: `Bearer ${token}`,
                accept: "application/vnd.github+json",
                "content-type": "application/json",
                "x-github-api-version": "2022-11-28",
                "user-agent": "CineHub-Telemetry",
            },
            body: JSON.stringify({ title, body }),
        },
    );
    if (!response.ok) throw new Error(`GitHub issue: HTTP ${response.status}`);
    return response.json();
}

// One Durable Object per fingerprint serializes all deliveries for that event key.
// Unlike KV, a Durable Object is a single coordination point across Worker isolates.
export class TelemetryDedupe {
    constructor(ctx, env) {
        this.ctx = ctx;
        this.env = env;
        this.queue = Promise.resolve();
    }

    fetch(request) {
        const operation = this.queue.then(() => this.process(request));
        this.queue = operation.then(
            () => undefined,
            () => undefined,
        );
        return operation;
    }

    async process(request) {
        const { event, fingerprint } = await request.json();
        if (!event || !/^[a-f0-9]{24}$/.test(fingerprint || "")) {
            return json({ error: "invalid_internal_request" }, 400);
        }
        const env = this.env;
        const dedupeKey = `dedupe:${fingerprint}`;
        const existing = await env.TELEMETRY_KV.get(dedupeKey);
        if (existing) {
            let occurrence;
            try {
                occurrence = JSON.parse(existing);
                if (!occurrence || typeof occurrence !== "object")
                    throw new Error("legacy");
            } catch {
                // Compatibilidade com fingerprints gravados pela versão anterior (somente número da Issue).
                occurrence = {
                    issue: Number(existing),
                    firstSeen: new Date().toISOString(),
                    lastSeen: null,
                    count: 1,
                };
            }
            occurrence.count = Math.min(
                1000000,
                Math.max(1, Number(occurrence.count) || 1) + 1,
            );
            occurrence.lastSeen = new Date().toISOString();
            if (occurrence.body && occurrence.issue) {
                let upstreamStage = "installation_token";
                try {
                    const token = await githubInstallationToken(env);
                    upstreamStage = "update_issue";
                    occurrence.body = await updateIssueOccurrences(
                        env,
                        token,
                        occurrence,
                    );
                } catch (error) {
                    console.error("telemetry_upstream_failed", {
                        stage: upstreamStage,
                        reason: String(error?.message || "unknown").slice(
                            0,
                            120,
                        ),
                    });
                    return json({ error: "upstream_failed" }, 502);
                }
            }
            await env.TELEMETRY_KV.put(dedupeKey, JSON.stringify(occurrence), {
                expirationTtl: 60 * 60 * 24 * 30,
            });
            return json({
                ok: true,
                deduplicated: true,
                issue: occurrence.issue,
                occurrences: occurrence.count,
            });
        }

        let upstreamStage = "installation_token";
        try {
            const token = await githubInstallationToken(env);
            upstreamStage = "recover_issue";
            // Recupera uma Issue criada antes de uma falha parcial ou reinicialização do objeto.
            const recovered = await findIssueByFingerprint(
                env,
                token,
                fingerprint,
            );
            let issue = recovered;
            if (!issue) {
                upstreamStage = "create_issue";
                issue = await createIssue(env, token, event, fingerprint);
            }
            if (!Number.isInteger(issue?.number))
                throw new Error("GitHub issue response: invalid issue");
            const now = new Date().toISOString();
            await env.TELEMETRY_KV.put(
                dedupeKey,
                JSON.stringify({
                    issue: issue.number,
                    body: issue.body || "",
                    firstSeen: now,
                    lastSeen: now,
                    count: 1,
                }),
                { expirationTtl: 60 * 60 * 24 * 30 },
            );
            return json(
                {
                    ok: true,
                    deduplicated: Boolean(recovered),
                    issue: issue.number,
                    occurrences: 1,
                },
                recovered ? 200 : 201,
            );
        } catch (error) {
            console.error("telemetry_upstream_failed", {
                stage: upstreamStage,
                reason: String(error?.message || "unknown").slice(0, 120),
            });
            return json({ error: "upstream_failed" }, 502);
        }
    }
}

export default {
    async fetch(request, env) {
        const url = new URL(request.url);
        const origin = request.headers.get("origin") || "";
        const allowedOrigins = (env.ALLOWED_ORIGINS || "")
            .split(",")
            .map((x) => x.trim())
            .filter(Boolean);
        const originAllowed = !origin || allowedOrigins.includes(origin);
        const responseOrigin = origin && originAllowed ? origin : "";
        const reply = (data, status = 200, extraHeaders = {}) =>
            json(data, status, responseOrigin, extraHeaders);
        if (request.method === "GET" && url.pathname === "/health")
            return reply({ ok: true, service: "cinehub-telemetry" });
        if (request.method === "OPTIONS" && url.pathname === "/v1/events") {
            if (!originAllowed)
                return new Response(null, {
                    status: 403,
                    headers: { vary: "Origin" },
                });
            return new Response(null, {
                status: 204,
                headers: {
                    ...(responseOrigin
                        ? { "access-control-allow-origin": responseOrigin }
                        : {}),
                    "access-control-allow-methods": "POST, OPTIONS",
                    "access-control-allow-headers": "content-type",
                    "access-control-max-age": "86400",
                    vary: "Origin",
                },
            });
        }
        if (request.method !== "POST" || url.pathname !== "/v1/events")
            return reply({ error: "not_found" }, 404);
        if (
            !env.TELEMETRY_KV ||
            !env.TELEMETRY_DEDUPE ||
            !env.GITHUB_APP_ID ||
            !env.GITHUB_APP_PRIVATE_KEY ||
            !env.GITHUB_INSTALLATION_ID ||
            !env.GITHUB_REPOSITORY
        ) {
            return reply({ error: "service_not_configured" }, 503);
        }
        if (!originAllowed) return reply({ error: "origin_not_allowed" }, 403);
        const length = Number(request.headers.get("content-length") || 0);
        if (length > MAX_BODY_BYTES)
            return reply({ error: "payload_too_large" }, 413);
        // Content-Length pode estar ausente ou mentir. Ler em streaming e cancelar assim
        // que o limite for excedido evita materializar payloads arbitrariamente grandes.
        const boundedBody = await readBoundedBody(request, MAX_BODY_BYTES);
        if (boundedBody.tooLarge)
            return reply({ error: "payload_too_large" }, 413);
        if (boundedBody.invalid) return reply({ error: "invalid_body" }, 400);
        const raw = boundedBody.text;
        // O endereço de rede é usado somente em memória para derivar uma chave pseudônima.
        // O KV recebe apenas o hash, com expiração curta; o IP não é enviado ao GitHub.
        const ip = request.headers.get("CF-Connecting-IP") || "unknown";
        const minute = Math.floor(Date.now() / 60000);
        const rateDigest = await crypto.subtle.digest(
            "SHA-256",
            new TextEncoder().encode(`${minute}|${ip}`),
        );
        const rateFingerprint = Array.from(new Uint8Array(rateDigest))
            .slice(0, 16)
            .map((x) => x.toString(16).padStart(2, "0"))
            .join("");
        const rateKey = `rate:${rateFingerprint}:${minute}`;
        const count = Number((await env.TELEMETRY_KV.get(rateKey)) || 0);
        if (count >= 10) {
            const retryAfter = Math.max(
                1,
                60 - Math.floor((Date.now() % 60000) / 1000),
            );
            return reply({ error: "rate_limited" }, 429, {
                "retry-after": String(retryAfter),
            });
        }
        await env.TELEMETRY_KV.put(rateKey, String(count + 1), {
            expirationTtl: 120,
        });

        let input;
        try {
            input = JSON.parse(raw);
        } catch {
            return reply({ error: "invalid_json" }, 400);
        }
        if (
            !input ||
            typeof input !== "object" ||
            Array.isArray(input) ||
            typeof input.message !== "string" ||
            typeof input.version !== "string"
        )
            return reply({ error: "invalid_payload" }, 400);
        if (
            !ALLOWED_EVENTS.has(input.event) ||
            !ALLOWED_PLATFORMS.has(input.platform)
        )
            return reply({ error: "invalid_event" }, 400);
        // Campos diagnósticos são enums fechados. Compatibilidade: clientes antigos recebem defaults.
        const subsystem = input.subsystem ?? "ui";
        const failure = input.failure ?? "uncategorized";
        const severity =
            input.severity ??
            (input.event === "ui.anomaly" ? "warning" : "error");
        const diagnosticSource = input.diagnostic_source ?? "application_log";
        const errorType = input.error_type ?? "unknown";
        const operation = input.operation ?? "unknown";
        const durationMs = input.duration_ms ?? null;
        const component = input.component ?? "unknown";
        const phase = input.phase ?? "unknown";
        const codeRef = input.code_ref ?? "unknown";
        if (
            !ALLOWED_COMPONENTS.has(component) ||
            !ALLOWED_PHASES.has(phase) ||
            !ALLOWED_CODE_REFS.has(codeRef) ||
            !ALLOWED_SUBSYSTEMS.has(subsystem) ||
            !ALLOWED_FAILURES.has(failure) ||
            !ALLOWED_SEVERITIES.has(severity) ||
            !ALLOWED_DIAGNOSTIC_SOURCES.has(diagnosticSource) ||
            !ALLOWED_ERROR_TYPES.has(errorType) ||
            !ALLOWED_OPERATIONS.has(operation) ||
            (durationMs !== null &&
                (!Number.isInteger(durationMs) ||
                    durationMs < 0 ||
                    durationMs > 600000))
        ) {
            return reply({ error: "invalid_diagnostic_metadata" }, 400);
        }
        const event = {
            event: input.event,
            message: cleanText(input.message),
            version: cleanText(input.version, 32),
            platform: input.platform,
            subsystem,
            failure,
            severity,
            diagnosticSource,
            errorType,
            operation,
            component,
            phase,
            codeRef,
            durationMs,
        };
        if (!event.message || !event.version)
            return reply({ error: "missing_fields" }, 400);

        const material = new TextEncoder().encode(
            [
                event.event,
                event.message,
                event.version,
                event.platform,
                event.subsystem,
                event.failure,
                event.severity,
                event.diagnosticSource,
                event.errorType,
                event.operation,
                event.component,
                event.phase,
                event.codeRef,
            ].join("|"),
        );
        const digest = await crypto.subtle.digest("SHA-256", material);
        const fingerprint = Array.from(new Uint8Array(digest))
            .map((x) => x.toString(16).padStart(2, "0"))
            .join("")
            .slice(0, 24);
        if (!env.TELEMETRY_DEDUPE)
            return reply({ error: "service_not_configured" }, 503);
        const id = env.TELEMETRY_DEDUPE.idFromName(fingerprint);
        try {
            const stub = env.TELEMETRY_DEDUPE.get(id);
            const result = await stub.fetch(
                "https://telemetry-dedupe.internal/process",
                {
                    method: "POST",
                    headers: { "content-type": "application/json" },
                    body: JSON.stringify({ event, fingerprint }),
                },
            );
            const data = await result.json();
            return reply(data, result.status);
        } catch (error) {
            console.error("telemetry_dedupe_coordinator_failed", {
                reason: String(error?.message || "unknown").slice(0, 120),
            });
            return reply({ error: "upstream_failed" }, 502);
        }
    },
};
