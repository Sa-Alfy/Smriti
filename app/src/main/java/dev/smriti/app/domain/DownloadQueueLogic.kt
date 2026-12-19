package dev.smriti.app.domain

import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Result of verifying a staged `.part` download against manifest integrity
 * metadata (DESIGN.md §6).
 */
internal sealed interface DownloadVerificationResult {
    data class Verified(
        val sha256: String,
        val byteSize: Long,
    ) : DownloadVerificationResult

    data class HashMismatch(
        val expectedSha256: String,
        val observedSha256: String,
        val observedBytes: Long,
    ) : DownloadVerificationResult

    data class SizeMismatch(
        val expectedBytes: Long,
        val observedBytes: Long,
    ) : DownloadVerificationResult
}

/**
 * Outcome of promoting a verified `.part` file or quarantining a corrupt one.
 */
internal sealed interface PromotionOutcome {
    data class Promoted(
        val file: File,
        val sha256: String,
        val byteSize: Long,
    ) : PromotionOutcome

    data class Quarantined(
        val quarantineFile: File?,
        val reason: String,
        val verification: DownloadVerificationResult,
    ) : PromotionOutcome
}

/**
 * Verifies downloaded bytes before display (DESIGN.md §6).
 * Corrupt files are moved into `quarantine/` without overwriting valid copies.
 */
internal object DownloadVerifier {
    fun verifyFile(
        partFile: File,
        expectedSha256: String,
        expectedBytes: Long? = null,
    ): DownloadVerificationResult {
        require(Sha256.isValid(expectedSha256)) { "expectedSha256 must be 64 lowercase hex chars" }
        require(partFile.isFile) { "part file does not exist: ${partFile.path}" }

        val observedBytes = partFile.length()
        if (expectedBytes != null && observedBytes != expectedBytes) {
            return DownloadVerificationResult.SizeMismatch(
                expectedBytes = expectedBytes,
                observedBytes = observedBytes,
            )
        }

        val observedSha256 = FileInputStream(partFile).use { Sha256.hash(it) }
        return if (observedSha256 == expectedSha256) {
            DownloadVerificationResult.Verified(
                sha256 = observedSha256,
                byteSize = observedBytes,
            )
        } else {
            DownloadVerificationResult.HashMismatch(
                expectedSha256 = expectedSha256,
                observedSha256 = observedSha256,
                observedBytes = observedBytes,
            )
        }
    }

    fun promoteOrQuarantine(
        partFile: File,
        finalFile: File,
        quarantineDir: File,
        expectedSha256: String,
        expectedBytes: Long? = null,
    ): PromotionOutcome {
        val result = verifyFile(partFile, expectedSha256, expectedBytes)
        return when (result) {
            is DownloadVerificationResult.Verified -> {
                finalFile.parentFile?.mkdirs()
                val moved = moveAtomically(partFile, finalFile)
                if (moved) {
                    PromotionOutcome.Promoted(finalFile, result.sha256, result.byteSize)
                } else {
                    PromotionOutcome.Quarantined(
                        quarantineFile = null,
                        reason = "Verified file could not be promoted to ${finalFile.name}",
                        verification = result,
                    )
                }
            }
            is DownloadVerificationResult.HashMismatch -> {
                val quarantineTarget = File(
                    quarantineDir,
                    "${finalFile.name}.${result.observedSha256.take(8)}.corrupt",
                )
                val moved = moveToQuarantine(partFile, quarantineTarget)
                PromotionOutcome.Quarantined(
                    quarantineFile = if (moved) quarantineTarget else null,
                    reason = "SHA-256 mismatch: expected ${result.expectedSha256.take(8)}, got ${result.observedSha256.take(8)}",
                    verification = result,
                )
            }
            is DownloadVerificationResult.SizeMismatch -> {
                val quarantineTarget = File(
                    quarantineDir,
                    "${finalFile.name}.${result.observedBytes}b.corrupt",
                )
                val moved = moveToQuarantine(partFile, quarantineTarget)
                PromotionOutcome.Quarantined(
                    quarantineFile = if (moved) quarantineTarget else null,
                    reason = "Byte size mismatch: expected ${result.expectedBytes}, got ${result.observedBytes}",
                    verification = result,
                )
            }
        }
    }

    private fun moveToQuarantine(source: File, target: File): Boolean {
        target.parentFile?.mkdirs()
        if (target.exists()) {
            target.delete()
        }
        return source.renameTo(target) || run {
            val copied = runCatching { source.copyTo(target, overwrite = true) }.isSuccess
            if (copied) source.delete()
            copied
        }
    }

    private fun moveAtomically(source: File, target: File): Boolean {
        if (source.renameTo(target)) return true
        // Fallback when rename across paths/existing file fails.
        if (target.exists()) target.delete()
        if (source.renameTo(target)) return true
        val copied = runCatching { source.copyTo(target, overwrite = true) }.isSuccess
        if (copied) source.delete()
        return copied
    }
}

/**
 * Pure snapshot of a download job used to compute UI state and retry decisions
 * without coupling domain logic to Android SQLite types.
 */
internal data class DownloadJobSnapshot(
    val jobId: String,
    val state: QueueState,
    val attemptCount: Int,
    val nextRetryAtUtc: Long?,
    val lastError: String?,
    val expectedSha256: String,
    val expectedBytes: Long?,
    val targetPath: String,
)

/**
 * UI-ready state for single-asset viewing in `AssetDetailActivity`.
 */
internal sealed interface DownloadViewState {
    data object NotQueued : DownloadViewState
    data object Pending : DownloadViewState
    data object Downloading : DownloadViewState
    data object Verifying : DownloadViewState
    data class Ready(
        val localPath: String,
        val sha256Prefix: String,
        val byteSize: Long?,
    ) : DownloadViewState
    data class WaitingRetry(
        val attemptCount: Int,
        val nextRetryAtUtc: Long?,
        val lastError: String?,
        val isFloodWait: Boolean,
        val isDue: Boolean,
    ) : DownloadViewState
    data class Quarantined(
        val lastError: String?,
        val canRetry: Boolean,
    ) : DownloadViewState
    data class FailedPermanent(
        val lastError: String?,
    ) : DownloadViewState
}

internal object DownloadViewStateMapper {
    fun isFloodWaitError(lastError: String?): Boolean =
        lastError?.uppercase(Locale.ROOT)?.contains("FLOOD_WAIT") == true

    fun fromSnapshot(
        snapshot: DownloadJobSnapshot?,
        nowUtc: Long,
        localFileExists: Boolean,
    ): DownloadViewState {
        if (snapshot == null) return DownloadViewState.NotQueued
        return when (snapshot.state) {
            QueueState.PENDING, QueueState.HASHING -> DownloadViewState.Pending
            QueueState.DOWNLOADING, QueueState.UPLOADING -> DownloadViewState.Downloading
            QueueState.VERIFYING -> DownloadViewState.Verifying
            QueueState.DONE -> if (localFileExists) {
                DownloadViewState.Ready(
                    localPath = snapshot.targetPath,
                    sha256Prefix = snapshot.expectedSha256.take(8),
                    byteSize = snapshot.expectedBytes,
                )
            } else {
                DownloadViewState.NotQueued
            }
            QueueState.WAITING_RETRY -> {
                val isDue = snapshot.nextRetryAtUtc == null || snapshot.nextRetryAtUtc <= nowUtc
                DownloadViewState.WaitingRetry(
                    attemptCount = snapshot.attemptCount,
                    nextRetryAtUtc = snapshot.nextRetryAtUtc,
                    lastError = snapshot.lastError,
                    isFloodWait = isFloodWaitError(snapshot.lastError),
                    isDue = isDue,
                )
            }
            QueueState.QUARANTINED -> DownloadViewState.Quarantined(
                lastError = snapshot.lastError,
                canRetry = !RetryPolicy.shouldGiveUp(snapshot.attemptCount),
            )
            QueueState.FAILED_PERMANENT -> DownloadViewState.FailedPermanent(
                lastError = snapshot.lastError,
            )
            QueueState.SKIPPED_DUPLICATE -> DownloadViewState.NotQueued
        }
    }

    /**
     * Decides next queue state after a download failure or FLOOD_WAIT.
     */
    fun nextFailureTransition(
        currentAttempts: Int,
        nowUtc: Long,
        floodWaitSeconds: Long? = null,
        jitterMillis: Long = 0L,
    ): Pair<QueueState, Long?> {
        val nextAttempt = currentAttempts + 1
        if (RetryPolicy.shouldGiveUp(nextAttempt)) {
            return QueueState.FAILED_PERMANENT to null
        }
        val retryAt = if (floodWaitSeconds != null) {
            RetryPolicy.floodWaitRetryAtMillis(nowUtc, floodWaitSeconds, jitterMillis)
        } else {
            RetryPolicy.nextRetryAtMillis(nowUtc, nextAttempt, jitterMillis)
        }
        return QueueState.WAITING_RETRY to retryAt
    }
}
