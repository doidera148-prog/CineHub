import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { runInNewContext } from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, resolve } from 'node:path';

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '../../');
const telemetrySource = await readFile(resolve(ROOT, 'web/telemetry.js'), 'utf8');

async function reportWith(errorType) {
  let payload;
  const storage = new Map([['cinehubTelemetryConsent', 'true']]);
  const context = {
    window: {},
    navigator: { onLine: true, userAgent: 'Android' },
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
  await context.window.CineHubTelemetry.report('ERROR', {
    source: 'ipc',
    operation: 'torrent',
    component: 'native_torrent',
    phase: 'torrent_open',
    codeRef: 'web.app.torrent.open',
    errorType,
  });
  return payload;
}

test('preserva categoria segura para rejeições IPC em string', async () => {
  const payload = await reportWith('NativeCommandError');
  assert.equal(payload.error_type, 'NativeCommandError');
  assert.equal(payload.event, 'playback.error');
  assert.equal(payload.subsystem, 'torrent');
  assert.equal(payload.failure, 'torrent_session');
  assert.equal(payload.phase, 'torrent_open');
  assert.equal(payload.code_ref, 'web.app.torrent.open');
});

test('não transmite texto arbitrário de erro recebido do backend', async () => {
  const secret = 'torrent failed magnet:?xt=urn:btih:PRIVATE';
  const payload = await reportWith(secret);
  assert.equal(payload.error_type, 'unknown');
  assert.equal(JSON.stringify(payload).includes(secret), false);
});
