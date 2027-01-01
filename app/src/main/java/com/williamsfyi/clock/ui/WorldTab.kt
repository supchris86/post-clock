@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.williamsfyi.clock.sync.CCity
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.Section
import com.williamsfyi.clock.sync.Snapshot
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Every place a person can add: the city from each time zone's name ("America/New_York" → New York). */
object Zones {
    data class Place(val tz: String, val name: String, val region: String)

    val all: List<Place> by lazy {
        ZoneId.getAvailableZoneIds()
            .filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && it.first().isUpperCase() }
            .map { Place(it, cityOf(it), it.substringBefore('/').replace('_', ' ')) }
            .sortedBy { it.name }
    }

    fun cityOf(tz: String) = tz.substringAfterLast('/').replace('_', ' ')
}

@Composable
fun WorldTab(snap: Snapshot) {
    val now = rememberNow(smooth = true)
    val here = ZoneId.systemDefault()
    var adding by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(bottom = 112.dp)) {
            item(key = "hero") {
                Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    RailwayClock(now, here, 232.dp)
                    Spacer(Modifier.height(20.dp))
                    val t = Instant.ofEpochMilli(now).atZone(here)
                    val (hm, ap) = Fmt.hm(t.hour, t.minute)
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(hm, style = MaterialTheme.typography.displayMediumEmphasized)
                        if (ap.isNotEmpty()) Text(" $ap", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 10.dp))
                    }
                    Text(Fmt.day(now, here), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (snap.state.cities.isEmpty()) item(key = "empty") {
                EmptyState(Icons.Rounded.Public, "No cities yet", "Add the places you keep in touch with to see their time at a glance.")
            }
            val cities = snap.state.cities
            itemsIndexedCities(cities, now, here)
        }
        MediumFloatingActionButton(onClick = { adding = true }, modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)) {
            Icon(Icons.Rounded.Add, "Add city", Modifier.size(28.dp))
        }
    }
    if (adding) AddCitySheet(onDismiss = { adding = false }) { place ->
        adding = false
        val id = ClockRepo.newId()
        ClockRepo.edit(Section.CITIES) { s -> if (s.cities.any { it.tz == place.tz && it.name == place.name }) null else s.copy(cities = s.cities + CCity(id, place.tz, place.name)) }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.itemsIndexedCities(cities: List<CCity>, now: Long, here: ZoneId) {
    items(cities.size, key = { cities[it].id }) { i -> CityRow(cities, i, now, here, Modifier.animateItem()) }
}

@Composable
private fun CityRow(cities: List<CCity>, i: Int, now: Long, here: ZoneId, modifier: Modifier) {
    val c = cities[i]
    val zone = runCatching { ZoneId.of(c.tz) }.getOrDefault(here)
    val there = Instant.ofEpochMilli(now).atZone(zone)
    val home = Instant.ofEpochMilli(now).atZone(here)
    val days = ChronoUnit.DAYS.between(home.toLocalDate(), there.toLocalDate())
    val diffMin = (there.offset.totalSeconds - home.offset.totalSeconds) / 60
    val diff = when {
        diffMin == 0 -> "Same time"
        diffMin % 60 == 0 -> "%+d hr".format(diffMin / 60)
        else -> "%+d:%02d hr".format(diffMin / 60, kotlin.math.abs(diffMin % 60))
    }
    val day = when (days) { 0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"; else -> there.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() } }
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        SegmentedListItem(
            onClick = { menu = true },
            shapes = ListItemDefaults.segmentedShapes(i, cities.size),
            leadingContent = { RailwayClock(now, zone, 52.dp, night = isNight(now, zone), seconds = false) },
            supportingContent = { Text("$day, $diff") },
            trailingContent = {
                val (hm, ap) = Fmt.hm(there.hour, there.minute)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(hm, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Light)
                    if (ap.isNotEmpty()) Text(" $ap", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(bottom = 6.dp))
                }
            },
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap),
        ) { Text(c.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (i > 0) DropdownMenuItem(text = { Text("Move up") }, leadingIcon = { Icon(Icons.Rounded.ArrowUpward, null) }, onClick = { menu = false; move(c.id, -1) })
            if (i < cities.size - 1) DropdownMenuItem(text = { Text("Move down") }, leadingIcon = { Icon(Icons.Rounded.ArrowDownward, null) }, onClick = { menu = false; move(c.id, 1) })
            DropdownMenuItem(text = { Text("Remove") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = {
                menu = false
                ClockRepo.edit(Section.CITIES) { s -> s.copy(cities = s.cities.filterNot { it.id == c.id }) }
            })
        }
    }
}

private fun move(id: String, by: Int) = ClockRepo.edit(Section.CITIES) { s ->
    val l = s.cities.toMutableList()
    val i = l.indexOfFirst { it.id == id }
    val j = i + by
    if (i < 0 || j !in l.indices) null else { l.add(j, l.removeAt(i)); s.copy(cities = l) }
}

@Composable
fun AddCitySheet(onDismiss: () -> Unit, onPick: (Zones.Place) -> Unit) {
    var q by remember { mutableStateOf("") }
    val now = rememberNow()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Choose a city", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.padding(horizontal = 24.dp))
        OutlinedTextField(q, { q = it }, placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true,
            shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp))
        val list = remember(q) { Zones.all.filter { q.isBlank() || it.name.contains(q.trim(), true) || it.region.contains(q.trim(), true) } }
        LazyColumn(Modifier.fillMaxHeight(0.8f)) {
            items(list, key = { it.tz }) { p ->
                val zone = ZoneId.of(p.tz)
                ListItem(
                    headlineContent = { Text(p.name) },
                    supportingContent = { Text(p.region) },
                    trailingContent = { Text(Fmt.at(now, zone), style = MaterialTheme.typography.titleMedium) },
                    leadingContent = { RailwayClock(now, zone, 36.dp, night = isNight(now, zone), seconds = false) },
                    modifier = Modifier.clickableRow { onPick(p) },
                )
            }
        }
    }
}

fun Modifier.clickableRow(onClick: () -> Unit) = this.then(Modifier.clickable(onClick = onClick))
