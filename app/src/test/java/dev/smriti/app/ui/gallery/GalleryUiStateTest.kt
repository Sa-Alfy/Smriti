package dev.smriti.app.ui.gallery

import dev.smriti.app.data.catalog.AssetRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryUiStateTest {

    private fun record(
        id: String,
        name: String = "$id.jpg",
        takenAtUtc: String? = "2026-01-01T00:00:00Z",
        hidden: Boolean = false,
    ): AssetRecord = AssetRecord(
        assetId = id,
        sha256 = id.padEnd(64, 'a').take(64),
        byteSize = 1_024L,
        originalName = name,
        mimeType = "image/jpeg",
        takenAtUtc = takenAtUtc,
        width = 800,
        height = 600,
        hidden = hidden,
    )

    @Test
    fun emptyOrAllHiddenRecordsProduceEmptyState() {
        assertEquals(GalleryUiState.Empty, GalleryStateMapper.fromRecords(emptyList()))
        assertEquals(
            GalleryUiState.Empty,
            GalleryStateMapper.fromRecords(listOf(record("a", hidden = true))),
        )
    }

    @Test
    fun hidesSoftDeletedRecordsAndSortsNewestFirstWithNullsLast() {
        val state = GalleryStateMapper.fromRecords(
            listOf(
                record("old", name = "old.jpg", takenAtUtc = "2024-01-01T00:00:00Z"),
                record("hidden", name = "hidden.jpg", takenAtUtc = "2026-06-01T00:00:00Z", hidden = true),
                record("unknown-b", name = "b.jpg", takenAtUtc = null),
                record("new", name = "new.jpg", takenAtUtc = "2026-05-01T00:00:00Z"),
                record("unknown-a", name = "a.jpg", takenAtUtc = null),
            ),
        )

        assertTrue(state is GalleryUiState.Content)
        val content = state as GalleryUiState.Content
        assertEquals(
            listOf("new", "old", "unknown-a", "unknown-b"),
            content.items.map { it.assetId },
        )
    }

    @Test
    fun withQueryFiltersContentAndReportsSearchEmpty() {
        val initial = GalleryStateMapper.fromRecords(
            listOf(record("1", name = "alpha.jpg"), record("2", name = "beta.jpg")),
        )

        val matched = GalleryStateMapper.withQuery(initial, "alpha") as GalleryUiState.Content
        assertEquals(listOf("1"), matched.visibleItems.map { it.assetId })
        assertFalse(matched.isSearchEmpty)

        val noMatch = GalleryStateMapper.withQuery(matched, "zzz") as GalleryUiState.Content
        assertTrue(noMatch.visibleItems.isEmpty())
        assertTrue(noMatch.isSearchEmpty)
    }

    @Test
    fun withQueryPreservesNonContentStates() {
        assertEquals(
            GalleryUiState.Loading,
            GalleryStateMapper.withQuery(GalleryUiState.Loading, "test"),
        )
        assertEquals(
            GalleryUiState.Empty,
            GalleryStateMapper.withQuery(GalleryUiState.Empty, "test"),
        )
        val err = GalleryUiState.Error("boom")
        assertEquals(err, GalleryStateMapper.withQuery(err, "test"))
    }

    @Test
    fun filteredByCatalogPreservesFieldPrefixResultsAndReportsEmptySearch() {
        val emptySearch = GalleryStateMapper.fromRecords(
            records = emptyList(),
            query = "type:video",
            filteredByCatalog = true,
        ) as GalleryUiState.Content
        assertTrue(emptySearch.visibleItems.isEmpty())
        assertTrue(emptySearch.isSearchEmpty)

        val matched = GalleryStateMapper.fromRecords(
            records = listOf(record("1", name = "clip.jpg")),
            query = "sha:1",
            filteredByCatalog = true,
        ) as GalleryUiState.Content
        assertEquals(listOf("1"), matched.visibleItems.map { it.assetId })
        assertFalse(matched.isSearchEmpty)
    }

    @Test
    fun fromFailureUsesMessageOrSafeFallback() {
        assertEquals(
            GalleryUiState.Error("disk error"),
            GalleryStateMapper.fromFailure(IllegalStateException("disk error")),
        )
        assertEquals(
            GalleryUiState.Error("Unable to load local catalog."),
            GalleryStateMapper.fromFailure(IllegalStateException("   ")),
        )
    }
}
