# Angel One live prices Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** With Angel One keys, बाज़ार, the Order Block boards, the chart sheet and the detail price come from one shared
Angel One connection; without keys, Yahoo as today.

**Architecture:** Pure packet, subscription and quote helpers (JVM tests); `AngelFeed` turned into the shared
connection with watch handles; screens watch what they show.

**Tech Stack:** Kotlin, OkHttp WebSocket, coroutines, JUnit 4.

**Spec:** docs/superpowers/specs/2026-12-09-angel-live-prices-design.md

## Global Constraints

- No Angel One credential in the repo, CI or logs; market data only.
- Without keys every screen behaves exactly as before (same requests, same timings).
- Hindi user text; changelog entry and guide updated in the same change.

## Review Focus

- A share with no tick yet in this connection: its Yahoo price is used, never a stale Angel one from an earlier run.
- Screens opening and closing quickly (boards → chart sheet → back): one connection, subscriptions follow, no
  reconnect storm.
- 15:30 and the phone locked: the connection closes; it reopens only in market hours with a screen up.
- An error frame for one subscription: other shares keep ticking; the strip does not show a failure.
- The 5-second loop with no Angel One quotes (keys refused): falls back to 60 seconds.

---

### Task 1: Quote fields and subscribe packets
`AngelPacket.kt`, `AngelPacketTest.kt`. Tests: QUOTE frame gives previousClose/dayHigh/dayLow; LTP frame gives null;
subscribe of NSE and BSE shares groups tokens by exchangeType with the mode; unsubscribe has action 0.

### Task 2: AngelSubscriptions
`AngelSubscriptions.kt`, `AngelSubscriptionsTest.kt`. Tests: merge takes the highest mode; closing a watch releases
its shares; diff of a mode change unsubscribes the old mode and subscribes the new; no change gives nothing.

### Task 3: Shared connection
`AngelFeed.kt` (watch handles), `AngelWatch.kt` (on watch), `StockDetailSheet.kt` and `OrderBlockChartSheet.kt` (price
from ticks; Yahoo's not over a newer Angel One price).

### Task 4: बाज़ार and boards
`AngelLive.kt` + `AngelLiveTest.kt` (quoteOf: price, change from previous close, volume; null without previous close);
`OrderBlockFeed.kt` (Angel first, Yahoo for the rest once a minute), `MarketActivity.kt`, `OrderBlockActivity.kt`
(watch all F&O while started, 5 s / 60 s, "Angel One" by the time).

### Task 5: Guide, changelog, checks
Guide part 19 (new section), parts 16-18 mentions, glossary, FAQ; changelog; CI; emulator without keys; draft PR.
