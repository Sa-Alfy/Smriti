package dev.smriti.app

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import dev.smriti.app.data.catalog.CatalogDatabase
import dev.smriti.app.ui.gallery.AssetDetailActivity
import dev.smriti.app.ui.gallery.GalleryGridAdapter
import dev.smriti.app.ui.gallery.GalleryStateMapper
import dev.smriti.app.ui.gallery.GalleryUiState
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Views/RecyclerView gallery bound to the local SQLite catalog.
 *
 * Uses real parameterized SQLite catalog search (filename, date, MIME type,
 * and SHA-256 prefix) and passes the active query into [AssetDetailActivity]
 * so one-by-one viewer navigation stays bound to catalog order.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var catalogDatabase: CatalogDatabase
    private lateinit var gridAdapter: GalleryGridAdapter
    private lateinit var executor: ExecutorService

    private lateinit var searchInput: EditText
    private lateinit var recyclerView: RecyclerView
    private lateinit var loadingContainer: View
    private lateinit var emptyContainer: View
    private lateinit var errorContainer: View
    private lateinit var errorMessageText: TextView
    private lateinit var searchEmptyContainer: View
    private lateinit var searchEmptyText: TextView

    private val queryGeneration = AtomicInteger(0)
    private var currentState: GalleryUiState = GalleryUiState.Loading

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        catalogDatabase = CatalogDatabase(this)
        executor = Executors.newSingleThreadExecutor()

        searchInput = findViewById(R.id.searchPlaceholderInput)
        recyclerView = findViewById(R.id.galleryRecyclerView)
        loadingContainer = findViewById(R.id.loadingContainer)
        emptyContainer = findViewById(R.id.emptyContainer)
        errorContainer = findViewById(R.id.errorContainer)
        errorMessageText = findViewById(R.id.errorMessageText)
        searchEmptyContainer = findViewById(R.id.searchEmptyContainer)
        searchEmptyText = findViewById(R.id.searchEmptyText)

        gridAdapter = GalleryGridAdapter { item ->
            val activeQuery = searchInput.text?.toString().orEmpty()
            startActivity(AssetDetailActivity.createIntent(this, item, activeQuery))
        }
        recyclerView.layoutManager = GridLayoutManager(this, GRID_SPAN_COUNT)
        recyclerView.adapter = gridAdapter

        findViewById<Button>(R.id.retryButton).setOnClickListener {
            loadCatalogAssets(showLoading = true)
        }
        findViewById<Button>(R.id.clearSearchButton).setOnClickListener {
            searchInput.setText("")
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                loadCatalogAssets(showLoading = false)
            }
        })

        renderState(GalleryUiState.Loading)
        loadCatalogAssets(showLoading = true)
    }

    override fun onDestroy() {
        executor.shutdownNow()
        catalogDatabase.close()
        super.onDestroy()
    }

    private fun loadCatalogAssets(showLoading: Boolean) {
        val generation = queryGeneration.incrementAndGet()
        val activeQuery = searchInput.text?.toString().orEmpty()
        if (showLoading) {
            renderState(GalleryUiState.Loading)
        }
        executor.execute {
            val nextState = try {
                val records = catalogDatabase.searchVisibleAssets(activeQuery)
                GalleryStateMapper.fromRecords(
                    records = records,
                    query = activeQuery,
                    filteredByCatalog = true,
                )
            } catch (error: Throwable) {
                GalleryStateMapper.fromFailure(error)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed && queryGeneration.get() == generation) {
                    renderState(nextState)
                }
            }
        }
    }

    private fun renderState(state: GalleryUiState) {
        currentState = state
        loadingContainer.visibility = View.GONE
        emptyContainer.visibility = View.GONE
        errorContainer.visibility = View.GONE
        recyclerView.visibility = View.GONE
        searchEmptyContainer.visibility = View.GONE

        when (state) {
            GalleryUiState.Loading -> {
                loadingContainer.visibility = View.VISIBLE
            }
            GalleryUiState.Empty -> {
                emptyContainer.visibility = View.VISIBLE
            }
            is GalleryUiState.Error -> {
                errorMessageText.text = state.message
                errorContainer.visibility = View.VISIBLE
            }
            is GalleryUiState.Content -> {
                if (state.isSearchEmpty) {
                    searchEmptyText.text = getString(
                        R.string.gallery_search_empty_message,
                        state.query.trim(),
                    )
                    searchEmptyContainer.visibility = View.VISIBLE
                    gridAdapter.submitList(emptyList())
                } else {
                    recyclerView.visibility = View.VISIBLE
                    gridAdapter.submitList(state.visibleItems)
                }
            }
        }
    }

    companion object {
        private const val GRID_SPAN_COUNT = 3
    }
}
