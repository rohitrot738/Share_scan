# बाज़ार Line Tap Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** A tap on a share's line or bar on बाज़ार opens that share's Order Block chart.
**Architecture:** Pure hit-testing (`MarketPick`) and board lookup (`OrderBlockBoard.pick`) unit-tested on the JVM;
`MarketLinesView` keeps each line's screen points and reports a pick; the feed hands the stock and entry; the sheet takes
an optional rank.
**Tech Stack:** Kotlin, Android views, JUnit4 (JVM harness).
**Spec:** docs/superpowers/specs/2026-12-08-bazaar-line-tap-design.md

## Global Constraints
- Every app change: changelog entry (Hindi, IST date) and the guide updated (CLAUDE.md); GuideAssetTest passes.
- No new network requests.

## Review Focus
- A tap with a sector lit must never open a share outside that sector.
- A tap between two close lines picks the nearer; a tap in empty space opens nothing.
- A drag or scroll on the screen must not open a sheet (only a tap).
- Off-board shares (not in the boards' top 20) still open, with the direction chip.
- Animations off: the flash still shows its end state and the sheet still opens.

### Task 1: Pure pick logic
**Files:** Create `MarketPick.kt`, `MarketPickTest.kt`; modify `OrderBlockBoard.kt`, `OrderBlockBoardTest.kt`.
**Produces:** `MarketPick.Trace(symbol, xs, ys)`, `MarketPick.nearest(traces, x, y, reach): String?`,
`MarketPick.row(count, top, bottom, y): Int?`; `OrderBlockBoard.Pick(entry, rank: Int?)`,
`OrderBlockBoard.pick(board: Board?, symbol, price, change): Pick`.
- [ ] Tests: nearestPicksTheClosestLine, aTapFarFromEveryLineGetsNothing, distanceIsToTheSegmentNotItsEnds,
  aOnePointLineIsItsPoint, rowFromY; pickOnTheBoardKeepsItsRankAndSide, pickOffTheBoardSidesByTodaysMove. Run: RED.
- [ ] Implement; run: GREEN; full suite green; commit.

### Task 2: The tap on the screen
**Files:** `MarketLinesView.kt` (traces per share, onPick, tap with touch slop, flash + tag), `OrderBlockFeed.kt`
(`chartOf(symbol)`, last board kept), `OrderBlockChartSheet.kt` (rank: Int?), `MarketActivity.kt` (wire), strings.
- [ ] Build in CI (compile, lint); commit.

### Task 3: Guide, changelog, emulator, review
- [ ] Guide भाग 18 (lines and bars sections, a tip, a question), changelog entry; GuideAssetTest; emulator check of a
  lit-sector tap and a bar tap with screenshots; self-review; remove temporary files before merge.
