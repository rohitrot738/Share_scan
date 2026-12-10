# 🎯 संभावना Implementation Plan

**Goal:** Each market evening, name the shares most likely to reach each target that passed its check, and show
them in the app behind a chip next to बाज़ार.

**Architecture:** A GitHub Actions job builds a row per share per close with the app's own scoring code
(`learner/SambhavnaRows.kt`), learns two gradient-boosted models per target in Python (`learner/sambhavna.py`:
reach the target; locked at the upper limit), checks each target's rule on four unseen three-month windows, keeps a
live track record, and publishes `sambhavna.json` to the `cr360-data` pre-release. The app downloads that file
(`SambhavnaRepository`), parses it (`SambhavnaBook`) and shows it (`SambhavnaSheet`, list and detail lines, an
evening notice from `LiveScanWorker`).

**Tech Stack:** Kotlin (app and rows builder, compiled with kotlinc in CI), Python 3.12 with pandas and
scikit-learn, GitHub Actions.

**Spec:** `docs/superpowers/specs/2026-12-10-sambhavna-picks-design.md`

## Global Constraints

- Bar: at least 30 named, 60%+ reach the target, at most 20% end at a loss; judged on the exact rule named by.
- Only shares with a median turnover of ₹0.5 crore or more a session.
- Bought at the next open; a share locked all session at its upper limit counts as not bought.
- No keys or account data anywhere; public daily candles only. The old learner keeps working, unseen.
- Every user-visible change: changelog entry and guide part (CLAUDE.md).

## Review Focus

- A file from an older app or with an unknown target or reason: skipped, never a crash.
- No file yet, a failed download, or a branch run: the kept copy stays; the sheet says when names come.
- A target with no picks tonight: "आज कोई पक्का share नहीं", never weaker names.
- A notice after the next session opened, or twice for one session: never.
- The 1% target's average trade is about nothing: the screen must say so.

---

### Task 1: Rows builder — `learner/SambhavnaRows.kt` (port of the measurement's `Measure.kt`, latest close included)
### Task 2: Learner — `learner/sambhavna.py`, `learner/test_sambhavna.py` (names, outcomes, bar, check, picks, record)
### Task 3: Evening job — `.github/workflows/sambhavna.yml` (18:41 IST weekdays, Saturday check, publish on main only)
### Task 4: Book and schedule — `SambhavnaBook.kt`, `SambhavnaBookTest.kt`, `SambhavnaNumbersTest.kt`
### Task 5: Repository, sheet, chip, list and detail lines, notice, settings switch, strings in three languages
### Task 6: Guide part 19, शब्दकोश, आम सवाल, changelog; emulator screenshots from a real evening file

Each task: failing test first where there is logic (Tasks 2 and 4), the learner's tests and the JVM suite green, CI
green on the branch (Build Android APK, Order Flow Android CI, Sambhavna compile and tests).
