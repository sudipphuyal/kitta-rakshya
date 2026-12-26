package np.kittaraksha.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import np.kittaraksha.engine.*

private val Dark = darkColorScheme(primary = Color(0xFFD9B650), onPrimary = Color(0xFF1C1600), primaryContainer = Color(0xFF3B3110), onPrimaryContainer = Color(0xFFF2DE9C), secondary = Color(0xFFC9B98A), background = Color(0xFF0E0E12), onBackground = Color(0xFFECE9E2),
    surface = Color(0xFF0E0E12), onSurface = Color(0xFFECE9E2), surfaceVariant = Color(0xFF1B1B22), onSurfaceVariant = Color(0xFFB9B5AA), surfaceContainer = Color(0xFF16161C), surfaceContainerHigh = Color(0xFF1F1F27), surfaceContainerHighest = Color(0xFF26262F), secondaryContainer = Color(0xFF3B3110), onSecondaryContainer = Color(0xFFF2DE9C), outline = Color(0xFF6D6959), outlineVariant = Color(0xFF33323A), error = Color(0xFFFF8A80))
private val Light = lightColorScheme(primary = Color(0xFF7A5C00), onPrimary = Color.White, primaryContainer = Color(0xFFF6E3A8), onPrimaryContainer = Color(0xFF261A00), background = Color(0xFFFBF9F4), onBackground = Color(0xFF1C1B18), surface = Color(0xFFFBF9F4), onSurface = Color(0xFF1C1B18), surfaceVariant = Color(0xFFEFEBE0), onSurfaceVariant = Color(0xFF504C41),
    surfaceContainer = Color(0xFFF3F0E7), surfaceContainerHigh = Color(0xFFEDE9DF), surfaceContainerHighest = Color(0xFFE7E3D8), secondaryContainer = Color(0xFFF6E3A8), onSecondaryContainer = Color(0xFF261A00), outline = Color(0xFF7F7A6B), outlineVariant = Color(0xFFD5D0C2), error = Color(0xFFB3261E))
val LocalDark = staticCompositionLocalOf { true }
@Composable fun KittaTheme(dark: Boolean, c: @Composable () -> Unit) = CompositionLocalProvider(LocalDark provides dark) { MaterialTheme(if (dark) Dark else Light, content = c) }
val up: Color @Composable get() = if (LocalDark.current) Color(0xFF63CF94) else Color(0xFF14713F)
val down: Color @Composable get() = if (LocalDark.current) Color(0xFFFF8A80) else Color(0xFFB3261E)
val dim: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
@Composable fun signed(x: Double) = if (x > 0) up else if (x < 0) down else dim
fun pct(x: Double) = (if (x > 0) "+" else "") + fmt(x) + "%"
fun npr(x: Double) = "NPR " + fmt(x)
/** Nepali units: arba (1,000,000,000) and crore (10,000,000). */
fun big(x: Double) = when { x >= 1e9 -> fmt(x / 1e9) + " arba"; x >= 1e7 -> fmt(x / 1e7) + " crore"; else -> fmt(x) }

@Composable fun Section(title: String, trailing: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit) = Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); trailing?.invoke() }; body() } }
@Composable fun KV(k: String, v: String, color: Color = Color.Unspecified) = Row(Modifier.fillMaxWidth()) { Text(k, Modifier.weight(1f), color = dim, style = MaterialTheme.typography.bodyMedium); Spacer(Modifier.width(12.dp)); Text(v, color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium) }
@Composable fun Note(t: String, color: Color = dim) = Text(t, color = color, style = MaterialTheme.typography.bodySmall)
@Composable fun Chips(items: List<String>, sel: String, on: (String) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items.forEach { FilterChip(it == sel, { on(it) }, { Text(it) }) } }
@Composable fun Field(label: String, v: String, on: (String) -> Unit, m: Modifier = Modifier.fillMaxWidth(), number: Boolean = false, error: String? = null) =
    OutlinedTextField(v, on, m, label = { Text(label) }, singleLine = true, isError = error != null, supportingText = error?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text))
@Composable fun Badge2(t: String, c: Color) = Surface(color = c.copy(alpha = .16f), contentColor = c, shape = MaterialTheme.shapes.small) { Text(t, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
@Composable fun DecisionBadge(d: Decision) = Badge2(d.name, when (d) { Decision.BUY -> up; Decision.WAIT -> MaterialTheme.colorScheme.primary; Decision.AVOID -> down })
fun statusText(s: VerifyStatus) = when (s) { VerifyStatus.CROSS_VERIFIED -> "Verified by both sources"; VerifyStatus.SINGLE_SOURCE_VERIFIED -> "One source only"; VerifyStatus.CONFLICT -> "Sources disagree"; VerifyStatus.QUARANTINED -> "Quarantined"; VerifyStatus.UNAVAILABLE -> "Unavailable" }
@Composable fun StatusBadge(s: VerifyStatus) = Badge2(statusText(s), when (s) { VerifyStatus.CROSS_VERIFIED -> up; VerifyStatus.SINGLE_SOURCE_VERIFIED -> MaterialTheme.colorScheme.primary; else -> down })
@Composable fun StockLine(r: StockRow, on: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = on).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(r.symbol, fontWeight = FontWeight.SemiBold); Text(r.name, color = dim, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
    Column(Modifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.End) { Text(fmt(r.last.close)); Text(pct(r.changePct), color = signed(r.changePct), style = MaterialTheme.typography.bodySmall) }
    Column(horizontalAlignment = Alignment.End) { if (r.sell != null) Badge2("SELL", down) else r.scan?.let { DecisionBadge(it.decision) } ?: Badge2("NO SCORE", dim); r.scan?.let { Text("${it.score.toInt()}/100", color = dim, style = MaterialTheme.typography.bodySmall) } } }

/** Candles with EMA lines, volume and a drag-to-inspect readout. */
@Composable fun PriceChart(a: Analysis, count: Int, isIndex: Boolean = false, levels: List<Double> = emptyList()) {
    val n = minOf(count, a.bars.size); if (n < 2) { Note("Not enough sessions for a chart."); return }
    val s = a.bars.size - n; var pick by remember(a, count) { mutableStateOf<Int?>(null) }
    val g = up; val r = down; val gold = MaterialTheme.colorScheme.primary; val grid = MaterialTheme.colorScheme.outlineVariant; val blue = if (LocalDark.current) Color(0xFF8AB4F8) else Color(0xFF2458B3)
    val sel = a.bars[s + (pick ?: (n - 1))]
    Text("${sel.date}   O ${fmt(sel.open)}  H ${fmt(sel.high)}  L ${fmt(sel.low)}  C ${fmt(sel.close)}" + if (isIndex) "" else "  V ${fmt(sel.volume)}", style = MaterialTheme.typography.bodySmall)
    val lo = (s until s + n).minOf { a.bars[it].low }; val hi = (s until s + n).maxOf { a.bars[it].high }; val span = (hi - lo).takeIf { it > 0 } ?: 1.0; val vm = (s until s + n).maxOf { a.bars[it].volume }.coerceAtLeast(1.0)
    fun at(x: Float, w: Int) = (x / w * n).toInt().coerceIn(0, n - 1)
    Canvas(Modifier.fillMaxWidth().height(260.dp).semantics { contentDescription = "Price chart, $n sessions, low ${fmt(lo)}, high ${fmt(hi)}, latest close ${fmt(a.close.last())}" }
        .pointerInput(a, count) { detectTapGestures { pick = at(it.x, size.width) } }.pointerInput(a, count) { detectHorizontalDragGestures { c, _ -> pick = at(c.position.x, size.width) } }) {
        val ph = size.height * if (isIndex) 1f else .8f; val w = size.width / n; fun y(p: Double) = (ph - (p - lo) / span * (ph - 8) - 4).toFloat()
        for (k in 0..4) drawLine(grid, Offset(0f, ph * k / 4), Offset(size.width, ph * k / 4), 1f)
        levels.filter { it in lo..hi }.forEach { drawLine(gold.copy(alpha = .5f), Offset(0f, y(it)), Offset(size.width, y(it)), 2f, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 10f))) }
        for (i in 0 until n) { val b = a.bars[s + i]; val x = i * w + w / 2; val c = if (b.close >= b.open) g else r
            drawLine(c, Offset(x, y(b.high)), Offset(x, y(b.low)), maxOf(1f, w * .12f)); val t = y(maxOf(b.open, b.close)); drawRect(c, Offset(x - w * .35f, t), Size(w * .7f, maxOf(1.5f, y(minOf(b.open, b.close)) - t)))
            if (!isIndex) { val h = (b.volume / vm * size.height * .16).toFloat(); drawRect(c.copy(alpha = .45f), Offset(x - w * .35f, size.height - h), Size(w * .7f, h)) } }
        fun line(v: DoubleArray, c: Color) { val p = Path(); var on = false; for (i in 0 until n) { val q = v[s + i]; if (q.isNaN() || q < lo - span || q > hi + span) { on = false; continue }; val x = i * w + w / 2; if (on) p.lineTo(x, y(q)) else p.moveTo(x, y(q)); on = true }; drawPath(p, c, style = Stroke(3f)) }
        line(a.ema20, gold); line(a.ema50, blue)
        pick?.let { drawLine(gold, Offset(it * w + w / 2, 0f), Offset(it * w + w / 2, size.height), 1.5f) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Text("EMA 20", color = gold, style = MaterialTheme.typography.labelMedium); Text("EMA 50", color = blue, style = MaterialTheme.typography.labelMedium); if (levels.isNotEmpty()) Note("Dashed: support and resistance") }
}
@Composable fun LineChart(v: List<Double>, label: String) { if (v.size < 2) { Note("At least two sessions are needed for this chart."); return }
    val c = MaterialTheme.colorScheme.primary; val lo = v.min(); val hi = v.max(); val sp = (hi - lo).takeIf { it > 0 } ?: 1.0
    Canvas(Modifier.fillMaxWidth().height(140.dp).semantics { contentDescription = "$label from ${fmt(v.first())} to ${fmt(v.last())}" }) { val p = Path(); v.forEachIndexed { i, x -> val o = Offset(size.width * i / (v.size - 1), (size.height - 6 - (x - lo) / sp * (size.height - 12)).toFloat()); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }; drawPath(p, c, style = Stroke(4f)) }
    Note("$label. Low ${fmt(lo)}, high ${fmt(hi)}") }
