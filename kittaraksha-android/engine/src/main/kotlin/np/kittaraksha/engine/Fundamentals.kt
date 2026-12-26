package np.kittaraksha.engine

import java.time.LocalDate

enum class FigureState { REPORTED, OUTDATED, ESTIMATED, UNAVAILABLE }
/** One quarterly report. Every figure is nullable: a missing figure stays missing, never zero. */
data class Report(val symbol: String, val name: String, val sector: String, val year: String, val quarter: String, val eps: Double?, val bvps: Double?, val roe: Double?, val roa: Double?,
    val revenue: Double?, val netProfit: Double?, val dps: Double?, val paidUp: Double?, val npl: Double?, val published: LocalDate?) {
    val order get() = "$year$quarter"
    /** Approximate Gregorian end of the Nepali fiscal quarter. */
    val quarterEnd: LocalDate? get() = year.take(3).toIntOrNull()?.let { y -> val g = 2000 + y - 57
        when (quarter) { "q1" -> LocalDate.of(g, 10, 17); "q2" -> LocalDate.of(g + 1, 1, 14); "q3" -> LocalDate.of(g + 1, 4, 13); "q4" -> LocalDate.of(g + 1, 7, 16); else -> null } }
}
data class FundamentalView(val latest: Report?, val state: FigureState, val pe: Double?, val pb: Double?, val profitGrowthPct: Double?, val epsGrowthPct: Double?, val sectorPe: Double?, val sectorPb: Double?, val sectorRoe: Double?, val quarterly: List<Report>, val annual: List<Report>)

object Fundamentals {
    fun parse(csv: String): List<Report> = Providers.table(csv, "symbol", "sector", "fiscal_year", "quarter", "eps", "net_worth", "net_profit").map { r ->
        fun n(k: String) = r[k]?.toDoubleOrNull()?.takeIf { it.isFinite() }
        Report(r["symbol"]!!, r["stock_name"].orEmpty(), r["sector"]!!, r["fiscal_year"]!!, r["quarter"]!!, n("eps"), n("net_worth"), n("roe"), n("roa"), n("operating_income"), n("net_profit"), n("dps"), n("paidup_capital"), n("npl"),
            r["published_date"]?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() })
    }.filter { it.symbol.isNotBlank() && it.quarter.matches(Regex("q[1-4]")) }

    private fun growth(a: Double?, b: Double?) = if (a == null || b == null || b <= 0) null else (a / b - 1) * 100
    private fun median(x: List<Double>) = if (x.size < 3) null else x.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
    /** P/E is meaningless for a loss, so it is left out rather than shown as negative. */
    fun pe(price: Double?, r: Report?) = if (price != null && (r?.eps ?: 0.0) > 0) price / r!!.eps!! else null
    fun pb(price: Double?, r: Report?) = if (price != null && (r?.bvps ?: 0.0) > 0) price / r!!.bvps!! else null

    /** [asOf] hides reports not yet published; reports with no publication date appear 60 days after the quarter ends. */
    fun view(symbol: String, all: List<Report>, prices: Map<String, Double>, asOf: LocalDate): FundamentalView {
        fun known(r: Report) = (r.published ?: r.quarterEnd?.plusDays(60) ?: LocalDate.MAX) <= asOf
        val latestBy = all.filter(::known).groupBy { it.symbol }.mapValues { (_, l) -> l.sortedBy { it.order } }
        val mine = latestBy[symbol].orEmpty(); val x = mine.lastOrNull()
        val ly = x?.let { c -> mine.lastOrNull { it.quarter == c.quarter && (it.year.take(3).toIntOrNull() ?: 0) == (c.year.take(3).toIntOrNull() ?: 0) - 1 } }
        val peers = latestBy.values.map { it.last() }.filter { x != null && it.sector == x.sector }
        val state = when { x == null -> FigureState.UNAVAILABLE; (x.quarterEnd ?: LocalDate.MIN) < asOf.minusDays(200) -> FigureState.OUTDATED; else -> FigureState.REPORTED }
        return FundamentalView(x, state, pe(prices[symbol], x), pb(prices[symbol], x), growth(x?.netProfit, ly?.netProfit), growth(x?.eps, ly?.eps),
            median(peers.mapNotNull { pe(prices[it.symbol], it) }), median(peers.mapNotNull { pb(prices[it.symbol], it) }), median(peers.mapNotNull { it.roe }), mine.takeLast(8).reversed(), mine.filter { it.quarter == "q4" }.takeLast(5).reversed())
    }
}
