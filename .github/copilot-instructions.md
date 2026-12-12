# GitHub Copilot & Agent Repository Instructions

- Always read `IDENTITY_LOCK.md` and `HANDOFF.md` before changing Android configuration, signing, storage, or workflows.
- `applicationId` and `namespace` are permanently locked to `com.opentunes.app`.
- Release builds must strictly sign via CI `ANDROID_KEYSTORE_*` environment variables or gitignored `android/keystore.properties`, and must fail fast if unset.
- Never commit `.jks`, `.keystore`, `keystore.properties`, `.pem`, `.key`, `.env`, or plaintext credentials.
- Release workflows are tag-driven (`android-v*` / `v*` on `radiantfalcon/OpenTunes`; `desktop-v*` / `v*` on `radiantfalcon/OpenTunes-desktop`).
