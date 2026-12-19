package dev.smriti.app.ui.gallery

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import dev.smriti.app.R

internal class GalleryGridAdapter(
    private val onItemClick: (GalleryAssetItem) -> Unit,
) : ListAdapter<GalleryAssetItem, GalleryGridAdapter.AssetViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AssetViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_gallery_asset, parent, false)
        return AssetViewHolder(view, onItemClick)
    }

    override fun onBindViewHolder(holder: AssetViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    class AssetViewHolder(
        itemView: View,
        private val onItemClick: (GalleryAssetItem) -> Unit,
    ) : RecyclerView.ViewHolder(itemView) {
        private val kindBadge: TextView = itemView.findViewById(R.id.assetKindBadge)
        private val nameText: TextView = itemView.findViewById(R.id.assetNameText)
        private val metaText: TextView = itemView.findViewById(R.id.assetMetaText)

        fun bind(item: GalleryAssetItem) {
            val resources = itemView.resources
            kindBadge.text = if (item.isVideo) {
                resources.getString(R.string.asset_kind_video)
            } else {
                resources.getString(R.string.asset_kind_photo)
            }
            nameText.text = item.originalName
            metaText.text = item.formattedSize
            itemView.contentDescription = item.accessibilityLabel
            itemView.setOnClickListener { onItemClick(item) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<GalleryAssetItem>() {
        override fun areItemsTheSame(
            oldItem: GalleryAssetItem,
            newItem: GalleryAssetItem,
        ): Boolean = oldItem.assetId == newItem.assetId

        override fun areContentsTheSame(
            oldItem: GalleryAssetItem,
            newItem: GalleryAssetItem,
        ): Boolean = oldItem == newItem
    }
}
