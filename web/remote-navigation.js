// Navegação D-pad unificada para Google TV, controles remotos e teclado.
(() => {
    "use strict";

    // Compose owns D-pad focus while the Android native surface is active.
    // Keep this controller only for browser/WebView platforms that still render the legacy DOM.
    if (
        window.__CINEHUB_NATIVE_COMPOSE_HOST__ === true ||
        document.body?.classList.contains("android-compose-native-pending") ||
        document.body?.classList.contains("android-compose-native-active")
    )
        return;

    const FOCUSABLE = [
        "a[href]",
        "button:not(:disabled)",
        "input:not(:disabled)",
        "select:not(:disabled)",
        "textarea:not(:disabled)",
        "summary",
        '[role="button"]',
        '[role="tab"]',
        '[tabindex]:not([tabindex="-1"])',
        '[contenteditable="true"]',
    ].join(",");
    const DIRECTIONS = {
        ArrowUp: "up",
        ArrowDown: "down",
        ArrowLeft: "left",
        ArrowRight: "right",
        DpadUp: "up",
        DpadDown: "down",
        DpadLeft: "left",
        DpadRight: "right",
    };
    const KEYCODE_DIRECTIONS = {
        19: "up",
        20: "down",
        21: "left",
        22: "right",
    };
    const GROUPS =
        ".row, .episodes, .seasons, #streams, #nav-main, .addon-tabs, .dataactions, .kodi-results, #kodi-listing, .dialog-actions, .tp-list, #sf, #catalog-search-form, #anime-search-form, .billboard";
    const TEXT_INPUT_TYPES = new Set([
        "button",
        "checkbox",
        "radio",
        "file",
        "range",
        "submit",
        "reset",
        "color",
    ]);
    let remoteMode = false;
    let initialFocusPending = true;
    let lastMainFocus = null;
    let lastFocusedElement = null;
    let lastFocusedViewRouteKey = null;
    let focusBeforeModal = null;
    let pendingRouteFocus = false;
    let routeFocusOrigin = null;
    let routeFocusFromChrome = false;
    let routeFocusTarget = null;
    let pendingSearchFocus = false;
    let activeRouteKey = routeKey();
    const routeFocusMemory = new Map();
    const groupFocusMemory = new WeakMap();

    function routeKey() {
        return location.hash || "#/";
    }

    function focusIdentity(el) {
        if (!el) return null;
        if (el.id) return { type: "id", value: el.id };
        const nav = el.getAttribute("data-nav");
        if (nav) return { type: "nav", value: nav };
        const focusKey = el.getAttribute("data-focus-key");
        if (focusKey) return { type: "key", value: focusKey };
        const href = el.getAttribute("href");
        return href ? { type: "href", value: href } : null;
    }

    function findFocusByIdentity(root, identity) {
        if (!root || !identity) return null;
        return (
            focusables(root).find((el) => {
                if (identity.type === "id") return el.id === identity.value;
                if (identity.type === "nav")
                    return el.getAttribute("data-nav") === identity.value;
                if (identity.type === "key")
                    return el.getAttribute("data-focus-key") === identity.value;
                if (identity.type === "href")
                    return el.getAttribute("href") === identity.value;
                return false;
            }) || null
        );
    }

    function rememberFocusedElement(el) {
        if (!el || !isVisible(el)) return;
        const group = el.closest(GROUPS);
        if (group) groupFocusMemory.set(group, focusIdentity(el));
        if (el.closest("#view")) {
            const identity = focusIdentity(el);
            if (identity) routeFocusMemory.set(activeRouteKey, identity);
        }
    }

    const directionOf = (event) =>
        DIRECTIONS[event.key] || KEYCODE_DIRECTIONS[event.keyCode] || null;
    const isOk = (event) =>
        [
            "Enter",
            " ",
            "OK",
            "Select",
            "Accept",
            "DPAD_CENTER",
            "NumpadEnter",
        ].includes(event.key) ||
        event.keyCode === 23 ||
        event.keyCode === 66;
    const isTextEntry = (el) =>
        el instanceof HTMLTextAreaElement ||
        (el instanceof HTMLInputElement && !TEXT_INPUT_TYPES.has(el.type)) ||
        Boolean(el?.isContentEditable);

    function isVisible(el) {
        if (
            !el?.isConnected ||
            el.disabled ||
            el.getAttribute("aria-disabled") === "true" ||
            el.getAttribute("aria-hidden") === "true" ||
            (el.tabIndex < 0 && !el.matches('[role="tab"]')) ||
            el.closest(
                '.hidden, [hidden], [inert], [aria-hidden="true"], dialog:not([open])',
            )
        )
            return false;
        const rect = el.getBoundingClientRect();
        if (rect.width < 1 || rect.height < 1) return false;
        for (
            let node = el;
            node && node.nodeType === 1;
            node = node.parentElement
        ) {
            const style = getComputedStyle(node);
            if (
                style.display === "none" ||
                style.visibility === "hidden" ||
                Number.parseFloat(style.opacity || "1") <= 0.05
            )
                return false;
        }
        return true;
    }

    // Shared visibility policy used by both navigation and app.js focus restoration.
    window.CineHubFocus = Object.freeze({ isVisible });

    function focusables(root = document) {
        if (!root) return [];
        return [...root.querySelectorAll(FOCUSABLE)].filter(isVisible);
    }

    // Em páginas de catálogo, prioriza o primeiro título quando o foco entra na tela.
    // A barra contextual continua acessível por Tab e pelo movimento UP do primeiro trilho,
    // sem abrir o teclado virtual imediatamente ao navegar entre abas na Google TV.
    function preferredViewTarget(root) {
        if (root?.querySelector("#catalog-search-form")) {
            const firstCard = root.querySelector(".row .strip a.card");
            if (isVisible(firstCard)) return firstCard;
        }
        return focusables(root)[0] || null;
    }

    function focusElement(el, { scroll = true } = {}) {
        if (!isVisible(el)) return false;
        try {
            el.focus({ preventScroll: true });
        } catch {
            el.focus();
        }
        if (document.activeElement !== el) return false;
        if (scroll) {
            el.scrollIntoView?.({
                block: "nearest",
                inline: "nearest",
                behavior: "auto",
            });
            if (el.closest(".sidebar")) {
                // O menu pode ter seu próprio scroll em layouts compactos.
                el.scrollIntoView?.({
                    block: "nearest",
                    inline: "nearest",
                    behavior: "auto",
                });
            }
        }
        rememberFocusedElement(el);
        if (
            !el.closest(".sidebar") &&
            !el.closest("dialog[open]") &&
            !el.closest("#player")
        ) {
            lastMainFocus = el;
        }
        return true;
    }

    function rectOf(el) {
        const r = el.getBoundingClientRect();
        return {
            left: r.left,
            top: r.top,
            right: r.right,
            bottom: r.bottom,
            centerX: (r.left + r.right) / 2,
            centerY: (r.top + r.bottom) / 2,
        };
    }

    // Navegação em grupos segue a estrutura visual do controle remoto:
    // mesma linha para esquerda/direita e mesma coluna aproximada para cima/baixo.
    // Trilhos horizontais usam a ordem dos cartões, como uma LazyRow no Android TV.
    function visualNeighbor(from, candidates, direction) {
        if (!from) return null;
        const source = rectOf(from);
        const horizontal = direction === "left" || direction === "right";
        const eligible = candidates
            .filter((el) => el !== from && isVisible(el))
            .map((el) => ({ el, rect: rectOf(el) }))
            .filter(({ rect }) => {
                if (direction === "left") return rect.right <= source.left + 2;
                if (direction === "right") return rect.left >= source.right - 2;
                if (direction === "up") return rect.bottom <= source.top + 2;
                if (direction === "down") return rect.top >= source.bottom - 2;
                return false;
            });

        eligible.sort((a, b) => {
            const aAligned = horizontal
                ? a.rect.bottom > source.top && a.rect.top < source.bottom
                : a.rect.right > source.left && a.rect.left < source.right;
            const bAligned = horizontal
                ? b.rect.bottom > source.top && b.rect.top < source.bottom
                : b.rect.right > source.left && b.rect.left < source.right;
            if (aAligned !== bAligned) return aAligned ? -1 : 1;

            const aPrimary = horizontal
                ? Math.max(
                      0,
                      direction === "left"
                          ? source.left - a.rect.right
                          : a.rect.left - source.right,
                  )
                : Math.max(
                      0,
                      direction === "up"
                          ? source.top - a.rect.bottom
                          : a.rect.top - source.bottom,
                  );
            const bPrimary = horizontal
                ? Math.max(
                      0,
                      direction === "left"
                          ? source.left - b.rect.right
                          : b.rect.left - source.right,
                  )
                : Math.max(
                      0,
                      direction === "up"
                          ? source.top - b.rect.bottom
                          : b.rect.top - source.bottom,
                  );
            if (aPrimary !== bPrimary) return aPrimary - bPrimary;

            const aSecondary = horizontal
                ? Math.abs(a.rect.centerY - source.centerY)
                : Math.abs(a.rect.centerX - source.centerX);
            const bSecondary = horizontal
                ? Math.abs(b.rect.centerY - source.centerY)
                : Math.abs(b.rect.centerX - source.centerX);
            return aSecondary - bSecondary;
        });
        return eligible[0]?.el || null;
    }

    function rowItems(row) {
        const cards = focusables(row).filter((el) =>
            el.matches(".card, .more"),
        );
        return cards.length ? cards : focusables(row);
    }

    function adjacentRowTarget(group, direction) {
        const rows = [...document.querySelectorAll("#view .row")].filter(
            (row) => rowItems(row).length > 0,
        );
        const currentRowIndex = rows.indexOf(group);
        if (currentRowIndex < 0) return null;
        const delta = direction === "down" ? 1 : -1;

        for (
            let index = currentRowIndex + delta;
            index >= 0 && index < rows.length;
            index += delta
        ) {
            const targetItems = rowItems(rows[index]);
            if (!targetItems.length) continue;
            // Cada trilho restaura seu último item focado, como focusRestorer do JetStream.
            // O primeiro item é apenas o ponto de entrada quando ainda não há histórico
            // válido (por exemplo, na primeira visita à categoria).
            return rememberedGroupTarget(rows[index]) || targetItems[0];
        }
        return null;
    }

    function rememberedGroupTarget(group) {
        return findFocusByIdentity(group, groupFocusMemory.get(group));
    }

    function activeNavigationItem() {
        const nav = document.querySelector("#nav-main");
        const items = focusables(nav);
        return (
            items.find((el) => el.matches('[aria-current="page"], .active')) ||
            items[0] ||
            null
        );
    }

    // Em layouts com menu lateral, o primeiro Voltar no conteúdo devolve o foco
    // ao destino ativo. Se ele já estiver focado, o Android pode encerrar o app.
    function selectedNavigationItem() {
        const nav = document.querySelector("#nav-main");
        return (
            focusables(nav).find((el) =>
                el.matches('[aria-current="page"], .active'),
            ) || null
        );
    }

    function focusFromNavigation() {
        const main = document.querySelector("#main-content");
        if (isVisible(lastMainFocus) && main?.contains(lastMainFocus))
            return lastMainFocus;
        const remembered = findFocusByIdentity(
            document.querySelector("#view"),
            routeFocusMemory.get(activeRouteKey),
        );
        return (
            remembered || preferredViewTarget(document.querySelector("#view"))
        );
    }

    function restorePendingSearchFocus() {
        if (!pendingSearchFocus || !remoteMode || activeModal()) return;
        const form = document.querySelector(
            "#sf, #anime-search-form, #catalog-search-form",
        );
        const results = document.querySelector(
            "#anime-search-results, #catalog-search-results, #rows",
        );
        if (!form || !results) return;

        const status = document.querySelector(
            "#search-status, #anime-search-status, #catalog-search-status",
        );
        const searching =
            results.getAttribute("aria-busy") === "true" ||
            /pesquisando/i.test(status?.textContent || "");
        if (searching) return;

        const target =
            focusables(results)[0] ||
            form.querySelector("button:not(:disabled)");
        if (target && focusElement(target)) pendingSearchFocus = false;
    }

    function activeModal() {
        const dialog = document.querySelector("dialog[open]");
        if (dialog) return dialog;
        const player = document.querySelector("#player:not(.hidden)");
        return player || null;
    }

    function activeRegion(current) {
        const modal = activeModal();
        if (modal) return modal;
        if (current?.closest(".sidebar"))
            return document.querySelector(".sidebar");
        return (
            document.querySelector("#main-content") ||
            document.querySelector("#view") ||
            document
        );
    }

    function handleDirection(event, direction) {
        const current = document.activeElement;
        if (isTextEntry(current)) {
            // O cursor e os seletores nativos mantêm o controle das setas que lhes pertencem.
            if (
                direction === "left" ||
                direction === "right" ||
                current instanceof HTMLSelectElement ||
                current.type === "range"
            )
                return;
        }
        if (current?.matches('input[type="range"], select')) return;

        const modal = activeModal();
        const region = activeRegion(current);
        const items = focusables(region);
        if (!items.length) return;

        event.preventDefault();
        event.stopImmediatePropagation();
        remoteMode = true;

        if (!items.includes(current)) {
            const preferred = region.matches?.(".sidebar")
                ? activeNavigationItem()
                : focusables(document.querySelector("#view"))[0];
            if (preferred) focusElement(preferred);
            return;
        }

        if (region.matches?.(".sidebar")) {
            // A barra superior segue o TabRow do JetStream: esquerda/direita
            // percorrem destinos adjacentes; DOWN entra no conteúdo sem fazer wrap.
            if (direction === "left" || direction === "right") {
                const index = items.indexOf(current);
                const nextIndex = index + (direction === "right" ? 1 : -1);
                if (items[nextIndex]) focusElement(items[nextIndex]);
            } else if (direction === "down") {
                const target = focusFromNavigation();
                if (target) focusElement(target);
            }
            return;
        }

        const group = current.closest(GROUPS);
        if (group && region.contains(group)) {
            const localItems = focusables(group);

            if (group.matches(".row")) {
                const cards = rowItems(group);
                const index = cards.indexOf(current);

                if (direction === "left" || direction === "right") {
                    const nextIndex = index + (direction === "right" ? 1 : -1);
                    if (cards[nextIndex]) {
                        focusElement(cards[nextIndex]);
                        return;
                    }
                    // No início/fim do trilho, mantém o foco: o próximo eixo é
                    // vertical, como em uma LazyRow do Android TV.
                    return;
                }

                if (direction === "up" || direction === "down") {
                    const nextRowItem = adjacentRowTarget(group, direction);
                    if (nextRowItem) {
                        focusElement(nextRowItem);
                        return;
                    }

                    if (direction === "up") {
                        const catalogSearch = document.querySelector(
                            "#catalog-search-form",
                        );
                        const searchInput = catalogSearch?.querySelector(
                            "input:not(:disabled)",
                        );
                        if (isVisible(searchInput)) {
                            focusElement(searchInput);
                            return;
                        }
                        const hero = document.querySelector(
                            "#view .billboard, #view .hero",
                        );
                        const heroItems = focusables(hero);
                        const target =
                            rememberedGroupTarget(hero) ||
                            heroItems[0] ||
                            activeNavigationItem();
                        if (target) focusElement(target);
                    }
                    // No último trilho, DOWN permanece no grupo, sem saltar para ações laterais.
                    return;
                }
            }

            if (group.matches(".billboard") && direction === "down") {
                const firstRow = [
                    ...document.querySelectorAll("#view .row"),
                ].find((row) => rowItems(row).length > 0);
                const target = firstRow
                    ? rememberedGroupTarget(firstRow) || rowItems(firstRow)[0]
                    : null;
                if (target) focusElement(target);
                return;
            }

            if (group.matches(".addon-tabs")) {
                const index = localItems.indexOf(current);
                let nextIndex = null;
                if (direction === "left" || direction === "up")
                    nextIndex = Math.max(0, index - 1);
                else if (direction === "right" || direction === "down")
                    nextIndex = Math.min(localItems.length - 1, index + 1);
                if (event.key === "Home") nextIndex = 0;
                else if (event.key === "End") nextIndex = localItems.length - 1;
                if (nextIndex !== null && localItems[nextIndex])
                    focusElement(localItems[nextIndex]);
                return;
            }

            if (
                group.matches("#nav-main") &&
                (direction === "up" || direction === "down")
            ) {
                const index = localItems.indexOf(current);
                const nextIndex = index + (direction === "down" ? 1 : -1);
                if (localItems[nextIndex]) focusElement(localItems[nextIndex]);
                return;
            }

            if (
                group.matches(".tp-list, #streams") &&
                (direction === "up" || direction === "down")
            ) {
                const index = localItems.indexOf(current);
                const nextIndex = index + (direction === "down" ? 1 : -1);
                if (localItems[nextIndex]) {
                    focusElement(localItems[nextIndex]);
                    return;
                }
            } else {
                const next = visualNeighbor(current, localItems, direction);
                if (next) {
                    focusElement(next);
                    return;
                }
            }
        }

        // Fora de um grupo explícito, a navegação fica restrita ao conteúdo atual.
        // As bordas principais retornam ao menu lateral; nenhum eixo faz wrap.
        const mainItems = modal
            ? items
            : focusables(document.querySelector("#main-content")).filter(
                  (el) => !el.closest(".topbar"),
              );
        const next = visualNeighbor(current, mainItems, direction);
        if (next) {
            focusElement(next);
            return;
        }

        if (!modal && (direction === "left" || direction === "up")) {
            const target = activeNavigationItem();
            if (target) focusElement(target);
        }
    }
    // Recupera o foco assim que uma rota aberta pelo D-pad termina de renderizar.
    function restorePendingRouteFocus() {
        if (!pendingRouteFocus || !remoteMode || activeModal()) return;

        const current = document.activeElement;
        // Aguarda a tela de destino substituir o conteúdo anterior antes de restaurar.
        if (
            !routeFocusFromChrome &&
            current === routeFocusOrigin &&
            routeFocusOrigin?.isConnected &&
            isVisible(routeFocusOrigin)
        )
            return;

        const view = document.querySelector("#view");
        const remembered = findFocusByIdentity(view, routeFocusTarget);
        const target = remembered || preferredViewTarget(view);
        if (target && focusElement(target)) {
            pendingRouteFocus = false;
            routeFocusOrigin = null;
            routeFocusFromChrome = false;
            routeFocusTarget = null;
        }
    }
    // O guia de Android TV recomenda um controle acionável já focado ao abrir o app.
    // No WebView, aguardamos a rota renderizar e focamos seu primeiro controle,
    // nunca a busca global.
    function focusInitialTvControl() {
        if (
            !initialFocusPending ||
            !document.body?.classList.contains("tv-mode") ||
            activeModal()
        )
            return;
        const current = document.activeElement;
        // O WebView pode entregar o foco inicial ao primeiro botão do DOM (skip link).
        // No Google TV, esse atalho não deve substituir o primeiro controle do conteúdo.
        if (
            current &&
            current !== document.body &&
            current !== document.documentElement &&
            !current.matches?.(".skip-link")
        ) {
            initialFocusPending = false;
            return;
        }
        const view = document.querySelector("#view");
        const controls = focusables(view);
        const safeTop = Math.max(24, Math.round(innerHeight * 0.05));
        const safeBottom = innerHeight - safeTop;
        const fitsViewport = (el) => {
            const rect = el.getBoundingClientRect();
            return (
                rect.top >= safeTop &&
                rect.bottom <= safeBottom &&
                rect.left >= 0 &&
                rect.right <= innerWidth
            );
        };
        const intersectsViewport = (el) => {
            const rect = el.getBoundingClientRect();
            return (
                rect.bottom > safeTop &&
                rect.top < safeBottom &&
                rect.right > 0 &&
                rect.left < innerWidth
            );
        };
        // O foco inicial deve ficar em um controle já visível, sem rolar a página
        // para baixo da busca fixa. A rolagem normal continua nas ações do usuário.
        const preferred = preferredViewTarget(view);
        const first =
            (preferred && fitsViewport(preferred) ? preferred : null) ||
            controls.find(fitsViewport) ||
            controls.find(intersectsViewport);
        if (first && focusElement(first, { scroll: false }))
            initialFocusPending = false;
    }

    document.addEventListener(
        "DOMContentLoaded",
        () => {
            requestAnimationFrame(focusInitialTvControl);
        },
        { once: true },
    );

    // Modais prendem o foco e devolvem-no ao elemento que os abriu.
    let observedModal = null;
    function modalFocusOrigin(modal, relatedTarget = null) {
        const candidates = [
            relatedTarget,
            lastFocusedElement,
            document.activeElement,
            lastMainFocus,
            selectedNavigationItem(),
        ];
        return (
            candidates.find(
                (el) =>
                    el &&
                    el !== document.body &&
                    !modal.contains(el) &&
                    isVisible(el),
            ) || null
        );
    }

    function restoreFocusAfterModalClose() {
        observedModal = null;
        const previous = focusBeforeModal;
        focusBeforeModal = null;
        requestAnimationFrame(() => {
            if (previous && focusElement(previous)) return;
            // The opener may have been removed, hidden or disabled while the modal was open.
            const view = document.querySelector("#view");
            const remembered = findFocusByIdentity(
                view,
                routeFocusMemory.get(activeRouteKey),
            );
            // Do not steal focus to navigation chrome while the destination is loading.
            const fallback = remembered || preferredViewTarget(view);
            if (fallback) focusElement(fallback);
            else focusInitialTvControl();
        });
    }

    // O evento close cobre diálogos cujo ciclo open/close ocorreu no mesmo task,
    // antes de o MutationObserver conseguir observar o estado intermediário.
    document.addEventListener(
        "close",
        (event) => {
            // O evento close não borbulha, mas é capturável. O focusin registra o
            // diálogo ativo antes do fechamento, mesmo se o observer não rodar a tempo.
            if (
                event.target?.matches?.("dialog") &&
                observedModal === event.target
            ) {
                restoreFocusAfterModalClose();
            }
        },
        true,
    );

    function restoreFocusAfterContentReplacement() {
        if (
            !remoteMode ||
            pendingRouteFocus ||
            activeModal() ||
            document.activeElement !== document.body ||
            lastFocusedViewRouteKey !== activeRouteKey ||
            !lastFocusedElement ||
            lastFocusedElement.isConnected
        )
            return;

        const view = document.querySelector("#view");
        const remembered = findFocusByIdentity(
            view,
            routeFocusMemory.get(activeRouteKey),
        );
        const target = remembered || preferredViewTarget(view);
        if (target && focusElement(target)) lastFocusedElement = target;
    }

    const observer = new MutationObserver(() => {
        const modal = activeModal();
        if (modal) {
            if (modal !== observedModal) {
                observedModal = modal;
                if (!focusBeforeModal)
                    focusBeforeModal = modalFocusOrigin(modal);
            }
            if (!modal.contains(document.activeElement)) {
                requestAnimationFrame(() => {
                    const first = modal.querySelector(
                        "#close-player, .tp-item, button:not(:disabled), [href], input:not(:disabled)",
                    );
                    if (first && isVisible(first)) focusElement(first);
                });
            }
        } else if (observedModal) {
            // A restauração nativa pode falhar quando o controle de origem desaparece.
            restoreFocusAfterModalClose();
        } else {
            focusInitialTvControl();
            restorePendingRouteFocus();
            restorePendingSearchFocus();
            restoreFocusAfterContentReplacement();
        }
    });
    observer.observe(document.body, {
        subtree: true,
        childList: true,
        attributes: true,
        attributeFilter: ["class", "open", "hidden", "disabled", "aria-hidden"],
    });

    document.addEventListener(
        "keydown",
        (event) => {
            if (event.altKey || event.ctrlKey || event.metaKey) return;

            // As abas ARIA têm navegação própria: resolva-a antes do algoritmo espacial
            // global para não depender da região de foco nem de outros grupos aninhados.
            const addonTabGroup = event.target?.closest?.(".addon-tabs");
            const addonDirection = directionOf(event);
            if (addonTabGroup && addonDirection) {
                const tabs = focusables(addonTabGroup);
                const current = document.activeElement;
                const index = tabs.indexOf(current);
                if (index !== -1) {
                    const delta =
                        addonDirection === "left" || addonDirection === "up"
                            ? -1
                            : 1;
                    const next = tabs[index + delta];
                    event.preventDefault();
                    event.stopImmediatePropagation();
                    remoteMode = true;
                    if (next) focusElement(next);
                }
                return;
            }
            if (event.key === "Home" || event.key === "End") {
                const tabs = event.target?.closest?.(".addon-tabs");
                if (tabs) {
                    const items = focusables(tabs);
                    const target =
                        event.key === "Home"
                            ? items[0]
                            : items[items.length - 1];
                    if (target) {
                        event.preventDefault();
                        event.stopImmediatePropagation();
                        focusElement(target);
                    }
                    return;
                }
            }
            const direction = directionOf(event);
            if (direction) {
                if (document.querySelector("#confirm[open]") && !activeModal())
                    return;
                handleDirection(event, direction);
                return;
            }

            if (isOk(event)) {
                const current = document.activeElement;
                if (
                    !current ||
                    current === document.body ||
                    isTextEntry(current) ||
                    current.matches('select, input[type="range"], video')
                )
                    return;
                if (
                    current.matches(
                        'a[href], button:not(:disabled), input[type="checkbox"]:not(:disabled), input[type="radio"]:not(:disabled), summary, [role="button"], [tabindex]:not([tabindex="-1"])',
                    )
                ) {
                    event.preventDefault();
                    event.stopImmediatePropagation();
                    // Uma ativação por OK também caracteriza navegação por controle remoto.
                    // Isso mantém a restauração de foco ao abrir uma tela diretamente do foco inicial.
                    if (document.body?.classList.contains("tv-mode"))
                        remoteMode = true;
                    current.click();
                }
                return;
            }

            if (event.key === "Tab") {
                const modal = activeModal();
                if (!modal) return;
                const items = focusables(modal);
                if (!items.length) {
                    event.preventDefault();
                    return;
                }
                const first = items[0],
                    last = items[items.length - 1],
                    current = document.activeElement;
                if (
                    !modal.contains(current) ||
                    (event.shiftKey && current === first) ||
                    (!event.shiftKey && current === last)
                ) {
                    event.preventDefault();
                    focusElement(
                        event.shiftKey && modal.contains(current)
                            ? last
                            : first,
                    );
                }
            }
        },
        true,
    );

    // Campos de texto: Enter envia uma vez e fecha o teclado virtual; esquerda/direita
    // continuam sendo edição do texto. Escape/Voltar primeiro dispensam o IME.
    document.addEventListener(
        "keydown",
        (event) => {
            const target = document.activeElement;
            if (
                !isTextEntry(target) ||
                event.altKey ||
                event.ctrlKey ||
                event.metaKey
            )
                return;
            if (
                ["Enter", "Search", "Go", "Done", "DPAD_CENTER"].includes(
                    event.key,
                ) ||
                event.keyCode === 66 ||
                event.keyCode === 23
            ) {
                event.preventDefault();
                event.stopPropagation();
                if (target.form) target.form.requestSubmit();
                else if (target.id === "q")
                    target.dispatchEvent(
                        new Event("change", { bubbles: true }),
                    );
                target.blur();
            }
        },
        true,
    );

    function performBackNavigation() {
        const target = document.activeElement;
        if (isTextEntry(target)) {
            target.blur();
            return true;
        }

        const dialog = document.querySelector("#confirm[open], dialog[open]");
        if (dialog) {
            const cancel = dialog.querySelector(
                '[value="cancel"], [data-action="cancel"]',
            );
            if (cancel) cancel.click();
            else dialog.close();
            return true;
        }

        if (document.querySelector("#player:not(.hidden)")) {
            document.querySelector("#close-player")?.click();
            return true;
        }

        const selectedNavigation = selectedNavigationItem();
        if (selectedNavigation) {
            if (target === selectedNavigation) return false;
            remoteMode = true;
            return focusElement(selectedNavigation);
        }

        if (location.hash && location.hash !== "#/" && location.hash !== "#") {
            remoteMode = true;
            if (history.length > 1) history.back();
            else location.hash = "#/";
            return true;
        }

        // Na raiz, sem menu ativo nem overlay para fechar, o Android decide a saída.
        return false;
    }

    document.addEventListener(
        "keydown",
        (event) => {
            const target = document.activeElement;
            // Durante uma composição IME, o primeiro Escape pertence ao teclado e não à navegação.
            if (
                event.key === "Escape" &&
                isTextEntry(target) &&
                (event.isComposing || event.keyCode === 229)
            )
                return;
            if (
                !["Escape", "Backspace", "BrowserBack", "GoBack"].includes(
                    event.key,
                ) &&
                event.keyCode !== 4
            )
                return;
            // Backspace com conteúdo é edição do texto, não navegação para trás.
            if (
                event.key === "Backspace" &&
                isTextEntry(target) &&
                target.value
            )
                return;
            if (performBackNavigation()) {
                // Preserve field-level Escape handlers (for example, clearing a search query).
                event.preventDefault();
            }
        },
        true,
    );

    // O callback nativo Android e a tecla Back do WebView usam a mesma hierarquia.
    window.__cinehubBack = () => performBackNavigation();

    document.addEventListener("focusin", (event) => {
        const active = activeModal();
        const modal = active && active.contains(event.target) ? active : null;
        if (modal) {
            observedModal = modal;
            if (!focusBeforeModal)
                focusBeforeModal = modalFocusOrigin(modal, event.relatedTarget);
        } else if (event.target && isVisible(event.target)) {
            lastFocusedElement = event.target;
            lastFocusedViewRouteKey = event.target.closest("#view")
                ? activeRouteKey
                : null;
        }
        const initialTvSkipLink =
            event.target?.matches?.(".skip-link") &&
            document.body?.classList.contains("tv-mode") &&
            initialFocusPending;
        if (
            event.target &&
            event.target !== document.body &&
            !initialTvSkipLink
        )
            initialFocusPending = false;
        rememberFocusedElement(event.target);
        if (
            event.target?.closest?.("#main-content") &&
            !event.target.closest(".hidden")
        )
            lastMainFocus = event.target;
        if (initialTvSkipLink) requestAnimationFrame(focusInitialTvControl);
        // focusin também ocorre após toques. O modo remoto é ativado somente
        // por uma navegação explícita via D-pad/teclado em handleDirection.
    });
    // No padrão de apps de TV, confirmar a busca entrega o foco à lista de resultados
    // assim que o carregamento termina (e não deixa o usuário preso no campo de texto).
    document.addEventListener(
        "submit",
        (event) => {
            if (
                !event.target?.matches?.(
                    "#sf, #anime-search-form, #catalog-search-form, #top-search-form",
                )
            )
                return;
            if (!document.body?.classList.contains("tv-mode")) return;
            remoteMode = true;
            pendingSearchFocus = true;
            requestAnimationFrame(() =>
                requestAnimationFrame(restorePendingSearchFocus),
            );
        },
        true,
    );

    document.addEventListener(
        "pointerdown",
        () => {
            remoteMode = false;
            pendingRouteFocus = false;
            routeFocusOrigin = null;
            routeFocusFromChrome = false;
            routeFocusTarget = null;
            pendingSearchFocus = false;
        },
        true,
    );
    window.addEventListener("hashchange", () => {
        activeRouteKey = routeKey();
        if (!remoteMode) {
            pendingRouteFocus = false;
            routeFocusOrigin = null;
            routeFocusFromChrome = false;
            routeFocusTarget = null;
            pendingSearchFocus = false;
            return;
        }

        const current = document.activeElement;
        routeFocusOrigin = current;
        // Navegação iniciada pelo menu ou pela busca global deve semear o foco
        // no conteúdo da nova tela, como os destinos principais dos apps de TV.
        routeFocusFromChrome =
            Boolean(current?.closest?.(".sidebar, .topbar")) ||
            !current?.closest?.("#view");
        routeFocusTarget = routeFocusMemory.get(activeRouteKey) || null;
        pendingRouteFocus = true;
        requestAnimationFrame(restorePendingRouteFocus);
    });
})();
