package nav.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity

/** CSS .fu: fade in while rising 16 px, cubic-bezier(.2,.7,.2,1) over .75 s. */
fun Modifier.fadeUp(delayMs: Int = 0): Modifier = composed {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { a.animateTo(1f, tween(750, delayMs, CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f))) }
    val px = with(LocalDensity.current) { 16f * density }
    graphicsLayer { alpha = a.value; translationY = (1 - a.value) * px }
}
