# बाज़ार: a tap on a share's line or bar opens its chart

Approved in conversation on 8 Dec 2026 ("Haan thik hai, banao").

## Intent
On बाज़ार, a lit sector shows its shares' lines; the user wants a tap on one of those lines to open that share.

## Design
- **Lines:** a tap in the lines area picks the line passing nearest the finger, within about 14dp. With a sector lit,
  only that sector's lines count; with none lit, every line counts. No line near: nothing happens.
- **Bars:** a tap on the bars right of the now-line picks that row's share (precise, for fingers).
- **Feedback:** the picked line (or bar) flashes white with a "SBIN +1.24%" tag for a moment, then the sheet opens.
- **What opens:** the Order Block chart sheet ([OrderBlockChartSheet]): today's 5-minute chart, order block,
  support/resistance, live price every 15 s, entry/stop/target. A share on the Order Block boards shows its rank chip
  ("Bullish #4"); one off the boards shows today's direction instead ("↗ आज ऊपर" / "↘ आज नीचे").
- Guide (भाग 18) and changelog updated in the same change.

## Approaches
- Order Block chart sheet (picked): already in the terminal look of these screens, works in landscape.
- The main screen's full detail sheet: built for the portrait main screen and its scan state; cramped in landscape.

## Non-goals
- No new requests: the sheet reads what it already reads; the pick uses what बाज़ार already holds.
