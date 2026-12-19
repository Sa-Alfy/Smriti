package dev.smriti.app.ui.gallery

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import dev.smriti.app.R
import dev.smriti.app.data.catalog.AssetRecord
import dev.smriti.app.data.catalog.CatalogDatabase
import dev.smriti.app.data.catalog.ChannelMessageRef
import dev.smriti.app.data.catalog.DownloadJob
import dev.smriti.app.domain.DownloadViewState
import dev.smriti.app.domain.DownloadViewStateMapper
import dev.smriti.app.domain.QueueState
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Single-asset detail viewer bound to SQLite catalog order (M5).
 *
 * Supports:
 * - Next/previous one-by-one navigation over the active catalog query order.
 * - Enqueuing/retrying single-asset downloads in `download_queue`.
 * - Honest UI states for `PENDING`, `DOWNLOADING`, `VERIFYING`, `WAITING_RETRY`
 *   (including `FLOOD_WAIT`), `QUARANTINED`, `FAILED_PERMANENT`, and hash-verified display.
 * - Downsampled bitmap decoding to stay safe on low-RAM devices (e.g. Oppo A1k).
 */
class AssetDetailActivity : AppCompatActivity() {

    private lateinit var catalogDatabase: CatalogDatabase
    private lateinit var executor: ExecutorService

    private lateinit var positionText: TextView
    private lateinit var prevButton: Button
    private lateinit var nextButton: Button
    private lateinit var previewImage: ImageView
    private lateinit var previewPlaceholderText: TextView
    private lateinit var downloadStatusText: TextView
    private lateinit var downloadProgress: ProgressBar
    private lateinit var downloadButton: Button

    private lateinit var nameText: TextView
    private lateinit var mimeText: TextView
    private lateinit var sizeText: TextView
    private lateinit var dimensionsText: TextView
    private lateinit var takenAtText: TextView
    private lateinit var shaPrefixText: TextView

    private val loadGeneration = AtomicInteger(0)
    private var activeQuery: String = ""
    private var navigator: AssetViewerNavigator = AssetViewerNavigator.create(emptyList(), null)
    private var currentAsset: AssetRecord? = null
    private var currentMessageRef: ChannelMessageRef? = null
    private var currentDownloadJob: DownloadJob? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_asset_detail)

        catalogDatabase = CatalogDatabase(this)
        executor = Executors.newSingleThreadExecutor()

        findViewById<ImageButton>(R.id.detailBackButton).setOnClickListener { finish() }
        positionText = findViewById(R.id.detailPositionText)
        prevButton = findViewById(R.id.detailPrevButton)
        nextButton = findViewById(R.id.detailNextButton)
        previewImage = findViewById(R.id.detailPreviewImage)
        previewPlaceholderText = findViewById(R.id.detailPreviewPlaceholderText)
        downloadStatusText = findViewById(R.id.detailDownloadStatusText)
        downloadProgress = findViewById(R.id.detailDownloadProgress)
        downloadButton = findViewById(R.id.detailDownloadButton)

        nameText = findViewById(R.id.detailNameText)
        mimeText = findViewById(R.id.detailMimeText)
        sizeText = findViewById(R.id.detailSizeText)
        dimensionsText = findViewById(R.id.detailDimensionsText)
        takenAtText = findViewById(R.id.detailTakenAtText)
        shaPrefixText = findViewById(R.id.detailShaPrefixText)

        activeQuery = intent.getStringExtra(EXTRA_CATALOG_QUERY).orEmpty()
        val initialAssetId = intent.getStringExtra(EXTRA_ASSET_ID)

        // Bind immediate intent metadata while SQLite loads full record + order.
        bindFallbackFromIntent()

        prevButton.setOnClickListener {
            val updated = navigator.previous()
            if (updated.currentAssetId != navigator.currentAssetId) {
                navigator = updated
                loadCurrentAsset()
            }
        }
        nextButton.setOnClickListener {
            val updated = navigator.next()
            if (updated.currentAssetId != navigator.currentAssetId) {
                navigator = updated
                loadCurrentAsset()
            }
        }
        downloadButton.setOnClickListener {
            enqueueOrRetryCurrentAsset()
        }

        loadCatalogOrderAndAsset(initialAssetId)
    }

    override fun onDestroy() {
        executor.shutdownNow()
        catalogDatabase.close()
        super.onDestroy()
    }

    private fun bindFallbackFromIntent() {
        val unknown = getString(R.string.detail_unknown)
        nameText.text = intent.getStringExtra(EXTRA_NAME).orEmpty()
        mimeText.text = getString(R.string.detail_mime_format, intent.getStringExtra(EXTRA_MIME).orEmpty())
        sizeText.text = getString(R.string.detail_size_format, intent.getStringExtra(EXTRA_SIZE).orEmpty())
        dimensionsText.text = getString(
            R.string.detail_dimensions_format,
            intent.getStringExtra(EXTRA_DIMENSIONS) ?: unknown,
        )
        takenAtText.text = getString(
            R.string.detail_taken_at_format,
            intent.getStringExtra(EXTRA_TAKEN_AT) ?: unknown,
        )
        shaPrefixText.text = getString(
            R.string.detail_sha_format,
            intent.getStringExtra(EXTRA_SHA_PREFIX).orEmpty(),
        )
        updateNavigationControls()
    }

    private fun loadCatalogOrderAndAsset(initialAssetId: String?) {
        val gen = loadGeneration.incrementAndGet()
        executor.execute {
            val orderedIds = runCatching { catalogDatabase.listVisibleAssetIds(activeQuery) }
                .getOrDefault(emptyList())
            val nav = AssetViewerNavigator.create(orderedIds, initialAssetId)
            val assetId = nav.currentAssetId ?: initialAssetId
            val payload = assetId?.let { loadAssetBundle(it) }
            runOnUiThread {
                if (!isFinishing && !isDestroyed && loadGeneration.get() == gen) {
                    navigator = nav
                    updateNavigationControls()
                    if (payload != null) {
                        applyAssetBundle(payload)
                    }
                }
            }
        }
    }

    private fun loadCurrentAsset() {
        val assetId = navigator.currentAssetId ?: return
        val gen = loadGeneration.incrementAndGet()
        updateNavigationControls()
        executor.execute {
            val payload = loadAssetBundle(assetId)
            runOnUiThread {
                if (!isFinishing && !isDestroyed && loadGeneration.get() == gen && payload != null) {
                    applyAssetBundle(payload)
                }
            }
        }
    }

    private fun enqueueOrRetryCurrentAsset() {
        val asset = currentAsset ?: return
        val messageRef = currentMessageRef ?: return
        val nowUtc = System.currentTimeMillis()
        val gen = loadGeneration.incrementAndGet()
        executor.execute {
            val existing = catalogDatabase.findLatestDownloadForAsset(asset.assetId)
            if (existing != null &&
                (existing.state == QueueState.WAITING_RETRY || existing.state == QueueState.QUARANTINED)
            ) {
                if (existing.state.canTransitionTo(QueueState.PENDING)) {
                    catalogDatabase.transitionDownload(
                        jobId = existing.jobId,
                        to = QueueState.PENDING,
                        nowUtc = nowUtc,
                    )
                    catalogDatabase.appendJournal(
                        eventType = "download_retry_requested",
                        assetId = asset.assetId,
                        payloadJson = null,
                        nowUtc = nowUtc,
                    )
                }
            } else {
                val targetFile = File(File(filesDir, VIEW_CACHE_DIR), "${asset.assetId}_${asset.originalName}")
                catalogDatabase.enqueueDownload(
                    jobId = "dl-${UUID.randomUUID()}",
                    assetId = asset.assetId,
                    chatId = messageRef.chatId,
                    messageId = messageRef.messageId,
                    targetPath = targetFile.absolutePath,
                    expectedSha256 = asset.sha256,
                    expectedBytes = asset.byteSize,
                    nowUtc = nowUtc,
                )
                catalogDatabase.appendJournal(
                    eventType = "download_enqueued",
                    assetId = asset.assetId,
                    payloadJson = null,
                    nowUtc = nowUtc,
                )
            }
            val payload = loadAssetBundle(asset.assetId)
            runOnUiThread {
                if (!isFinishing && !isDestroyed && loadGeneration.get() == gen && payload != null) {
                    applyAssetBundle(payload)
                }
            }
        }
    }

    private data class AssetBundle(
        val asset: AssetRecord,
        val messageRef: ChannelMessageRef?,
        val downloadJob: DownloadJob?,
        val viewState: DownloadViewState,
        val decodedPreview: Bitmap?,
    )

    private fun loadAssetBundle(assetId: String): AssetBundle? {
        val asset = catalogDatabase.findAssetById(assetId) ?: return null
        // Prefer display copy for one-by-one viewing; fall back to original if linked.
        val messageRef = catalogDatabase.findChannelMessage(assetId, "display", "display")
            ?: catalogDatabase.findChannelMessage(assetId, "originals", "original")
        val downloadJob = catalogDatabase.findLatestDownloadForAsset(assetId)
        val localFile = downloadJob?.let { File(it.targetPath) }
        val fileExists = localFile?.isFile == true
        val viewState = DownloadViewStateMapper.fromSnapshot(
            snapshot = downloadJob?.toSnapshot(),
            nowUtc = System.currentTimeMillis(),
            localFileExists = fileExists,
        )
        val bitmap = if (viewState is DownloadViewState.Ready &&
            asset.mimeType.startsWith("image/", ignoreCase = true)
        ) {
            decodeSampledBitmap(File(viewState.localPath), MAX_PREVIEW_PX)
        } else {
            null
        }
        return AssetBundle(
            asset = asset,
            messageRef = messageRef,
            downloadJob = downloadJob,
            viewState = viewState,
            decodedPreview = bitmap,
        )
    }

    private fun applyAssetBundle(bundle: AssetBundle) {
        currentAsset = bundle.asset
        currentMessageRef = bundle.messageRef
        currentDownloadJob = bundle.downloadJob

        val item = GalleryAssetItem.fromRecord(bundle.asset)
        val unknown = getString(R.string.detail_unknown)
        nameText.text = item.originalName
        mimeText.text = getString(R.string.detail_mime_format, item.mimeType)
        sizeText.text = getString(R.string.detail_size_format, item.formattedSize)
        dimensionsText.text = getString(R.string.detail_dimensions_format, item.dimensionsLabel ?: unknown)
        takenAtText.text = getString(R.string.detail_taken_at_format, item.takenAtUtc ?: unknown)
        shaPrefixText.text = getString(R.string.detail_sha_format, item.sha256Prefix)

        renderDownloadState(bundle.viewState, bundle.messageRef != null, bundle.decodedPreview)
    }

    private fun renderDownloadState(
        state: DownloadViewState,
        hasRemoteMessage: Boolean,
        previewBitmap: Bitmap?,
    ) {
        downloadProgress.visibility = View.GONE
        previewImage.visibility = View.GONE
        previewImage.setImageBitmap(null)
        previewPlaceholderText.visibility = View.VISIBLE
        downloadButton.isEnabled = false
        downloadButton.text = getString(R.string.detail_download_action)

        when (state) {
            DownloadViewState.NotQueued -> {
                if (hasRemoteMessage) {
                    downloadStatusText.text = getString(R.string.detail_status_not_queued)
                    downloadButton.isEnabled = true
                } else {
                    downloadStatusText.text = getString(R.string.detail_status_no_remote_message)
                }
            }
            DownloadViewState.Pending -> {
                downloadStatusText.text = getString(R.string.detail_status_pending)
                downloadProgress.visibility = View.VISIBLE
            }
            DownloadViewState.Downloading -> {
                downloadStatusText.text = getString(R.string.detail_status_downloading)
                downloadProgress.visibility = View.VISIBLE
            }
            DownloadViewState.Verifying -> {
                downloadStatusText.text = getString(R.string.detail_status_verifying)
                downloadProgress.visibility = View.VISIBLE
            }
            is DownloadViewState.Ready -> {
                downloadStatusText.text = getString(R.string.detail_status_ready, state.sha256Prefix)
                if (previewBitmap != null) {
                    previewImage.setImageBitmap(previewBitmap)
                    previewImage.visibility = View.VISIBLE
                    previewPlaceholderText.visibility = View.GONE
                }
            }
            is DownloadViewState.WaitingRetry -> {
                downloadButton.text = getString(R.string.detail_retry_action)
                downloadButton.isEnabled = hasRemoteMessage && state.isDue
                downloadStatusText.text = when {
                    state.isFloodWait -> getString(
                        R.string.detail_status_flood_wait,
                        state.attemptCount,
                        state.nextRetryAtUtc ?: 0L,
                    )
                    state.isDue -> getString(R.string.detail_status_waiting_retry_due, state.attemptCount)
                    else -> getString(
                        R.string.detail_status_waiting_retry_backoff,
                        state.attemptCount,
                        state.nextRetryAtUtc ?: 0L,
                    )
                }
            }
            is DownloadViewState.Quarantined -> {
                downloadButton.text = getString(R.string.detail_retry_action)
                downloadButton.isEnabled = hasRemoteMessage && state.canRetry
                downloadStatusText.text = getString(
                    R.string.detail_status_quarantined,
                    state.lastError ?: getString(R.string.detail_unknown),
                )
            }
            is DownloadViewState.FailedPermanent -> {
                downloadStatusText.text = getString(
                    R.string.detail_status_failed_permanent,
                    state.lastError ?: getString(R.string.detail_unknown),
                )
            }
        }
    }

    private fun updateNavigationControls() {
        positionText.text = navigator.positionLabel
        prevButton.isEnabled = navigator.hasPrevious
        nextButton.isEnabled = navigator.hasNext
    }

    private fun decodeSampledBitmap(file: File, maxDimensionPx: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null
            var sampleSize = 1
            while ((width / sampleSize) > maxDimensionPx || (height / sampleSize) > maxDimensionPx) {
                sampleSize *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(file.absolutePath, options)
        }.getOrNull()
    }

    companion object {
        private const val VIEW_CACHE_DIR = "verified_cache"
        private const val MAX_PREVIEW_PX = 1024

        private const val EXTRA_ASSET_ID = "dev.smriti.app.extra.ASSET_ID"
        private const val EXTRA_NAME = "dev.smriti.app.extra.NAME"
        private const val EXTRA_MIME = "dev.smriti.app.extra.MIME"
        private const val EXTRA_SIZE = "dev.smriti.app.extra.SIZE"
        private const val EXTRA_SHA_PREFIX = "dev.smriti.app.extra.SHA_PREFIX"
        private const val EXTRA_TAKEN_AT = "dev.smriti.app.extra.TAKEN_AT"
        private const val EXTRA_DIMENSIONS = "dev.smriti.app.extra.DIMENSIONS"
        private const val EXTRA_CATALOG_QUERY = "dev.smriti.app.extra.CATALOG_QUERY"

        internal fun createIntent(
            context: Context,
            item: GalleryAssetItem,
            catalogQuery: String = "",
        ): Intent = Intent(context, AssetDetailActivity::class.java).apply {
            putExtra(EXTRA_ASSET_ID, item.assetId)
            putExtra(EXTRA_NAME, item.originalName)
            putExtra(EXTRA_MIME, item.mimeType)
            putExtra(EXTRA_SIZE, item.formattedSize)
            putExtra(EXTRA_SHA_PREFIX, item.sha256Prefix)
            putExtra(EXTRA_TAKEN_AT, item.takenAtUtc)
            putExtra(EXTRA_DIMENSIONS, item.dimensionsLabel)
            putExtra(EXTRA_CATALOG_QUERY, catalogQuery)
        }
    }
}
