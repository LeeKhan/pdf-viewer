package com.example.pdfviewer

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.recyclerview.widget.RecyclerView

/**
 * A vertical RecyclerView with pinch-to-zoom, double-tap zoom and horizontal panning.
 *
 * Zoom is applied as a canvas transform anchored at the top edge, so the RecyclerView
 * keeps handling vertical scrolling and view recycling. Touch coordinates are scaled
 * back down before RecyclerView sees them, so scrolling tracks the finger at any zoom.
 */
class ZoomableRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : RecyclerView(context, attrs) {

    /** Called when a zoom gesture or animation settles, so pages can re-render sharper. */
    var onZoomSettled: ((scale: Float) -> Unit)? = null

    var scale = 1f
        private set
    private var translateX = 0f
    private var basePaddingBottom = -1
    private val touchMatrix = Matrix()
    private var animator: ValueAnimator? = null

    private val scaleDetector = ScaleGestureDetector(context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean {
                zoomTo(scale * d.scaleFactor, d.focusX, d.focusY)
                return true
            }

            override fun onScaleEnd(d: ScaleGestureDetector) {
                notifySettled()
            }
        })

    private val gestureDetector = GestureDetector(context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                if (scale > 1f) {
                    translateX = clampX(translateX - dx)
                    invalidate()
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                val target = if (scale > 1.05f) MIN_SCALE else DOUBLE_TAP_SCALE
                animateZoom(target, e.x, e.y)
                return true
            }
        })

    /** Zooms to [newScale], keeping the content under ([focusX], [focusY]) in place. */
    fun zoomTo(newScale: Float, focusX: Float, focusY: Float) {
        val old = scale
        val s = newScale.coerceIn(MIN_SCALE, MAX_SCALE)
        if (s == old) return

        // Horizontal: keep the content x under the focus point fixed.
        val contentX = (focusX - translateX) / old
        translateX = focusX - contentX * s

        scale = s
        updateBottomPadding()

        // Vertical: the transform is anchored at y=0, so scroll the list instead.
        scrollBy(0, (focusY / old - focusY / s).toInt())
        translateX = clampX(translateX)
        invalidate()
    }

    fun resetZoom() {
        animator?.cancel()
        scale = 1f
        translateX = 0f
        updateBottomPadding()
        invalidate()
    }

    private fun animateZoom(target: Float, focusX: Float, focusY: Float) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(scale, target).apply {
            duration = 220
            addUpdateListener { zoomTo(it.animatedValue as Float, focusX, focusY) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    notifySettled()
                }
            })
            start()
        }
    }

    private fun notifySettled() {
        onZoomSettled?.invoke(scale)
    }

    private fun clampX(x: Float) = x.coerceIn(width - width * scale, 0f)

    /**
     * When zoomed, only the top 1/scale of the list's viewport is on screen. Extra bottom
     * padding lets the last page scroll up into that visible area.
     */
    private fun updateBottomPadding() {
        if (basePaddingBottom < 0) basePaddingBottom = paddingBottom
        val extra = (height - height / scale).toInt()
        setPadding(paddingLeft, paddingTop, paddingRight, basePaddingBottom + extra)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBottomPadding()
        translateX = clampX(translateX)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        // Claim multi-touch so a pinch that starts on a page isn't treated as a child touch.
        if (e.pointerCount > 1) return true
        val ev = scaled(e)
        val intercept = super.onInterceptTouchEvent(ev)
        if (ev !== e) ev.recycle()
        return intercept
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) animator?.cancel()
        scaleDetector.onTouchEvent(e)
        gestureDetector.onTouchEvent(e)

        if (scaleDetector.isInProgress || e.pointerCount > 1) {
            // Stop RecyclerView from scrolling while pinching.
            stopScroll()
            return true
        }
        val ev = scaled(e)
        val handled = super.onTouchEvent(ev)
        if (ev !== e) ev.recycle()
        return handled || true
    }

    private fun scaled(e: MotionEvent): MotionEvent {
        if (scale == 1f) return e
        touchMatrix.setScale(1f / scale, 1f / scale)
        return MotionEvent.obtain(e).also { it.transform(touchMatrix) }
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(translateX, 0f)
        canvas.scale(scale, scale)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 5f
        const val DOUBLE_TAP_SCALE = 2.5f
    }
}
