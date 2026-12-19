package dev.smriti.app.domain

import dev.smriti.app.data.catalog.CatalogSearchQuery
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonTagSearchTest {

    private val tags = listOf(
        PersonTag(tagId = "tag-1", displayLabel = "Label Alpha", assetIds = setOf("a1", "a2")),
        PersonTag(tagId = "tag-2", displayLabel = "Label Beta", assetIds = setOf("a2", "a3")),
        PersonTag(tagId = "tag-3", displayLabel = "Label Gamma", assetIds = setOf("a4"), source = PersonTagSource.USER_MANUAL),
    )

    @Test
    fun parsesPersonAndNameTokensWhilePreservingCatalogTokens() {
        val parsed = PersonTagSearchParser.parse("person:Alpha name:Beta type:image/ 2025-12")

        assertEquals(2, parsed.personTokens.size)
        assertEquals("person", parsed.personTokens[0].prefix)
        assertEquals("alpha", parsed.personTokens[0].normalizedValue)
        assertEquals("name", parsed.personTokens[1].prefix)
        assertEquals("beta", parsed.personTokens[1].normalizedValue)
        assertEquals("type:image/ 2025-12", parsed.remainingCatalogQuery)
    }

    @Test
    fun ignoresEmptyPersonAndNamePrefixesSafely() {
        val parsed = PersonTagSearchParser.parse("person: name:   sha:abcd")

        assertTrue(parsed.personTokens.isEmpty())
        assertEquals("sha:abcd", parsed.remainingCatalogQuery)
    }

    @Test
    fun resolvesIntersectionAcrossMultiplePersonTokens() {
        val parsed = PersonTagSearchParser.parse("person:alpha name:beta")
        val matched = PersonTagSearchParser.resolveMatchingAssetIds(parsed.personTokens, tags)

        assertEquals(setOf("a2"), matched)
    }

    @Test
    fun returnsEmptyWhenNoTagsMatchOrNoTokensPresent() {
        val noneMatched = PersonTagSearchParser.resolveMatchingAssetIds(
            PersonTagSearchParser.parse("person:unknown").personTokens,
            tags,
        )
        assertTrue(noneMatched.isEmpty())

        val emptyTokens = PersonTagSearchParser.resolveMatchingAssetIds(
            PersonTagSearchParser.parse("type:video/").personTokens,
            tags,
        )
        assertTrue(emptyTokens.isEmpty())
    }

    @Test
    fun existingCatalogSearchQueryRemainsUnchangedForNamePrefix() {
        val query = CatalogSearchQuery.build("name:sunset type:image/")
        assertEquals(
            "hidden = 0 AND LOWER(original_name) LIKE ? ESCAPE '\\' AND LOWER(mime_type) LIKE ? ESCAPE '\\'",
            query.selection,
        )
        assertArrayEquals(arrayOf("%sunset%", "%image/%"), query.selectionArgs)
    }
}
