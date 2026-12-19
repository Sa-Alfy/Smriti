# Phase 1 M7 Restore Drill Procedure

This runbook verifies that a test bundle can be restored byte-identically into
a **clean directory** from all three storage locations — **Telegram**,
**Home PC**, and **MEGA** — and that the `vault-index` channel holds the
matching manifest/snapshot record.

> Do not use personal photos in helper AI tools or commit real hashes/names to
> the repository. Keep drill logs locally in an untracked folder.

## Prerequisites

- An expected SHA-256 manifest bundle (generated before upload) recording each
  file's relative path, byte size, `kind` (`original` or `display`), and lowercase
  64-character SHA-256 digest.
- Three empty, separate working directories on a clean path, for example:
  - `restore-drill/telegram/`
  - `restore-drill/home-pc/`
  - `restore-drill/mega/`
- Read access to:
  - Telegram vault channels (`vault-originals`, `vault-display`, `vault-index`)
  - Canonical Home PC backup directory
  - Canonical MEGA backup directory

## Step 1 — Telegram restore (`vault-originals` / `vault-display`)

1. Download every file in the test bundle from `vault-originals` (as original
   uncompressed documents) and `vault-display` (1600px display copies) into
   `restore-drill/telegram/`, preserving relative paths.
2. Stage downloads to `.part` files first, and rename only after each transfer
   completes cleanly.
3. Confirm each message caption parses as a valid `CaptionManifest` v1 JSON
   object with matching `sha256`, `bytes`, `kind`, and `pair_ref`.

## Step 2 — Home PC restore (canonical copy)

1. Copy the same test bundle from the canonical Home PC backup folder into
   `restore-drill/home-pc/` using a read-only copy (never move/alter the source).
2. Confirm no extra temporary or sidecar files were copied into the clean dir.

## Step 3 — MEGA restore (canonical copy)

1. Independently download the same test bundle from MEGA into
   `restore-drill/mega/`.
2. Wait for downloads to finish completely before hashing so partial files are
   never treated as verified copies.

## Step 4 — `vault-index` snapshot check

1. Open `vault-index` and locate the manifest/snapshot record covering the test
   bundle.
2. Verify the snapshot timestamp, entry count, and baseline SHA-256 digests match
   the expected bundle used in Steps 1–3.
3. Record `vaultIndexSnapshotPresent = true` only after confirming the snapshot
   record exists and is readable.

## Step 5 — Byte-identical SHA-256 verification

Compute SHA-256 and byte sizes for each file in all three clean directories and
compare against the expected manifest bundle (see
`dev.smriti.app.domain.RestoreDrillVerifier`):

- **PowerShell (Windows):**
  ```powershell
  Get-ChildItem -Recurse -File restore-drill\telegram | ForEach-Object {
      $h = (Get-FileHash -Algorithm SHA256 $_.FullName).Hash.ToLower()
      "$h  $($_.Length)  $($_.FullName)"
  }
  ```
- **POSIX (`bash`):**
  ```bash
  find restore-drill/telegram -type f | sort | xargs sha256sum
  ```

Repeat for `restore-drill/home-pc/` and `restore-drill/mega/`.

## Pass / fail criteria

Each source is checked for all four failure kinds by `RestoreDrillVerifier`:

| Outcome | Meaning | Required action |
| --- | --- | --- |
| `PASS` | Every expected file present, exact byte size, exact SHA-256, zero extras | Log date, source, and matched count |
| `Missing` | Expected file absent in restored directory | Re-fetch from canonical copy and investigate |
| `SizeMismatch` | Byte size differs from expected manifest | Quarantine file; do not overwrite valid copies |
| `HashMismatch` | Byte size matches but SHA-256 differs (corrupt) | Quarantine file; inspect source and re-restore |
| `Extra` | Unexpected file present in restored directory | Verify origin before cleaning the drill dir |

The M7 drill passes **only** when:
1. `vault-index` snapshot check is **OK**, and
2. **Telegram**, **Home PC**, and **MEGA** all report **PASS** with zero
   missing, size-mismatch, corrupt, or extra files.

## Privacy note

Future face/name search (**Phase 5**, PC-only YuNet + SFace) is intentionally
excluded from the Android backup and restore drill scope. No face embeddings or
biometric templates are stored on the phone or uploaded in Phase 1 manifests.
