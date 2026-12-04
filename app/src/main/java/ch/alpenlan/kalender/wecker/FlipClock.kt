package ch.alpenlan.kalender.wecker

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ch.alpenlan.kalender.ui.A
import ch.alpenlan.kalender.ui.Inter
import java.time.LocalTime

private val FlapTop = Brush.verticalGradient(listOf(Color(0xFF22324F), Color(0xFF1A2840)))
private val FlapBottom = Brush.verticalGradient(listOf(Color(0xFF131E34), Color(0xFF0C1424)))

/** Fallblatt-Uhr HH:mm – jede Ziffer klappt beim Wechsel um. */
@Composable
fun FlipClock(time: LocalTime, digitHeight: Dp, modifier: Modifier = Modifier, dim: Float = 1f) {
    val w = digitHeight * 0.7f
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(digitHeight * 0.05f)) {
        FlipDigit(time.hour / 10, w, digitHeight, dim)
        FlipDigit(time.hour % 10, w, digitHeight, dim)
        Column(Modifier.width(digitHeight * 0.16f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(digitHeight * 0.16f)) {
            repeat(2) { Box(Modifier.size(digitHeight * 0.07f).clip(CircleShape).background(A.blue.copy(alpha = dim))) }
        }
        FlipDigit(time.minute / 10, w, digitHeight, dim)
        FlipDigit(time.minute % 10, w, digitHeight, dim)
    }
}

@Composable
fun FlipDigit(value: Int, w: Dp, h: Dp, dim: Float = 1f) {
    var shown by remember { mutableIntStateOf(value) }
    var prev by remember { mutableIntStateOf(value) }
    val anim = remember { Animatable(1f) }
    LaunchedEffect(value) {
        if (value != shown) {
            prev = shown; shown = value
            anim.snapTo(0f)
            anim.animateTo(1f, tween(700, easing = FastOutSlowInEasing))
        }
    }
    val p = anim.value
    val density = LocalDensity.current
    val corner = h * 0.09f
    Box(Modifier.size(w, h).border(1.dp, Color(0x1FEEF2F7), RoundedCornerShape(corner))) {
        // feststehend: oben schon die neue Ziffer, unten noch die alte
        Half(shown, top = true, w, h, dim, Modifier.align(Alignment.TopCenter))
        Half(if (p < 1f) prev else shown, top = false, w, h, dim, Modifier.align(Alignment.BottomCenter))
        // das klappende Blatt
        if (p < 0.5f) Half(prev, top = true, w, h, dim, Modifier.align(Alignment.TopCenter).graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 1f); rotationX = -180f * p; cameraDistance = 14f * density.density
        })
        else if (p < 1f) Half(shown, top = false, w, h, dim, Modifier.align(Alignment.BottomCenter).graphicsLayer {
            transformOrigin = TransformOrigin(0.5f, 0f); rotationX = 180f * (1f - p); cameraDistance = 14f * density.density
        })
        // Scharnier
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height(2.dp).background(Color(0xFF060A14)))
        Box(Modifier.align(Alignment.CenterStart).size(3.dp, h * 0.08f).clip(RoundedCornerShape(2.dp)).background(A.blue.copy(alpha = dim)))
        Box(Modifier.align(Alignment.CenterEnd).size(3.dp, h * 0.08f).clip(RoundedCornerShape(2.dp)).background(A.blue.copy(alpha = dim)))
    }
}

@Composable
private fun Half(d: Int, top: Boolean, w: Dp, h: Dp, dim: Float, modifier: Modifier) {
    val corner = h * 0.09f
    val shape = if (top) RoundedCornerShape(topStart = corner, topEnd = corner) else RoundedCornerShape(bottomStart = corner, bottomEnd = corner)
    val fs = with(LocalDensity.current) { (h * 0.78f).toSp() }
    Box(modifier.size(w, h / 2).clip(shape).background(if (top) FlapTop else FlapBottom).clipToBounds()) {
        Box(
            Modifier.layout { m, _ ->
                val wp = w.roundToPx(); val hp = h.roundToPx()
                val pl = m.measure(Constraints.fixed(wp, hp))
                layout(wp, hp / 2) { pl.place(0, if (top) 0 else -hp / 2) }
            },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$d", color = A.fg.copy(alpha = dim), fontSize = fs, lineHeight = fs, fontFamily = Inter, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}
