mod app;
mod catalog;
mod covers;
mod media;
mod player;
mod playlists;
mod ui;

use anyhow::{ensure, Context, Result};
use catalog::{catalog, Song};
use clap::Parser;
use media::{download, Config};
use std::{
    path::PathBuf,
    process::Command,
    sync::atomic::{AtomicUsize, Ordering},
    thread,
};

#[derive(Parser)]
#[command(
    version,
    about = "OpenTunes • Start without arguments for the music player"
)]
struct Args {
    /// Search text, Spotify/YouTube link or local audio path
    input: Option<String>,
    #[arg(long, conflicts_with = "input")]
    search: Option<String>,
    /// Opt in to using a signed-in browser session with yt-dlp for this run
    #[arg(long, value_name = "BROWSER")]
    cookies_from_browser: Option<String>,
    /// Require the original video ID even when a public match is available
    #[arg(long)]
    exact_uploads: bool,
    /// Print the matching tracks without downloading
    #[arg(long)]
    list: bool,
    #[arg(long)]
    batch: Option<PathBuf>,
    #[arg(short,long,value_parser=["mp3","flac","wav","opus","m4a"])]
    format: Option<String>,
    /// MP3 bitrate only
    #[arg(short='q',long,alias="bitrate",value_parser=["128","192","256","320","128k","192k","256k","320k"])]
    quality: Option<String>,
    #[arg(short, long)]
    output: Option<PathBuf>,
    #[arg(short,long,value_parser=clap::value_parser!(u8).range(1..=5))]
    concurrency: Option<u8>,
    #[arg(long)]
    no_lyrics: bool,
    #[arg(long)]
    lrc: bool,
    #[arg(long)]
    overwrite: bool,
    #[arg(long, alias = "diagnostics")]
    check: bool,
    #[arg(short = 'i', long, alias = "interactive")]
    tui: bool,
}
fn main() -> Result<()> {
    let args = Args::parse();
    catalog::EXACT_UPLOADS.store(args.exact_uploads, Ordering::Relaxed);

    if let Some(browser) = args.cookies_from_browser {
        let _ = catalog::BROWSER.set(browser);
    }
    if args.check {
        let mut ok = true;
        for (name, arg) in [
            ("curl", "--version"),
            ("ffmpeg", "-version"),
            ("yt-dlp", "--version"),
        ] {
            match Command::new(name).arg(arg).output() {
                Ok(out) if out.status.success() => println!(
                    "{name}  {}",
                    String::from_utf8_lossy(&out.stdout)
                        .lines()
                        .next()
                        .unwrap_or("OK")
                ),
                _ => {
                    ok = false;
                    println!("{name} unavailable")
                }
            }
        }
        ensure!(ok, "Missing media tools");
        return Ok(());
    }
    let mut c = Config::load()?;
    if let Some(dir) = args.output {
        c.dir = dir
    }
    if let Some(fmt) = args.format {
        c.format = fmt
    }
    if let Some(q) = args.quality {
        ensure!(c.format == "mp3", "--quality is available only for MP3");
        c.rate = q.trim_end_matches('k').parse()?
    }
    if let Some(n) = args.concurrency {
        c.workers = n.into()
    }
    if args.no_lyrics {
        c.lyrics = false
    }
    if args.lrc {
        c.lyrics = true;
        c.lrc = true
    }
    let mut inputs: Vec<_> = args.input.or(args.search).into_iter().collect();
    if let Some(path) = args.batch {
        inputs.extend(
            std::fs::read_to_string(path)?
                .lines()
                .map(str::trim)
                .filter(|s| !s.is_empty() && !s.starts_with('#'))
                .map(str::to_owned),
        );
        ensure!(!inputs.is_empty(), "Empty batch file")
    }
    if args.tui || (inputs.is_empty() && !args.list) {
        return app::run(c, inputs.first().cloned());
    }
    if inputs.is_empty() {
        for song in media::scan(&c.dir) {
            println!("{} — {}  {}", song.artist, song.title, song.album);
        }
        return Ok(());
    }
    let mut songs = vec![];
    let mut input_failures = 0;
    let mut seen = std::collections::HashSet::new();
    for (index, input) in inputs.into_iter().enumerate() {
        if !args.list && !seen.insert(input.clone()) {
            continue;
        }
        let path = PathBuf::from(&input);
        if path.is_file() {
            songs.push(Song {
                file: Some(path.clone()),
                title: path
                    .file_stem()
                    .context("No filename")?
                    .to_string_lossy()
                    .into_owned(),
                artist: "Local".into(),
                ..Song::default()
            });
            continue;
        }
        let mut results = match catalog(&input) {
            Ok(rows) => rows,
            Err(e) => {
                eprintln!("Input {}: {e:#}", index + 1);
                input_failures += 1;
                continue;
            }
        };
        if !args.list && !input.contains("://") && !input.starts_with("spotify:") {
            results.truncate(1)
        }
        if !args.list {
            if let Err(e) = playlists::prepare(&c, &mut results) {
                eprintln!("Input {}: {e:#}", index + 1);
                input_failures += 1;
                continue;
            }
        }
        songs.extend(results)
    }
    if args.list {
        for s in songs {
            println!("{} — {}  {}", s.artist, s.title, s.album)
        }
        ensure!(input_failures == 0, "{input_failures} input(s) failed");
        return Ok(());
    }

    let queue = std::sync::Mutex::new(
        songs
            .into_iter()
            .map(media::DownloadJob::from)
            .collect::<std::collections::VecDeque<_>>(),
    );
    let failures = AtomicUsize::new(0);
    thread::scope(|scope| {
        for _ in 0..c.workers {
            scope.spawn(|| loop {
                // Release the queue lock before starting any network or file work.
                let next = queue.lock().unwrap().pop_front();
                let Some(mut job) = next else { break };
                match download(&job.song, &c, args.overwrite) {
                    Ok(msg) => println!("{msg}"),
                    Err(e) if job.retry(&e) => {
                        eprintln!("{}: {e} · queued retry {}", job.song.title, job.retries);
                        queue.lock().unwrap().push_back(job);
                    }
                    Err(e) => {
                        eprintln!("{}: {e:#}", job.song.title);
                        failures.fetch_add(1, Ordering::Relaxed);
                    }
                }
            });
        }
    });
    let failed = failures.into_inner();
    ensure!(
        failed == 0 && input_failures == 0,
        "{failed} download(s) and {input_failures} input(s) failed"
    );
    Ok(())
}
