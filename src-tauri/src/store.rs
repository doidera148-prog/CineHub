//! Persistência local dos addons instalados e das preferências da Home.

use std::io::{self, Read};
use std::path::Path;

use serde::{Deserialize, Serialize};

use crate::addon::Installed;

/// Limites das preferências para impedir arquivos ou snapshots excessivos.
pub const MAX_HOME_PREFERENCE_ROWS: usize = 256;
const MAX_HOME_PREFERENCES_BYTES: usize = 32 * 1024;

/// Preferências de uma fileira de catálogo. A identidade nunca depende do título.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct HomeRowPreference {
    pub id: String,
    #[serde(default)]
    pub hidden: bool,
    #[serde(default)]
    pub title: Option<String>,
    #[serde(default)]
    pub order: u16,
}

/// Preferências locais da Home, compartilhadas pela instalação atual.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq, Eq)]
#[serde(default)]
pub struct HomePreferences {
    pub rows: Vec<HomeRowPreference>,
}

/// Valida dados também na fronteira Rust; a UI não é uma fonte confiável.
pub fn validate_home_preferences(preferences: &HomePreferences) -> io::Result<()> {
    if preferences.rows.len() > MAX_HOME_PREFERENCE_ROWS {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "quantidade de fileiras excede o limite",
        ));
    }
    let mut ids = std::collections::HashSet::with_capacity(preferences.rows.len());
    for row in &preferences.rows {
        if row.id.is_empty()
            || row.id.len() > 256
            || row.id.chars().any(char::is_control)
            || !ids.insert(row.id.as_str())
        {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "identificador de fileira inválido ou duplicado",
            ));
        }
        if row
            .title
            .as_ref()
            .is_some_and(|title| title.chars().count() > 100 || title.chars().any(char::is_control))
        {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "nome personalizado de fileira inválido",
            ));
        }
    }
    let bytes = serde_json::to_vec(preferences).map_err(io::Error::other)?;
    if bytes.len() > MAX_HOME_PREFERENCES_BYTES {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "preferências da Home excedem 32 KiB",
        ));
    }
    Ok(())
}

/// Carrega as preferências da Home; somente arquivo ausente equivale ao padrão.
pub fn load_home_preferences(path: &Path) -> io::Result<HomePreferences> {
    let file = match std::fs::File::open(path) {
        Ok(file) => file,
        Err(error) if error.kind() == io::ErrorKind::NotFound => {
            return Ok(HomePreferences::default());
        }
        Err(error) => return Err(error),
    };
    let mut text = String::new();
    file.take((MAX_HOME_PREFERENCES_BYTES + 1) as u64)
        .read_to_string(&mut text)?;
    if text.len() > MAX_HOME_PREFERENCES_BYTES {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "arquivo de preferências da Home excede 32 KiB",
        ));
    }
    let preferences: HomePreferences = serde_json::from_str(&text).map_err(io::Error::other)?;
    validate_home_preferences(&preferences)?;
    Ok(preferences)
}

/// Persiste as preferências em substituição atômica, sem deixar JSON parcial.
pub fn save_home_preferences(path: &Path, preferences: &HomePreferences) -> io::Result<()> {
    use std::io::Write;

    validate_home_preferences(preferences)?;
    let parent = path
        .parent()
        .filter(|parent| !parent.as_os_str().is_empty())
        .unwrap_or_else(|| Path::new("."));
    std::fs::create_dir_all(parent)?;
    let bytes = serde_json::to_vec_pretty(preferences).map_err(io::Error::other)?;
    let mut temporary = tempfile::NamedTempFile::new_in(parent)?;
    temporary.write_all(&bytes)?;
    temporary.as_file().sync_all()?;
    temporary
        .persist(path)
        .map(|_| ())
        .map_err(|error| error.error)
}

/// Lê a lista salva sem confundir falhas de I/O com um arquivo inexistente.
/// Erros de leitura ou de backup são propagados para impedir que o estado vazio
/// seja salvo por cima de dados que ainda podem ser recuperados.
pub fn load(path: &Path) -> io::Result<Vec<Installed>> {
    let text = match std::fs::read_to_string(path) {
        Ok(text) => text,
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(Vec::new()),
        Err(error) => return Err(error),
    };

    match serde_json::from_str(&text) {
        Ok(list) => Ok(list),
        Err(parse_error) => {
            let backup = path.with_extension("json.corrupt");
            if backup.exists() {
                return Err(io::Error::new(
                    io::ErrorKind::AlreadyExists,
                    format!(
                        "addons.json está corrompido e o backup {} já existe; arquivo original preservado ({parse_error})",
                        backup.display()
                    ),
                ));
            }
            std::fs::rename(path, &backup)?;
            eprintln!(
                "aviso: addons.json corrompido ({parse_error}); cópia guardada em {}",
                backup.display()
            );
            Ok(Vec::new())
        }
    }
}

/// Persiste um snapshot completo sem expor um arquivo parcialmente gravado.
///
/// NamedTempFile cria o temporário no mesmo diretório do destino, condição necessária
/// para que persist() faça a substituição por rename atômico no mesmo volume. Ao contrário
/// de std::fs::rename no Windows, persist() substitui um destino existente.
pub fn save(path: &Path, list: &[Installed]) -> io::Result<()> {
    use std::io::Write;

    let parent = path
        .parent()
        .filter(|parent| !parent.as_os_str().is_empty())
        .unwrap_or_else(|| Path::new("."));
    std::fs::create_dir_all(parent)?;

    let bytes = serde_json::to_vec_pretty(list).map_err(io::Error::other)?;
    let mut temporary = tempfile::NamedTempFile::new_in(parent)?;
    temporary.write_all(&bytes)?;
    temporary.as_file().sync_all()?;

    temporary
        .persist(path)
        .map(|_| ())
        .map_err(|error| error.error)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn test_dir(label: &str) -> std::path::PathBuf {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        std::env::temp_dir().join(format!(
            "cinehub-store-{label}-{}-{nanos}",
            std::process::id()
        ))
    }

    #[test]
    fn home_preferences_round_trip_atomically() {
        let dir = test_dir("home-preferences");
        let path = dir.join("home_preferences.json");
        let preferences = HomePreferences {
            rows: vec![HomeRowPreference {
                id: "catalog:cinemeta:movie:popular".into(),
                hidden: true,
                title: Some("Meus filmes".into()),
                order: 2,
            }],
        };
        save_home_preferences(&path, &preferences).unwrap();
        assert_eq!(load_home_preferences(&path).unwrap(), preferences);
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn missing_home_preferences_use_defaults() {
        let dir = test_dir("home-preferences-missing");
        assert_eq!(
            load_home_preferences(&dir.join("home_preferences.json")).unwrap(),
            HomePreferences::default()
        );
    }

    #[test]
    fn oversized_home_preferences_are_rejected_without_unbounded_read() {
        let dir = test_dir("home-preferences-oversized");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("home_preferences.json");
        std::fs::write(&path, vec![b' '; MAX_HOME_PREFERENCES_BYTES + 1]).unwrap();

        assert_eq!(
            load_home_preferences(&path).unwrap_err().kind(),
            io::ErrorKind::InvalidData
        );
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn invalid_home_preferences_are_rejected() {
        let duplicate = HomePreferences {
            rows: vec![
                HomeRowPreference {
                    id: "same".into(),
                    hidden: false,
                    title: None,
                    order: 0,
                },
                HomeRowPreference {
                    id: "same".into(),
                    hidden: false,
                    title: None,
                    order: 1,
                },
            ],
        };
        assert_eq!(
            validate_home_preferences(&duplicate).unwrap_err().kind(),
            io::ErrorKind::InvalidInput
        );
        let invalid_title = HomePreferences {
            rows: vec![HomeRowPreference {
                id: "valid".into(),
                hidden: false,
                title: Some("nome\ninválido".into()),
                order: 0,
            }],
        };
        assert_eq!(
            validate_home_preferences(&invalid_title)
                .unwrap_err()
                .kind(),
            io::ErrorKind::InvalidInput
        );
    }

    #[test]
    fn missing_store_file_is_the_only_read_case_that_defaults_to_empty() {
        let dir = test_dir("missing");
        let path = dir.join("addons.json");
        assert!(load(&path).unwrap().is_empty());
    }

    #[cfg(unix)]
    #[test]
    fn read_io_error_is_propagated_instead_of_becoming_empty_state() {
        let dir = test_dir("read-error");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("addons.json");
        std::fs::create_dir(&path).unwrap();

        let error = load(&path).unwrap_err();
        assert_eq!(error.kind(), io::ErrorKind::IsADirectory);
        assert!(path.is_dir(), "the unreadable original must be preserved");

        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn corrupt_store_is_preserved_when_backup_name_already_exists() {
        let dir = test_dir("backup-conflict");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("addons.json");
        let backup = dir.join("addons.json.corrupt");
        std::fs::write(&path, b"{ broken").unwrap();
        std::fs::write(&backup, b"previous backup").unwrap();

        let error = load(&path).unwrap_err();
        assert_eq!(error.kind(), io::ErrorKind::AlreadyExists);
        assert_eq!(std::fs::read(&path).unwrap(), b"{ broken");
        assert_eq!(std::fs::read(&backup).unwrap(), b"previous backup");

        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn save_atomically_replaces_an_existing_store() {
        let dir = test_dir("replace");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("addons.json");

        std::fs::write(&path, b"old invalid contents").unwrap();
        save(&path, &[]).expect("substitui o arquivo existente");
        assert!(load(&path).unwrap().is_empty());

        // A segunda gravação também deve substituir o destino no Windows.
        save(&path, &[]).expect("substitui o arquivo pela segunda vez");
        assert!(load(&path).unwrap().is_empty());

        let entries = std::fs::read_dir(&dir).unwrap().count();
        assert_eq!(entries, 1, "temporários não devem permanecer no diretório");
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn failed_replace_preserves_the_original_destination() {
        let dir = test_dir("failed-replace");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("addons.json");
        std::fs::create_dir(&path).unwrap();
        let sentinel = path.join("preserve-me");
        std::fs::write(&sentinel, b"original").unwrap();

        let _error = save(&path, &[]).unwrap_err();
        assert_eq!(std::fs::read(&sentinel).unwrap(), b"original");
        assert!(path.is_dir());

        // NamedTempFile deve remover o temporário quando persist() falha.
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);

        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn corrupt_store_is_moved_to_backup_after_a_successful_read_attempt() {
        let dir = test_dir("corrupt");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("addons.json");
        std::fs::write(&path, b"{ isso nao e json").unwrap();

        assert!(load(&path).unwrap().is_empty());
        assert!(
            !path.exists(),
            "o arquivo corrompido deveria ter sido movido"
        );
        let backup = dir.join("addons.json.corrupt");
        assert_eq!(std::fs::read(&backup).unwrap(), b"{ isso nao e json");

        std::fs::remove_dir_all(&dir).unwrap();
    }
}
