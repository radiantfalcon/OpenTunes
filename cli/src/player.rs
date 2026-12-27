use crate::catalog::{
    report_stream_failure, resolve_hls_audio, resolve_playback_with_headers, Song,
};
use anyhow::{ensure, Context, Result};
use rodio::{buffer::SamplesBuffer, OutputStream, OutputStreamHandle, Sink};
use std::{
    collections::VecDeque,
    io::Read,
    process::{Child, Command, Stdio},
    sync::mpsc::{self, Receiver, TryRecvError},
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Mutex,
    },
    thread,
    time::{Duration, Instant},
};

enum Packet {
    Url(String, u64, Vec<(String, String)>, Option<String>),
    Samples(Vec<i16>),
    Done,
    Error(String),
}
// One worker owns the decoder and audio device. Drawing and terminal I/O never
// gate sample delivery. The UI only exchanges controls and the latest snapshot.
#[derive(Default)]
struct State {
    volume: Option<u8>,
    paused: bool,
    seek: Option<f64>,
    position: f64,
    duration: u64,
    ready: bool,
    loading: bool,
    levels: [f32; 24],
    result: Option<Result<bool>>,
}
type PendingLyrics = Arc<Mutex<Option<Vec<(u64, String)>>>>;
#[derive(Default)]
pub struct Player {
    pub song: Option<Song>,
    pub position: f64,
    pub paused: bool,
    pub error: Option<String>,
    pub loading: bool,
    pub levels: [f32; 24],
    lines: Vec<(u64, String)>,
    pending_lyrics: Option<PendingLyrics>,
    worker: Option<Arc<Mutex<State>>>,
}
impl Player {
    pub fn start(&mut self, s: Song) {
        self.start_with_lyrics(s, false);
    }
    pub fn start_with_lyrics(&mut self, s: Song, remote_lyrics: bool) {
        self.lines = s
            .file
            .as_ref()
            .and_then(|file| {
                let path = file.with_extension("lrc");
                let meta = path.metadata().ok()?;
                if !meta.is_file() || meta.len() > 1048576 {
                    return None;
                }
                std::fs::read_to_string(path).ok()
            })
            .map(|raw| parse_lrc(&raw))
            .unwrap_or_default();
        self.pending_lyrics = None;
        self.song = Some(s);
        self.ensure_remote_lyrics(remote_lyrics);
        self.begin(0.);
    }
    pub fn ensure_remote_lyrics(&mut self, enabled: bool) {
        if !enabled || !self.lines.is_empty() || self.pending_lyrics.is_some() {
            return;
        }
        let Some(song) = self.song.clone() else {
            return;
        };
        if song.title.trim().is_empty()
            || song.artist.trim().is_empty()
            || song.artist == "Local audio"
        {
            return;
        }
        let slot: PendingLyrics = Arc::new(Mutex::new(None));
        self.pending_lyrics = Some(slot.clone());
        thread::spawn(move || {
            if let Some((_, sync)) = crate::media::fetch_lyrics(&song) {
                let parsed = parse_lrc(&sync);
                if !parsed.is_empty() {
                    *slot.lock().unwrap() = Some(parsed);
                }
            }
        });
    }
    fn begin(&mut self, position: f64) {
        self.worker = None;
        self.error = None;
        self.position = position;
        self.paused = false;
        self.loading = true;
        self.levels = [0.; 24];
        let song = self.song.clone().unwrap();
        let shared = Arc::new(Mutex::new(State {
            position,
            duration: song.seconds,
            loading: true,
            ..Default::default()
        }));
        self.worker = Some(shared.clone());
        thread::spawn(move || run_audio(shared, song, position));
    }
    pub fn activate(&self, volume: u8) {
        if let Some(worker) = &self.worker {
            worker.lock().unwrap().volume = Some(volume);
        }
    }
    pub fn prime(&mut self) -> Result<bool> {
        let mut state = self.worker.as_ref().unwrap().lock().unwrap();
        if let Some(result) = state.result.take() {
            return result;
        }
        Ok(state.ready)
    }
    pub fn toggle(&mut self) {
        if let Some(worker) = &self.worker {
            self.paused = !self.paused;
            worker.lock().unwrap().paused = self.paused;
        } else if self.song.is_some() && (self.paused || self.error.is_some()) {
            self.begin(self.position);
        }
    }
    pub fn seek(&mut self, pos: f64) -> Result<()> {
        let worker = self
            .worker
            .as_ref()
            .context("Choose a track or resume first")?;
        let mut state = worker.lock().unwrap();
        ensure!(state.ready, "Wait for audio");
        let pos = if state.duration > 0 {
            pos.min((state.duration - 1) as f64)
        } else {
            pos
        }
        .max(0.);
        state.seek = Some(pos);
        state.position = pos;
        self.position = pos;
        self.loading = true;
        state.loading = true;
        Ok(())
    }
    pub fn tick(&mut self, volume: u8) -> Result<bool> {
        let loaded = self
            .pending_lyrics
            .as_ref()
            .and_then(|slot| slot.try_lock().ok()?.take());
        if let Some(lines) = loaded {
            self.lines = lines;
            self.pending_lyrics = None;
        }
        let Some(worker) = &self.worker else {
            return Ok(false);
        };
        let mut state = worker.lock().unwrap();
        state.volume = Some(volume);
        self.position = state.position;
        self.loading = state.loading;
        self.levels = state.levels;
        if let Some(song) = &mut self.song {
            song.seconds = state.duration;
        }
        let Some(result) = state.result.take() else {
            return Ok(false);
        };
        drop(state);
        self.worker = None;
        self.loading = false;
        self.levels = [0.; 24];
        if let Err(e) = &result {
            self.error = Some(e.to_string());
            self.paused = false;
        } else {
            self.song = None;
            self.position = 0.;
            self.paused = false;
        }
        result
    }
    pub fn lyric(&self) -> Option<&str> {
        self.song.as_ref()?;
        let index = self
            .lines
            .partition_point(|(ms, _)| *ms <= (self.position * 1000.) as u64);
        let line = &self.lines.get(index.checked_sub(1)?)?.1;
        (!line.is_empty()).then_some(line)
    }
    pub fn duration(&self) -> u64 {
        self.song.as_ref().map_or(0, |s| s.seconds)
    }
}

fn run_audio(shared: Arc<Mutex<State>>, song: Song, start: f64) {
    let mut engine = Engine::default();
    engine.resolve(song.clone(), start);
    let mut retries = 0;
    while Arc::strong_count(&shared) > 1 {
        let (volume, paused, seek) = {
            let mut s = shared.lock().unwrap();
            (s.volume, s.paused, s.seek.take())
        };
        if paused != engine.paused {
            engine.toggle();
        }
        let outcome = (|| -> Result<bool> {
            if let Some(pos) = seek {
                engine.seek(pos)?;
            }
            if (volume.is_none() || paused) && engine.buffered.is_some() {
                return Ok(false);
            }
            // Cap initial FFmpeg connect/TLS stalls so a dead CDN edge fails over promptly.
            if song.file.is_none()
                && engine.loading
                && engine.child.is_some()
                && engine
                    .open_started
                    .is_some_and(|t| t.elapsed() > Duration::from_secs(4))
            {
                engine.stop();
                anyhow::bail!("Stream startup timed out");
            }
            engine.pump(if paused && engine.sink.is_none() {
                None
            } else {
                volume
            })
        })();
        if let Err(err) = &outcome {
            // If direct audio failed with 403/timeout before playing, switch immediately
            // to the audio-only HLS playlist using a fresh cancel flag (engine.stop() sets
            // engine.cancel = true, which would abort resolve_hls_audio immediately!).
            if song.file.is_none() && engine.position == 0. && engine.sink.is_none() {
                if let Some(master) = engine.fallback_hls.take() {
                    report_stream_failure(&engine.url, &err.to_string());
                    let no_cancel = AtomicBool::new(false);
                    engine.url = resolve_hls_audio(&master, &engine.headers, &no_cancel);
                    if engine
                        .open_decoder(engine.position, volume.is_some())
                        .is_ok()
                    {
                        continue;
                    }
                }
            }
            // A short read can leave the media link usable. Seek on that link
            // first, then refresh it if the provider rejected the range.
            if song.file.is_none()
                && engine.finished
                && engine.position > 0.
                && retries == 0
                && engine.position + 1. < engine.duration() as f64
                && engine
                    .open_decoder(engine.position, volume.is_some())
                    .is_ok()
            {
                retries += 1;
                continue;
            }
            report_stream_failure(&engine.url, &err.to_string());
            if song.file.is_none()
                && !engine.url.is_empty()
                && retries < 2
                && engine.child.is_none()
                && (engine.duration() == 0 || engine.position + 1. < engine.duration() as f64)
            {
                retries += 1;
                let mut track = song.clone();
                track.seconds = engine.duration();
                engine.resolve(track, engine.position);
                continue;
            }
        }
        {
            let mut s = shared.lock().unwrap();
            if s.seek.is_none() {
                s.position = engine.position;
                s.duration = engine.duration();
                s.loading = engine.loading;
                s.ready = engine.buffered.is_some() || !engine.loading;
                s.levels = engine.levels;
                if !matches!(outcome, Ok(false)) {
                    s.result = Some(outcome);
                    return;
                }
            }
        }
        thread::sleep(Duration::from_millis(if engine.loading {
            2
        } else if volume.is_none() || paused {
            10
        } else {
            4
        }));
    }
}

// Measure logarithmically spaced frequencies in a window of stereo PCM.
fn analyze(samples: &[i16], levels: &mut [f32; 24]) {
    let n = (samples.len() / 2).min(2048);
    if n < 2 {
        return;
    }
    for (i, level) in levels.iter_mut().enumerate() {
        let hz = 55. * 1.26_f32.powi(i as i32);
        let coeff = 2. * (std::f32::consts::TAU * hz / 48000.).cos();
        let (mut x, mut y) = (0., 0.);
        for pair in samples.as_chunks::<2>().0.iter().take(n) {
            let v = (pair[0] as f32 + pair[1] as f32) / 65536. + coeff * x - y;
            y = x;
            x = v;
        }
        let amplitude = (x * x + y * y - coeff * x * y).max(0.).sqrt() / n as f32;
        *level = (*level * 0.76).max((amplitude * 12.).sqrt().min(1.));
    }
}
#[derive(Default)]
struct Engine {
    song: Option<Song>,
    paused: bool,
    cancel: Arc<AtomicBool>,
    position: f64,
    buffered: Option<Vec<i16>>,
    loading: bool,
    input: Option<Receiver<Packet>>,
    child: Option<Child>,
    sink: Option<Sink>,
    device: Option<(OutputStream, OutputStreamHandle)>,
    history: VecDeque<Vec<i16>>,
    replay: VecDeque<Vec<i16>>,
    url: String,
    headers: Vec<(String, String)>,
    fallback_hls: Option<String>,
    open_started: Option<Instant>,
    decoder_err: Arc<Mutex<String>>,
    decoder_err_thread: Option<thread::JoinHandle<()>>,
    finished: bool,
    failed: bool,
    scheduled_until: Option<Instant>,
    levels: [f32; 24],
}
impl Drop for Engine {
    fn drop(&mut self) {
        self.stop()
    }
}
impl Engine {
    fn stop(&mut self) {
        self.cancel.store(true, Ordering::Relaxed);
        self.buffered = None;
        self.input = None;
        self.sink = None;
        self.history.clear();
        self.replay.clear();
        if let Some(mut c) = self.child.take() {
            let _ = c.kill();
            let _ = c.wait();
        }
        self.loading = false;
        self.finished = false;
        self.open_started = None;
        self.scheduled_until = None;
    }
    fn resolve(&mut self, s: Song, position: f64) {
        self.stop();
        self.song = Some(s.clone());
        self.position = position;
        self.url.clear();
        self.headers.clear();
        self.fallback_hls = None;
        self.loading = true;
        let (tx, rx) = mpsc::channel();
        self.input = Some(rx);
        self.cancel = Arc::default();
        let cancel = self.cancel.clone();
        thread::spawn(move || {
            let msg = match resolve_playback_with_headers(&s, &cancel) {
                Ok(t) => Packet::Url(t.url, t.duration, t.headers, t.fallback_hls),
                Err(e) => Packet::Error(e.to_string()),
            };
            let _ = tx.send(msg);
        });
    }
    fn duration(&self) -> u64 {
        self.song.as_ref().map_or(0, |s| s.seconds)
    }
    // The decoder sends 50 ms packets. Keep a bounded window on both sides
    // of the playhead so arrow keys can reuse the existing stream.
    fn retain_packet(&mut self, samples: Vec<i16>) {
        self.history.push_back(samples);
        if self.history.len() > 440 {
            self.history.pop_front();
        }
    }
    fn seek(&mut self, pos: f64) -> Result<()> {
        let delta = pos - self.position;
        let steps = (delta.abs() * 20.).round() as usize;
        if steps == 0 {
            return Ok(());
        }
        if self.finished || steps > 440 || (delta < 0. && steps > self.history.len()) {
            return self.open_decoder(pos, self.sink.is_some());
        }
        if let Some(samples) = self.buffered.take() {
            self.replay.push_front(samples);
        }
        if delta < 0. {
            for _ in 0..steps {
                let samples = self.history.pop_back().unwrap();
                self.position -= samples.len() as f64 / 96000.;
                self.replay.push_front(samples);
            }
            self.position = self.position.max(0.);
        } else {
            for _ in 0..steps {
                let samples = if let Some(samples) = self.replay.pop_front() {
                    samples
                } else if let Some(Ok(Packet::Samples(samples))) =
                    self.input.as_ref().map(Receiver::try_recv)
                {
                    samples
                } else {
                    return self.open_decoder(pos, self.sink.is_some());
                };
                self.position += samples.len() as f64 / 96000.;
                self.retain_packet(samples);
            }
        }
        self.sink = None;
        self.scheduled_until = None;
        self.loading = true;
        Ok(())
    }
    fn open_decoder(&mut self, pos: f64, open_device: bool) -> Result<()> {
        self.stop();
        self.position = pos;
        let is_hls = self.url.contains("/hls_") || self.url.ends_with(".m3u8");
        let mut cmd = Command::new("ffmpeg");
        cmd.args(["-nostdin", "-loglevel", "error", "-rw_timeout", "3000000"]);
        if self.url.starts_with("https://") {
            let mut extra = String::new();
            for (k, v) in &self.headers {
                if k.eq_ignore_ascii_case("user-agent") {
                    cmd.arg("-user_agent").arg(v);
                } else {
                    extra.push_str(&format!("{k}: {v}\r\n"));
                }
            }
            if !extra.is_empty() {
                cmd.arg("-headers").arg(extra);
            }
            if !is_hls {
                cmd.args([
                    "-reconnect",
                    "1",
                    "-reconnect_on_network_error",
                    "1",
                    "-reconnect_delay_max",
                    "1",
                ]);
            }
            cmd.args(["-probesize", "32768", "-analyzeduration", "0"]);
        }
        if pos > 0. {
            cmd.arg("-ss").arg(pos.to_string());
        }
        let mut child = cmd
            .args([
                "-i", &self.url, "-map", "0:a:0", "-vn", "-ac", "2", "-ar", "48000", "-f", "s16le",
                "pipe:1",
            ])
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .spawn()
            .context("Cannot start FFmpeg")?;
        // Open the audio output device while FFmpeg performs TLS/HTTP setup
        // (only when actively playing, never during silent preload).
        if open_device && self.device.is_none() {
            self.device = OutputStream::try_default().ok();
        }
        let mut out = child.stdout.take().unwrap();
        let err_pipe = child.stderr.take().unwrap();
        let err_slot = Arc::new(Mutex::new(String::new()));
        self.decoder_err = err_slot.clone();
        self.decoder_err_thread = Some(thread::spawn(move || {
            use std::io::{BufRead, BufReader};
            for line in BufReader::new(err_pipe).lines().map_while(Result::ok) {
                let trimmed = line.trim();
                if !trimmed.is_empty() {
                    let clean: String = trimmed
                        .split("https://")
                        .next()
                        .unwrap_or(trimmed)
                        .chars()
                        .filter(|c| !c.is_control())
                        .take(160)
                        .collect();
                    *err_slot.lock().unwrap() = clean;
                }
            }
        }));
        self.child = Some(child);
        self.loading = true;
        self.open_started = Some(Instant::now());
        let (tx, rx) = mpsc::sync_channel(440);
        self.input = Some(rx);
        thread::spawn(move || {
            // One packet contains 50 ms of interleaved stereo samples.
            let mut buf = [0u8; 9600];
            loop {
                let mut n = 0;
                while n < buf.len() {
                    match out.read(&mut buf[n..]) {
                        Ok(0) => break,
                        Ok(size) => n += size,
                        Err(e) => {
                            let _ = tx.send(Packet::Error(e.to_string()));
                            return;
                        }
                    }
                }
                if n == 0 {
                    let _ = tx.send(Packet::Done);
                    return;
                }
                let samples = buf[..n]
                    .as_chunks::<2>()
                    .0
                    .iter()
                    .map(|p| i16::from_le_bytes([p[0], p[1]]))
                    .collect();
                if tx.send(Packet::Samples(samples)).is_err() {
                    return;
                }
            }
        });
        Ok(())
    }
    fn toggle(&mut self) {
        self.paused = !self.paused;
        if let Some(sink) = &self.sink {
            if self.paused {
                sink.pause()
            } else {
                sink.play()
            }
        }
    }
    fn pump(&mut self, volume: Option<u8>) -> Result<bool> {
        if let Some(sink) = &self.sink {
            sink.set_volume(volume.unwrap() as f32 / 100.);
            // Some output devices accept PCM faster than real time. Bound the
            // audio lead even when the device reports an empty queue.
            let lead = self.scheduled_until.map_or(Duration::ZERO, |until| {
                until.saturating_duration_since(Instant::now())
            });
            if self.finished {
                if self.paused || !sink.empty() || !lead.is_zero() {
                    return Ok(false);
                }
                ensure!(!self.failed, "Stream interrupted");
                return completed(self.position, self.duration());
            }
            if self.paused || sink.len() >= 12 || lead >= Duration::from_millis(600) {
                return Ok(false);
            }
        }
        let Some(rx) = &self.input else {
            return Ok(false);
        };
        let packet = match self.buffered.take().or_else(|| self.replay.pop_front()) {
            Some(samples) => Ok(Packet::Samples(samples)),
            None => rx.try_recv(),
        };
        match packet {
            Ok(Packet::Url(url, duration, headers, fallback_hls)) => {
                if let Some(song) = self.song.as_mut() {
                    song.seconds = duration;
                }
                self.url = url;
                self.headers = headers;
                self.fallback_hls = fallback_hls;
                self.open_decoder(self.position, volume.is_some())?
            }
            Ok(Packet::Samples(samples)) => {
                let Some(volume) = volume else {
                    self.buffered = Some(samples);
                    return Ok(false);
                };
                if self.sink.is_none() {
                    if self.device.is_none() {
                        self.device =
                            Some(OutputStream::try_default().context("Cannot open audio output")?);
                    }
                    let sink = Sink::try_new(&self.device.as_ref().unwrap().1)?;
                    if self.paused {
                        sink.pause()
                    }
                    sink.set_volume(volume as f32 / 100.);

                    self.sink = Some(sink);
                }
                self.retain_packet(samples.clone());
                analyze(&samples, &mut self.levels);
                self.loading = false;
                self.open_started = None;
                let seconds = samples.len() as f64 / 96000.;
                let now = Instant::now();
                self.scheduled_until = Some(
                    self.scheduled_until.unwrap_or(now).max(now) + Duration::from_secs_f64(seconds),
                );
                self.position += seconds;
                self.sink
                    .as_ref()
                    .unwrap()
                    .append(SamplesBuffer::new(2, 48000, samples));
            }
            Ok(Packet::Done) => {
                let status = self.child.take().unwrap().wait()?;
                if let Some(handle) = self.decoder_err_thread.take() {
                    let _ = handle.join();
                }
                if self.loading {
                    let detail = self.decoder_err.lock().unwrap().clone();
                    if detail.is_empty() {
                        anyhow::bail!("FFmpeg could not decode audio");
                    }
                    anyhow::bail!("FFmpeg could not decode audio · {detail}");
                }
                self.failed = !status.success();
                self.finished = true;
            }
            Ok(Packet::Error(e)) => anyhow::bail!("{e}"),
            Err(TryRecvError::Disconnected) => anyhow::bail!("Playback stopped"),
            Err(TryRecvError::Empty) => {}
        }
        Ok(false)
    }
}
fn completed(position: f64, duration: u64) -> Result<bool> {
    ensure!(duration > 0, "Unknown track length · queue stopped");
    ensure!(
        position + 1.0 >= duration as f64,
        "Stream ended early · queue stopped"
    );
    Ok(true)
}
fn parse_lrc(raw: &str) -> Vec<(u64, String)> {
    let mut lines: Vec<_> = raw
        .lines()
        .filter_map(|line| {
            let (timestamp, text) = line.trim().strip_prefix('[')?.split_once(']')?;
            let (minutes, seconds) = timestamp.split_once(':')?;
            let seconds = seconds.parse::<f64>().ok()?;
            if !(0.0..60.0).contains(&seconds) {
                return None;
            }
            let time =
                u64::from(minutes.parse::<u32>().ok()?) * 60000 + (seconds * 1000.).round() as u64;
            Some((time, text.trim().to_owned()))
        })
        .collect();
    lines.sort_by_key(|(ms, _)| *ms);
    lines
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    #[ignore = "Requires OPENTUNES_TEST_VIDEO, network, FFmpeg and an audio device"]
    fn live_startup() -> Result<()> {
        use std::time::{Duration, Instant};
        let Ok(video) = std::env::var("OPENTUNES_TEST_VIDEO") else {
            return Ok(());
        };
        let mut p = Player::default();
        let start = Instant::now();
        p.start(Song {
            video,
            ..Default::default()
        });
        while !p.prime()? {
            ensure!(start.elapsed() < Duration::from_secs(30), "Timed out");
            thread::sleep(Duration::from_millis(10));
        }
        assert_eq!(p.position, 0.);
        eprintln!("Time to buffer {:?}", start.elapsed());
        let ready = Instant::now();
        while p.loading {
            p.tick(0)?;
            thread::sleep(Duration::from_millis(3));
        }
        ensure!(p.position > 0. && p.duration() > 0, "Missing stream");
        eprintln!("Prepared start {:?}", ready.elapsed());
        if p.duration() > 15 {
            thread::sleep(Duration::from_millis(750));
            for delta in [10., -10.] {
                let target = (p.position + delta).max(0.);
                let now = Instant::now();
                p.seek(target)?;
                while p.loading {
                    ensure!(now.elapsed() < Duration::from_secs(10), "Seek timeout");
                    p.tick(0)?;
                    thread::sleep(Duration::from_millis(2));
                }
                eprintln!("Seek {delta} s {:?}", now.elapsed());
                assert!((p.position - target).abs() < 0.3);
            }
        }
        let song = p.song.clone().unwrap();

        let replay = Instant::now();
        p.start(song);
        while !p.prime()? {
            ensure!(
                replay.elapsed() < Duration::from_secs(15),
                "Replay timed out"
            );
            thread::sleep(Duration::from_millis(10));
        }

        eprintln!("Replay buffer {:?}", replay.elapsed());
        Ok(())
    }
    #[test]
    fn skip_reuses_decoder_and_restores_sample_order() -> Result<()> {
        let (tx, rx) = mpsc::channel();
        for i in 0..220 {
            tx.send(Packet::Samples(vec![i; 4800]))?;
        }
        let mut engine = Engine::default();
        engine.input = Some(rx);
        engine.seek(10.)?;
        assert!((engine.position - 10.).abs() < 0.001);
        engine.seek(0.)?;
        assert!(engine.position < 0.001);
        assert_eq!(engine.replay.len(), 200);
        for (i, packet) in engine.replay.iter().enumerate() {
            assert_eq!(packet[0], i as i16);
        }
        engine.seek(10.)?;
        assert!(engine.replay.is_empty());
        assert_eq!(engine.history.back().unwrap()[0], 199);
        Ok(())
    }
    #[test]
    fn audio_levels_follow_samples() {
        let mut levels = [0.; 24];
        analyze(&[0; 4800], &mut levels);
        assert!(levels.iter().all(|&x| x == 0.));
        let tone: Vec<_> = (0..4800)
            .map(|i| ((i / 2) as f32 * 440. * std::f32::consts::TAU / 48000.).sin())
            .map(|x| (x * 8000.) as i16)
            .collect();
        analyze(&tone, &mut levels);
        assert!(levels[9] > 0.7 && levels[9] > levels[20]);
    }
    #[test]
    fn only_full_tracks_advance() {
        assert!(completed(30., 205).is_err());
        assert!(completed(65., 0).is_err());
        assert!(completed(204.6, 205).unwrap());
    }
    #[test]
    fn lyrics_follow_playback_and_seek() {
        let mut p = Player {
            song: Some(Song::default()),
            lines: parse_lrc("[ar:Ada]\n[00:11.00]second\n[00:00.50]first"),
            position: 12.,
            ..Default::default()
        };
        assert_eq!(p.lyric(), Some("second"));
        p.position -= 10.;
        assert_eq!(p.lyric(), Some("first"));
    }
}
