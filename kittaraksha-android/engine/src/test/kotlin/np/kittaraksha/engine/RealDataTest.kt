package np.kittaraksha.engine
import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.math.abs
import kotlin.test.*
/** Runs the real pipeline on provider snapshots. Set KR_PROVIDERS to the folder that contains karki/ and nadin/. */
class RealDataTest {
    companion object {
        val root = System.getenv("KR_PROVIDERS")?.let(::File)?.takeIf { it.isDirectory }
        val counts = sortedMapOf<VerifyStatus, Int>()
        val data: Map<String, List<Bar>> by lazy {
            val obs = HashMap<String, HashMap<java.time.LocalDate, ArrayList<Observation>>>()
            fun put(o: Observation) { if (o.bar.date >= d("2024-06-01")) obs.getOrPut(o.symbol) { HashMap() }.getOrPut(o.bar.date) { ArrayList() } += o }
            for (y in 2024..2026) File(root, "karki/data/daily/$y").listFiles()!!.forEach { f -> Providers.karki(f.readText(), d(f.name.take(10))).forEach(::put) }
            File(root, "nadin/data/stock/unadjusted").listFiles()!!.forEach { f -> Providers.nadin(f.readText()).forEach(::put) }
            obs.mapValues { (s, m) -> m.toSortedMap().mapNotNull { (day, o) -> val r = Reconciler.reconcile(s, day, o, calendar = NepseCalendar()); counts.merge(r.status, 1, Int::plus); Reconciler.merge(null, r) } }
        }
        val index: List<Bar> by lazy { val k = Providers.karkiIndex(File(root, "karki/data/indices/nepse.csv").readText()).groupBy { it.bar.date }
            Providers.nadin(File(root, "nadin/data/index/unadjusted/NEPSE_unadjusted.csv").readText(), isIndex = true).filter { it.bar.date >= d("2023-06-01") }.mapNotNull { o -> Reconciler.merge(null, Reconciler.reconcile("NEPSE", o.bar.date, k[o.bar.date].orEmpty() + o, true)) } }
    }
    @BeforeTest fun need() = assumeTrue("KR_PROVIDERS not set", root != null)
    @Test fun reconciliationAtScale() { val n = data.values.sumOf { it.size }; println("REAL reconciled records: $n usable, statuses $counts"); assertTrue(n > 150_000); assertTrue(counts[VerifyStatus.CROSS_VERIFIED]!! > n * .95)
        println("REAL index statuses: " + index.groupingBy { it.status }.eachCount() + ", latest ${index.last()}"); assertEquals(VerifyStatus.CROSS_VERIFIED, index.last().status) }
    @Test fun scannerAndBacktestOnRealPrices() {
        val eq = data.filter { (s, b) -> b.size >= 260 && s.none { it.isDigit() } }; val ix = Analysis(index); val last = index.last().date
        val res = eq.filter { it.value.last().date == last }.mapNotNull { (s, b) -> Analysis(b).let { a -> Scanner.evaluate(a, b.lastIndex, ScanContext(ix, true, 0))?.let { s to it } } }
        println("REAL scan of $last: ${res.groupingBy { it.second.decision }.eachCount()} of ${res.size}; top " + res.sortedByDescending { it.second.score }.take(5).map { "${it.first} ${fmt(it.second.score)} ${it.second.decision}" })
        // Index history before 7 Oct 2026 has one source only, so verification cannot be required across the whole period.
        val t = System.currentTimeMillis(); val cfg = BacktestConfig(requireVerified = false); val r = Backtester.run(eq, index, cfg, from = d("2025-06-01"))
        println("REAL backtest ${eq.size} symbols in ${System.currentTimeMillis() - t} ms: trades ${r.stats.trades}, win ${fmt(r.stats.winRate)}%, PF ${r.stats.profitFactor?.let(::fmt)}, return ${fmt(r.totalReturnPct)}%, CAGR ${fmt(r.cagrPct)}%, max drawdown ${fmt(r.maxDrawdownPct)}%, NEPSE ${fmt(r.benchmarkPct)}%")
        val names = eq.keys.take(60); val sub = eq.filterKeys { it in names }
        assertEquals(Backtester.run(sub, index, cfg, from = d("2026-01-01")), Backtester.run(sub.entries.reversed().associate { it.toPair() }, index, cfg, from = d("2026-01-01")))
        assertTrue(r.trades.all { it.entryDate <= it.exitDate && it.qty % 10 == 0 }); assertEquals(1e6 + r.trades.sumOf { it.pnl }, r.equity.last().second, 1.0)
    }
    /** Truncating the future must not change any trade already closed. */
    @Test fun backtestHasNoFutureLeak() { val eq = data.filter { (s, b) -> b.size >= 260 && s.none { it.isDigit() } }.entries.sortedBy { it.key }.take(80).associate { it.toPair() }; val cut = d("2026-06-30"); val cfg = BacktestConfig(requireVerified = false)
        val full = Backtester.run(eq, index, cfg, from = d("2025-06-01")).trades.filter { it.exitDate < cut }
        val part = Backtester.run(eq.mapValues { (_, b) -> b.filter { it.date <= cut } }.filterValues { it.isNotEmpty() }, index.filter { it.date <= cut }, cfg, from = d("2025-06-01")).trades.filter { it.exitDate < cut }
        println("REAL leak check: ${full.size} trades closed before $cut"); assertEquals(part, full) }
    @Test fun adjustmentMatchesVerifierOnKnownBonus() { fun load(k: String) = Providers.nadin(File(root, "nadin/data/stock/$k/EBL_$k.csv").readText()).map { it.bar }
        val acts = listOf("2026-09-17" to 5.0, "2025-10-10" to 6.0, "2024-09-24" to 10.0, "2023-10-03" to 10.0, "2022-11-29" to 13.0).map { CorporateAction("EBL", d(it.first), it.second) }
        val mine = PriceAdjuster.adjust(load("unadjusted"), acts).associateBy { it.date }; val x = load("adjusted").filter { it.date >= d("2022-01-01") }; val worst = x.maxOf { abs(it.close / mine.getValue(it.date).close - 1) }; println("REAL EBL adjustment, worst difference ${fmt(worst * 100)}% over ${x.size} sessions"); assertTrue(worst < .005) }
    @Test fun fundamentalsParse() { val r = Fundamentals.parse(File(root, "nadin/data/quarterly_reports.csv").readText()); assertTrue(r.size > 7000); val v = Fundamentals.view("NABIL", r, mapOf("NABIL" to 555.0), d("2026-12-26")); println("REAL NABIL ${v.latest?.year} ${v.latest?.quarter} EPS ${v.latest?.eps} P/E ${v.pe?.let(::fmt)} sector ${v.sectorPe?.let(::fmt)}"); assertNotNull(v.pe) }
}
