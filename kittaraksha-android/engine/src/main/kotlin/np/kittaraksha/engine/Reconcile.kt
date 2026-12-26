package np.kittaraksha.engine

import java.time.LocalDate
import kotlin.math.abs

enum class Provider(val label: String, val cluster: String) {
    KARKI("srijankarki07/nepse-data", "ShareSansar"),
    NADIN("menaceXnadin/nepse-historical-market-data-csv", "ShareHub"),
    /** Same upstream as KARKI, so it can never count as an independent check. */
    SAMIR("SamirWagle/Nepse-All-Scraper", "ShareSansar"),
}

data class Observation(val provider: Provider, val symbol: String, val bar: Bar, val adjusted: Boolean = false)

data class Reconciled(val symbol: String, val date: LocalDate, val status: VerifyStatus, val candidate: Bar?,
                      val notes: List<String>, val sources: List<Provider>) {
    val usable get() = status == VerifyStatus.CROSS_VERIFIED || status == VerifyStatus.SINGLE_SOURCE_VERIFIED
}

object Reconciler {
    const val STOCK_TOL = 0.05; const val INDEX_TOL = 0.05; const val TURNOVER_TOL = 1.0
    private const val F = 1e-6

    /**
     * Compares every observation for one symbol and date. Values are never averaged, and every conflict is
     * described in [Reconciled.notes]. For the index, high/low/close must match; an opening or turnover
     * difference is recorded as a warning (owner decision, 26 Dec 2026).
     */
    fun reconcile(symbol: String, date: LocalDate, obs: List<Observation>, isIndex: Boolean = false,
                  calendar: NepseCalendar? = null): Reconciled {
        val notes = ArrayList<String>()
        fun result(s: VerifyStatus, b: Bar?, p: List<Provider>) = Reconciled(symbol, date, s, b?.copy(status = s), notes, p)
        if (calendar != null && !calendar.isTradingDay(date)) {
            notes += "$date is not a trading day"; return result(VerifyStatus.QUARANTINED, null, obs.map { it.provider })
        }
        var rejected = false
        val good = ArrayList<Observation>()
        for ((p, list) in obs.groupBy { it.provider }) {
            val distinct = list.distinct()
            val why = when {
                list.any { it.symbol != symbol } -> "symbol does not match"
                list.any { it.bar.date != date } -> "date does not match"
                list.any { it.adjusted } -> "adjusted prices are not accepted"
                distinct.size > 1 -> "duplicate records disagree"
                else -> distinct[0].bar.geometryError()
            }
            if (why != null) { rejected = true; notes += "${p.label}: $why"; continue }
            if (list.size > 1) notes += "${p.label}: ${list.size} identical duplicates collapsed"
            good += distinct[0]
        }
        if (good.isEmpty()) return result(if (rejected) VerifyStatus.QUARANTINED else VerifyStatus.UNAVAILABLE, null, emptyList())
        good.sortBy { it.provider.ordinal }
        val base = good[0]
        // A bad payload from one source is not proof against the other, but it cannot verify it either.
        val other = good.firstOrNull { it.provider.cluster != base.provider.cluster }
            ?: return result(VerifyStatus.SINGLE_SOURCE_VERIFIED, base.bar, listOf(base.provider))
        val conflicts = ArrayList<String>()
        val tol = if (isIndex) INDEX_TOL else STOCK_TOL
        fun price(n: String, a: Double, b: Double, hard: Boolean = true) {
            if (abs(a - b) > tol + F) { val m = "$n differs: $a vs $b"; if (hard) conflicts += m else notes += "Warning: $m" }
        }
        price("open", base.bar.open, other.bar.open, !isIndex)
        price("high", base.bar.high, other.bar.high); price("low", base.bar.low, other.bar.low); price("close", base.bar.close, other.bar.close)
        if (!isIndex && base.bar.volume != other.bar.volume) conflicts += "volume differs: ${base.bar.volume.toLong()} vs ${other.bar.volume.toLong()}"
        val ta = base.bar.turnover; val tb = other.bar.turnover
        if (ta != null && tb != null && abs(ta - tb) > TURNOVER_TOL) { val m = "turnover differs: $ta vs $tb"; if (isIndex) notes += "Warning: $m" else conflicts += m }
        if (!isIndex && (ta == null || tb == null)) notes += "turnover checked by one source only"
        notes += conflicts
        return result(if (conflicts.isEmpty()) VerifyStatus.CROSS_VERIFIED else VerifyStatus.CONFLICT, base.bar, listOf(base.provider, other.provider))
    }

    /**
     * Decides what the main record becomes. A verified record is only replaced by another verified record;
     * invalid, conflicting or missing candidates never overwrite it.
     */
    fun merge(previous: Bar?, r: Reconciled): Bar? = when {
        r.status == VerifyStatus.CROSS_VERIFIED -> r.candidate
        previous?.status == VerifyStatus.CROSS_VERIFIED -> previous
        r.status == VerifyStatus.SINGLE_SOURCE_VERIFIED -> r.candidate
        r.status == VerifyStatus.CONFLICT -> previous?.copy(status = VerifyStatus.CONFLICT) ?: r.candidate
        else -> previous
    }
}
