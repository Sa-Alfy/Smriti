package dev.smriti.app.ui.gallery

import dev.smriti.app.data.catalog.AssetRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryAssetItemTest {

    private fun sampleRecord(
        assetId: String = "asset-1",
        sha256: String = "abcdef1234567890abcdef1234567890abcdef1234567890abcdef1234567890",
        byteSize: Long = 2_048L,
        originalName: String = "sample_photo.jpg",
        mimeType: String = "image/jpeg",
        takenAtUtc: String? = "2026-01-15T10:20:30Z",
        width: Int? = 1920,
        height: Int? = 1080,
        hidden: Boolean = false,
    ): AssetRecord = AssetRecord(
        assetId = assetId,
        sha256 = sha256,
        byteSize = byteSize,
        originalName = originalName,
        mimeType = mimeType,
        takenAtUtc = takenAtUtc,
        width = width,
        height = height,
        hidden = hidden,
    )

    @Test
    fun mapsCatalogRecordFieldsFaithfully() {
        val item = GalleryAssetItem.fromRecord(sampleRecord())

        assertEquals("asset-1", item.assetId)
        assertEquals("sample_photo.jpg", item.originalName)
        assertEquals("image/jpeg", item.mimeType)
        assertEquals(2_048L, item.byteSize)
        assertEquals("abcdef12", item.sha256Prefix)
        assertEquals("2026-01-15T10:20:30Z", item.takenAtUtc)
        assertEquals("1920 × 1080", item.dimensionsLabel)
        assertFalse(item.isVideo)
        assertEquals("2.0 KB", item.formattedSize)
    }

    @Test
    fun detectsVideoMimeAndHandlesMissingMetadataWithoutFabricating() {
        val item = GalleryAssetItem.fromRecord(
            sampleRecord(
                originalName = "clip.mp4",
                mimeType = "video/mp4",
                takenAtUtc = "  ",
                width = null,
                height = null,
            ),
        )

        assertTrue(item.isVideo)
        assertNull(item.takenAtUtc)
        assertNull(item.dimensionsLabel)
        assertEquals(
            "Video, clip.mp4, 2.0 KB, capture date unknown",
            item.accessibilityLabel,
        )
    }

    @Test
    fun buildsAccessibleLabelWithFullMetadata() {
        val item = GalleryAssetItem.fromRecord(sampleRecord())

        assertEquals(
            "Photo, sample_photo.jpg, 2.0 KB, taken 2026-01-15T10:20:30Z, 1920 by 1080",
            item.accessibilityLabel,
        )
    }

    @Test
    fun formatsByteSizesAcrossUnits() {
        assertEquals("0 B", GalleryAssetItem.formatByteSize(-10L))
        assertEquals("512 B", GalleryAssetItem.formatByteSize(512L))
        assertEquals("1.5 KB", GalleryAssetItem.formatByteSize(1_536L))
        assertEquals("2.0 MB", GalleryAssetItem.formatByteSize(2L * 1_024L * 1_024L))
        assertEquals("1.50 GB", GalleryAssetItem.formatByteSize((1.5 * 1_024L * 1_024L * 1_024L).toLong()))
    }

    @Test
    fun filterByQueryMatchesFilenameMimePrefixAndDate() {
        val photo = GalleryAssetItem.fromRecord(
            sampleRecord(assetId = "1", originalName = "beach.jpg", mimeType = "image/jpeg"),
        )
        val video = GalleryAssetItem.fromRecord(
            sampleRecord(
                assetId = "2",
                sha256 = "9988776655443322110099887766554433221100998877665544332211009988",
                originalName = "mountain.mp4",
                mimeType = "video/mp4",
                takenAtUtc = "2025-12-01T08:00:00Z",
            ),
        )
        val all = listOf(photo, video)

        assertEquals(all, GalleryAssetItem.filterByQuery(all, "  "))
        assertEquals(listOf(photo), GalleryAssetItem.filterByQuery(all, "BEACH"))
        assertEquals(listOf(video), GalleryAssetItem.filterByQuery(all, "video/"))
        assertEquals(listOf(video), GalleryAssetItem.filterByQuery(all, "99887766"))
        assertEquals(listOf(video), GalleryAssetItem.filterByQuery(all, "2025-12"))
        assertTrue(GalleryAssetItem.filterByQuery(all, "nonexistent").isEmpty())
    }
}
