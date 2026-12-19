# Phase 1 Spike Checklist

Tracks the minimal end-to-end validation before building the full gallery and upload engine.
Aligned with milestones **M1–M7** and exit criteria in [DESIGN.md](DESIGN.md).

## M1. Scaffold & CI

- [x] Minimal Android Kotlin Views scaffold (`dev.smriti.app`) compiles in GitHub Actions.
- [x] CI produces downloadable `smriti-debug-apk` artifact with zero secrets committed.
- [x] Package placeholders created (`data/telegram`, `data/catalog`, `domain`, `ui`).

*Exit criteria:* Green CI run on `smriti-setup` with `smriti-debug-apk` artifact and no committed credentials.

## M2/M3 prep (no `api_id` needed)

Foundations that do not need Telegram credentials or accounts, built ahead of
the login spike so M4–M6 plug into tested code:

- [x] SQLite catalog schema v1 (`assets`, `channel_messages`, `upload_queue`,
      `download_queue`, `journal_meta`) with dedupe/idempotency uniqueness.
- [x] Durable upload-queue state machine, exponential backoff, exact
      `FLOOD_WAIT` retry time, crash-recovery reset to `PENDING`.
- [x] Caption manifest v1 format/parse and streaming SHA-256 + deterministic
      idempotency keys.
- [x] JVM unit tests for the above, run in CI (`testDebugUnitTest`).

## M2. TDLib login spike

- [ ] Obtain/build Android TDLib (`libtdjni.so` + `org.drinkless.tdlib` bindings) for target ABIs (`arm64-v8a`, optionally `x86_64`).
- [ ] Configure `local.properties` locally with own `telegram.api_id` and `telegram.api_hash` (never committed).
- [ ] Initialize TDLib with app-private database/files directories (`filesDir/tdlib`, excluded from Android backup via `allowBackup=false`).
- [ ] Handle authorization state machine (`WaitTdlibParameters` -> `WaitPhoneNumber` -> `WaitCode` -> `WaitPassword` -> `Ready`).
- [ ] Verify session persistence across app restarts without re-login.

*Exit criteria:* Session persists across app restart in app-private storage without re-login.

## M3. Identity split

- [ ] Main Telegram account creates and owns the vault channels (`vault-originals`, `vault-display`, `vault-index`, `vault-inbox`) and never signs into third-party clients.
- [ ] Separate, expendable uploader account aged in the official Telegram app first.
- [ ] Uploader account granted **post-only admin** permissions on the target vault channels (no delete/invite/admin-management rights).
- [ ] Sign in via SMS code (never QR).
- [ ] One session per device; document pacing limits and `FLOOD_WAIT` handling.
- [ ] Verify uploader cannot delete messages or manage admins.

*Exit criteria:* Uploader signs in via SMS on one device, can post to vault channels, and cannot delete messages or manage admins.

## M4. Upload / download test (one photo round-trip)

- [ ] Select a test photo from device storage without altering original bytes.
- [ ] Generate a 1600px display copy alongside the untouched original.
- [ ] Apply naming convention (`YYYYMMDD_HHMMSS_<sha256_prefix8>.<ext>` and `_d1600.jpg`).
- [ ] Upload original as an uncompressed **document** (<=2 GB limit) to `vault-originals`.
- [ ] Upload 1600px display copy to `vault-display`.
- [ ] Download both back on a fresh path and confirm both open cleanly and match file sizes.
- [ ] Confirm uploads obey pacing and recover cleanly from `FLOOD_WAIT` / interrupted network.

*Exit criteria:* Both messages exist in their respective channels, captions parse cleanly, and downloaded display & original files open without corruption.

## M5. SHA-256 manifest

- [ ] Compute SHA-256 of the local original before upload and check catalog for duplicates.
- [ ] Include `v`, `id`, `sha256`, `bytes`, `name`, `mime`, `taken_at`, `w`/`h`, `kind`, and `pair_ref` in the caption manifest.
- [ ] Store SHA-256 and byte size in both the caption manifest and the local SQLite catalog.
- [ ] Compute SHA-256 of the downloaded original after retrieval (staged via `.part` file before promotion).
- [ ] Assert downloaded SHA-256 equals local original SHA-256 (byte-identical).
- [ ] Simulate a hash mismatch and verify the corrupt file is moved to `quarantine/` and logged without overwriting valid data.
- [ ] Verify the manifest can be parsed to detect missing or corrupt entries during a restore drill.

*Exit criteria:* Valid download matches SHA-256 byte-for-byte; simulated mismatch is quarantined and logged without corrupting valid copies.

## M6. Resume & `FLOOD_WAIT` test

- [ ] Persist queue states and deterministic `idempotency_key` in SQLite before each transfer transition.
- [ ] Interrupt an in-flight upload/download (airplane mode or app kill) and verify clean resume/retry with no duplicate message.
- [ ] Simulate a `FLOOD_WAIT` delay and verify queue dispatch pauses until `next_retry_at_utc` (exact wait + jitter, no busy-retry).

*Exit criteria:* Transfer resumes cleanly from persisted queue state with zero duplicate uploads and strictly obeys the backoff delay.

## M7. Restore drill

- [ ] Restore the test bundle to a clean directory from Telegram (`vault-originals` / `vault-display`).
- [ ] Independently restore the same bundle from canonical Home PC / MEGA copies.
- [ ] Confirm `vault-index` contains the test manifest/snapshot record.
- [ ] Verify byte-identical SHA-256 hashes across all three locations.

*Exit criteria:* All restored files match original SHA-256 hashes across Telegram, Home PC, and MEGA.
