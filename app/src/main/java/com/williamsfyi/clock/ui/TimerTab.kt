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
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { com.williamsfyi.clock.sync.ExtraTimers.init(ctx) }
    val extras by com.williamsfyi.clock.sync.ExtraTimers.list.collectAsState()
    val t = snap.state.timer
    val ringing = snap.state.ringing.any { it.kind == "timer" }
    val syncedActive = t.state != "idle" || ringing
    var adding by rememberSaveable { mutableStateOf(false) }
    // Starting one: the first uses Mailflare's synced timer; while that runs, more run on this phone.
    val start: (Int) -> Unit = { secs ->
        if (!syncedActive) startTimer(secs) else com.williamsfyi.clock.sync.ExtraTimers.start(ctx, secs, timerName(secs))
        adding = false
    }
    val anything = syncedActive || extras.isNotEmpty()
    if (!anything || adding) {
        if (adding && anything) androidx.activity.compose.BackHandler { adding = false }
        TimerSetup(t.duration, onStart = start, onCancel = if (adding && anything) ({ adding = false }) else null)
    } else TimerRunning(snap, syncedActive, extras, onAdd = { adding = true })
}

/** Typing the length, like a phone keypad: digits fill in from the right (hh mm ss). */
@Composable
private fun TimerSetup(last: Int, onStart: (Int) -> Unit, onCancel: (() -> Unit)?) {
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
                SuggestionChip(onClick = { onStart(p) }, label = { Text(if (p % 60 == 0) "${p / 60} min" else Fmt.clock(p * 1000L)) },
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        if (onCancel != null) TextButton(onClick = onCancel) { Text("Cancel") }
        LargeFloatingActionButton(onClick = { if (seconds > 0) { onStart(seconds); digits = "" } }, containerColor = if (seconds > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest) {
            Icon(Icons.Rounded.PlayArrow, "Start", Modifier.size(40.dp), tint = if (seconds > 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline)
        }
        if (onCancel != null) Spacer(Modifier.width(64.dp))
        }
        Spacer(Modifier.weight(0.3f))
    }
}

/** "5m Timer", "1h 30m Timer", "45s Timer". */
internal fun timerName(seconds: Int): String {
    val h = seconds / 3600; val m = (seconds % 3600) / 60; val sec = seconds % 60
    return listOfNotNull(h.takeIf { it > 0 }?.let { "${it}h" }, m.takeIf { it > 0 }?.let { "${it}m" }, sec.takeIf { it > 0 }?.let { "${it}s" }).joinToString(" ").ifEmpty { "0s" } + " Timer"
}

/**
 * The timers as cards, like Google's Clock: Mailflare's synced timer first, then any more started on this phone,
 * and a + to add another.
 */
@Composable
private fun TimerRunning(snap: Snapshot, syncedActive: Boolean, extras: List<com.best.deskclock.data.Timer>, onAdd: () -> Unit) {
    val t = snap.state.timer
    val anyRunning = t.state == "running" || extras.any { it.isRunning }
    val now = rememberNow(smooth = anyRunning)
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(170.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (syncedActive) item(key = "timer") { SyncedTimerCard(snap, now) }
            items(extras.size, key = { "extra-" + extras[it].id }) { i ->
                val x = extras[i]
                val ringing = x.isExpired || x.isMissed
                val left = if (ringing) 0L else x.remainingTime.coerceAtLeast(0)
                TimerCard(
                    name = x.label?.ifBlank { null } ?: timerName((x.totalLength / 1000).toInt()),
                    left = left, total = x.totalLength, running = x.isRunning, paused = x.isPaused || x.isReset, ringing = ringing,
                    onToggle = { com.williamsfyi.clock.sync.ExtraTimers.toggle(x) },
                    onClose = { com.williamsfyi.clock.sync.ExtraTimers.remove(x) },
                    onAddMinute = { com.williamsfyi.clock.sync.ExtraTimers.addMinute(x) },
                    onRestart = { com.williamsfyi.clock.sync.ExtraTimers.restart(x) },
                    onStop = { com.williamsfyi.clock.sync.ExtraTimers.stop(x) },
                )
            }
        }
        LargeFloatingActionButton(onClick = onAdd, containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp)) {
            Icon(Icons.Rounded.Add, "Add timer", Modifier.size(36.dp))
        }
    }
}

/** Mailflare's timer (synced with the web app, Post for Windows and Clock for Pebble). */
@Composable
private fun SyncedTimerCard(snap: Snapshot, now: Long) {
    val t = snap.state.timer
    // Done: Mailflare rings it, or (on this phone only) its time has run out.
    val ringing = snap.state.ringing.any { it.kind == "timer" } || (t.state == "running" && (t.endsAt ?: Long.MAX_VALUE) <= now + snap.skew)
    val left = if (ringing) 0L else ClockTime.remaining(t, now + snap.skew)
    TimerCard(
        name = timerName(t.duration), left = left, total = t.duration * 1000L, running = t.state == "running", paused = t.state == "paused", ringing = ringing,
        onToggle = {
            ClockRepo.edit(Section.TIMER) { s ->
                val x = s.timer; val n = serverNow()
                when (x.state) {
                    "running" -> s.copy(timer = x.copy(state = "paused", remaining = ((x.endsAt ?: n) - n).coerceAtLeast(0), endsAt = null))
                    "paused" -> s.copy(timer = x.copy(state = "running", endsAt = n + (x.remaining ?: 0), remaining = null))
                    else -> null
                }
            }
        },
        onClose = {
            if (ringing) ClockRepo.stop("timer")
            ClockRepo.action(JSONObject().put("do", "timer-cancel")) { s -> s.copy(timer = s.timer.copy(state = "idle", endsAt = null, remaining = null)) }
        },
        onAddMinute = {
            ClockRepo.edit(Section.TIMER) { s ->
                val x = s.timer
                when (x.state) {
                    "running" -> s.copy(timer = x.copy(endsAt = (x.endsAt ?: serverNow()) + 60_000, duration = (x.duration + 60).coerceAtMost(86399)))
                    "paused" -> s.copy(timer = x.copy(remaining = (x.remaining ?: 0) + 60_000, duration = (x.duration + 60).coerceAtMost(86399)))
                    else -> null
                }
            }
        },
        onRestart = {
            // restart from the full length, keeping it running or paused as it is
            ClockRepo.edit(Section.TIMER) { s ->
                val x = s.timer; val n = serverNow(); val full = x.duration * 1000L
                when (x.state) {
                    "running" -> s.copy(timer = x.copy(endsAt = n + full))
                    "paused" -> s.copy(timer = x.copy(remaining = full))
                    else -> null
                }
            }
        },
        onStop = { ClockRepo.stop("timer") },
    )
}

/**
 * One timer as a card: its name and ✕ (delete), a ring with the time left and a pause (or play) button inside
 * it, then +1:00 and restart; Stop while it rings.
 */
@Composable
private fun TimerCard(
    name: String, left: Long, total: Long, running: Boolean, paused: Boolean, ringing: Boolean,
    onToggle: () -> Unit, onClose: () -> Unit, onAddMinute: () -> Unit, onRestart: () -> Unit, onStop: () -> Unit,
) {
    val fraction by animateFloatAsState((left.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f), label = "left")
    val scheme = MaterialTheme.colorScheme
    val track = scheme.surfaceContainerHighest
    val ring = if (ringing) scheme.error else scheme.primary
    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(32.dp), color = scheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).padding(start = 6.dp), maxLines = 1)
                IconButton(onClick = onClose, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Close, "Delete timer") }
            }
            Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(4.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .then(if (ringing) Modifier else Modifier.clickable(onClickLabel = if (running) "Pause" else "Resume") { onToggle() }),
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
                        color = if (paused) scheme.onSurfaceVariant else scheme.onSurface, textAlign = TextAlign.Center, maxLines = 1)
                    if (!ringing) Icon(if (running) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(40.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            if (ringing) Button(onClick = onStop, shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError),
                modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Stop", style = MaterialTheme.typography.titleMedium) }
            else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onAddMinute, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(52.dp)) { Text("+1:00", style = MaterialTheme.typography.titleMedium) }
                FilledTonalIconButton(onClick = onRestart, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(52.dp)) { Icon(Icons.Rounded.Replay, "Restart") }
            }
        }
    }
}
