# बाज़ार: the whole F&O market at a glance — design

Approved by the user on 6 Dec 2026 (IST) in conversation: "Haa yahi wala" (always landscape, laid out like the
reference screenshot), the buyers/sellers flow ("kidhar buyer jaa raha hai aur kidhar seller") as played back, and
"pahle itna pura complete karo uske baad dekhta hu" (build it all, they review the finished work).

## Intent

The user showed a reference dashboard (a "market x-ray" from a trading site's landing page) and wants the Order Block
feature to have the same moving whole-market view: every F&O share's day at once, which sectors lead and lag, how many
shares are up and down, and where buyers and sellers are going right now. What they liked is the look *and* that it
moves. It must look like the reference — same arrangement, dark terminal look, green/red, blue level lines — under the
app's own name ("बाज़ार") with no name, logo or text of the reference site.

## Goals

- A landscape screen, **बाज़ार**, laid out like the reference:
  1. **Swarm strip** (top): an axis from −R% to +R% (R from the day's spread, see below); every F&O share a dot at
     today's % change; gainers stacked in green above the axis, losers in red below; a bright 0% line with a glow
     point; rings around the 3 highest and 3 lowest; ◆ marks on the axis at the leading and lagging sectors' %, each
     joined by a dotted line to its label: "LAGGING SECTOR PHARMA −0.68% ↘" (left), "↗ LEADING SECTOR REALTY +1.12%"
     (right).
  2. **Counts** (top right): ▲ BULLISH n (shares up today), ▼ BEARISH m (shares down).
  3. **Breadth bar** (far left): a thin vertical bar, the share of up shares filled in green from the bottom.
  4. **Sector cards** (left column, scrolls): sectors ranked by today's average %; each card the name, the % and a
     segmented bar, one segment per member share, green (up) first then red (down).
  5. **Lines** (middle): every share's % line from 9:15 to now, green when up today and red when down, over a faint
     dot-matrix glow that is brighter where many lines pass; whole-% labels on the left; two blue horizontal lines,
     0% and Nifty 50's % today.
  6. **Now line and bars** (right): a white vertical line at now; to its right one thin bar per share, sorted by % from
     the top, its length its |%|, green or red; corner brackets with drifting sparkles around the top 10 rows and the
     bottom 10 rows.
  7. **Buyers and sellers**: in the header, "खरीदार ➜ BANK · AUTO · POWER   बेचने वाले ➜ PHARMA · IT" (the three
     sectors with the most net buying and selling over the last 15 minutes); green particles stream into the cards of
     sectors with net buying and red particles stream out of those with net selling, denser and faster the larger the
     flow; green particles run along the lines of the 5 shares with the most net buying and red along the 5 with the
     most net selling.
- **Three ways in**: a fourth chip "बाज़ार" on the main screen; a switch "बाज़ार | Bullish/Bearish" at the top of the
  Order Block screen (and the same switch on बाज़ार, back to the boards); a compact strip on the Order Block screen
  above the boards (swarm, counts, leading/lagging) that opens बाज़ार on a tap.
- **Sector names like the reference**: BANK, PSU BANK, NBFC, PHARMA, CEMENT, DEFENCE, AUTO, IT, METAL, REALTY, FMCG,
  POWER, CAP GOODS, … from NSE's sectoral index lists for the F&O shares, falling back to a short name of the share's
  NSE industry.

## Moves (all on real data; decoration never moves a price)

- On opening: the lines draw in from the left (1.4 s); the dots fade in.
- Each minute's round: dots glide to their new % (0.9 s) leaving a fading trail; the lines' x scale (9:15 → now)
  eases to the new now (0.7 s) as each line gains its new point; counts, cards and bars update.
- Loops while the screen is visible and the market is open: rings pulse; the 0% glow breathes; a shimmer band sweeps
  the dot matrix; sparkles drift in the brackets; flow particles stream.
- With the market closed: the last session drawn still (draw-in once), header "बाज़ार बंद"; no loops, no flow.
- With the system's animations off: everything in its end state.

## Buyers and sellers (the flow)

Yahoo's spark answer, which the boards already read every minute, carries each share's day volume
(`regularMarketVolume`, seen in the probe). Between two rounds a share's volume grows by Δv; that minute's turnover
Δv × price counts to buyers when the price rose since the last round and to sellers when it fell (an unchanged price
keeps the share's last direction: the tick rule). A share's net flow is the sum over the last 15 minutes; a sector's is
the sum of its shares'. It is an estimate from minute prices and volumes, not real buy/sell orders, and the guide says
so. It starts only once a screen has seen two rounds ("खरीदार/बेचने वाले: गिन रहा हूँ…" until then), resets for a
share whose volume falls (a new day), and is only counted while the screen is open.

## Data

- **The lines**: Yahoo's spark at 5-minute steps (`/v7/finance/spark?symbols=…&range=1d&interval=5m`), 10 shares a
  request (22 requests for 218 shares), read when बाज़ार opens and again when its newest point is over 10 minutes old.
  Each minute's round then adds the new price to each line. The read gives each share's previous close as well.
- **Each minute**: the boards' existing round (spark, 1-day), now asked for every F&O share, not only those with an
  opening read, plus one spark request for Nifty 50 (`^NSEI`).
- Shared: both screens use one app-wide feed, so opening बाज़ार after the boards (or the other way) reads nothing twice.
- Measured on the emulator and stated in the guide.

## Range rules

- Swarm axis R: the 95th percentile of |% today| rounded up to a whole percent, between 2 and 10; a share beyond it sits
  at the end of the axis.
- Lines' y range: from the 2nd to the 98th percentile of every line point and the Nifty and 0% levels, padded by 10%;
  points outside are clipped.
- Swarm stacking: the axis is cut into bins one dot wide; within a bin gainers stack up and losers down, nearest the
  axis first, up to the band's height (beyond that dots overlap at the top).

## Constraints

- Real prices only; F&O shares of the kept scan (as the boards); no NSE bot-check or headless-browser circumvention.
- Requests through `IntradayRepository`'s paced, 429-aware gate; nothing while the screen is stopped.
- The app's terminal colours (`terminal_*`), fonts (JetBrains Mono, Space Grotesk, Mukta); Hindi, Hinglish and
  English strings.
- Landscape only for बाज़ार (`sensorLandscape`); the Order Block screen stays as it is.
- CLAUDE.md: changelog line(s), a guide part with a 360px screenshot, glossary and FAQ entries.

## Approaches

1. **5-minute spark at open + the minute round** (chosen): 22 small requests give every line at once; the existing
   minute round extends them and carries the volume for the flow at no extra cost.
2. Each share's 1-minute chart: 218 requests and about 20 MB at open — too heavy.
3. Lines only from prices seen since the screen opened: no request, but empty lines at open — not the look.

## Decided by me (the user can correct)

- Bullish/Bearish counts are shares up/down today; the breadth bar is their ratio.
- The blue lines are 0% and Nifty 50's % (the reference does not say what its blue lines are).
- Brackets mark the 10 highest and 10 lowest shares by %.
- Tapping a sector card lights that sector's dots and lines and dims the rest; tapping it again clears.
- Flow window 15 minutes; 3 sectors each side; 5 shares each side.

## Left to the builder

View structure, exact sizes, particle counts and timings within the above, class names.
