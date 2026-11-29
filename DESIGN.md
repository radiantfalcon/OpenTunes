---
name: OpenTunes Liquid Glass Design System
description: Apple-style Liquid Glass navigation and mini-player capsules (zero interior seam), adaptive 60-144Hz VSync motion engine, continuous atmospheric gradients, seamless blended player drawer, and word-synced left-to-right lyrics.
colors:
  bg-canvas: "#05070B"
  bg-amoled: "#000000"
  ambient-fallback-primary: "#12263E"
  ambient-fallback-secondary: "#0B2A2F"
  surface-elevated: "#161B26"
  surface-card: "#121722"
  glass-surface-base: "#A30E1524"
  glass-surface-elevated: "#B5141D30"
  glass-rim-highlight: "#88FFFFFF"
  glass-rim-shadow: "#22FFFFFF"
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

OpenTunes pairs refined **Apple-style Liquid Glass strictly on its two floating dock capsules** (`BottomNavBar` and `MiniPlayerBar`) with an adaptive 60-144Hz GPU motion engine, deep cached atmospheric gradients, seamless gradient-blended player drawers, and smooth word-synced karaoke-grade lyrics. Every non-chrome surface uses crisp matte dark elevation (`DarkPanelSurface`) without interior borders, fake blur, or decorative pill clutter.

## Adaptive Refresh-Rate Engine (60Hz / 90Hz / 120Hz / 144Hz+)

- **Display Mode Discovery & Selection:** `DisplayRefreshController` reads `display.supportedModes` matching the active resolution and explicitly selects the highest supported refresh rate via `window.attributes.preferredDisplayModeId`, updating dynamically through `DisplayManager.DisplayListener`.
- **Delta-Normalized (`dt`) Motion & Clocks:** `RefreshRateMath` clamps VSync elapsed nanosecond deltas safely per refresh rate and drives `PlaybackClockAnchor` interpolation on Android's `Choreographer` / `withFrameNanos` loop so sweeps, swipes, and springs pace smoothly across 60Hz, 90Hz, 120Hz, and 144Hz panels.
- **Startup & Scroll Hygiene:** Async JSON index hydration (`LibraryRepository`, `RecentlyPlayedManager`, `PlaylistOrderStore`), tuned Coil thumbnail sizing (`ImageLoaderFactory`), and `drawWithCache` gradient shaders eliminate cold-launch and scroll frame drops.

## Apple-Style Liquid Glass Scope & Optics

- **Strictly Allowed Surfaces (ONLY TWO):**
  1. **Floating Pill Bottom Navigation Bar (`BottomNavBar`)**
  2. **Floating Pill Mini-Player (`MiniPlayerBar`)**
- **Optical Recipe (Zero Interior Seam):**
  - Clean translucent vibrancy gradient (`#A30E1524`..`#B5141D30`) blended with active ambient accent light so underlying cover art and canvas gradients refract richly through the capsule.
  - Full-capsule smooth vertical gloss wash across `0.0f..1.0f` height — **zero intermediate split rectangles or interior horizontal seams**.
  - **Perimeter-only** optical contour stroke (`100%` of outer capsule contour) catching crisp specular light on the top edge and subtle bounce light on the bottom edge, paired with soft elevation shadows (`20.dp`).

## Compact Download Controls & Speed Dial Ergonomics

- **Download Window & Notification Stability:** Centered single-word/concise action pills (`Pause`/`Resume`, `Cancel`, plain `Clear` with zero icon offset) aligned via `PlatformTextStyle(includeFontPadding = false)`; OS notification pinned to persistent ID `1001` driven by `DownloadNotificationCoordinator` (`650ms` throttle + sticky active song).
- **Speed Dial Discipline:** Maximum **3 pages** (`<= 27` tiles). Top-left previously played playlists render pure unboxed arrow indicators opening the playlist directly without auto-playing; song tiles have clean edge-to-edge artwork with zero play icon overlay; slot 9 hosts the Random Dice mix tile.

## Seamless Blended Player Drawer & Word-Synced Lyrics

- **Blended Continuous Canvas:** `FullScreenPlayer`'s scroll-up `Up Next` / `Lyrics` view sits seamlessly over the expanded atmospheric gradient canvas (no bordered/opaque card box), masked gently with a soft vertical top fade beneath the docked track header and `UP NEXT | LYRICS` tabs.
- **Word-by-Word Left-to-Right Lyrics:** Supports Enhanced LRC inline `<mm:ss.xx>` timestamps and weighted syllable/punctuation interpolation for standard `.lrc` files. A VSync-synchronized interpolated clock sweeps a horizontal linear gradient smoothly left-to-right across the active word while keeping past words subtly lit and upcoming lines softly dimmed.
