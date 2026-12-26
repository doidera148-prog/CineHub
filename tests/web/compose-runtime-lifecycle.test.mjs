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

function section(source, start, end) {
    const startAt = source.indexOf(start);
    assert.notEqual(startAt, -1, `Seção não encontrada: ${start}`);
    const endAt = source.indexOf(end, startAt + start.length);
    assert.notEqual(endAt, -1, `Fim da seção não encontrado: ${end}`);
    return source.slice(startAt, endAt);
}

test("retiring a WebView invalidates its JS runtime once", async () => {
    const app = read("web/app.js");
    const bootstrap = section(app, "const IS_TAURI =", "// Proxy de imagens:");
    let retireCalls = 0;
    let nativeInvokeCalls = 0;
    const dispatchedEvents = [];
    const context = {
        window: {
            __TAURI__: {
                core: {
                    invoke: async () => {
                        nativeInvokeCalls += 1;
                        return true;
                    },
                },
            },
            CineHubNative: {
                retireRuntime: () => {
                    retireCalls += 1;
                    return true;
                },
            },
            dispatchEvent: (event) => dispatchedEvents.push(event.type),
        },
        Event: class Event {
            constructor(type) {
                this.type = type;
            }
        },
    };

    const result = await runInNewContext(
        `${bootstrap}
        (async () => {
            const first = window.__CINEHUB_RETIRE_RUNTIME__();
            const second = window.__CINEHUB_RETIRE_RUNTIME__();
            let rejected = false;
            try {
                await invoke("test-command", {});
            } catch (error) {
                rejected = /aposentado/.test(error.message);
            }
            return { first, second, rejected };
        })()`,
        context,
    );

    assert.deepEqual(
        { ...result },
        { first: true, second: false, rejected: true },
    );
    assert.equal(retireCalls, 1);
    assert.equal(nativeInvokeCalls, 0);
    assert.deepEqual(dispatchedEvents, ["cinehub:runtime-retired"]);
});

test("native session retirement preserves its snapshot and state", () => {
    const app = read("web/app.js");
    const retirement = section(
        app,
        "    retireRuntime() {",
        "    async openSession(payload) {",
    );
    assert.match(retirement, /this\.sessionId = null/);
    assert.match(retirement, /this\.sessionGeneration \+= 1/);
    assert.match(retirement, /this\.updateRevision \+= 1/);
    assert.match(
        retirement,
        /resetNativeComposeEventQueue\(this\.sessionGeneration\)/,
    );
    assert.match(app, /nativeRuntimeRetired \|\|\s*!event/);
    assert.match(app, /nativeRuntimeRetired \|\|\s*!progress/);
});

test("Android lifecycle hooks rebind and destroy replaced WebViews", () => {
    const plugin = read(
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/" +
            "ExoPlayerPlugin.kt",
    );
    const lifecycle = read(
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/" +
            "ComposeRuntimeWebViewLifecycle.kt",
    );
    const bridge = read(
        "src-tauri/plugins/tauri-plugin-exoplayer/android/src/main/java/com/cinehub/exoplayer/" +
            "ComposeSessionBridge.kt",
    );

    assert.match(plugin, /onActivityPostCreated\(/);
    assert.match(plugin, /onActivityPostStarted\(/);
    assert.match(plugin, /onActivityPreDestroyed\(/);
    assert.match(plugin, /onActivityResumed\(activity: Activity\)/);
    assert.match(plugin, /bindRuntimeWebView\(activity, "activity_resumed"\)/);
    assert.match(plugin, /ComposeSessionBridge\.unregisterWebView\(webView\)/);
    assert.match(lifecycle, /findWebViews\(root: View\)/);
    assert.match(lifecycle, /webView\.destroy\(\)/);
    assert.match(bridge, /fun unregisterWebView\(webView: WebView\)/);
    assert.match(bridge, /val current = active \?: return null/);
});
