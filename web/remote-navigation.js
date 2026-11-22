// Navegação D-pad unificada para Google TV, controles remotos e teclado.
(() => {
  'use strict';

  const FOCUSABLE = [
    'a[href]', 'button:not(:disabled)', 'input:not(:disabled)', 'select:not(:disabled)',
    'textarea:not(:disabled)', 'summary', '[role="button"]', '[tabindex]:not([tabindex="-1"])',
    '[contenteditable="true"]'
  ].join(',');
  const DIRECTIONS = {
    ArrowUp: 'up', ArrowDown: 'down', ArrowLeft: 'left', ArrowRight: 'right',
    DpadUp: 'up', DpadDown: 'down', DpadLeft: 'left', DpadRight: 'right'
  };
  const KEYCODE_DIRECTIONS = { 19: 'up', 20: 'down', 21: 'left', 22: 'right' };
  const GROUPS = '.row, .episodes, .seasons, #streams, #nav-main, .dataactions, .kodi-results, #kodi-listing, .dialog-actions, .tp-list';
  const TEXT_INPUT_TYPES = new Set(['button', 'checkbox', 'radio', 'file', 'range', 'submit', 'reset', 'color']);
  let remoteMode = false;
  let initialFocusPending = true;
  let lastMainFocus = null;
  let focusBeforeModal = null;
  let pendingRouteFocus = false;
  let routeFocusOrigin = null;
  let lastBackAt = 0;

  const directionOf = (event) => DIRECTIONS[event.key] || KEYCODE_DIRECTIONS[event.keyCode] || null;
  const isOk = (event) =>
    ['Enter', ' ', 'OK', 'Select', 'Accept', 'DPAD_CENTER', 'NumpadEnter'].includes(event.key) ||
    event.keyCode === 23 || event.keyCode === 66;
  const isTextEntry = (el) =>
    el instanceof HTMLTextAreaElement ||
    (el instanceof HTMLInputElement && !TEXT_INPUT_TYPES.has(el.type)) ||
    Boolean(el?.isContentEditable);

  function isVisible(el) {
    if (!el?.isConnected || el.disabled || el.getAttribute('aria-disabled') === 'true' ||
        el.getAttribute('aria-hidden') === 'true' || el.tabIndex < 0 ||
        el.closest('.hidden, [hidden], [inert], [aria-hidden="true"], dialog:not([open])')) return false;
    const rect = el.getBoundingClientRect();
    if (rect.width < 1 || rect.height < 1) return false;
    for (let node = el; node && node.nodeType === 1; node = node.parentElement) {
      const style = getComputedStyle(node);
      if (style.display === 'none' || style.visibility === 'hidden' ||
          Number.parseFloat(style.opacity || '1') <= 0.05) return false;
    }
    return true;
  }

  function focusables(root = document) {
    if (!root) return [];
    return [...root.querySelectorAll(FOCUSABLE)].filter(isVisible);
  }

  function focusElement(el, { scroll = true } = {}) {
    if (!isVisible(el)) return false;
    try { el.focus({ preventScroll: true }); } catch { el.focus(); }
    if (document.activeElement !== el) return false;
    if (scroll) {
      el.scrollIntoView?.({ block: 'nearest', inline: 'nearest', behavior: 'auto' });
      if (el.closest('.sidebar')) {
        // O menu pode ter seu próprio scroll em layouts compactos.
        el.scrollIntoView?.({ block: 'nearest', inline: 'nearest', behavior: 'auto' });
      }
    }
    if (!el.closest('.sidebar') && !el.closest('dialog[open]') && !el.closest('#player')) {
      lastMainFocus = el;
    }
    return true;
  }

  function rectOf(el) {
    const r = el.getBoundingClientRect();
    // FocusFinder trabalha com Rects inteiros; arredonda os limites CSS para px.
    return {
      left: Math.round(r.left), top: Math.round(r.top),
      right: Math.round(r.right), bottom: Math.round(r.bottom)
    };
  }

  // Candidato direcional conforme o FocusFinder do Android Open Source Project.
  function isCandidate(source, destination, direction) {
    switch (direction) {
      case 'left':
        return (source.right > destination.right || source.left >= destination.right)
          && source.left > destination.left;
      case 'right':
        return (source.left < destination.left || source.right <= destination.left)
          && source.right < destination.right;
      case 'up':
        return (source.bottom > destination.bottom || source.top >= destination.bottom)
          && source.top > destination.top;
      case 'down':
        return (source.top < destination.top || source.bottom <= destination.top)
          && source.bottom < destination.bottom;
      default:
        return false;
    }
  }

  function beamsOverlap(direction, source, destination) {
    if (direction === 'left' || direction === 'right') {
      return destination.bottom > source.top && destination.top < source.bottom;
    }
    return destination.right > source.left && destination.left < source.right;
  }

  function isToDirectionOf(direction, source, destination) {
    switch (direction) {
      case 'left': return source.left >= destination.right;
      case 'right': return source.right <= destination.left;
      case 'up': return source.top >= destination.bottom;
      case 'down': return source.bottom <= destination.top;
      default: return false;
    }
  }

  function majorAxisDistance(direction, source, destination) {
    switch (direction) {
      case 'left': return Math.max(0, source.left - destination.right);
      case 'right': return Math.max(0, destination.left - source.right);
      case 'up': return Math.max(0, source.top - destination.bottom);
      case 'down': return Math.max(0, destination.top - source.bottom);
      default: return 0;
    }
  }

  function majorAxisDistanceToFarEdge(direction, source, destination) {
    switch (direction) {
      case 'left': return Math.max(1, source.left - destination.left);
      case 'right': return Math.max(1, destination.right - source.right);
      case 'up': return Math.max(1, source.top - destination.top);
      case 'down': return Math.max(1, destination.bottom - source.bottom);
      default: return 1;
    }
  }

  function minorAxisDistance(direction, source, destination) {
    if (direction === 'left' || direction === 'right') {
      return Math.abs(
        (source.top + Math.floor((source.bottom - source.top) / 2))
        - (destination.top + Math.floor((destination.bottom - destination.top) / 2))
      );
    }
    return Math.abs(
      (source.left + Math.floor((source.right - source.left) / 2))
      - (destination.left + Math.floor((destination.right - destination.left) / 2))
    );
  }

  // Este peso 13:1 é o desempate documentado no FocusFinder do AOSP.
  // A faixa alinhada (beam) é avaliada antes da distância ponderada.
  function weightedDistance(direction, source, destination) {
    const major = majorAxisDistance(direction, source, destination);
    const minor = minorAxisDistance(direction, source, destination);
    return 13 * major * major + minor * minor;
  }

  function beamBeats(direction, source, candidate, other) {
    const candidateInBeam = beamsOverlap(direction, source, candidate);
    const otherInBeam = beamsOverlap(direction, source, other);
    if (otherInBeam || !candidateInBeam) return false;

    if (!isToDirectionOf(direction, source, other)) return true;
    if (direction === 'left' || direction === 'right') return true;

    return majorAxisDistance(direction, source, candidate)
      < majorAxisDistanceToFarEdge(direction, source, other);
  }

  function isBetterCandidate(direction, source, candidate, currentBest) {
    if (!isCandidate(source, candidate, direction)) return false;
    if (!isCandidate(source, currentBest, direction)) return true;
    if (beamBeats(direction, source, candidate, currentBest)) return true;
    if (beamBeats(direction, source, currentBest, candidate)) return false;
    return weightedDistance(direction, source, candidate)
      < weightedDistance(direction, source, currentBest);
  }

  // Inicializa o melhor retângulo fora do campo de candidatos, como no
  // FocusFinder. Assim, nenhum destino é escolhido por ordem do DOM ou por wrap.
  function initialBestRect(source, direction) {
    const rect = { ...source };
    const width = source.right - source.left;
    const height = source.bottom - source.top;
    switch (direction) {
      case 'left':
        rect.left += width + 1;
        rect.right += width + 1;
        break;
      case 'right':
        rect.left -= width + 1;
        rect.right -= width + 1;
        break;
      case 'up':
        rect.top += height + 1;
        rect.bottom += height + 1;
        break;
      case 'down':
        rect.top -= height + 1;
        rect.bottom -= height + 1;
        break;
    }
    return rect;
  }

  // Adaptação do FocusFinder do Android para os retângulos dos elementos DOM.
  // Sem candidato na direção pedida, o foco permanece onde está (sem wrap).
  function nearest(from, candidates, direction) {
    if (!from) return null;
    const source = rectOf(from);
    let bestRect = initialBestRect(source, direction);
    let best = null;

    for (const el of candidates) {
      if (el === from || !isVisible(el)) continue;
      const destination = rectOf(el);
      if (isBetterCandidate(direction, source, destination, bestRect)) {
        best = el;
        bestRect = destination;
      }
    }
    return best;
  }

  function activeModal() {
    const dialog = document.querySelector('dialog[open]');
    if (dialog) return dialog;
    const player = document.querySelector('#player:not(.hidden)');
    return player || null;
  }

  function activeRegion(current) {
    const modal = activeModal();
    if (modal) return modal;
    if (current?.closest('.sidebar')) return document.querySelector('.sidebar');
    return document.querySelector('#main-content') || document.querySelector('#view') || document;
  }

  function announce(message) {
    const toast = document.querySelector('#toast');
    if (!toast) return;
    toast.textContent = message;
    toast.classList.remove('hidden');
    clearTimeout(announce.timer);
    announce.timer = setTimeout(() => toast.classList.add('hidden'), 1400);
  }

  function handleDirection(event, direction) {
    const current = document.activeElement;
    if (isTextEntry(current)) {
      // Não rouba as setas horizontais do cursor nem as setas do seletor nativo.
      if (direction === 'left' || direction === 'right' ||
          current instanceof HTMLSelectElement || current.type === 'range') return;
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
      const preferred = region.matches?.('.sidebar')
        ? items.find((el) => el.matches('[aria-current="page"], .active')) || items[0]
        : items.find((el) => el.closest('#view'));
      // Nunca usa a busca superior como destino de fallback quando o conteúdo
      // ainda está carregando; o foco inicial será colocado no primeiro controle da tela.
      if (preferred) focusElement(preferred);
      return;
    }

    if (region.matches?.('.sidebar')) {
      if (direction === 'up' || direction === 'down') {
        const next = nearest(current, items, direction);
        if (next) focusElement(next);
      } else if (direction === 'right') {
        const target = isVisible(lastMainFocus) && document.querySelector('#main-content')?.contains(lastMainFocus)
          ? lastMainFocus
          : focusables(document.querySelector('#main-content'))[0];
        if (target) focusElement(target);
      }
      return;
    }

    const group = current.closest(GROUPS);
    if (group && region.contains(group)) {
      const localItems = focusables(group);

      // Uma categoria é um grupo: esquerda/direita percorrem seus cartazes;
      // cima/baixo atravessam categorias vizinhas, como recomenda o guia de TV.
      if (group.matches('.row')) {
        const localNext = nearest(current, localItems, direction);
        if (localNext) {
          focusElement(localNext);
          return;
        }

        if (direction === 'up' || direction === 'down') {
          const rows = [...document.querySelectorAll('#view .row')].filter((row) => row !== group);
          const rowItems = rows.flatMap((row) => focusables(row));

          // O destaque principal fica antes das categorias e continua acessível
          // ao subir a partir da primeira categoria; ações fora do grupo não
          // interceptam o movimento para baixo no último trilho.
          if (direction === 'up') {
            const heroItems = focusables(document.querySelector('#view'))
              .filter((el) => el.closest('.billboard, .hero') && !el.closest('.row'));
            rowItems.push(...heroItems);
          }

          const nextRowItem = nearest(current, rowItems, direction);
          if (nextRowItem) focusElement(nextRowItem);
          return;
        }

        // Ao chegar à primeira coluna, a seta esquerda entra na navegação.
        if (direction === 'left') {
          const sidebarItems = focusables(document.querySelector('.sidebar'));
          const nav = document.querySelector('#nav-main');
          const active = nav?.querySelector('[aria-current="page"], .active');
          const target = active && sidebarItems.includes(active) ? active : sidebarItems[0];
          if (target) focusElement(target);
        }
        return;
      }

      if (group.matches('.tp-list') && (direction === 'up' || direction === 'down')) {
        const index = localItems.indexOf(current);
        const nextIndex = index + (direction === 'down' ? 1 : -1);
        if (localItems[nextIndex]) {
          focusElement(localItems[nextIndex]);
          return;
        }
        // No limite, permite sair do grupo para o controle vizinho.
      } else {
        const localNext = nearest(current, localItems, direction);
        if (localNext) {
          focusElement(localNext);
          return;
        }
      }
    }

    // A busca global considera todos os controles visíveis do conteúdo, excluindo
    // a busca fixa. O FocusFinder não faz wrap: sem candidato, mantém o foco atual.
    const mainItems = modal ? items : focusables(document.querySelector('#main-content')).filter((el) => !el.closest('.topbar'));
    const next = nearest(current, mainItems, direction);
    if (next) {
      focusElement(next);
      return;
    }

    // Fallback para telas sem um grupo de categoria: esquerda pode abrir o menu
    // quando o FocusFinder não encontra outro controle de conteúdo naquela direção.
    if (!modal && direction === 'left') {
      const sidebarItems = focusables(document.querySelector('.sidebar'));
      const nav = document.querySelector('#nav-main');
      const active = nav?.querySelector('[aria-current="page"], .active');
      const target = active && sidebarItems.includes(active) ? active : sidebarItems[0];
      if (target) focusElement(target);
    }
  }

  // Recupera o foco assim que uma rota aberta pelo D-pad termina de renderizar.
  function restorePendingRouteFocus() {
    if (!pendingRouteFocus || !remoteMode || activeModal()) return;

    const current = document.activeElement;
    if (current && current !== document.body && current.isConnected && isVisible(current)) {
      // Aguarda o router remover o controle da tela anterior. Se o usuário já moveu
      // o foco para outro lugar, respeita essa escolha em vez de roubá-lo.
      if (current === routeFocusOrigin) return;
      pendingRouteFocus = false;
      routeFocusOrigin = null;
      return;
    }

    const first = focusables(document.querySelector('#view'))[0];
    if (first && focusElement(first)) {
      pendingRouteFocus = false;
      routeFocusOrigin = null;
    }
  }

  // O guia de Android TV recomenda um controle acionável já focado ao abrir o app.
  // No WebView, aguardamos a rota renderizar e focamos seu primeiro controle,
  // nunca a busca global.
  function focusInitialTvControl() {
    if (!initialFocusPending || !document.body?.classList.contains('tv-mode') || activeModal()) return;
    const current = document.activeElement;
    if (current && current !== document.body && current !== document.documentElement) {
      initialFocusPending = false;
      return;
    }
    const controls = focusables(document.querySelector('#view'));
    const safeTop = Math.max(24, Math.round(innerHeight * 0.05));
    const safeBottom = innerHeight - safeTop;
    const fitsViewport = (el) => {
      const rect = el.getBoundingClientRect();
      return rect.top >= safeTop && rect.bottom <= safeBottom &&
        rect.left >= 0 && rect.right <= innerWidth;
    };
    const intersectsViewport = (el) => {
      const rect = el.getBoundingClientRect();
      return rect.bottom > safeTop && rect.top < safeBottom &&
        rect.right > 0 && rect.left < innerWidth;
    };
    // O foco inicial deve ficar em um controle já visível, sem rolar a página
    // para baixo da busca fixa. A rolagem normal continua nas ações do usuário.
    const first = controls.find(fitsViewport) || controls.find(intersectsViewport);
    if (first && focusElement(first, { scroll: false })) initialFocusPending = false;
  }

  document.addEventListener('DOMContentLoaded', () => {
    requestAnimationFrame(focusInitialTvControl);
  }, { once: true });

  // Modais prendem o foco e devolvem-no ao elemento que os abriu.
  const observer = new MutationObserver(() => {
    const modal = activeModal();
    if (modal) {
      if (!modal.contains(document.activeElement)) {
        if (!focusBeforeModal || !modal.contains(focusBeforeModal)) focusBeforeModal = document.activeElement;
        requestAnimationFrame(() => {
          const first = modal.querySelector('#close-player, .tp-item, button:not(:disabled), [href], input:not(:disabled)');
          if (first && isVisible(first)) focusElement(first);
        });
      }
    } else if (focusBeforeModal?.isConnected) {
      const previous = focusBeforeModal;
      focusBeforeModal = null;
      requestAnimationFrame(() => focusElement(previous));
    } else {
      focusInitialTvControl();
      restorePendingRouteFocus();
    }
  });
  observer.observe(document.body, { subtree: true, childList: true, attributes: true,
    attributeFilter: ['class', 'open', 'hidden', 'disabled', 'aria-hidden'] });

  document.addEventListener('keydown', (event) => {
    if (event.altKey || event.ctrlKey || event.metaKey) return;
    const direction = directionOf(event);
    if (direction) {
      if (document.querySelector('#confirm[open]') && !activeModal()) return;
      handleDirection(event, direction);
      return;
    }

    if (isOk(event)) {
      const current = document.activeElement;
      if (!current || current === document.body || isTextEntry(current) ||
          current.matches('select, input[type="range"], video')) return;
      if (current.matches('a[href], button:not(:disabled), input[type="checkbox"]:not(:disabled), input[type="radio"]:not(:disabled), summary, [role="button"], [tabindex]:not([tabindex="-1"])')) {
        event.preventDefault();
        event.stopImmediatePropagation();
        // Uma ativação por OK também caracteriza navegação por controle remoto.
        // Isso mantém a restauração de foco ao abrir uma tela diretamente do foco inicial.
        if (document.body?.classList.contains('tv-mode')) remoteMode = true;
        current.click();
      }
      return;
    }

    if (event.key === 'Tab') {
      const modal = activeModal();
      if (!modal) return;
      const items = focusables(modal);
      if (!items.length) { event.preventDefault(); return; }
      const first = items[0], last = items[items.length - 1], current = document.activeElement;
      if (!modal.contains(current) || (event.shiftKey && current === first) || (!event.shiftKey && current === last)) {
        event.preventDefault();
        focusElement(event.shiftKey && modal.contains(current) ? last : first);
      }
    }
  }, true);

  // Campos de texto: Enter envia uma vez e fecha o teclado virtual; esquerda/direita
  // continuam sendo edição do texto. Escape/Voltar primeiro dispensam o IME.
  document.addEventListener('keydown', (event) => {
    const target = document.activeElement;
    if (!isTextEntry(target) || event.altKey || event.ctrlKey || event.metaKey) return;
    if (['Enter', 'Search', 'Go', 'Done'].includes(event.key) || event.keyCode === 66) {
      event.preventDefault();
      event.stopPropagation();
      if (target.form) target.form.requestSubmit();
      else if (target.id === 'q') target.dispatchEvent(new Event('change', { bubbles: true }));
      target.blur();
    }
  }, true);

  document.addEventListener('keydown', (event) => {
    if (!['Escape', 'Backspace', 'BrowserBack', 'GoBack'].includes(event.key) && event.keyCode !== 4) return;
    const target = document.activeElement;
    if (isTextEntry(target) && (event.key !== 'Backspace' || !target.value)) {
      event.preventDefault();
      target.blur();
      return;
    }
    const dialog = document.querySelector('#confirm[open], dialog[open]');
    if (dialog) {
      event.preventDefault();
      const cancel = dialog.querySelector('[value="cancel"], [data-action="cancel"]');
      if (cancel) cancel.click(); else dialog.close();
      return;
    }
    if (document.querySelector('#player:not(.hidden)')) {
      event.preventDefault();
      document.querySelector('#close-player')?.click();
      return;
    }
    if (location.hash && location.hash !== '#/' && location.hash !== '#') {
      event.preventDefault();
      if (history.length > 1) history.back(); else location.hash = '#/';
    }
  }, true);

  // O callback nativo Android intercepta Voltar antes de o evento chegar ao WebView.
  window.__cinehubBack = () => {
    const target = document.activeElement;
    if (isTextEntry(target)) { target.blur(); return true; }
    const dialog = document.querySelector('dialog[open]');
    if (dialog) {
      const cancel = dialog.querySelector('[value="cancel"]');
      if (cancel) cancel.click(); else dialog.close();
      return true;
    }
    if (document.querySelector('#player:not(.hidden)')) {
      document.querySelector('#close-player')?.click();
      return true;
    }
    if (location.hash && location.hash !== '#/' && location.hash !== '#') {
      history.back();
      return true;
    }
    const now = Date.now();
    if (now - lastBackAt < 2500) return false;
    lastBackAt = now;
    announce('Pressione Voltar de novo para sair');
    return true;
  };

  document.addEventListener('focusin', (event) => {
    if (event.target && event.target !== document.body) initialFocusPending = false;
    if (event.target?.closest?.('#main-content') && !event.target.closest('.hidden')) lastMainFocus = event.target;
    // focusin também ocorre após toques. O modo remoto é ativado somente
    // por uma navegação explícita via D-pad/teclado em handleDirection.
  });
  document.addEventListener('pointerdown', () => {
    remoteMode = false;
    pendingRouteFocus = false;
    routeFocusOrigin = null;
  }, true);
  window.addEventListener('hashchange', () => {
    if (!remoteMode) {
      pendingRouteFocus = false;
      routeFocusOrigin = null;
      return;
    }
    const current = document.activeElement;
    routeFocusOrigin = current?.closest?.('#view') ? current : null;
    pendingRouteFocus = true;
    // A tela pode exibir um estado de carregamento antes de montar seus botões.
    // A tentativa imediata cobre rotas síncronas; o observer cobre as assíncronas.
    requestAnimationFrame(restorePendingRouteFocus);
  });
})();
