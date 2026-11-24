import test from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, webcrypto } from "node:crypto";
import worker from "../src/index.js";

if (!globalThis.crypto) globalThis.crypto = webcrypto;

const { privateKey } = generateKeyPairSync("rsa", {
  modulusLength: 2048,
  privateKeyEncoding: { type: "pkcs8", format: "pem" },
  publicKeyEncoding: { type: "spki", format: "pem" },
});

function fixture() {
  const values = new Map();
  const kv = {
    async get(key) { return values.get(key) ?? null; },
    async put(key, value) { values.set(key, value); },
  };
  const env = {
    TELEMETRY_KV: kv,
    GITHUB_APP_ID: "12345",
    GITHUB_APP_PRIVATE_KEY: privateKey,
    GITHUB_INSTALLATION_ID: "67890",
    GITHUB_REPOSITORY: "doidera148-prog/CineHub",
    ALLOWED_ORIGINS: "tauri://localhost,https://tauri.localhost",
  };
  const requests = [];
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (url, options = {}) => {
    requests.push({ url: String(url), options });
    if (String(url).includes("/access_tokens")) {
      return new Response(JSON.stringify({ token: "test-installation-token" }), { status: 201 });
    }
    if (String(url).endsWith("/issues")) {
      const body = JSON.parse(options.body || "{}").body || "";
      return new Response(JSON.stringify({ number: 321, body }), { status: 201 });
    }
    if (String(url).endsWith("/issues/321") && options.method === "PATCH") {
      return new Response(JSON.stringify({ number: 321 }), { status: 200 });
    }
    throw new Error("unexpected upstream URL");
  };
  const send = (payload = {}) => worker.fetch(new Request("https://worker.test/v1/events", {
    method: "POST",
    headers: {
      origin: "tauri://localhost",
      "content-type": "application/json",
      "CF-Connecting-IP": "203.0.113.42",
    },
    body: JSON.stringify({
      event: "frontend.error",
      message: "Erro técnico capturado pelo aplicativo.",
      version: "0.3.0",
      platform: "android",
      ...payload,
    }),
  }), env);
  return { env, values, requests, send, restore: () => { globalThis.fetch = originalFetch; } };
}

test("preflight allows configured Tauri origins and rejects unknown origins", async () => {
  const f = fixture();
  try {
    const allowed = await worker.fetch(new Request("https://worker.test/v1/events", {
      method: "OPTIONS", headers: { origin: "tauri://localhost" },
    }), f.env);
    assert.equal(allowed.status, 204);
    assert.equal(allowed.headers.get("access-control-allow-origin"), "tauri://localhost");
    const denied = await worker.fetch(new Request("https://worker.test/v1/events", {
      method: "OPTIONS", headers: { origin: "https://attacker.example" },
    }), f.env);
    assert.equal(denied.status, 403);
    assert.equal(denied.headers.get("access-control-allow-origin"), null);
  } finally { f.restore(); }
});

test("deduplicates an event while tracking first, last and occurrence count", async () => {
  const f = fixture();
  try {
    const first = await f.send();
    assert.equal(first.status, 201);
    assert.deepEqual(await first.json(), { ok: true, deduplicated: false, issue: 321, occurrences: 1 });
    const second = await f.send();
    assert.equal(second.status, 200);
    assert.deepEqual(await second.json(), { ok: true, deduplicated: true, issue: 321, occurrences: 2 });
    assert.equal(f.requests.filter(x => x.url.endsWith("/issues")).length, 1);
    const updates = f.requests.filter(x => x.url.endsWith("/issues/321") && x.options.method === "PATCH");
    assert.equal(updates.length, 1);
    const updatedBody = JSON.parse(updates[0].options.body).body;
    assert.match(updatedBody, /Total recebido:\\*\\* 2/);
    const stored = [...f.values.entries()].find(([key]) => key.startsWith("dedupe:"));
    const occurrence = JSON.parse(stored[1]);
    assert.equal(occurrence.issue, 321);
    assert.equal(occurrence.count, 2);
    assert.ok(occurrence.firstSeen);
    assert.ok(occurrence.lastSeen);
    const rateKeys = [...f.values.keys()].filter(key => key.startsWith("rate:"));
    assert.equal(rateKeys.length, 1);
    assert.equal(rateKeys[0].includes("203.0.113.42"), false);
  } finally { f.restore(); }
});

test("rate limits the eleventh request and returns Retry-After", async () => {
  const f = fixture();
  try {
    for (let i = 0; i < 10; i++) {
      const response = await f.send({ version: `0.3.${i}` });
      assert.ok(response.status === 201 || response.status === 200);
    }
    const limited = await f.send({ version: "0.3.11" });
    assert.equal(limited.status, 429);
    assert.ok(Number(limited.headers.get("retry-after")) >= 1);
    assert.deepEqual(await limited.json(), { error: "rate_limited" });
  } finally { f.restore(); }
});

test("rejects oversized and invalid event payloads before upstream calls", async () => {
  const f = fixture();
  try {
    const oversized = await f.send({ message: "x".repeat(9000) });
    assert.equal(oversized.status, 413);
    const invalid = await f.send({ event: "arbitrary.event" });
    assert.equal(invalid.status, 400);
    assert.equal(f.requests.length, 0);
  } finally { f.restore(); }
});
