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

/**
 * Minimal Views/RecyclerView gallery skeleton bound to the local SQLite catalog.
 *
 * Displays honest loading, empty, error, and content states without fake
 * Telegram login, credentials, or sample personal data.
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
    private lateinit var searchEmptyText: TextView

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
        searchEmptyText = findViewById(R.id.searchEmptyText)

        gridAdapter = GalleryGridAdapter { item ->
            startActivity(AssetDetailActivity.createIntent(this, item))
        }
        recyclerView.layoutManager = GridLayoutManager(this, GRID_SPAN_COUNT)
        recyclerView.adapter = gridAdapter

        findViewById<Button>(R.id.retryButton).setOnClickListener {
            loadCatalogAssets()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty()
                renderState(GalleryStateMapper.withQuery(currentState, query))
            }
        })

        renderState(GalleryUiState.Loading)
        loadCatalogAssets()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        catalogDatabase.close()
        super.onDestroy()
    }

    private fun loadCatalogAssets() {
        renderState(GalleryUiState.Loading)
        val activeQuery = searchInput.text?.toString().orEmpty()
        executor.execute {
            val nextState = try {
                val records = catalogDatabase.listVisibleAssets()
                GalleryStateMapper.fromRecords(records, query = activeQuery)
            } catch (error: Throwable) {
                GalleryStateMapper.fromFailure(error)
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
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
        searchEmptyText.visibility = View.GONE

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
                    searchEmptyText.visibility = View.VISIBLE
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
