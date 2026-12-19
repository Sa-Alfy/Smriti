package dev.smriti.app.domain

import java.util.Locale

/**
 * Domain model for future Phase 5 **PC-only** face/name tags (YuNet + SFace).
 *
 * Privacy invariants:
 * - No face recognition runs on the phone.
 * - No face embeddings, landmarks, bounding boxes, or biometric templates are
 *   stored on Android.
 * - Android stores/reads only opaque person labels mapped to `asset_id`s
 *   exported later by the user's own PC pipeline.
 */
internal data class PersonTag(
    val tagId: String,
    val displayLabel: String,
    val assetIds: Set<String>,
    val source: PersonTagSource = PersonTagSource.PC_YUNET_SFACE,
) {
    init {
        require(tagId.isNotBlank()) { "tagId must not be blank" }
        require(displayLabel.isNotBlank()) { "displayLabel must not be blank" }
    }

    val normalizedLabel: String
        get() = displayLabel.trim().lowercase(Locale.ROOT)
}

/** Provenance of a person tag; biometric inference is PC-only in Phase 5. */
internal enum class PersonTagSource {
    PC_YUNET_SFACE,
    USER_MANUAL,
}

/** Parsed `person:` / `name:` search token for future PC-tag lookup. */
internal data class PersonSearchToken(
    val prefix: String,
    val rawValue: String,
    val normalizedValue: String,
)

/**
 * Result of separating person-tag tokens (`person:` / `name:`) from ordinary
 * catalog search text.
 *
 * Note: [dev.smriti.app.data.catalog.CatalogSearchQuery] continues to treat
 * `name:` as a filename (`original_name`) filter in Phase 1 SQLite search.
 * This parser prepares safe, explicit token extraction for Phase 5 PC-only
 * person-tag results without altering existing catalog search behavior.
 */
internal data class ParsedPersonSearch(
    val personTokens: List<PersonSearchToken>,
    val remainingCatalogQuery: String,
)

internal object PersonTagSearchParser {
    private val SUPPORTED_PREFIXES = listOf("person:", "name:")

    /**
     * Extracts `person:<label>` and `name:<label>` tokens from [rawQuery].
     * Empty token values (e.g. `"person:"`) are safely ignored.
     * Any other tokens are preserved in [ParsedPersonSearch.remainingCatalogQuery].
     */
    fun parse(rawQuery: String): ParsedPersonSearch {
        val parts = rawQuery.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

        val personTokens = mutableListOf<PersonSearchToken>()
        val remaining = mutableListOf<String>()

        for (token in parts) {
            val lower = token.lowercase(Locale.ROOT)
            val matchedPrefix = SUPPORTED_PREFIXES.firstOrNull { lower.startsWith(it) }
            if (matchedPrefix != null) {
                val value = token.substring(matchedPrefix.length).trim()
                if (value.isNotEmpty()) {
                    personTokens.add(
                        PersonSearchToken(
                            prefix = matchedPrefix.removeSuffix(":"),
                            rawValue = value,
                            normalizedValue = value.lowercase(Locale.ROOT),
                        ),
                    )
                }
            } else {
                remaining.add(token)
            }
        }

        return ParsedPersonSearch(
            personTokens = personTokens,
            remainingCatalogQuery = remaining.joinToString(" "),
        )
    }

    /**
     * Resolves [tokens] against [tags] using AND semantics across tokens and
     * case-insensitive substring matching on [PersonTag.displayLabel].
     * Returns matching `asset_id`s; returns empty set when [tokens] is empty.
     */
    fun resolveMatchingAssetIds(
        tokens: List<PersonSearchToken>,
        tags: List<PersonTag>,
    ): Set<String> {
        if (tokens.isEmpty() || tags.isEmpty()) return emptySet()

        var intersection: Set<String>? = null
        for (token in tokens) {
            val matchesForToken = tags
                .filter { it.normalizedLabel.contains(token.normalizedValue) }
                .flatMapTo(mutableSetOf()) { it.assetIds }

            intersection = if (intersection == null) {
                matchesForToken
            } else {
                intersection.intersect(matchesForToken)
            }
            if (intersection.isEmpty()) return emptySet()
        }
        return intersection.orEmpty()
    }
}
