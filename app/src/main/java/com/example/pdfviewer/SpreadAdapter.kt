package com.example.pdfviewer

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Shows one row per spread: a single page, or two pages side by side. */
class SpreadAdapter(
    val document: PdfDocument,
    private val cache: LruCache<Int, Bitmap>,
    private val scope: CoroutineScope,
    mode: ViewMode,
    darkPages: Boolean,
) : RecyclerView.Adapter<SpreadAdapter.SpreadHolder>() {

    var mode: ViewMode = mode
        @SuppressLint("NotifyDataSetChanged") // Every row changes when the layout changes.
        set(value) {
            if (field == value) return
            field = value
            rows = SpreadLayout.rows(value, document.pageCount)
            cache.evictAll() // Page widths change, so old renders are the wrong size.
            notifyDataSetChanged()
        }

    var darkPages: Boolean = darkPages
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_COLORS)
        }

    /** Zoom factor used for rendering, so zoomed pages stay sharp. */
    var renderScale = 1f
        set(value) {
            if (field == value) return
            field = value
            notifyItemRangeChanged(0, itemCount, PAYLOAD_RERENDER)
        }

    private var rows = SpreadLayout.rows(mode, document.pageCount)
    private var recyclerView: RecyclerView? = null

    fun rowOf(page: Int) = SpreadLayout.rowOf(mode, page).coerceAtMost(itemCount - 1)
    fun pagesIn(row: Int): IntArray = rows[row]

    class SpreadHolder(view: View) : RecyclerView.ViewHolder(view) {
        val images: Array<ImageView> = arrayOf(view.findViewById(R.id.page_left), view.findViewById(R.id.page_right))
        val jobs = arrayOfNulls<Job>(2)
    }

    override fun onAttachedToRecyclerView(rv: RecyclerView) { recyclerView = rv }
    override fun onDetachedFromRecyclerView(rv: RecyclerView) { recyclerView = null }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        SpreadHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_spread, parent, false))

    /** Width of one page slot at zoom 1, in pixels. */
    private fun slotWidth(holder: SpreadHolder): Int {
        val lp = holder.itemView.layoutParams as ViewGroup.MarginLayoutParams
        val rv = recyclerView
        val available = if (rv != null && rv.width > 0) rv.width - rv.paddingLeft - rv.paddingRight
        else holder.itemView.resources.displayMetrics.widthPixels
        return ((available - lp.leftMargin - lp.rightMargin) / SpreadLayout.columns(mode)).coerceAtLeast(1)
    }

    override fun onBindViewHolder(holder: SpreadHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) return onBindViewHolder(holder, position)
        val pages = rows[position]
        if (PAYLOAD_COLORS in payloads) pages.indices.forEach { applyColors(holder.images[it]) }
        if (PAYLOAD_RERENDER in payloads) {
            // Keep the current (blurry) bitmap on screen while the sharper one renders.
            pages.forEachIndexed { slot, page -> render(holder, slot, page, keepCurrent = true) }
        }
    }

    override fun onBindViewHolder(holder: SpreadHolder, position: Int) {
        val pages = rows[position]
        val width = slotWidth(holder)
        val context = holder.itemView.context
        holder.images.forEachIndexed { slot, image ->
            if (slot >= pages.size) {
                holder.jobs[slot]?.cancel()
                image.setImageDrawable(null)
                image.visibility = View.GONE
                return@forEachIndexed
            }
            val page = pages[slot]
            val size = document.pageSizes[page]
            image.visibility = View.VISIBLE
            image.layoutParams = image.layoutParams.apply {
                this.width = width
                height = (width.toFloat() * size.height / size.width).roundToInt()
            }
            image.contentDescription = context.getString(R.string.page_indicator, page + 1, document.pageCount)
            applyColors(image)
            render(holder, slot, page, keepCurrent = false)
        }
    }

    private fun applyColors(image: ImageView) {
        image.colorFilter = if (darkPages) DARK_PAGE_FILTER else null
        image.setBackgroundColor(
            ContextCompat.getColor(image.context, if (darkPages) R.color.page_background_dark else R.color.page_background)
        )
    }

    private fun render(holder: SpreadHolder, slot: Int, page: Int, keepCurrent: Boolean) {
        holder.jobs[slot]?.cancel()
        val image = holder.images[slot]
        val target = document.cappedWidth(page, (slotWidth(holder) * renderScale).roundToInt())

        val cached = cache.get(page)
        if (cached != null) image.setImageBitmap(cached) else if (!keepCurrent) image.setImageDrawable(null)
        if (cached != null && cached.width >= target * 0.95f) return

        val row = holder.bindingAdapterPosition
        holder.jobs[slot] = scope.launch {
            val bitmap = document.renderPage(page, target)
            cache.put(page, bitmap)
            if (holder.bindingAdapterPosition == row) image.setImageBitmap(bitmap)
        }
    }

    override fun onViewRecycled(holder: SpreadHolder) {
        holder.jobs.forEach { it?.cancel() }
        holder.images.forEach { it.setImageDrawable(null) }
    }

    companion object {
        private const val PAYLOAD_RERENDER = "rerender"
        private const val PAYLOAD_COLORS = "colors"

        /**
         * Inverts brightness, then rotates hue by 180°, so white paper turns dark while
         * colored images and highlights keep roughly their original hue.
         */
        val DARK_PAGE_FILTER = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f,
                )
            ).apply {
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            -0.574f, 1.430f, 0.144f, 0f, 0f,
                            0.426f, 0.430f, 0.144f, 0f, 0f,
                            0.426f, 1.430f, -0.856f, 0f, 0f,
                            0f, 0f, 0f, 1f, 0f,
                        )
                    )
                )
            }
        )
    }
}
