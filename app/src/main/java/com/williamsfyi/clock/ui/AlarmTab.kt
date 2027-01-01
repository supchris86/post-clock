@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

import androidx.compose.material3.MediumFloatingActionButton
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.best.deskclock.settings.PermissionsManagementActivity
import com.williamsfyi.clock.sync.CAlarm
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.ClockTime
import com.williamsfyi.clock.sync.Section
import com.williamsfyi.clock.sync.Snapshot

@Composable
fun AlarmTab(snap: Snapshot) {
    val context = LocalContext.current
    val now = rememberNow()
    var editing by remember { mutableStateOf<CAlarm?>(null) }
    var creating by remember { mutableStateOf(false) }
    // The launcher's "Create alarm" opens the new-alarm sheet straight away.
    LaunchedEffect(ClockActivity.newAlarm.value) { if (ClockActivity.newAlarm.value) { creating = true; ClockActivity.newAlarm.value = false } }
    var problem by remember { mutableStateOf(ringProblem(context)) }
    LifecycleResumeEffect(Unit) { problem = ringProblem(context); onPauseOrDispose { } }
    val s = snap.state
    val serverNow = now + snap.skew
    val next = s.alarms.mapNotNull { a -> ClockTime.nextRing(a, s.tz, serverNow)?.let { a to it } }.minByOrNull { it.second }
    val wake = ClockTime.nextWake(s.bedtime, s.tz, serverNow)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(bottom = 112.dp)) {
            if (problem != null) item(key = "problem") {
                Card(onClick = { context.startActivity(Intent(context, PermissionsManagementActivity::class.java)) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(problem!!, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text("Tap to let Post Clock ring on time.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
            item(key = "next") { NextAlarmCard(next?.first?.label, next?.second?.let { snap.local(it) }, wake?.let { snap.local(it) }, now) }
            if (s.alarms.isEmpty()) item(key = "empty") {
                EmptyState(Icons.Rounded.AlarmAdd, "No alarms", "Alarms you set here ring on this phone, on clock.williamsfyi.com and on your Pebble.", shape = MaterialShapes.SoftBurst)
            }
            val alarms = s.alarms.sortedWith(compareBy({ it.h }, { it.m }))
            items(alarms.size, key = { alarms[it].id }) { i ->
                AlarmRow(alarms[i], i, alarms.size, snap, serverNow, Modifier.animateItem()) { editing = alarms[i] }
            }
        }
        MediumFloatingActionButton(onClick = { creating = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
            Icon(Icons.Rounded.Add, "New alarm", Modifier.size(28.dp))
        }
    }
    if (creating || editing != null) AlarmSheet(editing, onDismiss = { creating = false; editing = null })
}

@Composable
private fun NextAlarmCard(label: String?, at: Long?, wake: Long?, now: Long) {
    val first = listOfNotNull(at?.let { (label ?: "Alarm") to it }, wake?.let { "Wake Up" to it }).minByOrNull { it.second }
    Row(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.primaryContainer).padding(24.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(MaterialShapes.Cookie12Sided.toShape()).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(if (first == null) Icons.Rounded.AlarmOff else Icons.Rounded.Alarm, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(20.dp))
        Column {
            if (first == null) {
                Text("No alarms on", style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("Sleep in.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            } else {
                Text("Next: ${first.first}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(Fmt.at(first.second), style = MaterialTheme.typography.headlineSmallEmphasized, color = MaterialTheme.colorScheme.onPrimaryContainer)
                Text("in " + Fmt.until(first.second - now), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun AlarmRow(a: CAlarm, i: Int, n: Int, snap: Snapshot, serverNow: Long, modifier: Modifier, onOpen: () -> Unit) {
    val (hm, ap) = Fmt.hm(a.h, a.m)
    val ringing = snap.state.ringing.any { it.key == "alarm:" + a.id }
    val sub = buildString {
        append(a.label.ifBlank { "Alarm" })
        append(" · ").append(Fmt.repeat(a.repeat).let { if (it == "Never") "Once" else it })
        if (a.enabled && a.snoozeUntil != null) append(" · snoozed until ").append(Fmt.at(snap.local(a.snoozeUntil)))
    }
    SegmentedListItem(
        onClick = onOpen,
        shapes = ListItemDefaults.segmentedShapes(i, n),
        supportingContent = { Text(sub, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            Switch(checked = a.enabled, onCheckedChange = { on ->
                ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms.map { if (it.id == a.id) it.copy(enabled = on, snoozeUntil = null) else it }) }
            })
        },
        leadingContent = if (ringing) { @Composable { Icon(Icons.Rounded.NotificationsActive, "Ringing", tint = MaterialTheme.colorScheme.primary) } } else null,
        modifier = modifier.padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap),
    ) {
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.alpha(if (a.enabled) 1f else 0.55f)) {
            Text(hm, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Light)
            if (ap.isNotEmpty()) Text(" $ap", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 6.dp))
        }
    }
}

/** New alarm or changing one: the time, repeat days, label, snooze, and delete. */
@Composable
fun AlarmSheet(alarm: CAlarm?, onDismiss: () -> Unit) {
    val now = remember { java.time.LocalTime.now() }
    val picker = rememberTimePickerState(alarm?.h ?: now.hour, alarm?.m ?: now.minute, is24Hour = Fmt.is24)
    var days by remember { mutableStateOf(alarm?.repeat ?: emptyList()) }
    var label by remember { mutableStateOf(alarm?.label?.takeIf { it != "Alarm" } ?: "") }
    var snooze by remember { mutableStateOf(alarm?.snooze ?: true) }
    val newId = remember { ClockRepo.newId() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (alarm == null) "New alarm" else "Edit alarm", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp))
            TimePicker(state = picker)
            Text("Repeat", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp))
            DayPicker(days, { days = it })
            Text(Fmt.repeat(days), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            OutlinedTextField(label, { label = it.take(80) }, label = { Text("Label") }, placeholder = { Text("Alarm") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Label, null) }, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Snooze, null)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Snooze", style = MaterialTheme.typography.titleMedium)
                    Text("9 minutes, everywhere", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(snooze, { snooze = it })
            }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (alarm != null) OutlinedButton(onClick = {
                    ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms.filterNot { it.id == alarm.id }) }
                    onDismiss()
                }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(56.dp)) {
                    Icon(Icons.Rounded.Delete, null); Spacer(Modifier.width(8.dp)); Text("Delete")
                }
                Button(onClick = {
                    val h = picker.hour; val m = picker.minute; val l = label.trim().ifEmpty { "Alarm" }; val d = days; val sn = snooze
                    if (alarm == null) {
                        ClockRepo.edit(Section.ALARMS) { s -> if (s.alarms.any { it.id == newId }) null else s.copy(alarms = s.alarms + CAlarm(newId, h, m, l, d, "Radar", sn, true)) }
                    } else {
                        ClockRepo.edit(Section.ALARMS) { s -> s.copy(alarms = s.alarms.map { if (it.id == alarm.id) it.copy(h = h, m = m, label = l, repeat = d, snooze = sn, enabled = true, snoozeUntil = null) else it }) }
                    }
                    onDismiss()
                }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).height(56.dp)) {
                    Icon(Icons.Rounded.Check, null); Spacer(Modifier.width(8.dp)); Text("Save")
                }
            }
        }
    }
}
