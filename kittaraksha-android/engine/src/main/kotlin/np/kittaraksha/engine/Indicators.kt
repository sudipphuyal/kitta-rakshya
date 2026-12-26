package np.kittaraksha.engine

import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/** Pure indicator formulas. Values are NaN until enough history exists; nothing looks ahead. */
object Indicators {
    fun sma(x: DoubleArray, n: Int): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        for (i in n - 1 until x.size) { var s = 0.0; for (j in i - n + 1..i) s += x[j]; out[i] = s / n }
        return out
    }

    /** EMA seeded with the simple average of the first [n] valid values. */
    fun ema(x: DoubleArray, n: Int): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        val first = x.indexOfFirst { !it.isNaN() }
        if (first < 0 || first + n > x.size) return out
        val k = 2.0 / (n + 1)
        var v = 0.0; for (i in first until first + n) v += x[i]; v /= n
        out[first + n - 1] = v
        for (i in first + n until x.size) { v += k * (x[i] - v); out[i] = v }
        return out
    }

    /** Wilder RSI. */
    fun rsi(x: DoubleArray, n: Int = 14): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        if (x.size <= n) return out
        var g = 0.0; var l = 0.0
        for (i in 1..n) { val d = x[i] - x[i - 1]; if (d > 0) g += d else l -= d }
        g /= n; l /= n
        fun v() = if (g == 0.0 && l == 0.0) 50.0 else if (l == 0.0) 100.0 else 100 - 100 / (1 + g / l)
        out[n] = v()
        for (i in n + 1 until x.size) {
            val d = x[i] - x[i - 1]
            g = (g * (n - 1) + maxOf(d, 0.0)) / n; l = (l * (n - 1) + maxOf(-d, 0.0)) / n
            out[i] = v()
        }
        return out
    }

    data class Macd(val line: DoubleArray, val signal: DoubleArray, val hist: DoubleArray)
    fun macd(x: DoubleArray, fast: Int = 12, slow: Int = 26, sig: Int = 9): Macd {
        val f = ema(x, fast); val s = ema(x, slow)
        val line = DoubleArray(x.size) { f[it] - s[it] }
        val signal = ema(line, sig)
        return Macd(line, signal, DoubleArray(x.size) { line[it] - signal[it] })
    }

    data class Bands(val mid: DoubleArray, val upper: DoubleArray, val lower: DoubleArray)
    /** Bollinger Bands using the population standard deviation. */
    fun bollinger(x: DoubleArray, n: Int = 20, k: Double = 2.0): Bands {
        val m = sma(x, n); val u = m.copyOf(); val l = m.copyOf()
        for (i in n - 1 until x.size) {
            var s = 0.0; for (j in i - n + 1..i) s += (x[j] - m[i]) * (x[j] - m[i])
            val sd = sqrt(s / n); u[i] = m[i] + k * sd; l[i] = m[i] - k * sd
        }
        return Bands(m, u, l)
    }

    /** Wilder ATR. */
    fun atr(b: List<Bar>, n: Int = 14): DoubleArray {
        val out = DoubleArray(b.size) { Double.NaN }
        if (b.size <= n) return out
        fun tr(i: Int) = maxOf(b[i].high - b[i].low, abs(b[i].high - b[i - 1].close), abs(b[i].low - b[i - 1].close))
        var v = 0.0; for (i in 1..n) v += tr(i); v /= n; out[n] = v
        for (i in n + 1 until b.size) { v = (v * (n - 1) + tr(i)) / n; out[i] = v }
        return out
    }

    /** Annualised volatility (%) of daily log returns, 230 sessions a year (NEPSE's recent average). */
    fun volatility(x: DoubleArray, n: Int = 20): DoubleArray {
        val out = DoubleArray(x.size) { Double.NaN }
        for (i in n until x.size) {
            val r = DoubleArray(n) { ln(x[i - it] / x[i - it - 1]) }
            val m = r.average(); out[i] = sqrt(r.sumOf { (it - m) * (it - m) } / (n - 1)) * sqrt(230.0) * 100
        }
        return out
    }

    enum class Period { DAILY, WEEKLY, MONTHLY }
    /** Weeks run Sunday-Saturday so both the old and new NEPSE weeks stay whole. The last bar may be partial. */
    fun resample(b: List<Bar>, p: Period): List<Bar> {
        if (p == Period.DAILY) return b
        fun key(d: LocalDate) = if (p == Period.WEEKLY) d.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)) else d.withDayOfMonth(1)
        return b.groupBy { key(it.date) }.toSortedMap().values.map { g ->
            Bar(g.last().date, g.first().open, g.maxOf { it.high }, g.minOf { it.low }, g.last().close, g.sumOf { it.volume },
                if (g.any { it.turnover == null }) null else g.sumOf { it.turnover!! }, g.last().status)
        }
    }

    data class FibLevels(val from: Double, val to: Double, val retracements: Map<Double, Double>, val extensions: Map<Double, Double>)
    fun fibonacci(from: Double, to: Double): FibLevels {
        val r = to - from
        return FibLevels(from, to, listOf(.236, .382, .5, .618, .786).associateWith { to - r * it },
            listOf(1.272, 1.618, 2.0).associateWith { from + r * it })
    }
}

/** A swing high/low at [index], only knowable from [confirmedAt] onwards. */
data class Pivot(val index: Int, val confirmedAt: Int, val price: Double, val isHigh: Boolean)

fun findPivots(b: List<Bar>, k: Int = 3): List<Pivot> {
    val out = ArrayList<Pivot>()
    for (i in k until b.size - k) {
        if ((1..k).all { b[i].high > b[i - it].high && b[i].high >= b[i + it].high }) out += Pivot(i, i + k, b[i].high, true)
        if ((1..k).all { b[i].low < b[i - it].low && b[i].low <= b[i + it].low }) out += Pivot(i, i + k, b[i].low, false)
    }
    return out
}

/** Every indicator for one series, computed once. Entry i depends only on bars 0..i. */
class Analysis(val bars: List<Bar>) {
    init { require(bars.zipWithNext().all { (a, b) -> a.date < b.date }) { "Bars must be in date order without duplicates" } }
    val close = DoubleArray(bars.size) { bars[it].close }
    val volume = DoubleArray(bars.size) { bars[it].volume }
    val ema20 = Indicators.ema(close, 20)
    val ema50 = Indicators.ema(close, 50)
    val sma200 = Indicators.sma(close, 200)
    val rsi = Indicators.rsi(close)
    val macd = Indicators.macd(close)
    val boll = Indicators.bollinger(close)
    val atr = Indicators.atr(bars)
    val volatility = Indicators.volatility(close)
    val volAvg20 = Indicators.sma(volume, 20)
    val pivots = findPivots(bars)

    fun pivotsAt(i: Int, lookback: Int = 120) = pivots.filter { it.confirmedAt <= i && it.index >= i - lookback }

    fun trend(i: Int): Trend = when {
        i < 0 || ema20[i].isNaN() || ema50[i].isNaN() -> Trend.UNKNOWN
        close[i] > ema50[i] && ema20[i] > ema50[i] -> Trend.UP
        close[i] < ema50[i] && ema20[i] < ema50[i] -> Trend.DOWN
        else -> Trend.SIDEWAYS
    }

    fun regime(i: Int): Regime = when {
        i < 0 || i >= bars.size || sma200[i].isNaN() -> Regime.UNKNOWN
        close[i] > sma200[i] && trend(i) == Trend.UP -> Regime.BULL
        close[i] < sma200[i] && trend(i) == Trend.DOWN -> Regime.BEAR
        else -> Regime.SIDEWAYS
    }

    fun resistances(i: Int) = levels(i).filter { it > close[i] }.sorted()
    fun supports(i: Int) = levels(i).filter { it < close[i] }.sortedDescending()
    /** Confirmed swings within half an ATR of each other are merged into one level. */
    private fun levels(i: Int): List<Double> {
        if (atr[i].isNaN()) return emptyList()
        val out = ArrayList<MutableList<Double>>()
        for (p in pivotsAt(i).map { it.price }.sorted()) {
            val g = out.lastOrNull(); if (g != null && p - g.average() <= atr[i] * 0.5) g += p else out += mutableListOf(p)
        }
        return out.map { it.average() }
    }

    enum class Divergence { BULLISH, BEARISH, NONE }
    fun divergence(i: Int): Divergence {
        val p = pivotsAt(i, 60)
        val h = p.filter { it.isHigh }.takeLast(2); val l = p.filter { !it.isHigh }.takeLast(2)
        fun r(x: Pivot) = rsi[x.index]
        if (h.size == 2 && i - h[1].index <= 15 && h[1].price > h[0].price && r(h[1]) < r(h[0]) - 1) return Divergence.BEARISH
        if (l.size == 2 && i - l[1].index <= 15 && l[1].price < l[0].price && r(l[1]) > r(l[0]) + 1) return Divergence.BULLISH
        return Divergence.NONE
    }

    fun fib(i: Int): Indicators.FibLevels? {
        val p = pivotsAt(i); val h = p.lastOrNull { it.isHigh } ?: return null; val l = p.lastOrNull { !it.isHigh } ?: return null
        return if (l.index < h.index) Indicators.fibonacci(l.price, h.price) else Indicators.fibonacci(h.price, l.price)
    }
}
