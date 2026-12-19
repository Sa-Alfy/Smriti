package dev.smriti.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CaptionManifestTest {
    private val manifest = CaptionManifest(
        id = "asset-1",
        sha256 = "b".repeat(64),
        bytes = 3_800_000L,
        name = "IMG \"quoted\" \\ 0001.jpg",
        mime = "image/jpeg",
        takenAt = "2026-12-19T10:00:00Z",
        width = 4032,
        height = 3024,
        kind = CaptionManifest.KIND_ORIGINAL,
        pairRef = "display:12345",
    )

    @Test
    fun roundTrip() {
        assertEquals(manifest, CaptionManifest.parse(manifest.format()))
    }

    @Test
    fun optionalFieldsOmitted() {
        val minimal = manifest.copy(takenAt = null, width = null, height = null, pairRef = null)
        val parsed = CaptionManifest.parse(minimal.format())
        assertEquals(minimal, parsed)
    }

    @Test
    fun rejectsBadShaAndKind() {
        assertThrows(IllegalArgumentException::class.java) {
            manifest.copy(sha256 = "xyz")
        }
        assertThrows(IllegalArgumentException::class.java) {
            manifest.copy(kind = "thumbnail")
        }
    }

    @Test
    fun rejectsMalformedJson() {
        assertThrows(Exception::class.java) { CaptionManifest.parse("{not json") }
        assertThrows(Exception::class.java) { CaptionManifest.parse("""{"v":1} trailing""") }
        assertThrows(Exception::class.java) { CaptionManifest.parse("""{"v":2}""") }
    }
}
