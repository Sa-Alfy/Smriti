package dev.smriti.app.data.catalog

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dev.smriti.app.domain.DownloadJobSnapshot
import dev.smriti.app.domain.QueueState
import dev.smriti.app.domain.Sha256

internal data class AssetRecord(
    val assetId: String,
    val sha256: String,
    val byteSize: Long,
    val originalName: String,
    val mimeType: String,
    val takenAtUtc: String?,
    val width: Int?,
    val height: Int?,
    val hidden: Boolean,
)

internal data class UploadJob(
    val jobId: String,
    val idempotencyKey: String,
    val assetId: String,
    val localUri: String,
    val kind: String,
    val channelKey: String,
    val state: QueueState,
    val attemptCount: Int,
    val nextRetryAtUtc: Long?,
    val lastError: String?,
)

internal data class DownloadJob(
    val jobId: String,
    val assetId: String,
    val chatId: Long,
    val messageId: Long,
    val targetPath: String,
    val expectedSha256: String,
    val expectedBytes: Long?,
    val state: QueueState,
    val attemptCount: Int,
    val nextRetryAtUtc: Long?,
    val lastError: String?,
) {
    fun toSnapshot(): DownloadJobSnapshot = DownloadJobSnapshot(
        jobId = jobId,
        state = state,
        attemptCount = attemptCount,
        nextRetryAtUtc = nextRetryAtUtc,
        lastError = lastError,
        expectedSha256 = expectedSha256,
        expectedBytes = expectedBytes,
        targetPath = targetPath,
    )
}

internal data class ChannelMessageRef(
    val assetId: String,
    val channelKey: String,
    val chatId: Long,
    val messageId: Long,
    val kind: String,
)

/**
 * Local SQLite catalog (DESIGN.md §7). Derived state only: canonical copies
 * live on Home PC + MEGA, and this DB can be rebuilt from `vault-index`
 * snapshots and caption manifests.
 */
internal class CatalogDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    CatalogSchema.DB_NAME,
    null,
    CatalogSchema.VERSION,
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        CatalogSchema.CREATE_STATEMENTS.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Forward-only migrations land here as the schema grows. Refuse a
        // silent destructive upgrade: catalog loss must be an explicit,
        // snapshot-first decision, never a side effect.
        error("No catalog migration path from v$oldVersion to v$newVersion yet")
    }

    /** Inserts an asset, or returns the existing row when [AssetRecord.sha256] is known (dedupe gate). */
    fun upsertAsset(asset: AssetRecord, nowUtc: Long): AssetRecord {
        require(Sha256.isValid(asset.sha256)) { "sha256 must be 64 lowercase hex chars" }
        findAssetBySha256(asset.sha256)?.let { return it }
        val values = ContentValues().apply {
            put("asset_id", asset.assetId)
            put("sha256", asset.sha256)
            put("byte_size", asset.byteSize)
            put("original_name", asset.originalName)
            put("mime_type", asset.mimeType)
            put("taken_at_utc", asset.takenAtUtc)
            put("width", asset.width)
            put("height", asset.height)
            put("hidden", if (asset.hidden) 1 else 0)
            put("created_at_utc", nowUtc)
            put("updated_at_utc", nowUtc)
        }
        writableDatabase.insertWithOnConflict(
            "assets", null, values, SQLiteDatabase.CONFLICT_IGNORE,
        )
        return findAssetBySha256(asset.sha256) ?: asset
    }

    fun findAssetBySha256(sha256: String): AssetRecord? =
        readableDatabase.query(
            "assets", null, "sha256 = ?", arrayOf(sha256), null, null, null, "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toAsset() else null }

    fun findAssetById(assetId: String): AssetRecord? =
        readableDatabase.query(
            "assets", null, "asset_id = ?", arrayOf(assetId), null, null, null, "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toAsset() else null }

    /** Non-hidden catalog assets ordered newest-first for gallery display. */
    fun listVisibleAssets(limit: Int = 200): List<AssetRecord> =
        searchVisibleAssets("", limit)

    /**
     * Real SQLite search over non-hidden catalog assets (name, date, mime type,
     * and SHA-256 prefix for hex tokens).
     */
    fun searchVisibleAssets(query: String, limit: Int = 200): List<AssetRecord> {
        val safeLimit = limit.coerceAtLeast(1)
        val compiled = CatalogSearchQuery.build(query)
        val rows = ArrayList<AssetRecord>()
        readableDatabase.query(
            "assets",
            null,
            compiled.selection,
            compiled.selectionArgs,
            null,
            null,
            compiled.orderBy,
            safeLimit.toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(cursor.toAsset())
            }
        }
        return rows
    }

    /** Returns ordered visible asset IDs matching [query] for one-by-one viewer navigation. */
    fun listVisibleAssetIds(query: String = "", limit: Int = 1_000): List<String> {
        val safeLimit = limit.coerceAtLeast(1)
        val compiled = CatalogSearchQuery.build(query)
        val ids = ArrayList<String>()
        readableDatabase.query(
            "assets",
            arrayOf("asset_id"),
            compiled.selection,
            compiled.selectionArgs,
            null,
            null,
            compiled.orderBy,
            safeLimit.toString(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getString(0))
            }
        }
        return ids
    }

    fun findChannelMessage(
        assetId: String,
        channelKey: String,
        kind: String,
    ): ChannelMessageRef? = readableDatabase.query(
        "channel_messages",
        arrayOf("asset_id", "channel_key", "chat_id", "message_id", "kind"),
        "asset_id = ? AND channel_key = ? AND kind = ?",
        arrayOf(assetId, channelKey, kind),
        null,
        null,
        null,
        "1",
    ).use { cursor ->
        if (!cursor.moveToFirst()) null else ChannelMessageRef(
            assetId = cursor.getString(0),
            channelKey = cursor.getString(1),
            chatId = cursor.getLong(2),
            messageId = cursor.getLong(3),
            kind = cursor.getString(4),
        )
    }

    fun hasVerifiedOriginal(assetId: String): Boolean =
        readableDatabase.query(
            "channel_messages", arrayOf("id"),
            "asset_id = ? AND channel_key = 'originals' AND kind = 'original'",
            arrayOf(assetId), null, null, null, "1",
        ).use { it.moveToFirst() }

    fun recordChannelMessage(
        assetId: String,
        channelKey: String,
        chatId: Long,
        messageId: Long,
        kind: String,
        manifestVersion: Int,
        captionRaw: String?,
        postedAtUtc: Long,
    ) {
        val values = ContentValues().apply {
            put("asset_id", assetId)
            put("channel_key", channelKey)
            put("chat_id", chatId)
            put("message_id", messageId)
            put("kind", kind)
            put("manifest_version", manifestVersion)
            put("caption_raw", captionRaw)
            put("posted_at_utc", postedAtUtc)
        }
        writableDatabase.insertWithOnConflict(
            "channel_messages", null, values, SQLiteDatabase.CONFLICT_IGNORE,
        )
    }

    /**
     * Enqueues an upload job. Returns false when a job with the same
     * deterministic idempotency key already exists (repeated import/retry).
     */
    fun enqueueUpload(
        jobId: String,
        assetSha256: String,
        assetId: String,
        localUri: String,
        kind: String,
        channelKey: String,
        nowUtc: Long,
    ): Boolean {
        val values = ContentValues().apply {
            put("job_id", jobId)
            put("idempotency_key", Sha256.idempotencyKey(assetSha256, kind, channelKey))
            put("asset_id", assetId)
            put("local_uri", localUri)
            put("kind", kind)
            put("channel_key", channelKey)
            put("state", QueueState.PENDING.name)
            put("attempt_count", 0)
            put("created_at_utc", nowUtc)
            put("updated_at_utc", nowUtc)
        }
        val rowId = writableDatabase.insertWithOnConflict(
            "upload_queue", null, values, SQLiteDatabase.CONFLICT_IGNORE,
        )
        return rowId != -1L
    }

    /** Oldest due job: PENDING, or WAITING_RETRY whose backoff has elapsed. */
    fun nextDueUpload(nowUtc: Long): UploadJob? =
        readableDatabase.query(
            "upload_queue", null,
            "state = 'PENDING' OR (state = 'WAITING_RETRY' AND " +
                "(next_retry_at_utc IS NULL OR next_retry_at_utc <= ?))",
            arrayOf(nowUtc.toString()), null, null, "updated_at_utc ASC", "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toUploadJob() else null }

    /**
     * Persists a queue transition. Illegal transitions throw, so a bug can
     * never silently move a job backwards past a verified state.
     */
    fun transitionUpload(
        jobId: String,
        to: QueueState,
        nowUtc: Long,
        lastError: String? = null,
        nextRetryAtUtc: Long? = null,
    ) {
        val db = writableDatabase
        val current = db.query(
            "upload_queue", arrayOf("state", "attempt_count"),
            "job_id = ?", arrayOf(jobId), null, null, null, "1",
        ).use { cursor ->
            check(cursor.moveToFirst()) { "unknown upload job: $jobId" }
            QueueState.fromName(cursor.getString(0)) to cursor.getInt(1)
        }
        check(current.first.canTransitionTo(to)) {
            "illegal upload transition ${current.first} -> $to"
        }
        val values = ContentValues().apply {
            put("state", to.name)
            put("updated_at_utc", nowUtc)
            put("last_error", lastError)
            put("next_retry_at_utc", if (to == QueueState.WAITING_RETRY) nextRetryAtUtc else null)
            if (to == QueueState.WAITING_RETRY) put("attempt_count", current.second + 1)
        }
        db.update("upload_queue", values, "job_id = ?", arrayOf(jobId))
    }

    /** Crash recovery: in-flight jobs restart cleanly from PENDING. */
    fun resetInFlightUploads(nowUtc: Long): Int {
        val values = ContentValues().apply {
            put("state", QueueState.PENDING.name)
            put("updated_at_utc", nowUtc)
        }
        return writableDatabase.update(
            "upload_queue", values,
            "state IN ('HASHING', 'UPLOADING', 'VERIFYING')", null,
        )
    }

    /**
     * Enqueues a single-asset download job. Returns false if an active or
     * already-completed job exists for the same [assetId] and [targetPath].
     */
    fun enqueueDownload(
        jobId: String,
        assetId: String,
        chatId: Long,
        messageId: Long,
        targetPath: String,
        expectedSha256: String,
        expectedBytes: Long?,
        nowUtc: Long,
    ): Boolean {
        require(Sha256.isValid(expectedSha256)) { "expectedSha256 must be 64 lowercase hex chars" }
        val existingActive = readableDatabase.query(
            "download_queue",
            arrayOf("job_id"),
            "asset_id = ? AND target_path = ? AND state IN ('PENDING', 'DOWNLOADING', 'VERIFYING', 'WAITING_RETRY', 'DONE')",
            arrayOf(assetId, targetPath),
            null,
            null,
            "updated_at_utc DESC",
            "1",
        ).use { it.moveToFirst() }
        if (existingActive) return false

        val values = ContentValues().apply {
            put("job_id", jobId)
            put("asset_id", assetId)
            put("chat_id", chatId)
            put("message_id", messageId)
            put("target_path", targetPath)
            put("expected_sha256", expectedSha256)
            put("expected_bytes", expectedBytes)
            put("state", QueueState.PENDING.name)
            put("attempt_count", 0)
            put("created_at_utc", nowUtc)
            put("updated_at_utc", nowUtc)
        }
        val rowId = writableDatabase.insertWithOnConflict(
            "download_queue", null, values, SQLiteDatabase.CONFLICT_IGNORE,
        )
        return rowId != -1L
    }

    fun findLatestDownloadForAsset(assetId: String): DownloadJob? =
        readableDatabase.query(
            "download_queue",
            null,
            "asset_id = ?",
            arrayOf(assetId),
            null,
            null,
            "updated_at_utc DESC, rowid DESC",
            "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toDownloadJob() else null }

    /** Oldest due download job: PENDING, or WAITING_RETRY whose backoff has elapsed. */
    fun nextDueDownload(nowUtc: Long): DownloadJob? =
        readableDatabase.query(
            "download_queue", null,
            "state = 'PENDING' OR (state = 'WAITING_RETRY' AND " +
                "(next_retry_at_utc IS NULL OR next_retry_at_utc <= ?))",
            arrayOf(nowUtc.toString()), null, null, "updated_at_utc ASC", "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toDownloadJob() else null }

    /**
     * Persists a download queue transition. Illegal transitions throw.
     */
    fun transitionDownload(
        jobId: String,
        to: QueueState,
        nowUtc: Long,
        lastError: String? = null,
        nextRetryAtUtc: Long? = null,
    ) {
        val db = writableDatabase
        val current = db.query(
            "download_queue", arrayOf("state", "attempt_count"),
            "job_id = ?", arrayOf(jobId), null, null, null, "1",
        ).use { cursor ->
            check(cursor.moveToFirst()) { "unknown download job: $jobId" }
            QueueState.fromName(cursor.getString(0)) to cursor.getInt(1)
        }
        check(current.first.canTransitionTo(to)) {
            "illegal download transition ${current.first} -> $to"
        }
        val values = ContentValues().apply {
            put("state", to.name)
            put("updated_at_utc", nowUtc)
            put("last_error", lastError)
            put("next_retry_at_utc", if (to == QueueState.WAITING_RETRY) nextRetryAtUtc else null)
            if (to == QueueState.WAITING_RETRY || to == QueueState.QUARANTINED) {
                put("attempt_count", current.second + 1)
            }
        }
        db.update("download_queue", values, "job_id = ?", arrayOf(jobId))
    }

    /** Crash recovery: in-flight download jobs restart cleanly from PENDING. */
    fun resetInFlightDownloads(nowUtc: Long): Int {
        val values = ContentValues().apply {
            put("state", QueueState.PENDING.name)
            put("updated_at_utc", nowUtc)
        }
        return writableDatabase.update(
            "download_queue", values,
            "state IN ('DOWNLOADING', 'VERIFYING')", null,
        )
    }

    fun appendJournal(eventType: String, assetId: String?, payloadJson: String?, nowUtc: Long) {
        val values = ContentValues().apply {
            put("event_type", eventType)
            put("asset_id", assetId)
            put("payload_json", payloadJson)
            put("recorded_at_utc", nowUtc)
        }
        writableDatabase.insertOrThrow("journal_meta", null, values)
    }

    private fun Cursor.toAsset(): AssetRecord = AssetRecord(
        assetId = getString(getColumnIndexOrThrow("asset_id")),
        sha256 = getString(getColumnIndexOrThrow("sha256")),
        byteSize = getLong(getColumnIndexOrThrow("byte_size")),
        originalName = getString(getColumnIndexOrThrow("original_name")),
        mimeType = getString(getColumnIndexOrThrow("mime_type")),
        takenAtUtc = getStringOrNull("taken_at_utc"),
        width = getIntOrNull("width"),
        height = getIntOrNull("height"),
        hidden = getInt(getColumnIndexOrThrow("hidden")) != 0,
    )

    private fun Cursor.toUploadJob(): UploadJob = UploadJob(
        jobId = getString(getColumnIndexOrThrow("job_id")),
        idempotencyKey = getString(getColumnIndexOrThrow("idempotency_key")),
        assetId = getString(getColumnIndexOrThrow("asset_id")),
        localUri = getString(getColumnIndexOrThrow("local_uri")),
        kind = getString(getColumnIndexOrThrow("kind")),
        channelKey = getString(getColumnIndexOrThrow("channel_key")),
        state = QueueState.fromName(getString(getColumnIndexOrThrow("state"))),
        attemptCount = getInt(getColumnIndexOrThrow("attempt_count")),
        nextRetryAtUtc = getLongOrNull("next_retry_at_utc"),
        lastError = getStringOrNull("last_error"),
    )

    private fun Cursor.toDownloadJob(): DownloadJob = DownloadJob(
        jobId = getString(getColumnIndexOrThrow("job_id")),
        assetId = getString(getColumnIndexOrThrow("asset_id")),
        chatId = getLong(getColumnIndexOrThrow("chat_id")),
        messageId = getLong(getColumnIndexOrThrow("message_id")),
        targetPath = getString(getColumnIndexOrThrow("target_path")),
        expectedSha256 = getString(getColumnIndexOrThrow("expected_sha256")),
        expectedBytes = getLongOrNull("expected_bytes"),
        state = QueueState.fromName(getString(getColumnIndexOrThrow("state"))),
        attemptCount = getInt(getColumnIndexOrThrow("attempt_count")),
        nextRetryAtUtc = getLongOrNull("next_retry_at_utc"),
        lastError = getStringOrNull("last_error"),
    )

    private fun Cursor.getStringOrNull(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun Cursor.getIntOrNull(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun Cursor.getLongOrNull(column: String): Long? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getLong(index)
    }
}
