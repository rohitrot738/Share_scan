# बाज़ार sector names Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** A lit sector on बाज़ार names each of its shares beside its line; names and lines open the share's chart.

**Architecture:** Two pure helpers (tag placement, pick with fallback) unit-tested on the JVM; MarketLinesView lays
out a tag column while a sector is lit and checks tags first on a tap.

**Tech Stack:** Kotlin, Android Canvas, JUnit 4.

**Spec:** docs/superpowers/specs/2026-12-09-bazaar-sector-names-design.md

## Global Constraints

- Nothing changes while no sector is lit.
- No new requests; Hindi user text; changelog entry and guide part 18 updated in the same change.

## Review Focus

- A sector bigger than the tags that fit (NBFC, 22 shares): highest and lowest movers tagged, the rest still tappable.
- Many lines ending at the same height: tags stacked, none overlapping, none outside the plot.
- A member without a line yet: no tag, its bar still tappable.
- Re-lighting another sector or clearing it while a pick flashes: no stale tag column.

---

### Task 1: MarketLabels.place

**Files:** Create `app/src/main/java/com/rohit/share_scan/MarketLabels.kt`, test `app/src/test/java/com/rohit/share_scan/MarketLabelsTest.kt`

- `class Item(symbol: String, change: Double, y: Float)`, `class Placed(symbol, change, lineY, y)`,
  `fun place(items: List<Item>, top: Float, bottom: Float, height: Float): List<Placed>` (sorted top to bottom).
- Tests: a lone tag sits at its line; tags keep their lines' order and are `height` apart; tags pushed off an edge
  stay inside; too many keep the highest ceil(fit/2) and lowest floor(fit/2) movers; no room gives none.

### Task 2: MarketPick.nearest with a fallback

**Files:** Modify `MarketPick.kt`, `MarketPickTest.kt`

- `fun nearest(preferred: List<Trace>, others: List<Trace>, x: Float, y: Float, reach: Float): String?`
- Tests: a preferred trace within reach wins over a nearer other; with none in reach the nearest other is picked.

### Task 3: MarketLinesView

**Files:** Modify `MarketLinesView.kt`

- Tag column while lit; tags placed with Task 1; leader lines; non-member flow lines faded without particles;
  tag taps first, then lines and bars via Task 2.

### Task 4: Guide, changelog, emulator check

**Files:** `assets/guide/index.html` part 18 (+ FAQ "BANK में SBI क्यों नहीं"), `assets/changelog.json`.
Emulator: BANK lit with its tags, a tag tapped opens its chart.
