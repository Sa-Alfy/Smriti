package dev.smriti.app.ui.gallery

import dev.smriti.app.data.catalog.AssetRecord

/**
 * Screen states for the Smriti gallery skeleton.
 */
internal sealed interface GalleryUiState {
    data object Loading : GalleryUiState

    data object Empty : GalleryUiState

    data class Content(
        val items: List<GalleryAssetItem>,
        val query: String = "",
        val filteredByCatalog: Boolean = false,
    ) : GalleryUiState {
        val visibleItems: List<GalleryAssetItem>
            get() = if (filteredByCatalog) items else GalleryAssetItem.filterByQuery(items, query)

        val isSearchEmpty: Boolean
            get() = query.isNotBlank() && visibleItems.isEmpty()
    }

    data class Error(val message: String) : GalleryUiState
}

/**
 * Pure state transitions for the gallery screen. Enforces soft-hide
 * (`AssetRecord.hidden`) per the add-only catalog rule (DESIGN.md §4 & §7).
 */
internal object GalleryStateMapper {
    private const val DEFAULT_ERROR_MESSAGE = "Unable to load local catalog."

    fun fromRecords(
        records: List<AssetRecord>,
        query: String = "",
        filteredByCatalog: Boolean = false,
    ): GalleryUiState {
        val visible = records
            .asSequence()
            .filterNot { it.hidden }
            .map(GalleryAssetItem::fromRecord)
            .sortedWith(
                compareByDescending<GalleryAssetItem, String?>(nullsFirst()) { it.takenAtUtc }
                    .thenBy { it.originalName.lowercase() },
            )
            .toList()
        return when {
            visible.isEmpty() && query.isBlank() -> GalleryUiState.Empty
            else -> GalleryUiState.Content(
                items = visible,
                query = query,
                filteredByCatalog = filteredByCatalog,
            )
        }
    }

    fun withQuery(current: GalleryUiState, query: String): GalleryUiState =
        when (current) {
            is GalleryUiState.Content -> current.copy(query = query)
            GalleryUiState.Loading,
            GalleryUiState.Empty,
            is GalleryUiState.Error,
            -> current
        }

    fun fromFailure(error: Throwable): GalleryUiState.Error {
        val message = error.message?.trim().takeUnless { it.isNullOrEmpty() }
            ?: DEFAULT_ERROR_MESSAGE
        return GalleryUiState.Error(message)
    }
}
