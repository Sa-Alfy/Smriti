# Smriti

[![Android CI](https://github.com/Sa-Alfy/Smriti/actions/workflows/android.yml/badge.svg?branch=smriti-setup)](https://github.com/Sa-Alfy/Smriti/actions/workflows/android.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

Personal photo gallery and backup app for Android using Telegram as storage.

## What Smriti is

Smriti keeps your originals exact and undamaged while giving you a fast, browsable photo gallery without downloading full archives:

- Upload and download original photos reliably (byte-identical, SHA-256 manifest)
- Browse display copies one by one in-app without pulling multi-GB files
- Telegram is the drive/gallery layer — never the only copy (home PC + MEGA remain canonical)
- Search by face and name (planned for a later phase)

## Architecture

- **[docs/DESIGN.md](docs/DESIGN.md)** — authoritative full architecture (TDLib/MTProto client, identity split, vault channels, SHA-256 manifest, SQLite catalog + journal + snapshots, durable queue, canonical PC + MEGA copies, PC-only face search, failure modes, and Phase 1 exit criteria).
- **[docs/PLAN.md](docs/PLAN.md)** — short executive summary.
- **[docs/PHASE1.md](docs/PHASE1.md)** — Phase 1 spike checklist aligned with `M1`–`M7`.

## Phase 1 status

In progress on branch `smriti-setup` — see [docs/PHASE1.md](docs/PHASE1.md) for the checklist (`M1`–`M7`):

- [x] M1: Minimal Android Kotlin Views scaffold (`dev.smriti.app`) & package placeholders
- [x] M1: GitHub Actions CI building debug APK (`smriti-debug-apk`)
- [ ] M2: TDLib login spike (requires local `api_id` / `api_hash`, never committed)
- [ ] M3: Identity split verification (owner account vs. post-only uploader account)
- [ ] M4: Upload / download test (original document + 1600px display copy; offline gallery UI skeleton ready)
- [ ] M5: SHA-256 manifest & quarantine verification (offline verifier + catalog search ready)
- [ ] M6: Resume & `FLOOD_WAIT` backoff test (offline dispatch/resume policy ready)
- [ ] M7: Restore drill across Telegram, Home PC, and MEGA (offline verifier + [docs/RESTORE-DRILL.md](docs/RESTORE-DRILL.md) ready)

## Build instructions

### Prerequisites

- Android Studio (or JDK 17 + Android SDK 35 + Gradle 8.10.2)
- Optional for TDLib work later: your own Telegram `api_id` and `api_hash` from <https://my.telegram.org>

### Local debug build

1. Copy the template credentials file (gitignored):
   ```bash
   cp local.properties.example local.properties
   ```
2. Set `sdk.dir` in `local.properties` to your Android SDK path. Leave `telegram.api_id=0` and `telegram.api_hash=` empty for scaffold builds — see [tdlib/README.md](tdlib/README.md) for TDLib integration steps.
3. Build the debug APK:
   ```bash
   gradle --no-daemon assembleDebug
   ```
   Output: `app/build/outputs/apk/debug/app-debug.apk`

## License

Copyright (C) 2026 Shariar Ahamed

This program is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License as published by the Free Software Foundation, version 3 of the License.

Copies and derivative works must stay open source under GPL-3.0 and must keep the copyright and license notices. See [LICENSE](LICENSE) for the full text.
