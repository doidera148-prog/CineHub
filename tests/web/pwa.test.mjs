import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const root = resolve(fileURLToPath(new URL('../../web/', import.meta.url)));
const mime = {
  '.css': 'text/css; charset=utf-8',
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.webmanifest': 'application/manifest+json; charset=utf-8',
  '.woff2': 'font/woff2',
};

const server = createServer(async (request, response) => {
  try {
    const pathname = decodeURIComponent(new URL(request.url, 'http://localhost').pathname);
    const relative = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
    const file = resolve(root, relative);
    assert.ok(file === root || file.startsWith(root + sep), 'path traversal blocked');
    const body = await readFile(file);
    response.writeHead(200, {
      'Content-Type': mime[extname(file)] || 'application/octet-stream',
      'Cache-Control': 'no-store',
    });
    response.end(body);
  } catch {
    response.writeHead(404);
    response.end('Not found');
  }
});

await new Promise((resolveListen) => server.listen(0, '127.0.0.1', resolveListen));
const base = \`http://127.0.0.1:\${server.address().port}\`;
const browser = await chromium.launch();
try {
  const page = await browser.newPage();
  await page.goto(base, { waitUntil: 'networkidle' });
  await page.locator('.pwa-compat').waitFor({ state: 'visible' });
  assert.match(await page.locator('#pwa-compat-title').textContent(), /versão web está em preparação/i);
  assert.equal(await page.locator('.pwa-compat').count(), 1);
  assert.equal(await page.evaluate(() => document.querySelector('link[rel="manifest"]')?.getAttribute('href')), './manifest.webmanifest');

  const manifest = await (await page.request.get(\`\${base}/manifest.webmanifest\`)).json();
  assert.equal(manifest.display, 'standalone');
  assert.equal(manifest.start_url, './');
  assert.ok(manifest.icons.some((icon) => icon.src === './icons/pwa-icon.svg'));

  await page.waitForFunction(() => navigator.serviceWorker?.getRegistration().then(Boolean), null, { timeout: 10000 });
  const registration = await page.evaluate(async () => {
    const value = await navigator.serviceWorker.getRegistration();
    return value ? { scope: value.scope, active: Boolean(value.active) } : null;
  });
  assert.ok(registration?.active, 'service worker becomes active');
  assert.ok(registration.scope.startsWith(base), 'service worker scope stays on the app origin');

  const sw = await (await page.request.get(\`\${base}/sw.js\`)).text();
  assert.match(sw, /request\.method !== 'GET'/);
  assert.match(sw, /url\.origin !== self\.location\.origin/);
  assert.doesNotMatch(sw, /Cache-Control|Authorization|localStorage/);
  console.log('PWA: browser fallback, manifest and static-only service worker passed.');
} finally {
  await browser.close();
  await new Promise((resolveClose, rejectClose) => server.close((error) => error ? rejectClose(error) : resolveClose()));
}
