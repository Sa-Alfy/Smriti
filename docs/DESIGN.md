# Smriti — Architecture & Design

> Status: Authoritative design for Smriti (Phase 1 spike through later phases).
> [PLAN.md](PLAN.md) serves as the short executive summary; where this document adds detail or supersedes a summary wording in `PLAN.md`, **this document wins**.

## 1. Purpose & Non-Negotiables

Smriti is an open-source (GPL-3.0) personal photo gallery and backup system for Android that uses Telegram as a storage and drive layer — with **explicitly no Google Photos dependency**.

| Non-negotiable | Meaning |
| --- | --- |
| Byte-identical originals | Original photos/videos are never recompressed or rewritten. Every original is hashed (SHA-256) before upload and verified after download. |
| Fast viewing without bulk download | Each photo pairs its untouched original with a 1600px display copy so the gallery is browsable one-by-one without pulling multi-GB archives. |
| No single point of failure | Telegram is the drive/gallery layer, **never** the only copy. Home PC + MEGA remain the canonical backups. |
| Add-only vault | Hide records in the catalog; never delete media from the vault channels as part of normal operation. |
| Privacy & least privilege | Own `api_id`/`api_hash`, identity split between owner and uploader, no telemetry, no credentials in Git. |

## 2. Client Layer: TDLib / MTProto (Why Not Bot API)

Smriti uses **TDLib (MTProto user client)** with the user's own `api_id` and `api_hash` obtained from <https://my.telegram.org>.

| Option | File upload/download cap | Suitability | Decision |
| --- | --- | --- | --- |
| **Telegram Bot API** | ~50 MB upload / ~20 MB download (standard hosted endpoint) | Too small for raw photos, burst originals, and long videos; cannot act as a general personal archive client without a self-hosted Bot API server | **Rejected** |
| **TDLib / MTProto user client** | Up to **2 GB** per document (standard account) | Full MTProto access, resumable file transfers, native local cache, predictable auth state machine, works cleanly on Android (`libtdjni.so` + `org.drinkless.tdlib`) | **Selected** |

### Credentials handling

- `local.properties` (gitignored) holds `telegram.api_id` and `telegram.api_hash`.
- `local.properties.example` holds zero/empty placeholders only.
- `app/build.gradle.kts` exposes them as `BuildConfig.TELEGRAM_API_ID` / `BuildConfig.TELEGRAM_API_HASH` with safe defaults (`0` / `""`) so CI builds succeed without secrets.
- No secrets, session files, or personal phone numbers are ever committed.

## 3. Identity Split

Two distinct Telegram accounts isolate ownership risk from third-party client exposure:

| Role | Account type | Permissions | Rules |
| --- | --- | --- | --- |
| **Owner** | Main personal account | Creator & sole owner of all vault channels | **Never** signs into Smriti or any third-party client. Only used in the official Telegram app for channel setup, audits, and admin recovery. |
| **Uploader** | Separate, expendable account | **Post-only admin** on the vault channels (no delete/ban/invite/admin-promotion rights) | Aged in the official Telegram app before automation. **SMS login only (never QR)**. One session per device. Paced uploads; strictly obeys `FLOOD_WAIT`. |

### What happens if the uploader is banned or lost?

- The vault channels and all previously posted messages belong to the **Owner** account and remain intact.
- The local SQLite catalog, append-only journal, PC mirror, and MEGA backup are unaffected.
- Recovery: create/age a new expendable uploader account in the official app, have the Owner revoke the old uploader's admin rights and grant post-only admin rights to the new account, sign in on Smriti via SMS, and resume the durable upload queue.

## 4. Channel Layout

All channels are private, owned by the Owner account, and follow an **add-only** rule: items are hidden in the catalog, never deleted from channels.

| Channel | Purpose | Who posts | Retention | Rule |
| --- | --- | --- | --- | --- |
| `vault-originals` | Untouched original files uploaded as uncompressed **documents** (<= 2 GB each) | Uploader account (post-only admin) | Permanent | Add-only; hide in catalog, never delete |
| `vault-display` | 1600px display copies for fast gallery browsing and thumbnails | Uploader account (post-only admin) | Permanent | Add-only; hide in catalog, never delete |
| `vault-index` | Append-only manifest/index entries, catalog snapshots, and periodic checkpoints | Uploader account / PC worker | Permanent | Add-only; supports catalog rebuild |
| `vault-inbox` | Staging / quick-drop channel for unsorted captures before PC worker or app ingests them | Owner (via official app) or Uploader | Retained after ingest (marked processed in catalog) | Add-only; never auto-purged |

## 5. Per-Photo Packaging & Naming

Every backed-up photo produces two linked Telegram messages:

1. **Original** in `vault-originals`: sent as an **uncompressed document** (never as a compressed Telegram photo), hard-capped at **2 GB** per file (see Failure Modes for >2 GB videos).
2. **Display copy** in `vault-display`: JPEG/WebP scaled to max **1600px** on the long edge for fast preview without downloading the original.

### Naming convention

- Original document filename: `YYYYMMDD_HHMMSS_<sha256_prefix8>.<ext>` (UTC timestamp when available; original extension preserved).
- Display copy filename: `YYYYMMDD_HHMMSS_<sha256_prefix8>_d1600.jpg`

### Caption manifest fields (Phase 1 plaintext)

Attached as a compact, machine-parseable plaintext manifest (e.g., key=value lines or compact JSON) so entries remain readable in the official Telegram app:

| Field | Required | Description |
| --- | --- | --- |
| `v` | Yes | Manifest schema version (starts at `1`) |
| `id` | Yes | Stable asset UUID (idempotency anchor) |
| `sha256` | Yes | Full 64-char hex SHA-256 of the untouched original bytes |
| `bytes` | Yes | Exact byte size of the original file |
| `name` | Yes | Original filename as captured |
| `mime` | Yes | MIME type (e.g., `image/jpeg`, `image/heic`, `video/mp4`) |
| `taken_at` | Optional | EXIF/capture timestamp in ISO-8601 UTC (or `unknown`) |
| `w`, `h` | Optional | Original pixel dimensions |
| `kind` | Yes | `original` or `display` |
| `pair_ref` | Optional | Cross-reference to counterpart channel/message ID once posted |

## 6. SHA-256 Integrity Manifest

- **Before upload:** Compute SHA-256 streaming over the original file without modifying it. Check the catalog for an existing asset with the same `sha256` (dedupe gate).
- **At upload:** Embed `sha256` and `bytes` in both the Telegram caption manifest and the local SQLite catalog row.
- **After download:** Stream the downloaded bytes to a temporary `.part` file, compute SHA-256 and byte length, and only promote to the final path if **both** match the manifest.
- **On mismatch / corruption:**
  1. Do **not** overwrite any valid local copy.
  2. Move the corrupt file into an app-private `quarantine/` directory (or mark `CORRUPT` with timestamp and observed hash).
  3. Record the mismatch event in the append-only journal.
  4. Retry download from `vault-originals` up to retry limit; if repeated, flag for restore from Home PC / MEGA canonical copy.

## 7. Local Catalog: SQLite + Append-Only Journal + Snapshots

The catalog provides fast local indexing and rebuildability without scanning Telegram on every launch.

### Core tables

| Table | Key columns | Purpose |
| --- | --- | --- |
| `assets` | `asset_id` (PK), `sha256` (UNIQUE), `byte_size`, `original_name`, `mime_type`, `taken_at_utc`, `width`, `height`, `hidden` (bool), `created_at_utc`, `updated_at_utc` | Canonical local metadata per logical photo/video (soft-hide via `hidden`, never hard-delete) |
| `channel_messages` | `id` (PK), `asset_id` (FK), `channel_key` (`originals`/`display`/`index`/`inbox`), `chat_id`, `message_id`, `kind`, `manifest_version`, `caption_raw`, `posted_at_utc` | Maps each asset to its Telegram message(s) |
| `upload_queue` | `job_id` (PK), `idempotency_key` (UNIQUE), `asset_id` (FK), `local_uri`, `kind`, `state`, `attempt_count`, `next_retry_at_utc`, `last_error`, `updated_at_utc` | Durable upload state machine |
| `download_queue` | `job_id` (PK), `asset_id` (FK), `chat_id`, `message_id`, `target_path`, `expected_sha256`, `state`, `attempt_count`, `next_retry_at_utc`, `last_error`, `updated_at_utc` | Durable download & verify state machine |
| `faces` *(later phase)* | `face_id` (PK), `asset_id` (FK), `person_id` (nullable), `bbox_json`, `source_version` | Read-only mirror of PC-computed face labels/boxes (no raw embeddings on phone) |
| `people` *(later phase)* | `person_id` (PK), `display_name`, `updated_at_utc` | User-assigned names synced from PC worker |
| `journal_meta` | `seq` (PK), `event_type`, `asset_id`, `payload_json`, `recorded_at_utc` | Append-only audit/event log exported periodically to `vault-index` |

### Source of truth & rebuild

- **Canonical media source of truth:** Home PC + MEGA.
- **Channel metadata anchor:** `vault-originals` / `vault-display` caption manifests + `vault-index` snapshots.
- **SQLite DB:** Fast local derived state. It can be **rebuilt** by replaying `vault-index` snapshots and, if needed, re-reading caption manifests from `vault-originals` and `vault-display`.
- **Snapshots:** Periodically write a versioned SQLite/JSON snapshot + journal tail digest to `vault-index` (append-only).
- **Migrations:** Explicit integer `schema_version` (`PRAGMA user_version`), forward-only transactional SQL migrations, automatic pre-migration snapshot copy.

## 8. Upload & Download Reliability

### Durable queue states

`PENDING` -> `HASHING` -> `UPLOADING` / `DOWNLOADING` -> `VERIFYING` -> `DONE`

Terminal/wait states:
- `WAITING_RETRY` (transient network error or `FLOOD_WAIT` with `next_retry_at_utc`)
- `QUARANTINED` (SHA-256 or byte-size mismatch after download)
- `FAILED_PERMANENT` (retry limit exceeded, file missing on disk, or >2 GB unsupported)
- `SKIPPED_DUPLICATE` (`sha256` already exists in `assets` with verified original message)

### Guarantees

- **Resume after crash / network loss:** Queue state is persisted in SQLite before each transition. On restart, in-flight `UPLOADING`/`DOWNLOADING` jobs resume via TDLib's persistent transfer state or restart cleanly from `PENDING` without duplicating completed messages.
- **`FLOOD_WAIT` handling:** Parse the exact server-returned wait duration, persist `next_retry_at_utc = now + wait + jitter`, pause queue dispatch until due, and never busy-retry.
- **Paced uploads:** Configurable minimum delay and concurrency cap (default: 1 active upload, conservative spacing) to protect the uploader account.
- **Dedupe before upload:** Compute SHA-256 locally before creating any Telegram upload job; skip if `sha256` already has a verified `vault-originals` record.
- **Idempotency keys:** Deterministic `idempotency_key = sha256(asset_sha256 + ":" + kind + ":" + channel_key)` prevents duplicate jobs on retries or repeated imports.
- **Verify after upload & download:** Confirm Telegram returned a valid message ID + matching remote file size after upload; verify full SHA-256 + byte size after download before promoting from `.part` to final path.
- **Retry limits:** Exponential backoff with jitter for transient errors up to a capped max attempt count (e.g., 5 attempts), then surface as `FAILED_PERMANENT` for inspection.

## 9. Canonical Copies, PC Worker & Health Checks

- **Canonical copies:** Home PC (local disk) + MEGA cloud mirror are canonical. Telegram is a drive/gallery layer and must **never** hold the sole copy of any original.
- **PC worker mirror flow:**
  1. Poll `vault-originals` and `vault-display` (and `vault-inbox` when enabled) for new messages.
  2. Download new originals to staging, verify SHA-256 against caption manifest, move into canonical PC directory tree.
  3. Mirror verified originals + catalog snapshot to MEGA.
  4. Append verification checkpoint to `vault-index` (later phase automation).
- **Restore drill:** Periodically pick a sample bundle (or full archive during Phase 1), restore to a clean directory from Telegram *and* independently from Home PC/MEGA, and assert SHA-256 equality on every file.
- **Health checks:** Compare catalog entries against channel messages and canonical PC manifest to flag:
  - Missing message in channel
  - Asset missing display copy or original
  - Size or SHA-256 mismatch
  - Orphaned message not present in catalog

## 10. Face Search (Later Phase — PC Only)

- **Detection & embedding:** **YuNet** (face detection) + **SFace** (embeddings), executed **exclusively on the Home PC**.
- **Clustering & naming:** Cluster embeddings offline on PC; user manually assigns names to clusters.
- **Privacy boundary:** Raw face embeddings and the vector index **never leave the PC** and are never uploaded to Telegram or stored on the phone.
- **Phone role:** The Android app only queries/displays resulting labels and bounding-box metadata synced back from the PC (no on-device face ML in Phase 1).

## 11. Build Order — UI Last

UI polish is **explicitly last**. Correctness, recoverability, and integrity come before visual design.

| Order | Phase | Focus |
| --- | --- | --- |
| 1 | **Phase 1: Spike** | Minimal Android Views scaffold, TDLib login with identity split, single original+display round-trip, SHA-256 verify, resume/`FLOOD_WAIT` test, restore drill |
| 2 | **Phase 2: Engine** | Durable upload/download queue, SQLite catalog + journal + snapshots, PC mirror worker, health checks |
| 3 | **Phase 3: Viewer** | Simple in-app one-by-one photo viewer (display copy first, download original on demand) |
| 4 | **Phase 4: Albums & Search** | Year/event albums, metadata search, automatic file sorting |
| 5 | **Phase 5: Faces** | PC-only YuNet + SFace pipeline, manual naming, read-only phone query UI |

The current Android app intentionally stays a minimal Android Views `Hello, Smriti` scaffold until the Phase 1 spike gates pass.

## 12. Security & Privacy

- **Secrets handling:** `telegram.api_id` and `telegram.api_hash` stay in gitignored `local.properties`. CI builds with placeholders only.
- **Session storage:** TDLib database/files live strictly in app-private storage (`filesDir/tdlib`) with `android:allowBackup="false"` so sessions are excluded from cloud/ADB backups.
- **Plaintext Phase 1 trade-off:** Phase 1 uploads originals and caption manifests in plaintext so vault channels remain inspectable and recoverable directly in the official Telegram app. A per-archive/per-file **private/encrypted flag** is deferred to a later phase.
- **Least-privilege admins:** Uploader account has post-only admin rights; never grant delete, invite, or admin-management rights.
- **No telemetry:** Zero analytics, crash-reporting SDKs, or third-party trackers.

## 13. Failure Modes

| Failure mode | Detection | Recovery |
| --- | --- | --- |
| `FLOOD_WAIT` / rate limit / temporary ban | TDLib error code `420 FLOOD_WAIT_X` or `403/401` | Obey exact wait + jitter; pause queue. If banned, replace expendable uploader via Owner account; channels & catalog survive. |
| Channel or message deleted | Health check finds missing `chat_id`/`message_id` or download returns not-found | Flag asset in catalog (`MISSING_REMOTE`); restore original from Home PC or MEGA and re-upload under add-only policy. |
| Corrupt download | Post-download SHA-256 or byte-size mismatch vs manifest | Move `.part` file to `quarantine/`, log journal event, retry download; if repeated, pull from Home PC / MEGA. |
| Duplicate upload | Pre-upload SHA-256 lookup hits existing verified `assets` row or matching `idempotency_key` | Mark job `SKIPPED_DUPLICATE`; link existing message instead of uploading again. |
| Disk full (phone or PC) | Pre-flight free-space check or `IOException` (`ENOSPC`) | Pause queue cleanly without corrupting SQLite/WAL; surface low-space error; resume once space is freed. |
| Clock / timezone skew | Timestamp sanity check against UTC; EXIF missing or local-only | Store UTC (`taken_at_utc`, `created_at_utc`), preserve raw original filename/EXIF untouched, fall back to `unknown` rather than fabricating timestamps. |
| Large video > 2 GB | Pre-upload `byte_size` check against Telegram 2 GB document cap | Do not silently fail or recompress; mark `FAILED_PERMANENT` (unsupported in Phase 1 single-document mode) and keep canonical copy on PC + MEGA. *(Chunked archive splitting is deferred to a later phase.)* |
| Uploader account loss | Auth revoked / phone lost / login rejected | Owner removes old uploader admin rights, adds newly aged uploader account (SMS login, post-only), resume queue. |
| Local catalog loss / corruption | SQLite integrity check fails or device wiped | Restore latest snapshot from `vault-index` (or Home PC/MEGA) and replay journal; worst case rebuild from `vault-originals` / `vault-display` caption manifests. |

## 14. Phase 1 Spike Milestones & Exit Criteria

Each milestone must meet its exit criteria before advancing to Phase 2:

1. **M1 — Scaffold & CI:** Minimal Android Kotlin Views app compiles cleanly in GitHub Actions and produces `app-debug.apk`.
   - *Exit:* Green CI run on `smriti-setup` with downloadable `smriti-debug-apk` artifact and zero secrets committed.
2. **M2 — TDLib login spike:** App initializes TDLib with local `api_id`/`api_hash` and completes auth state machine (`WaitTdlibParameters` -> `WaitPhoneNumber` -> `WaitCode` -> `WaitPassword` -> `Ready`).
   - *Exit:* Session persists across app restart in app-private storage (`allowBackup=false`) without re-login.
3. **M3 — Identity split verified:** Owner account creates the 4 private vault channels and grants post-only admin to a separate aged uploader account.
   - *Exit:* Uploader signs in via SMS (no QR) on one device, can post to `vault-originals`/`vault-display`, and cannot delete messages or manage admins.
4. **M4 — One photo original + display round-trip:** Select one test photo, keep original bytes untouched, create a 1600px display copy, upload both with plaintext caption manifests, and download both back.
   - *Exit:* Both messages exist in their respective channels, captions parse cleanly, and downloaded display & original files open without corruption.
5. **M5 — SHA-256 verification:** Compute SHA-256 before upload, store in caption + catalog, verify after download, and exercise one simulated mismatch.
   - *Exit:* Valid download matches SHA-256 byte-for-byte; simulated mismatch is rejected into `quarantine/` and logged without overwriting valid data.
6. **M6 — Resume & `FLOOD_WAIT` handling:** Interrupt an in-flight transfer (airplane mode / app kill) and simulate a `FLOOD_WAIT` backoff interval.
   - *Exit:* Transfer resumes/retries from persisted queue state with no duplicate uploaded message and obeys the backoff delay before dispatching.
7. **M7 — Restore drill:** Restore the test bundle to a clean directory from Telegram and independently from Home PC / MEGA.
   - *Exit:* Restored files match original SHA-256 hashes across all three locations; `vault-index` contains the test manifest record.

## Relationship to `docs/PLAN.md`

- [PLAN.md](PLAN.md) remains the concise overview/summary.
- **Clarifications/expansions in this document:**
  - Formalized the package boundary (`data/telegram`, `data/catalog`, `domain`, `ui`) and durable queue state machine.
  - Added explicit failure modes table, including >2 GB video handling, disk-full, clock skew, and uploader replacement.
  - Expanded Phase 1 into 7 numbered milestones (`M1`–`M7`) with concrete exit criteria (including `FLOOD_WAIT`/resume and restore drill).
  - Clarified `vault-index` as the snapshot/journal rebuild anchor and `vault-inbox` retention behavior.
