# OpenTunes client behavior

Use this checklist when changing import, matching or tagging. Android, the Rust terminal client and the legacy Python client have separate implementations. The [Windows desktop client](https://github.com/radiantfalcon/OpenTunes-desktop) is maintained separately.

## Data and options

A track needs a title, artist, album when known, duration in seconds when available, and a reference to artwork and audio. A direct YouTube link identifies audio. A Spotify link supplies catalog metadata to match. In Rust, `cli/src/catalog.rs` models these as `Song`, with an optional local path or a video link for full-track playback. Android and Python also carry structured artist lists, source IDs and sequencing metadata.

Download options cover the output directory, MP3/FLAC/Opus/WAV/M4A, bitrate for MP3 in the terminal client, lyric lookup, LRC output, overwrite and worker count. The terminal defaults are MP3 at 320 kbps, two workers, lyrics and LRC enabled, and no overwrite. Converting a lossy source to FLAC or WAV cannot restore missing audio information.

## Matching

The terminal tries the requested video ID first. Unless --exact-uploads is enabled, an unavailable upload can fall back to a public recording matching the normalized artist and title within two seconds of the requested duration. Source tags record both IDs. The terminal checks saved source tags on requeue and preserves the previous file before publishing a successful repair. The legacy Python and Android apps have separate matching policies.

## Files

- Rust writes `Artist - Title.ext` in the configured folder. It replaces control and reserved path characters, caps the stem at 225 UTF-8 bytes, tags a temporary file, then publishes it. Existing names are skipped by default. Tracks with identical artist and title share a destination.
- Android writes `Title - Artist.ext` with an optional padded sequence prefix and playlist folder. Python supports configurable naming and sequencing.
- Rust uses Lofty to write title, artist, album, available front cover and plain lyrics where supported. Synced lyrics use a separate .lrc file. Artwork and lyric lookup are best effort. Android uses its own transcoder and Python uses Mutagen. Check tag readback per container before assuming parity.
