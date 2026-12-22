package com.rohit.share_scan

/**
 * The home screen's background and the layout that comes with it, picked apart from the theme's colours: the Milky
 * Way with the cards ([GALAXY]), Space Glass's grid and price line with the compact table ([SPACE_GLASS]), or
 * Horizon's plain day and night list ([HORIZON]). The first two keep their own animation and take any theme's colours;
 * Horizon has its own colours. [key] is what the settings store.
 */
enum class BackgroundChoice(val key: String) {
    GALAXY("galaxy"),
    SPACE_GLASS("space_glass"),

    /**
     * Plain surfaces, white by day and dark by night ([DayNight]), with the home screen as a list under a bottom bar
     * and no sky, glass or glow.
     */
    HORIZON("horizon");

    /** Space Glass comes with the compact table (slim header, a line a stock, floating bar); the Milky Way with the cards. */
    val compact: Boolean
        get() = this == SPACE_GLASS

    /** Horizon: no sky, no glass, and the day or night of [DayNight]; the other two are always dark. */
    val plain: Boolean
        get() = this == HORIZON

    /** Whether the cards, sheets and chips wear the glass: never on Horizon, whatever the glass setting says. */
    fun wearsGlass(glassEnabled: Boolean): Boolean = glassEnabled && !plain

    companion object {
        /**
         * The stored background; with none stored yet (1.2.138 and before), Space Glass for a phone that had the
         * compact list on, the Milky Way otherwise.
         */
        fun fromKey(key: String?, compactList: Boolean = false): BackgroundChoice =
            entries.firstOrNull { it.key == key } ?: if (compactList) SPACE_GLASS else GALAXY
    }
}

/**
 * How the home list draws its stocks (Menu → Layout): the background's own ([AUTO]: the Milky Way's cards, Space
 * Glass's table, Horizon's thin row), or one of the blueprint's three, on any background. [key] is what the settings store.
 */
enum class ListLayout(val key: String) {
    AUTO("auto"),
    ACCORDION("accordion"),
    BENTO("bento"),
    SWIPE("swipe");

    /** The item style the list uses with [background]. */
    fun style(background: BackgroundChoice): ItemStyle = when (this) {
        AUTO -> when {
            background.compact -> ItemStyle.ROW
            background.plain -> ItemStyle.CLEAN
            else -> ItemStyle.CARD
        }
        ACCORDION -> ItemStyle.ACCORDION
        BENTO -> ItemStyle.BENTO
        SWIPE -> ItemStyle.SWIPE
    }

    companion object {
        fun fromKey(key: String?): ListLayout = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/**
 * One stock in the home list: a card, a table line, an accordion card, a bento tile, a swipe card or Horizon's thin row
 * ([CLEAN], last, so the others keep their places).
 */
enum class ItemStyle { CARD, ROW, ACCORDION, BENTO, SWIPE, CLEAN }
