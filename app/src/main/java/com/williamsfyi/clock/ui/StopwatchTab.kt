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
    val started = w.running || total > 0
    // Like Google's Clock: the time, large; the laps as a row of cards; then Start/Stop, Reset and Lap, one under another.
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.weight(0.5f))
        Text(Fmt.lap(total), style = MaterialTheme.typography.displayLarge.merge(Tabular).copy(fontSize = 64.sp, fontWeight = FontWeight.Normal),
            textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
        LapStrip(w.laps, current, started)
        Spacer(Modifier.weight(0.4f))
        val stopColor = MaterialTheme.colorScheme.errorContainer
        Button(
            onClick = {
                if (w.running) saveStopwatch { sw, t -> if (!sw.running) null else sw.copy(running = false, startedAt = null, elapsed = ClockTime.elapsed(sw, t)) }
                else saveStopwatch { sw, t -> if (sw.running) null else sw.copy(running = true, startedAt = t) }
            },
            shapes = ButtonDefaults.shapes(),
            colors = if (w.running) ButtonDefaults.buttonColors(containerColor = stopColor, contentColor = MaterialTheme.colorScheme.onErrorContainer) else ButtonDefaults.buttonColors(),
            modifier = Modifier.fillMaxWidth().height(96.dp),
        ) { Text(if (w.running) "Stop" else if (total > 0) "Resume" else "Start", style = MaterialTheme.typography.headlineSmall) }
        Spacer(Modifier.height(10.dp))
        FilledTonalButton(onClick = { saveStopwatch { _, _ -> CStopwatch() } }, enabled = started, shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("Reset", style = MaterialTheme.typography.titleLarge) }
        Spacer(Modifier.height(10.dp))
        FilledTonalButton(
            onClick = { saveStopwatch { sw, t -> if (!sw.running) null else sw.copy(laps = sw.laps + (ClockTime.elapsed(sw, t) - sw.laps.sum()).coerceAtLeast(0)) } },
            enabled = w.running, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(64.dp),
        ) { Text("Lap", style = MaterialTheme.typography.titleLarge) }
        Spacer(Modifier.height(20.dp))
    }
}

/** The laps as small cards in a row, newest first: its number, the lap's time and the total so far. */
@Composable
private fun LapStrip(laps: List<Long>, current: Long, started: Boolean) {
    if (!started && laps.isEmpty()) { Spacer(Modifier.height(84.dp)); return }
    val fastest = if (laps.size >= 2) laps.indices.minBy { laps[it] } else -1
    val slowest = if (laps.size >= 2) laps.indices.maxBy { laps[it] } else -1
    val totals = laps.runningReduce { a, b -> a + b }
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(84.dp)) {
        item(key = "now") { LapCard(laps.size + 1, current, (totals.lastOrNull() ?: 0) + current, MaterialTheme.colorScheme.onSurface, live = true) }
        items(laps.size, key = { it }) { k ->
            val i = laps.size - 1 - k
            val color = when (i) { fastest -> ClockColors.fastest; slowest -> ClockColors.slowest; else -> MaterialTheme.colorScheme.onSurface }
            LapCard(i + 1, laps[i], totals[i], color, live = false)
        }
    }
}

@Composable
private fun LapCard(n: Int, lap: Long, total: Long, color: Color, live: Boolean) {
    Surface(shape = RoundedCornerShape(16.dp), color = if (live) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), modifier = Modifier.fillMaxHeight()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("%02d".format(n), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(Fmt.lap(lap), style = MaterialTheme.typography.titleSmall.merge(Tabular), color = color)
            Text(Fmt.lap(total), style = MaterialTheme.typography.labelMedium.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
