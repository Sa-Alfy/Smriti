package dev.smriti.app.data.catalog

/**
 * Placeholder for the local SQLite catalog, append-only journal, and snapshot layer
 * described in `docs/DESIGN.md`.
 *
 * Planned responsibilities:
 * - Tables: `assets`, `channel_messages`, `upload_queue`, `download_queue`, `journal_meta`
 *   (plus read-only `faces`/`people` tables in a later phase)
 * - Forward-only schema migrations (`PRAGMA user_version`) with pre-migration snapshots
 * - Catalog rebuild from `vault-index` snapshots and channel caption manifests
 *
 * No implementation in the Phase 1 scaffold.
 */
internal object CatalogPlaceholder
