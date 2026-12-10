# The news the learning reads (part 2) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Filings (from 10 Dec 2026 on), five years of delivery and the bulk/block deals become numbers in every row
of 🎯 संभावना's learning, learned from, searched as signs where they cover enough, listed among what risers had in
common, and labelled in the app.

**Architecture:** `learner/events.py` (pure) turns the two stores into event columns for the rows; `learner/events_fetch.py`
keeps the stores (NSE's RSS feed each hour, NSE's delivery files and the big-money store's deals each evening).
`learner/signs.py` searches a code only where it covers the sessions; `learner/sambhavna.py` merges the columns and
lets the evening's search use an event code only when two of the check's windows could. The app labels the codes.

**Tech Stack:** Python 3.12 (pandas, numpy), Kotlin (Android app), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-10-jump-signs-design.md` (Part 2, as decided)

## Global Constraints

- Sources only from `nsearchives.nseindia.com` (and the cr360-data release); no NSE/BSE API, no work-around of a 403.
- Evening cut-off for filings: 18:30 IST. Delivery and deals: the sessions before the row's (lag one session).
- Codes, exactly: `fil_any1 fil_results1 fil_any5 fil_order5 deliv deliv_20 deal_net5`.
- Coverage: a code is searched on rows only when 95%+ of their sessions have a value; an event code enters the
  evening's search only when searchable in 2+ of the check's windows.
- Delivery read-back: five years, 15 minutes a run, 0.3 s between files.
- Changelog entry and guide (part 19) in the same change; no model identifiers in commits or PRs.

## Review Focus

1. A filings or market store that is missing or empty: the learner runs as before, without event columns.
2. The feed has moved past the last kept filing (a missed hour): a new span starts, the gap's evenings are blank.
3. A company name in the feed that matches no NSE symbol: skipped and counted, never mis-assigned.
4. A filing published after 18:30 or on a holiday: counted for the next session's evening.
5. NSE's delivery file not out yet for today: tonight's rows use yesterday's anyway (lag), nothing blank.

---

### Task 1: `learner/events.py` — kinds, stores and the event columns

**Files:** Create `learner/events.py`, `learner/test_events.py`

**Interfaces — Produces:**
- `CUTOFF = (18, 30)`; `KINDS = ("results", "order", "board", "outcome", "rating", "action", "other")`
- `kind(subject: str) -> str`
- `parse_feed(xml: str) -> list[dict]` with `name, link, subject, time` (`"YYYY-MM-DD HH:MM"`)
- `match(name: str, link: str, names: dict[str, str], symbols: set[str]) -> str | None`
- `add_filings(store: dict, items: list[dict], names, symbols, now: str) -> dict` (counts: added, unmatched, gap)
- `add_delivery(store: dict, day: str, pct: dict[str, float]) -> None`; `add_deals(store, by_symbol) -> int`
- `columns(d: pd.DataFrame, filings: dict | None, market: dict | None) -> pd.DataFrame` (the seven codes, index of d)

- [ ] Tests first (`test_events.py`): kinds of real subjects ("Financial Result Updates" → results,
  "Bagging/Receiving of orders/contracts" → order, "Outcome of Board Meeting" → outcome, "Board Meeting Intimation"
  → board, "Credit Rating" → rating, "Record Date" → action, "Reply to Clarification- Financial results" → other);
  the feed parsed (time "10-Dec-2026 11:09:01" → "2026-12-10 11:09"); names matched through `company_key` and the
  link's "SYMBOL_" prefix, an unknown name None; spans extended when the feed overlaps, a new span after a gap,
  duplicates not added twice; a filing at 18:29 counted that evening, at 18:31 the next, on a Saturday the Monday;
  windows needing an uncovered evening blank; `deliv` the previous session's share as a fraction, `deliv_20`
  against the 20-session mean (blank with fewer than 15); `deal_net5` buys minus sells in crore over the five
  sessions before, 0 for a share without deals once covered, blank before `deals_from`; BSE-market rows blank;
  `columns` with both stores None returns an empty frame.
- [ ] Run `python -I learner/test_events.py` → fails (module missing); implement; run → passes.
- [ ] Commit.

### Task 2: `learner/events_fetch.py` — keeping the stores

**Files:** Create `learner/events_fetch.py`; tests in `learner/test_events.py`

**Interfaces — Produces:** CLI `python -I learner/events_fetch.py filings STORE` and
`python -I learner/events_fetch.py market STORE --big-money PATH --minutes 15`; `top_up_delivery(store, today, until,
get, pause) -> int` and `listing_names(get) -> (names, symbols)`, `get` injectable.

- [ ] Tests first: `top_up_delivery` with a fake `get` reads newest-missing first back to five years, marks a
  weekday with no file older than 3 days as no session, stops at `until`; the market store takes the big-money
  store's deals without duplicates.
- [ ] Implement with `cr360.build_app_cache` (`http_get`, `nse_listings`, `company_key`, URLs) and
  `bigmoney.nse_files` (`parse_delivery`, `SEC_URL`); run the tests → pass. Commit.

### Task 3: `learner/signs.py` — event codes, coverage, shares in the common lists

**Files:** Modify `learner/signs.py`, `learner/test_signs.py`

**Interfaces — Produces:** `EVENT_CODES: dict[str, str]` (code → source), `FLAGS` (the `fil_*` codes),
`COVER = 0.95`, `covers(rows, code) -> bool`; `search(...)` skips codes that do not cover; `common(...)` rows for
`FLAGS` are `[code, risers' share ≥1, rest's share, gap, "share"]`.

- [ ] Tests first: a code blank on half the sessions is never chosen; a flag code's common row is shares with the
  5th element; `fil_*` are whole-number codes. Implement; pass; commit.

### Task 4: `learner/sambhavna.py` — merging, the windows' coverage and the evening's codes

**Files:** Modify `learner/sambhavna.py`, `learner/test_sambhavna.py`

**Interfaces — Consumes:** Task 1 `columns`, Task 3 `EVENT_CODES`, `covers`.
**Produces:** `load(path, filings=None, market=None)`; `check()` windows of a signs rule carry `"events"` (event codes
searchable there); `searchable(check) -> list[str]` (event codes in 2+ windows); `live_signs(d, kept, session,
codes)`; the kept check stores `"events"` (event codes in the rows) and `check_due` reruns when they differ; CLI
`--filings PATH --market PATH`.

- [ ] Tests first: `check_due` true when the event codes differ; `searchable` counts windows; `load` merges the
  columns by (symbol, market, day) and leaves rows without stores as before. Implement; pass; commit.

### Task 5: The workflows

**Files:** Create `.github/workflows/filings.yml`; modify `.github/workflows/sambhavna.yml`

- [ ] `filings.yml`: hourly at :17, `workflow_dispatch`, a push of `learner/events*.py` or itself runs the tests and
  one read into a fresh store kept as an artifact; on main, download the store, read, upload `--clobber`.
- [ ] `sambhavna.yml`: download `sambhavna-filings.json.gz`, `sambhavna-market.json.gz`, `big-money-store.json.gz`;
  a "Delivery and deals" step; pass both stores to the learner; publish the market store; tests of `test_events.py`.
- [ ] Push; the branch's filings run shows a feed read and matched filings; commit.

### Task 6: The app, the guide and the changelog

**Files:** Modify `SambhavnaSigns.kt`, `SambhavnaBook.kt` (`Common.share`), `SambhavnaText.kt`, the three
`strings_sambhavna.xml`, `SambhavnaSignsTest.kt` (reads `EVENT_CODES` too), `SambhavnaBookTest.kt`,
`assets/guide/index.html`, `assets/changelog.json`

- [ ] Tests first: every event code has a label and a unit; `deliv` reads "62%", `deliv_20` "1.8 गुना",
  `deal_net5` "₹3.2 करोड़", `fil_*` whole counts; a common row with "share" parses as shares. Implement; JVM
  harness passes. Guide part 19 says what news the learning reads and what it cannot, glossary (delivery, bulk/block
  deal, filing) and a question; changelog entry. Commit, push, PR.
