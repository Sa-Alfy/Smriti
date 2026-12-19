package dev.smriti.app.data.telegram

/**
 * Placeholder for the TDLib / MTProto data layer described in `docs/DESIGN.md`.
 *
 * Planned responsibilities:
 * - TDLib client initialization using local `BuildConfig.TELEGRAM_API_ID` / `TELEGRAM_API_HASH`
 * - Authorization state machine for the expendable uploader account (SMS login, no QR)
 * - Resumable uploads/downloads to `vault-originals`, `vault-display`, `vault-index`, `vault-inbox`
 * - Strict `FLOOD_WAIT` backoff and transfer pacing
 *
 * No implementation in the Phase 1 scaffold.
 */
internal object TelegramClientPlaceholder
