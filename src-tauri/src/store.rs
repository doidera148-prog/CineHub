//! Persistência dos addons instalados em um arquivo JSON.

use std::io;
use std::path::Path;

use crate::addon::Installed;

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

pub fn save(path: &Path, list: &[Installed]) -> io::Result<()> {
    use std::io::Write;
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir)?;
    }
    let bytes = serde_json::to_vec_pretty(list).map_err(io::Error::other)?;
    // Grava em um arquivo temporário, força a gravação no disco e troca de uma vez:
    // uma falha no meio (inclusive queda de energia) não corrompe a lista.
    let tmp = path.with_extension("json.tmp");
    {
        let mut file = std::fs::File::create(&tmp)?;
        file.write_all(&bytes)?;
        file.sync_all()?;
    }
    std::fs::rename(&tmp, path)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn missing_store_file_is_the_only_read_case_that_defaults_to_empty() {
        let dir = std::env::temp_dir().join(format!(
            "cinehub-store-missing-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
        let path = dir.join("addons.json");
        assert!(load(&path).unwrap().is_empty());
    }

    #[cfg(unix)]
    #[test]
    fn read_io_error_is_propagated_instead_of_becoming_empty_state() {
        let dir = std::env::temp_dir().join(format!(
            "cinehub-store-read-error-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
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
        let dir = std::env::temp_dir().join(format!(
            "cinehub-store-backup-conflict-{}-{}",
            std::process::id(),
            std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap()
                .as_nanos()
        ));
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
    fn save_is_atomic_and_leaves_no_temp_file() {
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_nanos();
        let dir =
            std::env::temp_dir().join(format!("cinehub-store-{}-{nanos}", std::process::id()));
        let path = dir.join("addons.json");

        save(&path, &[]).expect("grava a lista");
        assert!(path.exists());
        assert!(
            !dir.join("addons.json.tmp").exists(),
            "arquivo temporário não foi removido"
        );
        assert!(load(&path).unwrap().is_empty());

        // Um arquivo corrompido não derruba o app: a lista volta vazia e o conteúdo é guardado.
        std::fs::write(&path, b"{ isso nao e json").unwrap();
        assert!(load(&path).unwrap().is_empty());
        assert!(
            !path.exists(),
            "o arquivo corrompido deveria ter sido movido"
        );
        let backup = dir.join("addons.json.corrupt");
        assert_eq!(std::fs::read(&backup).unwrap(), b"{ isso nao e json");

        std::fs::remove_dir_all(&dir).ok();
    }
}
