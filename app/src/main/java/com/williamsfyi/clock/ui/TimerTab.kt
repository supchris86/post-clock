@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.ClockTime
import com.williamsfyi.clock.sync.Section
import com.williamsfyi.clock.sync.Snapshot
import org.json.JSONObject

private fun serverNow() = System.currentTimeMillis() + (ClockRepo.snapshot.value?.skew ?: 0)

fun startTimer(seconds: Int) = ClockRepo.action(JSONObject().put("do", "timer").put("seconds", seconds)) { s ->
    s.copy(timer = s.timer.copy(duration = seconds, state = "running", endsAt = serverNow() + seconds * 1000L, remaining = null))
}

@Composable
fun TimerTab(snap: Snapshot) {
    val t = snap.state.timer
    val ringing = snap.state.ringing.any { it.kind == "timer" }
    if (t.state == "idle" && !ringing) TimerSetup(t.duration) else TimerRunning(snap)
}

/** Typing the length, like a phone keypad: digits fill in from the right (hh mm ss). */
@Composable
private fun TimerSetup(last: Int) {
    var digits by rememberSaveable { mutableStateOf("") }
    val padded = digits.padStart(6, '0')
    val h = padded.take(2).toInt(); val m = padded.substring(2, 4).toInt(); val s = padded.takeLast(2).toInt()
    val seconds = (h * 3600 + m * 60 + s).coerceAtMost(24 * 3600 - 1)
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(0.4f))
        Row(verticalAlignment = Alignment.Bottom) {
            listOf(padded.take(2) to "h", padded.substring(2, 4) to "m", padded.takeLast(2) to "s").forEach { (v, u) ->
                Text(v, style = MaterialTheme.typography.displayLarge.merge(Tabular).copy(fontSize = 52.sp, fontWeight = FontWeight.Light),
                    color = if (digits.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurface)
                Text(u, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp, end = 10.dp, bottom = 12.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val presets = listOf(60, 180, 300, 600, 900, 1800) + listOfNotNull(last.takeIf { it !in setOf(60, 180, 300, 600, 900, 1800) })
            presets.forEach { p ->
                SuggestionChip(onClick = { startTimer(p) }, label = { Text(if (p % 60 == 0) "${p / 60} min" else Fmt.clock(p * 1000L)) },
                    icon = { Icon(Icons.Rounded.Bolt, null, Modifier.size(16.dp)) })
            }
        }
        Spacer(Modifier.height(16.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "00", "0", "<")
        for (row in keys.chunked(3)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (k in row) {
                    FilledTonalButton(
                        onClick = {
                            digits = when (k) {
                                "<" -> digits.dropLast(1)
                                else -> (digits + k).trimStart('0').take(6)
                            }
                        },
                        shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(64.dp),
                        colors = if (k == "<") ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer) else ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        if (k == "<") Icon(Icons.AutoMirrored.Rounded.Backspace, "Delete") else Text(k, style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(4.dp))
        LargeFloatingActionButton(onClick = { if (seconds > 0) { startTimer(seconds); digits = "" } }, containerColor = if (seconds > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest) {
            Icon(Icons.Rounded.PlayArrow, "Start", Modifier.size(40.dp), tint = if (seconds > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline)
        }
        Spacer(Modifier.weight(0.3f))
    }
}

/** "5m Timer", "1h 30m Timer", "45s Timer". */
private fun timerName(seconds: Int): String {
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val sec = seconds % 60
    return listOfNotNull(h.takeIf { it > 0 }?.let { "${it}h" }, m.takeIf { it > 0 }?.let { "${it}m" }, sec.takeIf { it > 0 }?.let { "${it}s" }).joinToString(" ").ifEmpty { "0s" } + " Timer"
}

/**
 * The running timer as a card, like Google's Clock: its name and ✕ (cancel), a ring with the time left and a pause
 * (or play) button inside it, then +1:00 and restart. Mailflare keeps one timer, so there's one card.
 */
@Composable
private fun TimerRunning(snap: Snapshot) {
    val t = snap.state.timer
    val now = rememberNow(smooth = t.state == "running")
    // Done: Mailflare rings it, or (on this phone only) its time has run out.
    val ringing = snap.state.ringing.any { it.kind == "timer" } || (t.state == "running" && (t.endsAt ?: Long.MAX_VALUE) <= now + snap.skew)
    val left = if (ringing) 0L else ClockTime.remaining(t, now + snap.skew)
    val total = (t.duration * 1000L).coerceAtLeast(1)
    val fraction by animateFloatAsState((left.toFloat() / total).coerceIn(0f, 1f), label = "left")
    val scheme = MaterialTheme.colorScheme
    val track = scheme.surfaceContainerHighest
    val ring = if (ringing) scheme.error else scheme.primary
    val toggle = {
        ClockRepo.edit(Section.TIMER) { s ->
            val x = s.timer; val n = serverNow()
            when (x.state) {
                "running" -> s.copy(timer = x.copy(state = "paused", remaining = ((x.endsAt ?: n) - n).coerceAtLeast(0), endsAt = null))
                "paused" -> s.copy(timer = x.copy(state = "running", endsAt = n + (x.remaining ?: 0), remaining = null))
                else -> null
            }
        }
    }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(170.dp),
        contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "timer") {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(32.dp), color = scheme.surfaceContainer) {
                Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(timerName(t.duration), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1)
                        IconButton(onClick = {
                            if (ringing) ClockRepo.stop("timer")
                            ClockRepo.action(JSONObject().put("do", "timer-cancel")) { s -> s.copy(timer = s.timer.copy(state = "idle", endsAt = null, remaining = null)) }
                        }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, "Delete timer") }
                    }
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(4.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .then(if (ringing) Modifier else Modifier.clickable(onClickLabel = if (t.state == "running") "Pause" else "Resume") { toggle() }),
                        contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val w = 8.dp.toPx(); val gap = 14f
                            val o = androidx.compose.ui.geometry.Offset(w / 2, w / 2); val sz = androidx.compose.ui.geometry.Size(size.width - w, size.height - w)
                            val sweep = 360f * fraction
                            // what's left in colour from the top, what has run as a faint track after a small gap
                            if (sweep < 360f - gap * 2) drawArc(track, -90f + sweep + gap, 360f - sweep - gap * 2, false, topLeft = o, size = sz, style = Stroke(w, cap = StrokeCap.Round))
                            if (sweep > 0f) drawArc(ring, -90f, sweep, false, topLeft = o, size = sz, style = Stroke(w, cap = StrokeCap.Round))
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (ringing) "Time's up" else Fmt.clock(left),
                                style = (if (ringing) MaterialTheme.typography.titleLarge else MaterialTheme.typography.displaySmall).merge(Tabular).copy(fontWeight = FontWeight.Medium),
                                color = if (t.state == "paused") scheme.onSurfaceVariant else scheme.onSurface, textAlign = TextAlign.Center, maxLines = 1)
                            if (!ringing) Icon(if (t.state == "running") Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(40.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (ringing) Button(onClick = { ClockRepo.stop("timer") }, shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                        modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Stop", style = MaterialTheme.typography.titleMedium) }
                    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = {
                            ClockRepo.edit(Section.TIMER) { s ->
                                val x = s.timer
                                when (x.state) {
                                    "running" -> s.copy(timer = x.copy(endsAt = (x.endsAt ?: serverNow()) + 60_000, duration = (x.duration + 60).coerceAtMost(86399)))
                                    "paused" -> s.copy(timer = x.copy(remaining = (x.remaining ?: 0) + 60_000, duration = (x.duration + 60).coerceAtMost(86399)))
                                    else -> null
                                }
                            }
                        }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(52.dp)) { Text("+1:00", style = MaterialTheme.typography.titleMedium) }
                        FilledTonalIconButton(onClick = {
                            // restart from the full length, keeping it running or paused as it is
                            ClockRepo.edit(Section.TIMER) { s ->
                                val x = s.timer; val n = serverNow(); val full = x.duration * 1000L
                                when (x.state) {
                                    "running" -> s.copy(timer = x.copy(endsAt = n + full))
                                    "paused" -> s.copy(timer = x.copy(remaining = full))
                                    else -> null
                                }
                            }
                        }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.Replay, "Restart") }
                    }
                }
            }
        }
    }
}
