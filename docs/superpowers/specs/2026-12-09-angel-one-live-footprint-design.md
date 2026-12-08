# Angel One live footprint — design

Approved in conversation on 8 Dec 2026 ("Haan banao"), option 1: one share at a time.

## Why

The Order Flow tab of a share's detail draws its footprint from Yahoo's one-minute candles. That is an estimate:
nobody saw which trades hit the bid and which lifted the ask. The user has an Angel One account and has made a
SmartAPI app (Trading key, static IP registered, TOTP on). Angel One's WebSocket sends a snapshot of a share many
times a second: last price, day volume, best five bids and asks. From those the app can count, minute by minute,
how much traded at each price and whether the buyer or the seller crossed the spread: a real footprint, built on the
user's own phone, from the user's own account.

The user also could not read the "Order Flow Scanner" / "Footprint" buttons on Menu → Footprint और Order Flow
(green text on the light-blue filled button).

## Goals

- Menu → Angel One: enter API key, client ID, PIN and TOTP key once; the app tests a login and keeps them only on
  the phone, encrypted.
- Share detail → Order Flow tab: when Angel One is set up and the market is open, a live one-minute footprint from
  Angel One's feed, labelled "● LIVE · Angel One". Minutes from before the tab was opened stay the Yahoo estimate,
  drawn dimmed and labelled अनुमान. Cumulative delta counts only the live part.
- The feed is open only while the tab is on the screen: closing the tab or the sheet, or locking the phone, closes
  it.
- Readable selected buttons on Menu → Footprint और Order Flow.
- Guide part, Menu list, शब्दकोश, आम सवाल, changelog.

## Non-goals

- No orders, ever. The app calls only login and the market-data WebSocket.
- No scanner across many shares on the live feed (option B, deferred).
- No history: live bars live only while the detail sheet is open.
- BSE shares and F&O contracts: NSE cash shares only, as the tab is today.

## Anti-goals

- Any Angel One credential (API key, client ID, PIN, TOTP key) in the repository, CI, logs, crash reports, backups
  or chat. Live testing happens only on the user's phone.
- No login, real or fake, sent to Angel One from CI or the emulator.
- A footprint that claims to be live when it is not: every estimated bar says so.

## Constraints

- SmartAPI login: `POST https://apiconnect.angelone.in/rest/auth/angelbroking/user/v1/loginByPassword`, body
  `{"clientcode","password" (the PIN),"totp"}`, headers `Content-Type`/`Accept: application/json`,
  `X-UserType: USER`, `X-SourceID: WEB`, `X-PrivateKey: <api key>`, `X-ClientLocalIP`, `X-ClientPublicIP`,
  `X-MACAddress`. Response `{status, message, errorcode, data:{jwtToken, refreshToken, feedToken}}`.
- WebSocket 2.0: `wss://smartapisocket.angelone.in/smart-stream`, headers `Authorization: Bearer <jwt>`,
  `x-api-key`, `x-client-code`, `x-feed-token`; text `ping` every 10 s (answer `pong`); subscribe
  `{"correlationID","action":1,"params":{"mode":3,"tokenList":[{"exchangeType":1,"tokens":["<token>"]}]}}`.
- Binary packets are little-endian (layout in `AngelPacket`); mode 3 (SNAP_QUOTE) is 379 bytes; prices in paise.
- At most 3 WebSocket connections per client code: the app keeps one.
- Static IP is required only for orders and GTT, which the app never calls.
- minSdk 26; `android:allowBackup="true"` stays, with the Angel One preferences excluded.
- The scrip master (token for each symbol) is a large file on `margincalculator.angelbroking.com`; the app does not
  download it.

## Approaches considered

1. **One share at a time, on the Order Flow tab (picked).** One WebSocket, one token, mode 3. Small, honest, uses
   the user's account lightly.
2. **A live scanner over ~200 shares.** Ranks shares by live delta; needs a long-lived connection and a background
   rank. Deferred: bigger, and more of the user's quota.
3. **Angel One's historical candle API instead of the WebSocket.** Gives OHLCV only, no bid/ask side: no better than
   Yahoo's estimate.

## Design

### Credentials (Menu → Angel One)

- Four fields: API Key, Client ID, PIN, TOTP key. The TOTP key is the text under the QR code on Angel One's
  "Enable TOTP" page (the same key an authenticator app takes); the app makes each 6-digit code itself (RFC 6238:
  Base32, HMAC-SHA1, 30 s, 6 digits), so the user never types a code.
- "जोड़ें" logs in once. Success → keys saved, "✓ जुड़ गया". Failure → Angel One's own message after a Hindi
  prefix; nothing saved. "हटाएँ" deletes the keys and forgets the session.
- Saved as one JSON, encrypted with AES-GCM under an Android Keystore key (`angel_one`), ciphertext and IV in
  SharedPreferences `angel_one`. That file is excluded from cloud backup and device transfer. A ciphertext that will
  not decrypt (restored elsewhere, key lost) is treated as "not set up" and deleted.
- Fields show masked values when keys are saved (last 2 characters of the client ID only).

### Session

- The JWT and feed token are kept in memory only, for the IST day they were made. A new day, or a refused feed,
  logs in again (once; a second refusal stops with the message).
- Login headers mirror Angel One's official Python SDK, which always sends local IP `127.0.0.1` and public IP
  `106.193.147.98`; the MAC header is `02:00:00:00:00:00` (what Android reports to apps).

### Token list

- `build_angel_tokens.py` reads the scrip master on GitHub Actions and writes
  `app/src/main/assets/angel-tokens.json`: `{"updated":"YYYY-MM-DD","tokens":{"SBIN":"3045",...}}` for NSE cash
  symbols (`-EQ` preferred over `-BE`, `-BZ`, `-SM`, `-ST`). Workflow `angel-tokens.yml`: Sundays, on demand, and on a
  push that changes the script; refuses to write fewer than 1,000 symbols.
- `AngelTokens` reads the newer of the downloaded copy (from the repository's main branch, at most weekly) and the
  copy built into the app, like `SectorRepository`.

### Live feed

- `AngelFeed` (OkHttp WebSocket): connects, subscribes the one token in mode 3, sends `ping` every 10 s, parses each
  binary frame into an `AngelTick`. A dropped connection retries after 2, 4, 8, 16, then every 30 s while the tab
  is open. Only one feed exists app-wide: opening one closes any other.
- States shown on the tab's source line: जुड़ रहे हैं…, ● LIVE · Angel One (green), a failure message (amber), बाज़ार
  बंद है (live 9:15–3:30).

### From ticks to bars (`LiveFootprint`)

- Volume of a tick = day volume − the previous tick's day volume. The first tick, and the first after a reconnect,
  only sets the baseline. A smaller day volume resets the baseline.
- Side, in order: price ≥ the previous tick's best ask → buy (ask column); ≤ the previous best bid → sell (bid
  column); else up from the previous price → buy, down → sell; else the last side; with no side yet, split evenly.
- Best bid/ask: the five-level book is split by Angel One's flag, then checked by price (bids below asks); empty
  levels (price 0) are ignored.
- Ticks go into one-minute bars by exchange time (IST minute); each bar keeps open/high/low/close of its ticks'
  prices. Angel One sends snapshots, not every trade: all volume between two snapshots is counted at the later
  price. The guide says so.

### Drawing

- Live mode = Angel One set up + NSE share + token found + market open + tab on screen.
- Bars: Yahoo estimate for buckets that start before the bucket the live feed started in (in the chosen 1/3/5/15
  minute length), then the live bars aggregated to that length. The first live bucket may be partial.
- `FootprintCanvasView` draws the estimate bars at reduced opacity with "अनुमान" in place of Cum Δ, and marks the
  first live bar "● LIVE". Cum Δ starts at 0 at the first live bar.
- In live mode the tab redraws at most once a second, updating the chart in place (scroll position kept; following
  the latest bar when already at the right edge).
- An imported CSV for the share is shown as today when live mode is off.

### Order Flow sheet buttons

- The Footprint / Scanner (and other selected) buttons use the outlined, checkable style the Order Flow tab's
  minute buttons use, so the selected one is readable in every theme.

## Testing

- JVM tests: TOTP against RFC 6238 vectors; Base32 with spaces and lower case; packet parsing of LTP, QUOTE and
  SNAP_QUOTE frames built in the test; short or unknown frames ignored; buy/sell classification and baselines;
  minute bucketing; estimate + live combination and cumulative delta; login request and response parsing; token
  file parsing.
- Emulator screenshots: Menu with Angel One, the empty Angel One sheet, the Order Flow tab when Angel One is not set
  up, and the Order Flow sheet's buttons. No login is sent.
- The live feed is tried only on the user's phone, in market hours.

## Left to the builder

- Exact Hindi copy and layout of the Angel One sheet within the app's sheet style.
- Throttle details, reconnect bookkeeping and the redraw-in-place mechanics.
