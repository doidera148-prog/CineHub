import { readFile } from "node:fs/promises";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright";

const ROOT = resolve(fileURLToPath(new URL("../../", import.meta.url)));
const app = await readFile(resolve(ROOT, "web/app.js"), "utf8");
const catalogStart = app.indexOf("async function loadCatalogRows(");
const catalogEnd = app.indexOf("\nasync function homePage(", catalogStart);
const playerStart = app.indexOf("const playerErrorPanel =");
const playerEnd = app.indexOf("\nfunction closePlayer(", playerStart);
if (
    [catalogStart, catalogEnd, playerStart, playerEnd].some(
        (index) => index < 0,
    )
) {
    throw new Error(
        "Não foi possível localizar os fluxos de recuperação no app.js.",
    );
}

const browser = await chromium.launch();
const page = await browser.newPage();
const failures = [];
page.on("pageerror", (error) => failures.push(error.message));

await page.setContent(`<!doctype html><html><head><style>.hidden { display: none !important; }</style></head><body>
  <div id="player-error" class="hidden" role="alert">
    <p id="player-error-message"></p>
    <button id="player-error-retry" type="button">Tentar novamente</button>
    <button id="player-error-sources" type="button">Escolher outra fonte</button>
  </div>
</body></html>`);

await page.addScriptTag({
    content:
        `
  const MAX_INITIAL_CATALOG_REQUESTS = 4;
  const activeCatalogRequests = new Set();
  let requestNumber = 0;
  const newCatalogRequestId = () => 'request-' + (++requestNumber);
  window.CineHubLib = { interleaveByProvider: (jobs) => jobs.slice() };
  window.__catalogCalls = [];
  const call = async (command, args) => {
    window.__catalogCalls.push({ command, kind: args.kind });
    if (command === 'home_catalogs') {
      if (args.kind === 'movie') throw new Error('timeout simulado');
      return { rows: [{
        title: 'Catálogo de séries',
        addon: 'Addon de teste',
        transportUrl: 'https://addon.example/manifest.json',
        type: 'series',
        catalogId: 'series',
      }] };
    }
    if (command === 'catalog_page') return { metas: [{ id: 'series-1', name: 'Série', type: 'series' }] };
    throw new Error('Comando inesperado: ' + command);
  };
  window.runCatalogIsolationTest = async () => {
    const rows = [];
    const errors = [];
    let started = null;
    await loadCatalogRows(
      ['movie', 'series'],
      () => true,
      (row) => rows.push(row),
      (jobs, kinds) => { started = { jobs, kinds }; },
      (kind) => errors.push(kind),
    );
    return {
      rows: rows.map((row) => row._kind),
      errors,
      jobs: started?.jobs.map((row) => row._kind) || [],
      kinds: started?.kinds || [],
    };
  };
` + app.slice(catalogStart, catalogEnd),
});

const catalogResult = await page.evaluate(() =>
    window.runCatalogIsolationTest(),
);
if (catalogResult.errors.length !== 1 || catalogResult.errors[0] !== "movie") {
    failures.push(
        "A falha ao listar filmes não foi isolada: " +
            JSON.stringify(catalogResult),
    );
}
if (catalogResult.rows.length !== 1 || catalogResult.rows[0] !== "series") {
    failures.push(
        "O catálogo de séries não continuou após a falha de filmes: " +
            JSON.stringify(catalogResult),
    );
}
if (catalogResult.jobs.length !== 1 || catalogResult.kinds.length !== 2) {
    failures.push(
        "A lista de jobs/tipos carregados ficou inconsistente: " +
            JSON.stringify(catalogResult),
    );
}

await page.addScriptTag({
    content:
        `
  let nativeFailure = null;
  let current = {
    id: 'title-1',
    label: 'Título de teste',
    meta: { type: 'movie' },
    stream: { url: 'https://media.example/video.mp4' },
    subs: [],
  };
  const $ = (selector) => document.querySelector(selector);
  const toast = () => {};
  const describeError = (error) => String(error?.message || error);
  const describePlaybackError = () => 'Falha de rede simulada';
  const logEvent = () => {};
  const requestPlayerClose = () => { window.__closeSourceCalls = (window.__closeSourceCalls || 0) + 1; };
  window.__playCalls = [];
  async function play(stream, label, id, meta, subs) {
    window.__playCalls.push({ stream, label, id, meta, subs });
  }
  const handlers = {};
  const vjsPlayer = {
    on: (event, callback) => { handlers[event] = callback; },
    error: () => ({ code: 2, message: 'network' }),
  };
  window.__triggerPlayerError = () => handlers.error();
` + app.slice(playerStart, playerEnd),
});

await page.evaluate(() => window.__triggerPlayerError());
const visible = await page.locator("#player-error").isVisible();
const message = await page.locator("#player-error-message").textContent();
if (!visible || !message.includes("Falha de rede simulada")) {
    failures.push(
        "A falha do player não exibiu mensagem persistente e acessível.",
    );
}
await page.locator("#player-error-retry").click();
const retryCalls = await page.evaluate(() => window.__playCalls.length);
if (retryCalls !== 1)
    failures.push("A ação Tentar novamente não reutilizou a fonte atual.");
await page.evaluate(() => window.__triggerPlayerError());
await page.locator("#player-error-sources").click();
const sourceCalls = await page.evaluate(() => window.__closeSourceCalls || 0);
if (sourceCalls !== 1)
    failures.push("A ação Escolher outra fonte não retornou à tela de fontes.");

await browser.close();
if (failures.length) {
    console.error(failures.join("\n"));
    process.exitCode = 1;
} else {
    console.log("Recuperação de catálogos e player: todos os testes passaram.");
}
