use crate::covers::Covers;
use crate::{
    catalog::{lookup, Song},
    media::{self, Config, DownloadJob, FORMATS, RATES, THEMES},
    player::Player,
    playlists::{self, Playlist},
    ui,
};
use anyhow::Result;
use crossterm::{
    event::{
        self, DisableBracketedPaste, DisableMouseCapture, EnableBracketedPaste, EnableMouseCapture,
        Event, KeyCode as K, KeyEventKind, KeyModifiers, MouseButton, MouseEventKind,
    },
    execute,
};
use ratatui::layout::Rect;
use std::{
    collections::VecDeque,
    io::stdout,
    sync::mpsc::{self, Receiver, Sender},
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc,
    },
    thread,
    time::{Duration, Instant},
};

#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Page {
    Home,
    Search,
    Library,
    Settings,
}
pub const PAGES: [Page; 4] = [Page::Home, Page::Search, Page::Library, Page::Settings];
use Page::*;
pub enum Action {
    Key(K),
    Row(usize),
    Queued(usize),
    Playlist(usize),
    Seek,
    Query(usize),
    Submit,
    Edit,
}
enum Update {
    Partial(u64, Vec<Song>),
    Songs(Page, u64, Result<Vec<Song>>),
    Library(u64, Vec<Song>, Vec<Playlist>),
    Phase(Song, &'static str),
    Saved(DownloadJob, Result<String>),
}
struct Preload {
    song: Song,
    since: Instant,
    player: Option<Player>,
    attempted: bool,
}
pub struct App {
    preload: Option<Preload>,
    pub c: Config,
    pub page: Page,
    pub index: usize,
    pub player: Player,
    pub items: Vec<Song>,
    pub hits: Vec<(Rect, Action)>,
    pub query: String,
    pub editing: bool,
    pub status: String,
    pub playlists: Vec<Playlist>,
    pub collection: usize,
    pub library_root: bool,
    record_on_play: bool,
    pub library: Vec<Song>,
    results: Vec<Song>,
    pub covers: Covers,
    search_due: Option<Instant>,
    play_when_ready: bool,
    pub seed: u64,
    cancel: Arc<AtomicBool>,
    cache: VecDeque<(String, Vec<Song>)>,
    pub search_error: Option<String>,
    pub queue: Vec<Song>,
    pub current: usize,
    pub active: Vec<(Song, &'static str)>,
    pub hold: bool,
    pub pending: VecDeque<DownloadJob>,
    pub failed: VecDeque<Song>,
    next_launch: Option<Instant>,
    pub searching: bool,
    pub frame: usize,
    pub show_help: bool,
    tx: Sender<Update>,
    rx: Receiver<Update>,
    requests: [u64; 4],
}
fn remember<T: PartialEq>(list: &mut Vec<T>, v: T) {
    list.retain(|x| x != &v);
    list.insert(0, v);
    list.truncate(30)
}
fn collection_row(name: &str, tracks: &[Song]) -> Song {
    Song {
        title: name.into(),
        artist: format!("{} tracks  ·  Enter to open", tracks.len()),
        file: tracks.first().and_then(|s| s.file.clone()),
        ..Default::default()
    }
}
impl App {
    pub fn new(mut c: Config) -> Self {
        let pending: VecDeque<_> = std::mem::take(&mut c.held_downloads)
            .into_iter()
            .map(DownloadJob::from)
            .collect();
        let failed = VecDeque::from(std::mem::take(&mut c.failed_downloads));
        let hold = !pending.is_empty();
        let (tx, rx) = mpsc::channel();
        Self {
            c,
            page: Home,
            index: 0,
            player: Player::default(),
            preload: None,
            items: vec![],
            hits: vec![],
            query: String::new(),
            editing: false,
            status: if hold {
                "Saved downloads · D Start   z Resume   x Clear"
            } else {
                "Home  •  [ ] Playlists   Esc Recent   / Find music"
            }
            .into(),
            playlists: vec![],
            collection: 0,
            library_root: false,
            record_on_play: false,
            library: vec![],
            results: vec![],
            covers: Covers::new(),
            search_due: None,
            play_when_ready: false,
            seed: std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .unwrap_or_default()
                .as_nanos() as u64,
            cancel: Arc::default(),
            cache: VecDeque::new(),
            search_error: None,
            queue: vec![],
            current: 0,
            active: vec![],
            hold,
            pending,
            failed,
            next_launch: None,
            searching: false,
            frame: 0,
            show_help: false,
            tx,
            rx,
            requests: [0; 4],
        }
    }
    fn persist(&mut self) -> Result<()> {
        self.c.held_downloads = self.pending.iter().map(|j| j.song.clone()).collect();
        self.c.failed_downloads = self.failed.iter().cloned().collect();
        let result = self.c.save();
        self.c.held_downloads.clear();
        self.c.failed_downloads.clear();
        result
    }
    fn save(&mut self) {
        if let Err(e) = self.persist() {
            self.status = format!("Cannot save settings · {e}")
        }
    }
    fn request(&mut self, page: Page) {
        self.requests[page as usize] += 1;
        let id = self.requests[page as usize];
        let tx = self.tx.clone();
        let dir = self.c.dir.clone();

        let query = if page == Search {
            self.searching = true;
            self.search_due = None;
            self.cancel.store(true, Ordering::Relaxed);
            self.cancel = Arc::default();
            self.query.clone()
        } else {
            String::new()
        };
        let stop = (page == Search).then(|| self.cancel.clone());
        thread::spawn(move || {
            let update = if page == Library {
                let songs = media::scan(&dir);
                let lists = playlists::scan(&dir, &songs);
                Update::Library(id, songs, lists)
            } else {
                Update::Songs(
                    page,
                    id,
                    lookup(&query, stop.as_deref(), |tracks| {
                        let _ = tx.send(Update::Partial(id, tracks));
                    }),
                )
            };
            let _ = tx.send(update);
        });
    }
    pub fn selected_playlist(&self) -> Option<&Playlist> {
        self.collection
            .checked_sub(1)
            .and_then(|i| self.playlists.get(i))
    }
    fn rebuild(&mut self) {
        // Mouse targets refer to the last rendered rows, not a new result set.
        self.hits.clear();
        let selected = self.items.get(self.index).cloned();
        self.items = match self.page {
            Home => match self.selected_playlist() {
                Some(list) => list.tracks.clone(),
                None => self.c.recent.clone(),
            },
            Search if self.query.trim().is_empty() => self.c.history.clone(),
            Search => self.matches(),
            Library if self.library_root => {
                let mut rows = vec![collection_row("All downloaded songs", &self.library)];
                rows.extend(
                    self.playlists
                        .iter()
                        .map(|p| collection_row(&p.name, &p.tracks)),
                );
                rows
            }
            Library => self
                .selected_playlist()
                .map_or_else(|| self.library.clone(), |p| p.tracks.clone()),
            Settings => vec![],
        };
        if self.page != Settings {
            self.index = selected
                .and_then(|s| self.items.iter().position(|x| x.same_track(&s)))
                .unwrap_or(0)
        }
    }
    fn matches(&self) -> Vec<Song> {
        let q = self.query.trim().to_lowercase();
        if q.contains("://") || q.starts_with("spotify:") {
            return self.results.clone();
        }
        let words: Vec<_> = q.split_whitespace().collect();
        let mut hits = Vec::new();
        for song in &self.library {
            let text = format!("{} {}", song.title, song.artist).to_lowercase();
            if words.iter().all(|w| text.contains(w)) && !hits.contains(song) {
                hits.push(song.clone());
                if hits.len() >= 50 {
                    break;
                }
            }
        }
        for s in &self.results {
            if !hits.iter().any(|h| {
                h.title.eq_ignore_ascii_case(&s.title) && h.artist.eq_ignore_ascii_case(&s.artist)
            }) {
                hits.push(s.clone());
            }
        }
        hits.sort_by_key(|s| !(s.artist.to_lowercase() == q || s.title.to_lowercase() == q));
        hits
    }
    fn edited(&mut self) {
        self.play_when_ready = false;
        if self.page != Search {
            return;
        }
        self.cancel.store(true, Ordering::Relaxed);
        self.requests[Search as usize] += 1;
        self.results.clear();
        self.items.clear();
        self.search_error = None;
        let key = self.query.trim().to_lowercase();
        let cached = self.cache.iter().find(|(q, _)| q == &key);
        self.searching = !key.is_empty() && cached.is_none();
        if let Some((_, tracks)) = cached {
            self.results = tracks.clone();
        } else if let Some((_, tracks)) = self
            .cache
            .iter()
            .filter(|(q, _)| key.starts_with(q))
            .max_by_key(|(q, _)| q.len())
        {
            // Show matching tracks from a shorter completed query while the
            // provider processes the more specific search.
            let words: Vec<_> = key.split_whitespace().collect();
            self.results = tracks
                .iter()
                .filter(|s| {
                    let text = format!("{} {}", s.artist, s.title).to_lowercase();
                    words.iter().all(|word| text.contains(word))
                })
                .cloned()
                .collect();
        }
        self.search_due = self
            .searching
            .then(|| Instant::now() + Duration::from_millis(85));
        self.rebuild();
    }
    fn record_search(&mut self) {
        if self.query.trim().is_empty() {
            return;
        }
        remember(&mut self.c.queries, self.query.trim().to_string());
        if let Some(first) = self.items.first() {
            remember(&mut self.c.history, first.clone());
        }
        self.save();
    }
    fn go(&mut self, page: Page) {
        self.play_when_ready = false;
        self.cancel.store(true, Ordering::Relaxed);
        self.requests[Search as usize] += 1;
        self.search_due = None;
        self.searching = false;
        self.search_error = None;
        self.status = match page {
            Home => "Home  •  [ ] Playlists   Esc Recent   / Find music",
            Search => "Search  •  / Edit   Enter Play",
            Library => "Library  •  Enter Open   Esc Back   r Scan again",
            Settings => "Settings  •  Enter to change   Saved automatically",
        }
        .into();
        self.page = page;
        self.library_root = page == Library;
        self.editing = page == Search;
        self.items.clear();
        self.index = 0;
        if page == Search {
            self.query.clear();
            self.results.clear();
        }
        if matches!(page, Home | Library) {
            self.collection = 0;
        }
        if page == Library {
            self.request(Library)
        }
        self.rebuild()
    }
    fn submit(&mut self) {
        self.editing = false;
        self.index = 0;
        if self.page == Settings {
            if !self.query.trim().is_empty() {
                self.c.dir = self.query.trim().into();
                self.request(Library);
                self.save()
            }
            self.query.clear();
            return;
        }
        self.query = self.query.trim().into();
        if !self.query.is_empty() {
            self.record_search();
            if self.search_due.is_some() || (!self.searching && self.results.is_empty()) {
                self.search_due = Some(Instant::now());
                self.searching = true;
            }
        }
        self.rebuild();
    }
    fn activate(&mut self) {
        if self.page != Search {
            self.submit();
            return;
        }
        self.editing = false;
        if self.items.get(self.index).is_some() {
            self.key(K::Enter);
        } else if !self.query.trim().is_empty() {
            self.submit();
            self.play_when_ready = true;
        } else {
            self.editing = true;
        }
    }
    fn play_pending(&mut self) {
        if self.play_when_ready && self.page == Search && !self.items.is_empty() {
            self.play_when_ready = false;
            self.key(K::Enter);
        }
    }
    pub fn focus(&self) -> Option<&Song> {
        self.player
            .song
            .as_ref()
            .or_else(|| self.items.get(self.index))
    }
    fn handle_update(&mut self, msg: Update) {
        match msg {
            Update::Library(id, list, lists) if id == self.requests[Library as usize] => {
                media::refresh_history(&mut self.c, &list);
                self.library = list;
                let selected = self.selected_playlist().map(|p| p.name.clone());
                self.playlists = lists;
                self.collection = selected
                    .and_then(|name| self.playlists.iter().position(|p| p.name == name))
                    .map_or(0, |i| i + 1);
                self.rebuild()
            }
            Update::Partial(id, list)
                if self.page == Search && id == self.requests[Search as usize] =>
            {
                self.results = list;
                self.rebuild();
                self.play_pending();
            }
            Update::Songs(page, id, result) if id == self.requests[page as usize] => {
                self.searching = false;
                match result {
                    Ok(list) => {
                        self.status =
                            format!("{} results  •  Enter to play  •  d to save", list.len());
                        self.search_error = None;
                        let key = self.query.trim().to_lowercase();
                        if !key.contains("://") && !key.starts_with("spotify:") {
                            self.cache.retain(|(q, _)| q != &key);
                            self.cache.push_front((key, list.clone()));
                            self.cache.truncate(16);
                        }
                        self.results = list;
                        self.rebuild();
                        if self.play_when_ready {
                            self.play_pending();
                        } else if page == Search && !self.editing && self.player.song.is_none() {
                            self.record_search()
                        }
                    }
                    Err(e) => {
                        self.play_when_ready = false;
                        if self.page == page || self.page == Home {
                            self.status = format!("{page:?} · {e}  •  r retry");
                        }
                        if page == Search {
                            self.search_error = Some(e.to_string())
                        }
                    }
                }
            }
            Update::Phase(song, phase) => {
                if let Some(job) = self.active.iter_mut().find(|job| job.0 == song) {
                    job.1 = phase
                }
            }
            Update::Saved(mut job, res) => {
                self.active.retain(|a| a.0 != job.song);
                match res {
                    Err(err) if job.retry(&err) => {
                        self.status =
                            format!("{} · {err} · queued retry {}", job.song.title, job.retries);
                        self.pending.push_back(job);
                    }
                    Err(err) => {
                        self.status = format!("Download · {} · {err}", job.song.title);
                        self.failed.push_back(job.song);
                    }
                    Ok(msg) if !self.hold => self.status = msg,
                    _ => {}
                }
                if self.active.is_empty() && (self.pending.is_empty() || self.hold) {
                    self.request(Library);
                }
            }
            _ => {}
        }
    }
    pub fn retry_ready(&self) -> bool {
        !self.hold && self.active.is_empty() && self.pending.is_empty() && !self.failed.is_empty()
    }
    fn tick(&mut self) {
        while let Ok(msg) = self.rx.try_recv() {
            self.handle_update(msg)
        }
        let now = Instant::now();
        while !self.hold && self.active.len() < self.c.workers {
            if self.next_launch.is_some_and(|until| now < until) {
                break;
            }
            let Some(job) = self.pending.pop_front() else {
                break;
            };
            self.next_launch = Some(now + Duration::from_millis(150));
            self.active.push((
                job.song.clone(),
                if job.retries > 0 {
                    "Retrying"
                } else {
                    "Matching"
                },
            ));
            let tx = self.tx.clone();
            let c = self.c.clone();
            thread::spawn(move || {
                let result = media::download_with_status(&job.song, &c, false, |phase| {
                    let _ = tx.send(Update::Phase(job.song.clone(), phase));
                });
                let _ = tx.send(Update::Saved(job, result));
            });
        }
        match self.player.tick(self.c.volume) {
            Ok(true) if self.c.autoplay && self.current + 1 < self.queue.len() => {
                self.play(self.current + 1)
            }
            Ok(true) => self.status = "Queue finished".into(),
            Err(e) => self.status = format!("Space to retry · {e}"),
            _ => {}
        }
        if self.record_on_play
            && !self.player.loading
            && !self.player.paused
            && self.player.position > 0.
        {
            self.record_on_play = false;
            if let Some(song) = self.queue.get(self.current).cloned() {
                self.c.recent.retain(|s| !s.same_track(&song));
                remember(&mut self.c.recent, song);
                self.save();
                if self.page == Home && self.collection == 0 {
                    self.rebuild();
                }
            }
        }
        self.prepare_audio();
        if self.search_due.is_some_and(|when| Instant::now() >= when) {
            self.request(Search);
        }
    }
    fn prepare_audio(&mut self) {
        // Browsing must never start an audio extraction. Only prepare the
        // next queued track when autoplay is imminent and downloads are idle.
        let imminent = self.c.autoplay
            && !self.player.paused
            && !self.player.loading
            && self.player.duration() > 0
            && self.player.duration() as f64 - self.player.position < 12.;
        let next = self.queue.get(self.current + 1).filter(|t| {
            imminent
                && self.active.is_empty()
                && t.file.is_none()
                && self.player.song.as_ref().is_some_and(|s| !s.same_track(t))
                && self.local_copy(t).is_none()
        });
        let Some(target) = next else {
            self.preload = None;
            return;
        };
        let slot = &mut self.preload;
        if slot
            .as_ref()
            .is_none_or(|p| !p.song.same_track(target) || p.song.video != target.video)
        {
            *slot = Some(Preload {
                song: target.clone(),
                since: Instant::now(),
                player: None,
                attempted: false,
            });
            return;
        }
        let p = slot.as_mut().unwrap();
        if p.since.elapsed() > Duration::from_secs(45) {
            p.player = None;
        }
        if !p.attempted && p.since.elapsed() >= Duration::from_millis(110) {
            p.attempted = true;
            let mut player = Player::default();
            player.start(p.song.clone());
            p.player = Some(player);
        }
        if p.player
            .as_mut()
            .is_some_and(|player| player.prime().is_err())
        {
            p.player = None;
        }
    }
    fn local_copy(&self, song: &Song) -> Option<&Song> {
        if song.video.is_empty() || song.file.is_some() {
            return None;
        }
        self.library.iter().find(|local| {
            local.video == song.video
                && media::original_url(local).is_none()
                && local.file.as_ref().is_some_and(|p| p.is_file())
        })
    }
    fn play(&mut self, index: usize) {
        if let Some(mut s) = self.queue.get(index).cloned() {
            if s.file.as_ref().is_some_and(|path| !path.is_file()) {
                self.request(Library);
                if s.artist == "Local audio" && s.video.is_empty() {
                    self.status = "Local file missing · refreshing library".into();
                    return;
                }
                s.file = None;
                self.queue[index] = s.clone();
            }
            if self
                .player
                .song
                .as_ref()
                .is_some_and(|current| current.same_track(&s))
            {
                self.current = index;
                if self.player.paused || self.player.error.is_some() {
                    self.player.toggle()
                }
                return;
            }
            self.current = index;
            self.status = format!(
                "Track {} of {}  •  Space Pause / resume   ← → Seek",
                index + 1,
                self.queue.len()
            );
            self.record_on_play = true;
            if let Some(local) = self.local_copy(&s) {
                let mut source = s.clone();
                source.file.clone_from(&local.file);
                self.preload = None;
                self.player.start_with_lyrics(source, self.c.lyrics);
                // Keep selection identity for pause, history and queue navigation.
                self.player.song = Some(s);
            } else if let Some(player) = self
                .preload
                .as_mut()
                .filter(|p| p.song.video == s.video && p.song.same_track(&s))
                .and_then(|p| p.player.take())
            {
                self.player = player;
                self.player.ensure_remote_lyrics(self.c.lyrics);
            } else {
                self.player.start_with_lyrics(s, self.c.lyrics);
            }
            self.player.activate(self.c.volume);
            if let Some(next) = self.queue.get(index + 1) {
                if next.file.is_none() && self.local_copy(next).is_none() {
                    crate::catalog::pre_resolve_one(next.clone());
                }
            }
        }
    }
    fn setting(&mut self) {
        let c = &mut self.c;
        let setting = if c.format != "mp3" && self.index >= 1 {
            self.index + 1
        } else {
            self.index
        };
        match setting {
            0 => {
                c.format = FORMATS
                    [(FORMATS.iter().position(|f| *f == c.format).unwrap() + 1) % FORMATS.len()]
                .into()
            }
            1 => {
                c.rate = RATES[(RATES.iter().position(|r| *r == c.rate).unwrap() + 1) % RATES.len()]
            }
            2 => c.lyrics = !c.lyrics,
            3 => c.lrc = !c.lrc,
            4 => c.workers = c.workers % 5 + 1,
            5 => c.autoplay = !c.autoplay,
            6 => {
                self.query = c.dir.to_string_lossy().into_owned();
                self.editing = true
            }
            7 => c.theme = (c.theme + 1) % THEMES.len(),
            8 => {
                self.cache.clear();
                c.history.clear();
                c.queries.clear();
                c.recent.clear();
                self.status = "History cleared".into()
            }
            _ => {}
        }
        self.save()
    }
    fn seek(&mut self, to: f64) {
        if let Err(e) = self.player.seek(to) {
            self.status = e.to_string()
        }
    }
    fn key(&mut self, key: K) -> bool {
        self.play_when_ready = false;
        if self.show_help {
            self.show_help = false;
            return false;
        }
        if self.editing {
            match key {
                K::Esc => {
                    if self.page == Search {
                        self.go(Search)
                    }
                    self.editing = false;
                    self.query.clear();
                }
                K::Enter => self.activate(),
                K::Up | K::Down if self.page == Search => {
                    self.editing = false;
                    self.record_search();
                }
                K::Tab | K::BackTab => {
                    self.editing = false;
                    return self.key(key);
                }
                K::Backspace => {
                    self.query.pop();
                    self.edited()
                }
                K::Char('/') if self.page == Search && self.query.is_empty() => {}
                K::Char(ch) => {
                    self.query.push(ch);
                    self.edited()
                }
                _ => {}
            }
            return false;
        }
        let count = if self.page == Settings {
            self.c.settings_count()
        } else {
            self.items.len()
        };
        match key {
            K::Char('q') => return true,
            K::Char('?') => self.show_help = true,
            K::Char('z') => {
                if self.retry_ready() {
                    self.next_launch = None;
                    self.pending
                        .extend(self.failed.drain(..).map(DownloadJob::from));
                    self.status = "Retrying incomplete downloads".into();
                    return false;
                }
                self.hold = !self.hold;
                self.status = if self.hold {
                    "Queue held · q Save and quit   z Resume"
                } else {
                    "Downloads resumed"
                }
                .into();
            }
            K::Char('x') => {
                self.hold = false;
                self.next_launch = None;
                self.pending.clear();
                self.failed.clear();
                self.request(Library);
                self.status = "Waiting list cleared".into();
            }
            K::Char(n @ '1'..='4') => self.go(PAGES[n as usize - '1' as usize]),
            K::Tab => self.go(PAGES[(self.page as usize + 1) % PAGES.len()]),
            K::BackTab => self.go(PAGES[(self.page as usize + PAGES.len() - 1) % PAGES.len()]),
            K::Char('/') => {
                self.go(Search);
                self.editing = true
            }
            K::Esc if self.page == Search => {
                self.go(Search);
                self.editing = false;
            }
            K::Char('[' | ']') | K::Esc if self.page == Home => {
                let count = self.playlists.len() + 1;
                self.collection = match key {
                    K::Esc => 0,
                    K::Char(']') => (self.collection + 1) % count,
                    _ => (self.collection + count - 1) % count,
                };
                self.items.clear();
                self.index = 0;
                self.rebuild();
            }
            K::Char('r') => match self.page {
                Library | Home => {
                    self.covers.refresh_local();
                    self.request(Library)
                }
                Search if !self.query.is_empty() => self.request(Search),
                _ => (),
            },
            K::Up | K::Char('k') => self.index = self.index.saturating_sub(1),
            K::Down | K::Char('j') => self.index = (self.index + 1).min(count.saturating_sub(1)),
            K::Home => self.index = 0,
            K::End => self.index = count.saturating_sub(1),
            K::Esc if self.page == Library && !self.library_root => {
                self.library_root = true;
                self.items.clear();
                self.rebuild();
                self.index = self.collection.min(self.items.len().saturating_sub(1));
                self.collection = 0;
            }
            K::Enter if self.library_root => {
                self.collection = self.index;
                self.library_root = false;
                self.items.clear();
                self.rebuild();
            }
            K::Char(' ' | 'd' | 'D')
                if self.library_root && (key != K::Char(' ') || self.player.song.is_none()) => {}
            K::Enter if self.page == Settings => self.setting(),
            K::Enter if self.page == Search && self.items.is_empty() => self.activate(),
            K::Enter | K::Char(' ') if key == K::Enter || self.player.song.is_none() => {
                if let Some(s) = self.items.get(self.index) {
                    if self
                        .player
                        .song
                        .as_ref()
                        .is_some_and(|current| current.same_track(s))
                    {
                        if self.player.paused || self.player.error.is_some() {
                            self.player.toggle()
                        }
                        return false;
                    }
                    if self.page == Search {
                        if !self.query.trim().is_empty() {
                            remember(&mut self.c.queries, self.query.trim().into())
                        }
                        remember(&mut self.c.history, s.clone())
                    }
                    self.queue = self.items.clone();
                    self.play(self.index)
                }
            }
            K::Char(' ') => self.player.toggle(),
            K::Left | K::Char('<') => self.seek(self.player.position - 10.),
            K::Right | K::Char('>') => self.seek(self.player.position + 10.),
            K::Char('n') => self.play(self.current + 1),
            K::Char('p') if self.current > 0 => self.play(self.current - 1),
            K::Char('+' | '=' | '-') => {
                self.c.volume = if key == K::Char('-') {
                    self.c.volume.saturating_sub(5)
                } else {
                    (self.c.volume + 5).min(100)
                };
                self.save()
            }
            K::Char('d' | 'D') => {
                let all = key == K::Char('D');
                let mut songs: Vec<_> = self
                    .items
                    .iter()
                    .enumerate()
                    .filter(|(i, s)| s.file.is_none() && (all || *i == self.index))
                    .map(|(_, s)| s.clone())
                    .collect();
                if all {
                    if let Err(e) = playlists::prepare(&self.c, &mut songs) {
                        self.status = format!("Playlist · {e}");
                        return false;
                    }
                }
                songs.extend(
                    self.items
                        .iter()
                        .enumerate()
                        .filter(|(i, _)| all || *i == self.index)
                        .filter_map(|(_, song)| media::repair_request(song, &self.c)),
                );
                let mut queued: std::collections::HashSet<_> = self
                    .pending
                    .iter()
                    .map(|j| &j.song)
                    .chain(self.active.iter().map(|job| &job.0))
                    .map(|s| (s.folder.clone(), media::filename(s)))
                    .collect();
                let start_queue = all || !songs.is_empty();
                songs.retain(|s| {
                    queued.insert((s.folder.clone(), media::filename(s)))
                        && !(s.folder.is_empty()
                            && self
                                .active
                                .iter()
                                .map(|job| &job.0)
                                .chain(self.pending.iter().map(|j| &j.song))
                                .any(|p| s.same_track(p)))
                });
                let selected: std::collections::HashSet<_> = songs
                    .iter()
                    .map(|s| (s.folder.clone(), media::filename(s)))
                    .collect();
                self.failed
                    .retain(|s| !selected.contains(&(s.folder.clone(), media::filename(s))));
                self.pending
                    .extend(songs.into_iter().map(DownloadJob::from));
                if start_queue && !self.pending.is_empty() {
                    self.hold = false;
                }
                self.status = format!(
                    "{} queued  •  {}",
                    self.pending.len(),
                    self.c.format_label()
                );
            }
            _ => {}
        }

        false
    }
    fn scroll(&mut self, down: bool) {
        if self.show_help {
            return;
        }
        let count = if self.page == Settings {
            self.c.settings_count()
        } else {
            self.items.len()
        };
        self.index = if down {
            (self.index + 1).min(count.saturating_sub(1))
        } else {
            self.index.saturating_sub(1)
        };
    }
    fn click(&mut self, x: u16, y: u16) -> bool {
        self.play_when_ready = false;
        if self.show_help {
            self.show_help = false;
            return false;
        }
        let Some((rect, action)) = self.hits.drain(..).find(|(r, _)| r.contains((x, y).into()))
        else {
            return false;
        };
        let was_editing = self.editing;
        self.editing = false;
        match action {
            Action::Key(k) => {
                let previous = self.page;
                let quit = self.key(k);
                if was_editing
                    && previous == self.page
                    && matches!(k, K::Char('p' | 'n' | '+' | '-' | ' ' | '<' | '>'))
                {
                    self.editing = true;
                }
                return quit;
            }
            Action::Submit => self.activate(),
            Action::Edit => self.editing = true,
            Action::Queued(i) => self.play(i),
            Action::Playlist(i) => {
                self.collection = i;
                self.items.clear();
                self.index = 0;
                self.rebuild();
            }
            Action::Row(i) => {
                self.index = i;
                self.key(K::Enter);
            }
            Action::Query(i) => {
                self.query = self.c.queries[i].clone();
                self.edited();
                self.submit()
            }
            Action::Seek => {
                self.editing = was_editing;
                if self.player.duration() > 0 {
                    self.seek(
                        (x - rect.x) as f64 / rect.width as f64 * self.player.duration() as f64,
                    )
                }
            }
        }
        false
    }
}
// Drain queued navigation before repainting. Never consume a click, typed
// character or change of direction as part of a previous scroll gesture.
fn navigation(event: &Event, editing: bool) -> Option<bool> {
    match event {
        Event::Key(k) if k.modifiers.is_empty() && k.kind != KeyEventKind::Release => {
            match k.code {
                K::Up => Some(false),
                K::Down => Some(true),
                K::Char('j' | 'k') if !editing => Some(k.code == K::Char('j')),
                _ => None,
            }
        }
        Event::Mouse(m) => match m.kind {
            MouseEventKind::ScrollDown => Some(true),
            MouseEventKind::ScrollUp => Some(false),
            _ => None,
        },
        _ => None,
    }
}

struct Restore;
impl Drop for Restore {
    fn drop(&mut self) {
        let _ = execute!(stdout(), DisableBracketedPaste, DisableMouseCapture);
        ratatui::restore()
    }
}
pub fn run(c: Config, input: Option<String>) -> Result<()> {
    std::thread::spawn(crate::catalog::warm_up);
    let restored = !c.held_downloads.is_empty() || !c.failed_downloads.is_empty();
    let mut app = App::new(c);
    app.request(Library);
    app.rebuild();
    if let Some(q) = input {
        app.go(Search);
        app.query = q;
        app.submit()
    }
    let mut terminal = ratatui::init();
    let _restore = Restore;
    execute!(stdout(), EnableMouseCapture, EnableBracketedPaste)?;
    let mut last = Instant::now();
    let mut redraw = true;
    let mut pending_event = None;
    loop {
        app.tick();
        if redraw || app.hits.is_empty() || last.elapsed() >= Duration::from_millis(50) {
            terminal.draw(|f| ui::draw(f, &mut app))?;
            app.covers.flush(app.show_help)?;
            app.frame = app.frame.wrapping_add(1);
            last = Instant::now();
            redraw = false
        }
        let input = if let Some(next) = pending_event.take() {
            next
        } else {
            if !event::poll(Duration::from_millis(12))? {
                continue;
            }
            event::read()?
        };
        if matches!(&input, Event::Mouse(m) if m.kind == MouseEventKind::Moved) {
            continue;
        }
        redraw = true;
        if let Some(down) = navigation(&input, app.editing) {
            let mut steps = 1;
            while event::poll(Duration::from_millis(1))? {
                let next = event::read()?;
                if navigation(&next, app.editing) == Some(down) {
                    steps = (steps + 1).min(2);
                } else if !matches!(next,Event::Mouse(m) if m.kind==MouseEventKind::Moved) {
                    pending_event = Some(next);
                    break;
                }
            }
            if matches!(input, Event::Key(_)) && (app.editing || app.show_help) {
                app.key(if down { K::Down } else { K::Up });
            } else {
                app.play_when_ready = false;
                for _ in 0..steps {
                    app.scroll(down);
                }
            }
            continue;
        }
        let quit = match input {
            Event::Key(k)
                if k.kind == KeyEventKind::Press
                    || (k.kind == KeyEventKind::Repeat
                        && (app.editing
                            || matches!(k.code, K::Up | K::Down | K::Left | K::Right))) =>
            {
                if k.modifiers.contains(KeyModifiers::CONTROL) && k.code == K::Char('c') {
                    true
                } else if app.editing
                    && k.modifiers.contains(KeyModifiers::CONTROL)
                    && k.code == K::Char('u')
                {
                    app.query.clear();
                    app.edited();
                    false
                } else if k
                    .modifiers
                    .intersects(KeyModifiers::CONTROL | KeyModifiers::ALT | KeyModifiers::SUPER)
                {
                    false
                } else {
                    app.key(k.code)
                }
            }
            Event::Paste(s) if app.editing => {
                app.query.push_str(s.trim());
                app.edited();
                false
            }
            Event::Resize(_, _) => {
                app.covers.flush(true)?;
                false
            }
            Event::Mouse(m) => match m.kind {
                MouseEventKind::Down(MouseButton::Left) => app.click(m.column, m.row),
                _ => {
                    redraw = false;
                    false
                }
            },
            _ => false,
        };
        if quit {
            if app.active.is_empty() && (app.pending.is_empty() || app.hold) {
                if restored || !app.pending.is_empty() || !app.failed.is_empty() {
                    if let Err(e) = app.persist() {
                        app.status = format!("Unable to save queue · {e}");
                        continue;
                    }
                }
                break;
            }
            app.status = "Downloads running • x clears waiting list • q after completion".into();
        }
    }
    app.cancel.store(true, Ordering::Relaxed);
    app.covers.flush(true)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use ratatui::{backend::TestBackend, Terminal};

    #[test]
    fn transport_state_replaces_previous_label() {
        let mut app = App::new(Config::default());
        app.player.song = Some(Song {
            title: "Test".into(),
            ..Default::default()
        });
        let mut term = Terminal::new(TestBackend::new(90, 30)).unwrap();
        for label in ["Loading", "Paused", "Retry", "Playing"] {
            app.player.loading = label == "Loading";
            app.player.paused = label == "Paused";
            app.player.error = (label == "Retry").then(|| "Unavailable".into());
            term.draw(|f| ui::draw(f, &mut app)).unwrap();
            let text: String = term
                .backend()
                .buffer()
                .content
                .iter()
                .map(|cell| cell.symbol())
                .collect();
            assert!(text.contains(label));
            for other in ["Loading", "Paused", "Playing"]
                .into_iter()
                .filter(|other| *other != label)
            {
                assert!(!text.contains(other));
            }
        }
    }
    #[test]
    fn layouts_fit_and_mouse_hits_match_rendered_tabs() {
        for (width, height) in [(36, 14), (60, 32), (80, 24), (140, 45)] {
            let mut app = App::new(Config::default());
            let mut term = Terminal::new(TestBackend::new(width, height)).unwrap();
            for page in PAGES {
                app.page = page;
                app.rebuild();
                term.draw(|f| ui::draw(f, &mut app)).unwrap();
                app.items = vec![
                    Song {
                        title: "東京 🎶".into(),
                        ..Song::default()
                    };
                    75
                ];

                term.draw(|f| ui::draw(f, &mut app)).unwrap();
                assert!(app
                    .hits
                    .iter()
                    .all(|(r, _)| r.right() <= width && r.bottom() <= height));
                app.click(width - 2, 0);
                assert_eq!(app.page, Settings);
            }
        }
    }
    #[test]
    fn stale_results_do_not_replace_search_history() {
        let mut app = App::new(Config::default());
        app.c.history.push(Song {
            title: "Yesterday".into(),
            ..Song::default()
        });
        app.go(Search);
        app.handle_update(Update::Songs(Search, 0, Ok(vec![Song::default()])));
        assert_eq!(app.items[0].title, "Yesterday");
        app.key(K::Char('/'));
        for c in "two words".chars() {
            app.key(K::Char(c));
        }
        assert_eq!(app.query, "two words");
        app.key(K::Esc);
        assert!(!app.editing);
        assert_eq!(app.items[0].title, "Yesterday");
    }
    #[test]
    fn typing_searches_artists_and_ignores_older_responses() {
        let mut app = App::new(Config::default());
        app.library.push(Song {
            artist: "The Weeknd".into(),
            title: "Blinding Lights".into(),
            ..Song::default()
        });
        app.key(K::Char('2'));
        assert!(app.editing);
        for ch in "the wee".chars() {
            app.key(K::Char(ch));
        }
        assert_eq!(app.items[0].title, "Blinding Lights");
        assert!(app.search_due.is_some());
        let stale = app.requests[Search as usize];
        app.key(K::Char('k'));
        app.handle_update(Update::Songs(
            Search,
            stale,
            Ok(vec![Song {
                title: "Old".into(),
                ..Song::default()
            }]),
        ));
        assert_eq!(app.items.len(), 1);
        let current = app.requests[Search as usize];
        app.handle_update(Update::Songs(
            Search,
            current,
            Ok(vec![Song {
                title: "New".into(),
                ..Song::default()
            }]),
        ));
        assert_eq!(app.items[1].title, "New");
        assert!(app.c.queries.is_empty());
        assert!(app.editing);
        app.key(K::Esc);
        assert!(!app.searching);
        assert!(app.search_due.is_none());
    }

    #[test]
    fn visible_tracks_keep_text_and_covers_while_background_moves() {
        let dir = tempfile::tempdir().unwrap();
        image::RgbImage::from_pixel(12, 12, image::Rgb([56, 123, 201]))
            .save(dir.path().join("cover.png"))
            .unwrap();
        let mut app = App::new(Config::default());
        app.items = (0..12)
            .map(|i| Song {
                title: i.to_string(),
                file: Some(dir.path().join(format!("{i}.wav"))),
                ..Song::default()
            })
            .collect();
        let mut term = Terminal::new(TestBackend::new(110, 32)).unwrap();
        for page in [Home, Search, Library] {
            app.page = page;
            let start = Instant::now();
            loop {
                term.draw(|f| ui::draw(f, &mut app)).unwrap();
                let buffer = term.backend().buffer();
                let rows: Vec<_> = app
                    .hits
                    .iter()
                    .filter(|(r, action)| r.x == 0 && matches!(action, Action::Row(_)))
                    .collect();
                assert!(rows.len() >= 4);
                if rows.iter().all(|(r, _)| {
                    buffer[(r.x + 1, r.y + 1)].fg == ratatui::style::Color::Rgb(56, 123, 201)
                }) {
                    break;
                }
                assert!(start.elapsed() < Duration::from_secs(3));
                thread::sleep(Duration::from_millis(10));
            }
        }
        // Let the secondary panel finish loading before comparing idle frames.
        let deadline = Instant::now() + Duration::from_secs(3);
        while app.items.iter().any(|s| app.covers.get(s).is_none()) {
            assert!(Instant::now() < deadline);
            thread::sleep(Duration::from_millis(10));
            app.covers.begin_frame();
        }
        term.draw(|f| ui::draw(f, &mut app)).unwrap();
        let before = term.backend().buffer().clone();
        app.frame += 30;
        term.draw(|f| ui::draw(f, &mut app)).unwrap();
        for (a, b) in before.content.iter().zip(&term.backend().buffer().content) {
            if a.symbol() == "▀" || a.symbol().chars().any(char::is_alphanumeric) {
                assert_eq!(a, b);
            }
        }
    }

    #[test]
    fn search_is_isolated_and_mouse_scroll_preserves_typing() {
        let mut a = App::new(Config::default());
        let s = Song {
            title: "Demo".into(),
            ..Default::default()
        };
        a.c.recent.push(s.clone());
        a.c.history.push(s.clone());
        a.go(Search);
        a.key(K::Char('d'));
        a.scroll(true);
        for ch in "emo123pn".chars() {
            a.key(K::Char(ch));
        }
        assert_eq!(a.page, Search);
        assert!(a.editing);
        assert_eq!(a.query, "demo123pn");
        a.query = "demo".into();
        a.edited();
        a.handle_update(Update::Library(0, vec![], vec![]));
        assert!(a.items.is_empty() && a.focus().is_none());
        let id = a.requests[Search as usize];
        a.handle_update(Update::Songs(Search, id, Ok(vec![s])));
        a.edited();
        assert_eq!(a.items.len(), 1);
        assert!(!a.searching && a.search_due.is_none());
    }
    #[test]
    fn immediate_pause_is_visible_while_buffering() {
        let mut a = App::new(Config::default());
        a.player.start(Song {
            file: Some("missing.wav".into()),
            ..Default::default()
        });
        a.key(K::Char(' '));
        let mut terminal = Terminal::new(TestBackend::new(110, 32)).unwrap();
        terminal.draw(|f| ui::draw(f, &mut a)).unwrap();
        let rendered: String = terminal
            .backend()
            .buffer()
            .content
            .iter()
            .map(|cell| cell.symbol())
            .collect();
        assert!(rendered.find("NOW PLAYING").unwrap() < rendered.find("Up Next").unwrap());
        assert!(rendered.contains("Paused"));
        assert!(!rendered.contains("Loading"));
    }
    #[test]
    fn same_track_and_previous_do_not_restart_audio() {
        let mut a = App::new(Config::default());
        let s = Song {
            title: "Demo".into(),
            seconds: 100,
            ..Default::default()
        };
        a.items.push(s.clone());
        a.queue.push(s.clone());
        a.player.song = Some(Song { seconds: 101, ..s });
        a.player.position = 52.;
        a.key(K::Enter);
        a.key(K::Char('p'));
        assert_eq!(a.player.position, 52.);
        assert!(!a.player.loading);
    }
    #[test]
    fn bitrate_only_appears_for_mp3() {
        let mut a = App::new(Config::default());
        a.go(Settings);
        let mut term = Terminal::new(TestBackend::new(120, 34)).unwrap();
        for format in FORMATS {
            a.c.format = format.into();
            term.draw(|f| ui::draw(f, &mut a)).unwrap();
            let text: String = term
                .backend()
                .buffer()
                .content
                .iter()
                .map(|cell| cell.symbol())
                .collect();
            assert_eq!(text.contains("Bitrate"), format == "mp3");
            assert_eq!(text.contains("kbps"), format == "mp3");
            assert_eq!(
                a.hits
                    .iter()
                    .filter(|(_, action)| matches!(action, Action::Row(_)))
                    .count(),
                a.c.settings_count()
            );
        }
    }
    #[test]
    fn pending_play_ignores_stale_and_later_results() {
        let mut app = App::new(Config::default());
        app.go(Search);
        app.play_when_ready = true;
        app.editing = false;
        let current = app.requests[Search as usize];
        app.query = "music".into();
        let song = Song {
            title: "Music".into(),
            file: Some("missing.wav".into()),
            ..Default::default()
        };
        app.handle_update(Update::Partial(current - 1, vec![song.clone()]));
        assert!(app.player.song.is_none());
        app.handle_update(Update::Partial(current, vec![song]));
        assert_eq!(app.player.song.as_ref().unwrap().title, "Music");
        app.handle_update(Update::Songs(Search, current, Ok(vec![Song::default()])));
        assert_eq!(app.player.song.as_ref().unwrap().title, "Music");
    }
    #[test]
    fn single_action_plays_highlighted_search_result() {
        for mouse in [false, true] {
            let mut app = App::new(Config::default());
            app.c.history = ["First", "Selected"]
                .map(|title| Song {
                    title: title.into(),
                    file: Some("missing.wav".into()),
                    ..Default::default()
                })
                .to_vec();
            app.go(Search);
            app.index = 1;
            if mouse {
                let mut term = Terminal::new(TestBackend::new(110, 32)).unwrap();
                term.draw(|f| ui::draw(f, &mut app)).unwrap();
                let rect = app
                    .hits
                    .iter()
                    .find(|(_, action)| matches!(action, Action::Row(1)))
                    .unwrap()
                    .0;
                app.click(rect.x + 1, rect.y);
            } else {
                app.key(K::Enter);
            }
            assert_eq!(app.player.song.as_ref().unwrap().title, "Selected");
            assert!(!app.editing);
        }
    }
    #[test]
    fn background_moves_without_changing_hits() {
        let mut app = App::new(Config::default());
        let mut term = Terminal::new(TestBackend::new(120, 36)).unwrap();
        for theme in 0..THEMES.len() {
            app.c.theme = theme;
            term.draw(|f| ui::draw(f, &mut app)).unwrap();
            let before = term.backend().buffer().clone();
            let count = app.hits.len();
            app.frame += 40;
            term.draw(|f| ui::draw(f, &mut app)).unwrap();
            assert_ne!(&before, term.backend().buffer());
            assert_eq!(count, app.hits.len());
        }
    }
    #[test]
    fn home_playlist_and_recent_navigation() {
        let mut app = App::new(Config::default());
        app.c.recent.push(Song {
            title: "History".into(),
            ..Default::default()
        });
        app.playlists.push(Playlist {
            name: "Morning".into(),
            tracks: vec![Song {
                title: "Local".into(),
                ..Default::default()
            }],
        });
        app.go(Home);
        assert_eq!(app.items[0].title, "History");
        app.key(K::Char(']'));
        assert_eq!(app.items[0].title, "Local");
        app.key(K::Esc);
        assert_eq!(app.items[0].title, "History");
    }
    #[test]
    fn browsing_does_not_start_remote_streams() {
        let mut app = App::new(Config::default());
        app.items = ["first", "second"]
            .map(|name| Song {
                video: name.into(),
                ..Default::default()
            })
            .to_vec();
        app.prepare_audio();
        assert!(app.preload.is_none());
        app.index = 1;
        app.prepare_audio();
        assert!(app.preload.is_none());
        assert!(app.player.song.is_none());
    }
    #[test]
    fn changing_preload_never_replaces_playback() {
        let mut app = App::new(Config::default());
        app.items = ["First", "Second", "Third"]
            .map(|title| Song {
                title: title.into(),
                seconds: 200,
                ..Default::default()
            })
            .to_vec();
        app.queue = app.items.clone();
        app.player.song = Some(app.queue[0].clone());
        app.player.position = 50.;
        app.tick();
        assert!(app.preload.is_none());
        app.index = 2;
        app.tick();
        assert!(app.preload.is_none());
        assert_eq!(app.current, 0);
        assert_eq!(app.player.position, 50.);
        app.player.position = 195.;
        app.tick();
        assert_eq!(app.preload.as_ref().unwrap().song.title, "Second");
        assert_eq!(app.player.song.as_ref().unwrap().title, "First");
    }
    #[test]
    fn all_layouts_fit_small_and_large_areas() {
        for (w, h) in [(36, 14), (78, 22), (100, 20), (142, 46)] {
            let mut app = App::new(Config::default());
            app.player.song = Some(Song::default());

            let mut terminal = Terminal::new(TestBackend::new(w, h)).unwrap();
            for theme in 0..THEMES.len() {
                app.c.theme = theme;
                for page in [Settings, Library, Home] {
                    app.page = page;
                    app.index = 9;
                    terminal.draw(|f| ui::draw(f, &mut app)).unwrap();
                    assert!(app
                        .hits
                        .iter()
                        .all(|(r, _)| r.right() <= w && r.bottom() <= h));
                }
            }
        }
    }

    #[test]
    fn library_drills_into_direct_and_playlist_entries() {
        let mut a = App::new(Config::default());
        a.page = Library;
        a.library_root = true;
        let first = Song {
            title: "Queued".into(),
            file: Some("list/one.mp3".into()),
            ..Song::default()
        };
        let second = Song {
            title: "Single".into(),
            file: Some("two.mp3".into()),
            ..Song::default()
        };
        a.handle_update(Update::Library(
            0,
            vec![first.clone(), second.clone()],
            vec![Playlist {
                name: "Album".into(),
                tracks: vec![first.clone()],
            }],
        ));
        assert_eq!(a.items[0].title, "All downloaded songs");
        a.key(K::Enter);
        assert_eq!(a.items, [first.clone(), second]);
        a.key(K::Esc);
        a.key(K::Down);
        a.key(K::Enter);
        assert_eq!(a.items, [first]);
        assert!(a.player.song.is_none());
    }
    #[test]
    fn failed_items_wait_until_other_tracks_finish() {
        let mut app = App::new(Config::default());
        let song = Song {
            title: "One".into(),
            ..Default::default()
        };
        app.pending.push_back(Song::default().into());
        app.handle_update(Update::Saved(
            song.clone().into(),
            Err(anyhow::anyhow!("No audio")),
        ));
        assert!(!app.hold);
        let next = app.pending.pop_front().unwrap();
        app.handle_update(Update::Saved(next, Ok("Done".into())));
        assert!(!app.hold);
        assert!(app.retry_ready());
        assert_eq!(app.failed.front(), Some(&song));
        app.key(K::Char('z'));
        assert_eq!(app.pending[0].song, song);
        assert!(app.failed.is_empty());
    }
    #[test]
    fn temporary_rejection_retries_without_user_action() {
        let mut a = App::new(Config::default());
        let song = Song {
            title: "Blocked".into(),
            ..Default::default()
        };
        a.active.push((song.clone(), "Matching"));
        a.pending.push_back(Song::default().into());
        a.handle_update(Update::Saved(
            song.clone().into(),
            Err(crate::catalog::ProviderError::Temporary.into()),
        ));
        assert!(!a.hold);
        assert!(a.active.is_empty());
        assert_eq!(a.pending.len(), 2);
        assert_eq!(a.pending[0].song, Song::default());
        assert_eq!(a.pending[1].song, song);
        assert_eq!(a.pending[1].retries, 1);
    }
    #[test]
    fn restored_failures_do_not_hold_new_downloads() {
        let mut app = App::new(Config {
            failed_downloads: vec![Song {
                title: "Failed".into(),
                ..Default::default()
            }],
            ..Default::default()
        });
        assert!(app.retry_ready());
        app.items.push(Song {
            title: "Next".into(),
            ..Default::default()
        });
        app.key(K::Char('d'));
        assert!(!app.hold);
        assert_eq!(app.pending[0].song.title, "Next");
        assert_eq!(app.failed.len(), 1);
        app.key(K::Char('x'));
        assert!(app.failed.is_empty() && app.pending.is_empty());
    }
    #[test]
    fn queue_pause_dedup_and_clear() {
        let dir = tempfile::tempdir().unwrap();
        let mut app = App::new(Config {
            dir: dir.path().to_owned(),
            ..Default::default()
        });
        app.items = vec![
            Song {
                title: "A".into(),
                ..Default::default()
            },
            Song {
                title: "B".into(),
                ..Default::default()
            },
        ];
        app.key(K::Char('D'));
        assert!(!app.hold);
        assert_eq!(app.pending.len(), 2);
        app.key(K::Char('z'));
        assert!(app.hold);
        app.tick();
        assert!(app.active.is_empty());
        app.key(K::Char('D'));
        assert!(!app.hold);
        assert_eq!(app.pending.len(), 2);
        app.key(K::Char('z'));
        app.key(K::Char('d'));
        assert!(!app.hold);
        assert_eq!(app.pending.len(), 2);
        app.key(K::Char('x'));
        assert!(app.pending.is_empty());
        assert!(!app.hold);
    }
    #[test]
    fn history_is_bounded_and_deduplicated() {
        let mut history = vec![];
        for i in 0..40 {
            remember(&mut history, i)
        }
        remember(&mut history, 17);
        assert_eq!(history.len(), 30);
        assert_eq!(history[0], 17);
        assert_eq!(history.iter().filter(|&&i| i == 17).count(), 1);
    }
}
