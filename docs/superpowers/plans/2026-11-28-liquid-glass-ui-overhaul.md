# OpenTunes Liquid Glass UI/UX Overhaul Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Overhaul OpenTunes Android UI/UX into a cohesive Liquid Glass design system with dynamic cover-art ambient gradients, interruptible spring physics, pill bottom navigator & mini-player, 4-metric compact downloader, unified song lists with functional `⋮` action sheets, bespoke Speed Dial grid, and persistent playlist drag-to-reorder.

**Architecture:** Extract pure JVM-testable domain/state units (`PlaybackQueueState`, `DownloadProgressAggregator`, `PlaylistOrderStore` logic, `AmbientPaletteMath`) verified via TDD before wiring Jetpack Compose UI tracks. Preserve all existing navigation routes (`Download`, `Library`, `Settings`, `FullScreenPlayer`) and underlying audio/download services (`MusicPlaybackService`, `DownloadForegroundService`, `DownloadManager`, `SpotifyExtractor`, `YouTubeMusicExtractor`, `AudioMatcher`, `AudioTranscoder`).

**Tech Stack:** Kotlin 1.9.24, Android SDK 34 (`minSdk 26`), Jetpack Compose BOM `2024.06.00`, Material 3, Media3 ExoPlayer `1.3.1`, Coil `2.6.0`, JUnit 4 + Kotlin Coroutines Test (`src/test/java`).

**Spec:** `PRODUCT.md`, `DESIGN.md`

## Global Constraints

- Preserve existing window structure, routes (`AppTab.DOWNLOAD`, `AppTab.LIBRARY`, `AppTab.SETTINGS`, `FullScreenPlayer`), and download/playback business logic.
- Zero YouTube Music logos, zero red branding, zero flat 1:1 Speed Dial clones.
- WCAG AA+ text contrast (`>= 4.5:1` normal, `>= 3.0:1` large/non-text) over all glass and dynamic gradients (`L <= 0.26` backdrop clamp).
- Touch targets `>= 48dp` with `>= 8dp` gaps; `fontFeatureSettings = "tnum"` on numeric telemetry.
- All animations must be spring-damped, interruptible on rapid clicks, and honor `ANIMATOR_DURATION_SCALE == 0f`.
- Touch only files required for this overhaul; zero drive-by refactors of extractors/transcoders.

## Review Focus

1. **Rapid clicks & mid-flight interruption:** Clicking tabs, play/pause, mini-player expand/collapse, or opening/closing `⋮` sheets repeatedly never freezes animations or leaves mismatched UI/playback state.
2. **Deleting or removing the currently playing track:** Removing a track from a playlist or deleting it from disk updates `LibraryRepository`, `RecentlyPlayedManager`, and `MusicPlayerManager` queue cleanly without crashing ExoPlayer or leaving stale references.
3. **Large playlists & reordering:** Drag-and-drop reordering works across 100+ songs with viewport edge auto-scroll, survives `LibraryRepository.rescan()` and process restarts, and supports TalkBack move actions.
4. **Concurrent multi-song downloads & overflow:** Long track titles during 3 concurrent downloads truncate gracefully without expanding the compact window width, while `tabular-nums` prevents speed/count horizontal jitter.
5. **Empty, single-track, and idle states:** Fresh installs with 0 downloaded tracks render clean actionable empty states on Speed Dial and Library, and idle ambient gradients use the curated slate-cobalt/teal palette.

---

### Task 1: Test Harness + Core Domain Logic (TDD)

**Files:**
- Modify: `android/app/build.gradle` (add `junit`, `kotlinx-coroutines-test`, `json` for `testImplementation` + `testOptions.unitTests.isReturnDefaultValues = true`)
- Create: `android/app/src/main/java/com/opentunes/app/core/download/DownloadProgressAggregator.kt`
- Create: `android/app/src/main/java/com/opentunes/app/core/library/PlaylistOrderLogic.kt`
- Create: `android/app/src/main/java/com/opentunes/app/core/library/PlaylistOrderStore.kt`
- Create: `android/app/src/main/java/com/opentunes/app/service/PlaybackQueueReducer.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/theme/AmbientColorMath.kt`
- Create: `android/app/src/test/java/com/opentunes/app/core/download/DownloadProgressAggregatorTest.kt`
- Create: `android/app/src/test/java/com/opentunes/app/core/library/PlaylistOrderLogicTest.kt`
- Create: `android/app/src/test/java/com/opentunes/app/service/PlaybackQueueReducerTest.kt`
- Create: `android/app/src/test/java/com/opentunes/app/ui/theme/AmbientColorMathTest.kt`

**Interfaces:**
- Produces:
  - `DownloadBatchSummary(completedCount: Int, totalCount: Int, overallProgress: Float, activeTrackTitle: String, formattedSpeed: String, isActive: Boolean, isVisible: Boolean)`
  - `DownloadProgressAggregator.summarize(tasks: List<DownloadTaskSnapshot>): DownloadBatchSummary`
  - `PlaybackQueueReducer.playNext(state: QueueState, track: TrackMetadata): Pair<QueueState, Int>`
  - `PlaybackQueueReducer.addToQueue(state: QueueState, track: TrackMetadata): Pair<QueueState, Int>`
  - `PlaybackQueueReducer.moveItem(state: QueueState, fromIndex: Int, toIndex: Int): QueueState`
  - `PlaybackQueueReducer.removeTrack(state: QueueState, sourceUrlOrId: String): QueueState`
  - `PlaylistOrderLogic.applyOrderAndExclusions(tracks: List<TrackMetadata>, savedOrder: List<String>, excludedKeys: Set<String>): List<TrackMetadata>`
  - `PlaylistOrderStore.applyOrder(playlistKey: String, tracks: List<TrackMetadata>): List<TrackMetadata>`
  - `PlaylistOrderStore.saveOrder(playlistKey: String, tracks: List<TrackMetadata>)`
  - `PlaylistOrderStore.excludeFromPlaylist(playlistKey: String, track: TrackMetadata)`
  - `AmbientColorMath.clampForDarkBackdrop(argb: Int): Int`

- [ ] **Step 1: Write failing unit tests for all 4 pure domain modules.**
- [ ] **Step 2: Run `./gradlew testDebugUnitTest` and verify failures before implementation.**
- [ ] **Step 3: Implement minimal pure domain modules and `PlaylistOrderStore` persistence.**
- [ ] **Step 4: Run `./gradlew testDebugUnitTest` and verify all tests pass.**
- [ ] **Step 5: Commit.**

---

### Task 2: Liquid Glass Material System, Motion Tokens, Ambient Backdrop & Wire Services

**Files:**
- Modify: `android/app/src/main/java/com/opentunes/app/ui/theme/Color.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/theme/Glassmorphism.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/theme/Type.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/theme/Theme.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/theme/Motion.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/theme/AmbientBackdrop.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/components/LiquidFeedbackPill.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/components/LivingEqualizer.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/service/MusicPlayerManager.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/core/library/LibraryRepository.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/core/library/RecentlyPlayedManager.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/OpenTunesApplication.kt`

**Interfaces:**
- Produces:
  - `OpenTunesMotion` (`SnappyTap`, `PillMorph`, `SheetSpring`, `DragLift`, `LocalReducedMotion`, `Modifier.bouncyPress`)
  - `LiquidGlassSurface`, `Modifier.liquidGlass(...)`, `AmbientBackdrop(...)`, `rememberAmbientPalette(coverUrl: String?)`
  - `MusicPlayerManager.playNext(context, track)`, `MusicPlayerManager.addToQueue(context, track)`, `MusicPlayerManager.moveQueueItem(from, to)`, `MusicPlayerManager.playQueueIndex(index)`, `MusicPlayerManager.removeTrackFromQueue(track)`
  - `LibraryRepository.deleteTrack(track): Boolean`, `LibraryRepository.removeTrackFromPlaylist(playlistName, track): Boolean`

- [ ] **Step 1: Add `MusicPlayerManager` queue flow synchronization + `LibraryRepository` delete/remove operations.**
- [ ] **Step 2: Build Liquid Glass surface/rim system, spring motion tokens + reduced motion provider, and `AmbientBackdrop`.**
- [ ] **Step 3: Build `LiquidFeedbackPill` and `LivingEqualizer` reusable components.**
- [ ] **Step 4: Compile and run unit tests via `./gradlew testDebugUnitTest compileDebugKotlin`.**
- [ ] **Step 5: Commit.**

---

### Task 3: Chrome Overhaul — Pill Bottom Navigator, Pill Mini-Player & Full-Screen Player Integration

**Files:**
- Modify: `android/app/src/main/java/com/opentunes/app/ui/navigation/BottomNavBar.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/player/MiniPlayerBar.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/player/FullScreenPlayer.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/MainScreen.kt`

**Interfaces:**
- Consumes: `AmbientBackdrop`, `OpenTunesMotion`, `LiquidGlassSurface`, `MusicPlayerManager.queue`, `LiquidFeedbackPill`

- [ ] **Step 1: Redesign `BottomNavBar` as floating Liquid Glass pill capsule with spring-sliding active-tab glass pill.**
- [ ] **Step 2: Redesign `MiniPlayerBar` as floating Liquid Glass capsule above nav pill with circular artwork, single-line title/artist, Play/Pause + Next controls, swipe gestures, and integrated capsule-curve progress stroke.**
- [ ] **Step 3: Upgrade `FullScreenPlayer` with shared dynamic ambient backdrop, spring controls, swipe-to-dismiss, and Up Next queue sheet with live reordering.**
- [ ] **Step 4: Integrate floating overlay chrome + bottom content clearance in `MainScreen.kt`.**
- [ ] **Step 5: Compile and verify via `./gradlew compileDebugKotlin`.**
- [ ] **Step 6: Commit.**

---

### Task 4: Home & Listening Surfaces — Speed Dial, Unified Song List & `⋮` Track Action Sheet

**Files:**
- Create: `android/app/src/main/java/com/opentunes/app/ui/components/UnifiedSongList.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/components/TrackActionSheet.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/download/SpeedDialSection.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/download/DownloadScreen.kt`

- [ ] **Step 1: Build `UnifiedSongRow` & continuous list container helpers (no per-track rectangular cards, hairline dividers, living equalizer bars, `48dp` `⋮` button).**
- [ ] **Step 2: Build `TrackActionSheet` (Liquid Glass spring sheet with Play next, Add to queue, conditional Remove from playlist, and Delete with inline confirmation + feedback pill).**
- [ ] **Step 3: Build `SpeedDialSection` (custom OpenTunes Liquid Glass 3-col squircle pager with subtle glass overlays, active tile glow, animated indicator dots, and empty state).**
- [ ] **Step 4: Wire `SpeedDialSection`, unified search result list, and `TrackActionSheet` into `DownloadScreen.kt`.**
- [ ] **Step 5: Compile and verify via `./gradlew compileDebugKotlin`.**
- [ ] **Step 6: Commit.**

---

### Task 5: Compact 4-Metric Downloading Window & Playlist Edit Drag-to-Reorder

**Files:**
- Create: `android/app/src/main/java/com/opentunes/app/ui/download/CompactDownloadWindow.kt`
- Create: `android/app/src/main/java/com/opentunes/app/ui/library/PlaylistDragReorder.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/download/DownloadScreen.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/library/LibraryScreen.kt`
- Modify: `android/app/src/main/java/com/opentunes/app/ui/settings/SettingsScreen.kt`

- [ ] **Step 1: Build `CompactDownloadWindow` wired strictly to the 4 aggregated live data points (`count`, `progress`, `activeTitle`, `speed` with `tnum`) + smooth spring interpolation.**
- [ ] **Step 2: Replace the old multi-card `DownloadMonitor` list in `DownloadScreen.kt` with `CompactDownloadWindow`.**
- [ ] **Step 3: Refactor `LibraryScreen.kt` Level 2 to use the unified continuous song list + `TrackActionSheet` + Edit/Done/Cancel toggle + spring-lifted drag-to-reorder (`PlaylistDragReorder`) persisted via `PlaylistOrderStore` + TalkBack move actions.**
- [ ] **Step 4: Update `SettingsScreen.kt` pills/cards to share unified Liquid Glass tokens, `48dp` targets, spring presses, and safe floating bottom-nav inset clearance.**
- [ ] **Step 5: Run `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease`.**
- [ ] **Step 6: Commit.**

---

### Task 6: Multi-Skill Critique, Audit, Anti-Slop & Final Verification

- [ ] **Step 1: Run `impeccable` native audit + critique against `PRODUCT.md`, `DESIGN.md`, and `android.md`.**
- [ ] **Step 2: Run `antislop` 40-rule + Liveliness Toolkit + `contrast-check.py` audit.**
- [ ] **Step 3: Run `hallmark` Floor & `ui-ux-pro-max` checklist (contrast, focus/TalkBack, narrow width text reflow, `tnum`, reduced-motion, rapid-click interruption).**
- [ ] **Step 4: Run `code-review-and-quality` five-axis review and `karpathy` surgical diff check (`git diff --stat main...HEAD`).**
- [ ] **Step 5: Fix any findings, re-run full test suite, lint, debug & release builds, and record exact outputs.**
