# OpenTunes — Permanent Immutable Identity Lock

This file is the **single source of truth** locking application identities, upgrade paths, and signing certificates across both **OpenTunes Android** (`radiantfalcon/OpenTunes`) and **OpenTunes Desktop** (`radiantfalcon/OpenTunes-desktop`).

**NEVER change any locked identifier below.** Doing so breaks in-place upgrades for existing users.

---

## 1. Android Mobile App (`radiantfalcon/OpenTunes`, folder `android/`)

| Property | Locked Value | Notes |
|---|---|---|
| `applicationId` | `com.opentunes.app` | Locked forever across Gradle, `AndroidManifest.xml`, and `IdentityLockTest` |
| `namespace` | `com.opentunes.app` | Must match `OpenTunesApplication` package |
| Current Release | `v1.0.2` (`versionCode 3`) | Every future release MUST strictly increment `versionCode` |
| Upgrade Rule | Same `applicationId` + same keystore | Silent debug fallback (`signingConfigs.debug`) is strictly disabled |
| Release Tag Pattern | `android-v*` (or `v*`) | Built & verified by `.github/workflows/android-release.yml` |
| Storage | Non-destructive `SharedPreferences` | Keys: `opentunes_preferences`, `opentunes_user_playlists_v1`, `opentunes_playlist_orders`, `opentunes_recent_played` |

### Production Android Release Certificate Fingerprint (PUBLIC)
- **Keystore Alias:** `opentunes`
- **Owner / Issuer:** `CN=OpenTunes, OU=Mobile, O=OpenTunes, L=Unknown, ST=Unknown, C=US`
- **Certificate SHA-256 (`apksigner` hex):** `d3eb79f55d00fce7ce1c561617fc6d7765b72678d4c81320fc5ab3515b490787`
- **Certificate SHA-256 (`keytool` format):** `D3:EB:79:F5:5D:00:FC:E7:CE:1C:56:16:17:FC:6D:77:65:B7:26:78:D4:C8:13:20:FC:5A:B3:51:5B:49:07:87`

Any release APK built in CI MUST pass the SHA-256 fingerprint gate before publishing.

---

## 2. Desktop App (`radiantfalcon/OpenTunes-desktop`)

| Property | Locked Value | Notes |
|---|---|---|
| `identifier` (`APP_ID`) | `com.opentunes.desktop` | Locked in `crates/opentunes-model/src/identity.rs` |
| `productName` | `OpenTunes` | Display name & `OpenTunes.exe` executable |
| `WINDOWS_UPGRADE_GUID` | `8F4B9A2E-7C31-4D8E-9A5B-2C6F1E8D4B01` | Permanent Windows installer Upgrade GUID |
| Uninstall Registry Key | `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\com.opentunes.desktop` | Reused in place across all upgrades (zero duplicate Apps entries) |
| App Data Directory | `%LOCALAPPDATA%\OpenTunes` | Preserved intact across installs, upgrades, and uninstalls |
| Silent Upgrade CLI Flags | `/S --wait-pid <pid> --relaunch` | Flushes SQLite WAL, waits for process exit, replaces binary cleanly, relaunches |
| Release Tag Pattern | `desktop-v*` (or `v*`) | Built & verified by `.github/workflows/desktop-release.yml` |
| Size Budget | `< 100 MB` | Both `OpenTunes.exe` and `OpenTunes-Setup.exe` must remain strictly under 100 MB |
