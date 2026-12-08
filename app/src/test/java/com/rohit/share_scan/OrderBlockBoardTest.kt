package com.rohit.share_scan

import com.rohit.share_scan.OrderBlockBoard.Row
import com.rohit.share_scan.OrderBlockBoard.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [OrderBlockBoard]: a share's one-way move from the open in ATRs, and the two boards of the strongest. */
class OrderBlockBoardTest {
    @Test
    fun aOneSidedUpMoveIsBullishWithItsStrengthInAtrs() {
        // Open 820, low 818 (2 under), high 845 (25 over), now 842.35, ATR 15: (842.35 - 820) / 15 = 1.49.
        assertEquals(Side.BULLISH, OrderBlockBoard.side(820.0, 845.0, 818.0, 842.35))
        val row = Row("SBIN", 820.0, 845.0, 818.0, 842.35, 819.06, 15.0)
        assertEquals(1.49, OrderBlockBoard.strength(row), 0.005)
        val entry = OrderBlockBoard.rank(listOf(row)).bullish.single()
        assertEquals(2.84, entry.change, 0.01)
        assertEquals(842.35, entry.price, 0.0)
    }

    @Test
    fun exactlyTwiceAsFarOnOneSideIsStillChoppy() {
        assertEquals(Side.CHOPPY, OrderBlockBoard.side(100.0, 104.0, 98.0, 103.0))
    }

    @Test
    fun aBigUpSideWithThePriceBackUnderTheOpenIsChoppy() {
        assertEquals(Side.CHOPPY, OrderBlockBoard.side(100.0, 110.0, 99.0, 99.5))
    }

    @Test
    fun aOneSidedDownMoveIsBearish() {
        assertEquals(Side.BEARISH, OrderBlockBoard.side(100.0, 101.0, 90.0, 92.0))
        assertEquals(0.8, OrderBlockBoard.strength(Row("X", 100.0, 101.0, 90.0, 92.0, 100.0, 10.0)), 1e-9)
    }

    @Test
    fun aPriceThatHasNotMovedIsChoppy() {
        assertEquals(Side.CHOPPY, OrderBlockBoard.side(100.0, 100.0, 100.0, 100.0))
        assertEquals(0.0, OrderBlockBoard.strength(Row("X", 100.0, 100.0, 100.0, 100.0, 100.0, 5.0)), 0.0)
    }

    @Test
    fun aShareWithoutAnAtrIsCountedAsMissingNotRanked() {
        val board = OrderBlockBoard.rank(
            listOf(
                Row("NOATR", 100.0, 110.0, 99.0, 109.0, 100.0, null),
                Row("ZERO", 100.0, 110.0, 99.0, 109.0, 100.0, 0.0),
            ),
        )
        assertEquals(2, board.missing)
        assertTrue(board.bullish.isEmpty())
        assertEquals(0, board.choppy)
        assertEquals(0.0, OrderBlockBoard.strength(Row("NOATR", 100.0, 110.0, 99.0, 109.0, 100.0, null)), 0.0)
    }

    @Test
    fun eachBoardKeepsTheTwentyStrongestStrongestFirst() {
        val bulls = (1..30).map { i -> Row("B%02d".format(i), 100.0, 100.0 + i, 99.9, 100.0 + i, 100.0, 1.0) }
        val bears = (1..3).map { i -> Row("S$i", 100.0, 100.1, 100.0 - i, 100.0 - i, 100.0, 1.0) }
        val choppy = (1..5).map { i -> Row("C$i", 100.0, 103.0, 97.0, 100.5, 100.0, 1.0) }
        val board = OrderBlockBoard.rank(bulls + bears + choppy)
        assertEquals(OrderBlockBoard.TOP, board.bullish.size)
        assertEquals("B30", board.bullish.first().symbol)
        assertEquals("B11", board.bullish.last().symbol)
        assertEquals(listOf("S3", "S2", "S1"), board.bearish.map { it.symbol })
        assertEquals(5, board.choppy)
        assertEquals(0, board.missing)
    }

    @Test
    fun equalStrengthsGoInSymbolOrder() {
        val rows = listOf("ZED", "ABC").map { Row(it, 100.0, 105.0, 100.0, 105.0, 100.0, 5.0) }
        assertEquals(listOf("ABC", "ZED"), OrderBlockBoard.rank(rows).bullish.map { it.symbol })
    }

    @Test
    fun pickOnTheBoardKeepsItsRankAndSide() {
        val board = OrderBlockBoard.Board(
            bullish = listOf(OrderBlockBoard.Entry("SBIN", Side.BULLISH, 1.6, 2.1, 1140.0), OrderBlockBoard.Entry("PNB", Side.BULLISH, 1.2, 1.9, 118.0)),
            bearish = listOf(OrderBlockBoard.Entry("ASTRAL", Side.BEARISH, 1.4, -2.85, 1390.0)),
            choppy = 0,
            missing = 0,
        )
        val pnb = OrderBlockBoard.pick(board, "PNB", price = 118.4, change = 2.2)
        assertEquals(2, pnb.rank)
        assertEquals(Side.BULLISH, pnb.entry.side)
        assertEquals(118.4, pnb.entry.price, 0.0)
        val astral = OrderBlockBoard.pick(board, "ASTRAL", price = 1388.0, change = -2.9)
        assertEquals(1, astral.rank)
        assertEquals(Side.BEARISH, astral.entry.side)
    }

    @Test
    fun pickOffTheBoardSidesByTodaysMove() {
        val up = OrderBlockBoard.pick(null, "ITC", price = 412.5, change = 0.4)
        assertNull(up.rank)
        assertEquals(Side.BULLISH, up.entry.side)
        assertEquals(0.4, up.entry.change, 0.0)
        assertEquals(412.5, up.entry.price, 0.0)
        assertEquals(Side.BEARISH, OrderBlockBoard.pick(null, "ITC", 410.0, -0.2).entry.side)
        assertEquals(Side.CHOPPY, OrderBlockBoard.pick(null, "ITC", 411.0, 0.0).entry.side)
    }
}
