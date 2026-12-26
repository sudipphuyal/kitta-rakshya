package np.kittaraksha.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.pow

data class BacktestConfig(val capital: Double = 1_000_000.0, val riskPct: Double = 1.0, val maxAllocationPct: Double = 20.0, val maxPositions: Int = 8,
    val slippagePct: Double = 0.3, val maxVolumePct: Double = 5.0, val maxHoldSessions: Int = 60, val requireVerified: Boolean = true)
data class BtTrade(val symbol: String, val entryDate: LocalDate, val exitDate: LocalDate, val qty: Int, val entry: Double, val exit: Double, val pnl: Double, val pnlPct: Double, val reason: String, val regime: Regime)
data class BacktestResult(val stats: TradeStats, val totalReturnPct: Double, val cagrPct: Double, val maxDrawdownPct: Double, val benchmarkPct: Double,
    val equity: List<Pair<LocalDate, Double>>, val trades: List<BtTrade>, val byRegime: Map<Regime, TradeStats>, val notes: List<String>)

/**
 * Signals use bars up to the close of day T; orders fill at the open of the symbol's next session. If a bar touches both
 * stop and target, the stop is assumed first. Input order does not affect the result.
 */
object Backtester {
    private class Pos(val s: String, val qty: Int, val entry: Double, val cost: Double, val stop: Double, val target: Double, val date: LocalDate, val regime: Regime) { var held = 0; var last = entry }
    private class Order(val r: ScanResult, val signal: LocalDate)

    fun run(series: Map<String, List<Bar>>, index: List<Bar>, cfg: BacktestConfig = BacktestConfig(), book: FeeBook = FeeBook(), from: LocalDate? = null): BacktestResult {
        val syms = series.keys.sorted(); val an = syms.associateWith { Analysis(series.getValue(it)) }; val idx = Analysis(index)
        val pos = syms.associateWith { s -> HashMap<LocalDate, Int>().apply { series.getValue(s).forEachIndexed { i, b -> put(b.date, i) } } }
        val days = index.map { it.date }.filter { from == null || it >= from }; val idxPos = index.withIndex().associate { it.value.date to it.index }
        var cash = cfg.capital; val open = LinkedHashMap<String, Pos>(); val orders = LinkedHashMap<String, Order>()
        val trades = ArrayList<BtTrade>(); val eq = ArrayList<Pair<LocalDate, Double>>(); val slip = cfg.slippagePct / 100
        fun exit(p: Pos, d: LocalDate, raw: Double, why: String) {
            val px = raw * (1 - slip); val amt = px * p.qty; val net = amt - book.of(amt, d, true).total; val gain = net - p.cost
            val tax = if (gain > 0) gain * book.cgtPct(d, ChronoUnit.DAYS.between(p.date, d)) / 100 else 0.0
            cash += net - tax; open.remove(p.s); trades += BtTrade(p.s, p.date, d, p.qty, p.entry, px, gain - tax, (gain - tax) / p.cost * 100, why, p.regime)
        }
        for (d in days) {
            for (s in orders.keys.toList()) {
                val i = pos.getValue(s)[d] ?: continue; val o = orders.remove(s)!!; val b = an.getValue(s).bars[i]
                if (ChronoUnit.DAYS.between(o.signal, d) > 10 || open.size >= cfg.maxPositions || b.volume <= 0) continue
                val px = b.open * (1 + slip); val stop = o.r.stop
                if (px <= stop || px > o.r.entryHigh * 1.02 || px >= o.r.target1) continue
                val equity = cash + open.values.sumOf { it.last * it.qty }
                val q = listOf(equity * cfg.riskPct / 100 / (px - stop), equity * cfg.maxAllocationPct / 100 / px, cash / (px * 1.006), an.getValue(s).volAvg20[i - 1] * cfg.maxVolumePct / 100).min()
                val n = (floor(q / 10) * 10).toInt(); if (n <= 0) continue
                val amt = n * px; val cost = amt + book.of(amt, d, false).total; cash -= cost
                open[s] = Pos(s, n, px, cost, stop, o.r.target1, d, o.r.regime)
            }
            for (p in open.values.toList()) {
                val a = an.getValue(p.s); val i = pos.getValue(p.s)[d] ?: continue; val b = a.bars[i]; p.last = b.close; p.held++
                when {
                    b.open <= p.stop -> exit(p, d, b.open, "Stop (gap)")
                    b.low <= p.stop -> exit(p, d, p.stop, "Stop")
                    p.date != d && b.open >= p.target -> exit(p, d, b.open, "Target (gap)")
                    b.high >= p.target -> exit(p, d, p.target, "Target")
                    p.held >= cfg.maxHoldSessions -> exit(p, d, b.close, "Time limit")
                }
            }
            val ii = idxPos.getValue(d); val iv = index[ii].status == VerifyStatus.CROSS_VERIFIED
            val found = ArrayList<Pair<String, ScanResult>>()
            if (open.size < cfg.maxPositions) for (s in syms) {
                if (s in open || s in orders) continue
                val i = pos.getValue(s)[d] ?: continue
                val r = Scanner.evaluate(an.getValue(s), i, ScanContext(idx, iv, 0, requireVerified = cfg.requireVerified)) ?: continue
                if (r.decision == Decision.BUY) found += s to r
            }
            found.sortedWith(compareByDescending<Pair<String, ScanResult>> { it.second.score }.thenBy { it.first }).take(cfg.maxPositions - open.size).forEach { orders[it.first] = Order(it.second, d) }
            eq += d to cash + open.values.sumOf { it.last * it.qty }
        }
        // Holdings that stop trading (delisting, merger) or remain at the end are closed at their last known price.
        days.lastOrNull()?.let { d -> open.values.toList().forEach { exit(it, d, it.last, "End of test") }; if (eq.isNotEmpty()) eq[eq.size - 1] = d to cash }
        val end = eq.lastOrNull()?.second ?: cfg.capital; val yrs = if (days.size > 1) ChronoUnit.DAYS.between(days.first(), days.last()) / 365.25 else 0.0
        val bs = days.firstOrNull()?.let { index[idxPos.getValue(it)].close }; val be = days.lastOrNull()?.let { index[idxPos.getValue(it)].close }
        return BacktestResult(TradeStats.of(trades.map { it.pnl }), (end / cfg.capital - 1) * 100, if (yrs > 0.25 && end > 0) ((end / cfg.capital).pow(1 / yrs) - 1) * 100 else Double.NaN,
            Portfolio.maxDrawdownPct(listOf(cfg.capital) + eq.map { it.second }), if (bs != null && be != null) (be / bs - 1) * 100 else Double.NaN, eq, trades,
            trades.groupBy { it.regime }.mapValues { (_, t) -> TradeStats.of(t.map { it.pnl }) },
            listOf("Signals at the close, fills at the next session's open with ${fmt(cfg.slippagePct)}% slippage.", "Past results do not predict future returns.",
                if (cfg.requireVerified) "Only cross-verified sessions can open a trade." else "Verification was not required, so results include single-source data."))
    }
}
