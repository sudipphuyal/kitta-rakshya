package np.kittaraksha.engine

enum class SmcType(val label: String) { HH("Higher high"), HL("Higher low"), LH("Lower high"), LL("Lower low"), BOS_UP("Break of structure up"), BOS_DOWN("Break of structure down"),
    MSS_UP("Market structure shift up (CHoCH)"), MSS_DOWN("Market structure shift down (CHoCH)"), SWEEP_HIGH("Liquidity sweep above highs"), SWEEP_LOW("Liquidity sweep below lows"),
    EQUAL_HIGHS("Equal highs"), EQUAL_LOWS("Equal lows"), FVG_UP("Bullish fair value gap"), FVG_DOWN("Bearish fair value gap"), OB_UP("Bullish order block"), OB_DOWN("Bearish order block") }

/** A confirmed event never changes once [confirmedAt] has closed. */
data class SmcEvent(val type: SmcType, val index: Int, val confirmedAt: Int, val low: Double, val high: Double)
data class SmcZone(val event: SmcEvent, val active: Boolean)
data class SmcReport(val events: List<SmcEvent>, val zones: List<SmcZone>, val bias: Trend, val rangeLow: Double?, val rangeHigh: Double?, val location: String, val developing: List<String>)

/** Price-action engine. Information only: it has no path into scanner scores, decisions or risk gates. */
object Smc {
    fun analyze(b: List<Bar>): SmcReport {
        val atr = Indicators.atr(b); val ev = ArrayList<SmcEvent>()
        val byConfirm = findPivots(b).groupBy { it.confirmedAt }
        var hi: Pivot? = null; var lo: Pivot? = null; var hiUsed = true; var loUsed = true; var bias = Trend.UNKNOWN
        var sweptHi = -1; var sweptLo = -1
        for (i in b.indices) {
            val x = b[i]
            // Structure uses only swings confirmed before this bar closed.
            hi?.let { h -> if (!hiUsed && x.close > h.price) {
                ev += SmcEvent(if (bias == Trend.DOWN) SmcType.MSS_UP else SmcType.BOS_UP, i, i, h.price, x.close); hiUsed = true; bias = Trend.UP
                (i - 1 downTo maxOf(0, i - 20)).firstOrNull { b[it].close < b[it].open }?.let { ev += SmcEvent(SmcType.OB_UP, it, i, b[it].low, b[it].high) }
            } else if (!hiUsed && x.high > h.price && x.close < h.price && sweptHi != h.index) { ev += SmcEvent(SmcType.SWEEP_HIGH, i, i, h.price, x.high); sweptHi = h.index } }
            lo?.let { l -> if (!loUsed && x.close < l.price) {
                ev += SmcEvent(if (bias == Trend.UP) SmcType.MSS_DOWN else SmcType.BOS_DOWN, i, i, x.close, l.price); loUsed = true; bias = Trend.DOWN
                (i - 1 downTo maxOf(0, i - 20)).firstOrNull { b[it].close > b[it].open }?.let { ev += SmcEvent(SmcType.OB_DOWN, it, i, b[it].low, b[it].high) }
            } else if (!loUsed && x.low < l.price && x.close > l.price && sweptLo != l.index) { ev += SmcEvent(SmcType.SWEEP_LOW, i, i, x.low, l.price); sweptLo = l.index } }
            if (i >= 2) {
                if (x.low > b[i - 2].high) ev += SmcEvent(SmcType.FVG_UP, i - 1, i, b[i - 2].high, x.low)
                if (x.high < b[i - 2].low) ev += SmcEvent(SmcType.FVG_DOWN, i - 1, i, x.high, b[i - 2].low)
            }
            for (p in byConfirm[i].orEmpty()) {
                val prev = if (p.isHigh) hi else lo; val tol = atr[i].let { if (it.isNaN()) 0.0 else it * .15 }
                if (prev != null) {
                    ev += SmcEvent(if (p.isHigh) (if (p.price > prev.price) SmcType.HH else SmcType.LH) else if (p.price > prev.price) SmcType.HL else SmcType.LL, p.index, i, p.price, p.price)
                    if (kotlin.math.abs(p.price - prev.price) <= tol) ev += SmcEvent(if (p.isHigh) SmcType.EQUAL_HIGHS else SmcType.EQUAL_LOWS, p.index, i, minOf(p.price, prev.price), maxOf(p.price, prev.price))
                }
                // A swing already closed through before confirmation is spent.
                if (p.isHigh) { hi = p; hiUsed = (p.index + 1..i).any { b[it].close > p.price } } else { lo = p; loUsed = (p.index + 1..i).any { b[it].close < p.price } }
            }
        }
        val zones = ev.filter { it.type in ZONES }.map { e -> val after = b.subList(e.confirmedAt + 1, b.size)
            SmcZone(e, if (e.type == SmcType.FVG_UP || e.type == SmcType.OB_UP) after.none { it.close < e.low } else after.none { it.close > e.high }) }
        val rl = lo?.price; val rh = hi?.price
        val loc = if (rl == null || rh == null || rh <= rl || b.isEmpty()) "Range not defined" else { val p = (b.last().close - rl) / (rh - rl)
            if (p > 1) "Above range" else if (p < 0) "Below range" else if (p > .55) "Premium (upper part of range)" else if (p < .45) "Discount (lower part of range)" else "Middle of range" }
        val dev = ArrayList<String>()
        if (b.isNotEmpty()) { val c = b.last().close; val t = atr.last()
            if (!t.isNaN()) { if (!hiUsed && rh != null && c <= rh && rh - c < t) dev += "Within one ATR of breaking ${fmt(rh)}: not confirmed until a close above it."
                if (!loUsed && rl != null && c >= rl && c - rl < t) dev += "Within one ATR of losing ${fmt(rl)}: not confirmed until a close below it." } }
        return SmcReport(ev, zones, bias, rl, rh, loc, dev)
    }
    private val ZONES = setOf(SmcType.FVG_UP, SmcType.FVG_DOWN, SmcType.OB_UP, SmcType.OB_DOWN)
}
