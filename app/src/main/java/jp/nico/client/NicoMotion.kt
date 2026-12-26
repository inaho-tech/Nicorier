package jp.nico.client

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

internal object NicoMotion {
    const val Quick = 130
    const val Standard = 220
    const val Enter = 260
    const val Launch = 1300
    const val LaunchIconEnter = 490
    const val LaunchBackgroundEnter = 610
    const val LaunchExit = 300
    val standardEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val decelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
}

@Composable
internal fun NicoEntrance(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false).apply { targetState = true } }
    val distance = with(LocalDensity.current) { 14.dp.roundToPx() }
    AnimatedVisibility(
        visibleState = state,
        modifier = modifier,
        enter = fadeIn(tween(NicoMotion.Standard)) +
            slideInVertically(tween(NicoMotion.Enter, easing = NicoMotion.decelerate)) { distance },
    ) { content() }
}
