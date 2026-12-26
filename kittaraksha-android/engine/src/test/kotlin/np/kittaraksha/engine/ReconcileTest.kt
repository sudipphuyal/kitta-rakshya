package np.kittaraksha.engine
import np.kittaraksha.engine.Provider.*
import np.kittaraksha.engine.VerifyStatus.*
import kotlin.test.*
class ReconcileTest {
    private val day = d("2026-12-23"); private val b = Bar(day, 551.0, 555.0, 550.0, 555.0, 38719.0, 2.1e7)
    private fun o(p: Provider, x: Bar = b, adj: Boolean = false, s: String = "NABIL") = Observation(p, s, x, adj)
    private fun r(vararg x: Observation, idx: Boolean = false) = Reconciler.reconcile("NABIL", day, x.toList(), idx, NepseCalendar())
    @Test fun agreement() { val x = r(o(KARKI), o(NADIN, b.copy(turnover = null))); assertEquals(CROSS_VERIFIED, x.status); assertTrue("turnover checked by one source only" in x.notes) }
    @Test fun toleranceBoundary() { assertEquals(CROSS_VERIFIED, r(o(KARKI), o(NADIN, b.copy(low = 549.95))).status); assertEquals(CONFLICT, r(o(KARKI), o(NADIN, b.copy(low = 549.94))).status) }
    @Test fun volumeMustBeExact() { assertEquals(CONFLICT, r(o(KARKI), o(NADIN, b.copy(volume = 38718.0))).status) }
    @Test fun turnoverTolerance() { assertEquals(CROSS_VERIFIED, r(o(KARKI), o(NADIN, b.copy(turnover = 2.1e7 + 1))).status); assertEquals(CONFLICT, r(o(KARKI), o(NADIN, b.copy(turnover = 2.1e7 + 2))).status) }
    @Test fun neverAverages() { val x = r(o(KARKI), o(NADIN, b.copy(close = 554.0))); assertEquals(555.0, x.candidate!!.close); assertTrue(x.notes.any { "close differs" in it }) }
    @Test fun sameClusterIsNotIndependent() = assertEquals(SINGLE_SOURCE_VERIFIED, r(o(KARKI), o(SAMIR)).status)
    @Test fun providerFailure() { assertEquals(SINGLE_SOURCE_VERIFIED, r(o(NADIN)).status); assertEquals(UNAVAILABLE, r().status) }
    @Test fun duplicates() { assertEquals(CROSS_VERIFIED, r(o(KARKI), o(KARKI), o(NADIN)).status); assertEquals(QUARANTINED, r(o(KARKI), o(KARKI, b.copy(close = 554.0))).status) }
    @Test fun malformed() { assertEquals(QUARANTINED, r(o(KARKI, b.copy(high = 553.0))).status); assertEquals(QUARANTINED, r(o(KARKI, b.copy(open = Double.NaN))).status); assertEquals(SINGLE_SOURCE_VERIFIED, r(o(KARKI), o(NADIN, b.copy(high = 1.0))).status) }
    @Test fun adjustedRejected() = assertEquals(QUARANTINED, r(o(NADIN, adj = true)).status)
    @Test fun wrongDateOrSymbol() { assertEquals(QUARANTINED, r(o(KARKI, b.copy(date = d("2026-12-22")))).status); assertEquals(QUARANTINED, r(o(KARKI, s = "ADBL")).status) }
    @Test fun nonTradingDay() = assertEquals(QUARANTINED, Reconciler.reconcile("NABIL", d("2026-12-26"), listOf(o(KARKI, b.copy(date = d("2026-12-26")))), calendar = NepseCalendar()).status)
    @Test fun indexOpenIsAWarningOnly() { val x = r(o(KARKI), o(NADIN, b.copy(open = 552.0)), idx = true); assertEquals(CROSS_VERIFIED, x.status); assertTrue(x.notes.any { it.startsWith("Warning: open") }); assertEquals(CONFLICT, r(o(KARKI), o(NADIN, b.copy(close = 554.0)), idx = true).status) }
    @Test fun verifiedRecordSurvivesBadCandidates() { val old = b.copy(status = CROSS_VERIFIED)
        for (x in listOf(r(), r(o(KARKI, b.copy(high = 1.0))), r(o(KARKI, b.copy(close = 551.0)), o(NADIN)), r(o(KARKI, b.copy(close = 551.0))))) assertEquals(old, Reconciler.merge(old, x))
        assertEquals(CROSS_VERIFIED, Reconciler.merge(b.copy(status = SINGLE_SOURCE_VERIFIED), r(o(KARKI), o(NADIN)))!!.status); assertNull(Reconciler.merge(null, r(o(KARKI, b.copy(high = 1.0))))) }
}
