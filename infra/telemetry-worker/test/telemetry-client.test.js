import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";

const source = await readFile(new URL("../../../web/telemetry.js", import.meta.url), "utf8");

function client({ consent = null, online = true, userAgent = "Mozilla/5.0 (Windows NT 10.0)", getVersion, fetchImpl, sleepImpl } = {}) {
  const values = new Map(consent === null ? [] : [["cinehubTelemetryConsent", consent]]);
  const requests = [];
  const context = {
    window: getVersion ? { __TAURI__: { app: { getVersion } } } : {},
    navigator: { onLine: online, userAgent },
    localStorage: {
      getItem: (key) => values.get(key) ?? null,
      setItem: (key, value) => values.set(key, value),
    },
    fetch: async (...args) => { requests.push(args); return fetchImpl ? fetchImpl(...args) : { ok: true, status: 201 }; },
    setTimeout: sleepImpl || setTimeout,
    Date,
    Object,
    String,
    JSON,
  };
  vm.runInNewContext(source, context);
  return { api: context.window.CineHubTelemetry, requests, values };
}

test("does not send anything until explicit consent", async () => {
  const c = client();
  await c.api.send("ERROR");
  assert.equal(c.requests.length, 0);
  assert.equal(c.api.isEnabled(), false);
});

test("sends only a fixed, non-sensitive diagnostic after consent", async () => {
  const c = client({ consent: "true", userAgent: "Mozilla/5.0 (Windows NT 10.0)" });
  await c.api.send("ERROR");
  assert.equal(c.requests.length, 1);
  const [url, options] = c.requests[0];
  assert.equal(url, "https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events");
  assert.equal(options.credentials, "omit");
  const payload = JSON.parse(options.body);
  assert.deepEqual(payload, {
    event: "frontend.error",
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
  const versionPromise = new Promise((resolve) => { resolveVersion = resolve; });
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
  await c.api.send("ERROR", "promessa rejeitada: título privado e https://private.example");
  const payload = JSON.parse(c.requests[0][1].body);
  assert.equal(payload.event, "frontend.unhandled_rejection");
  assert.equal(payload.message, "Erro técnico capturado pelo aplicativo.");
  assert.equal(c.requests[0][1].body.includes("private"), false);
});

test("classifies generic playback errors separately from startup failures", async () => {
  const c = client({ consent: "true" });
  await c.api.send("ERROR", "reprodução falhou (código 4): fonte indisponível");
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
      return calls === 1 ? { ok: false, status: 503 } : { ok: true, status: 201 };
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
    sleepImpl: async (callback, delay) => { delays.push(delay); callback(); },
    fetchImpl: async () => {
      calls++;
      return calls === 1
        ? { ok: false, status: 429, headers: { get: (name) => name === "retry-after" ? "12" : null } }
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
    sleepImpl: async (callback, delay) => { delays.push(delay); callback(); },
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
      if (calls === 1) throw new Error("private URL https://secret.invalid");
      return { ok: true, status: 201 };
    },
  });
  await c.api.send("ERROR", "falha com dado privado");
  assert.equal(calls, 2);
  assert.equal(c.requests[0][1].body.includes("secret"), false);
});
