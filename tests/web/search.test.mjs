// Testes de regressão da pesquisa da interface (Chromium + backend Tauri simulado).
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname, join, normalize, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright';

const WEB = resolve(fileURLToPath(new URL('../../web/', import.meta.url)));
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.woff2': 'font/woff2' };
const server = createServer(async (req, res) => {
  let pathname;
  try { pathname = decodeURIComponent(new URL(req.url, 'http://localhost').pathname); }
  catch { res.writeHead(400).end(); return; }
  const path = normalize(pathname);
  const file = resolve(join(WEB, path === '/' ? 'index.html' : path));
  if (file !== WEB && !file.startsWith(WEB + '/')) { res.writeHead(403).end(); return; }
  try {
    const body = await readFile(file);
    res.writeHead(200, { 'Content-Type': TYPES[extname(file)] || 'application/octet-stream' });
    res.end(body);
  } catch { res.writeHead(404).end(); }
});
await new Promise((resolveListen) => server.listen(0, '127.0.0.1', resolveListen));
const base = `http://127.0.0.1:${server.address().port}`;
const fixture = `
window.__searchCalls = [];
window.__metaCalls = [];
window.__catalogPageCalls = [];
window.__animeHomeRowsEnabled = window.location.search === '?animeHomeFixture=1';
window.__androidUpdateCalls = [];
window.__androidInstallArgs = [];
window.__androidInstallPermission = false;
window.__androidInstallFailure = null;
window.__TAURI__ = { core: { invoke: async (cmd, args) => {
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
    return { rows: args.q === 'vazio' ? [] : [{
      title: 'Pesquisa', addon: 'Addon de teste', metas: [{
        id: 'search-' + args.q, type: args.kind === 'anime' ? 'series' : args.kind || 'movie',
        name: label + ' ' + args.q, poster: '', releaseInfo: '2026'
      }]
    }] };
  }
  if (cmd === 'catalog_page') {
    window.__catalogPageCalls.push({ ...args });
    return { metas: [{
      id: 'anime-catalog-next-21', type: 'series',
      name: 'Anime da próxima página', poster: '', releaseInfo: '2026'
    }] };
  }
  if (cmd === 'home') {
    if (args.kind === 'anime') {
      window.__animeHomeStarted = true;
      await new Promise(resolve => setTimeout(resolve, 300));
      window.__animeHomeFinished = true;
    }
    const homeRow = {
      title: 'Animes da página inicial',
      addon: 'Addon de anime',
      metas: [{
        id: 'home-anime-1', type: 'series', name: 'Anime da inicial',
        poster: '', background: 'https://img.example/anime-background.jpg'
      }]
    };
    const animeTabRow = {
      title: 'Mais populares',
      addon: 'Anime Catalogs',
      transportUrl: 'https://anime-addon.test/manifest.json',
      type: 'anime',
      catalogId: 'myanimelist_popular',
      metas: Array.from({ length: 20 }, (_, index) => ({
        id: 'anime-catalog-' + (index + 1),
        type: 'series',
        name: 'Anime popular ' + (index + 1),
        poster: '',
        releaseInfo: '2026'
      }))
    };
    const enabled = window.__animeHomeRowsEnabled && args.kind === 'anime';
    const rows = enabled
      ? (window.location.hash === '#/animes'
        ? [animeTabRow]
        : window.location.hash === '#/' ? [homeRow] : [])
      : [];
    return { rows };
  }
  if (cmd === 'meta') {
    window.__metaCalls.push({ kind: args.kind, id: args.id });
    return { meta: { id: args.id, type: args.kind, name: 'Anime encontrado na rota', poster: '', videos: [] } };
  }
  if (cmd === 'streams') return { streams: [] };
  if (cmd === 'list_addons') return [];
  return {};
} } };
`;
const browser = await chromium.launch();
const page = await browser.newPage({ viewport: { width: 1280, height: 800 } });
const errors = [];
page.on('pageerror', error => errors.push(error.message));
page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
await page.addInitScript(fixture);
const seedAnimePersonalLibrary = () => page.evaluate(() => {
  localStorage.setItem('favs', JSON.stringify([
    { id: 'anime-saved-1', type: 'series', catalogKind: 'anime', name: 'Anime salvo', poster: '', releaseInfo: '2025' },
    { id: 'anime-movie-saved-1', type: 'movie', catalogKind: 'anime', name: 'Anime filme salvo', poster: '', releaseInfo: '2025' },
    { id: 'movie-saved-1', type: 'movie', name: 'Filme que não deve aparecer', poster: '', releaseInfo: '2025' },
    { id: 'series-saved-1', type: 'series', name: 'Série que não deve aparecer', poster: '', releaseInfo: '2025' }
  ]));
  localStorage.setItem('progress', JSON.stringify({
    'anime-episode-old': {
      seriesId: 'anime-resume-1', type: 'series', catalogKind: 'anime', name: 'Anime episódio antigo',
      poster: '', label: 'Episódio 2', t: 120, duration: 1440, updated: 10
    },
    'anime-episode-1': {
      seriesId: 'anime-resume-1', type: 'series', catalogKind: 'anime', name: 'Anime para continuar',
      poster: '', label: 'Episódio 4', t: 240, duration: 1440, updated: 20
    },
    'anime-episode-watched-1': {
      seriesId: 'anime-resume-1', type: 'series', catalogKind: 'anime', name: 'Anime episódio assistido',
      poster: '', label: 'Episódio 5', t: 1440, duration: 1440, updated: 30, watched: true
    },
    'anime-movie-progress': {
      seriesId: 'anime-movie-progress', type: 'movie', catalogKind: 'anime', name: 'Anime filme em andamento',
      poster: '', label: '', t: 240, duration: 1440, updated: 25
    },
    'movie-progress-1': {
      seriesId: 'movie-progress-1', type: 'movie', name: 'Filme em andamento',
      poster: '', label: '', t: 240, duration: 1440, updated: 30
    },
    'anime-watched-1': {
      seriesId: 'anime-watched-1', type: 'series', catalogKind: 'anime', name: 'Anime já concluído',
      poster: '', label: 'Episódio final', t: 1400, duration: 1440, updated: 40, watched: true
    },
    'series-progress-1': {
      seriesId: 'series-progress-1', type: 'series', name: 'Série em andamento',
      poster: '', label: '', t: 240, duration: 1440, updated: 50
    },
    'series-fallback-resumable': {
      seriesId: 'series-fallback-1', type: 'series', name: 'Série com episódio retomável',
      poster: '', label: 'Episódio 3', t: 480, duration: 1440, updated: 15
    },
    'series-fallback-watched': {
      seriesId: 'series-fallback-1', type: 'series', name: 'Série com episódio assistido',
      poster: '', label: 'Episódio 4', t: 1440, duration: 1440, updated: 45, watched: true
    }
  }));
});
const calls = () => page.evaluate(() => window.__searchCalls);
const submit = async (inputSelector, buttonSelector) => {
  if (buttonSelector) await page.locator(buttonSelector).click();
  else await page.locator(inputSelector).press('Enter');
};
const waitForQuery = (q, kind) => page.waitForFunction(
  ({ q, kind }) => window.__searchCalls.some(call => call.q === q && (call.kind || null) === kind),
  { q, kind }, { timeout: 3000 }
);
try {
  // Pesquisa pela rota: valor inicial, remoção de espaços e resultado.
  await page.goto(`${base}/#/search?q=inicial`);
  await waitForQuery('inicial', null);
  assert.equal(await page.locator('#sq').getAttribute('maxlength'), '200');
  assert.equal(await page.locator('#sf').getAttribute('role'), 'search');
  assert.equal(await page.locator('#sq').getAttribute('aria-label'), 'Pesquisar título');
  assert.equal(await page.locator('#search-status').getAttribute('role'), 'status');
  assert.equal(await page.locator('#search-status').getAttribute('aria-live'), 'polite');
  await page.locator('#sq').fill('  matrix  ');
  await page.waitForTimeout(1500);
  assert.equal((await calls()).length, 1, 'digitar não deve iniciar a pesquisa automaticamente');
  await submit('#sq', '#sf button[type="submit"]');
  await waitForQuery('matrix', null);
  await page.waitForFunction(() => document.querySelector('#search-status')?.textContent === '1 resultado');
  assert.equal((await calls()).at(-1).q, 'matrix', 'a busca deve remover espaços nas extremidades');
  assert.match(await page.locator('#rows').innerText(), /Resultado matrix/);

  // Nenhuma pausa entre letras dispara busca; o clique no botão confirma a consulta.
  const beforePartialInput = (await calls()).length;
  await page.locator('#sq').fill('a');
  await page.waitForTimeout(1800);
  assert.equal((await calls()).length, beforePartialInput,
    'uma letra isolada não deve iniciar a pesquisa automaticamente');
  await page.locator('#sq').fill('avatar');
  await page.waitForTimeout(1200);
  assert.equal((await calls()).length, beforePartialInput,
    'a pesquisa deve aguardar confirmação explícita mesmo após uma pausa longa');
  await submit('#sq', '#sf button[type="submit"]');
  await waitForQuery('avatar', null);

  // Enter também confirma a pesquisa e uma única ação gera uma consulta.
  const beforeEnter = (await calls()).length;
  await page.locator('#sq').fill('segundo');
  await page.waitForTimeout(1200);
  assert.equal((await calls()).length, beforeEnter);
  await submit('#sq');
  await waitForQuery('segundo', null);
  assert.equal((await calls()).filter(call => call.q === 'segundo').length, 1,
    'Enter deve disparar somente uma consulta');

  // Apagar o campo limpa resultados/estado imediatamente e invalida resposta pendente.
  await page.locator('#sq').fill('lento');
  await submit('#sq');
  await waitForQuery('lento', null);
  await page.locator('#sq').fill('');
  await submit('#sq');
  await page.waitForFunction(() => !document.querySelector('#rows')?.hasAttribute('aria-busy'));
  assert.match(await page.locator('#rows').innerText(), /Digite um título/);
  await page.waitForTimeout(800);
  assert.doesNotMatch(await page.locator('#rows').innerText(), /Resultado lento/,
    'resposta antiga não pode reaparecer após limpar');

  // Uma resposta lenta não pode sobrescrever uma busca mais recente.
  await page.locator('#sq').fill('lento');
  await waitForQuery('lento', null);
  await page.locator('#sq').fill('rapido');
  await submit('#sq');
  await waitForQuery('rapido', null);
  await page.waitForFunction(() => document.querySelector('#rows')?.textContent.includes('Resultado rapido'));
  await page.waitForTimeout(800);
  assert.match(await page.locator('#rows').innerText(), /Resultado rapido/);
  assert.doesNotMatch(await page.locator('#rows').innerText(), /Resultado lento/);

  // Estados vazio e erro não deixam o indicador de carregamento preso.
  await page.locator('#sq').fill('vazio');
  await submit('#sq');
  await waitForQuery('vazio', null);
  await page.waitForFunction(() => document.querySelector('#search-status')?.textContent === 'Nenhum resultado');
  assert.doesNotMatch(await page.locator('#rows').getAttribute('aria-busy') || '', /true/);
  await page.locator('#sq').fill('erro');
  await submit('#sq');
  await waitForQuery('erro', null);
  await page.waitForFunction(() => document.querySelector('#search-status')?.textContent === 'Erro na pesquisa');
  assert.match(await page.locator('#rows').innerText(), /falha simulada/);

  // Escape limpa a consulta atual.
  await page.locator('#sq').fill('limpar');
  await submit('#sq');
  await waitForQuery('limpar', null);
  await page.locator('#sq').press('Escape');
  await page.waitForFunction(() => document.querySelector('#sq')?.value === '' &&
    document.querySelector('#search-status')?.textContent === '');
  assert.match(await page.locator('#rows').innerText(), /Digite um título/);

  // Composição IME: não pesquisar no meio da composição; pesquisar ao final.
  const beforeIme = (await calls()).length;
  await page.locator('#sq').evaluate(input => {
    input.dispatchEvent(new CompositionEvent('compositionstart', { bubbles: true }));
    input.value = 'nihongo';
    input.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertCompositionText', isComposing: true }));
  });
  await page.waitForTimeout(550);
  assert.equal((await calls()).length, beforeIme, 'IME não deve pesquisar durante composição');
  await page.locator('#sq').evaluate(input => input.dispatchEvent(new CompositionEvent('compositionend', { bubbles: true, data: 'nihongo' })));
  await page.waitForTimeout(1200);
  assert.equal((await calls()).length, beforeIme, 'fim da composição não deve pesquisar automaticamente');
  await submit('#sq');
  await waitForQuery('nihongo', null);

  // Barra superior navega para a pesquisa e mantém a mesma normalização.
  await page.goto(`${base}/#/movies`);
  const beforeTopSearch = (await calls()).length;
  await page.locator('#q').fill('  topo  ');
  await page.waitForTimeout(1200);
  assert.equal((await calls()).length, beforeTopSearch, 'campo superior não deve pesquisar durante digitação');
  await submit('#q', '#top-search-submit');
  await waitForQuery('topo', null);
  await page.waitForFunction(() => location.hash.startsWith('#/search?q=topo'));
  await page.waitForFunction(() => document.querySelector('#search-status')?.textContent === '1 resultado');
  assert.match(await page.locator('#rows').innerText(), /Resultado topo/);

  // A aba Animes prioriza progresso e favoritos apenas do tipo anime.
  await seedAnimePersonalLibrary();
  await page.goto(`${base}/#/animes`);
  await page.waitForSelector('#anime-search-input');
  await page.waitForFunction(() => window.__animeHomeStarted === true);
  assert.equal(await page.locator('#anime-personal-section').isHidden(), false,
    'fileiras pessoais locais devem aparecer enquanto os catálogos remotos carregam');
  assert.equal(await page.locator('#rows .strip[aria-hidden="true"]').count(), 2,
    'os catálogos devem continuar em carregamento enquanto as fileiras pessoais já estão visíveis');
  assert.equal(await page.evaluate(() => window.__animeHomeFinished === true), false);
  await page.waitForFunction(() => window.__animeHomeFinished === true);
  assert.equal(await page.locator('#anime-search-input').getAttribute('aria-controls'), 'anime-search-results');
  assert.equal(await page.locator('#anime-search-input').getAttribute('aria-describedby'), 'anime-search-status');
  assert.equal(await page.locator('#anime-personal-section').isHidden(), false);
  const personalContent = await page.locator('#anime-personal-rows').innerText();
  assert.match(personalContent, /Continuar assistindo/);
  assert.match(personalContent, /Anime para continuar/);
  assert.doesNotMatch(personalContent, /Anime episódio antigo/,
    'a série deve usar o episódio com progresso mais recente');
  assert.match(personalContent, /Minha lista/);
  assert.match(personalContent, /Anime salvo/);
  assert.match(personalContent, /Anime filme salvo/);
  assert.match(personalContent, /Anime filme em andamento/);
  const animeResumeCard = page.locator('#anime-personal-rows a.card[href="#/detail/series/anime-resume-1/anime"]');
  assert.equal(await animeResumeCard.count(), 1, 'a fileira pessoal deve manter um único cartão por série de anime');
  assert.equal(await animeResumeCard.locator('.progress span').getAttribute('style'), 'width:16.7%',
    'o cartão de anime deve usar o episódio parcialmente assistido, mesmo que outro episódio mais recente esteja concluído');
  assert.equal(await animeResumeCard.locator('.seen').count(), 0,
    'o cartão de retomada não deve herdar o estado assistido de outro episódio da série');
  assert.doesNotMatch(personalContent, /Filme que não deve aparecer|Série que não deve aparecer|Série em andamento|Filme em andamento|Anime já concluído/,
    'as fileiras pessoais de animes não devem misturar outros tipos nem títulos concluídos');
  assert.match(await page.locator('#rows').innerText(), /Nenhum catálogo de anime/);
  assert.equal(await page.locator('#rows a[href="#/addons"]').innerText(), 'Explorar addons');
  assert.equal(await page.locator('#anime-search-clear').isHidden(), true);

  const beforeAnimeSearch = (await calls()).length;
  await page.locator('#anime-search-input').fill('naruto');
  await page.waitForTimeout(1200);
  assert.equal((await calls()).length, beforeAnimeSearch, 'digitar não deve iniciar a pesquisa automaticamente');
  assert.equal(await page.locator('#anime-search-clear').isVisible(), true);
  await submit('#anime-search-input', '#anime-search-form button[type="submit"]');
  await waitForQuery('naruto', 'anime');
  await page.waitForFunction(() => document.querySelector('#anime-search-status')?.textContent === '1 resultado');
  assert.match(await page.locator('#anime-search-results').innerText(), /Anime naruto/);
  assert.equal(await page.locator('#anime-search-results').getAttribute('aria-busy'), null);
  // Limpar remove também o resultado anterior sem disparar uma pesquisa vazia.
  const searchesBeforeClear = (await calls()).filter(call => call.kind === 'anime').length;
  await page.locator('#anime-search-clear').click();
  await page.waitForFunction(() => document.querySelector('#anime-search-input')?.value === '' &&
    document.querySelector('#anime-search-status')?.textContent.includes('Pesquise pelo nome'));
  assert.equal(await page.locator('#anime-search-results').innerText(), '');
  assert.equal(await page.locator('#anime-search-clear').isHidden(), true);
  assert.equal((await calls()).filter(call => call.kind === 'anime').length, searchesBeforeClear);

  // Escape limpa a busca de animes após a composição IME, mas não a cancela no meio.
  const animeSearchInput = page.locator('#anime-search-input');
  await animeSearchInput.fill('日本語');
  await animeSearchInput.evaluate((input) => {
    input.dispatchEvent(new CompositionEvent('compositionstart', { bubbles: true }));
  });
  const composingEscape = await animeSearchInput.evaluate((input) => {
    const event = new KeyboardEvent('keydown', {
      key: 'Escape', bubbles: true, cancelable: true, isComposing: true, keyCode: 229
    });
    input.dispatchEvent(event);
    return {
      value: input.value,
      defaultPrevented: event.defaultPrevented,
      focused: document.activeElement === input,
    };
  });
  assert.deepEqual(composingEscape, { value: '日本語', defaultPrevented: false, focused: true },
    'Escape deve permanecer disponível para cancelar a composição IME sem limpar a consulta nem tirar o foco');
  assert.equal((await calls()).filter(call => call.q === '日本語').length, 0);
  await animeSearchInput.evaluate((input) => {
    input.dispatchEvent(new CompositionEvent('compositionend', { bubbles: true, data: '日本語' }));
  });
  await animeSearchInput.press('Escape');
  await page.waitForFunction(() => document.querySelector('#anime-search-input')?.value === '' &&
    document.querySelector('#anime-search-status')?.textContent.includes('Pesquise pelo nome'));
  assert.equal(await page.locator('#anime-search-results').innerText(), '');
  assert.equal((await calls()).filter(call => call.q === '日本語').length, 0);

  // Uma resposta atrasada da busca de anime não pode substituir a consulta mais recente.
  await page.locator('#anime-search-input').fill('lento');
  await submit('#anime-search-input');
  await waitForQuery('lento', 'anime');
  await page.locator('#anime-search-input').fill('rapido');
  await submit('#anime-search-input');
  await waitForQuery('rapido', 'anime');
  await page.waitForFunction(() => document.querySelector('#anime-search-results')?.textContent.includes('Anime rapido'));
  await page.waitForTimeout(800);
  assert.match(await page.locator('#anime-search-results').innerText(), /Anime rapido/);
  assert.doesNotMatch(await page.locator('#anime-search-results').innerText(), /Anime lento/,
    'resposta antiga de pesquisa de anime não pode sobrescrever a mais nova');

  // A categoria anime precisa sobreviver ao detalhe e ao salvamento de um catálogo Stremio tipo series.
  const animeResult = page.locator('#anime-search-results a.card').first();
  assert.match(await animeResult.getAttribute('href'), /\/detail\/series\/search-rapido\/anime$/,
    'resultados de anime devem manter a categoria ao abrir um catálogo do tipo series');
  await animeResult.hover();
  await page.waitForSelector('.preview-card.is-open');
  await page.waitForFunction(() => window.__metaCalls.some((call) => call.kind === 'series' && call.id === 'search-rapido'));
  const previewLinks = await page.locator('.preview-card.is-open .preview-actions a').evaluateAll((links) =>
    links.map((link) => link.getAttribute('href')));
  assert.deepEqual(previewLinks, [
    '#/detail/series/search-rapido/anime',
    '#/detail/series/search-rapido/anime',
  ], 'ações da prévia devem preservar a categoria anime e o ID real do catálogo');
  await page.mouse.move(0, 0);
  await page.waitForFunction(() => !document.querySelector('.preview-card.is-open'));
  await animeResult.click();
  await page.waitForSelector('#fav');
  await page.locator('#fav').click();
  const savedAnime = await page.evaluate(() => JSON.parse(localStorage.getItem('favs') || '[]')
    .find((item) => item.id === 'search-rapido'));
  assert.equal(savedAnime.type, 'series');
  assert.equal(savedAnime.catalogKind, 'anime',
    'favoritos devem preservar a categoria anime sem alterar o tipo técnico do catálogo');
  await page.goto(`${base}/#/animes`);
  await page.waitForFunction(() => document.querySelector('#anime-personal-rows')?.textContent.includes('Anime encontrado na rota'));
  assert.match(await page.locator('#anime-personal-rows').innerText(), /Anime encontrado na rota/);

  // Os catálogos do Anime Catalogs usam os mesmos cartões e a mesma paginação das outras abas.
  await page.goto(`${base}/?animeHomeFixture=1#/animes`);
  await page.waitForFunction(() => document.querySelector('#rows .row h2')?.textContent.includes('Mais populares'));
  const animeCatalogRow = page.locator('#rows .row').first();
  assert.equal(await animeCatalogRow.locator('a.card').count(), 20,
    'a aba Animes deve renderizar os itens do catálogo com os cartões padrão');
  assert.equal(await animeCatalogRow.locator('a.card').first().getAttribute('href'),
    '#/detail/series/anime-catalog-1/anime',
    'o cartão deve preservar o contexto anime ao abrir metadados técnicos do tipo series');
  assert.equal(await animeCatalogRow.locator('button.more').innerText(), 'Carregar mais',
    'catálogos de anime devem oferecer a mesma paginação de filmes e séries');
  await animeCatalogRow.locator('button.more').click();
  await page.waitForFunction(() => window.__catalogPageCalls.length === 1);
  assert.deepEqual(await page.evaluate(() => window.__catalogPageCalls[0]), {
    transportUrl: 'https://anime-addon.test/manifest.json',
    kind: 'anime',
    catalogId: 'myanimelist_popular',
    skip: 20
  });
  await page.waitForFunction(() => document.querySelector(
    '#rows a.card[href="#/detail/series/anime-catalog-next-21/anime"]'
  ));
  assert.match(await page.locator('#rows').innerText(), /Anime da próxima página/);

  // Acentos, símbolos, aspas e caracteres CJK devem atravessar a pesquisa sem corrupção.
  await page.goto(`${base}/#/search?q=inicial`);
  const unicodeQuery = 'ação "東京" 🎬';
  await page.locator('#sq').fill(unicodeQuery);
  await submit('#sq');
  await waitForQuery(unicodeQuery, null);
  assert.equal((await calls()).at(-1).q, unicodeQuery, 'caracteres Unicode devem ser preservados');

  // O limite de 200 caracteres é aplicado no próprio campo e na consulta enviada.
  const oversized = 'x'.repeat(260);
  await page.locator('#sq').fill(oversized);
  assert.equal(await page.locator('#sq').inputValue().then(value => value.length), 200);
  await submit('#sq');
  await waitForQuery('x'.repeat(200), null);
  assert.equal((await calls()).at(-1).q.length, 200);


  // Layout desktop: cabeçalho em duas faixas sem sobrepor marca, navegação e pesquisa.
  await page.goto(`${base}/#/movies`);
  for (const width of [768, 900, 1024, 1100, 1280, 1920]) {
    await page.setViewportSize({ width, height: 800 });
    const layout = await page.evaluate(() => {
      const sidebar = document.querySelector('.sidebar').getBoundingClientRect();
      const logo = document.querySelector('.logo').getBoundingClientRect();
      const nav = document.querySelector('#nav-main').getBoundingClientRect();
      const topbar = document.querySelector('.topbar form').getBoundingClientRect();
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
    assert.ok(layout.document <= layout.viewport,
      `layout desktop não deve criar rolagem horizontal em ${width}px: ${JSON.stringify(layout)}`);
    assert.ok(layout.navBottom <= layout.sidebarBottom + 1,
      `navegação deve permanecer dentro do cabeçalho em ${width}px: ${JSON.stringify(layout)}`);
    if (width <= 1100) {
      assert.ok(layout.navTop >= layout.logoBottom - 1,
        `navegação deve ocupar uma faixa abaixo da marca em ${width}px: ${JSON.stringify(layout)}`);
      assert.ok(layout.topbarLeft >= layout.logoRight,
        `pesquisa não deve sobrepor a marca em ${width}px: ${JSON.stringify(layout)}`);
    }
  }

  // A retomada na página inicial deve preservar a categoria dos animes salvos no progresso.
  await page.goto(`${base}/#/`);
  const homeResumeRow = page.locator('#rows .row').filter({ hasText: 'Continuar assistindo' });
  const homeResumeAnimeCard = homeResumeRow.locator('a.card[href="#/detail/series/anime-resume-1/anime"]');
  await page.waitForFunction(() => {
    const row = [...document.querySelectorAll('#rows .row')]
      .find((element) => element.querySelector('h2')?.textContent.includes('Continuar assistindo'));
    return [...(row?.querySelectorAll('a.card') || [])]
      .some((card) => card.getAttribute('href') === '#/detail/series/anime-resume-1/anime');
  });
  assert.equal(await homeResumeAnimeCard.getAttribute('href'), '#/detail/series/anime-resume-1/anime',
    'a fileira global de retomada deve preservar a categoria anime');
  assert.equal(
    await homeResumeAnimeCard.locator('.progress span').getAttribute('style'),
    'width:16.7%',
    'o cartão deve mostrar o progresso do episódio retomável selecionado, não o de outro episódio mais recente'
  );
  assert.equal(await homeResumeAnimeCard.locator('.seen').count(), 0,
    'a fileira da página inicial não deve mostrar como assistida uma série que ainda tem outro episódio retomável');
  await homeResumeAnimeCard.click();
  await page.waitForSelector('#fav');
  await page.locator('#fav').click();
  const savedResumeAnime = await page.evaluate(() => JSON.parse(localStorage.getItem('favs') || '[]')
    .find((item) => item.id === 'anime-resume-1'));
  assert.equal(savedResumeAnime.type, 'series');
  assert.equal(savedResumeAnime.catalogKind, 'anime',
    'salvar um anime retomado da página inicial deve conservar sua categoria');

  // O catálogo anime da página inicial pode retornar type=series; a categoria deve sobreviver.
  await page.route('https://img.example/**', (route) => route.fulfill({ status: 204, body: '' }));
  await page.goto(`${base}/?animeHomeFixture=1#/`);
  await page.waitForFunction(() => document.querySelector('#rows a.card[href="#/detail/series/home-anime-1/anime"]'));
  const homeAnimeCard = page.locator('#rows a.card[href="#/detail/series/home-anime-1/anime"]');
  assert.equal(await homeAnimeCard.getAttribute('href'), '#/detail/series/home-anime-1/anime',
    'cartões anime da página inicial devem preservar a categoria de catálogo');
  await page.waitForFunction(() => document.querySelector('#billboard .actions a'));
  const billboardLinks = await page.locator('#billboard .actions a').evaluateAll((links) =>
    links.map((link) => link.getAttribute('href')));
  assert.deepEqual(billboardLinks, [
    '#/detail/series/home-anime-1/anime',
    '#/detail/series/home-anime-1/anime',
  ], 'destaques da página inicial também devem preservar a categoria anime');
  await homeAnimeCard.click();
  await page.waitForSelector('#fav');
  await page.locator('#fav').click();
  const savedHomeAnime = await page.evaluate(() => JSON.parse(localStorage.getItem('favs') || '[]')
    .find((item) => item.id === 'home-anime-1'));
  assert.equal(savedHomeAnime.type, 'series');
  assert.equal(savedHomeAnime.catalogKind, 'anime',
    'abrir e salvar um anime da página inicial deve manter o tipo técnico e a categoria');

  // Cartões comuns de séries também devem priorizar o episódio retomável sobre um episódio já visto.
  await page.goto(`${base}/#/search?q=serie-progress`);
  const fallbackSeriesCard = page.locator('#rows a.card[href="#/detail/series/series-fallback-1"]');
  await page.waitForFunction(() => document.querySelector('#rows a.card[href="#/detail/series/series-fallback-1"]'));
  assert.equal(await fallbackSeriesCard.locator('.progress span').getAttribute('style'), 'width:33.3%',
    'cartões comuns devem usar o episódio parcialmente assistido mais recente, não o episódio mais recente concluído');
  assert.equal(await fallbackSeriesCard.locator('.seen').count(), 0,
    'um episódio concluído não deve marcar a série inteira como assistida enquanto houver outro episódio retomável');

  // O atualizador aparece no Android/Google TV, confirma antes do download e preserva o resultado.
  const updaterPage = await browser.newPage({
    viewport: { width: 1280, height: 800 },
    userAgent: 'Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36'
  });
  const updaterErrors = [];
  updaterPage.on('pageerror', (error) => updaterErrors.push(error.message));
  await updaterPage.addInitScript(fixture);
  await updaterPage.goto(`${base}/#/settings`);
  await updaterPage.waitForSelector('#android-update-check');
  await updaterPage.locator('#android-update-check').click();
  await updaterPage.waitForFunction(() => document.querySelector('#confirm')?.open);
  assert.match(await updaterPage.locator('#android-update-notes').textContent(), /Correções e melhorias de estabilidade/);
  assert.equal(
    await updaterPage.locator('#android-update-notes').evaluate((el) => getComputedStyle(el).whiteSpace),
    'pre-line',
    'as notas de atualização devem preservar parágrafos para facilitar a leitura'
  );
  assert.equal(
    await updaterPage.locator('#confirm-msg').evaluate((el) => getComputedStyle(el).whiteSpace),
    'pre-line',
    'a confirmação deve preservar as quebras das notas da versão'
  );
  await updaterPage.locator('#confirm-ok').click();
  await updaterPage.waitForFunction(() => document.querySelector('#android-update-status')?.textContent.includes('O Android ainda não autorizou'));
  assert.equal(await updaterPage.locator('#android-update-permission').isHidden(), false,
    'a permissão só deve ser solicitada depois da confirmação do usuário');
  await updaterPage.locator('#android-update-permission').click();
  await updaterPage.waitForFunction(() => document.querySelector('#android-update-status')?.textContent.includes('Conclua a permissão'));
  await updaterPage.locator('#android-update-check').click();
  await updaterPage.waitForFunction(() => document.querySelector('#confirm')?.open);
  await updaterPage.locator('#confirm-ok').click();
  await updaterPage.waitForFunction(() => document.querySelector('#android-update-status')?.textContent.includes('instalador oficial'));
  assert.match(await updaterPage.locator('#android-update-status').textContent(), /instalador oficial/,
    'o resultado da preparação não deve ser substituído por uma mensagem genérica');
  const updaterCalls = await updaterPage.evaluate(() => window.__androidUpdateCalls);
  assert.deepEqual(updaterCalls, ['check', 'check', 'install', 'permission', 'check', 'install']);
  const updaterInstallArgs = await updaterPage.evaluate(() => window.__androidInstallArgs);
  assert.deepEqual(updaterInstallArgs, [
    { expectedTagName: 'build-780', expectedVersionCode: 2000780 },
    { expectedTagName: 'build-780', expectedVersionCode: 2000780 },
  ], 'o instalador nativo deve receber exatamente a versão confirmada');
  assert.deepEqual(updaterErrors, [], 'a tela do atualizador Android não deve produzir erros JavaScript');
  await updaterPage.close();

  // Erros de plugins Tauri podem chegar como objetos; a interface deve preservar a mensagem.
  const updaterErrorPage = await browser.newPage({
    viewport: { width: 1280, height: 800 },
    userAgent: 'Mozilla/5.0 (Linux; Android 14; Google TV) AppleWebKit/537.36 Chrome/120.0.0.0 Safari/537.36'
  });
  await updaterErrorPage.addInitScript(
    `${fixture}\nwindow.__androidInstallPermission = true;\nwindow.__androidInstallFailure = { code: 'INSTALL_SESSION_FAILED', message: 'Falha simulada ao criar sessão do PackageInstaller' };`
  );
  await updaterErrorPage.goto(`${base}/#/settings`);
  await updaterErrorPage.waitForSelector('#android-update-check');
  await updaterErrorPage.locator('#android-update-check').click();
  await updaterErrorPage.waitForFunction(() => document.querySelector('#confirm')?.open);
  await updaterErrorPage.locator('#confirm-ok').click();
  await updaterErrorPage.waitForFunction(() => document.querySelector('#android-update-status')?.textContent.includes('Falha simulada ao criar sessão do PackageInstaller'));
  const structuredErrorStatus = await updaterErrorPage.locator('#android-update-status').textContent();
  assert.match(structuredErrorStatus, /Falha simulada ao criar sessão do PackageInstaller/);
  assert.equal(structuredErrorStatus.includes('[object Object]'), false,
    'a interface não deve converter erros estruturados em [object Object]');
  await updaterErrorPage.close();

  assert.deepEqual(errors, [], 'a pesquisa não deve produzir erros JavaScript/console');
  console.log('Pesquisa UI: confirmação explícita, normalização, limpar, concorrência, vazio/erro, Escape, IME, barra superior e animes — OK');
} finally {
  await page.close();
  await browser.close();
  server.close();
}
