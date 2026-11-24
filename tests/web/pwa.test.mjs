import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, resolve, sep } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const root = resolve(fileURLToPath(new URL('../../web/', import.meta.url)));
const prefix = '/CineHub';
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
    assert.ok(pathname === prefix || pathname.startsWith(prefix + '/'), 'request stays under Pages repository subpath');
    const relativePath = pathname.slice(prefix.length).replace(/^\/+/, '');
    const relative = relativePath || 'index.html';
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
const base = `http://127.0.0.1:${server.address().port}${prefix}/`;
const browser = await chromium.launch();
try {
  const page = await browser.newPage();
  const failedLocalRequests = [];
  page.on('requestfailed', (request) => {
    if (request.url().startsWith(base)) failedLocalRequests.push(request.url());
  });
  await page.goto(base, { waitUntil: 'networkidle' });
  await page.locator('.pwa-compat').waitFor({ state: 'visible' });
  assert.match(await page.locator('#pwa-compat-title').textContent(), /versão web está em preparação/i);
  assert.equal(await page.locator('.pwa-compat').count(), 1);
  assert.equal(await page.evaluate(() => document.querySelector('link[rel="manifest"]')?.getAttribute('href')), './manifest.webmanifest');

  const manifest = await (await page.request.get(base + 'manifest.webmanifest')).json();
  assert.equal(manifest.display, 'standalone');
  assert.equal(manifest.start_url, './');
  assert.equal(manifest.scope, './');
  assert.ok(manifest.icons.some((icon) => icon.src === './icons/pwa-icon.svg'));

  const localAssets = await page.evaluate(() => [
    ...Array.from(document.querySelectorAll('script[src]'), (node) => node.getAttribute('src')),
    ...Array.from(document.querySelectorAll('link[rel="stylesheet"]'), (node) => node.getAttribute('href')),
    document.querySelector('link[rel="icon"]')?.getAttribute('href'),
  ].filter(Boolean));
  for (const asset of localAssets) {
    const response = await page.request.get(new URL(asset, base).href);
    assert.equal(response.status(), 200, 'local asset resolves below Pages subpath: ' + asset);
  }
  assert.deepEqual(failedLocalRequests, [], 'no local assets fail to load');

  await page.waitForFunction(() => navigator.serviceWorker?.getRegistration().then(Boolean), null, { timeout: 10000 });
  const registration = await page.evaluate(async () => {
    const value = await navigator.serviceWorker.getRegistration();
    return value ? { scope: value.scope, active: Boolean(value.active) } : null;
  });
  assert.ok(registration?.active, 'service worker becomes active');
  assert.ok(registration.scope.startsWith(base), 'service worker scope stays below the Pages subpath');

  const sw = await (await page.request.get(base + 'sw.js')).text();
  assert.match(sw, /request\.method !== 'GET'/);
  assert.match(sw, /url\.origin !== self\.location\.origin/);
  assert.match(sw, /SHELL_ASSET_URLS\.has\(url\.href\)/, 'only explicitly listed static assets may enter the cache');
  assert.match(sw, /CACHE_PREFIX}v2/, 'new cache version evicts entries from the previous policy');
  assert.doesNotMatch(sw, /Cache-Control|Authorization|localStorage/);
  console.log('PWA: GitHub Pages subpath, local assets, fallback, manifest and static-only service worker passed.');
} finally {
  await browser.close();
  await new Promise((resolveClose, rejectClose) => server.close((error) => error ? rejectClose(error) : resolveClose()));
}
