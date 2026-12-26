package np.kittaraksha.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import np.kittaraksha.engine.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")
fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(NepseCalendar.ZONE).format(TIME) + " NPT"
fun today(): LocalDate = LocalDate.now(NepseCalendar.ZONE)

@Composable fun FirstRun(app: App) = Section("Welcome to KittaRaksha") { Text("Protect Your Shares. Trade With Discipline."); Note("The first update downloads about 420 sessions for every share from two public sources and compares them. It uses roughly 15 MB and can take a few minutes. Wi-Fi is recommended."); val busy by app.progress.collectAsState(); Button({ app.syncNow() }, enabled = busy == null) { Text(if (busy == null) "Download market data" else "Downloading") } }

@Composable fun HomeScreen(app: App, s: Snapshot, open: (String) -> Unit, go: (Tab) -> Unit) = Page {
    if (s.index == null) item { FirstRun(app) } else {
        item { IndexCard(s) { go(Tab.MARKET) } }
        item { Section("Capital protection", { Badge2(s.risk.label, if (s.risk == RiskLevel.NORMAL) up else down) }) {
            if (s.valuation.capital > 0) { KV("Portfolio value", npr(s.valuation.capital)); KV("Change this session", "${npr(s.valuation.dayChange)} (${pct(s.valuation.dayPct)})", signed(s.valuation.dayChange)); Note("Caution at -1%, high risk at -1.5%, and new buys are locked at -2%.") } else { Note("Add your holdings to turn on the loss limits."); TextButton({ go(Tab.PORTFOLIO) }) { Text("Add holdings") } } } }
        val sell = s.rows.filter { it.sell != null }
        if (sell.isNotEmpty()) item { Section("Your holdings that need attention") { sell.forEach { r -> StockLine(r) { open("stock:${r.symbol}") }; Note(r.sell!!) } } }
        val buys = s.rows.filter { it.scan?.decision == Decision.BUY }
        item { Section("BUY conditions met", { TextButton({ go(Tab.SCANNER) }) { Text("All shares") } }) { if (buys.isEmpty()) Note(if (s.freshness != Freshness.EOD) "None. Prices are not current, so BUY is blocked." else "None right now. Waiting is a valid decision.") else buys.take(6).forEach { r -> StockLine(r) { open("stock:${r.symbol}") } } } }
        val w = s.rows.filter { it.symbol in s.watch }; item { Section("Watchlist") { if (w.isEmpty()) Note("Open any share and choose Watch to add it here.") else w.forEach { r -> StockLine(r) { open("stock:${r.symbol}") } } } }
        s.lastSync?.let { item { Note("Last update: ${time(it)}. Prices are end-of-day, not live.") } }
    }
}
@Composable fun IndexCard(s: Snapshot, on: () -> Unit) { val a = s.index!!; val b = a.bars.last(); val p = a.close.getOrNull(a.close.size - 2) ?: b.close
    Section("NEPSE index", { StatusBadge(b.status) }) { Row(Modifier.fillMaxWidth().clickable(onClick = on), verticalAlignment = Alignment.Bottom) { Text(fmt(b.close), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold); Spacer(Modifier.width(12.dp)); Text("${if (b.close > p) "+" else ""}${fmt(b.close - p)} (${pct((b.close / p - 1) * 100)})", color = signed(b.close - p)) }
        KV("Session", b.date.toString()); KV("Data", if (s.freshness == Freshness.EOD) "End of day, current" else "Stale: ${s.behind} session(s) behind", if (s.freshness == Freshness.EOD) up else down); KV("Market regime", a.regime(a.bars.lastIndex).name.lowercase().replaceFirstChar { it.uppercase() })
        if (s.freshness != Freshness.EOD) Note("If the market was closed, add the holiday under More, Trading calendar.") } }

@Composable fun ScannerScreen(s: Snapshot, open: (String) -> Unit) { var f by rememberSaveable { mutableStateOf("All") }; var q by rememberSaveable { mutableStateOf("") }; val held = s.ledger.holdings.map { it.symbol }.toSet()
    val list = remember(s, f, q) { s.rows.filter { r -> (q.isBlank() || r.symbol.contains(q.trim(), true) || r.name.contains(q.trim(), true)) && when (f) { "All" -> r.scan != null || q.isNotBlank(); "Held" -> r.symbol in held; "SELL" -> r.sell != null; "Watchlist" -> r.symbol in s.watch; else -> r.scan?.decision?.name == f } } }
    Page { item { Field("Search by symbol or company", q, { q = it }) }; item { Chips(listOf("All", "BUY", "WAIT", "AVOID", "Held", "SELL", "Watchlist"), f) { f = it } }; item { Note("${list.size} shares. SELL appears only for shares you hold. Pre-open data is never used.") }
        items(list, key = { it.symbol }) { r -> StockLine(r) { open("stock:${r.symbol}") }; HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) } } }

@Composable fun StockScreen(app: App, s: Snapshot, sym: String, open: (String) -> Unit) { val r = s.bySymbol[sym] ?: return Page { item { Note("No data is stored for $sym.") } }
    var view by rememberSaveable { mutableStateOf("Decision") }; var period by rememberSaveable { mutableStateOf("6M") }; var bar by rememberSaveable { mutableStateOf("Daily") }
    val a = remember(r, bar) { if (bar == "Daily") r.analysis else Analysis(Indicators.resample(r.analysis.bars, if (bar == "Weekly") Indicators.Period.WEEKLY else Indicators.Period.MONTHLY)) }; val i = a.bars.lastIndex
    Page {
        item { Text(r.name, style = MaterialTheme.typography.titleMedium); Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Text(npr(r.last.close), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold); Text(pct(r.changePct), color = signed(r.changePct)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { StatusBadge(r.last.status); Note("${r.last.date}, ${r.sector}") } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { val w = sym in s.watch; OutlinedButton({ app.edit { if (w) it.exec("DELETE FROM watchlist WHERE symbol=?", sym) else it.put("watchlist", "symbol" to sym) } }) { Text(if (w) "Unwatch" else "Watch") }; OutlinedButton({ open("alerts:Alerts for $sym") }) { Text("Alert") }; OutlinedButton({ open("paper:Paper trade $sym") }) { Text("Paper trade") } } }
        item { Section("Price") { Chips(listOf("1D", "1W", "1M", "6M", "1Y", "ALL"), period) { period = it }; Chips(listOf("Daily", "Weekly", "Monthly"), bar) { bar = it }
            if (period == "1D") Note("Unavailable. No approved free source supplies prices within the day. The latest session is O ${fmt(r.last.open)}, H ${fmt(r.last.high)}, L ${fmt(r.last.low)}, C ${fmt(r.last.close)}.")
            else { val days = when (period) { "1W" -> 7L; "1M" -> 31L; "6M" -> 183L; "1Y" -> 366L; else -> 99999L }; val from = a.bars.last().date.minusDays(days); PriceChart(a, a.bars.count { it.date > from }, levels = (a.supports(i).take(2) + a.resistances(i).take(2))); Note("Adjusted for bonus shares. ALL covers the ${r.raw.size} sessions stored on this phone.") } } }
        item { Chips(listOf("Decision", "Technical", "Smart money", "Fundamental", "Data"), view) { view = it } }
        when (view) {
            "Decision" -> { r.sell?.let { item { Section("You hold this share", { Badge2("SELL", down) }) { Text(it) } } }
                val d = r.scan; if (d == null) item { Note(if (r.sector in App.NOT_SCORED) "Debentures and promoter shares are not scored." else "At least 60 sessions are needed for a score.") } else {
                    item { Section("${d.score.toInt()} out of 100", { DecisionBadge(d.decision) }) { Text(d.summary); KV("Entry zone", "${fmt(d.entryLow)} to ${fmt(d.entryHigh)}"); KV("Stop-loss", fmt(d.stop), down); KV("Targets", "${fmt(d.target1)}, ${fmt(d.target2)}", up); KV("Risk/reward", "1 : ${fmt(d.riskReward)}")
                        d.size?.let { KV("Position size", if (it.quantity == 0) "0: limited by ${it.limitedBy}" else "${it.quantity} shares, ${npr(it.cost)}"); if (it.quantity > 0) KV("Loss if stopped", npr(it.riskAmount)) } ?: Note("Add your capital in Portfolio to see a position size."); Note("These rules lost money in our 2025-26 test. Treat a BUY as a checklist result, not advice.") } }
                    item { Section("Safety checks") { d.gates.forEach { g -> KV((if (g.passed) "Pass: " else "Blocked: ") + g.name, g.detail, if (g.passed) up else down) } } }
                    item { Section("Score breakdown") { d.components.forEach { c -> KV(c.name, "${fmt(c.score)} / ${c.max}"); LinearProgressIndicator({ (c.score / c.max).toFloat() }, Modifier.fillMaxWidth()); Note(c.why) } } }
                    item { Section("What to watch for") { Text("Breakout", fontWeight = FontWeight.Medium); Note(d.breakout); Text("Pullback", fontWeight = FontWeight.Medium); Note(d.pullback); Text("False breakout risk", fontWeight = FontWeight.Medium); Note(d.falseBreakout) } } } }
            "Technical" -> item { TechnicalCard(a, bar) }
            "Smart money" -> item { val m = remember(a) { Smc.analyze(a.bars) }; Section("Price action and smart money") { Note("Information only. This never changes the score or decision."); KV("Structure", m.bias.name.lowercase()); KV("Position", m.location); if (m.rangeLow != null && m.rangeHigh != null) KV("Range", "${fmt(m.rangeLow!!)} to ${fmt(m.rangeHigh!!)}")
                m.developing.forEach { Note("Developing: $it", MaterialTheme.colorScheme.primary) }; Text("Confirmed events", fontWeight = FontWeight.Medium); m.events.takeLast(12).reversed().forEach { e -> KV(e.type.label, "${fmt(e.low)}${if (e.high != e.low) " to " + fmt(e.high) else ""}, ${a.bars[e.confirmedAt].date}") }
                val z = m.zones.filter { it.active }.takeLast(6).reversed(); if (z.isNotEmpty()) { Text("Zones still active", fontWeight = FontWeight.Medium); z.forEach { KV(it.event.type.label, "${fmt(it.event.low)} to ${fmt(it.event.high)}") } } } }
            "Fundamental" -> item { FundamentalCard(app, s, sym) }
            else -> item { DataCard(app, sym) }
        }
    } }
@Composable fun TechnicalCard(a: Analysis, label: String) { val i = a.bars.lastIndex; Section("$label indicators") { KV("Trend", a.trend(i).name.lowercase()); KV("Regime", a.regime(i).name.lowercase()); KV("EMA 20 / EMA 50", "${fmt(a.ema20[i])} / ${fmt(a.ema50[i])}"); KV("SMA 200", fmt(a.sma200[i])); KV("RSI 14", fmt(a.rsi[i])); KV("RSI divergence", a.divergence(i).name.lowercase()); KV("MACD line / signal", "${fmt(a.macd.line[i])} / ${fmt(a.macd.signal[i])}")
    KV("Bollinger bands", "${fmt(a.boll.lower[i])} to ${fmt(a.boll.upper[i])}"); KV("ATR 14", fmt(a.atr[i])); if (label == "Daily") KV("Volatility, yearly", fmt(a.volatility[i]) + "%"); if (a.volAvg20[i] > 0) KV("Volume vs 20-bar average", fmt(a.volume[i] / a.volAvg20[i]) + "x"); KV("Support", a.supports(i).take(3).joinToString { fmt(it) }.ifEmpty { "none" }); KV("Resistance", a.resistances(i).take(3).joinToString { fmt(it) }.ifEmpty { "none" })
    a.fib(i)?.let { f -> Text("Fibonacci, ${fmt(f.from)} to ${fmt(f.to)}", fontWeight = FontWeight.Medium); f.retracements.forEach { (k, v) -> KV("Retracement ${fmt(k * 100)}%", fmt(v)) }; f.extensions.forEach { (k, v) -> KV("Extension ${fmt(k * 100)}%", fmt(v)) } }; Note("n/a means there is not enough history yet.") } }
@Composable fun FundamentalCard(app: App, s: Snapshot, sym: String) { val v by produceState<FundamentalView?>(null, sym, s.revision) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Fundamentals.view(sym, app.reports(), s.rows.associate { it.symbol to it.last.close }, today()) } }
    val div = remember(sym) { app.db.q("SELECT book_close,bonus,cash FROM actions WHERE symbol=? ORDER BY book_close DESC LIMIT 6", sym) { Triple(it.getString(0), it.getDouble(1), it.getDouble(2)) } }
    fun n(x: Double?, suf: String = "") = x?.let { fmt(it) + suf } ?: "Not reported"
    val f = v; val x = f?.latest; Section("Fundamentals", { f?.let { Badge2(when (it.state) { FigureState.REPORTED -> "One source"; FigureState.OUTDATED -> "Outdated"; FigureState.ESTIMATED -> "Estimated"; FigureState.UNAVAILABLE -> "Unavailable" }, if (it.state == FigureState.REPORTED) MaterialTheme.colorScheme.primary else down) } }) {
        if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else if (x == null) Note("No report is available for this security.") else { KV("Report", "${x.year} ${x.quarter.uppercase()}"); KV("Published", x.published?.toString() ?: "Date unknown"); KV("EPS", n(x.eps)); KV("P/E", n(f.pe) + (f.sectorPe?.let { "  (sector ${fmt(it)})" } ?: "")); KV("Book value per share", n(x.bvps)); KV("P/B", n(f.pb) + (f.sectorPb?.let { "  (sector ${fmt(it)})" } ?: "")); KV("ROE", n(x.roe, "%") + (f.sectorRoe?.let { "  (sector ${fmt(it)}%)" } ?: "")); KV("ROA", n(x.roa, "%")); KV("Revenue", x.revenue?.let(::big) ?: "Not reported"); KV("Net profit", x.netProfit?.let(::big) ?: "Not reported"); KV("Profit growth, year on year", n(f.profitGrowthPct, "%")); KV("EPS growth, year on year", n(f.epsGrowthPct, "%"))
            Text("Quarterly", fontWeight = FontWeight.Medium); f.quarterly.forEach { KV("${it.year} ${it.quarter.uppercase()}", "EPS ${n(it.eps)}, profit ${it.netProfit?.let(::big) ?: "n/a"}") }; Text("Annual (fourth quarter)", fontWeight = FontWeight.Medium); f.annual.forEach { KV(it.year, "EPS ${n(it.eps)}, profit ${it.netProfit?.let(::big) ?: "n/a"}") } }
        if (div.isNotEmpty()) { Text("Dividends", fontWeight = FontWeight.Medium); div.forEach { KV(it.first, "Bonus ${fmt(it.second)}%, cash ${fmt(it.third)}%") } }; Note("Source: Chukul via menaceXnadin; dividends from ShareSansar via SamirWagle. The source does not say whether a report is consolidated or standalone. Sector figures are medians.") } }
@Composable fun DataCard(app: App, sym: String) { val obs = remember(sym) { app.db.q("SELECT date,provider,o,h,l,c,v,at FROM observations WHERE symbol=? ORDER BY date DESC,provider LIMIT 10", sym) { c -> listOf(c.getString(0), Provider.valueOf(c.getString(1)).cluster, (2..6).joinToString { if (c.isNull(it)) "blank" else fmt(c.getDouble(it)) }, time(c.getLong(7))) } }
    val rec = remember(sym) { app.db.q("SELECT date,status,notes FROM recon WHERE symbol=? ORDER BY id DESC LIMIT 10", sym) { Triple(it.getString(0), it.getString(1), it.getString(2)) } }
    Section("What each source reported") { Note("Open, high, low, close, volume, before any adjustment"); obs.forEach { KV("${it[0]} ${it[1]}", it[2]); Note("Received ${it[3]}") }; if (rec.isNotEmpty()) { Text("Reconciliation history", fontWeight = FontWeight.Medium); rec.forEach { KV(it.first, statusText(VerifyStatus.valueOf(it.second))); Note(it.third) } } } }

@Composable fun MarketScreen(app: App, s: Snapshot, open: (String) -> Unit) { var period by rememberSaveable { mutableStateOf("6M") }; Page {
    val a = s.index; if (a == null) { item { FirstRun(app) }; return@Page }
    item { IndexCard(s) {} }
    item { Section("Chart") { Chips(listOf("1W", "1M", "6M", "1Y", "ALL"), period) { period = it }; val d = when (period) { "1W" -> 7L; "1M" -> 31L; "6M" -> 183L; "1Y" -> 366L; else -> 99999L }; val from = a.bars.last().date.minusDays(d); PriceChart(a, a.bars.count { it.date > from }, true, a.supports(a.bars.lastIndex).take(2) + a.resistances(a.bars.lastIndex).take(2)) } }
    item { val c = s.summary.firstOrNull(); val p = s.summary.getOrNull(1); Section("Market summary") { if (c == null) Note("Unavailable. The market page has not been read yet.") else { listOf("Total turnover" to "NPR ", "Traded shares" to "", "Number of transactions" to "", "Scrips traded" to "", "Total market capitalization" to "NPR ", "Float market capitalization" to "NPR ").forEachIndexed { i, (n, u) -> KV(n, u + if (i in listOf(0, 4, 5)) big(c.v[i]) else fmt(c.v[i])); if (p != null) { val ch = c.v[i] - p.v[i]; Note("${if (ch > 0) "+" else ""}${if (i in listOf(0, 4, 5)) (if (ch < 0) "-" else "") + big(kotlin.math.abs(ch)) else fmt(ch)} (${pct(ch / p.v[i] * 100)}) from ${p.date}", signed(ch)) } }
        if (p == null) Note("Comparison starts after the next session is recorded."); Note("Session ${c.date}. Source: ShareSansar. " + if (c.status == "UNAVAILABLE") "The session date could not be confirmed." else "Session confirmed by matching index turnover; other figures come from one source.") } } }
    s.outlook?.let { o -> item { Section("Next seven days") { Note("Based on ${o.asOf}. ${o.sessions.size} trading session(s) expected: ${o.sessions.joinToString { it.dayOfWeek.name.take(3).lowercase().replaceFirstChar(Char::uppercase) + " " + it.dayOfMonth }}"); o.scenarios.forEach { Text(it.name, fontWeight = FontWeight.Medium); Text(it.trigger, style = MaterialTheme.typography.bodyMedium); Note(it.path) }
        KV("Support", o.support.joinToString { fmt(it) }.ifEmpty { "none" }); KV("Resistance", o.resistance.joinToString { fmt(it) }.ifEmpty { "none" }); KV("Usual movement for this period", "${fmt(o.expectedRange.first)} to ${fmt(o.expectedRange.second)}"); o.conditions.forEach { Note(it) }; Text("Risks", fontWeight = FontWeight.Medium); o.risks.forEach { Note(it) }; Note("These are conditions to watch, not a forecast. No probabilities are given.") } } }
    item { Section("Market regime history") { val ch = remember(a) { a.bars.indices.map { a.bars[it].date to a.regime(it) }.fold(ArrayList<Pair<LocalDate, Regime>>()) { l, x -> if (l.lastOrNull()?.second != x.second) l += x; l } }; ch.takeLast(12).reversed().forEach { KV("From ${it.first}", it.second.name.lowercase()) } } }
    item { TechnicalCard(a, "Daily") }
    item { Section("Sectors, latest session") { s.rows.filter { it.last.date == a.bars.last().date && it.sector !in setOf("Debenture", "Promoter", "Unclassified") }.groupBy { it.sector }.mapValues { (_, l) -> l.map { it.changePct }.average() }.entries.sortedByDescending { it.value }.forEach { KV(it.key, pct(it.value), signed(it.value)) }; Note("Simple average of share price changes, not the official sector index.") } }
} }
