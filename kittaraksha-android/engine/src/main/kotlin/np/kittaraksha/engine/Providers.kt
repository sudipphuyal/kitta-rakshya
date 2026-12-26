package np.kittaraksha.engine

import java.time.LocalDate

class ProviderFormatException(m: String) : Exception(m)

/** Parsers check the payload itself: a successful download is not proof of valid market data. */
object Providers {
    fun splitCsv(line: String): List<String> {
        if ('"' !in line) return line.split(',')
        val out = ArrayList<String>(); val sb = StringBuilder(); var q = false; var i = 0
        while (i < line.length) { val c = line[i]
            when { c == '"' && q && i + 1 < line.length && line[i + 1] == '"' -> { sb.append('"'); i++ }
                c == '"' -> q = !q
                c == ',' && !q -> { out += sb.toString(); sb.clear() }
                else -> sb.append(c) }
            i++ }
        out += sb.toString(); return out
    }

    fun table(text: String, vararg need: String): List<Map<String, String>> {
        val lines = text.trimStart('\uFEFF').lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.toList()
        val head = splitCsv(lines.firstOrNull() ?: throw ProviderFormatException("The file is empty")).map { it.trim() }
        val miss = need.filter { it !in head }
        if (miss.isNotEmpty()) throw ProviderFormatException("Expected columns are missing: $miss")
        return lines.drop(1).map { l -> val c = splitCsv(l); head.indices.associate { head[it] to c.getOrElse(it) { "" }.trim() } }
    }

    private fun num(s: String?) = s?.replace(",", "")?.toDoubleOrNull() ?: Double.NaN
    private fun date(s: String?) = runCatching { LocalDate.parse(s!!.take(10)) }.getOrNull() ?: throw ProviderFormatException("Bad date: $s")

    fun karki(text: String, expectDate: LocalDate? = null): List<Observation> {
        val rows = table(text, "date", "symbol", "open", "high", "low", "close", "volume", "turnover").map { r ->
            Observation(Provider.KARKI, r["symbol"]!!, Bar(date(r["date"]), num(r["open"]), num(r["high"]), num(r["low"]), num(r["close"]),
                num(r["volume"]), num(r["turnover"]).takeIf { it.isFinite() }))
        }
        if (expectDate != null) {
            if (rows.any { it.bar.date != expectDate }) throw ProviderFormatException("The file for $expectDate contains another date")
            if (rows.size < 50) throw ProviderFormatException("Only ${rows.size} symbols: the file looks incomplete")
        }
        return rows
    }

    fun karkiIndex(text: String): List<Observation> = table(text, "date", "open", "high", "low", "close", "turnover").map { r ->
        Observation(Provider.KARKI, INDEX, Bar(date(r["date"]), num(r["open"]), num(r["high"]), num(r["low"]), num(r["close"]), 0.0, num(r["turnover"]).takeIf { it.isFinite() })) }

    /** Column order of the verifier's files, needed because partial downloads do not include the header. */
    const val NADIN_HEADER = "time,symbol,open,close,high,low,volume,category"

    /** [partial] text comes from the end of a file, so its first line may be cut and is dropped. */
    fun nadin(text: String, partial: Boolean = false, isIndex: Boolean = false, adjusted: Boolean = false): List<Observation> {
        val body = if (partial && !text.startsWith("time,")) NADIN_HEADER + "\n" + text.substringAfter('\n', "") else text
        return table(body, "time", "symbol", "open", "close", "high", "low", "volume").map { r ->
            val v = num(r["volume"])
            Observation(Provider.NADIN, if (isIndex) INDEX else r["symbol"]!!.let(::canonical),
                Bar(date(r["time"]), num(r["open"]), num(r["high"]), num(r["low"]), num(r["close"]), if (isIndex) 0.0 else v, if (isIndex) v else null), adjusted)
        }
    }
    /** The verifier writes GBD80_81 for GBD80/81. */
    fun canonical(s: String) = s.replace('_', '/')
    fun nadinFile(s: String) = s.replace('/', '_')
    fun dashFile(s: String) = s.replace(Regex("[^A-Za-z0-9]+"), "-")

    data class MarketSummary(val date: LocalDate, val turnover: Double, val shares: Double, val transactions: Double,
                             val scrips: Double, val marketCap: Double, val floatCap: Double)

    /** Reads the six market figures from ShareSansar's public market page. Any missing figure rejects the page. */
    fun marketSummary(html: String): MarketSummary {
        val text = html.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ")
        fun n(label: String): Double {
            val m = Regex(Regex.escape(label) + "\\s*(?:\\(Rs\\.\\))?\\s*([\\d,]+(?:\\.\\d+)?)( Millions)?", RegexOption.IGNORE_CASE).find(text)
                ?: throw ProviderFormatException("Market page has no value for \"$label\"")
            return num(m.groupValues[1]) * if (m.groupValues[2].isNotBlank()) 1e6 else 1.0
        }
        val d = Regex("As of\\s*:?\\s*(\\d{4}-\\d{2}-\\d{2})").find(text)?.groupValues?.get(1) ?: throw ProviderFormatException("Market page has no session date")
        return MarketSummary(date(d), n("Total Turnovers"), n("Total Traded Shares"), n("Total Transaction"), n("Total Scrips Traded"), n("Total Market Cap"), n("Floated Market Cap"))
    }

    const val INDEX = "NEPSE"
}
