/* Funcionalidades PWA locais: sem backend, conta, telemetria ou serviços externos. */
(() => {
    "use strict";
    const KEY = "cinehub.pwa.library.v1",
        LIMIT = 200,
        MAX_TITLE = 120;
    const TYPES = new Set(["Filme", "Série", "Anime", "Outro"]),
        view = document.querySelector("#view");
    let filter = "all",
        query = "";
    const esc = (v) =>
        String(v ?? "").replace(
            /[&<>"']/g,
            (c) =>
                ({
                    "&": "&amp;",
                    "<": "&lt;",
                    ">": "&gt;",
                    '"': "&quot;",
                    "'": "&#39;",
                })[c],
        );
    const id = () =>
        globalThis.crypto?.randomUUID?.() ||
        "pwa-" +
            Date.now().toString(36) +
            "-" +
            Math.random().toString(36).slice(2, 10);
    const read = () => {
        try {
            const a = JSON.parse(localStorage.getItem(KEY) || "[]");
            return Array.isArray(a)
                ? a
                      .filter(
                          (x) =>
                              x &&
                              typeof x.id === "string" &&
                              typeof x.title === "string" &&
                              x.title &&
                              TYPES.has(x.type) &&
                              ["want", "watched"].includes(x.status),
                      )
                      .slice(0, LIMIT)
                : [];
        } catch {
            return [];
        }
    };
    const write = (a) => {
        try {
            localStorage.setItem(KEY, JSON.stringify(a));
            return true;
        } catch {
            return false;
        }
    };
    const status = (s) => (s === "watched" ? "Já assisti" : "Quero assistir");
    const tabs = (s) =>
        '<nav class="pwa-tabs" aria-label="Seções da versão web"><a href="#/library" ' +
        (s === "library" ? 'aria-current="page"' : "") +
        '>Minha lista</a><a href="#/install" ' +
        (s === "install" ? 'aria-current="page"' : "") +
        '>Instalar no iPhone</a><a href="#/about" ' +
        (s === "about" ? 'aria-current="page"' : "") +
        ">Sobre a versão web</a></nav>";
    function itemRows(items) {
        return items
            .map(
                (x) =>
                    '<article class="pwa-item" data-pwa-id="' +
                    esc(x.id) +
                    '"><div class="pwa-item-main"><strong>' +
                    esc(x.title) +
                    '</strong><span class="pwa-item-meta">' +
                    esc(x.type) +
                    " · " +
                    status(x.status) +
                    '</span></div><div class="pwa-item-actions"><button type="button" data-pwa-action="toggle">' +
                    (x.status === "watched"
                        ? "Desmarcar"
                        : "Marcar assistido") +
                    '</button><button type="button" class="pwa-remove" data-pwa-action="remove" aria-label="Remover ' +
                    esc(x.title) +
                    '">Remover</button></div></article>',
            )
            .join("");
    }
    function library(items) {
        const watched = items.filter((x) => x.status === "watched").length;
        const shown = items.filter(
            (x) =>
                (filter === "all" || x.status === filter) &&
                (!query || x.title.toLocaleLowerCase("pt-BR").includes(query)),
        );
        return (
            '<section class="pwa-panel"><h2>Adicionar à minha lista</h2><form id="pwa-add-form" class="pwa-form"><label class="pwa-field">Nome do conteúdo<input id="pwa-title" maxlength="' +
            MAX_TITLE +
            '" required autocomplete="off" placeholder="Ex.: Interestelar"></label><label class="pwa-field">Categoria<select id="pwa-type"><option>Filme</option><option>Série</option><option>Anime</option><option>Outro</option></select></label><button type="submit">Adicionar</button></form><p class="pwa-note">Sua lista fica neste navegador. Não enviamos nem sincronizamos seus dados.</p></section><section class="pwa-panel"><h2>Minha biblioteca pessoal</h2><div class="pwa-stats"><span>' +
            items.length +
            " itens</span><span>" +
            watched +
            " assistidos</span><span>" +
            (items.length - watched) +
            ' pendentes</span></div><div class="pwa-toolbar"><input id="pwa-search" type="search" value="' +
            esc(query) +
            '" placeholder="Buscar na minha lista" aria-label="Buscar na minha lista"><button type="button" id="pwa-export">Exportar backup</button></div><div class="pwa-filters"><button type="button" data-pwa-filter="all" aria-pressed="' +
            (filter === "all") +
            '">Todos</button><button type="button" data-pwa-filter="want" aria-pressed="' +
            (filter === "want") +
            '">Quero assistir</button><button type="button" data-pwa-filter="watched" aria-pressed="' +
            (filter === "watched") +
            '">Já assisti</button></div><div class="pwa-list" id="pwa-list" aria-live="polite">' +
            (shown.length
                ? itemRows(shown)
                : '<p class="pwa-empty">Sua lista está vazia neste filtro. Adicione um título acima para começar.</p>') +
            '</div><p class="pwa-status" id="pwa-status" role="status" aria-live="polite"></p></section><section class="pwa-panel"><h2>Backup e restauração</h2><p class="pwa-note">A importação substitui a lista atual. Guarde seu arquivo antes de trocar de aparelho ou navegador.</p><div class="pwa-actions"><label class="pwa-import-label" for="pwa-import">Importar backup</label><input class="pwa-file-input" id="pwa-import" type="file" accept="application/json,.json"><button type="button" id="pwa-clear">Apagar minha lista</button></div></section>'
        );
    }
    function render() {
        if (!view) return;
        const section =
                location.hash.replace(/^#\/?/, "").split("?")[0] || "library",
            items = read();
        let body;
        if (section === "install")
            body =
                '<section class="pwa-panel"><h2>Adicionar o CineHub à Tela de Início</h2><p>No Safari do iPhone:</p><ol class="pwa-steps"><li>Abra esta página diretamente no Safari, não dentro de outro aplicativo.</li><li>Toque em <strong>Compartilhar</strong>.</li><li>Escolha <strong>Adicionar à Tela de Início</strong>.</li><li>Confirme em <strong>Adicionar</strong>.</li></ol><p class="pwa-note">Isso instala um atalho em tela cheia. Não libera recursos que ainda dependem do backend nativo.</p></section>';
        else if (section === "about")
            body =
                '<section class="pwa-panel"><h2>O que funciona</h2><ul><li>Lista pessoal local, busca e filtros.</li><li>Marcação de assistidos e backup/importação.</li><li>Interface básica offline após o primeiro carregamento.</li></ul><h2>O que ainda não funciona</h2><ul><li>Catálogos online, pesquisa e addons.</li><li>Player, torrent, downloads e integrações nativas.</li></ul><p class="pwa-note">Limpar os dados do site pode apagar sua lista. Exporte backups regularmente. A lista deste navegador não é sincronizada com outros aparelhos.</p></section>';
        else body = library(items);
        view.innerHTML =
            '<div class="pwa-app"><header class="pwa-header"><div><p class="eyebrow">CINEHUB · WEB</p><h1>Sua lista, do seu jeito.</h1><p>Uma experiência inicial leve, privada e gratuita para o Safari.</p></div><div class="pwa-mark" aria-hidden="true">▶</div></header>' +
            tabs(
                section === "install" || section === "about"
                    ? section
                    : "library",
            ) +
            body +
            '<p class="pwa-note">Versão web em desenvolvimento · sem conta ou serviço pago.</p></div>';
    }
    const announce = (m) => {
        const e = view?.querySelector("#pwa-status");
        if (e) e.textContent = m;
    };
    view?.addEventListener("submit", (e) => {
        if (e.target.id !== "pwa-add-form") return;
        e.preventDefault();
        const title = view
                .querySelector("#pwa-title")
                .value.trim()
                .slice(0, MAX_TITLE),
            type = view.querySelector("#pwa-type").value,
            items = read();
        if (!title || !TYPES.has(type)) return;
        if (items.length >= LIMIT)
            return announce(
                "Limite de 200 itens. Exporte um backup antes de remover conteúdos.",
            );
        items.unshift({
            id: id(),
            title,
            type,
            status: "want",
            createdAt: new Date().toISOString(),
        });
        if (!write(items))
            return announce("Não foi possível salvar no navegador.");
        render();
        view.querySelector("#pwa-title")?.focus();
        announce("Conteúdo adicionado.");
    });
    view?.addEventListener("input", (e) => {
        if (e.target.id !== "pwa-search") return;
        query = e.target.value
            .trim()
            .toLocaleLowerCase("pt-BR")
            .slice(0, MAX_TITLE);
        const a = read().filter(
                (x) =>
                    (filter === "all" || x.status === filter) &&
                    (!query ||
                        x.title.toLocaleLowerCase("pt-BR").includes(query)),
            ),
            list = view.querySelector("#pwa-list");
        if (list)
            list.innerHTML = a.length
                ? itemRows(a)
                : '<p class="pwa-empty">Nenhum conteúdo encontrado.</p>';
    });
    view?.addEventListener("click", (e) => {
        const f = e.target.closest("[data-pwa-filter]");
        if (f) {
            filter = f.dataset.pwaFilter;
            render();
            return;
        }
        const b = e.target.closest("[data-pwa-action]");
        if (b) {
            const id = b.closest("[data-pwa-id]")?.dataset.pwaId,
                a = read(),
                i = a.findIndex((x) => x.id === id);
            if (i < 0) return;
            if (b.dataset.pwaAction === "remove") a.splice(i, 1);
            else a[i].status = a[i].status === "watched" ? "want" : "watched";
            if (write(a)) render();
            else announce("Falha ao atualizar armazenamento.");
            return;
        }
        if (e.target.closest("#pwa-export")) {
            const blob = new Blob(
                    [
                        JSON.stringify(
                            {
                                schema: 1,
                                exportedAt: new Date().toISOString(),
                                items: read(),
                            },
                            null,
                            2,
                        ),
                    ],
                    { type: "application/json" },
                ),
                url = URL.createObjectURL(blob),
                a = document.createElement("a");
            a.href = url;
            a.download = "cinehub-biblioteca-backup.json";
            a.click();
            setTimeout(() => URL.revokeObjectURL(url), 1000);
            announce("Backup preparado.");
        }
        if (e.target.closest("#pwa-clear")) {
            if (!read().length) return announce("A lista já está vazia.");
            if (
                window.confirm(
                    "Apagar todos os itens da biblioteca deste navegador?",
                ) &&
                write([])
            )
                render();
        }
    });
    view?.addEventListener("change", async (e) => {
        if (e.target.id !== "pwa-import" || !e.target.files?.[0]) return;
        try {
            const file = e.target.files[0];
            if (file.size > 262144) throw Error("Arquivo maior que 256 KiB.");
            const p = JSON.parse(await file.text()),
                src = Array.isArray(p) ? p : p?.items;
            if (!Array.isArray(src) || src.length > LIMIT)
                throw Error("Backup inválido ou acima de 200 itens.");
            const a = src.map((x) => {
                const title = String(x?.title ?? "")
                    .trim()
                    .slice(0, MAX_TITLE);
                if (!title) throw Error("Item sem título no backup.");
                return {
                    id: id(),
                    title,
                    type: TYPES.has(x.type) ? x.type : "Outro",
                    status: ["want", "watched"].includes(x.status)
                        ? x.status
                        : "want",
                    createdAt: new Date().toISOString(),
                };
            });
            if (!write(a)) throw Error("Não foi possível gravar no navegador.");
            render();
            announce("Backup importado: " + a.length + " itens.");
        } catch (err) {
            announce(err.message || "Falha ao importar.");
        } finally {
            e.target.value = "";
        }
    });
    window.CineHubPwa = { render };
})();
