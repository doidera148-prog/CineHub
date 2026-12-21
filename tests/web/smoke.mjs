// Teste de fumaça da interface: rotas, ações básicas e navegação de teclado/controle remoto.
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
const fixtures = `window.__calls=[];window.__eventListeners={};window.__emitTauriEvent=(name,payload)=>window.__eventListeners[name]?.({payload});window.__TAURI__={event:{listen:async(name,callback)=>{window.__eventListeners[name]=callback;return()=>delete window.__eventListeners[name];}},core:{invoke:async(cmd,args)=>{window.__calls.push({cmd,args});const metas=(n,p)=>Array.from({length:n},(_,i)=>({id:'tt'+p+i,type:'movie',name:p+' filme '+i,releaseInfo:'2026',poster:'https://images.test/poster-'+p+'-'+i+'.jpg',description:'Uma aventura de teste para a prévia do cartão.',...(['home','catalog'].includes(p)&&i<2?{background:'https://images.test/home-feature-'+i+'.jpg'}:{}),logo:'https://images.test/title-logo.png',certification:'12',imdbRating:'8.4',genres:['Ação','Aventura','Drama'],}));switch(cmd){case'plugin:exoplayer|open_compose_session':if(window.__rejectComposeSession)throw Error('falha Compose simulada');return{sessionId:'session_0123456789'};case'plugin:exoplayer|update_compose_session':return{};case'home_catalogs':return{rows:[{title:'Populares',addon:'Teste',transportUrl:'https://test.invalid/manifest.json',type:args.kind==='anime'?'series':args.kind,catalogId:'top'}]};case'home':return{rows:[{title:'Populares',addon:'Teste',transportUrl:'https://test.invalid/manifest.json',type:args.kind,catalogId:'top',metas:metas(20,'home')}]};case'search':return{rows:[]};case'catalog_page':return{metas:metas(20,'catalog')};case'image_proxy_urls':return Object.fromEntries((args.urls||[]).map((url,i)=>[url,'http://127.0.0.1:${server.address().port}/image/'+String(i).padStart(32,'0')]));case'get_home_preferences':return window.__homePreferences || {rows:[]};case'save_home_preferences':window.__homePreferences=args.preferences;return{};case'list_addons':return[];case'meta':return{meta:args.id==='series-test'?{id:args.id,type:'series',name:'Série teste',description:'Sinopse de série para contrato Compose.',releaseInfo:'2024',imdbRating:'8.7',genres:['Drama','Mistério'],videos:[{id:'episode-1',season:1,episode:1,title:'Episódio um'},{id:'episode-2',season:2,episode:1,title:'Episódio dois'}]}:{id:args.id,type:'movie',name:window.__maliciousMetaName || 'Título de teste',releaseInfo:'2026',imdbRating:'8.4',genres:['Ação','Aventura','Drama'],description:'Uma aventura de teste para a prévia do cartão.',...(args.id==='ttcatalog0'?{trailerStreams:[{ytId:'dQw4w9WgXcQ'}]}:{})}};case'streams':if(args.id==='tt2')throw Error('offline');return{streams:window.__streamListForTest || [window.__streamForTest || {name:'Fonte MP4 de teste',title:'1080p',url:'https://stream.test/sample.mp4',mimeType:'video/mp4'}],subtitles:[{lang:'pt',url:'https://subs.test/sample.vtt'}],errors:[]};case'media_proxy_url':return window.__preserveMediaUrl?args.url:'${base}/sample.mp4';case'subtitle':return'WEBVTT\\n\\n00:00:00.000 --> 00:00:01.000\\nLegenda de teste';case'skip_segments':return{segments:[]};case'plugin:exoplayer|open_compose_streams':return{selected:true,index:0,action:'play'};case'plugin:exoplayer|play':if(window.__rejectNativePlayer)throw Error('falha nativa simulada');return{positionMs:0,durationMs:0};case'player_play':if(window.__rejectNativePlayer)throw Error('falha mpv simulada');if(window.__holdNativePlayer)return new Promise(resolve=>{window.__finishNativePlayer=resolve});return{positionMs:0,durationMs:0};case'player_composition_enabled':return window.__compositionEnabled!==false;case'player_control':return{};case'player_set_fullscreen':return{};case'player_set_geometry':return window.__rejectNativeGeometry?false:true;case'player_close':return{};case'torrent_stats':return{active:true,state:'Live',downloadSpeedBytes:1250000,uploadSpeedBytes:64000,peers:8,peersSeen:14,downloadedBytes:500000000,totalBytes:1000000000,error:null};default:return{};}}}};`;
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

async function openAndroidComposeSourcePicker(page, beforeStreams = null) {
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    if (beforeStreams) await page.evaluate(beforeStreams);
    const detailAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 1,
            type: "detail_open",
            payload: { id: "tt1", kind: "movie", contentKind: "" },
        }),
    );
    if (!detailAccepted)
        throw new Error("Compose detail_open event was rejected");
    await page.waitForFunction(
        () => window.CineHubNative.currentScreen === "details",
        null,
        { timeout: 10_000 },
    );
    const streamsAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 2,
            type: "stream_select",
            payload: {
                action: "sources",
                id: "tt1",
                kind: "movie",
                contentKind: "",
            },
        }),
    );
    if (!streamsAccepted)
        throw new Error("Compose stream_select event was rejected");
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "streams" &&
                    JSON.parse(call.args?.payload || "{}").options?.length > 0,
            ),
        null,
        { timeout: 30_000 },
    );
}

async function pickAndroidComposeStream(page) {
    const accepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 3,
            type: "stream_pick",
            payload: { index: "0", action: "play" },
        }),
    );
    if (!accepted) throw new Error("Compose stream_pick event was rejected");
}

async function checkAndroidPlayer() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.addInitScript(fixturesWithConsent);
    await page.addInitScript(() => {
        Object.defineProperty(globalThis, "crypto", {
            configurable: true,
            value: undefined,
        });
    });
    await openAndroidComposeSourcePicker(page, () =>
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
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "compose_init_trace"),
    );
    const traceArgs = await page.evaluate(
        () =>
            window.__calls.find((call) => call.cmd === "compose_init_trace")
                ?.args,
    );
    if (
        !/^cinehub-[a-z0-9]+-[1-9a-z][a-z0-9]*$/.test(traceArgs?.traceId || "")
    ) {
        failures.push(
            "[compose-init] fallback sem crypto não gerou ID de rastreamento válido",
        );
    }
    // A seleção de fontes é alcançada pela mesma ponte usada pelos botões Compose:
    // Home -> detalhe -> fontes -> selecionar primeira fonte; nenhum hash Web é usado.
    await pickAndroidComposeStream(page);
    await page.waitForFunction(() =>
        window.__calls.some((call) => call.cmd === "plugin:exoplayer|play"),
    );
    const args = await page.evaluate(
        () =>
            window.__calls.find((call) => call.cmd === "plugin:exoplayer|play")
                ?.args,
    );
    if (args?.startMs !== 123000)
        failures.push(
            "[android-player] progresso salvo não foi enviado ao ExoPlayer para retomar",
        );
    if (
        !/^android-[a-z0-9]+-[1-9a-z][a-z0-9]*$/.test(
            args?.progressSessionId || "",
        )
    )
        failures.push(
            "[android-player] fallback sem crypto não gerou identificador de correlação válido",
        );
    const subtitles = JSON.parse(args?.subtitles || "[]");
    if (!Array.isArray(subtitles) || subtitles.length !== 1)
        failures.push(
            "[android-player] legenda externa não foi enviada ao ExoPlayer",
        );
    if (subtitles[0]?.language !== "pt" || subtitles[0]?.isDefault !== true)
        failures.push(
            "[android-player] idioma/preferência da legenda não foi preservado",
        );
    if (!subtitles[0]?.data?.length)
        failures.push(
            "[android-player] conteúdo VTT não foi codificado para o ExoPlayer",
        );
    if (args?.subtitlesDisabled !== false)
        failures.push(
            "[android-player] preferência padrão de legendas foi enviada incorretamente",
        );
    if (args?.subtitleLanguage !== "pt")
        failures.push(
            "[android-player] idioma de legenda preferido não foi enviado ao ExoPlayer",
        );
    if (errors.length)
        failures.push(...errors.map((e) => `[android-player] ${e}`));
    await page.close();
}

async function checkAndroidPlayerFallback() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.addInitScript(fixturesWithConsent);
    await page.addInitScript(() => {
        window.__rejectNativePlayer = true;
    });
    await openAndroidComposeSourcePicker(page);
    await pickAndroidComposeStream(page);
    await page.waitForFunction(
        () =>
            window.__calls.some((call) => call.cmd === "plugin:exoplayer|play"),
        null,
        { timeout: 30_000 },
    );
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "streams" &&
                    JSON.parse(call.args?.payload || "{}").message?.includes(
                        "ExoPlayer não conseguiu iniciar",
                    ),
            ),
        { timeout: 10_000 },
    );
    const result = await page.evaluate(() => ({
        nativeAttempted: window.__calls.some(
            (call) => call.cmd === "plugin:exoplayer|play",
        ),
        webPlayerVisible: !document
            .querySelector("#player")
            ?.classList.contains("hidden"),
        mediaProxy: window.__calls.some(
            (call) => call.cmd === "media_proxy_url",
        ),
        htmlVideoSource:
            document.querySelector("video")?.currentSrc ||
            document.querySelector("video")?.src ||
            "",
        nativeMessage:
            JSON.parse(
                window.__calls
                    .filter(
                        (call) =>
                            call.cmd ===
                                "plugin:exoplayer|update_compose_session" &&
                            call.args?.screen === "streams",
                    )
                    .at(-1)?.args?.payload || "{}",
            ).message || "",
        activeScreen: window.CineHubNative.currentScreen,
    }));
    if (!result.nativeAttempted)
        failures.push(
            "[android-player-failure] ExoPlayer nativo não foi tentado",
        );
    if (result.webPlayerVisible || result.htmlVideoSource)
        failures.push(
            "[android-player-failure] falha do ExoPlayer abriu o player HTML5 escondido",
        );
    if (!result.mediaProxy)
        failures.push(
            "[android-player-failure] fonte HTTP não passou pela validação/proxy antes do player",
        );
    if (!result.nativeMessage.includes("ExoPlayer não conseguiu iniciar"))
        failures.push(
            "[android-player-failure] a falha não retornou à seleção Compose com mensagem",
        );
    if (result.activeScreen !== "streams")
        failures.push(
            "[android-player-failure] a sessão Compose não retornou à lista de fontes",
        );
    if (errors.length)
        failures.push(...errors.map((e) => `[android-player-failure] ${e}`));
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

async function checkTv(viewport, label, deviceScaleFactor = 1) {
    const page = await browser.newPage({
        viewport,
        deviceScaleFactor,
        // Testa o layout 10-foot do frontend web em desktop; o Android de produção
        // usa a shell Compose e não deve validar a UI Web como fallback.
        userAgent:
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const tvPageErrors = [];
    page.on("pageerror", (error) => tvPageErrors.push(error.message));
    await page.addInitScript(() => {
        window.__tvShortcutKey = null;
        window.addEventListener(
            "keydown",
            (event) => {
                if (
                    event.key === "/" ||
                    event.code === "Slash" ||
                    event.keyCode === 191
                ) {
                    window.__tvShortcutKey = {
                        key: event.key,
                        code: event.code,
                        keyCode: event.keyCode,
                        shiftKey: event.shiftKey,
                        target: event.target?.id || event.target?.tagName || "",
                    };
                }
            },
            true,
        );
    });
    await page.addInitScript(fixturesWithConsent);
    await page.addInitScript(() => {
        const applyTvMode = () => {
            if (!document.documentElement || !document.body) return false;
            document.documentElement.classList.add("tv-mode");
            document.body.classList.add("tv-mode");
            const pixels = Math.max(screen.width || 0, screen.height || 0);
            if (pixels * Math.max(1, window.devicePixelRatio || 1) >= 3000) {
                document.documentElement.classList.add("tv-4k");
                document.body.classList.add("tv-4k");
            }
            return true;
        };
        if (!applyTvMode()) {
            // addInitScript executa antes da criação de <body>; aguarda o DOM pronto
            // em vez de observar document.documentElement enquanto ele ainda é null.
            document.addEventListener("DOMContentLoaded", applyTvMode, {
                once: true,
            });
        }
        const original = window.matchMedia.bind(window);
        window.matchMedia = (query) => {
            if (
                query.includes("(pointer: none)") ||
                query.includes("(hover: none)")
            ) {
                return {
                    matches: true,
                    media: query,
                    onchange: null,
                    addListener() {},
                    removeListener() {},
                    addEventListener() {},
                    removeEventListener() {},
                    dispatchEvent() {
                        return false;
                    },
                };
            }
            return original(query);
        };
    });
    await page.goto(`${base}/#/movies`);
    await page.waitForTimeout(350);
    if (
        !(await page
            .locator("body")
            .evaluate((el) => el.classList.contains("tv-mode")))
    )
        failures.push(`[${label}] interface dedicada não foi ativada`);
    const initialFocus = await page.evaluate(() => {
        const rect = document.activeElement?.getBoundingClientRect();
        return {
            insideContent: Boolean(
                document
                    .querySelector("#view")
                    ?.contains(document.activeElement),
            ),
            focusedSearch: document.activeElement?.id === "q",
            scrollY: window.scrollY,
            visible: Boolean(
                rect &&
                    rect.width > 0 &&
                    rect.height > 0 &&
                    rect.top >= 24 &&
                    rect.bottom <= innerHeight - 24,
            ),
        };
    });
    if (!initialFocus.insideContent)
        failures.push(
            `[${label}] foco inicial da TV não foi definido dentro do conteúdo`,
        );
    if (initialFocus.focusedSearch)
        failures.push(
            `[${label}] foco inicial foi enviado indevidamente para a busca superior`,
        );
    if (initialFocus.scrollY > 1)
        failures.push(
            `[${label}] foco inicial deslocou a página verticalmente (${initialFocus.scrollY.toFixed(1)}px)`,
        );
    if (!initialFocus.visible)
        failures.push(
            `[${label}] foco inicial não ficou visível dentro da viewport segura`,
        );
    const displayMode = await page.evaluate(() => ({
        tv4k: document.body.classList.contains("tv-4k"),
        screenPixels: Math.max(screen.width || 0, screen.height || 0),
        devicePixelRatio: Math.max(1, window.devicePixelRatio || 1),
    }));
    const shouldUse4k =
        displayMode.screenPixels * displayMode.devicePixelRatio >= 3000;
    if (displayMode.tv4k !== shouldUse4k)
        failures.push(
            `[${label}] classe de layout 4K incompatível com a resolução detectada`,
        );
    const layout = await page.evaluate(() => {
        const cards = [
            ...document.querySelectorAll("#view .strip .card"),
        ].slice(0, 6);
        const heading = document.querySelector("#view > h1");
        const sidebar = document.querySelector(".sidebar");
        const sidebarRect = sidebar.getBoundingClientRect();
        const sidebarStyle = getComputedStyle(sidebar);
        const nav = document.querySelector("#nav-main");
        const navStyle = getComputedStyle(nav);
        const topbar = document.querySelector(".topbar");
        const main = document.querySelector("#main-content");
        const mainRect = main.getBoundingClientRect();
        const mainStyle = getComputedStyle(main);
        const headingRect = heading?.getBoundingClientRect();
        return {
            headerBottom: sidebarRect.bottom,
            headerHeight: sidebarRect.height,
            headerSafeLeft: parseFloat(sidebarStyle.paddingLeft),
            headerSafeRight: parseFloat(sidebarStyle.paddingRight),
            navDirection: navStyle.flexDirection,
            navHeight: nav.getBoundingClientRect().height,
            topbarHidden: getComputedStyle(topbar).display === "none",
            headingTop: headingRect?.top ?? Infinity,
            mainPaddingTop: parseFloat(mainStyle.paddingTop),
            contentLeft: mainRect.left + parseFloat(mainStyle.paddingLeft),
            contentRight: mainRect.right - parseFloat(mainStyle.paddingRight),
            mainGutter: parseFloat(mainStyle.paddingLeft),
            cardFlexBasis: cards[0]
                ? getComputedStyle(cards[0]).flexBasis
                : null,
            cardGap: cards[0]
                ? parseFloat(getComputedStyle(cards[0].parentElement).columnGap)
                : 0,
            // offsetWidth mede a caixa sem efeitos visuais de foco.
            cardWidths: cards.map((card) => card.offsetWidth),
            posterRatios: cards.map((card) => {
                const poster = card
                    .querySelector(".poster")
                    ?.getBoundingClientRect();
                return poster?.height ? poster.width / poster.height : 0;
            }),
            tvFont: getComputedStyle(document.body).fontFamily,
            navLabels: [...document.querySelectorAll("#nav-main .lbl")].map(
                (label) => {
                    const range = document.createRange();
                    range.selectNodeContents(label);
                    const textRect = range.getBoundingClientRect();
                    const linkRect = label.closest("a").getBoundingClientRect();
                    return {
                        text: label.textContent.trim(),
                        clipped:
                            textRect.left < linkRect.left - 1 ||
                            textRect.right > linkRect.right + 1,
                    };
                },
            ),
            viewportWidth: innerWidth,
        };
    });
    if (layout.headerBottom > layout.headerHeight + 1)
        failures.push(`[${label}] barra superior excede a altura definida`);
    if (layout.navDirection !== "row")
        failures.push(
            `[${label}] destinos principais não estão organizados em uma TabRow horizontal`,
        );
    if (layout.navHeight < 48)
        failures.push(
            `[${label}] barra de navegação tem altura abaixo de 48px`,
        );
    if (!layout.topbarHidden)
        failures.push(
            `[${label}] busca global duplicada continua visível na interface de TV`,
        );
    if (layout.headingTop < layout.headerBottom + 16)
        failures.push(`[${label}] conteúdo começa sob a barra superior`);
    const expectedSafeMargin = Math.min(
        192,
        Math.max(48, layout.viewportWidth * 0.05),
    );
    if (layout.mainGutter + 1 < expectedSafeMargin)
        failures.push(
            `[${label}] margem segura horizontal insuficiente: ${layout.mainGutter.toFixed(1)}px; esperado ${expectedSafeMargin.toFixed(1)}px`,
        );
    if (
        layout.headerSafeLeft + 1 < expectedSafeMargin ||
        layout.headerSafeRight + 1 < expectedSafeMargin
    )
        failures.push(
            `[${label}] navegação superior invade a área de segurança horizontal`,
        );
    if (
        layout.contentLeft < expectedSafeMargin - 1 ||
        layout.contentRight > layout.viewportWidth - expectedSafeMargin + 1
    )
        failures.push(`[${label}] conteúdo fora da área segura horizontal`);
    if (!layout.tvFont.toLowerCase().includes("roboto"))
        failures.push(
            `[${label}] interface de TV não prioriza Roboto para textos utilitários`,
        );
    if (
        layout.posterRatios.some(
            (ratio) => ratio && Math.abs(ratio - 10.5 / 16) > 0.06,
        )
    )
        failures.push(
            `[${label}] pôster do catálogo não respeita a proporção vertical do JetStream`,
        );
    for (const navLabel of layout.navLabels) {
        if (navLabel.clipped)
            failures.push(
                `[${label}] rótulo da navegação "${navLabel.text}" ultrapassa o próprio destino`,
            );
    }
    if (layout.cardWidths.length < 2)
        failures.push(
            `[${label}] catálogo não renderizou cartazes suficientes para validar o layout`,
        );
    if (layout.cardFlexBasis === "auto")
        failures.push(
            `[${label}] cartazes do trilho perderam a largura fixa da interface de TV`,
        );
    if (layout.cardGap < 19.5)
        failures.push(
            `[${label}] espaçamento entre cards ficou abaixo da referência de 20 dp para TV`,
        );
    if (
        layout.cardWidths.length > 1 &&
        Math.max(...layout.cardWidths) - Math.min(...layout.cardWidths) > 1
    )
        failures.push(
            `[${label}] cartazes do mesmo trilho ficaram com larguras inconsistentes`,
        );
    if (
        await page.evaluate(
            () =>
                document.documentElement.scrollWidth >
                document.documentElement.clientWidth,
        )
    )
        failures.push(`[${label}] layout TV apresenta overflow horizontal`);
    const first = page.locator("#view .strip a").first();
    await first.focus();
    const focusStyle = await first.evaluate((el) => ({
        transform: getComputedStyle(el).transform,
        outlineWidth: getComputedStyle(el).outlineWidth,
    }));
    if (focusStyle.transform !== "none")
        failures.push(
            `[${label}] cartão focado está sendo ampliado em vez de usar o contorno padrão de TV`,
        );
    if (focusStyle.outlineWidth !== "3px")
        failures.push(`[${label}] cartão focado não apresenta contorno de 3px`);
    await page.keyboard.press("ArrowLeft");
    if (
        await page.evaluate(
            () =>
                document.activeElement !==
                document.querySelector("#view .strip a"),
        )
    )
        failures.push(`[${label}] início do trilho deve manter foco sem wrap`);
    await page.keyboard.press("ArrowUp");
    if (
        (await page.evaluate(() => document.activeElement?.id)) !==
        "catalog-search-input"
    ) {
        failures.push(
            `[${label}] UP no primeiro trilho não alcançou a busca contextual do catálogo`,
        );
    }
    await page.keyboard.press("ArrowUp");
    if (
        !(await page.evaluate(() =>
            document
                .querySelector("#nav-main")
                .contains(document.activeElement),
        ))
    ) {
        failures.push(
            `[${label}] UP a partir da busca contextual não retornou à TabRow`,
        );
    }

    const secondaryScreens = [
        ["#/library", "#view > h1", "biblioteca"],
        ["#/settings", ".settings-page", "configurações"],
        ["#/search?q=teste", "#sf", "pesquisa"],
        ["#/detail/movie/tt1", ".hero h1", "detalhes"],
    ];
    for (const [route, readySelector, screenName] of secondaryScreens) {
        await page.evaluate((nextRoute) => {
            location.hash = nextRoute;
        }, route);
        await page
            .locator(readySelector)
            .waitFor({ state: "visible", timeout: 8000 });
        const screenLayout = await page.evaluate(() => {
            const visible = (el) => {
                const style = getComputedStyle(el);
                return (
                    style.display !== "none" &&
                    style.visibility !== "hidden" &&
                    el.getClientRects().length > 0
                );
            };
            const controls = [
                ...document.querySelectorAll(
                    '#view button, #view select, #view input:not([type="file"]):not([type="hidden"]):not([type="radio"]):not([type="range"]), #view .stream, #view .ep',
                ),
            ].filter(visible);
            return {
                overflow:
                    document.documentElement.scrollWidth >
                    document.documentElement.clientWidth,
                shortControls: controls
                    .filter((el) => el.getBoundingClientRect().height < 48)
                    .map((el) => el.id || el.className || el.tagName),
                tvMode: document.body.classList.contains("tv-mode"),
            };
        });
        if (!screenLayout.tvMode)
            failures.push(
                `[${label}] modo TV foi perdido na tela de ${screenName}`,
            );
        if (screenLayout.overflow)
            failures.push(
                `[${label}] tela de ${screenName} apresenta overflow horizontal`,
            );
        if (screenLayout.shortControls.length)
            failures.push(
                `[${label}] controles pequenos na tela de ${screenName}: ${screenLayout.shortControls.join(", ")}`,
            );
    }

    // Regressão: a proporção fixa do cartão dos trilhos não pode virar altura na grade da Biblioteca.
    await page.evaluate(() => {
        localStorage.setItem(
            "favs",
            JSON.stringify([
                {
                    id: "tv-library-regression-1",
                    type: "movie",
                    name: "Favorito de teste um",
                    poster: "",
                    releaseInfo: "2026",
                },
                {
                    id: "tv-library-regression-2",
                    type: "movie",
                    name: "Favorito de teste dois",
                    poster: "",
                    releaseInfo: "2025",
                },
            ]),
        );
        location.hash = "#/library";
    });
    await page
        .locator(".favcell .card")
        .first()
        .waitFor({ state: "visible", timeout: 8000 });
    const libraryCardLayout = await page.evaluate(() => {
        const card = document.querySelector(".grid .favcell > .card");
        const cell = card?.closest(".favcell");
        const remove = cell?.querySelector("[data-remove]");
        const cardRect = card?.getBoundingClientRect();
        const cellRect = cell?.getBoundingClientRect();
        const contentBottom =
            card?.querySelector(".small")?.getBoundingClientRect().bottom ??
            cardRect?.bottom;
        const removeRect = remove?.getBoundingClientRect();
        return {
            flexBasis: card ? getComputedStyle(card).flexBasis : null,
            cardWidth: cardRect?.width ?? 0,
            cellWidth: cellRect?.width ?? 0,
            contentBottom: contentBottom ?? Infinity,
            removeTop: removeRect?.top ?? -Infinity,
            hasRemove: Boolean(
                remove && removeRect?.width && removeRect?.height,
            ),
        };
    });
    if (libraryCardLayout.flexBasis !== "auto")
        failures.push(
            `[${label}] cartão da Biblioteca herdou flex-basis fixo dos trilhos TV`,
        );
    if (libraryCardLayout.cardWidth > libraryCardLayout.cellWidth + 1)
        failures.push(
            `[${label}] cartão da Biblioteca ultrapassou a largura da célula`,
        );
    if (
        !libraryCardLayout.hasRemove ||
        libraryCardLayout.contentBottom > libraryCardLayout.removeTop + 1
    )
        failures.push(
            `[${label}] conteúdo do cartão da Biblioteca sobrepõe ou esconde o botão Remover`,
        );

    // Regressão: em Google TV, / deve abrir e focar a pesquisa visível da TabRow.
    await page.evaluate(() => {
        location.hash = "#/movies";
    });
    await page
        .locator("#view .strip a")
        .first()
        .waitFor({ state: "visible", timeout: 8000 });
    await page.locator("#view .strip a").first().focus();
    if (
        await page.evaluate(
            () =>
                document.activeElement !==
                document.querySelector("#view .strip a"),
        )
    ) {
        failures.push(
            `[${label}] o foco do cartão deve permanecer no conteúdo antes do atalho global`,
        );
    }
    await page.keyboard.press("/");
    await page.waitForTimeout(100);
    const slashSearchFocus = await page.evaluate(() => {
        const input = document.querySelector("#sq");
        const rect = input?.getBoundingClientRect();
        const style = input ? getComputedStyle(input) : null;
        return {
            route: location.hash.split("?")[0],
            focused: document.activeElement?.id === "sq",
            visible: Boolean(
                rect &&
                    rect.width > 0 &&
                    rect.height > 0 &&
                    style?.display !== "none" &&
                    style?.visibility !== "hidden" &&
                    input?.getClientRects().length,
            ),
            inputExists: Boolean(input),
            bodyTvMode: document.body.classList.contains("tv-mode"),
            htmlTvMode: document.documentElement.classList.contains("tv-mode"),
            activeElement: {
                id: document.activeElement?.id || "",
                tag: document.activeElement?.tagName || "",
                className:
                    typeof document.activeElement?.className === "string"
                        ? document.activeElement.className
                        : "",
            },
            topSearchFocused: document.activeElement?.id === "q",
            catalogSearchExists: Boolean(
                document.querySelector("#catalog-search-input"),
            ),
            playerHidden:
                document
                    .querySelector("#player")
                    ?.classList.contains("hidden") ?? null,
            confirmOpen: document.querySelector("#confirm")?.open ?? null,
            key: window.__tvShortcutKey,
            viewText:
                document.querySelector("#view")?.innerText?.slice(0, 300) || "",
        };
    });
    if (slashSearchFocus.route !== "#/search")
        failures.push(
            `[${label}] atalho / não abriu a pesquisa da TabRow: ${JSON.stringify({ ...slashSearchFocus, pageErrors: tvPageErrors })}`,
        );
    if (!slashSearchFocus.focused || !slashSearchFocus.visible)
        failures.push(
            `[${label}] atalho / não focou o campo de pesquisa visível: ${JSON.stringify({ ...slashSearchFocus, pageErrors: tvPageErrors })}`,
        );

    const compactLayout = await page.evaluate(() => {
        const main = document.querySelector("#main-content");
        const billboard = document.createElement("section");
        billboard.className = "billboard";
        billboard.innerHTML = `<div class="billboard-slide is-active">
      <div class="billboard-info">
        <h2>Um título de destaque propositalmente longo para validar duas linhas completas</h2>
        <p class="meta-line">2026 · Filme</p>
        <p>Uma sinopse longa usada para verificar se o destaque continua totalmente legível em uma televisão compacta. O texto precisa ocupar até três linhas sem ser cortado pelo limite inferior do painel nem ultrapassar a área segura da tela.</p>
        <div class="actions"><a class="btn-link btn-light">Assistir</a><a class="btn-link btn-grey">Mais informações</a></div>
      </div>
    </div>`;
        main.prepend(billboard);
        billboard.style.animation = "none";
        const slide = billboard.querySelector(".billboard-slide");
        const info = billboard.querySelector(".billboard-info");
        slide.style.transition = "none";
        info.style.animation = "none";
        const slideRect = slide.getBoundingClientRect();
        const infoRect = info.getBoundingClientRect();
        const billboardResult = {
            height: billboard.getBoundingClientRect().height,
            contentTop: infoRect.top - slideRect.top,
            contentBottom: slideRect.bottom - infoRect.bottom,
            fits:
                infoRect.top >= slideRect.top - 1 &&
                infoRect.bottom <= slideRect.bottom + 1,
        };
        billboard.remove();

        const dialog = document.createElement("dialog");
        dialog.innerHTML =
            '<form method="dialog" class="dialog-box"><p>Confirme esta ação</p><div class="dialog-actions"><button value="cancel">Cancelar</button></div></form>';
        document.body.append(dialog);
        dialog.showModal();
        const dialogRect = dialog.getBoundingClientRect();
        const formRect = dialog
            .querySelector(".dialog-box")
            .getBoundingClientRect();
        const dialogResult = {
            width: dialogRect.width,
            formWidth: formRect.width,
            fits:
                formRect.left >= dialogRect.left - 1 &&
                formRect.right <= dialogRect.right + 1 &&
                dialogRect.width <= innerWidth * 0.9 + 1,
        };
        dialog.close();
        dialog.remove();
        return { billboard: billboardResult, dialog: dialogResult };
    });
    if (!compactLayout.billboard.fits)
        failures.push(
            `[${label}] texto do destaque ultrapassa a altura disponível na TV compacta (${compactLayout.billboard.height.toFixed(1)}px)`,
        );
    if (!compactLayout.dialog.fits)
        failures.push(
            `[${label}] formulário ultrapassa os limites do diálogo TV (${compactLayout.dialog.formWidth.toFixed(1)}px dentro de ${compactLayout.dialog.width.toFixed(1)}px)`,
        );

    await page.close();
}
async function checkBillboardAndSeriesFocus() {
    const billboardPage = await browser.newPage({
        viewport: { width: 1280, height: 800 },
    });
    await billboardPage.addInitScript(fixturesWithConsent);
    await billboardPage.goto(`${base}/#/`);
    const toggle = billboardPage.locator("#billboard .billboard-toggle");
    await toggle.waitFor({ state: "visible", timeout: 8000 });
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

    // Exercita o layout/foco de TV no WebView sem ativar a rota Android Compose.
    // A ponte Android nativa é coberta separadamente por checkAndroidComposeConsent().
    const tvPage = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await tvPage.addInitScript(fixturesWithConsent);
    await tvPage.addInitScript(() => {
        document.addEventListener(
            "DOMContentLoaded",
            () => {
                document.body.classList.add("tv-mode");
                document.documentElement.classList.add("tv-mode");
            },
            { once: true },
        );
    });
    await tvPage.goto(`${base}/#/`);
    const tvCard = tvPage.locator("#view .card").first();
    await tvCard.waitFor({ state: "visible", timeout: 8000 });
    await tvCard.focus();
    await tvPage
        .locator("body > .card-preview")
        .waitFor({ state: "visible", timeout: 5000 });
    if (
        await tvPage
            .locator("body > .card-preview .card-preview-video iframe")
            .count()
    )
        failures.push(
            "[hover-card-tv] foco D-pad carregou iframe de trailer no modo TV",
        );
    if (!((await tvCard.getAttribute("aria-expanded")) === "true"))
        failures.push("[hover-card-tv] foco não anunciou prévia expandida");
    await tvPage.close();
}

async function checkAndroidComposePlayerProgressContract() {
    const bridgePath = resolve(
        WEB,
        "../src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/ComposeSessionBridge.kt",
    );
    const bridgeSource = await readFile(bridgePath, "utf8");
    const progressMethod = bridgeSource.match(
        /fun emitPlayerProgress\([\s\S]*?\n    }\n\n    @Synchronized/,
    );
    if (!progressMethod) {
        failures.push(
            "[android-compose-progress] método Kotlin de envio de progresso não foi encontrado",
        );
    } else {
        for (const field of [
            "sessionId",
            "playbackId",
            "positionMs",
            "durationMs",
            "paused",
            "ended",
        ]) {
            if (!progressMethod[0].includes(`put("${field}"`)) {
                failures.push(
                    `[android-compose-progress] campo ${field} ausente no payload Kotlin`,
                );
            }
        }
        if (
            !progressMethod[0].includes(
                "window.CineHubNative?.onPlayerProgress?.($json)",
            )
        ) {
            failures.push(
                "[android-compose-progress] Kotlin não chama o endpoint JavaScript esperado",
            );
        }
    }

    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.addInitScript(`${fixturesWithConsent}
window.__nativeProgressEvents = [];
window.addEventListener("cinehub:native-player-progress", (event) => {
    window.__nativeProgressEvents.push(event.detail);
});
`);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );

    const accepted = await page.evaluate(() => {
        const progress = {
            sessionId: window.CineHubNative.sessionId,
            playbackId: "playback_0123456789",
            positionMs: 12_345,
            durationMs: 60_000,
            paused: false,
            ended: false,
        };
        const playing = window.CineHubNative.onPlayerProgress(progress);
        const paused = window.CineHubNative.onPlayerProgress({
            ...progress,
            positionMs: 23_456,
            paused: true,
        });
        const ended = window.CineHubNative.onPlayerProgress({
            ...progress,
            positionMs: 60_000,
            paused: true,
            ended: true,
        });
        return { playing, paused, ended };
    });
    await page.waitForFunction(
        () => window.__nativeProgressEvents.length === 3,
    );
    const validEvents = await page.evaluate(
        () => window.__nativeProgressEvents,
    );
    if (
        !accepted.playing ||
        !accepted.paused ||
        !accepted.ended ||
        validEvents[0]?.positionMs !== 12_345 ||
        validEvents[1]?.paused !== true ||
        validEvents[2]?.ended !== true
    ) {
        failures.push(
            "[android-compose-progress] estados reproduzindo/pausado/concluído não atravessaram a ponte",
        );
    }

    const rejected = await page.evaluate(() => {
        const valid = {
            sessionId: window.CineHubNative.sessionId,
            playbackId: "playback_0123456789",
            positionMs: 12_345,
            durationMs: 60_000,
            paused: false,
            ended: false,
        };
        const invalidPayloads = [
            { ...valid, sessionId: "foreign_session_012345" },
            { ...valid, playbackId: "short" },
            { ...valid, positionMs: -1 },
            { ...valid, positionMs: Number.MAX_SAFE_INTEGER + 1 },
            { ...valid, durationMs: -1 },
            { ...valid, durationMs: Number.MAX_SAFE_INTEGER + 1 },
            { ...valid, paused: "false" },
            { ...valid, ended: 0 },
        ];
        return invalidPayloads.map((payload) =>
            window.CineHubNative.onPlayerProgress(payload),
        );
    });
    const eventCount = await page.evaluate(
        () => window.__nativeProgressEvents.length,
    );
    if (rejected.some(Boolean) || eventCount !== 3) {
        failures.push(
            "[android-compose-progress] payload inválido ou de outra sessão foi aceito",
        );
    }
    if (errors.length)
        failures.push(
            ...errors.map((error) => `[android-compose-progress] ${error}`),
        );
    await page.close();
}

async function checkAndroidComposeConsent() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(fixtures);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) => call.cmd === "plugin:exoplayer|open_compose_session",
            ),
        null,
        { timeout: 15_000 },
    );
    const initial = await page.evaluate(() => {
        const call = window.__calls.find(
            (entry) => entry.cmd === "plugin:exoplayer|open_compose_session",
        );
        return {
            payload: JSON.parse(call?.args?.payload || "{}"),
            consentDialog:
                document.querySelector("#telemetry-consent-title") !== null,
            consentStored: localStorage.getItem("cinehubTelemetryConsent"),
        };
    });
    if (initial.payload.telemetryConsentRequired !== true) {
        failures.push(
            "[android-consent] primeiro início não abriu a decisão de consentimento na sessão Compose",
        );
    }
    if (initial.consentDialog)
        failures.push(
            "[android-consent] diálogo HTML antigo ainda aparece no Android",
        );
    if (initial.consentStored !== null)
        failures.push(
            "[android-consent] consentimento foi gravado sem decisão do usuário",
        );

    const accepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 1,
            type: "telemetry_consent",
            payload: { allowed: "false" },
        }),
    );
    if (!accepted)
        failures.push(
            "[android-consent] a ponte rejeitou a decisão explícita do usuário",
        );
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    JSON.parse(call.args?.payload || "{}")
                        .telemetryConsentRequired === false,
            ),
        { timeout: 8_000 },
    );
    const finalState = await page.evaluate(() => ({
        enabled: window.CineHubTelemetry.isEnabled(),
        decision: localStorage.getItem("cinehubTelemetryConsent"),
    }));
    if (finalState.enabled || finalState.decision !== "false") {
        failures.push(
            "[android-consent] recusa não persistiu com telemetria desativada",
        );
    }
    await page.close();

    const storageFailurePage = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await storageFailurePage.addInitScript(fixtures);
    await storageFailurePage.goto(`${base}/#/`);
    await storageFailurePage.waitForFunction(
        () =>
            window.__calls.some(
                (call) => call.cmd === "plugin:exoplayer|open_compose_session",
            ),
        null,
        { timeout: 15_000 },
    );
    await storageFailurePage.evaluate(() => {
        const originalSetItem = Storage.prototype.setItem;
        Storage.prototype.setItem = function (key, value) {
            if (key === "cinehubTelemetryConsent")
                throw new Error("storage indisponível");
            return originalSetItem.call(this, key, value);
        };
    });
    const failureAccepted = await storageFailurePage.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 1,
            type: "telemetry_consent",
            payload: { allowed: "true" },
        }),
    );
    if (!failureAccepted)
        failures.push(
            "[android-consent] a ponte rejeitou o evento de consentimento com storage indisponível",
        );
    await storageFailurePage.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    JSON.parse(call.args?.payload || "{}")
                        .telemetryConsentRequired === true,
            ),
        { timeout: 8_000 },
    );
    const failedPersistence = await storageFailurePage.evaluate(() => ({
        enabled: window.CineHubTelemetry.isEnabled(),
        decision: window.CineHubTelemetry.hasDecision(),
        promptPending: JSON.parse(
            window.__calls
                .filter(
                    (call) =>
                        call.cmd === "plugin:exoplayer|update_compose_session",
                )
                .at(-1)?.args?.payload || "{}",
        ).telemetryConsentRequired,
        notice:
            JSON.parse(
                window.__calls
                    .filter(
                        (call) =>
                            call.cmd ===
                            "plugin:exoplayer|update_compose_session",
                    )
                    .at(-1)?.args?.payload || "{}",
            ).message || "",
    }));
    if (
        failedPersistence.enabled ||
        failedPersistence.decision ||
        !failedPersistence.promptPending
    ) {
        failures.push(
            "[android-consent] falha ao persistir não manteve a telemetria bloqueada e o consentimento pendente",
        );
    }
    if (!failedPersistence.notice.includes("consentimento continua pendente")) {
        failures.push(
            "[android-consent] falha de persistência não foi explicada ao usuário",
        );
    }
    await storageFailurePage.close();
}

async function checkAndroidComposeSessionQueueIsolation() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(`${fixturesWithConsent}
(() => {
    const originalInvoke = window.__TAURI__.core.invoke;
    let releaseUpdate;
    let signalUpdateStarted;
    let releaseMeta;
    let signalMetaStarted;
    window.__composeUpdateGate = new Promise((resolve) => {
        releaseUpdate = resolve;
    });
    window.__composeUpdateStarted = new Promise((resolve) => {
        signalUpdateStarted = resolve;
    });
    window.__releaseComposeUpdate = releaseUpdate;
    window.__composeMetaGate = new Promise((resolve) => {
        releaseMeta = resolve;
    });
    window.__composeMetaStarted = new Promise((resolve) => {
        signalMetaStarted = resolve;
    });
    window.__releaseComposeMeta = releaseMeta;
    window.__nextComposeSessionId = null;
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "plugin:exoplayer|open_compose_session") {
            const result = await originalInvoke(command, args);
            if (window.__nextComposeSessionId) {
                result.sessionId = window.__nextComposeSessionId;
                window.__nextComposeSessionId = null;
            }
            return result;
        }
        if (
            command === "plugin:exoplayer|update_compose_session" &&
            args?.screen === "settings" &&
            !window.__composeUpdateWasHeld
        ) {
            window.__composeUpdateWasHeld = true;
            signalUpdateStarted();
            await window.__composeUpdateGate;
        }
        if (command === "meta" && !window.__composeMetaWasHeld) {
            window.__composeMetaWasHeld = true;
            signalMetaStarted();
            await window.__composeMetaGate;
        }
        return originalInvoke(command, args);
    };
})();
`);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    const accepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 1,
            type: "navigate",
            payload: { route: "settings" },
        }),
    );
    if (!accepted)
        failures.push("[android-compose-session] evento inicial foi rejeitado");
    await page.evaluate(() => window.__composeUpdateStarted);
    const queuedAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 2,
            type: "navigate",
            payload: { route: "library" },
        }),
    );
    if (!queuedAccepted)
        failures.push(
            "[android-compose-session] evento válido não entrou na fila",
        );
    const overflowAccepted = await page.evaluate(() => {
        for (let sequence = 3; sequence <= 64; sequence += 1) {
            if (
                !window.CineHubNative.onEvent({
                    sessionId: window.CineHubNative.sessionId,
                    sequence,
                    type: "focus_changed",
                    payload: {},
                })
            )
                return true;
        }
        return window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 65,
            type: "focus_changed",
            payload: {},
        });
    });
    if (overflowAccepted)
        failures.push(
            "[android-compose-session] fila aceitou evento além do limite de 64",
        );
    await page.evaluate(() => {
        window.__nextComposeSessionId = "session_9876543210";
    });
    await page.evaluate(() =>
        window.CineHubNative.openSession({ screen: "home", rows: [] }),
    );
    const newSessionEventAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 1,
            type: "navigate",
            payload: { route: "library" },
        }),
    );
    if (!newSessionEventAccepted)
        failures.push(
            "[android-compose-session] evento da sessão nova foi rejeitado",
        );
    await page.waitForFunction(
        () => window.CineHubNative.currentScreen === "library",
        null,
        { timeout: 3_000 },
    );
    await page.evaluate(() => window.__releaseComposeUpdate());
    await page.waitForFunction(
        () => window.CineHubNative.sessionId === "session_9876543210",
        null,
        { timeout: 8_000 },
    );
    await page.waitForTimeout(100);
    const isolated = await page.evaluate(() => ({
        sessionId: window.CineHubNative.sessionId,
        screen: window.CineHubNative.currentScreen,
    }));
    if (
        isolated.sessionId !== "session_9876543210" ||
        isolated.screen !== "library"
    ) {
        failures.push(
            "[android-compose-session] evento enfileirado da sessão anterior alterou a sessão nova: " +
                JSON.stringify(isolated),
        );
    }
    const staleExitAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 3,
            type: "exit",
            payload: {},
        }),
    );
    if (
        staleExitAccepted ||
        (await page.evaluate(() => window.CineHubNative.sessionId)) !==
            "session_9876543210"
    ) {
        failures.push(
            "[android-compose-session] exit antigo encerrou ou foi aceito pela sessão nova",
        );
    }

    const detailAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 2,
            type: "detail_open",
            payload: { id: "tt1", kind: "movie" },
        }),
    );
    if (!detailAccepted)
        failures.push(
            "[android-compose-session] detalhe da sessão atual foi rejeitado",
        );
    await page.evaluate(() => window.__composeMetaStarted);
    await page.evaluate(() => {
        window.__nextComposeSessionId = "session_1122334455";
    });
    await page.evaluate(() =>
        window.CineHubNative.openSession({ screen: "home", rows: [] }),
    );
    await page.evaluate(() => window.__releaseComposeMeta());
    await page.waitForTimeout(100);
    const staleDetailState = await page.evaluate(() => ({
        sessionId: window.CineHubNative.sessionId,
        screen: window.CineHubNative.currentScreen,
        activeDetailMeta: window.CineHubNative.activeDetailMeta,
    }));
    if (
        staleDetailState.sessionId !== "session_1122334455" ||
        staleDetailState.screen !== "home" ||
        staleDetailState.activeDetailMeta !== null
    ) {
        failures.push(
            "[android-compose-session] resposta de metadados antiga contaminou a sessão nova: " +
                JSON.stringify(staleDetailState),
        );
    }
    await page.close();

    const settingsPage = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await settingsPage.addInitScript(`${fixturesWithConsent}
(() => {
    const originalInvoke = window.__TAURI__.core.invoke;
    let releaseDiagnostics;
    let signalDiagnosticsStarted;
    window.__composeDiagnosticsGate = new Promise((resolve) => {
        releaseDiagnostics = resolve;
    });
    window.__composeDiagnosticsStarted = new Promise((resolve) => {
        signalDiagnosticsStarted = resolve;
    });
    window.__releaseComposeDiagnostics = releaseDiagnostics;
    window.__composeDiagnosticsHeld = false;
    window.__composeSettingsUpdates = 0;
    window.__composeChannelConfigured = false;
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "plugin:exoplayer|open_compose_session") {
            const result = await originalInvoke(command, args);
            if (window.__nextComposeSessionId) {
                result.sessionId = window.__nextComposeSessionId;
                window.__nextComposeSessionId = null;
            }
            return result;
        }
        if (
            command === "plugin:android-updater|getSignatureDiagnostics" &&
            !window.__composeDiagnosticsHeld
        ) {
            window.__composeDiagnosticsHeld = true;
            signalDiagnosticsStarted();
            await window.__composeDiagnosticsGate;
        }
        if (
            command === "plugin:exoplayer|update_compose_session" &&
            args?.screen === "settings"
        ) {
            window.__composeSettingsUpdates += 1;
        }
        const result = await originalInvoke(command, args);
        if (command === "plugin:android-updater|configureNotifications")
            window.__composeChannelConfigured = true;
        return result;
    };
})();
`);
    await settingsPage.goto(`${base}/#/`);
    await settingsPage.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    const updaterAccepted = await settingsPage.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 1,
            type: "updater_action",
            payload: { action: "channel", value: "beta" },
        }),
    );
    if (!updaterAccepted)
        failures.push(
            "[android-compose-session] ação do atualizador da sessão atual foi rejeitada",
        );
    await settingsPage.evaluate(() => window.__composeDiagnosticsStarted);
    await settingsPage.evaluate(() => {
        window.__nextComposeSessionId = "session_9988776655";
    });
    await settingsPage.evaluate(() =>
        window.CineHubNative.openSession({ screen: "home", rows: [] }),
    );
    await settingsPage.evaluate(() => window.__releaseComposeDiagnostics());
    await settingsPage.waitForFunction(
        () => window.__composeChannelConfigured === true,
        null,
        { timeout: 5_000 },
    );
    await settingsPage.waitForTimeout(150);
    const staleUpdaterState = await settingsPage.evaluate(() => ({
        sessionId: window.CineHubNative.sessionId,
        screen: window.CineHubNative.currentScreen,
        settingsUpdates: window.__composeSettingsUpdates,
    }));
    if (
        staleUpdaterState.sessionId !== "session_9988776655" ||
        staleUpdaterState.screen !== "home" ||
        staleUpdaterState.settingsUpdates !== 0
    ) {
        failures.push(
            "[android-compose-session] resposta atrasada do atualizador contaminou a sessão nova: " +
                JSON.stringify(staleUpdaterState),
        );
    }
    await settingsPage.close();
}

async function checkAndroidComposeHomeProgressiveStatesAndRetry() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(
        fixturesWithConsent +
            String.raw`
(() => {
    const originalInvoke = window.__TAURI__.core.invoke;
    let releaseFirstSeries;
    let signalFirstSeries;
    let releaseRetrySeries;
    let signalRetrySeries;
    let seriesAttempt = 0;
    window.__firstSeriesStarted = new Promise((resolve) => { signalFirstSeries = resolve; });
    window.__retrySeriesStarted = new Promise((resolve) => { signalRetrySeries = resolve; });
    window.__releaseFirstSeries = () => releaseFirstSeries?.();
    window.__releaseRetrySeries = () => releaseRetrySeries?.();
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "home_catalogs") {
            return {
                rows: [{
                    title: args.kind,
                    addon: "Home state test",
                    transportUrl: "https://test.invalid/manifest.json",
                    type: args.kind,
                    catalogId: "home-state-" + args.kind,
                }],
            };
        }
        if (command === "catalog_page" && args?.kind === "series") {
            seriesAttempt += 1;
            if (seriesAttempt === 1) {
                signalFirstSeries();
                await new Promise((resolve) => { releaseFirstSeries = resolve; });
                const error = new Error("catalog request timeout");
                error.name = "TimeoutError";
                throw error;
            }
            if (seriesAttempt === 2) {
                signalRetrySeries();
                await new Promise((resolve) => { releaseRetrySeries = resolve; });
            }
        }
        return originalInvoke(command, args);
    };
})();
`,
    );
    await page.goto(base + "/#/");
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    await page.evaluate(() => window.__firstSeriesStarted);
    await page.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            const kinds = new Set(
                (snapshot.rows || []).map((row) =>
                    row.metas?.length ? row.title : "",
                ),
            );
            return (
                snapshot.homeLoadState?.status === "partial" &&
                snapshot.homeLoadState.pendingKinds?.includes("series") &&
                kinds.has("movie") &&
                kinds.has("anime")
            );
        },
        null,
        { timeout: 10_000 },
    );
    await page.evaluate(() => window.__releaseFirstSeries());
    await page.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            return (
                snapshot.homeLoadState?.status === "partial" &&
                snapshot.homeLoadState.pendingKinds?.length === 0 &&
                snapshot.homeLoadState.failedKinds?.includes("series")
            );
        },
        null,
        { timeout: 10_000 },
    );
    const afterTimeout = await page.evaluate(() =>
        JSON.parse(window.CineHubNative.snapshots.home),
    );
    const retainedKinds = afterTimeout.rows
        .filter((row) => row.metas?.length)
        .map((row) => row.title);
    if (!retainedKinds.includes("movie") || !retainedKinds.includes("anime")) {
        failures.push(
            "[android-compose-home] timeout de Séries apagou uma categoria válida: " +
                JSON.stringify(retainedKinds),
        );
    }
    const retryAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: window.CineHubNative.lastSequence + 1,
            type: "home_catalog_retry",
            payload: { kind: "series" },
        }),
    );
    if (!retryAccepted)
        failures.push(
            "[android-compose-home] evento de retry da categoria foi rejeitado",
        );
    await page.evaluate(() => window.__retrySeriesStarted);
    const duringRetry = await page.evaluate(() =>
        JSON.parse(window.CineHubNative.snapshots.home),
    );
    const kindsDuringRetry = duringRetry.rows
        .filter((row) => row.metas?.length)
        .map((row) => row.title);
    if (
        !duringRetry.homeLoadState?.pendingKinds?.includes("series") ||
        !duringRetry.homeLoadState?.retryingKinds?.includes("series") ||
        !kindsDuringRetry.includes("movie") ||
        !kindsDuringRetry.includes("anime")
    ) {
        failures.push(
            "[android-compose-home] retry não preservou os dados válidos enquanto carregava: " +
                JSON.stringify({
                    state: duringRetry.homeLoadState,
                    rows: kindsDuringRetry,
                }),
        );
    }
    await page.evaluate(() => window.__releaseRetrySeries());
    await page.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            const kinds = new Set(
                (snapshot.rows || [])
                    .filter((row) => row.metas?.length)
                    .map((row) => row.title),
            );
            return (
                snapshot.homeLoadState?.status === "ready" &&
                snapshot.homeLoadState.failedKinds?.length === 0 &&
                kinds.has("movie") &&
                kinds.has("series") &&
                kinds.has("anime")
            );
        },
        null,
        { timeout: 10_000 },
    );
    await page.close();

    const offlinePage = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await offlinePage.addInitScript(
        fixturesWithConsent +
            String.raw`
(() => {
    Object.defineProperty(navigator, "onLine", { configurable: true, value: false });
    const originalInvoke = window.__TAURI__.core.invoke;
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "home_catalogs") throw new Error("network unavailable");
        return originalInvoke(command, args);
    };
})();
`,
    );
    await offlinePage.goto(base + "/#/");
    await offlinePage.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    await offlinePage.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            return (
                snapshot.homeLoadState?.status === "offline" &&
                snapshot.homeLoadState.failedKinds?.length === 3
            );
        },
        null,
        { timeout: 10_000 },
    );
    await offlinePage.close();

    const timeoutPage = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await timeoutPage.addInitScript(
        fixturesWithConsent +
            String.raw`
(() => {
    const originalInvoke = window.__TAURI__.core.invoke;
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "home_catalogs") {
            const error = new Error("catalog descriptor timeout");
            error.name = "TimeoutError";
            throw error;
        }
        return originalInvoke(command, args);
    };
})();
`,
    );
    await timeoutPage.goto(base + "/#/");
    await timeoutPage.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    await timeoutPage.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            return (
                snapshot.homeLoadState?.status === "timeout" &&
                snapshot.homeLoadState.failedKinds?.length === 3
            );
        },
        null,
        { timeout: 10_000 },
    );
    await timeoutPage.close();
}

async function checkAndroidComposeHomeRetryDoesNotBlockNavigation() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(
        fixturesWithConsent +
            String.raw`
(() => {
    const originalInvoke = window.__TAURI__.core.invoke;
    let releaseRetry;
    let signalRetryStarted;
    let seriesAttempt = 0;
    window.__retrySettled = false;
    window.__retryStarted = new Promise((resolve) => { signalRetryStarted = resolve; });
    window.__releaseRetry = () => releaseRetry?.();
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "home_catalogs") {
            return {
                rows: [{
                    title: args.kind,
                    addon: "Retry navigation test",
                    transportUrl: "https://test.invalid/manifest.json",
                    type: args.kind,
                    catalogId: "retry-navigation-" + args.kind,
                }],
            };
        }
        if (command === "catalog_page" && args?.kind === "series") {
            seriesAttempt += 1;
            if (seriesAttempt === 1) throw new Error("temporary series failure");
            if (seriesAttempt === 2) {
                signalRetryStarted();
                await new Promise((resolve) => { releaseRetry = resolve; });
                window.__retrySettled = true;
            }
        }
        return originalInvoke(command, args);
    };
})();
`,
    );
    await page.goto(base + "/#/");
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    await page.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            return (
                snapshot.homeLoadState?.failedKinds?.includes("series") &&
                snapshot.homeLoadState?.pendingKinds?.length === 0
            );
        },
        null,
        { timeout: 10_000 },
    );

    const retryAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: window.CineHubNative.lastSequence + 1,
            type: "home_catalog_retry",
            payload: { kind: "series" },
        }),
    );
    if (!retryAccepted)
        failures.push(
            "[android-compose-home] retry interrompível foi rejeitado",
        );
    await page.evaluate(() => window.__retryStarted);

    const navigationAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: window.CineHubNative.lastSequence + 1,
            type: "navigate",
            payload: { route: "search" },
        }),
    );
    if (!navigationAccepted)
        failures.push(
            "[android-compose-home] navegação durante retry foi rejeitada",
        );
    await page.waitForFunction(
        () => window.CineHubNative.currentScreen === "search",
        null,
        { timeout: 3_000 },
    );

    await page.evaluate(() => window.__releaseRetry());
    await page.waitForFunction(() => window.__retrySettled === true, null, {
        timeout: 5_000,
    });
    await page.waitForTimeout(150);

    const homeAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: window.CineHubNative.lastSequence + 1,
            type: "navigate",
            payload: { route: "home" },
        }),
    );
    if (!homeAccepted)
        failures.push(
            "[android-compose-home] retorno à Home após retry foi rejeitado",
        );
    await page.waitForFunction(
        () => {
            const snapshot = JSON.parse(
                window.CineHubNative.snapshots.home || "{}",
            );
            return (
                window.CineHubNative.currentScreen === "home" &&
                snapshot.homeLoadState?.pendingKinds?.length === 0 &&
                snapshot.homeLoadState?.retryingKinds?.length === 0 &&
                snapshot.homeLoadState?.failedKinds?.includes("series")
            );
        },
        null,
        { timeout: 5_000 },
    );
    await page.close();
}

async function checkAndroidComposeBootstrapIsSingleFlight() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(`${fixturesWithConsent}
(() => {
  const originalInvoke = window.__TAURI__.core.invoke;
  window.__homeCatalogCalls = 0;
  let releaseCatalogs;
  const catalogGate = new Promise((resolve) => { releaseCatalogs = resolve; });
  window.__releaseHomeCatalogs = releaseCatalogs;
  window.__TAURI__.core.invoke = async (command, args) => {
    if (command === 'home_catalogs') {
      window.__homeCatalogCalls += 1;
      await catalogGate;
    }
    return originalInvoke(command, args);
  };
})();
`);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(() => window.__homeCatalogCalls === 3, null, {
        timeout: 8_000,
    });
    await page.evaluate(() => {
        location.hash = "#/movies";
    });
    await page.waitForTimeout(100);
    const state = await page.evaluate(() => ({
        homeCatalogCalls: window.__homeCatalogCalls,
        hash: location.hash,
    }));
    if (state.homeCatalogCalls !== 3 || state.hash !== "#/") {
        failures.push(
            "[android-compose] hashchange durante bootstrap iniciou carga duplicada ou manteve rota Web: " +
                JSON.stringify(state),
        );
    }
    await page.evaluate(() => window.__releaseHomeCatalogs?.());
    await page.close();
}

async function checkAndroidComposeNavigationStack() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(fixturesWithConsent);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );
    await page.waitForFunction(
        () => document.body.classList.contains("android-compose-native-active"),
        null,
        { timeout: 8_000 },
    );
    const surfaceState = await page.evaluate(() => ({
        nativeActive: document.body.classList.contains(
            "android-compose-native-active",
        ),
        nativeHostMarker: window.__CINEHUB_NATIVE_COMPOSE_HOST__ === true,
        legacyHomeDomRendered: Boolean(
            document.querySelector("#billboard, #rows, #catalog-health"),
        ),
        legacyNavigationDomPresent: Boolean(
            document.querySelector(
                ".sidebar, #toggle-sidebar, #nav-main, [data-nav], .skip-link",
            ),
        ),
        mainHidden:
            getComputedStyle(document.querySelector("#main-content"))
                .display === "none",
        legacyFocusControllerInstalled:
            typeof window.CineHubFocus?.isVisible === "function",
        legacyBackControllerInstalled:
            typeof window.__cinehubBack === "function",
        legacyTvModeEnabled: document.body.classList.contains("tv-mode"),
        videoJsGlobalAvailable: typeof window.videojs === "function",
        legacyAssetsFetched: performance
            .getEntriesByType("resource")
            .some(
                (entry) =>
                    /\/(?:tv-mode|remote-navigation|accessibility)\.js(?:\?|$)/.test(
                        entry.name,
                    ) || /\/vendor\/video\.min\.js(?:\?|$)/.test(entry.name),
            ),
        legacyStylesheetsFetched: performance
            .getEntriesByType("resource")
            .some(
                (entry) =>
                    /\/(?:accessibility|remote-navigation|google-tv|cinematic-home)\.css(?:\?|$)/.test(
                        entry.name,
                    ) ||
                    /\/vendor\/video-js\.min\.css(?:\?|$)/.test(entry.name),
            ),
    }));
    if (
        !surfaceState.nativeActive ||
        !surfaceState.nativeHostMarker ||
        surfaceState.legacyHomeDomRendered ||
        surfaceState.legacyNavigationDomPresent ||
        !surfaceState.mainHidden ||
        surfaceState.legacyFocusControllerInstalled ||
        surfaceState.legacyBackControllerInstalled ||
        surfaceState.legacyTvModeEnabled ||
        surfaceState.videoJsGlobalAvailable ||
        surfaceState.legacyAssetsFetched ||
        surfaceState.legacyStylesheetsFetched
    ) {
        failures.push(
            "[android-compose] superfície WebView legada permaneceu ativa: " +
                JSON.stringify(surfaceState),
        );
    }

    const emit = (sequence, route) =>
        page.evaluate(
            ({ sequence, route }) =>
                window.CineHubNative.onEvent({
                    sessionId: "session_0123456789",
                    sequence,
                    type: "navigate",
                    payload: { route },
                }),
            { sequence, route },
        );

    if (!(await emit(1, "settings")))
        failures.push("[android-navigation] settings event was rejected");
    await page.waitForFunction(
        () => window.CineHubNative.currentScreen === "settings",
        null,
        { timeout: 8_000 },
    );
    if (!(await emit(2, "library")))
        failures.push("[android-navigation] library event was rejected");
    await page.waitForFunction(
        () => window.CineHubNative.currentScreen === "library",
        null,
        { timeout: 8_000 },
    );
    if (!(await emit(3, "back")))
        failures.push("[android-navigation] back event was rejected");
    await page.waitForFunction(
        () => window.CineHubNative.currentScreen === "settings",
        null,
        { timeout: 8_000 },
    );

    const restored = await page.evaluate(() => ({
        depth: window.CineHubNative.navigationStack.length,
        settingsTitle: JSON.parse(
            window.CineHubNative.snapshots.settings || "{}",
        ).title,
        screen: window.CineHubNative.currentScreen,
    }));
    if (
        restored.screen !== "settings" ||
        restored.settingsTitle !== "Configurações"
    ) {
        failures.push(
            "[android-navigation] Back did not restore the previous settings snapshot",
        );
    }
    if (restored.depth !== 1)
        failures.push(
            "[android-navigation] restored history depth is not bounded/consistent",
        );

    await page.evaluate(() => {
        document.querySelector("#view").innerHTML =
            '<p id="legacy-route-sentinel">legacy web route</p>';
        location.hash = "#/movies";
    });
    await page.waitForTimeout(250);
    const routeGuard = await page.evaluate(() => ({
        currentScreen: window.CineHubNative.currentScreen,
        sentinelStillPresent:
            document.querySelector("#legacy-route-sentinel") !== null,
        hash: location.hash,
    }));
    if (
        routeGuard.currentScreen !== "settings" ||
        !routeGuard.sentinelStillPresent ||
        routeGuard.hash !== "#/"
    ) {
        failures.push(
            "[android-navigation] hashchange reativou a rota visual legada da WebView ou não foi normalizado para Home",
        );
    }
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

async function checkAndroidComposeCatalogAndDetailContracts() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.addInitScript(fixturesWithConsent);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );

    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "home"
                )
                    return false;
                const snapshot = JSON.parse(call.args.payload || "{}");
                return snapshot.rows?.some(
                    (row) =>
                        row.title === "Populares" &&
                        row.metas?.some((meta) => meta.id === "ttcatalog0"),
                );
            }),
        null,
        { timeout: 30_000 },
    );
    const home = await page.evaluate(() => {
        const call = [...window.__calls]
            .reverse()
            .find(
                (entry) =>
                    entry.cmd === "plugin:exoplayer|update_compose_session" &&
                    entry.args?.screen === "home" &&
                    JSON.parse(entry.args?.payload || "{}").rows?.some((row) =>
                        row.metas?.some((meta) => meta.id === "ttcatalog0"),
                    ),
            );
        return JSON.parse(call?.args?.payload || "{}");
    });
    const catalog = home.rows?.find((row) =>
        row.metas?.some((meta) => meta.id === "ttcatalog0"),
    );
    const catalogItem = catalog?.metas?.find(
        (meta) => meta.id === "ttcatalog0",
    );
    const catalogRowIds = (home.rows || []).map((row) => row.id);
    if (
        catalogRowIds.length === 0 ||
        new Set(catalogRowIds).size !== catalogRowIds.length
    )
        failures.push(
            "[android-compose-catalog] fileiras ausentes ou IDs estáveis duplicados no snapshot",
        );
    if (!/^catalog-[a-f0-9]{16}$/.test(catalog?.id || ""))
        failures.push(
            "[android-compose-catalog] ID estável da fileira não chegou ao snapshot",
        );
    if (
        catalogItem?.type !== "movie" ||
        catalogItem?.name !== "catalog filme 0" ||
        catalogItem?.releaseInfo !== "2026"
    )
        failures.push(
            "[android-compose-catalog] identidade, tipo, nome ou ano do catálogo foram alterados",
        );
    if (
        !/^http:\/\/127\.0\.0\.1:\d+\/image\/[a-f0-9]{32}$/.test(
            catalogItem?.poster || "",
        )
    )
        failures.push(
            "[android-compose-catalog] pôster não atravessou o proxy de imagens local permitido",
        );
    if (
        JSON.stringify(home).includes("transportUrl") ||
        JSON.stringify(home).includes("catalogId") ||
        JSON.stringify(home).includes("test.invalid") ||
        JSON.stringify(home).includes("images.test")
    )
        failures.push(
            "[android-compose-catalog] snapshot expôs URL de addon, identificador de transporte ou URL original de imagem",
        );

    const detailAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 1,
            type: "detail_open",
            payload: { id: "series-test", kind: "series", contentKind: "" },
        }),
    );
    if (!detailAccepted)
        failures.push(
            "[android-compose-details] evento detail_open foi rejeitado",
        );
    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "details"
                )
                    return false;
                const detail = JSON.parse(call.args.payload || "{}");
                return (
                    detail.id === "series-test" && detail.videos?.length === 2
                );
            }),
        null,
        { timeout: 10_000 },
    );
    const detail = await page.evaluate(() => {
        const call = [...window.__calls]
            .reverse()
            .find(
                (entry) =>
                    entry.cmd === "plugin:exoplayer|update_compose_session" &&
                    entry.args?.screen === "details" &&
                    JSON.parse(entry.args?.payload || "{}").id ===
                        "series-test",
            );
        return JSON.parse(call?.args?.payload || "{}");
    });
    if (
        detail.kind !== "series" ||
        detail.name !== "Série teste" ||
        detail.description !== "Sinopse de série para contrato Compose." ||
        detail.releaseInfo !== "2024" ||
        detail.imdbRating !== "8.7" ||
        JSON.stringify(detail.genres) !== JSON.stringify(["Drama", "Mistério"])
    )
        failures.push(
            "[android-compose-details] metadados principais não foram preservados no snapshot",
        );
    if (
        detail.videos?.length !== 2 ||
        detail.videos[0]?.id !== "episode-1" ||
        detail.videos[0]?.title !== "Episódio um" ||
        detail.videos[0]?.season !== 1 ||
        detail.videos[0]?.episode !== 1 ||
        detail.videos[1]?.season !== 2
    )
        failures.push(
            "[android-compose-details] episódios, temporadas ou numeração não foram preservados",
        );
    if (
        JSON.stringify(detail).includes("transportUrl") ||
        JSON.stringify(detail).includes("https://")
    )
        failures.push(
            "[android-compose-details] snapshot de detalhes contém URL que não pertence ao modelo visual",
        );

    const activitySource = await readFile(
        resolve(
            WEB,
            "../src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/CineHubComposeShellActivity.kt",
        ),
        "utf8",
    );
    const catalogParser = activitySource.match(
        /internal fun parsePreviewCatalogs\([\s\S]*?\n}\n/,
    )?.[0];
    const detailParser = activitySource.match(
        /internal fun parseComposeDetail\([\s\S]*?\n}\n/,
    )?.[0];
    if (
        !catalogParser ||
        ![
            'optJSONArray("rows")',
            'optJSONArray("metas")',
            'optString("id")',
            'optString("type")',
            'optString("catalogKind")',
            'optString("poster")',
        ].every((field) => catalogParser.includes(field))
    )
        failures.push(
            "[android-compose-catalog] parser Kotlin deixou de consumir campos exigidos pelo contrato de catálogo",
        );
    if (
        !detailParser ||
        ![
            'optString("id")',
            'optString("kind")',
            'optString("contentKind")',
            'optString("description")',
            'optString("releaseInfo")',
            'optString("imdbRating")',
            'optJSONArray("genres")',
            'optJSONArray("videos")',
        ].every((field) => detailParser.includes(field))
    )
        failures.push(
            "[android-compose-details] parser Kotlin deixou de consumir campos exigidos pelo contrato de detalhes",
        );
    if (errors.length)
        failures.push(
            ...errors.map(
                (error) => `[android-compose-catalog-details] ${error}`,
            ),
        );
    await page.close();
}

async function checkAndroidComposeSettingsAndAddonContracts() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.addInitScript(fixturesWithConsent);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );

    const settingsOpened = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 1,
            type: "navigate",
            payload: { route: "settings" },
        }),
    );
    if (!settingsOpened)
        failures.push(
            "[android-compose-contract] evento de abertura de configurações rejeitado",
        );

    const settingsSaved = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 2,
            type: "settings_save",
            payload: {
                theme: "dark",
                subtitleLanguage: "en",
                skipSegments: "false",
                telemetryEnabled: "false",
                showTorrentStats: "true",
            },
        }),
    );
    if (!settingsSaved)
        failures.push(
            "[android-compose-contract] evento settings_save rejeitado",
        );

    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "settings"
                )
                    return false;
                const snapshot = JSON.parse(call.args.payload || "{}");
                return (
                    snapshot.theme === "dark" &&
                    snapshot.subtitleLanguage === "en" &&
                    snapshot.skipSegments === false &&
                    snapshot.telemetryEnabled === false &&
                    snapshot.showTorrentStats === true &&
                    snapshot.message === "Configurações salvas."
                );
            }),
        null,
        { timeout: 10_000 },
    );

    const addonInstallAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: window.CineHubNative.sessionId,
            sequence: 3,
            type: "addon_manual_install",
            payload: { url: "https://addons.example/manifest.json" },
        }),
    );
    if (!addonInstallAccepted)
        failures.push(
            "[android-compose-contract] evento addon_manual_install rejeitado",
        );

    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "install_addon" &&
                    call.args?.url === "https://addons.example/manifest.json",
            ) &&
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "addons" &&
                    JSON.parse(call.args.payload || "{}").message ===
                        "Addon instalado.",
            ),
        null,
        { timeout: 10_000 },
    );

    const result = await page.evaluate(() => ({
        installCalls: window.__calls.filter(
            (call) => call.cmd === "install_addon",
        ).length,
        rawUrlsInSnapshots: window.__calls
            .filter(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session",
            )
            .some((call) =>
                (call.args?.payload || "").includes(
                    "https://addons.example/manifest.json",
                ),
            ),
    }));
    if (result.installCalls !== 1)
        failures.push(
            "[android-compose-contract] instalação manual acionou o backend mais de uma vez",
        );
    if (result.rawUrlsInSnapshots)
        failures.push(
            "[android-compose-contract] URL de instalação vazou para snapshot visual Compose",
        );
    if (errors.length)
        failures.push(
            ...errors.map((error) => `[android-compose-contract] ${error}`),
        );
    await page.close();
}

async function checkAndroidComposeStreamAndAddonContracts() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (error) => errors.push(error.message));
    await page.addInitScript(`${fixturesWithConsent}
(() => {
    const originalInvoke = window.__TAURI__.core.invoke;
    window.__streamCalls = 0;
    window.__rejectAddonInstall = false;
    window.__timeoutStreams = false;
    window.__TAURI__.core.invoke = async (command, args) => {
        if (command === "streams") {
            window.__streamCalls += 1;
            if (window.__timeoutStreams) {
                throw new Error("request timeout: private stream endpoint");
            }
            return {
                streams: [{
                    name: "Addon privado",
                    title: "1080p · H.264",
                    addonName: "Provedor de teste",
                    url: "https://stream.private.invalid/video.mkv",
                    infoHash: "0123456789abcdef0123456789abcdef01234567",
                    behaviorHints: { proxyHeaders: { request: { Authorization: "private-token" } } },
                }],
                subtitles: [{ lang: "pt", url: "https://subs.private.invalid/sub.vtt" }],
                errors: [],
            };
        }
        if (command === "list_addons") {
            return [{
                transportUrl: "https://addon.private.invalid/manifest.json",
                manifest: {
                    id: "addon.private",
                    name: "Addon instalado",
                    description: "Addon de contrato",
                },
            }];
        }
        if (command === "install_addon" && window.__rejectAddonInstall) {
            throw new Error("private addon installation failure");
        }
        return originalInvoke(command, args);
    };
})();`);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );

    const emit = (sequence, type, payload = {}) =>
        page.evaluate(
            ({ sequence, type, payload }) =>
                window.CineHubNative.onEvent({
                    sessionId: window.CineHubNative.sessionId,
                    sequence,
                    type,
                    payload,
                }),
            { sequence, type, payload },
        );

    if (
        !(await emit(1, "stream_select", {
            action: "sources",
            id: "tt1",
            kind: "movie",
            contentKind: "",
        }))
    ) {
        failures.push(
            "[android-compose-streams] evento de busca de fontes rejeitado",
        );
    }
    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "streams"
                )
                    return false;
                const snapshot = JSON.parse(call.args.payload || "{}");
                return snapshot.options?.[0]?.name === "Addon privado";
            }),
        null,
        { timeout: 10_000 },
    );
    const streamSnapshot = await page.evaluate(() => {
        const call = [...window.__calls]
            .reverse()
            .find(
                (entry) =>
                    entry.cmd === "plugin:exoplayer|update_compose_session" &&
                    entry.args?.screen === "streams" &&
                    JSON.parse(entry.args?.payload || "{}").options?.length,
            );
        return JSON.parse(call?.args?.payload || "{}");
    });
    const streamJson = JSON.stringify(streamSnapshot);
    if (
        streamSnapshot.options?.length !== 1 ||
        streamSnapshot.options[0]?.title !== "1080p · H.264" ||
        streamSnapshot.options[0]?.playable !== true ||
        streamSnapshot.options[0]?.addon !== "Provedor de teste"
    ) {
        failures.push(
            "[android-compose-streams] campos de apresentação ou disponibilidade da fonte foram perdidos",
        );
    }
    if (
        streamJson.includes("stream.private.invalid") ||
        streamJson.includes("subs.private.invalid") ||
        streamJson.includes("0123456789abcdef0123456789abcdef01234567") ||
        streamJson.includes("private-token") ||
        streamJson.includes("transportUrl")
    ) {
        failures.push(
            "[android-compose-streams] snapshot expôs URL, hash, cabeçalho ou segredo de transporte",
        );
    }

    if (!(await emit(2, "stream_pick", { index: -1, action: "retry" }))) {
        failures.push("[android-compose-streams] evento de retry rejeitado");
    }
    await page.waitForFunction(
        () =>
            window.__calls.filter(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "streams" &&
                    JSON.parse(call.args.payload || "{}").options?.length,
            ).length >= 2,
        null,
        { timeout: 10_000 },
    );
    await page.evaluate(() => {
        window.__timeoutStreams = true;
    });
    if (!(await emit(3, "stream_pick", { index: -1, action: "retry" }))) {
        failures.push(
            "[android-compose-streams] retry após falha foi rejeitado",
        );
    }
    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "streams"
                )
                    return false;
                const snapshot = JSON.parse(call.args.payload || "{}");
                return (
                    snapshot.message ===
                    "A busca de fontes demorou demais. Tente novamente."
                );
            }),
        null,
        { timeout: 10_000 },
    );
    const timeoutSnapshot = await page.evaluate(() => {
        const call = [...window.__calls]
            .reverse()
            .find(
                (entry) =>
                    entry.cmd === "plugin:exoplayer|update_compose_session" &&
                    entry.args?.screen === "streams",
            );
        return call?.args?.payload || "";
    });
    if (
        timeoutSnapshot.includes("private stream endpoint") ||
        timeoutSnapshot.includes("stream.private.invalid")
    ) {
        failures.push(
            "[android-compose-streams] timeout expôs detalhes privados do erro",
        );
    }

    if (!(await emit(4, "navigate", { route: "addons" }))) {
        failures.push(
            "[android-compose-addons] navegação para addons rejeitada",
        );
    }
    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "addons"
                )
                    return false;
                const snapshot = JSON.parse(call.args.payload || "{}");
                return snapshot.installed?.[0]?.name === "Addon instalado";
            }),
        null,
        { timeout: 10_000 },
    );
    const addonSnapshot = await page.evaluate(() => {
        const call = [...window.__calls]
            .reverse()
            .find(
                (entry) =>
                    entry.cmd === "plugin:exoplayer|update_compose_session" &&
                    entry.args?.screen === "addons",
            );
        return JSON.parse(call?.args?.payload || "{}");
    });
    const addonJson = JSON.stringify(addonSnapshot);
    if (
        addonSnapshot.installed?.[0]?.id !== "installed-0" ||
        addonSnapshot.installed?.[0]?.description !== "Addon de contrato" ||
        !Array.isArray(addonSnapshot.community)
    ) {
        failures.push(
            "[android-compose-addons] modelo de addons instalados/comunidade incompleto",
        );
    }
    if (
        addonJson.includes("addon.private.invalid") ||
        addonJson.includes("transportUrl")
    ) {
        failures.push(
            "[android-compose-addons] snapshot expôs URL privada do manifesto",
        );
    }

    await page.evaluate(() => {
        window.__rejectAddonInstall = true;
    });
    if (
        !(await emit(5, "addon_action", {
            action: "install",
            addonId: "installed-0",
        }))
    ) {
        failures.push(
            "[android-compose-addons] evento de instalação rejeitado",
        );
    }
    await page.waitForFunction(
        () =>
            window.__calls.some((call) => {
                if (
                    call.cmd !== "plugin:exoplayer|update_compose_session" ||
                    call.args?.screen !== "addons"
                )
                    return false;
                const snapshot = JSON.parse(call.args.payload || "{}");
                return (
                    snapshot.message ===
                    "Não foi possível concluir a operação do addon."
                );
            }),
        null,
        { timeout: 10_000 },
    );
    const installFailure = await page.evaluate(() => {
        const calls = window.__calls.filter(
            (call) => call.cmd === "plugin:exoplayer|update_compose_session",
        );
        return calls.some((call) =>
            (call.args?.payload || "").includes(
                "private addon installation failure",
            ),
        );
    });
    if (installFailure) {
        failures.push(
            "[android-compose-addons] erro bruto de instalação vazou para snapshot Compose",
        );
    }

    const rejectedSession = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_from_another_activity",
            sequence: 99,
            type: "navigate",
            payload: { route: "home" },
        }),
    );
    const rejectedReplay = await emit(5, "navigate", { route: "home" });
    if (rejectedSession || rejectedReplay) {
        failures.push(
            "[android-compose-session] evento de outra sessão ou sequência repetida foi aceito",
        );
    }
    if (errors.length)
        failures.push(
            ...errors.map(
                (error) => `[android-compose-streams-addons] ${error}`,
            ),
        );
    await page.close();
}

async function checkAndroidComposeDataErrors() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    const errors = [];
    page.on("pageerror", (e) => errors.push(e.message));
    await page.addInitScript(`${fixtures}
(() => {
  const originalInvoke = window.__TAURI__.core.invoke;
  window.__TAURI__.core.invoke = async (command, args) => {
    if (command === 'meta') throw new Error('metadata private failure');
    if (command === 'list_addons') throw new Error('addon private failure');
    return originalInvoke(command, args);
  };
})();
`);
    await page.goto(`${base}/#/`);
    await page.waitForFunction(
        () => window.CineHubNative?.sessionId === "session_0123456789",
        null,
        { timeout: 15_000 },
    );

    const detailAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 1,
            type: "detail_open",
            payload: { id: "tt1", kind: "movie", contentKind: "" },
        }),
    );
    if (!detailAccepted)
        failures.push("[android-compose-errors] detail_open event rejected");
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "details" &&
                    JSON.parse(
                        call.args?.payload || "{}",
                    ).description?.includes(
                        "Não foi possível carregar os detalhes",
                    ),
            ),
        { timeout: 10_000 },
    );

    const sourcesAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 2,
            type: "stream_select",
            payload: {
                action: "sources",
                id: "tt1",
                kind: "movie",
                contentKind: "",
            },
        }),
    );
    if (!sourcesAccepted)
        failures.push("[android-compose-errors] stream_select event rejected");
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "streams" &&
                    JSON.parse(call.args?.payload || "{}").message?.includes(
                        "Não foi possível preparar a busca de fontes",
                    ),
            ),
        { timeout: 10_000 },
    );

    const addonsAccepted = await page.evaluate(() =>
        window.CineHubNative.onEvent({
            sessionId: "session_0123456789",
            sequence: 3,
            type: "navigate",
            payload: { route: "addons" },
        }),
    );
    if (!addonsAccepted)
        failures.push(
            "[android-compose-errors] addons navigation event rejected",
        );
    await page.waitForFunction(
        () =>
            window.__calls.some(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session" &&
                    call.args?.screen === "addons" &&
                    JSON.parse(call.args?.payload || "{}").message?.includes(
                        "Não foi possível carregar os addons",
                    ),
            ),
        { timeout: 10_000 },
    );
    const safeMessages = await page.evaluate(() => {
        const payloads = window.__calls
            .filter(
                (call) =>
                    call.cmd === "plugin:exoplayer|update_compose_session",
            )
            .map((call) => call.args?.payload || "{}")
            .join("\n");
        return {
            rawMetadataErrorLeaked: payloads.includes(
                "metadata private failure",
            ),
            rawAddonErrorLeaked: payloads.includes("addon private failure"),
        };
    });
    if (
        safeMessages.rawMetadataErrorLeaked ||
        safeMessages.rawAddonErrorLeaked
    ) {
        failures.push(
            "[android-compose-errors] texto bruto de erro do backend vazou para snapshots Compose",
        );
    }
    if (errors.length)
        failures.push(...errors.map((e) => `[android-compose-errors] ${e}`));
    await page.close();
}

async function checkAndroidComposeStartupFailure() {
    const page = await browser.newPage({
        viewport: { width: 1280, height: 720 },
        userAgent:
            "Mozilla/5.0 (Linux; Android 11; Google TV) AppleWebKit/537.36 Chrome/120.0 Safari/537.36",
    });
    await page.addInitScript(fixtures);
    await page.addInitScript(() => {
        window.__rejectComposeSession = true;
    });
    await page.goto(`${base}/#/`);
    const fatal = await page.waitForSelector("#android-compose-fatal", {
        timeout: 15_000,
    });
    const state = await page.evaluate(() => ({
        unavailable: document.body.classList.contains(
            "android-compose-unavailable",
        ),
        fatalDisplay: getComputedStyle(
            document.querySelector("#android-compose-fatal"),
        ).display,
        sidebarHidden:
            getComputedStyle(document.querySelector(".sidebar")).display ===
            "none",
        mainHidden:
            getComputedStyle(document.querySelector("#main-content"))
                .display === "none",
        message:
            document.querySelector("#android-compose-fatal-message")
                ?.textContent || "",
    }));
    if (
        !fatal ||
        !state.unavailable ||
        state.fatalDisplay === "none" ||
        !state.sidebarHidden ||
        !state.mainHidden ||
        !state.message.includes("interface Web foi bloqueada")
    ) {
        failures.push(
            "[android-compose] falha ao iniciar Compose expôs a interface Web como fallback",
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
    await checkAndroidComposePlayerProgressContract();
    await checkAndroidComposeCatalogAndDetailContracts();
    await checkAndroidComposeSettingsAndAddonContracts();
    await checkAndroidComposeStreamAndAddonContracts();
    await checkAndroidComposeSessionQueueIsolation();
    await checkAndroidComposeHomeProgressiveStatesAndRetry();
    await checkAndroidComposeHomeRetryDoesNotBlockNavigation();
    await checkAndroidComposeConsent();
    await checkAndroidComposeBootstrapIsSingleFlight();
    await checkAndroidComposeNavigationStack();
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
    await checkTv({ width: 960, height: 540 }, "Google TV layout compacto");
    await checkTv({ width: 1280, height: 720 }, "Google TV 720p");
    await checkTv({ width: 1920, height: 1080 }, "Google TV 1080p");
    await checkTv(
        { width: 960, height: 540 },
        "Google TV 4K com escala lógica",
        4,
    );
    await checkTv({ width: 3840, height: 2160 }, "Google TV 4K nativo");
    await checkBackupImport();
    await checkUntrustedMetadataEscaping();
    await checkWindowsPlayer();
    await checkWindowsNativeOverlayClose();
    await checkWindowsNativePlayerSerialization();
    await checkWindowsOverlayFailureKeepsPlayback();
    await checkWindowsPlayerFailure();
    await checkAndroidPlayer();
    await checkAndroidPlayerFallback();
    await checkAndroidComposeDataErrors();
    await checkAndroidComposeStartupFailure();
} finally {
    await browser.close();
    server.close();
}
if (failures.length) {
    console.error("Falhas:\n- " + failures.join("\n- "));
    process.exit(1);
}
console.log(
    "Smoke test ok: rotas, acessibilidade e navegação em celular, desktop e Google TV.",
);
