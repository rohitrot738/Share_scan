package com.rohit.share_scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** [LiveQuotes]: Yahoo's latest price read, kept fresh, and laid over the list without moving it. */
class LiveQuotesTest {
    private fun chart(meta: String) = """{"chart":{"result":[{"meta":$meta,"timestamp":[],"indicators":{"quote":[{}]}}],"error":null}}"""

    @Test
    fun readsPriceCloseAndTimeFromYahoosMeta() {
        val quote = LiveQuotes.parse(chart("""{"regularMarketPrice":2510.5,"chartPreviousClose":2480.0,"regularMarketTime":1796443200}"""))
        assertEquals(LiveQuote(2510.5, 2480.0, 1_796_443_200_000L), quote)
        assertEquals(1.2298, quote!!.change, 1e-3)
    }

    @Test
    fun theDaysHighAndLowComeWithTheQuoteWhenYahooGivesThem() {
        // Spark's meta as Yahoo gave it on 4 Dec 2026 (the Order Block screen's probe).
        val quote = LiveQuotes.parse(chart("""{"regularMarketPrice":1126.9,"chartPreviousClose":1116.0,"regularMarketTime":1796378321,""" +
            """"regularMarketDayHigh":1135.0,"regularMarketDayLow":1106.8}"""))!!
        assertEquals(1135.0, quote.dayHigh!!, 0.0)
        assertEquals(1106.8, quote.dayLow!!, 0.0)
        val bare = LiveQuotes.parse(chart("""{"regularMarketPrice":101.0,"chartPreviousClose":100.0,"regularMarketTime":1796443200}"""))!!
        assertNull(bare.dayHigh)
        assertNull(bare.dayLow)
    }

    @Test
    fun theSessionsPreviousCloseStandsInWhenTheChartHasNone() {
        val quote = LiveQuotes.parse(chart("""{"regularMarketPrice":101.0,"previousClose":100.0,"regularMarketTime":1796443200}"""))
        assertEquals(100.0, quote!!.previousClose, 0.0)
    }

    @Test
    fun aMissingPriceOrCloseGivesNothing() {
        assertNull(LiveQuotes.parse(chart("""{"chartPreviousClose":2480.0,"regularMarketTime":1796443200}""")))
        assertNull(LiveQuotes.parse(chart("""{"regularMarketPrice":2510.5,"regularMarketTime":1796443200}""")))
        assertNull(LiveQuotes.parse(chart("""{"regularMarketPrice":0,"chartPreviousClose":2480.0,"regularMarketTime":1796443200}""")))
        assertNull(LiveQuotes.parse("""{"chart":{"result":null,"error":{"code":"Not Found"}}}"""))
    }

    @Test
    fun anOldQuoteIsNotLive() {
        val now = 1_796_443_200_000L
        val stock = ScanResult("TCS", 3_900.0, 80.0, 1.2, 1.0)
        assertTrue(LiveQuotes.isFresh(LiveQuote(3_950.0, 3_900.0, now - 119_999L), now))
        val old = LiveQuote(3_950.0, 3_900.0, now - LiveQuotes.FRESH_MS)
        assertFalse(LiveQuotes.isFresh(old, now))
        assertSame(stock, LiveQuotes.applyTo(stock, old, now))
        assertSame(stock, LiveQuotes.applyTo(stock, null, now))
    }

    @Test
    fun aFreshQuoteSetsThePriceTodaysMoveAndLive() {
        val now = 1_796_443_200_000L
        val stock = ScanResult("TCS", 3_900.0, 80.0, 1.2, 1.0, change1d = 0.4)
        val live = LiveQuotes.applyTo(stock, LiveQuote(3_939.0, 3_900.0, now - 5_000L), now)
        assertEquals(3_939.0, live.price, 0.0)
        assertEquals(1.0, live.change1d!!, 1e-9)
        assertTrue(live.live)
        // The score and the rest stay the scan's.
        assertEquals(stock.score, live.score, 0.0)
        assertEquals(stock.change5d, live.change5d, 0.0)
    }

    @Test
    fun theOverlayKeepsTheOrderAndOnlyCopiesChangedRows() {
        val now = 1_796_443_200_000L
        val rows = listOf("A", "B", "C").mapIndexed { i, symbol ->
            RankedStock(i + 1, ScanResult(symbol, 100.0 + i, 90.0 - i, 1.0, 1.0))
        }
        val quote = LiveQuote(150.0, 100.0, now - 1_000L)
        val result = LiveQuotes.overlay(rows, mapOf("B" to quote), now)
        assertEquals(listOf("A", "B", "C"), result.map { it.stock.symbol })
        assertSame(rows[0], result[0])
        assertSame(rows[2], result[2])
        assertEquals(150.0, result[1].stock.price, 0.0)
        assertTrue(result[1].stock.live)
        assertEquals(rows[1].rank, result[1].rank)
        assertSame(rows, LiveQuotes.overlay(rows, emptyMap(), now))
        // Only stale quotes: nothing to lay over.
        assertSame(rows, LiveQuotes.overlay(rows, mapOf("B" to quote.copy(at = now - LiveQuotes.FRESH_MS)), now))
    }

    @Test
    fun pickTakesTheVisibleCardsFirstAndAtMostThirty() {
        val visible = (1..25).map { "V$it" }
        val watchlist = (1..5).map { "V$it" } + (1..15).map { "W$it" }
        val picked = LiveQuotes.pick(visible, watchlist)
        assertEquals(LiveQuotes.MAX_SYMBOLS, picked.size)
        assertEquals(visible, picked.take(25))
        assertEquals((1..5).map { "W$it" }, picked.drop(25))
        assertEquals(picked.size, picked.toSet().size)
    }

    @Test
    fun aSparkAnswerGivesEachSharesQuoteByItsYahooTicker() {
        // Trimmed from Yahoo's v7 spark answer for two shares (the emulator check of 5 Dec 2026), plus one without a price.
        val body = """{"spark":{"result":[""" +
            """{"symbol":"RELIANCE.NS","response":[{"meta":{"currency":"INR","symbol":"RELIANCE.NS","regularMarketTime":1796378321,""" +
            """"regularMarketPrice":1341.6,"chartPreviousClose":1335.7,"dataGranularity":"1d","range":"1d"},"timestamp":[1796355900],""" +
            """"indicators":{"quote":[{"close":[1341.6]}]}}]},""" +
            """{"symbol":"M&M.NS","response":[{"meta":{"symbol":"M&M.NS","regularMarketTime":1796378320,"regularMarketPrice":3210.0,""" +
            """"chartPreviousClose":3200.0}}]},""" +
            """{"symbol":"GONE.NS","response":[{"meta":{"symbol":"GONE.NS","chartPreviousClose":10.0}}]}],"error":null}}"""
        val quotes = LiveQuotes.parseSpark(body)
        assertEquals(setOf("RELIANCE.NS", "M&M.NS"), quotes.keys)
        assertEquals(LiveQuote(1341.6, 1335.7, 1_796_378_321_000L), quotes["RELIANCE.NS"])
        assertEquals(3210.0, quotes.getValue("M&M.NS").price, 0.0)
        assertTrue(LiveQuotes.parseSpark("""{"spark":{"result":null,"error":{"code":"Bad Request"}}}""").isEmpty())
    }

    @Test
    fun theSparkAddressAsksForEachTickerOnceEscaped() {
        assertEquals(
            "https://query1.finance.yahoo.com/v7/finance/spark?symbols=RELIANCE.NS,M%26M.NS&range=1d&interval=1d",
            LiveQuotes.sparkAddress(listOf("RELIANCE.NS", "M&M.NS")),
        )
    }

    @Test
    fun aMinuteChartGivesItsQuoteAndCandlesFromOneAnswer() {
        val body = """{"chart":{"result":[{"meta":{"regularMarketPrice":101.5,"chartPreviousClose":100.0,"regularMarketTime":1796443260},""" +
            """"timestamp":[1796443200,1796443260],"indicators":{"quote":[{"open":[100.2,101.0],"high":[101.1,101.6],""" +
            """"low":[100.1,100.9],"close":[101.0,101.5],"volume":[1200,900]}]}}],"error":null}}"""
        val session = IntradayRepository.sessionOf(body)
        assertEquals(LiveQuote(101.5, 100.0, 1_796_443_260_000L), session.quote)
        assertEquals(listOf(1_796_443_200L, 1_796_443_260L), session.candles.map { it.at })
        assertEquals(101.5, session.candles.last().close, 0.0)
        // No price in the meta: the candles still come.
        val bare = IntradayRepository.sessionOf(body.replace("\"regularMarketPrice\":101.5,", ""))
        assertNull(bare.quote)
        assertEquals(2, bare.candles.size)
    }

    @Test
    fun sparkCarriesTheDayVolume() {
        // SBIN's spark meta as Yahoo gave it on 4 Dec 2026 (the Order Block screen's probe), trimmed.
        val body = """{"spark":{"result":[{"symbol":"SBIN.NS","response":[{"meta":{"symbol":"SBIN.NS","regularMarketTime":1796378321,""" +
            """"regularMarketPrice":1126.9,"chartPreviousClose":1116.0,"regularMarketVolume":11242399}}]},""" +
            """{"symbol":"TCS.NS","response":[{"meta":{"symbol":"TCS.NS","regularMarketTime":1796378320,"regularMarketPrice":3210.0,""" +
            """"chartPreviousClose":3200.0}}]}],"error":null}}"""
        val quotes = LiveQuotes.parseSpark(body)
        assertEquals(11_242_399L, quotes.getValue("SBIN.NS").volume)
        assertNull(quotes.getValue("TCS.NS").volume)
    }

    @Test
    fun sparkLinesReadEveryShareFiveMinuteCloses() {
        val body = """{"spark":{"result":[""" +
            """{"symbol":"SBIN.NS","response":[{"meta":{"symbol":"SBIN.NS","regularMarketTime":1796356500,"regularMarketPrice":1119.0,""" +
            """"chartPreviousClose":1116.0,"dataGranularity":"5m"},"timestamp":[1796355900,1796356200,1796356500],""" +
            """"indicators":{"quote":[{"close":[1116.5,null,1119.0]}]}}]},""" +
            """{"symbol":"TCS.NS","response":[{"meta":{"symbol":"TCS.NS","chartPreviousClose":3200.0},"indicators":{"quote":[{}]}}]}],"error":null}}"""
        val lines = LiveQuotes.parseSparkLines(body)
        assertEquals(setOf("SBIN.NS"), lines.keys)
        assertEquals(
            MarketSeries.Line(1116.0, listOf(MarketSeries.Point(1_796_355_900L, 1116.5), MarketSeries.Point(1_796_356_500L, 1119.0))),
            lines["SBIN.NS"],
        )
        assertTrue(LiveQuotes.parseSparkLines("""{"spark":{"result":null,"error":{"code":"Bad Request"}}}""").isEmpty())
    }

    @Test
    fun sparkLinesAddressAsksFiveMinutes() {
        assertEquals(
            "https://query1.finance.yahoo.com/v7/finance/spark?symbols=M%26M.NS,%5ENSEI&range=1d&interval=5m",
            LiveQuotes.sparkLinesAddress(listOf("M&M.NS", "^NSEI")),
        )
    }
}
