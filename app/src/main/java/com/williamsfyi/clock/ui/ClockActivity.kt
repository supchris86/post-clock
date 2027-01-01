@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.williamsfyi.clock.ui

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.best.deskclock.settings.PermissionsManagementActivity
import com.best.deskclock.settings.SettingsActivity
import com.williamsfyi.clock.sync.ClockNotify
import com.williamsfyi.clock.sync.ClockPush
import com.williamsfyi.clock.sync.ClockRepo
import com.williamsfyi.clock.sync.ClockSession
import com.williamsfyi.clock.sync.ClockWorker
import com.williamsfyi.clock.sync.MailflareSignIn
import java.time.ZoneId
import kotlinx.coroutines.launch

/** Post Clock: World Clock, Alarms, Bedtime, Stopwatch and Timer, synced with Mailflare's Clock. */
class ClockActivity : ComponentActivity() {
    private val tab = mutableStateOf(Tab.ALARM)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ClockRepo.init(this)
        Fmt.init(this)
        pick(intent)
        setContent { PostClockTheme { ClockApp(tab) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pick(intent)
    }

    private fun pick(intent: Intent?) {
        // Press and hold on the launcher icon, like Google Clock: Create alarm, Create timer, Start stopwatch, Start screen saver.
        when (intent?.getStringExtra(EXTRA_ACTION)) {
            "new_alarm" -> { tab.value = Tab.ALARM; newAlarm.value = true }
            "new_timer" -> tab.value = Tab.TIMER
            "stopwatch" -> { tab.value = Tab.STOPWATCH; startStopwatch() }
            "screensaver" -> runCatching { startActivity(Intent(this, com.best.deskclock.screensaver.ScreensaverActivity::class.java)) }
        }
        intent?.removeExtra(EXTRA_ACTION)
        val t = intent?.getStringExtra(EXTRA_TAB) ?: return
        tab.value = Tab.entries.firstOrNull { it.key == t } ?: tab.value
    }

    companion object {
        const val EXTRA_TAB = "post_clock_tab"
        const val EXTRA_ACTION = "post_clock_action"
        /** Set by the "Create alarm" shortcut; the Alarms tab opens its new-alarm sheet and clears it. */
        val newAlarm = mutableStateOf(false)

        /** Clock's own screens open Post Clock's at the matching tab (Clock's tab names: ALARMS, CLOCKS, TIMERS, STOPWATCH). */
        @JvmStatic
        fun forward(from: Activity, clockTab: String?) {
            val key = when (clockTab) { "CLOCKS" -> "world"; "TIMERS" -> "timer"; "STOPWATCH" -> "stopwatch"; else -> "alarm" }
            from.startActivity(Intent(from, ClockActivity::class.java).putExtra(EXTRA_TAB, key).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }
}

enum class Tab(val key: String, val label: String, val selected: ImageVector, val unselected: ImageVector) {
    WORLD("world", "World Clock", Icons.Filled.Language, Icons.Outlined.Language),
    ALARM("alarm", "Alarms", Icons.Filled.Alarm, Icons.Outlined.Alarm),
    BEDTIME("bedtime", "Bedtime", Icons.Filled.Bedtime, Icons.Outlined.Bedtime),
    STOPWATCH("stopwatch", "Stopwatch", Icons.Filled.Timer, Icons.Outlined.Timer),
    TIMER("timer", "Timers", Icons.Filled.HourglassBottom, Icons.Outlined.HourglassEmpty),
}

@Composable
fun ClockApp(tab: MutableState<Tab>) {
    val status by ClockRepo.status.collectAsState()
    var settings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val signedIn = status != ClockRepo.Status.SIGNED_OUT || ClockRepo.offlineDemo
    // Signing in is optional: the first time, Post Clock offers it, with "on this phone only" beside it.
    var phoneOnly by rememberSaveable { mutableStateOf(ClockSession.localChosen(context)) }
    var signingIn by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(signedIn) { if (signedIn) signingIn = false }
    LaunchedEffect(status) { phoneOnly = ClockSession.localChosen(context) }

    LifecycleResumeEffect(signedIn) {
        Fmt.init(context)
        if (signedIn && !ClockRepo.offlineDemo) ClockRepo.refreshSoon()
        onPauseOrDispose { }
    }

    val motion = MaterialTheme.motionScheme
    AnimatedContent(targetState = when { !signedIn && (signingIn || !phoneOnly) -> 0; settings -> 2; else -> 1 }, transitionSpec = {
        (fadeIn(motion.defaultEffectsSpec()) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(motion.fastEffectsSpec())
    }, label = "screen") { screen ->
        when (screen) {
            0 -> {
                if (signingIn) BackHandler { signingIn = false }
                SignInScreen(
                    onPhoneOnly = { ClockSession.chooseLocal(context); phoneOnly = true; signingIn = false },
                    onBack = if (signingIn) ({ signingIn = false }) else null,
                )
            }
            2 -> { BackHandler { settings = false }; SettingsScreen(onBack = { settings = false }, onSignIn = { signingIn = true }) }
            else -> HomeScreen(tab, onSettings = { settings = true })
        }
    }
}

@Composable
fun HomeScreen(tab: MutableState<Tab>, onSettings: () -> Unit) {
    val snapshot by ClockRepo.snapshot.collectAsState()
    val status by ClockRepo.status.collectAsState()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val offline: (@Composable () -> Unit)? = if (status == ClockRepo.Status.OFFLINE) { @Composable { Text("Offline · changes sync when you're back") } } else null
    Scaffold(
        modifier = Modifier.nestedScrollFor(scroll),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(tab.value.label) },
                subtitle = offline,
                actions = {
                    if (status == ClockRepo.Status.SYNCING) LoadingIndicator(Modifier.size(36.dp))
                    IconButton(onClick = onSettings, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Settings, "Settings") }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            ShortNavigationBar {
                Tab.entries.forEach { t ->
                    ShortNavigationBarItem(
                        selected = tab.value == t,
                        onClick = { tab.value = t },
                        icon = { Icon(if (tab.value == t) t.selected else t.unselected, contentDescription = null) },
                        label = { Text(t.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        val snap = snapshot
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (snap == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp)) }
            } else {
                val motion = MaterialTheme.motionScheme
                AnimatedContent(targetState = tab.value, transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(motion.defaultSpatialSpec()) { w -> dir * w / 6 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                        fadeOut(motion.fastEffectsSpec())
                }, label = "tab") { t ->
                    when (t) {
                        Tab.WORLD -> WorldTab(snap)
                        Tab.ALARM -> AlarmTab(snap)
                        Tab.BEDTIME -> BedtimeTab(snap)
                        Tab.STOPWATCH -> StopwatchTab(snap)
                        Tab.TIMER -> TimerTab(snap)
                    }
                }
            }
        }
    }
}

fun Modifier.nestedScrollFor(b: TopAppBarScrollBehavior) = this.nestedScroll(b.nestedScrollConnection)

// ---------------------------------------------------------------------------------------------------------------
// Signing in
// ---------------------------------------------------------------------------------------------------------------

@Composable
fun SignInScreen(onPhoneOnly: () -> Unit = {}, onBack: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf(ClockSession.email(context) ?: "") }
    var host by rememberSaveable { mutableStateOf(ClockSession.host(context)) }
    var password by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var challenge by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val now = rememberNow(smooth = true)
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun done(token: String) {
        ClockSession.save(context, host.trim(), email.trim().lowercase(), token)
        ClockNotify.clearSignIn(context)
        ClockWorker.start(context)
        ClockRepo.scope.launch {
            ClockRepo.signedIn()
            runCatching { ClockPush.ensure(context) }
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    fun go() {
        problem = null
        if (!email.contains('@')) { problem = "Enter your email address."; return }
        if (password.isEmpty()) { problem = "Enter your password."; return }
        val ch = challenge
        if (ch != null && code.trim().length < 6) { problem = "Enter the code from your authenticator app."; return }
        busy = true
        scope.launch {
            val step = if (ch == null) MailflareSignIn.signIn(host.trim(), email, password) else MailflareSignIn.verify(host.trim(), ch, code)
            busy = false
            when (step) {
                is MailflareSignIn.Step.Session -> done(step.token)
                is MailflareSignIn.Step.NeedsCode -> challenge = step.challengeToken
                is MailflareSignIn.Step.Failed -> { challenge = null; code = ""; problem = step.message }
            }
        }
    }

    Scaffold(topBar = {
        if (onBack != null) TopAppBar(title = {}, navigationIcon = { IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            RailwayClock(now, ZoneId.systemDefault(), 176.dp)
            Spacer(Modifier.height(24.dp))
            Text("Post Clock", style = MaterialTheme.typography.displaySmallEmphasized)
            Spacer(Modifier.height(8.dp))
            Text(
                "Sign in with Mailflare to keep your alarms, Bedtime, world clocks, stopwatch and timer the same here as on clock.williamsfyi.com and your Pebble.",
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(28.dp))
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, enabled = challenge == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, enabled = challenge == null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth())
            AnimatedVisibility(challenge != null) {
                OutlinedTextField(code, { code = it }, label = { Text("Authenticator code") }, singleLine = true,
                    supportingText = { Text("The 6-digit code from your authenticator app") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(host, { host = it }, label = { Text("Server") }, singleLine = true, enabled = challenge == null,
                supportingText = { Text("Where your Mailflare is") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            AnimatedVisibility(problem != null) {
                Text(problem ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = { go() }, enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(56.dp)) {
                if (busy) LoadingIndicator(Modifier.size(28.dp), color = MaterialTheme.colorScheme.onPrimary)
                else Text(if (challenge == null) "Sign in" else "Continue", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
            if (onBack == null) TextButton(onClick = onPhoneOnly, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Use on this phone only", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Signing in is optional: without it, Post Clock is a clock on this phone alone, and you can sign in any time in Settings to sync. " +
                    "Post Clock keeps Mailflare's sign-in, not your password; Mailflare ends it after 30 days.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Settings
// ---------------------------------------------------------------------------------------------------------------

/** What could stop an alarm from ringing on time, in plain words, or null when everything is set. */
fun ringProblem(c: Context): String? {
    val am = c.getSystemService(AlarmManager::class.java)
    val nm = c.getSystemService(NotificationManager::class.java)
    return when {
        Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED -> "Notifications are off for Post Clock."
        Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms() -> "Post Clock may not ring exactly on time."
        Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent() -> "Alarms can't show full screen on the lock screen."
        else -> null
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onSignIn: () -> Unit = {}) {
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf(ringProblem(context)) }
    LifecycleResumeEffect(Unit) { problem = ringProblem(context); onPauseOrDispose { } }
    Scaffold(topBar = {
        LargeFlexibleTopAppBar(
            title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
            SectionLabel("Mailflare")
            if (!ClockSession.signedIn(context)) {
                val expired = ClockSession.expired(context)
                SegmentedListItem(onClick = onSignIn, shapes = ListItemDefaults.segmentedShapes(0, 1),
                    leadingContent = { Icon(Icons.Rounded.Sync, null, tint = if (expired) MaterialTheme.colorScheme.error else LocalContentColor.current) },
                    supportingContent = { Text(if (expired) "Mailflare ended the sign-in after 30 days. Sign in again to keep syncing." else "Your clock is on this phone only. Sign in to sync it with clock.williamsfyi.com and your Pebble.") },
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap)) { Text(if (expired) "Sign in again" else "Sign in to Mailflare") }
            } else {
            SegmentedListItem(onClick = {}, shapes = ListItemDefaults.segmentedShapes(0, 2),
                leadingContent = { Icon(Icons.Rounded.AccountCircle, null) },
                supportingContent = { Text("Signed in on ${ClockSession.host(context)}") },
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap)) { Text(ClockSession.email(context) ?: "Signed in") }
            SegmentedListItem(onClick = { confirm = true }, shapes = ListItemDefaults.segmentedShapes(1, 2),
                leadingContent = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                supportingContent = { Text("Your clock stays on this phone, no longer synced") },
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap)) { Text("Sign out") }
            }

            SectionLabel("Ringing")
            val ring = listOf(
                Triple(Icons.Rounded.NotificationsActive, "Alarm sound, volume and stopping", "Ringtone, vibration, flip or shake, buttons, math problems") to { context.startActivity(Intent(context, SettingsActivity::class.java)) },
                Triple(Icons.Rounded.Security, "Permissions", problem ?: "Everything Post Clock needs to ring on time is allowed") to { context.startActivity(Intent(context, PermissionsManagementActivity::class.java)) },
            )
            ring.forEachIndexed { i, (t, go) ->
                SegmentedListItem(onClick = go, shapes = ListItemDefaults.segmentedShapes(i, ring.size),
                    leadingContent = { Icon(t.first, null, tint = if (i == 1 && problem != null) MaterialTheme.colorScheme.error else LocalContentColor.current) },
                    supportingContent = { Text(t.third) },
                    modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = ListItemDefaults.SegmentedGap)) { Text(t.second) }
            }

            SectionLabel("About")
            Text(
                "Post Clock 1.0.2 is built on Clock by BlackyHawky and the Android Open Source Project's DeskClock, and is free software under the GNU General Public License v3.0. " +
                    "It syncs with your own Mailflare and sends nothing anywhere else.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 28.dp),
            )
            Spacer(Modifier.height(32.dp))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
        title = { Text("Sign out?") },
        text = { Text("Your alarms, Bedtime and world clocks stay on this phone and keep ringing, and stay in Mailflare too. They just stop syncing until you sign in again.") },
        confirmButton = { TextButton(onClick = { confirm = false; ClockRepo.signOut(); onBack() }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}
