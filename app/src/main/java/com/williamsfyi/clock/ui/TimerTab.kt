@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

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

@Composable
private fun TimerRunning(snap: Snapshot) {
    val t = snap.state.timer
    val now = rememberNow(smooth = t.state == "running")
    // Done: Mailflare rings it, or (on this phone only) its time has run out.
    val ringing = snap.state.ringing.any { it.kind == "timer" } || (t.state == "running" && (t.endsAt ?: Long.MAX_VALUE) <= now + snap.skew)
    val left = if (ringing) 0L else ClockTime.remaining(t, now + snap.skew)
    val total = (t.duration * 1000L).coerceAtLeast(1)
    val fraction by animateFloatAsState((left.toFloat() / total).coerceIn(0f, 1f), label = "left")
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ring = if (ringing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(0.3f))
        Box(Modifier.fillMaxWidth(0.86f).aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 18.dp.toPx()
                drawArc(track, 0f, 360f, false, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w))
                drawArc(ring, -90f, 360f * fraction, false, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2), size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (ringing) "Time's up" else Fmt.clock(left), style = MaterialTheme.typography.displayMedium.merge(Tabular).copy(fontWeight = FontWeight.Light),
                    textAlign = TextAlign.Center, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                if (t.state == "running" && !ringing && t.endsAt != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Notifications, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(Fmt.at(snap.local(t.endsAt)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else if (t.state == "paused") Text("Paused", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.weight(0.2f))
        if (ringing) {
            Button(onClick = { ClockRepo.stop("timer") }, shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                modifier = Modifier.fillMaxWidth().height(72.dp)) { Icon(Icons.Rounded.Stop, null); Spacer(Modifier.width(8.dp)); Text("Stop", style = MaterialTheme.typography.titleLarge) }
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                ClockRepo.action(JSONObject().put("do", "timer-cancel")) { s -> s.copy(timer = s.timer.copy(state = "idle", endsAt = null, remaining = null)) }
            }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(64.dp)) { Text("Cancel") }
            FilledTonalButton(onClick = {
                ClockRepo.edit(Section.TIMER) { s ->
                    val x = s.timer
                    when (x.state) {
                        "running" -> s.copy(timer = x.copy(endsAt = (x.endsAt ?: serverNow()) + 60_000, duration = (x.duration + 60).coerceAtMost(86399)))
                        "paused" -> s.copy(timer = x.copy(remaining = (x.remaining ?: 0) + 60_000, duration = (x.duration + 60).coerceAtMost(86399)))
                        else -> null
                    }
                }
            }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(64.dp)) { Text("+1:00") }
            Button(onClick = {
                ClockRepo.edit(Section.TIMER) { s ->
                    val x = s.timer; val n = serverNow()
                    when (x.state) {
                        "running" -> s.copy(timer = x.copy(state = "paused", remaining = ((x.endsAt ?: n) - n).coerceAtLeast(0), endsAt = null))
                        "paused" -> s.copy(timer = x.copy(state = "running", endsAt = n + (x.remaining ?: 0), remaining = null))
                        else -> null
                    }
                }
            }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1.3f).height(64.dp)) {
                Icon(if (t.state == "running") Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text(if (t.state == "running") "Pause" else "Resume")
            }
        }
        Spacer(Modifier.weight(0.15f))
    }
}
