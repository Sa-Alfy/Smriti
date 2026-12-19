package dev.smriti.app.ui.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssetViewerNavigatorTest {

    @Test
    fun emptyListHasNoCurrentOrNeighbors() {
        val nav = AssetViewerNavigator.create(emptyList(), "a")
        assertNull(nav.currentAssetId)
        assertEquals(0, nav.totalCount)
        assertEquals("0 of 0", nav.positionLabel)
        assertFalse(nav.hasPrevious)
        assertFalse(nav.hasNext)
        assertEquals(nav, nav.next())
        assertEquals(nav, nav.previous())
    }

    @Test
    fun navigatesNextAndPreviousStrictlyInCatalogOrder() {
        val order = listOf("newest", "middle", "oldest")
        val start = AssetViewerNavigator.create(order, "newest")
        assertEquals("newest", start.currentAssetId)
        assertEquals("1 of 3", start.positionLabel)
        assertFalse(start.hasPrevious)
        assertTrue(start.hasNext)
        // Clamps at start.
        assertEquals("newest", start.previous().currentAssetId)

        val mid = start.next()
        assertEquals("middle", mid.currentAssetId)
        assertEquals("2 of 3", mid.positionLabel)
        assertTrue(mid.hasPrevious)
        assertTrue(mid.hasNext)

        val last = mid.next()
        assertEquals("oldest", last.currentAssetId)
        assertEquals("3 of 3", last.positionLabel)
        assertTrue(last.hasPrevious)
        assertFalse(last.hasNext)
        // Clamps at end.
        assertEquals("oldest", last.next().currentAssetId)

        assertEquals("middle", last.previous().currentAssetId)
    }

    @Test
    fun unknownInitialIdFallsBackToFirstCatalogItem() {
        val nav = AssetViewerNavigator.create(listOf("first", "second"), "missing")
        assertEquals("first", nav.currentAssetId)
        assertEquals("1 of 2", nav.positionLabel)
    }

    @Test
    fun goToMovesToMatchingIdAndIgnoresUnknownId() {
        val nav = AssetViewerNavigator.create(listOf("a", "b", "c"), "a")
        val moved = nav.goTo("c")
        assertEquals("c", moved.currentAssetId)
        assertEquals("3 of 3", moved.positionLabel)
        assertEquals(moved, moved.goTo("unknown"))
    }
}
