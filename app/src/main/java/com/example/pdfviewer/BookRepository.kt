package com.example.pdfviewer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class Book(
    val id: String,
    val uri: Uri,
    val title: String,
    val pageCount: Int,
    val lastPage: Int = 0,
    val lastOpened: Long = 0,
    val added: Long = System.currentTimeMillis(),
    /** True if the PDF was copied into app storage, so removing the book deletes the copy. */
    val ownsFile: Boolean = false,
)

/**
 * The bookshelf. Stored as JSON in app storage, with a cover thumbnail per book.
 * All reads and writes run on one thread, so there are no concurrent edits.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BookRepository(private val context: Context) {

    private val io = Dispatchers.IO.limitedParallelism(1)
    private val pdfDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + io)

    private val libraryFile = File(context.filesDir, "library.json")
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
    private val booksDir = File(context.filesDir, "books").apply { mkdirs() }

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    val books: StateFlow<List<Book>> = _books.asStateFlow()
    private var loaded = false

    fun coverFile(id: String) = File(coversDir, "$id.png")

    suspend fun load() = withContext(io) { ensureLoaded() }

    suspend fun get(id: String): Book? = withContext(io) {
        ensureLoaded()
        _books.value.find { it.id == id }
    }

    /**
     * Adds [uri] to the shelf, or returns the existing entry. Keeps long-term access
     * through a persistable permission when the provider offers one (files picked in
     * the system picker); otherwise copies the PDF into app storage.
     */
    suspend fun import(uri: Uri): Book = withContext(io) {
        ensureLoaded()
        _books.value.find { it.uri == uri }?.let { return@withContext it }

        val id = UUID.randomUUID().toString()
        val rawTitle = PdfDocument.displayName(context, uri) ?: uri.lastPathSegment ?: "Untitled"
        val title = rawTitle.removeSuffix(".pdf").removeSuffix(".PDF")

        val persisted = uri.scheme == "content" && takePermission(uri)
        val storedUri = if (persisted) uri else copyIntoLibrary(uri, id)

        try {
            val book = PdfDocument.open(context, storedUri, pdfDispatcher).use { doc ->
                val cover = doc.renderPage(0, COVER_WIDTH_PX)
                coverFile(id).outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) }
                cover.recycle()
                Book(id, storedUri, title, doc.pageCount, ownsFile = !persisted)
            }
            _books.value = _books.value + book
            save()
            book
        } catch (e: Exception) {
            if (persisted) releasePermission(uri) else storedUri.path?.let { File(it).delete() }
            coverFile(id).delete()
            throw e
        }
    }

    /** Applies [change] to a book and saves, without making the caller wait. */
    fun update(id: String, change: (Book) -> Book) {
        scope.launch {
            ensureLoaded()
            _books.value = _books.value.map { if (it.id == id) change(it) else it }
            save()
        }
    }

    suspend fun remove(book: Book) = withContext(io) {
        ensureLoaded()
        _books.value = _books.value.filterNot { it.id == book.id }
        save()
        coverFile(book.id).delete()
        if (book.ownsFile) book.uri.path?.let { File(it).delete() } else releasePermission(book.uri)
    }

    private fun takePermission(uri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (e: SecurityException) {
        false
    }

    private fun releasePermission(uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
        }
    }

    private fun copyIntoLibrary(uri: Uri, id: String): Uri {
        val target = File(booksDir, "$id.pdf")
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                input ?: throw IOException("Can't read $uri")
                target.outputStream().use { input.copyTo(it) }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return Uri.fromFile(target)
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!libraryFile.exists()) return
        _books.value = try {
            val array = JSONArray(libraryFile.readText())
            List(array.length()) { i ->
                val o = array.getJSONObject(i)
                Book(
                    id = o.getString("id"),
                    uri = Uri.parse(o.getString("uri")),
                    title = o.getString("title"),
                    pageCount = o.getInt("pageCount"),
                    lastPage = o.optInt("lastPage"),
                    lastOpened = o.optLong("lastOpened"),
                    added = o.optLong("added"),
                    ownsFile = o.optBoolean("ownsFile"),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun save() {
        val array = JSONArray()
        _books.value.forEach { b ->
            array.put(
                JSONObject()
                    .put("id", b.id).put("uri", b.uri.toString()).put("title", b.title)
                    .put("pageCount", b.pageCount).put("lastPage", b.lastPage)
                    .put("lastOpened", b.lastOpened).put("added", b.added).put("ownsFile", b.ownsFile)
            )
        }
        // Write to a temp file and rename, so a crash mid-write can't corrupt the shelf.
        val tmp = File(libraryFile.path + ".tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(libraryFile)) {
            libraryFile.writeText(array.toString())
            tmp.delete()
        }
    }

    private companion object {
        const val COVER_WIDTH_PX = 360
    }
}
