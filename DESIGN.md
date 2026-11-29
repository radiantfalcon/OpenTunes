---
name: OpenTunes Liquid Glass Design System
description: Optical Liquid Glass navigation and mini-player capsules, multi-stop atmospheric gradients, crisp non-glass content surfaces, and GPU-composited motion for native Android Compose.
colors:
  bg-canvas: "#05070B"
  bg-amoled: "#000000"
  ambient-fallback-primary: "#12263E"
  ambient-fallback-secondary: "#0B2A2F"
  surface-elevated: "#161B26"
  surface-card: "#121722"
  glass-surface-base: "#BA0F1624"
  glass-surface-elevated: "#CC151E30"
  glass-rim-highlight: "#70FFFFFF"
  glass-rim-shadow: "#18FFFFFF"
  divider-hairline: "#16FFFFFF"
  accent-primary: "#8AB4F8"
  on-accent: "#071324"
  text-primary: "#F5F7FA"
  text-secondary: "#B5BED0"
  text-muted: "#8E98AB"
  semantic-success: "#4ADE80"
  semantic-danger: "#F87171"
typography:
  display:
    fontFamily: "Roboto"
    fontSize: "2rem"
    fontWeight: 700
    lineHeight: 1.2
    letterSpacing: "-0.02em"
  headline:
    fontFamily: "Roboto"
    fontSize: "1.375rem"
    fontWeight: 700
    lineHeight: 1.25
    letterSpacing: "-0.01em"
  title:
    fontFamily: "Roboto"
    fontSize: "1rem"
    fontWeight: 600
    lineHeight: 1.35
    letterSpacing: "0em"
  body:
    fontFamily: "Roboto"
    fontSize: "0.9375rem"
    fontWeight: 400
    lineHeight: 1.4
    letterSpacing: "0em"
  label:
    fontFamily: "Roboto"
    fontSize: "0.75rem"
    fontWeight: 600
    lineHeight: 1.3
    letterSpacing: "0.02em"
rounded:
  xs: "8px"
  sm: "12px"
  md: "18px"
  lg: "24px"
  pill: "9999px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "16px"
  lg: "24px"
  xl: "32px"
components:
  pill-bottom-nav:
    backgroundColor: "{colors.glass-surface-base}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.pill}"
    height: "64px"
    padding: "5px"
  pill-mini-player:
    backgroundColor: "{colors.glass-surface-elevated}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.pill}"
    height: "64px"
    padding: "8px 12px"
  compact-download-window:
    backgroundColor: "{colors.surface-card}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.lg}"
    padding: "14px 16px"
  speed-dial-tile:
    backgroundColor: "{colors.surface-card}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.md}"
---

# Design System: OpenTunes

## Overview

**Creative North Star: "Refractive Midnight Studio"**

Dial: ENERGY 2 / RHYTHM 2 / MOTION 3

OpenTunes balances optical restraint with tactile responsiveness: **only the floating Bottom Navigation pill and floating Mini-Player pill use Liquid Glass**, paired with a deep multi-stop atmospheric background gradient tinted from active cover art. Every content surface (track lists, playlists, compact download panel, `⋮` action sheet, and player `Up Next` / `Lyrics` drawer) uses crisp, solid dark tonal surfaces with hairline borders so scrolling stays locked at 60/120fps and typography remains razor sharp.

## Strict Liquid Glass Scope

- **ALLOWED Liquid Glass surfaces (strictly 2):**
  1. `BottomNavBar` capsule ([android/app/src/main/java/com/opentunes/app/ui/navigation/BottomNavBar.kt](android/app/src/main/java/com/opentunes/app/ui/navigation/BottomNavBar.kt))
  2. `MiniPlayerBar` capsule ([android/app/src/main/java/com/opentunes/app/ui/player/MiniPlayerBar.kt](android/app/src/main/java/com/opentunes/app/ui/player/MiniPlayerBar.kt))
- **OPTICAL UPGRADE ON THOSE TWO CAPSULES:** Calibrated deep obsidian tint composited with subtle vibrant primary wash, crisp hairline top-left specular rim, soft inner highlight reflection, and clean elevation depth without flat muddy grey opacity.
- **PROHIBITED ELSEWHERE:** Zero blur or Liquid Glass surfaces on `TrackActionSheet` (`⋮`), search bars, playlist cards, compact download window, Speed Dial tiles, Feedback pills, settings cards, or list rows. All non-chrome surfaces use opaque/tinted `DarkCard` (`#121722`) or `ElevatedSurface` (`#161B26`).

## Colors & Dynamic Atmospheric Gradients

- **Atmospheric Palette Extraction:** Cover art is quantized off the main thread in [android/app/src/main/java/com/opentunes/app/ui/theme/AmbientColorMath.kt](android/app/src/main/java/com/opentunes/app/ui/theme/AmbientColorMath.kt) into rich primary, harmonious mid-tone secondary, deep tertiary shadow wash, and high-contrast foreground accent, clamped to WCAG relative luminance bounds (`Y <= 0.032` backdrop, accent contrast `>= 4.6:1`).
- **Seamless Gradient Compositing:** Layered radial glows plus smooth 6-stop vertical transition into `#05070B` / `#000000` canvas base without color banding, cross-faded inside draw phases so trees never recompose on palette ticks.

## Performance & GPU-Composited Motion

- Route color tokens and motion specs through [android/app/src/main/java/com/opentunes/app/ui/theme/](android/app/src/main/java/com/opentunes/app/ui/theme/).
- Animate strictly with GPU `graphicsLayer` properties (`translationX`, `translationY`, `scaleX`, `scaleY`, `alpha`) on high-frequency ticks and scroll paths (`LivingEqualizer`, `BottomNavBar` active pill, drag-and-drop row lift, cover swipe).
- Isolate high-frequency playback timer reads (`MusicPlayerManager.currentPosition`) to leaf scrubber, mini progress bar, and live synced lyric views.

## Surface & Feature Architecture

- **Compact Downloading Window:** `Currently Downloading` / `Finished Downloading` status header, stabilized active track title (no per-worker thrash), EMA/aggregate live speed (`tabular-nums`), overall progress bar (`100%` on completion), `Pause`/`Resume` and `Cancel` controls while running, and `Clear` on finish. Supports 1–5 concurrent workers dynamically.
- **Speed Dial & Most Repeated (Home):** Headerless 3-column paged squircle grid featuring recently played playlists top-left (each with a bottom-right open-playlist arrow), played/recommended songs, and a Random Dice quick-mix tile bottom-right; paired with a horizontal **Most Repeated** shelf (`repeatCount >= 2`).
- **Library & Edit Reorder:** Blended icon-only Shuffle tint (no circular background blob), matching blended Pencil (`Edit`) -> Check (`Done`) button, direct drag-and-drop handles (no up/down arrows), and persistent playlist order storage.
- **Expanded Player & YT-Music Drawer:** Double-tap left/right cover art `-10s` / `+10s` seek, smooth horizontal cover slide under Shuffle-safe playback history, collapsed bottom sheet handle (`UP NEXT` / `LYRICS` tabs, no track count badge) opening via swipe-up or tapping Lyrics (never replacing cover art), with live `.lrc` line highlighting and tap-to-seek.
