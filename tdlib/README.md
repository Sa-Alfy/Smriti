# TDLib integration placeholder

This directory holds TDLib integration notes only. **Do not commit** compiled TDLib binaries, session databases, encryption keys, or `api_id` / `api_hash` values here.

## Local credentials

Copy `local.properties.example` at the repo root to `local.properties` (already gitignored) and fill in your own values from <https://my.telegram.org>:

```properties
sdk.dir=/path/to/Android/Sdk
telegram.api_id=0
telegram.api_hash=
```

`app/build.gradle.kts` reads these values into `BuildConfig.TELEGRAM_API_ID` and `BuildConfig.TELEGRAM_API_HASH` with safe empty/zero defaults so CI builds without secrets.

## Planned integration steps

1. **Obtain Android TDLib build** (`.aar` or `jniLibs/<abi>/libtdjni.so` + Java bindings from `org.drinkless.tdlib`). Build from upstream [tdlib/td](https://github.com/tdlib/td) for `arm64-v8a` (primary target, e.g. Oppo A1k) and optionally `x86_64` (emulator testing), or adopt a pinned Maven/AAR artifact after verifying source & license compatibility with GPL-3.0.
2. **Place native libs & bindings** in a local/gitignored location or Gradle module (`:tdlib`), never committing session data (`*.session`, `tdlib/db`, `tdlib/files`).
3. **Wire client initialization** using `TdlibConfig.fromAppFilesDir(filesDir, BuildConfig.TELEGRAM_API_ID, BuildConfig.TELEGRAM_API_HASH, BuildConfig.VERSION_NAME)`. Keep `android:allowBackup="false"` in `AndroidManifest.xml` so `filesDir/tdlib/{db,files}` is excluded from cloud/ADB backups.
4. **Implement `TdlibClientContract`** backed by `org.drinkless.tdlib.Client`, mapping updates to `TdlibAuthState` (SMS login only — no QR flow). Keep `NoOpTelegramClient` for unit tests and credential-free CI checks.
5. **Prepare R8 keep rules before enabling minification** — preserve `org.drinkless.tdlib.TdApi` / `Client` classes accessed across the JNI boundary (audit with the `r8-analyzer` and `android-jni-security` project skills).
6. **Enforce identity split & pacing** — use the dedicated, aged uploader account (post-only admin on the vault channels), SMS login (never QR), paced uploads, and `FloodWaitPolicy` for `FLOOD_WAIT_X` backoff.
7. **Implement Phase 1 spike** — authenticate, upload one original document + 1600px display copy with SHA-256 caption manifest, download both back, and verify byte-identical SHA-256.

## M2 scaffold placeholders (no secrets, no login)

- `app/src/main/java/dev/smriti/app/data/telegram/TdlibConfig.kt` — App-private directory layout (`filesDir/tdlib/{db,files}`) and safe `toString()` that never leaks `api_hash`.
- `app/src/main/java/dev/smriti/app/data/telegram/TdlibAuthState.kt` — Auth state machine without QR login.
- `app/src/main/java/dev/smriti/app/data/telegram/TdlibClientContract.kt` — Minimal client interface + `FloodWaitPolicy`.
- `app/src/main/java/dev/smriti/app/data/telegram/NoOpTelegramClient.kt` — Credential-free stub implementation.
