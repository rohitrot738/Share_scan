package com.rohit.share_scan

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** [ListUpdate]: a long list whose rows changed places is swapped whole, never handed to RecyclerView as moves. */
class ListUpdateTest {
    private val scan = (1..2_641).map { "S$it" }

    @Test
    fun aFreshScanThatReRanksTheLongListIsSwappedWhole() {
        // Two shares trade places, as a fresh scan's scores do to many: the ANR of 5 Dec 2026 (16:18 IST).
        val next = scan.toMutableList().apply { add(10, removeAt(500)) }
        assertTrue(ListUpdate.reorders(scan, next))
        assertTrue(ListUpdate.swapWhole(scan, next))
        assertTrue(ListUpdate.swapWhole(scan, scan.reversed()))
    }

    @Test
    fun aLongListThatOnlyLosesOrGainsRowsIsDiffed() {
        // A filter or a fresh scan that keeps the order: removals and insertions only, which RecyclerView takes quickly.
        val filtered = scan.filterIndexed { i, _ -> i % 3 != 0 }
        assertFalse(ListUpdate.swapWhole(scan, filtered))
        assertFalse(ListUpdate.swapWhole(filtered, scan))
        val grown = listOf("NEW1") + scan.take(1_000) + listOf("NEW2") + scan.drop(1_000)
        assertFalse(ListUpdate.swapWhole(scan, grown))
        // Live prices: the same rows in the same order.
        assertFalse(ListUpdate.swapWhole(scan, scan.toList()))
    }

    @Test
    fun aShortListIsDiffedEvenWhenItsRowsMove() {
        val short = scan.take(ListUpdate.MOVES_MAX)
        assertTrue(ListUpdate.reorders(short, short.reversed()))
        assertFalse(ListUpdate.swapWhole(short, short.reversed()))
        assertTrue(ListUpdate.swapWhole(scan.take(ListUpdate.MOVES_MAX + 1), scan.take(ListUpdate.MOVES_MAX + 1).reversed()))
    }

    @Test
    fun onlyTheRowsBothListsHoldCountForOrder() {
        assertFalse(ListUpdate.reorders(listOf("A", "B", "C"), listOf("A", "X", "C", "Y")))
        assertTrue(ListUpdate.reorders(listOf("A", "B", "C"), listOf("C", "X", "A")))
        assertFalse(ListUpdate.reorders(emptyList(), scan))
        assertFalse(ListUpdate.reorders(scan, emptyList()))
    }
}
