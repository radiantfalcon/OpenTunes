# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

- Primary users: Mobile music listeners using Android (API 26+) who download tracks, albums, and playlists from Spotify, YouTube, and YouTube Music for offline, ad-free playback. [Inferred from repo & brief]
- Usage scene: One-handed portrait operation during commutes, workouts, and late-night listening on OLED devices, plus batch playlist downloading in the background. [Inferred from repo & brief]

## Product Purpose

OpenTunes pairs a multi-provider audio downloader (NewPipeExtractor + Spotify embed/Pathfinder metadata + FFmpegKit transcoding + LRCLIB synced lyrics) with an offline Media3 ExoPlayer listening experience, eliminating account lock-in and cloud streaming dependency.

## Positioning

Unlike streaming-only clients or bare file downloaders, OpenTunes preserves a crisp, developer-crafted pixel identity while unifying batch music extraction, embedded artwork/lyrics tagging, and fluid offline queue playback in one native Android app.

## Operating Context

- Android Jetpack Compose (`compileSdk 34`, `minSdk 26`, Material 3) with Media3 `MediaSessionService` (`MusicPlaybackService`) and foreground download worker (`DownloadForegroundService`).
- Local music directory storage (`AppConfig.options.outputDir`, default `/storage/emulated/0/Music/OpenTunes`) organized into playlist subdirectories and root tracks, backed by `LibraryRepository`, `RecentlyPlayedManager`, and `RecommendationManager`.
- Repo also ships a Python CLI/TUI (`opentunes/`) outside the Android UI overhaul scope.

## Capabilities and Constraints

- Preserve existing screens, routes (`Download`, `Library`, `Settings`, `FullScreenPlayer`), and all extraction, matching, transcoding, lyrics, and foreground playback business logic.
- New stateful capabilities: live playback queue manipulation (`Play next`, `Add to queue`, Up Next reorder), playlist item removal and safe file deletion with confirmation, per-playlist drag-to-reorder persistence across app restarts, and unified batch download progress aggregation.
- Honor Android accessibility (`>= 48dp` touch targets, TalkBack roles/labels, keyboard/accessibility reorder actions), dynamic system font scaling (`sp`), and system `ANIMATOR_DURATION_SCALE == 0` reduced-motion preferences.
- Zero fabricated stats, zero YouTube Music branding or red iconography, zero external dependency bloat.

## Brand Commitments

- Name: OpenTunes (retaining the signature pixel-block wordmark `ic_cli_logo` / `PixelLogo`).
- Accent & Surface: Cool Electric Sky (`#8AB4F8`) primary accent paired with dynamic cover-art ambient gradients and OLED-friendly AMOLED dark mode support (`Settings -> AMOLED Pure Black` & `Material You Dynamic Colors`).

## Evidence on Hand

- Live audio file repository (`LibraryRepository.tracks`), play history (`RecentlyPlayedManager.recentTracks`), randomized session picks (`RecommendationManager.getRecommendedTracks`), download queue (`DownloadManager.tasks`), and active playback streams (`MusicPlayerManager`).

## Product Principles

1. **Thumb-first ergonomics:** Floating bottom navigation and mini-player capsules keep core controls effortlessly reachable without obscuring scrollable track content.
2. **Continuous listening flow:** Tracks inside playlists and search results belong in one uninterrupted list surface rather than stacked boxed cards.
3. **Calm precision under load:** Batch downloads distill into four honest, jitter-free live metrics (`tabular-nums`) rather than scrolling walls of task cards.
4. **Reversible and safe state:** Destructive deletions confirm before touching disk; playlist reorder edits can be saved or cancelled cleanly and persist immediately to local storage.

## Accessibility & Inclusion

- Minimum 4.5:1 text contrast (and 3:1 non-text control contrast) across all Liquid Glass layers and dynamic cover-art gradients.
- All drag-and-drop and swipe interactions retain accessible tap/TalkBack alternatives.
