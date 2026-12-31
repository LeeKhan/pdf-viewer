package com.example.pdfviewer

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UiState {
    data object Empty : UiState
    data object Loading : UiState
    data class Loaded(val document: PdfDocument) : UiState
    data class Error(val message: String) : UiState
}

/** Holds the open document across configuration changes such as rotation. */
class PdfViewModel(app: Application) : AndroidViewModel(app) {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val pdfDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val _state = MutableStateFlow<UiState>(UiState.Empty)
    val state: StateFlow<UiState> = _state.asStateFlow()

    /** Last page the user was looking at; restored after rotation. */
    var currentPage = 0

    /** Rendered pages, keyed by page index. Sized at 1/4 of the app's heap. */
    val bitmapCache = object : LruCache<Int, Bitmap>((Runtime.getRuntime().maxMemory() / 4).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    private var openJob: Job? = null

    fun open(uri: Uri) {
        openJob?.cancel()
        closeCurrent()
        _state.value = UiState.Loading
        currentPage = 0
        openJob = viewModelScope.launch {
            _state.value = try {
                UiState.Loaded(PdfDocument.open(getApplication(), uri, pdfDispatcher))
            } catch (e: PasswordProtectedException) {
                UiState.Error(getApplication<Application>().getString(R.string.error_protected))
            } catch (e: Exception) {
                UiState.Error(
                    getApplication<Application>().getString(
                        R.string.error_open, e.message ?: e.javaClass.simpleName
                    )
                )
            }
        }
    }

    private fun closeCurrent() {
        bitmapCache.evictAll()
        (_state.value as? UiState.Loaded)?.document?.let { doc ->
            // Close on the PDF thread so we never close while a page is rendering.
            CoroutineScope(pdfDispatcher).launch { doc.close() }
        }
    }

    override fun onCleared() {
        closeCurrent()
    }
}
