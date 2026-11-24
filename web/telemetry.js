// Telemetria opcional do CineHub. Nenhum envio sem consentimento explícito.
(() => {
  'use strict';

  const ENDPOINT = 'https://cinehub-telemetry.fdhshfsf.workers.dev/v1/events';
  const CONSENT_KEY = 'cinehubTelemetryConsent';
  const MAX_PER_MINUTE = 5;
  let sentAt = [];
  let versionPromise = null;

  async function appVersion() {
    if (!versionPromise) {
      const getVersion = window.__TAURI__?.app?.getVersion;
      versionPromise = typeof getVersion === 'function'
        ? Promise.resolve().then(() => getVersion.call(window.__TAURI__.app)).catch(() => 'unknown')
        : Promise.resolve('unknown');
    }
    const value = await versionPromise;
    return typeof value === 'string' && value.length <= 32 ? value : 'unknown';
  }

  function isEnabled() {
    try { return localStorage.getItem(CONSENT_KEY) === 'true'; }
    catch { return false; }
  }

  function hasDecision() {
    try { return localStorage.getItem(CONSENT_KEY) !== null; }
    catch { return false; }
  }

  function setEnabled(enabled) {
    try {
      localStorage.setItem(CONSENT_KEY, enabled === true ? 'true' : 'false');
      return isEnabled() === (enabled === true);
    } catch {
      return false;
    }
  }

  function platform() {
    const ua = navigator.userAgent || '';
    if (/Android/i.test(ua)) return /TV|BRAVIA|AFT|GoogleTV/i.test(ua) ? 'android-tv' : 'android';
    if (/Windows/i.test(ua)) return 'windows';
    if (/Macintosh|Mac OS X/i.test(ua)) return 'macos';
    if (/Linux/i.test(ua)) return 'linux';
    return 'unknown';
  }

  function eventFor(level, message) {
    const hint = String(message ?? '').toLowerCase();
    if (hint.startsWith('promessa rejeitada:')) return 'frontend.unhandled_rejection';
    // Só classifica como falha de início quando a mensagem identifica explicitamente
    // uma operação de abertura. Erros genéricos do Video.js também ocorrem durante
    // reprodução já iniciada e não devem ser rotulados como falha de inicialização.
    if (
      hint.startsWith('abrir torrent falhou:')
      || hint.startsWith('player nativo indisponível')
      || hint.startsWith('falha ao iniciar reprodução:')
    ) return 'playback.start_failure';
    if (hint.includes('torrent') || hint.includes('reprodução')) return 'playback.error';
    if (hint.includes('atualização') || hint.includes('atualizador')) return 'updater.error';
    if (hint.includes('addon') || hint.includes('catálogo')) return 'catalog.error';
    return String(level).toUpperCase() === 'ERROR' ? 'frontend.error' : 'ui.anomaly';
  }

  async function send(level, message) {
    if (!isEnabled() || !navigator.onLine || !['ERROR', 'WARN'].includes(String(level).toUpperCase())) return;
    const now = Date.now();
    sentAt = sentAt.filter((time) => now - time < 60_000);
    if (sentAt.length >= MAX_PER_MINUTE) return;
    sentAt.push(now);

    // Não transmite a mensagem original: ela pode conter nomes, URLs ou dados do usuário.
    const payload = {
      event: eventFor(level, message),
      message: String(level).toUpperCase() === 'ERROR'
        ? 'Erro técnico capturado pelo aplicativo.'
        : 'Anomalia técnica capturada pelo aplicativo.',
      version: await appVersion(),
      platform: platform(),
    };

    // O usuário pode revogar o consentimento enquanto appVersion() está pendente.
    // Revalidar imediatamente antes do fetch impede esse envio tardio.
    if (!isEnabled() || !navigator.onLine) return;

    const request = {
      method: 'POST',
      mode: 'cors',
      credentials: 'omit',
      cache: 'no-store',
      keepalive: true,
      referrerPolicy: 'no-referrer',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify(payload),
    };
    // Repetições curtas e limitadas: não bloqueiam a interface e são seguras
    // porque o Worker deduplica o fingerprint no servidor.
    for (let attempt = 0; attempt < 3; attempt++) {
      if (!isEnabled() || !navigator.onLine) return;
      try {
        const response = await fetch(ENDPOINT, request);
        if (response.ok) return;
        const retryable = response.status === 429 || response.status >= 500;
        if (!retryable || attempt === 2) return;
        const retryAfter = Number(response.headers?.get?.('retry-after'));
        const delay = Number.isFinite(retryAfter) && retryAfter > 0
          ? Math.min(60_000, retryAfter * 1000)
          : [250, 750][attempt];
        await new Promise((resolve) => setTimeout(resolve, delay));
      } catch {
        if (attempt === 2) return;
        await new Promise((resolve) => setTimeout(resolve, [250, 750][attempt]));
      }
    }
  }

  window.CineHubTelemetry = Object.freeze({ isEnabled, hasDecision, setEnabled, send });
})();
