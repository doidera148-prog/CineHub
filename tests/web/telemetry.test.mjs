import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { runInNewContext } from "node:vm";
import { fileURLToPath } from "node:url";
import { dirname, resolve } from "node:path";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "../../");
const telemetrySource = await readFile(
    resolve(ROOT, "web/telemetry.js"),
    "utf8",
);

async function reportWith(errorType) {
    let payload;
    const storage = new Map([["cinehubTelemetryConsent", "true"]]);
    const context = {
        window: {},
        navigator: { onLine: true, userAgent: "Android" },
        localStorage: {
            getItem: (key) => storage.get(key) ?? null,
            setItem: (key, value) => storage.set(key, value),
        },
        fetch: async (_url, request) => {
            payload = JSON.parse(request.body);
            return { ok: true, status: 200, headers: { get: () => null } };
        },
        Date,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    runInNewContext(telemetrySource, context);
    await context.window.CineHubTelemetry.report("ERROR", {
        source: "ipc",
        operation: "torrent",
        component: "native_torrent",
        phase: "torrent_open",
        codeRef: "web.app.torrent.open",
        errorType,
    });
    return payload;
}

test("classifica falha de início Android com metadados estruturados e sanitizados", async () => {
    let payload;
    const storage = new Map([["cinehubTelemetryConsent", "true"]]);
    const context = {
        window: {},
        navigator: { onLine: true, userAgent: "Android TV" },
        localStorage: {
            getItem: (key) => storage.get(key) ?? null,
            setItem: (key, value) => storage.set(key, value),
        },
        fetch: async (_url, request) => {
            payload = JSON.parse(request.body);
            return { ok: true, status: 200, headers: { get: () => null } };
        },
        Date,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    runInNewContext(telemetrySource, context);
    await context.window.CineHubTelemetry.send(
        "WARN",
        "player nativo indisponível: erro privado com URL https://example.invalid/stream",
        {
            source: "ipc",
            operation: "video",
            component: "android_exoplayer",
            phase: "native_bridge_call",
            codeRef: "web.app.native_call",
            errorType: "IllegalStateException",
            durationMs: 1250,
        },
    );

    assert.equal(payload.event, "playback.start_failure");
    assert.equal(payload.failure, "start_failed");
    assert.equal(payload.diagnostic_source, "ipc");
    assert.equal(payload.operation, "video");
    assert.equal(payload.component, "android_exoplayer");
    assert.equal(payload.phase, "native_bridge_call");
    assert.equal(payload.code_ref, "web.app.native_call");
    assert.equal(payload.error_type, "IllegalStateException");
    assert.equal(payload.duration_ms, 1250);
    assert.equal(JSON.stringify(payload).includes("example.invalid"), false);
    assert.equal(JSON.stringify(payload).includes("erro privado"), false);
});

test("preserva categoria segura para rejeições IPC em string", async () => {
    const payload = await reportWith("NativeCommandError");
    assert.equal(payload.error_type, "NativeCommandError");
    assert.equal(payload.event, "playback.error");
    assert.equal(payload.subsystem, "torrent");
    assert.equal(payload.failure, "torrent_session");
    assert.equal(payload.phase, "torrent_open");
    assert.equal(payload.code_ref, "web.app.torrent.open");
});

test("não transmite texto arbitrário de erro recebido do backend", async () => {
    const secret = "torrent failed magnet:?xt=urn:btih:PRIVATE";
    const payload = await reportWith(secret);
    assert.equal(payload.error_type, "unknown");
    assert.equal(JSON.stringify(payload).includes(secret), false);
});

test("consentimento pode ser ativado e desativado com persistência verificável", async () => {
    const storage = new Map();
    const context = {
        window: {},
        navigator: { onLine: false, userAgent: "Android TV" },
        localStorage: {
            getItem: (key) => storage.get(key) ?? null,
            setItem: (key, value) => storage.set(key, value),
        },
        Date,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    runInNewContext(telemetrySource, context);
    const telemetry = context.window.CineHubTelemetry;

    assert.equal(
        telemetry.isEnabled(),
        false,
        "consentimento começa desativado",
    );
    assert.equal(
        telemetry.setEnabled(true),
        true,
        "ativação deve confirmar gravação",
    );
    assert.equal(
        telemetry.isEnabled(),
        true,
        "estado ativo deve ser relido do storage",
    );
    assert.equal(storage.get("cinehubTelemetryConsent"), "true");

    assert.equal(
        telemetry.setEnabled(false),
        true,
        "desativação deve confirmar gravação",
    );
    assert.equal(
        telemetry.isEnabled(),
        false,
        "estado desativado deve ser relido do storage",
    );
    assert.equal(storage.get("cinehubTelemetryConsent"), "false");
});

test("recusa só é confirmada quando a decisão false foi realmente persistida", async () => {
    const context = {
        window: {},
        navigator: { onLine: false, userAgent: "Android TV" },
        localStorage: {
            getItem: () => null,
            setItem: () => {},
        },
        Date,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    runInNewContext(telemetrySource, context);
    const telemetry = context.window.CineHubTelemetry;

    assert.equal(telemetry.setEnabled(false), false);
    assert.equal(telemetry.hasDecision(), false);
    assert.equal(telemetry.isEnabled(), false);
});

test("falha de armazenamento nunca concede consentimento por engano", async () => {
    const context = {
        window: {},
        navigator: { onLine: false, userAgent: "Android TV" },
        localStorage: {
            getItem: () => {
                throw new Error("storage indisponível");
            },
            setItem: () => {
                throw new Error("storage indisponível");
            },
        },
        Date,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    runInNewContext(telemetrySource, context);
    const telemetry = context.window.CineHubTelemetry;

    assert.equal(telemetry.isEnabled(), false);
    assert.equal(telemetry.setEnabled(true), false);
    assert.equal(telemetry.isEnabled(), false);
});

test("classifica lentidão de startup e rebuffering como performance sem expor mídia", async () => {
    let payload;
    const storage = new Map([["cinehubTelemetryConsent", "true"]]);
    const context = {
        window: {},
        navigator: { onLine: true, userAgent: "Android TV" },
        localStorage: {
            getItem: (key) => storage.get(key) ?? null,
            setItem: (key, value) => storage.set(key, value),
        },
        fetch: async (_url, request) => {
            payload = JSON.parse(request.body);
            return { ok: true, status: 200, headers: { get: () => null } };
        },
        Date,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    runInNewContext(telemetrySource, context);

    await context.window.CineHubTelemetry.send(
        "WARN",
        "anomalia player lento",
        {
            source: "slow_operation",
            operation: "playback",
            component: "android_exoplayer",
            phase: "playback_runtime",
            codeRef: "android.exoplayer.analytics.rebuffering",
            durationMs: 2450,
        },
    );

    assert.equal(payload.event, "performance.slow_operation");
    assert.equal(payload.subsystem, "playback");
    assert.equal(payload.failure, "operation_timeout");
    assert.equal(payload.duration_ms, 2450);
    assert.equal(payload.code_ref, "android.exoplayer.analytics.rebuffering");
    assert.equal(JSON.stringify(payload).includes("http"), false);
});
