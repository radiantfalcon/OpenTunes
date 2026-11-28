---
name: OpenTunes Liquid Glass Design System
description: Tactile dark Liquid Glass surfaces, cover-art dynamic ambient gradients, and interruptible spring physics for native Android Compose.
colors:
  bg-canvas: "#05070B"
  bg-amoled: "#000000"
  ambient-fallback-primary: "#12263E"
  ambient-fallback-secondary: "#0B2A2F"
  glass-surface-base: "#CC101520"
  glass-surface-elevated: "#E0161D2B"
  glass-surface-subtle: "#14FFFFFF"
  glass-rim-highlight: "#5CFFFFFF"
  glass-rim-shadow: "#14FFFFFF"
  divider-hairline: "#14FFFFFF"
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
    height: "62px"
    padding: "6px"
  pill-mini-player:
    backgroundColor: "{colors.glass-surface-elevated}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.pill}"
    height: "64px"
    padding: "8px 12px"
  compact-download-window:
    backgroundColor: "{colors.glass-surface-elevated}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.lg}"
    padding: "14px 16px"
  speed-dial-tile:
    backgroundColor: "{colors.glass-surface-subtle}"
    textColor: "{colors.text-primary}"
    rounded: "{rounded.md}"
---

# Design System: OpenTunes

## Overview

**Creative North Star: "Refractive Midnight Studio"**

Dial: ENERGY 2 / RHYTHM 2 / MOTION 3

OpenTunes pairs a deep nocturnal OLED canvas with tactile Liquid Glass chrome and cover-art-reactive atmospheric depth. Floating capsules (bottom navigation, mini-player, compact download monitor, and contextual action sheets) hover cleanly with specular top-left rim highlights, while scrollable song collections settle into one continuous, hairline-divided list plane so music tracks scan effortlessly without boxed clutter.

**Key Characteristics:**
- **Layered Liquid Glass Chrome:** Translucent tinted dark surfaces (`#CC101520` / `#E0161D2B`) framed by directional specular rim highlights (`#5CFFFFFF` top-left to `#14FFFFFF` bottom-right), soft inner top sheen, and ambient elevation.
- **Cover-Art Ambient Atmosphere:** Dynamic multi-stop vertical and radial gradient hues extracted from active cover art (falling back to deep slate-cobalt `#12263E` and sea-teal `#0B2A2F` when idle), clamped to dark luminance (`L <= 0.26`) so foreground typography always meets WCAG AA+.
- **Spring-Damped Physics Everywhere:** Tactile press compression, sliding capsule selection, sheet reveals, and drag-and-drop lifts run on calibrated, interruptible Compose springs that honor Android's `ANIMATOR_DURATION_SCALE == 0` reduced-motion setting.

## Colors

The palette stays strictly disciplined: obsidian dark neutrals, one deliberate sky-blue accent (`#8AB4F8`) for active selection and focal controls, and dynamic cover-art ambient tinting scoped to atmospheric canvas depth.

### Primary
- **Electric Sky** (`#8AB4F8`): Active navigation highlight, playback progress track, active playing indicator, primary action pills, and Edit/Done toggles.
- **Midnight Ink** (`#071324`): Foreground text/icons placed atop filled `#8AB4F8` surfaces (8.84:1 contrast).

### Neutral
- **Midnight Obsidian** (`#05070B`) / **Pure AMOLED** (`#000000`): Primary window ground beneath ambient gradients.
- **Cloud White** (`#F5F7FA`): Primary song titles, headings, and key telemetry values (18.34:1 contrast on `#090B10`).
- **Mist Silver** (`#B5BED0`): Artist subtitles, timestamps, and secondary navigation labels (8.32:1+ contrast on glass surfaces).
- **Slate Ash** (`#8E98AB`): Quiet metadata and inactive controls (verified >= 4.5:1 on `#141822`).

### Semantic
- **Signal Emerald** (`#4ADE80`): Download completion state.
- **Crimson Alert** (`#F87171`): Destructive Delete action paired with trash icon and explicit confirmation.

### Named Rules
- **The Atmospheric Luminance Ceiling Rule.** Extracted cover-art ambient gradient stops are clamped to `L <= 0.26` and `S <= 0.65` before rendering behind UI text, guaranteeing >= 4.5:1 contrast across the entire gradient falloff.
- **The Glass Chrome vs. Content Plane Rule.** Liquid Glass (`backdrop` depth, specular rims, elevation) belongs strictly to floating chrome, Speed Dial overlay pills, sheets, and lifted drag rows. Track lists remain flat on a single unified surface with hairline dividers.

## Typography

**Body & UI Face:** `Roboto` (system native Android Sans, with `FontFeatureSettings = "tnum"` on playback timers, track durations, download counts, and download speeds).

**Character:** Single-family precision with crisp weight separation (Bold 700 screen titles, SemiBold 600 track titles, Regular 400 artist subtitles) and `sp` scaling throughout.

### Hierarchy
- **Display** (700, 32sp, line-height 38sp): Root screen titles (`Library`, `Settings`).
- **Headline** (700, 22sp, line-height 28sp): Full-screen player title, playlist gallery headers, Speed Dial header.
- **Title** (600, 15sp–16sp, line-height 21sp): Track titles, sheet titles, compact downloader active song name.
- **Body** (400, 13sp–14sp, line-height 18sp): Artist names, metadata durations, action sheet rows.
- **Label** (600, 11sp–12sp, line-height 16sp, sentence case): Nav capsule labels, Speed Dial tile titles, tabular download speed and count metrics.

### Named Rules
- **The Tabular Digits Rule.** Every dynamic numeric readout (playback scrubber timers, track duration, download count `3 / 14 songs`, and live speed `4.2 MB/s`) sets `fontFeatureSettings = "tnum"` so updating numbers never jitter horizontally.

## Layout

- **Full-Bleed Edge-to-Edge Canvas:** Screens extend behind system status and navigation bars with `statusBarsPadding()` at the top and generous bottom scroll padding (`156dp` when Mini-Player is active, `96dp` when idle, plus `navigationBarsPadding()`) so the final list item always clears floating bottom pills.
- **Floating Chrome Stack:** `BottomNavBar` pill sits centered at `bottom + 10dp`; `MiniPlayerBar` pill sits `8dp` directly above it.
- **Section Rhythm:** Download/Home alternates full-width pill search -> optional compact 4-metric download glass window -> 3-column Speed Dial paged squircle grid -> horizontal Playlists/Recent shelf. Library switches cleanly between playlist cards and a single continuous unified song list container.

## Elevation & Depth

- **Canvas Plane (0dp):** Dynamic cover-art gradient fading cleanly into obsidian/AMOLED black.
- **Unified Content Surface (1dp):** Continuous list container (`#0DFFFFFF` subtle tint + `0.5dp` hairline dividers `#14FFFFFF`), avoiding per-row shadows or individual card borders.
- **Floating Liquid Glass Chrome (12dp–16dp):** `BottomNavBar` pill, `MiniPlayerBar` pill, compact download monitor, and `⋮` action sheet use translucent tinted dark glass (`#CC101520` / `#E0161D2B`), top-left directional specular border, subtle inner top gloss sheen, and soft ambient shadow.
- **Lifted Drag Item (20dp):** During playlist Edit drag-to-reorder, the dragged row scales to `1.03x` with elevated glass surface and soft glow rim while siblings displace smoothly via spring physics.

## Shapes

- **Pill Capsules (`9999dp` / `CircleShape`):** Bottom Navigator outer frame, sliding active-tab glass pill, Mini-Player capsule, Search bar, and compact filter pills.
- **Squircle Containers (`18dp`–`24dp`):** Speed Dial tiles (`18dp`), compact Downloading Window (`24dp`), Liquid Glass Action Sheet (`28dp` top corners), Full-Screen Player artwork (`24dp`).
- **Thumbnails (`8dp`–`12dp`):** Unified song row thumbnails (`8dp`), playlist collage covers (`12dp`), Mini-Player circular/squircle thumb (`CircleShape`).

## Components

### Pill Bottom Navigator
- Centered floating Liquid Glass capsule (`62dp` height) with 3 equal tabs (`Download`, `Library`, `Settings`).
- Single sliding Liquid Glass active-tab pill behind icons/labels animated via `PillMorph` spring (`dampingRatio = 0.76f, stiffness = 380f`).

### Pill Mini-Player
- Floating Liquid Glass capsule (`64dp` height) stacked `8dp` above the Bottom Navigator.
- Displays circular artwork thumbnail, single-line title + artist, Play/Pause + Next `48dp` controls, horizontal swipe for Prev/Next, tap/swipe-up to expand into `FullScreenPlayer`, and an integrated glowing progress stroke tracing the capsule's inner bottom arc.

### Compact Downloading Window
- Single floating Liquid Glass panel visible while downloads exist; displays strictly 4 metrics: total song count (`3 / 14 songs`), overall batch progress bar, currently downloading song title (`Ellipsis`), and live speed (`tnum`).

### Unified Continuous Song List
- Single cohesive list container (`LazyColumn`-recycled for large playlists) with `50dp` artwork, active animated equalizer bars, 2-line title + `Artist • duration`, and `48dp` trailing `⋮` trigger (swapping smoothly to drag handle in playlist Edit mode).

### Track Action Sheet (`⋮`)
- Spring-animated Liquid Glass modal bottom sheet offering `Play next`, `Add to queue`, `Remove from playlist` (in playlist context only), and `Delete` (with fast inline confirmation so files are never lost accidentally), emitting a subtle floating Liquid Glass confirmation pill on completion.

### OpenTunes Speed Dial
- 3-column × up-to-3-row paged artwork-forward squircle grid (`HorizontalPager`) with bespoke translucent bottom glass scrim, miniature glass play/equalizer badge on the active track, ambient border glow on the playing tile, and animated capsule page indicator dots.

### Playlist Edit & Drag-to-Reorder
- Clear `Edit` / `Cancel` + `Done` header controls on downloaded playlists, revealing drag handles + TalkBack move actions, spring lift + sibling displacement + viewport edge auto-scroll, and persistent order storage (`PlaylistOrderStore`).

## Do's and Don'ts

### Do:
- **Do** keep every touch target at least `48dp × 48dp` (`Icons` inside `IconButton` or expanded clickable bounds).
- **Do** cancel and retarget Compose spring animations cleanly when users tap rapidly or interrupt sheets/drags.
- **Do** route all color tokens and spring specs through `ui/theme/` so `AMOLED Pure Black` and `Reduce Motion` apply globally.

### Don't:
- **Don't** render individual rectangular cards or borders around every song row in a playlist or search result list.
- **Don't** place bright un-scrimmed text over un-clamped album artwork or vibrant gradient regions.
- **Don't** copy YouTube Music logos, red branding, or verbatim red pill badges.
- **Don't** add extra telemetry rows, bitrate pills, or clutter inside the 4-metric Compact Downloading Window.
