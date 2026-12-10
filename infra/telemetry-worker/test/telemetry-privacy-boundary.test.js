import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";
import { cleanText } from "./../src/index.js";

const SOURCE = await readFile(
    new URL("../../../web/telemetry.js", import.meta.url),
    "utf8",
);
const ENDPOINT = "https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events";

function createClient({ consent = "true", fetchImpl } = {}) {
    const values = new Map([["cinehubTelemetryConsent", consent]]);
    const requests = [];
    const context = {
        window: {},
        navigator: {
            onLine: true,
            userAgent: "Mozilla/5.0 (Linux; Android 14; GoogleTV)",
        },
        localStorage: {
            getItem: (key) => values.get(key) ?? null,
            setItem: (key, value) => values.set(key, value),
        },
        fetch: async (url, options) => {
            requests.push({ url, options });
            if (fetchImpl) return fetchImpl(url, options);
            return { ok: true, status: 202, headers: { get: () => null } };
        },
        Date,
        Object,
        Promise,
        Set,
        String,
        Number,
        Math,
        JSON,
        setTimeout,
    };
    vm.runInNewContext(SOURCE, context);
    return { api: context.window.CineHubTelemetry, requests, values };
}

test("intercepts every telemetry request and rejects sensitive canaries from message and metadata", async () => {
    const client = createClient();
    const canaries = [
        "CINEHUB_PRIVATE_TITLE_7F31",
        "https://media.private.invalid/path?token=URL_TOKEN_7F31",
        "magnet:?xt=urn:btih:MAGNET_HASH_7F31&dn=PRIVATE_FILE_7F31",
        "192.0.2.77",
        "AUTH_BEARER_TOKEN_7F31",
        "COOKIE_SESSION_7F31",
        "API_KEY_7F31",
        "/data/user/0/com.cinehub/files/PRIVATE_PATH_7F31",
        "PRIVATE_EMAIL_7F31@example.invalid",
        "PRIVATE_ADDON_7F31",
        "PRIVATE_DEVICE_ID_7F31",
    ];
    const hostile = canaries.join(" | ");
    await client.api.send("ERROR", hostile, {
        source: "ipc",
        operation: "playback",
        component: "android_exoplayer",
        phase: "playback_runtime",
        codeRef: "android.exoplayer.playback.listener_error",
        errorType: "IllegalStateException",
        durationMs: 1234,
        title: canaries[0],
        url: canaries[1],
        magnet: canaries[2],
        ip: canaries[3],
        authorization: canaries[4],
        cookie: canaries[5],
        apiKey: canaries[6],
        path: canaries[7],
        email: canaries[8],
        addon: canaries[9],
        deviceId: canaries[10],
        stack: hostile,
        headers: { Authorization: canaries[4], Cookie: canaries[5] },
    });

    assert.equal(
        client.requests.length,
        1,
        "a single diagnostic must create one intercepted request",
    );
    const [{ url, options }] = client.requests;
    assert.equal(
        url,
        ENDPOINT,
        "telemetry must use only its fixed HTTPS endpoint",
    );
    assert.equal(options.method, "POST");
    assert.equal(options.mode, "cors");
    assert.equal(options.credentials, "omit");
    assert.equal(options.cache, "no-store");
    assert.equal(options.keepalive, true);
    assert.equal(options.referrerPolicy, "no-referrer");
    assert.equal(options.headers["content-type"], "application/json");
    assert.equal(Object.keys(options.headers).length, 1);

    const body = options.body;
    for (const canary of canaries) {
        assert.equal(
            body.includes(canary),
            false,
            `sensitive value leaked: ${canary}`,
        );
    }
    const payload = JSON.parse(body);
    assert.equal(payload.message, "Erro técnico capturado pelo aplicativo.");
    assert.equal(payload.platform, "android-tv");
    assert.equal(payload.component, "android_exoplayer");
    assert.equal(payload.duration_ms, 1234);
    assert.equal(
        Object.keys(payload).some((key) =>
            /title|url|magnet|ip|token|cookie|path|email|addon|device/i.test(
                key,
            ),
        ),
        false,
    );
});

test("report ignores arbitrary fields and only serializes allowlisted diagnostic enums", async () => {
    const client = createClient();
    const secret = "REPORT_SECRET_9A2C";
    await client.api.report("WARN", {
        source: "untrusted-source-" + secret,
        operation: "untrusted-operation-" + secret,
        component: "untrusted-component-" + secret,
        phase: "untrusted-phase-" + secret,
        codeRef: "/private/" + secret,
        errorType: secret,
        provider: secret,
        durationMs: 9000000,
        stack: secret,
        raw: secret,
        payload: secret,
    });

    assert.equal(client.requests.length, 1);
    const body = client.requests[0].options.body;
    assert.equal(body.includes(secret), false);
    const payload = JSON.parse(body);
    assert.equal(payload.diagnostic_source, "application_log");
    assert.equal(payload.operation, "other");
    assert.equal(payload.component, "unknown");
    assert.equal(payload.phase, "unknown");
    assert.equal(payload.code_ref, "unknown");
    assert.equal(payload.error_type, "unknown");
    assert.equal(payload.duration_ms, 600000);
    assert.equal(
        payload.message,
        "Anomalia técnica capturada pelo aplicativo.",
    );
});

test("worker sanitizer removes sensitive network and credential material from arbitrary text", () => {
    const values = [
        "https://media.private.invalid/path?token=URL_TOKEN_7F31",
        "magnet:?xt=urn:btih:MAGNET_HASH_7F31",
        "192.0.2.77",
        "token=TOKEN_7F31",
        "Authorization: Bearer AUTH_TOKEN_7F31",
        "Cookie: SESSION_COOKIE_7F31",
        "x-api-key: API_KEY_7F31",
        "session=SESSION_ID_7F31",
        "csrf=CSRF_TOKEN_7F31",
        "0123456789abcdef0123456789abcdef",
    ];
    const markers = [
        "media.private.invalid",
        "MAGNET_HASH_7F31",
        "192.0.2.77",
        "TOKEN_7F31",
        "AUTH_TOKEN_7F31",
        "SESSION_COOKIE_7F31",
        "API_KEY_7F31",
        "SESSION_ID_7F31",
        "CSRF_TOKEN_7F31",
        "0123456789abcdef",
    ];

    values.forEach((value, index) => {
        const sanitized = cleanText(value);
        assert.equal(
            sanitized.includes(markers[index]),
            false,
            `worker sanitizer leaked: ${markers[index]}`,
        );
    });
});

test("does not issue requests without consent, even when diagnostic data is supplied", async () => {
    const client = createClient({ consent: null });
    await client.api.send(
        "ERROR",
        "https://private.invalid magnet:?xt=secret",
        {
            stack: "PRIVATE_STACK_7F31",
            token: "PRIVATE_TOKEN_7F31",
        },
    );
    assert.equal(client.requests.length, 0);
    assert.equal(client.api.isEnabled(), false);
});
