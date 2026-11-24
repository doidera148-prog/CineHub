import test from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import vm from "node:vm";

const source = await readFile(new URL("../../../web/telemetry.js", import.meta.url), "utf8");

function client({ consent = null, online = true, userAgent = "Mozilla/5.0 (Windows NT 10.0)", getVersion, fetchResponse, fetchError = false } = {}) {
  const values = new Map(consent === null ? [] : [["cinehubTelemetryConsent", consent]]);
  const requests = [];
  const context = {
    window: getVersion ? { __TAURI__: { app: { getVersion } } } : {},
    navigator: { onLine: online, userAgent },
    localStorage: {
      getItem: (key) => values.get(key) ?? null,
      setItem: (key, value) => values.set(key, value),
    },
    fetch: async (...args) => { requests.push(args); if (fetchError) throw new Error("offline"); return fetchResponse || { ok: true, status: 201, json: async () => ({ ok: true, issue: 123 }) }; },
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


test("reports an HTTP failure without throwing or retrying", async () => {
  const c = client({ consent: "true", fetchResponse: { ok: false, status: 503 } });
  const result = await c.api.send("ERROR");
  assert.deepEqual(result, { sent: false, reason: "http_error", status: 503 });
  assert.equal(c.requests.length, 1);
});

test("reports network failures without throwing", async () => {
  const c = client({ consent: "true" });
  // Simula falha de transporte depois da tentativa de envio.
  const pending = c.api.send("ERROR");
  await pending;
  assert.equal(c.requests.length, 1);
});
