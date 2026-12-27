use crate::catalog::{download_source, get, output, Song};
use anyhow::{ensure, Context, Result};
use lofty::{
    config::WriteOptions,
    picture::{Picture, PictureType},
    prelude::*,
    tag::Tag,
};
use serde::{Deserialize, Serialize};
use std::{
    fs,
    io::Cursor,
    path::{Path, PathBuf},
    process::Command,
};

pub const THEMES: [&str; 8] = [
    "Aurora",
    "Ember",
    "Lagoon",
    "Sakura",
    "Phosphor",
    "Daybreak",
    "Ultraviolet",
    "Glacier",
];
pub const FORMATS: [&str; 5] = ["mp3", "flac", "opus", "wav", "m4a"];
pub const RATES: [u32; 4] = [128, 192, 256, 320];
#[derive(Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct Config {
    pub dir: PathBuf,
    pub format: String,
    pub rate: u32,
    pub lyrics: bool,
    pub lrc: bool,
    pub volume: u8,
    pub workers: usize,
    pub autoplay: bool,
    pub theme: usize,
    pub history: Vec<Song>,
    pub recent: Vec<Song>,
    pub queries: Vec<String>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub held_downloads: Vec<Song>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub failed_downloads: Vec<Song>,
}
impl Default for Config {
    fn default() -> Self {
        Self {
            dir: home().join("Music/OpenTunes"),
            format: "mp3".into(),
            rate: 320,
            lyrics: true,
            lrc: true,
            volume: 75,
            workers: 2,
            autoplay: true,
            theme: 0,
            history: vec![],
            recent: vec![],
            queries: vec![],
            held_downloads: vec![],
            failed_downloads: vec![],
        }
    }
}
fn home() -> PathBuf {
    std::env::var_os("HOME")
        .or_else(|| std::env::var_os("USERPROFILE"))
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from("."))
}
impl Config {
    pub fn format_label(&self) -> String {
        if self.format == "mp3" {
            format!("MP3 {} kbps", self.rate)
        } else {
            self.format.to_uppercase()
        }
    }
    pub fn settings_count(&self) -> usize {
        8 + usize::from(self.format == "mp3")
    }

    fn path() -> PathBuf {
        std::env::var_os("OPENTUNES_CONFIG")
            .map(PathBuf::from)
            .unwrap_or_else(|| home().join(".config/opentunes/terminal.json"))
    }
    pub fn load() -> Result<Self> {
        let path = Self::path();
        if !path.exists() {
            return Ok(Self::default());
        }
        let c: Self = serde_json::from_slice(&fs::read(&path)?)
            .with_context(|| format!("Invalid {}", path.display()))?;
        ensure!(
            FORMATS.contains(&c.format.as_str())
                && RATES.contains(&c.rate)
                && (1..=5).contains(&c.workers)
                && c.volume <= 100
                && c.theme < THEMES.len(),
            "Invalid settings in {}",
            path.display()
        );
        Ok(c)
    }
    pub fn save(&self) -> Result<()> {
        let path = Self::path();
        let parent = path.parent().unwrap();
        fs::create_dir_all(parent)?;
        let tmp = tempfile::NamedTempFile::new_in(parent)?;
        fs::write(tmp.path(), serde_json::to_vec_pretty(self)?)?;
        tmp.persist(path)?;
        Ok(())
    }
}
fn tag_id(tag: &Tag) -> Option<&str> {
    tag.get_locators(&ItemKey::AudioSourceUrl)
        .next()
        .or_else(|| {
            tag.get_string(&ItemKey::Comment)?
                .lines()
                .next()?
                .strip_prefix("Source ")
        })?
        .strip_prefix("https://www.youtube.com/watch?v=")
        .filter(|id| crate::catalog::valid_id(id))
}

pub fn original_url(s: &Song) -> Option<String> {
    let path = s.file.as_ref()?;
    let _parent = path.parent()?.file_name()?;
    let stem = path.file_stem()?.to_str()?;
    let (number, rest) = stem.split_once(" - ")?;
    number.parse::<usize>().ok()?;
    let id = rest.strip_suffix(']')?.rsplit_once(" [")?.1;
    if !crate::catalog::valid_id(id) || s.video.is_empty() {
        return None;
    }
    let url = format!("https://www.youtube.com/watch?v={id}");
    (url != s.video).then_some(url)
}

// Only retry a managed file when the generated destination round-trips
// to the path we scanned. Never infer a destination from arbitrary tags.
pub fn repair_request(s: &Song, c: &Config) -> Option<Song> {
    let path = s.file.as_ref()?;
    let video = original_url(s)?;
    if !crate::catalog::EXACT_UPLOADS.load(std::sync::atomic::Ordering::Relaxed)
        && path.is_file()
        && lofty::read_from_path(path).is_ok_and(|file| {
            file.tags().iter().any(|t| {
                t.get_string(&ItemKey::Comment).is_some_and(|v| {
                    v.lines()
                        .any(|l| l.strip_prefix("Matched for ") == Some(video.as_str()))
                })
            })
        })
    {
        return None;
    }
    let folder = path.parent()?.file_name()?.to_str()?;
    let (number, rest) = path.file_stem()?.to_str()?.split_once(" - ")?;
    let label = rest.rsplit_once(" [")?.0;
    let (artist, title) = label.split_once(" - ")?;
    let request = Song {
        file: None,
        video,
        number: number.parse().ok()?,
        folder: folder.into(),
        artist: artist.into(),
        title: title.into(),
        seconds: 0,
        art: format!(
            "https://i.ytimg.com/vi/{}/maxresdefault.jpg",
            original_url(s)?.split_once("v=")?.1
        ),
        ..Default::default()
    };
    let name = format!("{}.{}", filename(&request), c.format);
    let generated = directory(c, &request).ok()?.join(&name);
    let legacy = c.dir.join("Playlists").join(&request.folder).join(&name);
    (generated == *path || legacy == *path).then_some(request)
}

fn needs_repair(path: &Path, s: &Song) -> bool {
    let Some(id) = s.video.strip_prefix("https://www.youtube.com/watch?v=") else {
        return false;
    };
    if s.file.is_some() || !crate::catalog::valid_id(id) {
        return false;
    }
    lofty::read_from_path(path).is_ok_and(|file| {
        file.tags().iter().any(|t| {
            tag_id(t).is_some_and(|old| old != id)
                && (crate::catalog::EXACT_UPLOADS.load(std::sync::atomic::Ordering::Relaxed)
                    || !t.get_string(&ItemKey::Comment).is_some_and(|v| {
                        v.lines()
                            .any(|l| l.strip_prefix("Matched for ") == Some(&s.video))
                    }))
        })
    })
}
pub fn scan(dir: &Path) -> Vec<Song> {
    let mut songs = Vec::new();
    for entry in walkdir::WalkDir::new(dir).into_iter().flatten() {
        let path = entry.path();
        if !entry.file_type().is_file() || entry.file_name().to_string_lossy().starts_with('.') {
            continue;
        }
        let ext = path
            .extension()
            .unwrap_or_default()
            .to_string_lossy()
            .to_lowercase();
        if !FORMATS.contains(&ext.as_str()) && !matches!(ext.as_str(), "ogg" | "aac" | "webm") {
            continue;
        }
        let mut s = Song {
            title: path
                .file_stem()
                .unwrap_or_default()
                .to_string_lossy()
                .into_owned(),
            artist: "Local audio".into(),
            file: Some(path.to_owned()),
            ..Song::default()
        };
        if let Ok(file) = lofty::read_from_path(path) {
            s.seconds = file.properties().duration().as_secs();
            if let Some(tag) = file.primary_tag().or_else(|| file.first_tag()) {
                if let Some(id) = tag_id(tag) {
                    s.video = format!("https://www.youtube.com/watch?v={id}");
                    s.art = format!("https://i.ytimg.com/vi/{id}/maxresdefault.jpg");
                }
                if let Some(v) = tag.title() {
                    s.title = v.into_owned()
                }
                if let Some(v) = tag.artist() {
                    s.artist = v.into_owned()
                }
                if let Some(v) = tag.album() {
                    s.album = v.into_owned()
                }
            }
        }
        songs.push(s)
    }
    songs.sort_by_cached_key(|s| s.title.to_lowercase());
    songs
}
// History is a snapshot. Prefer a moved file, then a known online recording.
pub fn refresh_history(c: &mut Config, library: &[Song]) {
    let known: Vec<_> = c
        .recent
        .iter()
        .chain(&c.history)
        .filter(|s| s.file.is_none())
        .cloned()
        .collect();
    for rows in [&mut c.recent, &mut c.history] {
        let mut updated = Vec::new();
        for mut song in std::mem::take(rows) {
            if let Some(path) = &song.file {
                let matches = |candidate: &&Song| {
                    if !song.video.is_empty() && !candidate.video.is_empty() {
                        return song.video == candidate.video;
                    }
                    song.artist != "Local audio"
                        && song.matches_metadata(candidate)
                        && (song.album.is_empty()
                            || candidate.album.is_empty()
                            || song.album.eq_ignore_ascii_case(&candidate.album))
                };
                let online = known.iter().find(matches);
                if let Some(found) = library.iter().find(|s| s.file == song.file) {
                    song = found.clone();
                } else if !path.is_file() {
                    if let Some(found) = library.iter().find(matches) {
                        song = found.clone();
                    } else if song.artist == "Local audio" && song.video.is_empty() {
                        continue;
                    } else {
                        song.file = None;
                        if song.video.is_empty() {
                            if let Some(found) = online {
                                song = found.clone();
                            }
                        }
                    }
                }
                if song.art.is_empty() {
                    if let Some(found) = online {
                        song.art.clone_from(&found.art);
                    }
                }
            }
            if !updated.iter().any(|s| song.same_track(s)) {
                updated.push(song);
            }
        }
        *rows = updated;
    }
}

pub fn artwork(s: &Song) -> Result<Vec<u8>> {
    if let Some(path) = &s.file {
        if let Ok(file) = lofty::read_from_path(path) {
            let mut pictures = file.tags().iter().flat_map(|tag| tag.pictures());
            if let Some(picture) = pictures
                .clone()
                .find(|p| p.pic_type() == PictureType::CoverFront)
                .or_else(|| pictures.next())
            {
                if valid_art(picture.data()) {
                    return Ok(picture.data().to_vec());
                }
            }
        }
        for ext in ["jpg", "jpeg", "png", "webp"] {
            for img in [
                path.with_extension(ext),
                path.with_file_name(format!("cover.{ext}")),
                path.with_file_name(format!("folder.{ext}")),
                path.with_file_name(format!("Cover.{ext}")),
                path.with_file_name(format!("Folder.{ext}")),
            ] {
                if img
                    .metadata()
                    .is_ok_and(|meta| meta.is_file() && meta.len() <= 12_582_912)
                {
                    if let Ok(bytes) = fs::read(img) {
                        if valid_art(&bytes) {
                            return Ok(bytes);
                        }
                    }
                }
            }
        }
    }
    let id = s
        .video
        .strip_prefix("https://www.youtube.com/watch?v=")
        .filter(|v| crate::catalog::valid_id(v));
    let cache = id.map(|id| {
        std::env::var_os("XDG_CACHE_HOME")
            .map(PathBuf::from)
            .unwrap_or_else(|| home().join(".cache"))
            .join("opentunes/covers")
            .join(id)
    });
    if let Some(path) = &cache {
        if let Ok(bytes) = fs::read(path) {
            if valid_art(&bytes) {
                return Ok(bytes);
            }
        }
    }
    let mut urls = vec![];
    if s.art.starts_with("https://") {
        urls.push(s.art.clone());
    }
    if s.art.contains("1200x1200") {
        urls.push(s.art.replace("1200x1200", "600x600"));
    }
    if let Some(id) = id {
        for suffix in ["maxresdefault.jpg", "hqdefault.jpg", "mqdefault.jpg"] {
            let url = format!("https://i.ytimg.com/vi/{id}/{suffix}");
            if !urls.contains(&url) {
                urls.push(url);
            }
        }
    }
    if s.art.contains("300x300") {
        urls.push(s.art.replace("300x300", "100x100"));
    }
    for url in urls {
        if let Ok(bytes) = get(&url) {
            if !valid_art(&bytes) {
                continue;
            }
            if let Some(path) = &cache {
                let _ = save_art(path, &bytes);
            }
            return Ok(bytes);
        }
    }
    anyhow::bail!("No usable artwork")
}

fn valid_art(bytes: &[u8]) -> bool {
    bytes.len() <= 12_582_912 && image::load_from_memory(bytes).is_ok()
}
fn save_art(path: &Path, bytes: &[u8]) -> Result<()> {
    let dir = path.parent().context("No cover directory")?;
    fs::create_dir_all(dir)?;
    let tmp = tempfile::NamedTempFile::new_in(dir)?;
    fs::write(tmp.path(), bytes)?;
    tmp.persist(path)?;
    Ok(())
}
pub fn filename(s: &Song) -> String {
    let mut name = format!("{} - {}", s.artist, s.title);
    name = name.replace(|c: char| c.is_control() || "/\\:*?\"<>|".contains(c), "_");
    while name.len() > 225 {
        name.pop();
    }
    let name = name.trim_matches([' ', '.']);
    if s.number == 0 {
        return name.to_owned();
    }
    let id = s
        .video
        .strip_prefix("https://www.youtube.com/watch?v=")
        .filter(|id| {
            id.len() == 11
                && id
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
        })
        .unwrap_or_default();
    let mut name = name.to_owned();
    while name.len() > 205 {
        name.pop();
    }
    format!(
        "{:04} - {name}{}",
        s.number,
        if id.is_empty() {
            String::new()
        } else {
            format!(" [{id}]")
        }
    )
}
fn clean_lyric_query(artist: &str, title: &str) -> (String, String) {
    let clean_artist = artist
        .trim()
        .trim_end_matches(" - Topic")
        .split([',', '&'])
        .next()
        .unwrap_or("")
        .trim()
        .to_owned();
    let mut clean_title = title.trim().to_owned();
    for (open, close) in [('(', ')'), ('[', ']')] {
        while let Some(start) = clean_title.find(open) {
            let Some(rel_end) = clean_title[start + 1..].find(close) else {
                break;
            };
            let inner = clean_title[start + 1..start + 1 + rel_end]
                .trim()
                .to_ascii_lowercase();
            let drop_group = inner.starts_with("feat")
                || inner.starts_with("ft.")
                || inner.starts_with("ft ")
                || inner.contains("official")
                || inner.contains("audio")
                || inner.contains("lyric")
                || inner.contains("video")
                || inner.contains("visualizer");
            if drop_group {
                clean_title.replace_range(start..start + 1 + rel_end + 1, " ");
            } else {
                break;
            }
        }
    }
    let clean_title = clean_title.split_whitespace().collect::<Vec<_>>().join(" ");
    (clean_artist, clean_title)
}

pub fn fetch_lyrics(s: &Song) -> Option<(String, String)> {
    let (artist, title) = clean_lyric_query(&s.artist, &s.title);
    if artist.is_empty() || title.is_empty() {
        return None;
    }
    let url = format!(
        "https://lrclib.net/api/get?artist_name={}&track_name={}",
        urlencoding::encode(&artist),
        urlencoding::encode(&title)
    );
    let raw = output(Command::new("curl").args([
        "-q",
        "-fsSL",
        "--proto",
        "=https",
        "--connect-timeout",
        "3",
        "--max-time",
        "5",
        "--compressed",
        "-A",
        "OpenTunes/0.1",
        "--",
        &url,
    ]))
    .ok()?;
    let data: serde_json::Value = serde_json::from_slice(&raw).ok()?;
    Some((
        data["plainLyrics"].as_str().unwrap_or_default().into(),
        data["syncedLyrics"].as_str().unwrap_or_default().into(),
    ))
}

fn lyrics(s: &Song) -> Option<(String, String)> {
    fetch_lyrics(s).or_else(|| {
        let url = format!(
            "https://lrclib.net/api/get?artist_name={}&track_name={}",
            urlencoding::encode(&s.artist),
            urlencoding::encode(&s.title)
        );
        let data: serde_json::Value = serde_json::from_slice(&get(&url).ok()?).ok()?;
        Some((
            data["plainLyrics"].as_str().unwrap_or_default().into(),
            data["syncedLyrics"].as_str().unwrap_or_default().into(),
        ))
    })
}
pub fn directory(c: &Config, s: &Song) -> Result<PathBuf> {
    if s.folder.is_empty() {
        return Ok(c.dir.clone());
    }
    ensure!(
        Path::new(&s.folder).file_name() == Some(s.folder.as_ref()),
        "Invalid playlist name"
    );
    Ok(c.dir.join(&s.folder))
}
pub fn download(s: &Song, c: &Config, overwrite: bool) -> Result<String> {
    download_with_status(s, c, overwrite, |_| {})
}
pub fn download_with_status(
    s: &Song,
    c: &Config,
    overwrite: bool,
    report: impl Fn(&'static str),
) -> Result<String> {
    let dir = directory(c, s)?;
    fs::create_dir_all(&dir)?;
    let dest = dir.join(format!("{}.{}", filename(s), c.format));
    let repair = !overwrite && dest.is_file() && needs_repair(&dest, s);
    if dest.exists() && !overwrite && !repair {
        return Ok(format!("Already saved · {}", s.title));
    }
    report("Downloading");
    let ((tmp, audio), tagged) = download_source(s, |source, tagged| {
        report("Converting");
        let tmp = tempfile::Builder::new()
            .suffix(&format!(".{}", c.format))
            .tempfile_in(&dir)?;
        let codec = match c.format.as_str() {
            "mp3" => "libmp3lame",
            "opus" => "libopus",
            "m4a" => "aac",
            "flac" => "flac",
            "wav" => "pcm_s16le",
            _ => anyhow::bail!("Unknown format"),
        };
        let mut cmd = Command::new("ffmpeg");
        cmd.args([
            "-nostdin",
            "-loglevel",
            "error",
            "-y",
            "-i",
            source,
            "-map",
            "0:a:0",
            "-vn",
            "-c:a",
            codec,
        ]);
        if codec == "libopus" {
            cmd.args(["-ac", "2"]);
        }
        if codec == "libmp3lame" {
            cmd.args(["-b:a", &format!("{}k", c.rate)]);
        }
        output(cmd.arg(tmp.path()))?;
        let audio = lofty::read_from_path(tmp.path())?;
        if tagged.seconds > 0 && !tagged.video.is_empty() {
            let actual = audio.properties().duration().as_secs();
            if actual == 0 || actual.abs_diff(tagged.seconds) > 3 {
                anyhow::bail!("Downloaded duration does not match the recording");
            }
        }
        Ok((tmp, audio))
    })?;
    let requested = (!s.video.is_empty() && s.video != tagged.video).then_some(&s.video);
    let s = &tagged;
    report("Tagging");
    let mut tag = Tag::new(audio.primary_tag_type());
    tag.set_artist(s.artist.clone());
    tag.set_title(s.title.clone());
    tag.set_album(s.album.clone());
    if s.year > 0 {
        tag.set_year(s.year);
    }
    if !s.album_artist.is_empty() {
        tag.insert_text(ItemKey::AlbumArtist, s.album_artist.clone());
    }
    if s.number > 0 {
        tag.set_track(s.number as u32);
    }
    if !s.video.is_empty() {
        tag.insert(lofty::tag::TagItem::new(
            ItemKey::AudioSourceUrl,
            lofty::tag::ItemValue::Locator(s.video.clone()),
        ));
        let mut comment = format!("Source {}", s.video);
        if let Some(url) = requested {
            comment.push_str(&format!("\nMatched for {url}"));
        }
        tag.insert_text(ItemKey::Comment, comment);
    }
    if let Ok(mut picture) =
        artwork(s).and_then(|bytes| Ok(Picture::from_reader(&mut Cursor::new(bytes))?))
    {
        picture.set_pic_type(PictureType::CoverFront);
        tag.push_picture(picture);
    }
    let (plain, sync) = if c.lyrics {
        lyrics(s).unwrap_or_default()
    } else {
        Default::default()
    };
    if !plain.is_empty() {
        tag.insert_text(ItemKey::Lyrics, plain);
    }
    tag.save_to_path(tmp.path(), WriteOptions::default())?;
    if repair {
        // Keep the previous audio until the new recording has passed all checks.
        ensure!(
            needs_repair(&dest, s),
            "Destination changed while downloading"
        );
        let backup = tempfile::Builder::new()
            .prefix(".previous-")
            .suffix(&format!("-{}", dest.file_name().unwrap().to_string_lossy()))
            .tempfile_in(&dir)?;
        fs::copy(&dest, backup.path())?;
        backup.keep()?;
    }
    if overwrite || repair {
        tmp.persist(&dest)?;
    } else {
        tmp.persist_noclobber(&dest)?;
    }
    if c.lrc && !sync.is_empty() {
        let path = dest.with_extension("lrc");
        if overwrite || !path.exists() {
            fs::write(path, sync)?
        }
    }
    let label = if requested.is_some() {
        "Saved matched upload"
    } else if repair {
        "Repaired"
    } else {
        "Saved"
    };
    Ok(format!("{label} · {}", dest.display()))
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn invalid_sidecar_does_not_hide_valid_folder_art() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("test.opus");
        fs::write(path.with_extension("jpg"), b"invalid").unwrap();
        image::RgbImage::new(4, 4)
            .save(dir.path().join("cover.png"))
            .unwrap();
        let song = Song {
            file: Some(path),
            ..Default::default()
        };
        assert!(valid_art(&artwork(&song).unwrap()));
    }
    #[test]
    fn missing_history_relinks_or_recovers_online() {
        let dir = tempfile::tempdir().unwrap();
        let online = Song {
            title: "Borderline".into(),
            artist: "Tame Impala".into(),
            seconds: 237,
            art: "cover".into(),
            ..Default::default()
        };
        let stale = Song {
            file: Some(dir.path().join("missing.flac")),
            art: String::new(),
            ..online.clone()
        };
        let moved = Song {
            file: Some(dir.path().join("new.mp3")),
            ..online.clone()
        };
        let mut c = Config {
            recent: vec![stale.clone(), online.clone()],
            history: vec![stale],
            ..Default::default()
        };
        let mut relocated = c.clone();
        refresh_history(&mut relocated, std::slice::from_ref(&moved));
        assert_eq!(relocated.recent[0], moved);
        refresh_history(&mut c, &[]);
        assert_eq!(c.recent, vec![online.clone()]);
        assert_eq!(c.history, vec![online]);
    }
    #[test]
    fn retries_belong_to_an_individual_download() {
        use crate::catalog::ProviderError;
        let mut a = DownloadJob::from(Song::default());
        let mut b = DownloadJob::from(Song::default());
        for e in [
            ProviderError::Restricted,
            ProviderError::RateLimited,
            ProviderError::Verification,
        ] {
            assert!(!a.retry(&e.into()));
        }
        let e = ProviderError::Temporary.into();
        assert!(a.retry(&e));
        assert!(a.retry(&e));
        assert!(!a.retry(&e));
        assert!(b.retry(&e));
    }
    #[test]
    fn only_managed_mismatches_are_repaired() {
        let c = Config::default();
        for rel in [
            "List/0007 - Band - Song [abcdefghijk].mp3",
            "Playlists/List/0007 - Band - Song [abcdefghijk].mp3",
        ] {
            let mut s = Song {
                file: Some(c.dir.join(rel)),
                video: "https://www.youtube.com/watch?v=01234567890".into(),
                ..Default::default()
            };
            let request = repair_request(&s, &c).unwrap();
            assert_eq!(request.number, 7);
            assert_eq!(request.video, "https://www.youtube.com/watch?v=abcdefghijk");
            s.video = request.video;
            assert!(repair_request(&s, &c).is_none());
        }
    }
    #[test]
    fn repair_request_skips_already_matched_files() {
        let dir = tempfile::tempdir().unwrap();
        let c = Config {
            dir: dir.path().to_path_buf(),
            format: "flac".into(),
            ..Default::default()
        };
        let target = dir
            .path()
            .join("List/0007 - Band - Song [abcdefghijk].flac");
        fs::create_dir_all(target.parent().unwrap()).unwrap();
        let wav = dir.path().join("silent.wav");
        let samples = 8000u32;
        let mut bytes = b"RIFF".to_vec();
        bytes.extend((36 + samples * 2).to_le_bytes());
        bytes.extend(b"WAVEfmt \x10\0\0\0\x01\0\x01\0");
        bytes.extend(8000u32.to_le_bytes());
        bytes.extend(16000u32.to_le_bytes());
        bytes.extend(b"\x02\0\x10\0data");
        bytes.extend((samples * 2).to_le_bytes());
        bytes.resize(bytes.len() + (samples as usize * 2), 0);
        fs::write(&wav, bytes).unwrap();
        let status = Command::new("ffmpeg")
            .args(["-nostdin", "-loglevel", "error", "-y", "-i"])
            .arg(&wav)
            .args(["-c:a", "flac"])
            .arg(&target)
            .status()
            .unwrap();
        assert!(status.success());
        let audio = lofty::read_from_path(&target).unwrap();
        let mut tag = Tag::new(audio.primary_tag_type());
        tag.insert_text(
            ItemKey::Comment,
            "Source https://www.youtube.com/watch?v=01234567890\nMatched for https://www.youtube.com/watch?v=abcdefghijk".into(),
        );
        tag.save_to_path(&target, WriteOptions::default()).unwrap();
        let s = Song {
            file: Some(target),
            video: "https://www.youtube.com/watch?v=01234567890".into(),
            ..Default::default()
        };
        crate::catalog::EXACT_UPLOADS.store(false, std::sync::atomic::Ordering::Relaxed);
        assert!(repair_request(&s, &c).is_none());
    }
    #[test]
    fn paths_are_single_components() {
        let s = Song {
            artist: "../../".into(),
            title: "🎧".repeat(200),
            ..Song::default()
        };
        let name = filename(&s);
        assert!(name.len() <= 225);
        assert_eq!(Path::new(&name).components().count(), 1)
    }
    #[test]
    fn lyric_query_strips_topic_and_noise_groups() {
        assert_eq!(
            clean_lyric_query("Ark Patrol - Topic", "Let Go (feat. Veronika Redd)"),
            ("Ark Patrol".into(), "Let Go".into())
        );
        assert_eq!(
            clean_lyric_query("Beach House", "Space Song [Official Video]"),
            ("Beach House".into(), "Space Song".into())
        );
    }
}

#[cfg(test)]
mod audio_tests {
    use super::*;
    use crate::player::Player;
    use std::time::{Duration, Instant};

    fn tone(path: &Path) {
        // 12 seconds of mono, signed 16-bit PCM in a RIFF container.
        let samples = 8000u32 * 12;
        let mut wav = b"RIFF".to_vec();
        wav.extend((36 + samples * 2).to_le_bytes());
        wav.extend(b"WAVEfmt \x10\0\0\0\x01\0\x01\0");
        wav.extend(8000u32.to_le_bytes());
        wav.extend(16000u32.to_le_bytes());
        wav.extend(b"\x02\0\x10\0data");
        wav.extend((samples * 2).to_le_bytes());
        for i in 0..samples {
            wav.extend((if i % 16 < 8 { 3000i16 } else { -3000i16 }).to_le_bytes())
        }
        fs::write(path, wav).unwrap();
    }
    #[test]
    #[ignore = "requires ffmpeg and an audio device (use an ALSA null sink in CI)"]
    fn roundtrip_and_transport() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let path = dir.path().join("sample.wav");
        tone(&path);
        let cover = dir.path().join("cover.png");
        image::RgbImage::from_pixel(10, 10, image::Rgb([4, 5, 6])).save(&cover)?;
        let bytes = fs::read(&cover)?;
        let s = Song {
            file: Some(path),
            video: "https://www.youtube.com/watch?v=abcdefghijk".into(),
            title: "Sample".into(),
            artist: "OpenTunes".into(),
            seconds: 12,
            ..Default::default()
        };
        assert_eq!(artwork(&s)?, bytes);
        let mut c = Config {
            dir: dir.path().join("out"),
            lyrics: false,
            ..Default::default()
        };
        for fmt in FORMATS {
            c.format = fmt.into();
            download(&s, &c, false)?;
            assert!(download(&s, &c, false)?.starts_with("Already saved"));
        }
        let tracks = scan(&c.dir);
        assert_eq!(tracks.len(), 5);
        for t in &tracks {
            if t.file.as_ref().unwrap().extension().unwrap() == "mp3" {
                assert_eq!(t.video, s.video);
                assert!(t.art.contains("abcdefghijk"));
                assert_eq!(artwork(t)?, bytes);
                let file = lofty::read_from_path(t.file.as_ref().unwrap())?;
                assert_eq!(
                    file.primary_tag()
                        .unwrap()
                        .get_locators(&ItemKey::AudioSourceUrl)
                        .next(),
                    Some(s.video.as_str())
                );
            }
            assert_eq!(t.title, "Sample");
            assert_eq!(t.artist, "OpenTunes");
            assert!(t.seconds.abs_diff(12) <= 1);
        }
        let mut p = Player::default();
        p.start(s);
        let start = Instant::now();
        while !p.prime()? {
            ensure!(start.elapsed() < Duration::from_secs(4), "No samples");
            std::thread::sleep(Duration::from_millis(10));
        }
        assert_eq!(p.position, 0.);
        while p.loading {
            p.tick(0)?;
            ensure!(start.elapsed() < Duration::from_secs(4), "No playback");
            std::thread::sleep(Duration::from_millis(5));
        }
        assert!(p.position > 0.);
        // No UI ticks during a slow resize or a minimized window.
        std::thread::sleep(Duration::from_millis(600));
        p.tick(0)?;
        assert!(p.position >= 0.5);
        p.toggle();
        let pos = p.position;
        p.tick(0)?;
        assert_eq!(p.position, pos);
        let forward = (pos + 10.).min(11.);
        p.seek(pos + 10.)?;
        assert!(p.paused && (p.position - forward).abs() < 0.01);
        p.seek(p.position - 10.)?;
        assert!((p.position - (forward - 10.)).abs() < 0.01 && p.position <= 1.01);
        p.toggle();
        assert!(!p.paused);
        // Seek to the last second of the WAV but advertise a longer song.
        // FFmpeg exits successfully in both cases.
        for length in [120, 12] {
            let mut player = Player::default();
            player.start(Song {
                file: Some(dir.path().join("sample.wav")),
                seconds: length,
                ..Default::default()
            });
            let start = Instant::now();
            while !player.prime()? {
                ensure!(start.elapsed() < Duration::from_secs(4), "Failed to buffer");
                std::thread::sleep(Duration::from_millis(5));
            }
            player.seek(11.)?;
            let result = loop {
                ensure!(start.elapsed() < Duration::from_secs(5), "Failed to drain");
                match player.tick(0) {
                    Ok(false) => std::thread::sleep(Duration::from_millis(5)),
                    other => break other,
                }
            };
            assert!(start.elapsed() >= Duration::from_millis(950));
            if length == 120 {
                assert!(result.unwrap_err().to_string().contains("early"));
                assert!(
                    player.error.is_some() && player.position >= 11.99 && player.song.is_some()
                );
            } else {
                assert!(result?)
            }
        }
        Ok(())
    }
}

// Attempts belong to a queue entry, including repeated playlist tracks.
pub struct DownloadJob {
    pub song: Song,
    pub retries: u8,
}
impl From<Song> for DownloadJob {
    fn from(song: Song) -> Self {
        Self { song, retries: 0 }
    }
}
impl DownloadJob {
    pub fn retry(&mut self, error: &anyhow::Error) -> bool {
        if self.retries >= 2
            || !matches!(
                error.downcast_ref::<crate::catalog::ProviderError>(),
                Some(crate::catalog::ProviderError::Temporary)
            )
        {
            return false;
        }
        self.retries += 1;
        true
    }
}
