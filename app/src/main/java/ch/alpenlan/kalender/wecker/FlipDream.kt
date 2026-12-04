package ch.alpenlan.kalender.wecker

import android.service.dreams.DreamService
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import ch.alpenlan.kalender.ui.A
import ch.alpenlan.kalender.ui.AlpenlanTheme
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random

/**
 * Bildschirmschoner (läuft beim Laden bzw. im Dock, auch über dem Sperrbildschirm):
 * grosse Fallblatt-Uhr, gedimmt, wandert leicht gegen Einbrennen.
 */
class FlipDream : DreamService(), LifecycleOwner, SavedStateRegistryOwner {
    private val reg = LifecycleRegistry(this)
    private val ssrc = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = ssrc.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        ssrc.performRestore(null)
        reg.currentState = Lifecycle.State.CREATED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false
        val v = ComposeView(this)
        v.setViewTreeLifecycleOwner(this)
        v.setViewTreeSavedStateRegistryOwner(this)
        window?.decorView?.let { it.setViewTreeLifecycleOwner(this); it.setViewTreeSavedStateRegistryOwner(this) }
        v.setContent { AlpenlanTheme { DreamScreen() } }
        setContentView(v)
        reg.currentState = Lifecycle.State.STARTED
    }

    override fun onDreamingStarted() { super.onDreamingStarted(); reg.currentState = Lifecycle.State.RESUMED }
    override fun onDreamingStopped() { reg.currentState = Lifecycle.State.STARTED; super.onDreamingStopped() }
    override fun onDetachedFromWindow() { reg.currentState = Lifecycle.State.DESTROYED; super.onDetachedFromWindow() }
}

@Composable
private fun DreamScreen() {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var dx by remember { mutableStateOf(0) }
    var dy by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L - System.currentTimeMillis() % 1000)
            val n = ZonedDateTime.now()
            if (n.minute != now.minute) { dx = Random.nextInt(-24, 25); dy = Random.nextInt(-30, 31) }
            now = n
        }
    }
    val next = remember(now.minute) { runCatching { Scheduler.nextAlarm(ctx) }.getOrNull() }
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val h = if (landscape) (LocalConfiguration.current.screenHeightDp * 0.5f).dp else (LocalConfiguration.current.screenWidthDp * 0.3f).dp
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(Modifier.offset(dx.dp, dy.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            FlipClock(LocalTime.of(now.hour, now.minute), h, dim = 0.85f)
            Spacer(Modifier.height(18.dp))
            Text(now.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)), color = A.fg2.copy(alpha = 0.7f), fontSize = 18.sp, fontWeight = FontWeight.Medium)
            next?.let { (_, at) ->
                Text("⏰ " + at.format(DateTimeFormatter.ofPattern("EE HH:mm", Locale.GERMAN)), color = A.blueLight.copy(alpha = 0.7f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}
