package np.kittaraksha.engine

import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * NEPSE trading calendar with dated rules. The week was Sunday-Thursday until 5 April 2026 and
 * is Monday-Friday from 6 April 2026. [closures] holds official holidays and extra closures.
 * Future holidays are only known once entered, so forward dates are "expected", not guaranteed.
 */
class NepseCalendar(val closures: Set<LocalDate> = emptySet(), val knownSessions: Set<LocalDate> = emptySet()) {
    fun tradingWeek(d: LocalDate): Set<DayOfWeek> = if (d < WEEK_CHANGE) OLD_WEEK else NEW_WEEK

    fun isTradingDay(d: LocalDate): Boolean = d in knownSessions || (d.dayOfWeek in tradingWeek(d) && d !in closures)

    fun next(d: LocalDate): LocalDate { var x = d.plusDays(1); while (!isTradingDay(x)) x = x.plusDays(1); return x }
    fun previous(d: LocalDate): LocalDate { var x = d.minusDays(1); while (!isTradingDay(x)) x = x.minusDays(1); return x }

    /** Trading sessions inside the next [days] CALENDAR days; often fewer than [days]. */
    fun sessionsWithin(from: LocalDate, days: Int = 7): List<LocalDate> =
        (1..days).map { from.plusDays(it.toLong()) }.filter(::isTradingDay)

    /** The newest session whose final prices should already be published at [now]. */
    fun expectedLatestSession(now: ZonedDateTime): LocalDate {
        val n = now.withZoneSameInstant(ZONE)
        val d = n.toLocalDate()
        return if (isTradingDay(d) && n.toLocalTime() >= EOD_READY) d else previous(d)
    }

    /** Sessions between the record we hold and the one we should hold. 0 means up to date. */
    fun sessionsBehind(latest: LocalDate, now: ZonedDateTime): Int {
        val expected = expectedLatestSession(now)
        var n = 0; var d = latest
        while (d < expected && n < 999) { d = d.plusDays(1); if (isTradingDay(d)) n++ }
        return n
    }

    fun freshness(latest: LocalDate?, now: ZonedDateTime): Freshness =
        if (latest == null) Freshness.UNAVAILABLE else if (sessionsBehind(latest, now) == 0) Freshness.EOD else Freshness.STALE

    fun isPreOpen(now: ZonedDateTime): Boolean {
        val n = now.withZoneSameInstant(ZONE)
        return isTradingDay(n.toLocalDate()) && n.toLocalTime() >= PRE_OPEN && n.toLocalTime() < OPEN
    }

    companion object {
        val ZONE: ZoneId = ZoneId.of("Asia/Kathmandu")
        val WEEK_CHANGE: LocalDate = LocalDate.of(2026, 4, 6)
        val OLD_WEEK = setOf(SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY)
        val NEW_WEEK = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
        val PRE_OPEN: LocalTime = LocalTime.of(10, 30)
        val OPEN: LocalTime = LocalTime.of(11, 0)
        /** The primary source usually publishes between 15:28 and 15:53. */
        val EOD_READY: LocalTime = LocalTime.of(16, 0)
        /** Requested update slots plus one morning slot, because the verifier publishes overnight. */
        val SYNC_SLOTS = listOf(LocalTime.of(7, 0), LocalTime.of(10, 55), LocalTime.of(13, 0), LocalTime.of(15, 30), LocalTime.of(16, 15))

        fun nextSlot(now: ZonedDateTime): ZonedDateTime {
            val n = now.withZoneSameInstant(ZONE)
            return SYNC_SLOTS.map { n.toLocalDate().atTime(it).atZone(ZONE) }.firstOrNull { it.isAfter(n) }
                ?: n.toLocalDate().plusDays(1).atTime(SYNC_SLOTS.first()).atZone(ZONE)
        }
    }
}
