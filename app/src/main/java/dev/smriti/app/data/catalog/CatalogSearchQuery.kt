package dev.smriti.app.data.catalog

import java.util.Locale

/**
 * Builds parameterized SQLite queries over `assets` (DESIGN.md §7).
 *
 * Searches only columns that exist in catalog schema v1:
 * - `original_name` (substring)
 * - `taken_at_utc` (substring, e.g. `2025-12`)
 * - `mime_type` (substring, e.g. `video/` or `image/jpeg`)
 * - `sha256` (prefix match on hex tokens)
 *
 * Face/name search remains deferred to Phase 5 (PC-only YuNet + SFace).
 */
internal data class CatalogSearchQuery(
    val selection: String,
    val selectionArgs: Array<String>,
    val orderBy: String = DEFAULT_ORDER_BY,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CatalogSearchQuery) return false
        return selection == other.selection &&
            selectionArgs.contentEquals(other.selectionArgs) &&
            orderBy == other.orderBy
    }

    override fun hashCode(): Int {
        var result = selection.hashCode()
        result = 31 * result + selectionArgs.contentHashCode()
        result = 31 * result + orderBy.hashCode()
        return result
    }

    companion object {
        const val DEFAULT_ORDER_BY = "taken_at_utc DESC, created_at_utc DESC, LOWER(original_name) ASC"
        private const val BASE_SELECTION = "hidden = 0"

        /**
         * Parses [rawQuery] into a safe parameterized SQLite selection.
         *
         * Supports whitespace-separated AND tokens and optional field prefixes:
         * `name:<text>`, `type:<mime>`, `date:<iso>`, `sha:<hex>` / `hash:<hex>`.
         * Plain tokens match name, mime type, date, or (when hex) SHA-256 prefix.
         */
        fun build(rawQuery: String): CatalogSearchQuery {
            val tokens = rawQuery.trim()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }

            if (tokens.isEmpty()) {
                return CatalogSearchQuery(
                    selection = BASE_SELECTION,
                    selectionArgs = emptyArray(),
                )
            }

            val clauses = mutableListOf(BASE_SELECTION)
            val args = mutableListOf<String>()

            for (rawToken in tokens) {
                val lower = rawToken.lowercase(Locale.ROOT)
                when {
                    lower.startsWith("name:") -> {
                        val value = lower.removePrefix("name:")
                        if (value.isNotEmpty()) {
                            clauses.add("LOWER(original_name) LIKE ? ESCAPE '\\'")
                            args.add("%${escapeLike(value)}%")
                        }
                    }
                    lower.startsWith("type:") -> {
                        val value = lower.removePrefix("type:")
                        if (value.isNotEmpty()) {
                            clauses.add("LOWER(mime_type) LIKE ? ESCAPE '\\'")
                            args.add("%${escapeLike(value)}%")
                        }
                    }
                    lower.startsWith("date:") -> {
                        val value = lower.removePrefix("date:")
                        if (value.isNotEmpty()) {
                            clauses.add("LOWER(COALESCE(taken_at_utc, '')) LIKE ? ESCAPE '\\'")
                            args.add("%${escapeLike(value)}%")
                        }
                    }
                    lower.startsWith("sha:") || lower.startsWith("hash:") -> {
                        val value = lower.substringAfter(':')
                        if (value.isNotEmpty()) {
                            clauses.add("LOWER(sha256) LIKE ? ESCAPE '\\'")
                            args.add("${escapeLike(value)}%")
                        }
                    }
                    else -> {
                        val escapedContains = "%${escapeLike(lower)}%"
                        if (isHexToken(lower)) {
                            clauses.add(
                                "(LOWER(original_name) LIKE ? ESCAPE '\\' " +
                                    "OR LOWER(mime_type) LIKE ? ESCAPE '\\' " +
                                    "OR LOWER(COALESCE(taken_at_utc, '')) LIKE ? ESCAPE '\\' " +
                                    "OR LOWER(sha256) LIKE ? ESCAPE '\\')",
                            )
                            args.add(escapedContains)
                            args.add(escapedContains)
                            args.add(escapedContains)
                            args.add("${escapeLike(lower)}%")
                        } else {
                            clauses.add(
                                "(LOWER(original_name) LIKE ? ESCAPE '\\' " +
                                    "OR LOWER(mime_type) LIKE ? ESCAPE '\\' " +
                                    "OR LOWER(COALESCE(taken_at_utc, '')) LIKE ? ESCAPE '\\')",
                            )
                            args.add(escapedContains)
                            args.add(escapedContains)
                            args.add(escapedContains)
                        }
                    }
                }
            }

            return CatalogSearchQuery(
                selection = clauses.joinToString(" AND "),
                selectionArgs = args.toTypedArray(),
            )
        }

        internal fun escapeLike(value: String): String = buildString(value.length) {
            for (c in value) {
                when (c) {
                    '\\', '%', '_' -> {
                        append('\\')
                        append(c)
                    }
                    else -> append(c)
                }
            }
        }

        private fun isHexToken(value: String): Boolean =
            value.isNotEmpty() && value.all { it in '0'..'9' || it in 'a'..'f' }
    }
}
