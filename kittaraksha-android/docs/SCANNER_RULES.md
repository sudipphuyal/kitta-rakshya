# Scanner rules

**These rules have not been shown to make money.** In a test on real prices they lost more than the market. See "Test results" below.

## What came from the specification
Eight weights (20, 15, 15, 15, 10, 10, 10, 5), BUY/WAIT/AVOID, and the -1%, -1.5% and -2% loss limits.

## What is new
No original source code exists, so the points inside each part and the cut-offs below were defined for this version. They need the owner's approval.

| Part | Points |
|---|---|
| Trend Alignment, 20 | Price above EMA 20: 5. EMA 20 above EMA 50: 6. Price above SMA 200: 5. EMA 50 rising over 10 sessions: 4 |
| Momentum, 15 | RSI 50-70: 6 (45-75: 3). MACD above signal: 5. MACD strengthening: 2. No bearish divergence: 2 |
| Volume, 15 | Volume at least 1.5x average: 8 (1x: 5, 0.7x: 2). Volume on rising days above 55%: 7 (50%: 4) |
| Price Structure, 15 | Higher high: 4. Higher low: 4. Recent breakout or pullback to EMA 20: 7 |
| Market Regime, 10 | NEPSE bull: 10. Sideways: 5 |
| Liquidity, 10 | Average daily turnover NPR 10 million: 10. 5 million: 7. 1 million: 4 |
| Risk/Reward, 10 | 1:3 or better: 10. 1:2: 7. 1:1.5: 4 |
| Data Quality, 5 | Latest session verified by both sources: 3. Share of the last 60 sessions verified: up to 2 |

## Decision
- **AVOID:** score below 45, or a downtrend below SMA 200.
- **BUY:** score of 70 or more **and** all twelve safety checks pass.
- **WAIT:** everything else.

The checks: price verified by both sources; index verified; data current; not pre-open; 220 or more sessions; no unexplained price gap; risk/reward of 1:2; liquidity; NEPSE not in a downtrend; portfolio not down 2%; not chasing; no weak breakout.

- **Stop-loss:** 0.25 ATR below support when that is 1-3 ATR away, otherwise 2 ATR below the price.
- **Loss limits:** measured on the portfolio's change in the latest session as a percentage of total capital. This is an interpretation; the specification does not define it.
- **SELL:** only for shares held. Triggers are your stop-loss, a 3-ATR trailing stop, or the trend turning down.
- Debentures and promoter shares are not scored. The smart money engine cannot affect any of this.

## Test results

| Test | Period | Trades | Win rate | Return | NEPSE | Largest fall |
|---|---|---|---|---|---|---|
| In the app, adjusted for bonus shares | 10 Feb to 23 Dec 2026 | 51 | 27.45% | **-19.79%** | -3.33% | 23.51% |
| On the computer, not adjusted | 1 Jun 2025 to 23 Dec 2026 | 91 | 31.87% | **-15.01%** | -4.49% | 20.62% |

Verification was not required in these tests, because index history before October 2026 has one source. The rules were not adjusted afterwards to improve the result: tuning them on the same data would only make the test look better.
