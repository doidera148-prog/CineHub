import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import vm from "node:vm";
import test from "node:test";

const ROOT = resolve(fileURLToPath(new URL("../../", import.meta.url)));
const app = await readFile(resolve(ROOT, "web/app.js"), "utf8");
const start = app.indexOf("function seriesEpisodeFallbackId(");
const end = app.indexOf("\n// Fontes do título.", start);
if (start < 0 || end < 0) {
    throw new Error(
        "Não foi possível localizar seriesEpisodeFallbackId em web/app.js.",
    );
}
const helper = app.slice(start, end);
const seriesEpisodeFallbackId = vm.runInNewContext(
    `${helper}\nseriesEpisodeFallbackId`,
);

test("normaliza ID individual de episódio IMDb para ID Stremio da série", () => {
    const meta = {
        id: "tt2531336",
        seriesId: "tt2531336",
        videos: [{ id: "tt11366908", season: 1, episode: 1 }],
    };
    assert.equal(
        seriesEpisodeFallbackId("series", "tt11366908", meta),
        "tt2531336:1:1",
    );
});

test("não altera IDs Stremio de episódio já canônicos", () => {
    const meta = {
        id: "tt2531336",
        videos: [{ id: "tt2531336:1:1", season: 1, episode: 1 }],
    };
    assert.equal(seriesEpisodeFallbackId("series", "tt2531336:1:1", meta), "");
});

test("aceita ID Kitsu somente quando a série e o episódio são identificáveis", () => {
    const meta = {
        id: "kitsu:12345",
        videos: [{ id: "kitsu:episode:678", season: 2, episode: 3 }],
    };
    assert.equal(
        seriesEpisodeFallbackId("anime", "kitsu:episode:678", meta),
        "kitsu:12345:2:3",
    );
});

test("não inventa ID sem temporada, episódio ou ID de série compatível", () => {
    assert.equal(
        seriesEpisodeFallbackId("series", "episode-1", {
            id: "series-1",
            videos: [{ id: "episode-1", season: 1, episode: 1 }],
        }),
        "",
    );
    assert.equal(
        seriesEpisodeFallbackId("series", "episode-1", {
            id: "tt1234567",
            videos: [{ id: "episode-1", season: 1, episode: 0 }],
        }),
        "",
    );
});

test("não aplica fallback a filmes", () => {
    assert.equal(
        seriesEpisodeFallbackId("movie", "tt11366908", {
            id: "tt2531336",
            videos: [{ id: "tt11366908", season: 1, episode: 1 }],
        }),
        "",
    );
});
