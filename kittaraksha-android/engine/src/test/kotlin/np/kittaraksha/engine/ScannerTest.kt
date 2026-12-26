package np.kittaraksha.engine
import kotlin.test.*
class ScannerTest {
    private val idx = Analysis(walk(400, 3, .002)); private val ctx = ScanContext(idx, true, 0, capital = 1e6)
    private fun buy(): Pair<Analysis, Int> { for (s in 1..80) { val a = Analysis(walk(400, s, .003)); for (i in 230 until 400) if (Scanner.evaluate(a, i, ctx)?.decision == Decision.BUY) return a to i }; fail("no BUY found in test data") }
    @Test fun weights() { assertEquals(100, Scanner.WEIGHTS.values.sum()); assertEquals(listOf(20, 15, 15, 15, 10, 10, 10, 5), Scanner.WEIGHTS.values.toList()) }
    @Test fun componentsStayInsideTheirWeights() { for (s in 1..15) { val a = Analysis(walk(400, s, .002)); for (i in 220 until 400 step 7) { val r = Scanner.evaluate(a, i, ctx)!!; assertEquals(Scanner.WEIGHTS.keys.toList(), r.components.map { it.name }); assertTrue(r.components.all { it.score in 0.0..it.max.toDouble() }); assertEquals(r.score, r.components.sumOf { it.score }, 1e-9) } } }
    @Test fun everyGateBlocksBuy() { val (a, i) = buy(); fun dec(c: ScanContext) = Scanner.evaluate(a, i, c)!!.decision
        for (c in listOf(ctx.copy(indexVerified = false), ctx.copy(sessionsBehind = 1), ctx.copy(preOpen = true), ctx.copy(portfolioDayPct = -2.0), ctx.copy(unexplainedGap = true), ctx.copy(index = null))) assertNotEquals(Decision.BUY, dec(c))
        for (st in VerifyStatus.entries.filter { it != VerifyStatus.CROSS_VERIFIED }) { val x = Analysis(a.bars.mapIndexed { j, b -> if (j == i) b.copy(status = st) else b }); assertNotEquals(Decision.BUY, Scanner.evaluate(x, i, ctx)!!.decision) }
        assertEquals(Decision.BUY, dec(ctx.copy(portfolioDayPct = -1.9))) }
    @Test fun riskThresholds() { assertEquals(listOf(RiskLevel.NORMAL, RiskLevel.CAUTION, RiskLevel.HIGH, RiskLevel.LOCKOUT, RiskLevel.NORMAL), listOf(-.99, -1.0, -1.5, -2.0, null).map(Scanner::riskLevel)) }
    @Test fun noLookahead() { val b = walk(400, 5, .002); val full = Analysis(b); for (i in 225 until 399 step 13) assertEquals(Scanner.evaluate(Analysis(b.take(i + 1)), i, ctx), Scanner.evaluate(full, i, ctx)) }
    @Test fun sellOnlyWhenHeld() { val a = Analysis(walk(300)); assertNull(Scanner.sellSignal(a, 299, 0.0, 1e9)); assertNotNull(Scanner.sellSignal(a, 299, 10.0, 1e9)) }
    @Test fun sizing() { val p = Scanner.size(500.0, 480.0, 1e6, ctx)!!; assertEquals(400, p.quantity); assertEquals("maximum allocation", p.limitedBy); assertEquals(0, Scanner.size(500.0, 480.0, 1e6, ctx.copy(cash = 0.0))!!.quantity); assertNull(Scanner.size(500.0, 500.0, 1e6, ctx)) }
}
