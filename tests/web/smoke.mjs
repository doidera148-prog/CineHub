// Teste de fumaça da interface web: rotas, ações e fluxos desktop/PWA.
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
    ".woff": "font/woff",
    ".woff2": "font/woff2",
    ".json": "application/json",
};
const server = createServer(async (req, res) => {
    const path = normalize(
        decodeURIComponent(new URL(req.url, "http://x").pathname),
    );
    if (/^\/image\/[a-f0-9]{32}$/.test(path)) {
        return res.writeHead(204).end();
    }
    const file = join(WEB, path === "/" ? "index.html" : path);
    if (!file.startsWith(WEB)) {
        console.error(
            `Recurso bloqueado pelo servidor de teste: ${req.url} -> ${file}`,
        );
        return res.writeHead(403).end();
    }
    let body;
    try {
        body = await readFile(file);
    } catch {
        return res.writeHead(404).end();
    }
    res.writeHead(200, {
        "Content-Type": TYPES[extname(file)] || "application/octet-stream",
    });
    res.end(body);
});
await new Promise((resolveListen) =>
    server.listen(0, "127.0.0.1", resolveListen),
);
const base = `http://127.0.0.1:${server.address().port}`;
const fixtures = `window.__calls=[];window.__eventListeners={};window.__emitTauriEvent=(name,payload)=>window.__eventListeners[name]?.({payload});window.__TAURI__={event:{listen:async(name,callback)=>{window.__eventListeners[name]=callback;return()=>delete window.__eventListeners[name];}},core:{invoke:async(cmd,args)=>{window.__calls.push({cmd,args});const metas=(n,p)=>Array.from({length:n},(_,i)=>({id:'tt'+p+i,type:'movie',name:p+' filme '+i,releaseInfo:'2026',poster:'https://images.test/poster-'+p+'-'+i+'.jpg',description:'Uma aventura de teste para a prévia do cartão.',...(['home','catalog'].includes(p)&&i<2?{background:'https://images.test/home-feature-'+i+'.jpg'}:{}),logo:'https://images.test/title-logo.png',certification:'12',imdbRating:'8.4',genres:['Ação','Aventura','Drama'],}));switch(cmd){case'home_catalogs':return{rows:[{title:'Populares',addon:'Teste',transportUrl:'https://test.invalid/manifest.json',type:args.kind==='anime'?'series':args.kind,catalogId:'top'}]};case'home':return{rows:[{title:'Populares',addon:'Teste',transportUrl:'https://test.invalid/manifest.json',type:args.kind,catalogId:'top',metas:metas(20,'home')}]};case'search':return{rows:[]};case'catalog_page':return{metas:metas(20,'catalog')};case'image_proxy_urls':return Object.fromEntries((args.urls||[]).map((url,i)=>[url,'http://127.0.0.1:${server.address().port}/image/'+String(i).padStart(32,'0')]));case'get_home_preferences':return window.__homePreferences || {rows:[]};case'save_home_preferences':window.__homePreferences=args.preferences;return{};case'list_addons':return[];case'meta':return{meta:args.id==='series-test'?{id:args.id,type:'series',name:'Série teste',description:'Sinopse de série para teste de detalhes.',releaseInfo:'2024',imdbRating:'8.7',genres:['Drama','Mistério'],videos:[{id:'episode-1',season:1,episode:1,title:'Episódio um'},{id:'episode-2',season:2,episode:1,title:'Episódio dois'}]}:{id:args.id,type:'movie',name:window.__maliciousMetaName || 'Título de teste',releaseInfo:'2026',imdbRating:'8.4',genres:['Ação','Aventura','Drama'],description:'Uma aventura de teste para a prévia do cartão.',...(args.id==='ttcatalog0'?{trailerStreams:[{ytId:'dQw4w9WgXcQ'}]}:{})}};case'streams':if(args.id==='tt2')throw Error('offline');return{streams:window.__streamListForTest || [window.__streamForTest || {name:'Fonte MP4 de teste',title:'1080p',url:'https://stream.test/sample.mp4',mimeType:'video/mp4'}],subtitles:[{lang:'pt',url:'https://subs.test/sample.vtt'}],errors:[]};case'media_proxy_url':return window.__preserveMediaUrl?args.url:'${base}/sample.mp4';case'subtitle':return'WEBVTT\\n\\n00:00:00.000 --> 00:00:01.000\\nLegenda de teste';case'skip_segments':return{segments:[]};case'player_play':if(window.__rejectNativePlayer)throw Error('falha mpv simulada');if(window.__holdNativePlayer)return new Promise(resolve=>{window.__finishNativePlayer=resolve});return{positionMs:0,durationMs:0};case'player_composition_enabled':return window.__compositionEnabled!==false;case'player_control':return{};case'player_set_fullscreen':return{};case'player_set_geometry':return window.__rejectNativeGeometry?false:true;case'player_close':return{};case'torrent_stats':return{active:true,state:'Live',downloadSpeedBytes:1250000,uploadSpeedBytes:64000,peers:8,peersSeen:14,downloadedBytes:500000000,totalBytes:1000000000,error:null};default:return{};}}}};`;
const fixturesWithConsent = `localStorage.setItem('cinehubTelemetryConsent', 'false'); localStorage.setItem('cinematicIntro', 'false'); ${fixtures}`;
const routes = [
    "#/",
    "#/movies",
    "#/series",
    "#/animes",
    "#/search?q=filme",
    "#/library",
    "#/addons",
    "#/detail/movie/tt1",
];
const failures = [];
const browser = await chromium.launch();
async function checkTelemetryConsent() {
    const denied = await browser.newPage({
        viewport: { width: 360, height: 800 },
    });
    await denied.addInitScript(
        `window.__telemetryRequests = []; const originalFetch = window.fetch.bind(window); window.fetch = (...args) => { window.__telemetryRequests.push(args); return Promise.resolve({ ok: true, status: 202 }); }; ${fixtures}`,
    );
    await denied.goto(base);
    const dialog = denied.locator("#telemetry-consent-title");
    if (!(await dialog.isVisible()))
        failures.push(
            "[telemetria] pergunta de consentimento não apareceu na primeira abertura",
        );
    await denied.locator("#telemetry-consent-no").click();
    if (
        (await denied.evaluate(() =>
            localStorage.getItem("cinehubTelemetryConsent"),
        )) !== "false"
    )
        failures.push("[telemetria] recusa não foi persistida");
    await denied.evaluate(() =>
        window.CineHubTelemetry.send("ERROR", "erro de teste"),
    );
    if ((await denied.evaluate(() => window.__telemetryRequests.length)) !== 0)
        failures.push("[telemetria] enviou diagnóstico após recusa");
    await denied.reload();
    if (await denied.locator("#telemetry-consent-title").count())
        failures.push("[telemetria] voltou a perguntar após a recusa salva");
    await denied.close();

    const allowed = await browser.newPage({
        viewport: { width: 360, height: 800 },
    });
    await allowed.addInitScript(
        `window.__telemetryRequests = []; window.fetch = (...args) => { window.__telemetryRequests.push(args); return Promise.resolve({ ok: true, status: 202 }); }; ${fixtures}`,
    );
    await allowed.goto(base);
    if (!(await allowed.locator("#telemetry-consent-title").isVisible()))
        failures.push(
            "[telemetria] pergunta de consentimento não apareceu para novo usuário",
        );
    await allowed.locator("#telemetry-consent-yes").click();
    if (
        (await allowed.evaluate(() =>
            localStorage.getItem("cinehubTelemetryConsent"),
        )) !== "true"
    )
        failures.push("[telemetria] autorização não foi persistida");
    await allowed.evaluate(() =>
        window.CineHubTelemetry.send("ERROR", "erro de teste"),
    );
    await allowed.waitForFunction(
        () => window.__telemetryRequests.length === 1,
    );
    const request = await allowed.evaluate(() =>
        JSON.parse(window.__telemetryRequests[0][1].body),
    );
    if (
        request.message !== "Erro técnico capturado pelo aplicativo." ||
        request.event !== "frontend.error"
    )
        failures.push(
            "[telemetria] payload autorizado não respeitou a sanitização",
        );
    await allowed.evaluate(() =>
        window.CineHubTelemetry.report("WARN", {
            source: "slow_operation",
            operation: "catalog",
            component: "web_catalog",
            phase: "request_start",
            codeRef: "web.app.catalog.anime",
            durationMs: 3200,
        }),
    );
    await allowed.waitForFunction(
        () => window.__telemetryRequests.length === 2,
    );
    const catalogRequest = await allowed.evaluate(() =>
        JSON.parse(window.__telemetryRequests[1][1].body),
    );
    if (
        catalogRequest.event !== "performance.slow_operation" ||
        catalogRequest.operation !== "catalog" ||
        catalogRequest.component !== "web_catalog" ||
        catalogRequest.code_ref !== "web.app.catalog.anime" ||
        catalogRequest.duration_ms !== 3200
    ) {
        failures.push(
            "[telemetria] diagnóstico individual de catálogo não preservou os campos allowlisted",
        );
    }
    if (
        JSON.stringify(catalogRequest).includes("transportUrl") ||
        JSON.stringify(catalogRequest).includes("catalogId")
    ) {
        failures.push(
            "[telemetria] payload de catálogo vazou identificadores ou URLs",
        );
    }
    await allowed.evaluate(() =>
        window.CineHubTelemetry.send(
            "WARN",
            "falha ao carregar catálogo do provedor",
            {
                source: "application_log",
                operation: "catalog",
                component: "web_catalog",
                phase: "response_validation",
                codeRef: "web.app.catalog.anime",
                provider: "myanimelist",
            },
        ),
    );
    await allowed.waitForFunction(
        () => window.__telemetryRequests.length === 3,
    );
    const providerRequest = await allowed.evaluate(() =>
        JSON.parse(window.__telemetryRequests[2][1].body),
    );
    if (
        providerRequest.provider !== "myanimelist" ||
        providerRequest.operation !== "catalog" ||
        providerRequest.code_ref !== "web.app.catalog.anime"
    ) {
        failures.push(
            "[telemetria] falha de catálogo não foi segmentada pelo provedor allowlisted",
        );
    }
    await allowed.evaluate(() =>
        window.CineHubTelemetry.send("WARN", "teste", {
            source: "application_log",
            operation: "catalog",
            component: "web_catalog",
            phase: "response_validation",
            codeRef: "web.app.catalog.anime",
            provider: "https://addon.example/private-token",
        }),
    );
    await allowed.waitForFunction(
        () => window.__telemetryRequests.length === 4,
    );
    const unsafeProviderRequest = await allowed.evaluate(() =>
        JSON.parse(window.__telemetryRequests[3][1].body),
    );
    if (Object.hasOwn(unsafeProviderRequest, "provider")) {
        failures.push(
            "[telemetria] identificador de provedor não allowlisted foi enviado",
        );
    }
    await allowed.reload();
    if (await allowed.locator("#telemetry-consent-title").count())
        failures.push(
            "[telemetria] voltou a perguntar após a autorização salva",
        );
    await allowed.close();
}

async function dismissTelemetryConsent(page) {
    const title = page.locator("#telemetry-consent-title");
    if ((await title.count()) && (await title.isVisible())) {
        const deny = page.locator("#telemetry-consent-no");
        await deny.waitFor({ state: "visible" });
        await deny.click();
        await title.waitFor({ state: "detached" });
    }
}

async function check(viewport, label) {
    const page = await browser.newPage({ viewport });
    const errors = [];
    // Fixtures use remote artwork URLs; fulfill external requests locally so CI does not
    // depend on DNS or third-party image hosts. App-local requests still hit the test server.
    await page.route("https://**/*", (route) =>
        route.fulfill({ status: 204, body: "" }),
    );
    page.on("pageerror", (e) => errors.push(e.message));
    page.on("response", (response) => {
        if (response.status() === 403)
            errors.push(`HTTP 403: ${response.url()}`);
    });
    page.on("console", (m) => m.type() === "error" && errors.push(m.text()));
    await page.addInitScript(
        `localStorage.setItem('cinehubTelemetryConsent', 'false');\n${fixturesWithConsent}`,
    );
    for (const hash of routes) {
        await page.goto(`${base}/${hash}`);
        await dismissTelemetryConsent(page);
        await page.waitForTimeout(300);
        const text = await page.locator("#view").innerText();
        if (/Erro:/.test(text))
            failures.push(`[${label}] ${hash}: erro visível`);
        if (
            await page.evaluate(
                () =>
                    document.documentElement.scrollWidth >
                    document.documentElement.clientWidth,
            )
        )
            failures.push(`[${label}] ${hash}: overflow horizontal`);
    }
    await page.goto(`${base}/#/settings`);
    await page.waitForTimeout(150);
    if (!(await page.locator("#view h1").innerText()).includes("Configurações"))
        failures.push(`[${label}] rota de configurações não abriu`);
    const statsToggle = page.locator("#torrent-stats-pref");
    if (!(await statsToggle.count()))
        failures.push(`[${label}] opção de estatísticas torrent ausente`);
    else {
        await statsToggle.check();
        await page.waitForTimeout(150);
        if (
            !(
                await page.locator("#torrent-stats-content").innerText()
            ).includes("1.2 MB/s")
        )
            failures.push(`[${label}] estatísticas torrent não foram exibidas`);
        await statsToggle.uncheck();
        if (!(await page.locator("#torrent-stats-panel").isHidden()))
            failures.push(
                `[${label}] painel não foi ocultado ao desligar a opção`,
            );
    }
    await page.goto(`${base}/#/movies`);
    await page.waitForTimeout(300);
    const beforeSkip = await page.evaluate(() => location.hash);
    await page.locator(".skip-link").focus();
    await page.keyboard.press("Enter");
    if ((await page.evaluate(() => location.hash)) !== beforeSkip)
        failures.push(`[${label}] atalho acessível alterou a rota`);
    if ((await page.evaluate(() => document.activeElement?.id)) !== "view")
        failures.push(`[${label}] atalho acessível não focou o conteúdo`);
    const cards = page.locator("#view .strip a");
    await cards.first().focus();
    await page.keyboard.press("ArrowRight");
    if (
        (await page.evaluate(() =>
            document.activeElement?.getAttribute("aria-label"),
        )) !== (await cards.nth(1).getAttribute("aria-label"))
    )
        failures.push(`[${label}] setas não navegam entre cards`);
    await cards.first().focus();
    await page.keyboard.press("Enter");
    await page.waitForTimeout(350);
    if (!(await page.evaluate(() => location.hash.startsWith("#/detail/"))))
        failures.push(`[${label}] Enter não ativou o card focado`);
    if (label === "desktop") {
        await page.goto(`${base}/#/movies`);
        await page.waitForTimeout(250);
        await page.locator("body").click({ position: { x: 2, y: 2 } });
        await page.keyboard.press("/");
        if (
            (await page.evaluate(() => document.activeElement?.id)) !==
            "catalog-search-input"
        )
            failures.push(
                "[desktop] atalho / não focou a busca contextual do catálogo",
            );
    }
    if (label === "celular") {
        // Página nova: o teste acima usou teclado, e isso liga o modo controle remoto (foco vai para a lista).
        const fresh = await browser.newPage({ viewport });
        await fresh.addInitScript(fixturesWithConsent);
        await fresh.goto(`${base}/#/movies`);
        await fresh.waitForTimeout(250);
        if (
            (await fresh.evaluate(() => document.activeElement?.tagName)) !==
            "BODY"
        )
            failures.push("[celular] foco inicial não esperado");
        await fresh.close();
    }
    failures.push(...errors.map((e) => `[${label}] ${e}`));
    await page.close();
}

async function checkWindowsPlayer() {
    const formats = [
        ["MKV", "https://stream.test/movie.mkv", "video/x-matroska"],
        ["MP4", "https://stream.test/movie.mp4", "video/mp4"],
        ["WebM", "https://stream.test/movie.webm", "video/webm"],
        ["AVI", "https://stream.test/movie.avi", "video/x-msvideo"],
        ["MOV", "https://stream.test/movie.mov", "video/quicktime"],
        ["MP3", "https://stream.test/audio.mp3", "audio/mpeg"],
        ["FLAC", "https://stream.test/audio.flac", "audio/flac"],
        ["HLS", "https://stream.test/master.m3u8", "application/x-mpegURL"],
        ["sem extensão", "https://stream.test/play?id=42", ""],
    ];
    for (const [label, url, mimeType] of formats) {
        const page = await browser.newPage({
            viewport: { width: 1280, height: 800 },
            userAgent:
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36",
        });
        const errors = [];
        page.on("pageerror", (e) => errors.push(e.message));
        await page.addInitScript(`window.__preserveMediaUrl = true;
      window.__streamForTest = ${JSON.stringify({ name: "Fonte " + url, title: "Teste " + url, url, mimeType })};
      ${fixturesWithConsent}`);
        await page.goto(`${base}/#/detail/movie/tt1`);
        await page.locator(".stream").waitFor({ state: "visible" });
        await page.evaluate(() =>
            localStorage.setItem(
                "progress",
                JSON.stringify({
                    tt1: {
                        t: 123,
                        duration: 600,
                        updated: Date.now(),
                        watched: false,
                        label: "Teste",
                        seriesId: "tt1",
                        type: "movie",
                        name: "Título de teste",
                    },
                }),
            ),
        );
        await page.locator(".stream").click();
        await page.waitForFunction(() =>
            window.__calls.some((call) => call.cmd === "player_play"),
        );
        const result = await page.evaluate(() => ({
            native: window.__calls.find((call) => call.cmd === "player_play"),
            geometry: window.__calls.find(
                (call) => call.cmd === "player_set_geometry",
            )?.args,
            proxy: window.__calls.some(
                (call) => call.cmd === "media_proxy_url",
            ),
            htmlSource:
                document.querySelector("video")?.currentSrc ||
                document.querySelector("video")?.src ||
                "",
        }));
        if (result.native?.args?.url !== url)
            failures.push(
                `[windows-player] ${label}: URL não foi entregue ao libmpv`,
            );
        if (result.native?.args?.startMs !== 123000)
            failures.push(
                `[windows-player] ${label}: progresso salvo não foi enviado ao libmpv para retomar`,
            );
        if (
            !result.geometry ||
            result.geometry.width < 16 ||
            result.geometry.height < 16
        )
            failures.push(
                `[windows-player] ${label}: geometria física do vídeo não foi enviada ao mpv`,
            );
        if (
            !Array.isArray(result.geometry?.cutouts) ||
            result.geometry.cutouts.length < 2
        )
            failures.push(
                `[windows-player] ${label}: controles HTML não foram recortados da superfície nativa`,
            );
        if (!result.proxy)
            failures.push(
                `[windows-player] ${label}: fonte externa não passou pelo proxy de mídia`,
            );
        if (result.htmlSource)
            failures.push(
                `[windows-player] ${label}: caiu indevidamente no player HTML5`,
            );
        if (errors.length)
            failures.push(
                ...errors.map((e) => `[windows-player:${label}] ${e}`),
            );
        await page.close();
    }
}
async function checkWindowsNativeOverlayClose() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
        userAgent:
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36",
    });
    await page.addInitScript(
        `window.__holdNativePlayer = true; ${fixturesWithConsent}`,
    );
    await page.goto(`${base}/#/detail/movie/tt1`);
    await page.locator(".stream").waitFor({ state: "visible" });
    await page.evaluate(() => {
        localStorage.setItem("playerAudioLanguage", JSON.stringify("en"));
        localStorage.setItem("playerSubtitleLanguage", JSON.stringify("en"));
        localStorage.setItem("playerSubtitlesDisabled", JSON.stringify(false));
    });
    await page.locator(".stream").click();
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "player_set_geometry"),
    );
    if (await page.locator("#player").isHidden())
        failures.push(
            "[windows-player-overlay] camada HTML não ficou visível durante a reprodução nativa",
        );
    await page.locator("#native-controls").waitFor({ state: "visible" });
    if (await page.locator("#native-play-pause").isHidden())
        failures.push(
            "[windows-player-overlay] botões HTML de reprodução não apareceram",
        );
    await page.locator("#native-play-pause").click();
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "toggle-pause",
        ),
    );
    await page.evaluate(() =>
        window.__emitTauriEvent("player-state", {
            positionMs: 42000,
            durationMs: 100000,
            paused: true,
            volume: 65,
            muted: false,
            audioTracks: [
                {
                    id: 1,
                    title: "English",
                    language: "en",
                    codec: "AAC",
                    selected: false,
                },
                {
                    id: 2,
                    title: "Português",
                    language: "pt",
                    codec: "AAC",
                    selected: true,
                },
            ],
            subtitleTracks: [
                {
                    id: 3,
                    title: "Português",
                    language: "pt",
                    codec: "SubRip",
                    selected: true,
                },
                {
                    id: 4,
                    title: "English",
                    language: "en",
                    codec: "SubRip",
                    selected: false,
                },
            ],
        }),
    );
    await page.waitForFunction(
        () =>
            document.querySelector("#native-current-time")?.textContent ===
                "0:42" &&
            document.querySelector("#native-duration")?.textContent ===
                "1:40" &&
            document.querySelector("#native-play-pause")?.textContent ===
                "Reproduzir" &&
            document.querySelector("#native-audio-track")?.options.length ===
                2 &&
            document.querySelector("#native-audio-track")?.value === "2" &&
            document.querySelector("#native-subtitle-track")?.options.length ===
                3 &&
            document.querySelector("#native-subtitle-track")?.value === "3",
    );
    if (await page.locator("#native-audio-track-control").isHidden())
        failures.push("[windows-player-tracks] seletor de áudio não apareceu");
    if (await page.locator("#native-subtitle-track-control").isHidden())
        failures.push(
            "[windows-player-tracks] seletor de legenda não apareceu",
        );
    if (
        (await page
            .locator("#native-subtitle-track option")
            .first()
            .textContent()) !== "Desativada"
    ) {
        failures.push(
            "[windows-player-tracks] opção de desligar legenda não apareceu",
        );
    }
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "player_control" &&
                    call.args?.action === "select-audio" &&
                    call.args?.value === 1,
            ) &&
            window.__calls.some(
                (call) =>
                    call.cmd === "player_control" &&
                    call.args?.action === "select-subtitle" &&
                    call.args?.value === 4,
            ),
    );
    await page.evaluate(() =>
        window.__emitTauriEvent("player-state", {
            positionMs: 43000,
            durationMs: 100000,
            paused: true,
            volume: 65,
            muted: false,
            audioTracks: [
                {
                    id: 1,
                    title: "English",
                    language: "en",
                    codec: "AAC",
                    selected: true,
                },
                {
                    id: 2,
                    title: "Português",
                    language: "pt",
                    codec: "AAC",
                    selected: false,
                },
            ],
            subtitleTracks: [
                {
                    id: 3,
                    title: "Português",
                    language: "pt",
                    codec: "SubRip",
                    selected: false,
                },
                {
                    id: 4,
                    title: "English",
                    language: "en",
                    codec: "SubRip",
                    selected: true,
                },
            ],
        }),
    );
    await page.waitForFunction(
        () =>
            document.querySelector("#native-audio-track")?.value === "1" &&
            document.querySelector("#native-subtitle-track")?.value === "4",
    );
    await page.locator("#native-audio-track").selectOption("2");
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "select-audio" &&
                call.args?.value === 2,
        ),
    );
    await page.waitForFunction(
        () =>
            JSON.parse(
                localStorage.getItem("playerAudioLanguage") || "null",
            ) === "pt",
    );
    await page.locator("#native-subtitle-track").selectOption("");
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "select-subtitle" &&
                !Object.hasOwn(call.args || {}, "value"),
        ),
    );
    await page.waitForFunction(
        () =>
            JSON.parse(
                localStorage.getItem("playerSubtitlesDisabled") || "false",
            ) === true,
    );
    await page.locator("#native-subtitle-track").selectOption("3");
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "select-subtitle" &&
                call.args?.value === 3,
        ),
    );
    await page.waitForFunction(
        () =>
            JSON.parse(
                localStorage.getItem("playerSubtitleLanguage") || "null",
            ) === "pt" &&
            JSON.parse(
                localStorage.getItem("playerSubtitlesDisabled") || "true",
            ) === false,
    );
    await page.locator("#native-mute").click();
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "toggle-mute",
        ),
    );
    await page.locator("#native-seek").evaluate((input) => {
        input.value = "50";
        input.dispatchEvent(new Event("input", { bubbles: true }));
        input.dispatchEvent(new Event("change", { bubbles: true }));
    });
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "seek-absolute" &&
                call.args?.value === 50,
        ),
    );
    await page.locator("#native-volume").evaluate((input) => {
        input.value = "35";
        input.dispatchEvent(new Event("change", { bubbles: true }));
    });
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_control" &&
                call.args?.action === "set-volume" &&
                call.args?.value === 35,
        ),
    );
    await page.locator("#native-fullscreen").click();
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_set_fullscreen" &&
                call.args?.enabled === true,
        ),
    );
    if (
        !(await page.evaluate(() =>
            document.body.classList.contains("native-player-fullscreen"),
        ))
    ) {
        failures.push(
            "[windows-player-fullscreen] classe de tela cheia não foi ativada",
        );
    }
    await page.locator("#native-fullscreen").click();
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_set_fullscreen" &&
                call.args?.enabled === false,
        ),
    );
    if (
        await page.evaluate(() =>
            document.body.classList.contains("native-player-fullscreen"),
        )
    ) {
        failures.push(
            "[windows-player-fullscreen] classe de tela cheia não foi removida",
        );
    }

    await page.mouse.move(640, 360);
    await page.waitForFunction(
        () => document.body.classList.contains("native-controls-idle"),
        null,
        { timeout: 5000 },
    );
    await page.waitForFunction(() =>
        window.__calls.some(
            (call) =>
                call.cmd === "player_set_geometry" &&
                Array.isArray(call.args?.cutouts) &&
                call.args.cutouts.length === 0,
        ),
    );
    await page.waitForTimeout(220);
    const hiddenControls = await page.evaluate(() => ({
        visibility: getComputedStyle(document.querySelector("#native-controls"))
            .visibility,
        geometry: window.__calls
            .filter((call) => call.cmd === "player_set_geometry")
            .at(-1)?.args,
    }));
    if (hiddenControls.visibility !== "hidden")
        failures.push(
            "[windows-player-auto-hide] barra não desapareceu após inatividade",
        );
    if (hiddenControls.geometry?.cutouts?.length)
        failures.push(
            "[windows-player-auto-hide] superfície nativa ainda reserva recortes para controles ocultos",
        );
    await page.mouse.move(660, 360);
    await page.waitForFunction(
        () => !document.body.classList.contains("native-controls-idle"),
    );
    await page.waitForFunction(() => {
        const geometry = window.__calls
            .filter((call) => call.cmd === "player_set_geometry")
            .at(-1)?.args;
        return Array.isArray(geometry?.cutouts) && geometry.cutouts.length > 0;
    });
    await page.waitForTimeout(220);
    if (await page.locator("#native-controls").isHidden())
        failures.push(
            "[windows-player-auto-hide] barra não reapareceu ao mover o mouse",
        );

    await page.locator("#close-player").click();
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "player_close"),
    );
    await page.evaluate(() =>
        window.__finishNativePlayer?.({ positionMs: 1000, durationMs: 5000 }),
    );
    await page.locator("#player").waitFor({ state: "hidden" });
    await page.close();
}

async function checkWindowsNativePlayerSerialization() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
        userAgent:
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36",
    });
    await page.addInitScript(
        `window.__holdNativePlayer = true; ${fixturesWithConsent}`,
    );
    await page.goto(`${base}/#/detail/movie/tt1`);
    await page.locator(".stream").waitFor({ state: "visible" });
    await page.locator(".stream").click();
    await page.waitForFunction(
        () =>
            window.__calls.filter((call) => call.cmd === "player_play")
                .length === 1,
    );
    await page.waitForFunction(
        () => typeof window.__eventListeners["player-state"] === "function",
    );

    // Trigger a second request while the first native session is still unresolved.
    await page.evaluate(() => {
        window.__secondNativePlayback = window.play(
            {
                name: "Fonte do segundo título",
                title: "720p",
                url: "https://stream.test/second.mp4",
                mimeType: "video/mp4",
            },
            "Segundo título",
            "tt-second",
            { id: "tt-second", type: "movie", name: "Segundo título" },
            [],
        );
    });
    await page.waitForFunction(
        () =>
            window.__calls.filter((call) => call.cmd === "skip_segments")
                .length >= 2,
    );
    const overlappingStarts = await page.evaluate(
        () =>
            window.__calls.filter((call) => call.cmd === "player_play").length,
    );
    if (overlappingStarts !== 1) {
        failures.push(
            "[windows-player-session] uma segunda reprodução nativa foi iniciada antes do término da primeira",
        );
    }

    await page.evaluate(() =>
        window.__finishNativePlayer?.({ positionMs: 5000, durationMs: 10000 }),
    );
    await page.waitForFunction(
        () =>
            window.__calls.filter((call) => call.cmd === "player_play")
                .length === 2,
    );
    await page.waitForFunction(
        () => typeof window.__eventListeners["player-state"] === "function",
    );
    try {
        await page.waitForFunction(() => {
            const player = document.querySelector("#player");
            return (
                document.querySelector("#player-title")?.textContent ===
                    "Segundo título" &&
                player &&
                !player.classList.contains("hidden") &&
                history.state?.player === true
            );
        });
    } catch {
        failures.push(
            "[windows-player-session] a limpeza da sessão antiga alterou o título, ocultou o player ou removeu seu estado de histórico",
        );
    }
    await page.evaluate(() =>
        window.__finishNativePlayer?.({ positionMs: 7000, durationMs: 10000 }),
    );
    await page.locator("#player").waitFor({ state: "hidden" });
    await page.close();
}

async function checkWindowsOverlayFailureKeepsPlayback() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
        userAgent:
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36",
    });
    await page.addInitScript(`window.__holdNativePlayer = true;
    window.__rejectNativeGeometry = true; ${fixturesWithConsent}`);
    await page.goto(`${base}/#/detail/movie/tt1`);
    await page.locator(".stream").waitFor({ state: "visible" });
    await page.locator(".stream").click();
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "player_play"),
    );
    await page.waitForFunction(() =>
        document.body.innerText.includes("controles nativos do mpv"),
    );
    if (await page.locator("#player").isHidden())
        failures.push(
            "[windows-player-overlay-failure] falha na sobreposição encerrou ou ocultou o vídeo",
        );
    if (
        await page.evaluate(() =>
            window.__calls.some((call) => call.cmd === "player_close"),
        )
    )
        failures.push(
            "[windows-player-overlay-failure] player_close foi chamado apenas por falha da sobreposição",
        );
    await page.locator("#close-player").click();
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "player_close"),
    );
    await page.evaluate(() =>
        window.__finishNativePlayer?.({ positionMs: 1000, durationMs: 5000 }),
    );
    await page.locator("#player").waitFor({ state: "hidden" });
    await page.close();
}

async function checkWindowsPlayerFailure() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
        userAgent:
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36",
    });
    await page.addInitScript(fixturesWithConsent);
    await page.addInitScript(() => {
        window.__rejectNativePlayer = true;
    });
    await page.goto(`${base}/#/detail/movie/tt1`);
    await page.locator(".stream").waitFor({ state: "visible" });
    await page.locator(".stream").click();
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "player_play"),
    );
    const result = await page.evaluate(() => ({
        htmlSource:
            document.querySelector("video")?.currentSrc ||
            document.querySelector("video")?.src ||
            "",
        text: document.body.innerText,
    }));
    if (result.htmlSource)
        failures.push(
            "[windows-player-failure] fallback HTML5 indevido após falha do mpv",
        );
    if (!result.text.includes("falha mpv simulada"))
        failures.push(
            "[windows-player-failure] motivo real da falha do mpv não foi exibido",
        );
    await page.close();
}

async function checkUntrustedMetadataEscaping() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    const payload = "<img src=x onerror=alert(1)>";
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.addInitScript(fixturesWithConsent);
    await page.addInitScript((value) => {
        window.__maliciousMetaName = value;
    }, payload);
    await page.goto(`${base}/#/detail/movie/tt1`);
    await page.waitForFunction(() =>
        document.querySelector("#view")?.textContent.includes("onerror"),
    );
    const result = await page.evaluate(() => ({
        injected: document.querySelector("#view img[onerror]") !== null,
        literal: document
            .querySelector("#view")
            ?.textContent.includes("<img src=x onerror=alert(1)>"),
    }));
    if (result.injected)
        failures.push(
            "[security-xss] metadado de addon foi interpretado como HTML executável",
        );
    if (!result.literal)
        failures.push(
            "[security-xss] metadado não foi preservado como texto escapado",
        );
    if (errors.length)
        failures.push(...errors.map((e) => `[security-xss] ${e}`));
    await page.close();
}

async function checkBackupImport() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.addInitScript(fixturesWithConsent);
    await page.goto(`${base}/#/library`);
    await page.waitForTimeout(200);
    const valid = JSON.stringify({
        app: "CineHub",
        version: 1,
        exportedAt: "2026-11-18T00:00:00.000Z",
        favs: [
            {
                id: "backup:movie",
                type: "movie",
                name: "Backup de teste",
                poster: "",
                releaseInfo: "",
            },
        ],
        progress: {
            "backup:movie": {
                t: 30,
                duration: 100,
                updated: 10,
                name: "Backup de teste",
            },
        },
    });
    await page.locator("#import-file").setInputFiles({
        name: "backup.json",
        mimeType: "application/json",
        buffer: Buffer.from(valid),
    });
    await page.waitForFunction(() =>
        document
            .querySelector("#toast")
            ?.textContent.includes("Dados importados."),
    );
    const saved = await page.evaluate(() => ({
        favs: JSON.parse(localStorage.getItem("favs") || "[]"),
        progress: JSON.parse(localStorage.getItem("progress") || "{}"),
    }));
    if (!saved.favs.some((item) => item.id === "backup:movie"))
        errors.push("[backup] favorito não foi persistido após importação");
    if (saved.progress["backup:movie"]?.t !== 30)
        errors.push("[backup] progresso não foi persistido após importação");

    const invalid = JSON.stringify({
        app: "CineHub",
        version: 999,
        favs: [],
        progress: {},
    });
    await page.locator("#import-file").setInputFiles({
        name: "backup-invalido.json",
        mimeType: "application/json",
        buffer: Buffer.from(invalid),
    });
    await page.waitForFunction(() =>
        document
            .querySelector("#toast")
            ?.textContent.includes("Não consegui importar:"),
    );
    const afterInvalid = await page.evaluate(() => ({
        favs: JSON.parse(localStorage.getItem("favs") || "[]"),
        progress: JSON.parse(localStorage.getItem("progress") || "{}"),
    }));
    if (JSON.stringify(afterInvalid) !== JSON.stringify(saved))
        errors.push("[backup] backup inválido alterou os dados existentes");
    await page.close();
    if (errors.length) failures.push(...errors);
}

async function checkBillboardAndSeriesFocus() {
    const billboardPage = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    const startupErrors = [];
    billboardPage.on("pageerror", (error) => startupErrors.push(error.message));
    billboardPage.on("console", (message) => {
        if (message.type() === "error") startupErrors.push(message.text());
    });
    await billboardPage.addInitScript(fixturesWithConsent);
    await billboardPage.goto(`${base}/#/`);
    const toggle = billboardPage.locator("#billboard .billboard-toggle");
    try {
        await toggle.waitFor({ state: "visible", timeout: 8000 });
    } catch (error) {
        const state = await billboardPage.evaluate(() => ({
            hash: location.hash,
            readyState: document.readyState,
            viewText:
                document.querySelector("#view")?.innerText?.slice(0, 600) || "",
            viewHtml:
                document.querySelector("#view")?.innerHTML?.slice(0, 1800) ||
                "",
            calls: (window.__calls || []).slice(-20),
            hasCineHubLib: Boolean(window.CineHubLib),
            scripts: Array.from(document.scripts)
                .map((script) => script.src)
                .filter(Boolean),
            mainContent: Boolean(document.querySelector("#main-content")),
        }));
        throw new Error(
            `[web-startup] Billboard não foi montado. Estado: ${JSON.stringify(state)}. Erros: ${startupErrors.join(" | ")}. Causa: ${error.message}`,
        );
    }
    const activeSlide = billboardPage.locator(
        "#billboard .billboard-slide.is-active",
    );
    const primaryAction = activeSlide.locator(".btn-light");
    if (!(await primaryAction.textContent())?.includes("Assistir agora"))
        failures.push("[UX] CTA principal do destaque não está disponível");
    if (!(await primaryAction.getAttribute("href"))?.startsWith("#/detail/"))
        failures.push("[UX] CTA do destaque não abre a página de detalhes");
    const certification = await activeSlide
        .locator(".billboard-certification")
        .textContent();
    if (!certification?.includes("12")) {
        failures.push(
            "[UX] classificação indicativa não foi exibida no destaque",
        );
    }
    const rating = await activeSlide.locator(".billboard-rating").textContent();
    if (!rating?.includes("8.4")) {
        failures.push("[UX] nota IMDb não foi exibida no destaque");
    }
    if ((await activeSlide.locator(".billboard-genre").count()) !== 3) {
        failures.push("[UX] gêneros do destaque não foram renderizados");
    }
    const logo = activeSlide.locator(".billboard-logo");
    await logo.waitFor({ state: "attached" });
    await billboardPage.waitForFunction(() =>
        document
            .querySelector(
                "#billboard .billboard-slide.is-active .billboard-logo",
            )
            ?.getAttribute("src")
            ?.includes("/image/"),
    );
    const logoSource = await logo.getAttribute("src");
    if (!logoSource?.includes("/image/")) {
        failures.push(
            "[UX] logo do addon não foi restaurado após validação pelo proxy de imagens",
        );
    }
    await toggle.click();
    if (
        (await toggle.getAttribute("aria-pressed")) !== "true" ||
        (await toggle.textContent())?.trim() !== "Retomar"
    )
        failures.push("[UX] botão não pausou ou não anunciou o estado");
    await toggle.click();
    if ((await toggle.getAttribute("aria-pressed")) !== "false")
        failures.push("[UX] botão não retomou a rotação");
    await billboardPage.close();

    // A rota de série é exercitada em um contexto limpo para que o teste de foco
    // não dependa do timer/estado de interação do destaque da Home.
    const seriesPage = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    const seriesPageErrors = [];
    seriesPage.on("pageerror", (error) => seriesPageErrors.push(error.message));
    seriesPage.on("console", (message) => {
        if (message.type() === "error") seriesPageErrors.push(message.text());
    });
    await seriesPage.addInitScript(fixturesWithConsent);
    await seriesPage.goto(`${base}/#/detail/series/series-test`);
    await seriesPage.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "meta" && call.args?.id === "series-test",
            ),
        null,
        { timeout: 8000 },
    );
    const watch = seriesPage.locator('.watch[data-watch="episode-1"]');
    const watchVisible = await watch.isVisible().catch(() => false);
    if (!watchVisible) {
        const renderState = await seriesPage.evaluate(() => ({
            hash: location.hash,
            userAgent: navigator.userAgent,
            title: document.title,
            viewText:
                document.querySelector("#view")?.innerText?.slice(0, 800) || "",
            viewHtml:
                document.querySelector("#view")?.innerHTML?.slice(0, 2400) ||
                "",
            hasCineHubLib: Boolean(window.CineHubLib),
            isSeriesLike: window.CineHubLib?.isSeriesLike?.("series") ?? null,
            metaCalls: window.__calls
                .filter((call) => call.cmd === "meta")
                .map((call) => ({
                    args: call.args,
                    result: window.__lastMetaResult || null,
                })),
        }));
        throw new Error(
            `[UX] série não renderizou o controle de episódio: ${JSON.stringify({ renderState, pageErrors: seriesPageErrors })}`,
        );
    }
    await watch.click();
    if (
        (await seriesPage.evaluate(
            () => document.activeElement?.dataset.watch,
        )) !== "episode-1"
    )
        failures.push("[UX] marcar episódio como assistido perdeu o foco");
    await seriesPage.locator('.seasons .chip[data-s="2"]').click();
    if (
        (await seriesPage.evaluate(() => document.activeElement?.dataset.s)) !==
        "2"
    )
        failures.push("[UX] trocar temporada perdeu o foco");
    await seriesPage.close();
}

async function checkExpandableCatalogPreviews() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await page.addInitScript(fixturesWithConsent);
    await page.addInitScript(() => {
        const nativeMatchMedia = window.matchMedia.bind(window);
        window.matchMedia = (query) => {
            const mediaQuery = nativeMatchMedia(query);
            if (query !== "(hover: hover) and (pointer: fine)") {
                return mediaQuery;
            }
            return new Proxy(mediaQuery, {
                get(target, property, receiver) {
                    if (property === "matches") return true;
                    return Reflect.get(target, property, receiver);
                },
            });
        };
    });
    await page.goto(`${base}/#/`);
    // O primeiro cartão visual pode variar com fileiras de progresso/biblioteca.
    // Selecione o ID conhecido pelo fixture para validar especificamente o meta lazy.
    const firstCard = page.locator('#view .card[data-meta-id="ttcatalog0"]');
    await firstCard.waitFor({ state: "visible", timeout: 8000 });
    await firstCard.hover();
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (entry) =>
                    entry.cmd === "meta" &&
                    entry.args?.id === "ttcatalog0" &&
                    entry.args?.kind === "movie",
            ),
        null,
        { timeout: 5000 },
    );
    const preview = page.locator("body > .card-preview");
    await preview.waitFor({ state: "visible", timeout: 5000 });
    if (!(await preview.innerText()).includes("2026"))
        failures.push("[hover-card] ano não foi exibido na prévia");
    if (!(await preview.innerText()).includes("8.4"))
        failures.push("[hover-card] nota IMDb não foi exibida na prévia");
    if (!(await preview.innerText()).includes("Ação"))
        failures.push("[hover-card] gêneros não foram exibidos na prévia");
    if (!(await preview.innerText()).includes("aventura de teste"))
        failures.push("[hover-card] descrição não foi exibida na prévia");
    const trailer = preview.locator(".card-preview-video iframe");
    await trailer.waitFor({ state: "attached", timeout: 5000 });
    const trailerSrc = await trailer.getAttribute("src");
    if (
        !trailerSrc?.startsWith("https://www.youtube-nocookie.com/embed/") ||
        !trailerSrc.includes("mute=1")
    )
        failures.push(
            "[hover-card] trailer não foi carregado em modo sem som e com domínio privacy-enhanced",
        );
    await page.mouse.move(5, 5);
    await trailer.waitFor({ state: "detached", timeout: 3000 });
    if ((await firstCard.getAttribute("aria-expanded")) !== "false")
        failures.push("[hover-card] cartão não fechou ao sair do pôster");

    const noTrailerCard = page.locator("#view .card").nth(1);
    await noTrailerCard.hover();
    await page
        .locator("body > .card-preview")
        .waitFor({ state: "visible", timeout: 5000 });
    if (
        await page
            .locator("body > .card-preview .card-preview-video iframe")
            .count()
    )
        failures.push(
            "[hover-card] fallback sem trailer criou um iframe indevido",
        );
    await page.close();
}

async function checkLegacyWebNavigationHydratesDesktopShell() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.addInitScript(fixturesWithConsent);
    await page.goto(`${base}/#/`);

    const beforeNavigation = await page.evaluate(() => {
        const skipLink = document.querySelector(".skip-link");
        const sidebar = document.querySelector(".sidebar");
        const mainContent = document.querySelector("#main-content");
        const navigation = document.querySelector("#nav-main");
        const links = Array.from(
            document.querySelectorAll("#nav-main [data-nav]"),
        );
        const isVisible = (element) => {
            if (!element) return false;
            const style = getComputedStyle(element);
            const rect = element.getBoundingClientRect();
            return (
                style.display !== "none" &&
                style.visibility !== "hidden" &&
                rect.width > 0 &&
                rect.height > 0
            );
        };
        return {
            navigationMounted: Boolean(skipLink && sidebar && navigation),
            insertedBeforeMain: Boolean(
                skipLink &&
                    sidebar &&
                    mainContent &&
                    skipLink.nextElementSibling === sidebar &&
                    sidebar.nextElementSibling === mainContent,
            ),
            links: links.map((link) => link.dataset.nav),
            sidebarVisible: isVisible(sidebar),
            linksVisible: links.length > 0 && links.every(isVisible),
            obsoleteToggleRemoved:
                document.querySelector("#toggle-sidebar") === null,
        };
    });
    const expectedLinks = [
        "home",
        "movies",
        "series",
        "animes",
        "search",
        "library",
        "settings",
        "addons",
    ];
    if (
        !beforeNavigation.navigationMounted ||
        !beforeNavigation.insertedBeforeMain ||
        JSON.stringify(beforeNavigation.links) !==
            JSON.stringify(expectedLinks) ||
        !beforeNavigation.sidebarVisible ||
        !beforeNavigation.linksVisible ||
        !beforeNavigation.obsoleteToggleRemoved
    ) {
        failures.push(
            "[legacy-web-navigation] shell desktop não foi hidratado corretamente: " +
                JSON.stringify(beforeNavigation),
        );
    }

    await page.locator('#nav-main [data-nav="movies"]').click();
    await page.waitForFunction(() => location.hash === "#/movies");
    if ((await page.evaluate(() => location.hash)) !== "#/movies") {
        failures.push(
            "[legacy-web-navigation] destino Filmes não foi aberto pela navegação desktop",
        );
    }
    if (errors.length) {
        failures.push(
            ...errors.map(
                (error) =>
                    "[legacy-web-navigation] erro na inicialização desktop: " +
                    error,
            ),
        );
    }
    await page.close();
}

async function checkAddonAccessibilityAndOnboarding() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await page.addInitScript(fixturesWithConsent);
    await page.goto(`${base}/#/addons`);
    const community = page.locator("#community-tab");
    const installed = page.locator("#installed-tab");
    await community.waitFor({ state: "visible", timeout: 8000 });
    const initial = await page.evaluate(() => ({
        communityControls: document
            .querySelector("#community-tab")
            ?.getAttribute("aria-controls"),
        installedControls: document
            .querySelector("#installed-tab")
            ?.getAttribute("aria-controls"),
        communityLabel: document
            .querySelector("#community-panel")
            ?.getAttribute("aria-labelledby"),
        installedLabel: document
            .querySelector("#installed-panel")
            ?.getAttribute("aria-labelledby"),
        selected: document.querySelector('[role="tab"][aria-selected="true"]')
            ?.id,
        manualGuide:
            document.querySelector(".addon-install-guide")?.textContent || "",
    }));
    if (
        initial.communityControls !== "community-panel" ||
        initial.communityLabel !== "community-tab"
    )
        failures.push(
            "[addons] aba Comunidade sem associação ARIA bidirecional",
        );
    if (
        initial.installedControls !== "installed-panel" ||
        initial.installedLabel !== "installed-tab"
    )
        failures.push(
            "[addons] aba Instalados sem associação ARIA bidirecional",
        );
    if (initial.selected !== "community-tab")
        failures.push("[addons] aba inicial não está selecionada");
    if (
        !initial.manualGuide.includes("manifest.json") ||
        !initial.manualGuide.includes("Instalados")
    )
        failures.push("[addons] orientação de instalação manual incompleta");
    await community.focus();
    await page.keyboard.press("ArrowRight");
    if (
        (await page.evaluate(() => document.activeElement?.id)) !==
        "installed-tab"
    )
        failures.push("[addons] ArrowRight não moveu foco para Instalados");
    if ((await installed.getAttribute("aria-selected")) !== "true")
        failures.push("[addons] ArrowRight não selecionou Instalados");
    await page.keyboard.press("Home");
    if (
        (await page.evaluate(() => document.activeElement?.id)) !==
        "community-tab"
    )
        failures.push("[addons] Home não retornou foco à primeira aba");
    await page.close();
}

async function checkHdrStreamFilterRendersFilteredRows() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await page.addInitScript(`window.__streamListForTest = [
        { name: "HDR 4K", title: "Filme 4K HDR10+", url: "https://stream.test/hdr-4k.mkv", mimeType: "video/x-matroska" },
        { name: "Dolby Vision", title: "Filme 1080p Dolby Vision", url: "https://stream.test/dv.mkv", mimeType: "video/x-matroska" },
        { name: "SDR 1080p", title: "Filme 1080p SDR", url: "https://stream.test/sdr-1080p.mp4", mimeType: "video/mp4" },
        { name: "SDR 720p", title: "Filme 720p SDR", url: "https://stream.test/sdr-720p.mp4", mimeType: "video/mp4" },
    ];
    ${fixturesWithConsent}`);
    await page.goto(`${base}/#/detail/movie/tt1`);
    const rows = page.locator("#view .stream");
    await rows.first().waitFor({ state: "visible" });
    const hdr = page.locator(
        '.stream-bar button[data-group="hdr"][data-value="HDR"]',
    );
    await hdr.click();
    if ((await rows.count()) !== 2)
        failures.push("[HDR] filtro não removeu visualmente os streams SDR");
    if (!(await page.locator(".stream-bar").innerText()).includes("2 de 4"))
        failures.push("[HDR] contagem não refletiu os streams visíveis");
    if (await page.locator("#view .stream").filter({ hasText: "SDR" }).count())
        failures.push("[HDR] stream SDR permaneceu na lista após filtrar HDR");
    await page
        .locator('.stream-bar button[data-group="quality"][data-value="720p"]')
        .click();
    if ((await rows.count()) !== 0)
        failures.push(
            "[HDR] combinação sem resultados não limpou as linhas antigas",
        );
    if (!(await page.locator(".stream-bar").innerText()).includes("0 de 4"))
        failures.push("[HDR] contagem do estado vazio não corresponde a zero");
    if (
        !(await page.locator("#view").innerText()).includes(
            "Nenhuma fonte corresponde",
        )
    )
        failures.push("[HDR] estado vazio não foi apresentado");
    await page
        .locator("#view button")
        .filter({ hasText: "Limpar filtros e mostrar todas" })
        .click();
    if ((await rows.count()) !== 4)
        failures.push("[HDR] limpar filtros não restaurou todas as fontes");
    if (!(await page.locator(".stream-bar").innerText()).includes("4 fontes"))
        failures.push("[HDR] contagem não foi restaurada após limpar filtros");

    await page
        .locator('.stream-bar button[data-group="hdr"][data-value="Sem HDR"]')
        .click();
    if ((await rows.count()) !== 2)
        failures.push("[HDR] filtro Sem HDR não manteve apenas fontes SDR");
    if (
        await page
            .locator("#view .stream")
            .filter({ hasText: /HDR|Dolby Vision/i })
            .count()
    ) {
        failures.push(
            "[HDR] fonte HDR permaneceu na lista após selecionar Sem HDR",
        );
    }
    if (!(await page.locator(".stream-bar").innerText()).includes("2 de 4"))
        failures.push("[HDR] contagem não refletiu a seleção Sem HDR");

    await page.locator('.stream-bar button[data-reset="1"]').click();
    if ((await rows.count()) !== 4)
        failures.push("[HDR] limpar Sem HDR não restaurou todas as fontes");
    await page.close();
}

async function checkSourceStreamFilterRendersFilteredRows() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await page.addInitScript(`window.__streamListForTest = [
        {
            name: "Remux",
            title: "Filme 4K REMUX HDR10+",
            url: "https://stream.test/remux.mkv",
        },
        {
            name: "BluRay",
            title: "Filme 1080p Blu-ray",
            url: "https://stream.test/bluray.mkv",
        },
        {
            name: "WEB-DL",
            title: "Filme 1080p WEB-DL",
            url: "https://stream.test/webdl.mp4",
        },
        {
            name: "WEBRip",
            title: "Filme 720p WEBRip",
            url: "https://stream.test/webrip.mp4",
        },
        {
            name: "Sem origem",
            title: "Filme 1080p",
            url: "https://stream.test/unknown.mp4",
        },
    ];
    ${fixturesWithConsent}`);
    await page.goto(`${base}/#/detail/movie/tt1`);
    const rows = page.locator("#view .stream");
    await rows.first().waitFor({ state: "visible" });
    await page
        .locator('.stream-bar button[data-group="source"][data-value="WEB-DL"]')
        .click();
    if (
        (await rows.count()) !== 1 ||
        !(await rows.first().innerText()).includes("WEB-DL")
    )
        failures.push("[origem] filtro WEB-DL não restringiu a lista visível");
    if (!(await page.locator(".stream-bar").innerText()).includes("1 de 5"))
        failures.push("[origem] contagem não refletiu o filtro aplicado");
    await page
        .locator('.stream-bar button[data-group="hdr"][data-value="Sem HDR"]')
        .click();
    if ((await rows.count()) !== 1)
        failures.push(
            "[origem] combinação com HDR alterou incorretamente a seleção WEB-DL",
        );
    await page.locator('.stream-bar button[data-reset="1"]').click();
    if ((await rows.count()) !== 5)
        failures.push("[origem] limpar filtros não restaurou todas as fontes");
    await page.close();
}

async function checkHomeCustomizationPersistsCatalogRows() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await page.addInitScript(fixturesWithConsent);
    await page.route("https://**/*", (route) =>
        route.fulfill({ status: 204, body: "" }),
    );
    await page.goto(base);
    await page.locator("#home-customize").waitFor({ state: "visible" });
    await page.locator(".row").first().waitFor({ state: "visible" });
    const customizeButton = page.locator("#home-customize");
    await customizeButton.focus();
    await page.keyboard.press("Enter");
    const entries = page.locator(".home-customize-item");
    if ((await entries.count()) < 2) {
        failures.push("[home] editor não recebeu as fileiras dos catálogos");
        await page.close();
        return;
    }
    await entries.nth(0).locator("input").fill("Minha fileira");
    await entries
        .nth(0)
        .locator(".home-customize-controls button")
        .nth(1)
        .click();
    await entries
        .nth(0)
        .locator(".home-customize-controls button")
        .nth(2)
        .click();
    const saveButton = page.getByRole("button", { name: "Salvar alterações" });
    await saveButton.focus();
    await page.keyboard.press("Enter");
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "save_home_preferences"),
    );
    const saved = await page.evaluate(
        () =>
            window.__calls.findLast(
                (call) => call.cmd === "save_home_preferences",
            )?.args?.preferences,
    );
    if (!saved || saved.rows.length < 2)
        failures.push("[home] preferências não foram enviadas ao backend");
    if (
        saved?.rows[1]?.title !== "Minha fileira" ||
        saved?.rows[1]?.order !== 1
    )
        failures.push(
            "[home] renomear/reordenar fileiras não foi persistido corretamente",
        );
    if (saved?.rows[0]?.hidden !== true)
        failures.push("[home] ocultação de fileira não foi persistida");
    if (!(await page.locator(".home-customize-panel").isHidden()))
        failures.push("[home] editor não fechou após salvar");
    await page.close();
}

async function checkCinematicIntroAndSoundPreferences() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await page.addInitScript(
        `localStorage.setItem("cinehubTelemetryConsent", "false"); ${fixtures}`,
    );
    await page.goto(base);
    const intro = page.locator(".cinematic-intro");
    await intro.waitFor({ state: "visible" });
    if (!(await page.locator("#intro-skip").isVisible()))
        failures.push("[intro] botão para pular a abertura não foi exibido");
    await page.locator("#intro-enable-sound").click();
    if (
        (await page.evaluate(() => localStorage.getItem("introSound"))) !==
        "true"
    )
        failures.push("[intro] ativação do som não foi persistida localmente");
    await page.keyboard.press("Escape");
    await intro.waitFor({ state: "detached" });
    await page.locator('[data-nav="settings"]').click();
    await page.locator("#cinematic-intro-pref").waitFor({ state: "visible" });
    const defaults = await page.evaluate(() => ({
        intro: document.querySelector("#cinematic-intro-pref").checked,
        introSound: document.querySelector("#intro-sound-pref").checked,
        navigationSounds: document.querySelector("#navigation-sounds-pref")
            .checked,
    }));
    if (!defaults.intro || !defaults.introSound || defaults.navigationSounds)
        failures.push(
            "[intro] preferências padrão ou persistidas não correspondem ao esperado",
        );
    await page.locator("#cinematic-intro-pref").uncheck();
    await page.locator("#intro-sound-pref").uncheck();
    await page.locator("#navigation-sounds-pref").check();
    const saved = await page.evaluate(() => ({
        intro: JSON.parse(localStorage.getItem("cinematicIntro")),
        introSound: JSON.parse(localStorage.getItem("introSound")),
        navigationSounds: JSON.parse(localStorage.getItem("navigationSounds")),
    }));
    if (
        saved.intro !== false ||
        saved.introSound !== false ||
        saved.navigationSounds !== true
    )
        failures.push(
            "[intro] alterações das preferências não foram salvas no armazenamento local",
        );
    await page.close();

    const disabled = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await disabled.addInitScript(
        `localStorage.setItem("cinehubTelemetryConsent", "false"); localStorage.setItem("cinematicIntro", "false"); ${fixtures}`,
    );
    await disabled.goto(base);
    await disabled.waitForTimeout(150);
    if (await disabled.locator(".cinematic-intro").count())
        failures.push("[intro] abertura foi exibida mesmo após ser desativada");
    await disabled.close();
}

async function checkWatchButtonNavigatesToStreamOptions() {
    const page = await browser.newPage({
        viewport: { width: 360, height: 800 },
    });
    await page.addInitScript(`window.__streamForTest = {
    name: 'Torrentio',
    title: '1080p · Português',
    infoHash: '0123456789abcdef0123456789abcdef01234567',
  };
  ${fixturesWithConsent}`);
    await page.goto(`${base}/#/detail/movie/tt1`);
    await page.locator(".stream").waitFor({ state: "visible" });
    await page.locator(".primary-play").click();
    const result = await page.evaluate(() => ({
        focusedStream: document.activeElement?.classList.contains("stream"),
        streamName:
            document.activeElement?.querySelector("strong")?.textContent,
        playbackStarted: window.__calls.some((call) =>
            [
                "player_play",
                "plugin:exoplayer|play",
                "media_proxy_url",
            ].includes(call.cmd),
        ),
        label: document
            .querySelector(".primary-play")
            ?.getAttribute("aria-label"),
    }));
    if (!result.focusedStream)
        failures.push(
            "[assistir] botão não moveu o foco para a primeira opção de fonte",
        );
    if (result.streamName !== "Torrentio")
        failures.push("[assistir] foco não chegou à opção Torrentio esperada");
    if (result.playbackStarted)
        failures.push(
            "[assistir] botão iniciou reprodução automaticamente em vez de mostrar as opções",
        );
    if (result.label !== "Ir para as opções de reprodução")
        failures.push(
            "[assistir] botão não expõe rótulo acessível de navegação",
        );
    await page.close();
}

try {
    await checkBillboardAndSeriesFocus();
    await checkExpandableCatalogPreviews();
    await checkLegacyWebNavigationHydratesDesktopShell();
    await checkAddonAccessibilityAndOnboarding();
    await checkHomeCustomizationPersistsCatalogRows();
    await checkCinematicIntroAndSoundPreferences();
    await checkWatchButtonNavigatesToStreamOptions();
    await checkHdrStreamFilterRendersFilteredRows();
    await checkSourceStreamFilterRendersFilteredRows();
    await checkTelemetryConsent();
    await check({ width: 360, height: 800 }, "celular");
    await check({ width: 1280, height: 800 }, "desktop");
    await checkBackupImport();
    await checkUntrustedMetadataEscaping();
    await checkWindowsPlayer();
    await checkWindowsNativeOverlayClose();
    await checkWindowsNativePlayerSerialization();
    await checkWindowsOverlayFailureKeepsPlayback();
    await checkWindowsPlayerFailure();
} finally {
    await browser.close();
    server.close();
}
if (failures.length) {
    console.error("Falhas:\n- " + failures.join("\n- "));
    process.exit(1);
}
console.log(
    "Smoke test ok: rotas, acessibilidade e fluxos da interface web desktop/PWA.",
);
