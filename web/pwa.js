// Registro progressivo: o app nativo Tauri não depende do service worker.
(() => {
    if (!("serviceWorker" in navigator) || !/^https?:$/.test(location.protocol))
        return;
    window.addEventListener(
        "load",
        () => {
            navigator.serviceWorker
                .register("./sw.js", { scope: "./" })
                .catch(() => {
                    // A experiência principal continua disponível mesmo se o registro falhar.
                });
        },
        { once: true },
    );
})();
