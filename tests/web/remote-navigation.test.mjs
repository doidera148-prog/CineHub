// Testes de regressão da navegação D-pad usando o script real da aplicação.
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, join, normalize, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const WEB = resolve(fileURLToPath(new URL('../../web/', import.meta.url)));
const server = createServer(async (req, res) => {
  const path = normalize(decodeURIComponent(new URL(req.url, 'http://x').pathname));
  const file = join(WEB, path === '/' ? 'index.html' : path);
  if (!file.startsWith(WEB)) return res.writeHead(403).end();
  try {
    const body = await readFile(file);
    res.writeHead(200, { 'Content-Type': extname(file) === '.js' ? 'text/javascript' : 'text/html' });
    res.end(body);
  } catch { res.writeHead(404).end(); }
});
await new Promise((resolveListen) => server.listen(0, '127.0.0.1', resolveListen));
const base = `http://127.0.0.1:${server.address().port}`;
const browser = await chromium.launch();
const failures = [];
const page = await browser.newPage({ viewport: { width: 1000, height: 700 } });
const errors = [];
page.on('pageerror', (error) => errors.push(error.message));

await page.setContent(`<!doctype html><html><head><style>
  * { box-sizing: border-box; }
  body { margin: 0; font: 16px sans-serif; }
  .sidebar { position: absolute; left: 0; top: 0; width: 180px; height: 600px; }
  #nav-main { display: flex; flex-direction: column; gap: 12px; }
  #main-content { position: absolute; left: 200px; top: 0; width: 780px; height: 650px; }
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
      </section>
      <button id="action">Ação</button>
      <label><input id="remote-toggle" type="checkbox"> Opção de teste</label>
    </section>
  </main>
  <dialog id="test-dialog"><button id="dialog-first" value="cancel">Primeiro</button><button id="dialog-last">Último</button></dialog>
  <div id="player" class="hidden"><button id="close-player">Fechar player</button></div>
  <div id="toast" class="hidden"></div>
</body></html>`);
await page.addScriptTag({ url: `${base}/remote-navigation.js` });

async function press(key) { await page.keyboard.press(key); }
async function focused() { return page.evaluate(() => document.activeElement?.id); }
async function expectFocus(id, label) {
  const actual = await focused();
  if (actual !== id) failures.push(`[remote-navigation] ${label}: esperado ${id}, recebido ${actual}`);
}

// Horizontal: avança e recua dentro do mesmo trilho.
await page.locator('#card-1').focus();
await press('ArrowRight');
await expectFocus('card-2', 'seta direita no trilho');
await press('ArrowRight');
await expectFocus('card-3', 'segunda seta direita no trilho');
await press('ArrowLeft');
await expectFocus('card-2', 'seta esquerda no trilho');

// O menu só é alcançado pela esquerda na primeira coluna.
await page.locator('#card-2').focus();
await press('ArrowLeft');
await expectFocus('card-1', 'coluna interna não deve saltar para o menu');
await page.locator('#card-1').focus();
await press('ArrowLeft');
await expectFocus('nav-home', 'primeira coluna permite entrar no menu');

// Categorias são grupos de foco: navegação horizontal não escapa para outra linha.
await page.locator('#card-3').focus();
await press('ArrowRight');
await expectFocus('card-3', 'fim do trilho deve manter o foco, sem saltar para outra categoria');

// Cima/baixo navegam entre linhas sem desviar para o menu lateral.
await page.locator('#card-1').focus();
await press('ArrowDown');
await expectFocus('card-4', 'seta para baixo entre trilhos');
await press('ArrowUp');
await expectFocus('card-1', 'seta para cima entre trilhos');
await press('ArrowUp');
await expectFocus('nav-home', 'primeiro trilho retorna ao menu quando não há destaque acima');

await page.locator('#card-3').focus();
await press('ArrowUp');
await expectFocus('nav-home', 'seta para cima não deve saltar diagonalmente para a busca');
await page.locator('#card-6').focus();
await press('ArrowDown');
await expectFocus('card-6', 'limite inferior não pode saltar diagonalmente para ação');

// Como nas linhas de cards dos apps de TV, cima/baixo preservam a coluna.
// Em trilhos menores, a seleção é limitada ao último item disponível.
await page.evaluate(() => {
  const row = document.createElement('section');
  row.className = 'row';
  row.id = 'category-three';
  row.innerHTML = '<div class="strip"><a id="card-7" href="#seven">Cartaz 7</a><a id="card-8" href="#eight">Cartaz 8</a></div>';
  document.querySelector('#view').append(row);
});
await page.locator('#card-2').focus();
await press('ArrowDown');
await expectFocus('card-5', 'seta para baixo preserva a segunda coluna');
await page.locator('#card-6').focus();
await press('ArrowDown');
await expectFocus('card-8', 'trilho menor limita a coluna ao último cartão');
await press('ArrowUp');
await expectFocus('card-5', 'seta para cima restaura a mesma coluna do trilho anterior');
await press('ArrowRight');
await expectFocus('card-6', 'seta direita não faz wrap no fim do trilho');

// Grupos restauram o último cartão selecionado ao retornar do destaque principal.
await page.evaluate(() => {
  const hero = document.createElement('section');
  hero.className = 'billboard';
  hero.innerHTML = '<button id="hero-primary">Assistir</button>';
  document.querySelector('#view').prepend(hero);
});
await page.locator('#card-2').focus();
await press('ArrowUp');
await expectFocus('hero-primary', 'primeiro trilho retorna ao botão principal do destaque');
await press('ArrowDown');
await expectFocus('card-2', 'destaque restaura o último cartão focado no trilho');

// A busca direcional usa os limites dos retângulos, não apenas seus centros.
// Um controle que começa acima do foco não pode vencer a seta para baixo
// somente porque seu centro geométrico está alguns pixels mais abaixo.
await page.evaluate(() => {
  const group = document.createElement('div');
  group.className = 'focus-direction-layout';
  group.id = 'focus-direction-group';
  group.style.cssText = 'position:relative;width:760px;height:420px;margin-top:24px';
  const make = (id, left, top, height, label) => {
    const button = document.createElement('button');
    button.id = id;
    button.textContent = label;
    button.style.cssText = `position:absolute;left:${left}px;top:${top}px;width:90px;height:${height}px`;
    group.append(button);
  };
  make('focus-direction-current', 200, 200, 60, 'Atual');
  make('focus-direction-overlap-above', 200, 180, 120, 'Começa acima');
  make('focus-direction-valid-below', 200, 280, 60, 'Realmente abaixo');
  document.querySelector('#view').append(group);
});
await page.locator('#focus-direction-current').focus();
await press('ArrowDown');
await expectFocus('focus-direction-valid-below', 'seta para baixo não pode escolher controle que começa acima do foco só por ter centro abaixo');

// Em um grupo tipo grade, o alinhamento horizontal tem prioridade sobre um alvo diagonal.
await page.evaluate(() => {
  const group = document.createElement('div');
  group.className = 'episodes';
  group.id = 'focus-beam-group';
  group.style.cssText = 'position:relative;width:500px;height:820px;margin-top:24px';
  const make = (id, left, top, height, label) => {
    const button = document.createElement('button');
    button.id = id;
    button.textContent = label;
    button.style.cssText = `position:absolute;left:${left}px;top:${top}px;width:48px;height:${height}px`;
    group.append(button);
  };
  make('focus-beam-current', 200, 20, 60, 'Atual');
  make('focus-beam-diagonal', 320, 82, 60, 'Diagonal próximo');
  make('focus-beam-aligned', 200, 120, 60, 'Alinhado mais próximo');
  document.querySelector('#view').append(group);
});
await page.locator('#focus-beam-current').focus();
await press('ArrowDown');
await expectFocus('focus-beam-aligned', 'seta para baixo deve escolher o alvo direcional geometricamente mais próximo');

// Menu: cima/baixo percorrem itens e direita retorna ao conteúdo.
await page.locator('#nav-home').focus();
await press('ArrowDown');
await expectFocus('nav-movies', 'navegação vertical no menu');
await press('ArrowUp');
await expectFocus('nav-home', 'retorno vertical no menu');
await press('ArrowRight');
if (!(await page.evaluate(() => document.querySelector('#main-content').contains(document.activeElement)))) {
  failures.push('[remote-navigation] seta direita no menu não retornou ao conteúdo');
}

// Compatibilidade com códigos de tecla DPAD usados por alguns controles Android.
await page.locator('#card-1').focus();
await page.evaluate(() => document.activeElement.dispatchEvent(new KeyboardEvent('keydown', {
  key: 'Unidentified', keyCode: 22, which: 22, bubbles: true, cancelable: true
})));
await expectFocus('card-2', 'keyCode DPAD_RIGHT (22)');

// Campos de texto mantêm o cursor nas setas horizontais.
await page.locator('#search').focus();
await page.locator('#search').evaluate((el) => el.setSelectionRange(2, 2));
await press('ArrowLeft');
const cursor = await page.locator('#search').evaluate((el) => el.selectionStart);
if (cursor !== 1) failures.push(`[remote-navigation] seta esquerda moveu o foco em vez do cursor (posição ${cursor})`);

// Enter ativa o elemento focado exatamente uma vez.
await page.locator('#action').focus();
await page.evaluate(() => {
  window.__actionCount = 0;
  document.querySelector('#action').addEventListener('click', () => window.__actionCount++);
});
await press('Enter');
if (await page.evaluate(() => window.__actionCount) !== 1) failures.push('[remote-navigation] Enter não ativou o botão exatamente uma vez');

// OK do controle remoto deve ativar checkboxes e radio buttons sem depender de Tab.
await page.locator('#remote-toggle').focus();
await page.evaluate(() => {
  window.__toggleChangeCount = 0;
  document.querySelector('#remote-toggle').addEventListener('change', () => window.__toggleChangeCount++);
  document.querySelector('#remote-toggle').dispatchEvent(new KeyboardEvent('keydown', {
    key: 'DPAD_CENTER', keyCode: 23, which: 23, bubbles: true, cancelable: true
  }));
});
if (!(await page.locator('#remote-toggle').isChecked())) failures.push('[remote-navigation] OK/DPAD_CENTER não marcou o checkbox focado');
if (await page.evaluate(() => window.__toggleChangeCount) !== 1) failures.push('[remote-navigation] OK/DPAD_CENTER não deve alternar o checkbox mais de uma vez');

// Em Google TV, OK direto no controle inicial também ativa o modo remoto.
// A abertura assíncrona de detalhes deve transferir o foco ao botão principal.
const directOkPage = await browser.newPage({ viewport: { width: 1280, height: 720 } });
directOkPage.on('pageerror', (error) => failures.push('[direct OK] erro JS: ' + error.message));
await directOkPage.setContent('<!doctype html><html><body class="tv-mode"><aside class="sidebar"><nav id="nav-main"><a id="nav-movies" class="active" href="#/movies">Filmes</a></nav></aside><main id="main-content"><section id="view"><a id="detail-entry" href="#/detail">Abrir detalhes</a></section></main></body></html>');
await directOkPage.addScriptTag({ url: base + '/remote-navigation.js' });
await directOkPage.evaluate(() => {
  window.addEventListener('hashchange', () => {
    const view = document.querySelector('#view');
    view.replaceChildren();
    const destination = location.hash;
    setTimeout(() => {
      if (destination === '#/detail') {
        const primary = document.createElement('button');
        primary.id = 'detail-primary';
        primary.textContent = 'Reproduzir';
        view.append(primary);
      } else if (destination === '#/movies') {
        const primary = document.createElement('button');
        primary.id = 'movies-primary';
        primary.textContent = 'Primeiro filme';
        view.append(primary);
      } else {
        const homeCard = document.createElement('a');
        homeCard.id = 'detail-entry';
        homeCard.href = '#/detail';
        homeCard.textContent = 'Abrir detalhes';
        view.append(homeCard);
      }
    }, 80);
  });
});
await directOkPage.locator('#detail-entry').focus();
await directOkPage.keyboard.press('Enter');
await directOkPage.waitForFunction(() => location.hash === '#/detail');
try {
  await directOkPage.waitForFunction(() => document.activeElement?.id === 'detail-primary', null, { timeout: 1500 });
} catch {
  failures.push('[direct OK] foco não foi transferido para o primeiro controle após abrir detalhes diretamente pelo OK');
}
// Voltar restaura o foco do cartão anterior, em vez de reiniciar a tela.
const backToHome = await directOkPage.evaluate(() => window.__cinehubBack());
if (backToHome !== true) failures.push('[route focus] Voltar nativo não tratou o retorno à tela anterior');
try {
  await directOkPage.waitForFunction(() => location.hash === '' && document.activeElement?.id === 'detail-entry', null, { timeout: 1500 });
} catch {
  failures.push('[route focus] a rota restaurada não recuperou o cartão que abriu os detalhes');
}

// Selecionar uma seção no menu lateral deve colocar o foco no conteúdo novo.
await directOkPage.locator('#nav-movies').focus();
await directOkPage.keyboard.press('Enter');
await directOkPage.waitForFunction(() => location.hash === '#/movies');
try {
  await directOkPage.waitForFunction(() => document.activeElement?.id === 'movies-primary', null, { timeout: 1500 });
} catch {
  failures.push('[route focus] selecionar uma seção no menu não moveu o foco para o conteúdo');
}
await directOkPage.close();

// Ao confirmar uma busca na Google TV, o foco vai para o primeiro resultado carregado.
const searchFocusPage = await browser.newPage({ viewport: { width: 1280, height: 720 } });
searchFocusPage.on('pageerror', (error) => failures.push('[search focus] erro JS: ' + error.message));
await searchFocusPage.setContent('<!doctype html><html><body class="tv-mode"><main id="main-content"><section id="view"><form id="sf"><input id="sq" type="search" aria-label="Pesquisar"><button type="submit">Pesquisar</button></form><p id="search-status">Digite um título</p><div id="rows"></div></section></main></body></html>');
await searchFocusPage.addScriptTag({ url: base + '/remote-navigation.js' });
await searchFocusPage.evaluate(() => {
  window.__searchSubmitCount = 0;
  document.querySelector('#sf').addEventListener('submit', (event) => {
    event.preventDefault();
    window.__searchSubmitCount++;
    const results = document.querySelector('#rows');
    const status = document.querySelector('#search-status');
    results.setAttribute('aria-busy', 'true');
    status.textContent = 'Pesquisando…';
    setTimeout(() => {
      const row = document.createElement('section');
      row.className = 'row';
      row.innerHTML = '<a class="card" id="search-result" href="#/detail/movie/search-result">Resultado</a>';
      results.replaceChildren(row);
      results.removeAttribute('aria-busy');
      status.textContent = '1 resultado';
    }, 80);
  });
});
await searchFocusPage.locator('#sq').focus();
await searchFocusPage.keyboard.press('Enter');
try {
  await searchFocusPage.waitForFunction(() => document.activeElement?.id === 'search-result', null, { timeout: 1500 });
} catch {
  failures.push('[search focus] Enter na busca não transferiu o foco ao primeiro resultado carregado');
}
// DPAD_CENTER também confirma a busca quando o teclado envia keyCode 23.
await searchFocusPage.locator('#sq').focus();
await searchFocusPage.evaluate(() => {
  document.querySelector('#sq').dispatchEvent(new KeyboardEvent('keydown', {
    key: 'Unidentified', keyCode: 23, which: 23, bubbles: true, cancelable: true
  }));
});
await searchFocusPage.waitForFunction(() => window.__searchSubmitCount === 2);
try {
  await searchFocusPage.waitForFunction(() => document.activeElement?.id === 'search-result', null, { timeout: 1500 });
} catch {
  failures.push('[search focus] DPAD_CENTER não confirmou a busca e transferiu o foco ao resultado');
}
await searchFocusPage.close();

// Diálogos isolam o D-pad e não deixam o foco escapar para a tela de fundo.
await page.locator('#test-dialog').evaluate((el) => el.showModal());
await page.locator('#dialog-last').focus();
await press('ArrowRight');
await expectFocus('dialog-last', 'seta não pode escapar do limite do diálogo');
await page.locator('#dialog-last').press('Tab');
await expectFocus('dialog-first', 'Tab deve circular dentro do diálogo');
await page.locator('#test-dialog').evaluate((el) => el.close());

// Abrir detalhes por toque não pode ativar o modo remoto nem focar a busca.
await page.evaluate(() => {
  const card = document.querySelector('#card-1');
  card.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, pointerType: 'touch' }));
  card.focus();
  document.querySelector('#view').replaceChildren(); // skeleton enquanto os detalhes carregam
  location.hash = '#/detail/movie/touch-test';
});
await page.waitForTimeout(50);
await expectFocus('', 'toque ao abrir detalhes não deve selecionar a busca');

// Mesmo com navegação por D-pad, uma tela de carregamento vazia não deve
// direcionar o foco para a barra de pesquisa do topo; quando o conteúdo chegar,
 // o primeiro controle útil da nova tela deve receber o foco.
await page.evaluate(() => {
  const card = document.createElement('a');
  card.id = 'keyboard-card';
  card.href = '#/detail/movie/remote-test';
  card.textContent = 'Filme';
  document.querySelector('#view').append(card);
  card.focus();
});
await press('ArrowRight'); // ativa explicitamente a navegação remota
await page.evaluate(() => {
  document.querySelector('#view').replaceChildren();
  location.hash = '#/detail/movie/remote-test';
});
await page.waitForTimeout(50);
await expectFocus('', 'carregamento de detalhes via D-pad não deve focar a busca');
await page.evaluate(() => {
  setTimeout(() => {
    const primary = document.createElement('button');
    primary.id = 'detail-primary';
    primary.textContent = 'Reproduzir';
    document.querySelector('#view').append(primary);
  }, 120);
});
await page.waitForFunction(() => document.activeElement?.id === 'detail-primary');
await expectFocus('detail-primary', 'foco deve ser restaurado quando os controles da tela carregarem');
if (await page.evaluate(() => document.activeElement?.id === 'q')) {
  failures.push('[remote-navigation] foco de rota assíncrona foi desviado para a busca');
}


// O callback nativo Voltar deve dispensar o campo de texto antes de navegar.
await page.locator('#search').focus();
const textBackHandled = await page.evaluate(() => window.__cinehubBack());
if (textBackHandled !== true) failures.push('[remote-navigation] Voltar nativo não tratou o campo de texto');
await expectFocus('', 'Voltar nativo deve retirar o foco do campo de texto');

// Voltar fecha um diálogo usando a ação de cancelar, sem navegar por trás dele.
await page.locator('#test-dialog').evaluate((el) => el.showModal());
await page.locator('#dialog-first').evaluate((button) => {
  button.addEventListener('click', () => button.closest('dialog').close());
});
const dialogBackHandled = await page.evaluate(() => window.__cinehubBack());
if (dialogBackHandled !== true) failures.push('[remote-navigation] Voltar nativo não tratou o diálogo');
if (await page.locator('#test-dialog').evaluate((el) => el.open)) {
  failures.push('[remote-navigation] Voltar nativo não fechou o diálogo');
}

// Voltar fecha o player pela ação de fechamento já existente.
await page.locator('#close-player').evaluate((button) => {
  button.addEventListener('click', () => document.querySelector('#player').classList.add('hidden'));
});
await page.locator('#player').evaluate((el) => el.classList.remove('hidden'));
const playerBackHandled = await page.evaluate(() => window.__cinehubBack());
if (playerBackHandled !== true) failures.push('[remote-navigation] Voltar nativo não tratou o player');
if (!(await page.locator('#player').evaluate((el) => el.classList.contains('hidden')))) {
  failures.push('[remote-navigation] Voltar nativo não fechou o player');
}

// Fora de overlays e campos, Voltar retorna à rota anterior.
const routeBeforeBack = await page.evaluate(() => location.hash);
const routeBackHandled = await page.evaluate(() => window.__cinehubBack());
if (routeBackHandled !== true) failures.push('[remote-navigation] Voltar nativo não tratou a rota');
await page.waitForFunction((previous) => location.hash !== previous, routeBeforeBack);

// Na tela inicial, a primeira pressão avisa e a segunda libera a saída do app.
await page.evaluate(() => { location.hash = '#/'; });
await page.waitForFunction(() => location.hash === '#/');
const firstHomeBack = await page.evaluate(() => window.__cinehubBack());
if (firstHomeBack !== true) failures.push('[remote-navigation] primeira pressão de Voltar na tela inicial deve ser consumida');
if (!(await page.locator('#toast').innerText()).includes('Pressione Voltar de novo para sair')) {
  failures.push('[remote-navigation] aviso de saída não foi exibido na tela inicial');
}
const secondHomeBack = await page.evaluate(() => window.__cinehubBack());
if (secondHomeBack !== false) failures.push('[remote-navigation] segunda pressão rápida deve permitir sair');

// Revalida os movimentos essenciais em resoluções reais de sala de estar.
const tvViewports = [
  { width: 1280, height: 720, label: 'Google TV 720p' },
  { width: 1920, height: 1080, label: 'Google TV 1080p' },
  { width: 3840, height: 2160, label: 'Google TV 4K' },
];

for (const viewport of tvViewports) {
  const tvPage = await browser.newPage({ viewport: { width: viewport.width, height: viewport.height } });
  tvPage.on('pageerror', (error) => failures.push(`[${viewport.label}] erro JS: ${error.message}`));
  await tvPage.setContent(`<!doctype html><html><head><style>
    * { box-sizing: border-box; }
    body { margin: 0; font: 20px sans-serif; }
    .sidebar { position: absolute; left: 0; top: 0; width: 180px; height: 100vh; }
    #nav-main { display: flex; flex-direction: column; gap: 12px; }
    #main-content { position: absolute; left: 200px; top: 0; width: calc(100vw - 220px); min-height: 100vh; }
    #view { padding-top: 24px; }
    .strip { display: flex; gap: 16px; width: max-content; height: 96px; margin-bottom: 72px; }
    .strip a, #nav-main a { display: inline-flex; align-items: center; justify-content: center; width: 120px; height: 72px; }
  </style></head><body>
    <aside class="sidebar"><nav id="nav-main">
      <a id="nav-home" href="#home" class="active" aria-current="page">Início</a>
      <a id="nav-movies" href="#movies">Filmes</a>
    </nav></aside>
    <main id="main-content"><section id="view">
      <div class="strip"><a id="card-1" href="#one">Filme 1</a><a id="card-2" href="#two">Filme 2</a><a id="card-3" href="#three">Filme 3</a></div>
      <div class="strip"><a id="card-4" href="#four">Filme 4</a><a id="card-5" href="#five">Filme 5</a><a id="card-6" href="#six">Filme 6</a></div>
    </section></main>
    <div id="toast" class="hidden"></div>
  </body></html>`);
  await tvPage.addScriptTag({ url: `${base}/remote-navigation.js` });

  const expectTvFocus = async (id, movement) => {
    const actual = await tvPage.evaluate(() => document.activeElement?.id);
    if (actual !== id) {
      failures.push(`[${viewport.label}] ${movement}: esperado ${id}, recebido ${actual}`);
    }
  };

  await tvPage.locator('#card-2').focus();
  await tvPage.keyboard.press('ArrowRight');
  await expectTvFocus('card-3', 'D-pad direita no trilho');
  await tvPage.keyboard.press('ArrowDown');
  await expectTvFocus('card-6', 'D-pad baixo entre trilhos');
  await tvPage.keyboard.press('ArrowUp');
  await expectTvFocus('card-3', 'D-pad cima entre trilhos');

  await tvPage.locator('#card-4').focus();
  await tvPage.keyboard.press('ArrowLeft');
  await expectTvFocus('nav-home', 'D-pad esquerda na primeira coluna');
  await tvPage.keyboard.press('ArrowDown');
  await expectTvFocus('nav-movies', 'D-pad baixo no menu');
  await tvPage.keyboard.press('ArrowRight');
  await expectTvFocus('card-4', 'D-pad direita restaura o último foco no conteúdo');

  await tvPage.close();
}

if (errors.length) failures.push(...errors.map((error) => `[remote-navigation] erro JS: ${error}`));
await browser.close();
server.close();
if (failures.length) {
  console.error('Falhas nos testes de controle remoto:\\n- ' + failures.join('\\n- '));
  process.exit(1);
}
console.log('Remote navigation tests passed: D-pad, rotas, Voltar nativo, trilhos, menu, campos, OK e overlays.');
