package com.example.pdfviewer

import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadLayoutTest {

    private fun rows(mode: ViewMode, count: Int) = SpreadLayout.rows(mode, count).map { it.toList() }

    @Test fun singlePageHasOnePagePerRow() {
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), rows(ViewMode.SINGLE, 3))
    }

    @Test fun twoPagePairsFromFirstPage() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), rows(ViewMode.TWO_PAGE, 5))
    }

    @Test fun coverModeShowsCoverAlone() {
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4)), rows(ViewMode.TWO_PAGE_COVER, 5))
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3)), rows(ViewMode.TWO_PAGE_COVER, 4))
        assertEquals(listOf(listOf(0)), rows(ViewMode.TWO_PAGE_COVER, 1))
    }

    @Test fun emptyDocumentHasNoRows() {
        ViewMode.entries.forEach { assertEquals(emptyList<List<Int>>(), rows(it, 0)) }
    }

    @Test fun rowOfMatchesRows() {
        for (mode in ViewMode.entries) for (count in 1..9) {
            SpreadLayout.rows(mode, count).forEachIndexed { row, pages ->
                pages.forEach { page -> assertEquals("$mode count=$count page=$page", row, SpreadLayout.rowOf(mode, page)) }
            }
        }
    }
}
