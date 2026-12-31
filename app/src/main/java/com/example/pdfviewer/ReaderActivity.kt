package com.example.pdfviewer

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class ReaderActivity : AppCompatActivity() {

    private val viewModel: ReaderViewModel by viewModels()
    private val settings by lazy { app.settings }

    private lateinit var pages: ZoomableRecyclerView
    private lateinit var message: TextView
    private lateinit var progress: ProgressBar
    private lateinit var pageIndicator: TextView
    private lateinit var layoutManager: LinearLayoutManager

    private var adapter: SpreadAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_reader)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        pages = findViewById(R.id.pages)
        message = findViewById(R.id.message)
        progress = findViewById(R.id.progress)
        pageIndicator = findViewById(R.id.page_indicator)

        layoutManager = LinearLayoutManager(this)
        pages.layoutManager = layoutManager
        pages.setHasFixedSize(true)
        pages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) = updatePageIndicator()
        })
        pages.onZoomSettled = { scale -> adapter?.renderScale = scale }

        if (!viewModel.started) {
            val bookId = intent.getStringExtra(EXTRA_BOOK_ID)
            val data = intent.data
            when {
                bookId != null -> viewModel.openBook(bookId)
                intent.action == Intent.ACTION_VIEW && data != null -> viewModel.importAndOpen(data)
                else -> finish()
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    private fun render(state: ReaderState) {
        progress.visibility = if (state is ReaderState.Loading) View.VISIBLE else View.GONE
        pages.visibility = if (state is ReaderState.Loaded) View.VISIBLE else View.GONE
        pageIndicator.visibility = pages.visibility
        message.visibility = if (state is ReaderState.Error) View.VISIBLE else View.GONE
        invalidateOptionsMenu()

        when (state) {
            ReaderState.Loading -> Unit
            is ReaderState.Error -> message.text = state.message
            is ReaderState.Loaded -> {
                supportActionBar?.title = state.book.title
                if (adapter?.document !== state.document) {
                    adapter = SpreadAdapter(
                        state.document, viewModel.bitmapCache, lifecycleScope,
                        settings.viewMode, settings.darkPages,
                    )
                    pages.adapter = adapter
                    scrollToPage(viewModel.currentPage)
                }
            }
        }
    }

    private fun scrollToPage(page: Int) {
        val a = adapter ?: return
        layoutManager.scrollToPositionWithOffset(a.rowOf(page), 0)
        viewModel.currentPage = page
        pages.post { updatePageIndicator() }
    }

    private fun updatePageIndicator() {
        val a = adapter ?: return
        val row = layoutManager.findFirstVisibleItemPosition()
        if (row == RecyclerView.NO_POSITION) return
        val shown = a.pagesIn(row)
        viewModel.currentPage = shown.first()
        val total = a.document.pageCount
        pageIndicator.text = if (shown.size == 1) getString(R.string.page_indicator, shown[0] + 1, total)
        else getString(R.string.page_range_indicator, shown[0] + 1, shown[1] + 1, total)
    }

    private fun setViewMode(mode: ViewMode) {
        settings.viewMode = mode
        val page = viewModel.currentPage
        pages.resetZoom()
        adapter?.renderScale = 1f
        adapter?.mode = mode
        scrollToPage(page)
        invalidateOptionsMenu()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.reader_menu, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        val loaded = viewModel.state.value is ReaderState.Loaded
        listOf(R.id.action_go_to_page, R.id.action_view_mode, R.id.action_dark_pages)
            .forEach { menu.findItem(it).isVisible = loaded }
        menu.findItem(R.id.action_dark_pages).isChecked = settings.darkPages
        menu.findItem(
            when (settings.viewMode) {
                ViewMode.SINGLE -> R.id.mode_single
                ViewMode.TWO_PAGE -> R.id.mode_two_page
                ViewMode.TWO_PAGE_COVER -> R.id.mode_two_page_cover
            }
        ).isChecked = true
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.action_go_to_page -> showGoToPageDialog()
            R.id.mode_single -> setViewMode(ViewMode.SINGLE)
            R.id.mode_two_page -> setViewMode(ViewMode.TWO_PAGE)
            R.id.mode_two_page_cover -> setViewMode(ViewMode.TWO_PAGE_COVER)
            R.id.action_dark_pages -> {
                settings.darkPages = !settings.darkPages
                adapter?.darkPages = settings.darkPages
                invalidateOptionsMenu()
            }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    private fun showGoToPageDialog() {
        val count = adapter?.document?.pageCount ?: return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = getString(R.string.page_number_hint, count)
        }
        val padding = (20 * resources.displayMetrics.density).toInt()
        val container = FrameLayout(this).apply {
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
                    pages.resetZoom()
                    adapter?.renderScale = 1f
                    scrollToPage(page - 1)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onPause() {
        super.onPause()
        viewModel.saveProgress()
    }

    companion object {
        private const val EXTRA_BOOK_ID = "book_id"

        fun intent(context: Context, bookId: String) =
            Intent(context, ReaderActivity::class.java).putExtra(EXTRA_BOOK_ID, bookId)
    }
}
