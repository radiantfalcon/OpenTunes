# Legacy Python CLI and Termux guide

The [Rust terminal player](../README.md) is the default CLI. The instructions below apply only to the Python version.

OpenTunes includes a cross-platform Python CLI and full-screen terminal UI (Textual) in `opentunes/` for Linux, macOS, Windows, and Android Termux.

## 1-Line Installer (Linux, macOS, Termux)

```bash
curl -fsSL https://raw.githubusercontent.com/radiantfalcon/OpenTunes/main/cli/legacy/install.sh | bash
```

If `curl` is missing, install it first (`sudo apt install curl` on Debian/Ubuntu or `pkg install curl` on Termux). Once installed, start OpenTunes from any terminal:

```bash
opentunes
```

## Manual Setup

### Linux and macOS

```bash
git clone https://github.com/radiantfalcon/OpenTunes.git
cd OpenTunes/cli/legacy
./setup.sh
./run.sh
```

### Android (Termux)

```bash
pkg update && pkg install -y python ffmpeg git
git clone https://github.com/radiantfalcon/OpenTunes.git
cd OpenTunes/cli/legacy
./setup.sh
termux-setup-storage
./run.sh --mobile
```

### Windows

```cmd
git clone https://github.com/radiantfalcon/OpenTunes.git
cd OpenTunes/cli/legacy
setup.bat
opentunes.bat
```

## Interactive Mode

Run without arguments to open the interactive terminal dashboard:

```bash
./run.sh
```

Inside the dashboard:
- `1`: Download tab
- `2`: Live Search & Discover tab (searches as you type)
- `3`: Settings tab (formats, bitrates, lyrics, output path)
- `Ctrl + C`: Quit

## Command-Line Examples

Download a Spotify playlist:
```bash
./run.sh "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"
```

Download a Spotify album in lossless FLAC:
```bash
./run.sh "https://open.spotify.com/album/4m2880jivSbbyEGAKfITCa" -f flac
```

Download a YouTube or YouTube Music playlist in Opus:
```bash
./run.sh "https://music.youtube.com/playlist?list=PL..." -f opus -q 160k
```

Search and download a song by name:
```bash
./run.sh --search "Queen Bohemian Rhapsody"
```

Download to a custom folder:
```bash
./run.sh "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT" -o ~/Music/Rock
```

Batch download from a text file (one link or query per line):
```bash
./run.sh --batch urls.txt
```

Export synced lyrics alongside the audio file:
```bash
./run.sh "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT" --lrc
```

Run in simple mobile mode for narrow terminals and Termux:
```bash
./run.sh --mobile
```

Check Python dependencies and FFmpeg availability:
```bash
./run.sh --check
```

## CLI Flags

| Flag | Short | Description | Default |
|---|---|---|---|
| `url_or_query` | | Spotify/YouTube URL or song name | Launches interactive app |
| `--format` | `-f` | Audio format: `mp3`, `flac`, `opus`, `wav`, `m4a` | `mp3` |
| `--quality` | `-q` | Audio bitrate: `320k`, `256k`, `192k`, `128k`, `best` | `320k` |
| `--output` | `-o` | Destination folder for downloads | `~/Music` |
| `--concurrency` | `-c` | Concurrent download workers (`1` to `5`) | `3` |
| `--lrc` | | Export synced `.lrc` lyrics file next to audio | `false` |
| `--no-lyrics` | | Skip fetching and embedding lyrics | `false` |
| `--batch` | | Path to text file with links or queries | `none` |
| `--search` | | Search query to download best match | `none` |
| `--mobile` | | Simple prompt menu for Termux | Auto-detected |
| `--overwrite` | | Force overwrite existing files | `false` |
| `--interactive` | `-i` | Force full-screen TUI | `false` |
| `--check` | | Check system dependencies and FFmpeg | |
| `--version` | `-v` | Print version | |

## Audio Formats

- **MP3**: Constant bitrate (`320k`, `256k`, `192k`, `128k`) with ID3v2.3 tags and embedded artwork.
- **FLAC**: Lossless audio with Vorbis metadata and embedded artwork.
- **OPUS**: Variable bitrate audio (`160k`, `128k`, `96k`) with Vorbis comments.
- **WAV**: Uncompressed 16-bit PCM audio.
- **M4A**: AAC encoding (`256k`, `320k`) with MP4 metadata.

## Configuration

Settings persist across runs at:
- **Linux / Android Termux**: `~/.config/opentunes/config.json`
- **Windows**: `%USERPROFILE%\.config\opentunes\config.json`

```json
{
  "format": "mp3",
  "bitrate": "320k",
  "output_dir": "~/Music",
  "fetch_lyrics": true,
  "save_lrc": false,
  "embed_cover": true,
  "overwrite": false,
  "max_retries": 3,
  "rate_limit_delay": 1.2
}
```

## Requirements

- **Python**: 3.8 or newer
- **FFmpeg**: Needed for audio conversion and metadata embedding
  - Ubuntu / Debian: `sudo apt install ffmpeg`
  - Arch Linux: `sudo pacman -S ffmpeg`
  - macOS: `brew install ffmpeg`
  - Android (Termux): `pkg install ffmpeg`
  - Windows: `winget install Gyan.FFmpeg`
