# 🎨 Horizon: a third look, arranged the way premium trading apps arrange theirs — design

Asked for on 21–22 Dec 2026. After comparing Share Scan with Kite, Groww and Angel One, the user asked how the app
would be arranged to feel premium ("Ab tum in se tulna karke kaise sajaoge ki ye v premium jaisa lage"), said the
glass need not stay ("Aisa jaruri nhi ki glass wala rahega"), asked that the structure be compared and not only the
colours ("Bas tum color hi dekhte ho ki ki uska dhacha v dekhte ho ... kis trah ka chips aur baki wagairah sab use kiya
hai aur kis trah se sab ko usne vayvasthit kiya hai"), and, offered "replace the glass looks" or "add the new one beside
them", chose: "Thik hai ye naya badlaw tum tisre theme me kar do". So the new arrangement is a third look beside the
Milky Way (Galaxy) and Space Glass, which stay exactly as they are. Every choice below that the user did not make is
marked as the builder's call.

The name: the draft called the look सादा (plain). On 22 Dec the user approved the design and asked for another
name ("Thik hai suru karo lekin naam sada ke jagah kuchh or rakho"). Builder's call: **Horizon**, the line where day
meets night, which is what this look adds; it sits with the other two space names (Galaxy, Space Glass) and, like
them, reads the same in every language.

## Why

The apps the user calls premium feel calm because of their structure more than their colour: one job per screen and
a fixed bar to move between screens; a list of thin rows that say four things; chips used only to pick one of a few
options or to show a filter that is on; one filled button for the main action; three or four text sizes; drawn icons,
not emoji; colour kept for gains and losses. Counted in today's files, Share Scan does the opposite in places:

- a Galaxy stock card holds 15 texts in 6 sizes (item_stock.xml); a premium row holds 4 in 2;
- the home screen uses 8 text sizes, 5 large tiles (five different jobs) and a row of 6 chips above the list, most of
  which act as buttons or drop-downs (activity_main.xml);
- the share page uses 9 text sizes and opens on the company's products, with the chart below them
  (sheet_stock_detail.xml); Groww puts the chart right under the price;
- emoji stand in for icons across the home screen and the tiles.

## Goals

1. **A third look, Horizon**, in 🎨 रूप-रंग → पृष्ठभूमि beside Milky Way and Space Glass: plain surfaces, no sky,
   no glass, no glow; white by day and dark slate by night.
2. **Day and night**: while Horizon is picked, the रूप-रंग theme row offers फ़ोन के हिसाब से (default) / हमेशा दिन /
   हमेशा रात in place of the 11 colour themes, and the glass settings are hidden. Builder's call: the user approved
   the sketch that said "दिन में सफ़ेद, रात में गहरी स्लेटी" and asked for nothing else.
3. **Every screen readable in both**: home, the share page, Menu and all its sheets, Filters, sectors, Watchlist,
   🎯 संभावना, बाज़ार, Order Block and its chart sheet, paper trading, trade log, track record, big money, order flow,
   Angel One, settings, About, guide, account, the scan panel and the update/login screens. No screen in Horizon may show
   glass, a sky, a neon glow on white, or text below 4.5:1 contrast.
4. **Home arranged like a premium list** (Horizon only):

   ```
    Share Scan                         🔍  📝
    NIFTY 50  24,180  +0.6%
    (Breakout) (Support)                       ← choice chips: one of two
    1,840 जाँचे · 24 चुने · 9:40     [▶ SCAN] 🗑
    ⇅ Score ↓     ☰ Filters · 2     ★
    (Banks ×) (3% तक ×)                        ← only filters that are on
    ────────────────────────────────
    TATAPOWER                     412.30
    NSE · Breakout 8.2            +2.40%
    ────────────────────────────────
    स्कैन   बाज़ार   Order Block   संभावना   Menu
   ```

   - **Top bar**: name, search and paper trading as drawn icons. Menu moves to the bottom bar.
   - **Nifty 50 line**: the last two closes of the Nifty series every scan already fetches (`ScanOutput.benchmark`), with
     the change; hidden until a scan has one. Not live; the scan line shows its time.
   - **Mode chips**: Breakout and Support only, because those two switch the list. Order Block opens its own screen,
     so it moves to the bottom bar (a chip that opens a screen breaks the chip rule).
   - **Scan line**: one line with the counts and time, a filled SCAN button and the round 🗑 beside it; while scanning,
     a thin progress line under it. Tapping the line opens the scan panel Space Glass already has (`openScanPanel`),
     dressed plain, with the board's details.
   - **Tools line**: the sort as a text button with ic_sort, Filters as a text button with ic_tune and the count of
     filters on, and ★ as a toggle (the watchlist is a filter of this list). The sector and the Support reach move
     into the top of the Filters sheet while Horizon is picked; whatever is on shows as removable chips on the next line,
     which is hidden when nothing is on. The product filter from a share page shows there too.
   - **Rows** (new item_stock_clean.xml, used when the list layout is "Auto"): symbol (16sp bold) over
     "exchange · setup score" (12sp, secondary); price (16sp bold) over the day's change (12sp, green or red; `change1d`, a dash when it is unknown). A
     hairline between rows, no card. The other list layouts (accordion, bento, swipe) stay pickable as today.
   - **Bottom bar** (Material BottomNavigationView, labels always shown, drawn icons ic_radar, ic_market,
     ic_order_block, ic_target, ic_menu): स्कैन is home; बाज़ार and Order Block open their screens, which in Horizon carry
     the same bar with their own item lit (स्कैन goes back home; another item goes there); संभावना and Menu open
     their sheets over home. Builder's call: Order Block takes the slot the earlier sketch gave Watchlist, because the
     watchlist is a filter of the list (★) and its sheet still opens from ★ as today. In landscape the bar slides
     away while the list scrolls down and comes back on the way up, so the short screen keeps its rows.
   - The version line and the hero art are not on the Horizon home; About shows the version.
5. **The share page arranged like a premium stock page** (Horizon only):

   ```
    TATAPOWER · NSE                        ☆
    Tata Power Co.
    412.30    +9.70 (+2.40%)
    Overview   News   Order Flow
    ────────
    [ chart ]
    (1M) (3M) (6M) (1Y)
    10 दिन का low  398 ───────●─── 418  20 दिन का high
    Score 8.2 · Breakout                    ›
    Open 406          Prev 402.60
    Volume 1.2 cr     P/E 28
    कंपनी के products                      ›
    ────────────────────────────────
    [      चार्ट खोलें      ] [Groww] [Angel One]
   ```

   - The header: symbol and exchange, name, a big price (24sp) and the change; ☆ moves here from the row.
   - The tabs read as text with a line under the one that is open.
   - Overview opens on the chart and its range chips (they exist: `detailChartRange`), then one range bar from the
     10-day low to the 20-day high with the price as a dot (`PriceStructure.low10`, `high20`; the scan holds no
     year of prices, so no 52-week bar), then the score, then the stats as two columns, then CR360, then the
     company's products.
   - The bottom row: चार्ट filled, Groww and Angel One outlined.
6. **Type and spacing in the new parts**: four text sizes only (24, 16, 14, 12 sp) and gaps of 8, 16 or 24 dp.
7. **Guide and changelog**: a new guide part "Horizon" next to the रूप-रंग part: how to pick it, day and night, the
   bottom bar and what each slot opens, the tools line and where the sector and reach went, the row, the share page's
   order, with screenshots (home by day, home by night, the share page by day); शब्दकोश gains नीचे की पट्टी and
   दिन/रात रूप; आम सवाल gains where Watchlist, the sector and Order Block are in Horizon, and how to go back to the
   Milky Way. One changelog line per change a user sees.

## Non-goals

- Galaxy and Space Glass: no change at all, pixel for pixel where the code allows; their own screenshots are checked.
- Re-arranging the inside of the sheets (Menu entries, Filters sliders, settings): in Horizon they get the plain day
  and night colours and lose the glass, but keep their own layout. A later round can arrange them.
- Live index prices, Sensex or Bank Nifty (no data for them today), and a 52-week bar.
- Changing the default look: phones keep the look they have; a new install starts where it starts today. Builder's
  call: the user asked for a third option, not a new default.
- New network hosts, new libraries (BottomNavigationView ships in Material 1.12), copying any app's colours, logos or
  fonts. The accent stays Share Scan's own violet (#5B3FD0 by day, the Galaxy #A78BFA by night), not Groww's green or
  Kite's blue.

## Anti-goals

The user's standing complaint is half-done work ("Aise chhod chhod kar kaam hone pe bilkul noob type ka app lagta
hai"). The look fails, however well the home screen turns out, if any screen in Horizon shows a dark glass card on
white, neon text on white, an unreadable chart, a sheet that stays dark by day, or an emoji where the new parts use
drawn icons.

## Constraints

- Android, Kotlin, ViewBinding, Material 1.12, minSdk 26; strings in values/ (Hinglish default), values-hi, values-en.
- Builds on PR #133 (the 🎨 रूप-रंग cards that list `BackgroundChoice.entries`) and PR #134 (home space, Space Glass
  🗑, sort before sector), both on main since 22 Dec (1.2.172 and 1.2.173).
- CLAUDE.md: a changelog entry and a guide part with screenshots (360px JPEG), शब्दकोश and आम सवाल, contents and
  Menu lists in step; `GuideAssetTest` passes.
- Emulator screenshots shown to the user before merge; merge only on "merge karo", squash.

## Approaches

1. **Replace the glass looks with the new one.** One look to arrange and check; the stars go. Not chosen: the user
   asked for a third look.
2. **Add Horizon as a third look (chosen by the user).** Every later feature is checked in three looks.

How it is built (builder's call): the same screens rearranged at run time for Horizon, the way `setUpCompact` already
rearranges home for Space Glass, with the new pieces (bottom bar, Nifty line, tools line, filter-chip line, the new
row) added to the layouts and hidden in the other looks. A separate home screen for Horizon was considered and dropped:
MainActivity wires some 1,800 lines to one binding, and a second copy would drift.

How day and night work (builder's call): `ShareScanApp` forces night today. With Horizon picked it sets night mode from
the day/night choice (follow the phone, always day, always night); the other looks keep forcing night, so they read
exactly the resources they read today. Horizon gets its own theme on Material3 DayNight, with its night colours in
values/ and every day colour in values-notnight/; the raw colours layouts use directly (bull, bear, warn, neutral and
their containers, the terminal screens' colours) get darker day versions there too, which only a Horizon phone by day
ever reads. Glass overlays, sky views and
hero art are switched off in Horizon; custom views that draw with fixed light-on-dark colours (the footprint, charts,
the sky views' callers) read theme colours instead. Picking Horizon or a day/night choice recreates the screens, as
picking a background does today. Known side effect: notifications are coloured from the application's own
resources, so by day their accent can take the day green or red; harmless.

## Proof

- JVM tests (the repo's style, reading layouts and sources):
  - `BackgroundChoice` has a third entry and only Space Glass is compact;
  - the new row has exactly four texts and uses only 16 and 12 sp;
  - the new layouts use only 24/16/14/12 sp;
  - the bottom bar has five items, each with a drawable icon and no emoji in its label;
  - every text colour of the day and night palettes meets 4.5:1 on its surface, and bull/bear meet 3:1;
  - Galaxy and Space Glass still force night.
- CI build and the existing suites.
- Emulator shots: every screen listed in goal 3 in Horizon by day and by night; home and the share page in landscape;
  English and Hindi; Galaxy and Space Glass home and share page to show they did not change. The user sees them
  before merge.

## Left to the builder

The exact light and night palette within the contrast rule; the scan panel's plain dressing; how the Filters sheet's
new top rows look; the status and navigation bar colours by day.
