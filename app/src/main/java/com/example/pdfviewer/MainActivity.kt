package com.example.pdfviewer

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private val viewModel: PdfViewModel by viewModels()

    private lateinit var toolbar: MaterialToolbar
    private lateinit var pages: ZoomableRecyclerView
    private lateinit var empty: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pageIndicator: TextView
    private lateinit var fab: ExtendedFloatingActionButton
    private lateinit var layoutManager: LinearLayoutManager

    private var adapter: PageAdapter? = null

    private val pickPdf = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.open(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        toolbar = findViewById(R.id.toolbar)
        pages = findViewById(R.id.pages)
        empty = findViewById(R.id.empty)
        progress = findViewById(R.id.progress)
        pageIndicator = findViewById(R.id.page_indicator)
        fab = findViewById(R.id.fab_open)
        setSupportActionBar(toolbar)

        layoutManager = LinearLayoutManager(this)
        pages.layoutManager = layoutManager
        pages.setHasFixedSize(true)
        pages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = updatePageIndicator()
        })
        pages.onZoomSettled = { scale -> adapter?.renderScale = scale }

        fab.setOnClickListener { openPicker() }

        // Opened from another app (file manager, browser, email attachment).
        if (savedInstanceState == null && intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { viewModel.open(it) }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect(::render)
            }
        }
    }

    private fun render(state: UiState) {
        progress.visibility = if (state is UiState.Loading) View.VISIBLE else View.GONE
        pages.visibility = if (state is UiState.Loaded) View.VISIBLE else View.GONE
        pageIndicator.visibility = if (state is UiState.Loaded) View.VISIBLE else View.GONE
        empty.visibility = if (state is UiState.Empty || state is UiState.Error) View.VISIBLE else View.GONE
        invalidateOptionsMenu()

        when (state) {
            UiState.Empty, UiState.Loading -> {
                supportActionBar?.title = getString(R.string.app_name)
                empty.setText(R.string.empty_message)
                detachAdapter()
            }
            is UiState.Error -> {
                supportActionBar?.title = getString(R.string.app_name)
                empty.text = state.message
                detachAdapter()
                fab.extend()
            }
            is UiState.Loaded -> {
                supportActionBar?.title = state.document.title
                if (adapter == null) {
                    adapter = PageAdapter(state.document, viewModel.bitmapCache, lifecycleScope)
                    pages.resetZoom()
                    pages.adapter = adapter
                    layoutManager.scrollToPosition(viewModel.currentPage)
                    pages.post { updatePageIndicator() }
                }
                fab.shrink()
            }
        }
    }

    private fun detachAdapter() {
        adapter = null
        pages.adapter = null
    }

    private fun updatePageIndicator() {
        val count = adapter?.itemCount ?: return
        val first = layoutManager.findFirstVisibleItemPosition()
        if (first == RecyclerView.NO_POSITION) return
        viewModel.currentPage = first
        pageIndicator.text = getString(R.string.page_indicator, first + 1, count)
    }

    private fun openPicker() = pickPdf.launch(arrayOf("application/pdf"))

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_go_to_page).isVisible = viewModel.state.value is UiState.Loaded
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_open -> { openPicker(); true }
        R.id.action_go_to_page -> { showGoToPageDialog(); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun showGoToPageDialog() {
        val count = adapter?.itemCount ?: return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.page_number_hint, count)
        }
        val padding = (20 * resources.displayMetrics.density).toInt()
        val container = android.widget.FrameLayout(this).apply {
            setPadding(padding, padding / 2, padding, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.go_to_page)
            .setView(container)
            .setPositiveButton(R.string.go) { _, _ ->
                val page = input.text.toString().toIntOrNull()
                if (page == null || page !in 1..count) {
                    Toast.makeText(this, getString(R.string.invalid_page, count), Toast.LENGTH_SHORT).show()
                } else {
                    layoutManager.scrollToPositionWithOffset(page - 1, 0)
                    pages.post { updatePageIndicator() }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let { viewModel.open(it) }
    }
}
