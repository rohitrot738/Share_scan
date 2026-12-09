package com.rohit.share_scan

/**
 * What one shared Angel One connection subscribes to: every open watch's shares, each in the highest mode any watch
 * asks for (SNAP_QUOTE carries all of QUOTE, QUOTE all of LTP), and what to send when the watches change.
 */
internal object AngelSubscriptions {
    /** One screen's ask: these [instruments] in this [mode] ([AngelPacket.LTP], [AngelPacket.QUOTE] or [AngelPacket.SNAP_QUOTE]). */
    data class Watch(val instruments: Set<AngelInstrument>, val mode: Int)

    /** What to send: shares to [unsubscribe] and to [subscribe], each grouped by mode, in the order first met. */
    data class Change(val unsubscribe: Map<Int, List<AngelInstrument>>, val subscribe: Map<Int, List<AngelInstrument>>) {
        val isEmpty: Boolean get() = unsubscribe.isEmpty() && subscribe.isEmpty()
    }

    /** Each share any of [watches] asks for, with the highest mode asked. */
    fun merge(watches: Collection<Watch>): Map<AngelInstrument, Int> {
        val merged = LinkedHashMap<AngelInstrument, Int>()
        for (watch in watches) {
            for (instrument in watch.instruments) merged[instrument] = maxOf(merged[instrument] ?: 0, watch.mode)
        }
        return merged
    }

    /**
     * From [before] to [after]: a share gone is unsubscribed in its old mode, a new one subscribed in its mode, and one
     * whose mode changed both (Angel One counts each mode as its own subscription).
     */
    fun diff(before: Map<AngelInstrument, Int>, after: Map<AngelInstrument, Int>): Change {
        val unsubscribe = LinkedHashMap<Int, MutableList<AngelInstrument>>()
        val subscribe = LinkedHashMap<Int, MutableList<AngelInstrument>>()
        for ((instrument, mode) in before) {
            if (after[instrument] != mode) unsubscribe.getOrPut(mode) { mutableListOf() } += instrument
        }
        for ((instrument, mode) in after) {
            if (before[instrument] != mode) subscribe.getOrPut(mode) { mutableListOf() } += instrument
        }
        return Change(unsubscribe, subscribe)
    }
}
