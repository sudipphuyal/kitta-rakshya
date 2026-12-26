package np.kittaraksha.engine
import kotlin.test.*
class SmcTest {
    @Test fun confirmedEventsNeverRepaint() { val b = walk(300, 11); val full = Smc.analyze(b).events; for (n in 40..300 step 9) assertEquals(full.filter { it.confirmedAt < n }.toSet(), Smc.analyze(b.take(n)).events.toSet()) }
    @Test fun allTypesAppear() { val seen = (1..30).flatMap { Smc.analyze(walk(400, it, 0.0)).events }.map { it.type }.toSet(); assertEquals(SmcType.entries.toSet(), seen) }
    @Test fun fairValueGap() { val x = listOf(Triple(10.0, 11.0, 9.0), Triple(11.0, 14.0, 11.0), Triple(14.0, 15.0, 13.0)).mapIndexed { i, t -> Bar(d("2026-01-01").plusDays(i.toLong()), t.first, t.second, t.third, t.first, 1.0) }; val e = Smc.analyze(x).events.single(); assertEquals(SmcEvent(SmcType.FVG_UP, 1, 2, 11.0, 13.0), e) }
}
