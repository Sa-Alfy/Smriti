# Smriti — plan

Personal photo gallery and backup app using Telegram as storage. Open source, GPL-3.0.

## Non-negotiables

- Originals exact and undamaged, byte-identical and verifiable (SHA-256 manifest).
- Viewable gallery without downloading archives.
- No single point of failure: Telegram is the drive/gallery layer, never the only copy. Home PC + MEGA remain canonical copies.

## Architecture

- **TDLib / MTProto client** with own api_id/api_hash — not Bot API (Bot API file caps are too small for originals).
- Reuse good pieces from TeleEndless (MIT) where they fit; build fresh around them.
- Per photo: original document (<=2GB) + 1600px display copy, caption manifest with SHA-256.
- Channels: vault-originals / display / index / inbox. Catalog: SQLite + journal + snapshots. Add-only: hide, never delete.
- PC worker mirrors Telegram -> local + MEGA. Faces later: YuNet + SFace on PC, embeddings stay on PC.
- Phase 1 plaintext so the channel stays usable in the official Telegram app; private/encrypted flag later.

## Identity split

- Main account owns the channels and never touches third-party clients.
- A second, expendable uploader account does app/worker uploads as post-only admin.
- Age the uploader account in the official app first, SMS login (never QR), one session per device, paced uploads, obey FLOOD_WAIT.

## Phase 1

1. Safety copy + restore drill (hash-verify a bundle end to end).
2. Sign-in and upload engine (TDLib, paced, resumable).
3. Viewer: browse backup photos one by one in-app, download originals.
4. Health checks: manifest vs channel, missing/corrupt detection.
5. Faces / People search by name (later phase).

## Later phases

- Gallery albums by year/event.
- Automatic file sorter and face sorter.
- Encryption option for archive parts.
