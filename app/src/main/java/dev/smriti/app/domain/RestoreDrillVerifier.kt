package dev.smriti.app.domain

import java.io.File
import java.io.FileInputStream

/** Labelled backup locations checked during a Phase 1 M7 restore drill. */
internal enum class RestoreSource(val label: String) {
    TELEGRAM("Telegram"),
    HOME_PC("Home PC"),
    MEGA("MEGA"),
}

/** Expected manifest entry forming the baseline SHA-256 bundle for a restore drill. */
internal data class ExpectedManifestEntry(
    val relativePath: String,
    val sha256: String,
    val byteSize: Long,
    val kind: String = CaptionManifest.KIND_ORIGINAL,
) {
    init {
        require(relativePath.isNotBlank()) { "relativePath must not be blank" }
        require(Sha256.isValid(sha256)) { "sha256 must be 64 lowercase hex chars" }
        require(byteSize >= 0L) { "byteSize must be >= 0" }
    }
}

/** Observed entry restored into a clean directory from one [RestoreSource]. */
internal data class RestoredEntry(
    val relativePath: String,
    val sha256: String,
    val byteSize: Long,
) {
    init {
        require(relativePath.isNotBlank()) { "relativePath must not be blank" }
        require(Sha256.isValid(sha256)) { "sha256 must be 64 lowercase hex chars" }
        require(byteSize >= 0L) { "byteSize must be >= 0" }
    }
}

/** Distinct integrity discrepancy types detected during a restore drill. */
internal sealed interface RestoreDiscrepancy {
    val relativePath: String

    data class Missing(
        override val relativePath: String,
        val expectedSha256: String,
        val expectedBytes: Long,
    ) : RestoreDiscrepancy

    data class SizeMismatch(
        override val relativePath: String,
        val expectedBytes: Long,
        val observedBytes: Long,
    ) : RestoreDiscrepancy

    data class HashMismatch(
        override val relativePath: String,
        val expectedSha256: String,
        val observedSha256: String,
        val byteSize: Long,
    ) : RestoreDiscrepancy

    data class Extra(
        override val relativePath: String,
        val observedSha256: String,
        val observedBytes: Long,
    ) : RestoreDiscrepancy
}

/** Per-source restore verification report. */
internal data class RestoreSourceReport(
    val source: RestoreSource,
    val expectedCount: Int,
    val matchedCount: Int,
    val missing: List<RestoreDiscrepancy.Missing>,
    val sizeMismatches: List<RestoreDiscrepancy.SizeMismatch>,
    val hashMismatches: List<RestoreDiscrepancy.HashMismatch>,
    val extras: List<RestoreDiscrepancy.Extra>,
) {
    val passed: Boolean
        get() = missing.isEmpty() &&
            sizeMismatches.isEmpty() &&
            hashMismatches.isEmpty() &&
            extras.isEmpty() &&
            matchedCount == expectedCount

    val allDiscrepancies: List<RestoreDiscrepancy>
        get() = missing + sizeMismatches + hashMismatches + extras
}

/** Aggregate report across all labelled restore sources plus `vault-index` snapshot check. */
internal data class RestoreDrillReport(
    val sources: List<RestoreSourceReport>,
    val vaultIndexSnapshotPresent: Boolean,
) {
    val allPassed: Boolean
        get() = vaultIndexSnapshotPresent &&
            sources.isNotEmpty() &&
            sources.all { it.passed }

    fun formatSummary(): String = buildString {
        append("vault-index snapshot: ")
        append(if (vaultIndexSnapshotPresent) "OK" else "MISSING")
        for (report in sources) {
            append('\n')
            append(report.source.label)
            append(": ")
            append(if (report.passed) "PASS" else "FAIL")
            append(" (matched=")
            append(report.matchedCount)
            append('/')
            append(report.expectedCount)
            append(", missing=")
            append(report.missing.size)
            append(", sizeMismatch=")
            append(report.sizeMismatches.size)
            append(", corrupt=")
            append(report.hashMismatches.size)
            append(", extra=")
            append(report.extras.size)
            append(')')
        }
    }
}

/**
 * Verifies restored bundles against an expected SHA-256 manifest bundle
 * (DESIGN.md §10, Phase 1 M7).
 */
internal object RestoreDrillVerifier {

    /**
     * Compares [restored] entries from [source] against [expected].
     * Detects missing files, size mismatches, SHA-256 hash mismatches (corrupt),
     * and unexpected extra files.
     */
    fun verify(
        source: RestoreSource,
        expected: List<ExpectedManifestEntry>,
        restored: List<RestoredEntry>,
    ): RestoreSourceReport {
        val expectedByPath = expected.associateBy { normalizePath(it.relativePath) }
        val restoredByPath = restored.associateBy { normalizePath(it.relativePath) }

        val missing = mutableListOf<RestoreDiscrepancy.Missing>()
        val sizeMismatches = mutableListOf<RestoreDiscrepancy.SizeMismatch>()
        val hashMismatches = mutableListOf<RestoreDiscrepancy.HashMismatch>()
        val extras = mutableListOf<RestoreDiscrepancy.Extra>()
        var matched = 0

        for ((path, exp) in expectedByPath.entries.sortedBy { it.key }) {
            val obs = restoredByPath[path]
            when {
                obs == null -> missing.add(
                    RestoreDiscrepancy.Missing(
                        relativePath = exp.relativePath,
                        expectedSha256 = exp.sha256,
                        expectedBytes = exp.byteSize,
                    ),
                )
                obs.byteSize != exp.byteSize -> sizeMismatches.add(
                    RestoreDiscrepancy.SizeMismatch(
                        relativePath = exp.relativePath,
                        expectedBytes = exp.byteSize,
                        observedBytes = obs.byteSize,
                    ),
                )
                obs.sha256 != exp.sha256 -> hashMismatches.add(
                    RestoreDiscrepancy.HashMismatch(
                        relativePath = exp.relativePath,
                        expectedSha256 = exp.sha256,
                        observedSha256 = obs.sha256,
                        byteSize = obs.byteSize,
                    ),
                )
                else -> matched++
            }
        }

        for ((path, obs) in restoredByPath.entries.sortedBy { it.key }) {
            if (path !in expectedByPath) {
                extras.add(
                    RestoreDiscrepancy.Extra(
                        relativePath = obs.relativePath,
                        observedSha256 = obs.sha256,
                        observedBytes = obs.byteSize,
                    ),
                )
            }
        }

        return RestoreSourceReport(
            source = source,
            expectedCount = expectedByPath.size,
            matchedCount = matched,
            missing = missing,
            sizeMismatches = sizeMismatches,
            hashMismatches = hashMismatches,
            extras = extras,
        )
    }

    /**
     * Scans a clean [restoreDir] on disk using streaming [Sha256.hash] and compares
     * against [expected].
     */
    fun verifyDirectory(
        source: RestoreSource,
        expected: List<ExpectedManifestEntry>,
        restoreDir: File,
    ): RestoreSourceReport {
        require(restoreDir.isDirectory) { "restoreDir is not a directory: ${restoreDir.path}" }
        val restored = restoreDir.walkTopDown()
            .filter { it.isFile }
            .sortedBy { it.relativeTo(restoreDir).invariantSeparatorsPath }
            .map { file ->
                val rel = file.relativeTo(restoreDir).invariantSeparatorsPath
                val hash = FileInputStream(file).use { Sha256.hash(it) }
                RestoredEntry(
                    relativePath = rel,
                    sha256 = hash,
                    byteSize = file.length(),
                )
            }
            .toList()
        return verify(source, expected, restored)
    }

    fun summarize(
        reports: List<RestoreSourceReport>,
        vaultIndexSnapshotPresent: Boolean,
    ): RestoreDrillReport = RestoreDrillReport(
        sources = reports,
        vaultIndexSnapshotPresent = vaultIndexSnapshotPresent,
    )

    private fun normalizePath(path: String): String =
        path.replace('\\', '/').trimStart('/')
}
