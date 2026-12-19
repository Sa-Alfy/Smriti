package dev.smriti.app.domain

import dev.smriti.app.data.telegram.FloodWaitPolicy

/**
 * Durable transfer queue states (DESIGN.md §8).
 * State is persisted in SQLite before every transition; this object only
 * decides which transitions are legal and when a retry becomes due.
 */
internal enum class QueueState {
    PENDING,
    HASHING,
    UPLOADING,
    DOWNLOADING,
    VERIFYING,
    WAITING_RETRY,
    DONE,
    QUARANTINED,
    FAILED_PERMANENT,
    SKIPPED_DUPLICATE,
    ;

    val isTerminal: Boolean
        get() = this == DONE || this == FAILED_PERMANENT || this == SKIPPED_DUPLICATE

    fun canTransitionTo(next: QueueState): Boolean = next in ALLOWED.getValue(this)

    companion object {
        private val ALLOWED: Map<QueueState, Set<QueueState>> = mapOf(
            PENDING to setOf(HASHING, UPLOADING, DOWNLOADING, SKIPPED_DUPLICATE, FAILED_PERMANENT),
            HASHING to setOf(PENDING, UPLOADING, WAITING_RETRY, SKIPPED_DUPLICATE, FAILED_PERMANENT),
            // PENDING again = clean restart after crash/interruption, no duplicate:
            // the idempotency key and channel-message check gate re-upload.
            UPLOADING to setOf(PENDING, VERIFYING, WAITING_RETRY, FAILED_PERMANENT),
            DOWNLOADING to setOf(PENDING, VERIFYING, WAITING_RETRY, FAILED_PERMANENT),
            VERIFYING to setOf(DONE, WAITING_RETRY, QUARANTINED, FAILED_PERMANENT),
            WAITING_RETRY to setOf(PENDING, FAILED_PERMANENT),
            // Quarantined downloads may be retried from the vault / canonical copy.
            QUARANTINED to setOf(PENDING, FAILED_PERMANENT),
            DONE to emptySet(),
            FAILED_PERMANENT to emptySet(),
            SKIPPED_DUPLICATE to emptySet(),
        )

        fun fromName(name: String): QueueState =
            entries.firstOrNull { it.name == name }
                ?: error("unknown queue state: $name")
    }
}

/** Retry/backoff decisions. Jitter is injected so tests stay deterministic. */
internal object RetryPolicy {
    const val MAX_ATTEMPTS = 5
    const val BASE_DELAY_MILLIS = 5_000L
    const val MAX_DELAY_MILLIS = 300_000L
    /** Telegram single-document cap for a standard account (DESIGN.md §5). */
    const val MAX_DOCUMENT_BYTES = 2_000_000_000L

    /** Exponential backoff for transient errors: 5s, 10s, 20s, 40s, … capped. */
    fun backoffMillis(attemptCount: Int, jitterMillis: Long = 0L): Long {
        val attempt = attemptCount.coerceAtLeast(1)
        val shift = (attempt - 1).coerceAtMost(10)
        val delay = (BASE_DELAY_MILLIS shl shift).coerceAtMost(MAX_DELAY_MILLIS)
        return delay + jitterMillis.coerceAtLeast(0L)
    }

    fun nextRetryAtMillis(nowMillis: Long, attemptCount: Int, jitterMillis: Long = 0L): Long =
        nowMillis + backoffMillis(attemptCount, jitterMillis)

    /** FLOOD_WAIT: obey the exact server wait (+ jitter), never busy-retry. */
    fun floodWaitRetryAtMillis(nowMillis: Long, retryAfterSeconds: Long, jitterMillis: Long = 0L): Long =
        FloodWaitPolicy.nextRetryAtMillis(nowMillis, retryAfterSeconds, jitterMillis)

    fun shouldGiveUp(attemptCount: Int): Boolean = attemptCount >= MAX_ATTEMPTS

    fun isUploadableSize(byteSize: Long): Boolean = byteSize in 0..MAX_DOCUMENT_BYTES
}
