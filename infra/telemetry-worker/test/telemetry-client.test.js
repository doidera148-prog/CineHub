import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";

const source = await readFile(
    new URL("../../../web/telemetry.js", import.meta.url),
    "utf8",
);

function client({
    consent = null,
    online = true,
    userAgent = "Mozilla/5.0 (Windows NT 10.0)",
    getVersion,
    fetchImpl,
    sleepImpl,
} = {}) {
    const values = new Map(
        consent === null ? [] : [["cinehubTelemetryConsent", consent]],
    );
    const requests = [];
    const context = {
        window: getVersion ? { __TAURI__: { app: { getVersion } } } : {},
        navigator: { onLine: online, userAgent },
        localStorage: {
            getItem: (key) => values.get(key) ?? null,
            setItem: (key, value) => values.set(key, value),
        },
        fetch: async (...args) => {
            requests.push(args);
            return fetchImpl ? fetchImpl(...args) : { ok: true, status: 201 };
        },
        setTimeout: sleepImpl || setTimeout,
        Date,
        Object,
        String,
        JSON,
    };
    vm.runInNewContext(source, context);
    return { api: context.window.CineHubTelemetry, requests, values, context };
}

test("does not send anything until explicit consent", async () => {
    const c = client();
    await c.api.send("ERROR");
    assert.equal(c.requests.length, 0);
    assert.equal(c.api.isEnabled(), false);
});

test("sends only a fixed, non-sensitive diagnostic after consent", async () => {
    const c = client({
        consent: "true",
        userAgent: "Mozilla/5.0 (Windows NT 10.0)",
    });
    await c.api.send("ERROR");
    assert.equal(c.requests.length, 1);
    const [url, options] = c.requests[0];
    assert.equal(
        url,
        "https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events",
    );
    assert.equal(options.credentials, "omit");
    const payload = JSON.parse(options.body);
    assert.deepEqual(payload, {
        event: "frontend.error",
        subsystem: "ui",
        failure: "uncategorized",
        severity: "error",
        diagnostic_source: "application_log",
        error_type: "unknown",
        operation: "unknown",
        component: "unknown",
        phase: "unknown",
        code_ref: "unknown",
        message: "Erro técnico capturado pelo aplicativo.",
        version: "unknown",
        platform: "windows",
    });
    assert.equal(options.body.includes("private"), false);
});

test("allows the user to revoke consent", async () => {
    const c = client({ consent: "true" });
    assert.equal(c.api.setEnabled(false), true);
    await c.api.send("ERROR");
    assert.equal(c.requests.length, 0);
    assert.equal(c.values.get("cinehubTelemetryConsent"), "false");
});

test("does not send while offline", async () => {
    const c = client({ consent: "true", online: false });
    await c.api.send("WARN");
    assert.equal(c.requests.length, 0);
});

test("does not send if consent is revoked while app version is loading", async () => {
    let resolveVersion;
    const versionPromise = new Promise((resolve) => {
        resolveVersion = resolve;
    });
    const c = client({ consent: "true", getVersion: () => versionPromise });
    const pendingSend = c.api.send("ERROR");
    await Promise.resolve();
    c.api.setEnabled(false);
    resolveVersion("0.2.9");
    await pendingSend;
    assert.equal(c.requests.length, 0);
    assert.equal(c.api.isEnabled(), false);
});

test("classifies a rejection without transmitting its original message", async () => {
    const c = client({ consent: "true" });
    await c.api.send(
        "ERROR",
        "promessa rejeitada: título privado e https://private.example",
    );
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "frontend.unhandled_rejection");
    assert.equal(payload.message, "Erro técnico capturado pelo aplicativo.");
    assert.equal(c.requests[0][1].body.includes("private"), false);
});

test("classifies the exact unhandled rejection message emitted by app.js", async () => {
    const c = client({ consent: "true" });
    await c.api.send("ERROR", "promessa rejeitada não tratada", {
        source: "unhandled_rejection",
        errorType: "TypeError",
    });
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "frontend.unhandled_rejection");
    assert.equal(payload.subsystem, "runtime");
    assert.equal(payload.failure, "unhandled_promise");
    assert.equal(payload.diagnostic_source, "unhandled_rejection");
    assert.equal(payload.error_type, "TypeError");
    assert.equal(payload.message.includes("promessa rejeitada"), false);
});

test("classifies Android ExoPlayer stage errors as playback failures", async () => {
    const c = client({ consent: "true" });
    await c.api.send("ERROR", "falha player android", {
        component: "android_exoplayer",
        phase: "player_initialization",
        codeRef: "android.exoplayer.player.build",
        errorType: "IllegalStateException",
    });
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "playback.error");
    assert.equal(payload.subsystem, "playback");
    assert.equal(payload.failure, "playback_pipeline");
    assert.equal(payload.component, "android_exoplayer");
    assert.equal(payload.phase, "player_initialization");
    assert.equal(payload.code_ref, "android.exoplayer.player.build");
});
test("classifies generic playback errors separately from startup failures", async () => {
    const c = client({ consent: "true" });
    await c.api.send(
        "ERROR",
        "reprodução falhou (código 4): fonte indisponível",
    );
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "playback.error");
});

test("classifies explicit native and torrent startup failures", async () => {
    for (const message of [
        "abrir torrent falhou: timeout",
        "player nativo indisponível, usando o do navegador: decoder",
        "falha ao iniciar reprodução: erro",
    ]) {
        const c = client({ consent: "true" });
        await c.api.send("WARN", message);
        const payload = JSON.parse(c.requests[0][1].body);
        assert.equal(payload.event, "playback.start_failure", message);
    }
});

test("retries a transient server failure and then accepts delivery", async () => {
    let calls = 0;
    const c = client({
        consent: "true",
        fetchImpl: async () => {
            calls++;
            return calls === 1
                ? { ok: false, status: 503 }
                : { ok: true, status: 201 };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 2);
});

test("does not retry permanent client errors", async () => {
    let calls = 0;
    const c = client({
        consent: "true",
        fetchImpl: async () => {
            calls++;
            return { ok: false, status: 400 };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 1);
});

test("honors Retry-After from rate limiting instead of retrying inside the same window", async () => {
    let calls = 0;
    const delays = [];
    const c = client({
        consent: "true",
        sleepImpl: async (callback, delay) => {
            delays.push(delay);
            callback();
        },
        fetchImpl: async () => {
            calls++;
            return calls === 1
                ? {
                      ok: false,
                      status: 429,
                      headers: {
                          get: (name) => (name === "retry-after" ? "12" : null),
                      },
                  }
                : { ok: true, status: 201 };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 2);
    assert.deepEqual(delays, [12000]);
});

test("caps a server-provided Retry-After to one minute", async () => {
    let calls = 0;
    const delays = [];
    const c = client({
        consent: "true",
        sleepImpl: async (callback, delay) => {
            delays.push(delay);
            callback();
        },
        fetchImpl: async () => {
            calls++;
            return calls === 1
                ? { ok: false, status: 429, headers: { get: () => "3600" } }
                : { ok: true, status: 201 };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 2);
    assert.deepEqual(delays, [60000]);
});

test("retries a network failure without exposing the original error", async () => {
    let calls = 0;
    const c = client({
        consent: "true",
        sleepImpl: async (callback) => callback(),
        fetchImpl: async () => {
            calls++;
            if (calls === 1)
                throw new Error("private URL https://secret.invalid");
            return { ok: true, status: 201 };
        },
    });
    await c.api.send("ERROR", "falha com dado privado");
    assert.equal(calls, 2);
    assert.equal(c.requests[0][1].body.includes("secret"), false);
});

test("records consent decisions and fails closed when storage is unavailable", async () => {
    const c = client();
    assert.equal(c.api.hasDecision(), false);
    assert.equal(c.api.setEnabled(true), true);
    assert.equal(c.api.hasDecision(), true);
    assert.equal(c.api.isEnabled(), true);
    assert.equal(c.api.setEnabled(false), true);
    assert.equal(c.api.isEnabled(), false);

    const values = new Map();
    const context = {
        window: {},
        navigator: { onLine: true, userAgent: "Android" },
        localStorage: {
            getItem() {
                throw new Error("storage unavailable");
            },
            setItem() {
                throw new Error("storage unavailable");
            },
        },
        fetch: async () => {
            throw new Error("must not send");
        },
        setTimeout,
        Date,
        Object,
        String,
        JSON,
    };
    vm.runInNewContext(source, context);
    assert.equal(context.window.CineHubTelemetry.hasDecision(), false);
    assert.equal(context.window.CineHubTelemetry.isEnabled(), false);
    assert.equal(context.window.CineHubTelemetry.setEnabled(true), false);
    await context.window.CineHubTelemetry.send("ERROR");
});

test("ignores unsupported log levels and caps client sends at five per minute", async () => {
    const c = client({ consent: "true" });
    await c.api.send("INFO", "informational");
    assert.equal(c.requests.length, 0);
    for (let i = 0; i < 8; i++) await c.api.send("ERROR", "error " + i);
    assert.equal(c.requests.length, 5);
});

test("does not retry after consent is revoked during backoff", async () => {
    let calls = 0;
    const c = client({
        consent: "true",
        sleepImpl: (callback) => {
            c.api.setEnabled(false);
            callback();
        },
        fetchImpl: async () => {
            calls++;
            return { ok: false, status: 503 };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 1);
    assert.equal(c.api.isEnabled(), false);
});

test("stops retrying after three transient failures", async () => {
    let calls = 0;
    const c = client({
        consent: "true",
        sleepImpl: (callback) => callback(),
        fetchImpl: async () => {
            calls++;
            return { ok: false, status: 503 };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 3);
});

test("uses Tauri app version and recognizes Android TV and unknown platforms", async () => {
    const androidTv = client({
        consent: "true",
        userAgent: "Mozilla/5.0 (Linux; Android 13; GoogleTV)",
        getVersion: async () => "0.3.7",
    });
    await androidTv.api.send("ERROR");
    const tvPayload = JSON.parse(androidTv.requests[0][1].body);
    assert.equal(tvPayload.platform, "android-tv");
    assert.equal(tvPayload.version, "0.3.7");

    const unknown = client({
        consent: "true",
        userAgent: "Some unusual device",
    });
    await unknown.api.send("WARN");
    assert.equal(JSON.parse(unknown.requests[0][1].body).platform, "unknown");
});

test("maps catalog and updater errors to their dedicated event types", async () => {
    for (const [message, expected] of [
        ["catálogo indisponível", "catalog.error"],
        ["falha na atualização", "updater.error"],
        ["addon inválido", "catalog.error"],
    ]) {
        const c = client({ consent: "true" });
        await c.api.send("ERROR", message);
        assert.equal(JSON.parse(c.requests[0][1].body).event, expected);
    }
});

test("does not expose original warning details in the transmitted payload", async () => {
    const c = client({ consent: "true" });
    await c.api.send(
        "WARN",
        "ui anomaly: account user@example.com at https://private.example",
    );
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "ui.anomaly");
    assert.equal(
        payload.message,
        "Anomalia técnica capturada pelo aplicativo.",
    );
    assert.equal(JSON.stringify(payload).includes("user@example.com"), false);
    assert.equal(JSON.stringify(payload).includes("private.example"), false);
});

test("accepts any successful 2xx response without retrying", async () => {
    for (const status of [200, 202, 204]) {
        let calls = 0;
        const c = client({
            consent: "true",
            fetchImpl: async () => {
                calls++;
                return { ok: true, status };
            },
        });
        await c.api.send("ERROR");
        assert.equal(calls, 1, "status " + status);
    }
});

test("does not retry after the device goes offline during backoff", async () => {
    let calls = 0;
    let c;
    c = client({
        consent: "true",
        sleepImpl: (callback) => {
            c.context.navigator.onLine = false;
            callback();
        },
        fetchImpl: async () => {
            calls++;
            return { ok: false, status: 503 };
        },
    });
    // The client harness exposes its VM context for deterministic connectivity changes.
    await c.api.send("ERROR");
    assert.equal(calls, 1);
});

test("does not retry a rate-limited request more than the configured attempt count", async () => {
    let calls = 0;
    const c = client({
        consent: "true",
        sleepImpl: (callback) => callback(),
        fetchImpl: async () => {
            calls++;
            return { ok: false, status: 429, headers: { get: () => "1" } };
        },
    });
    await c.api.send("ERROR");
    assert.equal(calls, 3);
});

test("falls back to unknown version when the native version provider rejects", async () => {
    const c = client({
        consent: "true",
        getVersion: async () => {
            throw new Error("private runtime detail");
        },
    });
    await c.api.send("ERROR");
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.version, "unknown");
    assert.equal(
        c.requests[0][1].body.includes("private runtime detail"),
        false,
    );
});

test("classifies failures by subsystem without transmitting raw diagnostic text", async () => {
    const cases = [
        [
            "ERROR",
            "falha IPC do backend",
            "frontend.error",
            "native_bridge",
            "ipc_operation",
        ],
        [
            "WARN",
            "operação do backend lenta",
            "performance.slow_operation",
            "performance",
            "operation_timeout",
        ],
        [
            "WARN",
            "falha ao carregar recurso da interface",
            "ui.anomaly",
            "resources",
            "resource_load_failure",
        ],
        [
            "WARN",
            "reprodução aguardando dados por mais de 15 segundos",
            "playback.error",
            "playback",
            "playback_stall",
        ],
        [
            "WARN",
            "falha ao instalar addon privado",
            "catalog.error",
            "catalog",
            "catalog_source",
        ],
        [
            "WARN",
            "verificação automática de atualização falhou",
            "updater.error",
            "updater",
            "update_flow",
        ],
        [
            "ERROR",
            "falha ao salvar armazenamento local",
            "frontend.error",
            "storage",
            "storage_operation",
        ],
    ];
    for (const [level, message, event, subsystem, failure] of cases) {
        const c = client({ consent: "true" });
        await c.api.send(level, message);
        const payload = JSON.parse(c.requests[0][1].body);
        assert.equal(payload.event, event, message);
        assert.equal(payload.subsystem, subsystem, message);
        assert.equal(payload.failure, failure, message);
        assert.equal(payload.message.includes(message), false);
    }
});

test("normalizes accented Portuguese messages for stable classification", async () => {
    const c = client({ consent: "true" });
    await c.api.send("WARN", "catálogo de animes indisponível");
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "catalog.error");
    assert.equal(payload.subsystem, "catalog");
    assert.equal(payload.failure, "catalog_source");
});

test("never includes raw URLs, hashes, titles or exception messages in structured metadata", async () => {
    const c = client({ consent: "true" });
    await c.api.send(
        "ERROR",
        "reprodução falhou: título secreto https://private.example 0123456789abcdef0123456789abcdef",
    );
    const body = c.requests[0][1].body;
    for (const value of [
        "título secreto",
        "private.example",
        "0123456789abcdef",
    ])
        assert.equal(body.includes(value), false);
    const payload = JSON.parse(body);
    assert.equal(payload.subsystem, "playback");
    assert.equal(payload.failure, "playback_pipeline");
});

test("classifies native command failures without transmitting command names or arguments", async () => {
    const cases = [
        ["catalog", "frontend.error", "native_bridge", "ipc_catalog"],
        ["addons", "frontend.error", "native_bridge", "ipc_addons"],
        ["playback", "frontend.error", "native_bridge", "ipc_playback"],
        ["torrent", "frontend.error", "native_bridge", "ipc_torrent"],
        ["updater", "frontend.error", "native_bridge", "ipc_updater"],
        ["storage", "frontend.error", "native_bridge", "ipc_storage"],
        ["diagnostics", "frontend.error", "native_bridge", "ipc_diagnostics"],
        ["search", "frontend.error", "native_bridge", "ipc_search"],
        ["other", "frontend.error", "native_bridge", "ipc_other"],
    ];
    for (const [group, event, subsystem, failure] of cases) {
        const c = client({ consent: "true" });
        await c.api.send("ERROR", `falha IPC ${group}`);
        const payload = JSON.parse(c.requests[0][1].body);
        assert.equal(payload.event, event);
        assert.equal(payload.subsystem, subsystem);
        assert.equal(payload.failure, failure);
        assert.equal(payload.message.includes(group), false);
    }
});

test("classifies Android decoder failures by hardware, software or unknown", async () => {
    for (const [kind, failure] of [
        ["hardware", "decoder_hardware_failure"],
        ["software", "decoder_software_failure"],
        ["desconhecido", "decoder_unknown_failure"],
    ]) {
        const c = client({ consent: "true" });
        await c.api.send("ERROR", `falha decoder ${kind}`);
        const payload = JSON.parse(c.requests[0][1].body);
        assert.equal(payload.event, "playback.error");
        assert.equal(payload.subsystem, "playback");
        assert.equal(payload.failure, failure);
    }
});

test("maps actual Tauri commands to fixed diagnostic groups without exposing command text", () => {
    const c = client();
    const cases = [
        ["catalog_page", "falha IPC catalog"],
        ["install_addon", "falha IPC addons"],
        ["player_control", "falha IPC playback"],
        ["torrent_select_file", "falha IPC torrent"],
        ["plugin:android-updater|downloadAndInstall", "falha IPC updater"],
        ["save_export", "falha IPC storage"],
        ["diagnostics_text", "falha IPC diagnostics"],
        ["search", "falha IPC search"],
        ["unrecognized_command_with_private_argument", "falha IPC other"],
    ];
    for (const [command, expected] of cases) {
        const result = c.api.nativeCommandFailureMessage(command);
        assert.equal(result, expected);
        assert.equal(result.startsWith("falha IPC "), true);
        assert.equal(result.includes("private_argument"), false);
    }
});

test("sends allowlisted diagnostic context and duration without stack or raw message", async () => {
    const c = client({ consent: "true" });
    await c.api.send("ERROR", "private https://private.example", {
        source: "ipc",
        operation: "playback",
        errorType: "TypeError",
        durationMs: 8123,
        stack: "/home/user/private",
    });
    const body = c.requests[0][1].body;
    const payload = JSON.parse(body);
    assert.equal(payload.diagnostic_source, "ipc");
    assert.equal(payload.error_type, "TypeError");
    assert.equal(payload.operation, "playback");
    assert.equal(payload.duration_ms, 8123);
    assert.equal(body.includes("private.example"), false);
    assert.equal(body.includes("/home/user"), false);
});
test("sends allowlisted component, phase and code reference without raw stack data", async () => {
    const c = client({ consent: "true" });
    await c.api.send("ERROR", "falha player android", {
        source: "application_log",
        errorType: "PlaybackException",
        operation: "playback",
        component: "android_exoplayer",
        phase: "prepare",
        codeRef: "android.exoplayer.player.prepare",
        stack: "/private/user/secret.kt:99",
    });
    const body = c.requests[0][1].body;
    const payload = JSON.parse(body);
    assert.equal(payload.component, "android_exoplayer");
    assert.equal(payload.phase, "prepare");
    assert.equal(payload.code_ref, "android.exoplayer.player.prepare");
    assert.equal(payload.error_type, "PlaybackException");
    assert.equal(body.includes("secret.kt"), false);
    assert.equal(body.includes("/private/user"), false);
});

test("normalizes unapproved code location metadata to unknown", async () => {
    const c = client({ consent: "true" });
    await c.api.send("ERROR", "erro", {
        component: "private/path",
        phase: "private-stage",
        codeRef: "/home/user/app.kt:42",
    });
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.component, "unknown");
    assert.equal(payload.phase, "unknown");
    assert.equal(payload.code_ref, "unknown");
});
test("normalizes unknown diagnostic values and caps durations", async () => {
    const c = client({ consent: "true" });
    await c.api.send("WARN", "slow", {
        source: "private",
        operation: "private-command",
        errorType: "PrivateError",
        durationMs: 9000000,
    });
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.diagnostic_source, "application_log");
    assert.equal(payload.error_type, "unknown");
    assert.equal(payload.operation, "unknown");
    assert.equal(payload.duration_ms, 600000);
});

test("maps every native command group to a distinct diagnostic component", () => {
    const api = client().api;
    const cases = [
        ["catalog_page", "native_catalog"],
        ["install_addon", "addon_manager"],
        ["player_control", "native_playback"],
        ["torrent_select_file", "native_torrent"],
        ["plugin:android-updater|downloadAndInstall", "native_updater"],
        ["save_export", "native_storage"],
        ["diagnostics_text", "native_diagnostics"],
        ["search", "native_search"],
        ["unknown_private_command", "native_backend"],
    ];
    for (const [command, component] of cases)
        assert.equal(api.nativeCommandComponent(command), component);
});

test("report sends structured non-player subsystem diagnostics using fixed enums", async () => {
    const cases = [
        ["catalog", "catalog", "catalog_source"],
        ["addons", "addons", "addon_failure"],
        ["network", "network", "network_failure"],
        ["permissions", "permissions", "permission_failure"],
        ["configuration", "configuration", "configuration_failure"],
        ["search", "search", "search_failure"],
        ["backend", "backend", "backend_failure"],
    ];
    for (const [operation, subsystem, failure] of cases) {
        const c = client({ consent: "true" });
        await c.api.report("ERROR", {
            operation,
            component:
                operation === "addons" ? "addon_manager" : "native_backend",
            phase: "response_validation",
            codeRef: "web.app.native_call",
            errorType: "TypeError",
            stack: "/private/user/path",
        });
        const body = c.requests[0][1].body;
        const payload = JSON.parse(body);
        assert.equal(payload.subsystem, subsystem);
        assert.equal(payload.failure, failure);
        assert.equal(payload.operation, operation);
        assert.equal(body.includes("/private/user"), false);
    }
});

test("maps torrent IPC commands to specific allowlisted operation diagnostics", () => {
    const api = client().api;
    const cases = [
        ["torrent_open", "torrent_open", "web.app.torrent.open"],
        [
            "torrent_select_file",
            "torrent_select_file",
            "web.app.torrent.select_file",
        ],
        ["torrent_close", "torrent_close", "web.app.torrent.close"],
        ["torrent_stats", "torrent_stats", "web.app.torrent.stats"],
    ];
    for (const [command, phase, codeRef] of cases) {
        assert.deepEqual(
            JSON.parse(JSON.stringify(api.nativeCommandDiagnostic(command))),
            {
                operation: "torrent",
                component: "native_torrent",
                phase,
                codeRef,
            },
        );
    }
    assert.equal(api.nativeCommandDiagnostic("player_control"), null);
});

test("maps add-on IPC commands to specific allowlisted diagnostics", async () => {
    const cases = [
        ["list_addons", "addon_list", "web.app.addons.list"],
        [
            "check_addon_manifest",
            "addon_manifest_check",
            "web.app.addons.check_manifest",
        ],
        ["install_addon", "manifest_install", "web.app.addon_install"],
        ["remove_addon", "addon_remove", "web.app.addons.remove"],
    ];

    for (const [command, phase, codeRef] of cases) {
        const c = client({ consent: "true" });
        const diagnostic = c.api.nativeCommandFailureDetails(
            command,
            null,
            new Error("private URL https://addon-secret.invalid/manifest.json"),
        );
        assert.equal(c.api.nativeCommandCategory(command), "addons");
        assert.equal(
            c.api.nativeCommandFailureMessage(command),
            "falha IPC addons",
        );
        assert.equal(diagnostic.operation, "addons");
        assert.equal(diagnostic.component, "addon_manager");
        assert.equal(diagnostic.phase, phase);
        assert.equal(diagnostic.codeRef, codeRef);

        await c.api.report("ERROR", {
            source: "ipc",
            ...diagnostic,
            errorType: "NativeCommandError",
        });
        const body = c.requests[0][1].body;
        const payload = JSON.parse(body);
        assert.equal(payload.event, "catalog.error");
        assert.equal(payload.subsystem, "addons");
        assert.equal(payload.failure, "addon_failure");
        assert.equal(payload.operation, "addons");
        assert.equal(payload.component, "addon_manager");
        assert.equal(payload.phase, phase);
        assert.equal(payload.code_ref, codeRef);
        assert.equal(body.includes(command), false);
        assert.equal(body.includes("addon-secret.invalid"), false);
        assert.equal(body.includes("manifest.json"), false);
    }
    assert.equal(
        client().api.nativeCommandDiagnostic("addon_command_from_payload"),
        null,
    );
});

test("classifies slow updater IPC as performance rather than updater failure", async () => {
    const c = client({ consent: "true" });
    await c.api.send("WARN", "operação do backend lenta", {
        source: "slow_operation",
        operation: "updater",
        durationMs: 9685,
        component: "native_updater",
        phase: "native_bridge_call",
        codeRef: "web.app.native_call",
    });
    const p = JSON.parse(c.requests[0][1].body);
    assert.equal(p.event, "performance.slow_operation");
    assert.equal(p.subsystem, "updater");
    assert.equal(p.failure, "update_slow_operation");
    assert.equal(p.duration_ms, 9685);
});

test("maps Android updater IPC commands to fixed diagnostic stages", () => {
    const api = client().api;
    for (const [cmd, phase, ref] of [
        [
            "plugin:android-updater|checkUpdate",
            "updater_check_release",
            "web.app.updater.check_update",
        ],
        [
            "plugin:android-updater|downloadAndInstall",
            "updater_download_install",
            "web.app.updater.download_install",
        ],
        [
            "plugin:android-updater|requestInstallPermission",
            "updater_permission",
            "web.app.updater.request_install_permission",
        ],
    ])
        assert.deepEqual(
            JSON.parse(JSON.stringify(api.nativeCommandDiagnostic(cmd))),
            {
                operation: "updater",
                component: "native_updater",
                phase,
                codeRef: ref,
            },
        );
});

test("captures recoverable Media3 codec and dropped-frame anomalies with fixed diagnostic references", async () => {
    const cases = [
        [
            "WARN",
            "falha codec video",
            "decoder_runtime",
            "android.exoplayer.analytics.video_codec_error",
            "CodecException",
        ],
        [
            "WARN",
            "falha codec audio",
            "decoder_runtime",
            "android.exoplayer.analytics.audio_codec_error",
            "DecoderException",
        ],
        [
            "WARN",
            "anomalia quadros descartados",
            "decoder_runtime",
            "android.exoplayer.analytics.dropped_frames",
            "unknown",
        ],
    ];
    for (const [level, message, phase, codeRef, errorType] of cases) {
        const c = client({ consent: "true" });
        await c.api.send(level, message, {
            operation: "playback",
            component: "android_exoplayer",
            phase,
            codeRef,
            errorType,
        });
        const payload = JSON.parse(c.requests[0][1].body);
        assert.equal(payload.event, "playback.error");
        assert.equal(payload.severity, "warning");
        assert.equal(payload.phase, phase);
        assert.equal(payload.code_ref, codeRef);
        assert.equal(payload.error_type, errorType);
        assert.equal(payload.message.includes(message), false);
    }
});

test("reports automatic updater-check failures with structured diagnostic context", async () => {
    const c = client({ consent: "true" });
    await c.api.report("WARN", {
        source: "application_log",
        operation: "updater",
        component: "web_updater",
        phase: "updater_check_release",
        codeRef: "web.app.updater.check_update",
        errorType: "IOException",
    });
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "updater.error");
    assert.equal(payload.subsystem, "updater");
    assert.equal(payload.failure, "update_flow");
    assert.equal(payload.diagnostic_source, "application_log");
    assert.equal(payload.operation, "updater");
    assert.equal(payload.component, "web_updater");
    assert.equal(payload.phase, "updater_check_release");
    assert.equal(payload.code_ref, "web.app.updater.check_update");
    assert.equal(payload.error_type, "IOException");
});

test("classifies slow search IPC as a performance timeout with native-search context", async () => {
    const c = client({ consent: "true" });
    await c.api.send("WARN", "operação do backend lenta", {
        source: "slow_operation",
        operation: "search",
        component: "native_search",
        phase: "native_bridge_call",
        codeRef: "web.app.native_call",
        durationMs: 15305,
    });
    const payload = JSON.parse(c.requests[0][1].body);
    assert.equal(payload.event, "performance.slow_operation");
    assert.equal(payload.subsystem, "search");
    assert.equal(payload.failure, "operation_timeout");
    assert.equal(payload.component, "native_search");
    assert.equal(payload.duration_ms, 15305);
});

test("maps torrent IPC failures to fixed internal stages without exporting native error text", () => {
    const api = client().api;
    const cases = [
        [
            "[torrent_session_init_failed] private path and error",
            "initialization",
            "native.torrent.session_init",
        ],
        [
            "[torrent_add_timeout] magnet and tracker details",
            "torrent_open",
            "native.torrent.add_timeout",
        ],
        [
            "[torrent_add_failed] raw librqbit error",
            "torrent_open",
            "native.torrent.add",
        ],
        [
            "[torrent_metadata_init_failed] raw error",
            "initialization",
            "native.torrent.metadata_init",
        ],
        [
            "[torrent_metadata_timeout] raw error",
            "initialization",
            "native.torrent.metadata_timeout",
        ],
        [
            "[torrent_prepare_failed] raw error",
            "prepare",
            "native.torrent.prepare",
        ],
        [
            { message: "[torrent_metadata_timeout] native rejection object" },
            "initialization",
            "native.torrent.metadata_timeout",
        ],
    ];
    for (const [error, phase, codeRef] of cases) {
        const result = api.nativeCommandFailureDetails(
            "torrent_open",
            null,
            error,
        );
        assert.equal(result.phase, phase);
        assert.equal(result.codeRef, codeRef);
        assert.equal(JSON.stringify(result).includes(error), false);
    }
});

test("builds IPC failure metadata without overwriting the updater-specific code reference", () => {
    const api = client().api;
    assert.deepEqual(
        JSON.parse(
            JSON.stringify(
                api.nativeCommandFailureDetails(
                    "plugin:android-updater|downloadAndInstall",
                    { phase: "updater_download_install", durationMs: 15305 },
                ),
            ),
        ),
        {
            operation: "updater",
            component: "native_updater",
            phase: "updater_download_install",
            durationMs: 15305,
            codeRef: "web.app.updater.download_install",
        },
    );
    assert.equal(
        api.nativeCommandFailureDetails("unrecognized_command", null).codeRef,
        "web.app.native_call",
    );
});

test("preserves allowlisted torrent, addon and native UI diagnostic context", async () => {
    const cases = [
        ["torrent", "torrent_engine", "metadata_ready"],
        ["addon_streams", "addon_client", "stream_lookup_completed"],
        ["native_ui", "compose_streams", "torrent_status"],
        ["torrent", "player", "play_command_accepted"],
        ["torrent", "torrent_engine", "open_failed"],
    ];
    for (const [source, component, phase] of cases) {
        const c = client({ consent: "true" });
        await c.api.send("WARN", "diagnóstico técnico", {
            source,
            operation: "torrent",
            component,
            phase,
            codeRef:
                component === "compose_streams"
                    ? "web.app.compose_streams.torrent_status"
                    : "web.app.native_call",
            durationMs: 1234,
        });
        const payload = JSON.parse(c.requests[0][1].body);
        assert.equal(payload.diagnostic_source, source);
        assert.equal(payload.component, component);
        assert.equal(payload.phase, phase);
        assert.equal(payload.duration_ms, 1234);
        if (component === "compose_streams") {
            assert.equal(
                payload.code_ref,
                "web.app.compose_streams.torrent_status",
            );
        }
    }
});
