package ch.alpenlan.kalender.wecker

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import ch.alpenlan.kalender.ui.A
import ch.alpenlan.kalender.ui.AlpenlanTheme
import ch.alpenlan.kalender.ui.Glow
import ch.alpenlan.kalender.ui.Inter
import ch.alpenlan.kalender.ui.NightSky
import ch.alpenlan.kalender.ui.Syne
import ch.alpenlan.kalender.ui.glass
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeView
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sqrt
import kotlin.random.Random

/** Klingel-Bildschirm: erscheint über dem Sperrbildschirm. Mit Aufgabe lässt er sich erst nach dem Lösen ausschalten. */
class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Zurück-Taste schaltet nichts aus
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
        setContent { AlpenlanTheme { RingScreen(onDone = { finish() }) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val r by RingBus.state.collectAsState()
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(r) { if (r != null) seen = true else if (seen) onDone() }
    LaunchedEffect(Unit) { delay(1500); if (RingBus.ringing.value == null) onDone() }
    val ring = r ?: return
    val alarm = remember(ring) { if (ring.kind == "alarm") WeckerStore.get(ctx, ring.id) else null }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    var challenge by remember(ring) { mutableStateOf(alarm?.challenge ?: Challenge.NONE) }
    var fallback by remember(ring) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        NightSky(Glow.indigo, blurred = true)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Tastatur offen (Abtippen): Kopf ausblenden, damit der Satz sichtbar bleibt
            if (!WindowInsets.isImeVisible) {
                Spacer(Modifier.height(18.dp))
                Text(SimpleDateFormat("EEEE, d. MMMM", Locale.GERMAN).format(Date(now)), color = A.fg2, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(SimpleDateFormat("HH:mm", Locale.GERMAN).format(Date(now)), color = A.fg, fontSize = 84.sp, lineHeight = 92.sp, fontFamily = Inter, fontWeight = FontWeight.SemiBold)
                Text(
                    if (ring.kind == "timer") "Timer abgelaufen" else alarm?.label?.ifBlank { null } ?: "Guten Morgen",
                    color = A.fg, fontSize = 24.sp, fontFamily = Syne, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1f))

            val solved = { RingService.stop(ctx) }
            when {
                ring.kind == "timer" || challenge == Challenge.NONE -> BigButton("Ausschalten", solved)
                challenge == Challenge.MATH || fallback -> MathTask(if (fallback) 5 else alarm!!.mathCount, if (fallback) 2 else alarm!!.mathLevel, solved)
                challenge == Challenge.SHAKE -> ShakeTask(alarm!!.shakeCount, solved)
                challenge == Challenge.TYPE -> TypeTask(solved)
                challenge == Challenge.SCAN -> ScanTask(alarm!!, solved, onGiveUp = { fallback = true })
            }

            Spacer(Modifier.height(14.dp))
            val canSnooze = alarm != null && alarm.maxSnooze > 0 && WeckerStore.snoozes(ctx, alarm.id) < alarm.maxSnooze
            if (canSnooze) {
                val left = alarm!!.maxSnooze - WeckerStore.snoozes(ctx, alarm.id)
                Box(
                    Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(50)).background(A.ghost)
                        .clickable(role = Role.Button) { RingService.snooze(ctx) },
                    contentAlignment = Alignment.Center,
                ) { Text("Schlummern ${alarm.snoozeMin} min · noch $left×", color = A.fg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(18.dp)).background(A.btn).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun TaskCard(title: String, progress: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), color = A.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, modifier = Modifier.weight(1f))
            Text(progress, color = A.blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        content()
    }
}

// ------------------------------------------------------------------ Rechnen

private data class Problem(val text: String, val answer: Int)

private fun makeProblem(level: Int): Problem {
    val r = Random(System.nanoTime())
    return when (level) {
        0 -> { val a = r.nextInt(12, 60); val b = r.nextInt(8, 40); if (r.nextBoolean()) Problem("$a + $b", a + b) else Problem("${a + b} − $b", a) }
        1 -> { val a = r.nextInt(12, 40); val b = r.nextInt(3, 10); val c = r.nextInt(10, 90); Problem("$a × $b + $c", a * b + c) }
        else -> { val a = r.nextInt(13, 50); val b = r.nextInt(12, 30); val c = r.nextInt(11, 99); Problem("$a × $b − $c", a * b - c) }
    }
}

@Composable
private fun MathTask(count: Int, level: Int, onSolved: () -> Unit) {
    var done by remember { mutableIntStateOf(0) }
    var p by remember { mutableStateOf(makeProblem(level)) }
    var input by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    TaskCard("Rechnen", "${done + 1} / $count") {
        Text(p.text + " =", color = A.fg, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Box(
            Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(16.dp)).background(if (wrong) Color(0x33FF6B75) else A.ghost),
            contentAlignment = Alignment.Center,
        ) { Text(input.ifEmpty { if (wrong) "Falsch – neue Aufgabe" else " " }, color = if (wrong && input.isEmpty()) Color(0xFFFFB3AD) else A.fg, fontSize = 28.sp, fontWeight = FontWeight.SemiBold) }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "−", "0", "⌫")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { k ->
                    Box(
                        Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(14.dp)).background(A.ghost).clickable(role = Role.Button) {
                            RingBus.quiet()
                            wrong = false
                            input = when (k) {
                                "⌫" -> input.dropLast(1)
                                "−" -> if (input.startsWith("-")) input.drop(1) else "-$input"
                                else -> (input + k).take(6)
                            }
                        },
                        contentAlignment = Alignment.Center,
                    ) { Text(k, color = A.fg, fontSize = 22.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        BigButton("Prüfen") {
            RingBus.quiet()
            if (input.toIntOrNull() == p.answer) {
                done++
                input = ""
                if (done >= count) onSolved() else p = makeProblem(level)
            } else {
                wrong = true; input = ""; p = makeProblem(level)
            }
        }
    }
}

// ------------------------------------------------------------------ Schütteln

@Composable
private fun ShakeTask(target: Int, onSolved: () -> Unit) {
    val ctx = LocalContext.current
    var n by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var last = 0L
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
                val t = System.currentTimeMillis()
                if (g > 2.1f && t - last > 280) {
                    last = t; n++; RingBus.quiet(8_000)
                    if (n >= target) onSolved()
                }
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        // Sensor läuft nur, solange diese Aufgabe sichtbar ist
        acc?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(l) }
    }
    val frac by animateFloatAsState((n.toFloat() / target).coerceIn(0f, 1f), label = "shake")
    TaskCard("Schütteln", "$n / $target") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(180.dp)) {
                val w = 14.dp.toPx()
                drawArc(Color(0x24EEF2F7), 0f, 360f, false, style = Stroke(w))
                drawArc(A.blue, -90f, 360f * frac, false, style = Stroke(w, cap = StrokeCap.Round))
            }
            Text("${target - n}", color = A.fg, fontSize = 48.sp, fontWeight = FontWeight.Bold)
        }
        Text("Handy kräftig schütteln", color = A.fg2, fontSize = 15.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}

// ------------------------------------------------------------------ Abtippen

private val PHRASES = listOf(
    "Der frühe Vogel fängt den Wurm",
    "Heute wird ein guter Tag",
    "Kaffee zuerst dann die Welt",
    "Aufstehen ist der erste Schritt",
    "Die Berge rufen und ich komme",
    "Wer schläft verpasst den Sonnenaufgang",
    "Ich bin wach und bereit",
)

@Composable
private fun TypeTask(onSolved: () -> Unit) {
    val phrase = remember { PHRASES.random() }
    var input by remember { mutableStateOf("") }
    TaskCard("Abtippen", "${input.length} / ${phrase.length}") {
        Text(phrase, color = A.fg, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp)
        OutlinedTextField(
            input, { v ->
                RingBus.quiet()
                input = v
                if (v.trim() == phrase) onSolved()
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = A.blue, unfocusedBorderColor = A.line2, focusedTextColor = A.fg, unfocusedTextColor = A.fg, cursorColor = A.blue),
            placeholder = { Text("Genau so abtippen", color = A.dim) },
        )
        val ok = phrase.startsWith(input)
        if (!ok) Text("Tippfehler – bitte korrigieren", color = Color(0xFFFFB3AD), fontSize = 13.sp)
    }
}

// ------------------------------------------------------------------ Code scannen

@Composable
private fun ScanTask(a: Alarm, onSolved: () -> Unit, onGiveUp: () -> Unit) {
    val ctx = LocalContext.current
    val hasCam = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    if (!hasCam || a.scanCode.isBlank()) {
        LaunchedEffect(Unit) { onGiveUp() }
        return
    }
    var msg by remember { mutableStateOf("") }
    val started = remember { System.currentTimeMillis() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    TaskCard("Code scannen", a.scanName.ifBlank { "Gespeicherter Code" }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.2f).clip(RoundedCornerShape(18.dp)).border(2.dp, A.blue, RoundedCornerShape(18.dp))) {
            AndroidView(
                factory = { c ->
                    BarcodeView(c).apply {
                        decodeContinuous(BarcodeCallback { res ->
                            val t = res.text ?: return@BarcodeCallback
                            RingBus.quiet()
                            if (t == a.scanCode) { pause(); onSolved() } else msg = "Falscher Code – such «${a.scanName.ifBlank { "den gespeicherten Code" }}»"
                        })
                        resume()
                    }
                },
                onRelease = { it.pause() },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(msg.ifEmpty { "Halte die Kamera auf «${a.scanName.ifBlank { "den Code" }}»" }, color = if (msg.isEmpty()) A.fg2 else Color(0xFFFFB3AD), fontSize = 15.sp)
        // Notausgang, falls Kamera oder Code nicht klappen: dafür härter rechnen
        if (now - started > 90_000) Text(
            "Geht nicht? Stattdessen 5 schwere Rechnungen",
            color = A.blueLight, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onGiveUp() }.padding(vertical = 6.dp),
        )
    }
}
