import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { runInNewContext } from "node:vm";
import test from "node:test";

const root = path.resolve(
    path.dirname(fileURLToPath(import.meta.url)),
    "../..",
);
const runtimeSource = readFileSync(
    path.join(root, "web/android-runtime.js"),
    "utf8",
);

function bootRuntime({
    online = true,
    initialStorage = {},
    invokeResult,
} = {}) {
    const calls = [];
    const listeners = new Map();
    const eventListeners = new Map();
    const values = new Map(
        Object.entries(initialStorage).map(([key, value]) => [
            key,
            JSON.stringify(value),
        ]),
    );
    const storage = {
        getItem(key) {
            return values.has(key) ? values.get(key) : null;
        },
        setItem(key, value) {
            values.set(key, String(value));
        },
    };
    const invoke = async (command, args) => {
        calls.push({ command, args });
        if (invokeResult) return invokeResult(command, args);
        if (command.endsWith("|checkUpdate")) {
            return {
                updateAvailable: false,
                currentVersionName: "0.2.0",
            };
        }
        return { ok: true };
    };
    const window = {
        __TAURI__: {
            core: { invoke },
            event: {
                async listen(name, handler) {
                    eventListeners.set(name, handler);
                    return () => eventListeners.delete(name);
                },
            },
        },
        addEventListener(name, handler) {
            listeners.set(name, handler);
        },
        CineHubTelemetry: {
            send() {},
            nativeCommandCategory: () => "updater",
            nativeCommandComponent: () => "native_updater",
            nativeCommandDiagnostic: () => ({}),
            nativeCommandFailureDetails: () => ({}),
            nativeCommandFailureMessage: () => "falha IPC updater",
        },
        CineHubUpdaterDiagnostics: {
            async readAfterFailure() {
                return null;
            },
        },
    };
    const context = {
        window,
        localStorage: storage,
        navigator: { onLine: online },
        Date,
        JSON,
        Math,
        Number,
        Promise,
        String,
        Error,
        RegExp,
    };
    runInNewContext(runtimeSource, context);
    return {
        runtime: window.CineHubAndroidRuntime,
        calls,
        listeners,
        eventListeners,
        values,
    };
}

test("Android runtime schedules native notifications and throttles startup update checks", async () => {
    const state = bootRuntime();
    await state.runtime.ready;

    assert.deepEqual(
        state.calls.map((item) => item.command),
        [
            "plugin:android-updater|configureNotifications",
            "plugin:android-updater|checkUpdate",
        ],
    );
    assert.equal(state.calls[0].args.channel, "stable");
    assert.equal(state.calls[1].args.channel, "stable");
    assert.ok(
        Number(
            JSON.parse(state.values.get("androidUpdateLastCheckAt:stable")),
        ) > 0,
    );

    const callCount = state.calls.length;
    assert.equal(await state.runtime.checkUpdate(), null);
    assert.equal(state.calls.length, callCount);

    const latest = await state.runtime.checkUpdate({ manual: true });
    assert.equal(latest.updateAvailable, false);
    assert.equal(state.calls.length, callCount + 1);
});

test("Android runtime changes channels and validates updater arguments", async () => {
    const state = bootRuntime();
    await state.runtime.ready;

    const result = await state.runtime.setUpdateChannel("beta");
    assert.equal(result.updateAvailable, false);
    assert.equal(state.runtime.getUpdateChannel(), "beta");
    assert.equal(JSON.parse(state.values.get("androidUpdateChannel")), "beta");
    assert.ok(
        state.calls.some(
            (item) =>
                item.command ===
                    "plugin:android-updater|configureNotifications" &&
                item.args.channel === "beta",
        ),
    );
    assert.ok(
        state.calls.some(
            (item) =>
                item.command === "plugin:android-updater|checkUpdate" &&
                item.args.channel === "beta",
        ),
    );

    await assert.rejects(
        state.runtime.setUpdateChannel("nightly"),
        /Canal de atualização inválido/,
    );
    await assert.rejects(
        state.runtime.downloadAndInstall({
            channel: "beta",
            expectedTagName: "../latest",
            expectedVersionCode: 1,
        }),
        /Identificador da atualização inválido/,
    );
    await assert.rejects(
        state.runtime.downloadAndInstall({
            channel: "beta",
            expectedTagName: "v0.2.1",
            expectedVersionCode: 0,
        }),
        /Identificador da atualização inválido/,
    );
});

test("Android runtime keeps in-flight update checks isolated per channel", async () => {
    let resolveStable;
    const state = bootRuntime({
        initialStorage: {
            "androidUpdateLastCheckAt:stable": Date.now(),
        },
        invokeResult: async (command, args) => {
            if (!command.endsWith("|checkUpdate")) return { ok: true };
            if (args.channel === "stable") {
                return await new Promise((resolve) => {
                    resolveStable = resolve;
                });
            }
            return {
                updateAvailable: false,
                currentVersionName: "0.2.0",
            };
        },
    });
    await state.runtime.ready;

    const stableCheck = state.runtime.checkUpdate({
        manual: true,
        channel: "stable",
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
    assert.equal(typeof resolveStable, "function");

    const betaResult = await state.runtime.setUpdateChannel("beta");
    assert.equal(betaResult.updateAvailable, false);
    assert.equal(state.runtime.getUpdateChannel(), "beta");
    assert.equal(
        state.calls.filter(
            (item) =>
                item.command === "plugin:android-updater|checkUpdate" &&
                item.args.channel === "stable",
        ).length,
        1,
    );
    assert.equal(
        state.calls.filter(
            (item) =>
                item.command === "plugin:android-updater|checkUpdate" &&
                item.args.channel === "beta",
        ).length,
        1,
    );

    resolveStable({
        updateAvailable: false,
        currentVersionName: "0.2.0",
    });
    const stableResult = await stableCheck;
    assert.equal(stableResult.updateAvailable, false);
});

test("Android runtime persists pending releases and exposes download progress", async () => {
    let permissionRequired = true;
    const release = {
        updateAvailable: true,
        tagName: "v0.2.1",
        latestVersionCode: 20201,
        apkSize: 12_345_678,
        releaseNotes: "Correções e estabilidade.",
    };
    const state = bootRuntime({
        invokeResult: async (command) => {
            if (command.endsWith("|checkUpdate")) return release;
            if (command.endsWith("|downloadAndInstall")) {
                return { permissionRequired };
            }
            return { ok: true };
        },
    });
    await state.runtime.ready;

    const pending = state.runtime.getPendingUpdate();
    assert.equal(pending?.tagName, release.tagName);
    assert.equal(pending?.latestVersionCode, release.latestVersionCode);
    assert.ok(state.runtime.getLastUpdateCheckAt() > 0);

    let progress = null;
    const unlisten = await state.runtime.listenDownloadProgress((payload) => {
        progress = payload;
    });
    const progressEvent = state.eventListeners.get(
        "plugin:android-updater|download-progress",
    );
    assert.equal(typeof progressEvent, "function");
    progressEvent({
        payload: {
            downloadedBytes: 512,
            totalBytes: 1024,
            phase: "download",
        },
    });
    assert.equal(progress.downloadedBytes, 512);
    assert.equal(progress.totalBytes, 1024);

    const waiting = await state.runtime.downloadAndInstall({
        channel: "stable",
        expectedTagName: release.tagName,
        expectedVersionCode: release.latestVersionCode,
    });
    assert.equal(waiting.permissionRequired, true);
    assert.equal(state.runtime.getPendingUpdate()?.tagName, release.tagName);

    permissionRequired = false;
    const installed = await state.runtime.downloadAndInstall({
        channel: "stable",
        expectedTagName: release.tagName,
        expectedVersionCode: release.latestVersionCode,
    });
    assert.equal(installed.permissionRequired, false);
    assert.equal(state.runtime.getPendingUpdate(), null);
    assert.equal(unlisten instanceof Function, true);
    unlisten();
});

test("offline startup preserves notification setup without making a release request", async () => {
    const state = bootRuntime({ online: false });
    await state.runtime.ready;

    assert.deepEqual(
        state.calls.map((item) => item.command),
        ["plugin:android-updater|configureNotifications"],
    );
    assert.equal(await state.runtime.checkUpdate({ manual: false }), null);
    await assert.rejects(
        state.runtime.checkUpdate({ manual: true }),
        /Conecte-se à internet/,
    );
});

test("Android runtime remains isolated from legacy WebView UI and DOM", () => {
    assert.doesNotMatch(
        runtimeSource,
        /document\.|querySelector|innerHTML|classList/,
    );
    assert.doesNotMatch(
        runtimeSource,
        /app\.js|pwa-local|torrent-playback|kodi\.js|video\.min/,
    );
    assert.match(runtimeSource, /window\.CineHubAndroidRuntime/);
});
