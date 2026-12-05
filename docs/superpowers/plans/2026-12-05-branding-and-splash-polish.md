# Branding, Single Native Splash & Heading Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:dispatching-parallel-agents` for Phase 1 execution, followed by `superpowers:requesting-code-review` + `addyosmani:code-review-and-quality`.

**Goal:** Replace every OpenTunes app icon and logo reference with `/home/anubhav/Downloads/opentunes.png` + `/home/anubhav/Downloads/opentunes.svg`, eliminate the dual back-to-back splash screen in favor of one seamless native splash screen showing the new logo, and replace the legacy CLI `"opentunes"` heading on `DownloadScreen` with crisp normal-font bold `OpenTunes` typography.

**Architecture:** Android 12+ (API 31+) renders a native system splash screen automatically from `Theme.OpenTunes`. Previously, `Theme.OpenTunes` showed `@mipmap/ic_launcher` (old icon) followed by `MainScreen` mounting Compose `SplashScreen.kt` (rendering `R.drawable.ic_cli_logo`, the blocky pixel `"opentunes"` wordmark). Removing the Compose splash overlay completely and configuring `res/values-v31/themes.xml` (`android:windowSplashScreenBackground`, `android:windowSplashScreenAnimatedIcon`, `android:windowSplashScreenIconBackgroundColor`) + `res/values/themes.xml` (`launch_background`) with the new SVG/PNG waveform logo produces a single flash-free launch transition directly into `MainScreen`.

**Tech Stack:** Kotlin, Jetpack Compose, Android Adaptive Icons (`mipmap-anydpi-v26`), Android 12+ Native Splash attributes (`compileSdk = 34`, `minSdk = 26`).

---

## Global Constraints
- Preserve all existing audio, download, playlist, settings, and Liquid Glass / AMOLED styling outside the 3 deliverables.
- Strictly exclude external UI/design skill packs (`impeccable`, `hallmark`, `anti-slop`, `ui-ux-pro-max`, `taste-skill`).
- Do NOT push to GitHub unless asked; install and verify `app-debug.apk` on `34f61772` (`CPH2707`).

## File Ownership Partition (Zero Overlap)
- **Track 1 (Logo & Platform Icons):**
  - Create `android/app/src/main/res/drawable/ic_opentunes_logo.xml`, `ic_launcher_foreground.xml` (safe-zone scaled SVG waveform), `ic_notification_logo.xml`
  - Update `android/app/src/main/res/drawable/ic_launcher_background.xml` (`#000000`)
  - Update `android/app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml` (`<foreground>` + `<monochrome>`)
  - Regenerate `android/app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png`
  - Delete stale `android/app/src/main/res/drawable/ic_cli_logo.png` and unused `android/app/src/main/java/com/opentunes/app/ui/components/PixelLogo.kt`
- **Track 2 (Single Unified Splash):**
  - Create `android/app/src/main/res/drawable/ic_splash_logo.xml`, `android/app/src/main/res/drawable/launch_background.xml`, `android/app/src/main/res/values-v31/themes.xml`
  - Update `android/app/src/main/res/values/themes.xml`, `android/app/src/main/java/com/opentunes/app/MainActivity.kt`, `android/app/src/main/java/com/opentunes/app/ui/MainScreen.kt`, `android/app/src/main/java/com/opentunes/app/core/library/LibraryRepository.kt` (stale comment)
  - Delete `android/app/src/main/java/com/opentunes/app/ui/splash/SplashScreen.kt`
- **Track 3 (Download Heading):**
  - Update `android/app/src/main/java/com/opentunes/app/ui/download/DownloadScreen.kt` (replace `R.drawable.ic_cli_logo` image with normal sans-serif `OpenTunes` `Text`, `FontWeight(680)`, `-0.02.em` tracking, `32.sp`, `TextPrimary`, `.semantics { heading() }`, cleaning unused imports `Image`, `painterResource`, `R`)
  - Add clean JVM/UI verification or typography unit test if appropriate without overengineering.
