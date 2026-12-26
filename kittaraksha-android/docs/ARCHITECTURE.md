# Architecture and data sources

## Parts
- **`engine/`**: all calculations, in plain Kotlin with no Android code, so they can be tested on a computer.
- **`app/`**: screens, storage, downloads, alerts and scheduling.
- There is no server. Portfolio data stays on the phone. Running cost is NPR 0.

## How a price enters the app
`Sync.run` downloads, `Providers` checks the contents, `Db.ingest` stores what each source said, `Reconciler.reconcile` compares them, and `Reconciler.merge` decides the main record. There is no other route.

Records are compared without adjustment. `PriceAdjuster` then makes a separate series for the indicators, corrected for bonus and rights issues.

## Sources

| Source | Used for | Licence |
|---|---|---|
| `srijankarki07/nepse-data` (ShareSansar) | Primary prices, trading sessions, names | Price data not covered by its licence |
| `menaceXnadin/nepse-historical-market-data-csv` (ShareHub, Chukul) | Verification, company reports, sectors | No licence stated |
| `SamirWagle/Nepse-All-Scraper` | Dividends only; never counted as verification | Non-commercial only |
| ShareSansar market page | Six market summary figures | Not stated |

This suits personal use. Data permission must be settled before any public or commercial release.

## Security
- Backups use AES-256-GCM. The key comes from the password through PBKDF2 with 600,000 rounds.
- Android cloud backup is turned off, all connections use HTTPS, and an optional screen lock is included.
- The database is protected by Android's app isolation and phone encryption. It has no extra encryption of its own.
- CSV exports are not encrypted.
