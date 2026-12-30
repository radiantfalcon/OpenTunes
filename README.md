<p align="center"><picture><source media="(max-width: 800px)" srcset="docs/showcase/cover-small.svg"><img align="top" width="100%" src="docs/showcase/cover.svg" alt="OpenTunes"></picture><a href="https://github.com/radiantfalcon/OpenTunes/releases/latest"><picture><source media="(max-width: 800px)" srcset="docs/showcase/nav0-small.svg"><img align="top" width="15%" src="docs/showcase/nav0.svg" alt="Download"></picture></a><a href="#screenshots"><picture><source media="(max-width: 800px)" srcset="docs/showcase/nav1-small.svg"><img align="top" width="18%" src="docs/showcase/nav1.svg" alt="Screenshots"></picture></a><a href="#android-features"><picture><source media="(max-width: 800px)" srcset="docs/showcase/nav2-small.svg"><img align="top" width="13%" src="docs/showcase/nav2.svg" alt="Features"></picture></a><a href="cli/README.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/nav3-small.svg"><img align="top" width="19%" src="docs/showcase/nav3.svg" alt="CLI &amp; Termux"></picture></a><a href="https://github.com/radiantfalcon/OpenTunes-desktop"><picture><source media="(max-width: 800px)" srcset="docs/showcase/nav4-small.svg"><img align="top" width="25%" src="docs/showcase/nav4.svg" alt="Windows Desktop"></picture></a><a href="https://github.com/radiantfalcon/OpenTunes/issues"><picture><source media="(max-width: 800px)" srcset="docs/showcase/nav5-small.svg"><img align="top" width="10%" src="docs/showcase/nav5.svg" alt="Issues"></picture></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/platforms-small.svg"><img align="top" width="100%" src="docs/showcase/platforms.svg" alt="Available on"></picture><a href="https://github.com/radiantfalcon/OpenTunes/releases/latest"><picture><source media="(max-width: 800px)" srcset="docs/showcase/os-android-small.svg"><img align="top" width="20%" src="docs/showcase/os-android.svg" alt="Android"></picture></a><a href="cli/legacy/README.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/os-termux-small.svg"><img align="top" width="20%" src="docs/showcase/os-termux.svg" alt="Termux"></picture></a><a href="cli/README.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/os-linux-small.svg"><img align="top" width="20%" src="docs/showcase/os-linux.svg" alt="Linux CLI"></picture></a><a href="cli/README.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/os-macos-small.svg"><img align="top" width="20%" src="docs/showcase/os-macos.svg" alt="macOS CLI"></picture></a><a href="https://github.com/radiantfalcon/OpenTunes-desktop"><picture><source media="(max-width: 800px)" srcset="docs/showcase/os-windows-small.svg"><img align="top" width="20%" src="docs/showcase/os-windows.svg" alt="Windows App"></picture></a><a name="screenshots"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/gallery0-small.svg"><img align="top" width="100%" src="docs/showcase/gallery0.svg" alt="Screenshots  /  Android"></picture><a href="docs/showcase/1.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot1-small.svg"><img align="top" width="33%" src="docs/showcase/shot1.svg" alt="Search and stream"></picture></a><a href="docs/showcase/2.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot2-small.svg"><img align="top" width="34%" src="docs/showcase/shot2.svg" alt="Color from every cover"></picture></a><a href="docs/showcase/3.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot3-small.svg"><img align="top" width="33%" src="docs/showcase/shot3.svg" alt="Synced word by word"></picture></a><a href="docs/showcase/4.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot4-small.svg"><img align="top" width="33%" src="docs/showcase/shot4.svg" alt="Offline library"></picture></a><a href="docs/showcase/5.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot5-small.svg"><img align="top" width="34%" src="docs/showcase/shot5.svg" alt="Full playlists saved"></picture></a><a href="docs/showcase/6.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot6-small.svg"><img align="top" width="33%" src="docs/showcase/shot6.svg" alt="Your format, your bitrate"></picture></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/gallery6-small.svg"><img align="top" width="100%" src="docs/showcase/gallery6.svg" alt="Terminal (CLI)"></picture><a href="docs/showcase/7.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot7-small.svg"><img align="top" width="100%" src="docs/showcase/shot7.svg" alt="Stream in your terminal: live playback with album art, synced lyrics, and visualizer"></picture></a><a href="docs/showcase/8.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot8-small.svg"><img align="top" width="100%" src="docs/showcase/shot8.svg" alt="Search and play fast: live search results with instant streaming and cover art"></picture></a><a href="docs/showcase/9.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/shot9-small.svg"><img align="top" width="100%" src="docs/showcase/shot9.svg" alt="Your format, your setup: format, bitrate, download workers, lyrics, and animated scenes"></picture></a><a name="repository-layout"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/repository-layout-small.svg"><img align="top" width="100%" src="docs/showcase/repository-layout.svg" alt="Repository layout — OpenTunes keeps two independent applications in one repository. The Android app uses Kotlin and Compose. The terminal app uses Rust and Ratatui. The legacy Python terminal client remains available for older setups and Termux. Each client owns its playback or download code. A change in one directory does not update the others. See SPEC.md for matching, metadata and output differences."></picture><a name="android-features"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/android-features-small.svg"><img align="top" width="100%" src="docs/showcase/android-features.svg" alt="Android features — | Feature | What it does | |---|---| | Search &amp; link import | Search tracks live or paste a Spotify or YouTube track, album, or playlist link to preview and stream immediately | | Concurrent background downloads | Queue full playlists with 1 to 5 parallel workers, pause or resume anytime, and keep downloading with the screen off | | Five audio formats | Convert and save tracks as MP3 (128k to 320k), FLAC, OPUS, WAV, or M4A with embedded cover art and metadata tags | | Word-by-word synced lyrics | Pulls time-synced lyrics from LRCLIB, interpolates word timing on Enhanced LRC files, and saves .lrc sidecar files for offline playback | | Dynamic album-art player | Full-screen player samples cover colors for its ambient backdrop, with swipe-to-skip artwork, double-tap +/-10s seek, and Up Next queue controls | | Offline library &amp; playlists | Scans your device music folder via MediaStore, groups folder playlists, lets you create and drag-reorder custom playlists, and tracks Most repeated plays | | Material You &amp; Liquid Glass | Pure AMOLED black canvas with dynamic wallpaper accents, translucent floating mini-player and nav capsules, and 120Hz display refresh tuning |"></picture><a name="download--install"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/download--install-small.svg"><img align="top" width="100%" src="docs/showcase/download--install.svg" alt="Download &amp; install —  Platform — Get it "></picture><a href="https://github.com/radiantfalcon/OpenTunes/releases/latest"><picture><source media="(max-width: 800px)" srcset="docs/showcase/download--install-1-small.svg"><img align="top" width="100%" src="docs/showcase/download--install-1.svg" alt=" Android App — Download OpenTunes-v*.apk from the latest release (Android 8.0+). Verified .sha256 checksums are attached to every release. "></picture></a><a href="cli/README.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/download--install-2-small.svg"><img align="top" width="100%" src="docs/showcase/download--install-2.svg" alt=" Terminal (Linux, macOS, Windows) — Rust CLI and full-screen player with search, live streaming, downloaded playlists, cover art, an audio visualizer, Up Next queue, and mouse support. "></picture></a><a href="cli/legacy/README.md"><picture><source media="(max-width: 800px)" srcset="docs/showcase/download--install-3-small.svg"><img align="top" width="100%" src="docs/showcase/download--install-3.svg" alt=" Termux and legacy CLI — Python setup and flags "></picture></a><a href="https://github.com/radiantfalcon/OpenTunes-desktop"><picture><source media="(max-width: 800px)" srcset="docs/showcase/download--install-4-small.svg"><img align="top" width="100%" src="docs/showcase/download--install-4.svg" alt=" Windows Desktop App — Native Rust desktop app with an installer at radiantfalcon/OpenTunes-desktop. "></picture></a><a name="terminal-quick-install"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/terminal-quick-install-small.svg"><img align="top" width="100%" src="docs/showcase/terminal-quick-install.svg" alt="Terminal quick install — Linux and macOS: sh curl -fsSL https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.sh | sh Windows (PowerShell): powershell irm https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.ps1 | iex Both installers pull the matching archive from the cli-latest release and verify it against SHA256SUMS.txt. The Linux x86-64 archive bundles audio-only FFmpeg 7.1.5, yt-dlp 2026.12.12, and the ALSA PulseAudio plugin in under 100 MB (Python 3.10+, curl, CA certificates, ALSA, OpenSSL 3, libopus, and libmp3lame are expected on the host). On macOS and Windows, the installers add ffmpeg and yt-dlp via Homebrew or winget when those package managers are available. If no prebuilt archive exists for your architecture, they fall back to cargo install when Rust is present. Verify your setup and open the player: sh opentunes --check opentunes For manual builds or packaging the Linux runtime archive yourself, read cli/README.md."></picture><a name="terminal-controls"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/terminal-controls-small.svg"><img align="top" width="100%" src="docs/showcase/terminal-controls.svg" alt="Terminal controls — | Keys | Mouse or action | |---|---| | 1 to 4, Tab, Shift+Tab | Click Home, Search, Library, or Settings | | ↑ ↓, j k, Home, End | Move through the list, or scroll with the mouse wheel | | Enter | Play the selected track (building a queue from the visible list), open a playlist, or cycle a setting | | / or 2 | Jump to search to type a song/artist or paste a link (↓ focuses results; Enter plays the highlighted row or the first result once it arrives) | | Esc, Ctrl+U | Return to search history, step back from a playlist, or clear the text field while editing | | Space | Pause or resume playback (or retry after a playback error) | | p, n | Previous or next track in the queue | | ← →, | Seek 10 seconds back or forward, or click anywhere on the progress bar | | –, + (=) | Turn volume down or up in 5% steps | | d, Shift+D | Queue the selected track, or all remote tracks (and tagged mismatches) in the visible list | | z, x | Hold or resume waiting downloads (once idle, z retries incomplete tracks); x clears waiting and incomplete tracks | | [, ] | Switch between downloaded playlists on Home (Esc returns to recently played) | | r | Refresh Home, Library, or the current search results | | ?, q, Ctrl+C | Toggle the help overlay, or quit (saving held and incomplete downloads when no transfer is active) | You can also click the bottom transport buttons, the Home playlist cards, the Search submit and quick-action buttons, recent query chips, and tracks inside Up Next."></picture><a name="terminal-flags"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/terminal-flags-small.svg"><img align="top" width="100%" src="docs/showcase/terminal-flags.svg" alt="Terminal flags — sh opentunes # Start the full-screen player opentunes --tui &quot;artist song&quot; # Open the player with a search query (alias: -i) opentunes --list # Print the local library opentunes --list &quot;artist song&quot; # Print matching tracks without downloading opentunes --search &quot;artist song&quot; -f mp3 -q 192k --lrc # Download first match as 192k MP3 with .lrc lyrics opentunes &quot;https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa&quot; -f flac opentunes --batch links.txt -c 3 -o ./music # Download a list (1 to 5 workers) into ./music opentunes ./recording.wav --no-lyrics -f opus # Convert a local file without lyrics lookup opentunes --check # Check curl, ffmpeg, and yt-dlp (alias: --diagnostics) Other flags: -f/--format (mp3, flac, wav, opus, m4a), -q/--quality/--bitrate (MP3 only: 128k to 320k), -o/--output, -c/--concurrency (1 to 5), --lrc, --no-lyrics, --overwrite, --exact-uploads (skip fallback matching and require the original YouTube ID), --cookies-from-browser , --help, and --version."></picture><a name="build-it-yourself"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/build-it-yourself-small.svg"><img align="top" width="100%" src="docs/showcase/build-it-yourself.svg" alt="Build it yourself — bash cd android ./gradlew verifyAndroidIdentityLock testDebugUnitTest assembleDebug Requires JDK 17+ and Android SDK platform 34. Release APKs preserve the locked com.opentunes.app identifier and certificate fingerprint documented in IDENTITY_LOCK.md."></picture><a name="contributing"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/contributing-small.svg"><img align="top" width="100%" src="docs/showcase/contributing.svg" alt="Contributing — - Report a bug: Open an issue with your Android version or OS, app version, and steps to reproduce. - Write code: Fork the repo, create a branch, run cd android &amp;&amp; ./gradlew verifyAndroidIdentityLock testDebugUnitTest for Android or cargo test --locked --manifest-path cli/Cargo.toml for Rust, and open a pull request."></picture><a name="disclaimer--legal-notice"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/disclaimer--legal-notice-small.svg"><img align="top" width="100%" src="docs/showcase/disclaimer--legal-notice.svg" alt="Disclaimer &amp; Legal Notice — OpenTunes is an independent open-source project. It is not affiliated with or endorsed by Spotify AB, Google LLC, or YouTube. - No hosted catalog: OpenTunes does not host or distribute copyrighted music. Audio streams and metadata are fetched directly from public third-party sources or read from local files on your device. - Your usage, your responsibility: Using third-party links and downloading audio through OpenTunes must comply with the relevant service terms and the copyright laws in your region. - Third-party availability: Features that rely on external extractors or lyric services can break when upstream services change. - Copyleft terms: OpenTunes is GPLv3 software. Anyone may study, modify, and share it, provided distributed copies keep the same license and include source code."></picture><a name="license"></a><picture><source media="(max-width: 800px)" srcset="docs/showcase/license-small.svg"><img align="top" width="100%" src="docs/showcase/license.svg" alt="License — OpenTunes is licensed under the GNU General Public License v3.0 (GPL-3.0). See LICENSE for full terms."></picture></p>

<p align="center">
  <a href="https://github.com/radiantfalcon/OpenTunes/releases/latest"><img src="https://img.shields.io/github/v/release/radiantfalcon/OpenTunes?label=latest%20release&color=8ab4f8" alt="Latest release"></a>
  <a href="https://github.com/radiantfalcon/OpenTunes/releases"><img src="https://img.shields.io/github/downloads/radiantfalcon/OpenTunes/total?label=downloads&color=8ab4f8" alt="Downloads"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
  <a href="https://github.com/radiantfalcon/OpenTunes/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/radiantfalcon/OpenTunes/ci.yml?label=CI" alt="CI status"></a></p>

<details>
<summary>Text version · Copy commands, links and tables</summary>

<p align="center">
  <img src="docs/banner.webp" alt="OpenTunes" width="100%">
</p>

<h3 align="center">Stream, download, and keep your music offline.</h3>

<p align="center">
  OpenTunes is a free, open-source music player and downloader for Android and the terminal. No ads, no account, and no subscription.
</p>

<p align="center">
  <a href="https://github.com/radiantfalcon/OpenTunes/releases/latest"><img src="https://img.shields.io/github/v/release/radiantfalcon/OpenTunes?label=latest%20release&color=8ab4f8" alt="Latest release"></a>
  <a href="https://github.com/radiantfalcon/OpenTunes/releases"><img src="https://img.shields.io/github/downloads/radiantfalcon/OpenTunes/total?label=downloads&color=8ab4f8" alt="Downloads"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-blue" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+">
  <a href="https://github.com/radiantfalcon/OpenTunes/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/radiantfalcon/OpenTunes/ci.yml?label=CI" alt="CI status"></a>
</p>

<!-- Trendshift badges (uncomment and replace YOUR_TRENDSHIFT_ID once indexed on trendshift.io):
<p align="center">
  <a href="https://trendshift.io/repositories/YOUR_TRENDSHIFT_ID?utm_source=trendshift-badge&amp;utm_medium=badge&amp;utm_campaign=badge-trendshift-YOUR_TRENDSHIFT_ID" target="_blank" rel="noopener noreferrer"><img src="https://trendshift.io/api/badge/trendshift/repositories/YOUR_TRENDSHIFT_ID/daily?language=Kotlin" alt="radiantfalcon/OpenTunes | Trendshift" width="250" height="55"/></a>
  <a href="https://trendshift.io/repositories/YOUR_TRENDSHIFT_ID?utm_source=trendshift-badge&amp;utm_medium=badge&amp;utm_campaign=badge-trendshift-YOUR_TRENDSHIFT_ID" target="_blank" rel="noopener noreferrer"><img src="https://trendshift.io/api/badge/trendshift/repositories/YOUR_TRENDSHIFT_ID/weekly?language=Kotlin" alt="radiantfalcon/OpenTunes | Trendshift" width="250" height="55"/></a>
  <a href="https://trendshift.io/repositories/YOUR_TRENDSHIFT_ID?utm_source=repository-badge&amp;utm_medium=badge&amp;utm_campaign=badge-repository-YOUR_TRENDSHIFT_ID" target="_blank" rel="noopener noreferrer"><img src="https://trendshift.io/api/badge/repositories/YOUR_TRENDSHIFT_ID" alt="radiantfalcon/OpenTunes | Trendshift" width="250" height="55"/></a>
</p>
-->

<p align="center">
  <a href="https://github.com/radiantfalcon/OpenTunes/releases/latest"><b>Download</b></a>
  &nbsp;·&nbsp;
  <a href="#-screenshots">Screenshots</a>
  &nbsp;·&nbsp;
  <a href="#-android-features">Features</a>
  &nbsp;·&nbsp;
  <a href="cli/README.md">CLI &amp; Termux</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/radiantfalcon/OpenTunes-desktop">Windows Desktop</a>
  &nbsp;·&nbsp;
  <a href="https://github.com/radiantfalcon/OpenTunes/issues">Issues</a>
</p>

<h2 align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/devices-dark.svg"><img src="docs/icons/devices-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Available on</h2>

<table align="center">
  <tr>
    <td align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/platform-android-dark.svg"><img src="docs/icons/platform-android-light.svg" width="48" height="48" alt=""></picture><br><b>Android</b></td>
    <td align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/platform-termux-dark.svg"><img src="docs/icons/platform-termux-light.svg" width="48" height="48" alt=""></picture><br><b>Termux</b></td>
    <td align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/platform-linux-dark.svg"><img src="docs/icons/platform-linux-light.svg" width="48" height="48" alt=""></picture><br><b>Linux CLI</b></td>
    <td align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/platform-macos-dark.svg"><img src="docs/icons/platform-macos-light.svg" width="48" height="48" alt=""></picture><br><b>macOS CLI</b></td>
    <td align="center"><a href="https://github.com/radiantfalcon/OpenTunes-desktop"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/platform-windows-dark.svg"><img src="docs/icons/platform-windows-light.svg" width="48" height="48" alt=""></picture></a><br><a href="https://github.com/radiantfalcon/OpenTunes-desktop"><b>Windows App</b></a></td>
  </tr>
</table>

<h2 align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/screenshots-dark.svg"><img src="docs/icons/screenshots-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Screenshots</h2>

### Android

<p align="center">
  <img src="docs/cards/01-search.webp" alt="Search and stream" width="32%">
  <img src="docs/cards/02-player.webp" alt="Color from every cover" width="32%">
  <img src="docs/cards/03-lyrics.webp" alt="Synced word by word" width="32%">
<br>
  <img src="docs/cards/04-library.webp" alt="Offline library" width="32%">
  <img src="docs/cards/05-playlist.webp" alt="Full playlists saved" width="32%">
  <img src="docs/cards/06-formats.webp" alt="Your format, your bitrate" width="32%">
</p>

### Terminal (CLI)

<p align="center">
  <img src="docs/cards/cli-01-stream.webp" alt="Stream in your terminal: live playback with album art, synced lyrics, and visualizer" width="94%">
</p>
<p align="center">
  <img src="docs/cards/cli-02-search.webp" alt="Search and play fast: live search results with instant streaming and cover art" width="94%">
</p>
<p align="center">
  <img src="docs/cards/cli-03-formats.webp" alt="Your format, your setup: format, bitrate, download workers, lyrics, and animated scenes" width="94%">
</p>

## Repository layout

OpenTunes keeps two independent applications in one repository. The [Android app](android/) uses Kotlin and Compose. The [terminal app](cli/README.md) uses Rust and Ratatui. The [legacy Python terminal client](cli/legacy/README.md) remains available for older setups and Termux. Each client owns its playback or download code. A change in one directory does not update the others. See [SPEC.md](SPEC.md) for matching, metadata and output differences.

## <picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/star-dark.svg"><img src="docs/icons/star-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Android features

| Feature | What it does |
|---|---|
| **Search & link import** | Search tracks live or paste a Spotify or YouTube track, album, or playlist link to preview and stream immediately |
| **Concurrent background downloads** | Queue full playlists with 1 to 5 parallel workers, pause or resume anytime, and keep downloading with the screen off |
| **Five audio formats** | Convert and save tracks as `MP3` (128k to 320k), `FLAC`, `OPUS`, `WAV`, or `M4A` with embedded cover art and metadata tags |
| **Word-by-word synced lyrics** | Pulls time-synced lyrics from LRCLIB, interpolates word timing on Enhanced LRC files, and saves `.lrc` sidecar files for offline playback |
| **Dynamic album-art player** | Full-screen player samples cover colors for its ambient backdrop, with swipe-to-skip artwork, double-tap +/-10s seek, and `Up Next` queue controls |
| **Offline library & playlists** | Scans your device music folder via MediaStore, groups folder playlists, lets you create and drag-reorder custom playlists, and tracks `Most repeated` plays |
| **Material You & Liquid Glass** | Pure AMOLED black canvas with dynamic wallpaper accents, translucent floating mini-player and nav capsules, and 120Hz display refresh tuning |

<p align="center">
  <img src="docs/wave-loop.webp" alt="" width="100%">
</p>

## <picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/download-dark.svg"><img src="docs/icons/download-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Download & install

| Platform | Get it |
|---|---|
| **Android App** | Download `OpenTunes-v*.apk` from the [latest release](https://github.com/radiantfalcon/OpenTunes/releases/latest) (Android 8.0+). Verified `.sha256` checksums are attached to every release. |
| **Terminal (Linux, macOS, Windows)** | [Rust CLI and full-screen player](cli/README.md) with search, live streaming, downloaded playlists, cover art, an audio visualizer, Up Next queue, and mouse support. |
| **Termux and legacy CLI** | [Python setup and flags](cli/legacy/README.md) |
| **Windows Desktop App** | Native Rust desktop app with an installer at [radiantfalcon/OpenTunes-desktop](https://github.com/radiantfalcon/OpenTunes-desktop). |

### Terminal quick install

**Linux and macOS:**

```sh
curl -fsSL https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.sh | sh
```

**Windows (PowerShell):**

```powershell
irm https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/install.ps1 | iex
```

Both installers pull the matching archive from the `cli-latest` release and verify it against `SHA256SUMS.txt`. The Linux x86-64 archive bundles audio-only FFmpeg 7.1.5, yt-dlp 2026.12.12, and the ALSA PulseAudio plugin in under 100 MB (Python 3.10+, curl, CA certificates, ALSA, OpenSSL 3, libopus, and libmp3lame are expected on the host). On macOS and Windows, the installers add `ffmpeg` and `yt-dlp` via Homebrew or winget when those package managers are available. If no prebuilt archive exists for your architecture, they fall back to `cargo install` when Rust is present.

Verify your setup and open the player:

```sh
opentunes --check
opentunes
```

For manual builds or packaging the Linux runtime archive yourself, read [cli/README.md](cli/README.md).

### Terminal controls

| Keys | Mouse or action |
|---|---|
| `1` to `4`, `Tab`, `Shift+Tab` | Click Home, Search, Library, or Settings |
| `↑` `↓`, `j` `k`, `Home`, `End` | Move through the list, or scroll with the mouse wheel |
| `Enter` | Play the selected track (building a queue from the visible list), open a playlist, or cycle a setting |
| `/` or `2` | Jump to search to type a song/artist or paste a link (`↓` focuses results; `Enter` plays the highlighted row or the first result once it arrives) |
| `Esc`, `Ctrl+U` | Return to search history, step back from a playlist, or clear the text field while editing |
| `Space` | Pause or resume playback (or retry after a playback error) |
| `p`, `n` | Previous or next track in the queue |
| `←` `→`, `<` `>` | Seek 10 seconds back or forward, or click anywhere on the progress bar |
| `–`, `+` (`=`) | Turn volume down or up in 5% steps |
| `d`, `Shift+D` | Queue the selected track, or all remote tracks (and tagged mismatches) in the visible list |
| `z`, `x` | Hold or resume waiting downloads (once idle, `z` retries incomplete tracks); `x` clears waiting and incomplete tracks |
| `[`, `]` | Switch between downloaded playlists on Home (`Esc` returns to recently played) |
| `r` | Refresh Home, Library, or the current search results |
| `?`, `q`, `Ctrl+C` | Toggle the help overlay, or quit (saving held and incomplete downloads when no transfer is active) |

You can also click the bottom transport buttons, the Home playlist cards, the `Search` submit and quick-action buttons, recent query chips, and tracks inside **Up Next**.

### Terminal flags

```sh
opentunes                                                 # Start the full-screen player
opentunes --tui "artist song"                             # Open the player with a search query (alias: -i)
opentunes --list                                          # Print the local library
opentunes --list "artist song"                            # Print matching tracks without downloading
opentunes --search "artist song" -f mp3 -q 192k --lrc     # Download first match as 192k MP3 with .lrc lyrics
opentunes "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa" -f flac
opentunes --batch links.txt -c 3 -o ./music               # Download a list (1 to 5 workers) into ./music
opentunes ./recording.wav --no-lyrics -f opus             # Convert a local file without lyrics lookup
opentunes --check                                         # Check curl, ffmpeg, and yt-dlp (alias: --diagnostics)
```

Other flags: `-f`/`--format` (`mp3`, `flac`, `wav`, `opus`, `m4a`), `-q`/`--quality`/`--bitrate` (MP3 only: `128k` to `320k`), `-o`/`--output`, `-c`/`--concurrency` (`1` to `5`), `--lrc`, `--no-lyrics`, `--overwrite`, `--exact-uploads` (skip fallback matching and require the original YouTube ID), `--cookies-from-browser <BROWSER>`, `--help`, and `--version`.

## <picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/code-dark.svg"><img src="docs/icons/code-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Build it yourself

```bash
cd android
./gradlew verifyAndroidIdentityLock testDebugUnitTest assembleDebug
```

Requires JDK 17+ and Android SDK platform 34. Release APKs preserve the locked `com.opentunes.app` identifier and certificate fingerprint documented in [IDENTITY_LOCK.md](IDENTITY_LOCK.md).

<p align="center">
  <img src="docs/wave-loop.webp" alt="" width="100%">
</p>

## <picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/handshake-dark.svg"><img src="docs/icons/handshake-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Contributing

- **Report a bug**: Open an [issue](https://github.com/radiantfalcon/OpenTunes/issues) with your Android version or OS, app version, and steps to reproduce.
- **Write code**: Fork the repo, create a branch, run `cd android && ./gradlew verifyAndroidIdentityLock testDebugUnitTest` for Android or `cargo test --locked --manifest-path cli/Cargo.toml` for Rust, and open a pull request.

## <picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/gavel-dark.svg"><img src="docs/icons/gavel-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> Disclaimer & Legal Notice

OpenTunes is an independent open-source project. It is not affiliated with or endorsed by Spotify AB, Google LLC, or YouTube.

- **No hosted catalog**: OpenTunes does not host or distribute copyrighted music. Audio streams and metadata are fetched directly from public third-party sources or read from local files on your device.
- **Your usage, your responsibility**: Using third-party links and downloading audio through OpenTunes must comply with the relevant service terms and the copyright laws in your region.
- **Third-party availability**: Features that rely on external extractors or lyric services can break when upstream services change.
- **Copyleft terms**: OpenTunes is GPLv3 software. Anyone may study, modify, and share it, provided distributed copies keep the same license and include source code.

## <picture><source media="(prefers-color-scheme: dark)" srcset="docs/icons/license-dark.svg"><img src="docs/icons/license-light.svg" width="38" height="38" align="absmiddle" alt=""></picture> License

OpenTunes is licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE) for full terms.

<p align="center">
  <img src="docs/wave-loop.webp" alt="" width="100%">
</p>

</details>
