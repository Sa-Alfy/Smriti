package dev.smriti.app.data.catalog

/**
 * SQLite catalog schema v1 (DESIGN.md §7).
 *
 * Conventions:
 * - All `*_utc` columns are INTEGER epoch milliseconds (UTC), except
 *   `assets.taken_at_utc`, which keeps the ISO-8601 capture string from the
 *   manifest (or NULL when unknown — never fabricated).
 * - Soft-hide only (`assets.hidden`); rows are never hard-deleted in normal
 *   operation, mirroring the add-only vault rule.
 * - `PRAGMA user_version` carries [VERSION]; migrations are forward-only.
 */
internal object CatalogSchema {
    const val VERSION = 1
    const val DB_NAME = "smriti-catalog.db"

    val CREATE_STATEMENTS: List<String> = listOf(
        """
        CREATE TABLE assets (
            asset_id TEXT PRIMARY KEY,
            sha256 TEXT NOT NULL UNIQUE,
            byte_size INTEGER NOT NULL CHECK (byte_size >= 0),
            original_name TEXT NOT NULL,
            mime_type TEXT NOT NULL,
            taken_at_utc TEXT,
            width INTEGER CHECK (width IS NULL OR width > 0),
            height INTEGER CHECK (height IS NULL OR height > 0),
            hidden INTEGER NOT NULL DEFAULT 0 CHECK (hidden IN (0, 1)),
            created_at_utc INTEGER NOT NULL,
            updated_at_utc INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE channel_messages (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            asset_id TEXT NOT NULL REFERENCES assets(asset_id),
            channel_key TEXT NOT NULL CHECK (channel_key IN ('originals', 'display', 'index', 'inbox')),
            chat_id INTEGER NOT NULL,
            message_id INTEGER NOT NULL,
            kind TEXT NOT NULL CHECK (kind IN ('original', 'display')),
            manifest_version INTEGER NOT NULL DEFAULT 1,
            caption_raw TEXT,
            posted_at_utc INTEGER NOT NULL,
            UNIQUE (asset_id, channel_key, kind),
            UNIQUE (chat_id, message_id)
        )
        """.trimIndent(),
        """
        CREATE TABLE upload_queue (
            job_id TEXT PRIMARY KEY,
            idempotency_key TEXT NOT NULL UNIQUE,
            asset_id TEXT NOT NULL REFERENCES assets(asset_id),
            local_uri TEXT NOT NULL,
            kind TEXT NOT NULL CHECK (kind IN ('original', 'display')),
            channel_key TEXT NOT NULL CHECK (channel_key IN ('originals', 'display', 'index', 'inbox')),
            state TEXT NOT NULL DEFAULT 'PENDING',
            attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
            next_retry_at_utc INTEGER,
            last_error TEXT,
            created_at_utc INTEGER NOT NULL,
            updated_at_utc INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE download_queue (
            job_id TEXT PRIMARY KEY,
            asset_id TEXT NOT NULL REFERENCES assets(asset_id),
            chat_id INTEGER NOT NULL,
            message_id INTEGER NOT NULL,
            target_path TEXT NOT NULL,
            expected_sha256 TEXT NOT NULL,
            expected_bytes INTEGER CHECK (expected_bytes IS NULL OR expected_bytes >= 0),
            state TEXT NOT NULL DEFAULT 'PENDING',
            attempt_count INTEGER NOT NULL DEFAULT 0 CHECK (attempt_count >= 0),
            next_retry_at_utc INTEGER,
            last_error TEXT,
            created_at_utc INTEGER NOT NULL,
            updated_at_utc INTEGER NOT NULL
        )
        """.trimIndent(),
        """
        CREATE TABLE journal_meta (
            seq INTEGER PRIMARY KEY AUTOINCREMENT,
            event_type TEXT NOT NULL,
            asset_id TEXT,
            payload_json TEXT,
            recorded_at_utc INTEGER NOT NULL
        )
        """.trimIndent(),
        "CREATE INDEX idx_assets_hidden_taken ON assets(hidden, taken_at_utc)",
        "CREATE INDEX idx_channel_messages_asset ON channel_messages(asset_id)",
        "CREATE INDEX idx_upload_queue_due ON upload_queue(state, next_retry_at_utc)",
        "CREATE INDEX idx_download_queue_due ON download_queue(state, next_retry_at_utc)",
        "CREATE INDEX idx_journal_asset ON journal_meta(asset_id, seq)",
    )

    val TABLE_NAMES: List<String> = listOf(
        "assets", "channel_messages", "upload_queue", "download_queue", "journal_meta",
    )
}
