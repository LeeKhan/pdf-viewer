package com.example.pdfviewer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class LibraryViewModel(app: Application) : AndroidViewModel(app) {

    private val repository = app.app.books
    val books: StateFlow<List<Book>> = repository.books

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** One-off messages for a snackbar. */
    val messages = _messages.receiveAsFlow()

    init {
        viewModelScope.launch { repository.load() }
    }

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _importing.value = true
            val res = getApplication<Application>().resources
            var added = 0
            val failed = mutableListOf<String>()
            for (uri in uris) {
                try {
                    repository.import(uri)
                    added++
                } catch (e: Exception) {
                    failed += PdfDocument.displayName(getApplication(), uri) ?: uri.lastPathSegment.orEmpty()
                }
            }
            _importing.value = false
            if (added > 0) _messages.send(res.getQuantityString(R.plurals.books_added, added, added))
            if (failed.isNotEmpty()) _messages.send(res.getString(R.string.error_import, failed.joinToString()))
        }
    }

    fun remove(book: Book) {
        viewModelScope.launch { repository.remove(book) }
    }
}
