# OpenTunes for the terminal

Run `opentunes` with no arguments for the Rust player. The [legacy Python client](legacy/README.md) remains available separately, including its Termux prompt. The Rust player uses its own settings and leaves the Python environment alone.

## One-line install

**Linux and macOS:**

```sh
curl -fsSL https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.sh | sh
```

**Windows (PowerShell):**

```powershell
irm https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.ps1 | iex
```

The installer downloads the matching archive from the `cli-latest` release and checks `SHA256SUMS.txt`. Linux x86-64 includes FFmpeg, yt-dlp, and the ALSA PulseAudio plugin. On macOS and Windows, the installer runs Homebrew or winget for missing `ffmpeg` and `yt-dlp` packages when available, or prints manual steps. If no archive matches your architecture, it falls back to `cargo install` when Rust is installed.

## Linux runtime

With a matching Linux archive, extract it to a new directory and keep the files together.

```sh
tar xzf opentunes-linux-$(uname -m).tar.gz
./opentunes/run --check
./opentunes/run
```

The launcher uses the packaged OpenTunes, audio-only FFmpeg 7.1.5 and yt-dlp 2026.12.12 Python zip application. It expects Python 3.10+, curl, CA certificates, ALSA, OpenSSL 3, libopus, libmp3lame and a compatible glibc on the host. Some YouTube formats require a supported JavaScript runtime such as Deno on PATH. Network access, provider availability and region restrictions apply. The launcher keeps the private FFmpeg off your global PATH. On x86-64 Linux it uses the bundled ALSA PulseAudio plugin when pactl detects an active server, including PipeWire. Set ALSA_CONFIG_PATH to use your own ALSA routing.

### Build the small Linux archive

From `cli/` with a current stable Rust toolchain and the following Debian build dependencies installed, run

```sh
sudo apt install build-essential pkg-config libasound2-dev libssl-dev libopus-dev libmp3lame-dev curl python3 ca-certificates
./package-linux.sh
```

The script verifies the upstream downloads, builds a limited set of codecs, and fails if the unpacked directory reaches 100,000,000 bytes. The archive lands in `cli/dist/`. Only the extracted runtime is needed to run it. The size check excludes preinstalled OS dependencies, your music, source tree, compilers and build caches. Building from source needs substantially more disk space. The script targets the build host, so build on the oldest distribution you need to support.

### Use existing media tools

With Rust, curl, FFmpeg, yt-dlp installed in the active environment, and the platform audio development files installed (Linux uses ALSA and pkg-config), run from the repository root

```sh
cargo install --locked --path cli
opentunes --check
opentunes
```

The system FFmpeg installation varies in size. This route installs only the Rust application. Linux is the tested platform. Use the legacy guide for Termux.

## Controls

| Keyboard | Mouse or action |
|---|---|
| 1–4, Tab, Shift+Tab | Click Home, Search, Library or Settings |
| ↑ ↓, j k, Home, End | Scroll the list with the wheel |
| Enter | Click a track to start a queue from the visible collection, or click a setting to cycle it |
| / or 2 | Start typing a song or artist, or paste a link. Down moves focus to results. One click or Enter plays the highlighted song. If results are pending and nothing is highlighted, Enter plays the first result when it arrives |
| Esc, Ctrl+U | Return to search history, or clear the current input |
| Space, p, n | Pause/resume, previous, next |
| ← → | Seek by ten seconds or click the timeline when duration is known |
| – and + | Volume down and up |
| d, Shift+D | Download the selection or all remote tracks in the current collection. Both keys start a held queue. |
| z, x | Hold or resume the waiting list. Once idle, z retries incomplete tracks. x clears waiting and incomplete tracks. |
| r | Refresh Home, Library or the current search |
| ?, q | Help, quit |

Home shows downloaded playlists and recently played tracks. Click a playlist or use **[** and **]** to browse. Press **Esc** to return to recent tracks. Only tracks that started playing enter this history.

Library opens a list of playlists. Select **All downloaded songs** for every local track, including playlist entries. Open a playlist with Enter or a click. Esc or a click on the Library heading takes you back. OpenTunes also reads existing M3U and M3U8 files and music subfolders, without moving your existing audio.

**Shift+D** saves the full visible collection. The CLI also groups tracks from each supplied playlist link. New playlists get their own folder directly inside the music directory (for example, `~/Music/OpenTunes/<Playlist Name>/`) with numbered files and an M3U8 manifest. Files keep the same order as the provider, including repeated tracks. Direct downloads stay in the music folder. Change the folder in Settings with Ctrl+U before typing a new path.

Search shows history only when the field is empty. Typing filters the local library by title and artist immediately. After an 85 ms pause, OpenTunes searches YouTube Music and iTunes in parallel without a country filter. The first response appears immediately, followed by additional results from the other provider. YouTube search provides a fallback. Providers can still limit which songs are available. Editing cancels obsolete text requests. The last 16 successful text searches are cached in memory, and **r** refreshes a result list after you leave the field. Scrolling keeps text focus. Press Esc to return to keyboard shortcuts.

### Appearance and playback

Open Settings with **4**. Click a setting or select it with the arrows and press Enter. Choices persist across sessions.

| Setting | Choices |
|---|---|
| Interface | Aurora, Ember, Lagoon, Sakura, Phosphor, Daybreak, Ultraviolet, and Glacier. Each theme paints its own animated scene across both panels (space and Saturn, rainy skyline with a train, underwater reef and manta ray, crescent moon with torii gate and falling petals, CRT oscilloscope, sunlit hills with a windmill, retro sunset grid, and arctic aurora peaks). Daybreak and Glacier are light themes. |
| Autoplay | Advance after the full track ends, or stop after each track. An interrupted stream retries at the last position. If recovery fails, press Space to retry. Unknown durations disable automatic advancement. |

The player shows the current song above **Up Next**. Each vertical bar keeps its own color as it moves. OpenTunes blends the animated scene into panel backgrounds inside the terminal and keeps text and artwork in the foreground. Audio runs independently of terminal redraws. Ten-second skips reuse buffered audio when available. Jumps outside the buffer can take longer. Narrow windows stack the player below the list.

Only MP3 exposes a bitrate setting and accepts the CLI flag `-q` or `--quality`. Other formats use encoder defaults. Local tracks can display timed lines from adjacent .lrc files.

Browsing and hovering never start audio streams. With autoplay enabled and downloads idle, OpenTunes can prepare the next queued song in the final 12 seconds of playback. Stream links stay in memory for up to five minutes for quick replays. A first play may still take several seconds.

### Cover art

OpenTunes sends native PNGs to supported Konsole, Ghostty, Kitty and WezTerm sessions. It uses a filtered text rendering in other terminals and inside multiplexers. Set `OPENTUNES_GRAPHICS=kitty` to force the Kitty graphics protocol or `OPENTUNES_GRAPHICS=blocks` to force the portable rendering.

Local tracks use embedded artwork, a same-stem image, or a cover or folder image in the album directory (JPG, JPEG, PNG or WebP). A music tile stands in for unavailable artwork.

## Commands

```sh
opentunes --list                  # Local library
opentunes --list "artist song"
opentunes --tui "artist song"
opentunes --search "artist song" -f mp3 -q 192k --lrc
opentunes "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa" -f flac
opentunes --batch links.txt -c 3 -o ./music
opentunes ./recording.wav --no-lyrics -f opus
opentunes --help
```

Use only material you have permission to save. Without `--list` or `--tui`, plain text downloads the first result. Links import public Spotify tracks, albums and playlists or YouTube videos and playlists. Spotify supplies metadata for the tracks exposed by its public embed, which can truncate long lists. Audio comes from YouTube. If the full stream is unavailable, the player reports the failure and stops. Batch files accept one input per line with blank lines and # comments ignored. Existing files are skipped unless you pass `--overwrite`.

### Downloading while listening

Run `opentunes` as usual. For public uploads, the Rust downloader first requests direct audio using a player profile from the Android app. It verifies each 1 MiB range and can refresh an expired link twice, continuing only if the audio format, length, duration and modification identifier still match. If the server omits the size or a range transfer fails, OpenTunes can restart the download in a separate file. If the audio fails validation, it tries yt-dlp for the same upload before looking for another recording. Explicit browser sessions use yt-dlp directly. Playback runs independently. Provider verification and rate limits can still leave tracks incomplete. FFmpeg converts the completed file and OpenTunes writes available tags and artwork. Allow temporary disk space for both the source and converted audio per active worker.

**Shift+D** queues the playlist in provider order. Playback and downloads try the requested upload first. Downloads can try up to six ranked candidates including the original and broader fallback queries. If the requested upload fails, OpenTunes looks for a matching public upload (up to 15 seconds duration difference for named artists, or 6 seconds for generic uploaders) while penalizing mismatched covers, lyric clips, and vinyl rips. The source tag records the actual URL and the requested URL. This comparison cannot verify identical audio. Use `opentunes --exact-uploads` to require the original YouTube ID. Each download has its own retry budget.

Tracks in Library use their existing files for playback even if the original URL is unavailable. Artwork comes from embedded pictures, nearby image files or cached provider thumbnails in `~/.cache/opentunes/covers` (or XDG_CACHE_HOME). Damaged images fall through to the next source.

When a saved OpenTunes source tag disagrees with the requested YouTube ID, queuing the playlist again retries that entry. In a downloaded playlist, **d** retries the selected mismatch and **Shift+D** retries the mismatches in the current format. Successful repairs keep a hidden `.previous-*` backup alongside the file. Failed attempts leave the old file unchanged. An untagged file cannot be checked this way. Explicit `--overwrite` still replaces files without backups.

The player reuses a local copy with the same source ID. A cold stream still depends on the provider and network. Bursts of wheel and navigation events are combined before repainting.

Workers start with a short 150 ms stagger as slots open. An interrupted transfer or transient server error moves that track to the back of the queue for up to two additional attempts. Unresolved verification requests, HTTP 429 responses and exhausted attempts leave the affected track in the incomplete list. Other downloads continue. There is no queue-wide countdown.

Press **z** during a batch to hold or resume waiting tracks. Once the batch finishes, **z** retries incomplete tracks. Press **x** to clear waiting and incomplete tracks. New downloads can start even with incomplete tracks from a previous batch. Press **q** after active transfers finish to save held and incomplete tracks. Repeat a CLI batch with the same destination and format to skip completed files. A partial CLI batch exits with a failure count.

Settings and the last 30 entries of each history live in `~/.config/opentunes/terminal.json` or the file named by `OPENTUNES_CONFIG`. Audio defaults to `~/Music/OpenTunes`. See the repository's SPEC.md for matching and output behavior.

## Checks

```sh
cargo fmt --check
cargo clippy --locked --all-targets -- -D warnings
cargo test --locked
```

The ignored audio roundtrip test needs FFmpeg on PATH and an audio device. CI uses ALSA's null sink and runs it with `cargo test --locked -- --include-ignored`.
