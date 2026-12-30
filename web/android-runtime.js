// Runtime mínimo do host Android/Tauri enquanto a interface nativa é reconstruída.
// Não toca no DOM da aplicação web: mantém apenas a ponte IPC, diagnóstico e atualização.
(() => {
    "use strict";

    const host = window.__TAURI__;
    const invoke = host?.core?.invoke?.bind(host.core);
    if (typeof invoke !== "function") return;

    const UPDATE_PREFIX = "plugin:android-updater|";
    const UPDATE_INTERVAL_MS = 6 * 60 * 60 * 1000;
    const CHANNEL_KEY = "androidUpdateChannel";
    const PENDING_UPDATE_PREFIX = "androidUpdatePendingRelease:";
    let updatePromise = null;
    let updatePromiseChannel = null;
    let notificationPromise = null;
    let notificationChannel = null;

    function readStorage(key, fallback) {
        try {
            const value = localStorage.getItem(key);
            return value === null ? fallback : JSON.parse(value);
        } catch {
            return fallback;
        }
    }

    function writeStorage(key, value) {
        try {
            localStorage.setItem(key, JSON.stringify(value));
            return true;
        } catch {
            return false;
        }
    }

    function normalizeChannel(value) {
        return value === "beta" ? "beta" : value === "stable" ? "stable" : null;
    }

    function getUpdateChannel() {
        return normalizeChannel(readStorage(CHANNEL_KEY, "stable")) || "stable";
    }

    function getPendingUpdate(channel = getUpdateChannel()) {
        const normalized = normalizeChannel(channel);
        if (!normalized) return null;
        const pending = readStorage(PENDING_UPDATE_PREFIX + normalized, null);
        return pending &&
            typeof pending === "object" &&
            pending.updateAvailable === true
            ? pending
            : null;
    }

    function getLastUpdateCheckAt(channel = getUpdateChannel()) {
        const normalized = normalizeChannel(channel);
        if (!normalized) return 0;
        const timestamp = Number(
            readStorage("androidUpdateLastCheckAt:" + normalized, 0),
        );
        return Number.isFinite(timestamp) && timestamp > 0 ? timestamp : 0;
    }

    function sendDiagnostic(level, message, details = {}) {
        const safeMessage = String(message || "anomalia técnica").slice(0, 500);
        try {
            const pending = invoke("log_event", {
                level,
                message: safeMessage,
            });
            pending?.catch?.(() => {});
        } catch {
            // O runtime deve continuar mesmo quando o logger local não está disponível.
        }
        try {
            window.CineHubTelemetry?.send(level, safeMessage, details);
        } catch {
            // Telemetria é opcional e nunca bloqueia a ponte nativa.
        }
    }

    async function call(command, args, phase = "updater_check_release") {
        const started = globalThis.performance?.now?.() ?? Date.now();
        try {
            return await invoke(command, args);
        } catch (cause) {
            const telemetry = window.CineHubTelemetry;
            const operation =
                telemetry?.nativeCommandCategory?.(command) || "updater";
            const component =
                telemetry?.nativeCommandComponent?.(command) ||
                "native_updater";
            const nativeDiagnostic =
                (await window.CineHubUpdaterDiagnostics?.readAfterFailure?.(
                    invoke,
                    command,
                    operation,
                    cause,
                )) ?? null;
            const commandDiagnostic =
                telemetry?.nativeCommandDiagnostic?.(command) || {};
            const failureDetails = telemetry?.nativeCommandFailureDetails?.(
                command,
                nativeDiagnostic,
                cause,
            ) || {
                ...commandDiagnostic,
                phase: nativeDiagnostic?.phase || phase,
                durationMs:
                    nativeDiagnostic?.durationMs ??
                    Math.max(
                        0,
                        (globalThis.performance?.now?.() ?? Date.now()) -
                            started,
                    ),
                codeRef: commandDiagnostic.codeRef || "unknown",
            };

            sendDiagnostic(
                "ERROR",
                telemetry?.nativeCommandFailureMessage?.(command) ||
                    "falha IPC updater",
                {
                    source: "ipc",
                    operation,
                    component,
                    errorType:
                        nativeDiagnostic?.errorType ||
                        (cause?.name && cause.name !== "Error"
                            ? cause.name
                            : "NativeCommandError"),
                    ...failureDetails,
                },
            );

            const error = new Error(
                typeof cause === "string"
                    ? cause
                    : String(cause?.message || "Falha na chamada nativa."),
            );
            error.telemetryReported = true;
            throw error;
        }
    }

    function configureNotifications(channel = getUpdateChannel()) {
        const normalized = normalizeChannel(channel);
        if (!normalized) {
            return Promise.reject(new Error("Canal de atualização inválido."));
        }
        if (notificationPromise && notificationChannel === normalized) {
            return notificationPromise;
        }
        const operation = call(UPDATE_PREFIX + "configureNotifications", {
            channel: normalized,
        });
        const wrapped = operation.finally(() => {
            if (notificationPromise === wrapped) {
                notificationPromise = null;
                notificationChannel = null;
            }
        });
        notificationPromise = wrapped;
        notificationChannel = normalized;
        return wrapped;
    }

    async function checkUpdate({
        manual = false,
        channel = getUpdateChannel(),
    } = {}) {
        const normalized = normalizeChannel(channel);
        if (!normalized) throw new Error("Canal de atualização inválido.");
        if (navigator.onLine === false) {
            if (manual) {
                throw new Error(
                    "Conecte-se à internet para verificar atualizações.",
                );
            }
            return null;
        }
        if (updatePromise && updatePromiseChannel === normalized) {
            return updatePromise;
        }

        const lastCheckKey = "androidUpdateLastCheckAt:" + normalized;
        const lastCheck = getLastUpdateCheckAt(normalized);
        const now = Date.now();
        if (
            !manual &&
            Number.isFinite(lastCheck) &&
            lastCheck > 0 &&
            now >= lastCheck &&
            now - lastCheck < UPDATE_INTERVAL_MS
        ) {
            return null;
        }

        const operation = (async () => {
            const result = await call(UPDATE_PREFIX + "checkUpdate", {
                channel: normalized,
            });
            writeStorage(lastCheckKey, Date.now());
            writeStorage(
                PENDING_UPDATE_PREFIX + normalized,
                result?.updateAvailable === true ? result : null,
            );
            return result;
        })();
        updatePromise = operation;
        updatePromiseChannel = normalized;
        try {
            return await operation;
        } finally {
            if (updatePromise === operation) {
                updatePromise = null;
                updatePromiseChannel = null;
            }
        }
    }

    async function setUpdateChannel(channel) {
        const normalized = normalizeChannel(channel);
        if (!normalized) throw new Error("Canal de atualização inválido.");
        writeStorage(CHANNEL_KEY, normalized);
        await configureNotifications(normalized);
        return checkUpdate({ manual: true, channel: normalized });
    }

    function requestNotificationPermission() {
        return call(UPDATE_PREFIX + "requestNotificationPermission", undefined);
    }

    function requestInstallPermission() {
        return call(
            UPDATE_PREFIX + "requestInstallPermission",
            undefined,
            "updater_permission",
        );
    }

    function getSignatureDiagnostics() {
        return call(
            UPDATE_PREFIX + "getSignatureDiagnostics",
            undefined,
            "updater_signature_verify",
        );
    }

    async function downloadAndInstall({
        channel = getUpdateChannel(),
        expectedTagName,
        expectedVersionCode,
    } = {}) {
        const normalized = normalizeChannel(channel);
        if (!normalized) throw new Error("Canal de atualização inválido.");
        if (
            typeof expectedTagName !== "string" ||
            !/^[A-Za-z0-9._-]{1,100}$/.test(expectedTagName) ||
            !Number.isSafeInteger(expectedVersionCode) ||
            expectedVersionCode <= 0
        ) {
            throw new Error("Identificador da atualização inválido.");
        }
        const result = await call(
            UPDATE_PREFIX + "downloadAndInstall",
            {
                channel: normalized,
                expectedTagName,
                expectedVersionCode,
            },
            "updater_download_install",
        );
        if (result?.permissionRequired !== true) {
            writeStorage(PENDING_UPDATE_PREFIX + normalized, null);
        }
        return result;
    }

    function listenDownloadProgress(handler) {
        if (typeof handler !== "function") {
            return Promise.reject(
                new TypeError("Handler de progresso inválido."),
            );
        }
        const listen = host.event?.listen?.bind(host.event);
        if (typeof listen !== "function") {
            return Promise.reject(
                new Error("Eventos do runtime Tauri não estão disponíveis."),
            );
        }
        return listen(UPDATE_PREFIX + "download-progress", (event) => {
            const payload =
                event?.payload && typeof event.payload === "object"
                    ? event.payload
                    : {};
            handler(payload);
        });
    }

    window.addEventListener("error", (event) => {
        if (event.target && event.target !== window) {
            sendDiagnostic("WARN", "falha ao carregar recurso do runtime", {
                source: "resource_load",
                operation: "script",
                component: "web_runtime",
                phase: "resource_loading",
                codeRef: "unknown",
            });
            return;
        }
        sendDiagnostic("ERROR", "erro de script não tratado", {
            source: "window_error",
            operation: "other",
            component: "web_runtime",
            phase: "script_execution",
            codeRef: "unknown",
            errorType: event.error?.name || "unknown",
        });
    });

    window.addEventListener("unhandledrejection", (event) => {
        sendDiagnostic("ERROR", "promessa rejeitada não tratada", {
            source: "unhandled_rejection",
            operation: "other",
            component: "web_runtime",
            phase: "script_execution",
            codeRef: "unknown",
            errorType: event.reason?.name || "unknown",
        });
    });

    async function initialize() {
        try {
            await configureNotifications();
        } catch {
            // call() já registrou a falha sem expor a resposta bruta do plugin.
        }
        try {
            await checkUpdate();
        } catch {
            // A próxima inicialização poderá tentar novamente; nada é baixado automaticamente.
        }
    }

    const ready = initialize();
    window.CineHubAndroidRuntime = Object.freeze({
        ready,
        getUpdateChannel,
        setUpdateChannel,
        getPendingUpdate,
        getLastUpdateCheckAt,
        configureNotifications,
        checkUpdate,
        listenDownloadProgress,
        requestNotificationPermission,
        requestInstallPermission,
        getSignatureDiagnostics,
        downloadAndInstall,
    });
})();
