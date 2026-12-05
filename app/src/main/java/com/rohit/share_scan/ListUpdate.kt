package com.rohit.share_scan

/**
 * How the main list takes a new set of rows. Its adapter diffs the old rows against the new ones, and every row that
 * changed places reaches RecyclerView as a MOVE; RecyclerView then reorders the MOVEs past the other changes in time
 * that grows with the cube of their number. A fresh scan that re-ranked 2,600 shares and changed their prices held
 * the screen's thread there (`OpReorderer.getLastMoveOutOfOrder`) for over ten seconds: the ANR of 5 Dec 2026, 16:18
 * IST. Such a list is swapped whole instead ([swapWhole]): one removal and one insertion. Free of Android types so it
 * can be unit tested.
 */
object ListUpdate {
    /** Rows a diff may move: a longer list whose order changed is swapped whole. */
    const val MOVES_MAX = 200

    /** Whether the rows both [current] and [next] hold (by symbol) stand in another order in [next]. */
    fun reorders(current: List<String>, next: List<String>): Boolean {
        if (current.isEmpty() || next.isEmpty()) return false
        val place = HashMap<String, Int>(next.size * 2)
        next.forEachIndexed { index, symbol -> place[symbol] = index }
        var last = -1
        for (symbol in current) {
            val index = place[symbol] ?: continue
            if (index < last) return true
            last = index
        }
        return false
    }

    /** Whether [next] replaces [current] whole rather than through a diff: a long list whose rows changed places. */
    fun swapWhole(current: List<String>, next: List<String>): Boolean =
        maxOf(current.size, next.size) > MOVES_MAX && reorders(current, next)
}
