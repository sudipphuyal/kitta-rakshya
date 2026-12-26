# KittaRaksha: Stage A audit

> **Update, 26 December 2026:** the owner confirmed there is no original repository and asked for a build from scratch. This report is kept as a record. Current status: [completion matrix](kittaraksha-android/docs/COMPLETION.md).

Date: 26 December 2026. Status: **incomplete, because the original source code is not accessible.**
No application code was written, and nothing original was changed.

## 1. Summary

1. **The original React project could not be audited.** GitHub returns "not found" for `dhitalajay476-dotcom/kittaraksha-react-original`, including when signed in as `sudipphuyal`. The owner's account exists and shows 0 public repositories. The repository is either private or not at that address.
2. **Two rules in the specification are out of date or unworkable as written:** the Sunday–Thursday trading week, and same-day cross-verification at 15:30.
3. **The two data providers agree very well on stock prices.** They do not agree on the NEPSE index's opening value, which would block BUY decisions almost every day under the current tolerance.
4. **Data rights are unresolved.** None of the three providers clearly grants the right to use its price data in a distributed app.

## 2. What was and was not checked

| Item | Result |
|---|---|
| Original React repository | Not accessible |
| Existing native Android source | Not supplied |
| Eight "locked specifications", Phases 1–11, A–K acceptance categories | Referred to in the specification, but not supplied |
| Official logo and approved typography | Not supplied |
| Three data provider repositories | Code and licences read. None of their code was run |
| Stock prices, January 2025 to 23 December 2026 | 147,332 matching rows compared |
| NEPSE index | All 46 sessions held by both providers compared |
| Tax, fee and calendar rules | Checked in published articles, not in official legal texts |

Local folder: empty. Java 23 and Node 24 are installed. Android Studio and the Android SDK were not found in their usual locations, and both or equivalents are needed to build an APK.

## 3. Feature status

Every application feature is **UNVERIFIED**. No file, function or test evidence can be given without the source. This does not mean the features are missing.

| Module | App status | Can the named sources supply the data? |
|---|---|---|
| 1. Data engine | UNVERIFIED | End-of-day: yes. Pre-open and mid-session: no |
| 2. Technical analysis | UNVERIFIED | Yes for daily, weekly and monthly. The 1D chart needs intraday data they do not have |
| 3. Scanner (weights and gates) | UNVERIFIED | Yes. The weights in the specification do total 100 |
| 4. Portfolio | UNVERIFIED | User data. Fee and tax history must be compiled |
| 5. Trading operations | UNVERIFIED | User data |
| 6A. Reconciliation | UNVERIFIED | Partly: see section 4 |
| 6B. Fundamentals | UNVERIFIED | Partly: see section 4.5 |
| 7. Personal suite | UNVERIFIED | User data |
| 8. Backtesting | UNVERIFIED | Yes, with corporate-action adjustment: see 5.3 |
| 9–11. Android, alerts, backup | UNVERIFIED | Not applicable |
| Seven-day outlook | UNVERIFIED | Yes, once the calendar is corrected |
| Market summary (six metrics) | UNVERIFIED | Not from the provider files. ShareSansar's market page shows all six |
| PA/SMC | UNVERIFIED | Yes |

The difference between the original and native scanner weights cannot be reconciled until both sources are supplied.

## 4. Data provider findings

### 4.1 Where the data comes from

| Provider | Upstream website | Licence position |
|---|---|---|
| `srijankarki07/nepse-data` (primary) | ShareSansar | Code is MIT. Its licence says the price data is **not** covered |
| `menaceXnadin/...-csv` (verifier) | ShareHub Nepal; Chukul for company reports | **No licence file** |
| `SamirWagle/Nepse-All-Scraper` | ShareSansar, Merolagani | CC BY-NC 4.0, **non-commercial only** |

- The specification is right that SamirWagle is not independent of the primary: both read ShareSansar.
- The primary and verifier are separate websites, but both republish NEPSE figures. Agreement catches scraping and transmission errors. It cannot catch an error made by NEPSE itself.
- ShareHub sells a data API that requires an account, a licence and approved server addresses. The verifier calls a ShareHub chart address without a key, so that access could be withdrawn.
- I could not find data-reuse clauses in the text returned by the ShareSansar and ShareHub terms pages. That is not evidence of permission.

### 4.2 Stock prices: strong agreement

| Period | Rows compared | OHLC within NPR 0.05 | OHLC and exact volume |
|---|---|---|---|
| 2025 | 70,789 | 99.42% | 99.42% |
| 2026 to 23 Dec | 76,543 | 99.66% | 99.45% |
| Last 8 sessions | 2,818 | 100% | 100% |

- Neither provider had duplicate rows, and both hold the same sessions.
- The verifier can store partial data. On 6 November 2026 it recorded EBL volume as 50, against 23,023 in the primary.
- 3 to 7 symbols a day appear only in the primary, so they can never be cross-verified.
- **The verifier has no stock turnover.** The NPR 1 turnover check cannot be performed for stocks.

### 4.3 NEPSE index: the opening value conflicts almost every day

Across 46 shared sessions (7 October to 23 December 2026):

- High, low and close matched exactly every time.
- **Open differed by more than 0.05 points on 43 of 46 days**, by up to 3.78 points.
- Turnover differed by more than NPR 1 on 45 of 46 days.
- The primary has no index history before 7 October 2026, so earlier index data is single-source only.

### 4.4 "Impossible" prices are common and usually shared

1,252 of 149,393 primary rows (0.84%) fail the OHLC geometry check, usually because the close sits outside the day's high–low range. The verifier has the same values in 1,051 of them, which suggests they originate upstream. Many are debentures. Quarantining these rows is consistent with the specification, but the count should be expected and reported.

### 4.5 Fundamentals

The verifier holds 7,437 quarterly company reports, up to Q1 2083/84.

- EPS, P/E, net worth and net profit are 95–97% filled. ROA is 76%, ROE 68%, dividends per share 41%, and **operating income only 9%**.
- **Only 2,264 reports have a publication date.** Undated reports cannot safely be used in a backtest.
- Its P/E uses a later price than the report's own quarter, so P/E must be recalculated.
- There is no consolidated/standalone marker.

### 4.6 Publishing times

| Provider | Recent publishing time (Nepal) |
|---|---|
| Primary | About 15:28 to 15:53 |
| Verifier | Irregular, recently between about 23:00 and 02:30 the next day |

## 5. Corrections needed in the specification

### 5.1 Trading week

The specification says Sunday–Thursday. NEPSE moved to **Monday–Friday** in April 2026. The data confirms it: from 6 April 2026 both providers show sessions on Fridays and none on Sundays.
**Proposed:** a calendar with effective dates, covering the old week, the new week and official holidays.

### 5.2 15:30 cannot be a fully verified update

The verifier has not published by then.
**Proposed:** show 15:30–16:00 data as single-source, then cross-verify overnight or before the next open.

### 5.3 Unadjusted prices cannot feed the indicators directly

Unadjusted data is right for reconciliation. But a bonus or rights issue then looks like a crash, which would distort the EMA, RSI, SMA 200, backtests and stop-loss signals.
**Proposed:** reconcile unadjusted prices, then calculate a separate adjusted series from recorded corporate actions. The verifier's own adjusted files can go stale after a corporate action, according to its documentation.

### 5.4 Tax and fees need dated rules

Capital gains tax for resident individuals reportedly changed twice in 2026:

| Period | Held over 365 days | Held 365 days or less |
|---|---|---|
| Before mid-July 2026 | 5% | 7.5% |
| Mid-July to 21 September 2026 | 7.5% | 10% |
| From 22 September 2026 | 3.75% | 5% |

Broker commission was cut by about 10% from 14 May 2024, to a range of about 0.36% to 0.24%. Sources disagree on the middle bands. All rates need checking against the Nepal Gazette and SEBON notices before they are coded.

### 5.5 Other points

- **1D chart, 10:55 and 13:00 updates:** no approved source supplies this data. It must show "unavailable" until one is approved.
- **Risk thresholds (-1%, -1.5%, -2%):** the specification does not say what they measure, for example daily loss, total drawdown or loss per trade.
- **`SINGLE_SOURCE_VERIFIED`:** the specification does not say whether this status permits a BUY.
- **WAC and tax lots:** tax cost is reported to use the weighted average, while the holding period needs purchase dates. Both must be kept, and the matching rule confirmed.
- **Background timing:** Android can delay background work, so an exact 15:30 update on the phone cannot be guaranteed.
- **Regulation:** I could not confirm whether SEBON requires a licence for an app giving BUY signals. Get this answered before any public release.

## 6. Preliminary architecture direction (not approved, no work started)

- **App:** Kotlin and Jetpack Compose, with an on-device database.
- **Calculation engines:** a separate Kotlin library with no screen code, tested against outputs from the original React version so the logic is shown to match.
- **Data:** the phone reads the providers' public files directly, or a free scheduled GitHub job reconciles them first. The second is easier to monitor, but it republishes data, so it depends on section 4.1.
- **Privacy:** portfolio data stays on the phone, with encrypted backup. Google sign-in is optional.
- **Cost:** NPR 0 recurring looks feasible for personal use. A licensed data feed or Play Store distribution would cost money.

## 7. Main risks

| Risk | Effect |
|---|---|
| Original source stays unavailable | Scoring and gates cannot be preserved, only guessed, which the specification forbids |
| Volunteer-run providers stop or are blocked | No new data; the app must fall back to clearly marked stale data |
| No clear data rights | Public or commercial release could be challenged |
| Index opening conflict left as it is | BUY blocked almost every day |

## 8. What is needed from the owner

**To finish this audit**
1. Access to the original repository for GitHub user `sudipphuyal`, or a ZIP of it.
2. The existing native Android source.
3. The eight locked specifications, Phases 1–11 and the A–K acceptance categories.

**Decisions**
1. Approve the Monday–Friday calendar with dated history.
2. How to treat the index opening value. Recommended: verify the index on high, low and close, and record the opening difference as a visible warning.
3. Whether single-source data may produce a BUY. Recommended: no, show WAIT until verified.
4. Whether the app is for personal use, free public release or commercial release.

**Later:** the official logo and typography. The owner should also create and hold the release signing key.

## 9. Sources

- [ShareSansar: NEPSE opens Monday to Friday](https://www.sharesansar.com/newsdetail/nepal-stock-exchange-opens-monday-to-friday-under-new-government-timings-2026-04-08)
- [The Himalayan Times: NEPSE shifts to Monday–Friday](https://thehimalayantimes.com/business/nepse-shifts-to-mondayfriday-trading-week)
- [ShareHub: capital gains tax 2026](https://sharehubnepal.com/blogs/capital-gains-tax-on-shares-in-nepal-2026)
- [ShareSansar: broker commission reduction 2024](https://www.sharesansar.com/newsdetail/sebon-announces-10-reduction-in-stockbrokers-commission-rates-effective-jestha-01-2024-05-07)
- [ShareHub data API documentation](https://sharehubnepal.com/data/nepse-data-documentation)
- [ShareSansar market page](https://www.sharesansar.com/market)
- Provider snapshots: `srijankarki07/nepse-data` at `7927a58`, `menaceXnadin/nepse-historical-market-data-csv` at `cd5c723`, `SamirWagle/Nepse-All-Scraper` at `1e71a83`
