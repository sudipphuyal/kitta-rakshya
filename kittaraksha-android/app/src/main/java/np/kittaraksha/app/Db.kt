package np.kittaraksha.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import np.kittaraksha.engine.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class Db(ctx: Context, name: String? = "kitta.db") : SQLiteOpenHelper(ctx, name, null, 1) {
    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) = SCHEMA.trim().split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach(db::execSQL)
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) { throw IllegalStateException("No upgrade path from version $o to $n") }

    fun <T> q(sql: String, vararg a: Any?, f: (Cursor) -> T): List<T> = readableDatabase.rawQuery(sql, a.map { it?.toString() }.toTypedArray()).use { c -> ArrayList<T>(c.count).also { l -> while (c.moveToNext()) l += f(c) } }
    fun <T> tx(f: (SQLiteDatabase) -> T): T { val d = writableDatabase; d.beginTransactionNonExclusive(); try { return f(d).also { d.setTransactionSuccessful() } } finally { d.endTransaction() } }
    fun put(table: String, vararg v: Pair<String, Any?>): Long = writableDatabase.insertWithOnConflict(table, null, cv(v), SQLiteDatabase.CONFLICT_REPLACE)
    fun insertNew(table: String, vararg v: Pair<String, Any?>): Boolean = writableDatabase.insertWithOnConflict(table, null, cv(v), SQLiteDatabase.CONFLICT_IGNORE) != -1L
    fun exec(sql: String, vararg a: Any?) = writableDatabase.execSQL(sql, a)
    private fun cv(v: Array<out Pair<String, Any?>>) = ContentValues().apply { v.forEach { (k, x) -> when (x) { null -> putNull(k); is Double -> put(k, x); is Long -> put(k, x); is Int -> put(k, x); is Boolean -> put(k, if (x) 1 else 0); else -> put(k, x.toString()) } } }

    fun kv(k: String): String? = q("SELECT v FROM settings WHERE k=?", k) { it.getString(0) }.firstOrNull()
    fun kv(k: String, v: String) { put("settings", "k" to k, "v" to v) }
    fun meta(k: String): String? = q("SELECT v FROM meta WHERE k=?", k) { it.getString(0) }.firstOrNull()
    fun meta(k: String, v: String) { put("meta", "k" to k, "v" to v) }

    fun bars(symbol: String): List<Bar> = q("SELECT date,o,h,l,c,v,t,status FROM bars WHERE symbol=? ORDER BY date", symbol) { bar(it, 0) }
    fun allBars(): Map<String, List<Bar>> { val out = LinkedHashMap<String, ArrayList<Bar>>(); q("SELECT symbol,date,o,h,l,c,v,t,status FROM bars ORDER BY symbol,date") { out.getOrPut(it.getString(0)) { ArrayList() } += bar(it, 1) }; return out }
    private fun bar(c: Cursor, i: Int) = Bar(LocalDate.parse(c.getString(i)), c.getDouble(i + 1), c.getDouble(i + 2), c.getDouble(i + 3), c.getDouble(i + 4), c.getDouble(i + 5), if (c.isNull(i + 6)) null else c.getDouble(i + 6), VerifyStatus.valueOf(c.getString(i + 7)))

    /** Stores what each source said, then runs the reconciler and updates the main record in one transaction. */
    fun ingest(obs: List<Observation>, cal: NepseCalendar): Map<VerifyStatus, Int> = tx { db ->
        val now = System.currentTimeMillis(); val counts = HashMap<VerifyStatus, Int>()
        // Duplicate or invalid rows must reach the reconciler, so they are grouped before being stored.
        for ((key, fresh) in obs.groupBy { it.symbol to it.bar.date }) {
            val (s, day) = key; val got = fresh.map { it.provider }.toSet()
            val old = q("SELECT provider,o,h,l,c,v,t FROM observations WHERE symbol=? AND date=?", s, day) { c ->
                fun x(i: Int) = if (c.isNull(i)) Double.NaN else c.getDouble(i)
                Observation(Provider.valueOf(c.getString(0)), s, Bar(day, x(1), x(2), x(3), x(4), x(5), if (c.isNull(6)) null else c.getDouble(6))) }.filter { it.provider !in got }
            val r = Reconciler.reconcile(s, day, fresh + old, s == Providers.INDEX, cal)
            for (o in fresh) { val b = o.bar; fun n(x: Double) = x.takeIf { it.isFinite() }
                db.insertWithOnConflict("observations", null, cv(arrayOf("symbol" to s, "date" to day, "provider" to o.provider.name, "o" to n(b.open), "h" to n(b.high), "l" to n(b.low), "c" to n(b.close), "v" to n(b.volume), "t" to b.turnover, "at" to now)), SQLiteDatabase.CONFLICT_REPLACE) }
            val prev = q("SELECT date,o,h,l,c,v,t,status FROM bars WHERE symbol=? AND date=?", s, day) { bar(it, 0) }.firstOrNull()
            val m = Reconciler.merge(prev, r)
            if (m != null && m != prev) db.insertWithOnConflict("bars", null, cv(arrayOf("symbol" to s, "date" to day, "o" to m.open, "h" to m.high, "l" to m.low, "c" to m.close, "v" to m.volume, "t" to m.turnover, "status" to m.status.name)), SQLiteDatabase.CONFLICT_REPLACE)
            val notable = r.status == VerifyStatus.CONFLICT || r.status == VerifyStatus.QUARANTINED || r.notes.any { it.startsWith("Warning") }
            if (notable || (prev != null && prev.status != r.status)) db.insert("recon", null, cv(arrayOf("symbol" to s, "date" to day, "status" to r.status.name, "notes" to r.notes.joinToString("; "), "at" to now)))
            counts.merge(r.status, 1, Int::plus)
        }
        counts
    }

    fun txns(): List<Txn> = q("SELECT id,account,type,symbol,date,qty,price,note FROM txns ORDER BY date,id") { Txn(it.getLong(0), it.getString(1), TxnType.valueOf(it.getString(2)), it.getString(3), LocalDate.parse(it.getString(4)), it.getDouble(5), it.getDouble(6), it.getString(7)) }
    fun addTxn(t: Txn) { insertNew("accounts", "name" to t.account); put("txns", "account" to t.account, "type" to t.type.name, "symbol" to t.symbol, "date" to t.date, "qty" to t.qty, "price" to t.price, "note" to t.note) }
    fun actions(): Map<String, List<CorporateAction>> = q("SELECT symbol,book_close,bonus,right_ratio,right_price,cash FROM actions") { CorporateAction(it.getString(0), LocalDate.parse(it.getString(1)), it.getDouble(2), it.getDouble(3), it.getDouble(4), it.getDouble(5)) }.groupBy { it.symbol }

    /** Only the user's own records. Market data can be downloaded again, so it is left out. */
    fun exportUser(): String { val o = JSONObject().put("format", 1).put("app", "KittaRaksha").put("created", java.time.Instant.now().toString()); val t = JSONObject()
        for (n in USER_TABLES) { val rows = JSONArray(); q("SELECT * FROM $n") { c -> val r = JSONObject(); for (i in 0 until c.columnCount) r.put(c.getColumnName(i), when (c.getType(i)) { Cursor.FIELD_TYPE_NULL -> JSONObject.NULL; Cursor.FIELD_TYPE_INTEGER -> c.getLong(i); Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i); else -> c.getString(i) }); rows.put(r) }; t.put(n, rows) }
        return o.put("tables", t).toString() }

    /** Validates the whole file first, then replaces user data in one transaction: it either completes or changes nothing. */
    fun importUser(json: String): Int {
        val o = try { JSONObject(json) } catch (e: Exception) { throw BackupException("The backup contents could not be read.") }
        if (o.optString("app") != "KittaRaksha" || o.optInt("format") != 1) throw BackupException("This backup was made by an unsupported version.")
        val t = o.optJSONObject("tables") ?: throw BackupException("The backup has no data.")
        val rows = USER_TABLES.associateWith { n -> t.optJSONArray(n) ?: throw BackupException("The backup is missing \"$n\".") }
        return try { tx { db -> var count = 0
            for ((n, a) in rows) { val cols = q("SELECT name FROM pragma_table_info('$n')") { it.getString(0) }.toSet(); db.delete(n, null, null)
                for (i in 0 until a.length()) { val r = a.getJSONObject(i); val v = r.keys().asSequence().toList(); if (!cols.containsAll(v)) throw BackupException("The backup has unknown fields in \"$n\".")
                    db.insertOrThrow(n, null, cv(v.map { k -> k to r.get(k).let { x -> if (x == JSONObject.NULL) null else x } }.toTypedArray())); count++ } }
            txns(); count } }
        catch (e: BackupException) { throw e } catch (e: Exception) { throw BackupException("The backup contains invalid records. Nothing was changed.") }
    }

    companion object {
        val USER_TABLES = listOf("accounts", "txns", "watchlist", "alerts", "journal", "paper", "decisions", "equity", "settings", "holidays", "manual_actions")
        private const val SCHEMA = """
CREATE TABLE bars(symbol TEXT NOT NULL,date TEXT NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,t REAL,status TEXT NOT NULL,PRIMARY KEY(symbol,date)) WITHOUT ROWID;
CREATE TABLE observations(symbol TEXT NOT NULL,date TEXT NOT NULL,provider TEXT NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,t REAL,at INTEGER,PRIMARY KEY(symbol,date,provider)) WITHOUT ROWID;
CREATE INDEX obs_provider ON observations(provider,symbol,date);
CREATE TABLE recon(id INTEGER PRIMARY KEY,symbol TEXT,date TEXT,status TEXT,notes TEXT,at INTEGER);
CREATE TABLE health(provider TEXT PRIMARY KEY,at INTEGER,ok INTEGER,message TEXT,latest TEXT,last_ok INTEGER);
CREATE TABLE summary(date TEXT PRIMARY KEY,turnover REAL,shares REAL,transactions REAL,scrips REAL,cap REAL,float_cap REAL,status TEXT,at INTEGER);
CREATE TABLE names(symbol TEXT PRIMARY KEY,name TEXT);
CREATE TABLE sectors(symbol TEXT PRIMARY KEY,sector TEXT);
CREATE TABLE actions(symbol TEXT,book_close TEXT,bonus REAL,right_ratio REAL,right_price REAL,cash REAL,PRIMARY KEY(symbol,book_close));
CREATE TABLE meta(k TEXT PRIMARY KEY,v TEXT);
CREATE TABLE notifs(id INTEGER PRIMARY KEY,key TEXT UNIQUE,title TEXT,body TEXT,at INTEGER);
CREATE TABLE settings(k TEXT PRIMARY KEY,v TEXT);
CREATE TABLE holidays(date TEXT PRIMARY KEY,name TEXT);
CREATE TABLE manual_actions(symbol TEXT,book_close TEXT,bonus REAL,right_ratio REAL,right_price REAL,PRIMARY KEY(symbol,book_close));
CREATE TABLE accounts(name TEXT PRIMARY KEY);
CREATE TABLE txns(id INTEGER PRIMARY KEY,account TEXT NOT NULL,type TEXT NOT NULL,symbol TEXT NOT NULL,date TEXT NOT NULL,qty REAL NOT NULL,price REAL NOT NULL,note TEXT NOT NULL DEFAULT '');
CREATE TABLE watchlist(symbol TEXT PRIMARY KEY,note TEXT);
CREATE TABLE alerts(id INTEGER PRIMARY KEY,symbol TEXT NOT NULL,kind TEXT NOT NULL,price REAL NOT NULL,active INTEGER NOT NULL DEFAULT 1);
CREATE TABLE journal(id INTEGER PRIMARY KEY,symbol TEXT,date TEXT,plan TEXT,emotion TEXT,lesson TEXT,followed INTEGER);
CREATE TABLE paper(id INTEGER PRIMARY KEY,symbol TEXT NOT NULL,qty REAL NOT NULL,entry REAL NOT NULL,stop REAL,target REAL,opened TEXT NOT NULL,exit REAL,closed TEXT);
CREATE TABLE decisions(symbol TEXT,date TEXT,decision TEXT,score REAL,summary TEXT,PRIMARY KEY(symbol,date));
CREATE TABLE equity(date TEXT PRIMARY KEY,value REAL)"""
    }
}
