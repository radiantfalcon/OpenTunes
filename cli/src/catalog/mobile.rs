// Direct audio resolution and resumable transfers, following Android's
// InnerTubeStreamResolver and Desktop's ClientProfilePolicy. Never persist signed URLs.
use super::*;
use std::sync::LazyLock;

const PLAYER_WWW: &str = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false";
const PLAYER_GAPI: &str = "https://youtubei.googleapis.com/youtubei/v1/player?prettyPrint=false";
const VISITOR_URL: &str = "https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false";
const COOLDOWN_MS: u64 = 300_000;

struct ClientProfile {
    client_name: &'static str,
    client_version: &'static str,
    client_id: &'static str,
    agent: &'static str,
    body_user_agent: Option<&'static str>,
    endpoint: &'static str,
    origin: Option<&'static str>,
    referer: Option<&'static str>,
    device_make: Option<&'static str>,
    device_model: Option<&'static str>,
    platform: Option<&'static str>,
    os_name: &'static str,
    os_version: &'static str,
    android_sdk: Option<u32>,
    client_screen: Option<&'static str>,
    time_zone: Option<&'static str>,
    utc_offset_minutes: Option<i32>,
    html5_pref: bool,
}

impl ClientProfile {
    fn media_headers(&self) -> Vec<(String, String)> {
        let mut h = vec![("User-Agent".into(), self.agent.into())];
        if let Some(origin) = self.origin {
            h.push(("Origin".into(), origin.into()));
        }
        if let Some(referer) = self.referer {
            h.push(("Referer".into(), referer.into()));
        }
        h
    }
}

// Ordered with VISIONOS 1.02 (RealityDevice17,1 + Safari UA + html5Preference)
// first: verified returning direct audio streams that accept open GET and
// byte-range seeks past 1 MB with zero PoToken or JS deciphering.
const PROFILES: [ClientProfile; 8] = [
    ClientProfile {
        client_name: "VISIONOS",
        client_version: "1.02",
        client_id: "101",
        agent: "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15",
        body_user_agent: Some("Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15"),
        endpoint: PLAYER_WWW,
        origin: None,
        referer: None,
        device_make: Some("Apple"),
        device_model: Some("RealityDevice17,1"),
        platform: None,
        os_name: "visionOS",
        os_version: "26.5.23O471",
        android_sdk: None,
        client_screen: None,
        time_zone: Some("UTC"),
        utc_offset_minutes: Some(0),
        html5_pref: true,
    },
    ClientProfile {
        client_name: "IOS",
        client_version: "21.03.2",
        client_id: "5",
        agent: "com.google.ios.youtube/21.03.2(iPhone16,2; U; CPU iOS 18_7_2 like Mac OS X; US)",
        body_user_agent: None,
        endpoint: PLAYER_WWW,
        origin: None,
        referer: None,
        device_make: Some("Apple"),
        device_model: Some("iPhone16,2"),
        platform: Some("MOBILE"),
        os_name: "iOS",
        os_version: "18.7.2.22H124",
        android_sdk: None,
        client_screen: Some("WATCH"),
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: false,
    },
    ClientProfile {
        client_name: "ANDROID",
        client_version: "21.03.36",
        client_id: "3",
        agent: "com.google.android.youtube/21.03.36 (Linux; U; Android 15; US) gzip",
        body_user_agent: None,
        endpoint: PLAYER_GAPI,
        origin: None,
        referer: None,
        device_make: None,
        device_model: None,
        platform: Some("MOBILE"),
        os_name: "Android",
        os_version: "16",
        android_sdk: Some(36),
        client_screen: Some("WATCH"),
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: false,
    },
    ClientProfile {
        client_name: "TVHTML5",
        client_version: "7.20260707.07.00",
        client_id: "7",
        agent: "Mozilla/5.0 (SMART-TV; LINUX; Tizen 4.0) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 TV Safari/537.36",
        body_user_agent: None,
        endpoint: PLAYER_WWW,
        origin: Some("https://www.youtube.com"),
        referer: Some("https://www.youtube.com/"),
        device_make: Some("Samsung"),
        device_model: Some("SmartTV"),
        platform: Some("TV"),
        os_name: "Tizen",
        os_version: "4.0",
        android_sdk: None,
        client_screen: Some("WATCH"),
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: true,
    },
    ClientProfile {
        client_name: "ANDROID_VR",
        client_version: "1.43.32",
        client_id: "28",
        agent: "com.google.android.apps.youtube.vr.oculus/1.43.32 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        body_user_agent: None,
        endpoint: PLAYER_WWW,
        origin: None,
        referer: None,
        device_make: Some("Oculus"),
        device_model: Some("Quest 3"),
        platform: Some("MOBILE"),
        os_name: "Android",
        os_version: "12L",
        android_sdk: Some(32),
        client_screen: None,
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: false,
    },
    ClientProfile {
        client_name: "ANDROID_VR",
        client_version: "1.65.10",
        client_id: "28",
        agent: "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 14; eureka-user Build/UP1A.231005.007.A1) gzip",
        body_user_agent: None,
        endpoint: PLAYER_WWW,
        origin: None,
        referer: None,
        device_make: Some("Oculus"),
        device_model: Some("Quest 3"),
        platform: Some("MOBILE"),
        os_name: "Android",
        os_version: "14",
        android_sdk: Some(34),
        client_screen: None,
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: false,
    },
    ClientProfile {
        client_name: "ANDROID_MUSIC",
        client_version: "8.39.42",
        client_id: "21",
        agent: "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 15; en_US; Pixel 9 Pro Build/AD1A.240905.004) gzip",
        body_user_agent: None,
        endpoint: PLAYER_WWW,
        origin: None,
        referer: None,
        device_make: Some("Google"),
        device_model: Some("Pixel 9 Pro"),
        platform: Some("MOBILE"),
        os_name: "Android",
        os_version: "15",
        android_sdk: Some(35),
        client_screen: None,
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: false,
    },
    ClientProfile {
        client_name: "IOS",
        client_version: "21.29.1",
        client_id: "5",
        agent: "com.google.ios.youtube/21.29.1 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
        body_user_agent: None,
        endpoint: PLAYER_WWW,
        origin: None,
        referer: None,
        device_make: Some("Apple"),
        device_model: Some("iPhone16,2"),
        platform: Some("MOBILE"),
        os_name: "iOS",
        os_version: "18.3.2.22D82",
        android_sdk: None,
        client_screen: None,
        time_zone: None,
        utc_offset_minutes: None,
        html5_pref: false,
    },
];

struct ClientPolicy {
    cooldown_ms: u64,
    preferred: Option<usize>,
    cooldown_until: [u64; PROFILES.len()],
    last_stand_down: Option<(u64, ProviderError)>,
}

impl ClientPolicy {
    const fn new(cooldown_ms: u64) -> Self {
        Self {
            cooldown_ms,
            preferred: None,
            cooldown_until: [0; PROFILES.len()],
            last_stand_down: None,
        }
    }

    fn ordered(&mut self, now_ms: u64) -> Vec<usize> {
        // Keep PROFILES indices stable while preferring ANDROID_VR 1.43.32 (4)
        // and 1.65.10 (5) right behind VISIONOS (0) to avoid IOS's 1 MB 403 wall.
        // Skip ANDROID_MUSIC (6): unauthenticated calls always return LOGIN_REQUIRED
        // ("Please sign in"), overwriting real UNPLAYABLE errors from other clients.
        const ORDER: [usize; 7] = [0, 4, 5, 1, 2, 3, 7];
        let mut active = Vec::with_capacity(ORDER.len());
        for i in ORDER {
            let until = &mut self.cooldown_until[i];
            if *until > 0 && now_ms >= *until {
                *until = 0;
            }
            if *until == 0 {
                active.push(i);
            }
        }
        if !active.is_empty() {
            if let Some((until, _)) = self.last_stand_down {
                if now_ms >= until {
                    self.last_stand_down = None;
                }
            }
        }
        if let Some(pref) = self.preferred {
            if let Some(pos) = active.iter().position(|&i| i == pref) {
                active.remove(pos);
                active.insert(0, pref);
            }
        }
        active
    }

    fn cooldown_error(&self, now_ms: u64) -> Option<ProviderError> {
        self.last_stand_down
            .filter(|(until, _)| now_ms < *until)
            .map(|(_, err)| err)
    }

    fn record_success(&mut self, idx: usize) {
        self.cooldown_until[idx] = 0;
        self.preferred = Some(idx);
        self.last_stand_down = None;
    }

    fn should_stand_down(http_code: Option<u16>, _status: &str, reason: &str) -> bool {
        let lower = reason.trim().to_ascii_lowercase();
        let is_age_gate = lower.contains("age")
            || lower.contains("inappropriate for some users")
            || lower.contains("inappropriate for some audiences");
        if matches!(http_code, Some(400 | 429))
            || (matches!(http_code, Some(403 | 410)) && !is_age_gate)
        {
            return true;
        }
        // Only stand down a client on actual bot-verification gates, NOT a
        // single video's "Please sign in" LOGIN_REQUIRED (e.g. private/unavailable).
        !is_age_gate && lower.contains("not a bot")
    }

    fn record_failure(
        &mut self,
        idx: usize,
        http_code: Option<u16>,
        status: &str,
        reason: &str,
        now_ms: u64,
    ) -> bool {
        if !Self::should_stand_down(http_code, status, reason) {
            return false;
        }
        // Brief HTTP 429 bursts should not banish the primary profile for 5 full minutes.
        let duration = if http_code == Some(429) {
            self.cooldown_ms.min(15_000)
        } else {
            self.cooldown_ms
        };
        let until = now_ms.saturating_add(duration);
        self.cooldown_until[idx] = until;
        if self.preferred == Some(idx) {
            self.preferred = None;
        }
        let lower = reason.to_ascii_lowercase();
        let kind = if http_code == Some(429) {
            Some(ProviderError::RateLimited)
        } else if lower.contains("not a bot") {
            Some(ProviderError::Verification)
        } else {
            None
        };
        if let Some(err) = kind {
            self.last_stand_down = Some((until, err));
        }
        true
    }
}

const VERIFICATION_BACKOFF_MS: u64 = 30_000;
static POLICY: Mutex<ClientPolicy> = Mutex::new(ClientPolicy::new(COOLDOWN_MS));
static VERIFICATION_UNTIL: Mutex<u64> = Mutex::new(0);
static VISITOR_DATA: Mutex<Option<String>> = Mutex::new(None);
static LAST_VISITOR_TRY: Mutex<u64> = Mutex::new(0);
static EPOCH: LazyLock<Instant> = LazyLock::new(Instant::now);

pub(super) fn in_verification_backoff() -> bool {
    let until = *VERIFICATION_UNTIL.lock().unwrap();
    until > 0 && now_ms() < until
}

fn mark_verification_backoff() {
    *VERIFICATION_UNTIL.lock().unwrap() = now_ms().saturating_add(VERIFICATION_BACKOFF_MS);
}

fn clear_verification_backoff() {
    *VERIFICATION_UNTIL.lock().unwrap() = 0;
}

fn now_ms() -> u64 {
    EPOCH.elapsed().as_millis() as u64 + 1
}

pub(super) fn visitor_data() -> Option<String> {
    VISITOR_DATA.lock().unwrap().clone()
}

pub(super) fn update_visitor_data(root: &Value) -> bool {
    let Some(v) = root
        .pointer("/responseContext/visitorData")
        .and_then(Value::as_str)
        .map(str::trim)
        .filter(|s| !s.is_empty())
    else {
        return false;
    };
    let mut slot = VISITOR_DATA.lock().unwrap();
    let changed = slot.as_deref() != Some(v);
    if changed {
        *slot = Some(v.to_owned());
    }
    changed
}

fn ensure_visitor_data(stop: Option<&AtomicBool>) -> Option<String> {
    if let Some(v) = visitor_data() {
        return Some(v);
    }
    {
        let mut last = LAST_VISITOR_TRY.lock().unwrap();
        let now = now_ms();
        if *last > 0 && now.saturating_sub(*last) < 10_000 {
            return None;
        }
        *last = now;
    }
    let body = serde_json::json!({
        "context": { "client": { "clientName": "VISIONOS", "clientVersion": "1.02", "hl": "en", "gl": "US" } }
    });
    let mut cmd = Command::new("curl");
    cmd.args([
        "-q",
        "-fsS",
        "--connect-timeout",
        "3",
        "--max-time",
        "4",
        "--compressed",
        "-A",
        PROFILES[0].agent,
        "-H",
        "Content-Type: application/json",
        "-d",
        &body.to_string(),
        VISITOR_URL,
    ]);
    let raw = match stop {
        Some(flag) => live_output(&mut cmd, flag).ok()?,
        None => output(&mut cmd).ok()?,
    };
    let root: Value = serde_json::from_slice(&raw).ok()?;
    update_visitor_data(&root);
    visitor_data()
}

pub(super) fn warm_up() {
    let _ = ensure_visitor_data(None);
}

fn client_index_for_url(url: &str) -> Option<usize> {
    let query = url.split_once('?')?.1.split('#').next()?;
    let mut c = "";
    let mut cver = "";
    for pair in query.split('&') {
        if let Some((k, v)) = pair.split_once('=') {
            if k == "c" {
                c = v;
            } else if k == "cver" {
                cver = v;
            }
        }
    }
    if c.is_empty() {
        return None;
    }
    if !cver.is_empty() {
        if let Some(i) = PROFILES
            .iter()
            .position(|p| p.client_name.eq_ignore_ascii_case(c) && p.client_version == cver)
        {
            return Some(i);
        }
    }
    PROFILES
        .iter()
        .position(|p| p.client_name.eq_ignore_ascii_case(c))
}

fn record_url_failure(policy: &mut ClientPolicy, url: &str, err: &str, now: u64) -> bool {
    let Some(code) = parse_http_status(err).filter(|c| matches!(c, 403 | 410)) else {
        return false;
    };
    let Some(idx) = client_index_for_url(url) else {
        return false;
    };
    if idx == 0 {
        // VISIONOS 403s are typically stale visitorData; refresh it cleanly while keeping
        // LAST_VISITOR_TRY intact so the 10-second guard prevents tight /visitor_id loops.
        *VISITOR_DATA.lock().unwrap() = None;
        return false;
    }
    policy.record_failure(idx, Some(code), "CDN_STREAM", err, now)
}

pub(super) fn report_stream_failure(url: &str, err: &str) {
    record_url_failure(&mut POLICY.lock().unwrap(), url, err, now_ms());
}

#[derive(Clone, Debug)]
pub(super) struct VideoDetails {
    pub title: String,
    pub author: String,
    pub seconds: u64,
}

pub(super) struct PlaybackStream {
    pub url: String,
    pub duration: u64,
    pub headers: Vec<(String, String)>,
    pub fallback_hls: Option<String>,
}

pub(super) struct DirectError {
    pub err: anyhow::Error,
    pub details: Option<VideoDetails>,
    pub unplayable: bool,
}

struct Audio {
    url: String,
    size: Option<u64>,
    duration: u64,
    itag: u64,
    modified: String,
    headers: Vec<(String, String)>,
    fallback_hls: Option<String>,
}

fn media_url(url: &str) -> bool {
    url.strip_prefix("https://")
        .and_then(|s| s.split_once('/'))
        .is_some_and(|(host, _)| {
            host.ends_with(".googlevideo.com")
                && host
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'-'))
        })
}

fn extract_video_details(data: &Value, id: &str) -> Option<VideoDetails> {
    let details = data.get("videoDetails")?;
    if details["videoId"].as_str() != Some(id) {
        return None;
    }
    let title = field(details, "title");
    let author = field(details, "author");
    let seconds = field(details, "lengthSeconds").parse::<u64>().unwrap_or(0);
    if title.is_empty() && author.is_empty() && seconds == 0 {
        return None;
    }
    Some(VideoDetails {
        title,
        author,
        seconds,
    })
}

fn parse_response(
    song: &Song,
    id: &str,
    data: &Value,
    max_diff: u64,
) -> (Result<Audio>, Option<VideoDetails>, String, String) {
    let details = extract_video_details(data, id);
    let status_obj = &data["playabilityStatus"];
    let status = field(status_obj, "status");
    let reason = field(status_obj, "reason");
    if status != "OK" {
        if let Err(e) = check_provider(reason.as_bytes()) {
            return (Err(e), details, status, reason);
        }
        if status.eq_ignore_ascii_case("LOGIN_REQUIRED") {
            if status_obj
                .to_string()
                .contains("ACCOUNT_EVENT_TRIGGER_VISITOR_SUSPICIOUS_REQUEST")
            {
                return (
                    Err(ProviderError::Verification.into()),
                    details,
                    status,
                    reason,
                );
            }
            return (
                Err(ProviderError::Restricted.into()),
                details,
                status,
                reason,
            );
        }
        return (
            Err(anyhow::anyhow!("No direct audio available")),
            details,
            status,
            reason,
        );
    }
    let audio = (|| -> Result<Audio> {
        let vd = &data["videoDetails"];
        ensure!(vd["videoId"] == id, "Unexpected recording");
        let duration = field(vd, "lengthSeconds").parse::<u64>()?;
        ensure!(
            duration > 0 && (song.seconds == 0 || song.seconds.abs_diff(duration) <= max_diff),
            "Recording duration mismatch"
        );
        let formats = data["streamingData"]["adaptiveFormats"]
            .as_array()
            .context("No audio formats")?;
        let best = formats
            .iter()
            .filter_map(|f| {
                let mime = f["mimeType"].as_str()?;
                let url = f["url"].as_str()?;
                if !mime.starts_with("audio/")
                    || !media_url(url)
                    || f["audioTrack"]["audioIsDefault"] == false
                {
                    return None;
                }
                let size = field(f, "contentLength").parse::<u64>().ok();
                if size == Some(0) {
                    return None;
                }
                let rate = f["bitrate"]
                    .as_u64()
                    .or_else(|| f["averageBitrate"].as_u64())
                    .unwrap_or(0);
                let preferred = (96_000..=192_000).contains(&rate);
                Some((
                    (preferred, preferred && mime.starts_with("audio/mp4"), rate),
                    url,
                    size,
                    f["itag"].as_u64()?,
                    field(f, "lastModified"),
                ))
            })
            .max_by_key(|f| f.0)
            .context("No direct audio format")?;
        Ok(Audio {
            url: best.1.into(),
            duration,
            size: best.2,
            itag: best.3,
            modified: best.4,
            headers: vec![],
            fallback_hls: parse_hls_manifest(data),
        })
    })();
    (audio, details, status, reason)
}

#[cfg(test)]
fn parse(song: &Song, id: &str, data: &Value) -> Result<Audio> {
    parse_response(song, id, data, 3).0
}

fn hls_audio_uri(master_m3u8: &str) -> Option<String> {
    master_m3u8
        .lines()
        .filter(|line| line.contains("TYPE=AUDIO") && line.contains("URI=\""))
        .filter_map(|line| {
            let uri = line.split_once("URI=\"")?.1.split_once('"')?.0;
            media_url(uri).then(|| uri.to_owned())
        })
        .next_back()
}

pub(super) fn resolve_hls_audio(
    master_url: &str,
    agent: &str,
    stop: Option<&AtomicBool>,
) -> String {
    let mut cmd = Command::new("curl");
    cmd.args([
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
        agent,
        "--",
        master_url,
    ]);
    let res = match stop {
        Some(flag) => live_output(&mut cmd, flag),
        None => output(&mut cmd),
    };
    res.ok()
        .and_then(|bytes| String::from_utf8(bytes).ok())
        .and_then(|text| hls_audio_uri(&text))
        .unwrap_or_else(|| master_url.to_owned())
}

fn parse_hls_manifest(data: &Value) -> Option<String> {
    let url = field(&data["streamingData"], "hlsManifestUrl");
    media_url(&url).then_some(url)
}

fn build_player_body(profile: &ClientProfile, id: &str, visitor: Option<&str>) -> String {
    let mut client = serde_json::Map::new();
    client.insert("clientName".into(), profile.client_name.into());
    client.insert("clientVersion".into(), profile.client_version.into());
    client.insert("hl".into(), "en".into());
    client.insert("gl".into(), "US".into());
    if let Some(platform) = profile.platform {
        client.insert("platform".into(), platform.into());
    }
    client.insert("osName".into(), profile.os_name.into());
    client.insert("osVersion".into(), profile.os_version.into());
    if let Some(ua) = profile.body_user_agent {
        client.insert("userAgent".into(), ua.into());
    }
    if let Some(v) = visitor {
        client.insert("visitorData".into(), v.into());
    }
    if let Some(make) = profile.device_make {
        client.insert("deviceMake".into(), make.into());
    }
    if let Some(model) = profile.device_model {
        client.insert("deviceModel".into(), model.into());
    }
    if let Some(sdk) = profile.android_sdk {
        client.insert("androidSdkVersion".into(), sdk.into());
    }
    if let Some(screen) = profile.client_screen {
        client.insert("clientScreen".into(), screen.into());
    }
    if let Some(tz) = profile.time_zone {
        client.insert("timeZone".into(), tz.into());
    }
    if let Some(offset) = profile.utc_offset_minutes {
        client.insert("utcOffsetMinutes".into(), offset.into());
    }
    let mut payload = serde_json::json!({
        "context": { "client": client },
        "videoId": id,
        "contentCheckOk": true,
        "racyCheckOk": true,
    });
    if profile.html5_pref {
        payload["playbackContext"] = serde_json::json!({
            "contentPlaybackContext": { "html5Preference": "HTML5_PREF_WANTS" }
        });
    }
    payload.to_string()
}

fn parse_http_status(msg: &str) -> Option<u16> {
    let lower = msg.to_ascii_lowercase();
    for needle in ["returned error: ", "http error ", "returned "] {
        if let Some(rest) = lower.split_once(needle).map(|(_, r)| r) {
            let code: String = rest.chars().take_while(|c| c.is_ascii_digit()).collect();
            if let Ok(n) = code.parse::<u16>() {
                return Some(n);
            }
        }
    }
    if lower.contains("403 forbidden") {
        return Some(403);
    }
    if lower.contains("410 gone") {
        return Some(410);
    }
    None
}

fn error_rank(err: &anyhow::Error, status: &str) -> u8 {
    match err.downcast_ref::<ProviderError>() {
        Some(ProviderError::RateLimited) => 5,
        Some(ProviderError::Verification) => 4,
        Some(ProviderError::Restricted) => 3,
        None if status.eq_ignore_ascii_case("UNPLAYABLE") => 2,
        Some(ProviderError::Temporary) => 1,
        None => 0,
    }
}

fn run_player_request(
    profile: &ClientProfile,
    id: &str,
    visitor: Option<&str>,
    stop: Option<&AtomicBool>,
) -> std::result::Result<Vec<u8>, (anyhow::Error, Option<u16>)> {
    let body = build_player_body(profile, id, visitor);
    let mut cmd = Command::new("curl");
    cmd.args([
        "-q",
        "-fsS",
        "--max-time",
        "6",
        "--max-filesize",
        "4194304",
        "--compressed",
        "-A",
        profile.agent,
        "-H",
        "Content-Type: application/json",
        "-H",
        &format!("X-YouTube-Client-Name: {}", profile.client_id),
        "-H",
        &format!("X-YouTube-Client-Version: {}", profile.client_version),
    ]);
    if let Some(v) = visitor {
        cmd.arg("-H").arg(format!("X-Goog-Visitor-Id: {v}"));
    }
    if let Some(origin) = profile.origin {
        cmd.arg("-H").arg(format!("Origin: {origin}"));
    }
    if let Some(referer) = profile.referer {
        cmd.arg("-H").arg(format!("Referer: {referer}"));
    }
    cmd.args(["-d", &body, profile.endpoint]);
    let res = match stop {
        Some(flag) => live_output(&mut cmd, flag),
        None => output(&mut cmd),
    };
    res.map_err(|e| {
        let code = parse_http_status(&e.to_string());
        (e, code)
    })
}

fn open_stream_ok(url: &str, headers: &[(String, String)], stop: Option<&AtomicBool>) -> bool {
    use std::io::Read;
    if stop.is_some_and(|flag| flag.load(Ordering::Relaxed)) {
        return false;
    }
    let mut cmd = Command::new("curl");
    cmd.args([
        "-q",
        "-fsSL",
        "--proto",
        "=https",
        "--connect-timeout",
        "3",
        "--max-time",
        "4",
    ]);
    apply_headers(&mut cmd, headers);
    let Ok(mut child) = cmd
        .args(["--", url])
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .spawn()
    else {
        return false;
    };
    let mut byte = [0u8; 1];
    let ok = child
        .stdout
        .take()
        .is_some_and(|mut out| out.read(&mut byte).is_ok_and(|n| n == 1));
    let _ = child.kill();
    let _ = child.wait();
    ok
}

fn resolve_audio(
    song: &Song,
    max_diff: u64,
    for_playback: bool,
    stop: Option<&AtomicBool>,
) -> std::result::Result<(Audio, Option<VideoDetails>), DirectError> {
    let id = match song
        .video
        .strip_prefix("https://www.youtube.com/watch?v=")
        .filter(|id| valid_id(id))
    {
        Some(id) => id,
        None => {
            return Err(DirectError {
                err: anyhow::anyhow!("Invalid video ID"),
                details: None,
                unplayable: false,
            })
        }
    };
    let (ordered, cooldown_err) = {
        let mut policy = POLICY.lock().unwrap();
        let now = now_ms();
        let list = policy.ordered(now);
        let err = if list.is_empty() {
            policy.cooldown_error(now)
        } else {
            None
        };
        (list, err)
    };
    if ordered.is_empty() {
        let err = cooldown_err
            .map(Into::into)
            .unwrap_or_else(|| anyhow::anyhow!("Provider unavailable"));
        return Err(DirectError {
            err,
            details: None,
            unplayable: false,
        });
    }
    let _ = ensure_visitor_data(stop);
    let mut details: Option<VideoDetails> = None;
    let mut best_err: Option<(u8, anyhow::Error)> = None;
    let mut saw_any_response = false;
    let mut verification_hits = 0u8;
    let mut unplayable_hits = 0u8;
    for idx in ordered {
        if stop.is_some_and(|flag| flag.load(Ordering::Relaxed)) {
            return Err(DirectError {
                err: anyhow::anyhow!("Playback cancelled"),
                details,
                unplayable: false,
            });
        }
        let profile = &PROFILES[idx];
        let mut retried_visitor = false;
        loop {
            let visitor = visitor_data();
            let raw = match run_player_request(profile, id, visitor.as_deref(), stop) {
                Ok(raw) => raw,
                Err((e, code)) => {
                    if matches!(code, Some(400 | 403 | 410 | 429)) {
                        POLICY.lock().unwrap().record_failure(
                            idx,
                            code,
                            "",
                            &e.to_string(),
                            now_ms(),
                        );
                    }
                    let rank = error_rank(&e, "");
                    if best_err.as_ref().is_none_or(|(r, _)| rank > *r) {
                        best_err = Some((rank, e));
                    }
                    break;
                }
            };
            saw_any_response = true;
            let data: Value = match serde_json::from_slice(&raw) {
                Ok(v) => v,
                Err(e) => {
                    if best_err.is_none() {
                        best_err = Some((0, e.into()));
                    }
                    break;
                }
            };
            let fresh_visitor = update_visitor_data(&data);
            let (parsed, found_details, status, reason) = parse_response(song, id, &data, max_diff);
            if let Some(d) = found_details {
                if details.as_ref().is_none_or(|prev| {
                    (prev.seconds == 0 && d.seconds > 0)
                        || (prev.author.is_empty() && !d.author.is_empty())
                        || (!prev.author.to_ascii_lowercase().ends_with("- topic")
                            && d.author.to_ascii_lowercase().ends_with("- topic"))
                }) {
                    details = Some(d);
                }
            }
            match parsed {
                Ok(mut audio) => {
                    audio.headers = profile.media_headers();
                    // Verify non-primary fallback clients allow open GET streaming
                    // (e.g. IOS 21.03.2 returns 403 on open GET and past 1 MB).
                    if for_playback && idx != 0 && !open_stream_ok(&audio.url, &audio.headers, stop)
                    {
                        if let Some(master) = audio.fallback_hls.take() {
                            audio.url = resolve_hls_audio(&master, profile.agent, stop);
                            audio.size = None;
                            clear_verification_backoff();
                            POLICY.lock().unwrap().record_success(idx);
                            return Ok((audio, details));
                        }
                        POLICY.lock().unwrap().record_failure(
                            idx,
                            Some(403),
                            "CDN_PROBE_403",
                            "Stream rejected open GET",
                            now_ms(),
                        );
                        break;
                    }
                    clear_verification_backoff();
                    POLICY.lock().unwrap().record_success(idx);
                    return Ok((audio, details));
                }
                Err(e) => {
                    if for_playback && status == "OK" {
                        if let Some(master) = parse_hls_manifest(&data) {
                            let duration = field(&data["videoDetails"], "lengthSeconds")
                                .parse::<u64>()
                                .unwrap_or(song.seconds);
                            if duration > 0
                                && (song.seconds == 0
                                    || song.seconds.abs_diff(duration) <= max_diff)
                            {
                                let hls_url = resolve_hls_audio(&master, profile.agent, stop);
                                clear_verification_backoff();
                                POLICY.lock().unwrap().record_success(idx);
                                return Ok((
                                    Audio {
                                        url: hls_url,
                                        size: None,
                                        duration,
                                        itag: 0,
                                        modified: String::new(),
                                        headers: profile.media_headers(),
                                        fallback_hls: None,
                                    },
                                    details,
                                ));
                            }
                        }
                    }
                    if !retried_visitor
                        && visitor.is_none()
                        && fresh_visitor
                        && status.eq_ignore_ascii_case("LOGIN_REQUIRED")
                    {
                        retried_visitor = true;
                        continue;
                    }
                    let is_verification = matches!(
                        e.downcast_ref::<ProviderError>(),
                        Some(ProviderError::Verification)
                    );
                    POLICY.lock().unwrap().record_failure(
                        idx,
                        Some(200),
                        &status,
                        if is_verification {
                            "not a bot"
                        } else {
                            &reason
                        },
                        now_ms(),
                    );
                    if is_verification {
                        verification_hits = verification_hits.saturating_add(1);
                        mark_verification_backoff();
                    }
                    let lower_reason = reason.to_ascii_lowercase();
                    if status.eq_ignore_ascii_case("UNPLAYABLE")
                        && (lower_reason.contains("not available")
                            || lower_reason.contains("unavailable"))
                    {
                        unplayable_hits = unplayable_hits.saturating_add(1);
                    }
                    let rank = error_rank(&e, &status);
                    if best_err.as_ref().is_none_or(|(r, _)| rank > *r) {
                        best_err = Some((rank, e));
                    }
                    break;
                }
            }
        }
        // Stop immediately on HTTP 429, or once two clients confirm either
        // session verification or an unavailable upload.
        if best_err.as_ref().is_some_and(|(_, e)| {
            matches!(
                e.downcast_ref::<ProviderError>(),
                Some(ProviderError::RateLimited)
            )
        }) || verification_hits >= 2
            || unplayable_hits >= 2
        {
            break;
        }
    }
    let err = best_err.map(|(_, e)| e).unwrap_or_else(|| {
        if saw_any_response {
            anyhow::anyhow!("No direct audio available")
        } else {
            anyhow::anyhow!("Provider unavailable")
        }
    });
    Err(DirectError {
        err,
        details,
        unplayable: unplayable_hits >= 2,
    })
}

pub(super) fn resolve_playback_stream(
    song: &Song,
    stop: Option<&AtomicBool>,
) -> Result<PlaybackStream> {
    let (audio, _) = resolve_audio(song, 15, true, stop).map_err(|d| d.err)?;
    Ok(PlaybackStream {
        url: audio.url,
        duration: audio.duration,
        headers: audio.headers,
        fallback_hls: audio.fallback_hls,
    })
}

fn apply_headers(cmd: &mut Command, headers: &[(String, String)]) {
    for (k, v) in headers {
        if k.eq_ignore_ascii_case("user-agent") {
            cmd.arg("-A").arg(v);
        } else {
            cmd.arg("-H").arg(format!("{k}: {v}"));
        }
    }
}

pub(super) fn download(
    song: &Song,
    dir: &Path,
    max_diff: u64,
) -> std::result::Result<(String, u64), DirectError> {
    let (mut stream, details) = resolve_audio(song, max_diff, false, None)?;
    let file = dir.join("direct.audio");
    if let Some(size) = stream.size {
        match ranges(
            song,
            &mut stream,
            size,
            &file,
            &dir.join("headers"),
            max_diff,
        ) {
            Ok(()) => return Ok((file.to_string_lossy().into_owned(), stream.duration)),
            Err(e) if terminal(&e) => {
                return Err(DirectError {
                    err: e,
                    details,
                    unplayable: false,
                })
            }
            Err(_) => {}
        }
    }
    // A CDN may ignore Range or omit contentLength. Start a separate
    // transfer so a full response cannot be appended to a partial file.
    let full = dir.join("whole.audio");
    let mut cmd = Command::new("curl");
    cmd.args([
        "-q",
        "-fsSL",
        "--proto",
        "=https",
        "--connect-timeout",
        "6",
        "--speed-limit",
        "1024",
        "--speed-time",
        "25",
    ]);
    apply_headers(&mut cmd, &stream.headers);
    if let Some(size) = stream.size {
        cmd.arg("--max-filesize").arg(size.to_string());
    }
    output(cmd.arg("-o").arg(&full).args(["--", &stream.url])).map_err(|err| DirectError {
        err,
        details: details.clone(),
        unplayable: false,
    })?;
    let actual = full
        .metadata()
        .map_err(|err| DirectError {
            err: err.into(),
            details: details.clone(),
            unplayable: false,
        })?
        .len();
    if !(actual > 0 && stream.size.is_none_or(|size| size == actual)) {
        return Err(DirectError {
            err: ProviderError::Temporary.into(),
            details,
            unplayable: false,
        });
    }
    Ok((full.to_string_lossy().into_owned(), stream.duration))
}

pub(super) fn terminal(err: &anyhow::Error) -> bool {
    stop_retry(err)
        && !matches!(
            err.downcast_ref::<ProviderError>(),
            Some(ProviderError::Temporary)
        )
}

fn ranges(
    song: &Song,
    stream: &mut Audio,
    size: u64,
    file: &Path,
    headers: &Path,
    max_diff: u64,
) -> Result<()> {
    use std::io::Write;
    let mut refreshes = 0;
    let mut dest = std::fs::File::create(file)?;
    let mut start = 0u64;
    while start < size {
        let end = start.saturating_add(1_048_576).min(size) - 1;
        let mut attempts = 0u64;
        let bytes = loop {
            attempts += 1;
            let mut cmd = Command::new("curl");
            cmd.arg("-q").arg("-D").arg(headers).args([
                "-fsSL",
                "--proto",
                "=https",
                "--connect-timeout",
                "6",
                "--max-time",
                "25",
                "--max-filesize",
                "1048576",
            ]);
            apply_headers(&mut cmd, &stream.headers);
            let result =
                output(cmd.args(["--range", &format!("{start}-{end}"), "--", &stream.url]));
            match result {
                Ok(bytes) if bytes.len() as u64 == end - start + 1 => {
                    if start != 0 || end + 1 != size {
                        let data = std::fs::read_to_string(headers)?;
                        let expected = format!("bytes {start}-{end}/{size}");
                        let range = data
                            .lines()
                            .rev()
                            .filter_map(|l| l.split_once(':'))
                            .find(|(k, _)| k.eq_ignore_ascii_case("content-range"));
                        if !range.is_some_and(|(_, v)| v.trim() == expected) {
                            return Err(ProviderError::Temporary.into());
                        }
                    }
                    break bytes;
                }
                Err(e) if terminal(&e) => return Err(e),
                Err(e) if e.to_string().contains("403") || e.to_string().contains("410") => {
                    if !(refreshes < 2 && attempts < 3) {
                        return Err(ProviderError::Temporary.into());
                    }
                    record_url_failure(
                        &mut POLICY.lock().unwrap(),
                        &stream.url,
                        &e.to_string(),
                        now_ms(),
                    );
                    refreshes += 1;
                    std::thread::sleep(Duration::from_millis(250 * attempts));
                    let (new, _) = resolve_audio(song, max_diff, false, None).map_err(|d| d.err)?;
                    ensure!(
                        new.size == Some(size)
                            && stream.itag == new.itag
                            && stream.modified == new.modified
                            && stream.duration == new.duration,
                        "Audio changed during transfer"
                    );
                    *stream = new;
                }
                _ if attempts >= 3 => return Err(ProviderError::Temporary.into()),
                _ => {
                    std::thread::sleep(Duration::from_millis(250 * attempts));
                    continue;
                }
            }
        };
        dest.write_all(&bytes)?;
        start = end + 1;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn direct_audio_checks_recording_and_format() {
        let s = Song {
            seconds: 120,
            ..Song::default()
        };
        let mut data = json!({"playabilityStatus":{"status":"OK"},"videoDetails":{"videoId":"first","lengthSeconds":"120"},
        "streamingData":{"adaptiveFormats":[
            {"itag":2,"url":"https://media.googlevideo.com/audio","contentLength":"1234","mimeType":"audio/webm","bitrate":158000},
            {"itag":3,"url":"https://media.googlevideo.com/audio","contentLength":"4321","mimeType":"audio/mp4","bitrate":125000},
            {"itag":4,"url":"https://media.googlevideo.com@other.test/audio","contentLength":"1234","mimeType":"audio/mp4","bitrate":170000},
            {"itag":5,"url":"https://media.googlevideo.com/audio","contentLength":"1234","mimeType":"audio/mp4","bitrate":178000,"audioTrack":{"audioIsDefault":false}}
        ]}});
        let audio = parse(&s, "first", &data).unwrap();
        assert_eq!((audio.itag, audio.size), (3, Some(4321)));
        assert!(parse(&s, "second", &data).is_err());
        data["videoDetails"]["lengthSeconds"] = json!("240");
        assert!(parse(&s, "first", &data).is_err());
    }
    #[test]
    fn no_download_from_restricted_response() {
        let data = json!({"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Sign in to confirm you are not a bot"}});
        let err = parse(&Song::default(), "first", &data).err().unwrap();
        assert!(matches!(
            err.downcast_ref::<ProviderError>(),
            Some(ProviderError::Verification)
        ));
    }
    #[test]
    fn captures_video_details_on_unplayable_response() {
        let data = json!({
            "playabilityStatus": {"status": "UNPLAYABLE", "reason": "Video unavailable"},
            "videoDetails": {"videoId": "m_npTC0Rvgg", "title": "Space Song", "author": "Beach House - Topic", "lengthSeconds": "321"}
        });
        let (res, details, status, reason) =
            parse_response(&Song::default(), "m_npTC0Rvgg", &data, 3);
        assert!(res.is_err());
        assert_eq!(status, "UNPLAYABLE");
        assert_eq!(reason, "Video unavailable");
        let details = details.expect("videoDetails must be captured on UNPLAYABLE");
        assert_eq!(details.title, "Space Song");
        assert_eq!(details.author, "Beach House - Topic");
        assert_eq!(details.seconds, 321);
    }
    #[test]
    fn client_policy_pins_preferred_and_stands_down_failing_clients() {
        let mut policy = ClientPolicy::new(300_000);
        let now = 1_000_000u64;
        policy.record_success(2);
        assert_eq!(policy.ordered(now)[0], 2);
        assert!(!policy.record_failure(
            2,
            Some(403),
            "LOGIN_REQUIRED",
            "Sign in to confirm your age",
            now
        ));
        assert!(!policy.record_failure(2, Some(200), "UNPLAYABLE", "Video unavailable", now));
        assert_eq!(policy.ordered(now)[0], 2);
        assert!(policy.record_failure(
            2,
            Some(200),
            "LOGIN_REQUIRED",
            "Sign in to confirm you are not a bot",
            now
        ));
        assert!(!policy.ordered(now + 10).contains(&2));
        assert!(!policy.ordered(now + 299_999).contains(&2));
        assert!(policy.ordered(now + 300_000).contains(&2));
    }
    #[test]
    fn visionos_primary_profile_matches_working_payload() {
        assert_eq!(PROFILES[0].client_name, "VISIONOS");
        assert_eq!(PROFILES[0].client_version, "1.02");
        let body: Value = serde_json::from_str(&build_player_body(
            &PROFILES[0],
            "49FB9hhoO6c",
            Some("vis123"),
        ))
        .unwrap();
        let client = &body["context"]["client"];
        assert_eq!(client["deviceModel"], "RealityDevice17,1");
        assert_eq!(client["osVersion"], "26.5.23O471");
        assert_eq!(client["timeZone"], "UTC");
        assert_eq!(client["utcOffsetMinutes"], 0);
        assert!(client.get("platform").is_none());
        assert_eq!(client["visitorData"], "vis123");
        assert!(client["userAgent"]
            .as_str()
            .unwrap()
            .contains("Safari/605.1.15"));
        assert_eq!(
            body["playbackContext"]["contentPlaybackContext"]["html5Preference"],
            "HTML5_PREF_WANTS"
        );
    }
    #[test]
    fn stream_403_stands_down_matching_client_only() {
        let mut policy = ClientPolicy::new(300_000);
        let now = 5_000u64;
        assert_eq!(
            client_index_for_url("https://rr1.googlevideo.com/videoplayback?c=IOS&cver=21.03.2"),
            Some(1)
        );
        assert!(record_url_failure(
            &mut policy,
            "https://rr1.googlevideo.com/videoplayback?c=IOS&cver=21.03.2",
            "HTTP error 403 Forbidden",
            now
        ));
        assert!(!policy.ordered(now + 10).contains(&1));
        assert!(policy.ordered(now + 10).contains(&0));
        assert!(!record_url_failure(
            &mut policy,
            "https://rr1.googlevideo.com/videoplayback?c=VISIONOS&cver=1.02",
            "Connection reset",
            now
        ));
    }
    #[test]
    fn hls_audio_uri_picks_last_trusted_audio_playlist() {
        let m3u8 = "\
#EXTM3U
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"233\",URI=\"https://manifest.googlevideo.com/low.m3u8\"
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"234\",URI=\"https://manifest.googlevideo.com/high.m3u8\"
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"bad\",URI=\"https://evil.test/steal.m3u8\"
";
        assert_eq!(
            hls_audio_uri(m3u8).as_deref(),
            Some("https://manifest.googlevideo.com/high.m3u8")
        );
    }
    #[test]
    fn detects_suspicious_visitor_trigger_and_preserves_cooldown_error() {
        let data = json!({
            "playabilityStatus": {
                "status": "LOGIN_REQUIRED",
                "reason": "",
                "errorScreen": {
                    "playerErrorCommandRenderer": {
                        "command": {
                            "authRequiredCommand": {
                                "identityActionContext": {
                                    "eventTrigger": "ACCOUNT_EVENT_TRIGGER_VISITOR_SUSPICIOUS_REQUEST"
                                }
                            }
                        }
                    }
                }
            }
        });
        let (res, _, _, _) = parse_response(&Song::default(), "49FB9hhoO6c", &data, 15);
        assert!(matches!(
            res.err().and_then(|e| e.downcast::<ProviderError>().ok()),
            Some(ProviderError::Verification)
        ));
        assert!(
            error_rank(&ProviderError::Verification.into(), "LOGIN_REQUIRED")
                > error_rank(&anyhow::anyhow!("No direct audio available"), "UNPLAYABLE")
        );
        let mut policy = ClientPolicy::new(300_000);
        let now = 2_000_000u64;
        for idx in 0..PROFILES.len() {
            policy.record_failure(
                idx,
                Some(200),
                "LOGIN_REQUIRED",
                "Sign in to confirm you're not a bot",
                now,
            );
        }
        assert!(policy.ordered(now + 100).is_empty());
        assert!(matches!(
            policy.cooldown_error(now + 100),
            Some(ProviderError::Verification)
        ));
        assert!(!policy.ordered(now + 300_000).is_empty());
        assert!(policy.cooldown_error(now + 300_000).is_none());
    }
    #[test]
    fn ordered_prefers_android_vr_before_ios_after_visionos() {
        let mut policy = ClientPolicy::new(300_000);
        let order = policy.ordered(1_000);
        assert_eq!(order[0], 0);
        assert_eq!(order[1], 4);
        assert!(order.iter().position(|&i| i == 4) < order.iter().position(|&i| i == 1));
    }
    #[test]
    fn single_video_please_sign_in_does_not_cool_down_clients() {
        let mut policy = ClientPolicy::new(300_000);
        let now = 10_000u64;
        assert!(!policy.record_failure(0, Some(200), "LOGIN_REQUIRED", "Please sign in", now));
        assert!(policy.ordered(now + 100).contains(&0));
        assert!(policy.cooldown_error(now + 100).is_none());
        // HTTP 429 burst cools down briefly (15s), not 5 full minutes.
        assert!(policy.record_failure(0, Some(429), "", "Too many requests", now));
        assert!(!policy.ordered(now + 14_999).contains(&0));
        assert!(policy.ordered(now + 15_000).contains(&0));
    }
}
