package dev.smriti.app.domain

import java.util.Locale

/** Transfer direction for queue dispatch/resume decisions. */
internal enum class TransferKind {
    UPLOAD,
    DOWNLOAD,
}

/**
 * Pure snapshot of an upload or download queue row (DESIGN.md §8).
 *
 * Persisted in SQLite before every transition; this policy never performs I/O
 * or network calls and can be fully unit-tested offline.
 */
internal data class QueuedTransfer(
    val jobId: String,
    val idempotencyKey: String,
    val kind: TransferKind,
    val state: QueueState,
    val attemptCount: Int,
    val nextRetryAtUtc: Long?,
    val lastError: String? = null,
    val createdAtUtc: Long = 0L,
) {
    init {
        require(jobId.isNotBlank()) { "jobId must not be blank" }
        require(idempotencyKey.isNotBlank()) { "idempotencyKey must not be blank" }
        require(attemptCount >= 0) { "attemptCount must be >= 0" }
    }
}

/** Outcome of selecting the next transfer to dispatch. */
internal sealed interface DispatchDecision {
    /** Safe to dispatch [job] now. */
    data class Dispatch(val job: QueuedTransfer) : DispatchDecision

    /**
     * Dispatch is paused until [untilUtc] (exact `FLOOD_WAIT` + bounded jitter).
     * Callers must wait instead of busy-retrying.
     */
    data class Paused(val untilUtc: Long, val reason: String) : DispatchDecision

    /** Skipped because [idempotencyKey] is already in flight or completed. */
    data class SkipDuplicate(val jobId: String, val idempotencyKey: String) : DispatchDecision

    /** No eligible due job right now. */
    data object Idle : DispatchDecision
}

/** Result of crash/interrupt recovery over persisted queue rows. */
internal data class RecoveryReport(
    val jobs: List<QueuedTransfer>,
    val recoveredJobIds: List<String>,
    val activeFloodWaitUntilUtc: Long?,
    val terminalCount: Int,
)

/** Updated queue fields after recording a `FLOOD_WAIT` directive. */
internal data class FloodWaitTransition(
    val state: QueueState,
    val attemptCount: Int,
    val nextRetryAtUtc: Long?,
    val lastError: String,
)

/**
 * Pure transfer dispatch, crash-recovery, and `FLOOD_WAIT` backoff policy
 * building on [QueueState] and [RetryPolicy] (DESIGN.md §8, Phase 1 M6 prep).
 */
internal object TransferDispatchPolicy {
    /** Default upper bound for random jitter added on top of server `FLOOD_WAIT`. */
    const val DEFAULT_MAX_JITTER_MILLIS = 15_000L

    private val IN_FLIGHT_STATES = setOf(
        QueueState.HASHING,
        QueueState.UPLOADING,
        QueueState.DOWNLOADING,
        QueueState.VERIFYING,
    )

    /** Clamps jitter to `[0, maxJitterMillis]` so backoff stays bounded and deterministic. */
    fun boundedJitterMillis(
        rawJitterMillis: Long,
        maxJitterMillis: Long = DEFAULT_MAX_JITTER_MILLIS,
    ): Long {
        val safeMax = maxJitterMillis.coerceAtLeast(0L)
        return rawJitterMillis.coerceIn(0L, safeMax)
    }

    /** Computes `next_retry_at_utc` for a `FLOOD_WAIT`: exact wait + bounded jitter. */
    fun floodWaitRetryAtUtc(
        nowUtc: Long,
        retryAfterSeconds: Long,
        rawJitterMillis: Long = 0L,
        maxJitterMillis: Long = DEFAULT_MAX_JITTER_MILLIS,
    ): Long = RetryPolicy.floodWaitRetryAtMillis(
        nowMillis = nowUtc,
        retryAfterSeconds = retryAfterSeconds,
        jitterMillis = boundedJitterMillis(rawJitterMillis, maxJitterMillis),
    )

    /** Returns true when [lastError] indicates a Telegram `FLOOD_WAIT` response. */
    fun isFloodWaitError(lastError: String?): Boolean =
        lastError?.uppercase(Locale.ROOT)?.contains("FLOOD_WAIT") == true

    /**
     * Records a `FLOOD_WAIT` failure for [job]. Respects [RetryPolicy.MAX_ATTEMPTS]
     * and never schedules a retry earlier than the exact server delay.
     */
    fun onFloodWait(
        job: QueuedTransfer,
        nowUtc: Long,
        retryAfterSeconds: Long,
        rawJitterMillis: Long = 0L,
        maxJitterMillis: Long = DEFAULT_MAX_JITTER_MILLIS,
    ): FloodWaitTransition {
        val safeWaitSeconds = retryAfterSeconds.coerceAtLeast(0L)
        val nextAttempt = job.attemptCount + 1
        val errorLabel = "FLOOD_WAIT_$safeWaitSeconds"
        if (RetryPolicy.shouldGiveUp(nextAttempt)) {
            return FloodWaitTransition(
                state = QueueState.FAILED_PERMANENT,
                attemptCount = nextAttempt,
                nextRetryAtUtc = null,
                lastError = errorLabel,
            )
        }
        val retryAt = floodWaitRetryAtUtc(nowUtc, safeWaitSeconds, rawJitterMillis, maxJitterMillis)
        return FloodWaitTransition(
            state = QueueState.WAITING_RETRY,
            attemptCount = nextAttempt,
            nextRetryAtUtc = retryAt,
            lastError = errorLabel,
        )
    }

    /**
     * Recovers queue rows after an app kill or network interruption.
     *
     * In-flight states (`HASHING`, `UPLOADING`, `DOWNLOADING`, `VERIFYING`) reset
     * to `PENDING` while preserving `idempotencyKey` and `attemptCount`.
     * `WAITING_RETRY` rows keep their persisted `nextRetryAtUtc` so `FLOOD_WAIT`
     * pauses are never lost across restarts.
     */
    fun recoverInterrupted(
        jobs: List<QueuedTransfer>,
        nowUtc: Long,
    ): RecoveryReport {
        val recoveredIds = mutableListOf<String>()
        var terminalCount = 0
        var latestFloodWait: Long? = null

        val updated = jobs.map { job ->
            when {
                job.state in IN_FLIGHT_STATES -> {
                    recoveredIds.add(job.jobId)
                    job.copy(state = QueueState.PENDING)
                }
                job.state == QueueState.WAITING_RETRY -> {
                    val retryAt = job.nextRetryAtUtc
                    if (isFloodWaitError(job.lastError) && retryAt != null && retryAt > nowUtc) {
                        latestFloodWait = maxOf(latestFloodWait ?: retryAt, retryAt)
                    }
                    job
                }
                job.state.isTerminal -> {
                    terminalCount++
                    job
                }
                else -> job
            }
        }

        return RecoveryReport(
            jobs = updated,
            recoveredJobIds = recoveredIds,
            activeFloodWaitUntilUtc = latestFloodWait,
            terminalCount = terminalCount,
        )
    }

    /**
     * Picks the next job safe to dispatch at [nowUtc].
     *
     * Guarantees:
     * 1. Active `FLOOD_WAIT` pauses dispatch until `next_retry_at_utc` (no busy-retry).
     * 2. Idempotency prevents duplicate dispatch if [QueuedTransfer.idempotencyKey]
     *    is already in [completedOrInFlightKeys] or already `DONE`/`SKIPPED_DUPLICATE`.
     * 3. Among eligible `PENDING` and due `WAITING_RETRY` jobs, oldest `createdAtUtc` wins.
     */
    fun selectNext(
        jobs: List<QueuedTransfer>,
        nowUtc: Long,
        completedOrInFlightKeys: Set<String> = emptySet(),
    ): DispatchDecision {
        val activeFloodWait = jobs
            .asSequence()
            .filter {
                it.state == QueueState.WAITING_RETRY &&
                    isFloodWaitError(it.lastError) &&
                    it.nextRetryAtUtc != null &&
                    it.nextRetryAtUtc > nowUtc
            }
            .maxByOrNull { it.nextRetryAtUtc!! }

        if (activeFloodWait != null) {
            return DispatchDecision.Paused(
                untilUtc = activeFloodWait.nextRetryAtUtc!!,
                reason = activeFloodWait.lastError ?: "FLOOD_WAIT",
            )
        }

        val knownKeys = buildSet {
            addAll(completedOrInFlightKeys)
            for (job in jobs) {
                if (job.state == QueueState.DONE || job.state == QueueState.SKIPPED_DUPLICATE) {
                    add(job.idempotencyKey)
                }
            }
        }

        val candidates = jobs
            .filter { job ->
                when (job.state) {
                    QueueState.PENDING -> true
                    QueueState.WAITING_RETRY -> job.nextRetryAtUtc == null || job.nextRetryAtUtc <= nowUtc
                    else -> false
                }
            }
            .sortedWith(compareBy<QueuedTransfer> { it.createdAtUtc }.thenBy { it.jobId })

        for (candidate in candidates) {
            if (candidate.idempotencyKey in knownKeys) {
                return DispatchDecision.SkipDuplicate(
                    jobId = candidate.jobId,
                    idempotencyKey = candidate.idempotencyKey,
                )
            }
            return DispatchDecision.Dispatch(candidate)
        }

        return DispatchDecision.Idle
    }
}
