package app.event_scope.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import kotlin.math.roundToInt
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.event_scope.ui.theme.Ops
import app.event_scope.ui.theme.palette

private val PanelShape = RoundedCornerShape(2.dp)

/** Bordered panel with an optional title; [accentEdge] draws the 3 dp coloured left border used by the timer. */
@Composable
fun OpsPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    accentEdge: Color? = null,
    content: @Composable () -> Unit,
) {
    val c = Ops.colors
    // The edge is painted behind the content rather than measured with IntrinsicSize, which miscounts wrapped chip rows.
    Column(
        modifier.clip(PanelShape).background(c.panel).border(1.dp, c.border, PanelShape)
            .drawBehind { if (accentEdge != null) drawRect(accentEdge, size = Size(3.dp.toPx(), size.height)) }
            .padding(start = if (accentEdge != null) 3.dp else 0.dp).padding(8.dp),
    ) {
        if (title != null) {
            Text(title, color = c.textStrong, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 6.dp))
        }
        content()
    }
}

/** Key|value filter pill ("category | All"); at least 48 dp tall so it is easy to hit. */
@Composable
fun OpsChip(key: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ops.colors
    Row(
        modifier.heightIn(min = 48.dp).clip(PanelShape).border(1.dp, c.controlBorder, PanelShape).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(key, color = c.link, fontSize = 12.sp, modifier = Modifier.background(c.chipActive).padding(horizontal = 8.dp, vertical = 14.dp))
        Text("$value ▾", color = c.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 8.dp))
    }
}

@Composable
fun OpsKpi(title: String, value: String, color: Color, points: List<Float>, modifier: Modifier = Modifier, description: String = "$title $value") {
    OpsPanel(modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        Text(title, color = Ops.colors.text, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Text(value, color = color, fontSize = 30.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 2.dp))
        Sparkline(points, color, Modifier.fillMaxWidth().height(22.dp))
    }
}

@Composable
fun Sparkline(points: List<Float>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.clearAndSetSemantics { }) {
        if (points.size < 2) return@Canvas
        val lo = points.min(); val hi = points.max(); val span = (hi - lo).takeIf { it > 0f } ?: 1f
        val path = Path()
        points.forEachIndexed { i, p ->
            val x = size.width * i / (points.size - 1)
            val y = size.height - (p - lo) / span * size.height * 0.85f - size.height * 0.075f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round))
    }
}

/** Half-arc goal ring with the percentage in the middle. */
@Composable
fun OpsGoalRing(title: String, fraction: Float, color: Color, modifier: Modifier = Modifier, description: String) {
    val c = Ops.colors
    OpsPanel(modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        Text(title, color = c.text, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Box(Modifier.fillMaxWidth().height(56.dp).padding(top = 4.dp), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.fillMaxWidth().height(52.dp).clearAndSetSemantics { }) {
                val stroke = 8.dp.toPx()
                val d = minOf(size.width - stroke, (size.height - stroke / 2) * 2)
                val topLeft = Offset((size.width - d) / 2, stroke / 2)
                val arcSize = Size(d, d)
                drawArc(c.controlBorder, 180f, 180f, false, topLeft, arcSize, style = Stroke(stroke))
                drawArc(color, 180f, 180f * fraction.coerceIn(0f, 1f), false, topLeft, arcSize, style = Stroke(stroke))
            }
            Text("${(fraction * 100).toInt()}%", color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
    }
}

/** A chart series; a NaN point is a gap (no value), never drawn as zero. */
class Series(val points: List<Float>, val color: Color, val label: String, val dashed: Boolean = false)

/**
 * Time-series line chart: dashed grid, gradient area under the first series (when it has no gaps), optional dashed
 * target line. Values are normalised 0..1 by the caller; y-axis labels are supplied top to bottom.
 */
@Composable
fun OpsLineChart(
    series: List<Series>, yLabels: List<String>, description: String, modifier: Modifier = Modifier,
    target: Float? = null, targetLabel: String? = null, height: androidx.compose.ui.unit.Dp = 140.dp,
    onPoint: ((Int) -> Unit)? = null, actionLabels: List<String> = emptyList(),
) {
    val c = Ops.colors
    Column(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Column(Modifier.height(height), verticalArrangement = Arrangement.SpaceBetween) {
                yLabels.forEach { Text(it, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
            }
            val count = series.maxOfOrNull { it.points.size } ?: 0
            Canvas(
                Modifier.weight(1f).height(height).semantics { contentDescription = description; customActions = tapActions(actionLabels, onPoint) }
                    .then(if (onPoint != null) Modifier.pointerInput(count) {
                        detectTapGestures { o -> if (count > 0) onPoint((o.x / size.width * (count - 1)).roundToInt().coerceIn(0, count - 1)) }
                    } else Modifier),
            ) {
                val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
                // three lines, level with the three y-axis labels (top, middle, bottom)
                for (i in 0..2) drawLine(c.border, Offset(0f, size.height * i / 2), Offset(size.width, size.height * i / 2), 1.dp.toPx(), pathEffect = dash)
                fun x(i: Int, n: Int) = size.width * i / (n - 1).coerceAtLeast(1)
                fun y(p: Float) = size.height * (1 - p.coerceIn(0f, 1f))
                fun line(pts: List<Float>): Path = Path().apply {
                    var pen = false
                    pts.forEachIndexed { i, p ->
                        if (p.isNaN()) { pen = false; return@forEachIndexed }
                        if (!pen) { moveTo(x(i, pts.size), y(p)); pen = true } else lineTo(x(i, pts.size), y(p))
                    }
                }
                series.firstOrNull()?.takeIf { !it.dashed && it.points.size > 1 && it.points.none { p -> p.isNaN() } }?.let {
                    val area = line(it.points).apply { lineTo(size.width, size.height); lineTo(0f, size.height); close() }
                    drawPath(area, Brush.verticalGradient(listOf(it.color.copy(alpha = 0.35f), it.color.copy(alpha = 0f))))
                }
                series.forEach { sr ->
                    if (sr.points.size == 1 && !sr.points[0].isNaN()) drawCircle(sr.color, 3.dp.toPx(), Offset(size.width / 2, y(sr.points[0])))
                    else drawPath(line(sr.points), sr.color, style = Stroke(2.dp.toPx(), pathEffect = if (sr.dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())) else null))
                    // isolated points between gaps would otherwise vanish
                    sr.points.forEachIndexed { i, p ->
                        val lonely = !p.isNaN() && sr.points.getOrNull(i - 1)?.isNaN() != false && sr.points.getOrNull(i + 1)?.isNaN() != false
                        if (lonely && sr.points.size > 1) drawCircle(sr.color, 2.5.dp.toPx(), Offset(x(i, sr.points.size), y(p)))
                    }
                }
                target?.let {
                    drawLine(c.red, Offset(0f, y(it)), Offset(size.width, y(it)), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
                }
            }
        }
        Row(Modifier.padding(start = 22.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            series.forEach { Legend(it.label, it.color, dashed = it.dashed) }
            if (target != null && targetLabel != null) Legend(targetLabel, c.red, dashed = true)
        }
    }
}

/** Vertical bars, one per category or bucket; a null value is an empty slot. Tapping a bar reports its index. */
@Composable
fun OpsBarChart(
    values: List<Float?>, labels: List<String>, color: Color, description: String, modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 120.dp, maxLabel: String? = null, onBar: ((Int) -> Unit)? = null,
    actionLabels: List<String> = emptyList(), barColors: List<Color>? = null,
) {
    val c = Ops.colors
    val max = values.filterNotNull().maxOrNull()?.takeIf { it > 0f } ?: 1f
    Column(modifier) {
        if (maxLabel != null) Text(maxLabel, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(bottom = 2.dp))
        Canvas(
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = description; customActions = tapActions(actionLabels, onBar) }
                .then(if (onBar != null) Modifier.pointerInput(values.size) {
                    detectTapGestures { o -> if (values.isNotEmpty()) onBar((o.x / size.width * values.size).toInt().coerceIn(0, values.size - 1)) }
                } else Modifier),
        ) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val gap = (slot * 0.2f).coerceAtMost(6.dp.toPx())
            drawLine(c.border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            values.forEachIndexed { i, v ->
                if (v == null) return@forEachIndexed
                val h = (v / max * size.height).coerceAtLeast(if (v > 0) 2.dp.toPx() else 0f)
                drawRect(barColors?.getOrNull(i) ?: color, Offset(slot * i + gap / 2, size.height - h), Size((slot - gap).coerceAtLeast(1f), h))
            }
        }
        if (labels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                // First, middle and last label only: enough to read the axis without clutter.
                val shown = listOf(0, labels.size / 2, labels.size - 1).distinct()
                shown.forEach { Text(labels[it], color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
            }
        }
    }
}

/** Most TalkBack actions a chart offers; longer series are reached through a table widget. */
private const val MAX_CHART_ACTIONS = 40

/** One screen-reader action per bar or point (the tap gesture has no TalkBack equivalent); the latest ones when there are many. */
private fun tapActions(labels: List<String>, onTap: ((Int) -> Unit)?): List<CustomAccessibilityAction> {
    if (onTap == null) return emptyList()
    val from = (labels.size - MAX_CHART_ACTIONS).coerceAtLeast(0)
    return (from until labels.size).map { i -> CustomAccessibilityAction(labels[i]) { onTap(i); true } }
}

class Slice(val label: String, val value: Float, val formatted: String)

/** Pie with at most 6 slices plus "Other"; the legend rows are the accessible, tappable list. */
@Composable
fun OpsPieChart(slices: List<Slice>, otherLabel: String, description: String, modifier: Modifier = Modifier, onSlice: ((Int) -> Unit)? = null, donut: Boolean = false) {
    val c = Ops.colors
    val palette = c.palette
    val sorted = slices.filter { it.value > 0f }.sortedByDescending { it.value }
    val shown = if (sorted.size > 6) sorted.take(6) + Slice(otherLabel, sorted.drop(6).sumOf { it.value.toDouble() }.toFloat(), "") else sorted
    val total = shown.sumOf { it.value.toDouble() }.toFloat().takeIf { it > 0f } ?: 1f
    Row(modifier.semantics(mergeDescendants = false) { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(96.dp).clearAndSetSemantics { }) {
            var start = -90f
            shown.forEachIndexed { i, s ->
                val sweep = s.value / total * 360f
                val gapDeg = if (shown.size > 1) 1.5f else 0f
                if (donut) {
                    val w = size.minDimension * 0.22f
                    drawArc(palette[i % palette.size], start, sweep - gapDeg, false, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                } else drawArc(palette[i % palette.size], start, sweep - gapDeg, true)
                start += sweep
            }
        }
        Column(Modifier.weight(1f)) {
            shown.forEachIndexed { i, s ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (onSlice != null && i < sorted.size.coerceAtMost(6)) Modifier.clickable { onSlice(slices.indexOf(sorted[i])) } else Modifier),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(10.dp).background(palette[i % palette.size]))
                    Text(s.label, color = c.text, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
                    Text(if (s.formatted.isNotEmpty()) s.formatted else "%d%%".format((s.value / total * 100).roundToInt()), color = c.muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

/** Plain table of a result; rows are tappable (drill-down). Shows [maxRows] rows and says how many more there are. */
@Composable
fun OpsTable(header: List<String>, rows: List<List<String>>, maxRows: Int, moreLabel: String, modifier: Modifier = Modifier, onRow: ((Int) -> Unit)? = null) {
    val c = Ops.colors
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            header.forEachIndexed { i, h -> Text(h, color = c.muted, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, textAlign = if (i == 0) TextAlign.Start else TextAlign.End) }
        }
        rows.take(maxRows).forEachIndexed { r, row ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).then(if (onRow != null) Modifier.clickable { onRow(r) } else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                row.forEachIndexed { i, cell ->
                    Text(cell, color = c.text, fontSize = 12.sp, fontFamily = if (i == 0) null else FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 1, textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
                }
            }
        }
        if (rows.size > maxRows) Text(moreLabel, color = c.muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun RowScope.Legend(label: String, color: Color, dashed: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Canvas(Modifier.size(14.dp, 3.dp).clearAndSetSemantics { }) {
            val effect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.dp.toPx())) else null
            drawLine(color, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), pathEffect = effect)
        }
        Text(label, color = Ops.colors.text, fontSize = 11.sp)
    }
}

/** Strip of equal cells shaded by intensity (0..1); used for "events by hour of day". */
@Composable
fun OpsHeatStrip(levels: List<Float>, axis: List<String>, description: String, modifier: Modifier = Modifier) {
    val c = Ops.colors
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = description }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            levels.forEach { l ->
                Box(Modifier.weight(1f).height(14.dp).background(c.accent.copy(alpha = 0.2f + 0.8f * l.coerceIn(0f, 1f))))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            axis.forEach { Text(it, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
        }
    }
}

/** A running timer: orange edge, elapsed time in monospace and a Stop button. */
@Composable
fun OpsTimerPanel(label: String, elapsed: String, stopLabel: String, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val c = Ops.colors
    OpsPanel(modifier, accentEdge = c.orange) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = c.orange, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(elapsed, color = c.textStrong, fontSize = 24.sp, fontFamily = FontFamily.Monospace)
            }
            Box(
                Modifier.heightIn(min = 48.dp).clip(PanelShape).background(c.stop).clickable(onClick = onStop).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stopLabel, color = c.onStop, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
fun OpsOutlineBox(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).clip(PanelShape).border(BorderStroke(1.dp, Ops.colors.controlBorder), PanelShape),
        verticalAlignment = Alignment.CenterVertically, content = content,
    )
}

/** Filter chip that shows a check when selected, so the state never relies on colour alone, and is at least 48 dp tall. */
@Composable
fun OpsFilterChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit, modifier: Modifier = Modifier,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    androidx.compose.material3.FilterChip(
        selected, onClick, label, modifier.heightIn(min = 48.dp), trailingIcon = trailingIcon,
        leadingIcon = if (selected) ({ androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Check, null, Modifier.size(18.dp)) }) else null,
    )
}

enum class OpsButtonKind { Outline, Primary, Danger }

/** Text button, at least 48 dp tall: outlined by default, filled for the main action, red for a destructive one. */
@Composable
fun OpsButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, kind: OpsButtonKind = OpsButtonKind.Outline) {
    val c = Ops.colors
    val filled = kind == OpsButtonKind.Primary && enabled
    val accent = if (kind == OpsButtonKind.Danger) c.red else c.link
    val border = if (!enabled) c.border else if (filled) c.green else if (kind == OpsButtonKind.Danger) c.red else c.controlBorder
    Box(
        modifier.heightIn(min = 48.dp).clip(PanelShape).then(if (filled) Modifier.background(c.green) else Modifier).border(1.dp, border, PanelShape)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (!enabled) c.muted else if (filled) c.onAccent else accent, fontSize = 13.sp, fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Medium, softWrap = false, maxLines = 1) }
}

/** The half-arc of a goal ring with the percentage in the middle (no panel around it). */
@Composable
fun GoalRingArc(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    val c = Ops.colors
    Box(modifier.fillMaxWidth().height(56.dp), contentAlignment = Alignment.BottomCenter) {
        Canvas(Modifier.fillMaxWidth().height(52.dp).clearAndSetSemantics { }) {
            val stroke = 8.dp.toPx()
            val d = minOf(size.width - stroke, (size.height - stroke / 2) * 2)
            val topLeft = Offset((size.width - d) / 2, stroke / 2)
            drawArc(c.controlBorder, 180f, 180f, false, topLeft, Size(d, d), style = Stroke(stroke))
            drawArc(color, 180f, 180f * fraction.coerceIn(0f, 1f), false, topLeft, Size(d, d), style = Stroke(stroke))
        }
        Text("${(fraction * 100).toInt()}%", color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** One bar per column, split into stacked segments (one per series); a legend names the series. Tapping a bar reports its column. */
@Composable
fun OpsStackedBarChart(
    columns: List<List<Float>>, columnLabels: List<String>, seriesLabels: List<String>, description: String, modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 120.dp, onBar: ((Int) -> Unit)? = null, actionLabels: List<String> = emptyList(),
) {
    val c = Ops.colors
    val palette = c.palette
    val max = columns.maxOfOrNull { col -> col.sum() }?.takeIf { it > 0f } ?: 1f
    Column(modifier) {
        Canvas(
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = description; customActions = tapActions(actionLabels, onBar) }
                .then(if (onBar != null) Modifier.pointerInput(columns.size) {
                    detectTapGestures { o -> if (columns.isNotEmpty()) onBar((o.x / size.width * columns.size).toInt().coerceIn(0, columns.size - 1)) }
                } else Modifier),
        ) {
            val n = columns.size.coerceAtLeast(1)
            val slot = size.width / n
            val gap = (slot * 0.2f).coerceAtMost(6.dp.toPx())
            drawLine(c.border, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            columns.forEachIndexed { i, col ->
                var top = size.height
                col.forEachIndexed { j, v ->
                    if (v <= 0f) return@forEachIndexed
                    val h = (v / max * size.height).coerceAtLeast(1.dp.toPx())
                    top -= h
                    // a thin panel-coloured seam between segments, so neighbours are told apart by more than hue
                    drawRect(palette[j % palette.size], Offset(slot * i + gap / 2, top), Size((slot - gap).coerceAtLeast(1f), (h - 1.dp.toPx()).coerceAtLeast(1f)))
                }
            }
        }
        if (columnLabels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(0, columnLabels.size / 2, columnLabels.size - 1).distinct().forEach { Text(columnLabels[it], color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            seriesLabels.take(6).forEachIndexed { j, l ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(10.dp).background(palette[j % palette.size]))
                    Text(l, color = c.text, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }
}

/**
 * Grid of cells shaded by value (0..1, null = no value). The max cell's label and the low/high value labels are
 * printed, so shade is never the only cue; tapping a cell, or its TalkBack action, reports (row, column).
 */
@Composable
fun OpsHeatmap(
    rowLabels: List<String>, colLabels: List<String>, levels: List<List<Float?>>, lowLabel: String, highLabel: String, peakLabel: String,
    description: String, modifier: Modifier = Modifier, onCell: ((Int, Int) -> Unit)? = null, cellLabels: List<Pair<Pair<Int, Int>, String>> = emptyList(),
) {
    val c = Ops.colors
    val cell = 14.dp
    val actions = if (onCell == null) emptyList() else cellLabels.takeLast(MAX_CHART_ACTIONS).map { (pos, label) ->
        CustomAccessibilityAction(label) { onCell(pos.first, pos.second); true }
    }
    Column(modifier.semantics { contentDescription = description; customActions = actions }) {
        Row(Modifier.padding(start = 36.dp, bottom = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            colLabels.forEachIndexed { j, l ->
                // label every few columns so a 24-hour axis stays readable
                val show = colLabels.size <= 8 || j % 6 == 0
                Box(Modifier.width(cell)) { if (show) Text(l, color = c.muted, fontSize = 8.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible) }
            }
        }
        rowLabels.forEachIndexed { i, rl ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(vertical = 1.dp)) {
                Text(rl, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1, modifier = Modifier.width(34.dp))
                colLabels.indices.forEach { j ->
                    val l = levels.getOrNull(i)?.getOrNull(j)
                    Box(
                        Modifier.size(cell).clip(RoundedCornerShape(2.dp))
                            .background(if (l == null) c.border.copy(alpha = 0.4f) else c.accent.copy(alpha = 0.18f + 0.82f * l.coerceIn(0f, 1f)))
                            .then(if (onCell != null && l != null) Modifier.clickable { onCell(i, j) } else Modifier)
                            .clearAndSetSemantics { },
                    )
                }
            }
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(lowLabel, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Box(Modifier.width(60.dp).height(8.dp).background(Brush.horizontalGradient(listOf(c.accent.copy(alpha = 0.18f), c.accent))))
            Text(highLabel, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Text(peakLabel, color = c.text, fontSize = 10.sp, modifier = Modifier.padding(start = 6.dp))
        }
    }
}

/** Half-arc gauge: the value in the middle and the scale's ends underneath, so the colour is never the only cue. */
@Composable
fun OpsGauge(fraction: Float, valueText: String, minLabel: String, maxLabel: String, color: Color, description: String, modifier: Modifier = Modifier, status: String? = null) {
    val c = Ops.colors
    Column(modifier.semantics(mergeDescendants = true) { contentDescription = description }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.BottomCenter) {
            Canvas(Modifier.fillMaxWidth().height(60.dp).clearAndSetSemantics { }) {
                val stroke = 10.dp.toPx()
                val d = minOf(size.width - stroke, (size.height - stroke / 2) * 2)
                val topLeft = Offset((size.width - d) / 2, stroke / 2)
                val arc = Size(d, d)
                drawArc(c.controlBorder, 180f, 180f, false, topLeft, arc, style = Stroke(stroke))
                drawArc(color, 180f, 180f * fraction.coerceIn(0f, 1f), false, topLeft, arc, style = Stroke(stroke))
            }
            Text((status?.let { "$it " }.orEmpty()) + valueText, color = color, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(minLabel, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
            Text(maxLabel, color = c.muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
    }
}
