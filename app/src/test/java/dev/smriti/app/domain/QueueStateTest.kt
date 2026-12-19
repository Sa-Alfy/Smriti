package dev.smriti.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueStateTest {
    @Test
    fun happyPath() {
        val path = listOf(
            QueueState.PENDING, QueueState.HASHING, QueueState.UPLOADING,
            QueueState.VERIFYING, QueueState.DONE,
        )
        path.zipWithNext().forEach { (from, to) ->
            assertTrue("$from -> $to", from.canTransitionTo(to))
        }
    }

    @Test
    fun terminalStatesAreFinal() {
        listOf(QueueState.DONE, QueueState.FAILED_PERMANENT, QueueState.SKIPPED_DUPLICATE)
            .forEach { state ->
                assertTrue(state.isTerminal)
                QueueState.entries.forEach { next ->
                    assertFalse("$state -> $next", state.canTransitionTo(next))
                }
            }
    }

    @Test
    fun retryAndCrashRecovery() {
        assertTrue(QueueState.UPLOADING.canTransitionTo(QueueState.WAITING_RETRY))
        assertTrue(QueueState.WAITING_RETRY.canTransitionTo(QueueState.PENDING))
        assertTrue(QueueState.UPLOADING.canTransitionTo(QueueState.PENDING))
        assertTrue(QueueState.VERIFYING.canTransitionTo(QueueState.QUARANTINED))
        assertFalse(QueueState.PENDING.canTransitionTo(QueueState.DONE))
    }

    @Test
    fun backoffGrowsAndCaps() {
        assertEquals(5_000L, RetryPolicy.backoffMillis(1))
        assertEquals(10_000L, RetryPolicy.backoffMillis(2))
        assertEquals(40_000L, RetryPolicy.backoffMillis(4))
        assertEquals(RetryPolicy.MAX_DELAY_MILLIS, RetryPolicy.backoffMillis(50))
        assertEquals(6_000L, RetryPolicy.backoffMillis(1, jitterMillis = 1_000L))
    }

    @Test
    fun floodWaitObeyedExactly() {
        assertEquals(
            1_000_000L + 42_000L + 500L,
            RetryPolicy.floodWaitRetryAtMillis(1_000_000L, retryAfterSeconds = 42, jitterMillis = 500),
        )
    }

    @Test
    fun giveUpAndSizeCap() {
        assertFalse(RetryPolicy.shouldGiveUp(RetryPolicy.MAX_ATTEMPTS - 1))
        assertTrue(RetryPolicy.shouldGiveUp(RetryPolicy.MAX_ATTEMPTS))
        assertTrue(RetryPolicy.isUploadableSize(RetryPolicy.MAX_DOCUMENT_BYTES))
        assertFalse(RetryPolicy.isUploadableSize(RetryPolicy.MAX_DOCUMENT_BYTES + 1))
    }
}
