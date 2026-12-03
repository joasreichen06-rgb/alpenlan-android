package ch.alpenlan.kalender.wecker

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import ch.alpenlan.kalender.ui.A
import ch.alpenlan.kalender.ui.AlpenlanTheme
import ch.alpenlan.kalender.ui.Glow
import ch.alpenlan.kalender.ui.Inter
import ch.alpenlan.kalender.ui.NightSky
import ch.alpenlan.kalender.ui.Syne
import ch.alpenlan.kalender.ui.glass
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

class WeckerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        RingService.ensureChannel(this)
        Scheduler.scheduleAll(this)
        setContent { AlpenlanTheme { WeckerApp() } }
    }
}

private enum class WTab(val label: String) { ALARMS("Wecker"), CLOCK("Uhr"), TIMER("Timer"), STOPWATCH("Stoppuhr") }

@Composable
private fun WeckerApp() {
    var tab by remember { mutableStateOf(WTab.ALARMS) }
    Box(Modifier.fillMaxSize()) {
        NightSky(
            when (tab) { WTab.ALARMS -> Glow.indigo; WTab.CLOCK -> Glow.blue; WTab.TIMER -> Glow.teal; WTab.STOPWATCH -> Glow.blue },
            blurred = true,
        )
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f)) {
                when (tab) {
                    WTab.ALARMS -> AlarmsTab()
                    WTab.CLOCK -> ClockTab()
                    WTab.TIMER -> TimerTab()
                    WTab.STOPWATCH -> StopwatchTab()
                }
            }
            Row(
                Modifier.navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().height(58.dp)
                    .glass(RoundedCornerShape(50)).padding(5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WTab.entries.forEach { t ->
                    val on = t == tab
                    Box(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(50)).background(if (on) A.ghostOn else Color.Transparent)
                            .clickable(role = Role.Tab) { tab = t },
                        contentAlignment = Alignment.Center,
                    ) { Text(t.label, color = if (on) A.fg else A.fg2, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Bausteine

@Composable
private fun Title(eyebrow: String, title: String) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(eyebrow.uppercase(), color = A.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        Text(title, color = A.fg, fontSize = 30.sp, fontFamily = Syne, fontWeight = FontWeight.ExtraBold, lineHeight = 36.sp)
    }
}

@Composable
private fun Ghost(text: String, modifier: Modifier = Modifier, on: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier.height(46.dp).clip(RoundedCornerShape(50)).background(if (danger) Color(0x1FFF6B75) else if (on) A.ghostOn else A.ghost)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (danger) Color(0xFFFFB3AD) else A.fg, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1) }
}

@Composable
private fun Primary(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(50.dp).clip(RoundedCornerShape(14.dp)).background(A.btn).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun Label(t: String) = Text(t.uppercase(), color = A.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)

@Composable
private fun switchColors() = SwitchDefaults.colors(checkedTrackColor = A.btn, checkedThumbColor = Color.White, uncheckedTrackColor = A.ghost, uncheckedThumbColor = A.fg2, uncheckedBorderColor = A.line2)

private fun untilText(to: ZonedDateTime): String {
    val d = Duration.between(ZonedDateTime.now(), to)
    val h = d.toHours(); val m = d.toMinutes() % 60
    return when {
        h >= 24 -> "in ${h / 24} T ${h % 24} h"
        h > 0 -> "in $h h ${m} min"
        else -> "in ${maxOf(1, m)} min"
    }
}

// ------------------------------------------------------------------ Wecker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmsTab() {
    val ctx = LocalContext.current
    var alarms by remember { mutableStateOf(WeckerStore.alarms(ctx)) }
    var edit by remember { mutableStateOf<Alarm?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); tick++ } }
    fun reload() { alarms = WeckerStore.alarms(ctx); Scheduler.scheduleAll(ctx) }

    val next = remember(alarms, tick) { Scheduler.nextAlarm(ctx) }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Title("Wecker", next?.let { "Nächster ${untilText(it.second)}" } ?: "Kein Wecker aktiv")
        }
        item { Permissions() }
        items(alarms, key = { it.id }) { a ->
            val nx = remember(a, tick) { Scheduler.nextFor(ctx, a) }
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                    .glass(RoundedCornerShape(22.dp), tint = if (a.enabled) A.blue else null)
                    .clickable { edit = a }.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(a.timeText, color = if (a.enabled) A.fg else A.dim, fontSize = 44.sp, lineHeight = 48.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold)
                    Text(
                        listOf(a.label.ifBlank { null }, a.daysText(), if (a.challenge != Challenge.NONE) a.challenge.label else null, if (a.skipNext) "nächstes ausgelassen" else null).filterNotNull().joinToString(" · "),
                        color = if (a.enabled) A.fg2 else A.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (a.enabled && nx != null) Text(untilText(nx), color = A.blueLight, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                Switch(a.enabled, { on ->
                    WeckerStore.upsert(ctx, a.copy(enabled = on))
                    if (!on) Scheduler.cancel(ctx, a.id)
                    reload()
                }, colors = switchColors())
            }
        }
        item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()) {
                Primary("+ Neuer Wecker", Modifier.fillMaxWidth()) { edit = Alarm(id = WeckerStore.newId(ctx)) }
            }
        }
    }

    edit?.let { a ->
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { edit = null }, sheetState = sheet, containerColor = Color(0xF20D1830)) {
            EditAlarm(a, isNew = WeckerStore.get(ctx, a.id) == null,
                onSave = { WeckerStore.upsert(ctx, it.copy(enabled = true)); WeckerStore.setSnoozeUntil(ctx, it.id, 0); edit = null; reload() },
                onDelete = { Scheduler.cancel(ctx, a.id); WeckerStore.delete(ctx, a.id); edit = null; reload() })
        }
    }
}

/** Hinweise, falls Android dem Wecker etwas verbietet, das er braucht. */
@Composable
private fun Permissions() {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
    val nm = ctx.getSystemService(NotificationManager::class.java)
    val needNotif = Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    val needFull = Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()
    val needExact = !Scheduler.canExact(ctx)
    if (refresh < 0) return
    if (!needNotif && !needFull && !needExact) return
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(18.dp), tint = A.warn).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Damit der Wecker sicher klingelt", color = A.fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        if (needNotif) Ghost("Benachrichtigungen erlauben", Modifier.fillMaxWidth()) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        if (needFull) Ghost("Vollbild beim Klingeln erlauben", Modifier.fillMaxWidth()) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${ctx.packageName}"))) }
        }
        if (needExact) Ghost("Genaue Wecker erlauben", Modifier.fillMaxWidth()) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}"))) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditAlarm(orig: Alarm, isNew: Boolean, onSave: (Alarm) -> Unit, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    var a by remember { mutableStateOf(orig) }
    val time = rememberTimePickerState(orig.hour, orig.minute, is24Hour = true)
    val camLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        r.contents?.let { a = a.copy(scanCode = it, scanName = a.scanName.ifBlank { "Mein Code" }) }
    }
    val tonePicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = res.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            a = a.copy(ringtone = uri?.toString() ?: "")
        }
    }
    val fieldColors = OutlinedTextFieldDefaults.colors(focusedBorderColor = A.blue, unfocusedBorderColor = A.line2, focusedTextColor = A.fg, unfocusedTextColor = A.fg, cursorColor = A.blue)

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(if (isNew) "Neuer Wecker" else "Wecker bearbeiten", color = A.fg, fontSize = 24.sp, fontFamily = Syne, fontWeight = FontWeight.ExtraBold)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TimePicker(time, colors = TimePickerDefaults.colors(
                clockDialColor = A.ghost, selectorColor = A.btn, containerColor = Color.Transparent,
                timeSelectorSelectedContainerColor = Color(0x334DA3FF), timeSelectorUnselectedContainerColor = A.ghost,
                timeSelectorSelectedContentColor = A.fg, timeSelectorUnselectedContentColor = A.fg2,
                clockDialSelectedContentColor = Color.White, clockDialUnselectedContentColor = A.fg2,
            ))
        }

        Label("Tage")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Alarm.DAY_SHORT.forEachIndexed { i, d ->
                val on = a.days and (1 shl i) != 0
                Box(
                    Modifier.weight(1f).height(42.dp).clip(CircleShape).background(if (on) A.btn else A.ghost)
                        .clickable(role = Role.Checkbox) { a = a.copy(days = a.days xor (1 shl i)) },
                    contentAlignment = Alignment.Center,
                ) { Text(d, color = if (on) Color.White else A.fg2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        Text(if (a.days == 0) "Klingelt einmal und schaltet sich danach aus" else a.daysText(), color = A.dim, fontSize = 12.sp)

        OutlinedTextField(a.label, { a = a.copy(label = it.take(40)) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)

        Label("Zum Ausschalten")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Challenge.entries.forEach { c ->
                Ghost(c.label, on = a.challenge == c) {
                    a = a.copy(challenge = c)
                    if (c == Challenge.SCAN && ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                        camLauncher.launch(Manifest.permission.CAMERA)
                }
            }
        }
        when (a.challenge) {
            Challenge.MATH -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Aufgaben", color = A.fg2, fontSize = 14.sp, modifier = Modifier.width(84.dp))
                    listOf(1, 3, 5).forEach { n -> Ghost("$n", on = a.mathCount == n) { a = a.copy(mathCount = n) } }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Stufe", color = A.fg2, fontSize = 14.sp, modifier = Modifier.width(84.dp))
                    listOf("Leicht", "Mittel", "Schwer").forEachIndexed { i, l -> Ghost(l, on = a.mathLevel == i) { a = a.copy(mathLevel = i) } }
                }
            }
            Challenge.SCAN -> {
                Text(
                    if (a.scanCode.isBlank()) "Scanne einen Strichcode oder QR-Code, der woanders liegt – z. B. auf der Zahnpasta im Bad."
                    else "Gespeichert: ${a.scanCode.take(24)}${if (a.scanCode.length > 24) "…" else ""}",
                    color = A.fg2, fontSize = 13.sp,
                )
                OutlinedTextField(a.scanName, { a = a.copy(scanName = it.take(30)) }, label = { Text("Was ist es? (z. B. Zahnpasta)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = fieldColors)
                Ghost(if (a.scanCode.isBlank()) "Code einscannen" else "Neu einscannen", Modifier.fillMaxWidth()) {
                    scan.launch(ScanOptions().setPrompt("Code der Zahnpasta oder eines anderen Gegenstands").setBeepEnabled(false).setOrientationLocked(false))
                }
            }
            Challenge.SHAKE -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Schüttler", color = A.fg2, fontSize = 14.sp, modifier = Modifier.width(84.dp))
                listOf(20, 30, 50).forEach { n -> Ghost("$n", on = a.shakeCount == n) { a = a.copy(shakeCount = n) } }
            }
            Challenge.TYPE -> Text("Ein zufälliger Satz muss fehlerfrei abgetippt werden.", color = A.fg2, fontSize = 13.sp)
            Challenge.NONE -> {}
        }

        Label("Schlummern")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Ghost("Aus", on = a.maxSnooze == 0) { a = a.copy(maxSnooze = 0) }
            listOf(5, 9, 15).forEach { m -> Ghost("$m min", on = a.maxSnooze > 0 && a.snoozeMin == m) { a = a.copy(snoozeMin = m, maxSnooze = if (a.maxSnooze == 0) 3 else a.maxSnooze) } }
        }
        if (a.maxSnooze > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Höchstens", color = A.fg2, fontSize = 14.sp, modifier = Modifier.width(84.dp))
            listOf(1, 3, 5).forEach { n -> Ghost("$n×", on = a.maxSnooze == n) { a = a.copy(maxSnooze = n) } }
        }

        Label("Ton")
        val toneName = remember(a.ringtone) {
            runCatching {
                val u = a.ringtone.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
                RingtoneManager.getRingtone(ctx, u)?.getTitle(ctx)
            }.getOrNull() ?: "Standard-Weckton"
        }
        Ghost(toneName, Modifier.fillMaxWidth()) {
            tonePicker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, a.ringtone.takeIf { it.isNotBlank() }?.let(Uri::parse)))
        }
        ToggleRow("Sanft lauter werden", a.gentle) { a = a.copy(gentle = it) }
        ToggleRow("Vibration", a.vibrate) { a = a.copy(vibrate = it) }
        if (a.days != 0) ToggleRow("Nächstes Klingeln auslassen", a.skipNext) { a = a.copy(skipNext = it) }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isNew) Ghost("Löschen", Modifier.weight(1f), danger = true, onClick = onDelete)
            Primary("Speichern", Modifier.weight(1f)) {
                val final = a.copy(hour = time.hour, minute = time.minute)
                if (final.challenge == Challenge.SCAN && final.scanCode.isBlank()) a = a.copy(challenge = Challenge.MATH)
                else onSave(final)
            }
        }
    }
}

@Composable
private fun ToggleRow(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = A.fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(on, onChange, colors = switchColors())
    }
}

// ------------------------------------------------------------------ Uhr

private val CITIES = listOf(
    "Europe/Zurich", "Europe/London", "Europe/Paris", "Europe/Berlin", "Europe/Rome", "Europe/Madrid", "Europe/Lisbon", "Europe/Athens",
    "Europe/Istanbul", "Europe/Moscow", "Africa/Cairo", "Africa/Johannesburg", "Asia/Dubai", "Asia/Kolkata", "Asia/Bangkok",
    "Asia/Singapore", "Asia/Shanghai", "Asia/Hong_Kong", "Asia/Seoul", "Asia/Tokyo", "Australia/Perth", "Australia/Sydney",
    "Pacific/Auckland", "Pacific/Honolulu", "America/Anchorage", "America/Los_Angeles", "America/Denver", "America/Chicago",
    "America/New_York", "America/Toronto", "America/Mexico_City", "America/Bogota", "America/Sao_Paulo", "America/Buenos_Aires",
    "Atlantic/Reykjavik", "Atlantic/Canary",
)
private fun cityOf(zone: String) = zone.substringAfterLast('/').replace('_', ' ')

@Composable
private fun ClockTab() {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = ZonedDateTime.now(); delay(1000L - System.currentTimeMillis() % 1000) } }
    var zones by remember { mutableStateOf(WeckerStore.zones(ctx)) }
    var adding by remember { mutableStateOf(false) }
    val next = remember(now.minute) { Scheduler.nextAlarm(ctx) }
    LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(now.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)), color = A.fg2, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(now.format(DateTimeFormatter.ofPattern("HH:mm")), color = A.fg, fontSize = 88.sp, lineHeight = 96.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold)
                    Text(now.format(DateTimeFormatter.ofPattern(":ss")), color = A.muted, fontSize = 30.sp, fontFamily = Inter, fontWeight = FontWeight.Medium, modifier = Modifier.padding(bottom = 16.dp))
                }
                Text(next?.let { "Wecker ${it.second.format(DateTimeFormatter.ofPattern("EE HH:mm", Locale.GERMAN))} · ${untilText(it.second)}" } ?: "Kein Wecker aktiv",
                    color = A.blueLight, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        items(zones, key = { it }) { z ->
            val t = now.withZoneSameInstant(ZoneId.of(z))
            val diff = (t.offset.totalSeconds - now.offset.totalSeconds) / 3600.0
            val dayShift = t.toLocalDate().compareTo(now.toLocalDate())
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(cityOf(z), color = A.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        (if (dayShift > 0) "Morgen" else if (dayShift < 0) "Gestern" else "Heute") + ", " +
                            (if (diff == 0.0) "gleiche Zeit" else (if (diff > 0) "+" else "−") + formatHours(kotlin.math.abs(diff)) + " h"),
                        color = A.muted, fontSize = 12.5.sp,
                    )
                }
                Text(t.format(DateTimeFormatter.ofPattern("HH:mm")), color = A.fg, fontSize = 30.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Text("✕", color = A.dim, fontSize = 16.sp, modifier = Modifier.clip(CircleShape).clickable { zones = zones - z; WeckerStore.setZones(ctx, zones) }.padding(6.dp))
            }
        }
        item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth()) {
                Ghost(if (adding) "Fertig" else "+ Stadt hinzufügen", Modifier.fillMaxWidth()) { adding = !adding }
            }
        }
        if (adding) items(CITIES.filter { it !in zones }, key = { "add_$it" }) { z ->
            Row(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(A.ghost)
                    .clickable { zones = zones + z; WeckerStore.setZones(ctx, zones) }.padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(cityOf(z), color = A.fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(now.withZoneSameInstant(ZoneId.of(z)).format(DateTimeFormatter.ofPattern("HH:mm")), color = A.fg2, fontSize = 15.sp)
            }
        }
    }
}

private fun formatHours(h: Double) = if (h % 1.0 == 0.0) h.toInt().toString() else "%.1f".format(h).replace('.', ',')

// ------------------------------------------------------------------ Timer

private fun fmtDur(ms: Long, tenths: Boolean = false): String {
    val s = ms / 1000
    val h = s / 3600; val m = s % 3600 / 60; val sec = s % 60
    val base = if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
    return if (tenths) base + ",%d".format(ms % 1000 / 100) else base
}

@Composable
private fun TimerTab() {
    val ctx = LocalContext.current
    var end by remember { mutableLongStateOf(WeckerStore.timerEnd(ctx)) }
    var total by remember { mutableLongStateOf(WeckerStore.timerTotal(ctx)) }
    var paused by remember { mutableLongStateOf(WeckerStore.timerPausedLeft(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var min by remember { mutableIntStateOf(5) }
    var sec by remember { mutableIntStateOf(0) }
    LaunchedEffect(end) { while (end > 0) { now = System.currentTimeMillis(); if (now >= end) { end = 0; total = 0 }; delay(200) } }
    fun sync() { end = WeckerStore.timerEnd(ctx); total = WeckerStore.timerTotal(ctx); paused = WeckerStore.timerPausedLeft(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Title("Timer", if (end > 0) "Läuft" else if (paused > 0) "Pausiert" else "Neuer Timer")
        val running = end > 0 || paused > 0
        if (running) {
            val left = if (end > 0) (end - now).coerceAtLeast(0) else paused
            val frac = if (total > 0) left.toFloat() / total else 0f
            Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(260.dp)) {
                    val w = 12.dp.toPx()
                    drawArc(Color(0x24EEF2F7), 0f, 360f, false, style = Stroke(w))
                    drawArc(A.blue, -90f, 360f * frac, false, style = Stroke(w, cap = StrokeCap.Round))
                }
                Text(fmtDur(left + 999), color = A.fg, fontSize = 54.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold)
            }
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ghost("Abbrechen", Modifier.weight(1f), danger = true) { Scheduler.stopTimer(ctx); sync() }
                if (end > 0) Primary("Pause", Modifier.weight(1f)) { Scheduler.pauseTimer(ctx); sync() }
                else Primary("Weiter", Modifier.weight(1f)) { Scheduler.startTimer(ctx, paused, total); sync() }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 22.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Stepper(min, "min", 0..180) { min = it }
                Text(":", color = A.fg2, fontSize = 48.sp, modifier = Modifier.padding(horizontal = 10.dp))
                Stepper(sec, "s", 0..59, step = 5) { sec = it }
            }
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 5, 10, 15, 30, 60).forEach { m -> Ghost(if (m == 60) "1 h" else "$m min", on = min == m && sec == 0) { min = m; sec = 0 } }
            }
            Spacer(Modifier.height(18.dp))
            Primary("Starten", Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                val ms = (min * 60L + sec) * 1000L
                if (ms > 0) { Scheduler.startTimer(ctx, ms); sync() }
            }
        }
    }
}

@Composable
private fun Stepper(v: Int, unit: String, range: IntRange, step: Int = 1, onChange: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("▲", color = A.fg2, fontSize = 18.sp, modifier = Modifier.clip(CircleShape).clickable { onChange((v + step).coerceAtMost(range.last)) }.padding(10.dp))
        Text("%02d".format(v), color = A.fg, fontSize = 56.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold)
        Text(unit, color = A.muted, fontSize = 12.sp)
        Text("▼", color = A.fg2, fontSize = 18.sp, modifier = Modifier.clip(CircleShape).clickable { onChange((v - step).coerceAtLeast(range.first)) }.padding(10.dp))
    }
}

// ------------------------------------------------------------------ Stoppuhr

@Composable
private fun StopwatchTab() {
    val ctx = LocalContext.current
    var start by remember { mutableLongStateOf(WeckerStore.swStart(ctx)) }
    var acc by remember { mutableLongStateOf(WeckerStore.swAcc(ctx)) }
    var laps by remember { mutableStateOf(WeckerStore.swLaps(ctx)) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // nur sichtbar zählen – im Hintergrund läuft nichts, die Zeit ergibt sich aus der Startzeit
    LaunchedEffect(start) { while (start > 0) { now = System.currentTimeMillis(); delay(47) } }
    val elapsed = acc + if (start > 0) now - start else 0
    fun save() = WeckerStore.setSw(ctx, start, acc, laps)

    Column(Modifier.fillMaxSize()) {
        Title("Stoppuhr", if (start > 0) "Läuft" else if (elapsed > 0) "Angehalten" else "Bereit")
        Text(fmtDur(elapsed, tenths = true), color = A.fg, fontSize = 64.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), textAlign = TextAlign.Center)
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (start > 0) {
                Ghost("Runde", Modifier.weight(1f)) { laps = listOf(elapsed) + laps; save() }
                Primary("Stopp", Modifier.weight(1f)) { acc = elapsed; start = 0; save() }
            } else {
                Ghost("Zurücksetzen", Modifier.weight(1f)) { acc = 0; laps = emptyList(); save() }
                Primary(if (elapsed > 0) "Weiter" else "Start", Modifier.weight(1f)) { start = System.currentTimeMillis(); now = start; save() }
            }
        }
        Spacer(Modifier.height(14.dp))
        LazyColumn(contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(laps.size) { i ->
                val t = laps[i]; val prev = laps.getOrNull(i + 1) ?: 0L
                Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("Runde ${laps.size - i}", color = A.fg2, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text("+" + fmtDur(t - prev, true), color = A.muted, fontSize = 14.sp, modifier = Modifier.padding(end = 14.dp))
                    Text(fmtDur(t, true), color = A.fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
