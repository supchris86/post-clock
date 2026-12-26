@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.williamsfyi.clock.sync.CStopwatch
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.ClockTime
import com.williamsfyi.clock.sync.Section
import com.williamsfyi.clock.sync.Snapshot
import kotlin.math.cos
import kotlin.math.sin

/** Digits that don't jiggle as they change. */
val Tabular = TextStyle(fontFeatureSettings = "tnum")

/** The launcher shortcut's Start stopwatch: starts it if it isn't running. */
fun startStopwatch() = saveStopwatch { sw, t -> if (sw.running) null else sw.copy(running = true, startedAt = t) }

private fun saveStopwatch(change: (CStopwatch, Long) -> CStopwatch?) = ClockRepo.edit(Section.STOPWATCH) { s ->
    val now = System.currentTimeMillis() + (ClockRepo.snapshot.value?.skew ?: 0)
    change(s.stopwatch, now)?.let { s.copy(stopwatch = it) }
}

@Composable
fun StopwatchTab(snap: Snapshot) {
    val w = snap.state.stopwatch
    val now = rememberNow(smooth = w.running)
    val total = ClockTime.elapsed(w, now + snap.skew)
    val done = w.laps.sum()
    val current = (total - done).coerceAtLeast(0)
    val pager = rememberPagerState { 2 }

    Column(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1.1f)) { page ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (page == 0) {
                    Text(Fmt.lap(total), style = MaterialTheme.typography.displayLarge.merge(Tabular).copy(fontSize = 76.sp, fontWeight = FontWeight.Light),
                        textAlign = TextAlign.Center, maxLines = 1)
                } else {
                    StopwatchFace(total, current.takeIf { w.laps.isNotEmpty() }, Modifier.fillMaxHeight(0.92f).aspectRatio(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Center) {
            repeat(2) { i -> Box(Modifier.padding(4.dp).size(8.dp).clip(CircleShape).background(if (pager.currentPage == i) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val canLap = w.running
            FilledTonalButton(
                onClick = {
                    if (canLap) saveStopwatch { sw, t -> if (!sw.running) null else sw.copy(laps = sw.laps + (ClockTime.elapsed(sw, t) - sw.laps.sum()).coerceAtLeast(0)) }
                    else saveStopwatch { _, _ -> CStopwatch() }
                },
                enabled = canLap || total > 0, shapes = ButtonDefaults.shapes(), modifier = Modifier.size(96.dp), contentPadding = PaddingValues(0.dp),
            ) { Text(if (canLap || total == 0L) "Lap" else "Reset", style = MaterialTheme.typography.titleMedium) }
            Button(
                onClick = {
                    if (w.running) saveStopwatch { sw, t -> if (!sw.running) null else sw.copy(running = false, startedAt = null, elapsed = ClockTime.elapsed(sw, t)) }
                    else saveStopwatch { sw, t -> if (sw.running) null else sw.copy(running = true, startedAt = t) }
                },
                shapes = ButtonDefaults.shapes(),
                colors = if (w.running) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
                modifier = Modifier.size(96.dp), contentPadding = PaddingValues(0.dp),
            ) { Text(if (w.running) "Stop" else "Start", style = MaterialTheme.typography.titleMedium) }
        }
        Laps(w.laps, current, running = w.running || total > 0, Modifier.weight(1f))
    }
}

@Composable
private fun Laps(laps: List<Long>, current: Long, running: Boolean, modifier: Modifier) {
    if (!running && laps.isEmpty()) { Spacer(modifier); return }
    val fastest = if (laps.size >= 2) laps.indices.minBy { laps[it] } else -1
    val slowest = if (laps.size >= 2) laps.indices.maxBy { laps[it] } else -1
    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        item(key = "now") { LapRow("Lap ${laps.size + 1}", current, MaterialTheme.colorScheme.onSurface) }
        items(laps.size, key = { it }) { k ->
            val i = laps.size - 1 - k
            val color = when (i) { fastest -> ClockColors.fastest; slowest -> ClockColors.slowest; else -> MaterialTheme.colorScheme.onSurface }
            HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            LapRow("Lap ${i + 1}", laps[i], color)
        }
    }
}

@Composable
private fun LapRow(name: String, ms: Long, color: Color) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp)) {
        Text(name, color = color, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(Fmt.lap(ms), color = color, style = MaterialTheme.typography.bodyLarge.merge(Tabular))
    }
}

/** The analog stopwatch: a 60-second dial with a 30-minute sub-dial, and a blue hand for the lap under way. */
@Composable
fun StopwatchFace(total: Long, lap: Long?, modifier: Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.surfaceContainer
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = center
        drawCircle(bg, r, c)
        for (i in 0 until 240) {
            rotate(i * 1.5f, c) {
                val long = i % 20 == 0; val mid = i % 4 == 0
                drawLine(if (long) ink else faint.copy(alpha = if (mid) 0.8f else 0.35f), Offset(c.x, c.y - r + 8.dp.toPx()),
                    Offset(c.x, c.y - r + (if (long) 22.dp else if (mid) 16.dp else 12.dp).toPx()), strokeWidth = (if (long) 2.dp else 1.dp).toPx(), cap = StrokeCap.Round)
            }
        }
        for (k in 1..12) {
            val a = Math.toRadians(k * 30.0 - 90); val rr = r - 40.dp.toPx()
            val l = measurer.measure("${k * 5}", TextStyle(fontSize = 15.sp, color = ink))
            drawText(l, topLeft = Offset(c.x + (rr * cos(a)).toFloat() - l.size.width / 2f, c.y + (rr * sin(a)).toFloat() - l.size.height / 2f))
        }
        // Minutes sub-dial.
        val sc = Offset(c.x, c.y + r * 0.36f); val sr = r * 0.2f
        drawCircle(faint.copy(alpha = 0.35f), sr, sc, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        for (i in 0 until 30) rotate(i * 12f, sc) { drawLine(faint, Offset(sc.x, sc.y - sr), Offset(sc.x, sc.y - sr + (if (i % 5 == 0) 7.dp else 4.dp).toPx()), 1.dp.toPx()) }
        rotate(((total / 60000f) % 30f) * 12f, sc) { drawLine(accent, sc, Offset(sc.x, sc.y - sr + 3.dp.toPx()), 2.dp.toPx(), StrokeCap.Round) }
        if (lap != null) hand(c, r, lap, Color(0xFF4285F4))
        hand(c, r, total, accent)
        drawCircle(accent, 5.dp.toPx(), c)
        drawCircle(bg, 2.dp.toPx(), c)
    }
}

private fun DrawScope.hand(c: Offset, r: Float, ms: Long, color: Color) {
    rotate(((ms % 60000) / 60000f) * 360f, c) {
        drawLine(color, Offset(c.x, c.y + 18.dp.toPx()), Offset(c.x, c.y - r + 10.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
}
