import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { runInNewContext } from "node:vm";
import { fileURLToPath } from "node:url";
import test from "node:test";

const root = path.resolve(
    path.dirname(fileURLToPath(import.meta.url)),
    "../..",
);
const read = (relativePath) =>
    readFileSync(path.join(root, relativePath), "utf8");

const updater = read(
    "src-tauri/plugins/tauri-plugin-android-updater/android/src/main/java/com/cinehub/updater/AndroidUpdaterPlugin.kt",
);
const app = read("web/app.js");
const compose = read(
    "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/CineHubComposeShellActivity.kt",
);

function section(source, start, end) {
    const startAt = source.indexOf(start);
    assert.notEqual(startAt, -1, `Seção não encontrada: ${start}`);
    const endAt = source.indexOf(end, startAt + start.length);
    assert.notEqual(endAt, -1, `Fim da seção não encontrado: ${end}`);
    return source.slice(startAt, endAt);
}

test("Android updater progress event contract reaches the Compose UI", () => {
    // Native producer: event name and payload fields are the public plugin contract.
    assert.match(updater, /put\("downloadedBytes", downloaded\)/);
    assert.match(updater, /put\("totalBytes", totalBytes\)/);
    assert.match(updater, /put\("percent", percent\)/);
    assert.match(updater, /put\("assetName", assetName\.take\(120\)\)/);
    assert.match(updater, /put\("phase", phase\)/);
    assert.match(updater, /trigger\("download-progress", payload\)/);

    // Web consumer: it subscribes to the same event and normalizes untrusted values.
    const listener = section(
        app,
        "async function listenAndroidUpdaterProgress()",
        "void listenAndroidUpdaterProgress();",
    );
    assert.match(
        listener,
        /listen\s*\(\s*['"]plugin:android-updater\|download-progress['"]/,
    );
    assert.match(listener, /Number\(payload\.downloadedBytes\)/);
    assert.match(listener, /Number\(payload\.totalBytes\)/);
    assert.match(listener, /Math\.min\([\s\S]*?100/);
    assert.match(listener, /androidUpdateProgress = \{/);
    assert.match(
        listener,
        /\['download', 'verify', 'ready'\]\.includes\(\s*payload\.phase\s*,?\s*\)/,
    );
    assert.match(app, /void listenAndroidUpdaterProgress\(\);/);

    // The normalized event state must be serialized into the native Compose session.
    const settings = section(
        app,
        "async function loadComposeSettings(",
        "async function handleNativeComposeEvent(",
    );
    assert.match(settings, /updateProgress:\s*androidUpdateProgress/);
    assert.match(
        settings,
        /updateDownloading:\s*androidUpdateInstallInProgress/,
    );
    assert.ok(
        /loadComposeSettings\(\s*['"]{2}\s*,\s*\{\s*refreshDiagnostics:\s*false,\s*refreshTorrentStats:\s*false,\s*\}\s*\)/.test(
            listener,
        ),
    );

    // Compose consumes the same field names and renders all documented phases.
    assert.match(compose, /optJSONObject\("updateProgress"\)/);
    assert.match(compose, /optInt\("percent", -1\)/);
    assert.match(compose, /optLong\("downloadedBytes", 0L\)/);
    assert.match(compose, /optLong\("totalBytes", 0L\)/);
    assert.match(compose, /optString\("phase", "download"\)/);
    assert.match(compose, /"verify"\s*->\s*"Download concluído/);
    assert.match(compose, /"ready"\s*->\s*"APK verificado/);
    assert.match(compose, /testTag\("compose-update-download-progress"\)/);
});

test("web listener forwards progress into Compose settings", async () => {
    const listener = section(
        app,
        "async function listenAndroidUpdaterProgress()",
        "void listenAndroidUpdaterProgress();",
    );
    const refreshCalls = [];
    let registeredEvent = "";
    const context = {
        window: {
            __TAURI__: {
                event: {
                    listen: async (eventName, handler) => {
                        registeredEvent = eventName;
                        context.progressHandler = handler;
                        return () => {};
                    },
                },
            },
            CineHubNative: { currentScreen: "settings" },
        },
        loadComposeSettings: (...args) => refreshCalls.push(args),
        logEvent: () => {},
    };
    const dispatch = runInNewContext(
        `(() => {
      let androidUpdateProgressUnlisten = null;
      let androidUpdateProgress = null;
      let androidUpdateProgressRefreshAt = 0;
      ${listener}
      return async (payload) => {
        await listenAndroidUpdaterProgress();
        globalThis.progressHandler({ payload });
        return androidUpdateProgress;
      };
    })()`,
        context,
    );

    const progress = await dispatch({
        downloadedBytes: 5 * 1024 * 1024,
        totalBytes: 10 * 1024 * 1024,
        assetName: "app-arm64-release.apk",
        phase: "verify",
    });

    assert.equal(registeredEvent, "plugin:android-updater|download-progress");
    assert.equal(progress.downloadedBytes, 5 * 1024 * 1024);
    assert.equal(progress.totalBytes, 10 * 1024 * 1024);
    assert.equal(progress.percent, 50);
    assert.equal(progress.assetName, "app-arm64-release.apk");
    assert.equal(progress.phase, "verify");
    assert.equal(refreshCalls.length, 1);
    assert.equal(refreshCalls[0][0], "");
    assert.equal(refreshCalls[0][1].refreshDiagnostics, false);
    assert.equal(refreshCalls[0][1].refreshTorrentStats, false);
});

test("native updater emits download, verification, and ready phases", () => {
    assert.match(
        updater,
        /emitDownloadProgress\(downloaded, asset\.size, asset\.name, "download"\)/,
    );
    assert.match(
        updater,
        /emitDownloadProgress\(downloaded, asset\.size, asset\.name, "verify"\)/,
    );
    assert.match(
        updater,
        /emitDownloadProgress\(asset\.size, asset\.size, asset\.name, "ready"\)/,
    );
});
