# Instant Live Streaming & Playlist Ops Implementation Plan

**Goal:** Achieve sub-500ms warm / <1s cold live-stream audio start, support `Download` & `Delete` on non-downloaded tracks inside playlists, implement full `Delete playlist` (including downloaded audio + `.lrc` cleanup), and remove the Settings `Appearance` section with both options permanently enabled by default.

**Baseline Latency Measurements (`CPH2707` Android device, `StreamLatencyTracer` before optimization):**
- **Click 1 (`Blinding Lights`, cold):** `T0` +0ms -> `T1_ENGINE_DISPATCH` +691ms -> `ANDROID_VR` 471ms (0 streams) -> `ANDROID_MUSIC` 415ms (0 streams) -> `IOS` 456ms (0 streams) -> NewPipe watch-page scrape >4000ms (preempted at 4.5s before `T2`/`T4` completed).
- **Click 2 (`Blinding Lights (Afro Soul)`, warm UI / uncached):** `T0` +0ms -> `T1_ENGINE_DISPATCH` +291ms -> `ANDROID_VR` 190ms (0 streams) -> `ANDROID_MUSIC` 303ms (0 streams) -> `IOS` 307ms (0 streams) -> `NewPipe` 2843ms -> **`T2_URL_RESOLVED` +3955ms**.
- **Root Causes Identified:**
  1. All 3 stale InnerTube client profiles (`ANDROID_VR 1.60.19`, `ANDROID_MUSIC 7.29.52`, `IOS 19.29.1`) failed sequentially (~800–1342ms wasted before NewPipe), missing `TVHTML5` + updated `ANDROID_MUSIC`/`ANDROID_VR`/`IOS` + `X-Goog-Visitor-Id` + `YoutubeJavaScriptPlayerManager` n-parameter deobfuscation + sticky last-working client.
  2. `MusicPlayerManager.toMediaItem` ran 20 linear library scans (`O(N*M)`) synchronously on `Dispatchers.Main.immediate` causing `T1 = 291–691ms`.
  3. `NewPipe` watch-page fallback did not short-circuit `/youtubei/v1/next` (adding seconds per scrape) and lacked a serialization `Mutex` (`2` concurrent extracts contended process-wide JS state).
  4. `MusicPlaybackService` used `DefaultHttpDataSource` (`HttpURLConnection`, hardcoded VR UA) instead of a shared `OkHttp` pool bound to the minting client's headers (`c`/`cver` UA match).
  5. Missing startup TLS warm-up and missing top-2 search result speculative pre-resolution.

## Non-Overlapping Subagent File Ownership

- **Subagent 1 (Deliverable 1 — Instant Live Streaming):**
  - Own/Create: `core/youtube/SharedYoutubeHttp.kt`, `service/OkHttpStreamDataSource.kt`, `core/youtube/InnerTubeStreamResolver.kt`, `core/youtube/StreamUrlCache.kt`, `core/youtube/YouTubeMusicExtractor.kt`, `service/MusicPlaybackService.kt`, `service/MusicPlayerManager.kt`, `OpenTunesApplication.kt`
  - Read-only / Coordinator hook in Phase 3: `DownloadScreen.kt` (top search pre-resolve trigger)
  - Tests: `core/youtube/StreamUrlCacheTest.kt`, `core/youtube/InnerTubeStreamResolverTest.kt`, `core/youtube/InnerTubeClientPolicyTest.kt`
- **Subagent 2 (Deliverable 2 — Playlist Song `⋮` Menu for Non-Downloaded Tracks):**
  - Own/Create: `core/library/PlaylistTrackMenuLogic.kt`, `ui/components/TrackActionSheet.kt`
  - Shared coordinate carefully: Add `removeOrDeleteNonDownloadedPlaylistTrack` cleanly via Coordinator or `PlaylistTrackMenuHelper.kt` if touching `LibraryRepository.kt` to prevent collision with Subagent 3! (Rule: Subagent 2 writes `PlaylistTrackMenuLogic.kt` + `TrackActionSheet.kt` + `DownloadManager` `enqueue` helper if needed cleanly; Coordinator wires `LibraryRepository` + `LibraryScreen` call-site hooks in Phase 3, OR Subagent 2 adds dedicated `PlaylistTrackActions.kt`!) -> **Cleaner:** Subagent 2 creates `core/library/PlaylistTrackMenuLogic.kt` + `core/library/PlaylistTrackOps.kt` + updates `ui/components/TrackActionSheet.kt` + `PlaylistTrackMenuLogicTest.kt`. ZERO conflict with Subagent 3!
- **Subagent 3 (Deliverable 3 — Delete Playlist + Files):**
  - Own/Create: `core/library/PlaylistDeletionLogic.kt`, `core/library/UserPlaylistStore.kt`, `core/library/PlaylistOrderStore.kt`, `core/library/RecentlyPlayedManager.kt`, `core/download/DownloadManager.kt` (`cancelPlaylistTasks`), `core/library/LibraryRepository.kt` (`deletePlaylist`), `ui/library/LibraryScreen.kt` (`Delete playlist` entry points + confirmation modal)
  - Tests: `core/library/PlaylistDeletionLogicTest.kt`
- **Subagent 4 (Deliverable 4 — Remove `Appearance` Settings + Hard-Enable Defaults):**
  - Exact two Appearance settings found in `SettingsScreen.kt:259-285`:
    1. `dynamicColors` (`"dynamic_colors"`, Material You dynamic colors)
    2. `amoledBlack` (`"amoled_black"`, AMOLED pure black)
  - Own: `ui/settings/SettingsScreen.kt`, `core/config/AppConfig.kt`, `core/models/Models.kt`, `ui/theme/Theme.kt`, `ui/theme/AmbientBackdrop.kt`, `ui/theme/Glassmorphism.kt`, `ui/MainScreen.kt`, `ui/player/FullScreenPlayer.kt`
  - Tests: `core/config/AppConfigAppearanceMigrationTest.kt`

## Verification Plan
- Each Subagent follows TDD (`RED -> GREEN -> REFACTOR`) and compiles/tests its target suite (`./gradlew testDebugUnitTest --tests ...`).
- Coordinator runs Phase 3 integration (`DownloadScreen` top search pre-resolve hook, `LibraryScreen` `allowDelete` / menu wiring, cross-subagent edge cases), runs full `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease --console=plain`, performs live phone verification (`T0`–`T4` before/after comparison, playlist `⋮` menu download+delete on non-downloaded song, playlist delete w/ files & `.lrc`, Settings UI check), and dispatches `superpowers:requesting-code-review` + five-axis `code-review-and-quality`.
