# Phase 1 Spike Checklist

Tracks the minimal end-to-end validation before building the full gallery and upload engine.

## 1. TDLib login spike

- [ ] Obtain/build Android TDLib (`libtdjni.so` + `org.drinkless.tdlib` bindings) for target ABIs (`arm64-v8a`, optionally `x86_64`).
- [ ] Configure `local.properties` locally with own `telegram.api_id` and `telegram.api_hash` (never committed).
- [ ] Initialize TDLib with app-private database/files directories (`filesDir/tdlib`, excluded from Android backup).
- [ ] Handle authorization state machine (`WaitTdlibParameters` -> `WaitPhoneNumber` -> `WaitCode` -> `WaitPassword` -> `Ready`).
- [ ] Verify session persistence across app restarts without re-login.

## 2. Identity split

- [ ] Main Telegram account creates and owns the vault channels (`vault-originals`, `vault-display`, `vault-index`, `vault-inbox`) and never signs into third-party clients.
- [ ] Separate, expendable uploader account aged in the official Telegram app first.
- [ ] Uploader account granted **post-only admin** permissions on the target vault channels.
- [ ] Sign in via SMS code (never QR).
- [ ] One session per device; document pacing limits and `FLOOD_WAIT` handling.

## 3. Upload / download test

- [ ] Select a test photo from device storage without altering original bytes.
- [ ] Generate a 1600px display copy alongside the untouched original.
- [ ] Upload original as an uncompressed **document** (<=2 GB limit) to `vault-originals`.
- [ ] Upload 1600px display copy to `vault-display`.
- [ ] Download both back on a fresh path and confirm both open cleanly and match file sizes.
- [ ] Confirm uploads obey pacing and recover cleanly from `FLOOD_WAIT` / interrupted network.

## 4. SHA-256 manifest

- [ ] Compute SHA-256 of the local original before upload.
- [ ] Include SHA-256, original filename, byte size, dimensions/timestamp, and message link/ID in the caption manifest.
- [ ] Compute SHA-256 of the downloaded original after retrieval.
- [ ] Assert downloaded SHA-256 equals local original SHA-256 (byte-identical).
- [ ] Verify the manifest can be parsed to detect missing or corrupt entries during a restore drill.
