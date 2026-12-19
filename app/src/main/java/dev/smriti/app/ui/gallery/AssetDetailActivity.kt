package dev.smriti.app.ui.gallery

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import dev.smriti.app.R

/**
 * Placeholder detail screen for a single catalog asset.
 *
 * Display-copy download and on-demand original retrieval are deferred until
 * TDLib login (M2), identity split (M3), and round-trip transfer (M4).
 */
class AssetDetailActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_asset_detail)

        val backButton: ImageButton = findViewById(R.id.detailBackButton)
        backButton.setOnClickListener { finish() }

        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val mimeType = intent.getStringExtra(EXTRA_MIME).orEmpty()
        val size = intent.getStringExtra(EXTRA_SIZE).orEmpty()
        val shaPrefix = intent.getStringExtra(EXTRA_SHA_PREFIX).orEmpty()
        val takenAt = intent.getStringExtra(EXTRA_TAKEN_AT)
            ?: getString(R.string.detail_unknown)
        val dimensions = intent.getStringExtra(EXTRA_DIMENSIONS)
            ?: getString(R.string.detail_unknown)

        findViewById<TextView>(R.id.detailNameText).text = name
        findViewById<TextView>(R.id.detailMimeText).text =
            getString(R.string.detail_mime_format, mimeType)
        findViewById<TextView>(R.id.detailSizeText).text =
            getString(R.string.detail_size_format, size)
        findViewById<TextView>(R.id.detailDimensionsText).text =
            getString(R.string.detail_dimensions_format, dimensions)
        findViewById<TextView>(R.id.detailTakenAtText).text =
            getString(R.string.detail_taken_at_format, takenAt)
        findViewById<TextView>(R.id.detailShaPrefixText).text =
            getString(R.string.detail_sha_format, shaPrefix)
    }

    companion object {
        private const val EXTRA_ASSET_ID = "dev.smriti.app.extra.ASSET_ID"
        private const val EXTRA_NAME = "dev.smriti.app.extra.NAME"
        private const val EXTRA_MIME = "dev.smriti.app.extra.MIME"
        private const val EXTRA_SIZE = "dev.smriti.app.extra.SIZE"
        private const val EXTRA_SHA_PREFIX = "dev.smriti.app.extra.SHA_PREFIX"
        private const val EXTRA_TAKEN_AT = "dev.smriti.app.extra.TAKEN_AT"
        private const val EXTRA_DIMENSIONS = "dev.smriti.app.extra.DIMENSIONS"

        internal fun createIntent(context: Context, item: GalleryAssetItem): Intent =
            Intent(context, AssetDetailActivity::class.java).apply {
                putExtra(EXTRA_ASSET_ID, item.assetId)
                putExtra(EXTRA_NAME, item.originalName)
                putExtra(EXTRA_MIME, item.mimeType)
                putExtra(EXTRA_SIZE, item.formattedSize)
                putExtra(EXTRA_SHA_PREFIX, item.sha256Prefix)
                putExtra(EXTRA_TAKEN_AT, item.takenAtUtc)
                putExtra(EXTRA_DIMENSIONS, item.dimensionsLabel)
            }
    }
}
