package com.example.pdfviewer

import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/** The bookshelf: every PDF the user has added, most recently read first. */
class LibraryActivity : AppCompatActivity() {

    private val viewModel: LibraryViewModel by viewModels()

    private val pickPdfs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.import(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_library)
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))

        val shelf = findViewById<RecyclerView>(R.id.shelf)
        val empty = findViewById<TextView>(R.id.empty)
        val importing = findViewById<LinearProgressIndicator>(R.id.importing)
        val fab = findViewById<ExtendedFloatingActionButton>(R.id.fab_add)

        val columns = (resources.configuration.screenWidthDp / 140).coerceAtLeast(2)
        shelf.layoutManager = GridLayoutManager(this, columns)
        val adapter = BookAdapter(
            app.books, lifecycleScope,
            onOpen = { startActivity(ReaderActivity.intent(this, it.id)) },
            onLongPress = ::confirmRemove,
        )
        shelf.adapter = adapter

        fab.setOnClickListener { pickPdfs.launch(arrayOf("application/pdf")) }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.books.collect { books ->
                        adapter.submitList(books.sortedByDescending { maxOf(it.lastOpened, it.added) })
                        empty.visibility = if (books.isEmpty()) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.importing.collect { importing.visibility = if (it) View.VISIBLE else View.GONE }
                }
                launch {
                    viewModel.messages.collect { Snackbar.make(shelf, it, Snackbar.LENGTH_LONG).setAnchorView(fab).show() }
                }
            }
        }
    }

    private fun confirmRemove(book: Book) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.remove_title, book.title))
            .setMessage(if (book.ownsFile) R.string.remove_message_copy else R.string.remove_message_link)
            .setPositiveButton(R.string.remove) { _, _ -> viewModel.remove(book) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.library_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_theme -> { showThemeDialog(); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun showThemeDialog() {
        val settings = app.settings
        val modes = ThemeMode.entries
        val labels = arrayOf(getString(R.string.theme_system), getString(R.string.theme_light), getString(R.string.theme_dark))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.theme)
            .setSingleChoiceItems(labels, modes.indexOf(settings.theme)) { dialog, which ->
                dialog.dismiss()
                settings.theme = modes[which]
            }
            .show()
    }
}
