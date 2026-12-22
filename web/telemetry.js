// Telemetria opcional do CineHub. Nenhum envio sem consentimento explícito.
(() => {
    "use strict";

    const ENDPOINT = "https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events";
    const CONSENT_KEY = "cinehubTelemetryConsent";
    const MAX_PER_MINUTE = 5;
    const DIAGNOSTIC_SOURCES = new Set([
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
    const CATALOG_PROVIDERS = new Set([
        "myanimelist",
        "anilist",
        "kitsu",
        "anisearch",
        "livechart",
        "cinemeta",
        "other",
    ]);
    const ERROR_TYPES = new Set([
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
    const OPERATIONS = new Set([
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
    const COMPONENTS = new Set([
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
    const PHASES = new Set([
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
    const CODE_REFS = new Set([
        "native.torrent.session_init",
        "native.torrent.add_timeout",
        "native.torrent.add",
        "native.torrent.metadata_init",
        "native.torrent.metadata_timeout",
        "native.torrent.prepare",
        "web.app.catalog.anime",
        "web.app.catalog.movie",
        "web.app.catalog.series",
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
    let sentAt = [];
    let versionPromise = null;

    async function appVersion() {
        if (!versionPromise) {
            const getVersion = window.__TAURI__?.app?.getVersion;
            versionPromise =
                typeof getVersion === "function"
                    ? Promise.resolve()
                          .then(() => getVersion.call(window.__TAURI__.app))
                          .catch(() => "unknown")
                    : Promise.resolve("unknown");
        }
        const value = await versionPromise;
        return typeof value === "string" && value.length <= 32
            ? value
            : "unknown";
    }

    function isEnabled() {
        try {
            return localStorage.getItem(CONSENT_KEY) === "true";
        } catch {
            return false;
        }
    }

    function hasDecision() {
        try {
            return localStorage.getItem(CONSENT_KEY) !== null;
        } catch {
            return false;
        }
    }

    function setEnabled(enabled) {
        try {
            const serialized = enabled === true ? "true" : "false";
            localStorage.setItem(CONSENT_KEY, serialized);
            return localStorage.getItem(CONSENT_KEY) === serialized;
        } catch {
            return false;
        }
    }

    function platform() {
        const ua = navigator.userAgent || "";
        if (/Android/i.test(ua))
            return /TV|BRAVIA|AFT|GoogleTV/i.test(ua)
                ? "android-tv"
                : "android";
        if (/Windows/i.test(ua)) return "windows";
        if (/Macintosh|Mac OS X/i.test(ua)) return "macos";
        if (/Linux/i.test(ua)) return "linux";
        return "unknown";
    }

    // Classificação determinística: somente valores de uma lista fixa saem do aparelho.
    // A mensagem original é usada localmente para classificar, nunca é transmitida.
    function classify(level, message) {
        const hint = String(message ?? "")
            .normalize("NFD")
            .replace(/[\u0300-\u036f]/g, "")
            .toLowerCase();
        const severity =
            String(level).toUpperCase() === "ERROR" ? "error" : "warning";
        if (
            hint.startsWith("promessa rejeitada:") ||
            hint.startsWith("promessa rejeitada nao tratada")
        ) {
            return {
                event: "frontend.unhandled_rejection",
                subsystem: "runtime",
                failure: "unhandled_promise",
                severity,
            };
        }
        const ipcGroups = [
            "catalog",
            "addons",
            "playback",
            "torrent",
            "updater",
            "storage",
            "diagnostics",
            "search",
            "other",
        ];
        for (const group of ipcGroups) {
            if (hint === `falha ipc ${group}`) {
                return {
                    event: "frontend.error",
                    subsystem: "native_bridge",
                    failure: `ipc_${group}`,
                    severity,
                };
            }
        }
        if (/falha decoder hardware/.test(hint)) {
            return {
                event: "playback.error",
                subsystem: "playback",
                failure: "decoder_hardware_failure",
                severity,
            };
        }
        if (/falha decoder software/.test(hint)) {
            return {
                event: "playback.error",
                subsystem: "playback",
                failure: "decoder_software_failure",
                severity,
            };
        }
        if (/falha decoder desconhecido/.test(hint)) {
            return {
                event: "playback.error",
                subsystem: "playback",
                failure: "decoder_unknown_failure",
                severity,
            };
        }
        if (/falha decoder/.test(hint)) {
            return {
                event: "playback.error",
                subsystem: "playback",
                failure: "decoder_failure",
                severity,
            };
        }
        if (
            /abrir torrent falhou|player nativo indisponivel|falha ao iniciar reproducao/.test(
                hint,
            )
        ) {
            return {
                event: "playback.start_failure",
                subsystem: "playback",
                failure: "start_failed",
                severity,
            };
        }
        if (/reproduc.*aguardando dados|reproduc.*travada/.test(hint)) {
            return {
                event: "playback.error",
                subsystem: "playback",
                failure: "playback_stall",
                severity: "warning",
            };
        }
        if (/falha ao carregar recurso/.test(hint)) {
            return {
                event: "ui.anomaly",
                subsystem: "resources",
                failure: "resource_load_failure",
                severity: "warning",
            };
        }
        if (
            /reproduc|video|decoder|codec|midia|legenda|audio|player nativo|falha player android|libmpv/.test(
                hint,
            )
        ) {
            return {
                event: "playback.error",
                subsystem: "playback",
                failure: "playback_pipeline",
                severity,
            };
        }
        if (/torrent|magnet|peer|seeder|download/.test(hint)) {
            return {
                event: "playback.error",
                subsystem: "torrent",
                failure: "torrent_session",
                severity,
            };
        }
        if (/catalogo|addon|provedor|fonte|buscar fontes/.test(hint)) {
            return {
                event: "catalog.error",
                subsystem: "catalog",
                failure: "catalog_source",
                severity,
            };
        }
        if (/atualiz|updater|update/.test(hint)) {
            return {
                event: "updater.error",
                subsystem: "updater",
                failure: "update_flow",
                severity,
            };
        }
        if (/armazen|storage|localstorage|backup|persist/.test(hint)) {
            return {
                event: "frontend.error",
                subsystem: "storage",
                failure: "storage_operation",
                severity,
            };
        }
        if (/slow|lenta|demorou|timeout|tempo limite/.test(hint)) {
            return {
                event: "performance.slow_operation",
                subsystem: "performance",
                failure: "operation_timeout",
                severity: "warning",
            };
        }
        if (/ipc|invoke|tauri|comando do player|backend/.test(hint)) {
            return {
                event: "frontend.error",
                subsystem: "native_bridge",
                failure: "ipc_operation",
                severity,
            };
        }
        if (/erro de script|script error/.test(hint)) {
            return {
                event: "frontend.error",
                subsystem: "runtime",
                failure: "script_error",
                severity,
            };
        }
        return {
            event: severity === "error" ? "frontend.error" : "ui.anomaly",
            subsystem: "ui",
            failure: "uncategorized",
            severity,
        };
    }

    function nativeCommandCategory(command) {
        const name = String(command ?? "");
        if (/addon/.test(name)) return "addons";
        if (/catalog|meta|streams|subtitle|skip_segments/.test(name))
            return "catalog";
        if (/player|media_proxy/.test(name)) return "playback";
        if (/torrent/.test(name)) return "torrent";
        if (
            /updater|checkUpdate|downloadAndInstall|requestInstallPermission/.test(
                name,
            )
        )
            return "updater";
        if (/diagnostics/.test(name)) return "diagnostics";
        if (/export/.test(name)) return "storage";
        if (/search|home/.test(name)) return "search";
        return "other";
    }
    function nativeCommandComponent(command) {
        const category = nativeCommandCategory(command);
        return (
            {
                catalog: "native_catalog",
                addons: "addon_manager",
                playback: "native_playback",
                torrent: "native_torrent",
                updater: "native_updater",
                storage: "native_storage",
                diagnostics: "native_diagnostics",
                search: "native_search",
                other: "native_backend",
            }[category] || "native_backend"
        );
    }
    function nativeCommandFailureMessage(command) {
        return "falha IPC " + nativeCommandCategory(command);
    }
    // Contexto por operação: valores fixos e allowlisted, nunca derivados de argumentos.
    function nativeCommandDiagnostic(command) {
        const name = String(command ?? "");
        const addons = {
            list_addons: ["addon_list", "web.app.addons.list"],
            check_addon_manifest: [
                "addon_manifest_check",
                "web.app.addons.check_manifest",
            ],
            install_addon: ["manifest_install", "web.app.addon_install"],
            remove_addon: ["addon_remove", "web.app.addons.remove"],
        }[name];
        if (addons)
            return {
                operation: "addons",
                component: "addon_manager",
                phase: addons[0],
                codeRef: addons[1],
            };
        const updater = {
            "plugin:android-updater|checkUpdate": [
                "updater_check_release",
                "web.app.updater.check_update",
            ],
            "plugin:android-updater|downloadAndInstall": [
                "updater_download_install",
                "web.app.updater.download_install",
            ],
            "plugin:android-updater|requestInstallPermission": [
                "updater_permission",
                "web.app.updater.request_install_permission",
            ],
        }[name];
        if (updater)
            return {
                operation: "updater",
                component: "native_updater",
                phase: updater[0],
                codeRef: updater[1],
            };
        const torrent = {
            torrent_open: ["torrent_open", "web.app.torrent.open"],
            torrent_select_file: [
                "torrent_select_file",
                "web.app.torrent.select_file",
            ],
            torrent_close: ["torrent_close", "web.app.torrent.close"],
            torrent_stats: ["torrent_stats", "web.app.torrent.stats"],
        }[name];
        if (!torrent) return null;
        return {
            operation: "torrent",
            component: "native_torrent",
            phase: torrent[0],
            codeRef: torrent[1],
        };
    }
    // Centraliza o merge dos metadados IPC para que o codeRef específico nunca seja
    // sobrescrito por um fallback genérico no chamador.
    function nativeCommandFailureDetails(
        command,
        updaterDiagnostic,
        nativeError,
    ) {
        const commandDiagnostic = nativeCommandDiagnostic(command) || {};
        const nativeErrorMessage =
            typeof nativeError === "string"
                ? nativeError
                : typeof nativeError?.message === "string"
                  ? nativeError.message
                  : "";
        const torrentStage =
            nativeErrorMessage.match(/^\[(torrent_[a-z_]+)\]/)?.[1] || null;
        const torrentStages = {
            torrent_session_init_failed: [
                "initialization",
                "native.torrent.session_init",
            ],
            torrent_add_timeout: ["torrent_open", "native.torrent.add_timeout"],
            torrent_add_failed: ["torrent_open", "native.torrent.add"],
            torrent_metadata_init_failed: [
                "initialization",
                "native.torrent.metadata_init",
            ],
            torrent_metadata_timeout: [
                "initialization",
                "native.torrent.metadata_timeout",
            ],
            torrent_prepare_failed: ["prepare", "native.torrent.prepare"],
        };
        const stage = torrentStages[torrentStage];
        return {
            ...commandDiagnostic,
            phase:
                updaterDiagnostic?.phase ||
                stage?.[0] ||
                commandDiagnostic.phase ||
                "native_bridge_call",
            durationMs: updaterDiagnostic?.durationMs,
            codeRef:
                stage?.[1] ||
                commandDiagnostic.codeRef ||
                "web.app.native_call",
        };
    }
    function safeErrorType(value) {
        const name = typeof value === "string" ? value : value?.name;
        return ERROR_TYPES.has(name) ? name : "unknown";
    }
    function safeDiagnosticDetails(details = {}) {
        const source = DIAGNOSTIC_SOURCES.has(details.source)
            ? details.source
            : "application_log";
        const operation = OPERATIONS.has(details.operation)
            ? details.operation
            : "unknown";
        const duration = Number(details.durationMs);
        return {
            diagnostic_source: source,
            error_type: safeErrorType(details.errorType),
            operation,
            component: COMPONENTS.has(details.component)
                ? details.component
                : "unknown",
            phase: PHASES.has(details.phase) ? details.phase : "unknown",
            code_ref: CODE_REFS.has(details.codeRef)
                ? details.codeRef
                : "unknown",
            ...(CATALOG_PROVIDERS.has(details.provider)
                ? { provider: details.provider }
                : {}),
            ...(Number.isFinite(duration) && duration >= 0
                ? { duration_ms: Math.min(600000, Math.round(duration)) }
                : {}),
        };
    }

    function classifyDiagnostic(level, operation, source) {
        const severity =
            String(level).toUpperCase() === "ERROR" ? "error" : "warning";
        if (source === "slow_operation") {
            if (operation === "updater") {
                return {
                    event: "performance.slow_operation",
                    subsystem: "updater",
                    failure: "update_slow_operation",
                    severity: "warning",
                };
            }
            if (
                OPERATIONS.has(operation) &&
                operation !== "unknown" &&
                operation !== "other"
            ) {
                return {
                    event: "performance.slow_operation",
                    subsystem: operation,
                    failure: "operation_timeout",
                    severity: "warning",
                };
            }
        }
        const map = {
            catalog: ["catalog.error", "catalog", "catalog_source"],
            addons: ["catalog.error", "addons", "addon_failure"],
            playback: ["playback.error", "playback", "playback_pipeline"],
            torrent: ["playback.error", "torrent", "torrent_session"],
            updater: ["updater.error", "updater", "update_flow"],
            storage: ["frontend.error", "storage", "storage_operation"],
            search: ["frontend.error", "search", "search_failure"],
            network: ["frontend.error", "network", "network_failure"],
            permissions: [
                "frontend.error",
                "permissions",
                "permission_failure",
            ],
            configuration: [
                "frontend.error",
                "configuration",
                "configuration_failure",
            ],
            backend: ["frontend.error", "backend", "backend_failure"],
            diagnostics: ["frontend.error", "backend", "backend_failure"],
        };
        const item = map[operation];
        return item
            ? { event: item[0], subsystem: item[1], failure: item[2], severity }
            : null;
    }

    function report(level, details = {}) {
        const safeDetails = {
            source: DIAGNOSTIC_SOURCES.has(details.source)
                ? details.source
                : "application_log",
            operation: OPERATIONS.has(details.operation)
                ? details.operation
                : "other",
            component: COMPONENTS.has(details.component)
                ? details.component
                : "unknown",
            phase: PHASES.has(details.phase) ? details.phase : "unknown",
            codeRef: CODE_REFS.has(details.codeRef)
                ? details.codeRef
                : "unknown",
            errorType: safeErrorType(details.errorType),
        };
        const durationMs = Number(details.durationMs);
        if (Number.isFinite(durationMs) && durationMs >= 0)
            safeDetails.durationMs = Math.min(600000, Math.round(durationMs));
        return send(level, "anomalia técnica", safeDetails);
    }

    async function send(level, message, details = {}) {
        if (
            !isEnabled() ||
            !navigator.onLine ||
            !["ERROR", "WARN"].includes(String(level).toUpperCase())
        )
            return;
        const now = Date.now();
        sentAt = sentAt.filter((time) => now - time < 60_000);
        if (sentAt.length >= MAX_PER_MINUTE) return;
        sentAt.push(now);

        // Não transmite a mensagem original: ela pode conter nomes, URLs ou dados do usuário.
        const payload = {
            ...classify(level, message),
            ...(classifyDiagnostic(level, details.operation, details.source) ||
                {}),
            ...safeDiagnosticDetails(details),
            message:
                String(level).toUpperCase() === "ERROR"
                    ? "Erro técnico capturado pelo aplicativo."
                    : "Anomalia técnica capturada pelo aplicativo.",
            version: await appVersion(),
            platform: platform(),
        };

        // O usuário pode revogar o consentimento enquanto appVersion() está pendente.
        // Revalidar imediatamente antes do fetch impede esse envio tardio.
        if (!isEnabled() || !navigator.onLine) return;

        const request = {
            method: "POST",
            mode: "cors",
            credentials: "omit",
            cache: "no-store",
            keepalive: true,
            referrerPolicy: "no-referrer",
            headers: { "content-type": "application/json" },
            body: JSON.stringify(payload),
        };
        // Repetições curtas e limitadas: não bloqueiam a interface e são seguras
        // porque o Worker deduplica o fingerprint no servidor.
        for (let attempt = 0; attempt < 3; attempt++) {
            if (!isEnabled() || !navigator.onLine) return;
            try {
                const response = await fetch(ENDPOINT, request);
                if (response.ok) return;
                const retryable =
                    response.status === 429 || response.status >= 500;
                if (!retryable || attempt === 2) return;
                const retryAfter = Number(
                    response.headers?.get?.("retry-after"),
                );
                const delay =
                    Number.isFinite(retryAfter) && retryAfter > 0
                        ? Math.min(60_000, retryAfter * 1000)
                        : [250, 750][attempt];
                await new Promise((resolve) => setTimeout(resolve, delay));
            } catch {
                if (attempt === 2) return;
                await new Promise((resolve) =>
                    setTimeout(resolve, [250, 750][attempt]),
                );
            }
        }
    }

    window.CineHubTelemetry = Object.freeze({
        isEnabled,
        hasDecision,
        setEnabled,
        send,
        report,
        nativeCommandFailureMessage,
        nativeCommandComponent,
        nativeCommandCategory,
        nativeCommandDiagnostic,
        nativeCommandFailureDetails,
    });
})();
