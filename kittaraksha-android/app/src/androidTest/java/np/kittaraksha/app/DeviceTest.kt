package np.kittaraksha.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import np.kittaraksha.engine.*
import np.kittaraksha.engine.VerifyStatus.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Db(ctx, null) // in memory: never touches the installed app's records
    private val cal = NepseCalendar(); private val d1 = LocalDate.parse("2026-12-22"); private val d2 = LocalDate.parse("2026-12-23")
    private fun b(d: LocalDate, c: Double = 555.0) = Bar(d, 551.0, 556.0, 550.0, c, 100.0, 55500.0)
    private fun o(p: Provider, x: Bar) = Observation(p, "NABIL", x)
    @After fun close() = db.close()

    @Test fun pipelineReconcilesAsSourcesArrive() {
        db.ingest(listOf(o(Provider.KARKI, b(d1)), o(Provider.KARKI, b(d2))), cal); assertEquals(listOf(SINGLE_SOURCE_VERIFIED, SINGLE_SOURCE_VERIFIED), db.bars("NABIL").map { it.status })
        val c = db.ingest(listOf(o(Provider.NADIN, b(d1).copy(turnover = null)), o(Provider.NADIN, b(d2, 552.0).copy(turnover = null))), cal)
        assertEquals(mapOf(CROSS_VERIFIED to 1, CONFLICT to 1), c); val x = db.bars("NABIL"); assertEquals(listOf(CROSS_VERIFIED, CONFLICT), x.map { it.status }); assertEquals(555.0, x[1].close, 0.0)
        assertEquals(4, db.q("SELECT COUNT(*) FROM observations") { it.getInt(0) }[0]); assertTrue(db.q("SELECT notes FROM recon WHERE status='CONFLICT'") { it.getString(0) }.single().contains("close differs"))
        // A later bad payload must not damage the verified record.
        db.ingest(listOf(o(Provider.KARKI, b(d1).copy(high = 1.0))), cal); assertEquals(CROSS_VERIFIED, db.bars("NABIL")[0].status); assertEquals(556.0, db.bars("NABIL")[0].high, 0.0)
        // The source corrects itself: the conflict clears.
        db.ingest(listOf(o(Provider.NADIN, b(d2))), cal); assertEquals(CROSS_VERIFIED, db.bars("NABIL")[1].status)
    }
    @Test fun invalidAndHolidayRowsNeverBecomePrices() { db.ingest(listOf(o(Provider.KARKI, b(d2).copy(low = Double.NaN)), o(Provider.KARKI, b(LocalDate.parse("2026-12-26")))), cal); assertTrue(db.bars("NABIL").isEmpty()); assertEquals(2, db.q("SELECT 1 FROM recon WHERE status='QUARANTINED'") { 1 }.size) }

    private fun seed() { db.addTxn(Txn(0, "Main", TxnType.BUY, "NABIL", d1, 10.0, 500.0, "क, \"x\"")); db.put("watchlist", "symbol" to "ADBL"); db.put("journal", "symbol" to "NABIL", "date" to d1, "plan" to "p", "emotion" to "Calm", "lesson" to null, "followed" to true); db.kv("riskPct", "2.0") }
    @Test fun encryptedBackupRestoresEverything() { seed(); val file = BackupCrypto.encrypt(db.exportUser(), "a long password".toCharArray()); val before = db.txns()
        Db(ctx, null).use { x -> x.put("watchlist", "symbol" to "OLD"); assertEquals(5, x.importUser(BackupCrypto.decrypt(file, "a long password".toCharArray()))); assertEquals(before, x.txns()); assertEquals("2.0", x.kv("riskPct")); assertEquals(listOf("ADBL"), x.q("SELECT symbol FROM watchlist") { it.getString(0) }) } }
    @Test fun failedRestoreChangesNothing() { seed(); val before = db.exportUser().substringAfter("tables"); val good = db.exportUser()
        for (bad in listOf("", "{}", good.replace("\"journal\"", "\"other\""), good.replace("\"BUY\"", "\"NONSENSE\""), good.replace("\"lesson\"", "\"unknown_field\""))) { try { db.importUser(bad); fail("accepted: ${bad.take(40)}") } catch (_: BackupException) {}; assertEquals(before, db.exportUser().substringAfter("tables")) } }
    @Test fun notificationsAreNotRepeated() { val app = App.of(ctx); val k = "test-${System.nanoTime()}"; assertTrue(Notify.send(app, "data", k, "t", "b")); assertFalse(Notify.send(app, "data", k, "t", "b")); app.db.exec("DELETE FROM notifs WHERE key=?", k) }
    @Test fun alertRules() { val x = b(d2); assertTrue(Alerts.hit("ABOVE", 556.0, x)); assertFalse(Alerts.hit("ABOVE", 557.0, x)); assertTrue(Alerts.hit("STOP", 550.0, x)); assertFalse(Alerts.hit("BELOW", 549.0, x)); assertTrue(Alerts.hit("ENTRY", 552.0, x)); assertFalse(Alerts.hit("ENTRY", 560.0, x)) }
    @Test fun updateIsScheduledOnce() { Scheduler.next(ctx); Scheduler.next(ctx); val w = WorkManager.getInstance(ctx).getWorkInfosByTag("sync").get().filter { !it.state.isFinished }; assertEquals(1, w.size) }
    private fun Db.use(f: (Db) -> Unit) = try { f(this) } finally { close() }
}
