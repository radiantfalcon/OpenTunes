# AGENTS.md — Mandatory Rules for AI & Engineering Contributors

1. **Read First:** Read `IDENTITY_LOCK.md` and `HANDOFF.md` before making any architectural, build, manifest, or storage change.
2. **Never Change Locked Identities:**
   - Android `applicationId` and `namespace` MUST stay **`com.opentunes.app`** (zero `com.opentunes.v2` references).
   - Android `versionCode` MUST strictly increase on every release (`>= 3` for `v1.0.2`).
   - Android `buildTypes.release` MUST NEVER fall back to `signingConfigs.debug`.
   - Desktop app (`radiantfalcon/OpenTunes-desktop`) MUST preserve `com.opentunes.desktop`, `WINDOWS_UPGRADE_GUID = 8F4B9A2E-7C31-4D8E-9A5B-2C6F1E8D4B01`, and Uninstall Registry key `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\com.opentunes.desktop`.
3. **Never Commit Secrets:** NEVER commit `.jks`, `.keystore`, `keystore.properties`, passwords, tokens, or private keys to Git or paste them in logs/docs. Keep backups only in `<Downloads>\OpenTunes-Release-Vault\` and GitHub Actions Encrypted Secrets.
4. **Preserve User Data Across Upgrades:**
   - On Android, keep `SharedPreferences` keys (`opentunes_preferences`, `opentunes_user_playlists_v1`, `opentunes_playlist_orders`, `opentunes_recent_played`) backward-compatible and non-destructive.
   - Keep external storage `/storage/emulated/0/Music/OpenTunes` and `ScopedMediaStoreHelper` compatible across updates.
5. **Release Flow:** Bump `versionCode` / `versionName` cleanly, run `./gradlew verifyAndroidIdentityLock testDebugUnitTest`, commit on `main`, and push an `android-v<version>` tag so GitHub Actions signs & verifies the APK against `d3eb79f55d00fce7ce1c561617fc6d7765b72678d4c81320fc5ab3515b490787`.
6. **Legacy Core:** Keep the Python CLI codebase (`opentunes/`, `pyproject.toml`, `setup.*`, `run.sh`) untouched unless explicitly updating legacy CLI behavior.
