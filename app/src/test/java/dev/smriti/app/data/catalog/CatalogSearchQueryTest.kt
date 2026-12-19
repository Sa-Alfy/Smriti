package dev.smriti.app.data.catalog

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSearchQueryTest {

    @Test
    fun blankQueryReturnsHiddenFilterOnlyWithCatalogOrder() {
        val query = CatalogSearchQuery.build("   ")
        assertEquals("hidden = 0", query.selection)
        assertArrayEquals(emptyArray<String>(), query.selectionArgs)
        assertEquals(CatalogSearchQuery.DEFAULT_ORDER_BY, query.orderBy)
    }

    @Test
    fun plainNonHexTokenSearchesNameMimeAndDateOnly() {
        val query = CatalogSearchQuery.build("Beach")
        assertTrue(query.selection.startsWith("hidden = 0 AND "))
        assertTrue(query.selection.contains("LOWER(original_name) LIKE ?"))
        assertTrue(query.selection.contains("LOWER(mime_type) LIKE ?"))
        assertTrue(query.selection.contains("LOWER(COALESCE(taken_at_utc, '')) LIKE ?"))
        assertFalse(query.selection.contains("LOWER(sha256) LIKE ?"))
        assertArrayEquals(arrayOf("%beach%", "%beach%", "%beach%"), query.selectionArgs)
    }

    @Test
    fun plainHexTokenAlsoSearchesSha256Prefix() {
        val query = CatalogSearchQuery.build("ABCDEF12")
        assertTrue(query.selection.contains("LOWER(sha256) LIKE ?"))
        assertArrayEquals(
            arrayOf("%abcdef12%", "%abcdef12%", "%abcdef12%", "abcdef12%"),
            query.selectionArgs,
        )
    }

    @Test
    fun fieldPrefixesTargetSpecificColumns() {
        val query = CatalogSearchQuery.build("name:sunset type:video/ date:2025-12 sha:9988aa")
        assertEquals(
            "hidden = 0 AND LOWER(original_name) LIKE ? ESCAPE '\\' " +
                "AND LOWER(mime_type) LIKE ? ESCAPE '\\' " +
                "AND LOWER(COALESCE(taken_at_utc, '')) LIKE ? ESCAPE '\\' " +
                "AND LOWER(sha256) LIKE ? ESCAPE '\\'",
            query.selection,
        )
        assertArrayEquals(
            arrayOf("%sunset%", "%video/%", "%2025-12%", "9988aa%"),
            query.selectionArgs,
        )
    }

    @Test
    fun hashPrefixAliasMatchesSha256Prefix() {
        val query = CatalogSearchQuery.build("hash:0123abcd")
        assertEquals(
            "hidden = 0 AND LOWER(sha256) LIKE ? ESCAPE '\\'",
            query.selection,
        )
        assertArrayEquals(arrayOf("0123abcd%"), query.selectionArgs)
    }

    @Test
    fun escapesLikeWildcardsAndBackslashes() {
        assertEquals("""a\_b\%c\\d""", CatalogSearchQuery.escapeLike("""a_b%c\d"""))

        val query = CatalogSearchQuery.build("name:50%_done")
        assertArrayEquals(arrayOf("""%50\%\_done%"""), query.selectionArgs)
    }

    @Test
    fun sqlInjectionPayloadStaysBoundAsParameter() {
        val query = CatalogSearchQuery.build("name:' OR 1=1 --")
        assertFalse(query.selection.contains("1=1"))
        assertTrue(query.selectionArgs.first().contains("'"))
    }
}
