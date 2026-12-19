package dev.smriti.app.ui.gallery

import dev.smriti.app.data.catalog.AssetRecord
import java.util.Locale

/**
 * UI model for a single gallery grid cell, bound directly to [AssetRecord]
 * from `dev.smriti.app.data.catalog` (DESIGN.md §7).
 *
 * Pure Kotlin (no Android framework dependencies) so formatting, filtering,
 * and accessibility text are unit-tested on the JVM.
 */
internal data class GalleryAssetItem(
    val assetId: String,
    val originalName: String,
    val mimeType: String,
    val byteSize: Long,
    val sha256Prefix: String,
    val takenAtUtc: String?,
    val width: Int?,
    val height: Int?,
) {
    val isVideo: Boolean
        get() = mimeType.startsWith("video/", ignoreCase = true)

    val dimensionsLabel: String?
        get() = if (width != null && height != null) "$width × $height" else null

    val formattedSize: String
        get() = formatByteSize(byteSize)

    val accessibilityLabel: String
        get() = buildString {
            append(if (isVideo) "Video" else "Photo")
            append(", ")
            append(originalName)
            append(", ")
            append(formattedSize)
            if (!takenAtUtc.isNullOrBlank()) {
                append(", taken ")
                append(takenAtUtc)
            } else {
                append(", capture date unknown")
            }
            if (width != null && height != null) {
                append(", $width by $height")
            }
        }

    companion object {
        private const val SHA_PREFIX_LENGTH = 8

        fun fromRecord(record: AssetRecord): GalleryAssetItem = GalleryAssetItem(
            assetId = record.assetId,
            originalName = record.originalName,
            mimeType = record.mimeType,
            byteSize = record.byteSize,
            sha256Prefix = record.sha256.take(SHA_PREFIX_LENGTH),
            takenAtUtc = record.takenAtUtc?.takeIf { it.isNotBlank() },
            width = record.width,
            height = record.height,
        )

        fun formatByteSize(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1_024L -> "$safe B"
                safe < 1_024L * 1_024L ->
                    String.format(Locale.US, "%.1f KB", safe / 1_024.0)
                safe < 1_024L * 1_024L * 1_024L ->
                    String.format(Locale.US, "%.1f MB", safe / (1_024.0 * 1_024.0))
                else ->
                    String.format(Locale.US, "%.2f GB", safe / (1_024.0 * 1_024.0 * 1_024.0))
            }
        }

        /**
         * Temporary local metadata filter while face/name search stays
         * deferred to Phase 5 (PC-only YuNet + SFace, DESIGN.md §10).
         */
        fun filterByQuery(
            items: List<GalleryAssetItem>,
            query: String,
        ): List<GalleryAssetItem> {
            val normalized = query.trim().lowercase(Locale.ROOT)
            if (normalized.isEmpty()) return items
            return items.filter { item ->
                item.originalName.lowercase(Locale.ROOT).contains(normalized) ||
                    item.mimeType.lowercase(Locale.ROOT).contains(normalized) ||
                    item.sha256Prefix.lowercase(Locale.ROOT).contains(normalized) ||
                    item.takenAtUtc?.lowercase(Locale.ROOT)?.contains(normalized) == true
            }
        }
    }
}
