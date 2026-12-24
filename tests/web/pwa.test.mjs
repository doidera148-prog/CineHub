import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, resolve, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium, webkit } from "playwright";

const root = resolve(fileURLToPath(new URL("../../web/", import.meta.url)));
const prefix = "/CineHub";
const mime = {
    ".css": "text/css; charset=utf-8",
    ".html": "text/html; charset=utf-8",
    ".js": "text/javascript; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".webmanifest": "application/manifest+json; charset=utf-8",
    ".woff2": "font/woff2",
};

const server = createServer(async (request, response) => {
    try {
        const pathname = decodeURIComponent(
            new URL(request.url, "http://localhost").pathname,
        );
        assert.ok(
            pathname === prefix || pathname.startsWith(prefix + "/"),
            "request stays under Pages repository subpath",
        );
        const relativePath = pathname.slice(prefix.length).replace(/^\/+/, "");
        const relative = relativePath || "index.html";
        const file = resolve(root, relative);
        assert.ok(
            file === root || file.startsWith(root + sep),
            "path traversal blocked",
        );
        const body = await readFile(file);
        response.writeHead(200, {
            "Content-Type": mime[extname(file)] || "application/octet-stream",
            "Cache-Control": "no-store",
        });
        response.end(body);
    } catch {
        response.writeHead(404);
        response.end("Not found");
    }
});

await new Promise((resolveListen) =>
    server.listen(0, "127.0.0.1", resolveListen),
);
const base = `http://127.0.0.1:${server.address().port}${prefix}/`;
const browserType = process.env.PWA_BROWSER === "webkit" ? webkit : chromium;
const browser = await browserType.launch();
try {
    const context = await browser.newContext(
        process.env.PWA_BROWSER === "webkit"
            ? {
                  viewport: { width: 390, height: 844 },
                  deviceScaleFactor: 3,
                  isMobile: true,
                  hasTouch: true,
              }
            : {},
    );
    const page = await context.newPage();
    const failedLocalRequests = [];
    page.on("requestfailed", (request) => {
        if (request.url().startsWith(base))
            failedLocalRequests.push(request.url());
    });
    await page.goto(base, { waitUntil: "networkidle" });
    // A primeira abertura solicita consentimento; o teste recusa explicitamente
    // para não deixar o diálogo modal interceptar os cliques do fluxo PWA.
    const consentTitle = page.locator("#telemetry-consent-title");
    if (await consentTitle.count()) {
        await consentTitle.waitFor({ state: "visible" });
        await page.locator("#telemetry-consent-no").click();
        await consentTitle.waitFor({ state: "detached" });
    }
    await page.locator(".pwa-app").waitFor({ state: "visible" });
    if (process.env.PWA_BROWSER === "webkit") {
        assert.ok(
            await page.evaluate(
                () => document.documentElement.scrollWidth <= window.innerWidth,
            ),
            "iPhone-sized WebKit viewport has no horizontal overflow",
        );
        assert.equal(
            await page
                .locator(".sidebar")
                .evaluate((element) => getComputedStyle(element).display),
            "none",
            "native navigation is hidden in the PWA preview",
        );
    }
    assert.match(
        await page.locator(".pwa-header h1").textContent(),
        /sua lista/i,
    );
    await page.locator("#pwa-title").fill("Interestelar");
    await page.locator("#pwa-type").selectOption("Filme");
    await page.locator('#pwa-add-form button[type="submit"]').click();
    await page.locator(".pwa-item").waitFor({ state: "visible" });
    assert.match(await page.locator(".pwa-item").innerText(), /Interestelar/);
    await page.locator('[data-pwa-action="toggle"]').click();
    assert.match(await page.locator(".pwa-item").innerText(), /Já assisti/);
    await page.reload({ waitUntil: "networkidle" });
    await page.locator(".pwa-item").waitFor({ state: "visible" });
    assert.match(
        await page.locator(".pwa-item").innerText(),
        /Interestelar/,
        "local list persists after reload",
    );
    await page.locator('[data-pwa-filter="watched"]').click();
    assert.equal(await page.locator(".pwa-item").count(), 1);
    await page.locator('[data-pwa-filter="want"]').click();
    assert.equal(await page.locator(".pwa-item").count(), 0);
    await page.locator('[data-pwa-filter="all"]').click();
    await page.locator("#pwa-search").fill("não existe");
    assert.match(
        await page.locator("#pwa-list").innerText(),
        /nenhum conteúdo/i,
    );
    await page.locator("#pwa-search").fill("interestelar");
    assert.equal(await page.locator(".pwa-item").count(), 1);
    await page.locator('[href="#/install"]').click();
    await page
        .locator("#view")
        .getByRole("heading", { name: "Adicionar o CineHub à Tela de Início" })
        .waitFor({ state: "visible" });
    assert.match(
        await page.locator("#view").innerText(),
        /Adicionar o CineHub à Tela de Início/,
    );
    await page.locator('[href="#/about"]').click();
    await page
        .locator("#view")
        .getByRole("heading", { name: "O que funciona" })
        .waitFor({ state: "visible" });
    assert.match(
        await page.locator("#view").innerText(),
        /O que ainda não funciona/,
    );
    await page
        .locator("#view")
        .getByRole("link", { name: "Minha lista", exact: true })
        .click();
    await page.locator("#pwa-add-form").waitFor({ state: "visible" });
    assert.equal(await page.locator(".pwa-item").count(), 1);
    assert.equal(
        await page.evaluate(() =>
            document
                .querySelector('link[rel="manifest"]')
                ?.getAttribute("href"),
        ),
        "./manifest.webmanifest",
    );

    const manifest = await (
        await page.request.get(base + "manifest.webmanifest")
    ).json();
    assert.equal(manifest.display, "standalone");
    assert.equal(manifest.start_url, "./");
    assert.equal(manifest.scope, "./");
    assert.ok(
        manifest.icons.some((icon) => icon.src === "./icons/Cinehub.svg"),
    );

    const localAssets = await page.evaluate(() =>
        [
            ...Array.from(document.querySelectorAll("script[src]"), (node) =>
                node.getAttribute("src"),
            ),
            ...Array.from(
                document.querySelectorAll('link[rel="stylesheet"]'),
                (node) => node.getAttribute("href"),
            ),
            document.querySelector('link[rel="icon"]')?.getAttribute("href"),
        ].filter(Boolean),
    );
    for (const asset of localAssets) {
        const response = await page.request.get(new URL(asset, base).href);
        assert.equal(
            response.status(),
            200,
            "local asset resolves below Pages subpath: " + asset,
        );
    }
    assert.deepEqual(failedLocalRequests, [], "no local assets fail to load");

    await page.waitForFunction(
        () => navigator.serviceWorker?.getRegistration().then(Boolean),
        null,
        { timeout: 10000 },
    );
    const registration = await page.evaluate(async () => {
        const value = await navigator.serviceWorker.getRegistration();
        return value
            ? { scope: value.scope, active: Boolean(value.active) }
            : null;
    });
    assert.ok(registration?.active, "service worker becomes active");
    assert.ok(
        registration.scope.startsWith(base),
        "service worker scope stays below the Pages subpath",
    );

    const sw = await (await page.request.get(base + "sw.js")).text();
    assert.match(sw, /request\.method\s*!==\s*(['"])GET\1/);
    assert.match(sw, /url\.origin !== self\.location\.origin/);
    assert.match(
        sw,
        /SHELL_ASSET_URLS\.has\(url\.href\)/,
        "only explicitly listed static assets may enter the cache",
    );
    assert.match(
        sw,
        /CACHE_PREFIX}v4/,
        "new cache version includes local PWA features",
    );
    assert.match(sw, /pwa-local\.js/, "local PWA module is explicitly cached");
    assert.doesNotMatch(sw, /Cache-Control|Authorization|localStorage/);
    console.log(
        "PWA: GitHub Pages subpath, local assets, fallback, manifest and static-only service worker passed.",
    );
} finally {
    await browser.close();
    await new Promise((resolveClose, rejectClose) =>
        server.close((error) => (error ? rejectClose(error) : resolveClose())),
    );
}
