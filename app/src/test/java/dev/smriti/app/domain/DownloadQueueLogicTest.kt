package dev.smriti.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DownloadQueueLogicTest {

    @Test
    fun happyPathDownloadTransitions() {
        val path = listOf(
            QueueState.PENDING,
            QueueState.DOWNLOADING,
            QueueState.VERIFYING,
            QueueState.DONE,
        )
        path.zipWithNext().forEach { (from, to) ->
            assertTrue("$from -> $to", from.canTransitionTo(to))
        }
        assertTrue(QueueState.QUARANTINED.canTransitionTo(QueueState.PENDING))
        assertTrue(QueueState.WAITING_RETRY.canTransitionTo(QueueState.PENDING))
    }

    @Test
    fun verifiesAndPromotesValidPartFile() {
        val dir = Files.createTempDirectory("smriti-dl-ok").toFile()
        try {
            val content = "original-photo-bytes".toByteArray()
            val expectedHash = Sha256.hash(content)
            val partFile = File(dir, "photo.jpg.part").apply { writeBytes(content) }
            val finalFile = File(dir, "photo.jpg")
            val quarantineDir = File(dir, "quarantine")

            val outcome = DownloadVerifier.promoteOrQuarantine(
                partFile = partFile,
                finalFile = finalFile,
                quarantineDir = quarantineDir,
                expectedSha256 = expectedHash,
                expectedBytes = content.size.toLong(),
            )

            assertTrue(outcome is PromotionOutcome.Promoted)
            assertTrue(finalFile.isFile)
            assertFalse(partFile.exists())
            assertEquals(expectedHash, Sha256.hash(finalFile.readBytes()))
            assertFalse(quarantineDir.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun quarantinesHashMismatchWithoutOverwritingExistingValidFile() {
        val dir = Files.createTempDirectory("smriti-dl-bad").toFile()
        try {
            val goodBytes = "good-bytes".toByteArray()
            val corruptBytes = "bad!-bytes".toByteArray()
            val expectedHash = Sha256.hash(goodBytes)

            val finalFile = File(dir, "photo.jpg").apply { writeBytes(goodBytes) }
            val partFile = File(dir, "photo.jpg.part").apply { writeBytes(corruptBytes) }
            val quarantineDir = File(dir, "quarantine")

            val outcome = DownloadVerifier.promoteOrQuarantine(
                partFile = partFile,
                finalFile = finalFile,
                quarantineDir = quarantineDir,
                expectedSha256 = expectedHash,
                expectedBytes = goodBytes.size.toLong(),
            )

            assertTrue(outcome is PromotionOutcome.Quarantined)
            val quarantined = outcome as PromotionOutcome.Quarantined
            assertTrue(quarantined.verification is DownloadVerificationResult.HashMismatch)
            assertTrue(quarantined.quarantineFile?.isFile == true)
            assertFalse(partFile.exists())
            // Existing valid copy must stay untouched.
            assertEquals("good-bytes", finalFile.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun quarantinesSizeMismatch() {
        val dir = Files.createTempDirectory("smriti-dl-size").toFile()
        try {
            val expectedBytes = "expected-longer-content".toByteArray()
            val expectedHash = Sha256.hash(expectedBytes)
            val partFile = File(dir, "photo.jpg.part").apply { writeBytes("short".toByteArray()) }
            val finalFile = File(dir, "photo.jpg")
            val quarantineDir = File(dir, "quarantine")

            val outcome = DownloadVerifier.promoteOrQuarantine(
                partFile = partFile,
                finalFile = finalFile,
                quarantineDir = quarantineDir,
                expectedSha256 = expectedHash,
                expectedBytes = expectedBytes.size.toLong(),
            )

            assertTrue(outcome is PromotionOutcome.Quarantined)
            assertTrue((outcome as PromotionOutcome.Quarantined).verification is DownloadVerificationResult.SizeMismatch)
            assertFalse(finalFile.exists())
            assertTrue(outcome.quarantineFile?.isFile == true)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mapsWaitingRetryFloodWaitQuarantinedAndFailedStates() {
        val hash = "a".repeat(64)
        val waitingFlood = DownloadJobSnapshot(
            jobId = "j1",
            state = QueueState.WAITING_RETRY,
            attemptCount = 2,
            nextRetryAtUtc = 2_000L,
            lastError = "420 FLOOD_WAIT_30",
            expectedSha256 = hash,
            expectedBytes = 100L,
            targetPath = "/tmp/a.jpg",
        )
        val beforeDue = DownloadViewStateMapper.fromSnapshot(waitingFlood, nowUtc = 1_500L, localFileExists = false)
            as DownloadViewState.WaitingRetry
        assertTrue(beforeDue.isFloodWait)
        assertFalse(beforeDue.isDue)

        val afterDue = DownloadViewStateMapper.fromSnapshot(waitingFlood, nowUtc = 2_000L, localFileExists = false)
            as DownloadViewState.WaitingRetry
        assertTrue(afterDue.isDue)

        val quarantined = DownloadViewStateMapper.fromSnapshot(
            waitingFlood.copy(state = QueueState.QUARANTINED, attemptCount = 1, lastError = "hash mismatch"),
            nowUtc = 2_000L,
            localFileExists = false,
        ) as DownloadViewState.Quarantined
        assertTrue(quarantined.canRetry)

        val quarantinedExhausted = DownloadViewStateMapper.fromSnapshot(
            waitingFlood.copy(state = QueueState.QUARANTINED, attemptCount = RetryPolicy.MAX_ATTEMPTS),
            nowUtc = 2_000L,
            localFileExists = false,
        ) as DownloadViewState.Quarantined
        assertFalse(quarantinedExhausted.canRetry)

        val failed = DownloadViewStateMapper.fromSnapshot(
            waitingFlood.copy(state = QueueState.FAILED_PERMANENT, lastError = "missing remote"),
            nowUtc = 2_000L,
            localFileExists = false,
        ) as DownloadViewState.FailedPermanent
        assertEquals("missing remote", failed.lastError)

        val doneWithoutFile = DownloadViewStateMapper.fromSnapshot(
            waitingFlood.copy(state = QueueState.DONE),
            nowUtc = 2_000L,
            localFileExists = false,
        )
        assertEquals(DownloadViewState.NotQueued, doneWithoutFile)

        val doneWithFile = DownloadViewStateMapper.fromSnapshot(
            waitingFlood.copy(state = QueueState.DONE),
            nowUtc = 2_000L,
            localFileExists = true,
        ) as DownloadViewState.Ready
        assertEquals("aaaaaaaa", doneWithFile.sha256Prefix)
    }

    @Test
    fun nextFailureTransitionRespectsFloodWaitAndMaxAttempts() {
        val (floodState, floodRetryAt) = DownloadViewStateMapper.nextFailureTransition(
            currentAttempts = 0,
            nowUtc = 10_000L,
            floodWaitSeconds = 42,
            jitterMillis = 250L,
        )
        assertEquals(QueueState.WAITING_RETRY, floodState)
        assertEquals(10_000L + 42_000L + 250L, floodRetryAt)

        val (permanentState, permanentRetryAt) = DownloadViewStateMapper.nextFailureTransition(
            currentAttempts = RetryPolicy.MAX_ATTEMPTS - 1,
            nowUtc = 10_000L,
        )
        assertEquals(QueueState.FAILED_PERMANENT, permanentState)
        assertNull(permanentRetryAt)
    }
}
