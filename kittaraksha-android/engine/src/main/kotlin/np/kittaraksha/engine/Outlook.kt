package np.kittaraksha.engine

import java.time.LocalDate
import java.time.ZonedDateTime

data class Scenario(val name: String, val trigger: String, val path: String)
data class OutlookReport(val asOf: LocalDate, val sessions: List<LocalDate>, val regime: Regime, val trend: Trend, val close: Double, val support: List<Double>, val resistance: List<Double>,
    val expectedRange: Pair<Double, Double>, val scenarios: List<Scenario>, val conditions: List<String>, val risks: List<String>, val freshness: Freshness, val verified: Boolean)

/** Conditional scenarios for the next seven calendar days. No probabilities are given because none can be justified. */
object Outlook {
    fun build(a: Analysis, cal: NepseCalendar, now: ZonedDateTime): OutlookReport? {
        val i = a.bars.lastIndex; if (i < 60 || a.atr[i].isNaN()) return null
        val c = a.close[i]; val atr = a.atr[i]; val s = a.supports(i).take(3); val r = a.resistances(i).take(3)
        val days = cal.sessionsWithin(now.withZoneSameInstant(NepseCalendar.ZONE).toLocalDate()); val span = atr * kotlin.math.sqrt(maxOf(days.size, 1).toDouble())
        val up = r.firstOrNull() ?: (c + atr); val dn = s.firstOrNull() ?: (c - atr); val f = cal.freshness(a.bars[i].date, now)
        val risks = ArrayList<String>()
        if (f != Freshness.EOD) risks += "Prices are ${cal.sessionsBehind(a.bars[i].date, now)} session(s) old, so this outlook is unreliable."
        if (a.bars[i].status != VerifyStatus.CROSS_VERIFIED) risks += "The latest index record is not verified by both sources."
        if (a.volatility[i] > 25) risks += "Volatility is high at ${fmt(a.volatility[i])}% a year."
        if (a.divergence(i) != Analysis.Divergence.NONE) risks += "RSI shows ${a.divergence(i).name.lowercase()} divergence."
        if (days.size < 5) risks += "Only ${days.size} session(s) are expected in the next seven days."
        risks += "Policy news, liquidity changes and unannounced closures are not included."
        return OutlookReport(a.bars[i].date, days, a.regime(i), a.trend(i), c, s, r, c - span to c + span, listOf(
            Scenario("Bullish", "A close above ${fmt(up)} on rising turnover.", "Opens the way to ${fmt(r.getOrNull(1) ?: (up + 1.5 * atr))}. Cancelled by a close back below ${fmt(up)}."),
            Scenario("Neutral", "Closes stay between ${fmt(dn)} and ${fmt(up)}.", "Sideways movement; signals are less reliable."),
            Scenario("Bearish", "A close below ${fmt(dn)}.", "Exposes ${fmt(s.getOrNull(1) ?: (dn - 1.5 * atr))}. Cancelled by a close back above ${fmt(dn)}.")),
            listOf("RSI 14: ${fmt(a.rsi[i])}", "MACD is ${if (a.macd.hist[i] > 0) "above" else "below"} its signal line", "EMA 20: ${fmt(a.ema20[i])}, EMA 50: ${fmt(a.ema50[i])}, SMA 200: ${fmt(a.sma200[i])}", "ATR 14: ${fmt(atr)} points"),
            risks, f, a.bars[i].status == VerifyStatus.CROSS_VERIFIED)
    }
}
