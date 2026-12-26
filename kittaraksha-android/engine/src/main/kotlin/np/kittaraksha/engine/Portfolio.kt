package np.kittaraksha.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class CommissionBand(val upTo: Double, val pct: Double)
data class FeeRule(val from: LocalDate, val bands: List<CommissionBand>, val sebonPct: Double, val dpSell: Double, val minCommission: Double)
data class CgtRule(val from: LocalDate, val shortPct: Double, val longPct: Double)
data class Fees(val commission: Double, val sebon: Double, val dp: Double) { val total get() = commission + sebon + dp }

/** Dated Nepal costs for resident individuals. Compiled from published articles; confirm against SEBON/IRD notices. */
data class FeeBook(val fees: List<FeeRule> = DEFAULT_FEES, val cgt: List<CgtRule> = DEFAULT_CGT) {
    fun rule(d: LocalDate) = fees.sortedBy { it.from }.let { r -> r.lastOrNull { it.from <= d } ?: r.first() }
    fun of(amount: Double, d: LocalDate, sell: Boolean): Fees {
        if (amount <= 0) return Fees(0.0, 0.0, 0.0)
        val r = rule(d); val pct = r.bands.sortedBy { it.upTo }.first { amount <= it.upTo }.pct
        return Fees(maxOf(amount * pct / 100, r.minCommission), amount * r.sebonPct / 100, if (sell) r.dpSell else 0.0)
    }
    fun cgtPct(sold: LocalDate, heldDays: Long): Double = cgt.sortedBy { it.from }.let { r -> r.lastOrNull { it.from <= sold } ?: r.first() }.let { if (heldDays > 365) it.longPct else it.shortPct }

    companion object {
        private val INF = Double.POSITIVE_INFINITY
        private fun bands(vararg p: Double) = listOf(50_000.0, 500_000.0, 2_000_000.0, 10_000_000.0, INF).mapIndexed { i, u -> CommissionBand(u, p[i]) }
        val DEFAULT_FEES = listOf(
            FeeRule(LocalDate.of(2020, 12, 1), bands(.40, .37, .34, .30, .27), .015, 25.0, 10.0),
            FeeRule(LocalDate.of(2024, 5, 14), bands(.36, .333, .306, .27, .243), .015, 25.0, 10.0))
        val DEFAULT_CGT = listOf(CgtRule(LocalDate.of(2021, 7, 16), 7.5, 5.0), CgtRule(LocalDate.of(2026, 7, 17), 10.0, 7.5), CgtRule(LocalDate.of(2026, 9, 22), 5.0, 3.75))
    }
}

enum class TxnType { BUY, SELL, BONUS, RIGHT, DEPOSIT, WITHDRAW, DIVIDEND }
/** For BONUS, [price] is the tax cost per share (usually 100). For cash entries, [price] is the amount and [qty] is 1. */
data class Txn(val id: Long, val account: String, val type: TxnType, val symbol: String, val date: LocalDate, val qty: Double, val price: Double, val note: String = "")

data class Lot(val date: LocalDate, val qty: Double, val unitCost: Double)
data class Holding(val account: String, val symbol: String, val qty: Double, val wac: Double, val lots: List<Lot>) { val cost get() = qty * wac }
data class Realized(val txnId: Long, val account: String, val symbol: String, val date: LocalDate, val qty: Double, val netProceeds: Double, val cost: Double, val tax: Double, val fees: Double) {
    val pnl get() = netProceeds - cost - tax
}
data class Ledger(val holdings: List<Holding>, val realized: List<Realized>, val cash: Map<String, Double>, val feesPaid: Double, val taxPaid: Double, val netDeposits: Double, val errors: List<String>)

object Portfolio {
    /** Cost basis is weighted average; purchase lots are consumed first-in first-out to find each holding period. */
    fun build(txns: List<Txn>, book: FeeBook = FeeBook()): Ledger {
        val lots = LinkedHashMap<Pair<String, String>, ArrayList<Lot>>(); val wac = HashMap<Pair<String, String>, Double>()
        val cash = LinkedHashMap<String, Double>(); val real = ArrayList<Realized>(); val err = ArrayList<String>()
        var fees = 0.0; var tax = 0.0; var dep = 0.0
        for (t in txns.sortedWith(compareBy({ it.date }, { it.id }))) {
            val k = t.account to t.symbol
            fun addCash(x: Double) { cash[t.account] = (cash[t.account] ?: 0.0) + x }
            fun add(unit: Double) {
                val l = lots.getOrPut(k) { ArrayList() }; val q = l.sumOf { it.qty }
                wac[k] = (q * (wac[k] ?: 0.0) + t.qty * unit) / (q + t.qty); l += Lot(t.date, t.qty, unit)
            }
            if (t.qty <= 0 || t.price < 0 || !t.qty.isFinite() || !t.price.isFinite()) { err += "Entry ${t.id}: quantity or price is not valid"; continue }
            when (t.type) {
                TxnType.BUY -> { val amt = t.qty * t.price; val f = book.of(amt, t.date, false); fees += f.total; add((amt + f.total) / t.qty); addCash(-amt - f.total) }
                TxnType.RIGHT -> { add(t.price); addCash(-t.qty * t.price) }
                TxnType.BONUS -> add(t.price)
                TxnType.DEPOSIT -> { addCash(t.price); dep += t.price }
                TxnType.WITHDRAW -> { addCash(-t.price); dep -= t.price }
                TxnType.DIVIDEND -> addCash(t.price)
                TxnType.SELL -> {
                    val l = lots[k]; val have = l?.sumOf { it.qty } ?: 0.0
                    if (l == null || t.qty > have + 1e-9) { err += "Entry ${t.id}: selling ${fmt(t.qty)} ${t.symbol} but only ${fmt(have)} held on ${t.date}"; continue }
                    val amt = t.qty * t.price; val f = book.of(amt, t.date, true); val net = amt - f.total; val w = wac.getValue(k)
                    val gain = net / t.qty - w
                    var left = t.qty; var due = 0.0
                    while (left > 1e-9) {
                        val x = l[0]; val q = minOf(left, x.qty)
                        if (gain > 0) due += q * gain * book.cgtPct(t.date, ChronoUnit.DAYS.between(x.date, t.date)) / 100
                        if (q >= x.qty - 1e-9) l.removeAt(0) else l[0] = x.copy(qty = x.qty - q)
                        left -= q
                    }
                    fees += f.total; tax += due; addCash(net - due)
                    real += Realized(t.id, t.account, t.symbol, t.date, t.qty, net, t.qty * w, due, f.total)
                    if (l.isEmpty()) { lots.remove(k); wac.remove(k) }
                }
            }
        }
        return Ledger(lots.map { (k, l) -> Holding(k.first, k.second, l.sumOf { it.qty }, wac.getValue(k), l.toList()) }, real, cash, fees, tax, dep, err)
    }

    data class Valuation(val marketValue: Double, val cost: Double, val cash: Double, val unrealized: Double, val realized: Double, val dayChange: Double, val missingPrices: List<String>) {
        val capital get() = marketValue + cash
        val dayPct get() = (capital - dayChange).let { if (it > 0) dayChange / it * 100 else 0.0 }
    }
    /** [prices] maps symbol to (latest close, previous close). A missing price is listed, never treated as zero. */
    fun value(l: Ledger, prices: Map<String, Pair<Double, Double>>): Valuation {
        var mv = 0.0; var cost = 0.0; var day = 0.0; val miss = ArrayList<String>()
        for (h in l.holdings) { val p = prices[h.symbol]; if (p == null) { miss += h.symbol; continue }; mv += h.qty * p.first; cost += h.cost; day += h.qty * (p.first - p.second) }
        return Valuation(mv, cost, l.cash.values.sum(), mv - cost, l.realized.sumOf { it.pnl }, day, miss.distinct())
    }
    fun maxDrawdownPct(equity: List<Double>): Double { var peak = 0.0; var dd = 0.0; for (e in equity) { peak = maxOf(peak, e); if (peak > 0) dd = maxOf(dd, (peak - e) / peak * 100) }; return dd }

    private const val HEAD = "account,type,symbol,date,qty,price,note"
    fun toCsv(t: List<Txn>) = (listOf(HEAD) + t.map { x -> listOf(x.account, x.type.name, x.symbol, x.date.toString(), x.qty.toString(), x.price.toString(), x.note).joinToString(",") { "\"" + it.replace("\"", "\"\"").replace('\n', ' ') + "\"" } }).joinToString("\n")
    /** All-or-nothing: one bad row rejects the whole file and says which row. */
    fun fromCsv(s: String): List<Txn> = Providers.table(s, *HEAD.split(',').toTypedArray()).mapIndexed { i, r ->
        try { Txn(0, r["account"]!!.ifBlank { "Main" }, TxnType.valueOf(r["type"]!!.uppercase()), r["symbol"]!!.uppercase(), LocalDate.parse(r["date"]), r["qty"]!!.toDouble(), r["price"]!!.toDouble(), r["note"]!!).also { require(it.qty > 0 && it.price >= 0) } }
        catch (e: Exception) { throw ProviderFormatException("Row ${i + 2} could not be read. Nothing was imported.") }
    }
}

data class TradeStats(val trades: Int, val winRate: Double, val profitFactor: Double?, val avgWin: Double, val avgLoss: Double, val expectancy: Double, val total: Double) {
    companion object {
        /** Profit factor is null (not infinity) when there are no losing trades. */
        fun of(p: List<Double>): TradeStats { val w = p.filter { it > 0 }; val l = p.filter { it <= 0 }; val gl = -l.sum()
            return TradeStats(p.size, if (p.isEmpty()) 0.0 else w.size * 100.0 / p.size, if (gl > 0) w.sum() / gl else null, if (w.isEmpty()) 0.0 else w.average(), if (l.isEmpty()) 0.0 else l.average(), if (p.isEmpty()) 0.0 else p.average(), p.sum()) }
    }
}

object Allocation {
    data class Plan(val symbol: String, val entry: Double, val stop: Double, val weightPct: Double, val sector: String = "")
    data class Row(val symbol: String, val qty: Int, val cost: Double, val risk: Double)
    data class Result(val rows: List<Row>, val cashLeft: Double, val totalRiskPct: Double, val warnings: List<String>)
    fun simulate(capital: Double, plans: List<Plan>, book: FeeBook, on: LocalDate, maxSectorPct: Double = 40.0): Result {
        val rows = plans.map { p -> val budget = capital * p.weightPct / 100; var q = (budget / p.entry / 10).toInt() * 10
            while (q > 0 && q * p.entry + book.of(q * p.entry, on, false).total > budget) q -= 10
            val amt = q * p.entry; Row(p.symbol, q, amt + book.of(amt, on, false).total, q * maxOf(p.entry - p.stop, 0.0)) }
        val warn = ArrayList<String>(); val w = plans.sumOf { it.weightPct }; val risk = if (capital > 0) rows.sumOf { it.risk } / capital * 100 else 0.0
        if (w > 100) warn += "Weights add up to ${fmt(w)}%, more than your capital."
        if (risk > 5) warn += "If every stop is hit you would lose ${fmt(risk)}% of capital."
        plans.filter { it.weightPct > 20 }.forEach { warn += "${it.symbol} is ${fmt(it.weightPct)}% of capital; 20% is the usual limit." }
        plans.filter { it.sector.isNotBlank() }.groupBy { it.sector }.forEach { (s, l) -> if (l.sumOf { it.weightPct } > maxSectorPct) warn += "$s is ${fmt(l.sumOf { it.weightPct })}% of capital." }
        plans.filter { it.stop >= it.entry }.forEach { warn += "${it.symbol}: the stop must be below the entry." }
        return Result(rows, capital - rows.sumOf { it.cost }, risk, warn)
    }
}
