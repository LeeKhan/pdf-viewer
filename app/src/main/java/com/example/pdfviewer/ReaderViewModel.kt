package com.example.pdfviewer

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.FileNotFoundException

sealed interface ReaderState {
    data object Loading : ReaderState
    data class Loaded(val book: Book, val document: PdfDocument) : ReaderState
    data class Error(val message: String) : ReaderState
}

private class NotOnShelfException : Exception()

/** Holds the open book across configuration changes and saves reading progress. */
class ReaderViewModel(app: Application) : AndroidViewModel(app) {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val pdfDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val repository = app.app.books

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    /** Set once the first open request was made, so rotation doesn't reopen. */
    var started = false
        private set

    /** First page currently on screen (0-based). */
    var currentPage = 0

    /** Rendered pages keyed by page index, sized at 1/4 of the app's heap. */
    val bitmapCache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    fun openBook(id: String) = start { repository.get(id) ?: throw NotOnShelfException() }

    /** Opened from another app: add to the shelf first, then read. */
    fun importAndOpen(uri: Uri) = start { repository.import(uri) }

    private fun start(findBook: suspend () -> Book) {
        started = true
        viewModelScope.launch {
            _state.value = try {
                val book = findBook()
                val doc = PdfDocument.open(app(), book.uri, pdfDispatcher)
                currentPage = book.lastPage.coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
                repository.update(book.id) { it.copy(lastOpened = System.currentTimeMillis()) }
                ReaderState.Loaded(book, doc)
            } catch (e: NotOnShelfException) {
                ReaderState.Error(app().getString(R.string.error_not_on_shelf))
            } catch (e: PasswordProtectedException) {
                ReaderState.Error(app().getString(R.string.error_protected))
            } catch (e: SecurityException) {
                ReaderState.Error(app().getString(R.string.error_missing))
            } catch (e: FileNotFoundException) {
                ReaderState.Error(app().getString(R.string.error_missing))
            } catch (e: Exception) {
                ReaderState.Error(app().getString(R.string.error_open, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun saveProgress() {
        val loaded = _state.value as? ReaderState.Loaded ?: return
        val page = currentPage
        repository.update(loaded.book.id) { it.copy(lastPage = page, lastOpened = System.currentTimeMillis()) }
    }

    private fun app() = getApplication<Application>()

    override fun onCleared() {
        bitmapCache.evictAll()
        (_state.value as? ReaderState.Loaded)?.document?.let { doc ->
            // Close on the PDF thread so it never happens mid-render.
            CoroutineScope(pdfDispatcher).launch { doc.close() }
        }
    }
}
