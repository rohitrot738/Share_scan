# Angel One live prices for whoever has added keys

## Why

The owner (9 Dec): "jo angel one api se login ho usko data usi se live mile aur jo login nhi kare use yahoo se mile".
A phone with Angel One keys should take its live prices from Angel One; a phone without keys keeps Yahoo. Approved
in the conversation ("Haa banao") as two parts: this one covers the shared connection, बाज़ार, the Order Block boards,
the chart sheet and the detail sheet's price; the main list and watchlist come after the owner has seen this one work
on the phone (no keys can be used off the phone, so the Angel One path is only tried there).

## Goals

- One Angel One connection for the whole app (SmartAPI WebSocket 2.0: at most 3 connections per client and about 1000
  subscriptions per connection, SmartAPI forum). Every screen asks it for the shares it shows; nothing opens a second.
- With keys, in market hours:
  - बाज़ार and the Order Block boards take every F&O share's price, today's move and day volume from Angel One
    (QUOTE mode, 218 shares) and refresh every 5 seconds instead of every minute; the time beside LIVE says
    "Angel One".
  - The detail sheet's and the chart sheet's price follow the opened share's ticks (its SNAP_QUOTE, already used for
    Bid/Ask).
- A share Angel One has not sent a price for in the current connection takes Yahoo's, as today, at most once a minute.
- Without keys nothing changes.

## Non-goals

- History stays Yahoo: बाज़ार's lines from 9:15, candles, the scan, आज के Intraday, background alerts and Paper Trading
  checks (no connection runs in the background).
- The main list and watchlist (part two).

## Approaches

1. **One shared connection; screens subscribe what they show (chosen).**
2. A connection per screen: Angel One allows three per client, and they would close each other (today's feed already
   stops an older run when a newer starts).
3. Angel One for history too (candle API): about three requests a second, so 218 shares' day would take over a minute
   at every open.

## Design

- `AngelTick` gains the QUOTE fields `previousClose`, `dayHigh`, `dayLow` (offsets 115, 99, 107; SNAP_QUOTE carries
  them too). `AngelPacket.subscribe(instruments, mode, id)` / `unsubscribe(...)` group tokens by exchange.
- `AngelSubscriptions` (pure): each watcher's instruments and mode; the merged mode per instrument (the highest asked);
  the unsubscribe/subscribe changes between two merges (a mode change is an unsubscribe of the old and a subscribe of the
  new: Angel One counts each mode separately).
- `AngelFeed` becomes the shared connection: `watch(context, instruments, mode, listener?)` returns a handle to close.
  It connects while any watch is open and the market is open, closes at 15:30 and 10 seconds after the last watch closes,
  sends the changes as watches open and close, subscribes everything again after a reconnect, and keeps each share's
  latest tick of the current connection. Listeners hear the state and their own shares' ticks on the main thread. An
  error frame from Angel One no longer ends the feed (it answers one request, the others go on); a refused login still
  does ("AUTH").
- `AngelLive.quoteOf(tick, now)` (pure): a tick as the app's `LiveQuote` (price, previous close, now, day high/low,
  volume); null without a previous close.
- `OrderBlockFeed.refresh` takes Angel One's quotes first and asks Yahoo only for the shares without one, at most once a
  minute; it reports whether Angel One gave any. The two screens watch all F&O shares while started and wait 5 seconds
  between rounds while Angel One is giving prices, 60 otherwise.
- Data: a QUOTE frame is 123 bytes; if every one of the 218 shares changed every second that is about 100 MB an hour.
  The guide says so, and that the 218 are asked for only while बाज़ार or the boards are on the screen.
