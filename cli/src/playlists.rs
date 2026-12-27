use crate::{
    catalog::Song,
    media::{directory, filename, Config},
};
use anyhow::Result;
use std::{
    collections::{BTreeMap, HashMap, HashSet},
    fs,
    path::Path,
};

pub struct Playlist {
    pub name: String,
    pub tracks: Vec<Song>,
}

// Only reference audio already indexed under the configured music folder.
// Preserve the order in the playlist, including repeated songs.
pub fn scan(root: &Path, library: &[Song]) -> Vec<Playlist> {
    let mut folders: BTreeMap<_, Vec<Song>> = BTreeMap::new();
    let mut files = HashMap::new();
    for song in library {
        let Some(path) = song.file.as_ref() else {
            continue;
        };
        if let Ok(full) = path.canonicalize() {
            files.insert(full, song);
        }
        if let Ok(relative) = path.strip_prefix(root) {
            if let Some(parent) = relative.parent().filter(|p| !p.as_os_str().is_empty()) {
                folders
                    .entry(parent.display().to_string())
                    .or_default()
                    .push(song.clone());
            }
        }
    }
    let mut lists = Vec::new();
    let mut managed = HashSet::new();
    for entry in walkdir::WalkDir::new(root).into_iter().flatten() {
        let path = entry.path();
        if !entry.file_type().is_file()
            || !path.extension().is_some_and(|ext| {
                ext.eq_ignore_ascii_case("m3u") || ext.eq_ignore_ascii_case("m3u8")
            })
        {
            continue;
        }
        let Ok(data) = fs::read_to_string(path) else {
            continue;
        };
        if data.starts_with("#EXTM3U\n#OPENTUNES\n") {
            if let Some(folder) = path.parent().and_then(|p| p.strip_prefix(root).ok()) {
                managed.insert(folder.display().to_string());
            }
        }
        let tracks: Vec<_> = data
            .trim_start_matches('\u{feff}')
            .lines()
            .map(str::trim)
            .filter(|line| !line.is_empty() && !line.starts_with('#') && !line.contains("://"))
            .filter_map(|line| {
                let full = path.parent()?.join(line).canonicalize().ok()?;
                files.get(&full).copied().cloned()
            })
            .collect();
        if !tracks.is_empty() {
            lists.push(Playlist {
                name: path
                    .file_stem()
                    .unwrap_or_default()
                    .to_string_lossy()
                    .into_owned(),
                tracks,
            });
        }
    }
    folders.retain(|folder, _| !managed.contains(folder));
    lists.extend(
        folders
            .into_iter()
            .map(|(name, tracks)| Playlist { name, tracks }),
    );
    lists.sort_by_cached_key(|p| p.name.to_lowercase());
    lists
}

fn sanitize_folder(raw: &str, max_length: usize) -> String {
    let mut out = String::with_capacity(raw.len());
    for ch in raw.trim().chars() {
        if matches!(ch, '/' | '\\' | ':' | '*' | '?' | '"' | '<' | '>' | '|') || ch.is_control() {
            out.push('_');
        } else if ch == '\t' {
            out.push(' ');
        } else {
            out.push(ch);
        }
    }
    let collapsed_ws = out.split_whitespace().collect::<Vec<_>>().join(" ");
    let mut collapsed = String::with_capacity(collapsed_ws.len());
    let mut prev_underscore = false;
    for ch in collapsed_ws.chars() {
        if ch == '_' {
            if !prev_underscore {
                collapsed.push('_');
            }
            prev_underscore = true;
        } else {
            prev_underscore = false;
            collapsed.push(ch);
        }
    }
    let mut cleaned = collapsed
        .trim()
        .trim_end_matches(['.', ' '])
        .chars()
        .take(max_length)
        .collect::<String>();
    cleaned = cleaned.trim_end_matches(['.', ' ']).to_owned();
    let upper = cleaned.to_ascii_uppercase();
    let stem = upper.split('.').next().unwrap_or(&upper);
    if matches!(
        stem,
        "CON"
            | "PRN"
            | "AUX"
            | "NUL"
            | "COM1"
            | "COM2"
            | "COM3"
            | "COM4"
            | "COM5"
            | "COM6"
            | "COM7"
            | "COM8"
            | "COM9"
            | "LPT1"
            | "LPT2"
            | "LPT3"
            | "LPT4"
            | "LPT5"
            | "LPT6"
            | "LPT7"
            | "LPT8"
            | "LPT9"
    ) {
        cleaned.push_str("_playlist");
    }
    if cleaned.is_empty() {
        "Playlist".to_owned()
    } else {
        cleaned
    }
}

// Write the complete order first. A resumed batch fills missing files without
// shifting later entries or treating two recordings with the same title as one.
pub fn prepare(c: &Config, songs: &mut [Song]) -> Result<()> {
    let Some(first) = songs.first() else {
        return Ok(());
    };
    if songs.len() == 1 && first.collection_id.is_empty() {
        return Ok(());
    }
    let raw_name = if first.collection.is_empty() {
        format!("{} and {} more", first.title, songs.len() - 1)
    } else {
        first.collection.clone()
    };
    let name = sanitize_folder(&raw_name, 96);
    let folder = name.clone();
    let mut body = String::from("#EXTM3U\n#OPENTUNES\n");
    for (index, s) in songs.iter_mut().enumerate() {
        s.folder = folder.clone();
        s.number = index + 1;
        let info = format!("{} - {}", s.artist, s.title).replace(['\r', '\n'], " ");
        body.push_str(&format!(
            "#EXTINF:{},{info}\n./{}.{}\n",
            s.seconds,
            filename(s),
            c.format
        ));
    }
    let dir = directory(c, &songs[0])?;
    fs::create_dir_all(&dir)?;
    let path = dir.join(format!("{name}.m3u8"));
    if path.exists() {
        let old = fs::read_to_string(&path)?;
        if old == body {
            return Ok(());
        }
        anyhow::ensure!(
            old.starts_with("#EXTM3U\n#OPENTUNES\n"),
            "Existing external playlist at {}",
            path.display()
        );
    }
    let temp = tempfile::NamedTempFile::new_in(&dir)?;
    fs::write(temp.path(), body)?;
    temp.persist(path)?;
    Ok(())
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn large_batch_and_duplicate_recordings_are_preserved() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let c = Config {
            dir: dir.path().to_owned(),
            ..Default::default()
        };
        let mut songs = vec![
            Song {
                title: "Track".into(),
                artist: "Ada".into(),
                collection: "Mix".into(),
                video: "https://www.youtube.com/watch?v=abcdefghijk".into(),
                ..Default::default()
            };
            1200
        ];
        prepare(&c, &mut songs)?;
        let folder = directory(&c, &songs[0])?;
        let manifest = fs::read_to_string(folder.join("Mix.m3u8"))?;
        assert_eq!(
            manifest.lines().filter(|s| s.starts_with("./")).count(),
            1200
        );
        assert_ne!(filename(&songs[0]), filename(&songs[1]));
        assert!(manifest.contains("1200 - Ada - Track [abcdefghijk]"));
        Ok(())
    }
    #[test]
    fn only_downloaded_tracks_load_in_playlist_order() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let c = Config {
            dir: dir.path().to_owned(),
            ..Default::default()
        };
        let mut songs = ["Z", "Missing", "A"].map(|title| Song {
            title: title.into(),
            artist: "Ada".into(),
            collection: "Morning".into(),
            ..Default::default()
        });
        prepare(&c, &mut songs)?;
        prepare(&c, &mut songs)?;
        for i in [0, 2] {
            fs::write(
                directory(&c, &songs[i])?.join(format!("{}.mp3", filename(&songs[i]))),
                [],
            )?;
        }
        let library = crate::media::scan(&c.dir);
        let lists = scan(&c.dir, &library);
        assert_eq!(lists.len(), 1);
        assert_eq!(lists[0].name, "Morning");
        assert_eq!(lists[0].tracks.len(), 2);
        assert!(lists[0].tracks[0].title.contains("Z"));
        assert_eq!(library.len(), 2);
        Ok(())
    }
    #[test]
    fn playlist_saves_directly_under_music_dir_without_id_suffix() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let c = Config {
            dir: dir.path().to_owned(),
            ..Default::default()
        };
        let mut songs = [Song {
            title: "Song".into(),
            artist: "Artist".into(),
            collection: "My: Mix?".into(),
            collection_id: "PLJZVo5pf0RrwZVCEbVPIPzq6UfCinnNuF".into(),
            video: "https://www.youtube.com/watch?v=abcdefghijk".into(),
            ..Default::default()
        }];
        prepare(&c, &mut songs)?;
        assert_eq!(songs[0].folder, "My_ Mix_");
        let folder = directory(&c, &songs[0])?;
        assert_eq!(folder, dir.path().join("My_ Mix_"));
        assert!(folder.join("My_ Mix_.m3u8").is_file());
        Ok(())
    }
}
