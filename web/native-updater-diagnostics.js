// Contrato IPC do diagnóstico nativo do atualizador Android.
// Mantém apenas enums allowlisted e duração limitada; nunca propaga mensagens ou dados do APK.
(() => {
    "use strict";
    const PHASES = new Set([
        "updater_release_fetch",
        "updater_apk_download",
        "updater_digest_verify",
        "updater_signature_verify",
        "updater_package_install",
        "updater_unknown",
    ]);
    const ERROR_TYPES = new Set([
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
        "SecurityException",
        "IllegalArgumentException",
        "IllegalStateException",
        "unknown",
    ]);
    const COMMAND_PREFIX = "plugin:android-updater|";

    async function readAfterFailure(invoke, command, operation, error) {
        const errorMessage = String(error?.message || error || "");
        if (
            errorMessage.includes("O atualizador já está em execução.") ||
            operation !== "updater" ||
            typeof command !== "string" ||
            !command.startsWith(COMMAND_PREFIX)
        ) {
            return null;
        }
        try {
            const result = await invoke(
                "plugin:android-updater|getLastFailureDiagnostics",
            );
            if (
                result?.available !== true ||
                !PHASES.has(result.phase) ||
                !ERROR_TYPES.has(result.errorType) ||
                !Number.isInteger(result.durationMs) ||
                result.durationMs < 0 ||
                result.durationMs > 600000
            ) {
                return null;
            }
            return {
                phase: result.phase,
                errorType: result.errorType,
                durationMs: result.durationMs,
            };
        } catch {
            return null;
        }
    }

    window.CineHubUpdaterDiagnostics = Object.freeze({ readAfterFailure });
})();
