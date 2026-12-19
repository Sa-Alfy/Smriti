package dev.smriti.app.ui.gallery

/**
 * Pure Kotlin one-by-one viewer navigation bound strictly to catalog order.
 */
internal data class AssetViewerNavigator(
    val orderedAssetIds: List<String>,
    val currentIndex: Int,
) {
    val totalCount: Int
        get() = orderedAssetIds.size

    val currentAssetId: String?
        get() = orderedAssetIds.getOrNull(currentIndex)

    val hasPrevious: Boolean
        get() = currentIndex > 0 && orderedAssetIds.isNotEmpty()

    val hasNext: Boolean
        get() = currentIndex >= 0 && currentIndex < orderedAssetIds.lastIndex

    val positionLabel: String
        get() = if (currentAssetId == null) "0 of 0" else "${currentIndex + 1} of $totalCount"

    fun previous(): AssetViewerNavigator =
        if (hasPrevious) copy(currentIndex = currentIndex - 1) else this

    fun next(): AssetViewerNavigator =
        if (hasNext) copy(currentIndex = currentIndex + 1) else this

    fun goTo(assetId: String): AssetViewerNavigator {
        val idx = orderedAssetIds.indexOf(assetId)
        return if (idx >= 0) copy(currentIndex = idx) else this
    }

    companion object {
        fun create(orderedAssetIds: List<String>, initialAssetId: String?): AssetViewerNavigator {
            if (orderedAssetIds.isEmpty()) {
                return AssetViewerNavigator(emptyList(), -1)
            }
            val found = initialAssetId?.let { orderedAssetIds.indexOf(it) } ?: -1
            val startIndex = if (found >= 0) found else 0
            return AssetViewerNavigator(orderedAssetIds, startIndex)
        }
    }
}
