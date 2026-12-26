package np.kittaraksha.engine
import java.time.ZonedDateTime
import kotlin.test.*
class CalendarTest {
    private val c = NepseCalendar(setOf(d("2026-12-25")))
    private fun at(s: String) = ZonedDateTime.parse("$s+05:45[Asia/Kathmandu]")
    @Test fun weekChangedInApril2026() { assertTrue(c.isTradingDay(d("2026-04-05"))); assertFalse(c.isTradingDay(d("2026-04-03"))); assertTrue(c.isTradingDay(d("2026-04-10"))); assertFalse(c.isTradingDay(d("2026-04-12"))) }
    @Test fun sevenCalendarDaysAreNotSevenSessions() { assertEquals(listOf(d("2026-12-28"), d("2026-12-29"), d("2026-12-30"), d("2026-12-31"), d("2027-01-01")), c.sessionsWithin(d("2026-12-26"))) }
    @Test fun staleness() { assertEquals(Freshness.EOD, c.freshness(d("2026-12-24"), at("2026-12-26T10:00"))); assertEquals(1, c.sessionsBehind(d("2026-12-23"), at("2026-12-26T10:00")))
        assertEquals(0, c.sessionsBehind(d("2026-12-24"), at("2026-12-28T15:00"))); assertEquals(1, c.sessionsBehind(d("2026-12-24"), at("2026-12-28T16:05"))); assertEquals(Freshness.UNAVAILABLE, c.freshness(null, at("2026-12-28T15:00"))) }
    @Test fun preOpen() { assertTrue(c.isPreOpen(at("2026-12-28T10:55"))); assertFalse(c.isPreOpen(at("2026-12-28T11:00"))); assertFalse(c.isPreOpen(at("2026-12-26T10:55"))) }
    @Test fun slots() { assertEquals(at("2026-12-28T10:55").toInstant(), NepseCalendar.nextSlot(at("2026-12-28T07:00")).toInstant()); assertEquals(at("2026-12-29T07:00").toInstant(), NepseCalendar.nextSlot(at("2026-12-28T20:00")).toInstant()) }
}
