# Horizon Look Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A third look, Horizon, in 🎨 रूप-रंग → Background: plain surfaces white by day and dark by night, the home
screen arranged as a premium list with a bottom bar, the share page reordered, and every screen readable in both.

**Architecture:** The look is a third `BackgroundChoice`. While it is picked, `ShareScanApp` sets the night mode from
a day/night choice, and every activity starts on `Theme.ShareScan.Horizon`, a Material3 DayNight theme whose night
colours are in `values/` and whose day colours are all in `values-notnight/`. Galaxy and Space Glass keep forcing
night, so they never read `values-notnight/`. Home and the share page are rearranged at run time, the way
`setUpCompact` rearranges home for Space Glass. The new pieces (the bottom bar, the Nifty line, the scan and tools
lines, the filter-chip line and the new row) live in their own layouts and are hidden in the other looks.

**Tech Stack:** Kotlin 2.0.21, ViewBinding, Material 1.12 (BottomNavigationView, NavigationRailView), minSdk 26, JUnit 4
tests that read layouts and sources.

**Spec:** `docs/superpowers/specs/2026-12-22-horizon-look-design.md`

## Global Constraints

- The look's name is **Horizon** in every language (like Galaxy and Space Glass). It has key `"horizon"`.
- Galaxy and Space Glass do not change at all. Night stays forced for them, and their code paths are untouched
  apart from reading the same values through new helpers.
- The default look does not change: a new install and an upgraded phone keep the look they have.
- New Horizon layouts use only 24, 16, 14 and 12 sp, and only gaps of 8, 16 and 24 dp. A hairline is 1dp.
- The accent is Share Scan's violet: `#5B3FD0` by day and `#A78BFA` by night. Do not copy Groww's green or Kite's blue.
- Text contrast is at least 4.5:1 on its surface. Bull and bear are at least 3:1, by day and by night.
- The new parts use drawn icons, with no emoji in their labels: ic_radar, ic_market, ic_order_block, ic_target,
  ic_menu, ic_search, ic_paper_trade, ic_sort, ic_tune, ic_star.
- Strings go in values/ (Hinglish), values-hi/ and values-en/.
- No new network hosts and no new libraries.
- CLAUDE.md applies:
  - a new changelog entry with `"version": ""`; first the previous top entry gets "1.2.173";
  - a guide part with 360px JPEG screenshots, plus शब्दकोश and आम सवाल entries;
  - the contents and Menu lists stay in step.
- Merge only on "merge karo", as a squash. Show the emulator shots first. Remove the temporary shots files before
  merging.
- Local tests: `bash /tmp/claude-0/s/801071061711/scratchpad/jvm/horizon.sh <TestClass>...`. The script compiles the
  Android-free sources (LookChoices.kt, HorizonLook.kt, Changelog.kt) with the tests and runs JUnit from `app/`. CI's
  android job runs every unit test.

## Review Focus

1. **Going back to Galaxy by day.** It must come back dark, because night is forced again. Covered by
   `nightModeOfGalaxyAndSpaceGlassIsAlwaysNight` (Task 1).
2. **Glass left on in Settings while Horizon is picked.** No glass may show. Covered by `horizonNeverWearsGlass`
   (Task 1); MainActivity uses `wearsGlass`.
3. **No scan yet, or the Nifty series missing or short.** The Nifty line hides; it never shows "0.00%". Covered by
   `niftyMoveNeedsTwoCloses` (Task 6).
4. **A price above the 20-day high or below the 10-day low (a breakout), or low equal to high.** The dot sits at the
   bar's end, and the bar hides when low equals high. Covered by `rangeFractionClampsAndRejectsFlatRanges` (Task 8).
5. **A share with no day's change (`change1d` null).** The row says "—" in the neutral colour, never "+0.00%".
   Covered by `cleanChangeShowsADashWhenUnknown` (Task 7).

---

### Task 1: The Horizon choice and its day and night

**Files:**
- Create: `app/src/main/java/com/rohit/share_scan/LookChoices.kt`. Move `BackgroundChoice`, `ListLayout` and
  `ItemStyle` here unchanged from AppSettings.kt; the file has no Android imports.
- Create: `app/src/main/java/com/rohit/share_scan/HorizonLook.kt`, with no Android imports.
- Modify: `AppSettings.kt` (remove the moved enums; add `dayNight`), `ShareScanApp.kt`.
- Create: `/tmp/claude-0/s/801071061711/scratchpad/jvm/horizon.sh`, the local runner.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonLookTest.kt`

**Interfaces:**
- Produces:
  - `BackgroundChoice.HORIZON("horizon")` and `val BackgroundChoice.plain: Boolean` (true only for HORIZON).
  - `fun BackgroundChoice.wearsGlass(glassEnabled: Boolean): Boolean`.
  - `enum class DayNight(val key: String) { PHONE("phone"), DAY("day"), NIGHT("night") }` with
    `fromKey(key: String?): DayNight` (default PHONE).
  - `enum class NightMode { FOLLOW, DAY, NIGHT }` and `fun nightMode(background: BackgroundChoice, dayNight: DayNight):
    NightMode`.
  - `AppSettings.dayNight: DayNight`, stored under `"day_night"`.
  - `fun NightMode.appCompat(): Int` in ShareScanApp.kt, mapping to the `AppCompatDelegate.MODE_NIGHT_*` constants.

- [ ] **Step 1: Write the failing tests in HorizonLookTest**
  - `horizonIsTheThirdLook`: `BackgroundChoice.entries.map { it.key }` equals
    `listOf("galaxy", "space_glass", "horizon")`; `BackgroundChoice.fromKey("horizon")` is HORIZON;
    `fromKey("nonsense")` is GALAXY; `fromKey(null, compactList = true)` is SPACE_GLASS.
  - `onlySpaceGlassIsCompactAndOnlyHorizonIsPlain`: `compact` is true only for SPACE_GLASS; `plain` is true only for
    HORIZON.
  - `nightModeOfGalaxyAndSpaceGlassIsAlwaysNight`: for GALAXY and SPACE_GLASS, every `DayNight` gives
    `NightMode.NIGHT`.
  - `nightModeOfHorizonFollowsTheChoice`: PHONE gives FOLLOW, DAY gives DAY, NIGHT gives NIGHT;
    `DayNight.fromKey(null)` is PHONE.
  - `horizonNeverWearsGlass`: `HORIZON.wearsGlass(true)` is false; `GALAXY.wearsGlass(true)` is true;
    `GALAXY.wearsGlass(false)` is false.
- [ ] **Step 2: Run them and see them fail**
  Run: `bash …/horizon.sh HorizonLookTest`. Expected: compile errors for HORIZON, plain, DayNight and nightMode.
- [ ] **Step 3: Implement.**
  - Move the three enums.
  - Add HORIZON, `plain`, `wearsGlass`, DayNight, NightMode and `nightMode`.
  - Add `AppSettings.dayNight`.
  - In `ShareScanApp.onCreate`, replace the forced `MODE_NIGHT_YES` with
    `nightMode(settings.background, settings.dayNight).appCompat()`.
  - ListLayout.AUTO keeps `ItemStyle.CARD` for HORIZON until Task 7.
- [ ] **Step 4: Run and pass.** Same command. Expected: `OK (5 tests)`.
- [ ] **Step 5: Commit** "Horizon: a third look choice and its day and night".

### Task 2: The Horizon theme and its day and night colours

**Files:**
- Create:
  - `res/values/styles_horizon.xml`
  - `res/values/colors_horizon.xml` (night colours)
  - `res/values-notnight/colors_horizon.xml` (day colours)
  - `res/values-notnight/colors.xml` (day versions of the raw colours)
  - `res/values-notnight/colors_terminal.xml`
- Modify: `res/values/attrs.xml` (add `scanInk`), `res/values/styles_glass.xml` (set `scanInk` to white in
  Base.Theme.ShareScan), `MainActivity.kt` (theme pick), `MarketActivity.kt` and `OrderBlockActivity.kt` (theme pick,
  system bars).
- Test: `app/src/test/java/com/rohit/share_scan/HorizonPaletteTest.kt`

**Interfaces:**
- Produces:
  - Styles:
    - `Theme.ShareScan.Horizon`, with parent `Base.Theme.ShareScan.Horizon`, whose parent is
      `Theme.Material3.DayNight.NoActionBar`;
    - `Theme.ShareScan.Horizon.Terminal`;
    - `ThemeOverlay.ShareScan.Horizon.BottomSheetDialog`, with no blur and an opaque `?attr/colorSurface` sheet.
  - Colours: `horizon_bg`, `horizon_surface`, `horizon_surface_low`, `horizon_surface_high`, `horizon_text`,
    `horizon_text_soft`, `horizon_outline`, `horizon_accent`, `horizon_on_accent`, `horizon_accent_container`,
    `horizon_on_accent_container`.
  - The attribute `scanInk` (colour), meant for lines and hairlines drawn over surfaces: white in the dark looks,
    `horizon_text` in Horizon.
  - `fun AppSettings.themeStyle(): Int` and `fun AppSettings.terminalStyle(): Int?` in HorizonLook.kt's Android
    companion file `HorizonTheme.kt`.

- [ ] **Step 1: Write the failing tests in HorizonPaletteTest.** They read the XML files and resolve `@color/` links
  within the same folder, then within `values/`.
  - `dayTextMeetsContrastOnEverySurface`: `horizon_text` and `horizon_text_soft` against `horizon_bg`,
    `horizon_surface`, `horizon_surface_low` and `horizon_surface_high` from values-notnight; every ratio is ≥ 4.5.
  - `nightTextMeetsContrastOnEverySurface`: the same check with the values/ colours.
  - `bullBearAndWarnStandOutByDayAndNight`: `bull`, `bear` and `warn` against `horizon_bg` and `horizon_surface` are
    ≥ 3.0. By day this uses values-notnight; by night it uses values/.
  - `theAccentIsShareScansVioletNotAnotherAppsColour`: `horizon_accent` is `#5B3FD0` by day and `#A78BFA` by night.
  - `dayFolderOnlyOverridesColoursThatExist`: every name in `values-notnight/*.xml` also exists in a `values/*.xml`.
  - `horizonThemeIsDayNightAndTheOthersStayDark`: `Base.Theme.ShareScan.Horizon`'s parent is
    `Theme.Material3.DayNight.NoActionBar`, and `Base.Theme.ShareScan`'s parent is still
    `Theme.Material3.Dark.NoActionBar`.
- [ ] **Step 2: Run them and see them fail.** `bash …/horizon.sh HorizonPaletteTest`. Expected: FAIL, files not found.
- [ ] **Step 3: Implement.**
  - **Palette:**
    - Day: bg `#F7F7FA`, surface `#FFFFFF`, surface_low `#F1F1F6`, surface_high `#E9E8F0`, text `#16151F`,
      text_soft `#5A5868`, outline `#DAD8E3`, accent `#5B3FD0`.
    - Night: bg `#0F1117`, surface `#171A22`, surface_low `#13151C`, surface_high `#20232D`, text `#ECEBF3`,
      text_soft `#A3A1B3`, outline `#2C2F3A`, accent `#A78BFA`.
    - Day raw colours: bull `#0E8A4F`, bear `#C62F45`, warn `#9A6200`, neutral `#5A5868`, the containers as 12% tints
      on white, `gate_scrim` `#F2F7F7FA`.
    - Terminal by day: bg `#F7F7FA`, card `#FFFFFF`, line `#DAD8E3`, text `#16151F`, muted `#5A5868`, teal `#0F7C72`,
      bull `#0E8A4F`, bear `#C62F45`, amber `#9A6200`, blue `#2453C8`.
    - Adjust any value a test rejects; the tests decide.
  - **Theme:** Base.Theme.ShareScan.Horizon carries every item Theme.ShareScan has, mapped to the horizon colours.
    - The glass attributes are flat: card alpha 1, rims at `horizon_outline`, chip surfaces transparent, shines and
      iris transparent.
    - `scanHeroBackground` and `scanLogoBackground` are plain `?attr/colorSurface` drawables, and `scanHeroArt` is
      `@null`.
  - **Theme pick in MainActivity:** call `setTheme(settings.themeStyle())`. It gives `R.style.Theme_ShareScan_Horizon`
    with Horizon, and `settings.theme.style` otherwise. Then lay `GLASS_OFF_OVERLAY` whenever `!settings.background.wearsGlass(...)`.
    The font overlay stays.
  - **Market and Order Block:** call `settings.terminalStyle()?.let(::setTheme)` before `super.onCreate`. It is
    `R.style.Theme_ShareScan_Horizon_Terminal` with Horizon and null otherwise. Then, and use `enableEdgeToEdge()` with the default auto style in place of `SystemBarStyle.dark`.
- [ ] **Step 4: Run and pass.** Expected: `OK (6 tests)`. Then run `horizon.sh HorizonLookTest HorizonPaletteTest`.
- [ ] **Step 5: Commit** "Horizon: its theme, white by day and dark by night".

### Task 3: Lines drawn in the theme's ink, not in white

**Files:**
- Modify: `FlatStyle.kt` (`wearsFlat` becomes `background.compact || background.plain`; every `Color.WHITE` for rims
  and fills becomes `context.ink()`), `GlassRangeSlider.kt`, `GlassMeter.kt`, `StockAdapter.kt:634`,
  `FilterSheet.kt:269`, `MainActivity.kt:845`, `MarketLinesView.kt`, `MarketStripView.kt`, `OrderBlockChartView.kt`,
  `StrengthBarView.kt`.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonInkTest.kt`

**Interfaces:**
- Consumes: the `scanInk` attribute (Task 2).
- Produces: `@ColorInt fun Context.ink(): Int` in FlatStyle.kt. It reads `R.attr.scanInk` and falls back to
  `Color.WHITE`.

- [ ] **Step 1: Write the failing test** `noWhiteLinesLeftInTheDrawnViews`. In the files listed above, every line
  holding `Color.WHITE`, `0x..FFFFFF` or `0xFFFFFFFF` must end with the comment `// on a coloured fill` (text or a
  bead on an accent fill, which stays white). Also `wearsFlatCoversHorizon`: FlatStyle.kt contains
  `background.compact || background.plain`.
- [ ] **Step 2: Run it and see it fail.** Expected: FAIL, listing about 30 lines.
- [ ] **Step 3: Implement.** Replace each one with `ink()`, keeping its alpha. Mark the few that sit on a coloured
  fill: FootprintCanvasView's strong cells, the slider bead, the switch bead. In the dark looks `ink()` is white, so
  they draw exactly as before.
- [ ] **Step 4: Run and pass.** Run `horizon.sh HorizonInkTest HorizonLookTest HorizonPaletteTest`.
- [ ] **Step 5: Commit** "Horizon: hairlines and glows in the theme's ink".

### Task 4: 🎨 रूप-रंग with Horizon picked

**Files:**
- Modify:
  - `MenuSheets.kt`:
    - `BackgroundSheet` shows three cards, two in the first row and Horizon below;
    - `BackgroundPreview.of(HORIZON)` draws a white top half over a dark bottom half, with a violet line between;
    - `LookSheet`'s THEME card becomes the दिन/रात card while Horizon is picked;
    - in SettingsSheet, `settingSkyRow`, `settingGlassRow`, `settingGlass` and `settingGlassCurrent` are hidden
      with Horizon.
  - `res/values*/strings_sky.xml`, `res/values*/strings_menu.xml`.
  - `MainActivity.kt`: the background and day/night picks set the night mode before `recreate()`.
- Create: `DayNightSheet` in MenuSheets.kt, a sheet with three `chip_choice` rows: फ़ोन के हिसाब से, हमेशा दिन,
  हमेशा रात.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonLookSheetTest.kt`

**Interfaces:**
- Consumes: `DayNight`, `nightMode` and `appCompat()` (Task 1).
- Produces: the strings `background_horizon` ("Horizon"), `background_horizon_body`, `daynight_title`,
  `daynight_phone`, `daynight_day`, `daynight_night` and `daynight_body`, in all three folders.
  `fun AppCompatActivity.applyLook(settings: AppSettings)` sets the night mode and recreates; it lives in
  HorizonTheme.kt.

- [ ] **Step 1: Write the failing tests.**
  - `horizonStringsInEveryLanguage`: each string above is in values/, values-hi/ and values-en/, and none is empty.
    `background_horizon` is "Horizon" in all three.
  - `everyBackgroundHasAPreview`: MenuSheets.kt contains `BackgroundChoice.HORIZON ->` in `BackgroundPreview.of`
    and in `title` and `body`.
  - `glassAndSkyRowsHideWithHorizon`: MenuSheets.kt sets `settingGlassRow.isVisible` and `settingSkyRow.isVisible`
    from `!settings.background.plain`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Hinglish copy:
  - `background_horizon_body`: "दिन में सफ़ेद, रात में गहरा • नीचे पट्टी वाला साफ़ layout";
  - `daynight_title`: "दिन या रात";
  - `daynight_body`: "Horizon का रंग: फ़ोन के हिसाब से, हमेशा दिन या हमेशा रात".
  - values-hi and values-en get the same lines in their own words.
- [ ] **Step 4: Run and pass.**
- [ ] **Step 5: Commit** "Horizon: pick it in रूप-रंग, with दिन या रात".

### Task 5: The bottom bar, and the rail on a phone on its side

**Files:**
- Create:
  - `res/menu/nav_horizon.xml` with items, in this order: `nav_scan` (ic_radar, "स्कैन"), `nav_market`
    (ic_market, "बाज़ार"), `nav_order_block` (ic_order_block, "Order Block"), `nav_sambhavna` (ic_target, "संभावना")
    and `nav_menu` (ic_menu, "Menu").
  - `HorizonNav.kt` with `object HorizonNav { fun attach(activity: AppCompatActivity, host: ViewGroup, current: Int,
    onPick: (Int) -> Unit): NavigationBarView }`. It inflates a `BottomNavigationView` at the bottom in portrait and a
    `NavigationRailView` at the start in landscape. Labels are always shown.
- Modify:
  - `activity_main.xml`, `activity_market.xml` and `activity_order_block.xml`: a hidden `FrameLayout` `navHost` at the
    bottom, and a start-side host for the rail.
  - MainActivity, MarketActivity and OrderBlockActivity: attach with Horizon.
  - Strings `nav_scan`, `nav_market`, `nav_sambhavna` and `nav_menu` in all three languages.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonNavTest.kt`

**Interfaces:**
- Produces: `HorizonNav.attach`. Item ids are `R.id.nav_scan`, `R.id.nav_market`, `R.id.nav_order_block`,
  `R.id.nav_sambhavna` and `R.id.nav_menu`.
- Behaviour:
  - स्कैन on home does nothing; on Market or Order Block it finishes back to home.
  - बाज़ार and Order Block start their screens, or finish to them when they are the one below.
  - संभावना and Menu open their sheets over home. From Market or Order Block they first go home, with
    `EXTRA_SAMBHAVNA` or a new `EXTRA_MENU`.

- [ ] **Step 1: Write the failing tests.**
  - `fiveItemsInOrderWithDrawnIcons`: reads nav_horizon.xml and checks the five ids in order, each with an
    `android:icon`.
  - `labelsCarryNoEmoji`: each item's title string, in all three languages, has no code point ≥ U+2190 except
    Devanagari (U+0900–U+097F).
  - `everyScreenHostsTheBar`: the three activity layouts each hold `navHost`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** Ruling (ledger it): landscape gets a `NavigationRailView`, not a bar that slides away.
  बाज़ार is always on its side and has no list to scroll, so a sliding bar would cover its lines. The rail is the
  Material pattern for wide screens.
- [ ] **Step 4: Run and pass.**
- [ ] **Step 5: Commit** "Horizon: a bottom bar for स्कैन, बाज़ार, Order Block, संभावना and Menu".

### Task 6: Home arranged as a premium list

**Files:**
- Create:
  - `res/layout/home_horizon.xml`, included in activity_main.xml with `android:visibility="gone"`. Its views, top to
    bottom:
    - `niftyLine` (14sp);
    - ChipGroup `horizonModes` (single selection) with `horizonBreakout` and `horizonSupport`;
    - `scanLine`: `scanSummary` (14sp), `horizonScan` (a filled button), `horizonClear` (a 48dp round 🗑 icon
      button) and `horizonProgress` (a 2dp LinearProgressIndicator);
    - `toolsLine`: `sortButton` (a text button with ic_sort), `filtersButton` (a text button with ic_tune) and
      `starToggle` (a 48dp icon toggle with ic_star);
    - ChipGroup `activeFilters`.
  - `HorizonHome.kt`, with `class HorizonHome(activity: MainActivity, ui: ActivityMainBinding)` and
    `fun setUp()` / `fun render(state: ScanUiState)`.
- Modify:
  - `MainActivity.kt`: `if (settings.background.plain) horizon = HorizonHome(this, ui).also { it.setUp() }`, and a
    `render` call.
  - `FilterSheet.kt`: with Horizon, the sector row and the Support reach chips sit at the sheet's top.
  - `HorizonLook.kt`: add `niftyMove`.
  - Strings: `nifty_line`, `scan_summary`, `filters_count`, `sort_button`, `star_toggle`.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonHomeTest.kt`

**Interfaces:**
- Consumes: `HorizonNav` (Task 5), `openScanPanel`, `pickSortFrom`, `openSectors` and the filter sheet (existing).
- Produces: `data class NiftyMove(val close: Double, val percent: Double)` and
  `fun niftyMove(closes: List<Double>): NiftyMove?` in HorizonLook.kt.
- On setUp:
  - brandHeader keeps the name. `appVersion` and `menuButton` hide; `paperButton` stays, and a search icon button is
    added beside it.
  - `modeRow`, `hero`, `resultsHeading` and `listToolsScroll` hide, and home_horizon shows.
  - The hero and modeRow move into the scan panel, as `setUpCompact` does, so tapping `scanLine` opens them.

- [ ] **Step 1: Write the failing tests.**
  - `niftyMoveNeedsTwoCloses`: `niftyMove(emptyList())` and `niftyMove(listOf(24000.0))` are null;
    `niftyMove(listOf(0.0, 24000.0))` is null; `niftyMove(listOf(24036.0, 24180.0))` gives close 24180.0 and percent
    ≈ 0.599 (±0.001).
  - `homeHorizonUsesFourSizesAndThreeGaps`: home_horizon.xml text sizes ⊆ {24sp, 16sp, 14sp, 12sp}, and every
    margin or padding ⊆ {0dp, 1dp, 8dp, 16dp, 24dp}.
  - `homeHorizonHoldsItsPieces`: the ids above exist, and `horizonModes` has exactly two Chip children.
  - `homeHorizonDrawsIcons`: `sortButton`, `filtersButton` and `starToggle` have an icon, and no text attribute
    there holds an emoji.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** The Nifty line reads `ScanOutput.benchmark?.closes`, shown as
  "NIFTY 50  24,180  +0.60%" in bull or bear. The line hides when `niftyMove` is null.
  - `activeFilters` holds a closable chip for each filter that is on: the sector, the Support reach, the product from a
    share page, and any Filters limit that differs from the scan's default. Closing a chip clears that filter. The line
    hides when nothing is on.
  - `filtersButton` reads "Filters · 2" with two on, and just "Filters" with none.
- [ ] **Step 4: Run and pass.**
- [ ] **Step 5: Commit** "Horizon: home as a list with one scan line and one tools line".

### Task 7: The thin row

**Files:**
- Create: `res/layout/item_stock_clean.xml`. Its four TextViews are `cleanSymbol` (16sp bold), `cleanMeta` (12sp,
  text_secondary), `cleanPrice` (16sp bold) and `cleanChange` (12sp), with a 1dp hairline `cleanDivider` at the bottom.
- Modify:
  - LookChoices.kt: `ItemStyle.CLEAN` is added **last**, so the stored ordinals stay; `ListLayout.AUTO` gives CLEAN
    for HORIZON.
  - StockAdapter.kt: a `clean` binding and `bindClean`. Tap opens the share, and a long press toggles ★.
  - HorizonLook.kt: `cleanChangeText`.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonRowTest.kt`

**Interfaces:**
- Produces: `fun cleanChangeText(change: Double?): String`. It returns "—" for null, "+2.40%" for 2.4, "−1.20%" for
  −1.2 (with U+2212), and "0.00%" for 0.0.

- [ ] **Step 1: Write the failing tests.**
  - `theRowSaysFourThings`: item_stock_clean.xml has exactly 4 TextViews with the ids above, sizes exactly
    {16sp, 12sp}, and no MaterialCardView.
  - `autoLayoutOnHorizonIsTheThinRow`: `ListLayout.AUTO.style(BackgroundChoice.HORIZON) == ItemStyle.CLEAN`;
    `ListLayout.AUTO.style(GALAXY) == CARD`; `ItemStyle.entries.last() == CLEAN`.
  - `cleanChangeShowsADashWhenUnknown`: the four values above.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** `cleanMeta` reads "NSE · Breakout 8.2", using the stock's exchange, setup name and score.
- [ ] **Step 4: Run and pass.**
- [ ] **Step 5: Commit** "Horizon: a thin row that says four things".

### Task 8: The share page arranged like a stock page

**Files:**
- Modify:
  - `sheet_stock_detail.xml`: add `detailStar` (a 48dp icon toggle in the header, gone by default) and
    `detailRange`. `detailRange` is a hidden LinearLayout with `detailRangeLow` (12sp), a `StrengthBarView`-like 4dp
    bar `detailRangeBar` with a dot, and `detailRangeHigh` (12sp).
  - `StockDetailSheet.kt`: a `horizon: Boolean` read from settings, and an `onStar: (() -> Unit)? = null` parameter.
    `arrangeForHorizon()`:
    - the price at 24sp and the tabs as text;
    - Overview's children reordered to chart section, `detailRange`, score section, stats section (as two columns),
      CR360 section, then products;
    - चार्ट filled, and Groww, Angel One and Zerodha outlined.
  - The callers in MainActivity, MarketActivity, OrderBlockActivity and WatchlistSheet pass `onStar` where they own
    the watchlist.
  - `HorizonLook.kt`: add `rangeFraction`.
- Test: `app/src/test/java/com/rohit/share_scan/HorizonDetailTest.kt`

**Interfaces:**
- Produces: `fun rangeFraction(low: Double, high: Double, price: Double): Float?`. It returns null when
  `high <= low` or any value is not finite; otherwise `((price - low) / (high - low))` clamped to 0..1.

- [ ] **Step 1: Write the failing tests.**
  - `rangeFractionClampsAndRejectsFlatRanges`: (398, 418, 412.3) ≈ 0.715; (398, 418, 430) is 1f; (398, 418, 390) is 0f;
    (400, 400, 400) is null; (NaN, 418, 400) is null.
  - `thePageHasAStarAndARangeBar`: `detailStar` and `detailRange` exist in sheet_stock_detail.xml, and both are `gone`.
  - `onlyHorizonRearranges`: StockDetailSheet.kt calls `arrangeForHorizon()` only under `if (horizon)`.
- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** The range bar reads "10 दिन का low" and "20 दिन का high" (`PriceStructure.low10`,
  `high20`). It hides when `rangeFraction` is null or the share has no structure.
- [ ] **Step 4: Run and pass.**
- [ ] **Step 5: Commit** "Horizon: the share page opens on its chart".

### Task 9: Every screen by day and by night, on the emulator

**Files:**
- Create (temporary, removed before merge): `.github/horizon-shots/run.sh`, `.github/workflows/horizon-shots.yml`
  (triggers on `claude/third-look-*`) and `horizon-shots/`. These are built from the space-audit script recovered in
  `/tmp/claude-0/s/801071061711/scratchpad/old-shots/`.
- Modify: whatever the shots show is wrong.

- [ ] **Step 1:** The script picks Horizon in रूप-रंग, then `adb shell cmd uimode night no`, then a scan. It
  pictures every screen in spec goal 3:
  - home (both modes), the scan panel, the share page (3 swipes) and the bottom bar's five targets;
  - every Menu entry and Filters, sectors, Watchlist, संभावना, बाज़ार, Order Block and its chart sheet;
  - paper trading, settings, About, the guide and the account.
  Then the same with `night yes`. Then landscape home, the share page, बाज़ार and Order Block. Then en and hi home and
  the share page. Then Galaxy and Space Glass home and the share page.
- [ ] **Step 2:** Push and wait for the commit of `horizon-shots/`. Read every picture against the anti-goals:
  glass on white, neon on white, an unreadable chart, a sheet dark by day, or emoji in the new parts.
- [ ] **Step 3:** Fix each finding at its source, with a test where one can pin it. Re-run until a whole set is clean.
- [ ] **Step 4:** Compare the Galaxy and Space Glass shots with the guide's current pictures; nothing changed.
- [ ] **Step 5: Commit** each fix as its own commit, named for what it fixes.

### Task 10: Guide, changelog and clean-up

**Files:**
- Modify:
  - `assets/guide/index.html`:
    - a new part 23 "🌅 Horizon: दिन और रात वाला रूप" after part 22 (Menu); routine, शब्दकोश and आम सवाल become 24,
      25 and 26;
    - the contents list;
    - शब्दकोश: नीचे की पट्टी, दिन/रात रूप;
    - आम सवाल: where Watchlist, the sector and Order Block are in Horizon, and how to go back to Galaxy;
    - part 22's रूप-रंग lines mention the third background.
  - `assets/changelog.json`: the previous top entry gets "1.2.173", and a new top entry `""` dated 2026-12-22 with
    one Hindi line per visible change.
- Create: `assets/guide/img/horizon-day.jpg`, `horizon-night.jpg` and `horizon-detail.jpg` (360px wide JPEG, from
  Task 9's shots).
- Delete before merge: `.github/horizon-shots/`, `.github/workflows/horizon-shots.yml`, `horizon-shots/`.
- Test: the existing `GuideAssetTest` and `ChangelogTest`.

- [ ] **Step 1:** Write the part. Cover:
  - where to pick it, and what दिन या रात does;
  - the bar's five slots;
  - the scan line, and tapping it for the board;
  - the tools line, and where the sector and reach went;
  - the row's four things;
  - the share page's order, with an example from the shots' real numbers;
  - a caution: the Nifty line is the last scan's close, not live.
- [ ] **Step 2:** Run `bash …/horizon.sh GuideAssetTest ChangelogTest MenuLayoutTest HomeSpaceTest SheetSpaceTest`
  plus every Horizon test. Expected: all OK.
- [ ] **Step 3:** Remove the temporary shots files, then push. CI's android and apk checks go green.
- [ ] **Step 4: Commit** "Horizon: guide part 23, changelog, shots removed".
