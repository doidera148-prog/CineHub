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
        __TAURI__: { core: { invoke } },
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
    assert.throws(
        () =>
            state.runtime.downloadAndInstall({
                channel: "beta",
                expectedTagName: "../latest",
                expectedVersionCode: 1,
            }),
        /Identificador da atualização inválido/,
    );
    assert.throws(
        () =>
            state.runtime.downloadAndInstall({
                channel: "beta",
                expectedTagName: "v0.2.1",
                expectedVersionCode: 0,
            }),
        /Identificador da atualização inválido/,
    );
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
