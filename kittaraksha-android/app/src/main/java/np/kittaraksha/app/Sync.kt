package np.kittaraksha.app

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import np.kittaraksha.engine.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.zip.GZIPInputStream

object Net {
    private const val MAX = 12_000_000
    /** HTTPS only, size-limited. [tail] asks for just the last bytes of a file; the second value says whether it was cut. */
    fun get(url: String, tail: Int = 0): Pair<String, Boolean> {
        require(url.startsWith("https://"))
        var last: IOException? = null
        repeat(3) { n ->
            try {
                val c = URL(url).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 15_000; c.readTimeout = 25_000; c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android)")
                    if (tail > 0) { c.setRequestProperty("Range", "bytes=-$tail"); c.setRequestProperty("Accept-Encoding", "identity") } else c.setRequestProperty("Accept-Encoding", "gzip")
                    val code = c.responseCode
                    if (code == 416 && tail > 0) return get(url)
                    if (code == 404) throw NotFound(url)
                    if (code !in 200..299) throw IOException("Server answered $code")
                    val s = if (c.contentEncoding == "gzip") GZIPInputStream(c.inputStream) else c.inputStream
                    val b = s.use { it.readNBytesCompat(MAX) }
                    return String(b) to (code == 206)
                } finally { c.disconnect() }
            } catch (e: NotFound) { throw e } catch (e: IOException) { last = e; Thread.sleep(700L * (n + 1)) }
        }
        throw last!!
    }
    class NotFound(u: String) : IOException("Not found: ${u.substringAfterLast('/')}")
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray { val o = java.io.ByteArrayOutputStream(); val buf = ByteArray(16384); while (true) { val n = read(buf); if (n < 0) break; o.write(buf, 0, n); if (o.size() > max) throw IOException("The file is too large") }; return o.toByteArray() }
}

data class SyncReport(val ok: Boolean, val message: String, val conflicts: Int)

/** The only path by which prices enter the app. Every record goes through [Db.ingest], which runs the reconciler. */
class Sync(private val ctx: Context, private val db: Db, private val onProgress: (String) -> Unit = {}) {
    private val karki = "https://raw.githubusercontent.com/srijankarki07/nepse-data/main/data"
    private val nadin = "https://raw.githubusercontent.com/menaceXnadin/nepse-historical-market-data-csv/master/data"
    private val samir = "https://raw.githubusercontent.com/SamirWagle/Nepse-All-Scraper/main/docs/api"

    private fun health(p: String, ok: Boolean, msg: String, latest: String? = null) {
        val now = System.currentTimeMillis(); val old = db.q("SELECT last_ok,latest FROM health WHERE provider=?", p) { (if (it.isNull(0)) null else it.getLong(0)) to it.getString(1) }.firstOrNull()
        db.put("health", "provider" to p, "at" to now, "ok" to ok, "message" to msg, "latest" to (latest ?: old?.second), "last_ok" to if (ok) now else old?.first)
    }
    private suspend fun <A, B> pool(items: List<A>, n: Int, label: String, before: Int = 0, total: Int = items.size, f: (A) -> B): List<Pair<A, Result<B>>> = coroutineScope {
        val gate = Semaphore(n); val done = java.util.concurrent.atomic.AtomicInteger()
        items.map { x -> async(Dispatchers.IO) { gate.withPermit { ensureActive(); (x to runCatching { f(x) }).also { val k = before + done.incrementAndGet(); if (k % 10 == 0 || k == total) onProgress("$label $k of $total") } } } }.awaitAll()
    }

    suspend fun run(): SyncReport = withContext(Dispatchers.IO) {
        if (!lock.tryLock()) return@withContext SyncReport(true, "An update is already running.", 0)
        try {
            val problems = ArrayList<String>(); var conflicts = 0
            suspend fun step(name: String, f: suspend () -> Unit) { try { f() } catch (e: CancellationException) { throw e } catch (e: Exception) { problems += "$name: ${e.message}"; health(name, false, e.message ?: "Failed") } }
            // Stop early when offline, so a missing connection is not recorded as a provider failure.
            try { java.net.InetAddress.getByName("raw.githubusercontent.com") } catch (e: java.net.UnknownHostException) { return@withContext SyncReport(false, "No internet connection. Saved data is still available.", 0) }
            var sessions = emptyList<LocalDate>()
            step(Provider.KARKI.label) {
                onProgress("Checking for new sessions")
                val a = JSONArray(Net.get("$karki/sessions.json").first); sessions = (0 until a.length()).map { LocalDate.parse(a.getString(it)) }.sorted()
                if (sessions.size < 300) throw ProviderFormatException("The session list looks incomplete")
                db.meta("sessions", sessions.filter { it >= sessions.last().minusYears(3) }.joinToString(","))
                val cal = App.calendar(db); val have = db.q("SELECT DISTINCT date FROM observations WHERE provider='KARKI' AND symbol<>'NEPSE'") { it.getString(0) }.toSet()
                db.ingest(Providers.karkiIndex(Net.get("$karki/indices/nepse.csv").first).takeLast(if (db.q("SELECT COUNT(*) FROM observations WHERE provider='KARKI' AND symbol='NEPSE'") { it.getInt(0) }[0] < 40) HISTORY else 15), cal)
                val need = sessions.takeLast(HISTORY).filter { it.toString() !in have }.reversed()
                var failed = 0
                for ((ci, chunk) in need.chunked(40).withIndex()) { val got = pool(chunk, 8, "Prices: session", ci * 40, need.size) { d -> Providers.karki(Net.get("$karki/daily/${d.year}/$d.csv").first, d) }
                    failed += got.count { it.second.isFailure }; got.mapNotNull { it.second.getOrNull() }.let { r -> onProgress("Saving prices"); db.ingest(r.flatten(), cal) } }
                if (failed > 0) problems += "$failed session file(s) could not be read; they will be retried."
                health(Provider.KARKI.label, failed == 0, if (failed == 0) "Working" else "$failed file(s) failed", sessions.last().toString())
            }
            step(Provider.NADIN.label) {
                val cal = App.calendar(db); val first = db.q("SELECT COUNT(*) FROM observations WHERE provider='NADIN' AND symbol='NEPSE'") { it.getInt(0) }[0] < 300
                val (t, cut) = Net.get("$nadin/index/unadjusted/NEPSE_unadjusted.csv", if (first) 60_000 else 2_000)
                val idx = Providers.nadin(t, cut, isIndex = true); if (idx.isEmpty()) throw ProviderFormatException("No index rows received")
                db.ingest(idx, cal)
                val latest = idx.maxOf { it.bar.date }; val since = db.q("SELECT MIN(date) FROM (SELECT DISTINCT date FROM bars WHERE symbol<>'NEPSE' ORDER BY date DESC LIMIT 20)") { it.getString(0) }.firstOrNull()
                // For each recently traded symbol: how many of our sessions has the verifier not confirmed yet?
                val gaps = if (since == null) emptyList() else db.q("""SELECT k.symbol,COUNT(*),SUM(k.date>=?) FROM observations k LEFT JOIN observations n ON n.symbol=k.symbol AND n.date=k.date AND n.provider='NADIN'
                    WHERE k.provider='KARKI' AND k.symbol<>'NEPSE' AND n.symbol IS NULL AND k.date<=? GROUP BY k.symbol HAVING SUM(k.date>=?)>0""", since, latest, since) { it.getString(0) to it.getInt(1) }
                val skip = db.meta("no_verifier")?.split("|")?.let { if (it[0] == latest.toString()) it.drop(1).toSet() else null } ?: emptySet()
                val missing = HashSet(skip); var failed = 0; val todo = gaps.filter { it.first !in skip }
                for ((ci, chunk) in todo.chunked(60).withIndex()) { val got = pool(chunk, 10, "Verifying: share", ci * 60, todo.size) { (s, n) -> val (x, c) = Net.get("$nadin/stock/unadjusted/${Providers.nadinFile(s)}_unadjusted.csv", minOf(n + 8, HISTORY + 20) * 75); Providers.nadin(x, c).filter { it.symbol == s } }
                    got.forEach { (g, r) -> val e = r.exceptionOrNull(); if (e is Net.NotFound) missing += g.first else if (e != null) failed++ }
                    val min = sessions.takeLast(HISTORY).firstOrNull() ?: LocalDate.MIN
                    db.ingest(got.mapNotNull { it.second.getOrNull() }.flatten().filter { it.bar.date >= min }, cal) }
                if (failed == 0) db.meta("no_verifier", (listOf(latest.toString()) + missing).joinToString("|"))
                health(Provider.NADIN.label, failed == 0, if (failed == 0) "Working. ${missing.size} symbol(s) not covered" else "$failed file(s) failed", latest.toString())
                if (failed > 0) problems += "$failed symbol(s) could not be verified; they will be retried."
            }
            step("ShareSansar market page") {
                val m = Providers.marketSummary(Net.get("https://www.sharesansar.com/market").first)
                // The page's own dates are inconsistent, so the session is confirmed by matching the index turnover.
                val match = db.q("SELECT date FROM observations WHERE symbol='NEPSE' AND ABS(t-?)<=1.0 ORDER BY date DESC LIMIT 1", m.turnover) { it.getString(0) }.firstOrNull()
                db.put("summary", "date" to (match ?: m.date), "turnover" to m.turnover, "shares" to m.shares, "transactions" to m.transactions, "scrips" to m.scrips, "cap" to m.marketCap, "float_cap" to m.floatCap,
                    "status" to if (match != null) "SINGLE_SOURCE_VERIFIED" else "UNAVAILABLE", "at" to System.currentTimeMillis())
                health("ShareSansar market page", true, "Working", match ?: m.date.toString())
            }
            if ((db.meta("weekly")?.toLongOrNull() ?: 0) < System.currentTimeMillis() - 6 * 86_400_000L) step("Company information") { weekly(); db.meta("weekly", System.currentTimeMillis().toString()) }
            // Only the newest session matters for the alert; older conflicts stay visible in the history.
            conflicts = db.q("SELECT COUNT(*) FROM bars WHERE status='CONFLICT' AND date=(SELECT MAX(date) FROM bars)") { it.getInt(0) }[0]
            db.meta("last_sync", System.currentTimeMillis().toString())
            SyncReport(problems.isEmpty(), if (problems.isEmpty()) "Update complete." else problems.joinToString("\n"), conflicts)
        } finally { lock.unlock() }
    }

    private suspend fun weekly() {
        onProgress("Company names and reports")
        val n = JSONObject(Net.get("$karki/symbols.json").first); db.tx { n.keys().forEach { s -> db.put("names", "symbol" to s, "name" to n.getJSONObject(s).optString("name")) } }
        val sec = JSONArray(Net.get("$nadin/sector.json").first); db.tx { for (i in 0 until sec.length()) { val o = sec.getJSONObject(i); val l = o.optJSONArray("stocks") ?: continue; for (j in 0 until l.length()) db.put("sectors", "symbol" to l.getJSONObject(j).getString("symbol"), "sector" to o.getString("name")) } }
        val rep = Net.get("$nadin/quarterly_reports.csv").first; if (Fundamentals.parse(rep).size < 1000) throw ProviderFormatException("The company report file looks incomplete")
        val f = File(ctx.filesDir, "reports.csv"); val tmp = File(ctx.filesDir, "reports.tmp"); tmp.writeText(rep); if (!tmp.renameTo(f)) throw IOException("Could not save company reports")
        val co = JSONArray(Net.get("$samir/companies.json").first).let { a -> (0 until a.length()).map { a.getString(it) } }
        val got = pool(co.filter { s -> s.none { it.isDigit() } }, 10, "Dividends: company") { s -> try { JSONObject(Net.get("$samir/dividends/${Providers.dashFile(s)}.json").first).getJSONArray("data") } catch (e: Net.NotFound) { JSONArray() } }
        db.tx { got.forEach { (s, r) -> r.getOrNull()?.let { a -> for (i in 0 until a.length()) { val o = a.getJSONObject(i); val d = runCatching { LocalDate.parse(o.optString("book_closure_date").take(10)) }.getOrNull() ?: continue
            db.put("actions", "symbol" to s, "book_close" to d, "bonus" to (o.optString("bonus_share").toDoubleOrNull() ?: 0.0), "right_ratio" to 0.0, "right_price" to 100.0, "cash" to (o.optString("cash_dividend").toDoubleOrNull() ?: 0.0)) } } } }
        if (got.any { it.second.isFailure }) throw IOException("${got.count { it.second.isFailure }} dividend file(s) failed")
        health("Company information", true, "Working")
    }
    companion object { const val HISTORY = 420; private val lock = Mutex() }
}
