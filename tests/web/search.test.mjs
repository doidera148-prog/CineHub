// Testes de regressão da pesquisa da interface (Chromium + backend Tauri simulado).
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, join, normalize, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright";

const WEB = resolve(fileURLToPath(new URL("../../web/", import.meta.url)));
const TYPES = {
    ".html": "text/html",
    ".js": "text/javascript",
    ".css": "text/css",
    ".png": "image/png",
    ".woff2": "font/woff2",
};
const server = createServer(async (req, res) => {
    let pathname;
    try {
        pathname = decodeURIComponent(
            new URL(req.url, "http://localhost").pathname,
        );
    } catch {
        res.writeHead(400).end();
        return;
    }
    const path = normalize(pathname);
    const file = resolve(join(WEB, path === "/" ? "index.html" : path));
    if (file !== WEB && !file.startsWith(WEB + "/")) {
        res.writeHead(403).end();
        return;
    }
    try {
        const body = await readFile(file);
        res.writeHead(200, {
            "Content-Type": TYPES[extname(file)] || "application/octet-stream",
        });
        res.end(body);
    } catch {
        res.writeHead(404).end();
    }
});
await new Promise((resolveListen) =>
    server.listen(0, "127.0.0.1", resolveListen),
);
const base = `http://127.0.0.1:${server.address().port}`;
const fixture = `
// Os testes de pesquisa não avaliam consentimento; simulam recusa antes do app iniciar.
try { localStorage.setItem('cinehubTelemetryConsent', 'false'); } catch {}
window.__searchCalls = [];
window.__metaCalls = [];
window.__animeHomeRowsEnabled = window.location.search === '?animeHomeFixture=1';
window.__androidUpdateCalls = [];
window.__composeSnapshots = [];
try { localStorage.setItem('androidUpdateLastCheckAt:stable', String(Date.now())); } catch {}
window.__androidInstallArgs = [];
window.__androidInstallPermission = false;
window.__androidInstallFailure = null;
window.__addonInstallUrls = [];
window.__TAURI__ = { core: { invoke: async (cmd, args) => {
  if (cmd === 'plugin:exoplayer|open_compose_session') {
    return { sessionId: 'search_test_session_012345' };
  }
  if (cmd === 'plugin:exoplayer|update_compose_session') {
    window.__composeSnapshots.push({
      screen: args.screen,
      payload: JSON.parse(args.payload || '{}')
    });
    return { updated: true };
  }
  if (cmd === 'plugin:android-updater|getSignatureDiagnostics') {
    return { diagnostic: 'SHA-256: 00:11:22:33:44:55' };
  }
  if (cmd === 'plugin:android-updater|checkUpdate') {
    window.__androidUpdateCalls.push('check');
    return {
      updateAvailable: true,
      currentVersionCode: 2000770,
      latestVersionCode: 2000780,
      tagName: 'build-780',
      assetName: 'app-arm64-release.apk',
      apkSize: 1048576,
      releaseNotes: 'Correções e melhorias de estabilidade.\\nA confirmação do Android continua obrigatória.',
      canRequestInstall: window.__androidInstallPermission
    };
  }
  if (cmd === 'plugin:android-updater|requestInstallPermission') {
    window.__androidUpdateCalls.push('permission');
    window.__androidInstallPermission = true;
    return { opened: true };
  }
  if (cmd === 'plugin:android-updater|downloadAndInstall') {
    window.__androidUpdateCalls.push('install');
    window.__androidInstallArgs.push(args);
    if (window.__androidInstallFailure) throw window.__androidInstallFailure;
    return window.__androidInstallPermission
      ? { started: true, tagName: 'build-780' }
      : { permissionRequired: true };
  }
  if (cmd === 'search') {
    window.__searchCalls.push({ ...args, at: Date.now() });
    const delay = args.q === 'lento' ? 700 : 25;
    await new Promise(resolve => setTimeout(resolve, delay));
    if (args.q === 'erro') throw new Error('falha simulada');
    const label = args.kind === 'anime' ? 'Anime' : 'Resultado';
    if (args.q === 'serie-progress') {
      return { rows: [{
        title: 'Séries', addon: 'Addon de teste', metas: [{
          id: 'series-fallback-1', type: 'series', name: 'Série com episódio retomável', poster: ''
        }]
      }] };
    }
    if (args.q === 'anime-catalog') {
      return { rows: [{
        title: 'AniList · Em alta', addon: 'Anime Catalogs', addonId: 'anilist', type: 'anime', metas: [{
          id: 'search-anime-catalog', type: 'series', name: 'Anime encontrado via catálogo',
          poster: '', releaseInfo: '2026'
        }]
      }] };
    }
    return { rows: args.q === 'vazio' ? [] : [{
      title: 'Pesquisa', addon: 'Addon de teste', metas: [{
        id: 'search-' + args.q, type: args.kind === 'anime' ? 'series' : args.kind || 'movie',
        name: label + ' ' + args.q, poster: '', releaseInfo: '2026'
      }]
    }] };
  }
  if (cmd === 'home_catalogs') {
    if (args.kind === 'anime') {
      window.__animeHomeStarted = true;
      await new Promise(resolve => setTimeout(resolve, 300));
    }
    const isAnimeHomeFixture = window.__animeHomeRowsEnabled
      && args.kind === 'anime' && window.location.hash === '#/';
    return { rows: args.kind === 'anime' ? [{
      title: 'Catálogo anime de teste', addon: 'Addon de teste', addonId: 'anilist',
      transportUrl: 'https://test.invalid/manifest.json', type: 'series',
      catalogId: isAnimeHomeFixture ? 'home-anime-test' : 'anime-test'
    }] : [] };
  }
  if (cmd === 'catalog_page') {
    if (args.kind === 'series' && args.catalogId === 'anime-test') {
      await new Promise(resolve => setTimeout(resolve, 300));
      window.__animeHomeFinished = true;
    }
    if (args.kind === 'series' && args.catalogId === 'home-anime-test') {
      return { metas: [{
        id: 'home-anime-1', type: 'series', name: 'Anime da inicial',
        poster: '', background: 'https://img.example/anime-background.jpg'
      }] };
    }
    return { metas: [] };
  }
  if (cmd === 'home') {
    return {
      rows: window.__animeHomeRowsEnabled && args.kind === 'anime' && window.location.hash === '#/'
        ? [{
          title: 'Animes da página inicial',
          addon: 'Addon de anime',
          metas: [{
            id: 'home-anime-1', type: 'series', name: 'Anime da inicial',
            poster: '', background: 'https://img.example/anime-background.jpg'
          }]
        }]
        : []
    };
  }
  if (cmd === 'meta') {
    window.__metaCalls.push({ kind: args.kind, id: args.id });
    return { meta: { id: args.id, type: args.kind, name: 'Anime encontrado na rota', poster: '', videos: [] } };
  }
  if (cmd === 'streams') return { streams: [] };
  if (cmd === 'check_addon_manifest') {
    return { ok: true, name: 'Anime Catalogs', version: '1.0.3', versionMatches: true };
  }
  if (cmd === 'install_addon') {
    window.__addonInstallUrls.push(args.url);
    return { ok: true, name: "Animes\u0027 season" };
  }
  if (cmd === 'list_addons') return window.__addonInstallUrls.map((url) => ({
    transportUrl: url,
    manifest: {
      id: 'animes-season-addon', version: '1.20.1', name: "Animes\u0027 season",
      types: ['movie', 'series'], resources: ['catalog'], catalogs: []
    }
  }));
  return {};
} } };
`;
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));
page.on("console", (message) => {
    if (message.type() === "error") errors.push(message.text());
});
await page.addInitScript(fixture);
const seedPersonalLibrary = () =>
    page.evaluate(() => {
        localStorage.setItem(
            "favs",
            JSON.stringify([
                {
                    id: "anime-saved-1",
                    type: "series",
                    catalogKind: "anime",
                    catalogProvider: "anilist",
                    name: "Anime salvo",
                    poster: "",
                    releaseInfo: "2025",
                },
                {
                    id: "anime-movie-saved-1",
                    type: "movie",
                    catalogKind: "anime",
                    catalogProvider: "anilist",
                    name: "Anime filme salvo",
                    poster: "",
                    releaseInfo: "2025",
                },
                {
                    id: "movie-saved-1",
                    type: "movie",
                    name: "Filme que não deve aparecer",
                    poster: "",
                    releaseInfo: "2025",
                },
                {
                    id: "legacy-movie-saved-1",
                    type: "movie",
                    catalogKind: "anime",
                    name: "Filme legado sem origem confiável",
                    poster: "",
                    releaseInfo: "2025",
                },
                {
                    id: "series-saved-1",
                    type: "series",
                    name: "Série que não deve aparecer",
                    poster: "",
                    releaseInfo: "2025",
                },
            ]),
        );
        localStorage.setItem(
            "progress",
            JSON.stringify({
                "anime-episode-old": {
                    seriesId: "anime-resume-1",
                    type: "series",
                    catalogKind: "anime",
                    catalogProvider: "anilist",
                    name: "Anime episódio antigo",
                    poster: "",
                    label: "Episódio 2",
                    t: 120,
                    duration: 1440,
                    updated: 10,
                },
                "anime-episode-1": {
                    seriesId: "anime-resume-1",
                    type: "series",
                    catalogKind: "anime",
                    catalogProvider: "anilist",
                    name: "Anime para continuar",
                    poster: "",
                    label: "Episódio 4",
                    t: 240,
                    duration: 1440,
                    updated: 20,
                },
                "anime-episode-watched-1": {
                    seriesId: "anime-resume-1",
                    type: "series",
                    catalogKind: "anime",
                    name: "Anime episódio assistido",
                    poster: "",
                    label: "Episódio 5",
                    t: 1440,
                    duration: 1440,
                    updated: 30,
                    watched: true,
                },
                "anime-movie-progress": {
                    seriesId: "anime-movie-progress",
                    type: "movie",
                    catalogKind: "anime",
                    catalogProvider: "anilist",
                    name: "Anime filme em andamento",
                    poster: "",
                    label: "",
                    t: 240,
                    duration: 1440,
                    updated: 25,
                },
                "legacy-movie-progress": {
                    seriesId: "legacy-movie-progress",
                    type: "movie",
                    catalogKind: "anime",
                    name: "Filme legado em andamento",
                    poster: "",
                    label: "",
                    t: 240,
                    duration: 1440,
                    updated: 35,
                },
                "movie-progress-1": {
                    seriesId: "movie-progress-1",
                    type: "movie",
                    name: "Filme em andamento",
                    poster: "",
                    label: "",
                    t: 240,
                    duration: 1440,
                    updated: 30,
                },
                "anime-watched-1": {
                    seriesId: "anime-watched-1",
                    type: "series",
                    catalogKind: "anime",
                    catalogProvider: "anilist",
                    name: "Anime já concluído",
                    poster: "",
                    label: "Episódio final",
                    t: 1400,
                    duration: 1440,
                    updated: 40,
                    watched: true,
                },
                "series-progress-1": {
                    seriesId: "series-progress-1",
                    type: "series",
                    name: "Série em andamento",
                    poster: "",
                    label: "",
                    t: 240,
                    duration: 1440,
                    updated: 50,
                },
                "series-fallback-resumable": {
                    seriesId: "series-fallback-1",
                    type: "series",
                    name: "Série com episódio retomável",
                    poster: "",
                    label: "Episódio 3",
                    t: 480,
                    duration: 1440,
                    updated: 15,
                },
                "series-fallback-watched": {
                    seriesId: "series-fallback-1",
                    type: "series",
                    name: "Série com episódio assistido",
                    poster: "",
                    label: "Episódio 4",
                    t: 1440,
                    duration: 1440,
                    updated: 45,
                    watched: true,
                },
            }),
        );
    });
const calls = () => page.evaluate(() => window.__searchCalls);
const submit = async (inputSelector, buttonSelector) => {
    if (buttonSelector) await page.locator(buttonSelector).click();
    else await page.locator(inputSelector).press("Enter");
};
const waitForQuery = (q, kind) =>
    page.waitForFunction(
        ({ q, kind }) =>
            window.__searchCalls.some(
                (call) => call.q === q && (call.kind || null) === kind,
            ),
        { q, kind },
        { timeout: 3000 },
    );
const openComposeSettings = async (targetPage, initScript = fixture) => {
    await targetPage.addInitScript(initScript);
    await targetPage.goto(`${base}/#/`);
    await targetPage.waitForFunction(
        () => window.CineHubNative?.sessionId === "search_test_session_012345",
        null,
        { timeout: 15_000 },
    );
    const accepted = await targetPage.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "search_test_session_012345",
            sequence: 1,
            type: "navigate",
            payload: { route: "settings" },
        }),
    );
    assert.equal(
        accepted,
        true,
        "a ponte deve aceitar a navegação nativa para Configurações",
    );
    await targetPage.waitForFunction(
        () =>
            window.__composeSnapshots.some(
                (snapshot) => snapshot.screen === "settings",
            ),
        null,
        { timeout: 8_000 },
    );
};
const emitComposeUpdaterAction = async (targetPage, sequence, action) => {
    const previousCount = await targetPage.evaluate(
        () => window.__composeSnapshots.length,
    );
    const accepted = await targetPage.evaluate(
        ({ sequence, action }) =>
            window.CineHubNative.onEvent({
                sessionId: "search_test_session_012345",
                sequence,
                type: "updater_action",
                payload: { action, value: "none" },
            }),
        { sequence, action },
    );
    assert.equal(
        accepted,
        true,
        `a ponte deve aceitar a ação nativa ${action}`,
    );
    await targetPage.waitForFunction(
        (count) => {
            const updates = window.__composeSnapshots
                .slice(count)
                .filter((snapshot) => snapshot.screen === "settings");
            return (
                updates.length > 0 &&
                updates.at(-1)?.payload?.updateBusy !== true
            );
        },
        previousCount,
        { timeout: 8_000 },
    );
    return targetPage.evaluate(
        () =>
            window.__composeSnapshots
                .filter((snapshot) => snapshot.screen === "settings")
                .at(-1)?.payload || {},
    );
};
try {
    // Pesquisa pela rota: valor inicial, remoção de espaços e resultado.
    await page.goto(`${base}/#/search?q=inicial`);
    await waitForQuery("inicial", null);
    assert.equal(await page.locator("#sq").getAttribute("maxlength"), "200");
    assert.equal(await page.locator("#sf").getAttribute("role"), "search");
    assert.equal(
        await page.locator("#sq").getAttribute("aria-label"),
        "Pesquisar título",
    );
    assert.equal(
        await page.locator("#search-status").getAttribute("role"),
        "status",
    );
    assert.equal(
        await page.locator("#search-status").getAttribute("aria-live"),
        "polite",
    );
    await page.locator("#sq").fill("  matrix  ");
    await page.waitForTimeout(1500);
    assert.equal(
        (await calls()).length,
        1,
        "digitar não deve iniciar a pesquisa automaticamente",
    );
    await submit("#sq", '#sf button[type="submit"]');
    await waitForQuery("matrix", null);
    await page.waitForFunction(
        () =>
            document.querySelector("#search-status")?.textContent ===
            "1 resultado",
    );
    assert.equal(
        (await calls()).at(-1).q,
        "matrix",
        "a busca deve remover espaços nas extremidades",
    );
    assert.match(await page.locator("#rows").innerText(), /Resultado matrix/);

    // Nenhuma pausa entre letras dispara busca; o clique no botão confirma a consulta.
    const beforePartialInput = (await calls()).length;
    await page.locator("#sq").fill("a");
    await page.waitForTimeout(1800);
    assert.equal(
        (await calls()).length,
        beforePartialInput,
        "uma letra isolada não deve iniciar a pesquisa automaticamente",
    );
    await page.locator("#sq").fill("avatar");
    await page.waitForTimeout(1200);
    assert.equal(
        (await calls()).length,
        beforePartialInput,
        "a pesquisa deve aguardar confirmação explícita mesmo após uma pausa longa",
    );
    await submit("#sq", '#sf button[type="submit"]');
    await waitForQuery("avatar", null);

    // Enter também confirma a pesquisa e uma única ação gera uma consulta.
    const beforeEnter = (await calls()).length;
    await page.locator("#sq").fill("segundo");
    await page.waitForTimeout(1200);
    assert.equal((await calls()).length, beforeEnter);
    await submit("#sq");
    await waitForQuery("segundo", null);
    assert.equal(
        (await calls()).filter((call) => call.q === "segundo").length,
        1,
        "Enter deve disparar somente uma consulta",
    );

    // Apagar o campo limpa resultados/estado imediatamente e invalida resposta pendente.
    await page.locator("#sq").fill("lento");
    await submit("#sq");
    await waitForQuery("lento", null);
    await page.locator("#sq").fill("");
    await submit("#sq");
    await page.waitForFunction(
        () => !document.querySelector("#rows")?.hasAttribute("aria-busy"),
    );
    assert.match(await page.locator("#rows").innerText(), /Digite um título/);
    await page.waitForTimeout(800);
    assert.doesNotMatch(
        await page.locator("#rows").innerText(),
        /Resultado lento/,
        "resposta antiga não pode reaparecer após limpar",
    );

    // Uma resposta lenta não pode sobrescrever uma busca mais recente.
    await page.locator("#sq").fill("lento");
    await waitForQuery("lento", null);
    await page.locator("#sq").fill("rapido");
    await submit("#sq");
    await waitForQuery("rapido", null);
    await page.waitForFunction(() =>
        document
            .querySelector("#rows")
            ?.textContent.includes("Resultado rapido"),
    );
    await page.waitForTimeout(800);
    assert.match(await page.locator("#rows").innerText(), /Resultado rapido/);
    assert.doesNotMatch(
        await page.locator("#rows").innerText(),
        /Resultado lento/,
    );

    // Estados vazio e erro não deixam o indicador de carregamento preso.
    await page.locator("#sq").fill("vazio");
    await submit("#sq");
    await waitForQuery("vazio", null);
    await page.waitForFunction(
        () =>
            document.querySelector("#search-status")?.textContent ===
            "Nenhum resultado",
    );
    assert.doesNotMatch(
        (await page.locator("#rows").getAttribute("aria-busy")) || "",
        /true/,
    );
    await page.locator("#sq").fill("erro");
    await submit("#sq");
    await waitForQuery("erro", null);
    await page.waitForFunction(
        () =>
            document.querySelector("#search-status")?.textContent ===
            "Erro na pesquisa",
    );
    assert.match(await page.locator("#rows").innerText(), /falha simulada/);

    // Escape limpa a consulta atual.
    await page.locator("#sq").fill("limpar");
    await submit("#sq");
    await waitForQuery("limpar", null);
    await page.locator("#sq").press("Escape");
    await page.waitForFunction(
        () =>
            document.querySelector("#sq")?.value === "" &&
            document.querySelector("#search-status")?.textContent === "",
    );
    assert.match(await page.locator("#rows").innerText(), /Digite um título/);

    // Composição IME: não pesquisar no meio da composição; pesquisar ao final.
    const beforeIme = (await calls()).length;
    await page.locator("#sq").evaluate((input) => {
        input.dispatchEvent(
            new CompositionEvent("compositionstart", { bubbles: true }),
        );
        input.value = "nihongo";
        input.dispatchEvent(
            new InputEvent("input", {
                bubbles: true,
                inputType: "insertCompositionText",
                isComposing: true,
            }),
        );
    });
    await page.waitForTimeout(550);
    assert.equal(
        (await calls()).length,
        beforeIme,
        "IME não deve pesquisar durante composição",
    );
    await page.locator("#sq").evaluate((input) =>
        input.dispatchEvent(
            new CompositionEvent("compositionend", {
                bubbles: true,
                data: "nihongo",
            }),
        ),
    );
    await page.waitForTimeout(1200);
    assert.equal(
        (await calls()).length,
        beforeIme,
        "fim da composição não deve pesquisar automaticamente",
    );
    await submit("#sq");
    await waitForQuery("nihongo", null);

    // Cada aba de catálogo pesquisa somente o tipo de conteúdo daquela aba.
    await page.goto(`${base}/#/movies`);
    await page.locator("#catalog-search-input").fill("filme-local");
    await submit(
        "#catalog-search-input",
        '#catalog-search-form button[type="submit"]',
    );
    await waitForQuery("filme-local", "movie");
    await page.waitForFunction(
        () =>
            document.querySelector("#catalog-search-status")?.textContent ===
            "1 resultado neste catálogo",
    );
    assert.match(
        await page.locator("#catalog-search-results").innerText(),
        /Resultado filme-local/,
    );
    assert.equal(
        await page.locator("#catalog-search-status").textContent(),
        "1 resultado neste catálogo",
    );

    await page.goto(`${base}/#/series`);
    await page.locator("#catalog-search-input").fill("serie-local");
    await submit(
        "#catalog-search-input",
        '#catalog-search-form button[type="submit"]',
    );
    await waitForQuery("serie-local", "series");
    await page.waitForFunction(
        () =>
            document.querySelector("#catalog-search-status")?.textContent ===
            "1 resultado neste catálogo",
    );
    assert.match(
        await page.locator("#catalog-search-results").innerText(),
        /Resultado serie-local/,
    );

    await page.goto(`${base}/#/animes`);
    await page.locator("#catalog-search-input").fill("anime-catalog");
    await submit(
        "#catalog-search-input",
        '#catalog-search-form button[type="submit"]',
    );
    await waitForQuery("anime-catalog", "anime");
    await page.waitForFunction(() =>
        document
            .querySelector("#catalog-search-results")
            ?.textContent.includes("Anime encontrado via catálogo"),
    );
    assert.match(
        await page
            .locator("#catalog-search-results a.card")
            .first()
            .getAttribute("href"),
        /\/detail\/series\/search-anime-catalog\/anime$/,
        "a busca local de animes deve manter o contexto anime mesmo quando o tipo técnico é series",
    );
    assert.equal(
        await page.locator("#catalog-search-status").textContent(),
        "1 resultado neste catálogo",
    );

    // A busca global não aparece nas abas de catálogo; cada uma mantém apenas a busca contextual.
    for (const route of ["movies", "series", "animes"]) {
        await page.goto(`${base}/#/${route}`);
        await page.waitForSelector("#catalog-search-input");
        assert.equal(
            await page.locator("#top-search-form").isVisible(),
            false,
            `a barra global deve ficar oculta na aba ${route}`,
        );
        assert.equal(
            await page.locator("#catalog-search-form").isVisible(),
            true,
            `a busca contextual deve continuar visível na aba ${route}`,
        );
    }

    // A pesquisa global continua acessível fora dos catálogos.
    await page.goto(`${base}/#/`);
    assert.equal(
        await page.locator("#top-search-form").isVisible(),
        true,
        "a barra global deve continuar disponível na página inicial",
    );

    // As três abas usam as mesmas fileiras locais, filtradas pelo tipo de conteúdo.
    await seedPersonalLibrary();
    await page.goto(`${base}/#/movies`);
    await page.waitForSelector("#personal-rows .row");
    const moviePersonalContent = await page
        .locator("#personal-rows")
        .innerText();
    assert.match(moviePersonalContent, /Continuar assistindo/);
    assert.match(moviePersonalContent, /Filme em andamento/);
    assert.match(moviePersonalContent, /Filme que não deve aparecer/);
    assert.match(moviePersonalContent, /Filme legado sem origem confiável/);
    assert.match(moviePersonalContent, /Filme legado em andamento/);
    assert.doesNotMatch(
        moviePersonalContent,
        /Anime|Série em andamento|Série que não deve aparecer/,
        "a aba Filmes não deve misturar progresso ou favoritos de séries e animes",
    );
    assert.equal(
        await page
            .locator(
                '#personal-rows a.card[href="#/detail/movie/movie-progress-1"]',
            )
            .count(),
        1,
    );

    await page.goto(`${base}/#/series`);
    await page.waitForSelector("#personal-rows .row");
    const seriesPersonalContent = await page
        .locator("#personal-rows")
        .innerText();
    assert.match(seriesPersonalContent, /Continuar assistindo/);
    assert.match(seriesPersonalContent, /Série em andamento/);
    assert.match(seriesPersonalContent, /Série que não deve aparecer/);
    assert.match(seriesPersonalContent, /Série com episódio retomável/);
    assert.doesNotMatch(
        seriesPersonalContent,
        /Anime|Filme em andamento|Filme que não deve aparecer/,
        "a aba Séries não deve misturar progresso ou favoritos de filmes e animes",
    );
    assert.equal(
        await page
            .locator(
                '#personal-rows a.card[href="#/detail/series/series-fallback-1"]',
            )
            .count(),
        1,
    );

    // A aba Animes usa as mesmas fileiras locais de Filmes e Séries, mantendo seus dados isolados.
    // A busca contextual de anime acima já visitou essa rota; reinicia os marcadores da fixture
    // para que este teste volte a validar o estado intermediário de carregamento.
    await page.evaluate(() => {
        window.__animeHomeStarted = false;
        window.__animeHomeFinished = false;
    });
    await seedPersonalLibrary();
    await page.goto(`${base}/#/animes`);
    await page.waitForSelector("#personal-rows");
    await page.waitForFunction(() => window.__animeHomeStarted === true);
    assert.equal(await page.locator("h1").innerText(), "Animes");
    assert.equal(
        await page.locator("#anime-search-form").count(),
        0,
        "a aba Animes não deve criar um formulário de busca separado",
    );
    assert.equal(
        await page.locator("#top-search-form").isVisible(),
        false,
        "a aba Animes deve ocultar a barra global e manter somente a busca contextual",
    );
    assert.equal(
        await page.locator("#personal-rows").isVisible(),
        true,
        "fileiras pessoais locais devem aparecer enquanto os catálogos remotos carregam",
    );
    assert.equal(
        await page.locator('#rows .strip[aria-hidden="true"]').count(),
        2,
        "os catálogos devem continuar em carregamento enquanto as fileiras pessoais já estão visíveis",
    );
    assert.equal(
        await page.evaluate(() => window.__animeHomeFinished === true),
        false,
    );
    await page.waitForFunction(() => window.__animeHomeFinished === true);
    const personalContent = await page.locator("#personal-rows").innerText();
    assert.match(personalContent, /Continuar assistindo/);
    assert.match(personalContent, /Anime para continuar/);
    assert.doesNotMatch(
        personalContent,
        /Anime episódio antigo/,
        "a série deve usar o episódio com progresso mais recente",
    );
    assert.match(personalContent, /Minha lista/);
    assert.match(personalContent, /Anime salvo/);
    assert.match(personalContent, /Anime filme salvo/);
    assert.match(personalContent, /Anime filme em andamento/);
    const animeResumeCard = page.locator(
        '#personal-rows a.card[href="#/detail/series/anime-resume-1/anime"]',
    );
    assert.equal(
        await animeResumeCard.count(),
        1,
        "a fileira pessoal deve manter um único cartão por série de anime",
    );
    assert.equal(
        await animeResumeCard.locator(".progress span").getAttribute("style"),
        "width:16.7%",
        "o cartão de anime deve usar o episódio parcialmente assistido, mesmo que outro episódio mais recente esteja concluído",
    );
    assert.equal(
        await animeResumeCard.locator(".seen").count(),
        0,
        "o cartão de retomada não deve herdar o estado assistido de outro episódio da série",
    );
    assert.doesNotMatch(
        personalContent,
        /Filme que não deve aparecer|Filme legado sem origem confiável|Filme legado em andamento|Série que não deve aparecer|Série em andamento|Filme em andamento|Anime já concluído/,
        "as fileiras pessoais de animes não devem misturar outros tipos nem títulos concluídos",
    );
    await page.waitForFunction(() =>
        document.querySelector("#rows")?.textContent.includes("Sem itens"),
    );
    assert.match(
        await page.locator("#rows").innerText(),
        /Catálogo anime de teste/,
    );
    assert.match(await page.locator("#rows").innerText(), /Sem itens/);

    // A pesquisa global continua disponível na rota Pesquisar, fora das abas de catálogo.
    await page.goto(`${base}/#/search`);
    assert.equal(
        await page.locator("#top-search-form").isVisible(),
        false,
        "a barra superior deve continuar oculta na tela dedicada de pesquisa",
    );
    assert.equal(
        await page.locator("#sf").isVisible(),
        true,
        "o formulário de pesquisa global deve continuar disponível na tela Pesquisar",
    );
    await page.locator("#sq").fill("  anime-catalog  ");
    await submit("#sq", '#sf button[type="submit"]');
    await waitForQuery("anime-catalog", null);
    await page.waitForFunction(() =>
        location.hash.startsWith("#/search?q=anime-catalog"),
    );
    await page.waitForFunction(() =>
        document
            .querySelector("#rows")
            ?.textContent.includes("Anime encontrado via catálogo"),
    );

    // A pesquisa global reconhece catálogos do tipo anime e mantém a categoria nos cartões.
    const animeResult = page.locator("#rows a.card").first();
    assert.match(
        await animeResult.getAttribute("href"),
        /\/detail\/series\/search-anime-catalog\/anime$/,
        "resultados do addon devem manter a categoria anime mesmo quando o tipo técnico é series",
    );
    await animeResult.hover();
    await page.waitForSelector(".preview-card.is-open");
    await page.waitForFunction(() =>
        window.__metaCalls.some(
            (call) =>
                call.kind === "series" && call.id === "search-anime-catalog",
        ),
    );
    const previewLinks = await page
        .locator(".preview-card.is-open .preview-actions a")
        .evaluateAll((links) => links.map((link) => link.getAttribute("href")));
    assert.deepEqual(
        previewLinks,
        [
            "#/detail/series/search-anime-catalog/anime",
            "#/detail/series/search-anime-catalog/anime",
        ],
        "ações da prévia devem preservar a categoria anime e o ID real do catálogo",
    );
    await page.mouse.move(0, 0);
    await page.waitForFunction(
        () => !document.querySelector(".preview-card.is-open"),
    );
    await animeResult.click();
    await page.waitForSelector("#fav");
    await page.locator("#fav").click();
    const savedAnime = await page.evaluate(() =>
        JSON.parse(localStorage.getItem("favs") || "[]").find(
            (item) => item.id === "search-anime-catalog",
        ),
    );
    assert.equal(savedAnime.type, "series");
    assert.equal(
        savedAnime.catalogKind,
        "anime",
        "favoritos devem preservar a categoria anime sem alterar o tipo técnico do catálogo",
    );
    await page.goto(`${base}/#/animes`);
    await page.waitForFunction(() =>
        document
            .querySelector("#personal-rows")
            ?.textContent.includes("Anime encontrado na rota"),
    );
    assert.match(
        await page.locator("#personal-rows").innerText(),
        /Anime encontrado na rota/,
    );

    // A comunidade instala o manifesto oficial, sem presumir busca ou recursos de streams.
    await page.goto(`${base}/#/addons`);
    const animeCatalogInstall = page.locator(
        '[data-community-install="animes-season-addon"]',
    );
    await animeCatalogInstall.waitFor({ state: "visible" });
    await animeCatalogInstall.click();
    await page.waitForFunction(() => window.__addonInstallUrls.length === 1);
    assert.equal(
        await page.evaluate(() => window.__addonInstallUrls[0]),
        "https://victorgveloso.github.io/animes-season-addon/manifest.json",
    );
    await page.waitForFunction(() =>
        document
            .querySelector('[data-community-install="animes-season-addon"]')
            ?.textContent.includes("Instalado"),
    );

    // Acentos, símbolos, aspas e caracteres CJK devem atravessar a pesquisa sem corrupção.
    await page.goto(`${base}/#/search?q=inicial`);
    const unicodeQuery = 'ação "東京" 🎬';
    await page.locator("#sq").fill(unicodeQuery);
    await submit("#sq");
    await waitForQuery(unicodeQuery, null);
    assert.equal(
        (await calls()).at(-1).q,
        unicodeQuery,
        "caracteres Unicode devem ser preservados",
    );

    // O limite de 200 caracteres é aplicado no próprio campo e na consulta enviada.
    const oversized = "x".repeat(260);
    await page.locator("#sq").fill(oversized);
    assert.equal(
        await page
            .locator("#sq")
            .inputValue()
            .then((value) => value.length),
        200,
    );
    await submit("#sq");
    await waitForQuery("x".repeat(200), null);
    assert.equal((await calls()).at(-1).q.length, 200);

    // Layout desktop: cabeçalho em duas faixas sem sobrepor marca, navegação e pesquisa.
    await page.goto(`${base}/#/`);
    for (const width of [768, 900, 1024, 1100, 1280, 1920]) {
        await page.setViewportSize({ width, height: 800 });
        const layout = await page.evaluate(() => {
            const sidebar = document
                .querySelector(".sidebar")
                .getBoundingClientRect();
            const logo = document
                .querySelector(".logo")
                .getBoundingClientRect();
            const nav = document
                .querySelector("#nav-main")
                .getBoundingClientRect();
            const topbar = document
                .querySelector(".topbar form")
                .getBoundingClientRect();
            return {
                viewport: document.documentElement.clientWidth,
                document: document.documentElement.scrollWidth,
                sidebarBottom: sidebar.bottom,
                logoRight: logo.right,
                logoBottom: logo.bottom,
                navTop: nav.top,
                navBottom: nav.bottom,
                topbarLeft: topbar.left,
                topbarRight: topbar.right,
                navWidth: nav.width,
            };
        });
        assert.ok(
            layout.document <= layout.viewport,
            `layout desktop não deve criar rolagem horizontal em ${width}px: ${JSON.stringify(layout)}`,
        );
        assert.ok(
            layout.navBottom <= layout.sidebarBottom + 1,
            `navegação deve permanecer dentro do cabeçalho em ${width}px: ${JSON.stringify(layout)}`,
        );
        if (width <= 1100) {
            assert.ok(
                layout.navTop >= layout.logoBottom - 1,
                `navegação deve ocupar uma faixa abaixo da marca em ${width}px: ${JSON.stringify(layout)}`,
            );
            assert.ok(
                layout.topbarLeft >= layout.logoRight,
                `pesquisa não deve sobrepor a marca em ${width}px: ${JSON.stringify(layout)}`,
            );
        }
    }

    // A retomada na página inicial deve preservar a categoria dos animes salvos no progresso.
    await page.goto(`${base}/#/`);
    const homeResumeRow = page
        .locator("#rows .row")
        .filter({ hasText: "Continuar assistindo" });
    const homeResumeAnimeCard = homeResumeRow.locator(
        'a.card[href="#/detail/series/anime-resume-1/anime"]',
    );
    try {
        await page.waitForFunction(() => {
            const row = [...document.querySelectorAll("#rows .row")].find(
                (element) =>
                    element
                        .querySelector("h2")
                        ?.textContent.includes("Continuar assistindo"),
            );
            return [...(row?.querySelectorAll("a.card") || [])].some(
                (card) =>
                    card.getAttribute("href") ===
                    "#/detail/series/anime-resume-1/anime",
            );
        });
    } catch (error) {
        const diagnostic = await page.evaluate(() => {
            const progress = JSON.parse(
                localStorage.getItem("progress") || "{}",
            );
            return {
                hash: location.hash,
                animeProgress: Object.entries(progress)
                    .filter(([, item]) => item?.seriesId === "anime-resume-1")
                    .map(([id, item]) => ({
                        id,
                        type: item.type,
                        catalogKind: item.catalogKind,
                        catalogProvider: item.catalogProvider,
                        classifiedKind: window.CineHubLib?.catalogKindOf(item),
                        t: item.t,
                        duration: item.duration,
                        watched: item.watched,
                    })),
                rows: [...document.querySelectorAll("#rows .row")].map(
                    (row) => ({
                        title: row.querySelector("h2")?.textContent,
                        cards: [...row.querySelectorAll("a.card")].map((card) =>
                            card.getAttribute("href"),
                        ),
                    }),
                ),
            };
        });
        assert.fail(
            `anime resume card missing: ${JSON.stringify(diagnostic)}; ${error.message}`,
        );
    }
    assert.equal(
        await homeResumeAnimeCard.getAttribute("href"),
        "#/detail/series/anime-resume-1/anime",
        "a fileira global de retomada deve preservar a categoria anime",
    );
    assert.equal(
        await homeResumeAnimeCard
            .locator(".progress span")
            .getAttribute("style"),
        "width:16.7%",
        "o cartão deve mostrar o progresso do episódio retomável selecionado, não o de outro episódio mais recente",
    );
    assert.equal(
        await homeResumeAnimeCard.locator(".seen").count(),
        0,
        "a fileira da página inicial não deve mostrar como assistida uma série que ainda tem outro episódio retomável",
    );
    await homeResumeAnimeCard.click();
    await page.waitForSelector("#fav");
    await page.locator("#fav").click();
    const savedResumeAnime = await page.evaluate(() =>
        JSON.parse(localStorage.getItem("favs") || "[]").find(
            (item) => item.id === "anime-resume-1",
        ),
    );
    assert.equal(savedResumeAnime.type, "series");
    assert.equal(
        savedResumeAnime.catalogKind,
        "anime",
        "salvar um anime retomado da página inicial deve conservar sua categoria",
    );

    // O catálogo anime da página inicial pode retornar type=series; a categoria deve sobreviver.
    await page.route("https://img.example/**", (route) =>
        route.fulfill({ status: 204, body: "" }),
    );
    await page.goto(`${base}/?animeHomeFixture=1#/`);
    await page.waitForFunction(() =>
        document.querySelector(
            '#rows a.card[href="#/detail/series/home-anime-1/anime"]',
        ),
    );
    const homeAnimeCard = page.locator(
        '#rows a.card[href="#/detail/series/home-anime-1/anime"]',
    );
    assert.equal(
        await homeAnimeCard.getAttribute("href"),
        "#/detail/series/home-anime-1/anime",
        "cartões anime da página inicial devem preservar a categoria de catálogo",
    );
    await page.waitForFunction(() =>
        document.querySelector("#billboard .actions a"),
    );
    const billboardLinks = await page
        .locator("#billboard .actions a")
        .evaluateAll((links) => links.map((link) => link.getAttribute("href")));
    assert.deepEqual(
        billboardLinks,
        [
            "#/detail/series/home-anime-1/anime",
            "#/detail/series/home-anime-1/anime",
        ],
        "destaques da página inicial também devem preservar a categoria anime",
    );
    await homeAnimeCard.click();
    await page.waitForSelector("#fav");
    await page.locator("#fav").click();
    const savedHomeAnime = await page.evaluate(() =>
        JSON.parse(localStorage.getItem("favs") || "[]").find(
            (item) => item.id === "home-anime-1",
        ),
    );
    assert.equal(savedHomeAnime.type, "series");
    assert.equal(
        savedHomeAnime.catalogKind,
        "anime",
        "abrir e salvar um anime da página inicial deve manter o tipo técnico e a categoria",
    );

    // Cartões comuns de séries também devem priorizar o episódio retomável sobre um episódio já visto.
    await page.goto(`${base}/#/search?q=serie-progress`);
    const fallbackSeriesCard = page.locator(
        '#rows a.card[href="#/detail/series/series-fallback-1"]',
    );
    await page.waitForFunction(() =>
        document.querySelector(
            '#rows a.card[href="#/detail/series/series-fallback-1"]',
        ),
    );
    assert.equal(
        await fallbackSeriesCard
            .locator(".progress span")
            .getAttribute("style"),
        "width:33.3%",
        "cartões comuns devem usar o episódio parcialmente assistido mais recente, não o episódio mais recente concluído",
    );
    assert.equal(
        await fallbackSeriesCard.locator(".seen").count(),
        0,
        "um episódio concluído não deve marcar a série inteira como assistida enquanto houver outro episódio retomável",
    );

    // O atualizador Android roda por eventos/snapshots da sessão Compose, nunca pela UI HTML oculta.
    const updaterPage = await browser.newPage({
        viewport: { width: 1280, height: 800 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36",
    });
    const updaterErrors = [];
    updaterPage.on("pageerror", (error) => updaterErrors.push(error.message));
    await openComposeSettings(updaterPage);

    const checkedUpdate = await emitComposeUpdaterAction(
        updaterPage,
        2,
        "check",
    );
    assert.equal(
        checkedUpdate.updateAvailable,
        true,
        "a consulta manual deve publicar a atualização disponível no snapshot Compose",
    );
    assert.match(
        checkedUpdate.updateNotes,
        /Correções e melhorias de estabilidade/,
    );
    assert.equal(
        checkedUpdate.updateNotes.includes("\n"),
        true,
        "as notas de atualização devem preservar quebras de linha no snapshot",
    );
    assert.deepEqual(
        await updaterPage.evaluate(() => window.__androidUpdateCalls),
        ["check"],
        "consultar atualizações não pode iniciar download nem instalação",
    );
    assert.deepEqual(
        await updaterPage.evaluate(() => window.__androidInstallArgs),
        [],
    );

    const permissionRequired = await emitComposeUpdaterAction(
        updaterPage,
        3,
        "install",
    );
    assert.equal(
        permissionRequired.updatePermissionRequired,
        true,
        "a falta de permissão Android deve continuar explícita no snapshot nativo",
    );
    assert.match(
        permissionRequired.updateStatus,
        /O Android ainda não autorizou/,
    );

    const permissionRequested = await emitComposeUpdaterAction(
        updaterPage,
        4,
        "permission",
    );
    assert.match(
        permissionRequested.updateStatus,
        /Conclua a permissão nas configurações do Android/,
    );
    const recheckedUpdate = await emitComposeUpdaterAction(
        updaterPage,
        5,
        "check",
    );
    assert.equal(recheckedUpdate.updateAvailable, true);
    const installed = await emitComposeUpdaterAction(updaterPage, 6, "install");
    assert.match(
        installed.updateStatus,
        /APK validado e enviado ao instalador oficial/,
    );
    assert.equal(installed.updateAvailable, false);
    const updaterCalls = await updaterPage.evaluate(
        () => window.__androidUpdateCalls,
    );
    assert.deepEqual(updaterCalls, [
        "check",
        "install",
        "permission",
        "check",
        "install",
    ]);
    const updaterInstallArgs = await updaterPage.evaluate(
        () => window.__androidInstallArgs,
    );
    assert.deepEqual(
        updaterInstallArgs,
        [
            {
                channel: "stable",
                expectedTagName: "build-780",
                expectedVersionCode: 2000780,
            },
            {
                channel: "stable",
                expectedTagName: "build-780",
                expectedVersionCode: 2000780,
            },
        ],
        "o instalador nativo deve receber exatamente a versão confirmada",
    );
    assert.deepEqual(
        updaterErrors,
        [],
        "o fluxo de atualização Compose não deve produzir erros JavaScript",
    );
    await updaterPage.close();

    // Erros estruturados do plugin devem chegar ao status Compose, sem [object Object].
    const updaterErrorPage = await browser.newPage({
        viewport: { width: 1280, height: 800 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36",
    });
    const errorFixture = `${fixture}
window.__androidInstallPermission = true;
window.__androidInstallFailure = { code: 'INSTALL_SESSION_FAILED', message: 'Falha simulada ao criar sessão do PackageInstaller' };`;
    await openComposeSettings(updaterErrorPage, errorFixture);
    await emitComposeUpdaterAction(updaterErrorPage, 2, "check");
    const structuredError = await emitComposeUpdaterAction(
        updaterErrorPage,
        3,
        "install",
    );
    assert.match(
        structuredError.updateStatus,
        /Falha simulada ao criar sessão do PackageInstaller/,
    );
    assert.equal(
        structuredError.updateStatus.includes("[object Object]"),
        false,
        "o status nativo não deve converter erros estruturados em [object Object]",
    );
    await updaterErrorPage.close();

    assert.deepEqual(
        errors,
        [],
        "a pesquisa não deve produzir erros JavaScript/console",
    );
    console.log(
        "Pesquisa UI: confirmação explícita, normalização, limpar, concorrência, vazio/erro, Escape, IME, barra superior e busca iniciada na aba Animes — OK",
    );
} finally {
    await page.close();
    await browser.close();
    server.close();
}
