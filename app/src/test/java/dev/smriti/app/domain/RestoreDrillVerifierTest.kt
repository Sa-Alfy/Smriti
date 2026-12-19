package dev.smriti.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class RestoreDrillVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sha(text: String): String = Sha256.hash(ByteArrayInputStream(text.toByteArray()))

    private val expectedBundle = listOf(
        ExpectedManifestEntry("originals/item_a.bin", sha("alpha-bytes"), 11L, CaptionManifest.KIND_ORIGINAL),
        ExpectedManifestEntry("display/item_a_d1600.jpg", sha("display-bytes"), 13L, CaptionManifest.KIND_DISPLAY),
    )

    private val matchingRestored = listOf(
        RestoredEntry("originals/item_a.bin", sha("alpha-bytes"), 11L),
        RestoredEntry("display/item_a_d1600.jpg", sha("display-bytes"), 13L),
    )

    @Test
    fun allThreeSourcesPassWithVaultIndexSnapshot() {
        val reports = RestoreSource.entries.map { source ->
            RestoreDrillVerifier.verify(source, expectedBundle, matchingRestored)
        }
        val summary = RestoreDrillVerifier.summarize(reports, vaultIndexSnapshotPresent = true)

        assertTrue(summary.allPassed)
        assertTrue(summary.sources.all { it.passed && it.matchedCount == 2 })
        val text = summary.formatSummary()
        assertTrue(text.contains("vault-index snapshot: OK"))
        assertTrue(text.contains("Telegram: PASS"))
        assertTrue(text.contains("Home PC: PASS"))
        assertTrue(text.contains("MEGA: PASS"))
    }

    @Test
    fun missingVaultIndexSnapshotFailsOverallDrillEvenWhenFilesMatch() {
        val reports = listOf(RestoreDrillVerifier.verify(RestoreSource.TELEGRAM, expectedBundle, matchingRestored))
        val summary = RestoreDrillVerifier.summarize(reports, vaultIndexSnapshotPresent = false)

        assertFalse(summary.allPassed)
        assertTrue(summary.formatSummary().contains("vault-index snapshot: MISSING"))
    }

    @Test
    fun detectsMissingEntry() {
        val report = RestoreDrillVerifier.verify(
            RestoreSource.TELEGRAM,
            expectedBundle,
            restored = listOf(matchingRestored.first()),
        )

        assertFalse(report.passed)
        assertEquals(1, report.matchedCount)
        assertEquals(1, report.missing.size)
        assertEquals("display/item_a_d1600.jpg", report.missing.single().relativePath)
    }

    @Test
    fun detectsCorruptHashMismatch() {
        val badHash = sha("CORRUPT-byt")
        val report = RestoreDrillVerifier.verify(
            RestoreSource.HOME_PC,
            expectedBundle,
            restored = listOf(
                RestoredEntry("originals/item_a.bin", badHash, 11L),
                matchingRestored.last(),
            ),
        )

        assertFalse(report.passed)
        assertEquals(1, report.hashMismatches.size)
        val mismatch = report.hashMismatches.single()
        assertEquals("originals/item_a.bin", mismatch.relativePath)
        assertEquals(sha("alpha-bytes"), mismatch.expectedSha256)
        assertEquals(badHash, mismatch.observedSha256)
    }

    @Test
    fun detectsSizeMismatch() {
        val report = RestoreDrillVerifier.verify(
            RestoreSource.MEGA,
            expectedBundle,
            restored = listOf(
                RestoredEntry("originals/item_a.bin", sha("alpha-bytes-longer"), 18L),
                matchingRestored.last(),
            ),
        )

        assertFalse(report.passed)
        assertEquals(1, report.sizeMismatches.size)
        val mismatch = report.sizeMismatches.single()
        assertEquals(11L, mismatch.expectedBytes)
        assertEquals(18L, mismatch.observedBytes)
    }

    @Test
    fun detectsExtraUnexpectedFile() {
        val report = RestoreDrillVerifier.verify(
            RestoreSource.MEGA,
            expectedBundle,
            restored = matchingRestored + RestoredEntry("originals/stray.bin", sha("stray"), 5L),
        )

        assertFalse(report.passed)
        assertEquals(2, report.matchedCount)
        assertEquals(1, report.extras.size)
        assertEquals("originals/stray.bin", report.extras.single().relativePath)
    }

    @Test
    fun verifyDirectoryHashesFilesOnDiskAndNormalizesPaths() {
        val dir = tempFolder.newFolder("restore-clean")
        val orig = File(dir, "originals/item_a.bin").apply { parentFile?.mkdirs(); writeText("alpha-bytes") }
        val disp = File(dir, "display/item_a_d1600.jpg").apply { parentFile?.mkdirs(); writeText("display-bytes") }

        val report = RestoreDrillVerifier.verifyDirectory(RestoreSource.HOME_PC, expectedBundle, dir)
        assertTrue(report.passed)
        assertEquals(2, report.matchedCount)

        // Flip one byte in place and re-verify: should detect hash mismatch.
        orig.writeText("Alpha-bytes")
        assertTrue(disp.exists())
        val corruptReport = RestoreDrillVerifier.verifyDirectory(RestoreSource.HOME_PC, expectedBundle, dir)
        assertFalse(corruptReport.passed)
        assertEquals(1, corruptReport.hashMismatches.size)
    }
}
