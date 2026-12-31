package com.example.pdfviewer

/**
 * Groups pages into rows ("spreads") for each [ViewMode]. Pure logic, unit-tested.
 *
 * - SINGLE:         [0] [1] [2] ...
 * - TWO_PAGE:       [0,1] [2,3] ...
 * - TWO_PAGE_COVER: [0] [1,2] [3,4] ...  (cover alone, like a printed book)
 */
object SpreadLayout {

    fun columns(mode: ViewMode) = if (mode == ViewMode.SINGLE) 1 else 2

    fun rows(mode: ViewMode, pageCount: Int): List<IntArray> {
        if (pageCount <= 0) return emptyList()
        return when (mode) {
            ViewMode.SINGLE -> List(pageCount) { intArrayOf(it) }
            ViewMode.TWO_PAGE -> (0 until pageCount).chunked(2).map { it.toIntArray() }
            ViewMode.TWO_PAGE_COVER ->
                listOf(intArrayOf(0)) + (1 until pageCount).chunked(2).map { it.toIntArray() }
        }
    }

    /** Row that contains [page]. */
    fun rowOf(mode: ViewMode, page: Int): Int = when (mode) {
        ViewMode.SINGLE -> page
        ViewMode.TWO_PAGE -> page / 2
        ViewMode.TWO_PAGE_COVER -> if (page <= 0) 0 else (page + 1) / 2
    }.coerceAtLeast(0)
}
