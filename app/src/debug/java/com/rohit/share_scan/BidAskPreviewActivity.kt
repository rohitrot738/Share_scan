package com.rohit.share_scan

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Temporary, debug builds only: opens SBIN's real detail sheet and, after its price has come, fills the Bid/Ask strip
 * with a sample book around that price ("book"), opened to its depth ("depth"); "hint" leaves the sheet as a phone
 * without Angel One keys sees it, "flow" opens it on the Order Flow tab. No login. Removed before merging.
 */
class BidAskPreviewActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(View(this).apply { setBackgroundColor(Color.BLACK) })
        val mode = intent.getStringExtra("mode").orEmpty()
        val stock = ScanResult("SBIN", 812.35, 71.4, 1.3, 2.4, change1d = 0.62, name = "State Bank of India")
        val dialog = StockDetailSheet(this, stock, openOnOrderFlow = mode == "flow").show()
        if (mode != "book" && mode != "depth") return
        window.decorView.postDelayed({
            val strip = dialog.findViewById<BidAskView>(R.id.detailBidAsk) ?: return@postDelayed
            val shown = dialog.findViewById<TextView>(R.id.detailPrice)?.text?.toString().orEmpty()
            val price = shown.filter { it.isDigit() || it == '.' }.toBigDecimalOrNull() ?: BigDecimal("812.35")
            val tick = BigDecimal("0.05")
            val bid = price.divide(tick, 0, RoundingMode.FLOOR).multiply(tick)
            val bidQty = listOf(1_250L, 2_340L, 3_100L, 860L, 4_500L)
            val bidOrders = listOf(14, 21, 27, 9, 33)
            val askQty = listOf(980L, 1_720L, 5_200L, 640L, 2_900L)
            val askOrders = listOf(11, 16, 41, 7, 24)
            val bids = (0 until 5).map { DepthLevel(bid - tick * BigDecimal(it), bidQty[it], bidOrders[it]) }
            val asks = (0 until 5).map { DepthLevel(bid + tick * BigDecimal(it + 2), askQty[it], askOrders[it]) }
            strip.showBook(MarketDepth(bids, asks, 185_000, 140_000), live = true)
            if (mode == "depth") strip.performClick()
        }, 12_000)
    }
}
