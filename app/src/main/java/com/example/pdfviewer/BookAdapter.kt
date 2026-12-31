package com.example.pdfviewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BookAdapter(
    private val repository: BookRepository,
    private val scope: CoroutineScope,
    private val onOpen: (Book) -> Unit,
    private val onLongPress: (Book) -> Unit,
) : ListAdapter<Book, BookAdapter.BookHolder>(Diff) {

    private val covers = LruCache<String, Bitmap>(40)

    class BookHolder(view: View) : RecyclerView.ViewHolder(view) {
        val cover: ImageView = view.findViewById(R.id.cover)
        val title: TextView = view.findViewById(R.id.title)
        val status: TextView = view.findViewById(R.id.status)
        val progress: LinearProgressIndicator = view.findViewById(R.id.reading_progress)
        var job: Job? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        BookHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_book, parent, false))

    override fun onBindViewHolder(holder: BookHolder, position: Int) {
        val book = getItem(position)
        val res = holder.itemView.resources
        holder.title.text = book.title
        holder.itemView.contentDescription = book.title
        if (book.lastOpened == 0L) {
            holder.status.text = res.getQuantityString(R.plurals.page_count, book.pageCount, book.pageCount)
            holder.progress.visibility = View.INVISIBLE
        } else {
            holder.status.text = res.getString(R.string.page_of, book.lastPage + 1, book.pageCount)
            holder.progress.visibility = View.VISIBLE
            holder.progress.progress = ((book.lastPage + 1) * 100 / book.pageCount.coerceAtLeast(1))
        }
        holder.itemView.setOnClickListener { onOpen(book) }
        holder.itemView.setOnLongClickListener { onLongPress(book); true }

        holder.job?.cancel()
        val cached = covers.get(book.id)
        holder.cover.setImageBitmap(cached)
        if (cached == null) {
            holder.job = scope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    BitmapFactory.decodeFile(repository.coverFile(book.id).path)
                } ?: return@launch
                covers.put(book.id, bitmap)
                if (holder.bindingAdapterPosition == position) holder.cover.setImageBitmap(bitmap)
            }
        }
    }

    override fun onViewRecycled(holder: BookHolder) {
        holder.job?.cancel()
    }

    private object Diff : DiffUtil.ItemCallback<Book>() {
        override fun areItemsTheSame(a: Book, b: Book) = a.id == b.id
        override fun areContentsTheSame(a: Book, b: Book) = a == b
    }
}
