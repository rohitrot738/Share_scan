package com.rohit.share_scan

import java.math.BigDecimal
import java.math.RoundingMode

/** The numbers of the live Bid/Ask strip ([BidAskView]); free of Android types so it can be unit tested. */
internal object BidAskFormat {
    /** [value] with Indian digit grouping: 1,250 then 1,85,000 then 1,23,45,678. */
    fun grouped(value: Long): String {
        val digits = if (value == Long.MIN_VALUE) "9223372036854775808" else kotlin.math.abs(value).toString()
        val sign = if (value < 0) "-" else ""
        if (digits.length <= 3) return sign + digits
        val head = digits.dropLast(3)
        val pairs = head.reversed().chunked(2).joinToString(",").reversed()
        return sign + pairs + "," + digits.takeLast(3)
    }

    /** "812.30", or "—" when there is no price. */
    fun price(value: BigDecimal?): String = value?.setScale(2, RoundingMode.HALF_UP)?.toPlainString() ?: "—"

    /** The buyers' share of the shares waiting on both sides, from 0 to 1; null when neither side has any. */
    fun buyShare(totalBuy: Long, totalSell: Long): Float? {
        val buy = totalBuy.coerceAtLeast(0)
        val both = buy + totalSell.coerceAtLeast(0)
        return if (both <= 0) null else buy.toFloat() / both.toFloat()
    }

    /** One level's [quantity] against the largest level's [max], from 0 to 1. */
    fun levelShare(quantity: Long, max: Long): Float = if (max <= 0) 0f else (quantity.toFloat() / max.toFloat()).coerceIn(0f, 1f)
}
