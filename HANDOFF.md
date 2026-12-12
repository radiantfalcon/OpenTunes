# OpenTunes — Engineering Handoff & Continuity Guide

## 1. Repository Map (Two Companion Repositories)
- **`https://github.com/radiantfalcon/OpenTunes`** (this repo):
  - `android/`: Native Kotlin + Jetpack Compose + Media3 Android app (Current version: **`v1.0.2`**, `versionCode 3`, `com.opentunes.app`).
  - `opentunes/`: Legacy Python TUI/CLI application (kept intact & independent).
- **`https://github.com/radiantfalcon/OpenTunes-desktop`**:
  - Pure-Rust + Slint CPU software-rendered Windows desktop app (Current version: **`v1.0.0`**, `com.opentunes.desktop`) and modern dark `OpenTunes-Setup.exe` installer.

## 2. Android Architecture & Data Persistence (`android/`)
- **Entry & Services:**
  - `MainActivity.kt`, `OpenTunesApplication.kt`
  - `service/MusicPlaybackService.kt`, `MusicPlayerManager.kt`, `OkHttpStreamDataSource.kt`
  - `service/DownloadForegroundService.kt`
- **Streams, Downloads & Metadata:**
  - `core/youtube/InnerTubeStreamResolver.kt`, `YouTubeMusicExtractor.kt`, `StreamUrlCache.kt`
  - `core/download/DownloadManager.kt`, `core/transcoder/AudioTranscoder.kt`, `core/lyrics/{LyricsFetcher.kt, LrcParser.kt}`
- **User Data & Non-Destructive Stores (`SharedPreferences`, `MODE_PRIVATE`):**
  - `core/config/AppConfig.kt` (`opentunes_preferences`): download format, bitrate, output dir, LRC/cover flags, appearance migration defaults.
  - `core/library/UserPlaylistStore.kt` (`opentunes_user_playlists_v1`): custom playlists & tracks.
  - `core/library/PlaylistOrderStore.kt` (`opentunes_playlist_orders`): drag-reorder sequences & track exclusions.
  - `core/library/RecentlyPlayedManager.kt` (`opentunes_recent_played`): Speed Dial & repeat play stats.
  - `core/library/ScopedMediaStoreHelper.kt`: cross-install safe MediaStore track & playlist deletion.

## 3. Resuming Development on a Clean Clone
```bash
git clone https://github.com/radiantfalcon/OpenTunes.git
cd OpenTunes/android

# Point SDK to your local Android SDK (gitignored):
echo "sdk.dir=/path/to/android/sdk" > local.properties

# Run identity-lock verification + all unit tests (no keystore required):
./gradlew verifyAndroidIdentityLock testDebugUnitTest

# To build a locally signed release APK:
cp keystore.properties.example keystore.properties
# Fill in storeFile / storePassword / keyAlias / keyPassword pointing to your vaulted opentunes-release.jks
./gradlew assembleRelease
```

## 4. Shipping a New Android Release via GitHub Actions
1. Bump `versionCode` (+1 integer) and `versionName` in `android/app/build.gradle`.
2. Run `./gradlew verifyAndroidIdentityLock testDebugUnitTest` locally.
3. Commit and push to `main`.
4. Tag and push:
   ```bash
   git tag android-v1.0.3
   git push origin main android-v1.0.3
   ```
5. GitHub Actions `.github/workflows/android-release.yml` signs the APK with GitHub Secrets, asserts certificate SHA-256 == `d3eb79f55d00fce7ce1c561617fc6d7765b72678d4c81320fc5ab3515b490787`, and publishes `OpenTunes-v1.0.3.apk`.
