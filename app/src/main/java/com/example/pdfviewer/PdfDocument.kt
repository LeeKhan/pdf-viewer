package com.example.pdfviewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Size
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Wraps [PdfRenderer]. PdfRenderer allows only one open page at a time and is not
 * thread-safe, so every call goes through [dispatcher], which must be single-threaded.
 */
class PasswordProtectedException : Exception("PDF is password-protected")

class PdfDocument private constructor(
    private val renderer: PdfRenderer,
    private val dispatcher: CoroutineDispatcher,
    val title: String,
    /** Page sizes in PDF points (1/72 inch). */
    val pageSizes: List<Size>,
) : Closeable {

    val pageCount: Int get() = pageSizes.size

    /** The width [renderPage] will actually produce for [widthPx], after the memory cap. */
    fun cappedWidth(index: Int, widthPx: Int): Int {
        val size = pageSizes[index]
        val w = widthPx.coerceAtLeast(1)
        val h = (w.toFloat() * size.height / size.width).coerceAtLeast(1f)
        val pixels = w * h
        return if (pixels <= MAX_BITMAP_PIXELS) w
        else (w * sqrt(MAX_BITMAP_PIXELS / pixels)).toInt().coerceAtLeast(1)
    }

    /**
     * Renders [index] at [widthPx] wide, keeping the page's aspect ratio. Very large
     * requests (deep zoom on big pages) are scaled down to avoid running out of memory.
     */
    suspend fun renderPage(index: Int, widthPx: Int): Bitmap = withContext(dispatcher) {
        val size = pageSizes[index]
        val w = cappedWidth(index, widthPx)
        val h = (w.toFloat() * size.height / size.width).roundToInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE) // PDFs assume a white page; transparent areas would show the background.
        renderer.openPage(index).use { page ->
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        }
        bitmap
    }

    /** Also closes the file descriptor, which PdfRenderer owns. */
    override fun close() = renderer.close()

    companion object {
        private const val MAX_BITMAP_PIXELS = 8_000_000f

        /**
         * Opens [uri]. PdfRenderer needs a seekable file descriptor; some providers
         * (e.g. email attachments) only hand out pipes, so on failure the content is
         * copied to the cache directory and opened from there.
         *
         * @throws PasswordProtectedException if the PDF is encrypted.
         */
        suspend fun open(
            context: Context,
            uri: Uri,
            dispatcher: CoroutineDispatcher,
        ): PdfDocument = withContext(dispatcher) {
            val title = displayName(context, uri) ?: uri.lastPathSegment ?: "PDF"

            val direct = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (direct != null) {
                try {
                    return@withContext create(direct, dispatcher, title)
                } catch (e: PasswordProtectedException) {
                    throw e
                } catch (e: Exception) {
                    // Not seekable or otherwise unusable; fall back to a local copy.
                }
            }
            create(copyToCache(context, uri), dispatcher, title)
        }

        /** Takes ownership of [fd]: it is closed with the renderer, or here on failure. */
        private fun create(
            fd: ParcelFileDescriptor,
            dispatcher: CoroutineDispatcher,
            title: String,
        ): PdfDocument {
            val renderer = try {
                PdfRenderer(fd)
            } catch (e: SecurityException) {
                fd.close()
                throw PasswordProtectedException()
            } catch (e: Exception) {
                fd.close()
                throw e
            }
            try {
                val sizes = List(renderer.pageCount) { i ->
                    renderer.openPage(i).use { Size(it.width, it.height) }
                }
                return PdfDocument(renderer, dispatcher, title, sizes)
            } catch (e: Exception) {
                renderer.close()
                throw e
            }
        }

        private fun copyToCache(context: Context, uri: Uri): ParcelFileDescriptor {
            val file = File.createTempFile("open", ".pdf", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri).use { input ->
                    input ?: throw IOException("Can't read $uri")
                    file.outputStream().use { input.copyTo(it) }
                }
                return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } finally {
                // The open descriptor keeps the data readable; the name is no longer needed.
                file.delete()
            }
        }

        fun displayName(context: Context, uri: Uri): String? = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (e: Exception) {
            null
        }
    }
}
