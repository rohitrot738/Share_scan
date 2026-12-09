# बाज़ार: a lit sector names its shares, every name opens its chart

## Why

The owner tapped BANK on the बाज़ार screen (9 Dec, 11:52) and asked why not every bank F&O share showed, and why
tapping lines did not open them all. A probe of Yahoo's 5-minute spark the same morning gave all 218 F&O shares a
line, the 11 BANK shares included, so no data was missing. What the screen does:

- A lit sector's lines are only brighter. None carries a name, so the 11 BANK lines cannot be told from the rest.
- The 5 most-bought and 5 most-sold shares' lines stay bright, with particles, whatever sector is lit. They are the
  most eye-catching lines and usually belong to other sectors.
- The 6 BANK shares down that day (−0.04% to −0.80%) sat just under 0%, under the blue 0% and Nifty lines.
- With a sector lit only its own lines and bars answer a tap, so a tap on those bright lines opens nothing.
- SBIN, PNB, BANKBARODA and the other state banks are their own sector, PSU BANK (NSE's own split).

## Goals

- With a sector lit, every member share's name and today's move ("INDUSINDBK +4.05%") shows beside its line's end,
  one tag per share, none overlapping.
- A tap on a tag opens that share's chart sheet, as a tap on its line does today.
- With a sector lit, the other sectors' particle lines fade and stop their particles, so only the lit sector shines.
- A tap on a line or bar picks the lit sector's share when one is within reach; otherwise any share's line or bar
  within reach (today: nothing).

## Non-goals

- PSU BANK stays its own sector (ruling: today it moved +2.57% against BANK's +0.78%, a difference worth seeing).
- No change with no sector lit, nor to the data, the requests or the minute's round.

## Approaches

1. **Tags in a column right of the lines (chosen).** With a sector lit the plot gives up a column, as wide as the
   longest tag, between the now line and the bars; each tag sits there at its line's end height, pushed apart so none
   overlap, with a thin leader to the line's end. Lines stay whole, every tag is a large tap target.
2. Tags over the lines' right end. No re-layout, but they would hide the last hour of the very lines being read.
3. Member chips under the sector's card in the list. Easy taps, but the names sit away from their lines.

## Design

- `MarketLabels.place(items, top, bottom, height)` (pure): tags in line order, `height` apart, inside the plot, each
  as near its line's end as the others allow; when more members than fit, the highest and lowest movers by today's
  change (half each), the rest still reachable by their lines.
- `MarketPick.nearest(preferred, others, x, y, reach)`: the preferred traces first, then the others.
- `MarketLinesView`: the tag column (ruling: at most 24% of the width) only while a sector is lit; tags drawn in the
  share's colour on a dark pill, revealed with the lines; tag taps checked first.
- Guide part 18 and the changelog say what changed.
