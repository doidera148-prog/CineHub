import test from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, webcrypto } from "node:crypto";
import { readFileSync } from "node:fs";
import { runInNewContext } from "node:vm";
import worker, { TelemetryDedupe } from "../src/index.js";

if (!globalThis.crypto) globalThis.crypto = webcrypto;

const { privateKey } = generateKeyPairSync("rsa", {
    modulusLength: 2048,
    privateKeyEncoding: { type: "pkcs8", format: "pem" },
    publicKeyEncoding: { type: "spki", format: "pem" },
});

function fixture() {
    let forcedSearchMisses = 0;
    const values = new Map();
    const kv = {
        async get(key) {
            return values.get(key) ?? null;
        },
        async put(key, value) {
            values.set(key, value);
        },
    };
    const env = {};
    const dedupeObjects = new Map();
    const envRef = {};
    const dedupeNamespace = {
        idFromName(name) {
            return name;
        },
        get(id) {
            if (!dedupeObjects.has(id))
                dedupeObjects.set(id, new TelemetryDedupe({ id }, envRef));
            const object = dedupeObjects.get(id);
            return {
                fetch: (url, init) => object.fetch(new Request(url, init)),
            };
        },
    };
    Object.assign(envRef, {
        TELEMETRY_KV: kv,
        TELEMETRY_DEDUPE: dedupeNamespace,
        GITHUB_APP_ID: "12345",
        GITHUB_APP_PRIVATE_KEY: privateKey,
        GITHUB_INSTALLATION_ID: "67890",
        GITHUB_REPOSITORY: "doidera148-prog/CineHub",
        ALLOWED_ORIGINS: "tauri://localhost,https://tauri.localhost",
    });
    const requests = [];
    Object.assign(env, envRef);

    const createdIssues = [];
    const originalFetch = globalThis.fetch;
    globalThis.fetch = async (url, options = {}) => {
        requests.push({ url: String(url), options });
        if (String(url).includes("/access_tokens")) {
            return new Response(
                JSON.stringify({ token: "test-installation-token" }),
                { status: 201 },
            );
        }
        if (String(url).includes("/search/issues?")) {
            const query = new URL(String(url)).searchParams.get("q") || "";
            const marker = query.match(
                /<!-- cinehub-fingerprint:[a-f0-9]+ -->/,
            )?.[0];
            if (forcedSearchMisses > 0) {
                forcedSearchMisses -= 1;
                return new Response(
                    JSON.stringify({ total_count: 0, items: [] }),
                    { status: 200 },
                );
            }
            const found =
                marker &&
                createdIssues.find((issue) => issue.body.includes(marker));
            return new Response(
                JSON.stringify({
                    total_count: found ? 1 : 0,
                    items: found ? [found] : [],
                }),
                { status: 200 },
            );
        }
        if (String(url).endsWith("/issues")) {
            const body = JSON.parse(options.body || "{}").body || "";
            const issue = { number: 321, body };
            createdIssues.push(issue);
            return new Response(JSON.stringify(issue), { status: 201 });
        }
        if (String(url).endsWith("/issues/321") && options.method === "PATCH") {
            return new Response(JSON.stringify({ number: 321 }), {
                status: 200,
            });
        }
        throw new Error("unexpected upstream URL");
    };
    const send = (payload = {}, clientIp = "203.0.113.42") =>
        worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "POST",
                headers: {
                    origin: "tauri://localhost",
                    "content-type": "application/json",
                    "CF-Connecting-IP": clientIp,
                },
                body: JSON.stringify({
                    event: "frontend.error",
                    message: "Erro técnico capturado pelo aplicativo.",
                    version: "0.3.0",
                    platform: "android",
                    ...payload,
                }),
            }),
            env,
        );
    return {
        env,
        values,
        requests,
        createdIssues,
        send,
        setSearchMisses: (count) => {
            forcedSearchMisses = count;
        },
        restore: () => {
            globalThis.fetch = originalFetch;
        },
    };
}

test("preflight allows configured Tauri origins and rejects unknown origins", async () => {
    const f = fixture();
    try {
        const allowed = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "OPTIONS",
                headers: { origin: "tauri://localhost" },
            }),
            f.env,
        );
        assert.equal(allowed.status, 204);
        assert.equal(
            allowed.headers.get("access-control-allow-origin"),
            "tauri://localhost",
        );
        const denied = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "OPTIONS",
                headers: { origin: "https://attacker.example" },
            }),
            f.env,
        );
        assert.equal(denied.status, 403);
        assert.equal(denied.headers.get("access-control-allow-origin"), null);
    } finally {
        f.restore();
    }
});

test("deduplicates an event while tracking first, last and occurrence count", async () => {
    const f = fixture();
    const originalNow = Date.now;
    try {
        // Keep both deliveries in the same rate-limit window even on a slow CI runner.
        Date.now = () => 1_800_000_000_000;
        const first = await f.send();
        assert.equal(first.status, 201);
        assert.deepEqual(await first.json(), {
            ok: true,
            deduplicated: false,
            issue: 321,
            occurrences: 1,
        });
        const second = await f.send();
        assert.equal(second.status, 200);
        assert.deepEqual(await second.json(), {
            ok: true,
            deduplicated: true,
            issue: 321,
            occurrences: 2,
        });
        assert.equal(
            f.requests.filter((x) => x.url.endsWith("/issues")).length,
            1,
        );
        const updates = f.requests.filter(
            (x) =>
                x.url.endsWith("/issues/321") && x.options.method === "PATCH",
        );
        assert.equal(updates.length, 1);
        const updatedBody = JSON.parse(updates[0].options.body).body;
        assert.match(updatedBody, /Total recebido:\*\* 2/);
        const stored = [...f.values.entries()].find(([key]) =>
            key.startsWith("dedupe:"),
        );
        const occurrence = JSON.parse(stored[1]);
        assert.equal(occurrence.issue, 321);
        assert.equal(occurrence.count, 2);
        assert.ok(occurrence.firstSeen);
        assert.ok(occurrence.lastSeen);
        const rateKeys = [...f.values.keys()].filter((key) =>
            key.startsWith("rate:"),
        );
        assert.equal(rateKeys.length, 1);
        assert.equal(rateKeys[0].includes("203.0.113.42"), false);
    } finally {
        Date.now = originalNow;
        f.restore();
    }
});

test("serializes concurrent identical deliveries through one Durable Object and creates only one Issue", async () => {
    const f = fixture();
    try {
        const responses = await Promise.all([
            f.send(),
            f.send(),
            f.send(),
            f.send(),
        ]);
        assert.equal(
            f.createdIssues.length,
            1,
            "concurrent requests must not create duplicate Issues",
        );
        assert.deepEqual(
            responses.map((response) => response.status).sort(),
            [200, 200, 200, 201],
        );
        const stored = JSON.parse(
            [...f.values.entries()].find(([key]) =>
                key.startsWith("dedupe:"),
            )[1],
        );
        assert.equal(stored.issue, 321);
        assert.equal(stored.count, 4);
        assert.ok(
            f.requests.some((request) => request.options.method === "PATCH"),
            "repeated events update the single Issue",
        );
    } finally {
        f.restore();
    }
});

test("recovers an Issue by its fingerprint when creation succeeded but KV persistence failed", async () => {
    const f = fixture();
    try {
        let failDedupeWrite = true;
        const originalPut = f.env.TELEMETRY_KV.put;
        f.env.TELEMETRY_KV.put = async (key, value, options) => {
            if (key.startsWith("dedupe:") && failDedupeWrite) {
                failDedupeWrite = false;
                throw new Error("simulated KV write failure");
            }
            return originalPut(key, value, options);
        };

        const first = await f.send({
            event: "playback.error",
            subsystem: "playback",
            failure: "decoder_hardware_failure",
            severity: "error",
        });
        assert.equal(first.status, 502);
        assert.equal(f.createdIssues.length, 1);

        // Simula atraso de indexação: a primeira busca do retry ainda não encontra a Issue.
        f.setSearchMisses(1);
        const retry = await f.send({
            event: "playback.error",
            subsystem: "playback",
            failure: "decoder_hardware_failure",
            severity: "error",
        });
        assert.equal(retry.status, 200);
        assert.deepEqual(await retry.json(), {
            ok: true,
            deduplicated: true,
            issue: 321,
            occurrences: 1,
        });
        assert.equal(
            f.createdIssues.length,
            1,
            "recovery must not create a second Issue",
        );
        const recovered = JSON.parse(
            [...f.values.entries()].find(([key]) =>
                key.startsWith("dedupe:"),
            )[1],
        );
        assert.equal(recovered.issue, 321);
        assert.match(recovered.body, /decoder_hardware_failure/);
    } finally {
        f.restore();
    }
});

test("stores allowlisted Android ExoPlayer component, phase and code reference in the Issue", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            event: "playback.error",
            subsystem: "playback",
            failure: "playback_pipeline",
            diagnostic_source: "application_log",
            error_type: "PlaybackException",
            operation: "playback",
            component: "android_exoplayer",
            phase: "prepare",
            code_ref: "android.exoplayer.player.prepare",
        });
        assert.equal(response.status, 201);
        const issue = JSON.parse(
            f.requests.find((x) => x.url.endsWith("/issues")).options.body,
        ).body;
        assert.match(issue, /Componente:\*\* android_exoplayer/);
        assert.match(issue, /Etapa:\*\* prepare/);
        assert.match(
            issue,
            /Referência de código:\*\* android\.exoplayer\.player\.prepare/,
        );
        assert.match(issue, /Tipo de erro:\*\* PlaybackException/);
        assert.match(issue, /ExoPlayerPlugin\.kt#openPlayer/);
    } finally {
        f.restore();
    }
});

test("accepts Media3 network, missing-resource and parsing classifications", async () => {
    const f = fixture();
    try {
        const cases = [
            ["request_start", "android.exoplayer.network.timeout"],
            ["request_start", "android.exoplayer.network.request_error"],
            [
                "resource_loading",
                "android.exoplayer.network.resource_not_found",
            ],
            ["data_parsing", "android.exoplayer.media.parse_error"],
        ];

        for (const [phase, codeRef] of cases) {
            const response = await f.send({
                event: "playback.error",
                subsystem: "playback",
                failure: "playback_pipeline",
                diagnostic_source: "application_log",
                error_type: "PlaybackException",
                operation: "playback",
                component: "android_exoplayer",
                phase,
                code_ref: codeRef,
            });
            assert.ok(
                response.status === 200 || response.status === 201,
                `expected allowlisted metadata to be accepted: ${phase} ${codeRef}`,
            );
        }

        const issueBodies = f.requests
            .filter((request) => request.url.endsWith("/issues"))
            .map((request) => JSON.parse(request.options.body).body);
        assert.equal(issueBodies.length, cases.length);
        for (const [phase, codeRef] of cases) {
            assert.ok(
                issueBodies.some((body) => body.includes(`Etapa:** ${phase}`)),
            );
            assert.ok(
                issueBodies.some((body) =>
                    body.includes(`Referência de código:** ${codeRef}`),
                ),
            );
        }
    } finally {
        f.restore();
    }
});

test("rejects arbitrary file paths and code references from clients", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            component: "android_exoplayer",
            phase: "prepare",
            code_ref: "/home/user/private.kt:42",
        });
        assert.equal(response.status, 400);
        assert.deepEqual(await response.json(), {
            error: "invalid_diagnostic_metadata",
        });
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});
test("fails closed when fingerprint search returns a malformed successful response", async () => {
    const f = fixture();
    try {
        let issueCreationAttempted = false;
        globalThis.fetch = async (url) => {
            if (String(url).includes("/access_tokens"))
                return new Response(
                    JSON.stringify({ token: "test-installation-token" }),
                    { status: 201 },
                );
            if (String(url).includes("/search/issues?"))
                return new Response(JSON.stringify({ total_count: 0 }), {
                    status: 200,
                });
            if (String(url).endsWith("/issues")) issueCreationAttempted = true;
            throw new Error("unexpected upstream URL");
        };
        const response = await f.send();
        assert.equal(response.status, 502);
        assert.deepEqual(await response.json(), { error: "upstream_failed" });
        assert.equal(
            issueCreationAttempted,
            false,
            "malformed search data must never trigger Issue creation",
        );
        assert.equal(
            [...f.values.keys()].some((key) => key.startsWith("dedupe:")),
            false,
        );
    } finally {
        f.restore();
    }
});

test("does not create an Issue when fingerprint recovery search fails", async () => {
    const f = fixture();
    try {
        globalThis.fetch = async (url) => {
            if (String(url).includes("/access_tokens")) {
                return new Response(
                    JSON.stringify({ token: "test-installation-token" }),
                    { status: 201 },
                );
            }
            return new Response(
                JSON.stringify({ message: "search unavailable" }),
                { status: 503 },
            );
        };
        const response = await f.send();
        assert.equal(response.status, 502);
        assert.deepEqual(await response.json(), { error: "upstream_failed" });
        assert.equal(
            f.requests.some((x) => x.url.endsWith("/issues")),
            false,
        );
        assert.equal(
            [...f.values.keys()].some((key) => key.startsWith("dedupe:")),
            false,
        );
    } finally {
        f.restore();
    }
});

test("rate limits the eleventh request and returns Retry-After", async () => {
    const f = fixture();
    const originalNow = Date.now;
    try {
        // Todas as requisições devem usar a mesma janela do rate limiter.
        // Congelar o relógio evita flakiness se o teste atravessar a virada do minuto.
        Date.now = () => 1_800_000_000_000;
        for (let i = 0; i < 10; i++) {
            const response = await f.send({ version: `0.3.${i}` });
            assert.ok(response.status === 201 || response.status === 200);
        }
        const limited = await f.send({ version: "0.3.11" });
        assert.equal(limited.status, 429);
        assert.ok(Number(limited.headers.get("retry-after")) >= 1);
        assert.deepEqual(await limited.json(), { error: "rate_limited" });
    } finally {
        Date.now = originalNow;
        f.restore();
    }
});

test("rejects oversized and invalid event payloads before upstream calls", async () => {
    const f = fixture();
    try {
        const oversized = await f.send({ message: "x".repeat(9000) });
        assert.equal(oversized.status, 413);
        const invalid = await f.send({ event: "arbitrary.event" });
        assert.equal(invalid.status, 400);
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});

test("health endpoint is public and reports the telemetry service", async () => {
    const f = fixture();
    try {
        const response = await worker.fetch(
            new Request("https://worker.test/health"),
            f.env,
        );
        assert.equal(response.status, 200);
        assert.deepEqual(await response.json(), {
            ok: true,
            service: "cinehub-telemetry",
        });
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});

test("returns 404 for unsupported methods and paths", async () => {
    const f = fixture();
    try {
        const wrongPath = await worker.fetch(
            new Request("https://worker.test/other", { method: "POST" }),
            f.env,
        );
        assert.equal(wrongPath.status, 404);
        const wrongMethod = await worker.fetch(
            new Request("https://worker.test/v1/events", { method: "GET" }),
            f.env,
        );
        assert.equal(wrongMethod.status, 404);
    } finally {
        f.restore();
    }
});

test("rejects requests from disallowed origins before contacting GitHub", async () => {
    const f = fixture();
    try {
        const response = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "POST",
                headers: {
                    origin: "https://untrusted.example",
                    "content-type": "application/json",
                },
                body: JSON.stringify({ event: "frontend.error" }),
            }),
            f.env,
        );
        assert.equal(response.status, 403);
        assert.deepEqual(await response.json(), {
            error: "origin_not_allowed",
        });
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});

test("fails closed when required Worker configuration is missing", async () => {
    const f = fixture();
    try {
        const env = { ...f.env, GITHUB_APP_PRIVATE_KEY: "" };
        const direct = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "POST",
                headers: {
                    origin: "tauri://localhost",
                    "content-type": "application/json",
                },
                body: JSON.stringify({
                    event: "frontend.error",
                    message: "Erro técnico capturado pelo aplicativo.",
                    version: "0.3.0",
                    platform: "android",
                }),
            }),
            env,
        );
        assert.equal(direct.status, 503);
        assert.deepEqual(await direct.json(), {
            error: "service_not_configured",
        });
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});

test("rejects malformed JSON and non-object payloads", async () => {
    const f = fixture();
    try {
        for (const body of ["{", "null", "[]", '"text"']) {
            const response = await worker.fetch(
                new Request("https://worker.test/v1/events", {
                    method: "POST",
                    headers: {
                        origin: "tauri://localhost",
                        "content-type": "application/json",
                        "CF-Connecting-IP": "203.0.113.42",
                    },
                    body,
                }),
                f.env,
            );
            assert.equal(response.status, 400, body);
        }
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});

test("rejects unsupported platform, missing fields and oversized declared bodies", async () => {
    const f = fixture();
    try {
        const base = {
            event: "frontend.error",
            message: "Erro técnico capturado pelo aplicativo.",
            version: "0.3.0",
            platform: "android",
        };
        const invalidPlatform = await f.send({
            ...base,
            platform: "smart-fridge",
        });
        assert.equal(invalidPlatform.status, 400);
        const missingMessage = await f.send({ ...base, message: "" });
        assert.equal(missingMessage.status, 400);
        const oversized = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "POST",
                headers: {
                    origin: "tauri://localhost",
                    "content-type": "application/json",
                    "content-length": "9000",
                    "CF-Connecting-IP": "203.0.113.42",
                },
                body: "{}",
            }),
            f.env,
        );
        assert.equal(oversized.status, 413);
        assert.equal(f.requests.length, 0);
    } finally {
        f.restore();
    }
});

test("rejects chunked bodies over the limit without Content-Length and cancels the stream", async () => {
    const f = fixture();
    let canceled = false;
    try {
        const stream = new ReadableStream({
            start(controller) {
                controller.enqueue(
                    new TextEncoder().encode(
                        '{"event":"frontend.error","message":"',
                    ),
                );
                controller.enqueue(new Uint8Array(9 * 1024));
            },
            cancel() {
                canceled = true;
            },
        });
        const response = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "POST",
                headers: {
                    origin: "tauri://localhost",
                    "content-type": "application/json",
                    "CF-Connecting-IP": "203.0.113.42",
                },
                body: stream,
                duplex: "half",
            }),
            f.env,
        );
        assert.equal(response.status, 413);
        assert.deepEqual(await response.json(), { error: "payload_too_large" });
        assert.equal(canceled, true);
        assert.equal(f.requests.length, 0);
        assert.equal(
            f.values.size,
            0,
            "oversized bodies must be rejected before rate-limit writes",
        );
    } finally {
        f.restore();
    }
});

test("sanitizes URLs, magnets, IP addresses, hashes and credential-like values before creating an Issue", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            message:
                "URL https://private.example/path magnet:?xt=secret 203.0.113.42 abcdef0123456789abcdef0123456789 token=topsecret",
        });
        assert.equal(response.status, 201);
        const issueRequest = f.requests.find((x) => x.url.endsWith("/issues"));
        const body = JSON.parse(issueRequest.options.body).body;
        assert.match(body, /\[url\]/);
        assert.match(body, /\[magnet\]/);
        assert.match(body, /\[ip\]/);
        assert.match(body, /\[hash\]/);
        assert.match(body, /token=\[redacted\]/);
        for (const secret of [
            "private.example",
            "topsecret",
            "203.0.113.42",
            "abcdef0123456789",
        ]) {
            assert.equal(body.includes(secret), false, secret);
        }
    } finally {
        f.restore();
    }
});

test("converts legacy numeric deduplication values without creating a duplicate Issue", async () => {
    const f = fixture();
    try {
        const response = await f.send();
        const dedupe = [...f.values.entries()].find(([key]) =>
            key.startsWith("dedupe:"),
        );
        assert.ok(dedupe);
        await f.env.TELEMETRY_KV.put(dedupe[0], "321");
        f.requests.length = 0;
        const repeated = await f.send();
        assert.equal(repeated.status, 200);
        assert.deepEqual(await repeated.json(), {
            ok: true,
            deduplicated: true,
            issue: 321,
            occurrences: 2,
        });
        assert.equal(
            f.requests.some((x) => x.url.endsWith("/issues")),
            false,
        );
        const stored = JSON.parse(await f.env.TELEMETRY_KV.get(dedupe[0]));
        assert.equal(stored.issue, 321);
        assert.equal(stored.count, 2);
    } finally {
        f.restore();
    }
});

test("maps GitHub token and issue API failures to a sanitized 502 response", async () => {
    const f = fixture();
    try {
        globalThis.fetch = async () =>
            new Response(
                JSON.stringify({ message: "sensitive upstream detail" }),
                { status: 401 },
            );
        const response = await f.send();
        assert.equal(response.status, 502);
        assert.deepEqual(await response.json(), { error: "upstream_failed" });
    } finally {
        f.restore();
    }
});

test("accepts requests without an Origin header for native clients", async () => {
    const f = fixture();
    try {
        const response = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "POST",
                headers: {
                    "content-type": "application/json",
                    "CF-Connecting-IP": "203.0.113.42",
                },
                body: JSON.stringify({
                    event: "frontend.error",
                    message: "Erro técnico capturado pelo aplicativo.",
                    version: "0.3.0",
                    platform: "android",
                }),
            }),
            f.env,
        );
        assert.equal(response.status, 201);
        assert.equal(response.headers.get("access-control-allow-origin"), null);
    } finally {
        f.restore();
    }
});

test("preflight advertises only the required method and content-type header", async () => {
    const f = fixture();
    try {
        const response = await worker.fetch(
            new Request("https://worker.test/v1/events", {
                method: "OPTIONS",
                headers: { origin: "https://tauri.localhost" },
            }),
            f.env,
        );
        assert.equal(response.status, 204);
        assert.equal(
            response.headers.get("access-control-allow-methods"),
            "POST, OPTIONS",
        );
        assert.equal(
            response.headers.get("access-control-allow-headers"),
            "content-type",
        );
        assert.equal(response.headers.get("access-control-max-age"), "86400");
        assert.equal(response.headers.get("vary"), "Origin");
    } finally {
        f.restore();
    }
});

test("returns a sanitized gateway error when GitHub cannot create the Issue", async () => {
    const f = fixture();
    try {
        globalThis.fetch = async (url) => {
            if (String(url).includes("/access_tokens")) {
                return new Response(
                    JSON.stringify({ token: "test-installation-token" }),
                    { status: 201 },
                );
            }
            return new Response(
                JSON.stringify({ message: "private repository detail" }),
                { status: 500 },
            );
        };
        const response = await f.send();
        assert.equal(response.status, 502);
        assert.deepEqual(await response.json(), { error: "upstream_failed" });
        assert.equal(
            [...f.values.keys()].some((key) => key.startsWith("dedupe:")),
            false,
        );
    } finally {
        f.restore();
    }
});

test("does not advance deduplication state when updating an existing Issue fails", async () => {
    const f = fixture();
    try {
        const first = await f.send();
        assert.equal(first.status, 201);
        const key = [...f.values.keys()].find((value) =>
            value.startsWith("dedupe:"),
        );
        const before = await f.env.TELEMETRY_KV.get(key);
        globalThis.fetch = async (url, options = {}) => {
            if (String(url).includes("/access_tokens")) {
                return new Response(
                    JSON.stringify({ token: "test-installation-token" }),
                    { status: 201 },
                );
            }
            if (
                String(url).endsWith("/issues/321") &&
                options.method === "PATCH"
            ) {
                return new Response(
                    JSON.stringify({ message: "private issue details" }),
                    { status: 500 },
                );
            }
            throw new Error("unexpected upstream URL");
        };
        const repeated = await f.send();
        assert.equal(repeated.status, 502);
        assert.deepEqual(await repeated.json(), { error: "upstream_failed" });
        assert.equal(await f.env.TELEMETRY_KV.get(key), before);
    } finally {
        f.restore();
    }
});

test("rate limits are isolated by client network fingerprint", async () => {
    const f = fixture();
    const originalNow = Date.now;
    try {
        // Mantém todas as requisições na mesma janela de 60 segundos; sem isso,
        // o teste pode atravessar a virada do minuto e ficar não determinístico.
        Date.now = () => 1_800_000_000_000;
        const sendFrom = (ip, version) =>
            worker.fetch(
                new Request("https://worker.test/v1/events", {
                    method: "POST",
                    headers: {
                        origin: "tauri://localhost",
                        "content-type": "application/json",
                        "CF-Connecting-IP": ip,
                    },
                    body: JSON.stringify({
                        event: "frontend.error",
                        message: "Erro técnico capturado pelo aplicativo.",
                        version,
                        platform: "android",
                    }),
                }),
                f.env,
            );
        for (let i = 0; i < 10; i++) {
            const response = await sendFrom("203.0.113.10", "0.3." + i);
            assert.ok(response.status === 201 || response.status === 200);
        }
        assert.equal((await sendFrom("203.0.113.10", "0.4.0")).status, 429);
        const otherClient = await sendFrom("203.0.113.11", "0.4.0");
        assert.equal(otherClient.status, 201);
    } finally {
        Date.now = originalNow;
        f.restore();
    }
});

test("stores rate-limit and deduplication entries with bounded expirations", async () => {
    const f = fixture();
    try {
        const writes = [];
        const originalPut = f.env.TELEMETRY_KV.put;
        f.env.TELEMETRY_KV.put = async (key, value, options) => {
            writes.push({ key, value, options });
            return originalPut(key, value, options);
        };
        const response = await f.send();
        assert.equal(response.status, 201);
        const rate = writes.find((x) => x.key.startsWith("rate:"));
        const dedupe = writes.find((x) => x.key.startsWith("dedupe:"));
        assert.equal(rate.options.expirationTtl, 120);
        assert.equal(dedupe.options.expirationTtl, 60 * 60 * 24 * 30);
        assert.equal(rate.key.includes("203.0.113.42"), false);
        assert.equal(rate.value.includes("203.0.113.42"), false);
    } finally {
        f.restore();
    }
});

test("creates separate fingerprints for distinct diagnostic categories and versions", async () => {
    const f = fixture();
    try {
        const first = await f.send({
            event: "frontend.error",
            version: "0.3.1",
        });
        const second = await f.send({
            event: "playback.error",
            version: "0.3.1",
        });
        const third = await f.send({
            event: "frontend.error",
            version: "0.3.2",
        });
        assert.equal(first.status, 201);
        assert.equal(second.status, 201);
        assert.equal(third.status, 201);
        assert.equal(
            f.requests.filter((x) => x.url.endsWith("/issues")).length,
            3,
        );
        assert.equal(
            [...f.values.keys()].filter((key) => key.startsWith("dedupe:"))
                .length,
            3,
        );
    } finally {
        f.restore();
    }
});

test("keeps invalid client payloads out of GitHub and does not persist deduplication entries", async () => {
    const f = fixture();
    try {
        const cases = [
            {
                event: "frontend.error",
                message: "",
                version: "0.3.0",
                platform: "android",
            },
            {
                event: "frontend.error",
                message: "ok",
                version: "",
                platform: "android",
            },
            {
                event: "not.allowed",
                message: "ok",
                version: "0.3.0",
                platform: "android",
            },
            {
                event: "frontend.error",
                message: "ok",
                version: "0.3.0",
                platform: "not-allowed",
            },
        ];
        for (const payload of cases) {
            const response = await f.send(payload);
            assert.equal(response.status, 400);
        }
        assert.equal(f.requests.length, 0);
        assert.equal(
            [...f.values.keys()].some((key) => key.startsWith("dedupe:")),
            false,
        );
    } finally {
        f.restore();
    }
});

test("does not leak upstream error details in the response body", async () => {
    const f = fixture();
    try {
        globalThis.fetch = async () =>
            new Response(
                JSON.stringify({
                    message:
                        "secret repository https://private.example token=super-secret",
                }),
                { status: 403 },
            );
        const response = await f.send();
        const body = await response.text();
        assert.equal(response.status, 502);
        assert.equal(body.includes("private.example"), false);
        assert.equal(body.includes("super-secret"), false);
        assert.equal(body.includes("secret repository"), false);
    } finally {
        f.restore();
    }
});

test("stores structured diagnostic taxonomy in the GitHub Issue", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            event: "playback.error",
            subsystem: "playback",
            failure: "playback_stall",
            severity: "warning",
            message: "Anomalia técnica capturada pelo aplicativo.",
        });
        assert.equal(response.status, 201);
        const issue = f.requests.find((x) => x.url.endsWith("/issues"));
        const body = JSON.parse(issue.options.body).body;
        assert.match(body, /\*\*Subsistema:\*\* playback/);
        assert.match(body, /\*\*Tipo de falha:\*\* playback_stall/);
        assert.match(body, /\*\*Severidade:\*\* warning/);
    } finally {
        f.restore();
    }
});

test("rejects unknown diagnostic taxonomy instead of accepting arbitrary client strings", async () => {
    const f = fixture();
    try {
        for (const payload of [
            { subsystem: "private-user-data" },
            { failure: "https://private.example/path" },
            { severity: "critical-secret" },
        ]) {
            const response = await f.send(payload);
            assert.equal(response.status, 400);
        }
        assert.equal(f.requests.length, 0);
        assert.equal(
            [...f.values.keys()].some((key) => key.startsWith("dedupe:")),
            false,
        );
    } finally {
        f.restore();
    }
});

test("keeps backward compatibility with older clients that omit diagnostic taxonomy", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            event: "frontend.error",
            message: "Erro técnico capturado pelo aplicativo.",
            version: "0.2.9",
            platform: "android",
        });
        assert.equal(response.status, 201);
        const issue = f.requests.find((x) => x.url.endsWith("/issues"));
        const body = JSON.parse(issue.options.body).body;
        assert.match(body, /\*\*Subsistema:\*\* ui/);
        assert.match(body, /\*\*Tipo de falha:\*\* uncategorized/);
    } finally {
        f.restore();
    }
});

test("accepts and stores allowlisted native command and decoder failure categories", async () => {
    const f = fixture();
    try {
        for (const failure of [
            "ipc_catalog",
            "ipc_playback",
            "ipc_torrent",
            "decoder_hardware_failure",
            "decoder_software_failure",
            "decoder_unknown_failure",
        ]) {
            const response = await f.send({
                event: failure.startsWith("decoder_")
                    ? "playback.error"
                    : "frontend.error",
                subsystem: failure.startsWith("decoder_")
                    ? "playback"
                    : "native_bridge",
                failure,
                severity: "error",
                message: "Erro técnico capturado pelo aplicativo.",
            });
            assert.equal(response.status, 201, failure);
        }
        const issueBodies = f.requests
            .filter((x) => x.url.endsWith("/issues"))
            .map((x) => JSON.parse(x.options.body).body);
        for (const failure of [
            "ipc_catalog",
            "ipc_playback",
            "ipc_torrent",
            "decoder_hardware_failure",
            "decoder_software_failure",
            "decoder_unknown_failure",
        ]) {
            assert.ok(
                issueBodies.some((body) =>
                    body.includes(`**Tipo de falha:** ${failure}`),
                ),
                failure,
            );
        }
    } finally {
        f.restore();
    }
});

test("stores validated diagnostic context and duration in the GitHub Issue", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            event: "playback.error",
            subsystem: "playback",
            failure: "decoder_hardware_failure",
            severity: "error",
            diagnostic_source: "ipc",
            error_type: "TypeError",
            operation: "playback",
            duration_ms: 8123,
        });
        assert.equal(response.status, 201);
        const body = f.createdIssues[0].body;
        assert.match(body, /\*\*Origem diagnóstica:\*\* ipc/);
        assert.match(body, /\*\*Tipo de erro:\*\* TypeError/);
        assert.match(body, /\*\*Operação:\*\* playback/);
        assert.match(body, /\*\*Duração:\*\* 8123 ms/);
    } finally {
        f.restore();
    }
});
test("rejects invalid diagnostic context and duration", async () => {
    const f = fixture();
    try {
        for (const payload of [
            { diagnostic_source: "https://private.example" },
            { error_type: "PrivateError" },
            { operation: "private-command" },
            { duration_ms: -1 },
            { duration_ms: 600001 },
            { duration_ms: 1.5 },
        ]) {
            assert.equal((await f.send(payload)).status, 400);
        }
        assert.equal(f.createdIssues.length, 0);
    } finally {
        f.restore();
    }
});
test("defaults diagnostic context for older clients", async () => {
    const f = fixture();
    try {
        assert.equal((await f.send()).status, 201);
        const body = f.createdIssues[0].body;
        assert.match(body, /\*\*Origem diagnóstica:\*\* application_log/);
        assert.match(body, /\*\*Tipo de erro:\*\* unknown/);
        assert.match(body, /\*\*Operação:\*\* unknown/);
        assert.doesNotMatch(body, /\*\*Duração:/);
    } finally {
        f.restore();
    }
});

test("does not split deduplication fingerprints when slow-operation duration changes", async () => {
    const f = fixture();
    try {
        const first = await f.send({
            diagnostic_source: "slow_operation",
            operation: "playback",
            duration_ms: 8100,
        });
        const second = await f.send({
            diagnostic_source: "slow_operation",
            operation: "playback",
            duration_ms: 12400,
        });
        assert.equal(first.status, 201);
        assert.equal(second.status, 200);
        assert.equal(f.createdIssues.length, 1);
        assert.equal((await second.json()).occurrences, 2);
    } finally {
        f.restore();
    }
});

test("accepts global non-player component and operation metadata in Issues", async () => {
    const f = fixture();
    try {
        const cases = [
            ["native_catalog", "catalog", "catalog", "catalog_source"],
            ["addon_manager", "addons", "addons", "addon_failure"],
            ["native_torrent", "torrent", "torrent", "torrent_session"],
            ["native_updater", "updater", "updater", "update_flow"],
            ["native_storage", "storage", "storage", "storage_operation"],
            ["native_search", "search", "search", "search_failure"],
            ["web_network", "network", "network", "network_failure"],
            ["native_backend", "backend", "backend", "backend_failure"],
        ];
        for (const [component, operation, subsystem, failure] of cases) {
            const response = await f.send({
                event:
                    operation === "catalog" || operation === "addons"
                        ? "catalog.error"
                        : operation === "updater"
                          ? "updater.error"
                          : operation === "torrent"
                            ? "playback.error"
                            : "frontend.error",
                component,
                operation,
                subsystem,
                failure,
                phase: "response_validation",
                code_ref: "web.app.native_call",
                message: "Erro técnico capturado pelo aplicativo.",
            });
            assert.equal(response.status, 201, component);
        }
        const bodies = f.createdIssues.map((issue) => issue.body);
        for (const [component, operation, subsystem, failure] of cases) {
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Componente:** " + component),
                ),
                component,
            );
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Operação:** " + operation),
                ),
                operation,
            );
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Subsistema:** " + subsystem),
                ),
                subsystem,
            );
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Tipo de falha:** " + failure),
                ),
                failure,
            );
        }
    } finally {
        f.restore();
    }
});

test("stores operation-specific torrent diagnostics and maps code references to call sites", async () => {
    const f = fixture();
    try {
        const response = await f.send({
            event: "playback.error",
            subsystem: "torrent",
            failure: "torrent_session",
            diagnostic_source: "ipc",
            error_type: "TypeError",
            operation: "torrent",
            component: "native_torrent",
            phase: "torrent_select_file",
            code_ref: "web.app.torrent.select_file",
        });
        assert.equal(response.status, 201);
        const issue = JSON.parse(
            f.requests.find((x) => x.url.endsWith("/issues")).options.body,
        ).body;
        assert.match(issue, /Etapa:\*\* torrent_select_file/);
        assert.match(
            issue,
            /Referência de código:\*\* web\.app\.torrent\.select_file/,
        );
        assert.match(issue, /web\/app\.js#pickTorrentVideo/);
    } finally {
        f.restore();
    }
});

test("stores recoverable Media3 codec and dropped-frame anomaly references", async () => {
    const f = fixture();
    try {
        for (const [phase, codeRef, errorType] of [
            [
                "decoder_runtime",
                "android.exoplayer.analytics.video_codec_error",
                "CodecException",
            ],
            [
                "decoder_runtime",
                "android.exoplayer.analytics.audio_codec_error",
                "DecoderException",
            ],
            [
                "decoder_runtime",
                "android.exoplayer.analytics.dropped_frames",
                "unknown",
            ],
        ]) {
            const response = await f.send({
                event: "playback.error",
                subsystem: "playback",
                failure: "playback_pipeline",
                severity: "warning",
                diagnostic_source: "application_log",
                error_type: errorType,
                operation: "playback",
                component: "android_exoplayer",
                phase,
                code_ref: codeRef,
            });
            assert.equal(response.status, 201);
        }
        const bodies = f.createdIssues.map((issue) => issue.body);
        for (const codeRef of [
            "android.exoplayer.analytics.video_codec_error",
            "android.exoplayer.analytics.audio_codec_error",
            "android.exoplayer.analytics.dropped_frames",
        ]) {
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Referência de código:** " + codeRef),
                ),
                codeRef,
            );
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Etapa:** decoder_runtime"),
                ),
            );
        }
    } finally {
        f.restore();
    }
});

test("accepts native Android updater stage diagnostics", async () => {
    const fixtureState = fixture();
    try {
        const response = await fixtureState.send({
            event: "updater.error",
            message: "Erro técnico capturado pelo aplicativo.",
            version: "0.2.21",
            platform: "android",
            subsystem: "updater",
            failure: "update_flow",
            severity: "error",
            diagnostic_source: "ipc",
            error_type: "IOException",
            operation: "updater",
            component: "native_updater",
            phase: "updater_digest_verify",
            code_ref: "web.app.native_call",
            duration_ms: 1234,
        });
        assert.equal(response.status, 201);
        const issue = JSON.parse(
            fixtureState.requests.find((x) => x.url.endsWith("/issues")).options
                .body,
        ).body;
        assert.match(issue, /Etapa:\*\* updater_digest_verify/);
        assert.match(issue, /Duração:\*\* 1234 ms/);
    } finally {
        fixtureState.restore();
    }
});

test("rejects unrecognized native updater stages", async () => {
    const fixtureState = fixture();
    try {
        const response = await fixtureState.send({
            event: "updater.error",
            subsystem: "updater",
            failure: "update_flow",
            severity: "error",
            operation: "updater",
            component: "native_updater",
            phase: "updater_private_data",
            code_ref: "web.app.native_call",
        });
        assert.equal(response.status, 400);
        assert.deepEqual(await response.json(), {
            error: "invalid_diagnostic_metadata",
        });
        assert.equal(fixtureState.requests.length, 0);
    } finally {
        fixtureState.restore();
    }
});

test("accepts every native Android updater phase with typed failure metadata", async () => {
    const fixtureState = fixture();
    try {
        const cases = [
            ["updater_release_fetch", "IOException", 101],
            ["updater_release_fetch", "GitHubRateLimitException", 119],
            ["updater_release_fetch", "Http4xxException", 120],
            ["updater_release_fetch", "Http5xxException", 121],
            ["updater_release_fetch", "InvalidReleaseResponseException", 122],
            ["updater_release_fetch", "SocketTimeoutException", 111],
            ["updater_release_fetch", "ConnectTimeoutException", 116],
            ["updater_release_fetch", "ResponseTimeoutException", 117],
            ["updater_release_fetch", "ReadTimeoutException", 118],
            ["updater_release_fetch", "InterruptedIOException", 112],
            ["updater_release_fetch", "UnknownHostException", 113],
            ["updater_release_fetch", "ConnectException", 114],
            ["updater_release_fetch", "SSLException", 115],
            ["updater_apk_download", "SecurityException", 202],
            ["updater_digest_verify", "IllegalArgumentException", 303],
            ["updater_signature_verify", "IllegalStateException", 404],
            ["updater_package_install", "IOException", 505],
            ["updater_unknown", "unknown", 0],
        ];
        for (const [index, [phase, errorType, durationMs]] of cases.entries()) {
            const response = await fixtureState.send(
                {
                    event: "updater.error",
                    message: "Falha técnica no atualizador.",
                    version: `0.3.0-${phase}`,
                    platform: "android",
                    subsystem: "updater",
                    failure: "update_flow",
                    severity: "error",
                    diagnostic_source: "ipc",
                    error_type: errorType,
                    operation: "updater",
                    component: "native_updater",
                    phase,
                    code_ref: "web.app.native_call",
                    duration_ms: durationMs,
                },
                `203.0.113.${index + 1}`,
            );
            assert.equal(response.status, 201, phase);
            const issue = JSON.parse(
                fixtureState.requests
                    .filter((request) => request.url.endsWith("/issues"))
                    .at(-1).options.body,
            ).body;
            assert.ok(issue.includes(`Etapa:** ${phase}`), phase);
            assert.ok(issue.includes(`Tipo de erro:** ${errorType}`), phase);
            assert.ok(issue.includes(`Duração:** ${durationMs} ms`), phase);
        }
        assert.equal(fixtureState.createdIssues.length, cases.length);
    } finally {
        fixtureState.restore();
    }
});

test("rejects native updater durations outside the bounded integer range", async () => {
    const fixtureState = fixture();
    try {
        for (const durationMs of [-1, 1.5, 600001, "1234"]) {
            const response = await fixtureState.send({
                event: "updater.error",
                subsystem: "updater",
                failure: "update_flow",
                severity: "error",
                operation: "updater",
                component: "native_updater",
                phase: "updater_apk_download",
                code_ref: "web.app.native_call",
                duration_ms: durationMs,
            });
            assert.equal(response.status, 400, String(durationMs));
            assert.deepEqual(await response.json(), {
                error: "invalid_diagnostic_metadata",
            });
        }
        assert.equal(fixtureState.requests.length, 0);
    } finally {
        fixtureState.restore();
    }
});

test("native Android updater IPC diagnostic reaches Worker with allowlisted metadata", async () => {
    const fixtureState = fixture();
    try {
        const window = {};
        const source = readFileSync(
            new URL(
                "../../../web/native-updater-diagnostics.js",
                import.meta.url,
            ),
            "utf8",
        );
        runInNewContext(source, { window });
        let requestedCommand = null;
        const nativeDiagnostic =
            await window.CineHubUpdaterDiagnostics.readAfterFailure(
                async (command) => {
                    requestedCommand = command;
                    return {
                        available: true,
                        phase: "updater_signature_verify",
                        errorType: "SecurityException",
                        durationMs: 2468,
                        message: "MUST_NOT_LEAVE_DEVICE",
                        apkUrl: "https://private.invalid/update.apk",
                    };
                },
                "plugin:android-updater|downloadAndInstall",
                "updater",
            );
        assert.equal(
            requestedCommand,
            "plugin:android-updater|getLastFailureDiagnostics",
        );
        assert.deepEqual(
            { ...nativeDiagnostic },
            {
                phase: "updater_signature_verify",
                errorType: "SecurityException",
                durationMs: 2468,
            },
        );

        const response = await fixtureState.send({
            event: "updater.error",
            message: "Falha IPC no atualizador.",
            subsystem: "updater",
            failure: "update_flow",
            severity: "error",
            diagnostic_source: "ipc",
            operation: "updater",
            component: "native_updater",
            code_ref: "web.app.native_call",
            phase: nativeDiagnostic.phase,
            error_type: nativeDiagnostic.errorType,
            duration_ms: nativeDiagnostic.durationMs,
        });
        assert.equal(response.status, 201);
        const body = fixtureState.createdIssues[0].body;
        assert.match(body, /Etapa:\*\* updater_signature_verify/);
        assert.match(body, /Tipo de erro:\*\* SecurityException/);
        assert.match(body, /Duração:\*\* 2468 ms/);
        assert.doesNotMatch(
            body,
            /MUST_NOT_LEAVE_DEVICE|private\.invalid|update\.apk/,
        );
    } finally {
        fixtureState.restore();
    }
});

test("native Android updater IPC helper safely falls back for invalid or unavailable diagnostics", async () => {
    const window = {};
    const source = readFileSync(
        new URL("../../../web/native-updater-diagnostics.js", import.meta.url),
        "utf8",
    );
    runInNewContext(source, { window });
    const read = window.CineHubUpdaterDiagnostics.readAfterFailure;
    assert.equal(
        await read(
            async () => ({ available: false }),
            "plugin:android-updater|downloadAndInstall",
            "updater",
        ),
        null,
    );
    assert.equal(
        await read(
            async () => ({
                available: true,
                phase: "private",
                errorType: "Error",
                durationMs: 1,
            }),
            "plugin:android-updater|downloadAndInstall",
            "updater",
        ),
        null,
    );
    assert.equal(
        await read(
            async () => ({
                available: true,
                phase: "updater_apk_download",
                errorType: "IOException",
                durationMs: 600001,
            }),
            "plugin:android-updater|downloadAndInstall",
            "updater",
        ),
        null,
    );
    assert.equal(
        await read(
            async () => {
                throw new Error("ipc failed");
            },
            "plugin:android-updater|downloadAndInstall",
            "updater",
        ),
        null,
    );
    assert.equal(
        await read(
            async () => ({ available: true }),
            "plugin:other|command",
            "updater",
        ),
        null,
    );
    assert.equal(
        await read(
            async () => ({ available: true }),
            "plugin:android-updater|downloadAndInstall",
            "playback",
        ),
        null,
    );
    assert.equal(
        await read(
            async () => ({ available: true }),
            "plugin:android-updater|downloadAndInstall",
            "updater",
            new Error("O atualizador já está em execução."),
        ),
        null,
    );
});

test("accepts PR 260 torrent, addon lookup and Compose diagnostic enums", async () => {
    const f = fixture();
    try {
        const cases = [
            [
                "torrent",
                "torrent_engine",
                "metadata_ready",
                "web.app.native_call",
            ],
            [
                "addon_streams",
                "addon_client",
                "stream_lookup_completed",
                "web.app.native_call",
            ],
            [
                "native_ui",
                "compose_streams",
                "torrent_status",
                "web.app.compose_streams.torrent_status",
            ],
            [
                "torrent",
                "player",
                "play_command_accepted",
                "web.app.native_call",
            ],
            ["torrent", "torrent_engine", "open_failed", "web.app.native_call"],
        ];
        for (const [diagnosticSource, component, phase, codeRef] of cases) {
            const response = await f.send({
                event: "playback.error",
                subsystem: "torrent",
                failure: "torrent_session",
                severity: "warning",
                diagnostic_source: diagnosticSource,
                operation: "torrent",
                component,
                phase,
                code_ref: codeRef,
                duration_ms: 1234,
            });
            assert.equal(response.status, 201, phase);
            const body = f.createdIssues.at(-1).body;
            assert.match(
                body,
                new RegExp("Origem diagnóstica:\\*\\* " + diagnosticSource),
            );
            assert.match(body, new RegExp("Componente:\\*\\* " + component));
            assert.match(body, new RegExp("Etapa:\\*\\* " + phase));
        }
    } finally {
        f.restore();
    }
});

test("accepts slow Android ExoPlayer startup and rebuffering diagnostics", async () => {
    const f = fixture();
    try {
        for (const [codeRef, duration] of [
            ["android.exoplayer.analytics.startup_latency", 12_500],
            ["android.exoplayer.analytics.rebuffering", 2_400],
        ]) {
            const response = await f.send({
                event: "performance.slow_operation",
                subsystem: "playback",
                failure: "operation_timeout",
                severity: "warning",
                diagnostic_source: "slow_operation",
                error_type: "unknown",
                operation: "playback",
                component: "android_exoplayer",
                phase: "playback_runtime",
                code_ref: codeRef,
                duration_ms: duration,
            });
            assert.equal(response.status, 201, codeRef);
        }

        const bodies = f.createdIssues.map((issue) => issue.body);
        for (const codeRef of [
            "android.exoplayer.analytics.startup_latency",
            "android.exoplayer.analytics.rebuffering",
        ]) {
            assert.ok(
                bodies.some((body) =>
                    body.includes("**Referência de código:** " + codeRef),
                ),
                codeRef,
            );
        }
        assert.ok(
            bodies.some((body) => body.includes("**Duração:** 12500 ms")),
        );
        assert.ok(bodies.some((body) => body.includes("**Duração:** 2400 ms")));
        assert.ok(
            bodies.some((body) =>
                body.includes("AnalyticsListener.onRenderedFirstFrame"),
            ),
        );
        assert.ok(
            bodies.some((body) =>
                body.includes("Player.Listener.onPlaybackStateChanged"),
            ),
        );
    } finally {
        f.restore();
    }
});

test("accepts and localizes operation-specific add-on IPC diagnostics", async () => {
    const f = fixture();
    try {
        const cases = [
            [
                "addon_list",
                "web.app.addons.list",
                "web/app.js#loadComposeAddons or refreshInstalled; src-tauri/src/commands.rs#list_addons",
            ],
            [
                "addon_manifest_check",
                "web.app.addons.check_manifest",
                "web/app.js#checkCommunityAddons; src-tauri/src/commands.rs#check_addon_manifest",
            ],
            [
                "manifest_install",
                "web.app.addon_install",
                "web/app.js#addon_action or addon_manual_install; src-tauri/src/commands.rs#install_addon",
            ],
            [
                "addon_remove",
                "web.app.addons.remove",
                "web/app.js#addon_action or renderInstalled; src-tauri/src/commands.rs#remove_addon",
            ],
        ];

        for (const [phase, codeRef] of cases) {
            const response = await f.send({
                event: "catalog.error",
                subsystem: "addons",
                failure: "addon_failure",
                severity: "error",
                diagnostic_source: "ipc",
                error_type: "NativeCommandError",
                operation: "addons",
                component: "addon_manager",
                phase,
                code_ref: codeRef,
                message: "Erro técnico capturado pelo aplicativo.",
            });
            assert.equal(response.status, 201, phase);
        }

        const issues = f.createdIssues.map((issue) => issue.body);
        for (const [phase, codeRef, location] of cases) {
            const issue = issues.find(
                (body) =>
                    body.includes("**Etapa:** " + phase) &&
                    body.includes("**Referência de código:** " + codeRef),
            );
            assert.ok(issue, phase);
            assert.ok(
                issue.includes("**Localização sugerida:** " + location),
                codeRef,
            );
            assert.equal(issue.includes("addon-secret.invalid"), false);
        }
    } finally {
        f.restore();
    }
});
