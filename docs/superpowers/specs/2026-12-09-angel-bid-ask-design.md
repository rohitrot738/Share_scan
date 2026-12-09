# Live Bid/Ask for the opened share (Angel One) — short design

Approved in conversation ("Haan banao"), 2026-12-09.

## Intent

When someone with their own Angel One keys opens a share during market hours, they see who is waiting to buy and to
sell it right now: the best bid and ask with their quantities, the day's total buy and sell quantity, and on a tap the
five best prices each side. Only the opened share is fetched: no load for the whole list.

## Goals

- A strip right under the name and price of the share's detail sheet, on every tab:
  `Bid ₹812.30 × 1,250 │ Ask ₹812.40 × 980 ● LIVE` and
  `कुल ख़रीद 1,85,000 ██████░░░░ कुल बिक्री 1,40,000`.
  A tap opens the 5-level depth (price, quantity, orders, each side); another tap closes it.
- The same strip, and the same depth on tap, above the chart in the Order Block / बाज़ार chart sheet.
- NSE (main board and SME) and BSE shares, F&O shares included (their cash-market book).
- One connection: the Order Flow tab's live footprint reads the same feed.
- The feed closes when the sheet closes, the phone locks (activity stops) or at 15:30.

## Non-goals

- No bid/ask for shares not open, no list-wide streaming, no F&O contract (futures/options) books.
- No order placing. Keys never leave the phone.

## Anti-goals

- Keys or logins in the repository or CI. A second WebSocket per sheet. A strip that pushes the sheet's content around
  every second.

## Constraints

- SmartAPI WebSocket 2.0, SNAP_QUOTE (379 bytes, little-endian): total buy qty (double) at 75, total sell qty
  (double) at 83, ten 20-byte levels from 147 (flag short @0, qty long @+2, price long @+10 in paise, orders short @+18).
  Bids and asks are told apart by price (the existing rule), the flag deciding only a one-sided book.
- Exchange types: NSE_CM = 1, BSE_CM = 3. Three connections per client code; the app keeps one.
- Without keys nothing changes except one small line in the detail: "Menu → Angel One में keys जोड़ें तो live Bid/Ask".

## Approaches

1. **Feed for the opened share only, started with the sheet (picked).** One connection while a sheet is open; the
   Order Flow footprint reuses it. Cheap, matches "jo share kholu, usi ka".
2. Stream every listed share and cache books. Rejected by the user ("sabka load nhi"); also hits the 1000-token limit.
3. Poll a REST quote every few seconds. Rejected: needs a separate API session per poll and is not live.

## Decided

- Strip and depth as above; the strip's status line covers: no keys (hint), share not in Angel One's list,
  market closed, connecting, failed (the existing Angel One messages).
- BSE tokens: the weekly token list (`build_angel_tokens.py` → `angel-tokens.json`) gains a `"bse"` map of BSE equity
  symbol → token. The app finds a BSE share by its scrip code when the list holds that code as a token, else by symbol.

## Left to the builder (my calls)

- The footprint now counts from the sheet's opening rather than from the Order Flow tab's opening (same connection);
  it is drawn only while that tab shows.
- The strip is one custom view (`BidAskView`) drawn on a canvas, in the app's colours in the detail sheet and the
  terminal colours in the chart sheet; numbers use Indian grouping.
- BSE equity rows in the scrip master: `exch_seg` "BSE", a six-digit token starting with 5. If fewer than 1,000 are
  found, the previous file's BSE map is kept.
