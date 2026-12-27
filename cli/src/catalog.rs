use anyhow::{bail, ensure, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::{
    path::{Path, PathBuf},
    process::{Command, Stdio},
    sync::atomic::{AtomicBool, Ordering},
    sync::Mutex,
    time::{Duration, Instant},
};

#[derive(Clone, Default, Debug, Serialize, Deserialize, PartialEq)]
#[serde(default)]
pub struct Song {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub album_artist: String,
    pub year: u32,
    pub collection: String,
    pub collection_id: String,
    pub folder: String,
    pub number: usize,
    pub seconds: u64,
    pub art: String,
    pub video: String,
    pub file: Option<PathBuf>,
}

impl Song {
    pub fn matches_metadata(&self, other: &Self) -> bool {
        (self.video.is_empty() || other.video.is_empty() || self.video == other.video)
            && self.title.to_lowercase() == other.title.to_lowercase()
            && self.artist.to_lowercase() == other.artist.to_lowercase()
            && (self.seconds == 0 || other.seconds == 0 || self.seconds.abs_diff(other.seconds) < 6)
    }
    pub fn same_track(&self, other: &Self) -> bool {
        if self.file.is_some() || other.file.is_some() {
            return self.file == other.file;
        }
        // A later search response may add a video ID to a catalog row.
        if self.video.is_empty() != other.video.is_empty() {
            return self.matches_metadata(other);
        }
        if !self.video.is_empty() {
            return self.video == other.video;
        }
        self.title == other.title && self.artist == other.artist && self.album == other.album
    }
}

#[derive(Debug, Clone, Copy)]
pub enum ProviderError {
    Temporary,
    RateLimited,
    Verification,
    Restricted,
}
impl std::fmt::Display for ProviderError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::Temporary => "Transfer interrupted or service unavailable",
            Self::RateLimited => "YouTube rate limit (HTTP 429)",
            Self::Verification => {
                "YouTube requires session verification · wait, switch network, or pass --cookies-from-browser"
            }
            Self::Restricted => "YouTube restricts access to this upload",
        })
    }
}
impl std::error::Error for ProviderError {}
fn check_provider(stderr: &[u8]) -> Result<()> {
    let msg = String::from_utf8_lossy(stderr).to_lowercase();
    // A failed client may have logged a timeout before the final age gate.
    if msg.contains("sign in to confirm your age") || msg.contains("sign in to verify your age") {
        return Err(ProviderError::Restricted.into());
    }

    if msg.contains("too many requests")
        || msg.contains("http error 429")
        || msg.contains("returned error: 429")
    {
        return Err(ProviderError::RateLimited.into());
    }
    if msg.contains("not a bot") {
        return Err(ProviderError::Verification.into());
    }
    if [
        "http error 408",
        "http error 500",
        "http error 502",
        "http error 503",
        "http error 504",
        "returned error: 408",
        "returned error: 500",
        "returned error: 502",
        "returned error: 503",
        "returned error: 504",
        "temporary failure in name resolution",
        "could not resolve host",
        "failed to connect",
        "network is unreachable",
        "remote end closed connection",
        "empty reply from server",
        "incomplete read",
        "incompleteread",
        "incomplete audio transfer",
        "inconsistent audio range",
        "media link expired again",
        "transfer closed",
        "recv failure",
        "send failure",
        "ssl connect error",
        "timed out",
        "connection reset",
        "connection aborted",
        "reset by peer",
        "broken pipe",
        "curl: (6)",
        "curl: (7)",
        "curl: (18)",
        "curl: (28)",
        "curl: (35)",
        "curl: (52)",
        "curl: (55)",
        "curl: (56)",
    ]
    .iter()
    .any(|s| msg.contains(s))
    {
        return Err(ProviderError::Temporary.into());
    }
    if [
        "sign in to confirm",
        "login required",
        "sign in to verify",
        "private video",
        "members-only",
    ]
    .iter()
    .any(|s| msg.contains(s))
    {
        return Err(ProviderError::Restricted.into());
    }
    Ok(())
}
pub static BROWSER: std::sync::OnceLock<String> = std::sync::OnceLock::new();

pub fn output(cmd: &mut Command) -> Result<Vec<u8>> {
    let result = cmd
        .stdin(Stdio::null())
        .output()
        .with_context(|| format!("Cannot start {}", cmd.get_program().to_string_lossy()))?;
    if !result.status.success() {
        check_provider(&result.stderr)?;
        if cmd.get_program() == "ffmpeg" {
            bail!("Audio transfer or conversion failed");
        }
        bail!(
            "{}",
            String::from_utf8_lossy(&result.stderr)
                .lines()
                .rev()
                .find(|line| !line.trim().is_empty())
                .unwrap_or("Provider unavailable")
                .chars()
                .take(200)
                .collect::<String>()
        )
    }
    Ok(result.stdout)
}
fn http(url: &str) -> Command {
    let mut c = Command::new("curl");
    c.args([
        "-q",
        "-fsSL",
        "--proto",
        "=https",
        "--max-time",
        "14",
        "--max-filesize",
        "12582912",
        "--compressed",
        "-A",
        "OpenTunes/0.1",
        "--",
        url,
    ]);
    c
}
pub fn get(url: &str) -> Result<Vec<u8>> {
    output(&mut http(url))
}

// Drain stdout concurrently so neither a large response nor a slow server
// can block cancellation when the user types another character.
fn live_output(cmd: &mut Command, stop: &AtomicBool) -> Result<Vec<u8>> {
    use std::{io::Read, thread, time::Duration};
    ensure!(!stop.load(Ordering::Relaxed), "Search replaced");
    let mut child = cmd
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()?;
    let mut errors = child.stderr.take().unwrap();
    let stderr = thread::spawn(move || {
        let mut data = Vec::new();
        let _ = errors.read_to_end(&mut data);
        data
    });
    let mut pipe = child.stdout.take().unwrap();
    let reader = thread::spawn(move || {
        let mut bytes = Vec::new();
        pipe.read_to_end(&mut bytes).map(|_| bytes)
    });
    loop {
        if stop.load(Ordering::Relaxed) {
            let _ = child.kill();
            let _ = child.wait();
            bail!("Search replaced");
        }
        if let Some(status) = child.try_wait()? {
            if !status.success() {
                let bytes = stderr.join().unwrap_or_default();
                check_provider(&bytes)?;
                ensure!(!stop.load(Ordering::Relaxed), "Cancelled");
                let message = String::from_utf8_lossy(&bytes);
                let detail = message
                    .lines()
                    .find(|l| l.starts_with("ERROR:"))
                    .unwrap_or("Audio lookup failed");
                bail!(
                    "{}",
                    detail
                        .split("https://")
                        .next()
                        .unwrap_or_default()
                        .chars()
                        .filter(|c| !c.is_control())
                        .take(150)
                        .collect::<String>()
                )
            }
            return Ok(reader
                .join()
                .map_err(|_| anyhow::anyhow!("Search interrupted"))??);
        }
        thread::sleep(Duration::from_millis(12))
    }
}
fn field(v: &Value, k: &str) -> String {
    v[k].as_str().unwrap_or_default().trim().to_owned()
}
fn apple(v: &Value) -> Song {
    Song {
        title: field(
            v,
            if v["name"].is_string() {
                "name"
            } else {
                "trackName"
            },
        ),
        artist: field(v, "artistName"),
        album: field(v, "collectionName"),
        seconds: v["trackTimeMillis"].as_u64().unwrap_or(0) / 1000,
        art: field(v, "artworkUrl100").replace("100x100", "1200x1200"),
        ..Song::default()
    }
}
pub fn catalog(query: &str) -> Result<Vec<Song>> {
    let mut songs = lookup(query, None, |_| {})?;
    if !query.contains("://") && !query.starts_with("spotify:") {
        let q = query.trim().to_lowercase();
        songs.sort_by_key(|s| !(s.title.to_lowercase() == q || s.artist.to_lowercase() == q));
    }
    Ok(songs)
}
pub fn lookup(
    query: &str,
    stop: Option<&AtomicBool>,
    partial: impl FnOnce(Vec<Song>),
) -> Result<Vec<Song>> {
    let q = query.trim();
    let mut songs: Vec<Song> =
        if q.starts_with("spotify:") || q.starts_with("https://open.spotify.com/") {
            spotify(q)?
        } else if q.starts_with("https://") || q.starts_with("http://") {
            let domain = q.split('/').nth(2).unwrap_or_default();
            ensure!(
                matches!(
                    domain,
                    "youtu.be"
                        | "youtube.com"
                        | "www.youtube.com"
                        | "music.youtube.com"
                        | "m.youtube.com"
                ),
                "Expected a Spotify or YouTube link"
            );
            youtube(q)?
        } else {
            ensure!(!q.is_empty(), "Enter a song or artist");
            let local = AtomicBool::new(false);
            let cancel = stop.unwrap_or(&local);
            // Publish the first provider immediately. Merge the second response
            // without changing the order of rows already on the screen.
            let mut songs = std::thread::scope(|scope| {
                let (tx, rx) = std::sync::mpsc::channel();
                let other = tx.clone();
                scope.spawn(move || {
                    let _ = tx.send(music_search(q, cancel).unwrap_or_default());
                });
                scope.spawn(move || {
                    let _ = other.send(apple_search(q, cancel).unwrap_or_default());
                });
                let first = rx.recv().unwrap_or_default();
                if !first.is_empty() {
                    partial(first.clone());
                }
                merge(first, rx.recv().unwrap_or_default())
            });
            if songs.is_empty() && !cancel.load(Ordering::Relaxed) {
                songs = youtube_search(&format!("ytsearch25:{q}"), stop)?;
            }
            songs
        };
    songs.retain(|s| !s.title.is_empty());
    ensure!(!songs.is_empty(), "No songs found");
    Ok(songs)
}
fn apple_search(q: &str, stop: &AtomicBool) -> Result<Vec<Song>> {
    let url = format!(
        "https://itunes.apple.com/search?term={}&entity=song&limit=50",
        urlencoding::encode(q)
    );
    let bytes = live_output(
        Command::new("curl").args(["-q", "-fsSL", "--compressed", "--max-time", "3", "--", &url]),
        stop,
    )?;
    let v: Value = serde_json::from_slice(&bytes)?;
    Ok(v["results"]
        .as_array()
        .context("No results")?
        .iter()
        .map(apple)
        .filter(|s| !s.title.is_empty())
        .collect())
}
fn merge(mut first: Vec<Song>, more: Vec<Song>) -> Vec<Song> {
    for song in more {
        if let Some(existing) = first.iter_mut().find(|s| s.matches_metadata(&song)) {
            if existing.video.is_empty() {
                existing.video = song.video;
            }
            if existing.album.is_empty() {
                existing.album = song.album;
            }
            if existing.art.is_empty() || song.art.contains("1200x1200") {
                existing.art = song.art;
            }
        } else {
            first.push(song);
        }
    }
    first
}
fn spotify_artist(v: &Value) -> String {
    let artists = v["artists"]
        .as_array()
        .into_iter()
        .flatten()
        .map(|artist| field(artist, "name"))
        .filter(|name| !name.is_empty())
        .collect::<Vec<_>>();
    if artists.is_empty() {
        field(v, "subtitle")
    } else {
        artists.join(", ")
    }
}
fn spotify(q: &str) -> Result<Vec<Song>> {
    let parts: Vec<_> = q
        .split(['?', '#'])
        .next()
        .unwrap()
        .split(['/', ':'])
        .collect();
    let pair = parts
        .windows(2)
        .find(|p| matches!(p[0], "track" | "album" | "playlist"))
        .context("Expected Spotify track, album or playlist")?;
    ensure!(
        pair[1].len() == 22 && pair[1].bytes().all(|b| b.is_ascii_alphanumeric()),
        "Invalid Spotify ID"
    );
    let html = String::from_utf8(get(&format!(
        "https://open.spotify.com/embed/{}/{}",
        pair[0], pair[1]
    ))?)?;
    let raw = html
        .split_once("id=\"__NEXT_DATA__\"")
        .and_then(|(_, s)| s.split_once('>'))
        .and_then(|(_, s)| s.split_once("</script>"))
        .context("Spotify embed unavailable")?
        .0;
    let data: Value = serde_json::from_str(raw)?;
    let e = data
        .pointer("/props/pageProps/state/data/entity")
        .context("Private or missing release")?;
    let images = &e["visualIdentity"]["image"];
    let art = images
        .as_array()
        .and_then(|a| a.iter().max_by_key(|i| i["maxHeight"].as_u64()))
        .map(|i| field(i, "url"))
        .unwrap_or_default();
    let rows = if pair[0] == "track" {
        std::slice::from_ref(e)
    } else {
        e["trackList"]
            .as_array()
            .context("No public tracks")?
            .as_slice()
    };
    Ok(rows
        .iter()
        .map(|v| Song {
            title: field(v, "title"),
            artist: spotify_artist(v),
            collection: field(e, "title"),
            collection_id: if pair[0] == "track" {
                String::new()
            } else {
                pair[1].to_string()
            },
            album: if pair[0] == "album" {
                field(e, "title")
            } else {
                String::new()
            },
            seconds: v["duration"].as_u64().unwrap_or(0) / 1000,
            art: art.clone(),
            ..Song::default()
        })
        .collect())
}
fn ytdlp_supports_js_runtimes() -> bool {
    static SUPPORTED: std::sync::OnceLock<bool> = std::sync::OnceLock::new();
    *SUPPORTED.get_or_init(|| {
        Command::new("yt-dlp")
            .arg("--help")
            .stdin(Stdio::null())
            .stderr(Stdio::null())
            .output()
            .is_ok_and(|o| String::from_utf8_lossy(&o.stdout).contains("--js-runtimes"))
    })
}
fn ytdlp() -> Command {
    let mut c = Command::new("yt-dlp");
    if let Some(browser) = BROWSER.get() {
        c.arg("--cookies-from-browser").arg(browser);
    }
    c.arg("--ignore-config");
    if ytdlp_supports_js_runtimes() {
        c.args(["--js-runtimes", "node"]);
    }
    c.args([
        "--socket-timeout",
        "25",
        // Let the queue classify extraction failures before repeating a request.
        "--extractor-retries",
        "0",
        "--retries",
        "3",
        "--fragment-retries",
        "3",
    ]);
    c
}
fn single_id(q: &str) -> Option<&str> {
    let (_, path) = q.split_once("://")?;
    let (host, path) = path.split_once('/')?;
    let (route, args) = path.split_once('?').unwrap_or((path, ""));
    let mut params = args.split('&').filter_map(|item| item.split_once('='));
    if params.clone().any(|(k, _)| k == "list") {
        return None;
    }
    let id = match (host, route) {
        ("youtu.be", id) => id,
        (_, "watch") => params.find(|(k, _)| *k == "v")?.1,
        _ => route
            .strip_prefix("shorts/")
            .or_else(|| route.strip_prefix("embed/"))?,
    };
    valid_id(id).then_some(id)
}
pub fn valid_id(id: &str) -> bool {
    id.len() == 11
        && id
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_')
}
fn youtube(q: &str) -> Result<Vec<Song>> {
    // A single-video flat-list request also resolves the media. Fetch only
    // public display metadata here and leave stream extraction to the player.
    if let Some(id) = single_id(q) {
        let video = format!("https://www.youtube.com/watch?v={id}");
        let url = format!(
            "https://www.youtube.com/oembed?format=json&url={}",
            urlencoding::encode(&video)
        );
        if let Some(v) = get(&url)
            .ok()
            .and_then(|bytes| serde_json::from_slice::<Value>(&bytes).ok())
        {
            let title = field(&v, "title");
            if !title.is_empty() {
                return Ok(vec![Song {
                    title,
                    artist: field(&v, "author_name")
                        .trim_end_matches(" - Topic")
                        .to_owned(),
                    art: format!("https://i.ytimg.com/vi/{id}/maxresdefault.jpg"),
                    video,
                    ..Default::default()
                }]);
            }
        }
    }
    youtube_search(q, None)
}
fn youtube_search(q: &str, stop: Option<&AtomicBool>) -> Result<Vec<Song>> {
    let mut cmd = ytdlp();
    cmd.args(["--flat-playlist", "--dump-json", "--", q]);
    let bytes = match stop {
        Some(flag) => live_output(&mut cmd, flag)?,
        None => output(&mut cmd)?,
    };
    let mut songs = vec![];
    for line in bytes.split(|b| *b == b'\n').filter(|s| !s.is_empty()) {
        let v: Value = serde_json::from_slice(line)?;
        let id = field(&v, "id");
        if !valid_id(&id) {
            continue;
        }
        songs.push(Song {
            title: field(&v, "title"),
            artist: {
                let uploader = field(&v, "uploader");
                if uploader.is_empty() {
                    field(&v, "channel")
                } else {
                    uploader
                }
            },
            collection: field(&v, "playlist_title"),
            collection_id: if q.starts_with("ytsearch") {
                String::new()
            } else {
                field(&v, "playlist_id")
            },
            seconds: v["duration"].as_f64().unwrap_or(0.) as u64,
            video: format!("https://www.youtube.com/watch?v={id}"),
            art: format!("https://i.ytimg.com/vi/{id}/maxresdefault.jpg"),
            ..Song::default()
        })
    }
    Ok(songs)
}
#[cfg(test)]
fn score(song: &Song, c: &Song) -> i32 {
    let title = song.title.to_lowercase();
    let artist = song.artist.to_lowercase();
    let candidate = c.title.to_lowercase();
    let channel = c.artist.to_lowercase();
    let words: Vec<_> = title
        .split(|c: char| !c.is_alphanumeric())
        .filter(|s| !s.is_empty())
        .collect();
    let mut n = 45 * words.iter().filter(|w| candidate.contains(**w)).count() as i32
        / words.len().max(1) as i32;
    let primary = artist.split([',', '&']).next().unwrap_or("").trim();
    if !primary.is_empty() && (channel.contains(primary) || candidate.contains(primary)) {
        n += 25
    }
    n += if song.seconds == 0 || c.seconds == 0 {
        10
    } else {
        match song.seconds.abs_diff(c.seconds) {
            0..=4 => 20,
            5..=8 => 15,
            9..=15 => 5,
            16..=30 => -15,
            _ => -40,
        }
    };
    if channel.ends_with("- topic") {
        n += 10
    } else if candidate.contains("official") {
        n += 6
    }
    for kw in [
        "cover",
        "karaoke",
        "reaction",
        "1 hour",
        "10 hours",
        "live",
        "concert",
        "slowed",
        "reverb",
        "8d audio",
        "extended mix",
        "tribute",
        "instrumental",
    ] {
        if candidate.contains(kw) && !title.contains(kw) {
            n -= if matches!(kw, "cover" | "karaoke" | "reaction" | "1 hour" | "10 hours") {
                40
            } else {
                20
            }
        }
    }
    n
}
fn parse_duration_text(text: &str) -> u64 {
    let mut total = 0u64;
    let mut parts = 0usize;
    for seg in text.trim().split(':') {
        let Ok(n) = seg.trim().parse::<u64>() else {
            return 0;
        };
        total = match total.checked_mul(60).and_then(|v| v.checked_add(n)) {
            Some(v) => v,
            None => return 0,
        };
        parts += 1;
    }
    if parts >= 2 {
        total
    } else {
        0
    }
}
fn joined_text(node: &Value) -> String {
    if let Some(s) = node.get("simpleText").and_then(Value::as_str) {
        return s.trim().to_owned();
    }
    node.get("runs")
        .and_then(Value::as_array)
        .map(|runs| {
            runs.iter()
                .filter_map(|r| r.get("text").and_then(Value::as_str))
                .collect::<String>()
                .trim()
                .to_owned()
        })
        .unwrap_or_default()
}
// YouTube Music returns track IDs and timings in one response. Prefer exact
// music matches before falling back to a general video search.
fn music_rows(v: &Value, rows: &mut Vec<Song>) {
    if let Some(item) = v.get("musicResponsiveListItemRenderer") {
        let id = field(&item["playlistItemData"], "videoId");
        let runs = |index: usize| {
            item["flexColumns"][index]["musicResponsiveListItemFlexColumnRenderer"]["text"]["runs"]
                .as_array()
        };
        let Some(info) = runs(1) else { return };
        if !valid_id(&id) {
            return;
        }
        let title = runs(0)
            .and_then(|r| r.first())
            .map(|v| field(v, "text"))
            .unwrap_or_default();
        let artist = info.first().map(|v| field(v, "text")).unwrap_or_default();
        let seconds = info
            .iter()
            .rev()
            .find_map(|r| {
                let s = parse_duration_text(r["text"].as_str()?);
                (s > 0).then_some(s)
            })
            .unwrap_or_default();
        if !title.is_empty() && !artist.is_empty() {
            let art = item
                .pointer("/thumbnail/musicThumbnailRenderer/thumbnail/thumbnails")
                .and_then(Value::as_array)
                .and_then(|v| v.last())
                .map(|v| field(v, "url"))
                .filter(|s| s.starts_with("https://"))
                .unwrap_or_else(|| format!("https://i.ytimg.com/vi/{id}/maxresdefault.jpg"));
            let album = info
                .iter()
                .rev()
                .nth(2)
                .map(|r| field(r, "text"))
                .filter(|s| s != &artist)
                .unwrap_or_default();
            rows.push(Song {
                title,
                art,
                album,
                artist,
                seconds,
                video: format!("https://www.youtube.com/watch?v={id}"),
                ..Song::default()
            });
        }
    } else if let Some(arr) = v.as_array() {
        for child in arr {
            music_rows(child, rows)
        }
    } else if let Some(obj) = v.as_object() {
        for child in obj.values() {
            music_rows(child, rows)
        }
    }
}
fn web_video_rows(v: &Value, rows: &mut Vec<Song>, seen: &mut std::collections::HashSet<String>) {
    if rows.len() >= 12 {
        return;
    }
    match v {
        Value::Object(map) => {
            if let Some(r) = map
                .get("videoRenderer")
                .or_else(|| map.get("compactVideoRenderer"))
            {
                let id = field(r, "videoId");
                if valid_id(&id) && seen.insert(id.clone()) {
                    let title = joined_text(&r["title"]);
                    let artist = ["ownerText", "longBylineText", "shortBylineText"]
                        .iter()
                        .map(|k| joined_text(&r[*k]))
                        .find(|s| !s.is_empty())
                        .unwrap_or_default();
                    let seconds = parse_duration_text(&joined_text(&r["lengthText"]));
                    let art = r
                        .pointer("/thumbnail/thumbnails")
                        .and_then(Value::as_array)
                        .and_then(|arr| arr.last())
                        .map(|t| field(t, "url"))
                        .filter(|s| s.starts_with("https://"))
                        .unwrap_or_else(|| {
                            format!("https://i.ytimg.com/vi/{id}/maxresdefault.jpg")
                        });
                    if !title.is_empty() && !artist.is_empty() {
                        rows.push(Song {
                            title,
                            artist,
                            seconds,
                            art,
                            video: format!("https://www.youtube.com/watch?v={id}"),
                            ..Song::default()
                        });
                    }
                }
            }
            for child in map.values() {
                web_video_rows(child, rows, seen);
                if rows.len() >= 12 {
                    return;
                }
            }
        }
        Value::Array(arr) => {
            for child in arr {
                web_video_rows(child, rows, seen);
                if rows.len() >= 12 {
                    return;
                }
            }
        }
        _ => {}
    }
}
fn music_search(query: &str, stop: &AtomicBool) -> Result<Vec<Song>> {
    music_search_mode(query, true, "3", stop)
}
fn music_search_mode(
    query: &str,
    filter_songs: bool,
    timeout: &str,
    stop: &AtomicBool,
) -> Result<Vec<Song>> {
    let visitor = mobile::visitor_data();
    let mut client = serde_json::json!({
        "clientName":"WEB_REMIX",
        "clientVersion":"1.20250101.01.00",
        "hl":"en",
        "gl":"US"
    });
    if let Some(v) = visitor.as_deref() {
        client["visitorData"] = v.into();
    }
    let mut body = serde_json::json!({
        "context":{"client": client},
        "query":query,
    });
    if filter_songs {
        body["params"] = "EgWKAQIIAWoSEAMQBBAFEAkQChAVEBAQERAV".into();
    }
    let mut cmd = Command::new("curl");
    cmd.args([
        "-q",
        "-fsS",
        "--compressed",
        "--max-time",
        timeout,
        "-H",
        "Content-Type: application/json",
        "-H",
        "Origin: https://music.youtube.com",
        "-H",
        "X-YouTube-Client-Name: 67",
        "-H",
        "X-YouTube-Client-Version: 1.20250101.01.00",
    ]);
    if let Some(v) = visitor.as_deref() {
        cmd.arg("-H").arg(format!("X-Goog-Visitor-Id: {v}"));
    }
    cmd.args([
        "-d",
        &body.to_string(),
        "https://music.youtube.com/youtubei/v1/search?prettyPrint=false",
    ]);
    let bytes = live_output(&mut cmd, stop)?;
    let root: Value = serde_json::from_slice(&bytes)?;
    mobile::update_visitor_data(&root);
    let mut choices = vec![];
    music_rows(&root, &mut choices);
    Ok(choices)
}
fn web_search(query: &str, stop: &AtomicBool) -> Result<Vec<Song>> {
    let visitor = mobile::visitor_data();
    let mut client = serde_json::json!({
        "clientName":"WEB",
        "clientVersion":"2.20260101.00.00",
        "hl":"en",
        "gl":"US"
    });
    if let Some(v) = visitor.as_deref() {
        client["visitorData"] = v.into();
    }
    let body = serde_json::json!({
        "context":{"client": client},
        "query": query,
        "params": "EgIQAQ=="
    });
    let mut cmd = Command::new("curl");
    cmd.args([
        "-q",
        "-fsS",
        "--compressed",
        "--max-time",
        "8",
        "-H",
        "Content-Type: application/json",
        "-H",
        "Origin: https://www.youtube.com",
        "-H",
        "Referer: https://www.youtube.com/",
        "-H",
        "X-YouTube-Client-Name: 1",
        "-H",
        "X-YouTube-Client-Version: 2.20260101.00.00",
    ]);
    if let Some(v) = visitor.as_deref() {
        cmd.arg("-H").arg(format!("X-Goog-Visitor-Id: {v}"));
    }
    cmd.args([
        "-d",
        &body.to_string(),
        "https://www.youtube.com/youtubei/v1/search?prettyPrint=false",
    ]);
    let bytes = live_output(&mut cmd, stop)?;
    let root: Value = serde_json::from_slice(&bytes)?;
    mobile::update_visitor_data(&root);
    let mut choices = vec![];
    let mut seen = std::collections::HashSet::new();
    web_video_rows(&root, &mut choices, &mut seen);
    Ok(choices)
}

#[cfg(test)]
fn recording_matches(song: &Song, c: &Song) -> bool {
    let norm = |s: &str| s.to_lowercase().split_whitespace().collect::<String>();
    let artist = norm(song.artist.trim_end_matches(" - Topic"));
    let primary = norm(
        song.artist
            .trim_end_matches(" - Topic")
            .split(", ")
            .next()
            .unwrap_or_default(),
    );
    let channel = norm(c.artist.trim_end_matches(" - Topic"));
    !primary.is_empty()
        && (channel == artist || channel == primary)
        && !song.title.is_empty()
        && norm(&song.title) == norm(&c.title)
        && (song.seconds == 0 || (c.seconds > 0 && song.seconds.abs_diff(c.seconds) <= 3))
}

pub static EXACT_UPLOADS: AtomicBool = AtomicBool::new(false);

const SEVERE_KEYWORDS: &[&str] = &["cover", "karaoke", "reaction", "1 hour", "10 hours"];
const MODERATE_KEYWORDS: &[&str] = &[
    "live",
    "concert",
    "slowed",
    "reverb",
    "8d audio",
    "nightcore",
    "sped up",
    "extended mix",
    "tribute",
    "instrumental",
    "acoustic",
    "remix",
    "mashup",
    "bootleg",
    "bass boosted",
    "chopped",
    "screwed",
    "vinyl rip",
];

fn is_generic_uploader(s: &str) -> bool {
    let lower = s
        .trim()
        .to_lowercase()
        .trim_end_matches(" - topic")
        .trim()
        .to_owned();
    matches!(
        lower.as_str(),
        "" | "release" | "various artists" | "unknown artist" | "music"
    )
}

fn is_noise_group(inner: &str) -> bool {
    let l = inner.trim().to_lowercase();
    if l.is_empty() {
        return false;
    }
    const EXACT: &[&str] = &[
        "official",
        "official audio",
        "official video",
        "official music video",
        "official lyric video",
        "official visualizer",
        "audio",
        "video",
        "lyrics",
        "lyric video",
        "music video",
        "visualizer",
        "hd",
        "4k",
        "hq",
        "explicit",
        "clean",
        "remaster",
        "remastered",
        "topic",
        "mv",
        "m/v",
    ];
    if EXACT.contains(&l.as_str()) {
        return true;
    }
    l.starts_with("official ")
        || l.starts_with("remastered")
        || l.starts_with("prod.")
        || l.starts_with("prod ")
        || l.starts_with("ex. prod")
        || l.starts_with("ex prod")
}

fn is_feat_group(inner: &str) -> bool {
    let l = inner.trim().to_lowercase();
    l.starts_with("feat.")
        || l.starts_with("feat ")
        || l.starts_with("ft.")
        || l.starts_with("ft ")
        || l.starts_with("featuring ")
        || l.starts_with("with ")
}

fn strip_groups(raw: &str, pred: impl Fn(&str) -> bool) -> String {
    let mut out = String::with_capacity(raw.len());
    let chars: Vec<char> = raw.chars().collect();
    let mut i = 0;
    while i < chars.len() {
        let ch = chars[i];
        if ch == '(' || ch == '[' {
            let close = if ch == '(' { ')' } else { ']' };
            if let Some(rel) = chars[i + 1..].iter().position(|&c| c == close) {
                let inner: String = chars[i + 1..i + 1 + rel].iter().collect();
                if pred(&inner) {
                    i += rel + 2;
                    continue;
                }
            }
        }
        out.push(ch);
        i += 1;
    }
    out.split_whitespace().collect::<Vec<_>>().join(" ")
}

fn strip_noise_parens(raw: &str) -> String {
    let stripped = strip_groups(raw, is_noise_group);
    let lower = stripped.to_lowercase();
    for marker in [" ex. prod ", " ex prod ", " prod. by ", " prod by "] {
        if let Some(idx) = lower.find(marker) {
            return stripped[..idx].trim().to_owned();
        }
    }
    stripped
}

fn strip_feat(raw: &str) -> String {
    let stripped = strip_groups(raw, is_feat_group);
    let lower = stripped.to_lowercase();
    for marker in [" feat. ", " feat ", " ft. ", " ft ", " featuring "] {
        if let Some(idx) = lower.find(marker) {
            return stripped[..idx].trim().to_owned();
        }
    }
    stripped
}

fn norm_text(s: &str) -> String {
    s.to_lowercase()
        .chars()
        .map(|c| if c.is_alphanumeric() { c } else { ' ' })
        .collect::<String>()
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
}

fn tokenize(raw: &str) -> std::collections::BTreeSet<String> {
    raw.to_lowercase()
        .split(|c: char| !c.is_alphanumeric())
        .filter(|t| !t.is_empty())
        .map(str::to_owned)
        .collect()
}

fn levenshtein(a: &[char], b: &[char]) -> usize {
    if a.is_empty() {
        return b.len();
    }
    if b.is_empty() {
        return a.len();
    }
    let mut prev: Vec<usize> = (0..=b.len()).collect();
    let mut curr = vec![0usize; b.len() + 1];
    for (i, &ca) in a.iter().enumerate() {
        curr[0] = i + 1;
        for (j, &cb) in b.iter().enumerate() {
            let cost = usize::from(ca != cb);
            curr[j + 1] = (curr[j] + 1).min(prev[j + 1] + 1).min(prev[j] + cost);
        }
        prev.copy_from_slice(&curr);
    }
    prev[b.len()]
}

fn string_ratio(a: &str, b: &str) -> f64 {
    if a.is_empty() && b.is_empty() {
        return 100.0;
    }
    if a.is_empty() || b.is_empty() {
        return 0.0;
    }
    let ac: Vec<char> = a.chars().collect();
    let bc: Vec<char> = b.chars().collect();
    let dist = levenshtein(&ac, &bc);
    ((1.0 - (dist as f64 / ac.len().max(bc.len()) as f64)) * 100.0).clamp(0.0, 100.0)
}

fn token_set_ratio(a: &str, b: &str) -> f64 {
    let set_a = tokenize(a);
    let set_b = tokenize(b);
    if set_a.is_empty() || set_b.is_empty() {
        return 0.0;
    }
    let inter: Vec<&str> = set_a.intersection(&set_b).map(String::as_str).collect();
    let diff_a: Vec<&str> = set_a.difference(&set_b).map(String::as_str).collect();
    let diff_b: Vec<&str> = set_b.difference(&set_a).map(String::as_str).collect();
    let inter_s = inter.join(" ");
    let a_s = [inter.as_slice(), diff_a.as_slice()].concat().join(" ");
    let b_s = [inter.as_slice(), diff_b.as_slice()].concat().join(" ");
    if inter.is_empty() {
        return string_ratio(&a_s, &b_s);
    }
    string_ratio(&inter_s, &a_s)
        .max(string_ratio(&inter_s, &b_s))
        .max(string_ratio(&a_s, &b_s))
}

fn partial_ratio(needle: &str, haystack: &str) -> f64 {
    let a = norm_text(needle);
    let b = norm_text(haystack);
    if a.is_empty() || b.is_empty() {
        return 0.0;
    }
    let (shorter, longer) = if a.chars().count() <= b.chars().count() {
        (a, b)
    } else {
        (b, a)
    };
    if longer.contains(&shorter) {
        return 100.0;
    }
    let sc: Vec<char> = shorter.chars().collect();
    let lc: Vec<char> = longer.chars().collect();
    let win = sc.len();
    if win == 0 || lc.len() < win {
        return string_ratio(&shorter, &longer);
    }
    let mut best = 0.0_f64;
    for start in 0..=lc.len() - win {
        let ratio = (1.0 - (levenshtein(&sc, &lc[start..start + win]) as f64 / win as f64)) * 100.0;
        if ratio > best {
            best = ratio;
        }
    }
    best.clamp(0.0, 100.0)
}

fn contains_phrase(haystack: &str, phrase: &str) -> bool {
    let h = haystack.to_lowercase();
    let p = phrase.to_lowercase();
    if p.is_empty() {
        return false;
    }
    let mut offset = 0;
    while let Some(found) = h[offset..].find(&p) {
        let start = offset + found;
        let end = start + p.len();
        let left_ok = h[..start]
            .chars()
            .next_back()
            .is_none_or(|c| !c.is_alphanumeric());
        let right_ok = h[end..].chars().next().is_none_or(|c| !c.is_alphanumeric());
        if left_ok && right_ok {
            return true;
        }
        let step = h[start..].chars().next().map_or(1, char::len_utf8);
        offset = start + step;
    }
    false
}

fn artist_parts(raw: &str) -> Vec<String> {
    let base = raw.trim().trim_end_matches(" - Topic").trim();
    base.split([',', '&'])
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_owned)
        .collect()
}

fn strip_artist_prefix(title: &str, artists: &[String]) -> String {
    let norm_t = norm_text(title);
    for art in artists {
        let na = norm_text(art);
        if na.is_empty() {
            continue;
        }
        if let Some(rest) = norm_t.strip_prefix(&format!("{na} ")) {
            // Only strip when the raw title actually had a separator right after the artist name.
            let lower = title.to_lowercase();
            for sep in [" - ", " – ", " — ", ": ", "-"] {
                if let Some(after) = lower.strip_prefix(&format!("{}{sep}", art.to_lowercase())) {
                    return norm_text(after);
                }
            }
            let _ = rest;
        }
    }
    norm_t
}

fn artist_matches_text(art: &str, text: &str) -> bool {
    let na = norm_text(art);
    let nt = norm_text(text);
    if na.is_empty() || nt.is_empty() {
        return false;
    }
    if na.chars().count() < 4 || nt.chars().count() < 4 {
        return contains_phrase(&nt, &na) || contains_phrase(&na, &nt);
    }
    partial_ratio(&na, &nt) >= 75.0
}

fn core_title_for(raw_title: &str, artists: &[String]) -> String {
    let cleaned = strip_feat(&strip_noise_parens(raw_title));
    strip_artist_prefix(&cleaned, artists)
}

fn has_unwanted_keyword(target_title: &str, cand_title: &str, cand_channel: &str) -> bool {
    for kw in SEVERE_KEYWORDS {
        if (contains_phrase(cand_title, kw) || contains_phrase(cand_channel, kw))
            && !contains_phrase(target_title, kw)
        {
            return true;
        }
    }
    for kw in MODERATE_KEYWORDS {
        if contains_phrase(cand_title, kw) && !contains_phrase(target_title, kw) {
            return true;
        }
    }
    false
}

fn match_score(target: &Song, candidate: &Song) -> f64 {
    let t_artists = artist_parts(&target.artist);
    let c_artists = artist_parts(&candidate.artist);
    let mut strip_list = t_artists.clone();
    for ca in &c_artists {
        if !strip_list.iter().any(|a| a.eq_ignore_ascii_case(ca)) {
            strip_list.push(ca.clone());
        }
    }
    let t_core = core_title_for(&target.title, &t_artists);
    let c_core = core_title_for(&candidate.title, &strip_list);
    let mut n = (token_set_ratio(&t_core, &c_core) / 100.0) * 45.0;

    let primary = t_artists.first().map(String::as_str).unwrap_or("");
    if !primary.is_empty()
        && !is_generic_uploader(primary)
        && (artist_matches_text(primary, &candidate.artist)
            || artist_matches_text(primary, &candidate.title))
    {
        n += 25.0;
    } else if t_artists.iter().skip(1).any(|a| {
        artist_matches_text(a, &candidate.artist) || artist_matches_text(a, &candidate.title)
    }) {
        n += 15.0;
    }

    if target.seconds > 0 && candidate.seconds > 0 {
        n += match target.seconds.abs_diff(candidate.seconds) {
            0..=4 => 20.0,
            5..=8 => 15.0,
            9..=15 => 5.0,
            16..=30 => -15.0,
            _ => -40.0,
        };
    } else {
        n += 10.0;
    }

    let c_chan = candidate.artist.to_lowercase();
    let c_title = candidate.title.to_lowercase();
    if c_chan.ends_with("- topic") {
        n += 10.0;
    } else if c_title.contains("official audio")
        || c_title.contains("official lyric video")
        || c_title.contains("official music video")
    {
        n += 6.0;
    }

    for kw in SEVERE_KEYWORDS {
        if (contains_phrase(&c_title, kw) || contains_phrase(&c_chan, kw))
            && !contains_phrase(&target.title, kw)
        {
            n -= 40.0;
        }
    }
    for kw in MODERATE_KEYWORDS {
        if (contains_phrase(&c_title, kw) || contains_phrase(&c_chan, kw))
            && !contains_phrase(&target.title, kw)
        {
            n -= 20.0;
        }
    }
    if contains_phrase(&c_title, "vinyl") && !contains_phrase(&target.title, "vinyl") {
        n -= 10.0;
    }
    n.clamp(0.0, 100.0)
}

fn acceptable_match(target: &Song, candidate: &Song) -> bool {
    if target.title.trim().is_empty()
        || candidate.title.trim().is_empty()
        || (!target.video.is_empty() && target.video == candidate.video)
    {
        return false;
    }
    if has_unwanted_keyword(&target.title, &candidate.title, &candidate.artist) {
        return false;
    }
    let generic = is_generic_uploader(&target.artist);
    if target.seconds > 0 && candidate.seconds > 0 {
        let diff = target.seconds.abs_diff(candidate.seconds);
        if diff > if generic { 6 } else { 15 } {
            return false;
        }
    }
    let t_artists = artist_parts(&target.artist);
    let t_core = core_title_for(&target.title, &t_artists);
    let c_core = if generic {
        let c_artists = artist_parts(&candidate.artist);
        core_title_for(&candidate.title, &c_artists)
    } else {
        core_title_for(&candidate.title, &t_artists)
    };
    let core_ratio = string_ratio(&t_core, &c_core);
    if core_ratio < if generic { 90.0 } else { 65.0 } {
        return false;
    }
    if generic {
        if candidate.seconds == 0 {
            return false;
        }
    } else {
        let matched_artist = t_artists.iter().any(|a| {
            artist_matches_text(a, &candidate.artist) || artist_matches_text(a, &candidate.title)
        });
        if !matched_artist {
            return false;
        }
    }
    match_score(target, candidate) >= 55.0
}

#[cfg(test)]
fn close_match(s: &Song, c: &Song) -> bool {
    if s.seconds == 0 || c.seconds == 0 || s.seconds.abs_diff(c.seconds) > 2 || s.video == c.video {
        return false;
    }
    let norm = |t: &str| t.to_lowercase().split_whitespace().collect::<String>();
    let artist = norm(s.artist.trim_end_matches(" - Topic"));
    let normalize_title = |raw: &str| {
        let mut name = norm(raw);
        for suffix in [
            "[officialvideo]",
            "[officialmusicvideo]",
            "[officiallyricvideo]",
            "(officiallyricvideo)",
            "[audio]",
            "(audio)",
            "[lyrics]",
            "(lyrics)",
            "(officialaudio)",
            "[officialaudio]",
            "(officialvideo)",
            "(officialmusicvideo)",
        ] {
            if let Some(v) = name.strip_suffix(suffix) {
                name = v.to_string();
                break;
            }
        }
        name
    };
    let title = normalize_title(&s.title);
    let name = normalize_title(&c.title);
    let title = title
        .strip_prefix(&format!("{artist}-"))
        .or_else(|| title.strip_prefix(&format!("{artist}–")))
        .unwrap_or(&title);
    !artist.is_empty()
        && !title.is_empty()
        && ((name == title && norm(c.artist.trim_end_matches(" - Topic")) == artist)
            || name == format!("{artist}-{title}")
            || name == format!("{artist}–{title}"))
}

fn build_fallback_queries(s: &Song) -> Vec<String> {
    let artist = s.artist.trim_end_matches(" - Topic").trim();
    let primary = artist.split([',', '&']).next().unwrap_or(artist).trim();
    let clean = strip_feat(&strip_noise_parens(&s.title));
    let clean = if clean.is_empty() {
        s.title.trim().to_owned()
    } else {
        clean
    };
    let raw = if !primary.is_empty() && !is_generic_uploader(primary) {
        vec![
            format!("{primary} {clean}"),
            format!("{primary} - {clean} Official Audio"),
            format!("{clean} {primary}"),
            format!("{primary} {clean} audio"),
            format!("{} {primary}", s.title.trim()),
            clean,
        ]
    } else {
        vec![
            format!("{clean} Official Audio"),
            clean,
            s.title.trim().to_owned(),
        ]
    };
    let mut out = Vec::with_capacity(raw.len());
    for q in raw {
        let q = q.split_whitespace().collect::<Vec<_>>().join(" ");
        if !q.is_empty() && !out.iter().any(|x: &String| x.eq_ignore_ascii_case(&q)) {
            out.push(q);
        }
    }
    out
}

fn ranked_candidates(target: &Song, stop: &AtomicBool, allow_ytdlp: bool) -> Result<Vec<Song>> {
    let queries = build_fallback_queries(target);
    let mut collected: Vec<Song> = Vec::new();
    let mut seen = std::collections::HashSet::new();
    let mut best_score = 0.0_f64;
    let mut saw_temp_error = false;

    let mut ingest = |rows: Vec<Song>, out: &mut Vec<Song>, best: &mut f64| {
        for c in rows {
            if !seen.insert(c.video.clone()) {
                continue;
            }
            if acceptable_match(target, &c) {
                let sc = match_score(target, &c);
                if sc > *best {
                    *best = sc;
                }
                out.push(c);
            }
        }
    };

    // Tier 1: YouTube Music songs filter.
    for q in &queries {
        match music_search_mode(q, true, "8", stop) {
            Ok(rows) => ingest(rows, &mut collected, &mut best_score),
            Err(e)
                if matches!(
                    e.downcast_ref::<ProviderError>(),
                    Some(ProviderError::RateLimited)
                ) =>
            {
                return Err(e);
            }
            Err(e)
                if matches!(
                    e.downcast_ref::<ProviderError>(),
                    Some(ProviderError::Temporary)
                ) =>
            {
                saw_temp_error = true;
            }
            Err(_) => {}
        }
        if best_score >= 88.0 || (collected.len() >= 3 && best_score >= 78.0) {
            break;
        }
    }

    // Tier 2: YouTube Music unfiltered search.
    if collected.len() < 3 && best_score < 88.0 {
        for q in queries.iter().take(3) {
            std::thread::sleep(Duration::from_millis(100));
            match music_search_mode(q, false, "8", stop) {
                Ok(rows) => ingest(rows, &mut collected, &mut best_score),
                Err(e)
                    if matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::RateLimited)
                    ) =>
                {
                    return Err(e);
                }
                Err(e)
                    if matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::Temporary)
                    ) =>
                {
                    saw_temp_error = true;
                }
                Err(_) => {}
            }
            if best_score >= 88.0 || (collected.len() >= 3 && best_score >= 78.0) {
                break;
            }
        }
    }

    // Tier 3: YouTube WEB video search (EgIQAQ==).
    if collected.len() < 3 && best_score < 88.0 {
        for q in queries.iter().take(3) {
            std::thread::sleep(Duration::from_millis(100));
            match web_search(q, stop) {
                Ok(rows) => ingest(rows, &mut collected, &mut best_score),
                Err(e)
                    if matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::RateLimited)
                    ) =>
                {
                    return Err(e);
                }
                Err(e)
                    if matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::Temporary)
                    ) =>
                {
                    saw_temp_error = true;
                }
                Err(_) => {}
            }
            if best_score >= 88.0 || (collected.len() >= 3 && best_score >= 78.0) {
                break;
            }
        }
    }

    // Tier 4: yt-dlp flat search fallback when InnerTube search yields nothing.
    if allow_ytdlp && collected.is_empty() {
        for q in &queries {
            match youtube_search(&format!("ytsearch6:{q}"), None) {
                Ok(rows) => ingest(rows, &mut collected, &mut best_score),
                Err(e)
                    if matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::RateLimited)
                    ) =>
                {
                    return Err(e);
                }
                Err(e)
                    if matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::Temporary)
                    ) =>
                {
                    saw_temp_error = true;
                }
                Err(_) => {}
            }
        }
    }

    if collected.is_empty() && saw_temp_error {
        return Err(ProviderError::Temporary.into());
    }
    collected.sort_by_key(|c| {
        std::cmp::Reverse((
            !target.album.is_empty() && c.album.eq_ignore_ascii_case(&target.album),
            (match_score(target, c) * 100.0).round() as i32,
        ))
    });
    Ok(collected)
}

fn matches_for(s: &Song, stop: &AtomicBool) -> Result<Vec<Song>> {
    ranked_candidates(s, stop, true)
}

pub fn music_match(song: &Song, stop: &AtomicBool) -> Result<Song> {
    matches_for(song, stop)?
        .into_iter()
        .next()
        .context("No matching recording for this artist, title and duration")
}

fn can_match(s: &Song, e: &anyhow::Error) -> bool {
    s.seconds > 0
        && (!EXACT_UPLOADS.load(Ordering::Relaxed) || s.video.is_empty())
        && matches!(
            e.downcast_ref::<ProviderError>(),
            None | Some(ProviderError::Restricted | ProviderError::Verification)
        )
        && !e.is::<std::io::Error>()
}
// Live streaming stops immediately on session verification / rate limiting so
// we do not spam 5 more alternate uploads into an active IP bot flag.
fn can_match_stream(s: &Song, e: &anyhow::Error) -> bool {
    s.seconds > 0
        && (!EXACT_UPLOADS.load(Ordering::Relaxed) || s.video.is_empty())
        && matches!(
            e.downcast_ref::<ProviderError>(),
            None | Some(ProviderError::Restricted)
        )
        && !e.is::<std::io::Error>()
}

mod mobile;
#[derive(Clone)]
struct Stream {
    video: String,
    url: String,
    duration: u64,
    headers: Vec<(String, String)>,
    fallback_hls: Option<String>,
    expires_at: Option<u64>,
    created: Instant,
}
impl Stream {
    fn fresh(&self) -> bool {
        if let Some(exp) = self.expires_at {
            let now = std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_secs();
            return now + 300 < exp;
        }
        self.created.elapsed() < Duration::from_secs(300)
    }
}
fn parse_url_expiry(url: &str) -> Option<u64> {
    let query = url.split_once('?')?.1.split('#').next()?;
    query.split('&').find_map(|pair| {
        let (k, v) = pair.split_once('=')?;
        (k == "expire").then(|| v.parse::<u64>().ok())?
    })
}
static STREAMS: Mutex<Vec<Stream>> = Mutex::new(Vec::new());
static FOREGROUND: std::sync::atomic::AtomicUsize = std::sync::atomic::AtomicUsize::new(0);
// Concurrent playback requests for an identical ID share an extraction.
type Gates = std::collections::HashMap<String, std::sync::Weak<Mutex<()>>>;
static GATES: std::sync::LazyLock<Mutex<Gates>> = std::sync::LazyLock::new(Mutex::default);
pub fn warm_up() {
    mobile::warm_up();
}
pub fn resolve_hls_audio(
    master_url: &str,
    headers: &[(String, String)],
    stop: &AtomicBool,
) -> String {
    let agent = headers
        .iter()
        .find(|(k, _)| k.eq_ignore_ascii_case("user-agent"))
        .map(|(_, v)| v.as_str())
        .unwrap_or("Mozilla/5.0");
    mobile::resolve_hls_audio(master_url, agent, Some(stop))
}
pub fn pre_resolve_one(song: Song) {
    if song.file.is_some()
        || !song.video.starts_with("https://www.youtube.com/watch?v=")
        || mobile::in_verification_backoff()
    {
        return;
    }
    std::thread::spawn(move || {
        if FOREGROUND.load(Ordering::Relaxed) > 0 || mobile::in_verification_backoff() {
            return;
        }
        let _ = extract_inner(&song, None, false);
    });
}
pub fn forget_stream(url: &str) {
    STREAMS.lock().unwrap().retain(|entry| entry.url != url);
}
pub fn report_stream_failure(url: &str, err: &str) {
    forget_stream(url);
    mobile::report_stream_failure(url, err);
}
fn extract(candidate: &Song, stop: Option<&AtomicBool>) -> Result<Stream> {
    extract_inner(candidate, stop, true)
}
fn extract_inner(candidate: &Song, stop: Option<&AtomicBool>, foreground: bool) -> Result<Stream> {
    if foreground {
        FOREGROUND.fetch_add(1, Ordering::Relaxed);
    }
    let _fg_guard = foreground.then(|| {
        struct Guard;
        impl Drop for Guard {
            fn drop(&mut self) {
                FOREGROUND.fetch_sub(1, Ordering::Relaxed);
            }
        }
        Guard
    });
    let gate = {
        let mut gates = GATES.lock().unwrap();
        gates.retain(|_, gate| gate.strong_count() > 0);
        let entry = gates.entry(candidate.video.clone()).or_default();
        entry.upgrade().unwrap_or_else(|| {
            let gate = std::sync::Arc::new(Mutex::new(()));
            *entry = std::sync::Arc::downgrade(&gate);
            gate
        })
    };
    let _guard = gate.lock().unwrap();
    ensure!(
        !stop.is_some_and(|flag| flag.load(Ordering::Relaxed)),
        "Playback cancelled"
    );
    {
        let mut cache = STREAMS.lock().unwrap();
        cache.retain(Stream::fresh);
        if let Some(stream) = cache.iter().find(|s| s.video == candidate.video) {
            return Ok(stream.clone());
        }
    }
    let stream = if BROWSER.get().is_none() {
        match mobile::resolve_playback_stream(candidate, stop) {
            Ok(ps) => {
                let expires_at = parse_url_expiry(&ps.url);
                Some(Stream {
                    video: candidate.video.clone(),
                    url: ps.url,
                    duration: ps.duration,
                    headers: ps.headers,
                    fallback_hls: ps.fallback_hls,
                    expires_at,
                    created: Instant::now(),
                })
            }
            Err(e) if mobile::terminal(&e) => return Err(e),
            Err(_) => None,
        }
    } else {
        None
    };
    let stream = match stream {
        Some(stream) => stream,
        None => {
            let data = with_profiles(|i| {
                ensure!(
                    !stop.is_some_and(|f| f.load(Ordering::Relaxed)),
                    "Playback cancelled"
                );
                let mut cmd = ytdlp();
                if !PROFILES[i].is_empty() {
                    cmd.arg("--extractor-args")
                        .arg(format!("youtube:player_client={}", PROFILES[i]));
                }
                cmd.args([
                    "--no-playlist",
                    "--socket-timeout",
                    "5",
                    "--retries",
                    "1",
                    "-f",
                    "bestaudio/best",
                    "--print",
                    "%(.{id,url,duration})j",
                    "--",
                    &candidate.video,
                ]);
                match stop {
                    Some(flag) => live_output(&mut cmd, flag),
                    None => output(&mut cmd),
                }
            })?;
            let metadata: Value =
                serde_json::from_slice(&data).context("Invalid stream metadata")?;
            let id = field(&metadata, "id");
            ensure!(
                candidate.video == format!("https://www.youtube.com/watch?v={id}")
                    && id.len() == 11,
                "Provider returned a different recording"
            );
            let url = field(&metadata, "url");
            ensure!(url.starts_with("https://"), "No audio stream");
            let duration = metadata["duration"]
                .as_f64()
                .map(|d| d.round() as u64)
                .unwrap_or(candidate.seconds);
            let expires_at = parse_url_expiry(&url);
            Stream {
                url,
                duration,
                headers: vec![],
                fallback_hls: None,
                expires_at,
                video: candidate.video.clone(),
                created: Instant::now(),
            }
        }
    };
    let mut cache = STREAMS.lock().unwrap();
    cache.retain(|s| s.video != stream.video);
    cache.insert(0, stream.clone());
    cache.truncate(128);
    Ok(stream)
}

fn enrich_from_details(effective: &mut Song, d: &mobile::VideoDetails) {
    if effective.seconds == 0 && d.seconds > 0 {
        effective.seconds = d.seconds;
    }
    let clean_author = d.author.trim();
    if !clean_author.is_empty()
        && (effective.artist.is_empty()
            || is_generic_uploader(&effective.artist)
            || (clean_author.to_ascii_lowercase().ends_with("- topic")
                && !effective.artist.eq_ignore_ascii_case(clean_author)))
    {
        effective.artist = clean_author.to_owned();
    }
    if effective.title.is_empty() && !d.title.trim().is_empty() {
        effective.title = d.title.trim().to_owned();
    }
}

// Keep conversion and duration validation inside the candidate loop. A failed
// attempt owns its staging directory and cannot supply files to another ID.
pub fn download_source<T>(
    s: &Song,
    convert: impl Fn(&str, &Song) -> Result<T>,
) -> Result<(T, Song)> {
    if let Some(path) = &s.file {
        return Ok((
            convert(&path.canonicalize()?.to_string_lossy(), s)?,
            s.clone(),
        ));
    }
    let stop = AtomicBool::new(false);
    let mut seen = std::collections::HashSet::new();
    let mut last = None;
    let mut effective = s.clone();

    if !s.video.is_empty() {
        seen.insert(s.video.clone());
        let dir = tempfile::tempdir()?;
        let (res, details) = transfer(s, s.clone(), dir.path(), &convert);
        if let Some(d) = details {
            enrich_from_details(&mut effective, &d);
        }
        match res {
            Ok(done) => return Ok(done),
            Err(e) if can_match(&effective, &e) => {
                if last.is_none() || e.is::<ProviderError>() {
                    last = Some(e);
                }
            }
            Err(e) => return Err(e),
        }
    }

    if !EXACT_UPLOADS.load(Ordering::Relaxed) || s.video.is_empty() {
        let candidates = match ranked_candidates(&effective, &stop, true) {
            Ok(rows) => rows,
            Err(e)
                if matches!(
                    e.downcast_ref::<ProviderError>(),
                    Some(ProviderError::RateLimited | ProviderError::Temporary)
                ) =>
            {
                return Err(e);
            }
            Err(e) => {
                last.get_or_insert(e);
                Vec::new()
            }
        };
        let mut remaining = 6;
        for candidate in candidates {
            if remaining == 0 {
                break;
            }
            if !seen.insert(candidate.video.clone()) {
                continue;
            }
            remaining -= 1;
            let dir = tempfile::tempdir()?;
            let (res, _) = transfer(s, candidate, dir.path(), &convert);
            match res {
                Ok(done) => return Ok(done),
                Err(e) if can_match(&effective, &e) => {
                    if last.is_none() || e.is::<ProviderError>() {
                        last = Some(e);
                    }
                }
                Err(e) => return Err(e),
            }
        }
    }
    Err(last.unwrap_or_else(|| {
        anyhow::anyhow!("No matching recording for this artist, title and duration")
    }))
}

#[cfg(test)]
fn restricted(e: &anyhow::Error) -> bool {
    matches!(
        e.downcast_ref::<ProviderError>(),
        Some(ProviderError::Restricted)
    )
}

fn stop_retry(e: &anyhow::Error) -> bool {
    e.is::<ProviderError>() || e.is::<std::io::Error>()
}

const PROFILES: [&str; 4] = ["", "android_music,android,mweb", "android", "web"];
static PREFERRED: std::sync::atomic::AtomicUsize = std::sync::atomic::AtomicUsize::new(0);

fn with_profiles<T>(mut run: impl FnMut(usize) -> Result<T>) -> Result<T> {
    let preferred = PREFERRED.load(Ordering::Relaxed);
    let mut last = None;
    for i in std::iter::once(preferred).chain((0..PROFILES.len()).filter(|i| *i != preferred)) {
        match run(i) {
            Ok(value) => {
                PREFERRED.store(i, Ordering::Relaxed);
                return Ok(value);
            }
            Err(e) if stop_retry(&e) => return Err(e),
            Err(e) => {
                last = Some(e);
            }
        }
    }
    Err(last.unwrap())
}

fn transfer<T>(
    s: &Song,
    chosen: Song,
    dest: &Path,
    convert: &impl Fn(&str, &Song) -> Result<T>,
) -> (Result<(T, Song)>, Option<mobile::VideoDetails>) {
    let id = match chosen
        .video
        .strip_prefix("https://www.youtube.com/watch?v=")
        .filter(|id| valid_id(id))
    {
        Some(id) => id.to_owned(),
        None => return (Err(anyhow::anyhow!("Expected a YouTube video")), None),
    };
    let max_diff = if s.video == chosen.video { 3 } else { 15 };
    // Decode and validate the direct file before committing to this source.
    // A truncated or undecodable stream still has a same-ID yt-dlp fallback.
    let mut temporary = None;
    let mut details = None;
    let mut unplayable = false;
    if BROWSER.get().is_none() {
        let direct = mobile::download(&chosen, dest, max_diff).map_err(|d| {
            details = d.details;
            unplayable = d.unplayable;
            d.err
        });
        let direct = direct.and_then(|(path, duration)| {
            let mut tagged = s.clone();
            tagged.video.clone_from(&chosen.video);
            tagged.seconds = duration;
            Ok((convert(&path, &tagged)?, tagged))
        });
        match direct {
            Ok(done) => return (Ok(done), details),
            Err(e) if mobile::terminal(&e) => return (Err(e), details),
            Err(e) if unplayable && !EXACT_UPLOADS.load(Ordering::Relaxed) => {
                return (Err(e), details)
            }
            Err(e) if e.is::<ProviderError>() => temporary = Some(e),
            Err(_) => {}
        }
    }
    let result = (|| -> Result<(T, Song)> {
        let bytes = with_profiles(|i| {
            let mut cmd = ytdlp();

            if !PROFILES[i].is_empty() {
                cmd.arg("--extractor-args")
                    .arg(format!("youtube:player_client={}", PROFILES[i]));
            }
            let name = format!("source-{i}");
            const FIELDS:&str="after_move:%(.{id,artist,track,album,artists,release_year,duration,thumbnail,album_artist,filepath})j";
            cmd.args([
                "--no-playlist",
                "--no-progress",
                "--no-simulate",
                "--abort-on-unavailable-fragments",
                "-f",
                "bestaudio/best",
                "--print",
                FIELDS,
                "-o",
                &name,
                "--",
                &chosen.video,
            ])
            .current_dir(dest);
            output(&mut cmd)
        })
        .map_err(|e| {
            if stop_retry(&e) {
                e
            } else {
                temporary.unwrap_or(e)
            }
        })?;
        let meta: Value = serde_json::from_slice(&bytes).context("Invalid download metadata")?;
        ensure!(
            field(&meta, "id") == id,
            "Provider returned a different recording"
        );
        let path = dest.join(field(&meta, "filepath")).canonicalize()?;
        ensure!(
            path.parent() == Some(dest.canonicalize()?.as_path()) && path.is_file(),
            "Missing downloaded audio"
        );
        let duration = meta["duration"]
            .as_f64()
            .map(|d| d.round() as u64)
            .unwrap_or(chosen.seconds);
        ensure!(
            s.seconds == 0 || duration == 0 || duration.abs_diff(s.seconds) <= max_diff,
            "Source duration does not match the requested track"
        );
        let mut tagged = s.clone();
        if duration > 0 {
            tagged.seconds = duration;
        }
        let meta = &meta;
        if s.video == chosen.video {
            for (target, key) in [
                (&mut tagged.title, "track"),
                (&mut tagged.artist, "artist"),
                (&mut tagged.album, "album"),
            ] {
                let value = field(meta, key);
                if target.is_empty() && !value.is_empty() {
                    *target = value;
                }
            }
            if let Some(artists) = meta["artists"].as_array() {
                let names = artists
                    .iter()
                    .filter_map(Value::as_str)
                    .collect::<Vec<_>>()
                    .join(", ");
                if tagged.artist.is_empty() && !names.is_empty() {
                    tagged.artist = names;
                }
            }
            let cover = field(meta, "thumbnail");
            if tagged.art.is_empty() && cover.starts_with("https://") {
                tagged.art = cover;
            }
            if tagged.year == 0 {
                tagged.year = meta["release_year"].as_u64().unwrap_or_default() as u32;
            }
            if tagged.album_artist.is_empty() {
                tagged.album_artist = field(meta, "album_artist");
            }
        }
        tagged.video = chosen.video;
        Ok((convert(&path.to_string_lossy(), &tagged)?, tagged))
    })();
    (result, details)
}
pub struct PlaybackTarget {
    pub url: String,
    pub duration: u64,
    pub headers: Vec<(String, String)>,
    pub fallback_hls: Option<String>,
}
pub fn resolve_playback_with_headers(s: &Song, stop: &AtomicBool) -> Result<PlaybackTarget> {
    let stream = resolve_inner(s, Some(stop))?;
    Ok(PlaybackTarget {
        url: stream.url,
        duration: stream.duration,
        headers: stream.headers,
        fallback_hls: stream.fallback_hls,
    })
}
#[allow(dead_code)]
pub fn resolve_playback(s: &Song, stop: &AtomicBool) -> Result<(String, u64)> {
    let target = resolve_playback_with_headers(s, stop)?;
    Ok((target.url, target.duration))
}
fn resolve_inner(s: &Song, stop: Option<&AtomicBool>) -> Result<Stream> {
    if let Some(file) = &s.file {
        return Ok(Stream {
            url: file.canonicalize()?.to_string_lossy().into_owned(),
            video: String::new(),
            duration: s.seconds,
            headers: vec![],
            fallback_hls: None,
            expires_at: None,
            created: Instant::now(),
        });
    }
    let local = AtomicBool::new(false);
    let cancel = stop.unwrap_or(&local);
    let chosen = if s.video.is_empty() {
        music_match(s, cancel)?
    } else {
        s.clone()
    };
    let mut last = match extract(&chosen, stop) {
        Ok(stream)
            if s.video == chosen.video
                || s.seconds == 0
                || stream.duration.abs_diff(s.seconds) <= 15 =>
        {
            return Ok(stream)
        }
        Ok(_) => anyhow::anyhow!("Recording duration does not match"),
        Err(e) if can_match_stream(s, &e) => e,
        Err(e) => return Err(e),
    };
    for c in matches_for(s, cancel)?
        .into_iter()
        .filter(|c| c.video != chosen.video)
        .take(5)
    {
        match extract(&c, stop) {
            Ok(stream) if s.seconds == 0 || stream.duration.abs_diff(s.seconds) <= 15 => {
                return Ok(stream)
            }
            Ok(_) => continue,
            Err(e) if can_match_stream(s, &e) => last = e,
            Err(e) => return Err(e),
        }
    }
    Err(last)
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn official_titles_match_without_dropping_version_labels() {
        let s = Song {
            artist: "Artist".into(),
            title: "Artist - Song [Official Audio]".into(),
            seconds: 180,
            video: "first".into(),
            ..Default::default()
        };
        let mut c = Song {
            artist: "Artist - Topic".into(),
            title: "Song".into(),
            video: "second".into(),
            ..s.clone()
        };
        assert!(close_match(&s, &c));
        c.title = "Song (Acoustic)".into();
        assert!(!close_match(&s, &c));
    }
    #[test]
    fn public_matches_require_artist_title_and_timing() {
        let requested = Song {
            title: "Blue".into(),
            artist: "The Band - Topic".into(),
            video: "original".into(),
            seconds: 205,
            ..Default::default()
        };
        let mut candidate = Song {
            title: "The Band - Blue".into(),
            artist: "Publisher".into(),
            video: "other".into(),
            seconds: 206,
            ..Default::default()
        };
        assert!(close_match(&requested, &candidate));
        for title in [
            "Other - Blue",
            "The Band - Blue remix",
            "The Band - Blue (Cover)",
            "Blue",
        ] {
            candidate.title = title.into();
            assert!(!close_match(&requested, &candidate));
        }
        candidate.title = "The Band - Blue".into();
        candidate.seconds = 211;
        assert!(!close_match(&requested, &candidate));
    }
    #[test]
    fn rejects_wrong_artist_version_duration_and_id() {
        let s = Song {
            title: "Song".into(),
            artist: "Artist".into(),
            seconds: 210,
            ..Default::default()
        };
        let mut c = s.clone();
        assert!(recording_matches(&s, &c));
        c.artist = "Other".into();
        assert!(!recording_matches(&s, &c));
        c = s.clone();
        c.title = "Song (remix)".into();
        assert!(!recording_matches(&s, &c));
        c = s.clone();
        c.seconds = 220;
        assert!(!recording_matches(&s, &c));
        let mut a = s.clone();
        a.video = "one".into();
        c = s;
        c.video = "two".into();
        assert!(!a.matches_metadata(&c));
    }
    #[test]
    fn profile_errors_fall_through_except_access_and_backoff() {
        let mut calls = vec![];
        with_profiles(|i| {
            calls.push(i);
            if calls.len() == 1 {
                bail!("format unavailable")
            }
            Ok(())
        })
        .unwrap();
        assert_eq!(calls.len(), 2);
        assert_ne!(calls[0], calls[1]);
        for error in [
            ProviderError::Temporary,
            ProviderError::Restricted,
            ProviderError::RateLimited,
            ProviderError::Verification,
        ] {
            let mut count = 0;
            let result: Result<()> = with_profiles(|_| {
                count += 1;
                Err(error.into())
            });
            assert!(result.is_err());
            assert_eq!(count, 1);
        }
    }
    #[test]
    fn age_gate_is_specific_to_one_upload() {
        let error = check_provider(b"timed out\nSign in to confirm your age").unwrap_err();
        assert!(restricted(&error));
        assert!(!restricted(&check_provider(b"HTTP Error 429").unwrap_err()));
    }
    #[test]
    fn single_video_lookup_preserves_playlists() {
        assert_eq!(
            single_id("https://youtu.be/o96Do5VDwEU?t=40"),
            Some("o96Do5VDwEU")
        );
        assert_eq!(
            single_id("https://music.youtube.com/watch?v=o96Do5VDwEU"),
            Some("o96Do5VDwEU")
        );
        assert!(single_id("https://www.youtube.com/watch?v=o96Do5VDwEU&list=PL123").is_none());
    }
    #[test]
    fn rate_limit_is_not_a_missing_video() {
        let e = check_provider(
            b"WARNING: HTTP Error 429: Too Many Requests\nERROR: This video is unavailable",
        )
        .unwrap_err();
        assert!(matches!(
            e.downcast_ref::<ProviderError>(),
            Some(ProviderError::RateLimited)
        ));
    }
    #[test]
    fn youtube_verification_is_actionable() {
        let error = check_provider(b"ERROR: [youtube] video: Sign in to confirm you are not a bot")
            .unwrap_err();
        assert!(matches!(
            error.downcast_ref::<ProviderError>(),
            Some(ProviderError::Verification)
        ));
        assert!(matches!(
            check_provider(b"private video")
                .unwrap_err()
                .downcast_ref::<ProviderError>(),
            Some(ProviderError::Restricted)
        ));
    }
    #[test]
    fn interrupted_transfers_are_retryable() {
        for msg in [
            "HTTP Error 502: Bad Gateway",
            "IncompleteRead(1024 bytes read)",
            "Remote end closed connection without response",
        ] {
            assert!(matches!(
                check_provider(msg.as_bytes())
                    .unwrap_err()
                    .downcast_ref::<ProviderError>(),
                Some(ProviderError::Temporary)
            ));
        }
    }
    #[test]
    fn spotify_tracks_and_playlist_rows() {
        assert_eq!(
            spotify_artist(&serde_json::json!({"artists":[{"name":"Ada"},{"name":"Eve"}]})),
            "Ada, Eve"
        );
        assert_eq!(
            spotify_artist(&serde_json::json!({"subtitle":"Ada"})),
            "Ada"
        );
    }
    #[test]
    fn merged_result_retains_playback_identity() {
        let song = Song {
            title: "虹".into(),
            artist: "Demo".into(),
            seconds: 182,
            ..Default::default()
        };
        let matched = Song {
            video: "https://example.org/id".into(),
            seconds: 183,
            ..song.clone()
        };
        let results = merge(vec![song.clone()], vec![matched.clone()]);
        assert_eq!(results.len(), 1);
        assert!(results[0].same_track(&song));
        assert_eq!(results[0].video, matched.video);
    }
    #[test]
    fn music_match_keeps_video_and_duration_together() {
        let mut rows = vec![];
        music_rows(
            &serde_json::json!({"contents":[{"musicResponsiveListItemRenderer":{
                "playlistItemData":{"videoId":"abcdefghijk"},
                "flexColumns":[
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"First Light"}]}}},
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Ada"},{"text":"3:20"}]}}}
                ]
            }}]}),
            &mut rows,
        );
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0].seconds, 200);
        assert!(rows[0].video.ends_with("abcdefghijk"));
        assert_eq!(rows[0].artist, "Ada");
    }
    #[test]
    fn matching() {
        let s = Song {
            title: "First Light".into(),
            artist: "Ada".into(),
            seconds: 200,
            ..Song::default()
        };
        let mut c = s.clone();
        c.artist = "Ada - Topic".into();
        assert_eq!(score(&s, &c), 100);
        c.title.push_str(" karaoke");
        c.seconds += 40;
        assert!(score(&s, &c) < 60);
    }
    #[test]
    fn audio_matcher_matches_real_world_fallbacks_and_rejects_spam() {
        let let_go = Song {
            title: "Let Go".into(),
            artist: "Ark Patrol - Topic".into(),
            seconds: 249,
            video: "https://www.youtube.com/watch?v=wtzeyRMdsDs".into(),
            ..Default::default()
        };
        let let_go_feat = Song {
            title: "Let Go (feat. Veronika Redd)".into(),
            artist: "Ark Patrol".into(),
            seconds: 248,
            video: "https://www.youtube.com/watch?v=6o5VDm27qSo".into(),
            ..Default::default()
        };
        assert!(acceptable_match(&let_go, &let_go_feat));
        assert!(match_score(&let_go, &let_go_feat) >= 85.0);

        let space_song = Song {
            title: "Space Song".into(),
            artist: "Beach House - Topic".into(),
            seconds: 321,
            video: "https://www.youtube.com/watch?v=m_npTC0Rvgg".into(),
            ..Default::default()
        };
        let space_ok = Song {
            title: "Space Song".into(),
            artist: "Beach House".into(),
            seconds: 320,
            video: "https://www.youtube.com/watch?v=4VX1P_X5ZvA".into(),
            ..Default::default()
        };
        assert!(acceptable_match(&space_song, &space_ok));

        let no_other = Song {
            title: "No Other Heart".into(),
            artist: "Release - Topic".into(),
            seconds: 174,
            video: "https://www.youtube.com/watch?v=f3cgcyx-oOQ".into(),
            ..Default::default()
        };
        let mac = Song {
            title: "No Other Heart".into(),
            artist: "Mac DeMarco".into(),
            seconds: 173,
            video: "https://www.youtube.com/watch?v=hvYVZqbBq4w".into(),
            ..Default::default()
        };
        assert!(acceptable_match(&no_other, &mac));

        let oomm = Song {
            title: "Out Of My Mind".into(),
            artist: "Gentrammel - Topic".into(),
            seconds: 174,
            video: "https://www.youtube.com/watch?v=ZDlvcQV8950".into(),
            ..Default::default()
        };
        let oomm_topic = Song {
            title: "Out of My Mind".into(),
            artist: "Gentrammel - Topic".into(),
            seconds: 174,
            video: "https://www.youtube.com/watch?v=xx5GhL-QaRY".into(),
            ..Default::default()
        };
        let oomm_mv = Song {
            title: "GENTRAMMEL - Out of My Mind (Official Music Video) ex. prod Promoting Sounds"
                .into(),
            artist: "Promoting Sounds".into(),
            seconds: 174,
            video: "https://www.youtube.com/watch?v=gFeZrkdfKZk".into(),
            ..Default::default()
        };
        assert!(acceptable_match(&oomm, &oomm_topic));
        assert!(acceptable_match(&oomm, &oomm_mv));
        assert!(match_score(&oomm, &oomm_topic) >= match_score(&oomm, &oomm_mv));

        let i_need = Song {
            title: "I need all of ya".into(),
            artist: "바카라뽕잇025".into(),
            seconds: 204,
            video: "https://www.youtube.com/watch?v=2Q2_U9eK7F8".into(),
            ..Default::default()
        };
        let spam = Song {
            title: "【26、kyokyo】展现少女曲线的小细节".into(),
            artist: "바카라뽕잇025".into(),
            seconds: 215,
            video: "https://www.youtube.com/watch?v=zmlrUKvmcSQ".into(),
            ..Default::default()
        };
        assert!(!acceptable_match(&i_need, &spam));

        let blue = Song {
            title: "Blue".into(),
            artist: "The Band - Topic".into(),
            seconds: 205,
            video: "https://www.youtube.com/watch?v=aaaaaaaaaaa".into(),
            ..Default::default()
        };
        for bad in [
            Song {
                title: "Blue Sky".into(),
                artist: "The Band".into(),
                seconds: 205,
                video: "https://www.youtube.com/watch?v=bbbbbbbbbbb".into(),
                ..Default::default()
            },
            Song {
                title: "Blue (Cover)".into(),
                artist: "The Band".into(),
                seconds: 205,
                video: "https://www.youtube.com/watch?v=ccccccccccc".into(),
                ..Default::default()
            },
            Song {
                title: "Blue (Slowed + Reverb)".into(),
                artist: "The Band".into(),
                seconds: 205,
                video: "https://www.youtube.com/watch?v=ddddddddddd".into(),
                ..Default::default()
            },
            Song {
                title: "Blue (Karaoke)".into(),
                artist: "The Band".into(),
                seconds: 205,
                video: "https://www.youtube.com/watch?v=eeeeeeeeeee".into(),
                ..Default::default()
            },
            Song {
                title: "Blue (1 Hour)".into(),
                artist: "The Band".into(),
                seconds: 205,
                video: "https://www.youtube.com/watch?v=fffffffffff".into(),
                ..Default::default()
            },
            Song {
                title: "Blue".into(),
                artist: "Other Artist".into(),
                seconds: 205,
                video: "https://www.youtube.com/watch?v=ggggggggggg".into(),
                ..Default::default()
            },
            Song {
                title: "Blue".into(),
                artist: "The Band".into(),
                seconds: 225,
                video: "https://www.youtube.com/watch?v=hhhhhhhhhhh".into(),
                ..Default::default()
            },
        ] {
            assert!(
                !acceptable_match(&blue, &bad),
                "should reject {:?}",
                bad.title
            );
        }
        let alive = Song {
            title: "Alive (Live at Wembley)".into(),
            artist: "Band".into(),
            seconds: 200,
            video: "https://www.youtube.com/watch?v=11111111111".into(),
            ..Default::default()
        };
        let alive_ok = Song {
            title: "Alive (Live at Wembley)".into(),
            artist: "Band - Topic".into(),
            seconds: 201,
            video: "https://www.youtube.com/watch?v=22222222222".into(),
            ..Default::default()
        };
        assert!(acceptable_match(&alive, &alive_ok));
    }
    #[test]
    fn parses_web_video_renderers_and_hour_durations() {
        assert_eq!(parse_duration_text("3:20"), 200);
        assert_eq!(parse_duration_text("1:02:03"), 3723);
        let mut rows = vec![];
        let mut seen = std::collections::HashSet::new();
        web_video_rows(
            &serde_json::json!({
                "contents": [{
                    "videoRenderer": {
                        "videoId": "6o5VDm27qSo",
                        "title": {"runs": [{"text": "Let Go (feat. Veronika Redd)"}]},
                        "ownerText": {"runs": [{"text": "Ark Patrol"}]},
                        "lengthText": {"simpleText": "4:09"},
                        "thumbnail": {"thumbnails": [{"url": "https://i.ytimg.com/vi/6o5VDm27qSo/hqdefault.jpg"}]}
                    }
                }, {
                    "compactVideoRenderer": {
                        "videoId": "abcdefghijk",
                        "title": {"simpleText": "Long Set"},
                        "shortBylineText": {"runs": [{"text": "DJ"}]},
                        "lengthText": {"runs": [{"text": "1:02:03"}]}
                    }
                }]
            }),
            &mut rows,
            &mut seen,
        );
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].title, "Let Go (feat. Veronika Redd)");
        assert_eq!(rows[0].artist, "Ark Patrol");
        assert_eq!(rows[0].seconds, 249);
        assert_eq!(rows[1].seconds, 3723);
        let mut music = vec![];
        music_rows(
            &serde_json::json!({"contents":[{"musicResponsiveListItemRenderer":{
                "playlistItemData":{"videoId":"abcdefghijk"},
                "flexColumns":[
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Epic"}]}}},
                    {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Composer"},{"text":"1:05:10"}]}}}
                ]
            }}]}),
            &mut music,
        );
        assert_eq!(music[0].seconds, 3910);
    }
    #[test]
    fn parses_stream_url_expiry() {
        assert_eq!(
            parse_url_expiry(
                "https://rr1.googlevideo.com/videoplayback?id=abc&expire=1798068186&itag=140"
            ),
            Some(1798068186)
        );
        assert_eq!(
            parse_url_expiry("https://rr1.googlevideo.com/videoplayback?itag=140"),
            None
        );
    }
    #[test]
    fn verification_and_rate_limit_do_not_fan_out_to_other_uploads() {
        let song = Song {
            title: "505".into(),
            artist: "Arctic Monkeys".into(),
            seconds: 253,
            video: "https://www.youtube.com/watch?v=qU9mHegkTc4".into(),
            ..Default::default()
        };
        assert!(!can_match_stream(
            &song,
            &ProviderError::Verification.into()
        ));
        assert!(!can_match_stream(&song, &ProviderError::RateLimited.into()));
        assert!(can_match_stream(&song, &ProviderError::Restricted.into()));
        assert!(can_match_stream(
            &song,
            &anyhow::anyhow!("No direct audio format")
        ));
        assert!(can_match(&song, &ProviderError::Verification.into()));
    }
    #[test]
    fn check_provider_classifies_curl_and_http_5xx_as_temporary() {
        for msg in [
            "curl: (22) The requested URL returned error: 503",
            "curl: (22) The requested URL returned error: 500",
            "curl: (22) The requested URL returned error: 502",
            "curl: (22) The requested URL returned error: 504",
            "curl: (28) Operation timed out after 8001 milliseconds",
            "curl: (56) Recv failure: Connection reset by peer",
            "curl: (18) transfer closed with 1234 bytes remaining to read",
            "curl: (35) SSL connect error",
            "curl: (6) Could not resolve host: music.youtube.com",
            "curl: (7) Failed to connect to www.youtube.com port 443",
            "Incomplete audio transfer",
            "Inconsistent audio range",
            "Media link expired again",
        ] {
            assert!(
                matches!(
                    check_provider(msg.as_bytes())
                        .unwrap_err()
                        .downcast_ref::<ProviderError>(),
                    Some(ProviderError::Temporary)
                ),
                "expected Temporary for {msg:?}"
            );
        }
    }
    #[test]
    fn ranks_official_album_topic_above_blank_album_vinyl_and_rejects_mashups() {
        let target = Song {
            title: "My Kind of Woman".into(),
            artist: "Mac DeMarco".into(),
            album: String::new(),
            seconds: 190,
            video: "https://www.youtube.com/watch?v=1_tjOgqG8Yc".into(),
            ..Default::default()
        };
        let vinyl = Song {
            title: "Mac DeMarco - My Kind Of Woman [Vinyl]".into(),
            artist: "Vinyl.FM".into(),
            album: String::new(),
            seconds: 190,
            video: "https://www.youtube.com/watch?v=4m2tx28yqLU".into(),
            ..Default::default()
        };
        let topic = Song {
            title: "My Kind of Woman".into(),
            artist: "Mac DeMarco - Topic".into(),
            album: "2".into(),
            seconds: 190,
            video: "https://www.youtube.com/watch?v=aaaaaaaaaaa".into(),
            ..Default::default()
        };
        let mashup = Song {
            title: "Mac DeMarco - My Kind of Woman (Mashup)".into(),
            artist: "DJ".into(),
            album: String::new(),
            seconds: 190,
            video: "https://www.youtube.com/watch?v=bbbbbbbbbbb".into(),
            ..Default::default()
        };
        assert!(acceptable_match(&target, &topic));
        assert!(!acceptable_match(&target, &mashup));
        assert!(match_score(&target, &topic) > match_score(&target, &vinyl));
        let mut ranked = [vinyl, topic];
        ranked.sort_by_key(|c| {
            std::cmp::Reverse((
                !target.album.is_empty() && c.album.eq_ignore_ascii_case(&target.album),
                (match_score(&target, c) * 100.0).round() as i32,
            ))
        });
        assert_eq!(ranked[0].artist, "Mac DeMarco - Topic");
    }
}
