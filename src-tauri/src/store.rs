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

        let error = save(&path, &[]).unwrap_err();
        assert_eq!(std::fs::read(&sentinel).unwrap(), b"original");
        assert!(path.is_dir());

        // NamedTempFile deve remover o temporário quando persist() falha.
        assert_eq!(std::fs::read_dir(&dir).unwrap().count(), 1);
        assert!(error.kind() != io::ErrorKind::NotFound);

        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn corrupt_store_is_moved_to_backup_after_a_successful_read_attempt() {
        let dir = test_dir("corrupt");
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("addons.json");
        std::fs::write(&path, b"{ isso nao e json").unwrap();

        assert!(load(&path).unwrap().is_empty());
        assert!(!path.exists(), "o arquivo corrompido deveria ter sido movido");
        let backup = dir.join("addons.json.corrupt");
        assert_eq!(std::fs::read(&backup).unwrap(), b"{ isso nao e json");

        std::fs::remove_dir_all(&dir).unwrap();
    }
}
