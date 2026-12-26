package np.kittaraksha.engine

import java.time.LocalDate

/** One end-of-day price record. [turnover] is null when a provider does not publish it: never zero. */
data class Bar(
    val date: LocalDate, val open: Double, val high: Double, val low: Double, val close: Double,
    val volume: Double, val turnover: Double? = null,
    val status: VerifyStatus = VerifyStatus.UNAVAILABLE,
) {
    /** Null when the record is internally possible, otherwise the reason it is not. */
    fun geometryError(): String? = when {
        listOf(open, high, low, close).any { !it.isFinite() || it <= 0 } -> "price is missing or not positive"
        high < low -> "high is below low"
        high < maxOf(open, close) - EPS -> "high is below the open or close"
        low > minOf(open, close) + EPS -> "low is above the open or close"
        !volume.isFinite() || volume < 0 -> "volume is missing or negative"
        turnover != null && (!turnover.isFinite() || turnover < 0) -> "turnover is negative"
        else -> null
    }
    companion object { const val EPS = 1e-6 }
}

enum class VerifyStatus { CROSS_VERIFIED, SINGLE_SOURCE_VERIFIED, CONFLICT, UNAVAILABLE, QUARANTINED }
enum class Freshness { LIVE, DELAYED, EOD, STALE, UNAVAILABLE }
enum class Trend { UP, SIDEWAYS, DOWN, UNKNOWN }
enum class Regime { BULL, SIDEWAYS, BEAR, UNKNOWN }
enum class Decision { BUY, WAIT, AVOID }
