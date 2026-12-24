// Testes de regressão da navegação D-pad usando o script real da aplicação.
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, join, normalize, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright";

const WEB = resolve(fileURLToPath(new URL("../../web/", import.meta.url)));
const server = createServer(async (req, res) => {
    const path = normalize(
        decodeURIComponent(new URL(req.url, "http://x").pathname),
    );
    // Preserve a real HTTP origin without loading the app bundle before controlled injection.
    if (path === "/__remote-navigation-test-fixture") {
        res.writeHead(200, { "Content-Type": "text/html" });
        return res.end(
            "<!doctype html><html><head><title>D-pad test fixture</title></head><body></body></html>",
        );
    }
    const file = join(WEB, path === "/" ? "index.html" : path);
    if (!file.startsWith(WEB)) return res.writeHead(403).end();
    try {
        const body = await readFile(file);
        res.writeHead(200, {
            "Content-Type":
                extname(file) === ".js" ? "text/javascript" : "text/html",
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
const browser = await chromium.launch();
const failures = [];
// O primeiro foco numa tela de TV deve ser o controle principal do conteúdo,
// não a busca global que fica fixa no topo.
const initialFocusPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
initialFocusPage.on("pageerror", (error) =>
    failures.push("[initial focus] erro JS: " + error.message),
);
await initialFocusPage.setContent(`<!doctype html><html><head>
  <style>
    body { margin: 0; }
    .topbar { position: fixed; top: 0; right: 0; }
    #main-content { padding: 80px 40px; }
    .row { display: flex; gap: 20px; }
    .skip-link { position: fixed; top: 12px; left: 12px; padding: 12px 18px; transform: translateY(-180%); }
    .skip-link:focus { transform: translateY(0); }
  </style>
</head><body class="tv-mode">
  <button class="skip-link" id="tv-skip">Pular para o conteúdo</button>
  <header class="topbar"><input id="q" type="search" aria-label="Busca global"></header>
  <aside class="sidebar"><nav id="nav-main"><a id="nav-home" class="active" href="#/">Início</a></nav></aside>
  <main id="main-content"><section id="view"><section class="row"><a class="card" id="initial-primary" href="#/detail">Primeiro título</a></section></section></main>
  
</body></html>`);
// Simula o WebView/launcher entregando foco ao primeiro botão antes do script remoto iniciar.
await initialFocusPage.locator("#tv-skip").focus();
await initialFocusPage.addScriptTag({ url: base + "/remote-navigation.js" });
await initialFocusPage.evaluate(() =>
    document.dispatchEvent(new Event("DOMContentLoaded")),
);
try {
    await initialFocusPage.waitForFunction(
        () => document.activeElement?.id === "initial-primary",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[initial focus] abertura da tela não focou o primeiro controle principal do conteúdo",
    );
}
if (await initialFocusPage.evaluate(() => document.activeElement?.id === "q")) {
    failures.push(
        "[initial focus] a busca global não deve roubar o foco inicial da Google TV",
    );
}
const skipLinkState = await initialFocusPage.evaluate(() => ({
    focused: document.activeElement?.id === "tv-skip",
    visible: (() => {
        const rect = document.querySelector("#tv-skip").getBoundingClientRect();
        return rect.bottom > 0 && rect.top < innerHeight;
    })(),
}));
if (skipLinkState.focused)
    failures.push(
        "[initial focus] o atalho Pular para o conteúdo não deve receber o foco inicial da Google TV",
    );
if (skipLinkState.visible)
    failures.push(
        "[initial focus] o atalho Pular para o conteúdo não deve aparecer sozinho na abertura da Google TV",
    );
await initialFocusPage.close();

const page = await browser.newPage({ viewport: { width: 1000, height: 700 } });
// Use an HTTP fixture without loading index.html: it would register a second
// remote-navigation.js instance before the controlled injection below.
await page.goto(`${base}/__remote-navigation-test-fixture`);
const errors = [];
page.on("pageerror", (error) => errors.push(error.message));

await page.setContent(`<!doctype html><html><head><style>
  * { box-sizing: border-box; }
  body { margin: 0; font: 16px sans-serif; }
  .sidebar { position: absolute; left: 0; top: 0; width: 1000px; height: 80px; }
  #nav-main { display: flex; flex-direction: row; align-items: center; gap: 12px; }
  #main-content { position: absolute; left: 0; top: 100px; width: 980px; height: 550px; }
  .topbar { position: absolute; top: 0; right: 0; }
  #view { padding-top: 20px; }
  .strip { display: flex; gap: 12px; width: 600px; height: 90px; margin-bottom: 80px; }
  .strip a, #nav-main a, button, input { display: inline-flex; align-items: center; justify-content: center; width: 90px; height: 60px; }
  dialog { margin: 100px auto; }
</style></head><body>
  <aside class="sidebar"><nav id="nav-main">
    <a id="nav-home" href="#home" class="active" aria-current="page">Início</a>
    <a id="nav-movies" href="#movies">Filmes</a>
  </nav></aside>
  <main id="main-content">
    <header class="topbar"><input id="search" value="ABCD" aria-label="Busca"></header>
    <section id="view">
      <section class="row" id="category-one">
        <div class="strip" id="row-one">
          <a id="card-1" href="#one">Cartaz 1</a><a id="card-2" href="#two">Cartaz 2</a><a id="card-3" href="#three">Cartaz 3</a>
        </div>
      </section>
      <section class="row" id="category-two">
        <div class="strip" id="row-two">
          <a id="card-4" href="#four">Cartaz 4</a><a id="card-5" href="#five">Cartaz 5</a><a id="card-6" href="#six">Cartaz 6</a>
        </div>
        <button class="more" data-focus-key="load-more">Carregar mais</button>
      </section>
      <button id="action">Ação</button>
      <label><input id="remote-toggle" type="checkbox"> Opção de teste</label>
      <label><input id="remote-radio" type="radio" name="remote-choice"> Escolha de teste</label>
    </section>
  </main>
  <dialog id="test-dialog"><button id="dialog-first" value="cancel">Primeiro</button><button id="dialog-last">Último</button></dialog>
  <div id="player" class="hidden"><button id="close-player">Fechar player</button></div>
  <div id="toast" class="hidden"></div>
</body></html>`);
await page.addScriptTag({ url: `${base}/remote-navigation.js` });

async function press(key) {
    await page.keyboard.press(key);
}
async function focused() {
    return page.evaluate(
        () =>
            document.activeElement?.id ||
            document.activeElement?.getAttribute("data-focus-key"),
    );
}
async function expectFocus(id, label) {
    const actual = await focused();
    if (actual !== id)
        failures.push(
            `[remote-navigation] ${label}: esperado ${id}, recebido ${actual}`,
        );
}
async function expectBodyFocus(label) {
    const isBodyFocused = await page.evaluate(
        () => document.activeElement === document.body,
    );
    if (!isBodyFocused) {
        const actual = await page.evaluate(() => {
            const el = document.activeElement;
            return el
                ? `${el.tagName.toLowerCase()}#${el.id || "(sem id)"}`
                : "nenhum elemento";
        });
        failures.push(
            `[remote-navigation] ${label}: esperado foco no body, recebido ${actual}`,
        );
    }
}
async function setActiveNavigation(id) {
    await page.evaluate((activeId) => {
        document.querySelectorAll("#nav-main a").forEach((item) => {
            const selected = item.id === activeId;
            item.classList.toggle("active", selected);
            if (selected) item.setAttribute("aria-current", "page");
            else item.removeAttribute("aria-current");
        });
    }, id);
}

// Horizontal: avança e recua dentro do mesmo trilho.
await page.locator("#card-1").focus();
await press("ArrowRight");
await expectFocus("card-2", "seta direita no trilho");
await press("ArrowRight");
await expectFocus("card-3", "segunda seta direita no trilho");
await press("ArrowLeft");
await expectFocus("card-2", "seta esquerda no trilho");

// As bordas dos trilhos não fazem wrap nem desviam para a barra superior.
await page.locator("#card-2").focus();
await press("ArrowLeft");
await expectFocus("card-1", "seta esquerda move para o card anterior");
await page.locator("#card-1").focus();
await press("ArrowLeft");
await expectFocus(
    "card-1",
    "início do trilho mantém o foco, sem wrap para a navegação",
);

// O mesmo limite vale em qualquer trilho.
await page.locator("#card-4").focus();
await press("ArrowLeft");
await expectFocus(
    "card-4",
    "início do segundo trilho não salta para a navegação",
);

// Categorias são grupos de foco: navegação horizontal não escapa para outra linha.
await page.locator("#card-3").focus();
await press("ArrowRight");
await expectFocus(
    "card-3",
    "fim do trilho deve manter o foco, sem saltar para outra categoria",
);

// Cima/baixo navegam entre linhas sem desviar para o menu lateral.
await page.locator("#card-1").focus();
await press("ArrowDown");
await expectFocus("card-4", "seta para baixo entre trilhos");
await press("ArrowUp");
await expectFocus("card-1", "seta para cima entre trilhos");
await press("ArrowUp");
await expectFocus(
    "nav-home",
    "primeiro trilho retorna ao menu quando não há destaque acima",
);

await page.locator("#card-3").focus();
await press("ArrowUp");
await expectFocus(
    "nav-home",
    "seta para cima não deve saltar diagonalmente para a busca",
);
await page.locator("#card-6").focus();
await press("ArrowDown");
await expectFocus(
    "card-6",
    "limite inferior não pode saltar diagonalmente para ação",
);

// Os trilhos restauram o último cartão usado no grupo adjacente; o primeiro
// cartão só é usado quando a categoria ainda não tem histórico de foco.
await page.locator("#card-2").focus();
await press("ArrowDown");
await expectFocus(
    "card-6",
    "descida restaura o último cartão focado no próximo trilho",
);
await press("ArrowUp");
await expectFocus(
    "card-2",
    "subida restaura o último cartão focado no trilho anterior",
);

// Ao sair de uma categoria e voltar, o foco interno deve ser restaurado.
// O segundo cartão da segunda fileira não pode ser substituído pelo primeiro.
await page.locator("#card-5").focus();
await press("ArrowUp");
await expectFocus(
    "card-2",
    "subir da segunda fileira restaura a posição lembrada na primeira",
);
await press("ArrowDown");
await expectFocus(
    "card-5",
    "descer novamente restaura o último cartão usado na segunda fileira",
);

// O controle de paginação também tem identidade própria e não deve voltar
// para o primeiro cartaz quando o usuário retorna ao trilho.
await page.locator("#category-two .more").focus();
await press("ArrowUp");
await expectFocus(
    "card-2",
    "subir enquanto Carregar mais está focado restaura a fileira anterior",
);
await press("ArrowDown");
await expectFocus(
    "load-more",
    "retornar ao trilho restaura o controle Carregar mais",
);

// Um trilho menor continua a receber foco pelo seu primeiro item; não há
// cálculo de coluna dependente da quantidade de cards disponíveis.
await page.evaluate(() => {
    const row = document.createElement("section");
    row.className = "row";
    row.id = "category-three";
    row.innerHTML =
        '<div class="strip"><a id="card-7" href="#seven">Cartaz 7</a><a id="card-8" href="#eight">Cartaz 8</a></div>';
    document.querySelector("#view").append(row);
});
await page.locator("#card-6").focus();
await press("ArrowDown");
await expectFocus("card-7", "entrada no próximo trilho usa seu primeiro card");
await press("ArrowUp");
await expectFocus(
    "card-6",
    "retorno restaura o último card usado no trilho anterior",
);
await press("ArrowUp");
await expectFocus("card-2", "subir mais uma seção restaura a posição lembrada");
await page.locator("#card-8").focus();
await press("ArrowRight");
await expectFocus("card-8", "seta direita não faz wrap no fim do trilho");
await press("ArrowDown");
await expectFocus("card-8", "último trilho não salta para ações fora da seção");

// Os grupos mantêm o último foco interno quando o usuário sobe ao destaque.
await page.evaluate(() => {
    const hero = document.createElement("section");
    hero.className = "billboard";
    hero.innerHTML = '<button id="hero-primary">Assistir</button>';
    document.querySelector("#view").prepend(hero);
});
await page.locator("#card-2").focus();
await press("ArrowUp");
await expectFocus(
    "hero-primary",
    "primeiro trilho retorna ao botão principal do destaque",
);
await press("ArrowDown");
await expectFocus(
    "card-2",
    "destaque restaura o último cartão focado no grupo",
);

// TabRow: esquerda/direita percorrem destinos adjacentes; DOWN entra no conteúdo.
await page.locator("#nav-home").focus();
await press("ArrowRight");
await expectFocus("nav-movies", "seta direita percorre a barra superior");
await press("ArrowLeft");
await expectFocus("nav-home", "seta esquerda retorna ao destino anterior");
await press("ArrowLeft");
await expectFocus("nav-home", "primeiro destino não faz wrap para o fim");
await press("ArrowDown");
if (
    !(await page.evaluate(() =>
        document
            .querySelector("#main-content")
            .contains(document.activeElement),
    ))
) {
    failures.push(
        "[remote-navigation] DOWN na barra superior não entrou no conteúdo",
    );
}

// Compatibilidade com códigos de tecla DPAD usados por alguns controles Android.
await page.locator("#card-1").focus();
await page.evaluate(() =>
    document.activeElement.dispatchEvent(
        new KeyboardEvent("keydown", {
            key: "Unidentified",
            keyCode: 22,
            which: 22,
            bubbles: true,
            cancelable: true,
        }),
    ),
);
await expectFocus("card-2", "keyCode DPAD_RIGHT (22)");

// Campos de texto mantêm o cursor nas setas horizontais.
await page.locator("#search").focus();
await page.locator("#search").evaluate((el) => el.setSelectionRange(2, 2));
await press("ArrowLeft");
const cursor = await page
    .locator("#search")
    .evaluate((el) => el.selectionStart);
if (cursor !== 1)
    failures.push(
        `[remote-navigation] seta esquerda moveu o foco em vez do cursor (posição ${cursor})`,
    );

// Enter ativa o elemento focado exatamente uma vez.
await page.locator("#action").focus();
await page.evaluate(() => {
    window.__actionCount = 0;
    document
        .querySelector("#action")
        .addEventListener("click", () => window.__actionCount++);
});
await press("Enter");
if ((await page.evaluate(() => window.__actionCount)) !== 1)
    failures.push(
        "[remote-navigation] Enter não ativou o botão exatamente uma vez",
    );

// OK do controle remoto deve ativar checkboxes e radio buttons sem depender de Tab.
await page.locator("#remote-toggle").focus();
await page.evaluate(() => {
    window.__toggleChangeCount = 0;
    document
        .querySelector("#remote-toggle")
        .addEventListener("change", () => window.__toggleChangeCount++);
    document.querySelector("#remote-toggle").dispatchEvent(
        new KeyboardEvent("keydown", {
            key: "DPAD_CENTER",
            keyCode: 23,
            which: 23,
            bubbles: true,
            cancelable: true,
        }),
    );
});
if (!(await page.locator("#remote-toggle").isChecked()))
    failures.push(
        "[remote-navigation] OK/DPAD_CENTER não marcou o checkbox focado",
    );
if ((await page.evaluate(() => window.__toggleChangeCount)) !== 1)
    failures.push(
        "[remote-navigation] OK/DPAD_CENTER não deve alternar o checkbox mais de uma vez",
    );

await page.locator("#remote-radio").focus();
await page.evaluate(() => {
    window.__radioChangeCount = 0;
    document
        .querySelector("#remote-radio")
        .addEventListener("change", () => window.__radioChangeCount++);
    document.querySelector("#remote-radio").dispatchEvent(
        new KeyboardEvent("keydown", {
            key: "DPAD_CENTER",
            keyCode: 23,
            which: 23,
            bubbles: true,
            cancelable: true,
        }),
    );
});
if (!(await page.locator("#remote-radio").isChecked()))
    failures.push(
        "[remote-navigation] OK/DPAD_CENTER não selecionou o radio focado",
    );
if ((await page.evaluate(() => window.__radioChangeCount)) !== 1)
    failures.push(
        "[remote-navigation] OK/DPAD_CENTER não deve selecionar o radio mais de uma vez",
    );

// Em Google TV, OK direto no controle inicial também ativa o modo remoto.
// A abertura assíncrona de detalhes deve transferir o foco ao botão principal.
const directOkPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
directOkPage.on("pageerror", (error) =>
    failures.push("[direct OK] erro JS: " + error.message),
);
await directOkPage.setContent(
    '<!doctype html><html><body class="tv-mode"><aside class="sidebar"><nav id="nav-main"><a id="nav-movies" class="active" href="#/movies">Filmes</a></nav></aside><main id="main-content"><section id="view"><a id="detail-entry" href="#/detail">Abrir detalhes</a></section></main></body></html>',
);
await directOkPage.addScriptTag({ url: base + "/remote-navigation.js" });
await directOkPage.evaluate(() => {
    window.addEventListener("hashchange", () => {
        const view = document.querySelector("#view");
        view.replaceChildren();
        const destination = location.hash;
        const navItem = document.querySelector("#nav-movies");
        const selected = destination === "#/movies";
        navItem.classList.toggle("active", selected);
        if (selected) navItem.setAttribute("aria-current", "page");
        else navItem.removeAttribute("aria-current");
        setTimeout(() => {
            if (destination === "#/detail") {
                const primary = document.createElement("button");
                primary.id = "detail-primary";
                primary.textContent = "Reproduzir";
                view.append(primary);
            } else if (destination === "#/movies") {
                const primary = document.createElement("button");
                primary.id = "movies-primary";
                primary.textContent = "Primeiro filme";
                view.append(primary);
            } else {
                const homeCard = document.createElement("a");
                homeCard.id = "detail-entry";
                homeCard.href = "#/detail";
                homeCard.textContent = "Abrir detalhes";
                view.append(homeCard);
            }
        }, 80);
    });
});
await directOkPage.locator("#detail-entry").focus();
await directOkPage.keyboard.press("Enter");
await directOkPage.waitForFunction(() => location.hash === "#/detail");
try {
    await directOkPage.waitForFunction(
        () => document.activeElement?.id === "detail-primary",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[direct OK] foco não foi transferido para o primeiro controle após abrir detalhes diretamente pelo OK",
    );
}
// Voltar restaura o foco do cartão anterior, em vez de reiniciar a tela.
const backToHome = await directOkPage.evaluate(() => window.__cinehubBack());
if (backToHome !== true)
    failures.push(
        "[route focus] Voltar nativo não tratou o retorno à tela anterior",
    );
try {
    await directOkPage.waitForFunction(
        () =>
            location.hash === "" &&
            document.activeElement?.id === "detail-entry",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[route focus] a rota restaurada não recuperou o cartão que abriu os detalhes",
    );
}

// Selecionar uma seção no menu lateral deve colocar o foco no conteúdo novo.
await directOkPage.locator("#nav-movies").focus();
await directOkPage.keyboard.press("Enter");
await directOkPage.waitForFunction(() => location.hash === "#/movies");
try {
    await directOkPage.waitForFunction(
        () => document.activeElement?.id === "movies-primary",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[route focus] selecionar uma seção no menu não moveu o foco para o conteúdo",
    );
}
await directOkPage.close();

// Ao confirmar uma busca na Google TV, o foco vai para o primeiro resultado carregado.
const searchFocusPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
searchFocusPage.on("pageerror", (error) =>
    failures.push("[search focus] erro JS: " + error.message),
);
await searchFocusPage.setContent(
    '<!doctype html><html><body class="tv-mode"><main id="main-content"><section id="view"><form id="sf"><input id="sq" type="search" aria-label="Pesquisar"><button type="submit">Pesquisar</button></form><p id="search-status">Digite um título</p><div id="rows"></div></section></main></body></html>',
);
await searchFocusPage.addScriptTag({ url: base + "/remote-navigation.js" });
await searchFocusPage.evaluate(() => {
    window.__searchSubmitCount = 0;
    document.querySelector("#sf").addEventListener("submit", (event) => {
        event.preventDefault();
        window.__searchSubmitCount++;
        const results = document.querySelector("#rows");
        const status = document.querySelector("#search-status");
        results.setAttribute("aria-busy", "true");
        status.textContent = "Pesquisando…";
        setTimeout(() => {
            const row = document.createElement("section");
            row.className = "row";
            row.innerHTML =
                '<a class="card" id="search-result" href="#/detail/movie/search-result">Resultado</a>';
            results.replaceChildren(row);
            results.removeAttribute("aria-busy");
            status.textContent = "1 resultado";
        }, 80);
    });
});
await searchFocusPage.locator("#sq").focus();
await searchFocusPage.keyboard.press("Enter");
try {
    await searchFocusPage.waitForFunction(
        () => document.activeElement?.id === "search-result",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[search focus] Enter na busca não transferiu o foco ao primeiro resultado carregado",
    );
}
// DPAD_CENTER também confirma a busca quando o teclado envia keyCode 23.
await searchFocusPage.locator("#sq").focus();
await searchFocusPage.evaluate(() => {
    document.querySelector("#sq").dispatchEvent(
        new KeyboardEvent("keydown", {
            key: "Unidentified",
            keyCode: 23,
            which: 23,
            bubbles: true,
            cancelable: true,
        }),
    );
});
await searchFocusPage.waitForFunction(() => window.__searchSubmitCount === 2);
try {
    await searchFocusPage.waitForFunction(
        () => document.activeElement?.id === "search-result",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[search focus] DPAD_CENTER não confirmou a busca e transferiu o foco ao resultado",
    );
}
await searchFocusPage.close();

// A busca da aba Animes usa a mesma entrega de foco remoto dos demais destinos.
const animeSearchFocusPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
animeSearchFocusPage.on("pageerror", (error) =>
    failures.push("[anime search focus] erro JS: " + error.message),
);
await animeSearchFocusPage.setContent(
    '<!doctype html><html><body class="tv-mode"><main id="main-content"><section id="view"><form id="anime-search-form"><input id="anime-search-input" type="search" aria-label="Pesquisar animes"><button type="submit">Pesquisar</button><button id="anime-search-clear" type="button" hidden>Limpar</button></form><p id="anime-search-status">Pesquise pelo nome</p><div id="anime-search-results" role="region"></div></section></main></body></html>',
);
await animeSearchFocusPage.addScriptTag({
    url: base + "/remote-navigation.js",
});
await animeSearchFocusPage.evaluate(() => {
    document
        .querySelector("#anime-search-form")
        .addEventListener("submit", (event) => {
            event.preventDefault();
            const results = document.querySelector("#anime-search-results");
            const status = document.querySelector("#anime-search-status");
            results.setAttribute("aria-busy", "true");
            status.textContent = "Pesquisando animes…";
            setTimeout(() => {
                const row = document.createElement("section");
                row.className = "row";
                row.innerHTML =
                    '<a class="card" id="anime-search-result" href="#/detail/anime/resultado">Anime encontrado</a>';
                results.replaceChildren(row);
                results.removeAttribute("aria-busy");
                status.textContent = "1 resultado";
            }, 80);
        });
});
await animeSearchFocusPage.locator("#anime-search-input").focus();
await animeSearchFocusPage.keyboard.press("Enter");
try {
    await animeSearchFocusPage.waitForFunction(
        () => document.activeElement?.id === "anime-search-result",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[anime search focus] Enter na busca de animes não transferiu o foco ao primeiro resultado",
    );
}
await animeSearchFocusPage.close();

// A busca dentro de Filmes/Séries/Animes também transfere o foco após carregar,
// aguardando aria-busy=false para não prender o usuário no botão de pesquisa.
const catalogSearchFocusPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
catalogSearchFocusPage.on("pageerror", (error) =>
    failures.push("[catalog search focus] erro JS: " + error.message),
);
await catalogSearchFocusPage.setContent(
    '<!doctype html><html><body class="tv-mode"><main id="main-content"><section id="view"><form id="catalog-search-form"><input id="catalog-search-input" type="search" aria-label="Pesquisar neste catálogo"><button type="submit">Pesquisar</button></form><p id="catalog-search-status" role="status" aria-live="polite"></p><div id="catalog-search-results" hidden></div><div id="rows"></div></section></main></body></html>',
);
await catalogSearchFocusPage.addScriptTag({
    url: base + "/remote-navigation.js",
});
await catalogSearchFocusPage.evaluate(() => {
    document
        .querySelector("#catalog-search-form")
        .addEventListener("submit", (event) => {
            event.preventDefault();
            const results = document.querySelector("#catalog-search-results");
            const status = document.querySelector("#catalog-search-status");
            results.hidden = false;
            results.setAttribute("aria-busy", "true");
            status.textContent = "Pesquisando neste catálogo…";
            setTimeout(() => {
                const row = document.createElement("section");
                row.className = "row";
                row.innerHTML =
                    '<a class="card" id="catalog-search-result" href="#/detail/movie/catalog-result">Resultado do catálogo</a>';
                results.replaceChildren(row);
                results.removeAttribute("aria-busy");
                status.textContent = "1 resultado neste catálogo";
            }, 80);
        });
});
await catalogSearchFocusPage.locator("#catalog-search-input").focus();
await catalogSearchFocusPage.keyboard.press("Enter");
try {
    await catalogSearchFocusPage.waitForFunction(
        () => document.activeElement?.id === "catalog-search-result",
        null,
        { timeout: 1500 },
    );
} catch {
    failures.push(
        "[catalog search focus] Enter não transferiu o foco para o primeiro resultado após aria-busy=false",
    );
}
await catalogSearchFocusPage.close();

// Atualização progressiva de catálogos substitui os cartões. O D-pad deve
// recuperar o mesmo destino por identidade, sem voltar ao BODY.
const catalogRefreshPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
catalogRefreshPage.on("pageerror", (error) =>
    failures.push("[catalog refresh focus] erro JS: " + error.message),
);
await catalogRefreshPage.setContent(`<!doctype html><html><body class="tv-mode">
  <main id="main-content"><section id="view"><div id="rows">
    <section class="row"><a class="card" href="#/detail/movie/first">Primeiro</a><a class="card" href="#/detail/movie/second">Segundo</a></section>
  </div></section></main>
</body></html>`);
await catalogRefreshPage.addScriptTag({ url: `${base}/remote-navigation.js` });
await catalogRefreshPage.locator('a[href="#/detail/movie/second"]').focus();
await catalogRefreshPage.keyboard.press("ArrowLeft");
await catalogRefreshPage.waitForFunction(
    () =>
        document.activeElement?.getAttribute("href") === "#/detail/movie/first",
);
await catalogRefreshPage.evaluate(() => {
    document.querySelector("#rows").replaceChildren();
    const row = document.createElement("section");
    row.className = "row";
    row.innerHTML =
        '<a class="card" href="#/detail/movie/first">Primeiro atualizado</a><a class="card" href="#/detail/movie/second">Segundo atualizado</a>';
    document.querySelector("#rows").append(row);
});
try {
    await catalogRefreshPage.waitForFunction(
        () =>
            document.activeElement?.getAttribute("href") ===
            "#/detail/movie/first",
        null,
        { timeout: 1000 },
    );
} catch {
    failures.push(
        "[catalog refresh focus] atualização progressiva perdeu o foco do cartão que continuava disponível",
    );
}

// Se o item focado deixar de existir no novo catálogo, use o primeiro controle
// útil da rota como fallback em vez de manter o foco no BODY.
await catalogRefreshPage.keyboard.press("ArrowRight");
await catalogRefreshPage.evaluate(() => {
    document.querySelector("#rows").innerHTML =
        '<button id="catalog-refresh-fallback">Abrir catálogo</button>';
});
try {
    await catalogRefreshPage.waitForFunction(
        () => document.activeElement?.id === "catalog-refresh-fallback",
        null,
        { timeout: 1000 },
    );
} catch {
    failures.push(
        "[catalog refresh focus] remoção do cartão focado não acionou fallback visível",
    );
}
await catalogRefreshPage.close();

// O diálogo aberto pelo menu deve retornar ao menu, não ao último cartão focado.
await page.locator("#card-1").focus();
await page.locator("#nav-home").focus();
await page.locator("#test-dialog").evaluate((el) => el.showModal());
await page.locator("#test-dialog").evaluate((el) => el.close());
try {
    await page.waitForFunction(
        () => document.activeElement?.id === "nav-home",
        null,
        { timeout: 1000 },
    );
} catch {
    failures.push(
        "[modal focus] diálogo aberto pelo menu restaurou o foco ao último cartão em vez do menu",
    );
}
await page.evaluate(
    () =>
        new Promise((resolve) => {
            requestAnimationFrame(() => requestAnimationFrame(resolve));
        }),
);

// Ao fechar um diálogo, o foco retorna ao controle que o abriu.
await page.locator("#card-2").focus();
await page.locator("#test-dialog").evaluate((el) => el.showModal());
await page.locator("#test-dialog").evaluate((el) => el.close());
try {
    await page.waitForFunction(
        () => document.activeElement?.id === "card-2",
        null,
        { timeout: 1000 },
    );
} catch {
    failures.push(
        "[modal focus] fechar diálogo não restaurou o foco ao controle de origem",
    );
}
// Drena a restauração assíncrona da aplicação antes de iniciar outro ciclo modal.
await page.evaluate(
    () =>
        new Promise((resolve) => {
            requestAnimationFrame(() => requestAnimationFrame(resolve));
        }),
);

// Se o controle de origem desaparecer enquanto o diálogo está aberto,
// restaure um destino visível da rota em vez de deixar o foco perdido no BODY.
await page.locator("#card-2").focus();
await page.locator("#test-dialog").evaluate((el) => el.showModal());
await page.locator("#card-2").evaluate((el) => {
    el.style.display = "none";
});
await page.locator("#test-dialog").evaluate((el) => el.close());
try {
    // O destaque foi inserido antes deste cenário e é o primeiro controle visível da rota.
    await page.waitForFunction(
        () => document.activeElement?.id === "hero-primary",
        null,
        { timeout: 1000 },
    );
} catch {
    failures.push(
        "[modal focus] controle de origem ocultado não restaurou o foco ao controle principal visível da rota",
    );
}
await page.locator("#card-2").evaluate((el) => {
    el.style.display = "";
});

// Diálogos isolam o D-pad e não deixam o foco escapar para a tela de fundo.
await page.locator("#test-dialog").evaluate((el) => el.showModal());
await page.locator("#dialog-last").focus();
await press("ArrowRight");
await expectFocus("dialog-last", "seta não pode escapar do limite do diálogo");
await page.locator("#dialog-last").press("Tab");
await expectFocus("dialog-first", "Tab deve circular dentro do diálogo");
await page.locator("#test-dialog").evaluate((el) => el.close());

// Abrir detalhes por toque não pode ativar o modo remoto nem focar a busca.
await page.evaluate(() => {
    const card = document.querySelector("#card-1");
    card.dispatchEvent(
        new PointerEvent("pointerdown", {
            bubbles: true,
            pointerType: "touch",
        }),
    );
    card.focus();
    document.querySelector("#view").replaceChildren(); // skeleton enquanto os detalhes carregam
    document.querySelectorAll("#nav-main a").forEach((item) => {
        item.classList.remove("active");
        item.removeAttribute("aria-current");
    });
    location.hash = "#/detail/movie/touch-test";
});
await page.waitForTimeout(50);
await expectBodyFocus(
    "toque ao abrir detalhes deve deixar o foco no body, sem selecionar a busca",
);

// Mesmo com navegação por D-pad, uma tela de carregamento vazia não deve
// direcionar o foco para a barra de pesquisa do topo; quando o conteúdo chegar,
// o primeiro controle útil da nova tela deve receber o foco.
await page.evaluate(() => {
    const card = document.createElement("a");
    card.id = "keyboard-card";
    card.href = "#/detail/movie/remote-test";
    card.textContent = "Filme";
    document.querySelector("#view").append(card);
    card.focus();
});
await press("ArrowRight"); // ativa explicitamente a navegação remota
await page.evaluate(() => {
    document.querySelector("#view").replaceChildren();
    document.querySelectorAll("#nav-main a").forEach((item) => {
        item.classList.remove("active");
        item.removeAttribute("aria-current");
    });
    location.hash = "#/detail/movie/remote-test";
});
await page.waitForTimeout(50);
await expectBodyFocus(
    "carregamento de detalhes via D-pad deve manter o foco no body até os controles carregarem",
);
await page.evaluate(() => {
    setTimeout(() => {
        const primary = document.createElement("button");
        primary.id = "detail-primary";
        primary.textContent = "Reproduzir";
        document.querySelector("#view").append(primary);
    }, 120);
});
await page.waitForFunction(
    () => document.activeElement?.id === "detail-primary",
);
await expectFocus(
    "detail-primary",
    "foco deve ser restaurado quando os controles da tela carregarem",
);
if (await page.evaluate(() => document.activeElement?.id === "q")) {
    failures.push(
        "[remote-navigation] foco de rota assíncrona foi desviado para a busca",
    );
}

// O callback nativo Voltar deve dispensar o campo de texto antes de navegar.
await page.locator("#search").focus();
const textBackHandled = await page.evaluate(() => window.__cinehubBack());
if (textBackHandled !== true)
    failures.push(
        "[remote-navigation] Voltar nativo não tratou o campo de texto",
    );
await expectBodyFocus(
    "Voltar nativo deve retirar o foco do campo de texto e devolvê-lo ao body",
);

// Voltar fecha um diálogo usando a ação de cancelar, sem navegar por trás dele.
await page.locator("#test-dialog").evaluate((el) => el.showModal());
await page.locator("#dialog-first").evaluate((button) => {
    button.addEventListener("click", () => button.closest("dialog").close());
});
const dialogBackHandled = await page.evaluate(() => window.__cinehubBack());
if (dialogBackHandled !== true)
    failures.push("[remote-navigation] Voltar nativo não tratou o diálogo");
if (await page.locator("#test-dialog").evaluate((el) => el.open)) {
    failures.push("[remote-navigation] Voltar nativo não fechou o diálogo");
}

// Voltar fecha o player pela ação de fechamento já existente.
await page.locator("#close-player").evaluate((button) => {
    button.addEventListener("click", () =>
        document.querySelector("#player").classList.add("hidden"),
    );
});
await page.locator("#player").evaluate((el) => el.classList.remove("hidden"));
// Simula o estado real do player: o controle de fechar está focado, não a busca.
await page.locator("#close-player").focus();
const playerBackHandled = await page.evaluate(() => window.__cinehubBack());
if (playerBackHandled !== true)
    failures.push("[remote-navigation] Voltar nativo não tratou o player");
if (
    !(await page
        .locator("#player")
        .evaluate((el) => el.classList.contains("hidden")))
) {
    failures.push("[remote-navigation] Voltar nativo não fechou o player");
}

// Fora de overlays e campos, Voltar retorna à rota anterior.
// Use uma página isolada: os cenários anteriores alteram o histórico e podem
// deixar uma travessia assíncrona pendente no Chromium.
const historyBackPage = await browser.newPage({
    viewport: { width: 1000, height: 700 },
});
historyBackPage.on("pageerror", (error) =>
    failures.push("[history back] erro JS: " + error.message),
);
await historyBackPage.goto(`${base}/__remote-navigation-test-fixture`);
await historyBackPage.setContent(
    '<!doctype html><html><body><main id="main-content"><section id="view"><button id="route-back-focus">Controle de teste</button></section></main></body></html>',
);
await historyBackPage.addScriptTag({ url: `${base}/remote-navigation.js` });
await historyBackPage.evaluate(() => {
    // A entrada inicial é a rota de origem; a segunda é a rota atual.
    history.replaceState(
        { cinehubTestRoute: "back-origin" },
        "",
        "#/detail/movie/back-origin",
    );
    history.pushState(
        { cinehubTestRoute: "back-test" },
        "",
        "#/detail/movie/back-test",
    );
    if (
        location.hash !== "#/detail/movie/back-test" ||
        history.state?.cinehubTestRoute !== "back-test"
    ) {
        throw new Error(
            "Não foi possível preparar as entradas determinísticas do histórico",
        );
    }
    window.__backNavigationEvents = [];
    window.addEventListener("popstate", () =>
        window.__backNavigationEvents.push("popstate"),
    );
    window.addEventListener("hashchange", () =>
        window.__backNavigationEvents.push("hashchange"),
    );
});
await historyBackPage.locator("#route-back-focus").focus();
const routeBackHandled = await historyBackPage.evaluate(() =>
    window.__cinehubBack(),
);
if (routeBackHandled !== true)
    failures.push("[remote-navigation] Voltar nativo não tratou a rota");
try {
    await historyBackPage.waitForFunction(
        () =>
            location.hash === "#/detail/movie/back-origin" &&
            history.state?.cinehubTestRoute === "back-origin",
        null,
        { timeout: 1500 },
    );
} catch {
    const state = await historyBackPage.evaluate(() => ({
        hash: location.hash,
        historyLength: history.length,
        historyState: history.state,
        activeElement:
            document.activeElement?.id || document.activeElement?.tagName,
        events: window.__backNavigationEvents || [],
    }));
    failures.push(
        "[remote-navigation] history.back não retornou à rota anterior: " +
            JSON.stringify({ handled: routeBackHandled, ...state }),
    );
}
await historyBackPage.close();

// Em navegação lateral, Voltar no conteúdo devolve o foco ao destino ativo.
await page.evaluate(() => {
    location.hash = "#/";
    const view = document.querySelector("#view");
    const row = document.createElement("section");
    row.className = "row";
    row.id = "back-navigation-row";
    row.innerHTML =
        '<div class="strip"><a id="card-1" href="#one">Cartaz 1</a><a id="card-2" href="#two">Cartaz 2</a></div>';
    view.replaceChildren(row);
});
await page.waitForFunction(() => location.hash === "#/");
// Aguarda a restauração de foco iniciada pelo hashchange antes de testar o Back na raiz.
await page.evaluate(
    () =>
        new Promise((resolve) => {
            requestAnimationFrame(() => requestAnimationFrame(resolve));
        }),
);
await setActiveNavigation("nav-home");
await page.locator("#card-2").focus();
await press("Escape");
await expectFocus(
    "nav-home",
    "Voltar no conteúdo deve focar o destino ativo do menu lateral",
);

const alreadyOnActiveDestination = await page.evaluate(() =>
    window.__cinehubBack(),
);
if (alreadyOnActiveDestination !== false) {
    failures.push(
        "[remote-navigation] Voltar com o destino ativo já focado deve liberar a saída para o Android",
    );
}
if (
    !(await page
        .locator("#toast")
        .evaluate((el) => el.classList.contains("hidden")))
) {
    failures.push(
        "[remote-navigation] Voltar na raiz não deve exibir confirmação de saída",
    );
}

// Se outro item do menu estiver focado, Voltar volta ao destino realmente ativo.
await page.locator("#nav-movies").focus();
const focusSelectedDestination = await page.evaluate(() =>
    window.__cinehubBack(),
);
if (focusSelectedDestination !== true)
    failures.push(
        "[remote-navigation] Voltar em item lateral não ativo deve restaurar o destino selecionado",
    );
await expectFocus(
    "nav-home",
    "Voltar deve focar o item lateral ativo, não o item vizinho",
);

// Backspace preenchido continua editando o campo, sem alterar a rota.
await page.locator("#search").focus();
await page
    .locator("#search")
    .evaluate((el) => el.setSelectionRange(el.value.length, el.value.length));
const hashBeforeTextBackspace = await page.evaluate(() => location.hash);
await press("Backspace");
if ((await page.locator("#search").inputValue()) !== "ABC") {
    failures.push(
        "[remote-navigation] Backspace no campo de texto deve apagar um caractere",
    );
}
if ((await page.evaluate(() => location.hash)) !== hashBeforeTextBackspace) {
    failures.push(
        "[remote-navigation] Backspace no campo de texto não deve navegar para trás",
    );
}

// Deep link aberto como primeira entrada: sem histórico interno, Voltar retorna à raiz.
const deepLinkPage = await browser.newPage({
    viewport: { width: 1280, height: 720 },
});
deepLinkPage.on("pageerror", (error) =>
    failures.push("[deep link back] erro JS: " + error.message),
);
await deepLinkPage.setContent(
    '<!doctype html><html><body><main id="main-content"><section id="view"><button id="deep-link-primary">Detalhes</button></section></main></body></html>',
);
await deepLinkPage.addScriptTag({ url: base + "/remote-navigation.js" });
await deepLinkPage.evaluate(() =>
    history.replaceState(null, "", "#/detail/movie/deep-link"),
);
const deepLinkHasPreviousEntry = await deepLinkPage.evaluate(
    () => history.length > 1,
);
if (deepLinkHasPreviousEntry) {
    failures.push(
        "[deep link back] fixture deve iniciar sem uma rota anterior no histórico",
    );
}
const deepLinkBackHandled = await deepLinkPage.evaluate(() =>
    window.__cinehubBack(),
);
if (deepLinkBackHandled !== true)
    failures.push(
        "[deep link back] Voltar não tratou a rota aberta diretamente",
    );
await deepLinkPage.waitForFunction(() => location.hash === "#/");
await deepLinkPage.close();

// Revalida os movimentos essenciais em resoluções reais de sala de estar.
const tvViewports = [
    { width: 1280, height: 720, label: "Google TV 720p" },
    { width: 1920, height: 1080, label: "Google TV 1080p" },
    { width: 3840, height: 2160, label: "Google TV 4K" },
];

for (const viewport of tvViewports) {
    const tvPage = await browser.newPage({
        viewport: { width: viewport.width, height: viewport.height },
    });
    tvPage.on("pageerror", (error) =>
        failures.push(`[${viewport.label}] erro JS: ${error.message}`),
    );
    await tvPage.setContent(`<!doctype html><html><head><style>
    * { box-sizing: border-box; }
    body { margin: 0; font: 20px sans-serif; }
    .sidebar { position: absolute; left: 0; top: 0; width: 100%; height: 80px; }
    #nav-main { display: flex; flex-direction: row; align-items: center; gap: 12px; }
    #main-content { position: absolute; left: 0; top: 100px; width: 100%; min-height: calc(100vh - 100px); }
    #view { padding-top: 24px; }
    .row { margin-bottom: 72px; }
    .strip { display: flex; gap: 16px; width: max-content; height: 96px; }
    .strip a, #nav-main a { display: inline-flex; align-items: center; justify-content: center; width: 120px; height: 72px; }
  </style></head><body>
    <aside class="sidebar"><nav id="nav-main">
      <a id="nav-home" href="#home" class="active" aria-current="page">Início</a>
      <a id="nav-movies" href="#movies">Filmes</a>
    </nav></aside>
    <main id="main-content"><section id="view">
      <section class="row"><div class="strip"><a class="card" id="card-1" href="#one">Filme 1</a><a class="card" id="card-2" href="#two">Filme 2</a><a class="card" id="card-3" href="#three">Filme 3</a></div></section>
      <section class="row"><div class="strip"><a class="card" id="card-4" href="#four">Filme 4</a><a class="card" id="card-5" href="#five">Filme 5</a><a class="card" id="card-6" href="#six">Filme 6</a></div></section>
    </section></main>
    <div id="toast" class="hidden"></div>
  </body></html>`);
    await tvPage.addScriptTag({ url: `${base}/remote-navigation.js` });

    const expectTvFocus = async (id, movement) => {
        const actual = await tvPage.evaluate(() => document.activeElement?.id);
        if (actual !== id) {
            failures.push(
                `[${viewport.label}] ${movement}: esperado ${id}, recebido ${actual}`,
            );
        }
    };

    await tvPage.locator("#card-2").focus();
    await tvPage.keyboard.press("ArrowRight");
    await expectTvFocus("card-3", "D-pad direita no trilho");
    await tvPage.keyboard.press("ArrowDown");
    await expectTvFocus(
        "card-4",
        "D-pad baixo entra no primeiro card do próximo trilho",
    );
    await tvPage.keyboard.press("ArrowUp");
    await expectTvFocus(
        "card-3",
        "D-pad cima restaura o último card focado no trilho anterior",
    );

    await tvPage.locator("#card-4").focus();
    await tvPage.keyboard.press("ArrowLeft");
    await expectTvFocus(
        "card-4",
        "D-pad esquerda no início do trilho não faz wrap",
    );

    await tvPage.locator("#nav-home").focus();
    await tvPage.keyboard.press("ArrowRight");
    await expectTvFocus("nav-movies", "D-pad direita percorre a TabRow");
    await tvPage.keyboard.press("ArrowLeft");
    await expectTvFocus("nav-home", "D-pad esquerda retorna à guia anterior");
    await tvPage.keyboard.press("ArrowDown");
    await expectTvFocus(
        "card-4",
        "D-pad baixo sai da TabRow e restaura o último card focado",
    );

    await tvPage.close();
}

if (errors.length)
    failures.push(
        ...errors.map((error) => `[remote-navigation] erro JS: ${error}`),
    );
await browser.close();
server.close();
if (failures.length) {
    console.error(
        "Falhas nos testes de controle remoto:\\n- " + failures.join("\\n- "),
    );
    process.exit(1);
}
console.log(
    "Remote navigation tests passed: D-pad, rotas, Voltar nativo, trilhos, menu, campos, OK e overlays.",
);
