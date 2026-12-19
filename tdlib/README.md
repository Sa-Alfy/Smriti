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

1. **Obtain Android TDLib build** (`.aar` or `jniLibs/<abi>/libtdjni.so` + Java bindings from `org.drinkless.tdlib`). Build from upstream [tdlib/td](https://github.com/tdlib/td) for `arm64-v8a` (and `x86_64` for emulator testing), or adopt a pinned Maven/AAR artifact after verifying source & license compatibility with GPL-3.0.
2. **Place native libs & bindings** in a local/gitignored location or Gradle module (`:tdlib`), never committing session data (`*.session`, `tdlib/db`, `tdlib/files`).
3. **Wire client initialization** using `BuildConfig.TELEGRAM_API_ID` / `BuildConfig.TELEGRAM_API_HASH`, an app-private `filesDir` database directory, and strict single-session-per-device handling.
4. **Enforce identity split** — use the dedicated, aged uploader account (post-only admin on the vault channels), SMS login (never QR), paced uploads, and `FLOOD_WAIT` backoff.
5. **Implement Phase 1 spike** — authenticate, upload one original document + 1600px display copy with SHA-256 caption manifest, download both back, and verify byte-identical SHA-256.
