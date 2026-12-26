package np.kittaraksha.app

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import np.kittaraksha.engine.*
import java.io.File
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

data class StockRow(val symbol: String, val name: String, val sector: String, val analysis: Analysis, val raw: List<Bar>, val scan: ScanResult?, val sell: String?) {
    val last get() = raw.last(); val prev get() = raw.getOrNull(raw.size - 2)
    val changePct get() = analysis.close.let { if (it.size > 1) (it.last() / it[it.size - 2] - 1) * 100 else 0.0 }
}
data class Summary(val date: String, val v: List<Double>, val status: String)
data class Snapshot(val loading: Boolean = true, val rows: List<StockRow> = emptyList(), val index: Analysis? = null, val freshness: Freshness = Freshness.UNAVAILABLE, val behind: Int = 999, val outlook: OutlookReport? = null,
    val ledger: Ledger = Portfolio.build(emptyList()), val valuation: Portfolio.Valuation = Portfolio.value(ledger, emptyMap()), val summary: List<Summary> = emptyList(), val lastSync: Long? = null, val watch: Set<String> = emptySet(), val revision: Long = 0) {
    val bySymbol by lazy { rows.associateBy { it.symbol } }
    val risk get() = Scanner.riskLevel(if (valuation.capital > 0) valuation.dayPct else null)
}

class App : Application() {
    val db by lazy { Db(this) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val state = MutableStateFlow(Snapshot()); val progress = MutableStateFlow<String?>(null); val message = MutableStateFlow<String?>(null)
    private val refreshLock = Mutex()

    override fun onCreate() { super.onCreate(); Notify.channels(this); Scheduler.next(this); scope.launch { refresh() } }

    fun settingD(k: String, def: Double) = db.kv(k)?.toDoubleOrNull() ?: def
    fun reports(): List<Report> = File(filesDir, "reports.csv").takeIf { it.exists() }?.let { runCatching { Fundamentals.parse(it.readText()) }.getOrNull() } ?: emptyList()

    /** Rebuilds everything the screens show from stored records. */
    suspend fun refresh() = refreshLock.withLock { withContext(Dispatchers.Default) {
        val now = ZonedDateTime.now(NepseCalendar.ZONE); val cal = calendar(db); val all = db.allBars()
        val acts = db.actions(); val manual = db.q("SELECT symbol,book_close,bonus,right_ratio,right_price FROM manual_actions") { CorporateAction(it.getString(0), LocalDate.parse(it.getString(1)), it.getDouble(2), it.getDouble(3), it.getDouble(4)) }.groupBy { it.symbol }
        val names = db.q("SELECT symbol,name FROM names") { it.getString(0) to it.getString(1) }.toMap(); val sectors = db.q("SELECT symbol,sector FROM sectors") { it.getString(0) to it.getString(1) }.toMap()
        val index = all[Providers.INDEX]?.takeIf { it.isNotEmpty() }?.let(::Analysis); val latest = index?.bars?.last()?.date
        val ledger = Portfolio.build(db.txns()); val prices = all.mapNotNull { (s, b) -> b.lastOrNull()?.let { l -> s to (l.close to (if (l.date == latest) b.getOrNull(b.size - 2)?.close ?: l.close else l.close)) } }.toMap()
        // A bonus or right book closure makes the raw day change misleading, so the adjusted previous close is used below.
        val held = ledger.holdings.groupBy { it.symbol }.mapValues { (_, h) -> h.sumOf { it.qty } }
        val adjusted = all.filterKeys { it != Providers.INDEX }.mapValues { (s, b) -> PriceAdjuster.adjust(b, acts[s].orEmpty() + manual[s].orEmpty()) }
        val fair = prices.mapValues { (s, p) -> val a = adjusted[s]; if (a != null && a.size > 1 && a.last().date == latest) p.first to a[a.size - 2].close else p }
        val value = Portfolio.value(ledger, fair)
        val stops = db.q("SELECT symbol,MAX(price) FROM alerts WHERE kind='STOP' AND active=1 GROUP BY symbol") { it.getString(0) to it.getDouble(1) }.toMap()
        val base = ScanContext(index, index?.bars?.last()?.status == VerifyStatus.CROSS_VERIFIED, 0, cal.isPreOpen(now), if (value.capital > 0) value.dayPct else null, value.capital, value.cash, settingD("riskPct", 1.0), settingD("maxAlloc", 20.0))
        val rows = coroutineScope { adjusted.entries.filter { it.value.isNotEmpty() }.chunked(60).map { part -> async { part.map { (s, b) -> val a = Analysis(b); val i = b.lastIndex
            StockRow(s, names[s] ?: s, sectors[s] ?: "Unclassified", a, all.getValue(s), if (sectors[s] in NOT_SCORED) null else Scanner.evaluate(a, i, base.copy(sessionsBehind = cal.sessionsBehind(b.last().date, now), unexplainedGap = PriceAdjuster.unexplainedGaps(b.takeLast(200)).isNotEmpty())), Scanner.sellSignal(a, i, held[s] ?: 0.0, stops[s])) } } }.awaitAll().flatten() }
        if (latest != null && value.capital > 0 && value.missingPrices.isEmpty()) db.put("equity", "date" to latest, "value" to value.capital)
        val sum = db.q("SELECT date,turnover,shares,transactions,scrips,cap,float_cap,status FROM summary ORDER BY date DESC LIMIT 2") { c -> Summary(c.getString(0), (1..6).map(c::getDouble), c.getString(7)) }
        state.value = Snapshot(false, rows.sortedByDescending { it.scan?.score ?: -1.0 }, index, cal.freshness(latest, now), latest?.let { cal.sessionsBehind(it, now) } ?: 999, index?.let { Outlook.build(it, cal, now) }, ledger, value, sum, db.meta("last_sync")?.toLongOrNull(),
            db.q("SELECT symbol FROM watchlist") { it.getString(0) }.toSet(), System.nanoTime())
    } }

    suspend fun sync(): SyncReport { progress.value = "Starting"
        try { val r = Sync(this, db) { progress.value = it }.run(); progress.value = "Calculating"; refresh(); Alerts.evaluate(this, r); return r } finally { progress.value = null } }
    fun syncNow() { scope.launch { message.value = runCatching { sync().message }.getOrElse { "Update failed: ${it.message}" } } }
    fun edit(f: (Db) -> Unit) { scope.launch { try { f(db); refresh() } catch (e: Exception) { message.value = e.message ?: "That could not be saved." } } }

    companion object {
        /** Debentures and promoter shares do not trade like ordinary shares, so they are never scored. */
        val NOT_SCORED = setOf("Debenture", "Promoter")
        fun of(c: Context) = c.applicationContext as App
        fun calendar(db: Db): NepseCalendar { val known = db.meta("sessions")?.split(",")?.filter { it.isNotBlank() }?.map(LocalDate::parse)?.toSet() ?: emptySet()
            val off = db.q("SELECT date FROM holidays") { LocalDate.parse(it.getString(0)) }.toMutableSet()
            // Weekdays inside the archive with no session were closures.
            if (known.isNotEmpty()) { val plain = NepseCalendar(); var x = known.min(); val end = known.max(); while (x < end) { if (x !in known && plain.isTradingDay(x)) off += x; x = x.plusDays(1) } }
            return NepseCalendar(off, known) }
    }
}

object Notify {
    fun channels(c: Context) { val m = c.getSystemService(NotificationManager::class.java); listOf("price" to "Price, entry, stop and target alerts", "signal" to "BUY, WAIT, AVOID and SELL changes", "data" to "Updates and data conflicts").forEach { m.createNotificationChannel(NotificationChannel(it.first, it.second, if (it.first == "price") NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT)) } }
    /** [key] is unique per event, so the same alert is never sent twice. History is kept even when notifications are off. */
    fun send(app: App, channel: String, key: String, title: String, body: String): Boolean {
        if (!app.db.insertNew("notifs", "key" to key, "title" to title, "body" to body, "at" to System.currentTimeMillis())) return false
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return true
        val pi = PendingIntent.getActivity(app, 0, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(app).notify(key.hashCode(), NotificationCompat.Builder(app, channel).setSmallIcon(R.drawable.ic_notify).setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body)).setAutoCancel(true).setContentIntent(pi).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build())
        return true
    }
}

object Alerts {
    val KINDS = listOf("ABOVE" to "Price rises to", "BELOW" to "Price falls to", "ENTRY" to "Entry price reached", "STOP" to "Stop-loss hit", "TARGET" to "Target reached")
    fun hit(kind: String, price: Double, b: Bar) = when (kind) { "ABOVE", "TARGET" -> b.high >= price; "BELOW", "STOP" -> b.low <= price; "ENTRY" -> b.low <= price && b.high >= price; else -> false }

    /** Uses end-of-day prices, so an alert arrives after the session and not at the moment of the trade. */
    fun evaluate(app: App, r: SyncReport) {
        val s = app.state.value; val db = app.db; val day = s.index?.bars?.last()?.date ?: return
        db.q("SELECT id,symbol,kind,price FROM alerts WHERE active=1") { listOf(it.getLong(0), it.getString(1), it.getString(2), it.getDouble(3)) }.forEach { (id, sym, kind, price) ->
            val row = s.bySymbol[sym as String] ?: return@forEach; val b = row.last
            if (b.date == day && b.status != VerifyStatus.CONFLICT && hit(kind as String, price as Double, b)) { val label = KINDS.first { it.first == kind }.second
                Notify.send(app, "price", "alert-$id-$day", "$sym: $label ${fmt(price)}", "Session $day: low ${fmt(b.low)}, high ${fmt(b.high)}, close ${fmt(b.close)}."); if (kind != "STOP") db.exec("UPDATE alerts SET active=0 WHERE id=?", id) } }
        val held = s.ledger.holdings.map { it.symbol }.toSet()
        for (x in s.rows) { val d = x.scan ?: continue; if (x.last.date != day) continue
            val before = db.q("SELECT decision FROM decisions WHERE symbol=? AND date<? ORDER BY date DESC LIMIT 1", x.symbol, day) { it.getString(0) }.firstOrNull()
            db.put("decisions", "symbol" to x.symbol, "date" to day, "decision" to d.decision.name, "score" to d.score, "summary" to d.summary)
            if (d.decision == Decision.BUY && before != "BUY") Notify.send(app, "signal", "buy-${x.symbol}-$day", "${x.symbol}: BUY conditions met", d.summary)
            else if (before != null && before != d.decision.name && (x.symbol in s.watch || x.symbol in held)) Notify.send(app, "signal", "chg-${x.symbol}-$day-${d.decision}", "${x.symbol}: $before to ${d.decision}", d.summary)
            if (x.sell != null) Notify.send(app, "signal", "sell-${x.symbol}-$day", "${x.symbol}: consider selling", x.sell) }
        if (s.risk != RiskLevel.NORMAL) Notify.send(app, "price", "risk-${s.risk}-$day", "Portfolio: ${s.risk.label}", "Today's change is ${fmt(s.valuation.dayPct)}% of capital.")
        if (r.conflicts > 0) Notify.send(app, "data", "conflict-$day", "Data sources disagree", "${r.conflicts} record(s) conflict. BUY is blocked for the affected shares.")
        if (!r.ok) Notify.send(app, "data", "sync-${LocalDate.now(NepseCalendar.ZONE)}", "Some data was not updated", r.message)
        else if (db.meta("told") != day.toString()) { db.meta("told", day.toString()); Notify.send(app, "data", "ok-$day", "Session $day is ready", "Prices were updated.") }
    }
}

class SyncWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result { val app = App.of(applicationContext)
        return try { val r = app.sync(); if (!r.ok && runAttemptCount < 2) Result.retry() else { Scheduler.next(app); Result.success() } }
        catch (e: CancellationException) { throw e } catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else { Scheduler.next(app); Result.success() } } }
}
object Scheduler {
    /** WorkManager survives restarts. Android may run it later than the slot when the phone is idle. */
    fun next(c: Context) { val now = ZonedDateTime.now(NepseCalendar.ZONE); val slot = NepseCalendar.nextSlot(now)
        WorkManager.getInstance(c).enqueueUniqueWork("sync-${slot.toLocalDate()}-${slot.toLocalTime()}", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SyncWorker>().setInitialDelay(Duration.between(now, slot).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).addTag("sync").build()) }
}
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { Scheduler.next(c) } }
