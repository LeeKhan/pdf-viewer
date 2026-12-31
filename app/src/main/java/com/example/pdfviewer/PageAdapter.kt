package com.example.pdfviewer

import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class PageAdapter(
    private val document: PdfDocument,
    private val cache: android.util.LruCache<Int, android.graphics.Bitmap>,
    private val scope: CoroutineScope,
) : RecyclerView.Adapter<PageAdapter.PageHolder>() {

    /** Zoom factor used for rendering, so zoomed pages stay sharp. */
    var renderScale = 1f
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_RERENDER)
        }

    private var recyclerView: RecyclerView? = null

    override fun onAttachedToRecyclerView(rv: RecyclerView) { recyclerView = rv }
    override fun onDetachedFromRecyclerView(rv: RecyclerView) { recyclerView = null }

    /** Width available to a page at zoom 1, in pixels. */
    private fun pageWidth(holder: PageHolder): Int {
        val lp = holder.image.layoutParams as ViewGroup.MarginLayoutParams
        val rv = recyclerView
        val available = if (rv != null && rv.width > 0) rv.width - rv.paddingLeft - rv.paddingRight
        else holder.itemView.resources.displayMetrics.widthPixels
        return (available - lp.leftMargin - lp.rightMargin).coerceAtLeast(1)
    }

    class PageHolder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        var job: Job? = null
    }

    override fun getItemCount() = document.pageCount

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_page, parent, false)
        return PageHolder(view as ImageView)
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_RERENDER)) {
            // Keep the current (blurry) bitmap on screen while the sharper one renders.
            render(holder, position, keepCurrent = true)
        } else {
            onBindViewHolder(holder, position)
        }
    }

    override fun onBindViewHolder(holder: PageHolder, position: Int) {
        val lp = holder.image.layoutParams as ViewGroup.MarginLayoutParams
        val width = pageWidth(holder)
        val size = document.pageSizes[position]
        lp.height = (width.toFloat() * size.height / size.width).roundToInt()
        holder.image.layoutParams = lp
        holder.image.contentDescription =
            holder.itemView.context.getString(R.string.page_indicator, position + 1, itemCount)
        render(holder, position, keepCurrent = false)
    }

    private fun render(holder: PageHolder, position: Int, keepCurrent: Boolean) {
        holder.job?.cancel()
        val targetWidth = document.cappedWidth(position, (pageWidth(holder) * renderScale).roundToInt())

        val cached = cache.get(position)
        if (cached != null && cached.width >= targetWidth * 0.95f) {
            holder.image.setImageBitmap(cached)
            return
        }
        if (cached != null) holder.image.setImageBitmap(cached)
        else if (!keepCurrent) holder.image.setImageDrawable(null)

        holder.job = scope.launch {
            val bitmap = document.renderPage(position, targetWidth)
            cache.put(position, bitmap)
            if (holder.bindingAdapterPosition == position) holder.image.setImageBitmap(bitmap)
        }
    }

    override fun onViewRecycled(holder: PageHolder) {
        holder.job?.cancel()
        holder.image.setImageDrawable(null)
    }

    companion object {
        private const val PAYLOAD_RERENDER = "rerender"
    }
}
