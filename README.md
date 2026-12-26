# KittaRaksha (कित्ता रक्षा)

**Protect Your Shares. Trade With Discipline.**

A native Android app for the Nepal Stock Exchange (NEPSE). It collects end-of-day prices from two public sources, checks them against each other, scores shares with fixed rules, and tracks a portfolio. The priority is protecting capital, not producing BUY signals.

- **Project owner:** Ajay Dhital
- **Version:** 0.1.1 (26 December 2026), a test build for personal use
- **Built with:** Kotlin and Jetpack Compose, Android 8 or newer. No server and no running cost.

> **Warning:** the scanner's rules lost money in testing: -19.8% against -3.3% for NEPSE from February to December 2026. Do not trade real money on its signals. This is not investment advice.

## Current status

The app works on the Android 14 emulator. It has not been tested on a physical phone, and it is not finished by its own specification. The [completion matrix](kittaraksha-android/docs/COMPLETION.md) is the full list; update it with every change.

**Working**
- Price download, two-source checking, offline use and scheduled updates
- Technical indicators, charts, scanner, smart money concepts and the seven-day outlook
- Portfolio with multiple accounts, average cost, purchase lots, and Nepal fees and tax
- Watchlist, alerts, journal, paper trading, allocation simulator and backtesting
- Company fundamentals, six market summary figures, encrypted backup and restore

**Not done yet**

| Item | What it needs |
|---|---|
| Scanner rules that perform acceptably | New rules, tested on data that was not used to design them |
| Test on a real phone | An Android phone |
| Production-signed APK | The owner's signing key ([steps](kittaraksha-android/docs/INSTALL.md)) |
| Official logo and fonts | Files from the owner. The current shield icon is temporary, not the official logo |
| Gmail login (optional) | The owner's Google Cloud project |
| Pre-open, mid-session and 1D prices | An approved source. The app shows "unavailable" |
| Official fee and tax rates | Confirmation from SEBON or tax notices; current rates come from news articles |
| Upcoming market holidays | Entered by hand in the app |
| Eight "locked specifications" | Mentioned in the original brief but never supplied |

## Where things are

```
README.md               this file
STAGE_A_AUDIT.md        early research on the data sources and the specification
kittaraksha-android/
  engine/               all calculations; plain Kotlin, no Android code
  app/                  screens, storage, downloads, alerts
  docs/                 detailed documents
  dist/                 the test APK
```

There is no original React project. The brief mentioned one, but the owner confirmed it does not exist, so everything here was written from the specification.

**Calculations**, in `engine/src/main/kotlin/np/kittaraksha/engine/`

| File | What it does |
|---|---|
| `Model.kt` | Shared types, including `Bar` and the verification statuses |
| `Calendar.kt` | Trading week, holidays, data freshness, update times |
| `Providers.kt` | Reads and checks each source's files |
| `Reconcile.kt` | Compares sources and decides which record is kept |
| `Adjust.kt` | Corrects prices for bonus and rights issues |
| `Indicators.kt` | EMA, RSI, MACD, ATR, support, resistance, trend, regime |
| `Scanner.kt` | Score, safety checks, BUY/WAIT/AVOID, SELL, position size |
| `Smc.kt` | Price action and smart money concepts; information only |
| `Backtest.kt` | Tests the scanner on past prices |
| `Portfolio.kt` | Transactions, fees, tax, performance figures, allocation |
| `Fundamentals.kt`, `Outlook.kt` | Company reports; seven-day scenarios |
| `BackupCrypto.kt` | Backup encryption |

**App**, in `app/src/main/java/np/kittaraksha/app/`

| File | What it does |
|---|---|
| `Sync.kt` | Downloads from each source |
| `Db.kt` | Database, price intake, backup export and import |
| `App.kt` | App state, notifications, alerts, scheduling |
| `MainActivity.kt` | Tabs, navigation, back button, app lock |
| `Screens.kt` | Home, Scanner, Market and share details |
| `Tools.kt` | Portfolio and everything under More |
| `Ui.kt` | Colours, charts, shared parts |

## How it works

1. `Sync.run` downloads files and `Providers` checks their contents.
2. `Db.ingest` stores what each source said and calls `Reconciler`.
3. Matching records become `CROSS_VERIFIED`. Conflicts are kept and shown, never averaged.
4. `App.refresh` adjusts prices, runs the scanner and updates the screens.
5. `Alerts.evaluate` sends notifications and saves each decision.

Sources, licences and security are covered in [ARCHITECTURE.md](kittaraksha-android/docs/ARCHITECTURE.md).

## Build and test

You need Java 17 or 21 and the Android SDK (platform 36, build tools 36.0.0), with `ANDROID_HOME` set. The original Mac keeps these in a local `.tools` folder that is not in Git; there, run `source .tools/env.sh` first.

```bash
cd kittaraksha-android && ./gradlew :engine:test :app:assembleDebug
```

With an emulator or phone connected, run the on-device tests:

```bash
cd kittaraksha-android && ./gradlew :app:connectedDebugAndroidTest
```

Five of the 60 engine tests use real prices and skip themselves by default. To run them, clone both price sources and point `KR_PROVIDERS` at the folder that holds them:

```bash
git clone --depth 1 https://github.com/srijankarki07/nepse-data.git providers/karki
```

```bash
git clone --depth 1 https://github.com/menaceXnadin/nepse-historical-market-data-csv.git providers/nadin
```

```bash
cd kittaraksha-android && KR_PROVIDERS="$PWD/../providers" ./gradlew :engine:test
```

Do not commit the `providers` folder: the price data is not ours to share.

## Rules to keep when changing the code

These come from the owner's specification. Get the owner's approval before changing any of them.

1. **Never invent data.** Missing figures stay missing, never zero. Old data is labelled as old.
2. **All prices go through `Db.ingest`.** Nothing may skip reconciliation.
3. **A verified record is only replaced by another verified record.**
4. **BUY needs both sources to agree**, plus every other safety check.
5. **Scanner weights stay 20/15/15/15/10/10/10/5**, and the loss limits stay at -1%, -1.5% and -2%.
6. **Nothing looks ahead.** A result for one day may only use data up to that day. Tests enforce this.
7. **Smart money concepts never affect the scanner.** Neither may any AI-generated opinion.
8. **SELL appears only for shares the user holds**, and paper trades stay separate from real ones.
9. **No paid service** without approval, and never commit keys, passwords or backups.
10. **Report results honestly.** Do not tune rules on the test period and present the result as proof.

## Common upgrades

| To change | Edit | Remember |
|---|---|---|
| Scoring rules | `Scanner.kt` | Update [SCANNER_RULES.md](kittaraksha-android/docs/SCANNER_RULES.md), rerun the backtest, and correct the "lost money" text in `Screens.kt` and `Tools.kt` only if the evidence changes |
| Fees or tax | `FeeBook` in `Portfolio.kt` | Add a new dated entry. Do not edit old ones, or past results will change |
| Trading week | `NepseCalendar` in `Calendar.kt` | It moved from Sunday-Thursday to Monday-Friday on 6 April 2026. Keep the old rule for old dates |
| Add a price source | `Provider`, `Providers.kt`, `Sync.kt` | Set its `cluster` to the website it copies from. Sources in the same cluster never verify each other |
| Database tables | `SCHEMA` in `Db.kt` | **Write a migration first.** `onUpgrade` stops the app on purpose until one exists, to protect users' records |
| Data the user enters | `USER_TABLES` in `Db.kt` | Add new user tables here, or backups will miss them. Restore also requires every listed table, so keep older backups readable |
| App icon | `ic_launcher_foreground.xml` and `ic_launcher_mono.xml` in `app/src/main/res/drawable/` | Replace with the official artwork, keeping it inside the middle two-thirds so phones do not crop it |
| New release | `versionCode` in `app/build.gradle.kts` | Increase it every time |

## Things that are easy to get wrong

- **The second source publishes overnight.** Same-day prices are normally single-source, so BUY usually becomes possible the next morning.
- **NEPSE's opening value rarely matches between sources.** By the owner's decision it is a warning; high, low and close must match.
- **Index history before 7 October 2026 has one source.** Backtests over that period cannot require verification.
- **`SamirWagle/Nepse-All-Scraper` is not an independent check.** It reads the same website as the primary source, so it is used only for dividends.
- **Rights issues are not downloaded.** An unexplained price drop blocks BUY until the issue is added under More.
- **About 1% of source rows are impossible**, such as a close above the day's high. They are quarantined on purpose.
- **The verifier's files are read from the end** to save data, so they arrive without a header.

## Suggested next steps

1. Decide whether to hide BUY signals until the rules are proven.
2. Test on a real phone for several trading days, including background updates and alerts.
3. Redesign the scoring rules, keeping some data aside for a fair final test.
4. Confirm fees and tax from official notices.
5. Add the logo and fonts, then make the production-signed build.
6. Settle data permission and SEBON rules before sharing the app publicly.
