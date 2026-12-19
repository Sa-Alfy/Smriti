package dev.smriti.app.data.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogSchemaTest {
    @Test
    fun createsEveryDesignTable() {
        val sql = CatalogSchema.CREATE_STATEMENTS.joinToString("\n")
        CatalogSchema.TABLE_NAMES.forEach { table ->
            assertTrue("missing CREATE TABLE $table", sql.contains("CREATE TABLE $table"))
        }
        assertEquals(1, CatalogSchema.VERSION)
    }

    @Test
    fun dedupeAndIdempotencyAreUnique() {
        val sql = CatalogSchema.CREATE_STATEMENTS.joinToString("\n")
        assertTrue(sql.contains("sha256 TEXT NOT NULL UNIQUE"))
        assertTrue(sql.contains("idempotency_key TEXT NOT NULL UNIQUE"))
        assertTrue(sql.contains("UNIQUE (chat_id, message_id)"))
    }

    @Test
    fun queueDueIndexesExist() {
        val sql = CatalogSchema.CREATE_STATEMENTS.joinToString("\n")
        assertTrue(sql.contains("idx_upload_queue_due"))
        assertTrue(sql.contains("idx_download_queue_due"))
    }
}
