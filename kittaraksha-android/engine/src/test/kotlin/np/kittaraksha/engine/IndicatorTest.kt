package np.kittaraksha.engine
import kotlin.test.*
class IndicatorTest {
    @Test fun rsiMatchesPublishedWilderExample() {
        val x = doubleArrayOf(44.34, 44.09, 44.15, 43.61, 44.33, 44.83, 45.10, 45.42, 45.84, 46.08, 45.89, 46.03, 45.61, 46.28, 46.28, 46.00, 46.03)
        val r = Indicators.rsi(x); assertTrue(r[13].isNaN()); assertEquals(70.46, r[14], .01); assertEquals(66.25, r[15], .01); assertEquals(66.48, r[16], .01) }
    @Test fun emaSmaBollinger() {
        val x = DoubleArray(10) { it + 1.0 }
        assertEquals(2.0, Indicators.sma(x, 3)[2]); assertEquals(9.0, Indicators.sma(x, 3)[9]); assertEquals(9.0, Indicators.ema(x, 3)[9], 1e-9); assertTrue(Indicators.ema(x, 3)[1].isNaN())
        val b = Indicators.bollinger(doubleArrayOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0), 8); assertEquals(5.0, b.mid[7]); assertEquals(9.0, b.upper[7], 1e-9); assertEquals(1.0, b.lower[7], 1e-9) }
    @Test fun macdIsDifferenceOfEmas() { val x = walk(120).map { it.close }.toDoubleArray(); val m = Indicators.macd(x)
        assertTrue(m.line[24].isNaN()); assertFalse(m.line[25].isNaN()); assertTrue(m.signal[32].isNaN()); assertFalse(m.signal[33].isNaN()); assertEquals(Indicators.ema(x, 12)[100] - Indicators.ema(x, 26)[100], m.line[100], 1e-9) }
    @Test fun atrOfConstantRange() { val b = List(30) { Bar(d("2025-01-01").plusDays(it.toLong()), 100.0, 102.0, 98.0, 100.0, 1.0) }; assertEquals(4.0, Indicators.atr(b)[29], 1e-9) }
    @Test fun nothingLooksAhead() { val b = walk(400); val full = Analysis(b)
        for (n in listOf(230, 287, 351)) { val p = Analysis(b.take(n)); val i = n - 1
            for ((x, y) in listOf(full.ema20 to p.ema20, full.ema50 to p.ema50, full.sma200 to p.sma200, full.rsi to p.rsi, full.macd.hist to p.macd.hist, full.atr to p.atr, full.boll.upper to p.boll.upper, full.volatility to p.volatility)) assertEquals(y[i], x[i])
            assertEquals(p.supports(i), full.supports(i)); assertEquals(p.resistances(i), full.resistances(i)); assertEquals(p.divergence(i), full.divergence(i)); assertEquals(p.fib(i), full.fib(i)) } }
    @Test fun resampleKeepsTotals() { val b = walk(100); for (p in listOf(Indicators.Period.WEEKLY, Indicators.Period.MONTHLY)) { val r = Indicators.resample(b, p)
        assertEquals(b.sumOf { it.volume }, r.sumOf { it.volume }, 1e-3); assertEquals(b.maxOf { it.high }, r.maxOf { it.high }); assertTrue(r.all { it.geometryError() == null }) } }
    @Test fun fibonacciLevels() { val f = Indicators.fibonacci(100.0, 200.0); assertEquals(138.2, f.retracements[.618]!!, 1e-9); assertEquals(261.8, f.extensions[1.618]!!, 1e-9) }
}
