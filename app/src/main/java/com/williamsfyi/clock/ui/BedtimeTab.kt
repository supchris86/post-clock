@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.williamsfyi.clock.sync.CBedtime
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.HM
import com.williamsfyi.clock.sync.Section
import com.williamsfyi.clock.sync.Snapshot
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private fun saveBedtime(change: (CBedtime) -> CBedtime) = ClockRepo.edit(Section.BEDTIME) { s -> s.copy(bedtime = change(s.bedtime)) }

@Composable
fun BedtimeTab(snap: Snapshot) {
    val b = snap.state.bedtime
    if (!b.setup) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState(Icons.Rounded.Bedtime, "Bedtime", "Choose when to go to bed and wake up. Post Clock reminds you before bed, wakes you gently, and keeps a record of your sleep — on every device.",
                shape = MaterialShapes.Sunny) {
                Button(onClick = { saveBedtime { it.copy(setup = true, enabled = true) } }, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(56.dp)) {
                    Text("Get started", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        var bed by remember(b.bed) { mutableStateOf(b.bed) }
        var wake by remember(b.wake) { mutableStateOf(b.wake) }
        val sleep = ((wake.minutes - bed.minutes) + 1440) % 1440
        Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(36.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TimeTile(Icons.Rounded.Bedtime, "Bedtime", bed)
                TimeTile(Icons.Rounded.Alarm, "Wake up", wake, end = true)
            }
            Spacer(Modifier.height(12.dp))
            SleepDial(bed, wake, enabled = b.enabled, onChange = { nb, nw -> bed = nb; wake = nw },
                onDone = { nb, nw -> saveBedtime { it.copy(bed = nb, wake = nw) } })
            Spacer(Modifier.height(8.dp))
            Text(Fmt.sleep(if (sleep == 0) 1440 else sleep), style = MaterialTheme.typography.headlineMediumEmphasized)
            Text(
                when { sleep in 1 until 7 * 60 -> "Less than the 7–9 hours most adults need"; sleep > 9 * 60 -> "More than most adults need"; else -> "A healthy night of sleep" },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionLabel("Schedule")
        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Bedtime schedule", style = MaterialTheme.typography.titleMedium)
                    Text(if (b.enabled) "Wakes you at ${Fmt.hmText(b.wake.h, b.wake.m)}" else "Off", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(b.enabled, { on -> saveBedtime { it.copy(enabled = on) } })
            }
            Spacer(Modifier.height(16.dp))
            Text("Days", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            DayPicker(b.days, { d -> saveBedtime { it.copy(days = d) } })
            Spacer(Modifier.height(16.dp))
            Text("Bedtime reminder", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val options = listOf(0 to "At bedtime", 15 to "15 min", 30 to "30 min", 45 to "45 min", 60 to "1 hr")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                options.forEachIndexed { i, (v, t) ->
                    ToggleButton(
                        checked = b.reminder == v, onCheckedChange = { saveBedtime { it.copy(reminder = v) } },
                        shapes = when (i) { 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes(); options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes(); else -> ButtonGroupDefaults.connectedMiddleButtonShapes() },
                        contentPadding = PaddingValues(horizontal = 2.dp), modifier = Modifier.weight(if (i == 0) 1.6f else 1f).height(44.dp),
                    ) { Text(t, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
                }
            }
        }

        SectionLabel("Sleep analysis")
        SleepChart(b, snap)
    }
}

@Composable
private fun TimeTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, t: HM, end: Boolean = false) {
    Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = ClockColors.sleep, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val (hm, ap) = Fmt.hm(t.h, t.m)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(hm, style = MaterialTheme.typography.headlineMediumEmphasized)
            if (ap.isNotEmpty()) Text(" $ap", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

/**
 * The 24-hour dial, as on clock.williamsfyi.com: the night drawn from the moon (bedtime) round to the bell (wake up).
 * Drag either end, or the night itself to move both; times step by 5 minutes.
 */
@Composable
fun SleepDial(bed: HM, wake: HM, enabled: Boolean, onChange: (HM, HM) -> Unit, onDone: (HM, HM) -> Unit) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    val face = MaterialTheme.colorScheme.surface
    val arc = if (enabled) listOf(ClockColors.sleep, MaterialTheme.colorScheme.primary) else listOf(ink.copy(alpha = 0.5f), ink.copy(alpha = 0.5f))
    val handle = MaterialTheme.colorScheme.surfaceBright
    val measurer = rememberTextMeasurer()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var px by remember { mutableStateOf(IntSize.Zero) }
    val cur = rememberUpdatedState(bed to wake)
    val dial = 280.dp
    val stroke = 44.dp

    fun angleOf(min: Int) = Math.toRadians(min / 1440.0 * 360 - 90)
    fun minOf(o: Offset, c: Offset): Int {
        val a = Math.toDegrees(atan2((o.y - c.y).toDouble(), (o.x - c.x).toDouble())) + 90
        val m = (((a + 360) % 360) / 360 * 1440).roundToInt()
        return ((m + 2) / 5 * 5) % 1440
    }

    Box(Modifier.size(dial).onSizeChanged { px = it }.pointerInput(Unit) {
        var which = 0 // 1 bedtime, 2 wake up, 3 both
        var grab = 0
        detectDragGestures(
            onDragStart = { o ->
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = size.width / 2f - with(density) { stroke.toPx() } / 2
                val (b0, w0) = cur.value
                fun pos(m: Int) = Offset(c.x + r * cos(angleOf(m)).toFloat(), c.y + r * sin(angleOf(m)).toFloat())
                val db = (o - pos(b0.minutes)).getDistance(); val dw = (o - pos(w0.minutes)).getDistance()
                val near = with(density) { 40.dp.toPx() }
                which = when { db < near && db <= dw -> 1; dw < near -> 2; else -> 3 }
                grab = minOf(o, c)
            },
            onDrag = { change, _ ->
                change.consume()
                val c = Offset(size.width / 2f, size.height / 2f)
                val m = minOf(change.position, c)
                val (b0, w0) = cur.value
                fun hm(x: Int) = ((x % 1440) + 1440).rem(1440).let { HM(it / 60, it % 60) }
                when (which) {
                    1 -> if (m != b0.minutes) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onChange(hm(m), w0) }
                    2 -> if (m != w0.minutes) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick); onChange(b0, hm(m)) }
                    else -> if (m != grab) {
                        val d = m - grab; grab = m
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onChange(hm(b0.minutes + d), hm(w0.minutes + d))
                    }
                }
            },
            onDragEnd = { val (b0, w0) = cur.value; onDone(b0, w0) },
        )
    }) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = stroke.toPx()
            val r = size.minDimension / 2 - sw / 2
            val c = center
            drawCircle(track, radius = r, center = c, style = Stroke(sw))
            drawCircle(face, radius = r - sw / 2, center = c)
            // Hour marks and the four main hours.
            for (h in 0 until 24) {
                rotate(h * 15f, c) {
                    val inner = r - sw / 2 - (if (h % 6 == 0) 14.dp else 8.dp).toPx()
                    drawLine(ink.copy(alpha = if (h % 6 == 0) 0.9f else 0.4f), Offset(c.x, c.y - r + sw / 2 + 4.dp.toPx()), Offset(c.x, c.y - inner),
                        strokeWidth = (if (h % 6 == 0) 2.5f else 1.5f).dp.toPx(), cap = StrokeCap.Round)
                }
            }
            val labels = listOf(0 to (if (Fmt.is24) "0" else "12AM"), 6 to (if (Fmt.is24) "6" else "6AM"), 12 to (if (Fmt.is24) "12" else "12PM"), 18 to (if (Fmt.is24) "18" else "6PM"))
            for ((h, t) in labels) {
                val a = Math.toRadians(h * 15.0 - 90)
                val rr = r - sw / 2 - 32.dp.toPx()
                val layout = measurer.measure(t, TextStyle(fontSize = 15.sp, color = ink))
                drawText(layout, topLeft = Offset(c.x + (rr * cos(a)).toFloat() - layout.size.width / 2f, c.y + (rr * sin(a)).toFloat() - layout.size.height / 2f))
            }
            // The night, from bedtime round to wake-up.
            val start = bed.minutes / 1440f * 360f - 90f
            val sweep = (((wake.minutes - bed.minutes) + 1440) % 1440).let { if (it == 0) 1440 else it } / 1440f * 360f
            drawArc(Brush.sweepGradient(arc, c), startAngle = start, sweepAngle = sweep, useCenter = false,
                topLeft = Offset(c.x - r, c.y - r), size = Size(r * 2, r * 2), style = Stroke(sw - 6.dp.toPx(), cap = StrokeCap.Round))
            for (m in listOf(bed.minutes, wake.minutes)) {
                val a = angleOf(m)
                drawCircle(handle, radius = sw / 2 - 6.dp.toPx(), center = Offset(c.x + (r * cos(a)).toFloat(), c.y + (r * sin(a)).toFloat()))
            }
        }
        // The moon and the bell on the ends of the night.
        if (px.width > 0) {
            val r = px.width / 2f - with(density) { stroke.toPx() } / 2
            for ((m, icon) in listOf(bed.minutes to Icons.Rounded.Bedtime, wake.minutes to Icons.Rounded.Notifications)) {
                val a = angleOf(m)
                val iconPx = with(density) { 22.dp.roundToPx() }
                Icon(icon, null, tint = ClockColors.sleep, modifier = Modifier.size(22.dp).offset {
                    IntOffset((px.width / 2f + r * cos(a).toFloat() - iconPx / 2f).roundToInt(), (px.height / 2f + r * sin(a).toFloat() - iconPx / 2f).roundToInt())
                })
            }
        }
    }
}

/** The last seven nights from bedtime to the wake-up being stopped, with the average, like iOS 10's Sleep Analysis. */
@Composable
private fun SleepChart(b: CBedtime, snap: Snapshot) {
    val nights = b.history.takeLast(7).filter { it.minutes in 1 until 1440 }
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(20.dp)) {
        if (nights.isEmpty()) {
            Text("Your sleep shows here once Bedtime has woken you up. It records the time from your bedtime to when you stop the wake-up alarm.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return@Column
        }
        val avg = nights.sumOf { it.minutes } / nights.size
        Text("Average", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Fmt.sleep(avg), style = MaterialTheme.typography.headlineSmallEmphasized)
        Spacer(Modifier.height(16.dp))
        val goal = b.sleepMinutes
        val top = maxOf(goal, nights.maxOf { it.minutes }) * 1.1f
        val bar = ClockColors.sleep
        val goalColor = MaterialTheme.colorScheme.outline
        Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
            for (n in nights) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Box(Modifier.width(22.dp).fillMaxHeight(n.minutes / top * 0.85f).clip(CircleShape).background(bar))
                    Spacer(Modifier.height(6.dp))
                    Text(java.time.Instant.ofEpochMilli(snap.local(n.wake)).atZone(java.time.ZoneId.systemDefault()).dayOfWeek.name.take(1),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(goalColor))
            Spacer(Modifier.width(8.dp))
            Text("Your schedule: ${Fmt.sleep(goal)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
