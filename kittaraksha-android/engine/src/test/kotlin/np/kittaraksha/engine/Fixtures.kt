package np.kittaraksha.engine
import java.time.LocalDate
import kotlin.random.Random
fun d(s: String): LocalDate = LocalDate.parse(s)
/** Reproducible random walk used only for structural tests, never shown as market data. */
fun walk(n: Int, seed: Int = 7, drift: Double = 0.001, start: Double = 500.0): List<Bar> { val r = Random(seed); var c = start; var day = d("2024-01-01"); val cal = NepseCalendar()
    return List(n) { val o = c * (1 + (r.nextDouble() - .5) * .01); c = o * (1 + drift + (r.nextDouble() - .5) * .05); val v = 20000 + r.nextInt(60000)
        val b = Bar(day, o, maxOf(o, c) * (1 + r.nextDouble() * .012), minOf(o, c) * (1 - r.nextDouble() * .012), c, v.toDouble(), v * c, VerifyStatus.CROSS_VERIFIED); day = cal.next(day); b } }
