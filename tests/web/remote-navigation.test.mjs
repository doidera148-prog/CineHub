const page = await browser.newPage({ viewport: { width: 1000, height: 700 } });
// Use uma origem HTTP sem carregar index.html: a fixture não pode registrar
// remote-navigation.js antes da injeção controlada abaixo.
await page.goto(`${base}/__remote-navigation-test-fixture`);
const errors = [];
page.on('pageerror', (error) => errors.push(error.message));

