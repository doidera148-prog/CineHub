#[test]
fn anime_streams_fall_back_to_series_only_when_addon_manifest_accepts_episode_id() {
    use crate::addon::{Manifest, Resource, ResourceDetail};

    let torrentio = Installed {
        transport_url: "https://torrentio.example/manifest.json".into(),
        manifest: Manifest {
            id: "torrentio".into(),
            version: "1".into(),
            name: "Torrentio".into(),
            description: None,
            logo: None,
            types: vec!["movie".into(), "series".into()],
            id_prefixes: Some(vec!["tt".into()]),
            resources: vec![Resource::Detailed(ResourceDetail {
                name: "stream".into(),
                types: Some(vec!["movie".into(), "series".into()]),
                id_prefixes: None,
            })],
            catalogs: Vec::new(),
        },
    };

    assert_eq!(
        stream_kind_for_addon(&torrentio, "anime", "tt2298919:1:1"),
        Some("series")
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "anime", "kitsu:12345:1:1"),
        None,
        "não deve forçar um ID Kitsu em addon que só aceita IMDb"
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "series", "tt2298919:1:1"),
        Some("series")
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "movie", "tt2298919"),
        Some("movie")
    );
}

#[test]
fn current_torrentio_manifest_accepts_anime_and_kitsu_episode_ids() {
    use crate::addon::{Manifest, Resource, ResourceDetail};

    let torrentio = Installed {
        transport_url: "https://torrentio.example/manifest.json".into(),
        manifest: Manifest {
            id: "com.stremio.torrentio.addon".into(),
            version: "0.0.15".into(),
            name: "Torrentio".into(),
            description: None,
            logo: None,
            types: vec![
                "movie".into(),
                "series".into(),
                "anime".into(),
                "other".into(),
            ],
            id_prefixes: None,
            resources: vec![Resource::Detailed(ResourceDetail {
                name: "stream".into(),
                types: Some(vec!["movie".into(), "series".into(), "anime".into()]),
                id_prefixes: Some(vec!["tt".into(), "kitsu".into()]),
            })],
            catalogs: Vec::new(),
        },
    };

    assert_eq!(
        stream_kind_for_addon(&torrentio, "anime", "tt2298919:1:1"),
        Some("anime")
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "anime", "kitsu:12345:1:1"),
        Some("anime")
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "anime", "mal:12345:1:1"),
        None
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "series", "tt10919486:1:1"),
        Some("series"),
        "Torrentio deve aceitar IDs IMDb de episódios no tipo series"
    );
    assert_eq!(
        stream_kind_for_addon(&torrentio, "series", "mal:12345:1:1"),
        None,
        "o prefixo precisa respeitar os idPrefixes declarados no recurso stream"
    );
}

#[tokio::test]
async fn catalog_request_cancellation_drops_pending_operation() {
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::Arc;

    let dropped = Arc::new(AtomicBool::new(false));
    let dropped_guard = dropped.clone();
    let request = async move {
        struct DropFlag(Arc<AtomicBool>);
        impl Drop for DropFlag {
            fn drop(&mut self) {
                self.0.store(true, Ordering::SeqCst);
            }
        }
        let _guard = DropFlag(dropped_guard);
        std::future::pending::<Result<(), String>>().await
    };
    let (sender, mut receiver) = tokio::sync::watch::channel(false);
    let task = tokio::spawn(async move {
        cancellable_with_timeout(request, &mut receiver, Duration::from_secs(30)).await
    });
    tokio::task::yield_now().await;
    sender.send(true).unwrap();
    let result = task.await.unwrap();
    assert_eq!(result.unwrap_err(), "requisição de catálogo cancelada");
    assert!(
        dropped.load(Ordering::SeqCst),
        "o futuro HTTP precisa ser descartado"
    );
}

use super::*;

fn addon_fixture(url: &str, id: &str, name: &str) -> Installed {
    Installed {
        transport_url: url.into(),
        manifest: addon::Manifest {
            id: id.into(),
            version: "1".into(),
            name: name.into(),
            description: None,
            logo: None,
            types: vec![],
            id_prefixes: None,
            resources: vec![],
            catalogs: vec![],
        },
    }
}

#[tokio::test]
async fn search_deadline_returns_completed_results_without_waiting_for_slow_addons() {
    let jobs = [5_u64, 200, 10].into_iter().map(|delay| async move {
        tokio::time::sleep(Duration::from_millis(delay)).await;
        delay
    });
    let results = collect_unordered_with_timeout(jobs, 2, Duration::from_millis(100)).await;
    assert_eq!(results.len(), 2);
    assert!(results.contains(&5));
    assert!(results.contains(&10));
    assert!(!results.contains(&200));
}

#[tokio::test]
async fn catalog_results_are_emitted_in_completion_order() {
    let jobs = [40_u64, 1].into_iter().map(|delay| async move {
        tokio::time::sleep(Duration::from_millis(delay)).await;
        if delay == 40 {
            1
        } else {
            2
        }
    });
    let results = collect_unordered(jobs, MAX_PARALLEL).await;
    assert_eq!(results, vec![2, 1]);
}

#[test]
fn home_catalog_timeout_allows_slow_shared_catalog_services() {
    assert_eq!(HOME_CATALOG_TIMEOUT, Duration::from_secs(25));
    assert!(HOME_CATALOG_TIMEOUT > Duration::from_secs(20));
    assert!(HOME_CATALOG_TIMEOUT < Duration::from_secs(30));
}

#[tokio::test]
async fn bounded_with_timeout_stops_slow_addon_without_waiting_for_default_timeout() {
    let result = bounded_with_timeout(
        async {
            tokio::time::sleep(Duration::from_millis(30)).await;
            Ok::<_, String>(())
        },
        Duration::from_millis(1),
    )
    .await;
    assert_eq!(result, Err("o addon demorou demais para responder".into()));
}

#[test]
fn failed_addon_persistence_keeps_the_active_list_unchanged() {
    let blocker = std::env::temp_dir().join(format!(
        "cinehub-store-blocker-{}-{}",
        std::process::id(),
        std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos()
    ));
    std::fs::write(&blocker, b"not a directory").unwrap();
    let path = blocker.join("addons.json");
    let original = addon_fixture("https://old.example/manifest.json", "old", "Old");
    let replacement = addon_fixture("https://new.example/manifest.json", "new", "New");
    let mut active = vec![original.clone()];
    let error = persist_snapshot(&path, &mut active, vec![replacement]);
    assert!(error.is_err());
    assert_eq!(active[0].transport_url, original.transport_url);
    assert_eq!(active[0].manifest.id, original.manifest.id);
    std::fs::remove_file(blocker).unwrap();
}

#[test]
fn install_snapshot_replaces_same_url_and_rejects_duplicate_ids_without_mutation() {
    let existing = addon_fixture("https://old.example/manifest.json", "same", "Old");
    let current = vec![existing.clone()];
    let updated = addon_fixture("https://old.example/manifest.json", "same", "Updated");
    let next = install_snapshot(&current, updated).unwrap();
    assert_eq!(next.len(), 1);
    assert_eq!(next[0].manifest.name, "Updated");
    assert_eq!(current[0].manifest.name, "Old");

    let conflict = addon_fixture("https://other.example/manifest.json", "same", "Other");
    assert!(install_snapshot(&current, conflict).is_err());
    assert_eq!(current.len(), 1);
    assert_eq!(current[0].transport_url, existing.transport_url);
}

#[test]
fn animes_season_catalogs_are_classified_as_anime_and_required_year_filter_is_excluded() {
    let addon = Installed {
        transport_url: "https://victorgveloso.github.io/animes-season-addon/manifest.json"
            .into(),
        manifest: addon::Manifest {
            id: "animes-season-addon".into(),
            version: "1.20.1".into(),
            name: "Animes' season".into(),
            description: None,
            logo: None,
            types: vec!["movie".into(), "series".into()],
            id_prefixes: Some(vec!["tt".into(), "kitsu".into()]),
            resources: vec![addon::Resource::Name("catalog".into())],
            catalogs: vec![],
        },
    };
    let seasons_series = CatalogDef {
        kind: "series".into(),
        id: "latest_anime_seasons".into(),
        name: Some("Anime Seasons".into()),
        extra: vec![addon::ExtraDef {
            name: "genre".into(),
            is_required: false,
        }],
    };
    let seasons_movie = CatalogDef {
        kind: "movie".into(),
        id: "latest_anime_seasons".into(),
        name: Some("Anime Seasons".into()),
        extra: vec![addon::ExtraDef {
            name: "genre".into(),
            is_required: false,
        }],
    };
    let archive = CatalogDef {
        kind: "series".into(),
        id: "archive_anime_seasons".into(),
        name: Some("Anime Years".into()),
        extra: vec![addon::ExtraDef {
            name: "genre".into(),
            is_required: true,
        }],
    };

    assert!(catalog_matches_kind(&addon, &seasons_series, "anime"));
    assert!(catalog_matches_kind(&addon, &seasons_movie, "anime"));
    assert_eq!(catalog_content_kind(&addon, &seasons_series), "anime");
    assert_eq!(catalog_content_kind(&addon, &seasons_movie), "anime");
    assert!(
        !catalog_matches_kind(&addon, &seasons_movie, "movie"),
        "catálogo identificado como anime não deve aparecer em Filmes"
    );
    assert!(
        !catalog_matches_kind(&addon, &seasons_series, "series"),
        "catálogo identificado como anime não deve aparecer em Séries"
    );
    assert!(
        !seasons_series.requires_extra(),
        "estação opcional não deve bloquear a Home"
    );
    assert!(
        !seasons_series.supports_skip(),
        "manifesto não declara paginação para Anime Seasons"
    );
    let paged_catalog = CatalogDef {
        kind: "series".into(),
        id: "paged".into(),
        name: Some("Catálogo paginado".into()),
        extra: vec![addon::ExtraDef {
            name: "skip".into(),
            is_required: false,
        }],
    };
    assert!(
        paged_catalog.supports_skip(),
        "skip declarado deve habilitar paginação"
    );
    assert!(
        archive.requires_extra(),
        "ano obrigatório não deve ser consultado sem filtro"
    );
    assert!(catalog_matches_kind(&addon, &archive, "anime"));
}

#[test]
fn animestream_catalogs_are_included_in_anime_home_without_showing_search_only_catalogs() {
    let addon = Installed {
        transport_url: "https://animestream-addon.keypop3750.workers.dev/manifest.json".into(),
        manifest: addon::Manifest {
            id: "community.animestream".into(),
            version: "1.6.0".into(),
            name: "AnimeStream".into(),
            description: None,
            logo: None,
            types: vec!["anime".into(), "series".into(), "movie".into()],
            id_prefixes: Some(vec!["tt".into(), "kitsu".into(), "mal".into()]),
            resources: vec![addon::Resource::Name("catalog".into())],
            catalogs: vec![],
        },
    };
    for (id, kind) in [
        ("anime-top-rated", "anime"),
        ("anime-season-releases", "anime"),
        ("anime-airing", "anime"),
        ("anime-movies", "anime"),
    ] {
        let catalog = CatalogDef {
            kind: kind.into(),
            id: id.into(),
            name: Some(id.replace("anime-", "")),
            extra: vec![
                addon::ExtraDef {
                    name: "genre".into(),
                    is_required: false,
                },
                addon::ExtraDef {
                    name: "skip".into(),
                    is_required: false,
                },
            ],
        };
        assert!(catalog_matches_kind(&addon, &catalog, "anime"));
        assert!(!catalog.requires_extra());
        assert!(catalog.supports_skip());
    }

    for (id, kind) in [
        ("anime-series-search", "series"),
        ("anime-movies-search", "movie"),
    ] {
        let catalog = CatalogDef {
            kind: kind.into(),
            id: id.into(),
            name: Some("Anime search".into()),
            extra: vec![addon::ExtraDef {
                name: "search".into(),
                is_required: true,
            }],
        };
        assert!(catalog_matches_kind(&addon, &catalog, "anime"));
        assert!(catalog.requires_extra());
    }
}

#[test]
fn anime_page_does_not_include_unrelated_series_catalogs() {
    let addon = Installed {
        transport_url: "https://catalog.example/manifest.json".into(),
        manifest: addon::Manifest {
            id: "catalog.series".into(),
            version: "1".into(),
            name: "Series Catalog".into(),
            description: None,
            logo: None,
            types: vec!["series".into()],
            id_prefixes: None,
            resources: vec![],
            catalogs: vec![],
        },
    };
    let catalog = CatalogDef {
        kind: "series".into(),
        id: "popular".into(),
        name: Some("Mais populares".into()),
        extra: vec![],
    };
    assert!(!catalog_matches_kind(&addon, &catalog, "anime"));
    assert!(
        catalog_matches_kind(&addon, &catalog, "series"),
        "catálogo comum de séries deve continuar visível em Séries"
    );
}

#[test]
fn normalizes_install_urls() {
    assert_eq!(
        normalize_url("stremio://addon.example/manifest.json").unwrap(),
        "https://addon.example/manifest.json"
    );
    assert_eq!(
        normalize_url("https://a.example/").unwrap(),
        "https://a.example/manifest.json"
    );
    assert!(normalize_url("ftp://x").is_err());
    assert_eq!(
        normalize_url("https://a.example?token=abc").unwrap(),
        "https://a.example/manifest.json?token=abc"
    );
    assert_eq!(
        normalize_url("https://a.example/manifest.json?token=abc").unwrap(),
        "https://a.example/manifest.json?token=abc"
    );
    assert_eq!(
        normalize_url("https://a.example/addon/manifest.json#ignored").unwrap(),
        "https://a.example/addon/manifest.json"
    );
    assert!(normalize_url("https://user:pass@a.example").is_err());
    assert!(normalize_url("https://a.example/manifest.json?token=abc").is_ok());
    assert!(normalize_url(&"x".repeat(2049)).is_err());
}

#[test]
fn literal_checks_cover_mapped_ipv6() {
    assert!(!addon::literal_host_is_public(
        "http://[::ffff:127.0.0.1]/x"
    ));
    assert!(!addon::literal_host_is_public(
        "http://[::ffff:192.168.0.1]/x"
    ));
    assert!(!addon::literal_host_is_public("http://localhost/x"));
    assert!(!addon::literal_host_is_public("http://127.0.0.1/x"));
    assert!(addon::literal_host_is_public("http://93.184.216.34/x"));
}

#[test]
fn converts_srt_to_vtt() {
    let vtt = srt_to_vtt("1\n00:00:01,000 --> 00:00:02,500\nOlá\n");
    assert!(vtt.starts_with("WEBVTT"));
    assert!(vtt.contains("00:00:01.000 --> 00:00:02.500"));
}

#[test]
fn external_links_must_be_web_urls() {
    let mut bad = json!({ "externalUrl": "javascript:alert(1)" });
    annotate(&mut bad, "A");
    assert!(bad["externalUrl"].is_null());

    let mut good = json!({ "externalUrl": "https://x.example/a" });
    annotate(&mut good, "A");
    assert_eq!(good["externalUrl"], "https://x.example/a");
}

#[test]
fn stream_urls_require_a_valid_http_authority_but_keep_local_sources() {
    assert!(is_app_url("https://cdn.example/video.m3u8?token=a"));
    assert!(is_app_url("http://192.168.1.20:8080/video.mp4"));
    assert!(is_app_url("http://127.0.0.1:9000/stream/token"));
    assert!(is_app_url(
        "magnet:?xt=urn:btih:0123456789012345678901234567890123456789"
    ));
    assert!(!is_app_url("https:///missing-host/video.mp4"));
    assert!(!is_app_url("http://"));
    assert!(!is_app_url("file:///video.mp4"));
    assert!(!is_app_url("javascript:alert(1)"));
}

#[test]
fn malformed_stream_urls_are_removed_without_rejecting_lan_urls() {
    let mut malformed = json!({ "url": "https:///missing-host/video.mp4" });
    annotate(&mut malformed, "A");
    assert!(malformed.get("url").is_none());

    let mut lan = json!({ "url": "http://192.168.1.20:8080/video.mp4" });
    annotate(&mut lan, "A");
    assert_eq!(lan["url"], "http://192.168.1.20:8080/video.mp4");
}

#[test]
fn youtube_trailers_become_links_only_for_valid_ids() {
    let mut ok = json!({ "ytId": "abc-_1" });
    annotate(&mut ok, "A");
    assert_eq!(ok["externalUrl"], "https://www.youtube.com/watch?v=abc-_1");

    let mut bad = json!({ "ytId": "a/b" });
    annotate(&mut bad, "A");
    assert!(bad["externalUrl"].is_null());
}

#[test]
fn merge_fills_only_empty_fields() {
    let mut base = json!({ "name": "A", "poster": "", "genres": [] });
    let extra = json!({ "name": "B", "poster": "p.jpg", "genres": ["x"] });
    merge_missing(&mut base, &extra);
    assert_eq!(base["name"], "A");
    assert_eq!(base["poster"], "p.jpg");
    assert_eq!(base["genres"][0], "x");
}

