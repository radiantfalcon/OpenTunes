# Release & Secrets Setup Guide (`OpenTunes` + `OpenTunes-desktop`)

## 1. Local Release Vault
All sensitive signing materials live outside Git in your backup vault (`OpenTunes-Release-Vault/`):
- Linux path: `/home/anubhav/Downloads/OpenTunes-Release-Vault/`
- Windows ACER drive copy: `C:\OpenTunes-Release-Vault\`

Back up this folder to your password manager and/or encrypted cloud storage before formatting/wiping your machine.

## 2. GitHub Secrets Configuration
On **`https://github.com/radiantfalcon/OpenTunes`** (`Settings -> Secrets and variables -> Actions`):
- `ANDROID_KEYSTORE_BASE64`: Exact single-line contents of `android-keystore-base64.txt`
- `ANDROID_KEYSTORE_PASSWORD`: `storePassword` from `keystore.properties`
- `ANDROID_KEY_ALIAS`: `opentunes` (`keyAlias` from `keystore.properties`)
- `ANDROID_KEY_PASSWORD`: `keyPassword` from `keystore.properties`

On **`https://github.com/radiantfalcon/OpenTunes-desktop`**:
- No extra secrets are required for SHA-256 verified Windows auto-updates (`desktop-release.yml` generates `latest.json` with exact SHA-256 digest automatically).
- Optional future enhancement: if enabling Minisign signatures later, configure `OPENTUNES_SIGNING_PRIVATE_KEY` in GitHub Secrets and compile the matching public key into the desktop updater.

## 3. Triggering Automated Releases
- **Android (`OpenTunes`):**
  ```bash
  git tag android-v1.0.3 && git push origin android-v1.0.3
  ```
- **Desktop (`OpenTunes-desktop`):**
  ```bash
  git tag desktop-v1.0.1 && git push origin desktop-v1.0.1
  ```
You can also trigger either release workflow manually from the GitHub **Actions** tab (`workflow_dispatch`, draft enabled by default).
