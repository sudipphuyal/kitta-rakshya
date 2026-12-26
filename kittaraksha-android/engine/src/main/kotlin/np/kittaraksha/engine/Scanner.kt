package np.kittaraksha.engine

import kotlin.math.floor

data class Component(val name: String, val score: Double, val max: Int, val why: String)
data class Gate(val name: String, val passed: Boolean, val detail: String)
data class PositionSize(val quantity: Int, val cost: Double, val riskAmount: Double, val limitedBy: String)

/** Everything the scanner may know besides prices. Anything unknown must fail safe. */
data class ScanContext(
    val index: Analysis?, val indexVerified: Boolean, val sessionsBehind: Int, val preOpen: Boolean = false,
    /** Today's portfolio change in percent of capital; null when there is no portfolio yet. */
    val portfolioDayPct: Double? = null,
    val capital: Double = 0.0, val cash: Double = capital, val riskPct: Double = 1.0, val maxAllocationPct: Double = 20.0,
    val unexplainedGap: Boolean = false, val requireVerified: Boolean = true,
)

data class ScanResult(
    val decision: Decision, val score: Double, val components: List<Component>, val gates: List<Gate>,
    val entryLow: Double, val entryHigh: Double, val stop: Double, val target1: Double, val target2: Double, val riskReward: Double,
    val size: PositionSize?, val breakout: String, val pullback: String, val falseBreakout: String, val regime: Regime, val summary: String,
)

enum class RiskLevel(val label: String) { NORMAL("Normal"), CAUTION("Caution"), HIGH("High risk"), LOCKOUT("Locked: no new buys") }

/**
 * Eight-part score with the specified weights (20/15/15/15/10/10/10/5). The weights and the -1/-1.5/-2% limits come
 * from the specification. The points inside each part, and the 70/45 cut-offs, are new definitions documented in
 * docs/SCANNER_RULES.md, because no original source code exists.
 */
object Scanner {
    val WEIGHTS = linkedMapOf("Trend Alignment" to 20, "Momentum" to 15, "Volume" to 15, "Price Structure" to 15,
        "Market Regime" to 10, "Liquidity" to 10, "Risk/Reward" to 10, "Data Quality" to 5)
    const val BUY_SCORE = 70.0; const val AVOID_SCORE = 45.0; const val MIN_RR = 2.0; const val MIN_TURNOVER = 1_000_000.0; const val MIN_BARS = 220

    fun riskLevel(dayPct: Double?): RiskLevel = when {
        dayPct == null || dayPct > -1.0 -> RiskLevel.NORMAL
        dayPct > -1.5 -> RiskLevel.CAUTION
        dayPct > -2.0 -> RiskLevel.HIGH
        else -> RiskLevel.LOCKOUT
    }

    /** Returns null when there is too little history to calculate a stop. [i] is the bar being judged; later bars are never read. */
    fun evaluate(a: Analysis, i: Int, ctx: ScanContext): ScanResult? {
        if (i < 60 || a.atr[i].isNaN() || a.atr[i] <= 0) return null
        val b = a.bars[i]; val c = b.close; val atr = a.atr[i]
        val e20 = a.ema20[i]; val e50 = a.ema50[i]; val s200 = a.sma200[i]
        val comps = ArrayList<Component>()
        fun comp(name: String, vararg parts: Pair<Double, String>) {
            comps += Component(name, parts.sumOf { it.first }, WEIGHTS.getValue(name), parts.joinToString("; ") { "${it.second} (+${fmt(it.first)})" })
        }
        fun pts(ok: Boolean, p: Double, yes: String, no: String) = if (ok) p to yes else 0.0 to no

        comp("Trend Alignment", pts(c > e20, 5.0, "price above EMA 20", "price below EMA 20"), pts(e20 > e50, 6.0, "EMA 20 above EMA 50", "EMA 20 below EMA 50"),
            pts(c > s200, 5.0, "price above SMA 200", "price not above SMA 200"), pts(e50 > a.ema50[i - 10], 4.0, "EMA 50 rising", "EMA 50 not rising"))

        val r = a.rsi[i]; val h = a.macd.hist; val div = a.divergence(i)
        comp("Momentum", (if (r in 50.0..70.0) 6.0 else if (r in 45.0..75.0) 3.0 else 0.0) to "RSI ${fmt(r)}",
            pts(h[i] > 0, 5.0, "MACD above signal", "MACD below signal"), pts(h[i] > h[i - 1], 2.0, "MACD strengthening", "MACD weakening"),
            pts(div != Analysis.Divergence.BEARISH, 2.0, "no bearish divergence", "bearish RSI divergence"))

        val vr = if (a.volAvg20[i] > 0) a.volume[i] / a.volAvg20[i] else 0.0
        var up = 0.0; var tot = 0.0; for (j in i - 19..i) { tot += a.volume[j]; if (a.close[j] > a.close[j - 1]) up += a.volume[j] }
        val us = if (tot > 0) up / tot else 0.0
        comp("Volume", (if (vr >= 1.5) 8.0 else if (vr >= 1) 5.0 else if (vr >= .7) 2.0 else 0.0) to "volume ${fmt(vr)}x its 20-day average",
            (if (us > .55) 7.0 else if (us > .5) 4.0 else 0.0) to "${fmt(us * 100)}% of 20-day volume on rising days")

        val pv = a.pivotsAt(i); val hs = pv.filter { it.isHigh }.takeLast(2); val ls = pv.filter { !it.isHigh }.takeLast(2)
        val hh = hs.size == 2 && hs[1].price > hs[0].price; val hl = ls.size == 2 && ls[1].price > ls[0].price
        val lastHigh = hs.lastOrNull()?.price
        val broke = lastHigh != null && c > lastHigh && (i - 3..i).any { a.close[it - 1] <= lastHigh && a.close[it] > lastHigh }
        val pull = c > e50 && b.low <= e20 + atr * .5 && c >= e20 && e20 > e50
        comp("Price Structure", pts(hh, 4.0, "higher high", "no higher high"), pts(hl, 4.0, "higher low", "no higher low"),
            (if (broke || pull) 7.0 else 0.0) to if (broke) "recent breakout above ${fmt(lastHigh!!)}" else if (pull) "pullback holding EMA 20" else "no breakout or pullback setup")

        val idxI = ctx.index?.let { x -> x.bars.indexOfLast { it.date <= b.date } } ?: -1
        val regime = ctx.index?.regime(idxI) ?: Regime.UNKNOWN
        comp("Market Regime", (when (regime) { Regime.BULL -> 10.0; Regime.SIDEWAYS -> 5.0; else -> 0.0 }) to "NEPSE is ${regime.name.lowercase()}")

        val liq = (i - 19..i).sumOf { a.bars[it].turnover ?: (a.bars[it].close * a.bars[it].volume) } / 20
        comp("Liquidity", (if (liq >= 1e7) 10.0 else if (liq >= 5e6) 7.0 else if (liq >= MIN_TURNOVER) 4.0 else 0.0) to "average daily turnover NPR ${fmt(liq / 1e6)} million")

        // Stop: just below nearby support when that is 1-3 ATR away, otherwise 2 ATR.
        val sup = a.supports(i).firstOrNull()?.minus(.25 * atr)
        val stop = if (sup != null && c - sup in atr..3 * atr) sup else c - 2 * atr
        val res = a.resistances(i).filter { it > c + .5 * atr }
        val t1 = res.firstOrNull() ?: (c + 3 * (c - stop))
        val t2 = res.getOrNull(1) ?: maxOf(t1 + atr, c + 4 * (c - stop))
        val rr = if (stop > 0 && c > stop) (t1 - c) / (c - stop) else 0.0
        comp("Risk/Reward", (if (rr >= 3) 10.0 else if (rr >= 2) 7.0 else if (rr >= 1.5) 4.0 else 0.0) to "1 : ${fmt(rr)} to the first target")

        val vNow = b.status == VerifyStatus.CROSS_VERIFIED
        val share = (i - 59..i).count { a.bars[it].status == VerifyStatus.CROSS_VERIFIED } / 60.0
        comp("Data Quality", pts(vNow, 3.0, "latest session verified by both sources", "latest session is ${b.status.name}"),
            2 * share to "${fmt(share * 100)}% of 60 sessions cross-verified")

        val ext = (c - e20) / atr; val run5 = c / a.close[i - 5] - 1
        val weakBreak = broke && (vr < 1 || c < lastHigh!! + .1 * atr || (b.high > b.low && (c - b.low) / (b.high - b.low) < .5))
        val risk = riskLevel(ctx.portfolioDayPct)
        val gates = listOf(
            Gate("Price verified by both sources", vNow || !ctx.requireVerified, b.status.name),
            Gate("NEPSE index verified", ctx.indexVerified || !ctx.requireVerified, if (ctx.indexVerified) "verified" else "not verified"),
            Gate("Data is current", ctx.sessionsBehind == 0, if (ctx.sessionsBehind == 0) "latest session" else "${ctx.sessionsBehind} session(s) old"),
            Gate("Not pre-open", !ctx.preOpen, if (ctx.preOpen) "pre-open data never produces a BUY" else "ok"),
            Gate("Enough history", i + 1 >= MIN_BARS, "${i + 1} sessions, needs $MIN_BARS"),
            Gate("No unexplained price gap", !ctx.unexplainedGap, if (ctx.unexplainedGap) "possible unrecorded rights issue" else "ok"),
            Gate("Risk/reward at least 1:2", rr >= MIN_RR, "1 : ${fmt(rr)}"),
            Gate("Enough liquidity", liq >= MIN_TURNOVER, "NPR ${fmt(liq / 1e6)} million a day"),
            Gate("Market not in a downtrend", regime == Regime.BULL || regime == Regime.SIDEWAYS, regime.name),
            Gate("Portfolio loss limit", risk != RiskLevel.LOCKOUT, risk.label),
            Gate("Not chasing (anti-FOMO)", ext <= 2.5 && run5 <= .15, "${fmt(ext)} ATR above EMA 20, ${fmt(run5 * 100)}% in 5 sessions"),
            Gate("No weak breakout", !weakBreak, if (weakBreak) "breakout lacks volume or a strong close" else "ok"),
        )
        val score = comps.sumOf { it.score }
        val down = a.trend(i) == Trend.DOWN && c < s200
        val decision = if (score < AVOID_SCORE || down) Decision.AVOID else if (score >= BUY_SCORE && gates.all { it.passed }) Decision.BUY else Decision.WAIT
        val failed = gates.filter { !it.passed }
        val summary = when (decision) {
            Decision.BUY -> "Score ${fmt(score)}/100 and every safety check passed."
            Decision.AVOID -> if (down) "Price is in a long-term downtrend." else "Score ${fmt(score)}/100 is below ${fmt(AVOID_SCORE)}."
            Decision.WAIT -> if (failed.isEmpty()) "Score ${fmt(score)}/100 is below the BUY level of ${fmt(BUY_SCORE)}." else "Failed checks: " + failed.joinToString("; ") { "${it.name} (${it.detail})" } + "."
        }
        return ScanResult(decision, score, comps, gates, minOf(c, maxOf(e20, c - .5 * atr)), c + .25 * atr, stop, t1, t2, rr,
            size(c, stop, liq / c, ctx), (a.resistances(i).firstOrNull() ?: lastHigh)?.let { "Close above ${fmt(it)} on at least 1.5x average volume." } ?: "No confirmed resistance nearby.",
            "Hold the ${fmt(e20 - .5 * atr)} to ${fmt(e20 + .5 * atr)} area around EMA 20, then close higher.",
            if (broke) (if (weakBreak) "High: " else "Moderate: ") + "a close back below ${fmt(lastHigh!!)} would mean the breakout failed." else "No active breakout.", regime, summary)
    }

    /** Whole 10-share lots, limited by risk, allocation, cash and 5% of average daily volume. */
    fun size(entry: Double, stop: Double, avgShares: Double, ctx: ScanContext): PositionSize? {
        if (ctx.capital <= 0 || entry <= stop) return null
        val limits = listOf("risk per trade" to ctx.capital * ctx.riskPct / 100 / (entry - stop), "maximum allocation" to ctx.capital * ctx.maxAllocationPct / 100 / entry,
            "available cash" to maxOf(ctx.cash, 0.0) / (entry * 1.005), "market liquidity" to avgShares * .05)
        val (why, q) = limits.minBy { it.second }
        val n = (floor(q / 10) * 10).toInt()
        return PositionSize(n, n * entry, n * (entry - stop), why)
    }

    /** SELL guidance exists only for shares actually held. */
    fun sellSignal(a: Analysis, i: Int, heldQty: Double, userStop: Double? = null): String? {
        if (heldQty <= 0 || i < 60 || a.atr[i].isNaN()) return null
        val c = a.close[i]
        if (userStop != null && c <= userStop) return "Price closed at or below your stop-loss of ${fmt(userStop)}."
        val trail = (i - 19..i).maxOf { a.close[it] } - 3 * a.atr[i]
        if (c < trail) return "Price closed below the 3-ATR trailing stop of ${fmt(trail)}."
        if (a.trend(i) == Trend.DOWN && a.trend(i - 1) != Trend.DOWN) return "The trend has turned down (price and EMA 20 below EMA 50)."
        return null
    }
}

fun fmt(x: Double): String = if (x.isNaN()) "n/a" else String.format(java.util.Locale.US, "%,.2f", x).removeSuffix(".00")
