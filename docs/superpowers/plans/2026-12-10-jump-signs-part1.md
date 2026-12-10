# "⚠ कल 5% उछाल" and the weekly sign search (part 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A sixth 🎯 संभावना target whose names are every share carrying the four jump signs (and the signs the
learning adds), ordered by the learning, with a weekly walk-forward sign search and what-is-common lists, shown on a
⚠ tab.

**Architecture:** `learner/signs.py` (new, pure pandas/numpy) holds the signs, the common lists and the search;
`learner/sambhavna.py` gains the `jump5` target and a "signs" rule, a walk-forward check that uses each window's own
signs, and the signs in its files. The app parses the new entry and draws its lines; pure formatting lives in
`SambhavnaBook.kt` so the JVM harness tests it.

**Tech Stack:** Python 3.12 (pandas, numpy, scikit-learn), Kotlin (Android app), GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-10-jump-signs-design.md`

## Global Constraints

- Base signs exactly: `spikes60 >= 3`, `since_spike <= 10`, `vol1_50 >= 1`, `range >= 0.05`.
- Target `jump5`: best `n_o2h1`, end `n_o2c1`, 0.05, 1 session.
- Search: test span 126 sessions, learn span ≥ 250, at most 3 signs, values at the 30/50/70th percentiles, accept on
  test hit +0.02 or more, lost +0.01 or less, names a session (median) ≥ 5.
- Thresholds for the common lists: 2%, 3%, 5% above the next open; 5 codes each in the file, 3 on screen.
- Held tab rules unchanged: names never reach the list, the detail or the notice.
- Every user-visible change: changelog entry and the guide (part 19), screenshot 360px JPEG.
- No model identifiers in commits or PRs; commits end with the session's attribution lines.

## Review Focus

1. An evening with no share carrying the signs: the tab says so, nothing crashes (learner and app).
2. A code absent from the rows (an old rows file, part 2's codes before part 2): skipped by the search and the app.
3. Too few sessions before a window for the search: no signs, the base pool names the window.
4. All values of a code equal (a zero spread): no division by zero in the common gap.
5. The previous week's kept signs with a code no longer offered: dropped without error.

---

### Task 1: `learner/signs.py`

**Files:** Create `learner/signs.py`, `learner/test_signs.py`.

**Interfaces — Produces:**
- `BASE: list[list]` — `[["spikes60", ">=", 3], ["since_spike", "<=", 10], ["vol1_50", ">=", 1.0], ["range", ">=", 0.05]]`
- `CODES: list[str]`, `THRESHOLDS = (0.02, 0.03, 0.05)`
- `holds(d: DataFrame, signs: list) -> Series[bool]` (NaN fails; a missing code fails every row)
- `common(d: DataFrame, best: Series, most=5) -> dict[str, list[[code, risers, rest, gap]]]` keyed "2", "3", "5"
- `search(rows: DataFrame, target: float) -> {"added": [[code, op, value]...], "tried": [code, op, value] | None}`
  (`rows`: pool rows with `day`, `best`, `end`, `locked` and the codes)
- `keep_since(added, previous, today: str) -> [[code, op, value, since]...]`

- [ ] Tests first: `holds` with NaN and a missing code; `common` finds a planted difference and survives a zero
  spread; `search` accepts a planted sign that lifts the test span and rejects pure noise; too few sessions → no
  signs; the 5-names floor stops a sign that would leave fewer; `keep_since` keeps a date for the same code and op.
- [ ] Run `venv/bin/python -I learner/test_signs.py` → fail (no module), then implement, then pass.
- [ ] Commit.

### Task 2: `jump5` in `learner/sambhavna.py`

**Files:** Modify `learner/sambhavna.py`, `learner/test_sambhavna.py`.

**Interfaces — Consumes:** Task 1. **Produces:** `Rule.signs: bool`; `name(d, rule, added=())`;
`TARGETS["jump5"]`; `check()` returning, for a signs rule, also `"pool"`, `"top10"` and each window's `"signs"`;
`live_signs(d, kept_signs, session) -> {"made", "added", "tried", "common"}`; the `jump5` entry with `"pool"`,
`"top10"` and `"signs"` (base, added, tried, common).

- [ ] Tests first: a signs rule names every share passing base and added signs, surest first; the jump5 entry
  carries signs, pool and top10 out of its check; `rules()` changes when the base signs do.
- [ ] Implement; the check collects each window's names (same result for the top rules); run all learner tests.
- [ ] Workflow: the tests step also runs `learner/test_signs.py`.
- [ ] Commit; push; the branch's evening run (dispatch with check) succeeds and its artifact holds a `jump5` entry.

### Task 3: The app

**Files:** Modify `SambhavnaBook.kt`, `SambhavnaText.kt`, `SambhavnaSheet.kt`, `res/values*/strings_sambhavna.xml`,
`SambhavnaBookTest.kt`.

**Interfaces — Consumes:** the file of Task 2. **Produces:** `Kind.JUMP5("jump5")` after `SPIKE1`;
`Target.pool`, `Target.top10: Figures?`; `Target.signs: Signs?` with `Sign(code, op, value, since)` and
`Common(code, risers, rest)`; `SambhavnaSigns.value(code, value): String?` (null for an unknown code).

- [ ] Tests first: parse a jump5 entry (pool, top10, base, added with since, tried, common per threshold); unknown
  sign codes dropped; tab order SPIKE1, JUMP5, …; `SambhavnaSigns.value` for a count, days, a share and a ratio.
- [ ] Implement: tab name, body, within; the sheet's lines for the tab; numbered cards on it.
- [ ] JVM harness green; CI android build green.
- [ ] Commit.

### Task 4: Guide, changelog, screenshots, PR

- [ ] Changelog: the previous top entry gets "1.2.165"; a new top entry with Hindi lines.
- [ ] Guide part 19: a section for the tab with a real example from the branch run, glossary, a question; screenshot
  `img/sambhavna-jump.jpg` from a temporary shots workflow (removed before merge).
- [ ] Draft PR; subscribe; screenshots to the user.
