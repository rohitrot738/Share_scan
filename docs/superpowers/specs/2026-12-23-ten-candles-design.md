# Ten candles: every learner learns from 1m to 1w and compares them itself

The user (23 Dec 2026): "Ab sab ko 1,3,5,10,15,30,1h,4h,1d,1w ke candle se learn karne ko sikhao aur wo sab me khud
Comparison v kare", then "Tum dekho kaise banana hai chahe data internet ke kahi se lena ho baki banao". That hands
over the how: no further questions.

## Constraints

- The learners run on GitHub. Their data source is Yahoo's chart API. Angel One keys stay only on the phone, by the
  user's own rule, and NSE/BSE bot checks are never worked around.
- Yahoo serves 1m bars for about the last 30 days (5 days a request), 5m and 15m for the last 60 days, 60m for the last
  730 days, and daily for years. It has no 3m, 10m, 4h or weekly bars in the form the learners need. Those are built:
  - 3m from 1m;
  - 10m, 15m and 30m from 5m (one 5m request replaces the old 15m one);
  - 4h from 60m, as 09:15–13:15 and 13:15–15:30;
  - 1w as blocks of 5 sessions ending at the close, so it never looks ahead and the phone can build the same.
- Minute candles must be collected each evening into a store (`sambhavna-frames.csv.gz`). An honest comparison needs
  126 covered sessions of training before a check window, plus the 63-session window: 189 sessions. Until then a
  candle shows ⏳ with its count and does not touch the names.

## Design

- **Measures** (`learner/Frames.kt`): five per candle at a session's close.
  - `trend`: the close over the mean close of the last 20 bars, less 1.
  - `span`: the last 20 bars' high–low over the close.
  - `vol`: the mean volume of the last 5 bars over the last 50.
  - `pos`: where the close sits in the last 20 bars' span.
  - `last`: the change over the last 5 bars.
  - Columns are `<candle>_<measure>`, with candles `m1 m3 m5 m10 m15 m30 h1 h4 w1`. The 1d candle is the base.
- **Store** (`learner/frames.py`): the evening's fresh measures override the stored ones where not blank. The store
  keeps 1,300 sessions, and the learner fills the rows from it.
- **Comparison** (Saturday's check, or a run with check=true). Parallel jobs compare base, each of the 9 candles, and
  "all". Each runs the usual check on the windows its candle covers. Base is the full check.
  - For each target, a candidate is kept when, on the same windows, its "reached" share rises by at least 2 points
    over base and its "lost" share rises by at most 1 point, with at least 30 named.
  - The candidate with the largest gain wins. "all" means every comparable candle.
  - The winner's columns join that target's learning from then on. The table and the kept list are published in
    `sambhavna-frames.json`, which only the job reads.
  - The main check runs with the kept candles, so the shown figures are those of the learning in use.
- **Sign search** (`jump5`): a candle's comparison adds its codes to the sign search. A kept candle's codes are
  searched every week. The app keeps quiet about such a sign: it is not listed, and not counted as unknown.
- **उछाल शुरू**:
  - The phone reads the day's forming candle, so candle size does not change its four numbers. What smaller candles
    give is earlier checkpoints.
  - The snapshots now come from 5m bars, with checkpoints at 5, 10, 15 and 20 minutes added. The phone looks from
    09:20.
- **Setups** (`Learn.kt`, the phone's scan): three conditions on 5-session weekly candles join the miner, which keeps
  only the setups that win:
  - weekly RSI 50+;
  - three rising weekly lows;
  - the week closing in the top quarter of its range.

  1h, 4h and minute candles stay out of setups. The phone would need intraday bars of about 2,600 shares on every
  scan, and setups are multi-day trades.
- **App**: nothing new to read. The user (23 Dec 2026): "usme likha hua nhi rahna chahiye bas kaam karna chahiye". The
  first build had two folded cards ("किस candle से कितना सही", "किस समय कितना सही"); they were taken out with their
  strings, pictures and the data that fed them. What stays visible is what changed for the reader: 🚀 from 09:20. No
  screen lists a setup's conditions, so the three weekly ones work unseen too.

## Approaches considered

- Feed all candles into one model and report which the model used most. Rejected: use is not proof of better results
  on unseen windows.
- One model per candle, each naming its own shares. Rejected: ten times the tabs and the checks.
- The chosen one: the same check per candle on the windows it covers, where the learner itself keeps what improved.
