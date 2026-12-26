package np.kittaraksha.engine

import java.time.LocalDate

/** [bonusPct] 20.0 means 20 bonus shares per 100 held. [rightRatio] 0.5 means one right share per two held. */
data class CorporateAction(val symbol: String, val bookClose: LocalDate, val bonusPct: Double = 0.0,
                           val rightRatio: Double = 0.0, val rightPrice: Double = 100.0, val cashPct: Double = 0.0)

/**
 * Builds a derived, back-adjusted series for indicators. The unadjusted record is never changed.
 * The adjustment applies from the first session on or after book closure. Cash dividends are not adjusted.
 */
object PriceAdjuster {
    fun adjust(raw: List<Bar>, actions: List<CorporateAction>): List<Bar> {
        if (raw.isEmpty() || actions.isEmpty()) return raw
        val factor = DoubleArray(raw.size) { 1.0 }
        for (a in actions.distinctBy { Triple(it.bookClose, it.bonusPct, it.rightRatio) }) {
            val ex = raw.indexOfFirst { it.date >= a.bookClose }
            if (ex <= 0) continue
            val extra = a.bonusPct / 100
            val prev = raw[ex - 1].close
            val f = (prev + a.rightRatio * a.rightPrice) / (1 + extra + a.rightRatio) / prev
            if (f <= 0 || f >= 1) continue
            for (i in 0 until ex) factor[i] *= f
        }
        return raw.mapIndexed { i, b -> val f = factor[i]
            if (f == 1.0) b else b.copy(open = b.open * f, high = b.high * f, low = b.low * f, close = b.close * f, volume = b.volume / f) }
    }

    /** Close-to-open jumps too large for NEPSE's daily limit: usually an unrecorded rights issue. */
    fun unexplainedGaps(adj: List<Bar>, limit: Double = 0.12): List<LocalDate> =
        adj.zipWithNext().filter { (a, b) -> b.open / a.close - 1 < -limit }.map { it.second.date }
}
