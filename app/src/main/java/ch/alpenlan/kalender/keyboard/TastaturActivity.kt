package ch.alpenlan.kalender.keyboard

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ch.alpenlan.kalender.ui.A
import ch.alpenlan.kalender.ui.AlpenlanTheme
import ch.alpenlan.kalender.ui.Glow
import ch.alpenlan.kalender.ui.NightSky
import ch.alpenlan.kalender.ui.Syne
import ch.alpenlan.kalender.ui.glass

class TastaturActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AlpenlanTheme { TastaturScreen() } }
    }
}

@Composable
private fun TastaturScreen() {
    val ctx = LocalContext.current
    val prefs = remember { KbPrefs(ctx) }
    val imm = remember { ctx.getSystemService(InputMethodManager::class.java) }
    val me = remember { ComponentName(ctx, AlpenlanIme::class.java) }
    var check by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { check++ }
    val enabled = remember(check) { imm.enabledInputMethodList.any { it.component == me } }
    val isDefault = remember(check) {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.let { ComponentName.unflattenFromString(it) } == me
    }
    var tick by remember { mutableIntStateOf(0) } // zum Neuzeichnen nach Änderungen
    fun set(block: () -> Unit) { block(); tick++ }

    Box(Modifier.fillMaxSize()) {
        NightSky(Glow.indigo, blurred = true)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                Text("ALPENLAN", color = A.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                Text("Tastatur", color = A.fg, fontSize = 30.sp, fontFamily = Syne, fontWeight = FontWeight.ExtraBold)
            }

            if (!enabled || !isDefault) Card {
                Step(1, "Tastatur einschalten", enabled) { ctx.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
                Step(2, "Als Standard wählen", isDefault, active = enabled) { imm.showInputMethodPicker(); check++ }
            }

            var test by remember { mutableStateOf("") }
            OutlinedTextField(
                test, { test = it }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Hier ausprobieren", color = A.dim) },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = A.blue, unfocusedBorderColor = A.line2, focusedTextColor = A.fg, unfocusedTextColor = A.fg, cursorColor = A.blue,
                    focusedContainerColor = A.glassBack, unfocusedContainerColor = A.glassBack),
            )

            Label("Layouts")
            Card {
                val active = remember(tick) { prefs.layouts }
                Layouts.all.forEach { l ->
                    val on = l.id in active
                    Toggle(l.name, on) { v ->
                        set {
                            val next = if (v) Layouts.all.map { it.id }.filter { it in active || it == l.id } else active - l.id
                            if (next.isNotEmpty()) prefs.layouts = next
                        }
                    }
                }
            }

            Label("Tasten")
            Card {
                key(tick) {
                    Toggle("Zahlenreihe", prefs.numberRow) { v -> set { prefs.numberRow = v } }
                    Toggle("Symbole auf den Tasten", prefs.hints) { v -> set { prefs.hints = v } }
                    Toggle("Vorschau beim Tippen", prefs.preview) { v -> set { prefs.preview = v } }
                    Toggle("Tastenton", prefs.sound) { v -> set { prefs.sound = v } }
                }
                Text("Vibration", color = A.fg, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Aus", "Leicht", "Mittel", "Stark").forEachIndexed { i, t ->
                        val on = remember(tick) { prefs.vibration } == i
                        Box(
                            Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50)).background(if (on) A.btn else A.ghost)
                                .clickable(role = Role.RadioButton) { set { prefs.vibration = i } },
                            contentAlignment = Alignment.Center,
                        ) { Text(t, color = if (on) Color.White else A.fg2, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                    }
                }
                var h by remember { mutableFloatStateOf(prefs.height.toFloat()) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Höhe", color = A.fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text("${h.toInt()} %", color = A.fg2, fontSize = 14.sp)
                }
                Slider(h, { h = it }, valueRange = 80f..125f, steps = 8, onValueChangeFinished = { prefs.height = h.toInt() },
                    colors = SliderDefaults.colors(thumbColor = A.blue, activeTrackColor = A.btn, inactiveTrackColor = A.ghost, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent))
            }

            Label("Schreiben")
            Card {
                key(tick) {
                    Toggle("Wortvorschläge", prefs.suggestions) { v -> set { prefs.suggestions = v } }
                    Toggle("Autokorrektur", prefs.autocorrect) { v -> set { prefs.autocorrect = v } }
                    Toggle("Automatisch gross am Satzanfang", prefs.autoCaps) { v -> set { prefs.autoCaps = v } }
                    Toggle("Zweimal Leertaste = Punkt", prefs.doubleSpace) { v -> set { prefs.doubleSpace = v } }
                }
                val n = remember(tick) { prefs.learnedCount() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Gelernte Wörter: $n", color = A.fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FFF6B75)).clickable(role = Role.Button) { set { prefs.clearWords(); prefs.clips = emptyList() } }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    ) { Text("Löschen", color = Color(0xFFFFB3AD), fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun Label(t: String) = Text(t.uppercase(), color = A.muted, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp))

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

@Composable
private fun Toggle(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = A.fg, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = A.btn, checkedThumbColor = Color.White, uncheckedTrackColor = A.ghost, uncheckedThumbColor = A.fg2, uncheckedBorderColor = A.line2))
    }
}

@Composable
private fun Step(n: Int, text: String, done: Boolean, active: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (done) Color.Transparent else if (active) A.ghost else Color.Transparent)
            .clickable(enabled = active && !done, onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(if (done) A.ok else if (active) A.btn else A.ghost), contentAlignment = Alignment.Center) {
            Text(if (done) "✓" else "$n", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text(text, color = if (active || done) A.fg else A.dim, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
    }
}
