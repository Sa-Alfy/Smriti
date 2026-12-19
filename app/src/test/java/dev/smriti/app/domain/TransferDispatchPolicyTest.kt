package dev.smriti.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferDispatchPolicyTest {

    private fun job(
        id: String,
        key: String = "key-$id",
        kind: TransferKind = TransferKind.UPLOAD,
        state: QueueState = QueueState.PENDING,
        attempts: Int = 0,
        nextRetryAtUtc: Long? = null,
        lastError: String? = null,
        createdAtUtc: Long = 100L,
    ) = QueuedTransfer(
        jobId = id,
        idempotencyKey = key,
        kind = kind,
        state = state,
        attemptCount = attempts,
        nextRetryAtUtc = nextRetryAtUtc,
        lastError = lastError,
        createdAtUtc = createdAtUtc,
    )

    @Test
    fun boundedJitterClampsNegativeAndExcessValues() {
        assertEquals(0L, TransferDispatchPolicy.boundedJitterMillis(-500L))
        assertEquals(4_200L, TransferDispatchPolicy.boundedJitterMillis(4_200L))
        assertEquals(
            TransferDispatchPolicy.DEFAULT_MAX_JITTER_MILLIS,
            TransferDispatchPolicy.boundedJitterMillis(99_000L),
        )
    }

    @Test
    fun floodWaitTransitionObeysExactDelayPlusBoundedJitter() {
        val t0 = 1_700_000_000_000L
        val target = job(id = "u1", state = QueueState.UPLOADING, attempts = 1)

        val transition = TransferDispatchPolicy.onFloodWait(
            job = target,
            nowUtc = t0,
            retryAfterSeconds = 30L,
            rawJitterMillis = 25_000L, // exceeds default 15s cap
        )

        assertEquals(QueueState.WAITING_RETRY, transition.state)
        assertEquals(2, transition.attemptCount)
        assertEquals(t0 + 30_000L + TransferDispatchPolicy.DEFAULT_MAX_JITTER_MILLIS, transition.nextRetryAtUtc)
        assertEquals("FLOOD_WAIT_30", transition.lastError)
    }

    @Test
    fun floodWaitExhaustingMaxAttemptsMovesToFailedPermanent() {
        val target = job(id = "u1", state = QueueState.UPLOADING, attempts = RetryPolicy.MAX_ATTEMPTS - 1)

        val transition = TransferDispatchPolicy.onFloodWait(
            job = target,
            nowUtc = 1_000L,
            retryAfterSeconds = 60L,
        )

        assertEquals(QueueState.FAILED_PERMANENT, transition.state)
        assertEquals(RetryPolicy.MAX_ATTEMPTS, transition.attemptCount)
        assertNull(transition.nextRetryAtUtc)
        assertEquals("FLOOD_WAIT_60", transition.lastError)
    }

    @Test
    fun selectNextPausesAllDispatchUntilFloodWaitExpires() {
        val t0 = 10_000L
        val resumeAt = t0 + 32_000L
        val jobs = listOf(
            job(
                id = "u1",
                state = QueueState.WAITING_RETRY,
                attempts = 1,
                nextRetryAtUtc = resumeAt,
                lastError = "FLOOD_WAIT_30",
                createdAtUtc = 1L,
            ),
            job(id = "u2", state = QueueState.PENDING, createdAtUtc = 2L),
        )

        val pausedBefore = TransferDispatchPolicy.selectNext(jobs, nowUtc = t0 + 1_000L)
        assertEquals(DispatchDecision.Paused(resumeAt, "FLOOD_WAIT_30"), pausedBefore)

        val pausedOneMsBefore = TransferDispatchPolicy.selectNext(jobs, nowUtc = resumeAt - 1L)
        assertEquals(DispatchDecision.Paused(resumeAt, "FLOOD_WAIT_30"), pausedOneMsBefore)

        val resumed = TransferDispatchPolicy.selectNext(jobs, nowUtc = resumeAt)
        assertEquals(DispatchDecision.Dispatch(jobs.first()), resumed)
    }

    @Test
    fun recoverInterruptedResetsInFlightAndPreservesFloodWaitAndTerminalRows() {
        val now = 5_000L
        val floodWaitUntil = 25_000L
        val jobs = listOf(
            job(id = "h1", state = QueueState.HASHING),
            job(id = "u1", state = QueueState.UPLOADING, attempts = 2),
            job(id = "d1", kind = TransferKind.DOWNLOAD, state = QueueState.DOWNLOADING),
            job(id = "v1", kind = TransferKind.DOWNLOAD, state = QueueState.VERIFYING),
            job(
                id = "w1",
                state = QueueState.WAITING_RETRY,
                attempts = 1,
                nextRetryAtUtc = floodWaitUntil,
                lastError = "FLOOD_WAIT_20",
            ),
            job(id = "done1", state = QueueState.DONE),
            job(id = "fail1", state = QueueState.FAILED_PERMANENT),
        )

        val report = TransferDispatchPolicy.recoverInterrupted(jobs, nowUtc = now)

        assertEquals(listOf("h1", "u1", "d1", "v1"), report.recoveredJobIds)
        assertEquals(floodWaitUntil, report.activeFloodWaitUntilUtc)
        assertEquals(2, report.terminalCount)

        val byId = report.jobs.associateBy { it.jobId }
        assertEquals(QueueState.PENDING, byId.getValue("h1").state)
        assertEquals(QueueState.PENDING, byId.getValue("u1").state)
        assertEquals(2, byId.getValue("u1").attemptCount)
        assertEquals("key-u1", byId.getValue("u1").idempotencyKey)
        assertEquals(QueueState.PENDING, byId.getValue("d1").state)
        assertEquals(QueueState.PENDING, byId.getValue("v1").state)
        assertEquals(QueueState.WAITING_RETRY, byId.getValue("w1").state)
        assertEquals(floodWaitUntil, byId.getValue("w1").nextRetryAtUtc)
        assertEquals(QueueState.DONE, byId.getValue("done1").state)
        assertEquals(QueueState.FAILED_PERMANENT, byId.getValue("fail1").state)
    }

    @Test
    fun idempotencyPreventsDuplicateDispatchAfterInterrupt() {
        val jobs = listOf(
            job(id = "u1", key = "idem-a", state = QueueState.PENDING, createdAtUtc = 1L),
            job(id = "u2", key = "idem-a", state = QueueState.DONE, createdAtUtc = 0L),
        )

        val decision = TransferDispatchPolicy.selectNext(jobs, nowUtc = 1_000L)
        assertEquals(DispatchDecision.SkipDuplicate("u1", "idem-a"), decision)

        val externalKeyDecision = TransferDispatchPolicy.selectNext(
            jobs = listOf(job(id = "u3", key = "idem-b", state = QueueState.PENDING)),
            nowUtc = 1_000L,
            completedOrInFlightKeys = setOf("idem-b"),
        )
        assertEquals(DispatchDecision.SkipDuplicate("u3", "idem-b"), externalKeyDecision)
    }

    @Test
    fun selectNextReturnsIdleWhenNoJobsAreDue() {
        val jobs = listOf(
            job(id = "done1", state = QueueState.DONE),
            job(id = "retry1", state = QueueState.WAITING_RETRY, nextRetryAtUtc = 9_999L, lastError = "IO_TIMEOUT"),
        )

        assertEquals(DispatchDecision.Idle, TransferDispatchPolicy.selectNext(jobs, nowUtc = 1_000L))
        assertTrue(TransferDispatchPolicy.selectNext(emptyList(), nowUtc = 1_000L) is DispatchDecision.Idle)
    }

    @Test
    fun selectNextDispatchesOldestDueJobFirst() {
        val newer = job(id = "u2", state = QueueState.PENDING, createdAtUtc = 200L)
        val older = job(id = "u1", state = QueueState.PENDING, createdAtUtc = 100L)

        val decision = TransferDispatchPolicy.selectNext(listOf(newer, older), nowUtc = 1_000L)
        assertEquals(DispatchDecision.Dispatch(older), decision)
    }
}
